package com.bw.ardenner;

import com.bw.ardenner.invoice.EInvoiceTest;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdfwriter.compress.CompressParameters;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;

/**
 * The metadata fixer of veraPDF, run on request.
 */
class VeraPdfFixerTest {

    /**
     * A PDF/A-1b document whose document information differs from the metadata.
     */
    private static byte[] mismatchingPdfa1() throws Exception {
        try (PDDocument doc = Loader.loadPDF(EInvoiceTest.plainPdf(1))) {
            PdfStandard.convertTo(doc, PdfStandardProfile.PDFA_1B);
            doc.getDocumentInformation().setTitle("Title only in the info dictionary");
            ByteArrayOutputStream os = new ByteArrayOutputStream();
            doc.save(os, CompressParameters.NO_COMPRESSION);
            return os.toByteArray();
        }
    }

    @Test
    void test_fixerRepairsMetadataMismatch() throws Exception {
        byte[] pdf = mismatchingPdfa1();
        Assertions.assertFalse(PdfaValidator.validate(pdf).isConform(), "the document is broken");
        PdfaValidator.MetadataFix fix = PdfaValidator.fixMetadata(pdf);
        System.out.println("veraPDF metadata fixer: " + fix.status() + " " + fix.fixes());
        Assertions.assertNotNull(fix.pdf(), fix.status());
        Assertions.assertFalse(fix.fixes().isEmpty());
        Assertions.assertTrue(PdfaValidator.validate(fix.pdf()).isConform(), PdfaValidator.validate(fix.pdf()).toString());
    }
}
