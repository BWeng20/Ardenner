package com.bw.ardenner.invoicemanager;

import com.bw.ardenner.invoice.Party;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

class EmailTextsTest {

    /**
     * The default texts are fine; each kind of mistake is found, and its part is in the filled text, too.
     */
    @Test
    void findsMistakes() {
        for (Locale language : ReminderLevel.LANGUAGES) {
            EmailTexts defaults = EmailTexts.defaults(language);
            assertEquals(List.of(), defaults.checkInvoice());
            assertEquals(List.of(), defaults.checkLetter());
        }
        EmailTexts texts = new EmailTexts("{Invoice} {subject}", "{greeting},\n{foo} {gross} } [Anhang] {dueDate:YYYY} {open {foo} [{gross}",
                "{greeting}\n{subject} {date} {gross}");
        assertEquals(List.of("{Invoice}", "{subject}", "{foo}", "}", "[Anhang]", "{dueDate:YYYY}", "{open", "[", ",,"),
                texts.checkInvoice().stream().map(EmailTexts.Finding::part).toList());
        assertEquals(List.of("{gross}"), texts.checkLetter().stream().map(EmailTexts.Finding::part).toList());
        EmailTexts example = texts.example("Musterfirma", Locale.GERMAN);
        for (EmailTexts.Finding f : texts.checkInvoice())
            assertTrue((example.subject() + example.text()).contains(f.part()), f + " in " + example);
        assertTrue(example.text().contains("119,00 EUR"), example.text());

        // The rules of the templates: optional parts and formats.
        assertEquals("Hallo 12/2026 {x}", EmailTexts.fillLetter("Hallo[, Tel. {sender.phone}] {date:MM/yyyy} {{x}}", null,
                LocalDate.of(2026, 12, 22), "", "", new Party(), Locale.GERMAN));

        // The sender: what the document doesn't have comes from the own data with the same name.
        Party seller = new Party();
        seller.name = "Musterfirma";
        seller.phone = "1";
        Party own = seller.copy();
        own.firstName = "Rita";
        own.lastName = "Chefin";
        own.phone = "2";
        String all = "{sender}|{sender.contact}|{sender.phone}|{sender.email}";
        assertEquals(List.of(), new EmailTexts("x", all, all).checkInvoice());
        assertEquals("Musterfirma|Rita Chefin|1|", EmailTexts.fillLetter(all, null, null, "", "",
                EmailTexts.sender(seller, List.of(own)), Locale.GERMAN));
        assertEquals("Musterfirma||1|", EmailTexts.fillLetter(all, null, null, "", "",
                EmailTexts.sender(seller, List.of()), Locale.GERMAN));
        assertEquals(2, new EmailTexts(" ", "", "x").checkInvoice().size());
    }
}
