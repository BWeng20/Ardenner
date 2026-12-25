package com.bw.ardenner.invoicemanager;

import com.bw.ardenner.I18n;
import com.bw.ardenner.invoice.InvoiceEntry;
import com.bw.ardenner.invoice.InvoiceStatus;
import com.bw.ardenner.template.TextTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A level of payment reminders of a business, e.g. the payment reminder, the first and the last dunning letter. A
 * reminder is a letter: its subject and text are made from the texts of the level, see {@link #fill}. The level has
 * them in each language a letter can be printed in, German and English.
 *
 * @param days         When the reminder of this level is due: days after the due date of the invoice (first level) or
 *                     after the reminder before (other levels).
 * @param deadlineDays The days the customer gets to pay, from the date of the reminder: {@code {deadline}}.
 * @param fee          The fee of a reminder of this level, in the currency of the invoice: {@code {fee}}. Zero if none.
 * @param german       Subject and text of a German letter.
 * @param english      Subject and text of an English letter.
 */
public record ReminderLevel(int days, int deadlineDays, BigDecimal fee, Texts german, Texts english) {

    public ReminderLevel {
        // Equal fees are equal then, e.g. 5 and 5.00.
        fee = fee.stripTrailingZeros();
    }

    /**
     * The languages the texts are in, as a letter offers them.
     */
    public static final List<Locale> LANGUAGES = List.of(Locale.GERMAN, Locale.ENGLISH);

    /**
     * The texts of a level in one language.
     *
     * @param subject The subject of the letter, with the fields of {@link #FIELDS}.
     * @param text    The text of the letter, with the same fields. The letter adds salutation and closing.
     */
    public record Texts(String subject, String text) {
    }

    /**
     * The fields the texts of a level may contain, besides the fields of a letter (e.g. {@code {recipient.name}}).
     */
    public static final List<String> FIELDS = List.of("invoice", "invoiceDate", "dueDate", "gross", "paid", "open",
            "fee", "interest", "total", "deadline", "level");

    private static final Pattern FIELD = Pattern.compile("\\{(\\w+)}");

    /**
     * The three levels a new business has.
     */
    public static List<ReminderLevel> defaults() {
        return List.of(
                new ReminderLevel(7, 7, BigDecimal.ZERO, defaultTexts(1, Locale.GERMAN), defaultTexts(1, Locale.ENGLISH)),
                new ReminderLevel(14, 7, BigDecimal.ZERO, defaultTexts(2, Locale.GERMAN), defaultTexts(2, Locale.ENGLISH)),
                new ReminderLevel(14, 7, BigDecimal.ZERO, defaultTexts(3, Locale.GERMAN), defaultTexts(3, Locale.ENGLISH)));
    }

    /**
     * Puts the changes the user made in levels into those there are now: another program may have changed them
     * meanwhile. A value the user didn't change is as it is now. Levels are added and removed at the end.
     *
     * @param before The levels as they were before the user changed them, at least one.
     * @param mine   The levels as the user changed them, at least one.
     * @param now    The levels as they are now, at least one.
     */
    public static List<ReminderLevel> merge(List<ReminderLevel> before, List<ReminderLevel> mine,
                                            List<ReminderLevel> now) {
        List<ReminderLevel> merged = new ArrayList<>();
        for (int i = 0; i < Math.min(before.size(), mine.size()); ++i) {
            ReminderLevel b = before.get(i), m = mine.get(i);
            if (i < now.size())
                merged.add(merge(b, m, now.get(i)));
            else if (!m.equals(b))
                // Removed by the other program, but changed here.
                merged.add(m);
        }
        // New ones of the other program, then the new ones of the user.
        for (int i = before.size(); i < now.size(); ++i)
            merged.add(now.get(i));
        for (int i = before.size(); i < mine.size(); ++i)
            merged.add(mine.get(i));
        return List.copyOf(merged);
    }

    private static ReminderLevel merge(ReminderLevel before, ReminderLevel mine, ReminderLevel now) {
        return new ReminderLevel(mine.days != before.days ? mine.days : now.days,
                mine.deadlineDays != before.deadlineDays ? mine.deadlineDays : now.deadlineDays,
                mine.fee.equals(before.fee) ? now.fee : mine.fee,
                merge(before.german, mine.german, now.german), merge(before.english, mine.english, now.english));
    }

    private static Texts merge(Texts before, Texts mine, Texts now) {
        return new Texts(mine.subject.equals(before.subject) ? now.subject : mine.subject,
                mine.text.equals(before.text) ? now.text : mine.text);
    }

    /**
     * The texts a new business has for a level, null for a level after the third.
     *
     * @param level From 1.
     */
    public static Texts defaultTexts(int level, Locale language) {
        if (level < 1 || level > 3)
            return null;
        return new Texts(I18n.t(language, "reminder.default.subject." + level),
                I18n.t(language, "reminder.default.text." + level));
    }

    /**
     * The texts in the language; English for English, German for any other.
     */
    public Texts texts(Locale language) {
        return "en".equals(language.getLanguage()) ? english : german;
    }

    /**
     * This level with other texts in the language, see {@link #texts}.
     */
    public ReminderLevel withTexts(Locale language, Texts texts) {
        return "en".equals(language.getLanguage()) ? new ReminderLevel(days, deadlineDays, fee, german, texts)
                : new ReminderLevel(days, deadlineDays, fee, texts, english);
    }

    /**
     * Puts the values of the invoice into a text of a level. Fields of the letter are kept, values that could be taken
     * for fields of the letter (brackets) are written so they are printed as they are.
     *
     * @param level        The level, from 1.
     * @param today        The date of the reminder.
     * @param interestRate The interest on the open amount since the due date, percent per year; null if none.
     * @param language     The printed language: the format of dates and amounts.
     */
    public String fill(String template, InvoiceEntry invoice, InvoiceStatus status, int level, LocalDate today,
                       BigDecimal interestRate, Locale language) {
        if (template == null)
            return null;
        DateTimeFormatter dates = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(language);
        NumberFormat amounts = NumberFormat.getNumberInstance(language);
        amounts.setMinimumFractionDigits(2);
        amounts.setMaximumFractionDigits(2);
        String currency = invoice.currency() == null ? "" : " " + invoice.currency();
        BigDecimal interest = interest(status.open(), status.due(), today, interestRate);
        BigDecimal open = status.open() == null ? BigDecimal.ZERO : status.open();
        Map<String, String> values = Map.ofEntries(
                Map.entry("invoice", invoice.number() == null ? "" : invoice.number()),
                Map.entry("invoiceDate", invoice.issueDate() == null ? "" : dates.format(invoice.issueDate())),
                Map.entry("dueDate", status.due() == null ? "" : dates.format(status.due())),
                Map.entry("gross", amount(amounts, invoice.gross()) + currency),
                Map.entry("paid", amount(amounts, status.paid()) + currency),
                Map.entry("open", amount(amounts, status.open()) + currency),
                Map.entry("fee", amount(amounts, fee) + currency),
                Map.entry("interest", amount(amounts, interest) + currency),
                Map.entry("total", amount(amounts, open.add(fee).add(interest)) + currency),
                Map.entry("deadline", dates.format(today.plusDays(deadlineDays))),
                Map.entry("level", String.valueOf(level)));
        Matcher m = FIELD.matcher(template);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String value = values.get(m.group(1));
            m.appendReplacement(sb, Matcher.quoteReplacement(value == null ? m.group() : TextTemplate.escapeBrackets(value)));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /**
     * The interest on an amount from the day after the due date to today, 365 days a year, rounded to cents. Zero if
     * there is no rate, no due date or it isn't past.
     */
    public static BigDecimal interest(BigDecimal open, LocalDate due, LocalDate today, BigDecimal rate) {
        if (open == null || due == null || rate == null || open.signum() <= 0 || !today.isAfter(due))
            return BigDecimal.ZERO.setScale(2);
        long days = ChronoUnit.DAYS.between(due, today);
        return open.multiply(rate).multiply(BigDecimal.valueOf(days))
                .divide(BigDecimal.valueOf(36500), 2, RoundingMode.HALF_UP);
    }

    private static String amount(NumberFormat f, BigDecimal value) {
        return value == null ? "" : f.format(value);
    }
}
