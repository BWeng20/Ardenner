package com.bw.ardenner.template.model;

import com.fasterxml.jackson.annotation.JsonIgnore;

/**
 * A picture stored in the layout (e.g. a signature or a logo), used by image elements. A PNG or JPEG is read from a
 * file by {@link com.bw.ardenner.template.LayoutImages#of LayoutImages.of}. A vector picture is a PDF of one page with
 * paths, made by {@link com.bw.ardenner.template.SvgImport SvgImport}; the SVG it was made from is not stored.
 *
 * @param format "png", "jpeg" or "pdf".
 * @param data   The content of the file.
 */
public record LayoutImage(String format, byte[] data) {

    public static final String PNG = "png";
    public static final String JPEG = "jpeg";
    public static final String PDF = "pdf";

    /**
     * True for a vector picture: it has no resolution.
     */
    @JsonIgnore
    public boolean isVector() {
        return PDF.equals(format);
    }
}
