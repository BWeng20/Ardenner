package com.bw.ardenner.invoice;

import com.bw.ardenner.I18n;

import java.util.List;

/**
 * Something the check of an e-invoice found.
 *
 * @param error True if the invoice isn't valid because of it, false for a warning.
 * @param text  What is wrong, in the language of the user interface. At the end the rule, as the validator names it,
 *              e.g. "[BR-02]".
 * @param terms The business terms it is about, the one to change first, e.g. "BT-1". Empty if it isn't about values of
 *              the invoice.
 * @param path  The place of the value in the XML, see {@link InvoiceData.XmlField#path()}. Null if there is none, e.g.
 *              if a value is missing.
 * @param item  The line it is about, from 1; the first one if there are more. 0 if it is about none.
 * @param pdf   True if it is about the PDF, not about the invoice data in it.
 */
public record InvoiceFinding(boolean error, String text, List<String> terms, String path, int item, boolean pdf) {

    /**
     * The text with its kind in front, for lists without icons, e.g. "Warning: ...".
     */
    public String line() {
        return I18n.t(error ? "finding.error" : "finding.warning", text);
    }
}
