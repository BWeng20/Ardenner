package com.bw.ardenner.invoice;

import com.bw.ardenner.I18n;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the buyer may deduct for paying early (German: Skonto). It is a line of the payment terms (BT-20): a sentence, or
 * the form XRechnung prescribes for it (BR-DE-18).
 *
 * @param percent The part of the amount in percent, with at most two decimals.
 * @param days    The days in which the buyer has to pay.
 */
public record CashDiscount(BigDecimal percent, int days) {

    private static final Pattern CODE = Pattern.compile("#SKONTO#TAGE=(\\d{1,4})#PROZENT=(\\d{1,2}\\.\\d{2})#");
    /**
     * The sentences. They are data and no texts of the program: it finds them again in the invoices it made. So never
     * change one, only add others.
     */
    private static final String GERMAN = "%s % Skonto bei Zahlung innerhalb von %d Tagen";
    private static final String ENGLISH = "%s% cash discount for payment within %d days";
    private static final Pattern[] READ = {pattern(GERMAN), pattern(ENGLISH)};

    /**
     * Finds the sentence with a decimal comma or point: the region of the program decides which one it writes.
     */
    private static Pattern pattern(String sentence) {
        return Pattern.compile(sentence.replace("%s", "(\\d{1,2}(?:[.,]\\d{1,2})?)").replace("%d", "(\\d{1,4})"));
    }

    /**
     * If the numbers can be written in both forms.
     */
    static boolean isValid(BigDecimal percent, Integer days) {
        return percent != null && days != null && percent.signum() > 0 && percent.compareTo(BigDecimal.valueOf(100)) < 0
                && percent.stripTrailingZeros().scale() <= 2 && days > 0 && days < 10000;
    }

    /**
     * What the buyer may deduct from the amount.
     */
    public BigDecimal deduction(BigDecimal amount) {
        return Discount.part(amount, percent);
    }

    /**
     * If a payment on this day is in time.
     *
     * @param issued The date of the invoice, null if it has none: then nothing is in time.
     */
    public boolean isInTime(LocalDate issued, LocalDate paid) {
        return issued != null && paid != null && !paid.isAfter(issued.plusDays(days));
    }

    /**
     * The form of XRechnung.
     */
    public String code() {
        return "#SKONTO#TAGE=" + days + "#PROZENT=" + percent.setScale(2, RoundingMode.HALF_UP).toPlainString() + "#";
    }

    /**
     * The sentence, in German or English.
     */
    public String text(Locale language) {
        return ("de".equals(language.getLanguage()) ? GERMAN : ENGLISH).replace("%s", number(language))
                .replace("%d", String.valueOf(days));
    }

    /**
     * Until when the buyer can pay how much, e.g. "2 % until 8 Jan 2027: 1,166.20 EUR", in the language of the program.
     *
     * @param issued The date of the invoice. If it has none, only the sentence can be shown.
     * @param left   The amount less the {@link #deduction}, as text.
     */
    public String offer(LocalDate issued, String left) {
        Locale locale = I18n.getLocale();
        if (issued == null)
            return text(locale);
        return I18n.t("invoice.cashDiscount.until", percentText(locale), DateTimeFormatter
                .ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(issued.plusDays(days)), left);
    }

    /**
     * The percentage, e.g. "2,5 %".
     */
    public String percentText(Locale language) {
        return I18n.t(language, "print.percent", number(language));
    }

    private String number(Locale language) {
        NumberFormat f = NumberFormat.getNumberInstance(language);
        f.setMaximumFractionDigits(2);
        return f.format(percent);
    }

    /**
     * Reads a line of payment terms, in one of the forms and any language.
     *
     * @return Null if it is something else, also if the cash discount is only for a part of the amount.
     */
    public static CashDiscount of(String line) {
        String t = line.trim();
        Matcher m = CODE.matcher(t);
        if (m.matches())
            return new CashDiscount(new BigDecimal(m.group(2)), Integer.parseInt(m.group(1)));
        for (Pattern sentence : READ)
            if ((m = sentence.matcher(t)).matches())
                return new CashDiscount(new BigDecimal(m.group(1).replace(',', '.')), Integer.parseInt(m.group(2)));
        return null;
    }

    /**
     * All cash discounts in payment terms, there can be several with different days. One of 0 % is none: it only says
     * when the whole amount is to be paid.
     */
    static List<CashDiscount> all(String terms) {
        List<CashDiscount> all = new ArrayList<>();
        if (terms != null)
            for (String line : terms.split("\\R")) {
                CashDiscount c = of(line);
                if (c != null && c.percent().signum() > 0)
                    all.add(c);
            }
        return all;
    }

    /**
     * The payment terms with all cash discounts in the form of XRechnung.
     */
    static String coded(String terms) {
        return convert(terms, null);
    }

    /**
     * The payment terms with all cash discounts as sentences in this language, for people.
     */
    public static String readable(String terms, Locale language) {
        return convert(terms, language);
    }

    private static String convert(String terms, Locale language) {
        if (terms == null)
            return null;
        List<String> lines = new ArrayList<>();
        for (String line : terms.split("\\R", -1)) {
            CashDiscount c = of(line);
            lines.add(c == null ? line : language == null ? c.code() : c.text(language));
        }
        return String.join("\n", lines);
    }

    /**
     * If the payment terms end with a line in the form of XRechnung: it has to end with a line break.
     */
    static boolean endsWithCode(String terms) {
        String t = terms.stripTrailing();
        return t.endsWith("#") && t.substring(t.lastIndexOf('\n') + 1).startsWith("#");
    }
}
