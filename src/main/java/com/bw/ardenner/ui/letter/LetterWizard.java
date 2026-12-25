package com.bw.ardenner.ui.letter;

import com.bw.ardenner.I18n;
import com.bw.ardenner.PdfStandardProfile;
import com.bw.ardenner.invoicemanager.Business;
import com.bw.ardenner.invoicemanager.Ledger;
import com.bw.ardenner.letter.LetterData;
import com.bw.ardenner.ui.wizard.Wizard;
import com.bw.ardenner.ui.wizard.WizardHost;

/**
 * A letter on a letter template, after DIN 5008, with a preview: see {@link LetterDialog}.
 */
public final class LetterWizard implements Wizard {

    @Override
    public String title() {
        return I18n.t("wizard.letter.title");
    }

    @Override
    public String description() {
        return I18n.t("wizard.letter.description");
    }

    @Override
    public String icon() {
        return "svg/card-letter";
    }

    @Override
    public void start(WizardHost host) {
        LetterDialog.show(host, host.profile());
    }

    /**
     * Starts with a letter that is written already in part, e.g. to a contact. Values that are null keep the defaults.
     */
    public void start(WizardHost host, LetterData data ,PdfStandardProfile profile) {
        LetterDialog.show(host, data, null, null, profile);
    }

    /**
     * Starts with the letter of a payment reminder, written already in part in both languages: when the user switches
     * the language, a subject and text that weren't changed become those of the other language.
     *
     * @param other    The letter in the other language; only its language, subject and text are used.
     * @param reminder The reminder, see {@link LetterContext}.
     */
    public void start(WizardHost host, LetterData data, LetterData other, Ledger.Reminder reminder,
                      PdfStandardProfile profile) {
        LetterDialog.show(host, data, other, reminder, profile);
    }

    /**
     * Brings the window to the front in which the payment reminder of an invoice is being written.
     *
     * @return False if there is none.
     */
    public static boolean showReminder(Business business, String invoice) {
        return LetterDialog.showReminder(business, invoice);
    }

    /**
     * Changes a letter that is stored already, with its own template.
     */
    public void edit(WizardHost host, LetterData letter, LetterContext context, PdfStandardProfile profile) {
        LetterDialog.edit(host, letter, context, profile);
    }
}
