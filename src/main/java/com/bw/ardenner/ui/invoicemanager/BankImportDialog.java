package com.bw.ardenner.ui.invoicemanager;

import com.bw.ardenner.I18n;
import com.bw.ardenner.invoicemanager.BankStatement;
import com.bw.ardenner.ui.invoicelist.InvoiceTable;

import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.SwingConstants;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.text.NumberFormat;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.List;

/**
 * The credits of bank statements and the invoices they pay, see {@link BankStatement#match}: the user chooses which
 * are noted as payments. A credit without invoice can't be chosen; one the ledger has already is not chosen at first.
 */
final class BankImportDialog {

    private BankImportDialog() {
    }

    /**
     * The invoice of a credit, and what the user should know about it.
     */
    private static String invoiceText(BankStatement.Match m) {
        if (m.invoice() == null)
            return I18n.t("manager.bank.noInvoice");
        List<String> notes = new ArrayList<>();
        if (m.known())
            notes.add(I18n.t("manager.bank.known"));
        else if (!m.byNumber())
            notes.add(I18n.t("manager.bank.byAmount"));
        if (m.cashDiscount() && !m.known())
            notes.add(I18n.t("manager.bank.cashDiscount"));
        return m.invoice().data().number() + " – " + m.invoice().data().buyer()
                + (notes.isEmpty() ? "" : " (" + String.join(", ", notes) + ")");
    }

    /**
     * @return The chosen matches, all with an invoice; empty if the user cancelled.
     */
    static List<BankStatement.Match> choose(Component parent, List<BankStatement.Match> matches) {
        boolean[] chosen = new boolean[matches.size()];
        int found = 0;
        for (int i = 0; i < chosen.length; ++i) {
            BankStatement.Match m = matches.get(i);
            chosen[i] = m.invoice() != null && !m.known();
            if (m.invoice() != null)
                ++found;
        }
        NumberFormat amounts = InvoiceTable.amountFormat();
        DateTimeFormatter dates = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(I18n.getLocale());
        AbstractTableModel model = new AbstractTableModel() {
            @Override
            public int getRowCount() {
                return matches.size();
            }

            @Override
            public int getColumnCount() {
                return 6;
            }

            @Override
            public String getColumnName(int column) {
                return I18n.t("manager.bank.col." + column);
            }

            @Override
            public Class<?> getColumnClass(int column) {
                return column == 0 ? Boolean.class : String.class;
            }

            @Override
            public boolean isCellEditable(int row, int column) {
                return column == 0 && matches.get(row).invoice() != null;
            }

            @Override
            public void setValueAt(Object value, int row, int column) {
                chosen[row] = Boolean.TRUE.equals(value);
            }

            @Override
            public Object getValueAt(int row, int column) {
                BankStatement.Match m = matches.get(row);
                BankStatement.Credit c = m.credit();
                return switch (column) {
                    case 0 -> chosen[row];
                    case 1 -> dates.format(c.date());
                    case 2 -> amounts.format(c.amount()) + (c.currency() == null ? "" : " " + c.currency());
                    case 3 -> c.payer();
                    case 4 -> c.text();
                    default -> invoiceText(m);
                };
            }
        };
        JTable table = new JTable(model);
        int[] widths = {30, 90, 100, 170, 300, 260};
        for (int c = 0; c < widths.length; ++c)
            table.getColumnModel().getColumn(c).setPreferredWidth(widths[c]);
        DefaultTableCellRenderer right = new DefaultTableCellRenderer();
        right.setHorizontalAlignment(SwingConstants.RIGHT);
        table.getColumnModel().getColumn(2).setCellRenderer(right);
        JScrollPane scroll = new JScrollPane(table);
        scroll.setPreferredSize(new Dimension(960, Math.min(420, 60 + 24 * matches.size())));
        JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.add(new JLabel(I18n.t("manager.bank.text", matches.size(), found)), BorderLayout.NORTH);
        panel.add(scroll, BorderLayout.CENTER);
        if (JOptionPane.showConfirmDialog(parent, panel, I18n.t("manager.bank"), JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION)
            return List.of();
        if (table.isEditing())
            table.getCellEditor().stopCellEditing();
        List<BankStatement.Match> result = new ArrayList<>();
        for (int i = 0; i < chosen.length; ++i)
            if (chosen[i] && matches.get(i).invoice() != null)
                result.add(matches.get(i));
        return result;
    }
}
