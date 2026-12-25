package com.bw.ardenner.inspector;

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

import java.util.HexFormat;

/**
 * How the PDF Inspector writes the objects of a PDF: their type and their value, in the notation of PDF (names with
 * a slash, references as "12 0 R").
 */
public final class CosFormat {

    /**
     * The most elements of an array that are written in its value.
     */
    private static final int INLINE_ELEMENTS = 8;

    private CosFormat() {
    }

    /**
     * @return "12 0 R".
     */
    public static String ref(COSObjectKey key) {
        return key.getNumber() + " " + key.getGeneration() + " R";
    }

    /**
     * @return The type of the object in the words of PDF, for a reference that of the object it refers to.
     */
    public static String type(COSBase base) {
        if (base instanceof COSObject o)
            return type(o.getObject());
        if (base instanceof COSStream)
            return "Stream";
        if (base instanceof COSDictionary)
            return "Dictionary";
        if (base instanceof COSArray)
            return "Array";
        if (base instanceof COSName)
            return "Name";
        if (base instanceof COSString)
            return "String";
        if (base instanceof COSInteger)
            return "Integer";
        if (base instanceof COSFloat)
            return "Real";
        if (base instanceof COSBoolean)
            return "Boolean";
        return "Null";
    }

    /**
     * @return The value of a simple object ("/Name", "(text)", 12, true, null), and a short description of a
     * dictionary, array or stream: its /Type and /Subtype and its size. A reference is written as "12 0 R" with what
     * it refers to.
     */
    public static String value(COSBase base) {
        if (base instanceof COSObject o) {
            String target = o.getObject() == null ? "null" : value(o.getObject());
            return o.getKey() == null ? target : ref(o.getKey()) + "  →  " + target;
        }
        if (base instanceof COSStream stream)
            return kind(stream) + "stream, " + stream.getLength() + " bytes";
        if (base instanceof COSDictionary dict)
            return kind(dict) + dict.size() + (dict.size() == 1 ? " entry" : " entries");
        if (base instanceof COSArray array)
            return array(array);
        if (base instanceof COSName name)
            return "/" + name.getName();
        if (base instanceof COSString string)
            return string(string);
        if (base instanceof COSInteger i)
            return String.valueOf(i.longValue());
        if (base instanceof COSFloat f)
            return String.valueOf(f.floatValue());
        if (base instanceof COSBoolean b)
            return String.valueOf(b.getValue());
        if (base == null || base instanceof COSNull)
            return "null";
        return base.toString();
    }

    /**
     * @return "/Type /Subtype " of a dictionary, empty without them.
     */
    public static String kind(COSDictionary dict) {
        StringBuilder sb = new StringBuilder();
        for (COSName key : new COSName[]{COSName.TYPE, COSName.SUBTYPE, COSName.S}) {
            if (dict.getDictionaryObject(key) instanceof COSName name)
                sb.append('/').append(name.getName()).append(' ');
            if (key == COSName.SUBTYPE && !sb.isEmpty())
                break;
        }
        return sb.toString();
    }

    private static String array(COSArray array) {
        StringBuilder sb = new StringBuilder("[");
        int n = Math.min(array.size(), INLINE_ELEMENTS);
        for (int i = 0; i < n; i++) {
            COSBase e = array.get(i);
            if (i > 0)
                sb.append(' ');
            if (e instanceof COSObject o && o.getKey() != null)
                sb.append(ref(o.getKey()));
            else if (e instanceof COSDictionary || e instanceof COSArray)
                sb.append(e instanceof COSArray ? "[…]" : "<<…>>");
            else
                sb.append(value(e));
        }
        if (array.size() > n)
            sb.append(" … ").append(array.size()).append(" elements");
        return sb.append(']').toString();
    }

    /**
     * @return The text of a string in parentheses if it is readable, otherwise its bytes as hex in angle brackets.
     */
    public static String string(COSString string) {
        String text = string.getString();
        boolean readable = true;
        for (int i = 0; i < text.length() && readable; i++) {
            char c = text.charAt(i);
            readable = !Character.isISOControl(c) || c == '\n' || c == '\r' || c == '\t';
        }
        if (readable)
            return "(" + text + ")";
        return "<" + HexFormat.of().withUpperCase().formatHex(string.getBytes()) + ">";
    }
}
