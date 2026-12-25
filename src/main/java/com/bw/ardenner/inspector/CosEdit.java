package com.bw.ardenner.inspector;

import com.bw.ardenner.I18n;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSBoolean;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSFloat;
import org.apache.pdfbox.cos.COSInteger;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSNull;
import org.apache.pdfbox.cos.COSObject;
import org.apache.pdfbox.cos.COSObjectKey;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.cos.COSString;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The changes the PDF Inspector makes to the objects of a document: each one can be undone and done again. A change
 * is made and undone under the lock of the document.
 */
public final class CosEdit {

    private CosEdit() {
    }

    /**
     * The types a value can be given in the inspector, in the words of PDF.
     */
    public enum Type {
        NAME, STRING, INTEGER, REAL, BOOLEAN, NULL, REFERENCE, DICTIONARY, ARRAY;

        public String label() {
            return I18n.t("inspector.type." + name().toLowerCase(Locale.ROOT));
        }

        /**
         * @return The type of an object, for a reference {@link #REFERENCE}.
         */
        public static Type of(COSBase raw) {
            if (raw instanceof COSObject)
                return REFERENCE;
            if (raw instanceof COSDictionary)
                return DICTIONARY;
            if (raw instanceof COSArray)
                return ARRAY;
            if (raw instanceof COSName)
                return NAME;
            if (raw instanceof COSString)
                return STRING;
            if (raw instanceof COSInteger)
                return INTEGER;
            if (raw instanceof COSFloat)
                return REAL;
            if (raw instanceof COSBoolean)
                return BOOLEAN;
            return NULL;
        }
    }

    /**
     * One step of a change, and back.
     */
    public sealed interface Op permits Put, SetElement, Insert, Remove, Data {
        void apply();

        void revert();
    }

    /**
     * Sets, adds or removes an entry of a dictionary. Undone, the entries are in their old order again.
     *
     * @param value The new value, null to remove the entry.
     */
    public record Put(COSDictionary dict, COSName key, COSBase value, COSBase old, List<COSName> order) implements Op {

        public Put(COSDictionary dict, COSName key, COSBase value) {
            this(dict, key, value, dict.getItem(key), new ArrayList<>(dict.keySet()));
        }

        @Override
        public void apply() {
            if (value == null)
                dict.removeItem(key);
            else
                dict.setItem(key, value);
        }

        @Override
        public void revert() {
            if (old == null)
                dict.removeItem(key);
            else
                dict.setItem(key, old);
            // A removed entry comes back at its old place.
            List<Map.Entry<COSName, COSBase>> entries = new ArrayList<>(dict.entrySet());
            dict.clear();
            for (COSName k : order)
                for (Map.Entry<COSName, COSBase> e : entries)
                    if (e.getKey().equals(k))
                        dict.setItem(k, e.getValue());
            for (Map.Entry<COSName, COSBase> e : entries)
                if (!order.contains(e.getKey()))
                    dict.setItem(e.getKey(), e.getValue());
        }
    }

    /**
     * Replaces an element of an array.
     */
    public record SetElement(COSArray array, int index, COSBase value, COSBase old) implements Op {

        public SetElement(COSArray array, int index, COSBase value) {
            this(array, index, value, array.get(index));
        }

        @Override
        public void apply() {
            array.set(index, value);
        }

        @Override
        public void revert() {
            array.set(index, old);
        }
    }

    /**
     * Inserts an element into an array.
     */
    public record Insert(COSArray array, int index, COSBase value) implements Op {
        @Override
        public void apply() {
            array.add(index, value);
        }

        @Override
        public void revert() {
            array.remove(index);
        }
    }

    /**
     * Removes an element of an array.
     */
    public record Remove(COSArray array, int index, COSBase old) implements Op {

        public Remove(COSArray array, int index) {
            this(array, index, array.get(index));
        }

        @Override
        public void apply() {
            array.remove(index);
        }

        @Override
        public void revert() {
            array.add(index, old);
        }
    }

    /**
     * Replaces the stored (encoded) data of a stream. The entries of the stream, e.g. /Filter, are changed by
     * {@link Put}s of the same change.
     */
    public record Data(COSStream stream, byte[] raw, byte[] old) implements Op {

        @Override
        public void apply() {
            write(raw);
        }

        @Override
        public void revert() {
            write(old);
        }

        private void write(byte[] data) {
            try (OutputStream out = stream.createRawOutputStream()) {
                out.write(data);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    /**
     * New data for a stream: stored compressed (/FlateDecode), the old /DecodeParms are removed, they belong to the
     * old way of storing. Data of a JPEG or JPEG 2000 image are stored as they are, with the filter of the image:
     * {@code asImage}.
     *
     * @param data    The data, e.g. a text in UTF-8, or the bytes of a file.
     * @param asImage True to keep the last filter (/DCTDecode, /JPXDecode) and store the data as they are.
     */
    public static Change setData(COSStream stream, byte[] data, boolean asImage, String name) throws IOException {
        List<Op> ops = new ArrayList<>();
        byte[] raw;
        if (asImage) {
            COSName filter = lastFilter(stream);
            ops.add(new Put(stream, COSName.FILTER, filter));
            raw = data;
        } else {
            ops.add(new Put(stream, COSName.FILTER, COSName.FLATE_DECODE));
            COSStream encoder = new COSStream();
            try (OutputStream out = encoder.createOutputStream(COSName.FLATE_DECODE)) {
                out.write(data);
            }
            try (InputStream in = encoder.createRawInputStream()) {
                raw = in.readAllBytes();
            }
        }
        if (stream.containsKey(COSName.DECODE_PARMS))
            ops.add(new Put(stream, COSName.DECODE_PARMS, null));
        byte[] old;
        try (InputStream in = stream.createRawInputStream()) {
            old = in.readAllBytes();
        }
        ops.add(new Data(stream, raw, old));
        return new Change(name, ops);
    }

    /**
     * @return The last filter of a stream (the one that gives the data), null without filter.
     */
    public static COSName lastFilter(COSStream stream) {
        COSBase filter = stream.getFilters();
        if (filter instanceof COSName n)
            return n;
        if (filter instanceof COSArray a && a.size() > 0 && a.getObject(a.size() - 1) instanceof COSName n)
            return n;
        return null;
    }

    /**
     * A change as the user sees it, e.g. "Delete /Annots" or "Delete object 12 0 R" with all references to it.
     *
     * @param name What was changed, for Undo and Redo.
     */
    public record Change(String name, List<Op> ops) {

        public void apply() {
            for (Op op : ops)
                op.apply();
        }

        public void revert() {
            for (int i = ops.size() - 1; i >= 0; i--)
                ops.get(i).revert();
        }
    }

    /**
     * Moves an element of an array by one place.
     *
     * @param down True to move it to the next index.
     * @return The change, null if the element is at the end already.
     */
    public static Change move(COSArray array, int index, boolean down, String name) {
        int to = down ? index + 1 : index - 1;
        if (to < 0 || to >= array.size())
            return null;
        COSBase value = array.get(index);
        return new Change(name, List.of(new Remove(array, index, value), new Insert(array, to, value)));
    }

    /**
     * Removes all references to a numbered object: an entry of a dictionary that refers to it is removed, an element
     * of an array too. When the document is written, the object is left out: nothing refers to it any more.
     */
    public static Change deleteObject(PdfIndex index, COSObjectKey key, String name) {
        List<Op> ops = new ArrayList<>();
        Set<COSBase> containers = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (PdfIndex.Use use : index.usedBy(key)) {
            COSBase from = use.from() == null ? index.trailer() : index.object(use.from()).getObject();
            if (containers.add(from))
                collect(from, key, ops);
        }
        return new Change(name, ops);
    }

    /**
     * Collects the removal of each reference to the object in an object and the dictionaries and arrays directly in
     * it. Elements of an array are removed from the end, so the indexes of the others stay valid.
     */
    private static void collect(COSBase base, COSObjectKey key, List<Op> ops) {
        if (base instanceof COSDictionary dict) {
            for (Map.Entry<COSName, COSBase> e : dict.entrySet()) {
                if (e.getValue() instanceof COSObject o && key.equals(o.getKey()))
                    ops.add(new Put(dict, e.getKey(), null));
                else if (!(e.getValue() instanceof COSObject))
                    collect(e.getValue(), key, ops);
            }
        } else if (base instanceof COSArray array) {
            for (int i = array.size() - 1; i >= 0; i--) {
                COSBase e = array.get(i);
                if (e instanceof COSObject o && key.equals(o.getKey()))
                    ops.add(new Remove(array, i));
                else if (!(e instanceof COSObject))
                    collect(e, key, ops);
            }
        }
    }

    /**
     * @return The value as it is typed in, for editing: a name without slash, a string as text or as hex in angle
     * brackets, a reference as "12 0 R".
     */
    public static String text(COSBase raw) {
        if (raw instanceof COSObject o)
            return o.getKey() == null ? "" : CosFormat.ref(o.getKey());
        if (raw instanceof COSName n)
            return n.getName();
        if (raw instanceof COSString s) {
            String shown = CosFormat.string(s);
            return shown.startsWith("(") ? s.getString() : shown;
        }
        if (raw instanceof COSDictionary || raw instanceof COSArray || raw == null || raw instanceof COSNull)
            return "";
        return CosFormat.value(raw);
    }

    /**
     * Reads a value as it was typed in.
     *
     * @param index The objects of the document, for a reference.
     * @throws IllegalArgumentException If the text is no value of this type, with the reason for the user.
     */
    public static COSBase parse(Type type, String text, PdfIndex index) {
        String t = text.strip();
        switch (type) {
            case NAME -> {
                // An empty name is allowed in PDF: "/".
                return COSName.getPDFName(t.startsWith("/") ? t.substring(1) : t);
            }
            case STRING -> {
                // <48656C6C6F> are the bytes in hex, everything else is the text.
                if (t.length() >= 2 && t.startsWith("<") && t.endsWith(">")) {
                    String hex = t.substring(1, t.length() - 1).replaceAll("\\s", "");
                    if (hex.matches("[0-9a-fA-F]*")) {
                        if (hex.length() % 2 == 1)
                            hex += "0";
                        return new COSString(HexFormat.of().parseHex(hex));
                    }
                }
                return new COSString(text);
            }
            case INTEGER -> {
                try {
                    return COSInteger.get(Long.parseLong(t));
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException(I18n.t("inspector.parse.integer", t));
                }
            }
            case REAL -> {
                try {
                    float f = Float.parseFloat(t.replace(',', '.'));
                    if (Float.isNaN(f) || Float.isInfinite(f))
                        throw new NumberFormatException();
                    return new COSFloat(f);
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException(I18n.t("inspector.parse.real", t));
                }
            }
            case BOOLEAN -> {
                if (t.equalsIgnoreCase("true"))
                    return COSBoolean.TRUE;
                if (t.equalsIgnoreCase("false"))
                    return COSBoolean.FALSE;
                throw new IllegalArgumentException(I18n.t("inspector.parse.boolean", t));
            }
            case NULL -> {
                return COSNull.NULL;
            }
            case REFERENCE -> {
                String[] parts = t.replaceAll("(?i)\\s*R$", "").trim().split("\\s+");
                try {
                    long number = Long.parseLong(parts[0]);
                    int generation = parts.length > 1 ? Integer.parseInt(parts[1]) : 0;
                    COSObject o = index.object(new COSObjectKey(number, generation));
                    if (o == null)
                        throw new IllegalArgumentException(I18n.t("inspector.parse.noObject", t));
                    return o;
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException(I18n.t("inspector.parse.reference", t));
                }
            }
            case DICTIONARY -> {
                return new COSDictionary();
            }
            default -> {
                return new COSArray();
            }
        }
    }
}
