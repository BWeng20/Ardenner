package com.bw.ardenner.invoicemanager;

import com.bw.ardenner.invoice.Party;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Contacts as vCards: written and read again without loss, and a card of another address book doesn't clear what it
 * doesn't have. All data is made up.
 */
class VCardsTest {

    @Test
    void roundTripAndMergeOfAForeignCard(@TempDir Path dir) throws Exception {
        Party p = new Party();
        p.name = "Lumi Handel GmbH";
        p.label = "Berlin";
        p.formOfAddress = Party.FormOfAddress.FEMALE;
        p.title = "Dr.";
        p.firstName = "Erika";
        p.lastName = "Muster";
        p.greeting = "Liebe Erika,";
        p.language = "en";
        p.street = "Beispielweg 1";
        p.zip = "12345";
        p.city = "Musterstadt";
        p.country = "AT";
        p.vatId = "ATU12345678";
        p.email = "erika@example.com";
        p.phone = "+43 1 234567";
        p.customerId = "K-0007";
        p.iban = "AT611904300234573201";
        p.paymentTerms = "Zahlbar in 14 Tagen; ohne Abzug";
        p.paymentDays = 14;

        Path file = dir.resolve("contacts.vcf");
        VCards.write(file, List.of(p));
        List<Party> read = VCards.read(file);
        Assertions.assertEquals(1, read.size());
        Party r = read.get(0);
        Assertions.assertTrue(r.sameIdentity(p));
        Assertions.assertEquals(p.formOfAddress, r.formOfAddress);
        Assertions.assertEquals(p.title, r.title);
        Assertions.assertEquals(p.firstName, r.firstName);
        Assertions.assertEquals(p.greeting, r.greeting);
        Assertions.assertEquals("en", r.language);
        Assertions.assertEquals(p.street, r.street);
        Assertions.assertEquals(p.country, r.country);
        Assertions.assertEquals(p.vatId, r.vatId);
        Assertions.assertEquals(p.customerId, r.customerId);
        Assertions.assertEquals(p.iban, r.iban);
        Assertions.assertEquals(p.paymentTerms, r.paymentTerms);
        Assertions.assertEquals(p.paymentDays, r.paymentDays);

        // A vCard 3.0 of another program: organization, a new address with the country as name, no VAT ID.
        Path foreign = dir.resolve("foreign.vcf");
        Files.writeString(foreign, """
                BEGIN:VCARD
                VERSION:3.0
                FN:Lumi Handel GmbH
                ORG:Lumi Handel GmbH
                ADR;TYPE=WORK:;;Neue Straße 5;Wien;;1010;Österreich
                EMAIL:info@example.com
                END:VCARD
                BEGIN:VCARD
                VERSION:3.0
                FN:Max Beispiel
                N:Beispiel;Max;;Herr;
                END:VCARD
                """.replace("\n", "\r\n"), StandardCharsets.UTF_8);
        Party known = p.copy();
        known.label = null;
        List<Party> contacts = new ArrayList<>(List.of(known));
        int added = Contacts.merge(VCards.read(foreign), contacts);

        Assertions.assertEquals(1, added);
        Assertions.assertEquals("Neue Straße 5", known.street);
        Assertions.assertEquals("AT", known.country);
        Assertions.assertEquals("info@example.com", known.email);
        // What the card doesn't have stays, the customer number is the one of the business.
        Assertions.assertEquals("ATU12345678", known.vatId);
        Assertions.assertEquals("Zahlbar in 14 Tagen; ohne Abzug", known.paymentTerms);
        Assertions.assertEquals("K-0007", known.customerId);
        Assertions.assertEquals("en", known.language);
        Party max = contacts.get(1);
        Assertions.assertEquals("Max", max.firstName);
        Assertions.assertEquals(Party.FormOfAddress.MALE, max.formOfAddress);
        Assertions.assertNull(max.customerId);
        Assertions.assertTrue(max.asBuyer);
        Assertions.assertFalse(max.asSeller);
    }
}
