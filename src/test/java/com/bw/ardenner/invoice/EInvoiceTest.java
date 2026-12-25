package com.bw.ardenner.invoice;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.PDResources;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mustangproject.ZUGFeRD.ZUGFeRDImporter;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

public class EInvoiceTest {

    public static byte[] sampleXml() throws IOException, NullPointerException {
        try (InputStream is = EInvoiceTest.class.getResourceAsStream("/factur-x-minimum.xml")) {
            return Objects.requireNonNull(is).readAllBytes();
        }
    }

    public static byte[] plainPdf(int pages) throws IOException {
        try (PDDocument doc = new PDDocument()) {
            // Pages without resources on purpose: Mustang needs a workaround for them, see EInvoice.addMissingResources.
            for (int i = 0; i < pages; ++i)
                doc.addPage(new PDPage());
            ByteArrayOutputStream os = new ByteArrayOutputStream();
            doc.save(os);
            return os.toByteArray();
        }
    }

    /**
     * A PDF with a not embedded font.
     */
    public static byte[] notEmbeddedFontPdf(Standard14Fonts.FontName font, String text) throws IOException {
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(new PDType1Font(font), 12);
                cs.newLineAtOffset(72, 700);
                cs.showText(text);
                cs.endText();
            }
            ByteArrayOutputStream os = new ByteArrayOutputStream();
            doc.save(os);
            return os.toByteArray();
        }
    }

    public static byte[] invoicePdf(int pages) throws IOException {
        return EInvoice.attachXml(plainPdf(pages), sampleXml());
    }

    @Test
    void test_attachAndExtract() throws Exception {
        try (PDDocument plain = Loader.loadPDF(plainPdf(1))) {
            Assertions.assertFalse(EInvoice.hasInvoice(plain));
            Assertions.assertTrue(EInvoice.extractXml(plain).isEmpty());
        }
        try (PDDocument doc = Loader.loadPDF(invoicePdf(1))) {
            Assertions.assertTrue(EInvoice.hasInvoice(doc));
            byte[] xml = EInvoice.extractXml(doc).orElseThrow();
            Assertions.assertTrue(new String(xml, StandardCharsets.UTF_8).contains("INV-2024-001"));
        }
    }

    @Test
    void test_randomEn16931Invoices()  {
        // Random but consistent invoices, the seed is part of the message to reproduce a failure.
        for (int i = 0; i < 5; ++i) {
            InvoiceXmlGenerator gen = new InvoiceXmlGenerator(System.nanoTime() + i);
            String xml = gen.create();
            try {
                byte[] pdf = EInvoice.attachXmlStrict(plainPdf(1), xml.getBytes(StandardCharsets.UTF_8));
                try (PDDocument doc = Loader.loadPDF(pdf)) {
                    Assertions.assertArrayEquals(xml.getBytes(StandardCharsets.UTF_8), EInvoice.extractXml(doc).orElseThrow());
                }
                // Mustang reads it too.
                ZUGFeRDImporter importer = new ZUGFeRDImporter();
                importer.setRawXML(xml.getBytes(StandardCharsets.UTF_8));
                Assertions.assertNotNull(importer.getInvoiceID());
            } catch (Exception | AssertionError e) {
                throw new AssertionError("Seed " + gen.seed() + ": " + e.getMessage() + "\n" + xml, e);
            }
        }
    }

    private static byte[] save(PDDocument doc) throws IOException {
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        doc.save(os);
        return os.toByteArray();
    }

    @Test
    void test_forbiddenFeatures_areRemoved() throws Exception {
        var N = (java.util.function.Function<String, org.apache.pdfbox.cos.COSName>) org.apache.pdfbox.cos.COSName::getPDFName;
        byte[] pdf;
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            var gs = new org.apache.pdfbox.cos.COSDictionary();
            gs.setItem(N.apply("TR"), N.apply("Identity"));
            gs.setItem(N.apply("TR2"), N.apply("Identity"));
            gs.setItem(N.apply("RI"), N.apply("Bogus"));
            var states = new org.apache.pdfbox.cos.COSDictionary();
            states.setItem(N.apply("GS0"), gs);
            var res = new PDResources();
            res.getCOSObject().setItem(N.apply("ExtGState"), states);
            page.setResources(res);
            var annot = new org.apache.pdfbox.cos.COSDictionary();
            annot.setItem(N.apply("Subtype"), N.apply("Link"));
            annot.setInt(N.apply("F"), 2);
            var annots = new org.apache.pdfbox.cos.COSArray();
            annots.add(annot);
            page.getCOSObject().setItem(N.apply("Annots"), annots);
            var launch = new org.apache.pdfbox.cos.COSDictionary();
            launch.setItem(N.apply("S"), N.apply("Launch"));
            doc.getDocumentCatalog().getCOSObject().setItem(N.apply("OpenAction"), launch);
            pdf = save(doc);
        }
        byte[] fixed = EInvoice.fixPdfaIssues(pdf);
        Assertions.assertNotSame(pdf, fixed);
        try (PDDocument doc = Loader.loadPDF(fixed)) {
            Assertions.assertFalse(doc.getDocumentCatalog().getCOSObject().containsKey(N.apply("OpenAction")));
            var state = doc.getPage(0).getResources().getCOSObject().getCOSDictionary(N.apply("ExtGState"))
                    .getCOSDictionary(N.apply("GS0"));
            Assertions.assertFalse(state.containsKey(N.apply("TR")));
            Assertions.assertFalse(state.containsKey(N.apply("TR2")));
            Assertions.assertEquals("RelativeColorimetric", state.getNameAsString(N.apply("RI")));
            var a = (org.apache.pdfbox.cos.COSDictionary) doc.getPage(0).getCOSObject()
                    .getCOSArray(N.apply("Annots")).getObject(0);
            Assertions.assertEquals(4, a.getInt(N.apply("F")));
        }
        Assertions.assertSame(fixed, EInvoice.fixPdfaIssues(fixed));
    }
}
