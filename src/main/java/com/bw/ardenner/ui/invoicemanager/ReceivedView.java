package com.bw.ardenner.ui.invoicemanager;

import com.bw.ardenner.I18n;
import com.bw.ardenner.invoice.InvoiceFiles;
import com.bw.ardenner.invoice.InvoiceStatus;
import com.bw.ardenner.ui.invoicelist.InvoiceTable;

import javax.swing.*;
import java.awt.BorderLayout;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The invoices the business received: imported from files (also by dropping them here), checked, and kept in the
 * folder of the business. The user notes when one was paid, types the values of a PDF that has no invoice data, and
 * deletes one that was imported by mistake.
 */
final class ReceivedView extends JPanel {

    private final InvoiceTable table;
    private final JLabel totals = new JLabel(" ");
    private final ReceivedPreview preview;
    private Map<Path, InvoiceStatus> statuses = Map.of();
    private final Action paid;
    private final Action unpaid;
    private final Action delete;
    /**
     * Types or changes the values of a PDF without invoice data.
     */
    private final Action type;
    /**
     * Pressed while the selected invoice is noted as paid; a click changes that.
     */
    private final JToggleButton paidToggle = new JToggleButton(I18n.t("manager.received.paid"));

    ReceivedView(InvoiceManagerWindow window) {
        super(new BorderLayout(0, 8));
        preview = new ReceivedPreview(window);
        setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
        table = new InvoiceTable(window, InvoiceTable.NUMBER, InvoiceTable.DATE, InvoiceTable.DUE, InvoiceTable.SELLER,
                InvoiceTable.GROSS, InvoiceTable.OPEN, InvoiceTable.LAST_PAYMENT, InvoiceTable.STATUS, InvoiceTable.CURRENCY, InvoiceTable.TYPE,
                InvoiceTable.FILES, InvoiceTable.NOTE);
        table.setColumnName(InvoiceTable.SELLER, I18n.t("manager.col.supplier"));
        // Paid or not, there are no single payments.
        table.setColumnName(InvoiceTable.LAST_PAYMENT, I18n.t("csv.paidOn"));
        table.setHideableColumns("manager-received");
        paid = new AbstractAction(I18n.t("manager.markPaid")) {
            @Override
            public void actionPerformed(ActionEvent e) {
                InvoiceFiles i = table.selectedInvoice();
                if (i != null)
                    window.settleReceived(i, true);
            }
        };
        unpaid = new AbstractAction(I18n.t("manager.received.unpaid")) {
            @Override
            public void actionPerformed(ActionEvent e) {
                InvoiceFiles i = table.selectedInvoice();
                if (i != null)
                    window.settleReceived(i, false);
            }
        };
        delete = new AbstractAction(I18n.t("manager.delete")) {
            @Override
            public void actionPerformed(ActionEvent e) {
                InvoiceFiles i = table.selectedInvoice();
                if (i != null)
                    window.deleteReceived(i);
            }
        };
        type = new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                InvoiceFiles i = table.selectedInvoice();
                if (i != null)
                    window.typeReceived(i);
            }
        };
        delete.putValue(Action.SHORT_DESCRIPTION, I18n.t("manager.received.delete.tip"));
        delete.putValue(Action.ACCELERATOR_KEY, KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0));
        table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "deleteReceived");
        table.getActionMap().put("deleteReceived", delete);
        JMenuItem show = new JMenuItem(I18n.t("manager.openContainingFolder"));
        show.addActionListener(e -> {
            InvoiceFiles i = table.selectedInvoice();
            if (i != null)
                window.openContainingFolder(i);
        });
        table.addMenuItems(new JMenuItem(paid), new JMenuItem(unpaid), new JMenuItem(type), show, new JMenuItem(delete));

        JButton importFiles = new JButton(I18n.t("manager.received.import"));
        importFiles.setToolTipText(I18n.t("manager.received.import.tip"));
        importFiles.addActionListener(e -> window.importReceived(null));
        JButton importFolder = new JButton(I18n.t("manager.received.folder"));
        importFolder.setToolTipText(I18n.t("manager.received.folder.tip"));
        importFolder.addActionListener(e -> FolderImportDialog.show(window));
        JButton folder = new JButton(I18n.t("manager.openFolder"));
        folder.addActionListener(e -> window.openReceivedFolder());
        paidToggle.setToolTipText(I18n.t("manager.received.paid.tip"));
        paidToggle.addActionListener(e -> {
            InvoiceFiles i = table.selectedInvoice();
            if (i != null)
                window.settleReceived(i, paidToggle.isSelected());
            updateActions();
        });
        // As in the invoices: on the left what is done to the selected invoice, on the right to all.
        add(new ButtonRow(List.of(paidToggle, new JButton(delete)), List.of(importFiles, importFolder, folder)),
                BorderLayout.NORTH);

        JScrollPane scroll = new JScrollPane(table);
        TransferHandler drop = new TransferHandler() {
            @Override
            public boolean canImport(TransferSupport support) {
                return support.isDataFlavorSupported(DataFlavor.javaFileListFlavor);
            }

            @Override
            public boolean importData(TransferSupport support) {
                try {
                    List<?> files = (List<?>) support.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                    List<Path> paths = new ArrayList<>();
                    for (Object f : files)
                        if (f instanceof File file && file.isFile())
                            paths.add(file.toPath());
                    // After the drop is finished: the import shows messages.
                    javax.swing.SwingUtilities.invokeLater(() -> window.importReceived(paths));
                    return !paths.isEmpty();
                } catch (Exception e) {
                    return false;
                }
            }
        };
        table.setTransferHandler(drop);
        scroll.setTransferHandler(drop);
        add(scroll, BorderLayout.CENTER);
        JLabel hint = new JLabel(I18n.t("manager.received.hint"));
        JPanel sums = new JPanel(new BorderLayout(12, 0));
        sums.add(totals, BorderLayout.CENTER);
        sums.add(hint, BorderLayout.EAST);
        JPanel bottom = new JPanel(new BorderLayout(0, 8));
        bottom.add(sums, BorderLayout.NORTH);
        bottom.add(preview, BorderLayout.CENTER);
        add(bottom, BorderLayout.SOUTH);
        table.getSelectionModel().addListSelectionListener(e -> SwingUtilities.invokeLater(this::updateActions));
        updateActions();
    }

    /**
     * @param statuses Open, overdue or paid, see {@link InvoiceManagerWindow}.
     */
    void setInvoices(Path folder, List<InvoiceFiles> invoices, Map<Path, InvoiceStatus> statuses) {
        this.statuses = statuses;
        table.setFolder(folder);
        table.setStatuses(statuses);
        table.setInvoices(invoices);
        totals.setText(InvoicesView.totals(invoices, statuses));
        updateActions();
    }

    /**
     * Selects the invoice that has the file, e.g. the one that was just imported; null to select none.
     */
    void select(Path file) {
        if (file == null)
            table.clearSelection();
        else
            table.select(file);
    }

    private void updateActions() {
        InvoiceFiles i = table.selectedInvoice();
        InvoiceStatus s = i == null ? null : statuses.get(i.data().file());
        // Not by the state: a credit note stays one, also if it was paid out.
        boolean isPaid = s != null && s.lastPayment() != null;
        paid.setEnabled(s != null && !isPaid);
        unpaid.setEnabled(isPaid);
        delete.setEnabled(i != null);
        type.setEnabled(ReceivedPreview.canType(i));
        type.putValue(Action.NAME, ReceivedPreview.typeText(i));
        paidToggle.setEnabled(s != null);
        paidToggle.setSelected(isPaid);
        preview.show(i, s);
    }
}
