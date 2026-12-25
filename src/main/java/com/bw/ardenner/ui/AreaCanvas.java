package com.bw.ardenner.ui;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Shows a page image and lets the user draw, select, move, resize and rotate rectangles.
 * Areas are reported in points of the displayed page.<br>
 * With {@link #setMultiSelection} several areas can be selected and moved together; dragging on the free page then
 * selects areas instead of drawing a new one.<br>
 * In a scroll pane the page is zoomed and moved like all views of pages, see {@link ZoomView}; fitted, the whole page is
 * in the view. 100 % is one pixel per point of the page.
 */
public class AreaCanvas extends ZoomView implements Scrollable {

    /**
     * Notifications of the canvas. Areas are in points of the displayed page,
     * indices refer to the list given to {@link AreaCanvas#setAreas}.
     */
    public interface AreaListener {
        void added(ViewArea area);

        void changed(int index, ViewArea area);

        void removed(int index);

        void selectionChanged();

        /**
         * Several areas were moved together by the distance (only with {@link AreaCanvas#setMultiSelection}).
         */
        default void groupMoved(List<Integer> indices, double dx, double dy) {
        }

        /**
         * Several areas are to be removed (only with {@link AreaCanvas#setMultiSelection}).
         */
        default void groupRemoved(List<Integer> indices) {
        }
    }


    private static final int LEFT = ViewArea.LEFT;
    private static final int RIGHT = ViewArea.RIGHT;
    private static final int TOP = ViewArea.TOP;
    private static final int BOTTOM = ViewArea.BOTTOM;

    /**
     * Distance in pixels to an edge that grabs the edge.
     */
    private static final int GRAB = 5;
    private static final int HANDLE_SIZE = 6;
    /**
     * Distance in pixels of the rotate handle to the upper edge.
     */
    private static final int ROTATE_DISTANCE = 22;
    private static final int ROTATE_RADIUS = 5;
    /**
     * With multiple selection: distance in pixels the mouse must be dragged before areas follow, so a click doesn't
     * move them.
     */
    protected static final int DRAG_START = 3;

    private enum Mode {NONE, CREATE, MOVE, RESIZE, ROTATE}

    private BufferedImage image;
    /**
     * The image halved {@link #halvings} times, see {@link #imageFor}. Null if it is not needed or not made yet.
     */
    private BufferedImage halved;
    private int halvings;
    /**
     * Fitted, the room in pixels that is left free around the page.
     */
    private int fitMargin;
    private Color color = Color.BLACK;
    private boolean antialiasing;
    private final Color selectColor = Color.RED;
    private final BasicStroke stroke = new BasicStroke(2f);
    private double pixelsPerPoint = 1;
    private final List<ViewArea> areas = new ArrayList<>();
    /**
     * The only selected area, -1 if none or several are selected.
     */
    private int selected = -1;
    /**
     * All selected areas.
     */
    private TreeSet<Integer> selection = new TreeSet<>();
    private boolean multiSelection;
    /**
     * False to offer no rotate handle: areas stay upright.
     */
    private boolean rotationEnabled = true;
    /**
     * False to let the user only select areas.
     */
    private boolean editable = true;
    private AreaListener areaListener;

    private Mode mode = Mode.NONE;
    private ViewArea dragOriginal;
    /**
     * The selected areas as they were when the drag started.
     */
    private final Map<Integer, ViewArea> dragOriginals = new TreeMap<>();
    /**
     * How far the areas were moved, in points.
     */
    private double movedX, movedY;
    /**
     * Areas that move with the only selected one without being selected, e.g. the others of its group.
     */
    private TreeSet<Integer> companions = new TreeSet<>();
    /**
     * Where the mouse was pressed; null once it was dragged far enough, see {@link #DRAG_START}.
     */
    private Point pressPoint;
    private Point2D dragStartPoint;
    private int dragHandle;
    private boolean dragChanged;

    /**
     * Rubber band for new areas in component coordinates.
     */
    private Point dragStart;
    private Point dragEnd;

    public AreaCanvas() {
        setCursor(Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR));

        MouseAdapter ma = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                // The right (or middle) mouse button, or Space and the left one, move the page, see ZoomView.
                if (image == null || isPanButton(e))
                    return;
                if (!editable) {
                    select(areaAt(e.getPoint()));
                    return;
                }
                if (multiSelection) {
                    int area = resizableAt(e.getPoint());
                    if (e.isControlDown() || e.isShiftDown() || e.isMetaDown()) {
                        if (area >= 0)
                            toggle(area);
                        else
                            startRubberBand(e.getPoint());
                        return;
                    }
                    if (selection.size() > 1 && selection.contains(area)) {
                        startDrag(Mode.MOVE, e.getPoint(), 0);
                        return;
                    }
                }
                if (rotationEnabled && selected >= 0 && areas.get(selected).onRotateHandle(toPoints(e.getPoint()), rotateDistance(), rotateTolerance())) {
                    startDrag(Mode.ROTATE, e.getPoint(), 0);
                    return;
                }
                int handle = handleAt(e.getPoint());
                if (handle != 0) {
                    startDrag(Mode.RESIZE, e.getPoint(), handle);
                    return;
                }
                int hit = areaAt(e.getPoint());
                if (hit >= 0) {
                    select(hit);
                    startDrag(Mode.MOVE, e.getPoint(), 0);
                } else {
                    select(-1);
                    startRubberBand(e.getPoint());
                }
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (multiSelection && pressPoint != null && (mode == Mode.MOVE || mode == Mode.RESIZE)) {
                    if (pressPoint.distance(e.getPoint()) < DRAG_START)
                        return;
                    pressPoint = null;
                }
                switch (mode) {
                    case CREATE -> dragEnd = e.getPoint();
                    case MOVE -> move(e.getPoint(), e.isControlDown());
                    case RESIZE -> resize(e.getPoint(), e.isControlDown());
                    case ROTATE -> rotate(e.getPoint(), e.isShiftDown());
                    default -> {
                    }
                }
                repaint();
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                if (mode == Mode.CREATE && image != null && areaListener != null) {
                    Rectangle2D r = new Rectangle2D.Double();
                    // The area may reach beyond the page.
                    r.setFrameFromDiagonal(toPoints(dragStart), toPoints(e.getPoint()));
                    // Ignore accidental clicks.
                    if (r.getWidth() * getScale() * pixelsPerPoint >= 3
                            && r.getHeight() * getScale() * pixelsPerPoint >= 3) {
                        if (multiSelection)
                            selectInside(r);
                        else
                            areaListener.added(new ViewArea(r));
                    }
                } else if ((mode == Mode.MOVE || mode == Mode.RESIZE || mode == Mode.ROTATE) && dragChanged && areaListener != null) {
                    if (mode == Mode.MOVE && dragOriginals.size() > 1)
                        areaListener.groupMoved(List.copyOf(dragOriginals.keySet()), movedX, movedY);
                    else if (selected >= 0)
                        areaListener.changed(selected, areas.get(selected));
                    else
                        areaListener.groupMoved(List.copyOf(selection), movedX, movedY);
                } else if (mode == Mode.MOVE && selection.size() > 1) {
                    // A click on one of several selected areas selects it alone.
                    select(areaAt(e.getPoint()));
                }
                mode = Mode.NONE;
                dragStart = null;
                dragEnd = null;
                dragOriginal = null;
                dragOriginals.clear();
                pressPoint = null;
                dragChanged = false;
                repaint();
                updateCursor(e.getPoint());
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                updateCursor(e.getPoint());
            }
        };
        addMouseListener(ma);
        addMouseMotionListener(ma);

        Action delete = new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (areaListener == null || !editable)
                    return;
                if (selected >= 0)
                    areaListener.removed(selected);
                else if (!selection.isEmpty())
                    areaListener.groupRemoved(List.copyOf(selection));
            }
        };
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "deleteArea");
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_BACK_SPACE, 0), "deleteArea");
        getActionMap().put("deleteArea", delete);
    }

    @Override
    protected Cursor idleCursor() {
        return Cursor.getPredefinedCursor(editable ? Cursor.CROSSHAIR_CURSOR : Cursor.DEFAULT_CURSOR);
    }

    /**
     * @param enabled False to offer no rotate handle (default true).
     */
    public void setRotationEnabled(boolean enabled) {
        this.rotationEnabled = enabled;
        repaint();
    }

    /**
     * @param editable False to let the user only select areas, not draw, change or remove them (default true).
     */
    public void setEditable(boolean editable) {
        this.editable = editable;
        setCursor(Cursor.getPredefinedCursor(editable ? Cursor.CROSSHAIR_CURSOR : Cursor.DEFAULT_CURSOR));
        repaint();
    }

    /**
     * @param enabled True to let the user select several areas and move them together (default false). Only areas
     *                that can be resized can be selected together.
     */
    public void setMultiSelection(boolean enabled) {
        this.multiSelection = enabled;
    }

    /**
     * Whether an area can be resized with its handles. All can by default; a subclass may keep some at their size
     * (they can still be moved).
     */
    protected boolean isResizable(int index) {
        return true;
    }

    /**
     * Lets a subclass correct the position of moved areas, e.g. to snap them to others. Nothing by default.
     *
     * @param bounds The bounds of the moved areas at the position of the mouse, in points.
     * @param free   True if the user wants no correction.
     * @return The distance to add.
     */
    protected Point2D snapMove(Rectangle2D bounds, boolean free) {
        return new Point2D.Double();
    }

    /**
     * Lets a subclass correct the position of the edges that are dragged. Nothing by default.
     *
     * @param handle The dragged edges, see {@link #isVerticalEdge} and {@link #isHorizontalEdge}.
     * @param p      The position of the mouse in points.
     * @param free   True if the user wants no correction.
     * @return The position to use.
     */
    protected Point2D snapResize(int handle, Point2D p, boolean free) {
        return p;
    }

    /**
     * True if the handle drags the left or right edge.
     */
    protected static boolean isVerticalEdge(int handle) {
        return (handle & (LEFT | RIGHT)) != 0;
    }

    /**
     * True if the handle drags the upper or lower edge.
     */
    protected static boolean isHorizontalEdge(int handle) {
        return (handle & (TOP | BOTTOM)) != 0;
    }

    public void setColor(Color color) {
        this.color = color;
        repaint();
    }

    public void setAntialiasing(boolean antialiasing) {
        this.antialiasing = antialiasing;
        repaint();
    }

    /**
     * Image pixels per point of the page.
     */
    public double getPixelsPerPoint() {
        return pixelsPerPoint;
    }

    /**
     * Sets the picture of the page. The zoom stays: a picture of the same page at another resolution is shown at the
     * same size.
     */
    public void setImage(BufferedImage image, double pixelsPerPoint) {
        this.image = image;
        this.halved = null;
        this.pixelsPerPoint = pixelsPerPoint;
        revalidate();
        repaint();
        fireShownZoom();
    }

    /**
     * @param margin Fitted, the room in pixels that is left free around the page (default 0).
     */
    public void setFitMargin(int margin) {
        this.fitMargin = margin;
        repaint();
    }

    /**
     * Sets the areas. The selection is kept if possible.
     */
    public void setAreas(List<ViewArea> newAreas) {
        areas.clear();
        areas.addAll(newAreas);
        companions = new TreeSet<>();
        if (!selection.isEmpty() && selection.last() >= areas.size())
            select(-1);
        repaint();
    }

    public int getAreaCount() {
        return areas.size();
    }

    protected ViewArea getArea(int index) {
        return areas.get(index);
    }

    /**
     * @return The only selected area, -1 if none or several are selected.
     */
    public int getSelected() {
        return selected;
    }

    /**
     * @return All selected areas in ascending order.
     */
    public List<Integer> getSelection() {
        return List.copyOf(selection);
    }

    public void select(int index) {
        setSelection(index < 0 ? List.of() : List.of(index));
    }

    /**
     * Selects the areas, indices without an area are ignored.
     */
    public void setSelection(List<Integer> indices) {
        TreeSet<Integer> now = new TreeSet<>(indices);
        now.removeIf(i -> i < 0 || i >= areas.size());
        if (now.equals(selection))
            return;
        // The dragged areas are not the selected ones any more.
        if (mode == Mode.MOVE || mode == Mode.RESIZE || mode == Mode.ROTATE)
            mode = Mode.NONE;
        selection = now;
        selected = now.size() == 1 ? now.first() : -1;
        companions = new TreeSet<>();
        repaint();
        if (areaListener != null)
            areaListener.selectionChanged();
    }

    /**
     * Sets the areas that move with the only selected one when it is dragged; they are shown, but not selected. A new
     * selection or new areas end them.
     */
    public void setCompanions(List<Integer> indices) {
        TreeSet<Integer> now = new TreeSet<>(indices);
        now.removeIf(i -> i < 0 || i >= areas.size() || selection.contains(i));
        companions = now;
        repaint();
    }

    /**
     * True for an area that moves with the selected one, see {@link #setCompanions}.
     */
    protected boolean isCompanion(int index) {
        return companions.contains(index);
    }

    /**
     * Adds an area to the selected ones or removes it. A selected area that can't be part of a group is replaced.
     */
    private void toggle(int index) {
        List<Integer> now = resizableSelection();
        if (!now.remove((Integer) index))
            now.add(index);
        setSelection(now);
    }

    /**
     * Adds the areas that are completely inside the rectangle (in points) to the selected ones.
     */
    private void selectInside(Rectangle2D r) {
        List<Integer> now = resizableSelection();
        for (int i = 0; i < areas.size(); ++i)
            if (isResizable(i) && r.contains(areas.get(i).rect()))
                now.add(i);
        setSelection(now);
    }

    private List<Integer> resizableSelection() {
        List<Integer> result = new ArrayList<>(selection);
        result.removeIf(i -> !isResizable(i));
        return result;
    }

    public void setAreaListener(AreaListener areaListener) {
        this.areaListener = areaListener;
    }

    private void startRubberBand(Point p) {
        mode = Mode.CREATE;
        dragStart = p;
        dragEnd = p;
    }

    /**
     * Starts to drag the selected area, or all selected areas for {@link Mode#MOVE}.
     */
    private void startDrag(Mode mode, Point p, int handle) {
        this.mode = mode;
        this.dragOriginal = selected >= 0 ? areas.get(selected) : null;
        this.dragOriginals.clear();
        for (int i : selection)
            dragOriginals.put(i, areas.get(i));
        if (mode == Mode.MOVE && selected >= 0)
            for (int i : companions)
                dragOriginals.put(i, areas.get(i));
        this.pressPoint = p;
        this.dragStartPoint = toPoints(p);
        this.dragHandle = handle;
        this.dragChanged = false;
    }

    private void move(Point p, boolean free) {
        Point2D now = toPoints(p);
        movedX = now.getX() - dragStartPoint.getX();
        movedY = now.getY() - dragStartPoint.getY();
        Rectangle2D bounds = null;
        for (ViewArea area : dragOriginals.values()) {
            Rectangle2D r = area.moved(movedX, movedY).rect();
            bounds = bounds == null ? r : bounds.createUnion(r);
        }
        Point2D snap = snapMove(bounds, free);
        movedX += snap.getX();
        movedY += snap.getY();
        for (Map.Entry<Integer, ViewArea> e : dragOriginals.entrySet())
            areas.set(e.getKey(), e.getValue().moved(movedX, movedY));
        dragChanged = movedX != 0 || movedY != 0;
    }

    private void resize(Point p, boolean free) {
        areas.set(selected, dragOriginal.resized(dragHandle, snapResize(dragHandle, toPoints(p), free)));
        dragChanged = true;
    }

    private void rotate(Point p, boolean snap) {
        areas.set(selected, dragOriginal.rotatedTo(toPoints(p), snap));
        dragChanged = true;
    }

    /**
     * Distances in pixels are converted to points of the page.
     */
    private double grabTolerance() {
        return GRAB / (getScale() * pixelsPerPoint);
    }

    private double rotateDistance() {
        return ROTATE_DISTANCE / (getScale() * pixelsPerPoint);
    }

    private double rotateTolerance() {
        return (ROTATE_RADIUS + 2) / (getScale() * pixelsPerPoint);
    }

    /**
     * The topmost area (last drawn) at the position, -1 if there is none, e.g. as long as the page isn't loaded.
     */
    protected int areaAt(Point p) {
        if (image == null)
            return -1;
        for (int i = areas.size() - 1; i >= 0; --i) {
            if (areas.get(i).contains(toPoints(p)))
                return i;
        }
        return -1;
    }

    /**
     * The topmost area at the position that can be resized, -1 if there is none.
     */
    private int resizableAt(Point p) {
        for (int i = areas.size() - 1; i >= 0; --i) {
            if (isResizable(i) && areas.get(i).contains(toPoints(p)))
                return i;
        }
        return -1;
    }

    /**
     * The edges of the selected area that are grabbed at the position, 0 if there are none.
     */
    protected int handleAt(Point p) {
        if (image == null || selected < 0 || !isResizable(selected))
            return 0;
        Point2D pt = toPoints(p);
        int handle = areas.get(selected).handleAt(pt, grabTolerance());
        if (multiSelection) {
            // The middle half of an area always moves it: the handles would cover a low area completely.
            Rectangle2D r = areas.get(selected).rect();
            if (Math.abs(pt.getX() - r.getCenterX()) < r.getWidth() / 4)
                handle &= ~(LEFT | RIGHT);
            if (Math.abs(pt.getY() - r.getCenterY()) < r.getHeight() / 4)
                handle &= ~(TOP | BOTTOM);
        }
        return handle;
    }

    private void updateCursor(Point p) {
        if (isSpacePan() || isPanning()) {
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            return;
        }
        if (!editable) {
            setCursor(Cursor.getPredefinedCursor(image != null && areaAt(p) >= 0 ? Cursor.HAND_CURSOR
                    : Cursor.DEFAULT_CURSOR));
            return;
        }
        int type = Cursor.CROSSHAIR_CURSOR;
        if (image != null) {
            Point2D pt = toPoints(p);
            ViewArea sel = selected >= 0 ? areas.get(selected) : null;
            int handle = handleAt(p);
            if (rotationEnabled && sel != null && sel.onRotateHandle(pt, rotateDistance(), rotateTolerance())) {
                type = Cursor.HAND_CURSOR;
            } else if (handle != 0) {
                type = resizeCursor(handle, sel.angle());
            } else if (areaAt(p) >= 0) {
                type = Cursor.MOVE_CURSOR;
            }
        }
        setCursor(Cursor.getPredefinedCursor(type));
    }

    /**
     * The resize cursor that fits the direction of the handle on the rotated area.
     */
    private static int resizeCursor(int handle, double angle) {
        double dx = ((handle & RIGHT) != 0 ? 1 : 0) - ((handle & LEFT) != 0 ? 1 : 0);
        double dy = ((handle & BOTTOM) != 0 ? 1 : 0) - ((handle & TOP) != 0 ? 1 : 0);
        // Direction on the screen in steps of 45 degrees, 0 is east, clockwise.
        double a = Math.atan2(dy, dx) + angle;
        int octant = (int) Math.floorMod(Math.round(a / (Math.PI / 4)), 8L);
        return switch (octant) {
            case 0 -> Cursor.E_RESIZE_CURSOR;
            case 1 -> Cursor.SE_RESIZE_CURSOR;
            case 2 -> Cursor.S_RESIZE_CURSOR;
            case 3 -> Cursor.SW_RESIZE_CURSOR;
            case 4 -> Cursor.W_RESIZE_CURSOR;
            case 5 -> Cursor.NW_RESIZE_CURSOR;
            case 6 -> Cursor.N_RESIZE_CURSOR;
            default -> Cursor.NE_RESIZE_CURSOR;
        };
    }

    /**
     * Component pixels per image pixel.
     */
    public double getScale() {
        if (image == null)
            return 1;
        int displayWidth = displayWidth();
        if (displayWidth > 0)
            return (double) displayWidth / image.getWidth();
        return Math.min((double) (getWidth() - 2 * fitMargin) / image.getWidth(),
                (double) (getHeight() - 2 * fitMargin) / image.getHeight());
    }

    /**
     * Width of the page on the screen in pixels for the zoom, 0 if the page is fitted to the component.
     */
    private int displayWidth() {
        if (image == null || getZoom() <= 0)
            return 0;
        return (int) Math.round(image.getWidth() / pixelsPerPoint * getZoom() / 100.0);
    }

    /**
     * @return Where the page is shown in the component, null if there is no page yet.
     */
    public Rectangle getPageBounds() {
        if (image == null)
            return null;
        return new Rectangle((int) offsetX(), (int) offsetY(),
                (int) (image.getWidth() * getScale()), (int) (image.getHeight() * getScale()));
    }

    // ---------------------------------------------------------------------------------------------- zoom

    @Override
    protected boolean hasContent() {
        return image != null;
    }

    @Override
    protected int fittedZoom() {
        return (int) Math.round(getScale() * pixelsPerPoint * 100);
    }

    /**
     * A bigger page is rendered for a big zoom: not more than {@link ZoomSteps} allows.
     */
    @Override
    protected int largestZoom() {
        if (image == null)
            return ZoomSteps.largest();
        return ZoomSteps.largest(image.getWidth() / pixelsPerPoint, image.getHeight() / pixelsPerPoint);
    }

    @Override
    protected Point2D contentAt(Point p) {
        return toPoints(p);
    }

    @Override
    protected Point pointOf(Point2D content) {
        return toComponentPoint(content);
    }

    /**
     * @return The point of the component where the point of the page (in points) is shown.
     */
    public Point toComponentPoint(Point2D page) {
        double s = getScale() * pixelsPerPoint;
        return new Point((int) Math.round(offsetX() + page.getX() * s), (int) Math.round(offsetY() + page.getY() * s));
    }

    @Override
    public Dimension getPreferredSize() {
        int displayWidth = displayWidth();
        if (displayWidth <= 0)
            return super.getPreferredSize();
        return new Dimension(displayWidth,
                (int) Math.round(displayWidth * (double) image.getHeight() / image.getWidth()));
    }

    @Override
    public Dimension getPreferredScrollableViewportSize() {
        return getPreferredSize();
    }

    @Override
    public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
        return 24;
    }

    @Override
    public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
        return Math.max(24, (orientation == SwingConstants.VERTICAL ? visibleRect.height : visibleRect.width) - 24);
    }

    /**
     * The page is fitted to the viewport, or it is smaller than the viewport: the component fills it, so the
     * page is in the middle.
     */
    @Override
    public boolean getScrollableTracksViewportWidth() {
        return displayWidth() <= 0 || (getParent() instanceof JViewport v && v.getWidth() >= getPreferredSize().width);
    }

    @Override
    public boolean getScrollableTracksViewportHeight() {
        return displayWidth() <= 0 || (getParent() instanceof JViewport v && v.getHeight() >= getPreferredSize().height);
    }

    private double offsetX() {
        return (getWidth() - image.getWidth() * getScale()) / 2;
    }

    private double offsetY() {
        return (getHeight() - image.getHeight() * getScale()) / 2;
    }

    public Point2D toPoints(Point p) {
        double s = getScale() * pixelsPerPoint;
        return new Point2D.Double((p.x - offsetX()) / s, (p.y - offsetY()) / s);
    }

    private Rectangle2D toComponentRect(Rectangle2D r) {
        double s = getScale() * pixelsPerPoint;
        return new Rectangle2D.Double(offsetX() + r.getX() * s, offsetY() + r.getY() * s, r.getWidth() * s, r.getHeight() * s);
    }

    private ViewArea toComponentFrame(ViewArea area) {
        return new ViewArea(toComponentRect(area.rect()), area.angle());
    }


    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setColor(getBackground());
            g2.fillRect(0, 0, getWidth(), getHeight());
            if (image == null)
                return;
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2.drawImage(imageFor(getScale() * g2.getTransform().getScaleX()), (int) offsetX(), (int) offsetY(),
                    (int) (image.getWidth() * getScale()), (int) (image.getHeight() * getScale()), null);

            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                    antialiasing ? RenderingHints.VALUE_ANTIALIAS_ON : RenderingHints.VALUE_ANTIALIAS_OFF);
            for (int i = 0; i < areas.size(); ++i) {
                ViewArea frame = toComponentFrame(areas.get(i));
                paintArea(g2, i, frame, selection.contains(i));
                if (i == selected && editable)
                    paintHandles(g2, frame, isResizable(i), rotationEnabled);
            }
            if (mode == Mode.CREATE && dragStart != null && dragEnd != null) {
                Rectangle2D r = new Rectangle2D.Double();
                r.setFrameFromDiagonal(dragStart, dragEnd);
                g2.setColor(Color.RED);
                g2.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[]{4f, 4f}, 0f));
                g2.draw(r);
            }
        } finally {
            g2.dispose();
        }
    }

    /**
     * The image to paint. Below half of the size, scaling skips whole rows and columns of pixels and thin lines get
     * lost. So the image is halved before, until at least half of its size is needed.
     *
     * @param scale Pixels of the screen per image pixel.
     */
    private BufferedImage imageFor(double scale) {
        int n = 0;
        // Never smaller than a sixteenth, also if the component has no size.
        for (double s = scale; s < 0.5 && n < 4; s *= 2)
            ++n;
        if (n == 0)
            return image;
        if (halved == null || halvings != n) {
            halved = image;
            for (int i = 0; i < n; ++i)
                halved = half(halved);
            halvings = n;
        }
        return halved;
    }

    private static BufferedImage half(BufferedImage img) {
        BufferedImage half = new BufferedImage((img.getWidth() + 1) / 2, (img.getHeight() + 1) / 2,
                img.getColorModel().hasAlpha() ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        Graphics2D g = half.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(img, 0, 0, half.getWidth(), half.getHeight(), null);
        g.dispose();
        return half;
    }

    /**
     * Paints an area, the handles of a selected one are painted afterwards. By default a semi transparent fill in the
     * colour of the canvas, so the user still sees what is going to be removed, and a border.
     *
     * @param index    The index of the area.
     * @param frame    The area in component coordinates.
     * @param selected True if the area is selected.
     */
    protected void paintArea(Graphics2D g2, int index, ViewArea frame, boolean selected) {
        Shape c = frame.shape();
        g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.6f));
        g2.setColor(color);
        g2.fill(c);
        g2.setComposite(AlphaComposite.SrcOver);
        g2.setStroke(new BasicStroke(1f));
        if (selected) {
            g2.setColor(selectColor);
            g2.setStroke(stroke);
            g2.draw(c);
        } else {
            // Visible on bright pages even if the color is white.
            g2.setColor(color.darker());
            g2.draw(c);
        }
    }

    /**
     * Paints the handles of a selected area, they are turned with the area.
     *
     * @param area      The area in component coordinates.
     * @param resizable False to paint no resize handles.
     * @param rotatable False to paint no rotate handle.
     */
    private static void paintHandles(Graphics2D g2, ViewArea area, boolean resizable, boolean rotatable) {
        Rectangle2D c = area.rect();
        Graphics2D g = (Graphics2D) g2.create();
        try {
            g.rotate(area.angle(), c.getCenterX(), c.getCenterY());
            double[] xs = {c.getMinX(), c.getCenterX(), c.getMaxX()};
            double[] ys = {c.getMinY(), c.getCenterY(), c.getMaxY()};
            g.setStroke(new BasicStroke(1f));
            for (int ix = 0; ix < 3 && resizable; ++ix) {
                for (int iy = 0; iy < 3; ++iy) {
                    if (ix == 1 && iy == 1)
                        continue;
                    Rectangle2D h = new Rectangle2D.Double(xs[ix] - HANDLE_SIZE / 2.0, ys[iy] - HANDLE_SIZE / 2.0, HANDLE_SIZE, HANDLE_SIZE);
                    g.setColor(Color.WHITE);
                    g.fill(h);
                    g.setColor(Color.RED);
                    g.draw(h);
                }
            }
            if (!rotatable)
                return;
            // The rotate handle: a circle on a short line above the upper edge.
            double hx = c.getCenterX();
            double hy = c.getMinY() - ROTATE_DISTANCE;
            g.setColor(Color.RED);
            g.draw(new Line2D.Double(hx, c.getMinY() - HANDLE_SIZE / 2.0, hx, hy + ROTATE_RADIUS));
            Ellipse2D circle = new Ellipse2D.Double(hx - ROTATE_RADIUS, hy - ROTATE_RADIUS, 2 * ROTATE_RADIUS, 2 * ROTATE_RADIUS);
            g.setColor(Color.WHITE);
            g.fill(circle);
            g.setColor(Color.RED);
            g.draw(circle);
        } finally {
            g.dispose();
        }
    }
}
