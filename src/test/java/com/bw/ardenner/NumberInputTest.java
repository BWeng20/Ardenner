package com.bw.ardenner;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;

/**
 * Tests that numbers are read as the user means them, with all usual separators.
 */
class NumberInputTest {

    private static final Locale AUSTRIA = Locale.forLanguageTag("de-AT");
    private static final Locale SWITZERLAND = Locale.forLanguageTag("de-CH");

    private static void assertNumber(String expected, String text, Locale locale) {
        BigDecimal number = NumberInput.parse(text, locale);
        Assertions.assertEquals(0, new BigDecimal(expected).compareTo(number), text + " in " + locale + ": " + number);
    }

    @Test
    void separatorsAreReadAsTheUserMeansThem() {
        // Only these depend on the language.
        for (Locale german : List.of(Locale.GERMANY, AUSTRIA)) {
            assertNumber("1200", "1.200", german);
            assertNumber("-1200", "-1.200", german);
            assertNumber("1.2", "1,200", german);
        }
        for (Locale other : List.of(Locale.US, Locale.UK, SWITZERLAND)) {
            assertNumber("1.2", "1.200", other);
            assertNumber("1200", "1,200", other);
        }
        for (Locale any : List.of(Locale.GERMANY, AUSTRIA, SWITZERLAND, Locale.US, Locale.UK)) {
            assertNumber("1200", "1200", any);
            assertNumber("1234.5", "1.234,50", any);
            assertNumber("1234.5", "1,234.50", any);
            assertNumber("1234567", "1.234.567", any);
            assertNumber("1234567.89", "1,234,567.89", any);
            assertNumber("99.9", "99.90", any);
            assertNumber("99.9", "99,90", any);
            assertNumber("0.125", "0.125", any);
            assertNumber("0.125", "0,125", any);
            assertNumber("1234.567", "1234,567", any);
            assertNumber("0.5", ",5", any);
            assertNumber("5", "5,", any);
            // Blanks and apostrophes between the thousands, pasted text.
            assertNumber("1234.5", "1 234,50", any);
            assertNumber("1234.5", "1\u00a0234,50 ", any);
            assertNumber("1234.5", "1\u2019234.50", any);
            assertNumber("-7.5", "\u22127,5\u200b", any);
            Assertions.assertNull(NumberInput.parse(" ", any));
            for (String wrong : new String[]{"1.23,45", "1.2.3", "1,2,3", "1.200.5", "12.34.567", "1.200,00,", "x", "12 EUR",
                    "-", "."})
                Assertions.assertThrows(NumberFormatException.class, () -> NumberInput.parse(wrong, any), wrong);
        }
    }
}
