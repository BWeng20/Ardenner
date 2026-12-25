package com.bw.ardenner.invoice;

import com.bw.ardenner.I18n;

import java.util.Locale;

/**
 * How a party is addressed, in the language of the document: the greeting of a letter, "Frau" or "Herr" and the name in
 * an address.
 */
public final class Salutations {

    private Salutations() {
    }

    /**
     * @return The greeting line: the own one of the party, else one for its form of address and name; the general one
     * ("Dear Sir or Madam,") if there is no person or no form of address.
     */
    public static String greeting(Party p, Locale language) {
        if (isSet(p.greeting))
            return p.greeting.trim();
        if (p.formOfAddress == Party.FormOfAddress.NEUTRAL && p.contactName() != null)
            return I18n.t(language, "greeting.neutral", join(p.title, p.contactName()));
        if (p.formOfAddress != null && p.formOfAddress != Party.FormOfAddress.NEUTRAL && isSet(p.lastName)) {
            String key = "greeting." + id(p) + (isSet(p.title) ? ".titled" : "");
            return I18n.t(language, key, join(p.title, p.lastName));
        }
        return I18n.t(language, "letter.default.salutation");
    }

    /**
     * @return "Frau", "Herr" and the like, empty for a neutral or unspecified form of address.
     */
    public static String honorific(Party p, Locale language) {
        if (p.formOfAddress == null || p.formOfAddress == Party.FormOfAddress.NEUTRAL)
            return "";
        return I18n.t(language, "honorific." + id(p));
    }

    /**
     * @return The person as written in an address, e.g. "Frau Dr. Erika Muster", null if there is none.
     */
    public static String addressName(Party p, Locale language) {
        if (p.contactName() == null)
            return null;
        // "Ms Dr." is not used in English.
        boolean honorific = !isSet(p.title) || "de".equals(language.getLanguage());
        return join(honorific ? honorific(p, language) : null, join(p.title, p.contactName()));
    }

    private static String id(Party p) {
        return p.formOfAddress.name().toLowerCase(Locale.ROOT);
    }

    private static String join(String first, String second) {
        return isSet(first) ? first.trim() + " " + second.trim() : second.trim();
    }

    private static boolean isSet(String s) {
        return s != null && !s.isBlank();
    }
}
