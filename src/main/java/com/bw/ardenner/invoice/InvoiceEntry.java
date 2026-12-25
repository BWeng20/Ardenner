package com.bw.ardenner.invoice;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/**
 * One e-invoice found by {@link InvoiceScan}, a row of the invoice list.<br>
 * The amounts of credit notes are negative (in the XML they are positive), so all entries can simply be added up.
 * Values the file doesn't have are null.
 *
 * @param file         The PDF or XML file.
 * @param number       Invoice number (BT-1).
 * @param documentCode Invoice type code (BT-3), e.g. "380" for an invoice or "381" for a credit note.
 * @param preceding    Number of the preceding invoice (BT-25), e.g. the invoice a credit note cancels.
 * @param issueDate    Invoice issue date (BT-2).
 * @param dueDate      Payment due date (BT-9).
 * @param seller       Seller name (BT-27).
 * @param buyer        Buyer name (BT-44).
 * @param buyerId      Buyer identifier (BT-46), usually the customer number the seller gave the buyer.
 * @param net          Invoice total amount without VAT (BT-109).
 * @param tax          Invoice total VAT amount in the invoice currency (BT-110).
 * @param gross        Invoice total amount with VAT (BT-112).
 * @param payable      Amount due for payment (BT-115), e.g. without what was paid in advance. The gross amount if the
 *                     file has none.
 * @param currency     Invoice currency code (BT-5).
 * @param cashDiscounts What the buyer may deduct for paying early, from the payment terms (BT-20). Empty if nothing.
 * @param typed        True if the user typed the values, because the file has no invoice data.
 * @param error        Why the file can't be read, null if it was read. Then all other values are null, except the file
 *                     and, for an invoice whose files differ (see {@link InvoiceFiles}), the number and the seller.
 */
public record InvoiceEntry(Path file, String number, String documentCode, String preceding, LocalDate issueDate,
                           LocalDate dueDate, String seller, String buyer, String buyerId, BigDecimal net,
                           BigDecimal tax, BigDecimal gross, BigDecimal payable, String currency,
                           List<CashDiscount> cashDiscounts, boolean typed, String error) {

    public InvoiceEntry {
        if (payable == null)
            payable = gross;
        cashDiscounts = List.copyOf(cashDiscounts);
    }

    /**
     * An entry read from a file, without cash discount.
     */
    public InvoiceEntry(Path file, String number, String documentCode, String preceding, LocalDate issueDate,
                        LocalDate dueDate, String seller, String buyer, String buyerId, BigDecimal net, BigDecimal tax,
                        BigDecimal gross, BigDecimal payable, String currency, String error) {
        this(file, number, documentCode, preceding, issueDate, dueDate, seller, buyer, buyerId, net, tax, gross, payable,
                currency, List.of(), false, error);
    }

    /**
     * The same data for another file.
     */
    public InvoiceEntry withFile(Path file) {
        return new InvoiceEntry(file, number, documentCode, preceding, issueDate, dueDate, seller, buyer, buyerId, net, tax,
                gross, payable, currency, cashDiscounts, typed, error);
    }

    /**
     * The invoice type codes (UNTDID 1001) that EN 16931 counts as credit notes.
     */
    static final Set<String> CREDIT_NOTE_CODES = Set.of("81", "83", "261", "262", "296", "308", "381", "396", "420",
            "458", "532");

    /**
     * A file that looks like an e-invoice but can't be read.
     */
    public static InvoiceEntry unreadable(Path file, String error) {
        return new InvoiceEntry(file, null, null, null, null, null, null, null, null, null, null, null, null, null,
                error);
    }

    public boolean isReadable() {
        return error == null;
    }

    /**
     * If this is an invoice whose files differ, see {@link InvoiceFiles}: only then there is a number with an error.
     */
    public boolean filesDiffer() {
        return error != null && number != null;
    }

    public boolean isCreditNote() {
        return documentCode != null && CREDIT_NOTE_CODES.contains(documentCode);
    }
}
