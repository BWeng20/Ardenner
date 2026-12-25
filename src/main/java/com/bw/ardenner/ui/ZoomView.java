package com.bw.ardenner.ui;

import com.bw.ardenner.I18n;

import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.JViewport;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.event.ActionEvent;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.Point2D;

/**
 * A view of pages that is zoomed and moved in a scroll pane, the same way everywhere: the pages of the main window,
 * the page of the redaction dialog and of the layout editor, the SVG import, the previews of the wizards and of the
 * letter.
 * <ul>
 * <li>The zoom is a step of {@link ZoomSteps}, or 0: the content is fitted to the view. What fitted means (the whole
 * page, the width) is up to the subclass.</li>
 * <li>Ctrl and the mouse wheel zoom around the mouse, the wheel alone scrolls.</li>
 * <li>The right (or middle) mouse button moves the content, and so does the left one while Space is held. The arrow keys
 * move it too (Shift: further).</li>
 * </ul>
 * The property "zoom" is fired when the zoom changes, "shownZoom" when what is shown may have changed (fitted, it
 * changes with the size of the view or of the content). A {@link ZoomBar} shows the zoom and changes it; a view does
 * without one if it has no room for it.<br>
 * Without a scroll pane around it, the view is not zoomed or moved.
 */
public abstract class ZoomView extends JComponent {

    /**
     * The zoom in percent, 0 if the content is fitted to the view.
     */
    private int zoom;
    /**
     * A view that is zoomed together with this one, see {@link #zoomWith}. Null for none.
     */
    private ZoomView linked;
    /**
     * True while the Space key is held: dragging with the left mouse button moves the content, like in image editors.
     */
    private boolean spacePan;
    /**
     * While the content is moved: where the mouse was on the screen, and the view position then. Null otherwise.
     */
    private Point panStart;
    private Point panOrigin;

    /**
     * Moves the content with the mouse. It is on the view, and a subclass puts it on its children with
     * {@link #panWith}: they get the mouse events over them.
     */
    private final MouseAdapter panner = new MouseAdapter() {
        @Override
        public void mouseEntered(MouseEvent e) {
            // Space and the arrow keys work when the mouse is over the view (and don't press a button that has the
            // focus), but the focus is not taken from a text field the user types in.
            Component owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
            if (!(owner instanceof javax.swing.text.JTextComponent))
                requestFocusInWindow();
        }

        @Override
        public void mousePressed(MouseEvent e) {
            requestFocusInWindow();
            if (isPanButton(e))
                startPan(e);
        }

        @Override
        public void mouseDragged(MouseEvent e) {
            pan(e);
        }

        @Override
        public void mouseReleased(MouseEvent e) {
            if (panStart != null) {
                panStart = null;
                updatePanCursor();
            }
        }
    };

    protected ZoomView() {
        setFocusable(true);
        addMouseListener(panner);
        addMouseMotionListener(panner);
        addMouseWheelListener(this::wheelMoved);
        bindScroll(KeyEvent.VK_LEFT, -1, 0);
        bindScroll(KeyEvent.VK_RIGHT, 1, 0);
        bindScroll(KeyEvent.VK_UP, 0, -1);
        bindScroll(KeyEvent.VK_DOWN, 0, 1);
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0, false), "panOn");
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0, true), "panOff");
        getActionMap().put("panOn", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                setSpacePan(true);
            }
        });
        getActionMap().put("panOff", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                setSpacePan(false);
            }
        });
        // Space is not held any more if the focus goes elsewhere.
        addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                setSpacePan(false);
            }
        });
        // Fitted, the content changes with the size of the view: so does the percent that is shown.
        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                fireShownZoom();
            }
        });
    }

    // ---------------------------------------------------------------------------------------------- for subclasses

    /**
     * @return True if there is something to zoom.
     */
    protected abstract boolean hasContent();

    /**
     * @return What the fitted content is shown at in percent: 100 % is one pixel per point (72 dpi). Called only if
     * there is content.
     */
    protected abstract int fittedZoom();

    /**
     * @return The position of a point of the view on the content, in a measure that doesn't change with the zoom.
     */
    protected abstract Point2D contentAt(Point p);

    /**
     * @return The point of the view where a position on the content (see {@link #contentAt}) is shown.
     */
    protected abstract Point pointOf(Point2D content);

    /**
     * @return The biggest zoom that is offered in percent. By default the biggest step.
     */
    protected int largestZoom() {
        return ZoomSteps.largest();
    }

    /**
     * The zoom has changed, the view is laid out afterwards. Nothing by default.
     */
    protected void zoomChanged() {
    }

    /**
     * @return The tooltip of the button that fits the content to the view.
     */
    protected String fitToolTip() {
        return I18n.t("zoom.fit.tip");
    }

    /**
     * @return The cursor while the content is not moved, null for the one of the parent.
     */
    protected Cursor idleCursor() {
        return null;
    }

    /**
     * Lets a child move the content with the mouse, too.
     */
    protected void panWith(Component child) {
        child.addMouseListener(panner);
        child.addMouseMotionListener(panner);
    }

    /**
     * @return True if the mouse button of the event moves the content: the right or the middle one, or the left one
     * while Space is held. A subclass ignores such a press.
     */
    protected boolean isPanButton(MouseEvent e) {
        return spacePan || !SwingUtilities.isLeftMouseButton(e);
    }

    /**
     * @return True while Space is held: the left mouse button moves the content.
     */
    protected boolean isSpacePan() {
        return spacePan;
    }

    /**
     * @return True while the content is moved with the mouse.
     */
    protected boolean isPanning() {
        return panStart != null;
    }

    /**
     * Tells the {@link ZoomBar} and others that what is shown may have changed, e.g. the content or the selected page.
     */
    protected void fireShownZoom() {
        // Without an old value the event is always fired.
        firePropertyChange("shownZoom", null, getShownZoom());
    }

    // ---------------------------------------------------------------------------------------------- zoom

    /**
     * @return The zoom in percent, 0 if the content is fitted to the view.
     */
    public int getZoom() {
        return zoom;
    }

    /**
     * @return The zoom that is shown now in percent: the zoom, or what the fitted content is shown at. 0 if there is
     * no content.
     */
    public int getShownZoom() {
        if (zoom > 0)
            return zoom;
        return hasContent() ? fittedZoom() : 0;
    }

    /**
     * The next zoom step, see {@link ZoomSteps}.
     *
     * @param bigger True for the next bigger, false for the next smaller step.
     * @return The zoom in percent, the one that is set now if there is no such step.
     */
    public int nextZoom(boolean bigger) {
        return ZoomSteps.next(zoom, getShownZoom(), largestZoom(), bigger);
    }

    /**
     * Zooms the content. The point of the content that is below the given point stays below it. Fires the property
     * "zoom".
     *
     * @param percent The zoom in percent, 0 to fit the content to the view.
     * @param anchor  A point in the coordinates of the viewport, null for its center.
     */
    public void setZoom(int percent, Point anchor) {
        JViewport viewport = viewport();
        Point at = null;
        Point2D onContent = null;
        if (viewport != null && hasContent()) {
            at = anchor == null ? new Point(viewport.getWidth() / 2, viewport.getHeight() / 2) : anchor;
            Point position = viewport.getViewPosition();
            onContent = contentAt(new Point(position.x + at.x, position.y + at.y));
        }
        int old = zoom;
        // Both views first, then the position: they may scroll together.
        apply(percent);
        if (linked != null)
            linked.apply(percent);
        if (onContent != null) {
            // The layout now, so the content can be put back below the anchor.
            validateScrollPane();
            if (linked != null)
                linked.validateScrollPane();
            Point now = pointOf(onContent);
            moveView(now.x - at.x, now.y - at.y);
        }
        firePropertyChange("zoom", old, zoom);
        fireShownZoom();
        if (linked != null) {
            linked.firePropertyChange("zoom", old, percent);
            linked.fireShownZoom();
        }
    }

    /**
     * Zooms another view together with this one, both ways, e.g. two views of the same picture side by side. Both
     * have the same size of content.
     */
    public void zoomWith(ZoomView other) {
        linked = other;
        other.linked = this;
        other.apply(zoom);
    }

    private void apply(int percent) {
        zoom = percent;
        zoomChanged();
        revalidate();
        repaint();
    }

    private void validateScrollPane() {
        JViewport viewport = viewport();
        if (viewport != null && viewport.getParent() != null)
            viewport.getParent().validate();
    }

    /**
     * @return The viewport the view is in, null if it is in none.
     */
    protected JViewport viewport() {
        return getParent() instanceof JViewport viewport ? viewport : null;
    }

    /**
     * Ctrl and the wheel zoom around the mouse. Without Ctrl, or outside of a scroll pane, the event goes on to the
     * parent: the scroll pane scrolls as before.
     */
    private void wheelMoved(MouseWheelEvent e) {
        JViewport viewport = viewport();
        if (e.isControlDown() && viewport != null) {
            // Touchpads send small parts of a step, too.
            if (e.getWheelRotation() == 0 || !hasContent())
                return;
            int target = nextZoom(e.getWheelRotation() < 0);
            if (target != zoom)
                setZoom(target, SwingUtilities.convertPoint(this, e.getPoint(), viewport));
            return;
        }
        Container target = viewport != null && viewport.getParent() != null ? viewport.getParent() : getParent();
        if (target != null)
            target.dispatchEvent(SwingUtilities.convertMouseEvent(this, e, target));
    }

    // ---------------------------------------------------------------------------------------------- moving

    private void bindScroll(int key, int dx, int dy) {
        for (int step : new int[]{48, 192}) {
            String name = "scroll" + key + "_" + step;
            getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(key, step == 48 ? 0 : InputEvent.SHIFT_DOWN_MASK), name);
            getActionMap().put(name, new AbstractAction() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    JViewport viewport = viewport();
                    if (viewport != null) {
                        Point position = viewport.getViewPosition();
                        moveView(position.x + dx * step, position.y + dy * step);
                    }
                }
            });
        }
    }

    private void setSpacePan(boolean on) {
        if (spacePan != on) {
            spacePan = on;
            updatePanCursor();
        }
    }

    /**
     * The hand while the content is moved or Space is held, else the {@link #idleCursor()}.
     */
    private void updatePanCursor() {
        setCursor(spacePan || panStart != null ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : idleCursor());
    }

    /**
     * Moves the view, as far as the content goes.
     */
    private void moveView(int x, int y) {
        JViewport viewport = viewport();
        if (viewport == null)
            return;
        Dimension extent = viewport.getExtentSize();
        viewport.setViewPosition(new Point(
                Math.max(0, Math.min(x, getWidth() - extent.width)),
                Math.max(0, Math.min(y, getHeight() - extent.height))));
    }

    private void startPan(MouseEvent e) {
        JViewport viewport = viewport();
        if (viewport == null)
            return;
        panStart = e.getLocationOnScreen();
        panOrigin = viewport.getViewPosition();
        updatePanCursor();
    }

    /**
     * The content follows the mouse, as far as it can go. The position on the screen is used: the view moves while it
     * is dragged.
     */
    private void pan(MouseEvent e) {
        if (panStart == null)
            return;
        Point now = e.getLocationOnScreen();
        moveView(panOrigin.x - (now.x - panStart.x), panOrigin.y - (now.y - panStart.y));
    }
}
