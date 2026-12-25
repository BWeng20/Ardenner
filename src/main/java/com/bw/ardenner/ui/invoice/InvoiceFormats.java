package com.bw.ardenner.ui.invoice;

import com.bw.ardenner.I18n;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.Currency;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Values of an e-invoice for the user: the name of the document type and of the profile, amounts and IBANs.
 */
final class InvoiceFormats {

    private static final Map<String, String> PROFILES = Map.of(
            "MINIMUM", "Minimum",
            "BASICWL", "Basic WL",
            "BASIC WL", "Basic WL",
            "BASIC", "Basic",
            "COMFORT", "EN 16931 (Comfort)",
            "EN16931", "EN 16931 (Comfort)",
            "EXTENDED", "Extended",
            "XRECHNUNG", "XRechnung");

    private InvoiceFormats() {
    }

    /**
     * Name of the document type (UNTDID 1001 code), e.g. "380" is "Invoice".
     */
    static String documentType(String code) {
        if (code == null)
            return I18n.t("invoice.type.380");
        String key = "invoice.type." + code.trim();
        return I18n.has(key) ? I18n.t(key) : I18n.t("invoice.type.unknown", code);
    }

    /**
     * Readable profile name, e.g. "COMFORT" is "EN 16931 (Comfort)".
     */
    static String profileName(String profile) {
        if (profile == null)
            return null;
        String name = PROFILES.get(profile.trim().toUpperCase(Locale.ROOT));
        return name == null ? profile : name;
    }

    /**
     * Formats an amount with its currency for the locale, e.g. "119.00" and "EUR" is "119,00 €" in Germany.
     *
     * @return The formatted amount, a simple combination if it can't be parsed, null if missing.
     */
    static String formatAmount(String amount, String currency, Locale locale) {
        if (amount == null)
            return null;
        try {
            BigDecimal value = new BigDecimal(amount.trim());
            if (currency == null)
                return NumberFormat.getNumberInstance(locale).format(value);
            NumberFormat nf = NumberFormat.getCurrencyInstance(locale);
            Currency c = Currency.getInstance(currency.trim());
            nf.setCurrency(c);
            nf.setMinimumFractionDigits(Math.max(c.getDefaultFractionDigits(), 0));
            nf.setMaximumFractionDigits(Math.max(Math.max(c.getDefaultFractionDigits(), 0), value.scale()));
            return nf.format(value);
        } catch (Exception e) {
            return currency == null ? amount : amount + " " + currency;
        }
    }

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final Pattern IBAN_BLOCK = Pattern.compile("(.{4})(?!$)");

    /**
     * Groups an IBAN in blocks of four characters.
     */
    static String formatIban(String iban) {
        if (iban == null)
            return null;
        String compact = WHITESPACE.matcher(iban).replaceAll("");
        return IBAN_BLOCK.matcher(compact).replaceAll("$1 ");
    }
}
