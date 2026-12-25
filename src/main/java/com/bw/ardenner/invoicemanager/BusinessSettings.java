package com.bw.ardenner.invoicemanager;

import com.bw.ardenner.I18n;
import com.bw.ardenner.PdfStandardProfile;
import com.bw.ardenner.invoice.InvoiceEntry;
import com.bw.ardenner.invoice.Party;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The settings of a business, as they are in its {@link Business#SETTINGS_FILE}. The own identities are in the same
 * file, but aren't part of them.<br>
 * The business in use only lets its settings be read. They are changed in a draft: {@link Business#edit} makes one,
 * anything in it may be changed, and {@link Business#save} writes it. Only then the business uses the new settings. If
 * something fails before, the draft is dropped, and there is nothing to restore.
 */
public final class BusinessSettings {

    public static final int DEFAULT_PAYMENT_DAYS = 14;
    public static final String DEFAULT_INVOICE_PATTERN = "RE-{YYYY}-{NNNN}";
    public static final String DEFAULT_CUSTOMER_PATTERN = "K-{NNNN}";

    /**
     * The counter of a number pattern: as many digits as there are N, e.g. {NNNN} gives 0007.
     */
    private static final Pattern COUNTER = Pattern.compile("\\{(N+)}");

    /**
     * The name of the business.
     */
    public String name;
    /**
     * The pattern of the invoice numbers, see {@link #format}.
     */
    public String invoicePattern = DEFAULT_INVOICE_PATTERN;
    /**
     * The last invoice number given, per year. If the pattern has no year, there is only the key 0: the numbers
     * don't start again each year.
     */
    public final TreeMap<Integer, Integer> lastInvoiceNumbers = new TreeMap<>();
    /**
     * The pattern of the customer numbers, see {@link #format}. They never start again.
     */
    public String customerPattern = DEFAULT_CUSTOMER_PATTERN;
    public int lastCustomerNumber;
    /**
     * The name of the identity (seller) of the last invoice, null at first.
     */
    public String lastSeller;
    /**
     * For invoices without due date: the days after the issue date until they are due.
     */
    public int paymentDays = DEFAULT_PAYMENT_DAYS;
    /**
     * The levels of payment reminders, see {@link ReminderLevel}. A business without them in its settings has
     * {@link ReminderLevel#defaults()}.
     */
    public List<ReminderLevel> reminderLevels = ReminderLevel.defaults();
    /**
     * The interest on overdue amounts, percent per year, for {@code {interest}} in payment reminders. Null if the
     * business charges none.
     */
    public BigDecimal interestRate;

    /**
     * PDF Profile for new letters
     */
    public PdfStandardProfile letterPdfStandard = PdfStandardProfile.PDFA_3U;
    /**
     * True to open e-mails with a mail link, e.g. for webmail: it can't attach the PDF, that is on the clipboard then.
     * Else the mail program opens them as a file with the PDF attached, see {@link EmailFile}.
     */
    public boolean emailLink;

    /**
     * The texts of e-mails with an invoice or a letter, see {@link #emailTexts}.
     */
    public EmailTexts emailGerman = EmailTexts.defaults(Locale.GERMAN);
    public EmailTexts emailEnglish = EmailTexts.defaults(Locale.ENGLISH);

    /**
     * True if the business pays the VAT when the payments are received (taxation on receipts, "Ist-Versteuerung"),
     * false when it is invoiced (taxation on accrual, "Soll-Versteuerung", the usual one).
     */
    public boolean vatOnReceipts;

    /**
     * How signatures are checked in the business, see {@link Business#trust()}: the root certificates of Java (true) or
     * of the operating system (false), the EU Trusted Lists in addition, revocation checked online. Each is null if the
     * business does as the program does (the default).
     */
    public Boolean javaRoots;
    public Boolean euTrustedLists;
    public Boolean onlineRevocation;

    /**
     * An invoice that is written again and again, e.g. every month.
     *
     * @param invoice The number of the invoice the next one is copied from.
     * @param months  The months between two invoices.
     * @param next    When the next one is due.
     */
    public record Recurring(String invoice, int months, LocalDate next) {

        /**
         * If both are about the same next invoice.
         */
        public boolean isSameInvoice(Recurring other) {
            return invoice.equals(other.invoice) && next.equals(other.next);
        }
    }

    /**
     * The invoices that are written again and again.
     */
    public final List<Recurring> recurring = new ArrayList<>();

    /**
     * The texts of e-mails in the language; English for English, German for any other.
     */
    public EmailTexts emailTexts(Locale language) {
        return "en".equals(language.getLanguage()) ? emailEnglish : emailGerman;
    }

    /**
     * Takes the settings of another business, e.g. for a second business that works the same way: the number
     * patterns, the payment days, the reminder levels with their texts, the interest, the VAT taxation, the PDF
     * standard of letters, the texts of e-mails and how they are opened, and how signatures are checked. Not the name,
     * the counters, the identities, the own certificates or anything of the invoices.
     */
    public void copyFrom(Business source) {
        invoicePattern = source.invoicePattern();
        customerPattern = source.customerPattern();
        paymentDays = source.paymentDays();
        reminderLevels = source.reminderLevels();
        interestRate = source.interestRate();
        vatOnReceipts = source.vatOnReceipts();
        letterPdfStandard = source.letterPdfStandard();
        emailLink = source.emailLink();
        emailGerman = source.emailTexts(Locale.GERMAN);
        emailEnglish = source.emailTexts(Locale.ENGLISH);
        javaRoots = source.javaRoots();
        euTrustedLists = source.euTrustedLists();
        onlineRevocation = source.onlineRevocation();
    }

    // ---------------------------------------------------------------- recurring invoices

    /**
     * Notes that the next invoice of a recurring one was written: it is due again after its months.
     */
    public void recurringWritten(String invoice) {
        for (int i = 0; i < recurring.size(); ++i) {
            Recurring r = recurring.get(i);
            if (r.invoice().equals(invoice)) {
                LocalDate next = r.next();
                LocalDate today = LocalDate.now();
                do
                    next = next.plusMonths(r.months());
                while (!next.isAfter(today));
                recurring.set(i, new Recurring(r.invoice(), r.months(), next));
            }
        }
    }

    /**
     * The invoice is written again after the months, the first time on the date; 0 months: no more.
     */
    public void setRecurring(String invoice, int months, LocalDate next) {
        recurring.removeIf(r -> r.invoice().equals(invoice));
        if (months > 0)
            recurring.add(new Recurring(invoice, months, next));
    }

    /**
     * The recurring invoice of that number, null if it isn't one.
     */
    public Recurring recurringOf(String invoice) {
        for (Recurring r : recurring)
            if (r.invoice().equals(invoice))
                return r;
        return null;
    }

    // ---------------------------------------------------------------- numbers

    /**
     * True if the pattern has a counter, e.g. {NNNN}.
     */
    public static boolean isValidPattern(String pattern) {
        return pattern != null && COUNTER.matcher(pattern).find();
    }

    private static boolean hasYear(String pattern) {
        return pattern.contains("{YYYY}") || pattern.contains("{YY}");
    }

    /**
     * A number made from a pattern: {YYYY} is the year, {YY} its last two digits, {N...} the counter with as many
     * digits as there are N (more if it is larger). Everything else stays as it is.
     */
    public static String format(String pattern, int year, int counter) {
        String s = pattern.replace("{YYYY}", String.format("%04d", year))
                .replace("{YY}", String.format("%02d", year % 100));
        Matcher m = COUNTER.matcher(s);
        StringBuilder sb = new StringBuilder();
        while (m.find())
            m.appendReplacement(sb, Matcher.quoteReplacement(String.format("%0" + m.group(1).length() + "d", counter)));
        m.appendTail(sb);
        return sb.toString();
    }

    /**
     * The counter of a number made from the pattern for this year, null if the number doesn't fit the pattern.
     */
    static Integer counterOf(String pattern, int year, String number) {
        String s = pattern.replace("{YYYY}", String.format("%04d", year))
                .replace("{YY}", String.format("%02d", year % 100));
        Matcher m = COUNTER.matcher(s);
        StringBuilder regex = new StringBuilder();
        int end = 0;
        while (m.find()) {
            regex.append(Pattern.quote(s.substring(end, m.start()))).append("(\\d+)");
            end = m.end();
        }
        regex.append(Pattern.quote(s.substring(end)));
        Matcher n = Pattern.compile(regex.toString()).matcher(number == null ? "" : number.trim());
        if (!n.matches() || n.groupCount() == 0)
            return null;
        try {
            return Integer.valueOf(n.group(1));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private int yearKey(LocalDate date) {
        return hasYear(invoicePattern) ? date.getYear() : 0;
    }

    /**
     * The number for the next invoice. It is only used up by {@link #invoiceStored}.
     *
     * @param date The date of the invoice, it gives the year.
     * @param used The numbers of the invoices there are, they are skipped.
     */
    public String proposeInvoiceNumber(LocalDate date, Set<String> used) {
        int n = lastInvoiceNumbers.getOrDefault(yearKey(date), 0);
        String number;
        do {
            ++n;
            number = format(invoicePattern, date.getYear(), n);
        } while (used.contains(number));
        return number;
    }

    /**
     * Notes an invoice that was stored. If its number fits the pattern and is higher than the last one of its year, the
     * next proposals come after it; other numbers (the user typed one of his own) change nothing. Its seller is
     * proposed for the next invoice.
     */
    public void invoiceStored(InvoiceEntry invoice) {
        LocalDate date = invoice.issueDate() == null ? LocalDate.now() : invoice.issueDate();
        Integer counter = counterOf(invoicePattern, date.getYear(), invoice.number());
        int key = yearKey(date);
        if (counter != null && counter > lastInvoiceNumbers.getOrDefault(key, 0))
            lastInvoiceNumbers.put(key, counter);
        if (invoice.seller() != null)
            lastSeller = invoice.seller();
    }

    /**
     * The counter the next invoice number gets in this year, e.g. to show it in the settings.
     */
    public int nextInvoiceCounter(int year) {
        return lastInvoiceNumbers.getOrDefault(hasYear(invoicePattern) ? year : 0, 0) + 1;
    }

    /**
     * Sets the counter the next invoice number gets in this year.
     */
    public void setNextInvoiceCounter(int year, int next) {
        lastInvoiceNumbers.put(hasYear(invoicePattern) ? year : 0, Math.max(0, next - 1));
    }

    /**
     * True if a contact is offered as buyer and has no customer number yet, see {@link #assignCustomerNumbers}.
     */
    public static boolean needNumbers(List<Party> contacts) {
        for (Party p : contacts)
            if (needsNumber(p))
                return true;
        return false;
    }

    private static boolean needsNumber(Party p) {
        return p.asBuyer && (p.customerId == null || p.customerId.isBlank()) && p.fullName() != null;
    }

    /**
     * Gives the contacts that are offered as buyers and have no customer number a new one. Numbers that are there
     * already are skipped.
     *
     * @return True if a contact got a number: the contacts and the settings must be saved then.
     */
    public boolean assignCustomerNumbers(List<Party> contacts) {
        Set<String> used = new HashSet<>();
        for (Party p : contacts)
            if (p.customerId != null && !p.customerId.isBlank())
                used.add(p.customerId.trim());
        int year = LocalDate.now().getYear();
        boolean changed = false;
        for (Party p : contacts) {
            if (!needsNumber(p))
                continue;
            String id;
            do {
                ++lastCustomerNumber;
                id = format(customerPattern, year, lastCustomerNumber);
            } while (used.contains(id));
            p.customerId = id;
            used.add(id);
            changed = true;
        }
        return changed;
    }

    // ---------------------------------------------------------------- reading and writing

    /**
     * Reads the settings. What is missing or can't be understood is as in a new business.
     */
    static BusinessSettings read(JsonNode root) {
        BusinessSettings s = new BusinessSettings();
        s.name = text(root.get("name"));
        s.lastSeller = text(root.get("lastSeller"));
        if (root.path("paymentDays").canConvertToInt() && root.path("paymentDays").asInt() >= 0)
            s.paymentDays = root.path("paymentDays").asInt();
        List<ReminderLevel> levels = new ArrayList<>();
        for (JsonNode l : root.path("reminderLevels")) {
            int level = levels.size() + 1;
            ReminderLevel.Texts german = texts(l.path("texts").path("de"));
            ReminderLevel.Texts english = texts(l.path("texts").path("en"));
            if (german == null && english == null) {
                // Written before the levels had both languages: the texts are in the language of the program.
                if ("en".equals(I18n.getLocale().getLanguage()))
                    english = texts(l);
                else
                    german = texts(l);
            }
            // A language that is missing gets the texts a new business has, or those of the other language.
            if (german == null && english != null) {
                german = ReminderLevel.defaultTexts(level, Locale.GERMAN);
                if (german == null)
                    german = english;
            }
            if (english == null && german != null) {
                english = ReminderLevel.defaultTexts(level, Locale.ENGLISH);
                if (english == null)
                    english = german;
            }
            BigDecimal fee = decimal(text(l.get("fee")));
            if (german != null)
                levels.add(new ReminderLevel(Math.max(0, l.path("days").asInt(14)),
                        Math.max(0, l.path("deadlineDays").asInt(7)),
                        fee == null || fee.signum() < 0 ? BigDecimal.ZERO : fee, german, english));
        }
        if (!levels.isEmpty())
            s.reminderLevels = List.copyOf(levels);
        BigDecimal rate = decimal(text(root.get("interestRate")));
        s.interestRate = rate == null || rate.signum() <= 0 ? null : rate;
        for (JsonNode r : root.path("recurring")) {
            String invoice = text(r.get("invoice"));
            int months = r.path("months").asInt(0);
            LocalDate next = date(text(r.get("next")));
            if (invoice != null && months > 0 && next != null)
                s.recurring.add(new Recurring(invoice, months, next));
        }
        JsonNode invoices = root.path("invoiceNumbers");
        String pattern = text(invoices.get("pattern"));
        if (isValidPattern(pattern))
            s.invoicePattern = pattern;
        for (Map.Entry<String, JsonNode> e : invoices.path("last").properties()) {
            if (e.getKey().matches("\\d{1,4}") && e.getValue().canConvertToInt())
                s.lastInvoiceNumbers.put(Integer.valueOf(e.getKey()), e.getValue().asInt());
        }
        JsonNode customers = root.path("customerNumbers");
        pattern = text(customers.get("pattern"));
        if (isValidPattern(pattern))
            s.customerPattern = pattern;
        s.lastCustomerNumber = customers.path("last").asInt(0);

        s.emailLink = root.path("emailLink").asBoolean(false);
        s.emailGerman = emailTexts(root.path("emailTexts").path("de"), s.emailGerman);
        s.emailEnglish = emailTexts(root.path("emailTexts").path("en"), s.emailEnglish);
        s.letterPdfStandard = PdfStandardProfile.PDFA_3U;
        try {
            String x = text(root.get("letterPdfProfile"));
            s.letterPdfStandard = x == null ? s.letterPdfStandard : PdfStandardProfile.valueOf(x);
        } catch (IllegalArgumentException ie) {
            // An unknown profile, e.g. of a newer version: the default is kept.
        }
        s.vatOnReceipts = "receipts".equals(text(root.get("vatTaxation")));
        String roots = text(root.get("signatureRoots"));
        s.javaRoots = roots == null ? null : roots.equals("java");
        s.euTrustedLists = root.path("euTrustedLists").isBoolean() ? root.get("euTrustedLists").asBoolean() : null;
        s.onlineRevocation = root.path("onlineRevocation").isBoolean() ? root.get("onlineRevocation").asBoolean()
                : null;
        return s;
    }

    /**
     * Subject and text of a reminder level, null if one is missing.
     */
    private static ReminderLevel.Texts texts(JsonNode n) {
        String subject = text(n.get("subject"));
        String text = n.hasNonNull("text") ? n.get("text").asText() : null;
        return subject == null || text == null ? null : new ReminderLevel.Texts(subject, text);
    }

    /**
     * The texts of e-mails: the default for those that are missing, an empty one was emptied by the user.
     */
    private static EmailTexts emailTexts(JsonNode n, EmailTexts defaults) {
        return new EmailTexts(n.path("subject").asText(defaults.subject()), n.path("text").asText(defaults.text()),
                n.path("letterText").asText(defaults.letterText()));
    }

    private static String text(JsonNode n) {
        return n == null || !n.isTextual() || n.asText().isBlank() ? null : n.asText().trim();
    }

    private static BigDecimal decimal(String s) {
        try {
            return s == null ? null : new BigDecimal(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static LocalDate date(String s) {
        try {
            return s == null ? null : LocalDate.parse(s);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /**
     * Puts the settings into the content of the file. Everything else in it, e.g. the identities, stays.
     */
    void write(ObjectNode root) {
        root.put("name", name);
        if (lastSeller == null)
            root.remove("lastSeller");
        else
            root.put("lastSeller", lastSeller);
        root.put("paymentDays", paymentDays);
        ArrayNode levels = root.putArray("reminderLevels");
        for (ReminderLevel l : reminderLevels) {
            ObjectNode n = levels.addObject();
            n.put("days", l.days());
            n.put("deadlineDays", l.deadlineDays());
            if (l.fee().signum() > 0)
                n.put("fee", l.fee().toPlainString());
            ObjectNode texts = n.putObject("texts");
            for (Locale language : ReminderLevel.LANGUAGES) {
                ObjectNode t = texts.putObject(language.getLanguage());
                t.put("subject", l.texts(language).subject());
                t.put("text", l.texts(language).text());
            }
        }
        if (interestRate == null)
            root.remove("interestRate");
        else
            root.put("interestRate", interestRate.toPlainString());
        ArrayNode repeated = root.putArray("recurring");
        for (Recurring r : recurring) {
            ObjectNode n = repeated.addObject();
            n.put("invoice", r.invoice());
            n.put("months", r.months());
            n.put("next", r.next().toString());
        }
        ObjectNode invoices = root.putObject("invoiceNumbers");
        invoices.put("pattern", invoicePattern);
        ObjectNode last = invoices.putObject("last");
        for (Map.Entry<Integer, Integer> e : lastInvoiceNumbers.entrySet())
            last.put(String.valueOf(e.getKey()), e.getValue());
        ObjectNode customers = root.putObject("customerNumbers");
        customers.put("pattern", customerPattern);
        customers.put("last", lastCustomerNumber);

        root.put("letterPdfProfile", letterPdfStandard.name() );
        root.put("emailLink", emailLink);
        ObjectNode emails = root.putObject("emailTexts");
        for (Locale language : ReminderLevel.LANGUAGES) {
            ObjectNode t = emails.putObject(language.getLanguage());
            t.put("subject", emailTexts(language).subject());
            t.put("text", emailTexts(language).text());
            t.put("letterText", emailTexts(language).letterText());
        }
        root.put("vatTaxation", vatOnReceipts ? "receipts" : "accrual");
        // Not there: as in the program.
        if (javaRoots == null)
            root.remove("signatureRoots");
        else
            root.put("signatureRoots", javaRoots ? "java" : "system");
        if (euTrustedLists == null)
            root.remove("euTrustedLists");
        else
            root.put("euTrustedLists", euTrustedLists);
        if (onlineRevocation == null)
            root.remove("onlineRevocation");
        else
            root.put("onlineRevocation", onlineRevocation);
    }
}
