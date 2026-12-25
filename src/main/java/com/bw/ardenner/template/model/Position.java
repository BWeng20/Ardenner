package com.bw.ardenner.template.model;

/**
 * Where the letterhead is placed on the paper, see {@link Layout#paperPosition}.
 *
 * @param x The distance of its left edge from the left edge of the paper in mm, as both are displayed. Negative if it
 *          begins outside of the paper.
 * @param y The distance of its upper edge from the upper edge of the paper in mm.
 */
public record Position(double x, double y) {

    /**
     * The biggest distance in both directions, in mm.
     */
    public static final double MAX = 500;
}
