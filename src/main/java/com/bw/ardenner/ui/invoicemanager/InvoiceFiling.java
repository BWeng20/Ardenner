package com.bw.ardenner.ui.invoicemanager;

import com.bw.ardenner.Errors;
import com.bw.ardenner.I18n;
import com.bw.ardenner.Log;
import com.bw.ardenner.invoice.InvoiceEntry;
import com.bw.ardenner.invoice.InvoiceScan;
import com.bw.ardenner.invoicemanager.Business;
import com.bw.ardenner.invoicemanager.BusinessSettings;

import javax.swing.JOptionPane;
import java.awt.Component;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Path;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;

/**
 * Stores an issued invoice in the invoice folder of a business, see {@link Business#storeInvoice}. This is the only
 * way an invoice number is used up: the counter of the business moves on, however the invoice was made (invoice
 * wizard in the Invoice Manager or in Ardenner, "File in Invoice Manager" of a PDF window).
 */
public final class InvoiceFiling {

    private InvoiceFiling() {
    }

    /**
     * Reads the invoice of a PDF. If there is none or it can't be read, the user is told.
     *
     * @param title The title of the messages.
     * @return The invoice, null if there is none.
     */
    public static InvoiceEntry read(Component parent, String title, byte[] pdf) {
        try {
            InvoiceEntry entry = InvoiceScan.readPdf(pdf);
            if (entry == null)
                JOptionPane.showMessageDialog(parent, I18n.t("filing.noInvoice"), title, JOptionPane.WARNING_MESSAGE);
            return entry;
        } catch (IOException e) {
            Log.exception(e);
            JOptionPane.showMessageDialog(parent, I18n.t("manager.storeFailed", Errors.reason(e)), title,
                    JOptionPane.ERROR_MESSAGE);
            return null;
        }
    }

    /**
     * Stores the invoice in the folder of the business, if its number is not used yet, and notes it in the settings.
     * Problems are told to the user. If the settings can't be read, e.g. because the folder is gone, nothing is stored.
     * But an invoice that is in the folder counts as stored, also if the settings can't be saved then.
     *
     * @param title     The title of the messages.
     * @param entry     The invoice of the PDF, see {@link #read}.
     * @param recurring The recurring invoice whose next one this is, as it was when the user started, null if none.
     * @return The file, null if the invoice was not stored.
     */
    public static Path store(Component parent, String title, Business business, byte[] pdf, InvoiceEntry entry,
                             BusinessSettings.Recurring recurring) {
        if (entry.number() == null || entry.number().isBlank()) {
            JOptionPane.showMessageDialog(parent, I18n.t("manager.noNumber"), title, JOptionPane.WARNING_MESSAGE);
            return null;
        }
        BusinessSettings draft;
        Path file;
        // False if another program did it meanwhile: the date would move on twice.
        boolean moveOn = recurring != null;
        try {
            // Read again: another program may have stored an invoice meanwhile.
            if (Business.numbers(business.readInvoices()).contains(entry.number().trim())) {
                JOptionPane.showMessageDialog(parent, I18n.t("manager.numberUsed", entry.number()), title,
                        JOptionPane.WARNING_MESSAGE);
                return null;
            }
            draft = business.edit();
            BusinessSettings.Recurring now = recurring == null ? null : draft.recurringOf(recurring.invoice());
            if (now != null && now.next().isAfter(recurring.next())) {
                if (JOptionPane.showConfirmDialog(parent, I18n.t("manager.repeat.again", now.invoice(), now.next()
                        .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(I18n.getLocale()))),
                        title, JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION)
                    return null;
                moveOn = false;
            }
            file = business.storeInvoice(pdf, entry);
        } catch (FileAlreadyExistsException e) {
            JOptionPane.showMessageDialog(parent, I18n.t("manager.fileExists", e.getMessage()), title,
                    JOptionPane.WARNING_MESSAGE);
            return null;
        } catch (IOException e) {
            Log.exception(e);
            JOptionPane.showMessageDialog(parent, I18n.t("manager.storeFailed", Errors.reason(e)), title,
                    JOptionPane.ERROR_MESSAGE);
            return null;
        }
        try {
            draft.invoiceStored(entry);
            if (moveOn)
                draft.recurringWritten(recurring.invoice());
            business.save(draft);
        } catch (IOException e) {
            Log.exception(e);
            String message = I18n.t("manager.storedOnly", entry.number(), business.settingsFile(), Errors.reason(e));
            if (moveOn)
                message += "\n\n" + I18n.t("manager.storedOnly.recurring", recurring.invoice());
            JOptionPane.showMessageDialog(parent, message, title, JOptionPane.WARNING_MESSAGE);
        }
        return file;
    }
}
