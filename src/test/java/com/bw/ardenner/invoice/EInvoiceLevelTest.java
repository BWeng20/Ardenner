package com.bw.ardenner.invoice;

import com.bw.ardenner.PdfStandard;
import com.bw.ardenner.PdfStandardProfile;
import com.bw.ardenner.PdfTagger;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdfwriter.compress.CompressParameters;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Attaching an invoice keeps the conformance letter of the document (a, b, u); generated invoices use the level they
 * are given.
 */
class EInvoiceLevelTest {

    private static byte[] save(PDDocument doc) throws Exception {
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        // PDF/A-1 forbids xref streams.
        doc.save(os, CompressParameters.NO_COMPRESSION);
        return os.toByteArray();
    }

    /**
     * A page with text, declared as the given standard (null: none).
     */
    static byte[] declared(PdfStandardProfile profile) throws Exception {
        byte[] text = EInvoiceTest.notEmbeddedFontPdf(Standard14Fonts.FontName.HELVETICA, "Hello");
        if (profile == null)
            return text;
        try (PDDocument doc = Loader.loadPDF(text)) {
            PdfStandard.convertTo(doc, profile);
            return save(doc);
        }
    }

    private static PdfStandardProfile profile(byte[] pdf) throws Exception {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            return PdfStandard.profile(doc);
        }
    }

    /**
     * The declared level and the level after attaching.
     */
    private static Map<PdfStandardProfile, PdfStandardProfile> expected() {
        Map<PdfStandardProfile, PdfStandardProfile> m = new LinkedHashMap<>();
        m.put(PdfStandardProfile.PDFA_1A, PdfStandardProfile.PDFA_3A);
        m.put(PdfStandardProfile.PDFA_1B, PdfStandardProfile.PDFA_3B);
        m.put(PdfStandardProfile.PDFA_2A, PdfStandardProfile.PDFA_3A);
        m.put(PdfStandardProfile.PDFA_2B, PdfStandardProfile.PDFA_3B);
        m.put(PdfStandardProfile.PDFA_2U, PdfStandardProfile.PDFA_3U);
        m.put(PdfStandardProfile.PDFA_3A, PdfStandardProfile.PDFA_3A);
        m.put(PdfStandardProfile.PDFA_3B, PdfStandardProfile.PDFA_3B);
        m.put(PdfStandardProfile.PDFA_3U, PdfStandardProfile.PDFA_3U);
        m.put(null, PdfStandardProfile.PDFA_3B);
        return m;
    }

    /**
     * attachXml and attachXmlStrict without a level: the letter of the document is kept, the result is valid.
     */
    @Test
    void test_attachKeepsTheLetter() throws Exception {
        for (var e : expected().entrySet()) {
            String what = String.valueOf(e.getKey());
            byte[] result = EInvoice.attachXmlStrict(declared(e.getKey()), EInvoiceTest.sampleXml());
            Assertions.assertEquals(e.getValue(), profile(result), what);
            try (PDDocument doc = Loader.loadPDF(result)) {
                Assertions.assertEquals(e.getValue() == PdfStandardProfile.PDFA_3A, PdfTagger.isTagged(doc), what);
            }
        }
    }
}
