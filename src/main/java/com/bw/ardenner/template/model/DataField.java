package com.bw.ardenner.template.model;

import java.util.List;

/**
 * A field the layout defines itself, for a mail merge: its value comes from a column of a data file. Its id is
 * {@code data.<name>}, e.g. {@code {data.Kundennummer}} in a text. The name is usually the header of the column.
 *
 * @param name   The name, see {@link #name(String)}.
 * @param format What the value is: {@link FieldDef.Format#TEXT}, {@link FieldDef.Format#DATE} or
 *               {@link FieldDef.Format#AMOUNT}.
 */
public record DataField(String name, FieldDef.Format format) {

    /**
     * The formats a data field can have.
     */
    public static final List<FieldDef.Format> FORMATS = List.of(FieldDef.Format.TEXT, FieldDef.Format.DATE,
            FieldDef.Format.AMOUNT);

    /**
     * The id of the field.
     */
    public String id() {
        return FieldCatalog.DATA + "." + name;
    }

    /**
     * The name of a field for a text, e.g. the header of a column: without the characters that have a meaning in a
     * text template (<code>{}[]:</code>), without line breaks and spaces at the ends.
     *
     * @return The name, empty if nothing is left.
     */
    public static String name(String text) {
        if (text == null)
            return "";
        return text.replaceAll("[{}\\[\\]:]", "").replaceAll("\\s+", " ").strip();
    }
}
