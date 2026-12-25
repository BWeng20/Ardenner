package com.bw.ardenner.ui.invoice;

import com.bw.ardenner.I18n;

import javax.swing.AbstractAction;
import javax.swing.AbstractCellEditor;
import javax.swing.BorderFactory;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableCellRenderer;
import javax.swing.text.DefaultEditorKit;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.event.ActionEvent;
import java.awt.event.MouseEvent;
import java.util.EventObject;

/**
 * Table cells for texts that can have several lines. The rows are as high as their lines. While a text is edited, Enter
 * ends editing as in the other cells, and Shift+Enter or Alt+Enter starts a new line. A text field would replace the
 * line breaks by blanks as soon as a cell is edited, also if nothing is changed.<br>
 * The texts are from an invoice of somebody else: they are never shown as HTML, which could load pictures.
 */
final class LinesCells {

    private LinesCells() {
    }

    /**
     * Uses these cells for a column.
     *
     * @param single The renderer for texts with one line. Texts with several lines get its colors, border and tool tip.
     */
    static void install(JTable table, int column, DefaultTableCellRenderer single) {
        plainText(single);
        table.getColumnModel().getColumn(column).setCellRenderer(new Renderer(single));
        table.getColumnModel().getColumn(column).setCellEditor(new Editor());
        table.getModel().addTableModelListener(e -> SwingUtilities.invokeLater(() -> {
            // The editor sets the height of its row.
            if (!table.isEditing())
                updateHeights(table, column);
        }));
    }

    /**
     * Shows the text of a renderer as it is, also if it starts like HTML.
     */
    static void plainText(DefaultTableCellRenderer renderer) {
        renderer.putClientProperty("html.disable", Boolean.TRUE);
    }

    private static int height(JTable table, int lines) {
        return table.getRowHeight() + (lines - 1) * table.getFontMetrics(table.getFont()).getHeight();
    }

    private static void updateHeights(JTable table, int column) {
        for (int row = 0; row < table.getRowCount(); ++row) {
            Object value = table.getValueAt(row, column);
            int height = height(table, value == null ? 1 : value.toString().split("\n", -1).length);
            if (table.getRowHeight(row) != height)
                table.setRowHeight(row, height);
        }
    }

    private static final class Renderer implements TableCellRenderer {
        private final DefaultTableCellRenderer single;
        private final JTextArea area = new JTextArea();

        Renderer(DefaultTableCellRenderer single) {
            this.single = single;
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus,
                                                       int row, int column) {
            single.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            if (value == null || value.toString().indexOf('\n') < 0)
                return single;
            area.setText(value.toString());
            area.setFont(single.getFont());
            Color background = single.getBackground();
            area.setBackground(background == null ? table.getBackground() : background);
            area.setForeground(single.getForeground());
            area.setBorder(single.getBorder());
            area.setToolTipText(single.getToolTipText());
            return area;
        }
    }

    private static final class Editor extends AbstractCellEditor implements TableCellEditor {
        private final JTextArea area = new JTextArea();
        private JTable table;
        private int row, column;

        Editor() {
            area.setLineWrap(true);
            area.setWrapStyleWord(true);
            area.setToolTipText(I18n.t("invoice.field.newLine.tip"));
            area.getInputMap().put(KeyStroke.getKeyStroke("ENTER"), "stopEditing");
            area.getActionMap().put("stopEditing", new AbstractAction() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    stopCellEditing();
                }
            });
            area.getInputMap().put(KeyStroke.getKeyStroke("shift ENTER"), DefaultEditorKit.insertBreakAction);
            area.getInputMap().put(KeyStroke.getKeyStroke("alt ENTER"), DefaultEditorKit.insertBreakAction);
            // The table goes to the next cell.
            area.getInputMap().put(KeyStroke.getKeyStroke("TAB"), "none");
            area.getDocument().addDocumentListener(new DocumentListener() {
                @Override
                public void insertUpdate(DocumentEvent e) {
                    SwingUtilities.invokeLater(Editor.this::updateHeight);
                }

                @Override
                public void removeUpdate(DocumentEvent e) {
                    SwingUtilities.invokeLater(Editor.this::updateHeight);
                }

                @Override
                public void changedUpdate(DocumentEvent e) {
                }
            });
        }

        /**
         * The whole text can be seen while it is edited, long lines are wrapped.
         */
        private void updateHeight() {
            if (table == null || table.getEditorComponent() != area || row >= table.getRowCount())
                return;
            area.setSize(new Dimension(table.getColumnModel().getColumn(column).getWidth(), Short.MAX_VALUE));
            int height = Math.max(table.getRowHeight(), area.getPreferredSize().height);
            if (table.getRowHeight(row) != height)
                table.setRowHeight(row, height);
            area.setBounds(table.getCellRect(row, column, false));
            area.validate();
        }

        @Override
        public boolean isCellEditable(EventObject e) {
            return !(e instanceof MouseEvent m) || m.getClickCount() >= 2;
        }

        @Override
        public Component getTableCellEditorComponent(JTable table, Object value, boolean isSelected, int row,
                                                     int column) {
            this.table = table;
            this.row = row;
            this.column = column;
            area.setFont(table.getFont());
            Color line = UIManager.getColor("Component.focusedBorderColor");
            area.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(line == null ? table.getSelectionBackground() : line),
                    BorderFactory.createEmptyBorder(1, 2, 1, 2)));
            area.setText(value == null ? "" : value.toString());
            SwingUtilities.invokeLater(this::updateHeight);
            return area;
        }

        @Override
        public Object getCellEditorValue() {
            return area.getText();
        }

        @Override
        protected void fireEditingStopped() {
            super.fireEditingStopped();
            updateHeights(table, column);
        }

        @Override
        protected void fireEditingCanceled() {
            super.fireEditingCanceled();
            updateHeights(table, column);
        }
    }
}
