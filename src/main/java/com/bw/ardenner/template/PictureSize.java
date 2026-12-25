package com.bw.ardenner.template;

import com.bw.ardenner.template.model.Crop;
import com.bw.ardenner.template.model.Element;
import com.bw.ardenner.template.model.Layout;

/**
 * How much a picture of the layout takes in a generated document, see {@link Element#dpi}. A vector picture (an imported SVG) has
 * units instead of pixels, they only tell its aspect ratio; its bytes are those of its PDF in the layout.
 *
 * @param name           The name in {@link Layout#images}.
 * @param crop           What is cut off, null for nothing. The sizes are those of the rest.
 * @param width          The original width in pixels.
 * @param height         The original height in pixels.
 * @param bytes          What it takes in its original resolution.
 * @param embeddedWidth  The width in the document in pixels.
 * @param embeddedHeight The height in the document in pixels.
 * @param embeddedBytes  What it takes in the document.
 */
public record PictureSize(String name, Crop crop, int width, int height, long bytes, int embeddedWidth,
                          int embeddedHeight, long embeddedBytes) {
}
