package com.bw.ardenner.ui.template;

import com.bw.ardenner.I18n;
import com.bw.ardenner.template.model.Guide;
import com.bw.ardenner.template.model.Layout;
import com.bw.ardenner.template.model.Rect;
import com.bw.ardenner.ui.AreaCanvas;
import com.bw.ardenner.ui.ViewArea;

import javax.swing.SwingUtilities;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.event.MouseEvent;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayList;
import java.util.List;

/**
 * The page of the layout editor: the template page (with the preview of the sample) and the regions of the
 * layout. Each kind of region has its own look, and the name of its element is written at its top.<br>
 * Dragged regions snap to the other regions (edge to edge, center to center) and with edges and center to the guides.
 * Guides are dragged from the rulers ({@link Ruler}), moved with the mouse, and removed by dragging them off the page.
 * While Ctrl is held nothing snaps.
 */
class LayoutCanvas extends AreaCanvas {

    /**
     * What a region of the canvas shows.
     */
    enum Kind {
        /**
         * The body region: the flowing parts are laid out there.
         */
        BODY(new Color(0x2f6fd0), true),
        /**
         * The rectangle of a fixed element.
         */
        FIELD(new Color(0x2e9a4a), true),
        /**
         * The own rectangle of a moved label of a fixed field.
         */
        LABEL_RECT(new Color(0xd9822b), true),
        /**
         * A label at its default place, as the preview drew it; moving it gives it its own rectangle.
         */
        LABEL_PLACED(new Color(0xd9822b), false),
        /**
         * The label of a flowing part, as the preview drew it; moving it changes its offset and position.
         */
        FLOW_LABEL(new Color(0xd9822b), false),
        /**
         * The value of a flowing part, as the preview drew it: it can be selected and removed.
         */
        FLOW_VALUE(new Color(0x7a7a7a), false);

        final Color color;
        final boolean resizable;

        Kind(Color color, boolean resizable) {
            this.color = color;
            this.resizable = resizable;
        }
    }

    /**
     * Distance in pixels that snaps.
     */
    private static final int SNAP = 6;
    /**
     * Distance in pixels that grabs a guide.
     */
    private static final int GRAB_GUIDE = 3;
    private static final Color GUIDE_COLOR = new Color(0x00a0b0);
    private static final Color SNAP_COLOR = new Color(0xe0119d);
    private static final Color ENVELOPE_COLOR = new Color(0x8a5a00);

    /**
     * The window of a window envelope after DIN 680 (DL, C6/5) in mm: 20 mm from the left, 90 mm wide and 45 mm high.
     * On the folded letter it is at the top of the address field of the form.
     */
    private static final double WINDOW_LEFT = 20, WINDOW_WIDTH = 90, WINDOW_HEIGHT = 45;
    /**
     * The radius of the rounded corners of the window in mm.
     */
    private static final double WINDOW_CORNER = 3;

    /**
     * The form whose envelope window is shown on page 1, null for none. Only a help for the user: it is neither saved
     * nor printed.
     */
    private Layout.Form envelope;

    /**
     * The guides of the layout (of all pages), changed here.
     */
    private List<Guide> guides = new ArrayList<>();
    /**
     * The shown page, see {@link Guide#next()}.
     */
    private boolean next;
    /**
     * The guide that is dragged (it is not in the list then), null if there is none.
     */
    private Guide draggedGuide;
    /**
     * The dragged guide before, null for a new one.
     */
    private Guide originalGuide;
    /**
     * False if the dragged guide is off the page: it is removed when the mouse is released.
     */
    private boolean guideOnPage;
    /**
     * The position of the mouse while a guide is dragged; while it has not moved far enough, where it was pressed.
     */
    private Point guideMouse;
    private boolean guideMoved;
    /**
     * Where the dragged regions have snapped, in points; NaN if they have not.
     */
    private double snapX = Double.NaN, snapY = Double.NaN;

    private final List<Kind> kinds = new ArrayList<>();
    private final List<String> names = new ArrayList<>();

    LayoutCanvas() {
        setRotationEnabled(false);
        setMultiSelection(true);
        // Enables the tool tips, see getToolTipText(MouseEvent).
        setToolTipText("");
    }

    /**
     * The name of the region under the mouse: the names are written only at the body regions and the selected region,
     * so the small regions of a block (e.g. the information block) don't hide each other.
     */
    @Override
    public String getToolTipText(MouseEvent e) {
        int i = areaAt(e.getPoint());
        return i >= 0 && i < names.size() ? names.get(i) : null;
    }

    /**
     * Sets the regions with their kinds and names (parallel lists).
     */
    void setRegions(List<ViewArea> areas, List<Kind> kinds, List<String> names) {
        this.kinds.clear();
        this.kinds.addAll(kinds);
        this.names.clear();
        this.names.addAll(names);
        setAreas(areas);
    }

    @Override
    protected boolean isResizable(int index) {
        return index < kinds.size() && kinds.get(index).resizable;
    }

    // ---------------------------------------------------------------------------------------------- snap

    @Override
    protected Point2D snapMove(Rectangle2D bounds, boolean free) {
        snapX = Double.NaN;
        snapY = Double.NaN;
        // Several selected regions all have their own rectangle.
        int index = getSelected();
        Kind kind = index >= 0 && index < kinds.size() ? kinds.get(index) : Kind.FIELD;
        if (free || kind == Kind.FLOW_VALUE)
            return new Point2D.Double();
        Snap x, y;
        if (kind.resizable) {
            x = snap(true, new double[]{bounds.getMinX(), bounds.getMaxX()}, bounds.getCenterX());
            y = snap(false, new double[]{bounds.getMinY(), bounds.getMaxY()}, bounds.getCenterY());
        } else {
            // A label gets a rectangle that is a little wider and higher than its text: only the left and upper edge
            // stay. The label of a flowing part can't be moved freely up and down.
            x = snap(true, new double[]{bounds.getMinX()}, Double.NaN);
            y = kind == Kind.LABEL_PLACED ? snap(false, new double[]{bounds.getMinY()}, Double.NaN) : NO_SNAP;
        }
        snapX = x.target();
        snapY = y.target();
        return new Point2D.Double(x.offset(), y.offset());
    }

    @Override
    protected Point2D snapResize(int handle, Point2D p, boolean free) {
        Snap x = !free && isVerticalEdge(handle) ? snap(true, new double[]{p.getX()}, Double.NaN) : NO_SNAP;
        Snap y = !free && isHorizontalEdge(handle) ? snap(false, new double[]{p.getY()}, Double.NaN) : NO_SNAP;
        snapX = x.target();
        snapY = y.target();
        return new Point2D.Double(p.getX() + x.offset(), p.getY() + y.offset());
    }

    /**
     * Where something snaps to.
     *
     * @param target The position in points, NaN if nothing is near enough.
     * @param offset The distance to move, 0 if nothing is near enough.
     */
    private record Snap(double target, double offset) {
        /**
         * The nearer one of this and moving the position to the target. False comparisons with NaN keep this one.
         */
        Snap nearer(double target, double position, double tolerance) {
            double limit = Double.isNaN(this.target) ? tolerance : Math.abs(offset);
            return Math.abs(target - position) < limit ? new Snap(target, target - position) : this;
        }
    }

    private static final Snap NO_SNAP = new Snap(Double.NaN, 0);

    /**
     * Finds the nearest position to snap to: the edges of the regions that are not selected for the edges, their
     * centers for the center, the guides for both. Of equally near ones the guide wins.
     *
     * @param x      True for horizontal positions (vertical edges), false for vertical ones.
     * @param edges  The positions of the dragged edges in points.
     * @param center The center of the dragged regions, NaN if it doesn't snap.
     */
    private Snap snap(boolean x, double[] edges, double center) {
        double tolerance = SNAP / (getScale() * getPixelsPerPoint());
        Snap best = NO_SNAP;
        for (Guide g : guides) {
            if (g.next() != next || g.vertical() != x)
                continue;
            double target = Rect.toPoints(g.position());
            for (double edge : edges)
                best = best.nearer(target, edge, tolerance);
            best = best.nearer(target, center, tolerance);
        }
        List<Integer> selection = getSelection();
        for (int i = 0; i < getAreaCount(); ++i) {
            if (!isResizable(i) || selection.contains(i))
                continue;
            Rectangle2D r = getArea(i).rect();
            for (double edge : edges) {
                best = best.nearer(x ? r.getMinX() : r.getMinY(), edge, tolerance);
                best = best.nearer(x ? r.getMaxX() : r.getMaxY(), edge, tolerance);
            }
            best = best.nearer(x ? r.getCenterX() : r.getCenterY(), center, tolerance);
        }
        return best;
    }

    // ---------------------------------------------------------------------------------------------- guides

    /**
     * Sets the guides.
     *
     * @param guides The guides of the layout, the list is changed when the user changes them.
     * @param next   The shown page: false for page 1, true for the following pages.
     */
    void setGuides(List<Guide> guides, boolean next) {
        this.guides = guides;
        this.next = next;
        repaint();
    }

    /**
     * Called when the user has added, moved or removed a guide.
     */
    protected void guidesChanged() {
    }

    /**
     * Starts to drag a new guide, it is not on the page yet.
     */
    void newGuide(boolean vertical) {
        draggedGuide = new Guide(next, vertical, 0);
        originalGuide = null;
        guideOnPage = false;
        guideMoved = true;
        guideMouse = null;
    }

    /**
     * Moves the dragged guide: to the edge of a region that is near, otherwise to a whole millimetre.
     *
     * @param p    The position of the mouse in the component.
     * @param free True to use the position of the mouse (a tenth of a millimetre).
     */
    void dragGuide(Point p, boolean free) {
        Rectangle page = getPageBounds();
        if (draggedGuide == null || page == null)
            return;
        if (!guideMoved && guideMouse.distance(p) < DRAG_START)
            return;
        guideMoved = true;
        guideMouse = p;
        boolean vertical = draggedGuide.vertical();
        // Also off the page if it is dragged back to the ruler while the page is scrolled.
        Rectangle visible = page.intersection(getVisibleRect());
        guideOnPage = vertical ? p.x >= visible.x && p.x <= visible.x + visible.width
                : p.y >= visible.y && p.y <= visible.y + visible.height;
        Point2D points = toPoints(p);
        double position = Rect.toMm(vertical ? points.getX() : points.getY());
        Snap edge = free ? NO_SNAP : snapGuide(vertical, Rect.toPoints(position));
        if (free)
            position = Math.round(position * 10) / 10.0;
        else if (Double.isNaN(edge.target()))
            position = Math.round(position);
        else
            position = Math.round(Rect.toMm(edge.target()) * 100) / 100.0;
        draggedGuide = new Guide(next, vertical, position);
        repaint();
    }

    /**
     * Ends dragging: the guide stays at its position, or is removed if it is off the page.
     */
    void dropGuide() {
        Guide guide = draggedGuide;
        if (guide == null)
            return;
        draggedGuide = null;
        if (guideOnPage && !guides.contains(guide))
            guides.add(guide);
        if (guideOnPage ? !guide.equals(originalGuide) : originalGuide != null)
            guidesChanged();
        repaint();
    }

    /**
     * The nearest edge of a region for a dragged guide.
     *
     * @param position The position of the guide in points.
     */
    private Snap snapGuide(boolean x, double position) {
        double tolerance = SNAP / (getScale() * getPixelsPerPoint());
        Snap best = NO_SNAP;
        for (int i = 0; i < getAreaCount(); ++i) {
            if (!isResizable(i))
                continue;
            Rectangle2D r = getArea(i).rect();
            best = best.nearer(x ? r.getMinX() : r.getMinY(), position, tolerance);
            best = best.nearer(x ? r.getMaxX() : r.getMaxY(), position, tolerance);
        }
        return best;
    }

    /**
     * The guide at the position, null if there is none. The regions of elements and labels are in front of the guides,
     * the body and its content are behind them.
     */
    private Guide guideAt(Point p) {
        Rectangle page = getPageBounds();
        if (page == null || !page.contains(p))
            return null;
        int area = areaAt(p);
        if (area >= 0 && area < kinds.size() && kinds.get(area) != Kind.BODY && kinds.get(area) != Kind.FLOW_VALUE)
            return null;
        for (Guide g : guides) {
            if (g.next() != next)
                continue;
            double points = Rect.toPoints(g.position());
            Point at = toComponentPoint(new Point2D.Double(points, points));
            if (Math.abs(g.vertical() ? at.x - p.x : at.y - p.y) <= GRAB_GUIDE)
                return g;
        }
        return null;
    }

    @Override
    protected void processMouseEvent(MouseEvent e) {
        if (draggedGuide != null) {
            if (e.getID() == MouseEvent.MOUSE_RELEASED && SwingUtilities.isLeftMouseButton(e))
                dropGuide();
            return;
        }
        // Ctrl and Shift select regions, the handles of the selected region are in front of the guides.
        if (e.getID() == MouseEvent.MOUSE_PRESSED && SwingUtilities.isLeftMouseButton(e) && !isSpacePan()
                && !e.isControlDown() && !e.isShiftDown() && !e.isMetaDown() && handleAt(e.getPoint()) == 0) {
            Guide guide = guideAt(e.getPoint());
            if (guide != null) {
                requestFocusInWindow();
                guides.remove(guide);
                draggedGuide = guide;
                originalGuide = guide;
                guideOnPage = true;
                guideMoved = false;
                guideMouse = e.getPoint();
                repaint();
                return;
            }
        }
        super.processMouseEvent(e);
        if (e.getID() == MouseEvent.MOUSE_RELEASED) {
            snapX = Double.NaN;
            snapY = Double.NaN;
            repaint();
        }
    }

    @Override
    protected void processMouseMotionEvent(MouseEvent e) {
        if (draggedGuide != null) {
            if (e.getID() == MouseEvent.MOUSE_DRAGGED)
                dragGuide(e.getPoint(), e.isControlDown());
            return;
        }
        super.processMouseMotionEvent(e);
        if (e.getID() == MouseEvent.MOUSE_MOVED && !isSpacePan() && handleAt(e.getPoint()) == 0) {
            Guide guide = guideAt(e.getPoint());
            if (guide != null)
                setCursor(Cursor.getPredefinedCursor(guide.vertical() ? Cursor.E_RESIZE_CURSOR : Cursor.N_RESIZE_CURSOR));
        }
    }

    /**
     * Shows the window of a window envelope on page 1.
     *
     * @param form The form of DIN 5008 that gives its position, null to hide it.
     */
    void setEnvelopeWindow(Layout.Form form) {
        envelope = form;
        repaint();
    }

    // ---------------------------------------------------------------------------------------------- paint

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Rectangle page = getPageBounds();
        if (page == null)
            return;
        if (envelope != null && !next)
            paintEnvelopeWindow((Graphics2D) g);
        g.setColor(GUIDE_COLOR);
        for (Guide guide : guides)
            if (guide.next() == next)
                paintLine(g, page, guide.vertical(), Rect.toPoints(guide.position()));
        if (draggedGuide != null && guideOnPage) {
            paintLine(g, page, draggedGuide.vertical(), Rect.toPoints(draggedGuide.position()));
            if (guideMoved)
                g.drawString(String.format(I18n.getLocale(), "%.1f mm", draggedGuide.position()),
                        guideMouse.x + 10, guideMouse.y - 6);
        }
        g.setColor(SNAP_COLOR);
        if (!Double.isNaN(snapX))
            paintLine(g, page, true, snapX);
        if (!Double.isNaN(snapY))
            paintLine(g, page, false, snapY);
    }

    /**
     * The window of the envelope: a light area with a dashed frame, its name above it.
     */
    private void paintEnvelopeWindow(Graphics2D g) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Point a = toComponentPoint(new Point2D.Double(Rect.toPoints(WINDOW_LEFT),
                    Rect.toPoints(envelope.addressTop)));
            Point b = toComponentPoint(new Point2D.Double(Rect.toPoints(WINDOW_LEFT + WINDOW_WIDTH),
                    Rect.toPoints(envelope.addressTop + WINDOW_HEIGHT)));
            double arc = 2 * WINDOW_CORNER * (b.x - a.x) / WINDOW_WIDTH;
            Shape window = new RoundRectangle2D.Double(a.x, a.y, b.x - a.x, b.y - a.y, arc, arc);
            g2.setColor(ENVELOPE_COLOR);
            g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.08f));
            g2.fill(window);
            g2.setComposite(AlphaComposite.SrcOver);
            g2.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 10f, new float[]{8f, 4f},
                    0f));
            g2.draw(window);
            g2.setFont(getFont().deriveFont(Font.PLAIN, Math.max(9f, getFont().getSize2D() - 2)));
            // Above the window at its right edge: what can be seen through it stays free, and the names of the
            // selected regions are written at their left edge.
            String name = I18n.t("layoutEditor.envelope.name", envelope.name());
            g2.drawString(name, b.x - g2.getFontMetrics().stringWidth(name) - 2,
                    a.y - g2.getFontMetrics().getDescent() - 2);
        } finally {
            g2.dispose();
        }
    }

    /**
     * A line across the page.
     *
     * @param position The position in points.
     */
    private void paintLine(Graphics g, Rectangle page, boolean vertical, double position) {
        Point p = toComponentPoint(new Point2D.Double(position, position));
        if (vertical)
            g.drawLine(p.x, page.y, p.x, page.y + page.height);
        else
            g.drawLine(page.x, p.y, page.x + page.width, p.y);
    }

    @Override
    protected void paintArea(Graphics2D g2, int index, ViewArea frame, boolean selected) {
        Kind kind = index < kinds.size() ? kinds.get(index) : Kind.FIELD;
        Shape shape = frame.shape();
        Rectangle2D r = frame.rect();
        g2.setColor(kind.color);
        if (kind != Kind.FLOW_VALUE) {
            g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, kind == Kind.BODY ? 0.06f : 0.14f));
            g2.fill(shape);
            g2.setComposite(AlphaComposite.SrcOver);
        }
        float[] dash = switch (kind) {
            case BODY -> new float[]{6f, 4f};
            case FLOW_VALUE, LABEL_PLACED, FLOW_LABEL -> new float[]{2f, 2f};
            default -> null;
        };
        // The others of the group of the selected one: dashed in the colour of the selection, they move with it.
        boolean companion = isCompanion(index);
        if (companion)
            dash = new float[]{4f, 3f};
        g2.setStroke(selected ? new BasicStroke(2f)
                : new BasicStroke(companion ? 1.5f : 1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, dash, 0f));
        g2.setColor(selected || companion ? Color.RED : kind.color);
        g2.draw(shape);
        // The name above the region (inside if there is no room above), for the regions the user places.
        String name = index < names.size() ? names.get(index) : null;
        if (name != null && (kind == Kind.BODY || selected)) {
            Font font = getFont().deriveFont(Font.PLAIN, Math.max(9f, getFont().getSize2D() - 2));
            g2.setFont(font);
            int ascent = g2.getFontMetrics().getAscent();
            float y = (float) (r.getMinY() > ascent + 2 ? r.getMinY() - 2 : r.getMinY() + ascent);
            g2.setColor(selected ? Color.RED : kind.color.darker());
            g2.drawString(name, (float) r.getMinX() + 1, y);
        }
    }
}
