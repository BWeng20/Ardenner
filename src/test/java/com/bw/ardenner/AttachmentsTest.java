package com.bw.ardenner;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

class AttachmentsTest {

    private static byte[] save(PDDocument doc) throws IOException {
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        doc.save(os);
        return os.toByteArray();
    }

    /**
     * Add, change, rename and remove, each time saved and loaded again: what the program writes is what a reader finds.
     */
    @Test
    void addChangeRenameRemove_surviveSaveAndLoad() throws IOException {
        byte[] pdf;
        try (PDDocument doc = new PDDocument()) {
            doc.addPage(new PDPage());
            Attachments.add(doc, "notes.txt", "hello".getBytes(StandardCharsets.UTF_8), "text/plain", "My notes", "Supplement");
            // The same name: the second file gets another name.
            String second = Attachments.add(doc, "notes.txt", "again".getBytes(StandardCharsets.UTF_8), "text/plain", null, null);
            Assertions.assertEquals("notes (2).txt", second);
            pdf = save(doc);
        }
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            List<Attachments.Attachment> list = Attachments.list(doc);
            Assertions.assertEquals(2, list.size());
            Attachments.Attachment notes = list.get(0);
            Assertions.assertEquals("notes (2).txt", notes.name());
            Attachments.Attachment first = list.get(1);
            Assertions.assertEquals("notes.txt", first.name());
            Assertions.assertEquals("My notes", first.description());
            Assertions.assertEquals("Supplement", first.relationship());
            Assertions.assertEquals("text/plain", first.type());
            Assertions.assertEquals("hello", new String(first.content(), StandardCharsets.UTF_8));
            Assertions.assertEquals("Unspecified", notes.relationship());

            Attachments.setProperties(first, "Changed", "Source");
            Attachments.rename(doc, first, "renamed.txt");
            Attachments.remove(doc, notes);
            pdf = save(doc);
        }
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            List<Attachments.Attachment> list = Attachments.list(doc);
            Assertions.assertEquals(1, list.size());
            Assertions.assertEquals("renamed.txt", list.get(0).name());
            // The key in the name tree is what readers like the template look up.
            Assertions.assertEquals(java.util.Set.of("renamed.txt"),
                    doc.getDocumentCatalog().getNames().getEmbeddedFiles().getNames().keySet());
            Assertions.assertEquals("hello", new String(list.get(0).content(), StandardCharsets.UTF_8));
            Assertions.assertEquals("Changed", list.get(0).description());
            Assertions.assertEquals("Source", list.get(0).relationship());
            // Listed as associated file of the document, as PDF/A-3 demands.
            Assertions.assertEquals(1, doc.getDocumentCatalog().getCOSObject()
                    .getCOSArray(org.apache.pdfbox.cos.COSName.getPDFName("AF")).size());
            Attachments.remove(doc, list.get(0));
            pdf = save(doc);
        }
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            Assertions.assertTrue(Attachments.list(doc).isEmpty());
        }
    }
}
