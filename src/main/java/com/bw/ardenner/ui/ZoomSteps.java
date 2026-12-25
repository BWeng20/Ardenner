package com.bw.ardenner.ui;

/**
 * The zoom steps of the views of pages (the redaction dialog, the layout editor, the preview of the pages) in percent.
 * 100 % is one pixel per point of the page (72 dpi).
 */
public final class ZoomSteps {

    static final int[] STEPS = {50, 75, 100, 150, 200, 300, 400};
    /**
     * A picture of more pixels is not rendered: the biggest zoom steps are not offered for a big page.
     */
    private static final long MAX_PIXELS = 40_000_000L;

    private ZoomSteps() {
    }

    static int smallest() {
        return STEPS[0];
    }

    static int largest() {
        return STEPS[STEPS.length - 1];
    }

    /**
     * The biggest zoom in percent for a page that is rendered for the zoom: it needs no more than {@link #MAX_PIXELS}.
     *
     * @param pageWidth  The width of the page in points.
     * @param pageHeight The height of the page in points.
     */
    public static int largest(double pageWidth, double pageHeight) {
        int most = (int) Math.floor(100 * Math.sqrt(MAX_PIXELS / (pageWidth * pageHeight)));
        return Math.max(smallest(), Math.min(largest(), most));
    }

    /**
     * The next zoom step. A zoom is a step, a fitted page is between two steps: the step comes after a small distance.
     *
     * @param zoom    The zoom in percent, 0 if the page is fitted to the window.
     * @param current What is shown now in percent: the zoom, or what the fitted page is.
     * @param max     The biggest step that is offered.
     * @param bigger  True for the next bigger, false for the next smaller step.
     * @return The step, or the zoom if there is no such step.
     */
    public static int next(int zoom, int current, int max, boolean bigger) {
        int result = zoom;
        for (int step : STEPS) {
            if (step > max)
                break;
            if (bigger && step > current + 1)
                return step;
            if (!bigger && step < current - 1)
                result = step;
        }
        return result;
    }
}
