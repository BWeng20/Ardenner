package com.bw.ardenner.inspector;

import com.bw.ardenner.I18n;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSObject;
import org.apache.pdfbox.cos.COSObjectKey;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationText;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.List;

class PdfIndexTest {

    /**
     * An annotation on the second page: its way from the trailer names the page, the object that refers to it is
     * known, it is found by its subtype, the page has its number.
     */
    @Test
    void annotationHasPathUseAndIsFound() throws Exception {
        byte[] pdf;
        try (PDDocument doc = new PDDocument()) {
            doc.addPage(new PDPage());
            PDPage second = new PDPage();
            PDAnnotationText note = new PDAnnotationText();
            note.setAnnotationName("inspector-test-note");
            second.getAnnotations().add(note);
            doc.addPage(second);
            ByteArrayOutputStream os = new ByteArrayOutputStream();
            doc.save(os);
            pdf = os.toByteArray();
        }
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            PdfIndex index = PdfIndex.of(doc);
            PDPage second = doc.getPage(1);
            Assertions.assertEquals(2, index.pageNumber(second.getCOSObject()));

            COSBase annots = second.getCOSObject().getItem(COSName.ANNOTS);
            COSArray array = (COSArray) (annots instanceof COSObject o ? o.getObject() : annots);
            COSObjectKey key = ((COSObject) array.get(0)).getKey();

            Assertions.assertEquals("Root › Pages › " + I18n.t("inspector.page", 2) + " › Annots[0]", index.pathText(key));
            List<PdfIndex.Use> uses = index.usedBy(key);
            Assertions.assertEquals(1, uses.size(), uses.toString());
            Assertions.assertTrue(uses.get(0).where().endsWith("[0]"), uses.toString());
            Assertions.assertTrue(index.matches(key, "inspector-test-note"));
            Assertions.assertTrue(index.matches(key, key.getNumber() + " 0 r"));
            Assertions.assertFalse(index.matches(key, "no such text"));
        }
    }
}
