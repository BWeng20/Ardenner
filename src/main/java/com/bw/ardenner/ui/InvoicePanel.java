package com.bw.ardenner.ui;

import com.bw.ardenner.I18n;

import javax.swing.BorderFactory;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;

/**
 * The Invoice tab: the e-invoice of the document, read only, in two boxes. "Invoice in the document" has the status
 * line (the result of the automatic check of the invoice, see {@link InvoiceActions}), the repair of an invoice that
 * isn't valid and the help, "Invoice data" shows the invoice ({@link com.bw.ardenner.ui.invoice.InvoiceView}). Invoices are made with the E-Invoice wizard, the
 * XML file is saved or replaced in the tab Attachments.
 */
final class InvoicePanel extends JPanel {

    InvoicePanel(UI ui) {
        super(new BorderLayout(0, 5));

        // The status line of the invoice in the document: it takes the row, the text may be long.
        JPanel status = new JPanel(new GridBagLayout());
        status.setBorder(BorderFactory.createEmptyBorder(0, 5, 5, 5));
        GridBagConstraints gc = new GridBagConstraints();
        gc.gridy = 0;
        gc.anchor = GridBagConstraints.WEST;

        gc.gridx = 0;
        gc.weightx = 1;
        gc.fill = GridBagConstraints.HORIZONTAL;
        status.add(ui.invoiceStatus, gc);

        gc.gridx = 1;
        gc.weightx = 0;
        gc.fill = GridBagConstraints.NONE;
        gc.insets = new Insets(0, 5, 0, 0);
        status.add(ui.invoiceDetailsButton, gc);

        gc.gridx = 2;
        status.add(ui.invoiceRepairButton, gc);

        JPanel documentBox = new JPanel(new BorderLayout());
        documentBox.setBorder(BoxBorder.create(I18n.t("invoice.box.document")));
        documentBox.add(status, BorderLayout.CENTER);

        JPanel dataBox = new JPanel(new BorderLayout());
        dataBox.setBorder(BoxBorder.create(I18n.t("invoice.box.data")));
        JPanel data = new JPanel(new BorderLayout());
        data.setBorder(BorderFactory.createEmptyBorder(0, 5, 5, 5));
        data.add(ui.invoiceView, BorderLayout.CENTER);
        dataBox.add(data, BorderLayout.CENTER);

        // The help is in the box of the invoice in the document, like the help of the signing is in its box.
        add(new BadgedBox(documentBox, ui.invoiceHelp), BorderLayout.NORTH);
        add(dataBox, BorderLayout.CENTER);
    }
}
