package com.bw.ardenner.template.model;

import java.math.BigDecimal;
import java.util.Locale;

/**
 * An amount of money, the value of a field of the format {@link FieldDef.Format#AMOUNT}.
 *
 * @param currency The ISO code, "EUR" if none is given.
 */
public record Amount(BigDecimal value, String currency) {

    public Amount {
        currency = currency == null || currency.isBlank() ? "EUR" : currency.trim().toUpperCase(Locale.ROOT);
    }
}
