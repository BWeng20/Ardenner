package com.bw.ardenner.template.model;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * An element of the layout: a field of the kind of document, or a free text or image (e.g. a signature).<br>
 * An element is either <b>fixed</b> (it has a {@link #rect} on the first or on the following pages) or <b>flowing</b>
 * (it is a part of the body and takes its place behind the part before it).
 */
public class Element {

    /**
     * The kind of element.
     */
    public enum Type {
        /**
         * A field of the document, see {@link FieldCatalog}.
         */
        FIELD,
        /**
         * A static text.
         */
        TEXT,
        /**
         * A picture of {@link Layout#images}.
         */
        IMAGE
    }

    /**
     * Horizontal alignment.
     */
    public enum Align {
        LEFT, CENTER, RIGHT
    }

    /**
     * The space above a flowing element without {@link #spaceBefore}, in mm; none between consecutive single-line
     * fields (e.g. the bank details).
     */
    public static final double DEFAULT_SPACE = 3;

    /**
     * The maximum of {@link #spaceBefore} in mm.
     */
    public static final double MAX_SPACE = 100;

    /**
     * The minimum of {@link #opacity}: less can't be seen.
     */
    public static final int MIN_OPACITY = 1;

    /**
     * The limits of {@link #dpi}.
     */
    public static final int MIN_DPI = 50, MAX_DPI = 1200;

    /**
     * The {@link #width} of a flowing QR code without one in mm, and its limits. The free space around the code is
     * part of it.
     */
    public static final double DEFAULT_CODE_WIDTH = 30, MIN_CODE_WIDTH = 15, MAX_CODE_WIDTH = 100;

    public Type type = Type.FIELD;

    /**
     * The id of a field ({@link FieldDef#id}, unknown ids are kept and reported by the check). Null for free
     * elements.
     */
    public String id;

    /**
     * False: on the first page. True: on every following page. Only for fixed elements.
     */
    public boolean next;

    /**
     * The region of a fixed element in mm, null for a flowing one.
     */
    public Rect rect;

    /**
     * Font size in points, null for the size of the layout font.
     */
    public Float size;

    /**
     * Null for the default (left).
     */
    public Align align;

    public boolean bold;

    /**
     * For the address blocks: everything on one line (return address).
     */
    public boolean singleLine;

    /**
     * For single-line fixed fields: if the field has no value, the fields below it in the same column move up to take
     * its place, and this field takes the place of a flagged field above it that has no value. Fields without the flag
     * stay where they are. Not for fields in a group.
     */
    public boolean closeGap;

    /**
     * For flowing free texts: the text may go on on the next page, between its lines, like the text field of a
     * document, e.g. the text of a form letter. Otherwise all lines stay together, e.g. a closing text.
     */
    public boolean split;

    /**
     * The label of a field, null for the defaults.
     */
    public Label label;

    /**
     * The text of a text element per printed language ("de", "en"); the key "" holds a text for every language.
     */
    public final Map<String, String> text = new LinkedHashMap<>();

    /**
     * True if the {@link #text} is a {@link com.bw.ardenner.template.TextTemplate}: its fields are filled in. False to
     * print it as it is.
     */
    public boolean template;

    /**
     * The name of the picture of an image element, see {@link Layout#images}.
     */
    public String image;

    /**
     * The width of a flowing image in mm (cropped, but before it is turned), the height follows from the aspect ratio.
     * Also the width and height of a flowing QR code, see {@link #DEFAULT_CODE_WIDTH}. A fixed image or QR code fits
     * into its rectangle.
     */
    public Double width;

    /**
     * What is cut off from an image, null for nothing. Of a PNG or JPEG it is not in the document; of a vector picture it
     * is only hidden.
     */
    public Crop crop;

    /**
     * How far an image is turned clockwise, in degrees from -180 to 180, see {@link #normalizedRotation}.
     */
    public double rotation;

    /**
     * The opacity of an image in percent, from {@link #MIN_OPACITY} to 100.
     */
    public int opacity = 100;

    /**
     * The highest resolution of an image in the document, in pixels per inch of its printed size. A picture with more
     * pixels is reduced, so the document gets smaller; the layout keeps the original. Null to never reduce it.
     */
    public Integer dpi;

    /**
     * The space above a flowing element in mm, null for the default, see {@link #DEFAULT_SPACE}. There is never space
     * at the top of a page.
     */
    public Double spaceBefore;

    /**
     * The group of a fixed element, null for none. The elements of a group (on the same pages) are moved together in
     * the layout editor, e.g. a field and the text in front of it. It doesn't change how they are printed.
     */
    public Integer group;

    public Element() {
    }

    /**
     * A field.
     */
    public static Element field(String id) {
        Element e = new Element();
        e.id = id;
        return e;
    }

    /**
     * A fixed field.
     */
    public static Element field(String id, boolean next, Rect rect) {
        Element e = field(id);
        e.next = next;
        e.rect = rect;
        return e;
    }

    /**
     * The same rotation between -180 and 180 degrees.
     */
    public static double normalizedRotation(double degrees) {
        return Math.IEEEremainder(degrees, 360);
    }

    public boolean isFixed() {
        return rect != null;
    }

    /**
     * The field, null for a free element or an id the document doesn't have.
     *
     * @param fields The fields of the document, see {@link Layout#fields()}.
     */
    public FieldDef field(FieldCatalog fields) {
        return type == Type.FIELD ? fields.field(id) : null;
    }

    /**
     * True for a field that is printed as a picture of the document, e.g. a logo.
     */
    public boolean isImageField(FieldCatalog fields) {
        FieldDef f = field(fields);
        return f != null && f.kind == FieldDef.Kind.IMAGE;
    }

    /**
     * True for an element that is drawn as a picture: a picture of the layout or a picture field.
     */
    public boolean isPicture(FieldCatalog fields) {
        return type == Type.IMAGE || isImageField(fields);
    }

    /**
     * The name a picture is embedded under: the name in {@link Layout#images}, for a field "field:" and its id. Null
     * for a text.
     */
    public String pictureName() {
        return switch (type) {
            case IMAGE -> image;
            case FIELD -> "field:" + id;
            case TEXT -> null;
        };
    }

    /**
     * True for a field that is printed as QR code.
     */
    public boolean isCode(FieldCatalog fields) {
        FieldDef f = field(fields);
        return f != null && f.kind == FieldDef.Kind.CODE;
    }

    /**
     * True if the label is printed: as the layout says, otherwise by the default of the field. Free elements and QR
     * codes have no label.
     */
    public boolean isLabelShown(FieldCatalog fields) {
        if (type != Type.FIELD || isCode(fields) || isImageField(fields))
            return false;
        if (label != null)
            return label.shown;
        FieldDef f = field(fields);
        return f == null || f.labelByDefault;
    }

    /**
     * The text of a text element in a language: the one of that language, else the one for every language, else the
     * first one.
     *
     * @return The text, empty if there is none.
     */
    public String text(String language) {
        String t = text.get(language);
        if (t == null)
            t = text.get("");
        if (t == null && !text.isEmpty())
            t = text.values().iterator().next();
        return t == null ? "" : t;
    }

    /**
     * A name for messages: the id of a field, otherwise the kind of the free element.
     */
    public String name() {
        return switch (type) {
            case FIELD -> String.valueOf(id);
            case TEXT -> "text";
            case IMAGE -> "image " + image;
        };
    }
}
