package com.bw.ardenner.invoicemanager;

import com.bw.ardenner.I18n;
import com.bw.ardenner.invoice.InvoiceEntry;
import com.bw.ardenner.invoice.InvoiceStatus;
import com.bw.ardenner.invoice.Party;
import com.bw.ardenner.invoice.PartyPresets;
import com.bw.ardenner.invoice.Role;
import com.bw.ardenner.invoice.Salutations;
import com.bw.ardenner.template.TextTemplate;
import com.bw.ardenner.template.model.FieldDef;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The texts a business sends invoices and letters with by e-mail, in one language. A business has them in each of
 * {@link ReminderLevel#LANGUAGES}.
 *
 * @param subject    The subject of an e-mail with an invoice, with the fields of {@link #INVOICE_FIELDS}. An e-mail with
 *                   a letter has the subject of the letter.
 * @param text       The text of an e-mail with an invoice, with the same fields.
 * @param letterText The text of an e-mail with a letter, with the fields of {@link #LETTER_FIELDS}.
 */
public record EmailTexts(String subject, String text, String letterText) {

    /**
     * The fields of the e-mails with an invoice and of those with a letter, see {@link TextTemplate}.
     */
    public static final Map<String, FieldDef.Format> INVOICE_FIELDS = new LinkedHashMap<>();
    public static final Map<String, FieldDef.Format> LETTER_FIELDS = new LinkedHashMap<>();

    static {
        for (Map<String, FieldDef.Format> fields : List.of(INVOICE_FIELDS, LETTER_FIELDS)) {
            fields.put("greeting", FieldDef.Format.TEXT);
            fields.put("business", FieldDef.Format.TEXT);
        }
        INVOICE_FIELDS.put("invoice", FieldDef.Format.TEXT);
        INVOICE_FIELDS.put("invoiceDate", FieldDef.Format.DATE);
        INVOICE_FIELDS.put("dueDate", FieldDef.Format.DATE);
        INVOICE_FIELDS.put("gross", FieldDef.Format.AMOUNT);
        INVOICE_FIELDS.put("open", FieldDef.Format.AMOUNT);
        LETTER_FIELDS.put("subject", FieldDef.Format.TEXT);
        LETTER_FIELDS.put("date", FieldDef.Format.DATE);
        for (Map<String, FieldDef.Format> fields : List.of(INVOICE_FIELDS, LETTER_FIELDS))
            for (String id : List.of("sender", "sender.contact", "sender.phone", "sender.email"))
                fields.put(id, FieldDef.Format.TEXT);
    }

    private static final Pattern GREETING_COMMA = Pattern.compile("\\{greeting}\\s*,");

    /**
     * Something wrong in a text.
     *
     * @param part    The part of the text as it is in the e-mail, too, e.g. an unknown field; null for none.
     * @param message For the user.
     */
    public record Finding(String part, String message) {
    }

    /**
     * The texts a new business has.
     */
    public static EmailTexts defaults(Locale language) {
        return new EmailTexts(I18n.t(language, "email.default.subject"), I18n.t(language, "email.default.text"),
                I18n.t(language, "email.default.letterText"));
    }

    /**
     * Puts the changes the user made in texts into those there are now: another program may have changed them
     * meanwhile. A text the user didn't change is as it is now.
     *
     * @param before The texts as they were before the user changed them.
     */
    public static EmailTexts merge(EmailTexts before, EmailTexts mine, EmailTexts now) {
        return new EmailTexts(mine.subject.equals(before.subject) ? now.subject : mine.subject,
                mine.text.equals(before.text) ? now.text : mine.text,
                mine.letterText.equals(before.letterText) ? now.letterText : mine.letterText);
    }

    /**
     * What is wrong with the subject and the text for invoices.
     */
    public List<Finding> checkInvoice() {
        List<Finding> findings = new ArrayList<>();
        if (subject.isBlank())
            findings.add(new Finding(null, I18n.t("email.check.noSubject")));
        if (text.isBlank())
            findings.add(new Finding(null, I18n.t("email.check.noText")));
        check(subject, INVOICE_FIELDS, "email.check.letterOnly", findings);
        check(text, INVOICE_FIELDS, "email.check.letterOnly", findings);
        return findings;
    }

    /**
     * What is wrong with the text for letters.
     */
    public List<Finding> checkLetter() {
        List<Finding> findings = new ArrayList<>();
        if (letterText.isBlank())
            findings.add(new Finding(null, I18n.t("email.check.noText")));
        check(letterText, LETTER_FIELDS, "email.check.invoiceOnly", findings);
        return findings;
    }

    /**
     * Finds the errors of the template, and a second comma after the greeting.
     *
     * @param otherOnly The key of the message for a field that only the other kind of e-mail has.
     */
    private static void check(String template, Map<String, FieldDef.Format> fields, String otherOnly,
                              List<Finding> findings) {
        List<TextTemplate.ParseError> errors = new ArrayList<>();
        TextTemplate.parse(template, fields, errors);
        for (TextTemplate.ParseError e : errors) {
            String message = e.message();
            String id = e.unknownField();
            if (id != null) {
                String field = "{" + id + "}";
                message = I18n.t(INVOICE_FIELDS.containsKey(id) || LETTER_FIELDS.containsKey(id) ? otherOnly
                        : "email.check.unknown", field);
                for (String f : fields.keySet())
                    if (f.equalsIgnoreCase(id))
                        message = I18n.t("email.check.spelling", field, "{" + f + "}");
            }
            Finding finding = new Finding(e.part(), message);
            if (!findings.contains(finding))
                findings.add(finding);
        }
        if (GREETING_COMMA.matcher(template).find())
            findings.add(new Finding(",,", I18n.t("email.check.comma")));
    }

    /**
     * The texts filled with made-up values, as an example.
     *
     * @param business The name of the business.
     */
    public EmailTexts example(String business, Locale language) {
        Party customer = new Party();
        customer.formOfAddress = Party.FormOfAddress.FEMALE;
        customer.firstName = "Erika";
        customer.lastName = "Muster";
        LocalDate today = LocalDate.now();
        BigDecimal gross = new BigDecimal("119.00");
        InvoiceEntry invoice = new InvoiceEntry(null, "TEST-1", "380", null, today, today.plusDays(14), business,
                customer.fullName(), null, new BigDecimal("100.00"), new BigDecimal("19.00"), gross, null, "EUR", null);
        InvoiceStatus status = new InvoiceStatus(InvoiceStatus.State.OPEN, BigDecimal.ZERO, BigDecimal.ZERO, gross,
                invoice.dueDate(), null, 0, null, false);
        String greeting = Salutations.greeting(customer, language);
        Party sender = new Party();
        sender.name = business;
        sender.firstName = "Rita";
        sender.lastName = "Beispiel";
        sender.phone = "030 123456";
        sender.email = "rita@example.org";
        return new EmailTexts(fill(subject, invoice, status, greeting, business, sender, language),
                fill(text, invoice, status, greeting, business, sender, language),
                fillLetter(letterText, I18n.t(language, "email.example.letterSubject"), today, greeting, business,
                        sender, language));
    }

    /**
     * The sender for the e-mail of a document: as in the document, with the contact person, phone and e-mail that are
     * missing there (a small profile of an invoice has none) from the own data of the business.
     *
     * @param sender The seller of the invoice or the sender of the letter; not changed.
     * @param own    The own data of the business; the entry with the name of the sender is taken.
     */
    public static Party sender(Party sender, List<Party> own) {
        Party result = sender.copy();
        Party entry = PartyPresets.find(own, sender, Role.SELLER);
        if (entry == null)
            return result;
        if (result.contactName() == null) {
            result.firstName = entry.firstName;
            result.lastName = entry.lastName;
        }
        if (result.phone == null || result.phone.isBlank())
            result.phone = entry.phone;
        if (result.email == null || result.email.isBlank())
            result.email = entry.email;
        return result;
    }

    /**
     * Puts the values of an invoice into the subject or the text.
     *
     * @param status   For the due date and the open amount, null if unknown.
     * @param greeting The greeting line of the customer, see com.bw.ardenner.invoice.Salutations.
     * @param sender   See {@link #sender}.
     * @param language The format of dates and amounts.
     */
    public static String fill(String template, InvoiceEntry invoice, InvoiceStatus status, String greeting,
                              String business, Party sender, Locale language) {
        String currency = invoice.currency() == null ? "" : " " + invoice.currency();
        LocalDate due = status == null ? null : status.due();
        BigDecimal open = status == null ? null : status.open();
        Map<String, String> values = values(greeting, business, sender);
        values.put("invoice", invoice.number());
        values.put("invoiceDate", date(invoice.issueDate(), language));
        values.put("dueDate", date(due, language));
        values.put("gross", amount(invoice.gross(), currency, language));
        values.put("open", amount(open, currency, language));
        Map<String, LocalDate> dates = new HashMap<>();
        dates.put("invoiceDate", invoice.issueDate());
        dates.put("dueDate", due);
        Map<String, BigDecimal> amounts = new HashMap<>();
        amounts.put("gross", invoice.gross());
        amounts.put("open", open);
        return fill(template, INVOICE_FIELDS, values, dates, amounts, language);
    }

    /**
     * Puts the values of a letter into its text.
     */
    public static String fillLetter(String template, String subject, LocalDate date, String greeting, String business,
                                    Party sender, Locale language) {
        Map<String, String> values = values(greeting, business, sender);
        values.put("subject", subject);
        values.put("date", date(date, language));
        Map<String, LocalDate> dates = new HashMap<>();
        dates.put("date", date);
        return fill(template, LETTER_FIELDS, values, dates, Map.of(), language);
    }

    /**
     * Wrong parts, e.g. unknown fields, stay as they are.
     */
    private static String fill(String template, Map<String, FieldDef.Format> fields, Map<String, String> values,
                               Map<String, LocalDate> dates, Map<String, BigDecimal> amounts, Locale language) {
        return TextTemplate.parse(template, fields, new ArrayList<>()).fill(values, dates, amounts, language);
    }

    /**
     * The values both kinds of e-mails have.
     */
    private static Map<String, String> values(String greeting, String business, Party sender) {
        Map<String, String> values = new HashMap<>();
        values.put("greeting", greeting);
        values.put("business", business);
        values.put("sender", value(sender.fullName()));
        values.put("sender.contact", value(sender.contactName()));
        values.put("sender.phone", value(sender.phone));
        values.put("sender.email", value(sender.email));
        return values;
    }

    private static String value(String s) {
        return s == null ? "" : s.trim();
    }

    private static String date(LocalDate date, Locale language) {
        return date == null ? ""
                : DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(language).format(date);
    }

    private static String amount(BigDecimal value, String currency, Locale language) {
        if (value == null)
            return "";
        NumberFormat f = NumberFormat.getNumberInstance(language);
        f.setMinimumFractionDigits(2);
        f.setMaximumFractionDigits(2);
        return f.format(value) + currency;
    }
}
