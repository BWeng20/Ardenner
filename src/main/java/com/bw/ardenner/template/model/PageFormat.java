package com.bw.ardenner.template.model;

/**
 * A paper format.
 */
public enum PageFormat {
    A3("A3", 297, 420),
    A4("A4", 210, 297),
    A5("A5", 148, 210),
    LETTER("Letter", 215.9, 279.4),
    LEGAL("Legal", 215.9, 355.6);

    public final String title;
    /**
     * The size in portrait orientation in mm.
     */
    public final double width, height;

    PageFormat(String title, double width, double height) {
        this.title = title;
        this.width = width;
        this.height = height;
    }
}
