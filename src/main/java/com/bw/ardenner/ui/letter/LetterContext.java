package com.bw.ardenner.ui.letter;

import com.bw.ardenner.FileState;
import com.bw.ardenner.invoicemanager.Business;
import com.bw.ardenner.invoicemanager.Ledger;

import java.nio.file.Path;

/**
 * What a letter belongs to, from its start until it is stored. The letter keeps this instead of asking the window it was
 * started in: that one can be used beside the letter, and may have another business open by then, or none.
 *
 * @param business The business the letter is stored in, null for a letter of a Toolbox window.
 * @param reminder The payment reminder that is written, null for any other letter. It gets the date of the letter.
 * @param edited   The PDF of the stored letter that is changed, null for a new letter.
 * @param opened   The files of that letter as they were opened, null for a new letter.
 */
public record LetterContext(Business business, Ledger.Reminder reminder, Path edited, FileState opened) {
}
