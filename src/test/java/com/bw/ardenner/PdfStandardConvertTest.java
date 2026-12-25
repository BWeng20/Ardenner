package com.bw.ardenner;

import com.bw.ardenner.invoice.EInvoiceTest;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdfwriter.compress.CompressParameters;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.PDMetadata;
import org.apache.pdfbox.pdmodel.graphics.color.PDOutputIntent;
import org.apache.xmpbox.XMPMetadata;
import org.apache.xmpbox.schema.PDFAIdentificationSchema;
import org.apache.xmpbox.xml.XmpSerializer;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.awt.color.ColorSpace;
import java.awt.color.ICC_Profile;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;

/**
 * Converting documents between the PDF/A levels, checked with veraPDF.
 */
class PdfStandardConvertTest {

    private static byte[] save(PDDocument doc) throws Exception {
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        // PDF/A-1 forbids xref streams.
        doc.save(os, CompressParameters.NO_COMPRESSION);
        return os.toByteArray();
    }

    private static byte[] convert(byte[] pdf, PdfStandardProfile target) throws Exception {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            PdfStandard.convertTo(doc, target);
            return save(doc);
        }
    }

    private static PdfStandardProfile profile(byte[] pdf) throws Exception {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            return PdfStandard.profile(doc);
        }
    }

    /**
     * The levels a document without tags can reach and veraPDF accepts.
     */
    private static final List<PdfStandardProfile> REACHABLE = List.of(PdfStandardProfile.PDFA_1B,
            PdfStandardProfile.PDFA_2B, PdfStandardProfile.PDFA_2U, PdfStandardProfile.PDFA_3B,
            PdfStandardProfile.PDFA_3U, PdfStandardProfile.PDFA_4);

    @Test
    void test_everyLevelToEveryLevel() throws Exception {
        for (int from = 1; from <= 3; ++from)
            for (PdfStandardProfile target : REACHABLE) {
                byte[] result = convert(pdfa(from), target);
                Assertions.assertEquals(target, profile(result), from + " to " + target);
                ValidationResult verification = PdfaValidator.validate(result);
                Assertions.assertTrue(verification.isConform(), from + " to " + target + ": " + verification);
            }
    }

    @Test
    void test_invoiceIsKeptForPdfa3AndPdfa4Impact() throws Exception {
        try (PDDocument doc = Loader.loadPDF(EInvoiceTest.invoicePdf(1))) {
            Assertions.assertTrue(PdfStandard.impact(doc, PdfStandardProfile.PDFA_3B).lost().isEmpty());
            Assertions.assertTrue(PdfStandard.impact(doc, PdfStandardProfile.PDFA_4F).lost().isEmpty());
            Assertions.assertFalse(PdfStandard.impact(doc, PdfStandardProfile.PDFA_4).lost().isEmpty());
        }
    }

    /**
     * Creates a minimal PDF/A document of the given part, without text (no fonts needed).
     */
    private static byte[] pdfa(int part) throws Exception {
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage();
            page.setResources(new PDResources());
            doc.addPage(page);

            XMPMetadata xmp = XMPMetadata.createXMPMetadata();
            PDFAIdentificationSchema id = xmp.createAndAddPDFAIdentificationSchema();
            id.setPart(part);
            id.setConformance("B");
            ByteArrayOutputStream xmpBytes = new ByteArrayOutputStream();
            new XmpSerializer().serialize(xmp, xmpBytes, true);
            PDMetadata metadata = new PDMetadata(doc);
            metadata.importXMPMetadata(xmpBytes.toByteArray());
            doc.getDocumentCatalog().setMetadata(metadata);

            ICC_Profile srgb = ICC_Profile.getInstance(ColorSpace.CS_sRGB);
            PDOutputIntent intent = new PDOutputIntent(doc, new ByteArrayInputStream(srgb.getData()));
            intent.setInfo("sRGB IEC61966-2.1");
            intent.setOutputCondition("sRGB IEC61966-2.1");
            intent.setOutputConditionIdentifier("sRGB IEC61966-2.1");
            intent.setRegistryName("http://www.color.org");
            doc.getDocumentCatalog().addOutputIntent(intent);

            ByteArrayOutputStream os = new ByteArrayOutputStream();
            // PDF/A-1 forbids xref streams
            doc.save(os, CompressParameters.NO_COMPRESSION);
            return os.toByteArray();
        }
    }
}
