package com.bw.ardenner.letter;

import com.bw.ardenner.invoice.SampleInvoice;

import java.time.LocalDate;

/**
 * A made-up letter for the preview of the layout editor: every field has a value. The parties are those of the sample
 * invoice, no real names or numbers.
 */
public final class SampleLetter {

    private static final String PARAGRAPH = "vielen Dank für Ihre Anfrage. Gerne bestätigen wir Ihnen den Termin und "
            + "senden Ihnen anbei die gewünschten Unterlagen. Bei Fragen erreichen Sie uns jederzeit unter der oben "
            + "genannten Telefonnummer.";

    private SampleLetter() {
    }

    /**
     * @param following True for a text long enough for a following page.
     */
    public static LetterData create(boolean following) {
        var invoice = SampleInvoice.create(1);
        LetterData d = new LetterData();
        d.sender = invoice.seller;
        d.recipient = invoice.buyer;
        d.date = LocalDate.of(2026, 3, 2);
        d.yourReference = "Anfrage vom 15.01.2026";
        d.ourReference = "EB/0042";
        d.subject = "Ihre Anfrage vom 15. Januar 2026";
        d.salutation = "{recipient.greeting}";
        StringBuilder body = new StringBuilder(PARAGRAPH);
        for (int i = 0; i < (following ? 14 : 2); ++i)
            body.append("\n\n").append(PARAGRAPH);
        d.body = body.toString();
        d.closing = "Mit freundlichen Grüßen";
        d.signer = "Erika Beispiel\nGeschäftsführerin";
        return d;
    }
}
