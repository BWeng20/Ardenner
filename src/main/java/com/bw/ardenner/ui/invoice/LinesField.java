package com.bw.ardenner.ui.invoice;

import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.plaf.basic.BasicGraphicsUtils;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.KeyboardFocusManager;

/**
 * A text field for a text that can have several lines: the Enter key starts a new one. It is as high as a normal text
 * field and grows with its lines, up to {@link #MAX_LINES}; then it scrolls. Long lines are not wrapped.
 */
public class LinesField extends JScrollPane {

    private static final int MAX_LINES = 5;

    /**
     * Shown in gray while the text is empty.
     */
    private String placeholder = "";

    private final JTextArea area;

    public LinesField(int columns) {
        super(VERTICAL_SCROLLBAR_AS_NEEDED, HORIZONTAL_SCROLLBAR_NEVER);
        area = new JTextArea(1, columns) {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                if (getDocument().getLength() > 0 || placeholder.isEmpty())
                    return;
                g.setFont(getFont());
                g.setColor(UIManager.getColor("TextField.placeholderForeground"));
                FontMetrics fm = g.getFontMetrics();
                Insets in = getInsets();
                int y = in.top + fm.getAscent();
                for (String line : placeholder.split("\n", -1)) {
                    // Smooth, as the text itself.
                    BasicGraphicsUtils.drawString(this, (Graphics2D) g, line, in.left, y);
                    y += fm.getHeight();
                }
            }
        };
        setViewportView(area);
        // Tab goes to the next field, as in a text field.
        area.setFocusTraversalKeys(KeyboardFocusManager.FORWARD_TRAVERSAL_KEYS, null);
        area.setFocusTraversalKeys(KeyboardFocusManager.BACKWARD_TRAVERSAL_KEYS, null);
        area.getInputMap().put(KeyStroke.getKeyStroke("shift ENTER"), "insert-break");
        area.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                updateRows();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                updateRows();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                updateRows();
            }
        });
    }

    private void updateRows() {
        int lines = area.getDocument().getLength() > 0 ? area.getLineCount() : placeholder.split("\n", -1).length;
        int rows = Math.min(MAX_LINES, lines);
        if (rows != area.getRows()) {
            area.setRows(rows);
            revalidate();
        }
    }

    /**
     * The component with the text.
     */
    public JTextArea area() {
        return area;
    }

    void setPlaceholder(String text) {
        String t = text == null ? "" : text;
        if (t.equals(placeholder))
            return;
        placeholder = t;
        updateRows();
        area.repaint();
    }

    @Override
    public Dimension getPreferredSize() {
        Dimension d = super.getPreferredSize();
        // One line is as high as the text fields beside it.
        return new Dimension(d.width, Math.max(d.height, new JTextField().getPreferredSize().height));
    }

    /**
     * Never less high than its lines, also if the form gets too small.
     */
    @Override
    public Dimension getMinimumSize() {
        return new Dimension(super.getMinimumSize().width, getPreferredSize().height);
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        area.setEnabled(enabled);
    }

    @Override
    public void setToolTipText(String text) {
        super.setToolTipText(text);
        area.setToolTipText(text);
    }
}
