package com.bw.ardenner.template.model;

import java.awt.Rectangle;
import java.awt.geom.Rectangle2D;

/**
 * What is cut off at each side of a picture, in percent of its width or height. It refers to the picture before it is
 * turned, see {@link Element#rotation}.
 */
public record Crop(double left, double top, double right, double bottom) {

    /**
     * At least this much of the width and the height is kept by {@link #of}, in percent.
     */
    private static final double MIN_REST = 1;

    /**
     * True if nothing negative is cut off and something of the picture is left.
     */
    public boolean isValid() {
        return left >= 0 && top >= 0 && right >= 0 && bottom >= 0 && left + right < 100 && top + bottom < 100;
    }

    /**
     * The crop that leaves an area of a picture. The values are rounded as in the layout file.
     *
     * @param area   The area in pixels, what is outside the picture is ignored.
     * @param width  The width of the picture in pixels.
     * @param height The height of the picture in pixels.
     * @return The crop, null if the area is the whole picture or outside of it.
     */
    public static Crop of(Rectangle2D area, int width, int height) {
        Rectangle2D rest = area.createIntersection(new Rectangle(width, height));
        if (rest.isEmpty())
            return null;
        double right = Math.min(percent(width - rest.getMaxX(), width), 100 - MIN_REST);
        double bottom = Math.min(percent(height - rest.getMaxY(), height), 100 - MIN_REST);
        double left = Math.min(percent(rest.getX(), width), 100 - MIN_REST - right);
        double top = Math.min(percent(rest.getY(), height), 100 - MIN_REST - bottom);
        // Without the rounding error of the subtraction.
        Crop crop = new Crop(percent(left, 100), percent(top, 100), right, bottom);
        return crop.equals(new Crop(0, 0, 0, 0)) ? null : crop;
    }

    private static double percent(double part, double whole) {
        // Never -0.0, which is not equal to 0 in a record.
        return Math.max(0, Math.round(part * 10000 / whole)) / 100.0;
    }

    /**
     * The area that is left of a picture, in whole pixels and at least one.
     */
    public Rectangle area(int width, int height) {
        int x1 = Math.min((int) Math.round(width * left / 100), width - 1);
        int y1 = Math.min((int) Math.round(height * top / 100), height - 1);
        int x2 = Math.max((int) Math.round(width * (100 - right) / 100), x1 + 1);
        int y2 = Math.max((int) Math.round(height * (100 - bottom) / 100), y1 + 1);
        return new Rectangle(x1, y1, x2 - x1, y2 - y1);
    }
}
