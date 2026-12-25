package com.bw.ardenner.ui.invoice;

import com.bw.ardenner.I18n;
import com.bw.ardenner.NumberInput;
import com.bw.ardenner.invoice.Discount;
import com.bw.ardenner.invoice.InvoiceData;
import com.bw.ardenner.invoice.Party;
import com.bw.ardenner.invoice.Role;
import com.bw.ardenner.invoice.ZeroVat;
import com.bw.ardenner.invoicemanager.Business;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.JTextComponent;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The fields of one invoice, bound to its {@link InvoiceData}: each method creates one field (e.g. {@link #number()}),
 * which shows the value of the data and writes changes back. The steps of the E-Invoice wizard arrange them.<br>
 * The fields are handled together: they are filled again after the data was changed elsewhere ({@link #reload()}), and
 * enabled or disabled for the profile of the invoice ({@link #updateForProfile()}).
 */
final class InvoiceFields {

    private static final Map<String, String> DOCUMENT_TYPES = new LinkedHashMap<>();
    private static final Map<String, String> PROFILES = new LinkedHashMap<>();

    static {
        DOCUMENT_TYPES.put(InvoiceData.TYPE_INVOICE, "invoice.type.380");
        DOCUMENT_TYPES.put(InvoiceData.TYPE_CREDIT_NOTE, "invoice.type.381");
        // All profiles, from the smallest to the largest. It is up to the user to know which ones are legal.
        PROFILES.put(InvoiceData.PROFILE_MINIMUM, "invoice.profile.minimum");
        PROFILES.put(InvoiceData.PROFILE_BASIC_WL, "invoice.profile.basicwl");
        PROFILES.put(InvoiceData.PROFILE_BASIC, "invoice.profile.basic");
        PROFILES.put(InvoiceData.PROFILE_EN16931, "invoice.profile.en16931");
        PROFILES.put(InvoiceData.PROFILE_EXTENDED, "invoice.profile.extended");
        PROFILES.put(InvoiceData.PROFILE_XRECHNUNG, "invoice.profile.xrechnung");
    }

    private final InvoiceData data;
    final Locale locale = Locale.getDefault();
    /**
     * Called after the user changed a value.
     */
    private final Runnable onChange;

    /**
     * Fields with input that can't be parsed, with the reason.
     */
    private final Map<JComponent, String> invalid = new LinkedHashMap<>();
    /**
     * Fill the fields again from the data, see {@link #reload()}.
     */
    private final List<Runnable> reloaders = new ArrayList<>();
    private final List<PartyPanel> partyPanels = new ArrayList<>();
    private final List<PartyChooser> presetChoosers = new ArrayList<>();
    /**
     * Enable or disable the fields the profile of the invoice has or not, see {@link #restrict}.
     */
    private final List<Runnable> profileUpdaters = new ArrayList<>();
    private boolean reloading;
    private PartyChooser buyerPresets;
    /**
     * It may change with the issue date. Null if the field wasn't made.
     */
    private DateField dueDateField;

    /**
     * The business sellers and buyers come from, null if there is none.
     */
    private final Business business;

    /**
     * @param data     The invoice.
     * @param business The business sellers and buyers come from (its identities and contacts), null if there is none.
     * @param onChange Called after the user changed a value of a field.
     */
    InvoiceFields(InvoiceData data, Business business, Runnable onChange) {
        this.data = data;
        this.business = business;
        this.onChange = onChange;
    }

    InvoiceData data() {
        return data;
    }

    /**
     * Tells the owner that the user changed a value.
     */
    void changed() {
        onChange.run();
    }

    /**
     * The fields whose input can't be used, e.g. a date that can't be parsed, with the reason.
     */
    Map<JComponent, String> invalidInput() {
        return invalid;
    }

    // ---------------------------------------------------------------- the fields

    /**
     * The type of the document (invoice, credit note, BT-3).
     */
    JComboBox<String> documentType() {
        // Type codes; another code of an existing invoice is added as own entry.
        JComboBox<String> type = codeCombo(DOCUMENT_TYPES, () -> data.documentCode, v -> {
            data.documentCode = v;
            updateDueDate();
        }, code -> I18n.t("invoice.type.other", code));
        TermHelp.apply(type, "BT-3");
        return type;
    }

    /**
     * The profile (guideline, BT-24).
     */
    JComboBox<String> profile() {
        JComboBox<String> profile = codeCombo(PROFILES, () -> data.profile, v -> {
            data.profile = v;
            // The profile before may have none.
            updateDueDate();
        }, InvoiceFields::otherProfileName);
        profile.setToolTipText(I18n.t("invoice.profile.tip"));
        // The help of the specification follows the own tool tip; restrict() keeps it.
        TermHelp.apply(profile, "BT-24");
        return profile;
    }

    /**
     * The invoice number (BT-1). It has at most 20 characters (it is the reference of the payment).
     */
    JTextField number() {
        return TermHelp.apply(text(() -> data.number, 16, v -> data.number = v), "BT-1");
    }

    JTextField currency() {
        return TermHelp.apply(text(() -> data.currency, 4, v -> data.currency = v), "BT-5");
    }

    DateField issueDate() {
        return TermHelp.apply(date(() -> data.issueDate, v -> {
            data.issueDate = v;
            updateDueDate();
        }, I18n.t("invoice.issueDate")), "BT-2");
    }

    /**
     * Called when something was changed that the due date depends on.
     */
    private void updateDueDate() {
        if (data.updateDueDate())
            showDueDate();
    }

    /**
     * Only the due date: the user is typing in another field.
     */
    private void showDueDate() {
        if (dueDateField == null)
            return;
        reloading = true;
        try {
            dueDateField.setDate(data.dueDate);
            invalid.remove(dueDateField);
        } finally {
            reloading = false;
        }
    }

    DateField deliveryDate() {
        return restrict(TermHelp.apply(date(() -> data.deliveryDate, v -> data.deliveryDate = v,
                I18n.t("invoice.field.deliveryDate")), "BT-72"), InvoiceData.Field.DELIVERY_DATE);
    }

    DateField periodStart() {
        return restrict(TermHelp.apply(date(() -> data.periodStart, v -> data.periodStart = v,
                I18n.t("invoice.field.periodStart")), "BT-73"), InvoiceData.Field.PERIOD);
    }

    DateField periodEnd() {
        return restrict(TermHelp.apply(date(() -> data.periodEnd, v -> data.periodEnd = v,
                I18n.t("invoice.field.periodEnd")), "BT-74"), InvoiceData.Field.PERIOD);
    }

    /**
     * The reference of the buyer (BT-10), the Leitweg-ID with XRechnung.
     */
    JTextField buyerReference() {
        JTextField reference = text(() -> data.buyerReference, 14, v -> data.buyerReference = v);
        reference.setToolTipText(I18n.t("invoice.field.buyerReference.tip"));
        return TermHelp.apply(reference, "BT-10");
    }

    LinesField note() {
        LinesField note = lines(() -> data.note, v -> {
            data.note = v;
            emptied(v, InvoiceData.TemplateText.NOTE);
        });
        profileUpdaters.add(() -> note.setPlaceholder(data.noteText()));
        return restrict(TermHelp.apply(note, "BT-22"), InvoiceData.Field.NOTE);
    }

    /**
     * Why the items with 0 % have no VAT, one choice for all of them (their category, BT-151).
     */
    JComboBox<ZeroVat> zeroVat() {
        JComboBox<ZeroVat> reason = new JComboBox<>();
        reason.addItem(null);
        for (ZeroVat z : ZeroVat.values())
            reason.addItem(z);
        reason.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected, boolean cellHasFocus) {
                String text = value != null ? ((ZeroVat) value).label()
                        : I18n.t(data.hasDifferentZeroVat() ? "zeroVat.different" : "zeroVat.none");
                return super.getListCellRendererComponent(list, text, index, isSelected, cellHasFocus);
            }
        });
        reloaders.add(() -> reason.setSelectedItem(data.zeroVat));
        reason.addActionListener(e -> {
            if (!reloading)
                chooseZeroVat((ZeroVat) reason.getSelectedItem());
        });
        reason.setToolTipText(I18n.t("invoice.field.zeroVat.tip"));
        return restrict(TermHelp.apply(reason, "BT-151"), InvoiceData.Field.VAT_EXEMPTION);
    }

    private void chooseZeroVat(ZeroVat reason) {
        data.chooseZeroVat(reason);
        // An item the user hasn't filled yet has the rate of the program.
        for (InvoiceData.Line l : data.lines)
            if ((l.name == null || l.name.isBlank()) && l.price == null)
                l.vatPercent = ItemsPanel.usualRate(data);
        reload();
        updateForProfile();
        changed();
    }

    /**
     * The text of the reason (BT-120). An empty field shows the usual text of the {@link #zeroVat() choice}.
     */
    LinesField vatExemptionReason() {
        LinesField exemption = lines(() -> data.vatExemptionReason, v -> data.vatExemptionReason = v);
        exemption.setToolTipText(I18n.t("invoice.field.exemption.tip"));
        profileUpdaters.add(() -> {
            // A rate of 0 % is no exemption, it has no text.
            exemption.setEnabled(data.supports(InvoiceData.Field.VAT_EXEMPTION) && data.zeroVat != null
                    && data.zeroVat != ZeroVat.ZERO_RATED);
            exemption.setPlaceholder(data.vatExemptionText());
        });
        return TermHelp.apply(exemption, "BT-120");
    }

    /**
     * The discount on the whole invoice: a number, and if it is a percentage or an amount.
     */
    JComponent discount() {
        JTextField number = new JTextField(6);
        number.setHorizontalAlignment(SwingConstants.RIGHT);
        JComboBox<Boolean> percent = new JComboBox<>(new Boolean[]{true, false});
        percent.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected, boolean cellHasFocus) {
                String currency = data.currency == null ? "" : data.currency.trim().toUpperCase(Locale.ROOT);
                return super.getListCellRendererComponent(list, Boolean.TRUE.equals(value) ? "%" : currency, index, isSelected, cellHasFocus);
            }
        });
        reloaders.add(() -> {
            BigDecimal value = data.discount.percent != null ? data.discount.percent : data.discount.amount;
            if (value != null)
                percent.setSelectedItem(data.discount.percent != null);
            showNumber(number, value, data.discount.amount != null ? 2 : 0);
        });
        Runnable read = () -> {
            if (reloading)
                return;
            BigDecimal value = readNumber(number, I18n.t("invoice.discount"));
            boolean inPercent = Boolean.TRUE.equals(percent.getSelectedItem());
            data.discount.percent = inPercent ? value : null;
            data.discount.amount = inPercent ? null : value;
            changed();
        };
        onChange(number, () -> {
            // "10 %" says it, too.
            if (number.getText().contains("%"))
                percent.setSelectedItem(true);
            read.run();
        });
        percent.addActionListener(e -> read.run());
        number.setToolTipText(I18n.t("invoice.discount.tip"));
        TermHelp.apply(number, "BT-94", "BT-92");
        JPanel panel = new JPanel(new BorderLayout(4, 0));
        panel.add(number, BorderLayout.CENTER);
        panel.add(percent, BorderLayout.EAST);
        return panel;
    }

    /**
     * Why there is a discount on the whole invoice (BT-97).
     */
    JTextField discountReason() {
        JTextField reason = text(() -> data.discount.reason, 16, v -> data.discount.reason = v);
        reason.putClientProperty("JTextField.placeholderText", Discount.usualReason());
        return TermHelp.apply(reason, "BT-97", "BT-98");
    }

    DateField dueDate() {
        dueDateField = restrict(TermHelp.apply(date(() -> data.dueDate, v -> data.dueDate = v,
                I18n.t("invoice.dueDate")), "BT-9"), InvoiceData.Field.PAYMENT);
        return dueDateField;
    }

    LinesField paymentTerms() {
        LinesField terms = lines(() -> data.paymentTerms, v -> {
            data.paymentTerms = v;
            emptied(v, InvoiceData.TemplateText.TERMS);
        });
        profileUpdaters.add(() -> terms.setPlaceholder(data.termsWithoutCashDiscount()));
        return restrict(TermHelp.apply(terms, "BT-20"), InvoiceData.Field.PAYMENT);
    }

    /**
     * What the buyer may deduct for paying early: the percentage and the days. It is a line of the payment terms.
     */
    JComponent cashDiscount() {
        JTextField percent = new JTextField(5);
        JTextField days = new JTextField(4);
        for (JTextField f : List.of(percent, days)) {
            f.setHorizontalAlignment(SwingConstants.RIGHT);
            f.setToolTipText(I18n.t("invoice.cashDiscount.tip"));
            restrict(f, InvoiceData.Field.PAYMENT);
        }
        reloaders.add(() -> {
            showNumber(percent, data.cashDiscountPercent, 0);
            showNumber(days, data.cashDiscountDays == null ? null : BigDecimal.valueOf(data.cashDiscountDays), 0);
        });
        onChange(percent, () -> {
            if (reloading)
                return;
            data.cashDiscountPercent = readNumber(percent, I18n.t("invoice.cashDiscount"));
            changed();
        });
        onChange(days, () -> {
            if (reloading)
                return;
            BigDecimal value = readNumber(days, I18n.t("invoice.cashDiscount"));
            // Parts of days are as wrong as none: the check of the invoice tells it.
            data.cashDiscountDays = value == null ? null : value.remainder(BigDecimal.ONE).signum() == 0
                    && value.compareTo(BigDecimal.valueOf(9999)) <= 0 ? value.intValue() : 0;
            changed();
        });
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 0));
        // The row starts where the other fields do.
        panel.setBorder(BorderFactory.createEmptyBorder(0, -6, 0, 0));
        panel.add(percent);
        panel.add(new JLabel(I18n.t("invoice.cashDiscount.within")));
        panel.add(days);
        panel.add(new JLabel(I18n.t("invoice.cashDiscount.days")));
        return panel;
    }

    /**
     * The remittance information (BT-83). Without one the template of the seller or the invoice number is used.
     */
    JTextField paymentReference() {
        JTextField reference = text(() -> data.paymentReference, 14, v -> {
            data.paymentReference = v;
            emptied(v, InvoiceData.TemplateText.REFERENCE);
        });
        // In an empty field: which text is used instead, e.g. of a template of the seller.
        profileUpdaters.add(() -> reference.putClientProperty("JTextField.placeholderText", data.remittance()));
        reference.setToolTipText(I18n.t("invoice.field.paymentReference.tip"));
        return restrict(TermHelp.apply(reference, "BT-83"), InvoiceData.Field.PAYMENT);
    }

    /**
     * Called when the user changed a text. If it is empty now, the template of the seller is used for it, also if the
     * invoice was read.
     */
    private void emptied(String text, InvoiceData.TemplateText which) {
        if (text.isBlank())
            data.templateTexts.add(which);
    }

    /**
     * Seller or buyer data with the party chooser in the first row.
     * Choosing a party copies its values into the invoice.
     */
    PartyPanel party(Role role) {
        Party party = role == Role.SELLER ? data.seller : data.buyer;
        PartyPanel[] panel = new PartyPanel[1];
        PartyChooser chooser = new PartyChooser(role, business, party, () -> {
            panel[0].reload();
            // The user wants this seller: its templates are used, also if the invoice was read.
            if (role == Role.SELLER) {
                data.templateTexts.addAll(List.of(InvoiceData.TemplateText.values()));
                updateDueDate();
            }
            // A buyer may bring payment terms, they replace empty ones and those of the buyer before.
            if (role == Role.BUYER && data.applyBuyerPaymentDefaults())
                reload();
            changed();
        });
        panel[0] = new PartyPanel(role == Role.SELLER, I18n.t("party.fromBusiness"), chooser);
        panel[0].setParty(party);
        panel[0].setOnChange(() -> {
            chooser.updateSave();
            changed();
        });
        partyPanels.add(panel[0]);
        presetChoosers.add(chooser);
        profileUpdaters.add(() -> panel[0].setSupported(data::supports));
        if (role == Role.BUYER)
            buyerPresets = chooser;
        if (role == Role.SELLER) {
            // An invoice that doesn't use them is not changed.
            chooser.setOnTemplates(() -> {
                if (!data.templateTexts.isEmpty())
                    changed();
            });
        }
        return panel[0];
    }

    /**
     * Name of a profile (guideline id, BT-24), e.g. "EN 16931 (Comfort)". Unknown guideline ids are shown as they are.
     */
    static String profileName(String guidelineId) {
        String key = guidelineId == null ? null : PROFILES.get(guidelineId.trim());
        return key != null ? I18n.t(key) : guidelineId == null ? "" : otherProfileName(guidelineId);
    }

    /**
     * Name of a profile that is not in the list of the wizard but is known, e.g. "Basic" for the id of another version of
     * the standard ("urn:cen.eu:en16931:2017#compliant#urn:zugferd.de:2p1:basic"), "XRechnung 2.3" or
     * "Peppol BIS Billing 3.0". Unknown guideline ids are shown as they are.
     */
    static String otherProfileName(String guidelineId) {
        String id = guidelineId.trim();
        // The last part of the id: "urn:factur-x.eu:1p0:minimum" is "minimum".
        String part = id.substring(Math.max(id.lastIndexOf(':'), id.lastIndexOf('#')) + 1);
        // "...:kosit:xrechnung_3.0", "...:kosit:extension:xrechnung_3.0" or "...:kosit:xrechnung:cvd_0.9"
        if (id.contains(":kosit:") && part.contains("_"))
            return "XRechnung " + (id.contains(":extension:") ? "Extension " : part.startsWith("cvd_") ? "CVD " : "")
                    + part.substring(part.indexOf('_') + 1);
        if (id.contains(":peppol.eu:2017:poacc:billing:"))
            return "Peppol BIS Billing " + part;
        String name = InvoiceFormats.profileName(part);
        // An unknown part is returned as it is.
        return name.equals(part) ? I18n.t("invoice.profile.other", guidelineId) : name;
    }

    // ---------------------------------------------------------------- all fields

    /**
     * Shows the data again in all fields, e.g. after it was changed in the tab "All fields".
     */
    void reload() {
        reloading = true;
        try {
            reloaders.forEach(Runnable::run);
            partyPanels.forEach(PartyPanel::reload);
        } finally {
            reloading = false;
        }
        presetChoosers.forEach(PartyChooser::updateSave);
    }

    /**
     * Selects in the preset choosers the presets that fit seller and buyer. Used after the invoice was replaced (an
     * imported XML, a change in the tab "All fields"); editing the fields of a party never changes the selection.
     */
    void selectMatchingPresets() {
        presetChoosers.forEach(PartyChooser::selectMatching);
    }

    /**
     * Uses the days until due of the preset that fits the buyer, else those of the business. Only for a new invoice
     * that was started from an XML: an invoice that is edited is not changed. Call it after
     * {@link #selectMatchingPresets()}.
     */
    void useMatchingBuyer() {
        if (data.useBuyerPreset(buyerPresets == null ? null : buyerPresets.getSelected()))
            showDueDate();
    }

    /**
     * Enables the fields the profile of the invoice has and disables the others.
     */
    void updateForProfile() {
        profileUpdaters.forEach(Runnable::run);
    }

    // ---------------------------------------------------------------- building blocks

    /**
     * Combo box for a code with readable names. A code of the invoice that is not in the list
     * (e.g. another profile) is added, so it is kept unless the user chooses another one.
     *
     * @param unknownName Name for a code that is not in the list.
     */
    private JComboBox<String> codeCombo(Map<String, String> names, Supplier<String> getter, Consumer<String> setter,
                                        java.util.function.Function<String, String> unknownName) {
        JComboBox<String> combo = new JComboBox<>();
        combo.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected, boolean cellHasFocus) {
                String code = (String) value;
                String text = code == null ? "" : names.containsKey(code) ? I18n.t(names.get(code)) : unknownName.apply(code);
                return super.getListCellRendererComponent(list, text, index, isSelected, cellHasFocus);
            }
        });
        reloaders.add(() -> {
            String code = getter.get();
            combo.removeAllItems();
            names.keySet().forEach(combo::addItem);
            if (code != null && !names.containsKey(code))
                combo.addItem(code);
            combo.setSelectedItem(code == null ? names.keySet().iterator().next() : code);
        });
        combo.addActionListener(e -> {
            if (reloading || combo.getSelectedItem() == null)
                return;
            setter.accept((String) combo.getSelectedItem());
            changed();
        });
        return combo;
    }

    /**
     * Disables the field if the profile of the invoice doesn't have it, see {@link InvoiceData#supports}.
     *
     * @return The field.
     */
    private <T extends JComponent> T restrict(T field, InvoiceData.Field group) {
        String toolTip = field.getToolTipText();
        profileUpdaters.add(() -> {
            boolean ok = data.supports(group);
            field.setEnabled(ok);
            field.setToolTipText(ok ? toolTip : I18n.t("party.notInProfile"));
        });
        return field;
    }

    private JTextField text(Supplier<String> getter, int columns, Consumer<String> setter) {
        JTextField f = new JTextField(columns);
        connect(f, getter, setter);
        return f;
    }

    /**
     * A field for a text that can have several lines. A normal one would replace the line breaks by blanks.
     */
    private LinesField lines(Supplier<String> getter, Consumer<String> setter) {
        LinesField f = new LinesField(14);
        connect(f.area(), getter, setter);
        return f;
    }

    private void connect(JTextComponent f, Supplier<String> getter, Consumer<String> setter) {
        reloaders.add(() -> {
            String v = getter.get();
            f.setText(v == null ? "" : v);
            f.setCaretPosition(0);
        });
        onChange(f, () -> {
            if (reloading)
                return;
            setter.accept(f.getText());
            changed();
        });
    }

    private void showNumber(JTextField field, BigDecimal value, int minFraction) {
        field.setText(value == null ? "" : ItemsPanel.formatDecimal(value, minFraction, locale));
        invalid.remove(field);
        Outline.apply(field, false, false);
    }

    /**
     * Reads the number of a field, a "%" is ignored. The field is marked if it has none that can be used.
     *
     * @return Null if the field is empty, or if its text is no number.
     */
    private BigDecimal readNumber(JTextField field, String caption) {
        BigDecimal value = null;
        invalid.remove(field);
        try {
            value = NumberInput.parse(field.getText().replace("%", ""), locale);
        } catch (NumberFormatException e) {
            invalid.put(field, I18n.t("invoice.field.invalidNumber", caption, field.getText().trim(),
                    ItemsPanel.formatDecimal(new BigDecimal("2.5"), 0, locale)));
        }
        Outline.apply(field, invalid.containsKey(field), false);
        return value;
    }

    private DateField date(Supplier<LocalDate> getter, Consumer<LocalDate> setter, String caption) {
        DateField f = new DateField(locale);
        reloaders.add(() -> {
            f.setDate(getter.get());
            invalid.remove(f);
        });
        f.addChangeListener(() -> {
            if (reloading) {
                return;
            }
            if (f.isInputValid()) {
                invalid.remove(f);
            } else {
                invalid.put(f, I18n.t("invoice.field.invalidDate", caption, DateField.pattern(locale)));
            }
            setter.accept(f.getDate());
            changed();
        });
        return f;
    }

    static void onChange(JTextComponent f, Runnable r) {
        f.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                r.run();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                r.run();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                r.run();
            }
        });
    }
}
