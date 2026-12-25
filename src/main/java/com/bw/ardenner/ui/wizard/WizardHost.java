package com.bw.ardenner.ui.wizard;

import com.bw.ardenner.PdfStandardProfile;
import com.bw.ardenner.invoicemanager.Business;
import com.bw.ardenner.letter.LetterData;
import com.bw.ardenner.letter.LetterFiles;
import com.bw.ardenner.ui.invoice.InvoiceContext;
import com.bw.ardenner.ui.letter.LetterContext;

import java.awt.Window;
import java.nio.file.Path;

/**
 * The window a wizard runs in, and what it gives the wizard: a Toolbox window or the one of the Invoice Manager. The
 * wizards only use this, so they work in both. The e-invoice wizard runs only in the Invoice Manager.
 */
public interface WizardHost {

    /**
     * The window the dialogs of the wizard belong to.
     */
    Window window();

    /**
     * The business whose identities (sellers) and contacts (buyers) the wizards offer: the open one of the Invoice
     * Manager. Null for a Toolbox window: the letter wizard lets the user choose the business.
     * <p>
     * It is the one that is open now. A wizard whose window isn't modal asks for it only once, when it starts, and
     * keeps it, see {@link LetterContext} and {@link InvoiceContext}: later the user may have opened another one.
     */
    Business business();

    /**
     * Takes a document the wizard made.
     *
     * @return False if the user declined, e.g. to replace the open document, or it couldn't be stored. The wizard then
     * stays open.
     */
    boolean openGenerated(byte[] pdf);

    /**
     * Takes a letter the wizard made. The PDF has nothing that is only for the program, as it is sent to a customer: a
     * host that keeps letters keeps their data beside them, see {@link LetterFiles}.
     *
     * @param letter  The data of the letter.
     * @param context What the letter belongs to since it was started.
     * @return As {@link #openGenerated(byte[])}.
     */
    default boolean openGenerated(byte[] pdf, LetterData letter, LetterContext context) {
        return openGenerated(pdf);
    }

    /**
     * Stores an invoice the wizard made. Only the Invoice Manager runs the e-invoice wizard.
     *
     * @param context What the invoice belongs to since it was started.
     * @return As {@link #openGenerated(byte[])}.
     */
    default boolean openGenerated(byte[] pdf, InvoiceContext context) {
        return openGenerated(pdf);
    }

    /**
     * Called after the e-invoice wizard stored an invoice that isn't finished as a draft.
     */
    default void draftStored(InvoiceContext context) {
    }

    /**
     * Opens an existing PDF, the Invoice Manager also an invoice that is only an XML file.
     *
     * @return False if it wasn't opened.
     */
    boolean openFile(Path file);

    /**
     * The profile to be used for pdf generation
     */
    PdfStandardProfile profile();
}
