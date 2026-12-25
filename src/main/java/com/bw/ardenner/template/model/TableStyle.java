package com.bw.ardenner.template.model;

import java.awt.Color;

/**
 * The lines and backgrounds of the table of items and of the totals. The widths of the lines are in points, 0 for no
 * line.
 */
public class TableStyle {

    /**
     * The maximum width of a line in points: a wider one would touch the text.
     */
    public static final double MAX_LINE = 4;

    /**
     * The maximum of {@link #overhang} in mm.
     */
    public static final double MAX_OVERHANG = 20;

    /**
     * The colour of a background that was just switched on.
     */
    public static final Color DEFAULT_BACKGROUND = new Color(0xf5f5f5);

    /**
     * The limits of {@link #columnScale}: with less the numbers don't fit, also with a small font.
     */
    public static final double MIN_COLUMN_SCALE = 0.5, MAX_COLUMN_SCALE = 2;

    /**
     * The width of the columns compared to the normal one, for a page with a smaller or bigger font. The description
     * always takes the rest.
     */
    public double columnScale = 1;

    /**
     * The line below the header row.
     */
    public float headerLine = 0.6f;

    /**
     * The grey line below each item.
     */
    public float rowLine = 0.3f;

    /**
     * The line below the last item, 0 for the same line as below the others.
     */
    public float endLine = 0;

    /**
     * The line above the final amount of the totals.
     */
    public float totalsLine = 0.6f;

    /**
     * The background of the header row, null for none.
     */
    public Color headerBackground;

    /**
     * The background of the items, null for none.
     */
    public Color rowBackground;

    /**
     * True if only every second item (the second, the fourth, ...) has the background.
     */
    public boolean alternate;

    /**
     * How far the backgrounds and the lines of the table go beyond the body region on both sides, in mm. The texts
     * stay inside.
     */
    public double overhang;
}
