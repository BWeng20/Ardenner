package com.bw.ardenner.ui.invoicemanager;

import com.bw.ardenner.Errors;
import com.bw.ardenner.I18n;
import com.bw.ardenner.Log;
import com.bw.ardenner.invoice.CashDiscount;
import com.bw.ardenner.invoice.EInvoice;
import com.bw.ardenner.invoice.InvoiceData;
import com.bw.ardenner.invoice.InvoiceFiles;
import com.bw.ardenner.invoice.InvoiceStatus;
import com.bw.ardenner.invoice.PaymentCode;
import com.bw.ardenner.invoicemanager.TypedInvoice;
import com.bw.ardenner.template.Problem;
import com.bw.ardenner.ui.UI;
import com.bw.ardenner.ui.invoice.InvoiceFileWindow;
import com.bw.ardenner.ui.invoice.QrCodeView;
import com.bw.ardenner.ui.invoice.TemplateStep;
import com.bw.ardenner.ui.invoice.ValidationDialog;
import com.bw.ardenner.ui.invoicelist.InvoiceTable;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingWorker;
import javax.swing.UIManager;
import javax.swing.text.JTextComponent;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Below the received invoices: the payment code of the selected one, big enough to scan it with the banking app of a
 * phone, and next to it what the transfer contains. Also the result of the check of an e-invoice; for a PDF without
 * invoice data a button to type the values.
 */
final class ReceivedPreview extends JPanel {

    /**
     * How many results of checks are kept: the user goes back to an invoice now and then.
     */
    private static final int MAX_CHECKED = 50;

    /**
     * What was found in a file, with the time it was changed then.
     */
    private record Checked(FileTime time, EInvoice.Validation validation) {
    }

    private final DateTimeFormatter dates = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
            .withLocale(I18n.getLocale());
    private final QrCodeView code = new QrCodeView();
    private final JTextField supplier = value();
    private final JTextField invoice = value();
    private final JTextField due = value();
    private final JTextField amount = value();
    /**
     * What is to be paid less a cash discount, and until when. Only shown if there is one.
     */
    private final JTextField cashDiscount = value();
    private final JComponent cashDiscountLabel;
    private final JTextField recipient = value();
    private final JTextField iban = value();
    private final JTextField bic = value();
    private final JTextField reference = value();
    private final JTextArea note = new JTextArea();
    private final JLabel check = new JLabel();
    /**
     * Shows the result of the check in full.
     */
    private final JButton details = new JButton(I18n.t("manager.preview.details"));
    /**
     * For the values of a PDF without invoice data.
     */
    private final JButton type = new JButton();
    /**
     * The results of the checks by file, the ones used last.
     */
    private final Map<Path, Checked> checked = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Path, Checked> eldest) {
            return size() > MAX_CHECKED;
        }
    };
    /**
     * The check that runs now, null if none runs. A check takes some seconds, so there is only one at a time.
     */
    private SwingWorker<EInvoice.Validation, Void> checking;

    /**
     * The shown invoice, null if none is shown.
     */
    private InvoiceFiles shown;
    /**
     * The file with the data of the shown invoice, null if none is shown.
     */
    private Path file;
    /**
     * Why the scan couldn't read {@link #file}, null if it could.
     */
    private String scanError;
    private InvoiceStatus status;
    /**
     * The file read last, with the time it was changed then. Kept when another invoice is shown for a moment: the
     * table selects none while it expands or collapses an invoice, and reading the file again would make the preview
     * flicker.
     */
    private Path loaded;
    private FileTime loadedTime;
    /**
     * The data of {@link #loaded}, null if it can't be read.
     */
    private InvoiceData data;
    /**
     * What is to be paid, null if {@link #data} doesn't say it.
     */
    private BigDecimal toPay;
    /**
     * Why {@link #loaded} can't be read, null if it can.
     */
    private String error;
    /**
     * The labels and values of the fields: hidden as long as there is no invoice data to show.
     */
    private final List<JComponent> rows = new ArrayList<>();

    ReceivedPreview(InvoiceManagerWindow window) {
        super(new BorderLayout(16, 0));
        setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, UIManager.getColor("Separator.foreground")),
                BorderFactory.createEmptyBorder(8, 0, 0, 0)));
        add(code, BorderLayout.WEST);

        JPanel fields = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.anchor = GridBagConstraints.WEST;
        c.insets = new Insets(0, 0, 1, 12);
        c.gridy = 0;
        row(fields, c, I18n.t("manager.col.supplier"), supplier);
        c.insets.top = 1;
        row(fields, c, I18n.t("manager.preview.invoice"), invoice);
        row(fields, c, I18n.t("invoiceList.col.due"), due);
        row(fields, c, I18n.t("manager.preview.amount"), amount);
        row(fields, c, I18n.t("invoice.cashDiscount"), cashDiscount);
        cashDiscountLabel = rows.get(rows.size() - 2);
        row(fields, c, I18n.t("manager.preview.recipient"), recipient);
        row(fields, c, "IBAN", iban);
        row(fields, c, "BIC", bic);
        row(fields, c, I18n.t("manager.preview.reference"), reference);
        note.setEditable(false);
        note.setLineWrap(true);
        note.setWrapStyleWord(true);
        note.setOpaque(false);
        note.setBorder(BorderFactory.createEmptyBorder(6, 0, 0, 0));
        note.setFont(UIManager.getFont("Label.font"));
        c.gridx = 0;
        c.gridwidth = 2;
        c.weightx = 1;
        c.weighty = 1;
        c.fill = GridBagConstraints.BOTH;
        c.anchor = GridBagConstraints.NORTHWEST;
        c.insets.bottom = 0;
        fields.add(note, c);
        details.setToolTipText(I18n.t("manager.preview.details.tip"));
        details.addActionListener(e -> {
            Checked result = checked.get(file);
            if (result != null)
                ValidationDialog.showDialog(this, result.validation());
        });
        type.setToolTipText(I18n.t("manager.preview.type.tip"));
        type.addActionListener(e -> window.typeReceived(shown));
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEADING, 8, 0));
        // The first component starts where the fields do.
        actions.setBorder(BorderFactory.createEmptyBorder(6, -8, 0, 0));
        actions.add(check);
        actions.add(details);
        actions.add(type);
        JPanel right = new JPanel(new BorderLayout());
        right.add(fields, BorderLayout.CENTER);
        right.add(actions, BorderLayout.SOUTH);
        add(right, BorderLayout.CENTER);
        show(null, null);
    }

    private static JTextField value() {
        // A text field, not a label: the values can be copied, and text from the invoice is never read as HTML.
        JTextField f = new JTextField();
        f.setEditable(false);
        f.setBorder(null);
        f.setOpaque(false);
        return f;
    }

    private void row(JPanel panel, GridBagConstraints c, String label, JTextField value) {
        c.gridx = 0;
        c.weightx = 0;
        c.fill = GridBagConstraints.NONE;
        JLabel l = new JLabel(label + ":");
        rows.add(l);
        rows.add(value);
        panel.add(l, c);
        c.gridx = 1;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        panel.add(value, c);
        ++c.gridy;
    }

    /**
     * Shows an invoice. Its data is read in the background the first time.
     *
     * @param invoice The selected invoice, null if none.
     * @param status  Its status, null if unknown.
     */
    void show(InvoiceFiles invoice, InvoiceStatus status) {
        this.status = status;
        shown = invoice;
        final Path f = invoice == null ? null : invoice.data().file();
        file = f;
        scanError = invoice == null ? null : invoice.data().error();
        // The user can change typed values, the file stays the same then.
        final boolean typed = invoice != null && invoice.data().typed();
        FileTime time = f == null || scanError != null ? null : modified(typed ? TypedInvoice.file(f) : f);
        // One that couldn't be read is tried again: another program may have had it open.
        if (f == null || scanError != null || (f.equals(loaded) && error == null && Objects.equals(time, loadedTime))) {
            update();
            return;
        }
        loaded = null;
        new SwingWorker<InvoiceData, Void>() {
            private BigDecimal due;

            @Override
            protected InvoiceData doInBackground() throws Exception {
                if (typed) {
                    TypedInvoice t = TypedInvoice.read(f);
                    if (t == null)
                        throw new IllegalStateException(I18n.t("manager.preview.noXml"));
                    due = t.amount;
                    return t.toData();
                }
                byte[] xml;
                if (f.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".xml"))
                    xml = Files.readAllBytes(f);
                else
                    try (PDDocument document = Loader.loadPDF(f.toFile())) {
                        xml = EInvoice.extractXml(document).orElse(null);
                    }
                if (xml == null)
                    throw new IllegalStateException(I18n.t("manager.preview.noXml"));
                InvoiceData d = InvoiceData.fromXml(xml);
                due = d.xmlDue();
                return d;
            }

            @Override
            protected void done() {
                // Another invoice was selected meanwhile.
                if (!f.equals(file))
                    return;
                loaded = f;
                loadedTime = time;
                data = null;
                error = null;
                try {
                    data = get();
                    toPay = due;
                } catch (Exception e) {
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    Log.debug("Failed to read %s: %s", f, cause.getMessage());
                    error = Errors.reason(cause);
                }
                update();
            }
        }.execute();
    }

    /**
     * If the user can type the values of an invoice: a PDF without data the program can read, also one that has typed
     * values already.
     *
     * @param invoice Null if none is selected.
     */
    static boolean canType(InvoiceFiles invoice) {
        return invoice != null && invoice.withData().isEmpty() && !InvoiceFileWindow.isXml(invoice.data().file());
    }

    static String typeText(InvoiceFiles invoice) {
        return I18n.t(invoice != null && invoice.data().typed() ? "manager.preview.changeData"
                : "manager.preview.typeData");
    }

    /**
     * Shows the result of the check of an e-invoice; it is checked in the background the first time.
     */
    private void updateCheck() {
        boolean eInvoice = shown != null && !shown.withData().isEmpty() && scanError == null;
        boolean typed = canType(shown);
        type.setVisible(typed);
        type.setText(typeText(shown));
        check.setVisible(eInvoice || typed && shown.data().typed());
        Checked result = eInvoice ? checked.get(file) : null;
        if (result != null && !Objects.equals(result.time(), modified(file))) {
            checked.remove(file);
            result = null;
        }
        details.setVisible(eInvoice && result != null);
        if (typed) {
            check.setIcon(TemplateStep.icon(Problem.Severity.INFO));
            check.setText(I18n.t("manager.preview.typed"));
        } else if (result != null) {
            EInvoice.Validation v = result.validation();
            check.setIcon(v.findings().isEmpty() ? UI.getIcon("svg/status-ok") : TemplateStep.icon(v.valid()
                    ? Problem.Severity.WARNING : Problem.Severity.ERROR));
            check.setText(v.findings().isEmpty() ? I18n.t("manager.received.valid")
                    : v.valid() ? I18n.t("manager.received.warnings", ValidationDialog.summary(v))
                    : I18n.t("manager.preview.invalid", ValidationDialog.summary(v)));
        } else if (eInvoice) {
            check.setIcon(null);
            check.setText(I18n.t("manager.preview.checking"));
            startCheck();
        }
    }

    /**
     * Checks the shown invoice, after the check that runs now.
     */
    private void startCheck() {
        if (checking != null)
            return;
        final Path f = file;
        checking = new SwingWorker<>() {
            private FileTime time;

            @Override
            protected EInvoice.Validation doInBackground() throws Exception {
                time = modified(f);
                return EInvoice.validate(Files.readAllBytes(f), f.getFileName().toString());
            }

            @Override
            protected void done() {
                checking = null;
                try {
                    checked.put(f, new Checked(time, get()));
                    updateCheck();
                } catch (Exception e) {
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    Log.debug("Failed to check %s: %s", f, cause.getMessage());
                    if (f.equals(file))
                        check.setText(I18n.t("manager.preview.notChecked", Errors.reason(cause)));
                    else
                        updateCheck();
                }
            }
        };
        checking.execute();
    }

    private void update() {
        updateCheck();
        for (JTextComponent f : new JTextComponent[]{supplier, invoice, due, amount, cashDiscount, recipient, iban, bic,
                reference, note})
            f.setText("");

        boolean paymentAvail = false;
        boolean dataShown = false;
        try {
            if (file == null) {
                note.setText(I18n.t("manager.preview.none"));
                return;
            }
            if (scanError != null) {
                note.setText(I18n.t("invoiceList.noInvoiceData").equals(scanError) ? I18n.t("manager.preview.noData")
                        : I18n.t("manager.preview.unreadable", scanError));
                return;
            }
            // Still being read: the fields stay as they are, so they don't flicker.
            if (!file.equals(loaded)) {
                dataShown = rows.get(0).isVisible();
                return;
            }
            if (error != null) {
                note.setText(I18n.t("manager.preview.unreadable", error));
                return;
            }
            InvoiceData d = data;
            dataShown = true;
            String currency = d.currency == null ? "" : d.currency.trim();
            BigDecimal dueAmount = toPay;
            supplier.setText(text(d.seller.fullName()));
            invoice.setText(d.issueDate == null ? text(d.number)
                    : I18n.t("manager.preview.invoiceValue", text(d.number), dates.format(d.issueDate)));
            due.setText(d.dueDate == null ? "" : dates.format(d.dueDate));
            amount.setText(dueAmount == null ? "" : InvoiceTable.amountFormat().format(dueAmount) + " " + currency);
            if (dueAmount != null && dueAmount.signum() > 0) {
                List<String> offers = new ArrayList<>();
                for (CashDiscount c : d.cashDiscounts())
                    offers.add(c.offer(d.issueDate, InvoiceTable.amountFormat()
                            .format(dueAmount.subtract(c.deduction(dueAmount))) + " " + currency));
                cashDiscount.setText(String.join("; ", offers));
            }
            PaymentCode.Result result = PaymentCode.of(d, dueAmount);
            PaymentCode p = result.code();
            if (p != null) {
                recipient.setText(p.name());
                iban.setText(grouped(p.iban()));
                bic.setText(p.bic());
                reference.setText(p.reference().isEmpty() ? p.text() : p.reference());
            } else {
                String holder = text(d.seller.accountHolder);
                recipient.setText(holder.isEmpty() ? text(d.seller.fullName()) : holder);
                iban.setText(grouped(text(d.seller.iban).replace(" ", "")));
                bic.setText(text(d.seller.bic));
                reference.setText(text(d.remittance()));
            }
            if (p == null) {
                note.setText(I18n.t("manager.preview.noCode", result.reason()));
                return;
            }
            paymentAvail = true;
            code.setPayment(p);
            String text = I18n.t("manager.preview.scan");
            if (status != null && status.state() == InvoiceStatus.State.PAID)
                text += "\n" + I18n.t("manager.preview.paid");
            else if (d.dueDate != null && d.dueDate.isBefore(LocalDate.now()))
                text += "\n" + I18n.t("manager.preview.overdue");
            note.setText(text);
        } finally {
            if ( !paymentAvail) {
                code.setPayment(null);
            }
            for (JComponent r : rows)
                r.setVisible(dataShown);
            if (cashDiscount.getText().isEmpty()) {
                cashDiscount.setVisible(false);
                cashDiscountLabel.setVisible(false);
            }
        }
    }


    /**
     * When the file was changed last, null if that can't be read.
     */
    private static FileTime modified(Path file) {
        try {
            return Files.getLastModifiedTime(file);
        } catch (IOException e) {
            return null;
        }
    }

    private static String text(String s) {
        return s == null ? "" : s.trim();
    }

    /**
     * An IBAN in groups of four, as it is printed.
     */
    static String grouped(String iban) {
        return iban.replace(" ", "").replaceAll("(.{4})(?=.)", "$1 ");
    }
}
