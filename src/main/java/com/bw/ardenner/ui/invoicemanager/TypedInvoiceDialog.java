package com.bw.ardenner.ui.invoicemanager;

import com.bw.ardenner.Errors;
import com.bw.ardenner.FileState;
import com.bw.ardenner.I18n;
import com.bw.ardenner.Log;
import com.bw.ardenner.NumberInput;
import com.bw.ardenner.invoice.InvoiceEntry;
import com.bw.ardenner.invoice.InvoiceFiles;
import com.bw.ardenner.invoice.Party;
import com.bw.ardenner.invoicemanager.Business;
import com.bw.ardenner.invoicemanager.TypedInvoice;
import com.bw.ardenner.template.Problem;
import com.bw.ardenner.ui.UI;
import com.bw.ardenner.ui.WrappedText;
import com.bw.ardenner.ui.invoice.DateField;
import com.bw.ardenner.ui.invoice.FormPanel;
import com.bw.ardenner.ui.invoice.PagesView;
import com.bw.ardenner.ui.invoice.PartyChooser;
import com.bw.ardenner.ui.invoice.TemplateStep;
import com.bw.ardenner.ui.invoicelist.InvoiceTable;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingWorker;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Collator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ExecutionException;

/**
 * The values of a received PDF without invoice data: the user types them, with the pages beside. What the PDF tells for
 * sure is filled in, see {@link TypedInvoice#proposal}. Finishing stores the values, and also the PDF if it isn't in the
 * folder of the business yet.
 */
final class TypedInvoiceDialog extends JDialog {

    private final Business business;
    private final Path pdf;
    /**
     * The stored values as they were when the dialog was opened, null for a PDF that is imported.
     */
    private final FileState opened;
    /**
     * The suppliers there are already can be chosen: written the same way, their invoices are found together.
     */
    private final JComboBox<String> suppliers = new JComboBox<>();
    private final JTextField seller = (JTextField) suppliers.getEditor().getEditorComponent();
    private final JTextField number = new JTextField();
    private final DateField date = new DateField(I18n.getLocale());
    private final DateField dueDate = new DateField(I18n.getLocale());
    private final JTextField amount = new JTextField();
    private final JTextField currency = new JTextField(5);
    private final JTextField iban = new JTextField();
    private final JTextField reference = new JTextField();
    /**
     * Where values that were filled in come from.
     */
    private final JPanel filledIn = column();
    /**
     * What is wrong with the values.
     */
    private final JPanel problems = column();
    private final PagesView pages = new PagesView();
    /**
     * The values as the program filled them in: the user typed nothing that could be lost.
     */
    private String unchanged;
    /**
     * True after the user tried to finish: from then on it is told what is missing.
     */
    private boolean tried;
    private Path stored;
    private boolean cancelled = true;

    /**
     * For a PDF that is imported into the folder of the business.
     *
     * @param more How many files come after this one: the user can go on with them.
     */
    TypedInvoiceDialog(Window owner, Business business, Path pdf, int more) {
        this(owner, business, pdf, new TypedInvoice(), null, more);
    }

    /**
     * Shows the dialog for a PDF that is in the folder of the business.
     *
     * @return True if the values were stored.
     */
    static boolean edit(Window owner, Business business, Path pdf) {
        FileState opened;
        TypedInvoice values;
        try {
            // First: a change that comes after this is noticed when the values are stored.
            opened = FileState.of(TypedInvoice.file(pdf));
        } catch (IOException e) {
            Log.exception(e);
            JOptionPane.showMessageDialog(owner, Errors.reason(e), I18n.t("typedInvoice.title"),
                    JOptionPane.ERROR_MESSAGE);
            return false;
        }
        try {
            values = TypedInvoice.read(pdf);
        } catch (IOException e) {
            Log.exception(e);
            if (JOptionPane.showConfirmDialog(owner, I18n.t("typedInvoice.replaceBroken", Errors.reason(e)),
                    I18n.t("typedInvoice.title"), JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE)
                    != JOptionPane.YES_OPTION)
                return false;
            values = null;
        }
        TypedInvoiceDialog dialog = new TypedInvoiceDialog(owner, business, pdf,
                values == null ? new TypedInvoice() : values, opened, 0);
        dialog.setVisible(true);
        return dialog.stored != null;
    }

    private TypedInvoiceDialog(Window owner, Business business, Path pdf, TypedInvoice values, FileState opened,
                               int more) {
        super(owner, I18n.t("typedInvoice.title") + " – " + pdf.getFileName(), ModalityType.APPLICATION_MODAL);
        this.business = business;
        this.pdf = pdf;
        this.opened = opened;

        FormPanel form = new FormPanel(true);
        form.setBorder(BorderFactory.createEmptyBorder(10, 0, 10, 0));
        suppliers.setEditable(true);
        form.row(I18n.t("manager.col.supplier"), suppliers);
        form.row(I18n.t("typedInvoice.number"), number);
        form.compactRow(I18n.t("typedInvoice.date"), date);
        form.compactRow(I18n.t("typedInvoice.dueDate"), dueDate);
        form.pairRow(I18n.t("manager.payment.amount"), amount, I18n.t("invoiceList.col.currency"), currency, true);
        form.row("IBAN", iban);
        form.row(I18n.t("manager.preview.reference"), reference);
        amount.setToolTipText(I18n.t("typedInvoice.amount.tip"));
        reference.setToolTipText(I18n.t("typedInvoice.reference.tip"));

        seller.setText(values.seller);
        number.setText(values.number);
        date.setDate(values.date);
        dueDate.setDate(values.dueDate);
        amount.setText(values.amount == null ? "" : InvoiceTable.amountFormat().format(values.amount));
        currency.setText(values.currency);
        iban.setText(values.iban == null ? "" : ReceivedPreview.grouped(values.iban));
        reference.setText(values.reference);
        unchanged = typed();
        for (JTextField f : new JTextField[]{seller, number, amount, currency, iban, reference})
            f.getDocument().addDocumentListener(new DocumentListener() {
                @Override
                public void insertUpdate(DocumentEvent e) {
                    check();
                }

                @Override
                public void removeUpdate(DocumentEvent e) {
                    check();
                }

                @Override
                public void changedUpdate(DocumentEvent e) {
                    check();
                }
            });
        date.addChangeListener(this::check);
        dueDate.addChangeListener(this::check);

        JPanel top = column();
        top.add(left(new WrappedText(I18n.t("typedInvoice.text"))));
        top.add(left(form));
        top.add(left(filledIn));
        top.add(left(problems));

        JButton ok = new JButton(I18n.t(opened == null ? "typedInvoice.import" : "common.save"));
        ok.addActionListener(e -> store());
        getRootPane().setDefaultButton(ok);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 6, 0));
        buttons.add(ok);
        if (more > 0) {
            JButton skip = new JButton(I18n.t("typedInvoice.skip"));
            skip.setToolTipText(I18n.t("typedInvoice.skip.tip", more));
            skip.addActionListener(e -> {
                if (mayClose()) {
                    cancelled = false;
                    dispose();
                }
            });
            buttons.add(skip);
        }
        JButton cancel = new JButton(I18n.t("common.cancel"));
        cancel.addActionListener(e -> close());
        buttons.add(cancel);

        JPanel left = new JPanel(new BorderLayout(0, 8));
        left.add(top, BorderLayout.NORTH);
        left.add(buttons, BorderLayout.SOUTH);
        int em = seller.getFontMetrics(seller.getFont()).charWidth('m');
        left.setPreferredSize(new Dimension(Math.max(36 * em, buttons.getPreferredSize().width), 0));

        pages.setMessage(I18n.t("typedInvoice.reading"));
        JScrollPane scroll = new JScrollPane(pages);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        JPanel content = new JPanel(new BorderLayout(12, 0));
        content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        content.add(left, BorderLayout.WEST);
        content.add(scroll, BorderLayout.CENTER);
        setContentPane(content);

        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                close();
            }

            @Override
            public void windowOpened(WindowEvent e) {
                seller.requestFocusInWindow();
            }
        });
        getRootPane().registerKeyboardAction(e -> close(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        setSize(1080, 800);
        setMinimumSize(new Dimension(700, 520));
        UI.place(this, owner);
        check();
        read();
    }

    /**
     * The PDF in the folder of the business, null if the user didn't finish.
     */
    Path stored() {
        return stored;
    }

    /**
     * True if the user doesn't want to go on with the other files.
     */
    boolean isCancelled() {
        return cancelled;
    }

    private static JPanel column() {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        return p;
    }

    private static JComponent left(JComponent c) {
        c.setAlignmentX(LEFT_ALIGNMENT);
        return c;
    }

    // ---------------------------------------------------------------- the PDF

    /**
     * Shows the pages, fills in what they tell for sure, and offers the suppliers there are. In the background: the files
     * may be on a network drive, and searching a payment code takes a moment.
     */
    private void read() {
        final List<Party> identities = PartyChooser.identities(business);
        new SwingWorker<TypedInvoice, PagesView.Rendered>() {
            private final Set<String> known = new TreeSet<>(Collator.getInstance(I18n.getLocale()));

            @Override
            protected TypedInvoice doInBackground() throws Exception {
                byte[] content = Files.readAllBytes(pdf);
                publish(PagesView.render(content));
                for (InvoiceFiles i : business.readReceived())
                    if (i.data().seller() != null)
                        known.add(i.data().seller());
                // Not into values that were typed before: something may be left out on purpose.
                if (opened != null && Files.exists(TypedInvoice.file(pdf)))
                    return new TypedInvoice();
                List<String> own = new ArrayList<>();
                for (Party p : identities)
                    own.add(p.iban);
                try (PDDocument document = Loader.loadPDF(content)) {
                    return TypedInvoice.proposal(document, own);
                }
            }

            @Override
            protected void process(List<PagesView.Rendered> chunks) {
                pages.setPages(chunks.get(0), null);
            }

            @Override
            protected void done() {
                // The first one that is added would be selected.
                String text = seller.getText();
                known.forEach(suppliers::addItem);
                suppliers.setSelectedItem(text);
                try {
                    fillIn(get());
                } catch (ExecutionException e) {
                    Log.exception(e);
                    pages.setMessage(I18n.t("manager.preview.unreadable", Errors.reason(e.getCause())));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }

    /**
     * Fills in what was found, but nothing the user typed meanwhile.
     */
    private void fillIn(TypedInvoice found) {
        boolean untouched = unchanged.equals(typed());
        if (found.iban == null)
            return;
        if (seller.getText().isBlank() && found.seller != null)
            seller.setText(found.seller);
        if (amount.getText().isBlank() && found.amount != null)
            amount.setText(InvoiceTable.amountFormat().format(found.amount));
        if (iban.getText().isBlank())
            iban.setText(ReceivedPreview.grouped(found.iban));
        if (reference.getText().isBlank() && found.reference != null)
            reference.setText(found.reference);
        filledIn.add(TemplateStep.row(TemplateStep.icon(Problem.Severity.INFO),
                I18n.t(found.seller != null ? "typedInvoice.fromCode" : "typedInvoice.fromText")));
        filledIn.revalidate();
        if (untouched)
            unchanged = typed();
    }

    // ---------------------------------------------------------------- the values

    /**
     * All that is in the fields, to notice a change.
     */
    private String typed() {
        return String.join("\n", seller.getText(), number.getText(), String.valueOf(date.getDate()),
                String.valueOf(date.isEmpty()), String.valueOf(dueDate.getDate()), String.valueOf(dueDate.isEmpty()),
                amount.getText(), currency.getText(), iban.getText(), reference.getText());
    }

    private static String text(JTextField field) {
        String s = field.getText().trim();
        return s.isEmpty() ? null : s;
    }

    /**
     * Marks wrong values and tells what is wrong with them.
     *
     * @return The values, null if they can't be stored like this.
     */
    private TypedInvoice check() {
        TypedInvoice t = new TypedInvoice();
        List<String> missing = new ArrayList<>();
        t.seller = text(seller);
        if (t.seller == null)
            missing.add(I18n.t("manager.col.supplier"));
        t.number = text(number);
        BigDecimal value = null;
        String wrong = null;
        try {
            value = NumberInput.parse(amount.getText(), I18n.getLocale());
        } catch (NumberFormatException e) {
            wrong = I18n.t("manager.payment.badAmount");
        }
        t.amount = value;
        if (value == null && wrong == null)
            missing.add(I18n.t("manager.payment.amount"));
        String code = text(currency);
        t.currency = code == null ? null : code.toUpperCase(Locale.ROOT);
        if (t.currency == null)
            missing.add(I18n.t("invoiceList.col.currency"));
        List<String> errors = new ArrayList<>();
        // Missing is no mistake as long as the user is typing.
        if (tried && !missing.isEmpty())
            errors.add(I18n.t("typedInvoice.missing", String.join(", ", missing)));
        mark(suppliers, tried && t.seller == null);
        mark(amount, wrong != null || tried && value == null);
        mark(currency, tried && t.currency == null);
        if (wrong != null)
            errors.add(wrong);
        t.date = date.getDate();
        t.dueDate = dueDate.getDate();
        if (!date.isInputValid())
            errors.add(I18n.t("typedInvoice.badDate", I18n.t("typedInvoice.date")));
        if (!dueDate.isInputValid())
            errors.add(I18n.t("typedInvoice.badDate", I18n.t("typedInvoice.dueDate")));
        t.reference = text(reference);
        t.iban = text(iban);
        // Stored as it is: only the payment code needs a right one.
        Party p = new Party();
        p.iban = t.iban;
        mark(iban, p.ibanProblem() != null);

        problems.removeAll();
        for (String e : errors)
            problems.add(TemplateStep.row(TemplateStep.icon(Problem.Severity.ERROR), e));
        if (p.ibanProblem() != null)
            problems.add(TemplateStep.row(TemplateStep.icon(Problem.Severity.WARNING), p.ibanProblem()));
        problems.revalidate();
        problems.repaint();
        return missing.isEmpty() && errors.isEmpty() ? t : null;
    }

    private static void mark(JComponent field, boolean wrong) {
        field.putClientProperty("JComponent.outline", wrong ? "error" : null);
    }

    private void store() {
        tried = true;
        TypedInvoice values = check();
        if (values == null)
            return;
        try {
            if (opened == null) {
                if (isKnown(values)) {
                    tell(I18n.t("typedInvoice.known", values.number));
                    return;
                }
                stored = business.storeReceived(pdf, values);
            } else {
                if (opened.isChanged() && JOptionPane.showConfirmDialog(this, I18n.t("typedInvoice.changed"),
                        I18n.t("typedInvoice.title"), JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE)
                        != JOptionPane.YES_OPTION)
                    return;
                Business.check(business.folder());
                values.write(pdf);
                stored = pdf;
            }
        } catch (FileAlreadyExistsException e) {
            tell(I18n.t("typedInvoice.exists", business.folder().relativize(Path.of(e.getMessage()))));
            return;
        } catch (IOException e) {
            Log.exception(e);
            tell(I18n.t("manager.storeFailed", Errors.reason(e)));
            return;
        }
        cancelled = false;
        dispose();
    }

    /**
     * If the business has an invoice of this supplier with this number.
     */
    private boolean isKnown(TypedInvoice values) throws IOException {
        for (InvoiceFiles i : business.readReceived()) {
            InvoiceEntry e = i.data();
            if (values.number != null && e.isReadable() && values.number.equals(e.number())
                    && Party.sameName(values.seller, e.seller()))
                return true;
        }
        return false;
    }

    private void tell(String text) {
        JOptionPane.showMessageDialog(this, text, I18n.t("typedInvoice.title"), JOptionPane.WARNING_MESSAGE);
    }

    private boolean mayClose() {
        return unchanged.equals(typed()) || JOptionPane.showConfirmDialog(this, I18n.t("typedInvoice.discard"),
                I18n.t("typedInvoice.title"), JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE)
                == JOptionPane.YES_OPTION;
    }

    private void close() {
        if (mayClose())
            dispose();
    }
}
