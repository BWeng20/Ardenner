package com.bw.ardenner;

import java.math.BigDecimal;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Reads the numbers users type. All fields for amounts, quantities, percentages and measures use it, so that the same
 * text is the same number everywhere.
 */
public final class NumberInput {

    /**
     * Groups of three digits with points between them, e.g. 1.234.567 or 1.234,50.
     */
    private static final Pattern GROUPED_BY_POINTS = Pattern.compile("[+-]?[1-9]\\d{0,2}(\\.\\d{3})+(,\\d*)?");
    /**
     * The same with commas, e.g. 1,234,567 or 1,234.50.
     */
    private static final Pattern GROUPED_BY_COMMAS = Pattern.compile("[+-]?[1-9]\\d{0,2}(,\\d{3})+(\\.\\d*)?");

    private NumberInput() {
    }

    /**
     * Reads a number with a decimal comma or point, with or without separators between the thousands: 1234,5 and
     * 1.234,50 as well as 1234.5 and 1,234.50. Only the language tells what 1.200 is: 1200 in German, 1.2 in English;
     * 1,200 is the other way round.
     *
     * @param locale The language the user writes in.
     * @return The number, null if the text is empty.
     * @throws NumberFormatException If the text is no number, also if the separators are in odd places as in 1.23,45.
     */
    public static BigDecimal parse(String text, Locale locale) {
        // Blanks of any width and apostrophes (Switzerland) only separate thousands. Pasted text can have invisible
        // characters and a typographic minus.
        String t = text.replaceAll("[\\s\\h\\p{Cf}'\u2019]", "").replace('\u2212', '-');
        if (t.isEmpty())
            return null;
        // A single separator is the decimal one if the language uses it as such.
        boolean single = t.replaceAll("[^.,]", "").length() == 1;
        char decimal = DecimalFormatSymbols.getInstance(locale).getDecimalSeparator();
        if (GROUPED_BY_POINTS.matcher(t).matches() && !(single && decimal == '.'))
            t = t.replace(".", "");
        else if (GROUPED_BY_COMMAS.matcher(t).matches() && !(single && decimal == ','))
            t = t.replace(",", "");
        return new BigDecimal(t.replace(',', '.'));
    }
}
