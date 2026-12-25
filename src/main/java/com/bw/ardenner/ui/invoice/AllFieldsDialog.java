package com.bw.ardenner.ui.invoice;

import com.bw.ardenner.Errors;
import com.bw.ardenner.I18n;
import com.bw.ardenner.ui.UI;
import com.bw.ardenner.invoice.BusinessTerms;
import com.bw.ardenner.invoice.InvoiceData;
import com.bw.ardenner.ui.LafStyle;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * For experts, opened from the strip of the e-invoice wizard: all values of the invoice XML as a table, also those
 * without a field in the steps.
 * Columns are the business term of EN 16931, the attributes and the value. Values and attributes can be changed, and
 * values can be removed. A change goes into the invoice at once, and the sums are calculated again.<br>
 * The help area below the table shows the description of the selected value from the specification, with its path.
 * The term column shows only the indices of the path (e.g. of the item). A value without business term shows its path.
 */
final class AllFieldsDialog extends JDialog {

    private static final int COL_TERM = 0;
    private static final int COL_ATTRIBUTES = 1;
    private static final int COL_VALUE = 2;

    /**
     * Shown without this common prefix, it's part of almost every path.
     */
    private static final String COMMON_PREFIX = "SupplyChainTradeTransaction/";

    private final InvoiceWizardSession session;
    private final JTextField filter = new JTextField(16);
    private final FieldModel model = new FieldModel();
    private final JTable table = new JTable(model);
    private final JButton remove = new JButton(I18n.t("redact.remove"));
    private final JLabel count = new JLabel();
    private final JEditorPane help = new JEditorPane();

    /**
     * The values that match the filter.
     */
    private List<InvoiceData.XmlField> visible = new ArrayList<>();

    private AllFieldsDialog(Window owner, InvoiceWizardSession session) {
        super(owner, I18n.t("wizard.allFields"), ModalityType.APPLICATION_MODAL);
        this.session = session;

        table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        table.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        table.setSurrendersFocusOnKeystroke(true);
        table.setFillsViewportHeight(true);
        table.getTableHeader().setReorderingAllowed(false);
        DefaultTableCellRenderer term = new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object value, boolean isSelected, boolean hasFocus,
                                                           int row, int column) {
                super.getTableCellRendererComponent(t, value, isSelected, hasFocus, row, column);
                String tip = helpToolTip(row);
                setToolTipText(tip != null ? tip
                        : row < visible.size() ? shortPath(visible.get(row).path()).replace("/", " / ") : null);
                return this;
            }
        };
        LinesCells.plainText(term);
        table.getColumnModel().getColumn(COL_TERM).setCellRenderer(term);
        DefaultTableCellRenderer value = new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object v, boolean isSelected, boolean hasFocus,
                                                           int row, int column) {
                super.getTableCellRendererComponent(t, v, isSelected, hasFocus, row, column);
                setToolTipText(column == COL_VALUE ? helpToolTip(row) : null);
                return this;
            }
        };
        table.getColumnModel().getColumn(COL_ATTRIBUTES).setCellRenderer(value);
        LinesCells.install(table, COL_VALUE, value);
        int em = table.getFontMetrics(table.getFont()).charWidth('m');
        table.getColumnModel().getColumn(COL_TERM).setPreferredWidth(30 * em);
        table.getColumnModel().getColumn(COL_ATTRIBUTES).setPreferredWidth(9 * em);
        table.getColumnModel().getColumn(COL_VALUE).setPreferredWidth(20 * em);
        table.getSelectionModel().addListSelectionListener(e -> {
            updateRemove();
            if (!e.getValueIsAdjusting())
                updateHelp();
        });

        JScrollPane scroll = new JScrollPane(table);
        scroll.setPreferredSize(new Dimension(60 * em, table.getRowHeight() * 14
                + table.getTableHeader().getPreferredSize().height));

        help.setContentType("text/html");
        help.setEditable(false);
        help.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
        LafStyle.font(help, "Label.font", Font.PLAIN, 1f);
        JScrollPane helpScroll = new JScrollPane(help);
        helpScroll.setPreferredSize(new Dimension(60 * em, table.getRowHeight() * 7));
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, scroll, helpScroll);
        split.setResizeWeight(0.65);
        split.setBorder(null);
        updateHelp();

        filter.putClientProperty("JTextField.placeholderText", I18n.t("xml.filter"));
        filter.putClientProperty("JTextField.showClearButton", Boolean.TRUE);
        filter.setToolTipText(I18n.t("xml.filter.tip"));
        filter.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                refresh();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                refresh();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                refresh();
            }
        });

        remove.setToolTipText(I18n.t("xml.remove.tip"));
        remove.addActionListener(e -> removeSelected());

        JLabel hint = new JLabel(I18n.t("wizard.allFields.hint"));
        LafStyle.foreground(hint, "Label.disabledForeground");
        LafStyle.foreground(count, "Label.disabledForeground");

        JPanel top = new JPanel(new BorderLayout(0, 4));
        top.add(hint, BorderLayout.NORTH);
        top.add(filter, BorderLayout.CENTER);
        // The changes are taken over at once: there is nothing to cancel, only to close.
        JButton close = new JButton(I18n.t("common.close"));
        close.addActionListener(e -> dispose());
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        count.setHorizontalAlignment(SwingConstants.TRAILING);
        JPanel bottom = new JPanel(new BorderLayout(12, 0));
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
        buttons.add(remove);
        bottom.add(buttons, BorderLayout.WEST);
        bottom.add(count, BorderLayout.CENTER);
        bottom.add(close, BorderLayout.EAST);

        JPanel content = new JPanel(new BorderLayout(0, 6));
        content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        content.add(top, BorderLayout.NORTH);
        content.add(split, BorderLayout.CENTER);
        content.add(bottom, BorderLayout.SOUTH);
        setContentPane(content);
        updateRemove();
        pack();
        UI.place(this, owner);
    }

    /**
     * Shows the values of the invoice and waits until the dialog is closed. The fields of the steps are written into
     * the XML before.
     *
     * @param path The value to select, or a group for its first one, see {@link InvoiceData.XmlField#path()}. Null for
     *             none.
     */
    static void show(Window owner, InvoiceWizardSession session, String path) {
        session.items.stopEditing();
        session.refresh();
        AllFieldsDialog dialog = new AllFieldsDialog(owner, session);
        dialog.refresh();
        for (int row = 0; path != null && row < dialog.visible.size(); ++row) {
            String p = dialog.visible.get(row).path();
            if (p.equals(path) || p.startsWith(path + "/")) {
                dialog.table.changeSelection(row, COL_VALUE, false, false);
                break;
            }
        }
        dialog.setVisible(true);
    }

    /**
     * The short help of the business terms of a row as tool tip, null if there is none.
     */
    private String helpToolTip(int row) {
        return row < 0 || row >= visible.size() ? null
                : TermHelp.tooltip(BusinessTerms.helpOfPath(visible.get(row).path()));
    }

    /**
     * Shows the description of the selected value in the help area.
     */
    private void updateHelp() {
        int[] rows = table.getSelectedRows();
        String page;
        if (rows.length == 1 && rows[0] < visible.size()) {
            InvoiceData.XmlField f = visible.get(rows[0]);
            // The path in front of the help: it is no column of the table.
            page = TermHelp.page(BusinessTerms.helpOfPath(f.path())).replaceFirst("<body>",
                    Matcher.quoteReplacement("<body><p><i>" + UI.escapeHtml(I18n.t("xml.col.path"))
                            + ":</i>&nbsp;&nbsp;" + UI.escapeHtml(f.path().replace("/", " / ")) + "</p>"));
        } else
            page = "<html><body><p>" + UI.escapeHtml(I18n.t("xml.help.select")) + "</p></body></html>";
        help.setText(page);
        help.setCaretPosition(0);
    }

    /**
     * Reads the values from the XML again. The selection is kept as far as possible.
     */
    private void refresh() {
        if (table.isEditing())
            table.getCellEditor().cancelCellEditing();
        List<String> selected = new ArrayList<>();
        for (int row : table.getSelectedRows())
            selected.add(visible.get(row).path());

        String f = filter.getText().trim().toLowerCase(Locale.ROOT);
        List<InvoiceData.XmlField> all = session.data.xmlFields();
        visible = new ArrayList<>();
        for (InvoiceData.XmlField x : all)
            if (f.isEmpty() || x.path().toLowerCase(Locale.ROOT).contains(f)
                    || x.value().toLowerCase(Locale.ROOT).contains(f) || termMatches(x, f))
                visible.add(x);
        model.fireTableDataChanged();
        for (int i = 0; i < visible.size(); ++i)
            if (selected.contains(visible.get(i).path()))
                table.addRowSelectionInterval(i, i);
        count.setText(visible.size() == all.size() ? I18n.t("xml.count.all", all.size())
                : I18n.t("xml.count.some", visible.size(), all.size()));
        updateRemove();
    }

    private static String shortPath(String path) {
        return path.startsWith(COMMON_PREFIX) ? path.substring(COMMON_PREFIX.length()) : path;
    }

    /**
     * The business term with the indices of the path, e.g. "BT-153 Item name [2]" for the second item.
     * A value without business term shows its path.
     */
    private static String termText(String path, String term) {
        if (term == null)
            return shortPath(path);
        List<String> indices = new ArrayList<>();
        Matcher m = Pattern.compile("\\[(\\d+)]").matcher(path);
        while (m.find())
            indices.add(m.group(1));
        return indices.isEmpty() ? term : term + " [" + String.join(", ", indices) + "]";
    }

    private static boolean termMatches(InvoiceData.XmlField x, String filter) {
        String term = BusinessTerms.of(x.path());
        return term != null && term.toLowerCase(Locale.ROOT).contains(filter);
    }

    private void updateRemove() {
        boolean removable = false;
        for (int row : table.getSelectedRows())
            removable |= visible.get(row).isRemovable();
        remove.setEnabled(removable);
    }

    private void removeSelected() {
        if (table.isEditing())
            table.getCellEditor().cancelCellEditing();
        int[] rows = table.getSelectedRows();
        if (rows.length == 0)
            return;
        for (int row : rows)
            session.data.remove(visible.get(row));
        table.clearSelection();
        changed();
    }

    /**
     * After a change of the XML: the steps before take the values over, the sums are calculated again.
     */
    private void changed() {
        session.xmlChanged();
        refresh();
    }

    private class FieldModel extends AbstractTableModel {
        private final String[] names = {I18n.t("xml.col.term"), I18n.t("xml.col.attributes"), I18n.t("xml.col.value")};

        @Override
        public int getRowCount() {
            return visible.size();
        }

        @Override
        public int getColumnCount() {
            return names.length;
        }

        @Override
        public String getColumnName(int column) {
            return names[column];
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            return column == COL_ATTRIBUTES || column == COL_VALUE;
        }

        @Override
        public Object getValueAt(int row, int column) {
            InvoiceData.XmlField f = visible.get(row);
            return switch (column) {
                case COL_TERM -> termText(f.path(), BusinessTerms.of(f.path()));
                case COL_ATTRIBUTES -> f.attributes();
                default -> f.value();
            };
        }

        @Override
        public void setValueAt(Object value, int row, int column) {
            InvoiceData.XmlField f = visible.get(row);
            String v = value == null ? "" : value.toString();
            if (column == COL_VALUE) {
                if (v.trim().equals(f.value().trim()))
                    return;
                f.setValue(v);
            } else if (column == COL_ATTRIBUTES) {
                if (v.trim().equals(f.attributes()))
                    return;
                try {
                    f.setAttributes(v);
                } catch (IllegalArgumentException e) {
                    JOptionPane.showMessageDialog(AllFieldsDialog.this, Errors.reason(e), I18n.t("xml.col.attributes"),
                            JOptionPane.WARNING_MESSAGE);
                    return;
                }
            }
            // Later, the table must not be changed while it finishes editing.
            SwingUtilities.invokeLater(AllFieldsDialog.this::changed);
        }
    }
}
