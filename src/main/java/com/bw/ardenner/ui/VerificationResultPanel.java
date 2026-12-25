package com.bw.ardenner.ui;

import com.bw.ardenner.I18n;
import com.bw.ardenner.ValidationResult;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableCellRenderer;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.util.List;

/**
 * Shows the result of a PDF/A verification (see {@link ValidationResult}): the verdict in bold with an indicator icon
 * and, for violations, a table of the violated rules. The button that copies the result as text belongs into the button
 * row of the dialog, see {@link #createCopyButton()}.
 */
public class VerificationResultPanel extends JPanel {

    public static String heading() {
        return I18n.t("verify.heading");
    }

    private final String[] COLUMNS = {I18n.t("verify.col.rule"), I18n.t("verify.col.message"), I18n.t("verify.col.count")};

    private ValidationResult result;
    private List<ValidationResult.Finding> findings = List.of();
    private final JTable table;
    private final JScrollPane tableScroll;
    private final JLabel icon = new JLabel();
    private final JLabel verdict = new JLabel();
    private final JPanel center = new JPanel(new BorderLayout());
    /**
     * The text of the result for the clipboard.
     */
    private String text = heading();

    public VerificationResultPanel() {
        super(new BorderLayout(0, 6));
        table = new JTable(new AbstractTableModel() {
            @Override
            public int getRowCount() {
                return findings.size();
            }

            @Override
            public int getColumnCount() {
                return COLUMNS.length;
            }

            @Override
            public String getColumnName(int column) {
                return COLUMNS[column];
            }

            @Override
            public Class<?> getColumnClass(int column) {
                return column == 2 ? Integer.class : String.class;
            }

            @Override
            public Object getValueAt(int row, int column) {
                ValidationResult.Finding f = findings.get(row);
                return switch (column) {
                    case 0 -> f.rule();
                    case 1 -> f.message();
                    default -> f.count();
                };
            }
        });
        table.setDefaultRenderer(String.class, new WrappingRenderer());
        table.setFillsViewportHeight(true);
        table.setCellSelectionEnabled(true);
        table.getColumnModel().getColumn(0).setPreferredWidth(170);
        table.getColumnModel().getColumn(1).setPreferredWidth(430);
        table.getColumnModel().getColumn(2).setPreferredWidth(50);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_ALL_COLUMNS);
        table.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                updateRowHeights();
            }
        });
        tableScroll = new JScrollPane(table);
        tableScroll.setPreferredSize(new Dimension(620, 220));

        // Verdict: indicator icon left of the bold result, the source of the result below it.
        LafStyle.font(verdict, "Label.font", Font.BOLD, 1.3f);
        verdict.setVerticalAlignment(JLabel.TOP);
        JLabel source = new JLabel(heading().replaceAll(":\\s*$", ""));
        LafStyle.foreground(source, "Label.disabledForeground");
        JPanel text = new JPanel(new BorderLayout(0, 2));
        text.add(verdict, BorderLayout.CENTER);
        text.add(source, BorderLayout.SOUTH);
        icon.setVerticalAlignment(JLabel.TOP);
        JPanel top = new JPanel(new BorderLayout(10, 0));
        top.add(icon, BorderLayout.WEST);
        top.add(text, BorderLayout.CENTER);
        add(top, BorderLayout.NORTH);
        add(center, BorderLayout.CENTER);
        setVerdict("", null);
    }

    /**
     * Creates the button that copies the result as text to the clipboard, for the button row of the dialog.
     */
    public JButton createCopyButton() {
        JButton copy = new JButton(I18n.t("common.copy"), UI.getIcon("copy"));
        copy.setToolTipText(I18n.t("verify.copy.tip"));
        copy.addActionListener(e -> copyToClipboard());
        return copy;
    }

    /**
     * Shows a result: the table of the findings, or a message for the other states.
     */
    public void setResult(ValidationResult result) {
        this.result = result;
        switch (result.getState()) {
            case CONFORM -> setVerdict(I18n.t("verify.conform"), "OptionPane.informationIcon");
            case NOT_DECLARED -> setVerdict(ValidationResult.notDeclaredText(), "OptionPane.warningIcon");
            case FAILED -> setVerdict(I18n.t("verify.failed", result.getError()), "OptionPane.errorIcon");
            case NOT_CONFORM -> {
                setVerdict(I18n.t("ui.repair.notConform"), "OptionPane.errorIcon");
                findings = result.getFindings();
                ((AbstractTableModel) table.getModel()).fireTableDataChanged();
                fitColumns();
                center.removeAll();
                center.add(tableScroll, BorderLayout.CENTER);
                text = heading() + "\n" + String.join("\n", result.toLines());
                revalidate();
                repaint();
                SwingUtilities.invokeLater(this::updateRowHeights);
            }
        }
    }

    /**
     * The rule and count columns get the width of their content, the message column the rest.
     */
    private void fitColumns() {
        var fm = table.getFontMetrics(table.getFont());
        var headerFm = table.getTableHeader().getFontMetrics(table.getTableHeader().getFont());
        for (int column : new int[]{0, 2}) {
            int width = headerFm.stringWidth(table.getColumnName(column)) + 24;
            for (int row = 0; row < table.getRowCount(); ++row)
                width = Math.max(width, fm.stringWidth(String.valueOf(table.getValueAt(row, column))) + 16);
            var col = table.getColumnModel().getColumn(column);
            col.setMinWidth(width);
            col.setMaxWidth(width);
            col.setPreferredWidth(width);
        }
        table.getColumnModel().getColumn(1).setPreferredWidth(430);
    }

    /**
     * Shows the verdict without a table.
     *
     * @param iconKey The key of the icon of the look and feel, as in message dialogs. Swing has no "OK" icon,
     *                information is the closest.
     */
    private void setVerdict(String m, String iconKey) {
        // A long verdict (the error of a failed check) wraps.
        String html = UI.escapeHtml(m);
        verdict.setText(m.length() > 60 ? "<html><body style='width:420px'>" + html + "</body></html>" : m);
        icon.setIcon(iconKey == null ? null : UIManager.getIcon(iconKey));
        center.removeAll();
        text = heading() + "\n" + m;
        revalidate();
        repaint();
    }

    /**
     * @return The result that is shown, null if none was set.
     */
    public ValidationResult getResult() {
        return result;
    }

    private void copyToClipboard() {
        UI.copyToClipboard(this, text);
    }

    /**
     * The messages wrap: set the height of each row to what its wrapped message needs.
     */
    private void updateRowHeights() {
        for (int row = 0; row < table.getRowCount(); ++row) {
            int height = table.getRowHeight();
            for (int column = 0; column < table.getColumnCount(); ++column) {
                Component c = table.prepareRenderer(table.getCellRenderer(row, column), row, column);
                c.setSize(table.getColumnModel().getColumn(column).getWidth(), Short.MAX_VALUE);
                height = Math.max(height, c.getPreferredSize().height);
            }
            if (table.getRowHeight(row) != height)
                table.setRowHeight(row, height);
        }
    }

    /**
     * Renders text that wraps at the width of its column.
     */
    private static final class WrappingRenderer extends JTextArea implements TableCellRenderer {
        WrappingRenderer() {
            setLineWrap(true);
            setWrapStyleWord(true);
            setBorder(BorderFactory.createEmptyBorder(2, 4, 2, 4));
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            setText(String.valueOf(value));
            setFont(table.getFont());
            setForeground(isSelected ? table.getSelectionForeground() : table.getForeground());
            setBackground(isSelected ? table.getSelectionBackground() : table.getBackground());
            return this;
        }
    }
}
