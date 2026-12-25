package com.bw.ardenner.ui.invoice;

import com.bw.ardenner.Errors;
import com.bw.ardenner.I18n;
import com.bw.ardenner.Log;
import com.bw.ardenner.Preferences;
import com.bw.ardenner.SafeFile;
import com.bw.ardenner.invoice.BusinessTerms;
import com.bw.ardenner.invoice.CashDiscount;
import com.bw.ardenner.invoice.EInvoice;
import com.bw.ardenner.invoice.InvoiceData;
import com.bw.ardenner.invoice.Party;
import com.bw.ardenner.invoice.PaymentCode;
import com.bw.ardenner.invoicemanager.Business;
import com.bw.ardenner.invoicemanager.Contacts;
import com.bw.ardenner.model.DocumentProxy;
import com.bw.ardenner.toast.ToastType;
import com.bw.ardenner.toast.Toaster;
import com.bw.ardenner.ui.HtmlLabel;
import com.bw.ardenner.ui.LafStyle;
import com.bw.ardenner.ui.UI;
import com.bw.ardenner.ui.WrappingHtmlKit;
import org.apache.pdfbox.pdmodel.PDDocument;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.event.HyperlinkEvent;
import javax.swing.text.DefaultCaret;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The e-invoice of the document, read only: the box "Invoice data" of the Invoice tab. It shows every value of the
 * invoice XML, grouped as in EN 16931 (e.g. "BG-4 SELLER") and named by its business term, the payment code to pay the
 * invoice with the banking app of a phone, and the XML itself. Seller and buyer can be added to the private contacts
 * (see {@link Business#defaultBusiness()}). The XML file is saved in the tab Attachments.<br>
 * The view follows the document, see {@link #documentChanged}. It is built when it is shown, and again only if the
 * invoice of the document changed. An {@link InvoiceFileWindow} shows an XML file with it instead, see
 * {@link #showFile}.
 */
public final class InvoiceView extends JPanel {

    /**
     * The preferred width in character widths. The view is narrow, long values wrap.
     */
    private static final int WIDTH_IN_EM = 40;
    /**
     * The values of these types are numbers, shown in the format of the language.
     */
    private static final Set<String> NUMBERS = Set.of("amount", "unitPrice", "quantity", "percentage", "rate");
    /**
     * Id and name of a business term or group, e.g. "BG-4" and "SELLER" of "BG-4 SELLER".
     */
    private static final Pattern TERM = Pattern.compile("^(B[TG]-\\S+(?: / B[TG]-\\S+)*) (.*)$");
    private static final Pattern BG_NUMBER = Pattern.compile("^BG-(\\d+)\\b");
    /**
     * Elements of the XML that the business terms map to a group whose values are spread over them (BG-13 DELIVERY
     * INFORMATION, BG-19 DIRECT DEBIT): they hold far more than the group, so they are no group here. Their values
     * belong to the invoice as a whole, each still named by its business term.
     */
    private static final Set<String> NO_GROUP = Set.of("SupplyChainTradeTransaction",
            "SupplyChainTradeTransaction/ApplicableHeaderTradeAgreement",
            "SupplyChainTradeTransaction/ApplicableHeaderTradeDelivery",
            "SupplyChainTradeTransaction/ApplicableHeaderTradeSettlement");

    private final Toaster toaster;
    private final Locale locale = I18n.getLocale();
    private final DateTimeFormatter dates = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale);
    private DocumentProxy proxy;
    /**
     * The XML of an invoice that is no document, null for the one of the document.
     */
    private byte[] fileXml;
    private boolean shown;
    /**
     * The view doesn't show the current document: it is read again when it is shown.
     */
    private boolean stale = true;
    /**
     * The invoice XML that is shown, null if none is shown.
     */
    private byte[] shownXml;
    /**
     * The embedded files of the shown invoice (e.g. BG-24 additional supporting documents), by their number in the
     * links of the details.
     */
    private final List<InvoiceData.XmlField> binaries = new ArrayList<>();

    /**
     * @param toaster Shows the results of the actions, e.g. a contact that was added.
     */
    public InvoiceView(Toaster toaster) {
        super(new GridBagLayout());
        this.toaster = toaster;
        showMessage(I18n.t("invoice.state.noDocument"));
    }

    /**
     * The colors of the details are those of the look and feel: they are made again after it changed.
     */
    @Override
    public void updateUI() {
        super.updateUI();
        // Null while the constructor of the panel runs.
        if (binaries != null && shownXml != null) {
            shownXml = null;
            stale = true;
            if (shown)
                SwingUtilities.invokeLater(this::refresh);
        }
    }

    /**
     * The document was loaded, changed or closed. Call it in the event thread.
     */
    public void documentChanged(DocumentProxy proxy) {
        this.proxy = proxy;
        stale = true;
        if (shown)
            refresh();
    }

    /**
     * Shows the invoice of an XML file instead of that of a document.
     */
    void showFile(byte[] xml) {
        fileXml = xml;
        shown = true;
        refresh();
    }

    /**
     * Tells the view if it is visible. The content is made on demand.
     */
    public void setShown(boolean shown) {
        this.shown = shown;
        if (shown && stale)
            refresh();
    }

    /**
     * Reads the invoice of the document or the file and shows it, if it is not the one that is shown.
     */
    private void refresh() {
        stale = false;
        byte[] xml = fileXml;
        if (xml == null) {
            PDDocument document = proxy == null ? null : proxy.getDocument();
            if (document == null) {
                showMessage(I18n.t("invoice.state.noDocument"));
                return;
            }
            try {
                xml = EInvoice.extractXml(document).orElse(null);
            } catch (IOException e) {
                Log.exception(e);
                showMessage(I18n.t("manager.preview.unreadable", Errors.reason(e)));
                return;
            }
        }
        if (xml == null) {
            showMessage(I18n.t("invoice.view.none"));
            return;
        }
        if (Arrays.equals(xml, shownXml))
            return;
        InvoiceData data = null;
        String error = null;
        try {
            data = InvoiceData.fromXml(xml);
        } catch (Exception e) {
            Log.exception(e);
            error = Errors.reason(e);
        }
        removeAll();
        binaries.clear();
        shownXml = xml;
        if (data != null) {
            addRow(createHead(data), 0);
            addRow(createOverview(data), 10);
            addRow(createPaymentCode(data), 14);
            addRow(createDetails(data), 14);
        } else {
            // Without readable data, the XML is all there is.
            addRow(new Text(UI.escapeHtmlKeepLines(I18n.t("manager.preview.unreadable", error)), WIDTH_IN_EM), 0);
        }
        addRow(createXml(xml, data == null), 14);
        if (fileXml == null)
            addRow(hint(I18n.t("invoice.view.export")), 10);
        finish();
    }

    /**
     * Shows a message instead of an invoice, e.g. that the document has none.
     */
    void showMessage(String message) {
        removeAll();
        binaries.clear();
        shownXml = null;
        addRow(new Text(UI.escapeHtmlKeepLines(message), WIDTH_IN_EM), 0);
        finish();
    }

    private void addRow(java.awt.Component c, int top) {
        GridBagConstraints gc = new GridBagConstraints();
        gc.gridx = 0;
        gc.gridy = getComponentCount();
        gc.weightx = 1;
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.anchor = GridBagConstraints.NORTHWEST;
        gc.insets = new Insets(top, 0, 0, 0);
        add(c, gc);
    }

    /**
     * Ends the content with the room that is left, and shows it.
     */
    private void finish() {
        GridBagConstraints gc = new GridBagConstraints();
        gc.gridy = getComponentCount();
        gc.weighty = 1;
        add(new JLabel(), gc);
        revalidate();
        repaint();
    }

    // ---------------------------------------------------------------- overview

    /**
     * The document type with the number, below it the profile.
     */
    private JPanel createHead(InvoiceData d) {
        JPanel head = new JPanel(new GridBagLayout());
        GridBagConstraints gc = new GridBagConstraints();
        gc.gridx = 0;
        gc.gridy = 0;
        gc.gridheight = 2;
        gc.anchor = GridBagConstraints.NORTHWEST;
        gc.insets = new Insets(0, 0, 0, 10);
        head.add(new JLabel(UI.getIcon("invoice")), gc);
        gc.gridheight = 1;
        gc.gridx = 1;
        gc.weightx = 1;
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.insets = new Insets(0, 0, 0, 0);
        String title = InvoiceFormats.documentType(d.documentCode) + (d.number == null ? "" : " " + d.number);
        Text titleText = new Text("<b>" + UI.escapeHtmlKeepLines(title) + "</b>", WIDTH_IN_EM - 4);
        titleText.setFont(titleText.getFont().deriveFont(titleText.getFont().getSize2D() * 1.3f));
        head.add(titleText, gc);
        gc.gridy = 1;
        gc.weighty = 1;
        gc.anchor = GridBagConstraints.SOUTHWEST;
        head.add(caption(I18n.t(fileXml == null ? "invoice.profileLine" : "invoice.profileLine.xml",
                InvoiceFields.profileName(d.profile))), gc);
        return head;
    }

    /**
     * Seller and buyer, each with the button that adds it to the private contacts, dates, the amount due and what it is
     * less a cash discount.
     */
    private JPanel createOverview(InvoiceData d) {
        JPanel panel = new JPanel(new GridBagLayout());
        GridBagConstraints gc = new GridBagConstraints();
        gc.gridy = -1;
        addOverviewRow(panel, gc, I18n.t("invoice.from"), d.seller.fullName(), contactButton(d.seller));
        addOverviewRow(panel, gc, I18n.t("invoice.to"), d.buyer.fullName(), contactButton(d.buyer));
        addOverviewRow(panel, gc, I18n.t("invoice.issueDate"), d.issueDate == null ? null : dates.format(d.issueDate), null);
        addOverviewRow(panel, gc, I18n.t("invoice.dueDate"), d.dueDate == null ? null : dates.format(d.dueDate), null);
        BigDecimal due = d.xmlDue();
        if (due != null) {
            addOverviewRow(panel, gc, I18n.t("invoice.amountDue"),
                    InvoiceFormats.formatAmount(due.toPlainString(), d.currency, locale), null);
            if (due.signum() > 0)
                for (CashDiscount c : d.cashDiscounts())
                    addOverviewRow(panel, gc, I18n.t("invoice.cashDiscount"), c.offer(d.issueDate, InvoiceFormats
                            .formatAmount(due.subtract(c.deduction(due)).toPlainString(), d.currency, locale)), null);
        }
        return panel;
    }

    private void addOverviewRow(JPanel panel, GridBagConstraints gc, String caption, String value, JButton button) {
        if (value == null || value.isBlank())
            return;
        gc.gridy++;
        gc.gridx = 0;
        gc.weightx = 0;
        gc.fill = GridBagConstraints.NONE;
        gc.anchor = GridBagConstraints.NORTHWEST;
        gc.insets = new Insets(3, 0, 3, 12);
        panel.add(caption(caption), gc);
        gc.gridx = 1;
        gc.weightx = 1;
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.insets = new Insets(3, 0, 3, 0);
        panel.add(new Text(UI.escapeHtmlKeepLines(value), 16), gc);
        if (button != null) {
            gc.gridx = 2;
            gc.weightx = 0;
            gc.fill = GridBagConstraints.NONE;
            gc.anchor = GridBagConstraints.NORTHEAST;
            gc.insets = new Insets(0, 8, 0, 0);
            panel.add(button, gc);
        }
    }

    // ---------------------------------------------------------------- private contacts

    /**
     * The button that adds the party to the private contacts, null if it has no name.
     */
    private JButton contactButton(Party party) {
        if (party.fullName() == null)
            return null;
        JButton button = new JButton(I18n.t("invoice.view.addContact"));
        button.setToolTipText(I18n.t("invoice.view.addContact.tip", party.fullName()));
        button.addActionListener(e -> addToPrivateContacts(party));
        return button;
    }

    /**
     * Adds the party to the contacts of the private business. If there is a contact of that name (without label), it
     * is updated with the values the invoice has, after a question; values the invoice doesn't have stay.
     */
    private void addToPrivateContacts(Party party) {
        String name = party.fullName();
        try {
            Business business = Business.defaultBusiness();
            List<Party> contacts = InvoiceData.loadParties(business.contactsFile());
            Party existing = null;
            for (Party c : contacts)
                if (c.sameIdentity(party)) {
                    existing = c;
                    break;
                }
            if (existing != null) {
                List<Party> probe = new ArrayList<>(List.of(existing.copy()));
                Contacts.merge(List.of(party), probe);
                if (probe.get(0).sameData(existing)) {
                    toast(ToastType.INFO, I18n.t("invoice.view.contactSame", UI.escapeHtmlKeepLines(name)));
                    return;
                }
                if (JOptionPane.showConfirmDialog(this, I18n.t("invoice.view.contactUpdate", name),
                        I18n.t("invoice.view.addContact"), JOptionPane.YES_NO_OPTION,
                        JOptionPane.QUESTION_MESSAGE) != JOptionPane.YES_OPTION)
                    return;
                // They may have been changed elsewhere while the question was shown.
                contacts = InvoiceData.loadParties(business.contactsFile());
            }
            Contacts.merge(List.of(party), contacts);
            InvoiceData.saveParties(business.contactsFile(), contacts);
            toast(ToastType.SUCCESS, I18n.t(existing == null ? "invoice.view.contactAdded" : "invoice.view.contactUpdated",
                    UI.escapeHtmlKeepLines(name)));
        } catch (IOException e) {
            Log.exception(e);
            JOptionPane.showMessageDialog(this, I18n.t("invoice.view.contactFailed", name, Errors.reason(e)),
                    I18n.t("invoice.view.addContact"), JOptionPane.ERROR_MESSAGE);
        }
    }

    private void toast(ToastType type, String message) {
        // Without arguments the message is not formatted.
        if (toaster != null)
            toaster.toast(type, 5000, message);
    }

    // ---------------------------------------------------------------- payment code

    /**
     * The payment code (EPC069-12, "GiroCode") of the amount due to the account of the seller, to scan it with the
     * banking app of a phone, and what it contains. Without a code, why there is none.
     */
    private JPanel createPaymentCode(InvoiceData d) {
        PaymentCode.Result result = PaymentCode.of(d, d.xmlDue());
        PaymentCode p = result.code();
        QrCodeView code = new QrCodeView();
        StringBuilder html = new StringBuilder("<b>").append(UI.escapeHtmlKeepLines(I18n.t("invoice.view.paymentCode"))).append("</b><br>");
        if (p == null) {
            html.append(UI.escapeHtmlKeepLines(I18n.t("manager.preview.noCode", result.reason())));
        } else {
            try {
                code.setPayment(p);
                html.append(UI.escapeHtmlKeepLines(I18n.t("manager.preview.scan")));
            } catch (IllegalArgumentException e) {
                html.append(UI.escapeHtmlKeepLines(I18n.t("manager.preview.noCode", Errors.reason(e))));
            }
            html.append("<br>");
            codeLine(html, I18n.t("manager.preview.recipient"), p.name());
            codeLine(html, "IBAN", InvoiceFormats.formatIban(p.iban()));
            codeLine(html, "BIC", p.bic());
            codeLine(html, I18n.t("manager.preview.amount"), p.amount() == null ? null
                    : InvoiceFormats.formatAmount(p.amount().toPlainString(), "EUR", locale));
            codeLine(html, I18n.t("manager.preview.reference"), p.reference().isEmpty() ? p.text() : p.reference());
        }
        JPanel panel = new JPanel(new BorderLayout(12, 0));
        JPanel codeHolder = new JPanel(new BorderLayout());
        codeHolder.add(code, BorderLayout.NORTH);
        panel.add(codeHolder, BorderLayout.WEST);
        panel.add(new Text(html.toString(), WIDTH_IN_EM - 16), BorderLayout.CENTER);
        return panel;
    }

    private static void codeLine(StringBuilder html, String caption, String value) {
        if (value != null && !value.isBlank())
            html.append("<br>").append(UI.escapeHtmlKeepLines(caption)).append(": ").append(UI.escapeHtmlKeepLines(value));
    }

    // ---------------------------------------------------------------- details

    /**
     * A group of values: a business group of EN 16931 (e.g. "BG-4 SELLER"), or the invoice as a whole.
     */
    private static final class Group {
        /**
         * The path of the group in the XML with the indices, empty for the invoice.
         */
        final String path;
        /**
         * Id and name of the group, e.g. "BG-4 SELLER", null for the invoice.
         */
        final String term;
        /**
         * The values ({@link InvoiceData.XmlField}) and groups in it, in the order of the XML.
         */
        final List<Object> items = new ArrayList<>();

        Group(String path, String term) {
            this.path = path;
            this.term = term;
        }
    }

    /**
     * All values of the XML, in their groups. The values that belong to no group come first, then the groups in the
     * order of EN 16931, nested groups inside their group.
     */
    private Text createDetails(InvoiceData d) {
        Group root = new Group("", null);
        Map<String, Group> groups = new HashMap<>();
        for (InvoiceData.XmlField f : d.fileFields()) {
            Group group = root;
            String[] steps = f.path().split("/");
            StringBuilder prefix = new StringBuilder();
            for (int i = 0; i < steps.length - 1; ++i) {
                if (i > 0)
                    prefix.append('/');
                prefix.append(steps[i]);
                String path = prefix.toString();
                String term = BusinessTerms.of(path);
                if (term == null || !term.startsWith("BG-") || NO_GROUP.contains(path.replaceAll("\\[\\d+]", "")))
                    continue;
                Group parent = group;
                group = groups.computeIfAbsent(path, p -> {
                    Group g = new Group(p, term);
                    parent.items.add(g);
                    return g;
                });
            }
            group.items.add(f);
        }

        String muted = hex(UIManager.getColor("Label.disabledForeground"), Color.GRAY);
        StringBuilder html = new StringBuilder("<html><body>");
        // The values of the invoice as a whole, then the groups.
        html.append(heading(I18n.t("invoice.view.general"), null, muted));
        List<Object> values = new ArrayList<>();
        List<Group> topGroups = new ArrayList<>();
        for (Object item : root.items) {
            if (item instanceof Group g)
                topGroups.add(g);
            else
                values.add(item);
        }
        appendItems(html, root, values, muted);
        // The order of the standard: e.g. seller (BG-4) before buyer (BG-7), the lines (BG-25) last. Groups without
        // number (extensions) after them, in the order of the XML.
        topGroups.sort(Comparator.comparingInt(InvoiceView::groupNumber));
        for (Group g : topGroups)
            appendGroup(html, g, muted);
        html.append("</body></html>");

        Text details = new Text(html.toString(), WIDTH_IN_EM);
        details.addHyperlinkListener(e -> {
            if (e.getEventType() == HyperlinkEvent.EventType.ACTIVATED && e.getDescription() != null
                    && e.getDescription().startsWith("save:"))
                saveBinary(Integer.parseInt(e.getDescription().substring(5)));
        });
        return details;
    }

    private static int groupNumber(Group g) {
        Matcher m = BG_NUMBER.matcher(g.term);
        return m.find() ? Integer.parseInt(m.group(1)) : Integer.MAX_VALUE;
    }

    private void appendGroup(StringBuilder html, Group group, String muted) {
        // The number of a group that occurs more than once, e.g. "INVOICE LINE (2)".
        String index = "";
        Matcher m = Pattern.compile("\\[(\\d+)]$").matcher(group.path);
        if (m.find())
            index = " (" + m.group(1) + ")";
        Matcher t = TERM.matcher(group.term);
        String id = t.matches() ? t.group(1) : null;
        String name = t.matches() ? t.group(2) : group.term;
        html.append(heading(name + index, id, muted));
        html.append("<div style='margin-left: 10px'>");
        appendItems(html, group, group.items, muted);
        html.append("</div>");
    }

    /**
     * Appends the values as rows of tables and the groups below each other, in their order.
     */
    private void appendItems(StringBuilder html, Group group, List<Object> items, String muted) {
        boolean inTable = false;
        for (Object item : items) {
            if (item instanceof Group g) {
                if (inTable)
                    html.append("</table>");
                inTable = false;
                appendGroup(html, g, muted);
                continue;
            }
            if (!inTable)
                html.append("<table width='100%' cellspacing='0' cellpadding='2'>");
            inTable = true;
            appendValue(html, group, (InvoiceData.XmlField) item, muted);
        }
        if (inTable)
            html.append("</table>");
    }

    private static String heading(String name, String id, String muted) {
        StringBuilder sb = new StringBuilder("<div style='margin-top: 8px; margin-bottom: 2px'><b>")
                .append(UI.escapeHtmlKeepLines(name)).append("</b>");
        if (id != null)
            sb.append(" <font color='").append(muted).append("'>").append(UI.escapeHtmlKeepLines(id)).append("</font>");
        return sb.append("</div>").toString();
    }

    /**
     * A value as a row: the name of its business term (and its id), or its path below the group if it has none, and
     * the value with its attributes.
     */
    private void appendValue(StringBuilder html, Group group, InvoiceData.XmlField f, String muted) {
        String term = BusinessTerms.of(f.path());
        String caption;
        String id = null;
        if (term == null) {
            String path = group.path.isEmpty() ? f.path() : f.path().substring(group.path.length() + 1);
            caption = path.replace("SupplyChainTradeTransaction/", "").replace("/", " / ");
        } else {
            Matcher t = TERM.matcher(term);
            id = t.matches() ? t.group(1) : null;
            caption = t.matches() ? t.group(2) : term;
        }
        html.append("<tr><td width='45%' valign='top'><font color='").append(muted).append("'>")
                .append(UI.escapeHtmlKeepLines(caption));
        if (id != null)
            html.append(" <font size='-2'>").append(UI.escapeHtmlKeepLines(id)).append("</font>");
        html.append("</font></td><td valign='top'>").append(formatValue(f, id)).append("</td></tr>");
    }

    /**
     * The value for the user as HTML: dates and numbers in the format of the language, codes with their name, the
     * attributes behind it (e.g. the currency of an amount or the scheme of an identifier). An embedded file is shown
     * with its name and size and a link to save it, not as its content.
     */
    private String formatValue(InvoiceData.XmlField f, String ids) {
        String value = f.value() == null ? "" : f.value().trim();
        Map<String, String> attributes = new LinkedHashMap<>(f.attributeMap());
        BusinessTerms.Help help = null;
        if (ids != null)
            help = BusinessTerms.help(ids.split(" / ")[0]);
        String type = help == null ? null : help.type();
        String element = f.path().substring(f.path().lastIndexOf('/') + 1).replaceAll("\\[\\d+]$", "");

        if ("binary".equals(type) || element.equals("AttachmentBinaryObject")) {
            binaries.add(f);
            String file = attributes.remove("filename");
            String mime = attributes.remove("mimeCode");
            int bytes = value.replaceAll("\\s", "").length() * 3 / 4;
            String text = I18n.t("invoice.view.file", file == null ? "-" : file, mime == null ? "-" : mime,
                    NumberFormat.getIntegerInstance(locale).format(bytes));
            return UI.escapeHtmlKeepLines(text) + " <a href='save:" + (binaries.size() - 1) + "'>"
                    + UI.escapeHtmlKeepLines(I18n.t("invoice.view.file.save")) + "</a>" + attributeText(attributes);
        }

        String shown = value;
        // Dates: format 102 is yyyyMMdd. Other formats (e.g. 610 for a month) are shown as they are.
        if ("102".equals(attributes.get("format")) || ("date".equals(type) && !attributes.containsKey("format"))) {
            try {
                shown = LocalDate.parse(value, DateTimeFormatter.BASIC_ISO_DATE).format(dates);
                attributes.remove("format");
            } catch (Exception e) {
                // Shown as it is.
            }
        } else if (type != null && NUMBERS.contains(type) || attributes.containsKey("currencyID")) {
            try {
                BigDecimal number = new BigDecimal(value);
                NumberFormat nf = NumberFormat.getNumberInstance(locale);
                nf.setMinimumFractionDigits(Math.max(0, number.scale()));
                nf.setMaximumFractionDigits(Math.max(0, number.scale()));
                shown = nf.format(number);
                if ("percentage".equals(type))
                    shown += " %";
            } catch (NumberFormatException e) {
                // Shown as it is.
            }
        } else if (element.equals("Indicator") && (value.equals("true") || value.equals("false"))) {
            shown = I18n.t(value.equals("true") ? "common.yes" : "common.no");
        } else if (help != null && !value.isEmpty()) {
            String name = codeName(help, value);
            if (name != null)
                shown = name + " (" + value + ")";
        }
        StringBuilder sb = new StringBuilder(UI.escapeHtmlKeepLines(shown));
        String currency = attributes.remove("currencyID");
        if (currency != null)
            sb.append(' ').append(UI.escapeHtmlKeepLines(currency));
        String unit = attributes.remove("unitCode");
        if (unit != null)
            sb.append(' ').append(UI.escapeHtmlKeepLines(I18n.has("unit." + unit) ? I18n.t("unit." + unit) + " (" + unit + ")" : unit));
        return sb.append(attributeText(attributes)).toString();
    }

    /**
     * The name of a code, e.g. "Invoice" for the document type 380, null if it is not known.
     */
    private static String codeName(BusinessTerms.Help help, String code) {
        if ("BT-3".equals(help.id()) && I18n.has("invoice.type." + code))
            return I18n.t("invoice.type." + code);
        for (BusinessTerms.CodeList list : help.codeLists())
            for (String[] c : list.codes())
                if (c.length > 1 && c[0].equals(code))
                    return c[1];
        return null;
    }

    private static String attributeText(Map<String, String> attributes) {
        StringBuilder sb = new StringBuilder();
        attributes.forEach((name, value) -> sb.append(sb.isEmpty() ? " [" : ", ").append(UI.escapeHtmlKeepLines(name)).append(": ")
                .append(UI.escapeHtmlKeepLines(value)));
        return sb.isEmpty() ? "" : sb.append(']').toString();
    }

    /**
     * Saves an embedded file of the invoice, e.g. a supporting document.
     */
    private void saveBinary(int index) {
        if (index < 0 || index >= binaries.size())
            return;
        InvoiceData.XmlField f = binaries.get(index);
        String name = f.attributeMap().get("filename");
        JFileChooser chooser = new JFileChooser();
        String lastDir = UI.getPref(Preferences.USER_PREF_LAST_PDF_DIR, null);
        if (lastDir != null)
            chooser.setCurrentDirectory(new File(lastDir));
        if (name != null && !name.isBlank())
            chooser.setSelectedFile(new File(chooser.getCurrentDirectory(), new File(name).getName()));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION)
            return;
        File file = chooser.getSelectedFile();
        if (file.exists() && !UI.askOverwrite(this, file.toPath()))
            return;
        try {
            byte[] content = Base64.getMimeDecoder().decode(f.value().trim());
            SafeFile.write(file.toPath(), os -> os.write(content));
            toast(ToastType.SUCCESS, I18n.t("invoice.view.fileSaved", UI.escapeHtmlKeepLines(file.getName())));
        } catch (Exception e) {
            Log.exception(e);
            JOptionPane.showMessageDialog(this, I18n.t("invoice.view.fileFailed", file, Errors.reason(e)),
                    I18n.t("invoice.view.file.save"), JOptionPane.ERROR_MESSAGE);
        }
    }

    // ---------------------------------------------------------------- XML

    /**
     * The XML as it is in the document or the file, behind a button that shows or hides it.
     */
    private JPanel createXml(byte[] xml, boolean expanded) {
        JTextArea area = new JTextArea(InvoiceData.prettyXml(xml));
        area.setEditable(false);
        area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, area.getFont().getSize()));
        area.setCaretPosition(0);
        JScrollPane scroll = new JScrollPane(area);
        int em = getFontMetrics(UIManager.getFont("Label.font")).charWidth('m');
        scroll.setPreferredSize(new Dimension((WIDTH_IN_EM - 4) * em, area.getFontMetrics(area.getFont()).getHeight() * 20));

        JButton toggle = new JButton();
        toggle.setHorizontalAlignment(SwingConstants.LEADING);
        toggle.setBorderPainted(false);
        toggle.setContentAreaFilled(false);
        toggle.setFocusPainted(false);
        toggle.setBorder(BorderFactory.createEmptyBorder(2, 0, 2, 0));
        Runnable update = () -> {
            boolean visible = scroll.isVisible();
            toggle.setText(I18n.t(visible ? "xml.hide" : "xml.show"));
            toggle.setIcon(UIManager.getIcon(visible ? "Tree.expandedIcon" : "Tree.collapsedIcon"));
        };
        toggle.addActionListener(e -> {
            scroll.setVisible(!scroll.isVisible());
            update.run();
            revalidate();
        });
        scroll.setVisible(expanded);
        update.run();

        JPanel panel = new JPanel(new BorderLayout(0, 4));
        panel.add(toggle, BorderLayout.NORTH);
        panel.add(scroll, BorderLayout.CENTER);
        return panel;
    }

    // ---------------------------------------------------------------- helpers

    private static JLabel caption(String text) {
        JLabel l = new JLabel(text);
        LafStyle.foreground(l, "Label.disabledForeground");
        return l;
    }

    private static Text hint(String text) {
        Text t = new Text(UI.escapeHtmlKeepLines(text), WIDTH_IN_EM);
        LafStyle.foreground(t, "Label.disabledForeground");
        return t;
    }

    private static String hex(Color color, Color fallback) {
        Color c = color == null ? fallback : color;
        return String.format("#%06x", c.getRGB() & 0xffffff);
    }

    /**
     * A text that wraps at the width it gets and can be selected and copied. It asks for no more width than the given
     * number of characters, and is as high as its text is at the width it has.
     */
    private static final class Text extends HtmlLabel {

        private final int widthInEm;

        Text(String html, int widthInEm) {
            this.widthInEm = widthInEm;
            // No value is cut off, also none with a long identifier.
            setEditorKitForContentType("text/html", new WrappingHtmlKit());
            // The caret would scroll the tab to the end of the text when it is set.
            if (getCaret() instanceof DefaultCaret caret)
                caret.setUpdatePolicy(DefaultCaret.NEVER_UPDATE);
            setText(html.startsWith("<html>") ? html : "<html>" + html + "</html>");
        }

        @Override
        public Dimension getPreferredSize() {
            // The height for the current width, see BasicTextUI.getPreferredSize.
            Dimension d = super.getPreferredSize();
            int em = getFontMetrics(getFont()).charWidth('m');
            return new Dimension(Math.min(d.width, widthInEm * em), d.height);
        }

        @Override
        public void setBounds(int x, int y, int width, int height) {
            boolean resized = width != getWidth();
            super.setBounds(x, y, width, height);
            // Another width wraps the text differently: its height is asked again.
            if (resized)
                SwingUtilities.invokeLater(this::revalidate);
        }
    }
}
