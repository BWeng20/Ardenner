package com.bw.ardenner.ui;

import com.bw.ardenner.Errors;
import com.bw.ardenner.I18n;
import com.bw.ardenner.Log;
import com.bw.ardenner.QrCodes;
import com.bw.ardenner.invoice.EInvoice;
import com.bw.ardenner.invoice.InvoiceData;
import com.bw.ardenner.invoice.PaymentCode;
import com.bw.ardenner.model.DocumentProxy;
import com.bw.ardenner.model.Page;
import org.apache.pdfbox.pdmodel.PDDocument;

import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingWorker;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics2D;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/**
 * Finds the QR codes of a page or of all pages and shows where they are and what they contain. The data of a payment
 * code is shown in detail and compared with the e-invoice of the document, if it has one.<br>
 * The contents come from the document and can't be trusted. They are only shown as plain text (Swing would show a
 * text that starts with {@code <html>} as HTML, and load its images), and links are never opened.
 */
final class QrCodesDialog extends JDialog {

    private static final Color MARK = new Color(0xe0119d);

    /**
     * A code that was found.
     *
     * @param payment    The payment data, null if it is no (right) payment code.
     * @param problem    What is wrong with the payment code, null if nothing is or it is none.
     * @param comparison The result of the comparison with the e-invoice, null if there is none.
     */
    private record Entry(int pageNb, QrCodes.Found found, PaymentCode payment, String problem,
                         PaymentCode.Comparison comparison) {
    }

    /**
     * @param failed True if the page could not be searched.
     */
    private record Searched(int pageNb, List<Entry> entries, boolean failed) {
    }

    private final DocumentProxy proxy;
    private final DefaultListModel<Entry> entries = new DefaultListModel<>();
    private final JList<Entry> list = new JList<>(entries);
    private final JLabel verdict = new JLabel();
    private final JTextArea details = new JTextArea(14, 34);
    private final JLabel status = new JLabel(" ");
    private final JButton all = new JButton(I18n.t("qr.all"));
    private final JButton copy = new JButton(I18n.t("qr.copy"));
    /**
     * The entries whose areas are shown, parallel to the areas of the canvas.
     */
    private final List<Entry> shown = new ArrayList<>();
    private final AreaCanvas canvas = new AreaCanvas() {
        @Override
        protected void paintArea(Graphics2D g2, int index, ViewArea frame, boolean selected) {
            g2.setColor(MARK);
            g2.setStroke(new BasicStroke(selected ? 4f : 2f));
            g2.draw(frame.shape());
        }
    };
    private boolean updating;
    private SwingWorker<Void, Searched> worker;

    private QrCodesDialog(Window owner, DocumentProxy proxy, int pageNb) {
        super(owner, I18n.t("qr.title"), ModalityType.APPLICATION_MODAL);
        this.proxy = proxy;

        canvas.setEditable(false);
        canvas.setRotationEnabled(false);
        canvas.setPreferredSize(new Dimension(480, 620));
        canvas.setAreaListener(new AreaCanvas.AreaListener() {
            @Override
            public void added(ViewArea area) {
            }

            @Override
            public void changed(int index, ViewArea area) {
            }

            @Override
            public void removed(int index) {
            }

            @Override
            public void selectionChanged() {
                if (!updating && canvas.getSelected() >= 0)
                    list.setSelectedValue(shown.get(canvas.getSelected()), true);
            }
        });

        DefaultListCellRenderer renderer = new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean isSelected,
                                                          boolean hasFocus) {
                return super.getListCellRendererComponent(l, title((Entry) value), index, isSelected, hasFocus);
            }
        };
        renderer.putClientProperty("html.disable", Boolean.TRUE);
        list.setCellRenderer(renderer);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setVisibleRowCount(8);
        list.setFixedCellWidth(380);
        list.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting())
                showEntry(list.getSelectedValue());
        });
        details.setEditable(false);
        details.setLineWrap(true);
        details.setWrapStyleWord(true);
        verdict.setVisible(false);

        copy.setEnabled(false);
        copy.addActionListener(e -> {
            Entry entry = list.getSelectedValue();
            if (entry != null)
                UI.copyToClipboard(this, entry.found().text());
        });
        all.setVisible(proxy.getPageCount() > 1);
        all.addActionListener(e -> search(1, proxy.getPageCount()));
        JButton close = new JButton(I18n.t("common.close"));
        close.addActionListener(e -> dispose());

        JPanel text = new JPanel(new BorderLayout(0, 8));
        text.add(verdict, BorderLayout.NORTH);
        text.add(new JScrollPane(details), BorderLayout.CENTER);
        JPanel right = new JPanel(new BorderLayout(0, 8));
        right.add(new JScrollPane(list), BorderLayout.NORTH);
        right.add(text, BorderLayout.CENTER);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 6, 0));
        buttons.add(all);
        buttons.add(copy);
        buttons.add(close);
        JPanel bottom = new JPanel(new BorderLayout(8, 0));
        bottom.add(status, BorderLayout.CENTER);
        bottom.add(buttons, BorderLayout.EAST);

        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        root.add(canvas, BorderLayout.CENTER);
        root.add(right, BorderLayout.EAST);
        root.add(bottom, BorderLayout.SOUTH);
        setContentPane(root);
        getRootPane().setDefaultButton(close);
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        pack();
        UI.place(this, owner);
        showPage(pageNb, null);
        search(pageNb, pageNb);
    }

    /**
     * Shows the dialog (modal) and searches a page.
     *
     * @param pageNb The page (1-based). The user can search all pages afterwards.
     */
    static void show(Window owner, DocumentProxy proxy, int pageNb) {
        new QrCodesDialog(owner, proxy, pageNb).setVisible(true);
    }

    @Override
    public void dispose() {
        // Never interrupt the worker: that could close the file of the document while it is read. It stops after the
        // current page.
        if (worker != null)
            worker.cancel(false);
        super.dispose();
    }

    // ---------------------------------------------------------------------------------------------- search

    /**
     * Searches the pages in the background and shows each code as soon as it is found.
     */
    private void search(int firstPage, int lastPage) {
        entries.clear();
        all.setEnabled(false);
        status.setText(I18n.t("qr.searching", firstPage, lastPage));
        worker = new SwingWorker<>() {
            private final List<Integer> failed = new ArrayList<>();

            @Override
            protected Void doInBackground() {
                InvoiceData invoice = invoice();
                for (int pageNb = firstPage; pageNb <= lastPage && !isCancelled(); ++pageNb) {
                    try {
                        double dpi;
                        BufferedImage image;
                        // Only while the page is rendered: reading the image takes longer.
                        synchronized (proxy.getDocumentLock()) {
                            PDDocument document = proxy.getDocument();
                            if (document == null || pageNb > document.getNumberOfPages())
                                break;
                            dpi = QrCodes.dpi(document, pageNb - 1);
                            image = QrCodes.render(document, pageNb - 1, dpi);
                        }
                        List<Entry> found = new ArrayList<>();
                        for (QrCodes.Found f : QrCodes.read(image, dpi))
                            found.add(entry(pageNb, f, invoice));
                        publish(new Searched(pageNb, found, false));
                    } catch (Exception | OutOfMemoryError e) {
                        Log.error("QR codes of page %d: %s", pageNb, e);
                        publish(new Searched(pageNb, List.of(), true));
                    }
                }
                return null;
            }

            @Override
            protected void process(List<Searched> pages) {
                if (isCancelled())
                    return;
                for (Searched page : pages) {
                    if (page.failed())
                        failed.add(page.pageNb());
                    page.entries().forEach(entries::addElement);
                    if (page.pageNb() < lastPage)
                        status.setText(I18n.t("qr.searching", page.pageNb() + 1, lastPage));
                }
                if (list.isSelectionEmpty() && !entries.isEmpty())
                    list.setSelectedIndex(0);
            }

            @Override
            protected void done() {
                if (isCancelled())
                    return;
                all.setEnabled(true);
                try {
                    get();
                } catch (Exception e) {
                    Log.exception(e);
                    status.setText(I18n.t("common.errorPrefix", Errors.reason(e)));
                    return;
                }
                if (!failed.isEmpty())
                    status.setText(I18n.t("qr.failed", String.join(", ", failed.stream().map(String::valueOf).toList())));
                else if (entries.isEmpty())
                    status.setText(I18n.t(firstPage == lastPage ? "qr.none.page" : "qr.none.all"));
                else
                    status.setText(I18n.t("qr.count", entries.size()));
            }
        };
        worker.execute();
    }

    /**
     * The e-invoice of the document, null if it has none that can be read.
     */
    private InvoiceData invoice() {
        try {
            byte[] xml;
            synchronized (proxy.getDocumentLock()) {
                PDDocument document = proxy.getDocument();
                xml = document == null ? null : EInvoice.extractXml(document).orElse(null);
            }
            return xml == null ? null : InvoiceData.fromXml(xml);
        } catch (Exception e) {
            Log.error("No comparison with the e-invoice: %s", e);
            return null;
        }
    }

    private static Entry entry(int pageNb, QrCodes.Found found, InvoiceData invoice) {
        if (!PaymentCode.isPaymentCode(found.text()))
            return new Entry(pageNb, found, null, null, null);
        try {
            PaymentCode payment = PaymentCode.parse(found.text());
            return new Entry(pageNb, found, payment, payment.problem(),
                    invoice == null ? null : payment.compare(invoice));
        } catch (IllegalArgumentException e) {
            return new Entry(pageNb, found, null, Errors.reason(e), null);
        }
    }

    // ---------------------------------------------------------------------------------------------- show

    /**
     * The entry in the list, on one line.
     */
    private static String title(Entry e) {
        String content = e.payment() == null ? printable(e.found().text()).replace('\n', ' ')
                : I18n.t("qr.payment", printable(e.payment().name()));
        return I18n.t("qr.entry", e.pageNb(), content);
    }

    private void showEntry(Entry e) {
        copy.setEnabled(e != null);
        details.setText(e == null ? "" : details(e));
        details.setCaretPosition(0);
        showVerdict(e);
        if (e != null)
            showPage(e.pageNb(), e);
    }

    /**
     * Shows the page with the codes that were found on it. The picture is the one of the preview.
     *
     * @param selected The selected code, null if there is none.
     */
    private void showPage(int pageNb, Entry selected) {
        shown.clear();
        List<ViewArea> areas = new ArrayList<>();
        Page page = proxy.getPage(pageNb);
        BufferedImage image = page == null ? null : proxy.fullImage(pageNb);
        if (image != null)
            for (int i = 0; i < entries.size(); ++i)
                if (entries.get(i).pageNb() == pageNb) {
                    shown.add(entries.get(i));
                    areas.add(new ViewArea(entries.get(i).found().area()));
                }
        updating = true;
        try {
            canvas.setImage(image, image == null ? 1 : page.dpi / 72.0);
            canvas.setAreas(areas);
            canvas.select(shown.indexOf(selected));
        } finally {
            updating = false;
        }
    }

    private static String details(Entry e) {
        StringBuilder sb = new StringBuilder();
        PaymentCode p = e.payment();
        if (p != null) {
            line(sb, I18n.t("paymentCode.name"), p.name());
            line(sb, "IBAN", p.iban());
            line(sb, "BIC", p.bic());
            line(sb, I18n.t("paymentCode.amountName"), p.amount() == null ? "" : p.amount().toPlainString() + " EUR");
            line(sb, I18n.t("paymentCode.reference"), p.reference());
            line(sb, I18n.t("paymentCode.text"), p.text());
            line(sb, I18n.t("paymentCode.purpose"), p.purpose());
            line(sb, I18n.t("paymentCode.information"), p.information());
        }
        if (e.problem() != null)
            sb.append(sb.isEmpty() ? "" : "\n").append(printable(e.problem())).append('\n');
        if (e.comparison() != null && !e.comparison().different().isEmpty()) {
            sb.append('\n');
            for (String different : e.comparison().different())
                sb.append(printable(different)).append('\n');
        }
        if (!sb.isEmpty())
            sb.append('\n').append(I18n.t("qr.content")).append('\n');
        return sb.append(printable(e.found().text())).toString();
    }

    private static void line(StringBuilder sb, String name, String value) {
        if (!value.isEmpty())
            sb.append(name).append(": ").append(printable(value)).append('\n');
    }

    /**
     * Shows what the check of a payment code says. Its texts are HTML to be wrapped: never put a value of the code
     * into them, only the names of the values.
     */
    private void showVerdict(Entry e) {
        String text = null;
        String icon = null;
        if (e != null && e.problem() != null) {
            text = I18n.t("qr.wrong");
            icon = "svg/status-error";
        } else if (e != null && e.payment() != null) {
            PaymentCode.Comparison c = e.comparison();
            if (c == null) {
                text = I18n.t("qr.noInvoice");
            } else if (!c.different().isEmpty()) {
                text = I18n.t("qr.different");
                icon = "svg/status-error";
            } else if (!c.equal().isEmpty()) {
                text = I18n.t("qr.equal", String.join(", ", c.equal()));
                icon = c.missing().isEmpty() ? "svg/status-ok" : null;
            } else {
                text = "";
            }
            if (c != null && !c.missing().isEmpty())
                text += (text.isEmpty() ? "" : "<br>") + I18n.t("qr.missing", String.join(", ", c.missing()));
        }
        verdict.setVisible(text != null);
        verdict.setIcon(icon == null ? null : UI.getIcon(icon));
        verdict.setText(text == null ? "" : "<html><body style='width: 260px'>" + text + "</body></html>");
    }

    /**
     * Makes characters visible that can't be seen but may mislead: control characters (but not line breaks and tabs)
     * and format characters, e.g. the ones that reverse the direction of the text.
     */
    private static String printable(String text) {
        StringBuilder sb = new StringBuilder();
        text.replace("\r\n", "\n").codePoints().forEach(c -> {
            int type = Character.getType(c);
            if (c != '\n' && c != '\t' && (type == Character.CONTROL || type == Character.FORMAT
                    || type == Character.LINE_SEPARATOR || type == Character.PARAGRAPH_SEPARATOR))
                sb.append(String.format("[U+%04X]", c));
            else
                sb.appendCodePoint(c);
        });
        return sb.toString();
    }
}
