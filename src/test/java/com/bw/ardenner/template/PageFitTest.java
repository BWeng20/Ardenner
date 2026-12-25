package com.bw.ardenner.template;

import com.bw.ardenner.DocumentTypes;
import com.bw.ardenner.invoice.SampleInvoice;
import com.bw.ardenner.invoice.InvoiceRendererTest;
import com.bw.ardenner.invoice.InvoiceRenderer;
import com.bw.ardenner.PdfStandardProfile;
import com.bw.ardenner.invoice.InvoiceData;
import com.bw.ardenner.template.model.Element;
import com.bw.ardenner.template.model.Layout;
import com.bw.ardenner.template.model.PageFormat;
import com.bw.ardenner.template.model.PageSize;
import com.bw.ardenner.template.model.Position;
import com.bw.ardenner.template.model.Rect;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Letterheads on paper of another size, and their layouts.
 */
class PageFitTest {

    private static final Locale DE = Locale.GERMAN;

    private static List<PageSize> allSizes() {
        List<PageSize> sizes = new ArrayList<>();
        for (PageFormat format : PageFormat.values())
            for (boolean landscape : new boolean[]{false, true})
                sizes.add(new PageSize(format, landscape));
        return sizes;
    }

    private static byte[] apply(byte[] pdf, PageSize paper, Position position) throws Exception {
        Layout l = new Layout();
        l.paper = paper;
        l.paperPosition = position;
        l.nextPaper = paper;
        l.nextPaperPosition = position;
        return PageFit.apply(pdf, l, false);
    }

    private static BufferedImage image(byte[] pdf, int page, double dpi) throws Exception {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            return new PDFRenderer(doc).renderImageWithDPI(page, (float) dpi);
        }
    }

    /**
     * The page on the paper looks like the original one, scaled and centered, or in its original size at a position.
     * Around it the paper is white, and what is beyond the paper is cut off.
     */
    private static void assertLooks(byte[] original, byte[] fitted, int page, PageSize paper, Position position,
                                    String what) throws Exception {
        double[] size;
        try (PDDocument doc = Loader.loadPDF(original)) {
            size = TemplateCheck.sizeMm(doc.getPage(page));
        }
        try (PDDocument doc = Loader.loadPDF(fitted)) {
            double[] now = TemplateCheck.sizeMm(doc.getPage(page));
            Assertions.assertEquals(paper.width(), now[0], 0.01, what);
            Assertions.assertEquals(paper.height(), now[1], 0.01, what);
            Assertions.assertEquals(doc.getPage(page).getMediaBox().toString(),
                    doc.getPage(page).getCropBox().toString(), what);
        }
        PageFit.Fit fit = PageFit.of(size[0], size[1], paper, position);
        // 4 pixels per mm of the paper.
        BufferedImage expected = new BufferedImage((int) Math.round(paper.width() * 4),
                (int) Math.round(paper.height() * 4), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = expected.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, expected.getWidth(), expected.getHeight());
        g.drawImage(image(original, page, 101.6 * fit.scale()), (int) Math.round(fit.x() * 4),
                (int) Math.round(fit.y() * 4), null);
        g.dispose();
        BufferedImage actual = image(fitted, page, 101.6);
        // Compared to content at a wrong place: pages with little or light content give smaller differences.
        double wrong = difference(expected, shifted(expected));
        Assertions.assertTrue(wrong > 25, what + ": the page has not enough content to compare: " + wrong);
        Assertions.assertTrue(difference(expected, actual) < wrong * 0.3,
                what + ": " + difference(expected, actual) + ", 3 mm away: " + wrong);
    }

    /**
     * 3 mm to the right.
     */
    private static BufferedImage shifted(BufferedImage img) {
        BufferedImage result = new BufferedImage(img.getWidth(), img.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = result.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, img.getWidth(), img.getHeight());
        g.drawImage(img, 12, 0, null);
        g.dispose();
        return result;
    }

    /**
     * The biggest difference of the average brightness (0 to 255) of a color in squares of 2 mm. Single pixels can't
     * be compared: the edges of small letters depend on where they are.
     */
    private static double difference(BufferedImage a, BufferedImage b) {
        final int size = 8;
        double biggest = 0;
        for (int y = 0; y + size < Math.min(a.getHeight(), b.getHeight()); y += size)
            for (int x = 0; x + size < Math.min(a.getWidth(), b.getWidth()); x += size)
                for (int shift : new int[]{0, 8, 16}) {
                    int sum = 0;
                    for (int dy = 0; dy < size; ++dy)
                        for (int dx = 0; dx < size; ++dx)
                            sum += (a.getRGB(x + dx, y + dy) >> shift & 0xff) - (b.getRGB(x + dx, y + dy) >> shift & 0xff);
                    biggest = Math.max(biggest, Math.abs(sum) / (double) (size * size));
                }
        return biggest;
    }

    @Test
    void test_letterhead() throws Exception {
        byte[] original = TestTemplates.letterhead(true);
        for (PageSize paper : allSizes()) {
            byte[] fitted = apply(original, paper, null);
            for (int page = 0; page < 2; ++page)
                assertLooks(original, fitted, page, paper, null, paper + ", page " + page);
        }
        // Nothing to do.
        Assertions.assertSame(original, apply(original, null, null));
        Assertions.assertEquals(new PageFit.Fit(1, 0, 0), PageFit.of(210, 297, PageSize.A4, null));
        Assertions.assertEquals(new PageFit.Fit(1, 0, 0), PageFit.of(123, 45, null, null));
        // 595 x 842 points are almost A4: the paper is exactly A4.
        double[] almost = {Rect.toMm(595), Rect.toMm(842)};
        Assertions.assertEquals(1, PageFit.of(almost[0], almost[1], PageSize.A4, null).scale(), 0.001);
        Assertions.assertNotEquals(new PageFit.Fit(1, 0, 0), PageFit.of(almost[0], almost[1], PageSize.A4, null));
    }

    private static InvoiceData sample(int items) {
        InvoiceData d = SampleInvoice.create(items);
        d.vatExemptionReason = null;
        d.seller.vatId = "DE123456789";
        d.buyer.vatId = "DE987654321";
        return d;
    }

    /**
     * A layout on other paper, scaled with its letterhead: the check and the engine use the new page, all pages have
     * its size, and the invoice is valid in every level and with every source of the following pages.
     */
    @Test
    void test_invoiceOnOtherPaper() throws Exception {
        byte[] template = TestTemplates.letterhead(true);
        byte[] other = TestTemplates.continuationPdf();
        for (PageSize paper : List.of(new PageSize(PageFormat.A5, false), new PageSize(PageFormat.LETTER, false),
                new PageSize(PageFormat.A3, false), new PageSize(PageFormat.A4, true))) {
            Layout l = DocumentTypes.INVOICE.layout(Layout.Form.B);
            l.pageCount = 2;
            l.pageWidth = 210.0;
            l.pageHeight = 297.0;
            new PaperSetup(l, template, false).setPaper(paper, null, true);
            l = Layout.fromJson(l.toJson());
            Assertions.assertEquals(paper, l.paper);
            Assertions.assertEquals(paper, l.nextPaper);
            Assertions.assertEquals(List.of(), TemplateCheck.check(template, l).stream()
                    .filter(p -> p.severity() != Problem.Severity.INFO).toList(), paper.toString());
            for (Layout.Continuation source : Layout.Continuation.values()) {
                l.continuation = source;
                l.continuationPdf = other;
                TemplateEngine.Result r = TemplateEngine.render(template, l,
                        InvoiceRenderer.content(sample(45), DE), DE, PdfStandardProfile.PDFA_3U, List.of());
                Assertions.assertEquals(List.of(), r.problems(), paper + " " + source);
                Assertions.assertTrue(r.pageCount() > 1);
                try (PDDocument doc = Loader.loadPDF(r.pdf())) {
                    for (PDPage page : doc.getPages()) {
                        double[] size = TemplateCheck.sizeMm(page);
                        Assertions.assertEquals(paper.width(), size[0], 0.01, paper + " " + source);
                        Assertions.assertEquals(paper.height(), size[1], 0.01, paper + " " + source);
                    }
                }
            }
            l.continuation = Layout.Continuation.TEMPLATE;
            for (PdfStandardProfile level : TemplatePreparer.LEVELS) {
                InvoiceRenderer.Generated g = InvoiceRenderer.generate(template, l, InvoiceRendererTest.sample(), DE,
                        level, List.of());
                Assertions.assertEquals(List.of(), g.render().problems(), paper + " " + level);
                Assertions.assertTrue(g.isValid(), () -> paper + " " + level + ": " + g.validation().messages());
            }
            // Positions outside of the new page are found.
            l.fields.add(Element.field("dueDate", false, new Rect(paper.width() - 5, 10, 20, 5)));
            Assertions.assertTrue(TemplateCheck.hasErrors(TemplateCheck.check(template, l)), paper.toString());
        }
    }
}
