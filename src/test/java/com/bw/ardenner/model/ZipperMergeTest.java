package com.bw.ardenner.model;

import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Checks the page order of zipper merges. Each page carries a label like "A1" (original) or "B1" (new).
 */
class ZipperMergeTest {

    private static final COSName LABEL = COSName.getPDFName("TestLabel");

    private static PDDocument document(String prefix, int pageCount) {
        PDDocument d = new PDDocument();
        for (int i = 1; i <= pageCount; ++i) {
            PDPage p = new PDPage();
            p.getCOSObject().setString(LABEL, prefix + i);
            d.addPage(p);
        }
        return d;
    }

    private static String merge(int oldPages, int newPages, int start, int segment, int gap) {
        DocumentProxy proxy = new DocumentProxy(new RenderQueue());
        try {
            proxy.loaderFinished(document("A", oldPages), new MergeOptions());
            MergeOptions mo = new MergeOptions();
            mo.startPageNb = start;
            mo.segmentLength = segment;
            mo.gapLength = gap;
            proxy.loaderFinished(document("B", newPages), mo);
            assertNull(proxy.error);

            List<String> labels = new ArrayList<>();
            for (PDPage p : proxy.getDocument().getPages())
                labels.add(p.getCOSObject().getString(LABEL));
            assertEquals(oldPages + newPages, proxy.getPageCount());
            return String.join(" ", labels);
        } finally {
            proxy.close();
        }
    }

    @Test
    void segmentsOfTwo_gapOfOne() {
        assertEquals("A1 B1 B2 A2 B3 B4 A3 B5 B6 A4 A5 A6", merge(6, 6, 2, 2, 1));
    }
}
