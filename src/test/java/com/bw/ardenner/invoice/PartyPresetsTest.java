package com.bw.ardenner.invoice;

import com.bw.ardenner.template.TextTemplate;
import com.bw.ardenner.template.model.FieldDef;
import java.util.Locale;
import java.util.Map;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Loading and saving the party presets of {@link InvoiceData}: one list for sellers and buyers.
 */
class PartyPresetsTest {

    @TempDir
    Path dir;

    @Test
    void saveAndLoad() throws Exception {
        Party a = InvoiceDataTest.sample().seller;
        a.asBuyer = false;
        Party b = InvoiceDataTest.sample().buyer;
        b.asSeller = false;
        Party both = new Party();
        both.name = "Second Testfirma";
        both.country = "AT";

        Path folder = dir.resolve("settings"), file = folder.resolve("parties.json");
        Assertions.assertThrows(IOException.class, () -> InvoiceData.saveParties(file, List.of(a, b, both)));
        Assertions.assertFalse(Files.exists(folder), "a business that was moved isn't made again");
        Files.createDirectory(folder);
        InvoiceData.saveParties(file, List.of(a, b, both));
        String json = Files.readString(file, StandardCharsets.UTF_8);
        Assertions.assertTrue(json.contains("\"parties\""), json);
        Assertions.assertFalse(json.contains("null"), "empty values are not written: " + json);
        Assertions.assertTrue(json.contains("\"asBuyer\" : false"), "false flags are written: " + json);

        List<Party> loaded = InvoiceData.loadParties(file);
        Assertions.assertEquals(3, loaded.size());
        Party la = loaded.get(0);
        Assertions.assertEquals(a.name, la.name);
        Assertions.assertEquals(a.city, la.city);
        Assertions.assertEquals(a.vatId, la.vatId);
        Assertions.assertEquals(a.iban, la.iban);
        Assertions.assertEquals(a.contactName(), la.contactName());
        Assertions.assertEquals("AT", loaded.get(2).country);
        Assertions.assertNull(loaded.get(2).street);

        // Roles
        Assertions.assertTrue(la.hasRole(Role.SELLER));
        Assertions.assertFalse(la.hasRole(Role.BUYER));
        Assertions.assertFalse(loaded.get(1).hasRole(Role.SELLER));
        Assertions.assertTrue(loaded.get(1).hasRole(Role.BUYER));
        Assertions.assertTrue(loaded.get(2).hasRole(Role.SELLER) && loaded.get(2).hasRole(Role.BUYER),
                "new entries are offered in both roles");
    }

    @Test
    void personWithoutCompany(@TempDir Path dir) throws Exception {
        // Presets of earlier versions have the contact person in one text.
        Path file = dir.resolve("parties.json");
        Files.writeString(file, "{\"parties\": [{\"contactName\": \"Anna Maria Muster\"}]}", StandardCharsets.UTF_8);
        Party p = InvoiceData.loadParties(file).get(0);
        Assertions.assertEquals("Anna Maria", p.firstName);
        Assertions.assertEquals("Muster", p.lastName);
        Assertions.assertEquals("Anna Maria Muster", p.fullName());

        // The name of the invoice is the one of the person, reading it doesn't make a company of it.
        InvoiceData d = SampleInvoice.create(1);
        d.buyer.name = null;
        d.buyer.firstName = "Anna";
        d.buyer.lastName = "Muster";
        Party read = InvoiceData.fromXml(d.toXml()).buyer;
        Assertions.assertNull(read.name);
        Assertions.assertEquals("Anna Muster", read.fullName());
    }

    @Test
    void greetingAndGenderInTexts() {
        Party p = new Party();
        p.firstName = "Erika";
        p.lastName = "Muster";
        Assertions.assertEquals("Sehr geehrte Damen und Herren,", Salutations.greeting(p, Locale.GERMAN));
        p.formOfAddress = Party.FormOfAddress.FEMALE;
        p.title = "Dr.";
        Assertions.assertEquals("Sehr geehrte Frau Dr. Muster,", Salutations.greeting(p, Locale.GERMAN));
        Assertions.assertEquals("Dear Dr. Muster,", Salutations.greeting(p, Locale.ENGLISH));
        Assertions.assertEquals("Frau Dr. Erika Muster", Salutations.addressName(p, Locale.GERMAN));

        TextTemplate t = TextTemplate.parse("{buyer.gender:Liebe|Lieber|Hallo} Erika",
                Map.of("buyer.gender", FieldDef.Format.CHOICE));
        Assertions.assertEquals("Liebe Erika", t.fill(Map.of("buyer.gender", "female"), Map.of(), Map.of(), Locale.GERMAN));
        Assertions.assertEquals("Hallo Erika", t.fill(Map.of(), Map.of(), Map.of(), Locale.GERMAN));
    }

    private static Party party(String name, String label, String street, String city) {
        Party p = new Party();
        p.name = name;
        p.label = label;
        p.street = street;
        p.city = city;
        return p;
    }

    @Test
    void bestMatch() {
        Party berlin = party("ACME", "Berlin", "Main St 1", "Berlin");
        Party munich = party("ACME", "Munich", "Side St 2", "Munich");
        Party other = party("Other", null, "Main St 1", "Berlin");
        List<Party> all = List.of(other, berlin, munich);

        Assertions.assertSame(munich, Party.findBestMatch(all, party("acme ", null, "Side St 2", null), null));
        // An edited field still finds the version with the most equal values.
        Assertions.assertSame(munich, Party.findBestMatch(all, party("ACME", null, "Changed", "Munich"), null));
        Assertions.assertSame(berlin, Party.findBestMatch(all, party("ACME", null, "Main St 1", "Berlin"), null));
        Assertions.assertNull(Party.findBestMatch(all, party("Unknown", null, "Main St 1", "Berlin"), null));
        Assertions.assertNull(Party.findBestMatch(all, party(" ", null, null, null), null));

        // No equal values: the first one, unless the role decides.
        Assertions.assertSame(berlin, Party.findBestMatch(all, party("ACME", null, null, null), Role.SELLER));
        munich.asBuyer = true;
        berlin.asBuyer = false;
        Assertions.assertSame(munich, Party.findBestMatch(all, party("ACME", null, null, null), Role.BUYER));

        // Fewer conflicts win at an equal count.
        Party a = party("Z", "a", "S", "C1");
        Party b = party("Z", "b", "S", null);
        Assertions.assertSame(b, Party.findBestMatch(List.of(a, b), party("Z", null, "S", "C2"), null));

        Party iban = party("I", null, null, null);
        iban.iban = "DE02 1203 0000 0000 2020 51";
        Party probe = party("I", null, null, null);
        probe.iban = "de02120300000000202051";
        Assertions.assertSame(iban, Party.findBestMatch(List.of(party("I", "x", "S", null), iban), probe, null));
    }
}
