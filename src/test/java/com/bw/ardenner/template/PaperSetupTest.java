package com.bw.ardenner.template;

import com.bw.ardenner.DocumentTypes;
import com.bw.ardenner.invoice.SampleInvoice;
import com.bw.ardenner.invoice.InvoiceRenderer;
import com.bw.ardenner.PdfStandardProfile;
import com.bw.ardenner.invoice.InvoiceData;
import com.bw.ardenner.template.model.Element;
import com.bw.ardenner.template.model.Layout;
import com.bw.ardenner.template.model.LayoutImage;
import com.bw.ardenner.template.model.PageFormat;
import com.bw.ardenner.template.model.PageSize;
import com.bw.ardenner.template.model.Rect;
import com.bw.ardenner.template.model.Region;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The paper of a layout: there is one arrangement, all elements are taken along, and the following pages have a paper of
 * their own only if they are made from a page of their own.
 */
class PaperSetupTest {

    private static final PageSize A3 = new PageSize(PageFormat.A3, false);
    private static final PageSize LETTER = new PageSize(PageFormat.LETTER, false);

    @TempDir
    Path tmp;

    private static InvoiceData sample(int items) {
        InvoiceData d = SampleInvoice.create(items);
        d.vatExemptionReason = null;
        d.seller.vatId = "DE123456789";
        d.buyer.vatId = "DE987654321";
        return d;
    }

    private static List<PageSize> allSizes() {
        List<PageSize> sizes = new ArrayList<>();
        for (PageFormat format : PageFormat.values())
            for (boolean landscape : new boolean[]{false, true})
                sizes.add(new PageSize(format, landscape));
        return sizes;
    }

    private static List<Rect> rects(Layout l, boolean next) {
        List<Rect> rects = new ArrayList<>();
        l.fields.stream().filter(e -> e.next == next).forEach(e -> rects.add(e.rect));
        if (l.region(next) != null)
            rects.add(l.region(next).rect());
        return rects;
    }

    private static void assertInside(Layout l, boolean next, PageSize size, String what) {
        List<Rect> rects = rects(l, next);
        Assertions.assertFalse(rects.isEmpty(), what);
        for (Rect r : rects)
            Assertions.assertTrue(r.isInside(size.width(), size.height()), what + ": " + r);
    }

    private static void assertNear(List<Rect> expected, List<Rect> actual, double tolerance) {
        Assertions.assertEquals(expected.size(), actual.size());
        for (int i = 0; i < expected.size(); ++i) {
            String what = expected.get(i) + " and " + actual.get(i);
            Assertions.assertEquals(expected.get(i).x(), actual.get(i).x(), tolerance, what);
            Assertions.assertEquals(expected.get(i).y(), actual.get(i).y(), tolerance, what);
            Assertions.assertEquals(expected.get(i).right(), actual.get(i).right(), tolerance, what);
            Assertions.assertEquals(expected.get(i).bottom(), actual.get(i).bottom(), tolerance, what);
        }
    }

    /**
     * Generates an invoice with several pages and checks their sizes.
     */
    private static TemplateEngine.Result render(byte[] template, Layout l, PageSize first, PageSize next, String what)
            throws Exception {
        TemplateEngine.Result r = TemplateEngine.render(template, l, InvoiceRenderer.content(sample(45), Locale.GERMAN),
                Locale.GERMAN, PdfStandardProfile.PDFA_3U, List.of());
        Assertions.assertTrue(r.pageCount() > 1, what);
        try (PDDocument doc = Loader.loadPDF(r.pdf())) {
            for (int i = 0; i < doc.getNumberOfPages(); ++i) {
                double[] size = TemplateCheck.sizeMm(doc.getPage(i));
                PageSize expected = i == 0 ? first : next;
                Assertions.assertEquals(expected.width(), size[0], 0.2, what + ", page " + (i + 1));
                Assertions.assertEquals(expected.height(), size[1], 0.2, what + ", page " + (i + 1));
            }
        }
        return r;
    }

    /**
     * Page 2 of the template and another PDF have their own paper. The other pages don't change: neither the positions,
     * nor the size of their text, nor a body region that was derived from page 1.
     */
    @Test
    void test_separateFollowingPages() throws Exception {
        byte[] template = TestTemplates.letterhead(true);
        Path pdf = tmp.resolve("next.pdf");
        Files.write(pdf, TestTemplates.continuationPdf());
        for (Layout.Continuation source : new Layout.Continuation[]{null, Layout.Continuation.TEMPLATE,
                Layout.Continuation.PDF}) {
            for (boolean derived : new boolean[]{false, true}) {
                String what = source + ", derived " + derived;
                Layout l = DocumentTypes.INVOICE.layout(Layout.Form.B);
                l.continuation = source;
                l.continuationPdf = source == Layout.Continuation.PDF ? TestTemplates.continuationPdf() : null;
                l.regions.removeIf(r -> r.next() && derived);
                Rect body = TemplateEngine.nextRegion(l, source);
                PaperSetup setup = new PaperSetup(l, template, false);
                Assertions.assertTrue(setup.isSeparate(), what);
                List<Rect> first = rects(l, false);
                List<Rect> next = l.fields.stream().filter(e -> e.next).map(e -> e.rect).toList();

                // Only page 1.
                setup.setPaper(A3, null, false);
                Assertions.assertEquals(A3, setup.paper(false), what);
                Assertions.assertNull(setup.paper(true), what);
                Assertions.assertEquals(next, l.fields.stream().filter(e -> e.next).map(e -> e.rect).toList(), what);
                Assertions.assertEquals(body, TemplateEngine.nextRegion(l, source), what);
                Assertions.assertTrue(l.fontSize > 12, what);
                for (Element e : l.fields)
                    if (e.next)
                        Assertions.assertTrue(e.size != null && e.size <= 10, what);
                l = reload(l);
                Assertions.assertEquals(A3, l.paper, what);
                Assertions.assertNull(l.nextPaper, what);
                render(template, l, A3, PageSize.A4, what);

                // Only the following pages.
                setup = new PaperSetup(l, template, false);
                List<Rect> big = rects(l, false);
                float size = l.fontSize;
                setup.setNextPaper(LETTER, null);
                Assertions.assertEquals(big, rects(l, false), what);
                Assertions.assertEquals(size, l.fontSize, what);
                assertInside(l, true, LETTER, what);
                l = reload(l);
                Assertions.assertEquals(A3, l.paper, what);
                Assertions.assertEquals(LETTER, l.nextPaper, what);
                render(template, l, A3, LETTER, what);

                // Both again.
                setup = new PaperSetup(l, template, false);
                Assertions.assertFalse(setup.isNext(null, null));
                setup.setPaper(null, null, true);
                Assertions.assertTrue(setup.isNext(null, null));
                assertNear(first, rects(l, false), 0.1);
                Assertions.assertEquals(10, l.fontSize, 0.05, what);
                Assertions.assertFalse(new String(l.toJson(), java.nio.charset.StandardCharsets.UTF_8).contains("aper\""), what);
                render(template, l, PageSize.A4, PageSize.A4, what);
            }
        }
    }

    private static Layout reload(Layout l) throws Exception {
        return Layout.fromJson(l.toJson());
    }

    /**
     * The one layout of the generated empty page, on every paper and from each one to each other one: nothing is lost or
     * on top of something else, and an invoice has no problem.
     */
    @Test
    void test_blankPage() throws Exception {
        Path file = tmp.resolve("blank.pdf");
        BlankTemplate.create(file, DocumentTypes.INVOICE);
        byte[] template = TemplateFile.read(file, null).letterhead();
        for (PageSize from : allSizes())
            for (PageSize to : allSizes()) {
                String what = from.key() + " to " + to.key();
                Layout l = BlankTemplate.layout(DocumentTypes.INVOICE, from);
                l.parts.add(Element.field("paymentCode"));
                Element logo = new Element();
                logo.type = Element.Type.IMAGE;
                logo.image = "logo";
                logo.rect = new Rect(from.width() - 40, 4, 30, 10);
                l.putImage("logo", new LayoutImage(LayoutImage.PNG, TestTemplates.signaturePng()));
                l.fields.add(logo);
                int elements = l.fields.size();
                PaperSetup setup = new PaperSetup(l, template, true);
                Assertions.assertFalse(setup.isSeparate());
                Assertions.assertEquals(from, setup.paper(false));
                setup.setPaper(to, null, false);
                l = reload(l);
                Assertions.assertEquals(to, BlankTemplate.paper(l), what);
                Assertions.assertEquals(to, l.nextPaper, what);
                Assertions.assertEquals(elements, l.fields.size(), what);
                Assertions.assertEquals(List.of(), TemplateCheck.check(template, l), what);
                BlankTemplateTest.assertNothingOverlaps(l, to);
                for (Region region : l.regions)
                    Assertions.assertTrue(region.rect().height() > 40, what + ": " + region);
                Assertions.assertEquals(List.of(), render(template, l, to, to, what).problems(), what);
                // The logo is still at the right.
                Rect now = l.fields.get(l.fields.size() - 1).rect;
                Assertions.assertTrue(now.x() > to.width() / 2, what + ": " + now);
                Assertions.assertTrue(l.fontSize >= 5 && l.fontSize <= 36, what);
                for (Element e : l.fields)
                    Assertions.assertTrue(e.size == null || e.size >= 5 && e.size <= 36, what);
            }
    }
}
