package com.bw.ardenner.invoice;

import com.bw.ardenner.I18n;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Why items with 0 % have no VAT. Each reason stands for a VAT category (UNTDID 5305, BT-118 and BT-151), most have a
 * code (VATEX, BT-121) and a text (BT-120) of their own. What else an invoice needs with a reason is checked by
 * {@link InvoiceData#check()}.
 */
public enum ZeroVat {
    /**
     * A small business in Germany (§ 19 UStG). It is an exemption without a code.
     */
    SMALL_BUSINESS("E", null, "zeroVat.smallBusiness", true),
    /**
     * Another exemption, e.g. of a doctor. The user has to say which one.
     */
    EXEMPT("E", null, "zeroVat.exempt", false),
    /**
     * The buyer owes the VAT.
     */
    REVERSE_CHARGE("AE", "VATEX-EU-AE", "zeroVat.reverseCharge", true),
    /**
     * Goods for a business in another country of the EU.
     */
    INTRA_COMMUNITY("K", "VATEX-EU-IC", "zeroVat.intraCommunity", true),
    /**
     * Goods for a country outside the EU.
     */
    EXPORT("G", "VATEX-EU-G", "zeroVat.export", true),
    /**
     * The rate is 0 %, in Germany e.g. for photovoltaics. That is no exemption: a reason is not allowed (BR-Z-10).
     */
    ZERO_RATED("Z", null, "zeroVat.zeroRated", false),
    /**
     * Not subject to VAT, e.g. a compensation. VAT IDs are not allowed then (BR-O-2).
     */
    NOT_SUBJECT("O", "VATEX-EU-O", "zeroVat.notSubject", true);

    private static final Pattern SMALL_BUSINESS_TEXT = Pattern.compile("§\\s*19\\b");

    final String category;
    final String code;
    private final String key;
    private final boolean hasText;

    ZeroVat(String category, String code, String key, boolean hasText) {
        this.category = category;
        this.code = code;
        this.key = key;
        this.hasText = hasText;
    }

    /**
     * The name for the user.
     */
    public String label() {
        return I18n.t(key);
    }

    /**
     * The usual text of the reason (BT-120) in the language of the program, null if there is none.
     */
    public String text() {
        return hasText ? I18n.t(key + ".text") : null;
    }

    /**
     * The text of a reason as it is printed: a usual one in the printed language, any other as it is.
     */
    static String printed(String text, Locale language) {
        if (text != null)
            for (String known : I18n.availableLanguages())
                for (ZeroVat z : values())
                    if (z.hasText && text.strip().equals(I18n.t(Locale.forLanguageTag(known), z.key + ".text")))
                        return I18n.t(language, z.key + ".text");
        return text;
    }

    /**
     * If items with 0 % can have a VAT category: one of the reasons, or a tax of the Canary Islands (L) or of Ceuta and
     * Melilla (M), which has 0 % as a normal rate.
     */
    static boolean isCategory(String category) {
        return "L".equals(category) || "M".equals(category) || of(category, null) != null;
    }

    /**
     * The reason of a VAT category in an XML, null if it is no category for 0 %.
     *
     * @param text The text of the reason (BT-120), null if there is none or it doesn't matter: small businesses have the
     *             category of the other exemptions.
     */
    static ZeroVat of(String category, String text) {
        if (text != null && SMALL_BUSINESS.category.equals(category) && SMALL_BUSINESS_TEXT.matcher(text).find())
            return SMALL_BUSINESS;
        for (ZeroVat z : values())
            if (z != SMALL_BUSINESS && z.category.equals(category))
                return z;
        return null;
    }
}
