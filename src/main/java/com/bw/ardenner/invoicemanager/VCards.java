package com.bw.ardenner.invoicemanager;

import com.bw.ardenner.SafeFile;
import com.bw.ardenner.invoice.Party;
import ezvcard.Ezvcard;
import ezvcard.VCard;
import ezvcard.VCardVersion;
import ezvcard.parameter.AddressType;
import ezvcard.parameter.EmailType;
import ezvcard.parameter.TelephoneType;
import ezvcard.property.Address;
import ezvcard.property.Email;
import ezvcard.property.FormattedName;
import ezvcard.property.Gender;
import ezvcard.property.Kind;
import ezvcard.property.Language;
import ezvcard.property.Organization;
import ezvcard.property.RawProperty;
import ezvcard.property.StructuredName;
import ezvcard.property.Telephone;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Contacts as vCards (RFC 6350), to take them from other address books (Outlook, Google, Apple, Thunderbird) and to
 * give them to others. The contacts of a business stay in its own files; this is only import and export.<br>
 * Name, company, form of address, language, address, e-mail and phone are standard properties that every address book knows.
 * The other values of a contact (VAT ID, bank account, payment terms, customer number, ...) have no standard property:
 * they are written as X-ARDENNER-... properties. Ardenner reads them again, other programs may drop them.
 */
public final class VCards {

    private static final String X = "X-ARDENNER-";

    private VCards() {
    }

    /**
     * Reads the contacts of a vCard file (version 2.1, 3.0 or 4.0). Values the card doesn't have stay null, also the
     * country (see {@link Contacts#merge}); a card that is neither a person nor a company is left out.
     */
    public static List<Party> read(Path file) throws IOException {
        List<Party> parties = new ArrayList<>();
        for (VCard card : Ezvcard.parse(file).all()) {
            Party p = toParty(card);
            if (p.fullName() != null)
                parties.add(p);
        }
        return parties;
    }

    /**
     * Writes the contacts as vCard 4.0 file, with all their values.
     */
    public static void write(Path file, List<Party> parties) throws IOException {
        List<VCard> cards = new ArrayList<>();
        for (Party p : parties)
            cards.add(toCard(p));
        SafeFile.write(file, os -> Ezvcard.write(cards).version(VCardVersion.V4_0).go(os));
    }

    // ---------------------------------------------------------------------------------------------- reading

    private static Party toParty(VCard card) {
        Party p = new Party();
        // Only what the card has, see merge.
        p.country = null;
        StructuredName n = card.getStructuredName();
        if (n != null) {
            p.lastName = text(n.getFamily());
            p.firstName = text(n.getGiven());
            for (String prefix : n.getPrefixes()) {
                Party.FormOfAddress form = formOf(prefix);
                if (form != null)
                    p.formOfAddress = form;
                else
                    p.title = text(prefix);
            }
        }
        Organization org = card.getOrganization();
        if (org != null && !org.getValues().isEmpty())
            p.name = text(org.getValues().get(0));
        if (p.fullName() == null && card.getFormattedName() != null) {
            // Only a display name: a company if the card says so, else the name of a person.
            String fn = text(card.getFormattedName().getValue());
            if (card.getKind() != null && card.getKind().isOrg())
                p.name = fn;
            else
                p.lastName = fn;
        }
        Gender gender = card.getGender();
        if (gender != null)
            p.formOfAddress = gender.isFemale() ? Party.FormOfAddress.FEMALE
                    : gender.isMale() ? Party.FormOfAddress.MALE : Party.FormOfAddress.NEUTRAL;
        // The first language that is German or English, e.g. "en-US".
        for (Language l : card.getLanguages()) {
            String tag = text(l.getValue());
            String code = tag == null ? "" : Locale.forLanguageTag(tag).getLanguage();
            if (code.equals("de") || code.equals("en")) {
                p.language = code;
                break;
            }
        }

        Address address = first(card.getAddresses(), card.getAddresses().stream()
                .filter(a -> a.getTypes().contains(AddressType.WORK)).findFirst().orElse(null));
        if (address != null) {
            p.street = text(address.getStreetAddressFull() == null ? null
                    : String.join(", ", address.getStreetAddressFull().split("\\R")));
            p.zip = text(address.getPostalCode());
            p.city = text(address.getLocality());
            p.state = text(address.getRegion());
            p.country = countryCode(address.getCountry());
        }
        Email email = first(card.getEmails(), card.getEmails().stream()
                .filter(e -> e.getTypes().contains(EmailType.WORK)).findFirst().orElse(null));
        if (email != null)
            p.email = text(email.getValue());
        Telephone phone = first(card.getTelephoneNumbers(), card.getTelephoneNumbers().stream()
                .filter(t -> t.getTypes().contains(TelephoneType.WORK)).findFirst().orElse(null));
        if (phone != null)
            p.phone = text(phone.getText() != null ? phone.getText()
                    : phone.getUri() == null ? null : phone.getUri().getNumber());

        p.label = extended(card, "LABEL");
        p.greeting = extended(card, "GREETING");
        p.vatId = extended(card, "VATID");
        p.taxId = extended(card, "TAXID");
        p.customerId = extended(card, "CUSTOMERID");
        p.iban = extended(card, "IBAN");
        p.bic = extended(card, "BIC");
        p.accountHolder = extended(card, "ACCOUNTHOLDER");
        p.paymentTerms = extended(card, "PAYMENTTERMS");
        String days = extended(card, "PAYMENTDAYS");
        if (days != null)
            try {
                p.paymentDays = Integer.valueOf(days);
            } catch (NumberFormatException e) {
                // Not a number: no days.
            }
        p.referenceTemplate = extended(card, "REFERENCETEMPLATE");
        p.termsTemplate = extended(card, "TERMSTEMPLATE");
        p.noteTemplate = extended(card, "NOTETEMPLATE");
        return p;
    }

    /**
     * The preferred one if there is one, else the first one, null if there is none.
     */
    private static <T> T first(List<T> all, T preferred) {
        return preferred != null ? preferred : all.isEmpty() ? null : all.get(0);
    }

    private static String extended(VCard card, String name) {
        RawProperty p = card.getExtendedProperty(X + name);
        return p == null ? null : text(p.getValue());
    }

    private static String text(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    /**
     * A salutation in the name ("Mr.", "Frau") as form of address, null if it is none (e.g. "Dr.").
     */
    private static Party.FormOfAddress formOf(String prefix) {
        String p = prefix == null ? "" : prefix.trim().toLowerCase(Locale.ROOT).replace(".", "");
        return switch (p) {
            case "mr", "herr", "monsieur", "m" -> Party.FormOfAddress.MALE;
            case "ms", "mrs", "miss", "frau", "madame", "mme" -> Party.FormOfAddress.FEMALE;
            default -> null;
        };
    }

    /**
     * The country as ISO code: address books write the name ("Germany", "Deutschland") or the code.
     */
    static String countryCode(String country) {
        String c = text(country);
        if (c == null)
            return null;
        if (c.length() == 2)
            return c.toUpperCase(Locale.ROOT);
        for (String code : Locale.getISOCountries()) {
            Locale l = new Locale.Builder().setRegion(code).build();
            for (Locale language : new Locale[]{Locale.ENGLISH, Locale.GERMAN, Locale.FRENCH, Locale.getDefault()})
                if (l.getDisplayCountry(language).equalsIgnoreCase(c))
                    return code;
        }
        return c;
    }

    // ---------------------------------------------------------------------------------------------- writing

    private static VCard toCard(Party p) {
        VCard card = new VCard();
        card.setFormattedName(new FormattedName(p.fullName() == null ? "" : p.fullName()));
        boolean person = p.firstName != null && !p.firstName.isBlank() || p.lastName != null && !p.lastName.isBlank();
        if (person) {
            StructuredName n = new StructuredName();
            n.setFamily(p.lastName);
            n.setGiven(p.firstName);
            if (p.title != null && !p.title.isBlank())
                n.getPrefixes().add(p.title.trim());
            card.setStructuredName(n);
        }
        if (p.name != null && !p.name.isBlank()) {
            card.setOrganization(p.name.trim());
            if (!person)
                card.setKind(Kind.org());
        }
        if (p.formOfAddress != null)
            card.setGender(switch (p.formOfAddress) {
                case FEMALE -> Gender.female();
                case MALE -> Gender.male();
                case NEUTRAL -> Gender.none();
            });
        if (p.language != null)
            card.addLanguage(p.language);
        if (p.street != null || p.zip != null || p.city != null || p.state != null || p.country != null) {
            Address a = new Address();
            a.setStreetAddress(p.street);
            a.setPostalCode(p.zip);
            a.setLocality(p.city);
            a.setRegion(p.state);
            a.setCountry(p.country);
            a.getTypes().add(AddressType.WORK);
            card.addAddress(a);
        }
        if (p.email != null && !p.email.isBlank())
            card.addEmail(p.email.trim(), EmailType.WORK);
        if (p.phone != null && !p.phone.isBlank())
            card.addTelephoneNumber(p.phone.trim(), TelephoneType.WORK);

        extended(card, "LABEL", p.label);
        extended(card, "GREETING", p.greeting);
        extended(card, "VATID", p.vatId);
        extended(card, "TAXID", p.taxId);
        extended(card, "CUSTOMERID", p.customerId);
        extended(card, "IBAN", p.iban);
        extended(card, "BIC", p.bic);
        extended(card, "ACCOUNTHOLDER", p.accountHolder);
        extended(card, "PAYMENTTERMS", p.paymentTerms);
        extended(card, "PAYMENTDAYS", p.paymentDays == null ? null : String.valueOf(p.paymentDays));
        extended(card, "REFERENCETEMPLATE", p.referenceTemplate);
        extended(card, "TERMSTEMPLATE", p.termsTemplate);
        extended(card, "NOTETEMPLATE", p.noteTemplate);
        return card;
    }

    private static void extended(VCard card, String name, String value) {
        if (value != null && !value.isBlank())
            card.addExtendedProperty(X + name, value.trim());
    }
}
