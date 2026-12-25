package com.bw.ardenner;

import com.bw.ardenner.invoice.EInvoice;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentNameDictionary;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDNameTreeNode;
import org.apache.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification;
import org.apache.pdfbox.pdmodel.common.filespecification.PDEmbeddedFile;
import org.apache.pdfbox.pdmodel.common.filespecification.PDFileSpecification;
import org.apache.pdfbox.pdmodel.PDEmbeddedFilesNameTreeNode;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotation;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationFileAttachment;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * The files attached to a PDF, all of them: also the invoice data (see {@link EInvoice}) and the layout of a template.
 * Attachments of the document and those of file attachment annotations on the pages are listed.
 */
public final class Attachments {

    /**
     * File types a system program would run, not show: they are only saved, never opened from a PDF.
     */
    private static final Set<String> EXECUTABLE = Set.of("exe", "com", "bat", "cmd", "msi", "msp", "ps1", "psm1", "vbs",
            "vbe", "js", "jse", "wsf", "wsh", "scr", "pif", "lnk", "url", "hta", "jar", "cpl", "reg", "dll", "msc", "inf",
            "sh", "bash", "command", "app", "deb", "rpm", "appimage", "py", "pyw", "pl", "rb", "chm", "application",
            "appref-ms", "settingcontent-ms", "library-ms", "iso", "img", "vhd", "vhdx");

    /**
     * An attached file.
     *
     * @param name        Its file name.
     * @param description The description, null if it has none.
     * @param size        The size in bytes, -1 if unknown.
     * @param modified    When it was changed, null if unknown.
     * @param page        The page of its annotation, 0 for an attachment of the document.
     * @param type        The MIME type, null if unknown.
     * @param relationship How the file belongs to the document (one of {@link #RELATIONSHIPS}), null if not stated.
     * @param spec        Where the file is in the document.
     */
    public record Attachment(String name, String description, long size, Calendar modified, int page, String type,
                             String relationship, PDComplexFileSpecification spec) {

        /**
         * @return The content, null if the file isn't embedded.
         */
        public byte[] content() throws IOException {
            PDEmbeddedFile file = embedded(spec);
            return file == null ? null : file.toByteArray();
        }

        /**
         * @return True if a system program would run the file instead of showing it.
         */
        public boolean isExecutable() {
            int dot = name.lastIndexOf('.');
            return dot >= 0 && EXECUTABLE.contains(name.substring(dot + 1).toLowerCase(Locale.ROOT).trim());
        }

        /**
         * @return True if the file is the invoice data of the document, see {@link EInvoice}.
         */
        public boolean isInvoice() {
            return page == 0 && EInvoice.isInvoiceName(name);
        }
    }

    /**
     * The relationships of an associated file to the document (/AFRelationship), as PDF/A-3 knows them.
     */
    public static final List<String> RELATIONSHIPS = List.of("Unspecified", "Source", "Data", "Alternative", "Supplement");

    private Attachments() {
    }

    /**
     * Attaches a file to the document as an associated file, as PDF/A-3 demands: listed in /AF of the catalog, with
     * a relationship and its MIME type. A file of the same name gets another name. The caller holds the lock of the
     * document.
     *
     * @param description  Optional.
     * @param relationship One of {@link #RELATIONSHIPS}.
     * @param type         The MIME type, null for "application/octet-stream".
     * @return The name the file has in the document.
     */
    public static String add(PDDocument doc, String name, byte[] content, String type, String description,
                             String relationship) throws IOException {
        PDEmbeddedFile file = new PDEmbeddedFile(doc, new ByteArrayInputStream(content), COSName.FLATE_DECODE);
        file.setSubtype(type == null || type.isBlank() ? "application/octet-stream" : type);
        file.setSize(content.length);
        file.setModDate(Calendar.getInstance());

        PDDocumentNameDictionary names = doc.getDocumentCatalog().getNames();
        if (names == null) {
            names = new PDDocumentNameDictionary(doc.getDocumentCatalog());
            doc.getDocumentCatalog().setNames(names);
        }
        // A name tree is sorted by its keys.
        Map<String, PDComplexFileSpecification> files = new TreeMap<>();
        collectAll(names.getEmbeddedFiles(), files);
        String unique = name;
        String base = name;
        String ext = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            base = name.substring(0, dot);
            ext = name.substring(dot);
        }
        for (int i = 2; files.containsKey(unique); i++)
            unique = base + " (" + i + ")" + ext;

        PDComplexFileSpecification spec = new PDComplexFileSpecification();
        spec.setFile(unique);
        spec.setFileUnicode(unique);
        if (description != null && !description.isBlank())
            spec.setFileDescription(description.trim());
        spec.setEmbeddedFile(file);
        spec.setEmbeddedFileUnicode(file);
        spec.getCOSObject().setName("AFRelationship", relationship == null ? "Unspecified" : relationship);

        files.put(unique, spec);
        names.setEmbeddedFiles(tree(files));

        COSName af = COSName.getPDFName("AF");
        COSArray list = doc.getDocumentCatalog().getCOSObject().getCOSArray(af);
        if (list == null) {
            list = new COSArray();
            doc.getDocumentCatalog().getCOSObject().setItem(af, list);
        }
        list.add(spec);
        return unique;
    }

    /**
     * Removes an attachment from the document. Its data is not written when the document is saved. The caller holds
     * the lock of the document, and the attachment is one of the document, see {@link #list}.
     */
    public static void remove(PDDocument doc, Attachment attachment) throws IOException {
        COSBase target = attachment.spec().getCOSObject();
        if (attachment.page() > 0) {
            PDPage page = doc.getPage(attachment.page() - 1);
            List<PDAnnotation> annotations = new ArrayList<>(page.getAnnotations());
            for (int i = annotations.size() - 1; i >= 0; i--) {
                if (annotations.get(i) instanceof PDAnnotationFileAttachment fa && fa.getFile() != null
                        && fa.getFile().getCOSObject() == target)
                    annotations.remove(i);
            }
            page.setAnnotations(annotations);
            return;
        }
        PDDocumentNameDictionary names = doc.getDocumentCatalog().getNames();
        if (names != null && names.getEmbeddedFiles() != null) {
            Map<String, PDComplexFileSpecification> files = new TreeMap<>();
            collectAll(names.getEmbeddedFiles(), files);
            files.values().removeIf(spec -> spec.getCOSObject() == target);
            names.setEmbeddedFiles(files.isEmpty() ? null : tree(files));
        }
        COSArray af = doc.getDocumentCatalog().getCOSObject().getCOSArray(COSName.getPDFName("AF"));
        if (af != null) {
            for (int i = af.size() - 1; i >= 0; i--)
                if (af.getObject(i) == target)
                    af.remove(i);
        }
    }

    /**
     * Changes the description and the relationship of an attachment. The caller holds the lock of the document.
     *
     * @param description  Null or blank for none.
     * @param relationship One of {@link #RELATIONSHIPS}.
     */
    public static void setProperties(Attachment attachment, String description, String relationship) {
        PDComplexFileSpecification spec = attachment.spec();
        spec.setFileDescription(description == null || description.isBlank() ? null : description.trim());
        spec.getCOSObject().setName("AFRelationship", relationship == null ? "Unspecified" : relationship);
    }

    /**
     * Renames an attachment: its file name, and for an attachment of the document also its key in the list of the
     * embedded files. The caller holds the lock of the document, checks the name and that no other attachment of the
     * document has it.
     */
    public static void rename(PDDocument doc, Attachment attachment, String name) throws IOException {
        PDComplexFileSpecification spec = attachment.spec();
        spec.setFile(name);
        spec.setFileUnicode(name);
        if (attachment.page() > 0)
            return;
        PDDocumentNameDictionary names = doc.getDocumentCatalog().getNames();
        if (names == null || names.getEmbeddedFiles() == null)
            return;
        // A name tree is sorted by its keys.
        Map<String, PDComplexFileSpecification> files = new TreeMap<>();
        collectAll(names.getEmbeddedFiles(), files);
        files.values().removeIf(s -> s.getCOSObject() == spec.getCOSObject());
        files.put(name, spec);
        names.setEmbeddedFiles(tree(files));
    }

    private static PDEmbeddedFilesNameTreeNode tree(Map<String, PDComplexFileSpecification> files) {
        PDEmbeddedFilesNameTreeNode tree = new PDEmbeddedFilesNameTreeNode();
        tree.setNames(files);
        return tree;
    }

    private static void collectAll(PDNameTreeNode<PDComplexFileSpecification> node,
                                   Map<String, PDComplexFileSpecification> files) throws IOException {
        if (node == null)
            return;
        if (node.getNames() != null)
            files.putAll(node.getNames());
        if (node.getKids() != null)
            for (PDNameTreeNode<PDComplexFileSpecification> kid : node.getKids())
                collectAll(kid, files);
    }

    /**
     * @return All attachments of the document and of its pages, in document order.
     * The caller holds the lock of the document.
     */
    public static List<Attachment> list(PDDocument document) throws IOException {
        List<Attachment> result = new ArrayList<>();
        PDDocumentNameDictionary names = document.getDocumentCatalog().getNames();
        if (names != null)
            collect(names.getEmbeddedFiles(), result);
        int pageNb = 0;
        for (PDPage page : document.getPages()) {
            pageNb++;
            for (PDAnnotation annotation : page.getAnnotations()) {
                if (annotation instanceof PDAnnotationFileAttachment fa) {
                    PDFileSpecification file = fa.getFile();
                    if (file instanceof PDComplexFileSpecification spec && embedded(spec) != null)
                        add(spec, pageNb, result);
                }
            }
        }
        return result;
    }

    private static void collect(PDNameTreeNode<PDComplexFileSpecification> node, List<Attachment> result)
            throws IOException {
        if (node == null)
            return;
        Map<String, PDComplexFileSpecification> entries = node.getNames();
        if (entries != null) {
            for (PDComplexFileSpecification spec : entries.values())
                add(spec, 0, result);
        }
        List<PDNameTreeNode<PDComplexFileSpecification>> kids = node.getKids();
        if (kids != null) {
            for (PDNameTreeNode<PDComplexFileSpecification> kid : kids)
                collect(kid, result);
        }
    }

    private static void add(PDComplexFileSpecification spec, int page, List<Attachment> result) {
        if (spec == null)
            return;
        String name = spec.getFilename();
        if (name == null || name.isBlank())
            name = "attachment";
        PDEmbeddedFile file = embedded(spec);
        long size = -1;
        Calendar modified = null;
        String type = null;
        if (file != null) {
            type = file.getSubtype();
            size = file.getSize();
            if (size < 0)
                size = file.getCOSObject().getLength();
            try {
                modified = file.getModDate();
            } catch (IOException e) {
                // A broken date: shown as unknown.
            }
        }
        result.add(new Attachment(name, spec.getFileDescription(), size, modified, page, type,
                spec.getCOSObject().getNameAsString("AFRelationship"), spec));
    }

    private static PDEmbeddedFile embedded(PDComplexFileSpecification spec) {
        PDEmbeddedFile file = spec.getEmbeddedFileUnicode();
        if (file == null)
            file = spec.getEmbeddedFile();
        if (file == null)
            file = spec.getEmbeddedFileUnix();
        if (file == null)
            file = spec.getEmbeddedFileMac();
        if (file == null)
            file = spec.getEmbeddedFileDos();
        return file;
    }
}
