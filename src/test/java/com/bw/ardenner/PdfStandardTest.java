package com.bw.ardenner;

import com.bw.ardenner.invoice.EInvoiceTest;
import com.bw.ardenner.invoice.EInvoice;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class PdfStandardTest {

    @Test
    void test_fixPdfaIssues_declaresPdfa3bAndKeepsInformation() throws Exception {
        try (PDDocument doc = Loader.loadPDF(EInvoiceTest.plainPdf(1))) {
            var info = new org.apache.pdfbox.pdmodel.PDDocumentInformation();
            info.setProducer("My Producer");
            info.setCreator("My Creator");
            info.setTitle("My Title");
            doc.setDocumentInformation(info);
            // A page without resources must not break Mustang.
            doc.getPage(0).getCOSObject().removeItem(org.apache.pdfbox.cos.COSName.RESOURCES);

            Assertions.assertTrue(PdfStandard.fixPdfaIssues(doc).containsKey("Declared PDF/A-3b"));
            Assertions.assertEquals("PDF/A-3b", PdfStandard.describe(doc).replaceAll("^.*(PDF/A-3b).*$", "$1"));
            Assertions.assertEquals("My Producer", doc.getDocumentInformation().getProducer());
            Assertions.assertEquals("My Creator", doc.getDocumentInformation().getCreator());
            Assertions.assertEquals("My Title", doc.getDocumentInformation().getTitle());
            Assertions.assertTrue(PdfStandard.fixPdfaIssues(doc).isEmpty(), "nothing left to fix");
        }
    }

    @Test
    void test_addSrgbOutputIntent_staysValidInvoice() throws Exception {
        byte[] pdf;
        try (PDDocument doc = Loader.loadPDF(EInvoiceTest.invoicePdf(1))) {
            doc.getDocumentCatalog().setOutputIntents(new java.util.ArrayList<>());
            Assertions.assertTrue(PdfStandard.addSrgbOutputIntent(doc));
            java.io.ByteArrayOutputStream os = new java.io.ByteArrayOutputStream();
            doc.save(os);
            pdf = os.toByteArray();
        }
        EInvoice.Validation v = EInvoice.validate(pdf, "srgb");
        Assertions.assertTrue(v.valid(), String.join(System.lineSeparator(), v.messages()));
    }
}
