package com.bw.ardenner.ui.template;

import com.bw.ardenner.ui.AreaCanvas;
import com.bw.ardenner.ui.ViewArea;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.geom.Area;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;

/**
 * A picture with one frame on it, the part that is used: what is outside of the frame is dark. The user moves the frame
 * and drags its edges and corners, but not beyond a limit. Its "points" are the pixels of the picture.
 */
final class FrameCanvas extends AreaCanvas {

    private static final Color OUTSIDE = new Color(0, 0, 0, 130);

    /**
     * Where the frame may be, in pixels of the picture.
     */
    private Rectangle2D limit = new Rectangle2D.Double();

    void setLimit(Rectangle2D limit) {
        this.limit = limit;
    }

    @Override
    protected Point2D snapMove(Rectangle2D bounds, boolean free) {
        return new Point2D.Double(
                Math.max(0, limit.getMinX() - bounds.getMinX()) - Math.max(0, bounds.getMaxX() - limit.getMaxX()),
                Math.max(0, limit.getMinY() - bounds.getMinY()) - Math.max(0, bounds.getMaxY() - limit.getMaxY()));
    }

    @Override
    protected Point2D snapResize(int handle, Point2D p, boolean free) {
        return new Point2D.Double(Math.max(limit.getMinX(), Math.min(p.getX(), limit.getMaxX())),
                Math.max(limit.getMinY(), Math.min(p.getY(), limit.getMaxY())));
    }

    @Override
    protected void paintArea(Graphics2D g2, int index, ViewArea frame, boolean selected) {
        Area outside = new Area(getPageBounds());
        outside.subtract(new Area(frame.shape()));
        g2.setColor(OUTSIDE);
        g2.fill(outside);
        g2.setColor(Color.RED);
        g2.setStroke(new BasicStroke(1f));
        g2.draw(frame.shape());
    }
}
