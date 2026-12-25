package com.bw.ardenner.template.model;

import java.util.Locale;

/**
 * The size of a page: a paper format and its orientation.
 *
 * @param landscape True for a page that is wider than high. It is not a rotated portrait page.
 */
public record PageSize(PageFormat format, boolean landscape) {

    /**
     * A4 in portrait orientation.
     */
    public static final PageSize A4 = new PageSize(PageFormat.A4, false);

    /**
     * The width in mm.
     */
    public double width() {
        return landscape ? format.height : format.width;
    }

    /**
     * The height in mm.
     */
    public double height() {
        return landscape ? format.width : format.height;
    }

    /**
     * A short name for the settings and the files, e.g. "a5-landscape".
     */
    public String key() {
        return format.name().toLowerCase(Locale.ROOT) + (landscape ? "-landscape" : "");
    }

    /**
     * The size of a {@link #key()}.
     *
     * @return Null if there is none.
     */
    public static PageSize ofKey(String key) {
        for (PageFormat format : PageFormat.values())
            for (boolean landscape : new boolean[]{false, true}) {
                PageSize size = new PageSize(format, landscape);
                if (size.key().equals(key))
                    return size;
            }
        return null;
    }
}
