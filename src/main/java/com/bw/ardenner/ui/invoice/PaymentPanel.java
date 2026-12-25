package com.bw.ardenner.ui.invoice;

import com.bw.ardenner.I18n;
import com.bw.ardenner.ui.LafStyle;

import javax.swing.JLabel;

/**
 * Due date, payment terms, cash discount and payment reference; the bank account is part of the seller. The step "Payment" of the
 * E-Invoice wizard.
 */
class PaymentPanel extends FormPanel {

    PaymentPanel(InvoiceFields fields) {
        super(true);
        compactRow(I18n.t("invoice.dueDate"), fields.dueDate());
        row(I18n.t("invoice.paymentTerms"), fields.paymentTerms());
        compactRow(I18n.t("invoice.cashDiscount"), fields.cashDiscount());
        row(I18n.t("paymentCode.text"), fields.paymentReference());
        JLabel hint = new JLabel(I18n.t("wizard.payment.bankHint"));
        LafStyle.foreground(hint, "Label.disabledForeground");
        row("", hint);
    }
}
