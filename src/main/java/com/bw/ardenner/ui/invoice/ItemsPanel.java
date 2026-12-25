package com.bw.ardenner.ui.invoice;

import com.bw.ardenner.I18n;
import com.bw.ardenner.NumberInput;
import com.bw.ardenner.invoice.InvoiceData;
import com.bw.ardenner.ui.LafStyle;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableColumn;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.NumberFormat;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The items of an invoice in a table, or for profiles without items (MINIMUM, BASIC WL) the net amounts per VAT rate.
 * Which of the two is shown follows the profile, see {@link #updateForProfile()}.
 */
class ItemsPanel extends JPanel {

    /**
     * Preferred width of the tables in character widths. The form is narrow, the columns share the width.
     */
    private static final int TABLE_WIDTH_IN_EM = 40;

    /**
     * Common unit codes (UN/ECE Recommendation 20) with readable names.
     */
    static final Map<String, String> UNITS = new LinkedHashMap<>();

    static {
        UNITS.put("C62", "unit.C62");
        UNITS.put("H87", "unit.H87");
        UNITS.put("HUR", "unit.HUR");
        UNITS.put("MIN", "unit.MIN");
        UNITS.put("DAY", "unit.DAY");
        UNITS.put("WEE", "unit.WEE");
        UNITS.put("MON", "unit.MON");
        UNITS.put("ANN", "unit.ANN");
        UNITS.put("LS", "unit.LS");
        UNITS.put("SET", "unit.SET");
        UNITS.put("PR", "unit.PR");
        UNITS.put("XPK", "unit.XPK");
        UNITS.put("KGM", "unit.KGM");
        UNITS.put("GRM", "unit.GRM");
        UNITS.put("TNE", "unit.TNE");
        UNITS.put("MTR", "unit.MTR");
        UNITS.put("KMT", "unit.KMT");
        UNITS.put("MTK", "unit.MTK");
        UNITS.put("MTQ", "unit.MTQ");
        UNITS.put("LTR", "unit.LTR");
        UNITS.put("KWH", "unit.KWH");
    }

    private static final int COL_NAME = 0;
    private static final int COL_QUANTITY = 1;
    private static final int COL_UNIT = 2;
    private static final int COL_PRICE = 3;
    private static final int COL_DISCOUNT = 4;
    private static final int COL_VAT = 5;
    private static final int COL_TOTAL = 6;

    private static final String CARD_ITEMS = "items";
    private static final String CARD_AMOUNTS = "amounts";
    private static final int COL_AMOUNT_NET = 0;
    private static final int COL_AMOUNT_RATE = 1;
    private static final int COL_AMOUNT_VAT = 2;

    private final InvoiceFields fields;
    private final InvoiceData data;
    private final Locale locale;

    private final LineTableModel lineModel = new LineTableModel();
    private final JTable table = new JTable(lineModel);
    private final CardLayout cardLayout;
    private final AmountTableModel amountModel = new AmountTableModel();
    private final JTable amountTable = new JTable(amountModel);
    /**
     * If the items are shown (and not the amounts).
     */
    private Boolean showingItems;

    ItemsPanel(InvoiceFields fields) {
        super(new CardLayout());
        cardLayout = (CardLayout) getLayout();
        this.fields = fields;
        this.data = fields.data();
        this.locale = fields.locale;

        table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        table.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        table.setSurrendersFocusOnKeystroke(true);
        table.setFillsViewportHeight(true);
        table.getTableHeader().setReorderingAllowed(false);

        DecimalRenderer decimal = new DecimalRenderer(0);
        DecimalRenderer money = new DecimalRenderer(2);
        DefaultTableCellRenderer name = new DefaultTableCellRenderer();
        name.setToolTipText(I18n.t("invoice.field.newLine.tip"));
        LinesCells.install(table, COL_NAME, name);
        table.getColumnModel().getColumn(COL_QUANTITY).setCellRenderer(decimal);
        table.getColumnModel().getColumn(COL_DISCOUNT).setCellRenderer(decimal);
        table.getColumnModel().getColumn(COL_VAT).setCellRenderer(decimal);
        table.getColumnModel().getColumn(COL_PRICE).setCellRenderer(money);
        table.getColumnModel().getColumn(COL_TOTAL).setCellRenderer(money);
        for (int c : new int[]{COL_QUANTITY, COL_PRICE, COL_DISCOUNT, COL_VAT})
            table.getColumnModel().getColumn(c).setCellEditor(new DecimalEditor());

        JComboBox<String> units = new JComboBox<>(UNITS.keySet().toArray(new String[0]));
        units.setEditable(true);
        units.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected, boolean cellHasFocus) {
                return super.getListCellRendererComponent(list, unitText(value), index, isSelected, cellHasFocus);
            }
        });
        table.getColumnModel().getColumn(COL_UNIT).setCellEditor(new DefaultCellEditor(units) {
            @Override
            public Object getCellEditorValue() {
                Object v = super.getCellEditorValue();
                if (v == null)
                    return null;
                String s = v.toString().trim();
                // Typed "Hour" or "h": the code is needed. Before the codes: a German "Stk" (piece) is no "STK" (stick).
                for (Map.Entry<String, String> known : UNITS.entrySet())
                    if (isTyped(s, I18n.t(known.getValue())) || isTyped(s, I18n.t("print." + known.getValue())))
                        return known.getKey();
                // Typed "HUR (hour)" or "hur": keep the code only.
                int idx = s.indexOf(' ');
                return (idx < 0 ? s : s.substring(0, idx)).toUpperCase(Locale.ROOT);
            }
        });
        DefaultTableCellRenderer unit = new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
                return super.getTableCellRendererComponent(table, unitText(value), isSelected, hasFocus, row, column);
            }
        };
        LinesCells.plainText(unit);
        table.getColumnModel().getColumn(COL_UNIT).setCellRenderer(unit);

        int em = table.getFontMetrics(table.getFont()).charWidth('m');
        int[] widths = {22, 6, 9, 8, 6, 5, 9};
        for (int i = 0; i < widths.length; ++i)
            table.getColumnModel().getColumn(i).setPreferredWidth(widths[i] * em);
        // The headers are never cut off ("Unit price (n…"), the description takes what is left.
        for (int i = 1; i < widths.length; ++i) {
            TableColumn column = table.getColumnModel().getColumn(i);
            Component header = table.getTableHeader().getDefaultRenderer()
                    .getTableCellRendererComponent(table, column.getHeaderValue(), false, false, -1, i);
            int needed = header.getPreferredSize().width + em / 2;
            column.setMinWidth(needed);
            column.setPreferredWidth(Math.max(column.getPreferredWidth(), needed));
        }
        table.setRowHeight(Math.max(table.getRowHeight(), table.getFontMetrics(table.getFont()).getHeight() + 6));
        TermHelp.applyToHeader(table, new String[]{"BT-153"}, new String[]{"BT-129"}, new String[]{"BT-130"},
                new String[]{"BT-146"}, new String[]{"BT-138", "BT-136"}, new String[]{"BT-152"},
                new String[]{"BT-131"});

        JScrollPane scroll = new JScrollPane(table);
        scroll.setPreferredSize(new Dimension(TABLE_WIDTH_IN_EM * em, table.getRowHeight() * 5 + table.getTableHeader().getPreferredSize().height));

        JButton add = new JButton(I18n.t("invoice.items.add"));
        add.addActionListener(e -> {
            if (!stopEditing()) {
                table.getEditorComponent().requestFocusInWindow();
                return;
            }
            data.lines.add(newLine(data));
            int row = data.lines.size() - 1;
            lineModel.fireTableRowsInserted(row, row);
            table.changeSelection(row, COL_NAME, false, false);
            table.editCellAt(row, COL_NAME);
            Component editor = table.getEditorComponent();
            if (editor != null)
                editor.requestFocusInWindow();
            fields.changed();
        });
        JButton remove = new JButton(I18n.t("redact.remove"));
        remove.setEnabled(false);
        // The order of the items on the invoice.
        JButton up = new JButton(I18n.t("inspector.up"));
        up.setToolTipText(I18n.t("invoice.items.up.tip"));
        up.setEnabled(false);
        up.addActionListener(e -> move(-1));
        JButton down = new JButton(I18n.t("inspector.down"));
        down.setToolTipText(I18n.t("invoice.items.down.tip"));
        down.setEnabled(false);
        down.addActionListener(e -> move(1));
        table.getSelectionModel().addListSelectionListener(e -> {
            int[] rows = table.getSelectedRows();
            remove.setEnabled(rows.length > 0);
            up.setEnabled(rows.length > 0 && rows[0] > 0);
            down.setEnabled(rows.length > 0 && rows[rows.length - 1] < data.lines.size() - 1);
        });
        remove.addActionListener(e -> {
            table.removeEditor();
            int[] rows = table.getSelectedRows();
            for (int i = rows.length - 1; i >= 0; --i)
                data.lines.remove(rows[i]);
            lineModel.fireTableDataChanged();
            fields.changed();
        });
        JPanel itemButtons = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 0));
        itemButtons.add(add);
        itemButtons.add(remove);
        itemButtons.add(up);
        itemButtons.add(down);
        JPanel discount = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 0));
        discount.add(new JLabel(I18n.t("invoice.discount")));
        discount.add(fields.discount());
        discount.add(new JLabel(I18n.t("invoice.discount.reason")));
        discount.add(fields.discountReason());
        JPanel below = new JPanel(new BorderLayout(0, 6));
        below.add(itemButtons, BorderLayout.NORTH);
        below.add(discount, BorderLayout.SOUTH);

        // Items, or for profiles without items (MINIMUM, BASIC WL) the net amounts per VAT rate.
        add(tablePanel(I18n.t("invoice.items"), scroll, below), CARD_ITEMS);
        add(createAmounts(em), CARD_AMOUNTS);
    }

    /**
     * Moves the selected items one row up (-1) or down (1). They stay selected.
     */
    private void move(int direction) {
        // An input belongs to its row.
        if (!stopEditing()) {
            table.getEditorComponent().requestFocusInWindow();
            return;
        }
        int[] rows = table.getSelectedRows();
        // The one in front first, the next one takes its place.
        for (int i = 0; i < rows.length; ++i) {
            int row = rows[direction < 0 ? i : rows.length - 1 - i];
            Collections.swap(data.lines, row, row + direction);
        }
        lineModel.fireTableDataChanged();
        for (int row : rows)
            table.addRowSelectionInterval(row + direction, row + direction);
        int front = rows[direction < 0 ? 0 : rows.length - 1] + direction;
        table.scrollRectToVisible(table.getCellRect(front, 0, true));
        fields.changed();
    }

    private static JPanel tablePanel(String title, JScrollPane scroll, JPanel below) {
        JPanel panel = new JPanel(new BorderLayout(0, 6));
        JLabel caption = new JLabel(title);
        LafStyle.font(caption, "Label.font", Font.BOLD, 1f);
        panel.add(caption, BorderLayout.NORTH);
        panel.add(scroll, BorderLayout.CENTER);
        panel.add(below, BorderLayout.SOUTH);
        return panel;
    }

    /**
     * Net amounts per VAT rate, for profiles without items.
     */
    private JComponent createAmounts(int em) {
        amountTable.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        amountTable.setSurrendersFocusOnKeystroke(true);
        amountTable.setFillsViewportHeight(true);
        amountTable.getTableHeader().setReorderingAllowed(false);
        amountTable.setRowHeight(table.getRowHeight());
        DecimalRenderer money = new DecimalRenderer(2);
        amountTable.getColumnModel().getColumn(COL_AMOUNT_NET).setCellRenderer(money);
        amountTable.getColumnModel().getColumn(COL_AMOUNT_RATE).setCellRenderer(new DecimalRenderer(0));
        amountTable.getColumnModel().getColumn(COL_AMOUNT_VAT).setCellRenderer(money);
        for (int c : new int[]{COL_AMOUNT_NET, COL_AMOUNT_RATE})
            amountTable.getColumnModel().getColumn(c).setCellEditor(new DecimalEditor());
        TermHelp.applyToHeader(amountTable, new String[]{"BT-116"}, new String[]{"BT-119"}, new String[]{"BT-117"});
        JScrollPane scroll = new JScrollPane(amountTable);
        scroll.setPreferredSize(new Dimension(TABLE_WIDTH_IN_EM * em, table.getRowHeight() * 5 + amountTable.getTableHeader().getPreferredSize().height));

        JButton add = new JButton(I18n.t("invoice.items.addAmount"));
        add.setToolTipText(I18n.t("invoice.items.addAmount.tip"));
        add.addActionListener(e -> {
            if (!stopEditing()) {
                amountTable.getEditorComponent().requestFocusInWindow();
                return;
            }
            InvoiceData.VatAmount a = new InvoiceData.VatAmount();
            a.vatPercent = !data.vatAmounts.isEmpty() ? data.vatAmounts.get(data.vatAmounts.size() - 1).vatPercent
                    : data.zeroVat != null ? BigDecimal.ZERO : new BigDecimal("19");
            data.vatAmounts.add(a);
            int row = data.vatAmounts.size() - 1;
            amountModel.fireTableRowsInserted(row, row);
            amountTable.changeSelection(row, COL_AMOUNT_NET, false, false);
            amountTable.editCellAt(row, COL_AMOUNT_NET);
            Component editor = amountTable.getEditorComponent();
            if (editor != null)
                editor.requestFocusInWindow();
            fields.changed();
        });
        JButton remove = new JButton(I18n.t("redact.remove"));
        remove.setEnabled(false);
        amountTable.getSelectionModel().addListSelectionListener(e -> remove.setEnabled(amountTable.getSelectedRowCount() > 0));
        remove.addActionListener(e -> {
            amountTable.removeEditor();
            int[] rows = amountTable.getSelectedRows();
            for (int i = rows.length - 1; i >= 0; --i)
                data.vatAmounts.remove(rows[i]);
            amountModel.fireTableDataChanged();
            fields.changed();
        });
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 0));
        buttons.add(add);
        buttons.add(remove);
        JLabel hint = new JLabel(I18n.t("invoice.items.none"));
        LafStyle.foreground(hint, "Label.disabledForeground");
        buttons.add(javax.swing.Box.createHorizontalStrut(12));
        buttons.add(hint);
        return tablePanel(I18n.t("invoice.items.amounts"), scroll, buttons);
    }

    /**
     * Shows the items or the amounts, as the profile of the invoice has them.
     */
    void updateForProfile() {
        boolean items = data.hasItems();
        if (showingItems == null || showingItems != items) {
            table.removeEditor();
            amountTable.removeEditor();
            showingItems = items;
            cardLayout.show(this, items ? CARD_ITEMS : CARD_AMOUNTS);
            lineModel.fireTableDataChanged();
            amountModel.fireTableDataChanged();
        }
        // The reason for 0 % changes the rate of empty items.
        table.repaint();
    }

    /**
     * Shows the rows of the data again; the rows may be new objects.
     */
    void reload() {
        table.removeEditor();
        amountTable.removeEditor();
        lineModel.fireTableDataChanged();
        amountModel.fireTableDataChanged();
    }

    /**
     * Ends the editing of a table cell.
     *
     * @return False if its number is invalid: it stays in the cell, see {@link #invalidInput()}.
     */
    boolean stopEditing() {
        boolean ended = true;
        for (JTable t : new JTable[]{table, amountTable})
            ended &= !t.isEditing() || t.getCellEditor().stopCellEditing();
        return ended;
    }

    /**
     * Why the number in the cell that is edited can't be used, null if it can. It is no error while the user is typing
     * it, only after they wanted to go on.
     */
    String invalidInput() {
        for (JTable t : new JTable[]{table, amountTable})
            if (t.getCellEditor() instanceof DecimalEditor e && e.invalid)
                return I18n.t("invoice.items.invalidNumber", t.getColumnName(t.getEditingColumn()), t.getEditingRow() + 1,
                        e.field.getText().trim(), formatDecimal(new BigDecimal("1234.5"), 2, locale));
        return null;
    }

    /**
     * The VAT rate of an item nothing is known about: 0 % if there is a reason for it, else 19 % for a German seller.
     */
    static BigDecimal usualRate(InvoiceData data) {
        if (data.zeroVat != null)
            return BigDecimal.ZERO;
        return "DE".equalsIgnoreCase(data.seller.country == null ? null : data.seller.country.trim())
                ? new BigDecimal("19") : null;
    }

    /**
     * A new item: the rate and the unit of the last one (most invoices use the same for all items), the
     * {@link #usualRate} for the first one.
     */
    static InvoiceData.Line newLine(InvoiceData data) {
        InvoiceData.Line line = new InvoiceData.Line();
        if (!data.lines.isEmpty()) {
            // Most invoices use the same rate and unit for all items.
            InvoiceData.Line last = data.lines.get(data.lines.size() - 1);
            line.vatPercent = last.vatPercent;
            line.unit = last.unit;
            line.category = last.category;
        } else {
            line.vatPercent = usualRate(data);
        }
        return line;
    }

    /**
     * If a typed unit is a name, with or without the dot of an abbreviation.
     */
    private static boolean isTyped(String typed, String name) {
        return typed.equalsIgnoreCase(name) || (typed + ".").equalsIgnoreCase(name);
    }

    private static String unitText(Object code) {
        if (code == null)
            return "";
        String name = UNITS.get(code.toString());
        return name == null ? code.toString() : code + " (" + I18n.t(name) + ")";
    }

    private class AmountTableModel extends AbstractTableModel {
        private final String[] names = {I18n.t("invoice.netAmount"), I18n.t("invoice.items.col.vatPercent"), I18n.t("invoice.vat")};

        @Override
        public int getRowCount() {
            return data.vatAmounts.size();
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
        public Class<?> getColumnClass(int column) {
            return BigDecimal.class;
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            return column != COL_AMOUNT_VAT;
        }

        @Override
        public Object getValueAt(int row, int column) {
            InvoiceData.VatAmount a = data.vatAmounts.get(row);
            return switch (column) {
                case COL_AMOUNT_NET -> a.net;
                case COL_AMOUNT_RATE -> a.vatPercent;
                default -> a.vat();
            };
        }

        @Override
        public void setValueAt(Object value, int row, int column) {
            InvoiceData.VatAmount a = data.vatAmounts.get(row);
            if (column == COL_AMOUNT_NET)
                a.net = (BigDecimal) value;
            else if (column == COL_AMOUNT_RATE)
                a.vatPercent = (BigDecimal) value;
            else
                return;
            fireTableRowsUpdated(row, row);
            fields.changed();
        }
    }

    private class LineTableModel extends AbstractTableModel {
        private final String[] names = {I18n.t("invoice.items.col.description"), I18n.t("invoice.items.col.quantity"), I18n.t("invoice.items.col.unit"), I18n.t("invoice.items.col.unitPrice"), I18n.t("invoice.items.col.discount"), I18n.t("invoice.items.col.vatPercent"), I18n.t("invoice.items.col.totalNet")};

        @Override
        public int getRowCount() {
            return data.lines.size();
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
        public Class<?> getColumnClass(int column) {
            return column == COL_NAME || column == COL_UNIT ? String.class : BigDecimal.class;
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            return column != COL_TOTAL;
        }

        @Override
        public Object getValueAt(int row, int column) {
            InvoiceData.Line l = data.lines.get(row);
            return switch (column) {
                case COL_NAME -> l.name;
                case COL_QUANTITY -> l.quantity;
                case COL_UNIT -> l.unit;
                case COL_PRICE -> l.price;
                case COL_DISCOUNT -> l.discountPercent;
                case COL_VAT -> l.vatPercent;
                default -> l.total();
            };
        }

        @Override
        public void setValueAt(Object value, int row, int column) {
            InvoiceData.Line l = data.lines.get(row);
            switch (column) {
                case COL_NAME -> l.name = (String) value;
                case COL_QUANTITY -> l.quantity = (BigDecimal) value;
                case COL_UNIT -> l.unit = (String) value;
                case COL_PRICE -> l.price = (BigDecimal) value;
                case COL_DISCOUNT -> l.discountPercent = (BigDecimal) value;
                case COL_VAT -> l.vatPercent = (BigDecimal) value;
                default -> {
                    return;
                }
            }
            fireTableRowsUpdated(row, row);
            fields.changed();
        }
    }

    private class DecimalRenderer extends DefaultTableCellRenderer {
        private final int minFraction;

        DecimalRenderer(int minFraction) {
            this.minFraction = minFraction;
            setHorizontalAlignment(SwingConstants.RIGHT);
        }

        @Override
        protected void setValue(Object value) {
            setText(value instanceof BigDecimal d ? formatDecimal(d, minFraction, locale) : "");
        }
    }

    /**
     * Edits a number in the format of the locale. Invalid input stays in the cell, marked, until it is corrected, also if
     * the user goes elsewhere: otherwise it would be lost.
     */
    private class DecimalEditor extends DefaultCellEditor {
        private final JTextField field;
        /**
         * True after the editing couldn't be finished, until the input is corrected.
         */
        private boolean invalid;

        DecimalEditor() {
            super(new JTextField());
            field = (JTextField) getComponent();
            field.setHorizontalAlignment(SwingConstants.RIGHT);
            InvoiceFields.onChange(field, () -> {
                if (invalid)
                    check();
            });
            setClickCountToStart(1);
        }

        /**
         * Marks the input if it is invalid.
         */
        private boolean check() {
            try {
                parseDecimal(field.getText(), locale);
                invalid = false;
            } catch (NumberFormatException e) {
                invalid = true;
            }
            Outline.apply(field, invalid, false);
            return !invalid;
        }

        @Override
        public Component getTableCellEditorComponent(JTable table, Object value, boolean isSelected, int row, int column) {
            super.getTableCellEditorComponent(table, value, isSelected, row, column);
            field.setText(value instanceof BigDecimal d ? formatDecimal(d, 0, locale) : "");
            // The editor is used for all cells: no error of the one before.
            check();
            return field;
        }

        @Override
        public Object getCellEditorValue() {
            try {
                return parseDecimal(field.getText(), locale);
            } catch (NumberFormatException e) {
                return null;
            }
        }

        @Override
        public boolean stopCellEditing() {
            return check() && super.stopCellEditing();
        }

        /**
         * The table calls this when the user goes elsewhere and the input is invalid: it stays. The Escape key and
         * {@link JTable#removeEditor()} do without it.
         */
        @Override
        public void cancelCellEditing() {
        }
    }

    // ---------------------------------------------------------------- parsing and formatting

    /**
     * Reads a number, see {@link NumberInput}. A "%" is ignored.
     *
     * @return The number, null if the text is empty.
     * @throws NumberFormatException If the text is no number.
     */
    private static BigDecimal parseDecimal(String text, Locale locale) {
        return NumberInput.parse(text.replace("%", ""), locale);
    }

    /**
     * Formats a number for the locale, without grouping and with all significant digits.
     */
    static String formatDecimal(BigDecimal value, int minFraction, Locale locale) {
        DecimalFormat df = (DecimalFormat) NumberFormat.getNumberInstance(locale);
        df.setGroupingUsed(false);
        df.setMinimumFractionDigits(minFraction);
        df.setMaximumFractionDigits(Math.max(minFraction, Math.max(0, value.stripTrailingZeros().scale())));
        return df.format(value);
    }
}
