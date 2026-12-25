package com.bw.ardenner.template.model;

/**
 * A guide line of the layout editor, the regions snap to it. It is stored in the layout and never printed.
 *
 * @param next     False for the first page, true for the following pages.
 * @param vertical True for a vertical line, false for a horizontal one.
 * @param position The distance in mm from the left edge of the page (vertical) or from its upper edge (horizontal).
 */
public record Guide(boolean next, boolean vertical, double position) {
}
