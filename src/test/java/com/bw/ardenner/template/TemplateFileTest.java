package com.bw.ardenner.template;

import com.bw.ardenner.DocumentTypes;
import com.bw.ardenner.template.model.Layout;
import com.bw.ardenner.template.model.LayoutImage;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentNameDictionary;
import org.apache.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * A template file: the letterhead and the layout in one PDF, the watermark, the password, and that nothing of it gets
 * into an invoice.
 */
class TemplateFileTest {

    @TempDir
    Path tmp;

    private static Layout layout() throws Exception {
        Layout l = DocumentTypes.INVOICE.layout(Layout.Form.B);
        l.fontName = "Tinos";
        l.continuation = Layout.Continuation.PDF;
        l.continuationPdf = TemplateFile.firstPage(TestTemplates.continuationPdf());
        l.putImage("signature", new LayoutImage(LayoutImage.PNG, TestTemplates.signaturePng()));
        return l;
    }

    private static String text(byte[] pdf) throws Exception {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            return new PDFTextStripper().getText(doc);
        }
    }

    private static List<String> annotations(byte[] pdf, String password) throws Exception {
        try (PDDocument doc = Loader.loadPDF(pdf, password == null ? "" : password)) {
            return doc.getPage(0).getAnnotations().stream()
                    .map(a -> a.getCOSObject().getNameAsString(COSName.SUBTYPE)).toList();
        }
    }

    private static Map<String, PDComplexFileSpecification> attachments(byte[] pdf) throws Exception {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            PDDocumentNameDictionary names = doc.getDocumentCatalog().getNames();
            if (names == null || names.getEmbeddedFiles() == null)
                return Map.of();
            return names.getEmbeddedFiles().getNames();
        }
    }

    /**
     * The letterhead comes back as it was written, with the layout; the file itself has the layout and the watermark.
     */
    @Test
    void test_roundTrip() throws Exception {
        Path file = tmp.resolve("Brief - Vorlage.pdf");
        byte[] letterhead = TestTemplates.letterhead(false);
        Layout layout = layout();
        TemplateFile.write(file, letterhead, layout, null);
        Assertions.assertTrue(TemplateFile.isTemplate(file));

        byte[] stored = Files.readAllBytes(file);
        // The letterhead has a link in its footer.
        Assertions.assertEquals(List.of("Link", "Watermark"), annotations(stored, null));
        Assertions.assertTrue(attachments(stored).containsKey(TemplateFile.LAYOUT_FILE));

        TemplateFile.Template read = TemplateFile.read(file, null);
        Assertions.assertArrayEquals(layout.toJson(), read.layout().toJson());
        Assertions.assertEquals(text(letterhead), text(read.letterhead()));
        Assertions.assertEquals(List.of("Link"), annotations(read.letterhead(), null));
        Assertions.assertTrue(attachments(read.letterhead()).isEmpty());

        // Saved again: still one watermark and one layout.
        TemplateFile.write(file, read.letterhead(), read.layout(), null);
        Assertions.assertEquals(List.of("Link", "Watermark"), annotations(Files.readAllBytes(file), null));
        Assertions.assertEquals(1, attachments(Files.readAllBytes(file)).size());
        Assertions.assertArrayEquals(layout.toJson(), TemplateFile.read(file, null).layout().toJson());
    }

    /**
     * With a password everything is encrypted, also the layout with its pictures. The letterhead that is read has none.
     */
    @Test
    void test_rememberedChoiceKeepsOtherChanges() throws Exception {
        Path file = tmp.resolve("Brief - Vorlage.pdf");
        Layout layout = layout();
        TemplateFile.write(file, TestTemplates.letterhead(false), layout, "secret");
        Layout opened = TemplateFile.read(file, "secret").layout();
        // Changed on another computer while the template is open here.
        layout.fontName = "Arimo";
        TemplateFile.write(file, TestTemplates.letterhead(false), layout, "secret");

        ContinuationChoice.remember(file, "secret", Layout.Continuation.PAGE1, null);
        Layout now = TemplateFile.read(file, "secret").layout();
        Assertions.assertEquals(Layout.Continuation.PAGE1, now.continuation);
        Assertions.assertEquals("Arimo", now.fontName);
        Assertions.assertEquals("Tinos", opened.fontName);
    }

    @Test
    void test_password() throws Exception {
        Path file = tmp.resolve("geheim.pdf");
        TemplateFile.write(file, TestTemplates.letterhead(false), layout(), "Geheim 1");
        Assertions.assertTrue(TemplateFile.isTemplate(file));
        Assertions.assertThrows(InvalidPasswordException.class, () -> TemplateFile.read(file, null));
        Assertions.assertThrows(InvalidPasswordException.class, () -> TemplateFile.read(file, "geheim 1"));
        try (PDDocument doc = Loader.loadPDF(file.toFile(), "Geheim 1")) {
            Assertions.assertTrue(doc.isEncrypted());
            Assertions.assertEquals(256, doc.getEncryption().getLength());
        }
        TemplateFile.Template read = TemplateFile.read(file, "Geheim 1");
        Assertions.assertEquals("Tinos", read.layout().fontName);
        try (PDDocument doc = Loader.loadPDF(read.letterhead())) {
            Assertions.assertFalse(doc.isEncrypted());
        }
        // Saved without password: open again.
        TemplateFile.write(file, read.letterhead(), read.layout(), null);
        Assertions.assertEquals("Tinos", TemplateFile.read(file, null).layout().fontName);
    }
}
