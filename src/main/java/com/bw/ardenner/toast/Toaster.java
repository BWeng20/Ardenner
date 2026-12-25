package com.bw.ardenner.toast;

import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLayeredPane;
import javax.swing.SwingUtilities;
import java.awt.Point;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.util.ArrayList;
import java.util.List;

/**
 * Manages Toast messages.
 */
public class Toaster {

    private JLayeredPane layeredPane;
    private final List<Toast> bread = new ArrayList<>();
    /**
     * The controls at the right edge of the frame the toasts must not cover, null if there are none.
     */
    private JComponent rightControls;

    public static int HORIZONTAL_GAP = 5;
    public static int VERTICAL_GAP = 5;

    /**
     * Milliseconds a toast should be shown on screen.
     * If user is hovering with the mouse over a toast, it is not automatically closed.
     */
    public static int closeDelayMS = 5000;

    /**
     * Duration for toasts that stay until the user (or {@link #close(Toast)}) closes them.
     */
    public static final int UNTIL_CLOSED = 0;


    /**
     * Initialize a new instance. Each frame should have its own instance.
     * The owning frame must call {@link Toaster#attachFrame(JFrame)}.
     */
    public Toaster() {
    }

    /**
     * Attacks the toaster to a frame. The toasts will be shown on the layered-pane of the frame.<br>
     * This can be done only once for each Toaster instance.
     *
     * @param frame The frame to attach to.
     */
    public void attachFrame(JFrame frame) {
        if (layeredPane != null)
            throw new IllegalStateException("Toaster is already attached to a frame");
        layeredPane = frame.getLayeredPane();
        frame.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                repositionPanels();
            }
        });
    }

    /**
     * The toasts are shown left of these controls, not over them.
     *
     * @param controls Controls at the right edge of the frame.
     */
    public void setRightControls(JComponent controls) {
        rightControls = controls;
    }

    /**
     * Shows a toast.
     *
     * @param type       The type of toast.
     * @param durationMS The time (in milliseconds) to stay on screen, {@link #UNTIL_CLOSED} to stay until closed.
     * @param message    The message (should be html). Will be used with "format" if arguments are not empty.
     * @param arguments  The arguments for the "format" call.
     */
    public Toast toast(ToastType type, int durationMS, String message, Object... arguments) {
        if (layeredPane != null) {
            final Toast[] toasts = new Toast[1];

            if (arguments.length > 0)
                message = String.format(message, arguments);

            toasts[0] = new Toast(type, durationMS, message, () -> removeNotification(toasts[0]),
                    rightEdge() - 2 * HORIZONTAL_GAP);
            // A new component sits at (0,0) until the fade-in runs, which showed the toast in the upper left corner.
            toasts[0].setLocation(layeredPane.getWidth(), layeredPane.getHeight());
            layeredPane.add(toasts[0], JLayeredPane.POPUP_LAYER);
            bread.add(0, toasts[0]);
            SwingUtilities.invokeLater(() -> {
                animateFadeIn(toasts[0]);
                layeredPane.repaint();
            });

            return toasts[0];
        } else {
            return null;
        }
    }


    /**
     * Shows an informative toast.
     *
     * @param message   The message (should be html). Will be used with "format" if arguments are not empty.
     * @param arguments The arguments for the "format" call.
     */
    public Toast toast(String message, Object... arguments) {
        return toast(ToastType.INFO, Toaster.closeDelayMS, message, arguments);
    }


    private void animateFadeIn(Toast panel) {
        panel.setLocation(layeredPane.getWidth(), layeredPane.getHeight());
        repositionPanels();
    }

    /**
     * Removes all toasts and stops their timers, e.g. before the owning window is disposed.
     */
    public void clear() {
        if (layeredPane == null)
            return;
        for (Toast t : bread) {
            layeredPane.remove(t);
            t.cleanUp();
        }
        bread.clear();
        layeredPane.repaint();
    }

    /**
     * Milliseconds a toast stays on screen after it was closed by {@link #close(Toast)}.
     */
    public static int closeFromCodeDelayMS = 2000;

    /**
     * Closes a toast from code: it stays {@link #closeFromCodeDelayMS} on screen, so the user can still see it, and is
     * then removed as normal. Does nothing if it is already closed. The close button of the toast closes immediately.
     */
    public void close(Toast toast) {
        if (toast == null || !bread.contains(toast))
            return;
        javax.swing.Timer timer = new javax.swing.Timer(closeFromCodeDelayMS, e -> {
            // The user may have closed it meanwhile.
            if (bread.contains(toast))
                removeNotification(toast);
        });
        timer.setRepeats(false);
        timer.start();
    }

    private void removeNotification(Toast toast) {
        layeredPane.remove(toast);
        bread.remove(toast);
        toast.cleanUp();
        repositionPanels();
        layeredPane.repaint();
    }

    private void animateMove(Toast toast, int x, int y) {
        Point c = toast.getLocation();
        if (c.x == x && c.y == y)
            return;

        toast.animateTo(500, x, y);
    }

    /**
     * @return Where the room for the toasts ends on the right.
     */
    private int rightEdge() {
        if (rightControls == null || !rightControls.isShowing() || rightControls.getWidth() == 0)
            return layeredPane.getWidth();
        return SwingUtilities.convertPoint(rightControls, 0, 0, layeredPane).x;
    }

    private void repositionPanels() {
        int right = rightEdge();
        int y = layeredPane.getHeight();
        for (Toast panel : bread) {
            y -= panel.getHeight() + VERTICAL_GAP;
            animateMove(panel, right - HORIZONTAL_GAP - panel.getWidth(), y);
        }
    }
}