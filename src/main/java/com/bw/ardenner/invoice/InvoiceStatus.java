package com.bw.ardenner.invoice;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Where an issued invoice stands: what was paid, what is open, when it is due. Calculated from the invoices and the
 * payments that were noted, see com.bw.ardenner.invoicemanager.Ledger.
 *
 * @param state    The state.
 * @param paid     The sum of the payments.
 * @param credited The sum of the credit notes that refer to the invoice (BT-25), e.g. a cancellation invoice.
 * @param open     What is still to be paid, 0 if nothing.
 * @param due      When it is due: the due date of the invoice, else its issue date plus the days for payment of the
 *                 business. Null if unknown.
 * @param lastPayment The date of the last payment, null if there was none.
 * @param reminder The level of the last payment reminder, 0 if there was none.
 * @param reminded The date of the last payment reminder, null if there was none.
 * @param remind   True if the next payment reminder is due: the invoice is overdue, there is a next level, and its days
 *                 have passed since the due date or the last reminder.
 */
public record InvoiceStatus(State state, BigDecimal paid, BigDecimal credited, BigDecimal open, LocalDate due,
                            LocalDate lastPayment, int reminder, LocalDate reminded, boolean remind) {

    public enum State {
        /**
         * Nothing paid yet, not due yet.
         */
        OPEN,
        /**
         * Paid in part, not due yet.
         */
        PARTLY_PAID,
        /**
         * Not (fully) paid, and the due date is past.
         */
        OVERDUE,
        PAID,
        /**
         * Cancelled by a credit note for the whole amount.
         */
        CANCELLED,
        /**
         * A credit note itself, e.g. a cancellation invoice: there is nothing to pay.
         */
        CREDIT_NOTE;

        /**
         * True for the states with an amount still to be paid.
         */
        public boolean isOpen() {
            return this == OPEN || this == PARTLY_PAID || this == OVERDUE;
        }
    }
}
