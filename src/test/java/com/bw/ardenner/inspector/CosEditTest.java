package com.bw.ardenner.inspector;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSObject;
import org.apache.pdfbox.cos.COSObjectKey;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationText;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

class CosEditTest {

    /**
     * Deleting an annotation removes it from Annots and the document no longer has it when written; Undo brings
     * back the element at its place. Deleting an entry and undoing it keeps the order of the keys. New data of a
     * stream are compressed and undone.
     */
    @Test
    void changesAreUndone() throws Exception {
        byte[] pdf;
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage();
            for (String name : new String[]{"first", "second"}) {
                PDAnnotationText note = new PDAnnotationText();
                note.setAnnotationName(name);
                page.getAnnotations().add(note);
            }
            doc.addPage(page);
            ByteArrayOutputStream os = new ByteArrayOutputStream();
            doc.save(os);
            pdf = os.toByteArray();
        }
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            COSDictionary page = doc.getPage(0).getCOSObject();
            COSArray annots = (COSArray) page.getDictionaryObject(COSName.ANNOTS);
            COSObjectKey first = ((COSObject) annots.get(0)).getKey();

            CosEdit.Change delete = CosEdit.deleteObject(PdfIndex.of(doc), first, "delete");
            delete.apply();
            Assertions.assertEquals(1, annots.size());
            Assertions.assertEquals(1, reloaded(doc).getPage(0).getAnnotations().size());
            delete.revert();
            Assertions.assertEquals(2, annots.size());
            Assertions.assertEquals(first, ((COSObject) annots.get(0)).getKey());

            List<COSName> keys = new ArrayList<>(page.keySet());
            CosEdit.Change remove = new CosEdit.Change("remove",
                    List.of(new CosEdit.Put(page, COSName.MEDIA_BOX, null)));
            remove.apply();
            Assertions.assertFalse(page.containsKey(COSName.MEDIA_BOX));
            remove.revert();
            Assertions.assertEquals(keys, new ArrayList<>(page.keySet()));

            Assertions.assertThrows(IllegalArgumentException.class,
                    () -> CosEdit.parse(CosEdit.Type.INTEGER, "twelve", null));

            // New data of a stream are stored compressed; Undo brings back the old bytes.
            COSStream stream = new COSStream();
            try (OutputStream out = stream.createOutputStream()) {
                out.write("old".getBytes(StandardCharsets.US_ASCII));
            }
            CosEdit.Change data = CosEdit.setData(stream, "new text".getBytes(StandardCharsets.UTF_8), false, "data");
            data.apply();
            Assertions.assertEquals(COSName.FLATE_DECODE, stream.getFilters());
            try (InputStream in = stream.createInputStream()) {
                Assertions.assertEquals("new text", new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
            data.revert();
            Assertions.assertNull(stream.getFilters());
            try (InputStream in = stream.createInputStream()) {
                Assertions.assertEquals("old", new String(in.readAllBytes(), StandardCharsets.US_ASCII));
            }
        }
    }

    private static PDDocument reloaded(PDDocument doc) throws Exception {
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        doc.save(os);
        return Loader.loadPDF(os.toByteArray());
    }
}
