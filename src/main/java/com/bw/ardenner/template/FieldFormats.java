package com.bw.ardenner.template;

import com.bw.ardenner.template.model.Amount;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Currency;
import java.util.Locale;

/**
 * How the values of fields are printed, in the printed language.
 */
public final class FieldFormats {

    private FieldFormats() {
    }

    /**
     * A date in the medium form of the language, e.g. "28.02.2026".
     */
    public static String date(LocalDate date, Locale language) {
        return date == null ? "" : DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(language).format(date);
    }

    /**
     * An amount with its currency, e.g. "1.234,56 €". A currency that Java doesn't know: the number and the code.
     */
    public static String money(Amount amount, Locale language) {
        if (amount == null || amount.value() == null)
            return "";
        NumberFormat f;
        try {
            f = NumberFormat.getCurrencyInstance(language);
            f.setCurrency(Currency.getInstance(amount.currency()));
        } catch (IllegalArgumentException e) {
            return plain(amount.value(), 2, language) + " " + amount.currency();
        }
        return f.format(amount.value());
    }

    /**
     * A number with at least two decimals and at most some more.
     */
    public static String plain(BigDecimal value, int maxDecimals, Locale language) {
        NumberFormat f = NumberFormat.getNumberInstance(language);
        f.setMinimumFractionDigits(2);
        f.setMaximumFractionDigits(maxDecimals);
        return f.format(value);
    }

    /**
     * The name of a country in the language, the code if Java doesn't know it.
     */
    public static String country(String code, Locale language) {
        if (code == null || code.isBlank())
            return "";
        String name = new Locale("", code.trim().toUpperCase(Locale.ROOT)).getDisplayCountry(language);
        return name.isBlank() ? code.trim() : name;
    }

    /**
     * The IBAN in blocks of four characters.
     */
    public static String iban(String iban) {
        if (iban == null)
            return null;
        String compact = iban.replaceAll("\\s", "").toUpperCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < compact.length(); i += 4) {
            if (i > 0)
                sb.append(' ');
            sb.append(compact, i, Math.min(i + 4, compact.length()));
        }
        return sb.toString();
    }
}
