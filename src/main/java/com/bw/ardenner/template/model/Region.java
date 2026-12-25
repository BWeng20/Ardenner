package com.bw.ardenner.template.model;

/**
 * A body region: where the engine lays out the flowing parts of the document.
 *
 * @param next False for the first page, true for every following page.
 * @param rect The region in mm.
 */
public record Region(boolean next, Rect rect) {
}
