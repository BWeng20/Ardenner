package com.bw.ardenner.template;

import com.bw.ardenner.I18n;
import com.bw.ardenner.Log;
import com.bw.ardenner.SafeFile;
import com.bw.ardenner.template.model.Layout;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentNameDictionary;
import org.apache.pdfbox.pdmodel.PDEmbeddedFilesNameTreeNode;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.PDNameTreeNode;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification;
import org.apache.pdfbox.pdmodel.common.filespecification.PDEmbeddedFile;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;
import org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState;
import org.apache.pdfbox.pdmodel.PDFormContentStream;
import org.apache.pdfbox.util.Matrix;

import java.awt.Color;
import java.awt.geom.AffineTransform;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Calendar;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * A template file: one PDF with the pages of the letterhead and the layout as embedded file ({@link #LAYOUT_FILE}).
 * Page 1 has a watermark annotation "Template", so a PDF viewer shows that it is only a template. The program removes
 * both before it uses the pages ({@link #strip}), they never get into a generated document.<br>
 * A template can be encrypted with a password (AES-256). That protects the layout too, with its pictures, e.g. a
 * signature. A document made from it is never encrypted.
 */
public final class TemplateFile {

    /**
     * The name of the embedded layout.
     */
    public static final String LAYOUT_FILE = "ardenner-layout.json";

    /**
     * The name ({@code NM}) of the watermark annotation.
     */
    private static final String WATERMARK = "ardenner-template";

    /**
     * Annotation flags of the watermark: print, read only, locked.
     */
    private static final int WATERMARK_FLAGS = 4 | 64 | 128;

    private TemplateFile() {
    }

    /**
     * An opened template.
     *
     * @param letterhead The pages of the letterhead: a PDF without the layout, the watermark and encryption.
     * @param layout     The layout.
     */
    public record Template(byte[] letterhead, Layout layout) {
    }

    /**
     * The PDF is no template: it has no layout.
     */
    public static final class NotATemplateException extends IOException {
        public NotATemplateException(Path file) {
            super(I18n.t("template.notTemplate", file == null ? "" : file.getFileName()));
        }
    }

    /**
     * Reads a template file.
     *
     * @param password Null or empty if it has none.
     * @throws org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException If it needs a(nother) password.
     * @throws NotATemplateException                                         If it is a PDF without layout.
     * @throws Layout.LayoutException                                        If the layout is not valid.
     */
    public static Template read(Path file, String password) throws IOException {
        if (!Files.exists(file))
            throw new IOException(I18n.t("load.notExist", file.getFileName()));
        try (PDDocument document = Loader.loadPDF(Files.readAllBytes(file), password == null ? "" : password)) {
            byte[] json = layoutData(document);
            if (json == null)
                throw new NotATemplateException(file);
            Layout layout = Layout.fromJson(json);
            return new Template(save(strip(document)), layout);
        }
    }

    /**
     * Checks if a file is a template without opening it: it may need a password. True if it can't be read without
     * one, false if it is a PDF without layout.
     *
     * @throws IOException If it can't be read: whether it is a template isn't known then.
     */
    public static boolean isTemplate(Path file) throws IOException {
        try {
            read(file, null);
            return true;
        } catch (org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException e) {
            return true;
        } catch (NotATemplateException e) {
            return false;
        }
    }

    /**
     * What a list of templates shows of one, see {@link #info}.
     *
     * @param document  The kind of document of the layout ({@link Layout#document}), null if the template is encrypted.
     * @param width     The width of the paper in mm: that of the layout, else that of page 1. 0 if it is encrypted.
     * @param height    The height in mm, as the width.
     * @param encrypted True if it has a password: then nothing else is known.
     */
    public record Info(String document, double width, double height, boolean encrypted) {
    }

    /**
     * Reads what a list of templates shows, without the pages of the letterhead.
     *
     * @return Null if the file is no template: a PDF without layout.
     * @throws IOException If it can't be read, also if its layout is not valid.
     */
    public static Info info(Path file) throws IOException {
        try (PDDocument document = Loader.loadPDF(file.toFile())) {
            byte[] json = layoutData(document);
            if (json == null)
                return null;
            Layout layout = Layout.fromJson(json);
            double width = 0, height = 0;
            if (layout.paper != null) {
                width = layout.paper.width();
                height = layout.paper.height();
            } else if (document.getNumberOfPages() > 0) {
                PDPage page = document.getPage(0);
                PDRectangle box = page.getMediaBox();
                boolean turned = page.getRotation() % 180 != 0;
                width = (turned ? box.getHeight() : box.getWidth()) * 25.4 / 72;
                height = (turned ? box.getWidth() : box.getHeight()) * 25.4 / 72;
            }
            return new Info(layout.document, width, height, false);
        } catch (org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException e) {
            return new Info(null, 0, 0, true);
        }
    }

    /**
     * If a file is offered as template for a kind of document: its layout is of that kind, or its kind can't be read, as
     * it has a password or is damaged. Whoever chooses one of these is told then.
     *
     * @param document The kind of document, e.g. "invoice".
     */
    public static boolean isFor(Path file, String document) {
        try {
            Info info = info(file);
            return info != null && (info.encrypted() || document.equals(info.document()));
        } catch (IOException e) {
            Log.debug("Template %s can't be read: %s", file, e.getMessage());
            return true;
        }
    }

    /**
     * The pages of a PDF as the letterhead of a new template: what a template adds and the encryption are removed.
     *
     * @param password Null or empty if it has none.
     * @throws IOException If it can't be read or has no pages.
     */
    public static byte[] letterhead(byte[] pdf, String password) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf, password == null ? "" : password)) {
            if (document.getNumberOfPages() == 0)
                throw new IOException(I18n.t("template.check.noPages"));
            return save(strip(document));
        }
    }

    /**
     * The first page of a PDF as a PDF of its own, for {@link Layout#continuationPdf}.
     *
     * @throws IOException If it can't be read without password or has no pages.
     */
    public static byte[] firstPage(byte[] pdf) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            if (document.getNumberOfPages() == 0)
                throw new IOException(I18n.t("template.check.noPages"));
            while (document.getNumberOfPages() > 1)
                document.removePage(document.getNumberOfPages() - 1);
            return save(strip(document));
        }
    }

    /**
     * Writes a template file.
     *
     * @param letterhead The pages, see {@link Template#letterhead()}.
     * @param password   Null or empty for none.
     * @return The content of the file.
     */
    public static byte[] write(Path file, byte[] letterhead, Layout layout, String password) throws IOException {
        byte[] data = toBytes(letterhead, layout, password);
        SafeFile.write(file, os -> os.write(data));
        return data;
    }

    /**
     * The content of a template file, see {@link #write}.
     */
    static byte[] toBytes(byte[] letterhead, Layout layout, String password) throws IOException {
        try (PDDocument document = Loader.loadPDF(letterhead)) {
            strip(document);
            Map<String, PDComplexFileSpecification> files = embeddedFiles(document);
            files.put(LAYOUT_FILE, layoutFile(document, layout.toJson()));
            setEmbeddedFiles(document, files);
            addWatermark(document, document.getPage(0));
            if (password != null && !password.isEmpty()) {
                StandardProtectionPolicy policy = new StandardProtectionPolicy(password, password,
                        new AccessPermission());
                policy.setEncryptionKeyLength(256);
                document.protect(policy);
            }
            return save(document);
        }
    }

    /**
     * Removes what a template adds to the pages of its letterhead: the layout, the watermark and the encryption. Other
     * embedded files and annotations stay.
     *
     * @return The document.
     */
    static PDDocument strip(PDDocument document) throws IOException {
        if (document.isEncrypted())
            document.setAllSecurityToBeRemoved(true);
        Map<String, PDComplexFileSpecification> files = embeddedFiles(document);
        if (files.remove(LAYOUT_FILE) != null)
            setEmbeddedFiles(document, files);
        for (PDPage page : document.getPages()) {
            COSArray annotations = page.getCOSObject().getCOSArray(COSName.ANNOTS);
            if (annotations == null)
                continue;
            for (int i = annotations.size() - 1; i >= 0; --i)
                if (annotations.getObject(i) instanceof COSDictionary a && WATERMARK.equals(a.getString(COSName.NM)))
                    annotations.remove(i);
        }
        return document;
    }

    private static byte[] layoutData(PDDocument document) throws IOException {
        PDComplexFileSpecification spec = embeddedFiles(document).get(LAYOUT_FILE);
        PDEmbeddedFile file = spec == null ? null : spec.getEmbeddedFile();
        return file == null ? null : file.toByteArray();
    }

    /**
     * All embedded files of the document, also those in the kids of the name tree.
     */
    private static Map<String, PDComplexFileSpecification> embeddedFiles(PDDocument document) throws IOException {
        Map<String, PDComplexFileSpecification> files = new TreeMap<>();
        PDDocumentNameDictionary names = document.getDocumentCatalog().getNames();
        if (names != null && names.getEmbeddedFiles() != null)
            collect(names.getEmbeddedFiles(), files);
        return files;
    }

    private static void collect(PDNameTreeNode<PDComplexFileSpecification> node,
                                Map<String, PDComplexFileSpecification> files) throws IOException {
        Map<String, PDComplexFileSpecification> names = node.getNames();
        if (names != null)
            files.putAll(names);
        List<PDNameTreeNode<PDComplexFileSpecification>> kids = node.getKids();
        if (kids != null)
            for (PDNameTreeNode<PDComplexFileSpecification> kid : kids)
                collect(kid, files);
    }

    /**
     * Sets the embedded files as one node, none if the map is empty.
     */
    private static void setEmbeddedFiles(PDDocument document, Map<String, PDComplexFileSpecification> files) {
        PDDocumentNameDictionary names = document.getDocumentCatalog().getNames();
        if (names == null) {
            if (files.isEmpty())
                return;
            names = new PDDocumentNameDictionary(document.getDocumentCatalog());
            document.getDocumentCatalog().setNames(names);
        }
        if (files.isEmpty()) {
            names.getCOSObject().removeItem(COSName.EMBEDDED_FILES);
            return;
        }
        PDEmbeddedFilesNameTreeNode tree = new PDEmbeddedFilesNameTreeNode();
        tree.setNames(files);
        names.setEmbeddedFiles(tree);
    }

    private static PDComplexFileSpecification layoutFile(PDDocument document, byte[] json) throws IOException {
        PDEmbeddedFile file = new PDEmbeddedFile(document, new ByteArrayInputStream(json), COSName.FLATE_DECODE);
        file.setSubtype("application/json");
        file.setSize(json.length);
        file.setModDate(Calendar.getInstance());
        PDComplexFileSpecification spec = new PDComplexFileSpecification();
        spec.setFile(LAYOUT_FILE);
        spec.setFileUnicode(LAYOUT_FILE);
        spec.setEmbeddedFile(file);
        spec.setEmbeddedFileUnicode(file);
        return spec;
    }

    /**
     * A big diagonal "Template" over the page, as a watermark annotation.
     */
    private static void addWatermark(PDDocument document, PDPage page) throws IOException {
        PDRectangle box = page.getCropBox();
        float width = box.getWidth(), height = box.getHeight();
        String text = I18n.t("template.watermark");
        PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
        // Along a diagonal, also on a rotated page.
        double angle = Math.atan2(height, width);
        float size = (float) (Math.hypot(width, height) * 0.6 / (font.getStringWidth(text) / 1000));
        size = Math.min(size, Math.min(width, height) * 0.4f);

        PDFormXObject appearance = new PDFormXObject(document);
        appearance.setBBox(new PDRectangle(box.getLowerLeftX(), box.getLowerLeftY(), width, height));
        appearance.setResources(new PDResources());
        try (PDFormContentStream cs = new PDFormContentStream(appearance)) {
            PDExtendedGraphicsState state = new PDExtendedGraphicsState();
            state.setNonStrokingAlphaConstant(0.2f);
            cs.setGraphicsStateParameters(state);
            cs.setNonStrokingColor(new Color(0xC0, 0x20, 0x20));
            cs.beginText();
            cs.setFont(font, size);
            AffineTransform at = AffineTransform.getTranslateInstance(box.getLowerLeftX() + width / 2,
                    box.getLowerLeftY() + height / 2);
            at.rotate(angle);
            at.translate(-font.getStringWidth(text) / 1000 * size / 2, -size * 0.35);
            cs.setTextMatrix(new Matrix(at));
            cs.showText(text);
            cs.endText();
        }
        COSDictionary normal = new COSDictionary();
        normal.setItem(COSName.N, appearance);
        COSDictionary annotation = new COSDictionary();
        annotation.setItem(COSName.TYPE, COSName.ANNOT);
        annotation.setItem(COSName.SUBTYPE, COSName.getPDFName("Watermark"));
        annotation.setItem(COSName.RECT, box.getCOSArray());
        annotation.setInt(COSName.F, WATERMARK_FLAGS);
        annotation.setString(COSName.NM, WATERMARK);
        annotation.setItem(COSName.AP, normal);
        annotation.setItem(COSName.P, page);
        COSArray annotations = page.getCOSObject().getCOSArray(COSName.ANNOTS);
        if (annotations == null) {
            annotations = new COSArray();
            page.getCOSObject().setItem(COSName.ANNOTS, annotations);
        }
        annotations.add(annotation);
    }

    private static byte[] save(PDDocument document) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        document.save(out);
        return out.toByteArray();
    }
}
