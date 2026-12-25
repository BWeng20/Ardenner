package com.bw.ardenner.ui.template;

import com.bw.ardenner.I18n;
import com.bw.ardenner.template.model.Rect;

import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Rectangle;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

/**
 * A ruler in mm at the upper or left edge of the layout editor, a header of the scroll pane of the canvas. Dragging
 * from the ruler to the page makes a guide: a horizontal one from the upper ruler, a vertical one from the left ruler.
 */
class Ruler extends JComponent {

    private static final int THICKNESS = 22;

    private final LayoutCanvas canvas;
    private final boolean horizontal;

    /**
     * @param horizontal True for the ruler at the upper edge, false for the one at the left edge.
     */
    Ruler(LayoutCanvas canvas, boolean horizontal) {
        this.canvas = canvas;
        this.horizontal = horizontal;
        setFont(UIManager.getFont("Label.font").deriveFont(9f));
        setToolTipText(I18n.t("layoutEditor.ruler.tip"));
        setCursor(Cursor.getPredefinedCursor(horizontal ? Cursor.N_RESIZE_CURSOR : Cursor.E_RESIZE_CURSOR));
        MouseAdapter ma = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e))
                    canvas.newGuide(!horizontal);
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                canvas.dragGuide(SwingUtilities.convertPoint(Ruler.this, e.getPoint(), canvas), e.isControlDown());
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e))
                    canvas.dropGuide();
            }
        };
        addMouseListener(ma);
        addMouseMotionListener(ma);
    }

    /**
     * As long as the canvas, so both are scrolled together.
     */
    @Override
    public Dimension getPreferredSize() {
        return horizontal ? new Dimension(canvas.getWidth(), THICKNESS) : new Dimension(THICKNESS, canvas.getHeight());
    }

    @Override
    protected void paintComponent(Graphics g) {
        g.setColor(UIManager.getColor("Panel.background"));
        g.fillRect(0, 0, getWidth(), getHeight());
        Rectangle page = canvas.getPageBounds();
        if (page == null)
            return;
        g.setColor(UIManager.getColor("Label.foreground"));
        g.setFont(getFont());
        FontMetrics fm = g.getFontMetrics();
        int start = horizontal ? page.x : page.y;
        int length = horizontal ? page.width : page.height;
        double pixelsPerMm = canvas.getScale() * canvas.getPixelsPerPoint() * Rect.PT_PER_MM;
        int step = pixelsPerMm >= 4 ? 1 : 5;
        int labelStep = pixelsPerMm >= 2.5 ? 10 : 20;
        for (int mm = 0; mm * pixelsPerMm <= length; mm += step) {
            int pos = start + (int) Math.round(mm * pixelsPerMm);
            int tick = mm % 10 == 0 ? 8 : mm % 5 == 0 ? 5 : 3;
            if (horizontal)
                g.drawLine(pos, THICKNESS - tick, pos, THICKNESS);
            else
                g.drawLine(THICKNESS - tick, pos, THICKNESS, pos);
            if (mm % labelStep == 0) {
                if (horizontal)
                    g.drawString(String.valueOf(mm), pos + 2, fm.getAscent());
                else
                    g.drawString(String.valueOf(mm), 1, pos + fm.getAscent());
            }
        }
    }
}
