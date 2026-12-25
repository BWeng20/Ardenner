package com.bw.ardenner;

import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState;
import org.apache.pdfbox.pdmodel.documentinterchange.logicalstructure.PDStructureTreeRoot;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

class PdfRiskTest {

    private static PDDocument createDocument(String text) throws IOException {
        PDDocument doc = new PDDocument();
        PDPage page = new PDPage();
        doc.addPage(page);
        try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
            cs.beginText();
            cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
            cs.newLineAtOffset(72, 700);
            cs.showText(text);
            cs.endText();
        }
        return doc;
    }

    @Test
    void test_splitWarningMatchesResult() throws IOException {
        try (PDDocument doc = createDocument("Hello world")) {
            doc.addPage(new PDPage());
            doc.getDocumentCatalog().setStructureTreeRoot(new PDStructureTreeRoot());
            var parts = new org.apache.pdfbox.multipdf.Splitter().split(doc);
            // Whatever PDFBox does with the tags, the warning matches the result.
            Assertions.assertEquals(PdfRisk.isTagged(parts.get(0)),
                    PdfRisk.tagsLost(PdfRisk.isTagged(doc), parts.get(0)).isEmpty());
            parts.forEach(IOUtils::closeQuietly);
        }
    }

    @Test
    void test_renderingRisks() throws IOException {
        try (PDDocument doc = createDocument("Hello world")) {
            Assertions.assertTrue(PdfRisk.renderingRisks(doc, List.of(1)).isEmpty());

            // Overprint in a graphics state of the page.
            PDExtendedGraphicsState state = new PDExtendedGraphicsState();
            state.getCOSObject().setBoolean(COSName.OP, true);
            doc.getPage(0).getResources().put(COSName.getPDFName("GS1"), state);
            Assertions.assertTrue(PdfRisk.hasRenderingRisks(doc.getPage(0)));
            Assertions.assertEquals(1, PdfRisk.renderingRisks(doc, List.of(1, 1)).size());
        }
    }
}
