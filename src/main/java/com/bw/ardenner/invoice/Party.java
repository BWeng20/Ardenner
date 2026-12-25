package com.bw.ardenner.invoice;

import com.bw.ardenner.I18n;
import com.bw.ardenner.template.model.FieldDef;
import com.bw.ardenner.template.model.LayoutImage;
import com.bw.ardenner.template.model.TemplateField;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Function;

/**
 * Seller or buyer of an invoice, sender or recipient of a letter. Text fields are null or blank if not set.<br>
 * The members with {@link TemplateField} are the fields of a party in a template, e.g. "seller.street".
 */
public class Party {
    /**
     * The company, null or blank for a private person: then first and last name are the name, see {@link #fullName()}.
     */
    public String name;
    /**
     * First and last name of the private person, or of the contact person of the company.
     */
    @TemplateField(order = 20)
    public String firstName;
    @TemplateField(order = 30)
    public String lastName;
    /**
     * How the person is addressed, null if not specified. Like title and greeting not part of an invoice.
     */
    public FormOfAddress formOfAddress;
    /**
     * Academic title, e.g. "Dr.".
     */
    @TemplateField(order = 40)
    public String title;
    /**
     * A greeting of its own, e.g. "Liebe Erika,", null for the automatic one, see {@link Salutations}.
     */
    public String greeting;
    /**
     * The language the party wants to be written in: "de" or "en", null if not specified. New letters, payment
     * reminders and invoices to the party start in it. Like the greeting not part of an invoice.
     */
    public String language;

    public enum FormOfAddress {
        FEMALE, MALE, NEUTRAL
    }
    @TemplateField(order = 100)
    public String street;
    @TemplateField(order = 110)
    public String zip;
    @TemplateField(order = 120)
    public String city;
    /**
     * The state, province or another region of the country ("country subdivision", BT-39 and BT-54). Optional.
     */
    @TemplateField(order = 130)
    public String state;
    @TemplateField(order = 140, format = FieldDef.Format.COUNTRY)
    public String country = "DE";
    @TemplateField(order = 170)
    public String vatId;
    @TemplateField(order = 180)
    public String taxId;
    @TemplateField(order = 150)
    public String email;
    /**
     * The customer number, only used for the buyer (its identifier, BT-46).
     */
    @TemplateField(order = 90)
    public String customerId;
    /**
     * Phone of the contact person, only used for the seller. XRechnung requires contact person and phone.
     */
    @TemplateField(order = 160)
    public String phone;
    /**
     * Bank account, only used for the seller (the account the buyer pays to).
     */
    @TemplateField(order = 200, format = FieldDef.Format.IBAN, shortName = true)
    public String iban;
    @TemplateField(order = 210, shortName = true)
    public String bic;
    @TemplateField(order = 190, shortName = true)
    public String accountHolder;

    /**
     * Only for presets of a buyer: default payment terms and days until due. An invoice takes them over if its own
     * values are empty or still those of another buyer, see {@link InvoiceData#applyBuyerPaymentDefaults}. Not part of
     * the invoice.
     */
    public String paymentTerms;
    public Integer paymentDays;

    /**
     * Only for presets of a seller: the {@link com.bw.ardenner.template.TextTemplate}s of the remittance information, the payment terms and the
     * note. They are used for an invoice whose own text is empty, see {@link InvoiceData#templateTexts}.
     */
    public String referenceTemplate;
    public String termsTemplate;
    public String noteTemplate;

    /**
     * Only for presets: in which preset lists of the invoice forms the party is offered.
     */
    public boolean asSeller = true;
    public boolean asBuyer = true;

    /**
     * Only for presets: tells apart several versions of the same party, e.g. "Berlin branch".
     * Not part of the invoice.
     */
    public String label;

    /**
     * Only for the own data of a business: the logo and the signature, printed by the picture fields of a template,
     * e.g. "sender.logo". Null if there is none. Not part of the invoice XML.
     */
    @TemplateField(order = 300, kind = FieldDef.Kind.IMAGE, label = false)
    public LayoutImage logo;
    @TemplateField(order = 310, kind = FieldDef.Kind.IMAGE, label = false)
    public LayoutImage signature;

    /**
     * The values compared by {@link #findBestMatch}, besides the name.
     */
    private static final List<Function<Party, String>> MATCH_FIELDS = List.of(
            p -> p.street, p -> p.zip, p -> p.city, p -> p.state, p -> p.country, p -> p.vatId, p -> p.taxId,
            p -> p.email, p -> p.customerId, p -> p.firstName, p -> p.lastName, p -> p.title, p -> p.greeting,
            p -> p.formOfAddress == null ? null : p.formOfAddress.name(), p -> p.language, p -> p.phone, p -> p.iban, p -> p.bic, p -> p.accountHolder);

    private static String norm(String s) {
        return s == null ? "" : s.replaceAll("\\s+", " ").trim().toLowerCase(Locale.ROOT);
    }

    /**
     * An identifier (VAT ID, IBAN, BIC) without blanks and in capital letters, null if there is none.
     */
    static String compact(String identifier) {
        if (identifier == null)
            return null;
        // Also the special blanks of copied texts.
        String c = identifier.replaceAll("(?U)\\s+", "").toUpperCase(Locale.ROOT);
        return c.isEmpty() ? null : c;
    }

    /**
     * If the VAT ID starts with the code of a country, EL for Greece. An invoice is not valid with another one
     * (BR-CO-9). True if there is no VAT ID.
     */
    boolean hasVatCountry() {
        String id = compact(vatId);
        return id == null || id.startsWith("EL")
                || id.length() > 2 && BusinessTerms.isCode("Country", id.substring(0, 2));
    }

    /**
     * What is wrong with the VAT ID, null if nothing is or there is none.
     */
    public String vatIdProblem() {
        String id = compact(vatId);
        if (!hasVatCountry())
            return I18n.t("party.vatId.country", vatId.trim());
        return id != null && id.startsWith("DE") && !id.matches("DE[0-9]{9}")
                ? I18n.t("party.vatId.german", vatId.trim()) : null;
    }

    /**
     * What is wrong with the IBAN, null if nothing is or there is none. An invoice is valid with a wrong one, but the
     * buyer can't pay to it.
     */
    public String ibanProblem() {
        String i = compact(iban);
        return i == null || PaymentCode.isIban(i) ? null : I18n.t("paymentCode.iban", iban.trim());
    }

    /**
     * What is wrong with the BIC, null if nothing is or there is none.
     */
    public String bicProblem() {
        String b = compact(bic);
        return b == null || PaymentCode.isBic(b) ? null : I18n.t("paymentCode.bic", bic.trim());
    }

    /**
     * What is wrong with the e-mail address, null if nothing is or there is none.
     */
    public String emailProblem() {
        return email == null || email.isBlank() || email.trim().matches("[^\\s@]+@[^\\s@]+") ? null
                : I18n.t("party.email.wrong", email.trim());
    }

    /**
     * @return First and last name of the person, null if neither is set.
     */
    @TemplateField(order = 80)
    public String contactName() {
        String first = firstName == null ? "" : firstName.trim();
        String last = lastName == null ? "" : lastName.trim();
        String both = (first + " " + last).trim();
        return both.isEmpty() ? null : both;
    }

    /**
     * Sets first and last name from one text: the last word is the last name. Also reads the "contactName" of presets
     * and letters stored by earlier versions.
     */
    @JsonProperty("contactName")
    public void setContactName(String text) {
        String t = text == null ? "" : text.trim();
        int space = t.lastIndexOf(' ');
        firstName = space < 0 ? null : t.substring(0, space).trim();
        lastName = t.isEmpty() ? null : t.substring(space + 1);
    }

    /**
     * @return The name of the party: the company, or the person if there is no company. Null if there is neither.
     */
    @TemplateField(name = "name", order = 10, shortName = true)
    public String fullName() {
        return name == null || name.isBlank() ? contactName() : name.trim();
    }

    /**
     * @return The greeting line of a letter, see {@link Salutations#greeting}.
     */
    @TemplateField(order = 60)
    public String greeting(Locale language) {
        return Salutations.greeting(this, language);
    }

    /**
     * @return "Frau", "Herr" and the like, see {@link Salutations#honorific}.
     */
    @TemplateField(order = 50)
    public String honorific(Locale language) {
        return Salutations.honorific(this, language);
    }

    /**
     * @return The form of address, for words that depend on it: <code>{recipient.gender:Liebe|Lieber|Hallo}</code>.
     */
    @TemplateField(order = 70)
    public FormOfAddress gender() {
        return formOfAddress;
    }

    /**
     * Same name, ignoring case and surrounding blanks. Blank names are never the same.
     */
    public static boolean sameName(String a, String b) {
        return a != null && b != null && !a.isBlank() && a.trim().equalsIgnoreCase(b.trim());
    }

    /**
     * Same name and same label (ignoring case): the preset is the same entry.
     */
    public boolean sameIdentity(Party o) {
        return o != null && sameName(fullName(), o.fullName()) && norm(label).equals(norm(o.label));
    }

    /**
     * Name with the label, e.g. "ACME - Berlin branch". Empty if there is no name.
     */
    public String displayName() {
        String n = fullName() == null ? "" : fullName();
        return label == null || label.isBlank() ? n : n + " - " + label.trim();
    }

    /**
     * Finds the preset that fits the party best: the one with the same name and the most equal values.
     * Empty values never count as equal.
     * Ties are decided by fewer differing values, then by presets offered for the role, then by the order.
     *
     * @param role Preferred role, may be null.
     * @return The preset, null if no preset has the name of the probe.
     */
    public static Party findBestMatch(List<Party> presets, Party probe, Role role) {
        if (probe == null)
            return null;
        Party best = null;
        int bestEqual = -1;
        int bestDiff = 0;
        boolean bestRole = false;
        for (Party p : presets) {
            if (!sameName(p.fullName(), probe.fullName()))
                continue;
            int equal = 0;
            int diff = 0;
            for (Function<Party, String> f : MATCH_FIELDS) {
                String a = norm(f.apply(p)).replace(" ", "");
                String b = norm(f.apply(probe)).replace(" ", "");
                if (a.isEmpty() || b.isEmpty())
                    continue;
                if (a.equals(b))
                    equal++;
                else
                    diff++;
            }
            boolean roleOk = role != null && p.hasRole(role);
            boolean better = best == null || equal > bestEqual
                    || (equal == bestEqual && (diff < bestDiff || (diff == bestDiff && roleOk && !bestRole)));
            if (better) {
                best = p;
                bestEqual = equal;
                bestDiff = diff;
                bestRole = roleOk;
            }
        }
        return best;
    }

    /**
     * Checks if the preset is offered for this role.
     */
    public boolean hasRole(Role role) {
        return role == Role.SELLER ? asSeller : asBuyer;
    }

    public void setRole(Role role, boolean enabled) {
        if (role == Role.SELLER)
            asSeller = enabled;
        else
            asBuyer = enabled;
    }

    /**
     * Copies all values of the other party into this one.
     */
    public void copyFrom(Party o) {
        asSeller = o.asSeller;
        asBuyer = o.asBuyer;
        label = o.label;
        name = o.name;
        street = o.street;
        zip = o.zip;
        city = o.city;
        state = o.state;
        country = o.country;
        vatId = o.vatId;
        taxId = o.taxId;
        email = o.email;
        customerId = o.customerId;
        firstName = o.firstName;
        lastName = o.lastName;
        copySalutation(o);
        phone = o.phone;
        iban = o.iban;
        bic = o.bic;
        accountHolder = o.accountHolder;
        paymentTerms = o.paymentTerms;
        paymentDays = o.paymentDays;
        copyTemplates(o);
    }

    /**
     * Copies only form of address, title, greeting and language of the other party into this one.
     */
    public void copySalutation(Party o) {
        formOfAddress = o.formOfAddress;
        title = o.title;
        greeting = o.greeting;
        language = o.language;
    }

    /**
     * @return The {@link #language} as locale, null if it isn't set.
     */
    public Locale locale() {
        return "en".equals(language) ? Locale.ENGLISH : "de".equals(language) ? Locale.GERMAN : null;
    }

    /**
     * Copies the values a seller or buyer of an invoice has into this one, e.g. to save the party of an invoice into
     * the business: name, salutation and address, VAT ID and e-mail; for a seller also tax number, phone and bank
     * account, for a buyer the customer number. Label, roles, payment defaults and text templates stay.
     */
    public void copyDetailsFrom(Party o, Role role) {
        name = o.name;
        firstName = o.firstName;
        lastName = o.lastName;
        copySalutation(o);
        street = o.street;
        zip = o.zip;
        city = o.city;
        state = o.state;
        country = o.country;
        vatId = o.vatId;
        email = o.email;
        if (role == Role.SELLER) {
            taxId = o.taxId;
            phone = o.phone;
            iban = o.iban;
            bic = o.bic;
            accountHolder = o.accountHolder;
        } else {
            customerId = o.customerId;
        }
    }

    /**
     * True if {@link #copyDetailsFrom} would change nothing.
     */
    public boolean sameDetails(Party o, Role role) {
        Party merged = copy();
        merged.copyDetailsFrom(o, role);
        return merged.sameData(this);
    }

    /**
     * Copies only what a seller has in the business and not in an invoice into this one: the text templates, the logo
     * and the signature.
     */
    public void copyTemplates(Party o) {
        referenceTemplate = o.referenceTemplate;
        termsTemplate = o.termsTemplate;
        noteTemplate = o.noteTemplate;
        logo = o.logo;
        signature = o.signature;
    }

    /**
     * Checks if all values are the same as in the other party. Null and blank are different.
     */
    public boolean sameData(Party o) {
        return o != null && asSeller == o.asSeller && asBuyer == o.asBuyer
                && Objects.equals(label, o.label) && Objects.equals(name, o.name)
                && Objects.equals(paymentTerms, o.paymentTerms) && Objects.equals(paymentDays, o.paymentDays)
                && Objects.equals(referenceTemplate, o.referenceTemplate)
                && Objects.equals(termsTemplate, o.termsTemplate) && Objects.equals(noteTemplate, o.noteTemplate)
                && sameImage(logo, o.logo) && sameImage(signature, o.signature)
                && MATCH_FIELDS.stream().allMatch(f -> Objects.equals(f.apply(this), f.apply(o)));
    }

    private static boolean sameImage(LayoutImage a, LayoutImage b) {
        return a == b || (a != null && b != null && Objects.equals(a.format(), b.format())
                && java.util.Arrays.equals(a.data(), b.data()));
    }

    public Party copy() {
        Party p = new Party();
        p.copyFrom(this);
        return p;
    }
}
