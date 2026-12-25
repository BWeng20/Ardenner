package com.bw.ardenner.ui.invoice;

import com.bw.ardenner.FileState;
import com.bw.ardenner.invoicemanager.Business;
import com.bw.ardenner.invoicemanager.BusinessSettings;

import java.nio.file.Path;

/**
 * What an invoice belongs to, from its start until it is stored. The wizard keeps this instead of asking the window it
 * was started in: that one can be used beside the wizard, and may have another business open by then, or none.
 *
 * @param business  The business the invoice is stored in.
 * @param recurring The recurring invoice whose next one it is, as it was at the start, null for any other invoice.
 * @param draft     The file of the draft the invoice is stored in so far, null if it isn't.
 * @param opened    That file as it was read or written last, null if there is none.
 */
public record InvoiceContext(Business business, BusinessSettings.Recurring recurring, Path draft, FileState opened) {
}
