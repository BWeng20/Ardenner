package com.bw.ardenner;

import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSObject;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.interactive.form.PDAcroForm;

import javax.imageio.ImageIO;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds features of a loaded document, which PDFBox (or this tool) doesn't support or which get lost by editing.
 * The result is a list of short warnings for the user.
 */
public final class PdfRisk {

    private PdfRisk() {
    }

    /**
     * Inspects a document. Call it right after loading, before the security is removed.
     *
     * @param document The document.
     * @param data     The bytes of the file, null to skip the check of the file structure.
     * @return The warnings, never null.
     */
    public static List<String> inspect(PDDocument document, byte[] data) {
        List<String> result = new ArrayList<>();

        if (data != null && hasBrokenXref(data))
            result.add(I18n.t("risk.damaged"));

        if (document.isEncrypted()) {
            AccessPermission ap = document.getCurrentAccessPermission();
            StringBuilder s = new StringBuilder(I18n.t("risk.encrypted"));
            if (ap != null && !ap.isOwnerPermission()) {
                List<String> denied = new ArrayList<>();
                if (!ap.canPrint())
                    denied.add(I18n.t("risk.denied.print"));
                if (!ap.canModify())
                    denied.add(I18n.t("risk.denied.modify"));
                if (!ap.canExtractContent())
                    denied.add(I18n.t("risk.denied.copy"));
                if (!denied.isEmpty())
                    s.append(" (").append(I18n.t("risk.denied", String.join(", ", denied))).append(")");
            }
            result.add(s.append(".").toString());
        }

        try {
            if (!document.getSignatureDictionaries().isEmpty())
                result.add(I18n.t("risk.signed"));
        } catch (RuntimeException e) {
            Log.debug("Signature check failed: %s", e.getMessage());
        }

        try {
            PDAcroForm form = document.getDocumentCatalog().getAcroForm();
            if (form != null && form.hasXFA())
                result.add(I18n.t("risk.xfa"));
        } catch (RuntimeException e) {
            Log.debug("Form check failed: %s", e.getMessage());
        }

        try {
            if (hasUndecodableImages(document))
                result.add(I18n.t("risk.images"));
        } catch (RuntimeException e) {
            Log.debug("Image check failed: %s", e.getMessage());
        }
        return result;
    }

    /**
     * The warning for operations which remove the tags of a tagged PDF.
     */
    public static String tagsLostWarning() {
        return I18n.t("risk.tagsLost");
    }

    /**
     * Checks if the document has a structure tree (is a tagged PDF).
     */
    public static boolean isTagged(PDDocument document) {
        try {
            return document != null && document.getDocumentCatalog().getStructureTreeRoot() != null;
        } catch (RuntimeException e) {
            Log.debug("Structure check failed: %s", e.getMessage());
            return false;
        }
    }

    /**
     * Gets the warning if an operation removed the tags.
     *
     * @param tagged True if a document, which went into the operation, was tagged.
     * @param result The result of the operation, null if it has no tags (e.g. redacted pages).
     * @return A list with {@link #tagsLostWarning()} if the input was tagged and the result is not, otherwise an empty list.
     */
    public static List<String> tagsLost(boolean tagged, PDDocument result) {
        return tagged && !isTagged(result) ? List.of(tagsLostWarning()) : List.of();
    }

    /**
     * Checks if some page uses images which PDFBox can't decode, see {@link #hasUndecodableImages(PDPage)}.
     */
    static boolean hasUndecodableImages(PDDocument document) {
        for (PDPage page : document.getPages()) {
            if (hasUndecodableImages(page))
                return true;
        }
        return false;
    }

    /**
     * Checks if a page uses images which PDFBox can't decode: JPEG 2000 and JBIG2 need an ImageIO plugin. PDFBox
     * renders such images blank, so a page that is turned into an image (e.g. by redaction) loses them.<br>
     * Images in form XObjects and the soft masks of images are checked too, those in patterns and annotations not.
     */
    public static boolean hasUndecodableImages(PDPage page) {
        return hasUndecodableImages(page.getResources(), Collections.newSetFromMap(new IdentityHashMap<>()));
    }

    private static boolean hasUndecodableImages(PDResources resources, Set<COSDictionary> visited) {
        if (resources == null)
            return false;
        COSDictionary xobjects = resources.getCOSObject().getCOSDictionary(COSName.XOBJECT);
        if (xobjects == null || !visited.add(xobjects))
            return false;
        for (COSName name : xobjects.keySet()) {
            if (!(xobjects.getDictionaryObject(name) instanceof COSDictionary xo))
                continue;
            COSName subtype = xo.getCOSName(COSName.SUBTYPE);
            if (COSName.IMAGE.equals(subtype)) {
                if (isUndecodable(xo.getDictionaryObject(COSName.FILTER)))
                    return true;
                COSDictionary smask = xo.getCOSDictionary(COSName.SMASK);
                if (smask != null && isUndecodable(smask.getDictionaryObject(COSName.FILTER)))
                    return true;
            } else if (COSName.FORM.equals(subtype) && visited.add(xo)) {
                COSDictionary res = xo.getCOSDictionary(COSName.RESOURCES);
                if (res != null && hasUndecodableImages(new PDResources(res), visited))
                    return true;
            }
        }
        return false;
    }

    /**
     * Checks if a filter (a name or an array of names) needs an ImageIO reader that isn't installed. PDFBox decodes
     * JBIG2 and JPEG 2000 only through ImageIO readers with these format names.
     */
    private static boolean isUndecodable(COSBase filter) {
        if (filter instanceof COSName n) {
            if (COSName.JBIG2_DECODE.equals(n))
                return !ImageIO.getImageReadersByFormatName("JBIG2").hasNext();
            if (COSName.JPX_DECODE.equals(n))
                return !ImageIO.getImageReadersByFormatName("JPEG2000").hasNext();
            return false;
        }
        if (filter instanceof COSArray a) {
            for (COSBase b : a) {
                if (isUndecodable(b instanceof COSObject o ? o.getObject() : b))
                    return true;
            }
        }
        return false;
    }

    /**
     * Gets the warning for pages, which use effects that PDFBox may render differently from other viewers, see
     * {@link #hasRenderingRisks(PDPage)}. Call it before the pages are replaced by their images.
     *
     * @param document The document.
     * @param pageNbs  The 1-based numbers of the pages that are turned into images.
     * @return A list with the warning, or an empty list.
     */
    public static List<String> renderingRisks(PDDocument document, Collection<Integer> pageNbs) {
        List<String> risky = new ArrayList<>();
        for (int pageNb : new TreeSet<>(pageNbs)) {
            try {
                if (hasRenderingRisks(document.getPage(pageNb - 1)))
                    risky.add(String.valueOf(pageNb));
            } catch (RuntimeException e) {
                Log.debug("Rendering check failed: %s", e.getMessage());
            }
        }
        return risky.isEmpty() ? List.of() : List.of(I18n.t("risk.rendering", String.join(", ", risky)));
    }

    /**
     * Checks if a page uses effects, which PDFBox may render differently from other viewers: overprint, knockout
     * groups and blend modes. Such a page may look different after it was turned into an image (e.g. by redaction).
     * <br>Graphics states and transparency groups of the page and of its form XObjects are checked, those of
     * patterns and annotations not.
     */
    public static boolean hasRenderingRisks(PDPage page) {
        return isKnockout(page.getCOSObject().getCOSDictionary(COSName.GROUP))
                || hasRenderingRisks(page.getResources(), Collections.newSetFromMap(new IdentityHashMap<>()));
    }

    private static boolean hasRenderingRisks(PDResources resources, Set<COSDictionary> visited) {
        if (resources == null || !visited.add(resources.getCOSObject()))
            return false;
        COSDictionary states = resources.getCOSObject().getCOSDictionary(COSName.EXT_G_STATE);
        if (states != null) {
            for (COSName name : states.keySet()) {
                if (states.getDictionaryObject(name) instanceof COSDictionary state && isRiskyState(state))
                    return true;
            }
        }
        COSDictionary xobjects = resources.getCOSObject().getCOSDictionary(COSName.XOBJECT);
        if (xobjects == null)
            return false;
        for (COSName name : xobjects.keySet()) {
            if (xobjects.getDictionaryObject(name) instanceof COSDictionary xo
                    && COSName.FORM.equals(xo.getCOSName(COSName.SUBTYPE))) {
                if (isKnockout(xo.getCOSDictionary(COSName.GROUP)))
                    return true;
                COSDictionary res = xo.getCOSDictionary(COSName.RESOURCES);
                if (res != null && hasRenderingRisks(new PDResources(res), visited))
                    return true;
            }
        }
        return false;
    }

    private static boolean isKnockout(COSDictionary group) {
        return group != null && group.getBoolean(COSName.K, false);
    }

    /**
     * Checks a graphics state for overprint and blend modes other than Normal. The blend mode may be an array, its
     * first entry is checked then.
     */
    private static boolean isRiskyState(COSDictionary state) {
        if (state.getBoolean(COSName.OP, false) || state.getBoolean(COSName.OP_NS, false))
            return true;
        COSBase mode = state.getDictionaryObject(COSName.BM);
        if (mode instanceof COSArray a && a.size() > 0)
            mode = a.getObject(0);
        return mode instanceof COSName n && !"Normal".equals(n.getName()) && !"Compatible".equals(n.getName());
    }

    // ---- Damaged files --------------------------------------------------------------------------------------

    private static final Pattern STARTXREF = Pattern.compile("startxref\\s*(\\d+)");
    private static final Pattern XREF_STREAM = Pattern.compile("^\\d+\\s+\\d+\\s+obj");

    /**
     * Checks if the last "startxref" points to a cross reference table or stream. If not, PDFBox has to rebuild
     * the table by scanning the whole file (and silently does so).
     */
    static boolean hasBrokenXref(byte[] data) {
        final String tail = new String(data, Math.max(0, data.length - 2048), Math.min(data.length, 2048),
                StandardCharsets.ISO_8859_1);
        int k = tail.lastIndexOf("startxref");
        if (k < 0)
            return true;
        Matcher m = STARTXREF.matcher(tail.substring(k));
        if (!m.lookingAt())
            return true;
        long offset;
        try {
            offset = Long.parseLong(m.group(1));
        } catch (NumberFormatException e) {
            return true;
        }
        // Garbage before the header shifts all offsets, PDFBox accepts that.
        final String head = new String(data, 0, Math.min(data.length, 1024), StandardCharsets.ISO_8859_1);
        int shift = Math.max(0, head.indexOf("%PDF-"));
        long pos = offset + shift;
        if (pos < 0 || pos >= data.length)
            return true;
        final String at = new String(data, (int) pos, (int) Math.min(64, data.length - pos), StandardCharsets.ISO_8859_1);
        return !(at.startsWith("xref") || XREF_STREAM.matcher(at).find());
    }
}
