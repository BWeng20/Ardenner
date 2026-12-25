package com.bw.ardenner.template;

import com.bw.ardenner.DocumentTypes;
import com.bw.ardenner.invoice.SampleInvoice;
import com.bw.ardenner.invoice.InvoiceRendererTest;
import com.bw.ardenner.invoice.InvoiceRenderer;
import com.bw.ardenner.PdfStandardProfile;
import com.bw.ardenner.invoice.InvoiceData;
import com.bw.ardenner.template.model.Layout;
import com.bw.ardenner.template.model.PageFormat;
import com.bw.ardenner.template.model.PageSize;
import com.bw.ardenner.template.model.Rect;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The generated empty template: it is created with its layout, and gives valid invoices.
 */
class BlankTemplateTest {

    @TempDir
    Path tmp;

    private Path create() throws Exception {
        Path file = tmp.resolve("templates").resolve("blank.pdf");
        BlankTemplate.create(file, DocumentTypes.INVOICE);
        return file;
    }

    private static List<PageSize> allPages() {
        List<PageSize> pages = new ArrayList<>();
        for (PageFormat format : PageFormat.values())
            for (boolean landscape : new boolean[]{false, true})
                pages.add(new PageSize(format, landscape));
        return pages;
    }

    /**
     * One that is there is never replaced: it may be an edited one, also if it can't be read right now.
     */
    @Test
    void test_isNotReplaced() throws Exception {
        Path file = create();
        for (byte[] content : List.of(Files.readAllBytes(file), "damaged".getBytes())) {
            Files.write(file, content);
            if (content.length > 10)
                create();
            else
                Assertions.assertThrows(java.io.IOException.class, this::create);
            Assertions.assertArrayEquals(content, Files.readAllBytes(file));
        }
    }

    /**
     * The real size of each page (a landscape page is not rotated), and a layout that fits: on the page, nothing on
     * top of something else, and valid invoices with few and many items, without any problem.
     */
    @Test
    void test_everyPage() throws Exception {
        byte[] template = Files.readAllBytes(create());
        for (PageSize page : allPages()) {
            Layout layout = BlankTemplate.layout(DocumentTypes.INVOICE, page);
            Assertions.assertEquals(page, BlankTemplate.paper(layout));
            Assertions.assertEquals(List.of(), TemplateCheck.check(template, layout), page.toString());
            assertNothingOverlaps(layout, page);

            for (int items : new int[]{1, 4, 12, 45}) {
                String what = page + ", " + items + " items";
                InvoiceData data = SampleInvoice.create(items);
                data.seller.iban = "DE71393360530432739489";
                data.seller.vatId = "DE123456789";
                data.buyer.vatId = "DE987654321";
                data.vatExemptionReason = null;
                for (Locale language : List.of(Locale.GERMAN, Locale.ENGLISH)) {
                    TemplateEngine.Result r = TemplateEngine.render(template, layout,
                            InvoiceRenderer.content(data, language), language, PdfStandardProfile.PDFA_3U, List.of());
                    Assertions.assertEquals(List.of(), r.problems(), what);
                    Assertions.assertFalse(r.choiceNeeded(), what);
                    try (PDDocument doc = Loader.loadPDF(r.pdf())) {
                        for (PDPage p : doc.getPages()) {
                            Assertions.assertEquals(page.width(), Rect.toMm(p.getMediaBox().getWidth()), 0.01, what);
                            Assertions.assertEquals(page.height(), Rect.toMm(p.getMediaBox().getHeight()), 0.01, what);
                            Assertions.assertEquals(0, p.getRotation(), what);
                        }
                    }
                }
            }
            InvoiceRenderer.Generated g = InvoiceRenderer.generate(template, layout,
                    InvoiceRendererTest.sample(), Locale.GERMAN, PdfStandardProfile.PDFA_3U, List.of());
            Assertions.assertEquals(List.of(), g.render().problems(), page.toString());
            Assertions.assertTrue(g.isValid(), () -> page + ": " + g.validation().messages());
        }
        // The sizes themselves.
        Assertions.assertEquals(210, new PageSize(PageFormat.A5, true).width());
        Assertions.assertEquals(148, new PageSize(PageFormat.A5, true).height());
        Assertions.assertEquals(612, Rect.toPoints(PageFormat.LETTER.width), 0.001);
        Assertions.assertEquals(792, Rect.toPoints(PageFormat.LETTER.height), 0.001);
        Assertions.assertEquals(1008, Rect.toPoints(PageFormat.LEGAL.height), 0.001);
    }

    static void assertNothingOverlaps(Layout l, PageSize page) {
        for (boolean next : new boolean[]{false, true}) {
            List<Rect> rects = new ArrayList<>(List.of(l.region(next).rect()));
            l.fields.stream().filter(e -> e.next == next).forEach(e -> rects.add(e.rect));
            for (int i = 0; i < rects.size(); ++i)
                for (int k = 0; k < i; ++k) {
                    Rect a = rects.get(i), b = rects.get(k);
                    boolean overlap = Math.min(a.right(), b.right()) - Math.max(a.x(), b.x()) > 0.02
                            && Math.min(a.bottom(), b.bottom()) - Math.max(a.y(), b.y()) > 0.02;
                    Assertions.assertFalse(overlap, page + ": " + a + " and " + b);
                }
        }
    }
}
