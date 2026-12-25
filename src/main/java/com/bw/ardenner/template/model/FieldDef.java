package com.bw.ardenner.template.model;

/**
 * A field that a layout can place, as a kind of document defines it with {@link TemplateField} in its model, see
 * {@link FieldCatalog}. The engine knows
 * fields only by this description: what the value is, where it may be placed, and how it is laid out.
 */
public final class FieldDef {

    /**
     * How a value is printed.
     */
    public enum Kind {
        /**
         * One line that must fit the width of its region.
         */
        LINE,
        /**
         * Wraps with the font metrics and must fit the height.
         */
        BLOCK,
        /**
         * Drawn by a part of the content of its own, see {@code FlowBlock}, e.g. a table.
         */
        TABLE,
        /**
         * A square QR code of the value. It has no label.
         */
        CODE,
        /**
         * The page number and count, made by the engine.
         */
        PAGE,
        /**
         * A picture of the document, e.g. the logo of the sender: drawn like a picture of the layout, see
         * {@link Element.Type#IMAGE}. It has no label.
         */
        IMAGE
    }

    /**
     * Where a field may be placed.
     */
    public enum Placement {
        ANY,
        /**
         * Only with a rectangle on a page.
         */
        FIXED_ONLY,
        /**
         * Only in the body flow.
         */
        FLOWING_ONLY
    }

    /**
     * The formats a field may have in a text, see {@code TextTemplate}.
     */
    public enum Format {
        /**
         * None: the value as it is.
         */
        TEXT,
        /**
         * A date, e.g. <code>{issueDate:MM/yyyy}</code>.
         */
        DATE,
        /**
         * Two dates, the fields <code>&lt;id&gt;Start</code> and <code>&lt;id&gt;End</code>, in one format.
         */
        PERIOD,
        /**
         * An amount, e.g. <code>{due:#,##0.00}</code>.
         */
        AMOUNT,
        /**
         * One of three texts, for "female", "male" and any other value, e.g.
         * <code>{recipient.gender:Liebe|Lieber|Hallo}</code>. Only for texts, such a field can't be placed.
         */
        CHOICE,
        /**
         * The code of a country, printed as its name. No format in a text.
         */
        COUNTRY,
        /**
         * An IBAN, printed in blocks of four characters. No format in a text.
         */
        IBAN
    }

    /**
     * The editor shows the settings of a table with these fields.
     */
    public enum Style {
        NONE,
        /**
         * Lines, colors and columns of a table with rows.
         */
        TABLE,
        /**
         * The rule above the last row of a block of sums.
         */
        SUMS
    }

    public final String id;
    public final Kind kind;
    public final Placement placement;
    /**
     * True if the label is shown when the layout says nothing about it.
     */
    public final boolean labelByDefault;
    /**
     * True if the field can be used in the texts of a layout.
     */
    public final boolean inTexts;
    public final Format format;
    /**
     * In the body: the field stays on the page of the part before it. Null for no, "*" always, otherwise only if the
     * field with this id is in the body before it (e.g. the sums stay with the last row of the table).
     */
    public final String keepWithPrevious;
    /**
     * In the body: all parts after the field stay with it.
     */
    public final boolean keepFollowing;
    /**
     * True if the name of the field is not prefixed with the name of its group in the editor, e.g. the name of a
     * party.
     */
    public final boolean shortName;
    /**
     * True if the value has lines that can also be printed in one line, e.g. an address as return address.
     */
    public final boolean joinable;
    public final Style style;
    /**
     * The group of the field in the menus of the editor.
     */
    public final String group;

    public FieldDef(String id, Kind kind, Placement placement, boolean labelByDefault, boolean inTexts, Format format,
                    String keepWithPrevious, boolean keepFollowing, boolean shortName, boolean joinable, Style style,
                    String group) {
        this.id = id;
        this.kind = kind;
        this.placement = placement;
        this.labelByDefault = labelByDefault;
        this.inTexts = inTexts;
        this.format = format;
        this.keepWithPrevious = keepWithPrevious;
        this.keepFollowing = keepFollowing;
        this.shortName = shortName;
        this.joinable = joinable;
        this.style = style;
        this.group = group;
    }

    /**
     * True if the field stays on the page of the part before it.
     *
     * @param before The ids of the fields that are printed in the body before it.
     */
    public boolean keepsWith(java.util.Set<String> before) {
        if (keepWithPrevious == null)
            return false;
        return keepWithPrevious.equals("*") || before.contains(keepWithPrevious);
    }

    @Override
    public String toString() {
        return id;
    }
}
