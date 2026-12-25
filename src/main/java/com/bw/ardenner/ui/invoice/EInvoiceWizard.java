package com.bw.ardenner.ui.invoice;

import com.bw.ardenner.FileState;
import com.bw.ardenner.I18n;
import com.bw.ardenner.invoice.InvoiceData;
import com.bw.ardenner.invoice.Party;
import com.bw.ardenner.invoicemanager.Business;
import com.bw.ardenner.invoicemanager.BusinessSettings;
import com.bw.ardenner.invoicemanager.InvoiceDraft;
import com.bw.ardenner.ui.wizard.Wizard;
import com.bw.ardenner.ui.wizard.WizardHost;

import java.nio.file.Path;

/**
 * The E-Invoice wizard: a new invoice on a letterhead template or on an empty page, an invoice attached to an existing
 * PDF, or an invoice from an XML file; seller, buyer, items, payment, template and review in seven steps, and for
 * experts all values of the XML in a dialog. An invoice that isn't finished can be stored as a draft. The steps are made
 * by {@link InvoiceWizardSession}.
 */
public final class EInvoiceWizard implements Wizard {

    @Override
    public String title() {
        return I18n.t("wizard.invoice.title");
    }

    @Override
    public String description() {
        return I18n.t("wizard.invoice.description");
    }

    @Override
    public String icon() {
        return "svg/card-invoice";
    }

    @Override
    public void start(WizardHost host) {
        new InvoiceWizardSession(host, new InvoiceContext(host.business(), null, null, null)).open();
    }

    /**
     * Starts with the given data instead of a new invoice, e.g. a cancellation invoice.
     *
     * @param data      What {@link InvoiceData#fromXml} read, with the changes of the caller. It has the next free number.
     * @param name      What the data is, shown in the first step.
     * @param recurring The recurring invoice whose next one this is, null for any other.
     */
    public void start(WizardHost host, InvoiceData data, String name, BusinessSettings.Recurring recurring) {
        new InvoiceWizardSession(host, new InvoiceContext(host.business(), recurring, null, null), data, name).open();
    }

    /**
     * Starts a new invoice to the buyer.
     */
    public void start(WizardHost host, Party buyer) {
        new InvoiceWizardSession(host, new InvoiceContext(host.business(), null, null, null), buyer).open();
    }

    /**
     * Goes on with a draft of the business that is open.
     *
     * @param opened The file of the draft as it was read.
     */
    public void start(WizardHost host, InvoiceDraft draft, FileState opened) {
        new InvoiceWizardSession(host, new InvoiceContext(host.business(), draft.recurring, draft.file, opened),
                draft).open();
    }

    /**
     * Brings the window to the front in which a draft is open.
     *
     * @return False if there is none.
     */
    public static boolean showDraft(Path draft) {
        return InvoiceWizardSession.showDraft(draft);
    }

    /**
     * Brings the window to the front in which the next invoice of a recurring one is being written.
     *
     * @return False if there is none.
     */
    public static boolean showRecurring(Business business, BusinessSettings.Recurring recurring) {
        return InvoiceWizardSession.showRecurring(business, recurring);
    }
}
