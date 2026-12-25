package com.bw.ardenner.ui.invoicemanager;

import com.bw.ardenner.invoicemanager.Ledger;
import com.bw.ardenner.letter.LetterData;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

/**
 * A letter in the folder of the business. What can't be read from the file (a PDF that wasn't made by Ardenner) is
 * null.*
 */
public class Letter {

    public Path file;
    public LocalDate date;
    public String recipient;
    public String subject;
    public String reference;
    public LetterData data;
    /**
     * Why the data of the letter can't be read, null if they can or if it has none.
     */
    public String problem;

    public Letter(Path f, LocalDate date, LetterData d) {
        this.file = f;
        this.date = date;
        this.data = d;
        if ( d != null ) {
            this.recipient = d.recipient.fullName();
            this.subject = d.subject;
            this.reference = d.ourReference == null ? null : d.ourReference.trim();
        }
    }

    /**
     * True if this is the letter of the payment reminder: its reference is the invoice, its date the one of the reminder.
     */
    public boolean isLetterOf(Ledger.Reminder r) {
        return reference != null && reference.equals(r.invoice()) && r.date().equals(date);
    }

    /**
     * The letter of the payment reminder, null if there is none.
     */
    public static Letter of(Ledger.Reminder r, List<Letter> letters) {
        for (Letter l : letters)
            if (l.isLetterOf(r))
                return l;
        return null;
    }
}
