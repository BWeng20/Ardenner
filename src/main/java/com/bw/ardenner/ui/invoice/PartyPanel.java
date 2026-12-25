package com.bw.ardenner.ui.invoice;

import java.util.Locale;
import java.awt.Component;
import javax.swing.JList;
import javax.swing.JComboBox;
import javax.swing.DefaultListCellRenderer;
import com.bw.ardenner.DocumentTypes;
import com.bw.ardenner.Errors;
import com.bw.ardenner.I18n;
import com.bw.ardenner.invoice.InvoiceData;
import com.bw.ardenner.invoice.Party;
import com.bw.ardenner.invoice.SampleInvoice;
import com.bw.ardenner.template.TextTemplate;
import com.bw.ardenner.ui.LafStyle;
import com.bw.ardenner.ui.template.FieldMenu;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.AbstractDocument;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.DocumentFilter;
import javax.swing.text.JTextComponent;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Edits the data of a seller or buyer. Changes are written directly into the party.<br>
 * Used by the invoice wizard, the letter, the business wizard and the party settings.
 */
public class PartyPanel extends FormPanel {

    /**
     * @param field     The component with the text.
     * @param component The component in the form: the field, or a {@link LinesField} around it.
     * @param group    Field group the profile of the invoice must support, null if every profile has the field.
     * @param template True if the value is a {@link TextTemplate}.
     */
    private record Binding(JTextComponent field, JComponent component, InvoiceData.Field group, String toolTip,
                           Function<Party, String> getter, BiConsumer<Party, String> setter, boolean template) {
    }

    private final List<Binding> bindings = new ArrayList<>();
    private final JComboBox<Party.FormOfAddress> addressBox = new JComboBox<>(new Party.FormOfAddress[]{
            null, Party.FormOfAddress.FEMALE, Party.FormOfAddress.MALE, Party.FormOfAddress.NEUTRAL});
    /**
     * The language the party wants to be written in, null if not specified. Not for the own data of a seller.
     */
    private final JComboBox<Locale> languageBox = new JComboBox<>(new Locale[]{null, Locale.GERMAN, Locale.ENGLISH});
    private final JTextField nameField;
    private final JTextField vatIdField;
    private final JTextField emailField;
    /**
     * Only of a seller.
     */
    private JTextField ibanField;
    private JTextField bicField;
    private JTextField labelField;
    private Party party;
    private Party baseline;
    private Runnable onChange;
    private boolean updating;
    private Predicate<InvoiceData.Field> supported = f -> true;

    /**
     * @param seller        True for a seller: with tax number, contact and bank account.
     * @param headerCaption Caption of the header row.
     * @param header        Optional component shown in the first row, e.g. the chooser of the parties of a business.
     */
    public PartyPanel(boolean seller, String headerCaption, JComponent header) {
        this(seller, headerCaption, header, false);
    }

    /**
     * @param withLabel True to show the label of a preset, which tells apart versions of the same party.
     */
    PartyPanel(boolean seller, String headerCaption, JComponent header, boolean withLabel) {
        // The parties of the business may be customers too.
        boolean withLanguage = !seller || withLabel;
        if (header != null)
            row(headerCaption, header);
        if (withLabel) {
            labelField = field(null, 14, I18n.t("party.label.tip"),
                    p -> p.label, (p, v) -> p.label = v);
            row(I18n.t("party.label"), labelField);
        }
        InvoiceData.Field address = seller ? InvoiceData.Field.SELLER_ADDRESS : InvoiceData.Field.BUYER_DETAILS;
        InvoiceData.Field details = seller ? null : InvoiceData.Field.BUYER_DETAILS;
        InvoiceData.Field email = seller ? InvoiceData.Field.SELLER_EMAIL : InvoiceData.Field.BUYER_DETAILS;

        // Business terms of the specification for the help: seller / buyer. The e-mail address is written as
        // electronic address and as e-mail of the contact.
        nameField = field(null, 14, I18n.t("party.company.tip"), p -> p.name, (p, v) -> p.name = v, seller ? "BT-27" : "BT-44");
        row(I18n.t("party.company"), nameField);
        addressBox.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected,
                                                          boolean cellHasFocus) {
                String key = value == null ? "none" : ((Party.FormOfAddress) value).name().toLowerCase(Locale.ROOT);
                return super.getListCellRendererComponent(list, I18n.t("party.formOfAddress." + key), index,
                        isSelected, cellHasFocus);
            }
        });
        addressBox.addActionListener(e -> {
            if (updating || party == null)
                return;
            party.formOfAddress = (Party.FormOfAddress) addressBox.getSelectedItem();
            markAddress();
            if (onChange != null)
                onChange.run();
        });
        row(I18n.t("party.formOfAddress"), addressBox,
                I18n.t("party.personTitle"), field(null, 10, null, p -> p.title, (p, v) -> p.title = v));
        String person = seller ? "BT-41" : "BT-56";
        row(I18n.t("party.firstName"), field(null, 10, null, p -> p.firstName, (p, v) -> p.firstName = v, person),
                I18n.t("party.lastName"), field(null, 10, null, p -> p.lastName, (p, v) -> p.lastName = v, person));
        JTextField greeting = field(null, 14, I18n.t("party.greeting.tip"), p -> p.greeting, (p, v) -> p.greeting = v);
        if (withLanguage) {
            languageBox.setRenderer(new DefaultListCellRenderer() {
                @Override
                public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected,
                                                              boolean cellHasFocus) {
                    String text = value == null ? I18n.t("party.language.none")
                            : ((Locale) value).getDisplayLanguage(I18n.getLocale());
                    return super.getListCellRendererComponent(list, text, index, isSelected, cellHasFocus);
                }
            });
            languageBox.setToolTipText(I18n.t("party.language.tip"));
            languageBox.addActionListener(e -> {
                if (updating || party == null)
                    return;
                Locale l = (Locale) languageBox.getSelectedItem();
                party.language = l == null ? null : l.getLanguage();
                markAddress();
                if (onChange != null)
                    onChange.run();
            });
            row(I18n.t("party.greeting"), greeting, I18n.t("party.language"), languageBox);
        } else {
            row(I18n.t("party.greeting"), greeting);
        }
        row(I18n.t("party.street"), field(address, 14, null, p -> p.street, (p, v) -> p.street = v, seller ? "BT-35" : "BT-50"));
        row(I18n.t("party.postcode"), field(address, 6, null, p -> p.zip, (p, v) -> p.zip = v, seller ? "BT-38" : "BT-53"),
                I18n.t("party.city"), field(address, 10, null, p -> p.city, (p, v) -> p.city = v, seller ? "BT-37" : "BT-52"));
        // As wide as the country below: in the same column, the other one is empty.
        row(I18n.t("party.state"), field(address, 3, I18n.t("party.state.tip"), p -> p.state, (p, v) -> p.state = v,
                seller ? "BT-39" : "BT-54"), "", new JLabel());
        vatIdField = field(details, 10, null, p -> p.vatId, (p, v) -> p.vatId = v, seller ? "BT-31" : "BT-48");
        row(I18n.t("party.country"), field(details, 3, I18n.t("party.country.tip"), p -> p.country, (p, v) -> p.country = v,
                        seller ? "BT-40" : "BT-55"),
                I18n.t("party.vatId"), vatIdField);
        emailField = seller ? field(email, 10, null, p -> p.email, (p, v) -> p.email = v, "BT-34", "BT-43")
                : field(email, 14, null, p -> p.email, (p, v) -> p.email = v, "BT-49", "BT-58");
        if (seller) {
            row(I18n.t("party.taxNumber"), field(null, 10, I18n.t("party.taxNumber.tip"),
                            p -> p.taxId, (p, v) -> p.taxId = v, "BT-32"),
                    I18n.t("party.email"), emailField);
            row(I18n.t("party.phone"), field(InvoiceData.Field.SELLER_CONTACT, 10, null, p -> p.phone, (p, v) -> p.phone = v, "BT-42"),
                    "", new JLabel());
            section(I18n.t("party.bankAccount"));
            ibanField = field(InvoiceData.Field.BANK_ACCOUNT, 14, null,
                    p -> p.iban == null ? null : InvoiceFormats.formatIban(p.iban), (p, v) -> p.iban = v, "BT-84");
            bicField = field(InvoiceData.Field.ACCOUNT_DETAILS, 8, null, p -> p.bic, (p, v) -> p.bic = v, "BT-86");
            row("IBAN", ibanField, I18n.t("party.bic"), bicField);
            row(I18n.t("party.accountHolder"), field(InvoiceData.Field.ACCOUNT_DETAILS, 14, null,
                    p -> p.accountHolder, (p, v) -> p.accountHolder = v, "BT-85"));
        } else {
            row(I18n.t("party.email"), emailField);
            row(I18n.t("print.label.customerId"), customerId(), "", new JLabel());
        }
        if (withLabel) {
            addTemplates();
            section(I18n.t("party.paymentAsBuyer"));
            row(I18n.t("print.label.customerId"), customerId(), "", new JLabel());
            LinesField terms = new LinesField(14);
            bind(new Binding(terms.area(), terms, null, I18n.t("party.terms.tip"), p -> p.paymentTerms,
                    (p, v) -> p.paymentTerms = v, false));
            row(I18n.t("party.terms"), terms);
            JTextField days = field(null, 6, I18n.t("party.daysUntilDue.tip"),
                    p -> p.paymentDays == null ? null : String.valueOf(p.paymentDays), (p, v) -> p.paymentDays = parseDays(v));
            ((AbstractDocument) days.getDocument()).setDocumentFilter(new DaysFilter());
            row(I18n.t("party.daysUntilDue"), days);
        }
        setParty(null);
    }

    private JTextField customerId() {
        return field(InvoiceData.Field.BUYER_DETAILS, 3, null, p -> p.customerId, (p, v) -> p.customerId = v, "BT-46");
    }

    /**
     * Adds the text templates of a seller, and below them an example of the one that is edited (or its error).
     */
    private void addTemplates() {
        section(I18n.t("party.templates"));
        InvoiceData sample = SampleInvoice.create(3);
        sample.totals();
        // The text comes from the user: never as HTML.
        JLabel example = new JLabel(" ");
        example.putClientProperty("html.disable", Boolean.TRUE);
        LafStyle.foreground(example, "Label.disabledForeground");
        // A long text doesn't make the form wider.
        example.setPreferredSize(new Dimension(10, example.getPreferredSize().height));
        // The reference is for the bank, it has one line.
        JTextField reference = new JTextField(14);
        LinesField terms = new LinesField(14);
        LinesField note = new LinesField(14);
        templateRow("paymentCode.text", new Binding(reference, reference, null, I18n.t("party.templates.tip"),
                p -> p.referenceTemplate, (p, v) -> p.referenceTemplate = v, true), sample, example);
        templateRow("party.terms", new Binding(terms.area(), terms, null, I18n.t("party.templates.tip"),
                p -> p.termsTemplate, (p, v) -> p.termsTemplate = v, true), sample, example);
        templateRow("invoice.field.note", new Binding(note.area(), note, null, I18n.t("party.templates.tip"),
                p -> p.noteTemplate, (p, v) -> p.noteTemplate = v, true), sample, example);
        row("", example);
    }

    private void templateRow(String caption, Binding b, InvoiceData sample, JLabel example) {
        bind(b);
        JTextComponent f = b.field;
        f.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                showExample(b, sample, example);
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                showExample(b, sample, example);
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                showExample(b, sample, example);
            }
        });
        f.addFocusListener(new FocusAdapter() {
            @Override
            public void focusGained(FocusEvent e) {
                showExample(b, sample, example);
            }
        });
        JButton insert = new JButton(I18n.t("template.text.insert"));
        insert.setToolTipText(I18n.t("template.text.insert.tip"));
        insert.setFocusable(false);
        insert.addActionListener(e -> {
            if (f.isEnabled())
                FieldMenu.create(f, InvoiceData.templateFields().keySet(), DocumentTypes.INVOICE.fields()).show(insert, 0, insert.getHeight());
        });
        JPanel panel = new JPanel(new BorderLayout(6, 0));
        panel.add(b.component, BorderLayout.CENTER);
        // It doesn't grow with the lines of the text.
        JPanel button = new JPanel(new BorderLayout());
        button.add(insert, BorderLayout.NORTH);
        panel.add(button, BorderLayout.EAST);
        row(I18n.t(caption), panel);
    }

    /**
     * Shows the text of a template for a made-up invoice, or the error of the template. Not while the fields are
     * filled: the last one would be shown.
     */
    private void showExample(Binding b, InvoiceData sample, JLabel example) {
        String error = templateError(b);
        String template = b.field.getText();
        example.setText(updating || template.isBlank() ? " "
                : error != null ? error : I18n.t("party.templates.example", sample.fill(template).replace("\n", " | ")));
        example.setToolTipText(null);
        mark(b);
    }

    /**
     * @return What is wrong with a template, null if nothing is or the field is none.
     */
    private String templateError(Binding b) {
        if (!b.template || b.field.getText().isBlank())
            return null;
        try {
            TextTemplate.parse(b.field.getText(), InvoiceData.templateFields());
            return null;
        } catch (IllegalArgumentException e) {
            return Errors.reason(e);
        }
    }

    /**
     * @return The number of days, null if the text is no number from 0 to 9999.
     */
    private static Integer parseDays(String text) {
        String t = text == null ? "" : text.trim();
        return t.matches("\\d{1,4}") ? Integer.valueOf(t) : null;
    }

    /**
     * Takes only the digits of a number from 0 to 9999: a party can't store anything else, it would be lost.
     */
    private static final class DaysFilter extends DocumentFilter {
        @Override
        public void insertString(FilterBypass fb, int offset, String text, AttributeSet attributes) throws BadLocationException {
            replace(fb, offset, 0, text, attributes);
        }

        @Override
        public void replace(FilterBypass fb, int offset, int length, String text, AttributeSet attributes) throws BadLocationException {
            String digits = text == null ? "" : text.trim();
            if (digits.matches("\\d*") && fb.getDocument().getLength() - length + digits.length() <= 4)
                super.replace(fb, offset, length, digits, attributes);
        }
    }

    /**
     * Called after each change by the user.
     */
    public void setOnChange(Runnable onChange) {
        this.onChange = onChange;
    }

    JTextField getNameField() {
        return nameField;
    }

    /**
     * The label field, null if the panel was created without one.
     */
    JTextField getLabelField() {
        return labelField;
    }

    /**
     * Disables the fields the profile of the invoice doesn't have. Their values are kept, but not written.
     */
    void setSupported(Predicate<InvoiceData.Field> supported) {
        this.supported = supported;
        updateEnabled();
    }

    /**
     * Shows and edits this party. Null clears and disables the fields.
     */
    public void setParty(Party party) {
        this.party = party;
        reload();
    }

    /**
     * The values to compare with: fields that differ get marked. Null marks nothing.
     */
    void setBaseline(Party baseline) {
        this.baseline = baseline;
        bindings.forEach(this::mark);
        markAddress();
    }

    /**
     * Marks form of address and language if they differ from the baseline.
     */
    private void markAddress() {
        Outline.apply(addressBox, false,
                party != null && baseline != null && party.formOfAddress != baseline.formOfAddress);
        Outline.apply(languageBox, false,
                party != null && baseline != null && !Objects.equals(party.language, baseline.language));
    }

    /**
     * Marks a field if its value is wrong or modified. The tool tip says what is wrong.
     */
    private void mark(Binding b) {
        boolean modified = party != null && baseline != null
                && !Outline.same(b.getter.apply(party), b.getter.apply(baseline));
        boolean ok = b.group == null || supported.test(b.group);
        String problem = ok ? problem(b) : null;
        Outline.apply(b.component, problem != null, modified);
        b.component.setToolTipText(!ok ? I18n.t("party.notInProfile") : problem != null ? problem : b.toolTip);
    }

    /**
     * What is wrong with the value of a field, null if nothing is known.
     */
    private String problem(Binding b) {
        if (party == null)
            return null;
        if (b.field == vatIdField)
            return party.vatIdProblem();
        if (b.field == emailField)
            return party.emailProblem();
        if (b.field == ibanField)
            return party.ibanProblem();
        if (b.field == bicField)
            return party.bicProblem();
        return templateError(b);
    }

    /**
     * Shows the values of the party again, e.g. after it was changed from outside.
     */
    public void reload() {
        updating = true;
        try {
            for (Binding b : bindings) {
                String v = party == null ? null : b.getter.apply(party);
                b.field.setText(v == null ? "" : v);
                b.field.setCaretPosition(0);
            }
            addressBox.setSelectedItem(party == null ? null : party.formOfAddress);
            languageBox.setSelectedItem(party == null ? null : party.locale());
        } finally {
            updating = false;
        }
        markAddress();
        updateEnabled();
    }

    private void updateEnabled() {
        addressBox.setEnabled(party != null);
        languageBox.setEnabled(party != null);
        for (Binding b : bindings) {
            boolean ok = b.group == null || supported.test(b.group);
            b.component.setEnabled(party != null && ok);
            mark(b);
        }
    }

    /**
     * @param ids Business terms of the value, their help is added to the tool tip.
     */
    private JTextField field(InvoiceData.Field group, int columns, String toolTip, Function<Party, String> getter,
                             BiConsumer<Party, String> setter, String... ids) {
        JTextField f = new JTextField(columns);
        TermHelp.setTerms(f, ids);
        bind(new Binding(f, f, group, TermHelp.combine(toolTip, ids), getter, setter, false));
        return f;
    }

    private void bind(Binding b) {
        bindings.add(b);
        b.field.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                changed(b);
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                changed(b);
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                changed(b);
            }
        });
    }

    private void changed(Binding b) {
        if (updating || party == null)
            return;
        String v = b.field.getText();
        b.setter.accept(party, v.isBlank() ? null : v);
        mark(b);
        if (onChange != null)
            onChange.run();
    }
}
