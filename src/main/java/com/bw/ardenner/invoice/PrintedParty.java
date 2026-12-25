package com.bw.ardenner.invoice;

import com.bw.ardenner.template.FieldFormats;
import com.bw.ardenner.template.model.FieldDef;
import com.bw.ardenner.template.model.TemplateField;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A copy of a party as a document prints it: with its address. A document may empty values of the copy that it
 * doesn't print; the name stays that of the party.
 */
public class PrintedParty extends Party {

    private final String fullName;
    private final boolean withPerson;
    private final boolean withCountry;

    /**
     * @param withPerson  True to name the contact person below the company in the address, with its form of address
     *                    (the recipient).
     * @param withCountry True if the address has the country: if the parties are in different countries.
     */
    public PrintedParty(Party p, boolean withPerson, boolean withCountry) {
        copyFrom(p);
        fullName = p.fullName();
        this.withPerson = withPerson;
        this.withCountry = withCountry;
    }

    /**
     * True if the parties are in different countries: then the addresses have the country.
     */
    public static boolean abroad(Party a, Party b) {
        return isSet(a.country) && isSet(b.country) && !a.country.trim().equalsIgnoreCase(b.country.trim());
    }

    @Override
    public String fullName() {
        return fullName;
    }

    /**
     * Name, street, zip and city, country: one item per line. The state is not part of it, as in German addresses; it
     * has a field of its own.
     */
    @TemplateField(order = 0, kind = FieldDef.Kind.BLOCK, label = false, joinable = true, shortName = true)
    public String address(Locale language) {
        List<String> lines = new ArrayList<>();
        String person = withPerson ? Salutations.addressName(this, language) : null;
        if (isSet(name))
            lines.add(name.trim());
        else if (person == null && isSet(fullName))
            lines.add(fullName);
        if (person != null)
            lines.add(person);
        if (isSet(street))
            lines.add(street.trim());
        String place = ((isSet(zip) ? zip.trim() + " " : "") + (isSet(city) ? city.trim() : "")).trim();
        if (!place.isEmpty())
            lines.add(place);
        if (withCountry && isSet(country))
            lines.add(FieldFormats.country(country, language));
        return String.join("\n", lines);
    }

    private static boolean isSet(String s) {
        return s != null && !s.isBlank();
    }
}
