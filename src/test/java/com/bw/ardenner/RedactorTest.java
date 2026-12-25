package com.bw.ardenner;

import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.common.PDStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.awt.Shape;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.io.IOException;
import java.io.OutputStream;
import java.util.List;
import java.util.regex.Pattern;

class RedactorTest {

    private static PDDocument createDocument() throws IOException {
        PDDocument doc = new PDDocument();
        PDPage page = new PDPage();
        doc.addPage(page);
        try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
            cs.beginText();
            cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
            cs.newLineAtOffset(72, 700);
            cs.showText("Public text and secret code 4711 here");
            cs.endText();
        }
        return doc;
    }

    private static String text(PDDocument doc) throws IOException {
        return new PDFTextStripper().getText(doc);
    }

    @Test
    void test_redactText() throws IOException {
        try (PDDocument doc = createDocument()) {
            Assertions.assertTrue(text(doc).contains("4711"));

            Redactor.redact(doc, Redactor.findText(doc, Pattern.compile("secret code \\d+")), 72);

            Assertions.assertEquals(1, doc.getNumberOfPages());
            // The page is an image now: no text at all, not even the public one.
            Assertions.assertFalse(text(doc).contains("4711"));
            Assertions.assertFalse(text(doc).contains("Public"));
        }
    }

    @Test
    void test_rotatedAreaOnRotatedPage() {
        PDRectangle box = new PDRectangle(200, 300);
        for (int rotation : new int[]{0, 90, 180, 270}) {
            double angle = Math.toRadians(20);

            // The same area seen on the rotated page, with the same angle: its corners must be the corners
            // of the page area, turned like the page.
            Redactor.Region page = new Redactor.Region(1, new Rectangle2D.Double(10, 20, 60, 30), angle);
            Rectangle2D viewRect = Redactor.pageToView(page.area, box, rotation);
            Shape view = new Redactor.Region(1, viewRect, angle).getShape();

            List<Point2D> expected = new ArrayList<>();
            for (Point2D p : corners(page.getShape()))
                expected.add(pageToViewPoint(p, box, rotation));
            for (Point2D e : expected)
                Assertions.assertTrue(corners(view).stream().anyMatch(c -> c.distance(e) < 1e-9),
                        "rotation " + rotation + " corner " + e);
        }
    }

    /**
     * Adds an image XObject with the filter to the first page. The data is no real image, only the filter matters.
     */
    private static void addImage(PDDocument doc, COSName filter, String name) throws IOException {
        COSStream image = doc.getDocument().createCOSStream();
        image.setItem(COSName.TYPE, COSName.XOBJECT);
        image.setItem(COSName.SUBTYPE, COSName.IMAGE);
        image.setInt(COSName.WIDTH, 1);
        image.setInt(COSName.HEIGHT, 1);
        image.setItem(COSName.FILTER, filter);
        try (OutputStream out = image.createRawOutputStream()) {
            out.write(new byte[]{0});
        }
        doc.getPage(0).getResources().put(COSName.getPDFName(name), new PDImageXObject(new PDStream(image), null));
    }

    @Test
    void test_refusePageWithUndecodableImages() throws IOException {
        try (PDDocument doc = createDocument()) {
            // JBIG2 is decoded by the plugin jbig2-imageio.
            addImage(doc, COSName.JBIG2_DECODE, "Im1");
            Assertions.assertFalse(PdfRisk.hasUndecodableImages(doc.getPage(0)));

            addImage(doc, COSName.JPX_DECODE, "Im2");
            Assertions.assertTrue(PdfRisk.hasUndecodableImages(doc.getPage(0)));
            List<Redactor.Region> regions = Redactor.findText(doc, Pattern.compile("4711"));
            Assertions.assertThrows(IOException.class, () -> Redactor.redact(doc, regions, 72));
            // Nothing was changed.
            Assertions.assertTrue(text(doc).contains("4711"));
        }
    }

    private static List<Point2D> corners(Shape shape) {
        List<Point2D> result = new ArrayList<>();
        double[] c = new double[6];
        for (var it = shape.getPathIterator(null); !it.isDone(); it.next()) {
            if (it.currentSegment(c) != java.awt.geom.PathIterator.SEG_CLOSE)
                result.add(new Point2D.Double(c[0], c[1]));
        }
        // A closed rectangle path repeats its first corner.
        if (result.size() == 5)
            result.remove(4);
        return result;
    }

    /**
     * The turn of a point, like the page is turned clockwise for the display.
     */
    private static Point2D pageToViewPoint(Point2D p, PDRectangle box, int rotation) {
        return switch (rotation) {
            case 90 -> new Point2D.Double(box.getHeight() - p.getY(), p.getX());
            case 180 -> new Point2D.Double(box.getWidth() - p.getX(), box.getHeight() - p.getY());
            case 270 -> new Point2D.Double(p.getY(), box.getWidth() - p.getX());
            default -> p;
        };
    }
}
