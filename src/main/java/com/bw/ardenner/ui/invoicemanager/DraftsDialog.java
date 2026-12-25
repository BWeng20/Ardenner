package com.bw.ardenner.ui.invoicemanager;

import com.bw.ardenner.I18n;
import com.bw.ardenner.invoicemanager.InvoiceDraft;
import com.bw.ardenner.ui.UI;
import com.bw.ardenner.ui.invoicelist.InvoiceTable;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.List;

/**
 * The drafts of invoices: the user goes on with one or deletes it.
 */
final class DraftsDialog extends JDialog {

    private List<InvoiceDraft> drafts;
    private final Model model = new Model();
    private final JTable table = new JTable(model) {
        /**
         * The whole reason why a draft can't be read: the column may be too narrow.
         */
        @Override
        public String getToolTipText(MouseEvent e) {
            int row = rowAtPoint(e.getPoint());
            return row < 0 || drafts.get(row).problem == null ? null : drafts.get(row).problem;
        }
    };
    private final JButton goOn = new JButton(I18n.t("drafts.continue"));
    private final JButton delete = new JButton(I18n.t("manager.delete"));

    private final class Model extends AbstractTableModel {

        private final DateTimeFormatter times = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM,
                FormatStyle.SHORT).withLocale(I18n.getLocale());

        @Override
        public int getRowCount() {
            return drafts.size();
        }

        @Override
        public int getColumnCount() {
            return 4;
        }

        @Override
        public String getColumnName(int column) {
            return I18n.t(switch (column) {
                case 0 -> "drafts.saved";
                case 1 -> "manager.col.customer";
                case 2 -> "invoiceList.col.gross";
                default -> "invoiceList.col.number";
            });
        }

        @Override
        public Object getValueAt(int row, int column) {
            InvoiceDraft d = drafts.get(row);
            if (column == 0)
                return times.format(d.saved);
            if (d.problem != null)
                return column == 1 ? d.problem : "";
            return switch (column) {
                case 1 -> d.data.buyer.fullName();
                case 2 -> amount(d);
                default -> d.data.number;
            };
        }
    }

    /**
     * Shows the drafts of the business that is open; returns when the dialog is closed.
     */
    static void show(InvoiceManagerWindow window) {
        new DraftsDialog(window).setVisible(true);
    }

    private DraftsDialog(InvoiceManagerWindow window) {
        super(window, I18n.t("drafts.title"), ModalityType.APPLICATION_MODAL);
        drafts = window.drafts();
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setFillsViewportHeight(true);
        DefaultTableCellRenderer right = new DefaultTableCellRenderer();
        right.setHorizontalAlignment(SwingConstants.RIGHT);
        table.getColumnModel().getColumn(2).setCellRenderer(right);
        int[] widths = {140, 260, 110, 130};
        for (int i = 0; i < widths.length; ++i)
            table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        table.getSelectionModel().addListSelectionListener(e -> updateButtons());
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e) && table.rowAtPoint(e.getPoint()) >= 0)
                    goOn.doClick();
            }
        });
        // Not the next row, as in every table.
        table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "none");
        table.registerKeyboardAction(e -> goOn.doClick(), KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0),
                JComponent.WHEN_FOCUSED);
        table.registerKeyboardAction(e -> delete.doClick(), KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0),
                JComponent.WHEN_FOCUSED);

        goOn.addActionListener(e -> {
            InvoiceDraft d = selected();
            dispose();
            window.continueDraft(d);
        });
        delete.addActionListener(e -> {
            int row = table.getSelectedRow();
            if (!window.deleteDraft(selected()))
                return;
            drafts = window.drafts();
            if (drafts.isEmpty())
                dispose();
            else
                show(Math.min(row, drafts.size() - 1));
        });
        JButton close = new JButton(I18n.t("common.close"));
        close.addActionListener(e -> dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 6, 0));
        buttons.add(goOn);
        buttons.add(delete);
        buttons.add(close);

        JScrollPane scroll = new JScrollPane(table);
        scroll.setPreferredSize(new Dimension(660, 200));
        JPanel content = new JPanel(new BorderLayout(0, 10));
        content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        content.add(scroll, BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        setContentPane(content);
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        show(0);
        pack();
        UI.place(this, window);
    }

    private void show(int row) {
        model.fireTableDataChanged();
        table.setRowSelectionInterval(row, row);
        updateButtons();
    }

    private InvoiceDraft selected() {
        return drafts.get(table.getSelectedRow());
    }

    private void updateButtons() {
        int row = table.getSelectedRow();
        goOn.setEnabled(row >= 0 && drafts.get(row).problem == null);
        delete.setEnabled(row >= 0);
    }

    /**
     * What the buyer has to pay so far, with VAT.
     */
    static String amount(InvoiceDraft draft) {
        return InvoiceTable.amountFormat().format(draft.data.totals().gross())
                + (draft.data.currency == null ? "" : " " + draft.data.currency);
    }
}
