package com.bw.ardenner.template;

import com.bw.ardenner.DocumentTypes;
import com.bw.ardenner.invoice.Sums;
import com.bw.ardenner.invoice.ItemsTable;
import com.bw.ardenner.PdfStandardProfile;
import com.bw.ardenner.template.model.Element;
import com.bw.ardenner.template.model.Layout;
import com.bw.ardenner.template.model.LayoutImage;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;

public class TemplateEngineTest {

    private static final Locale DE = Locale.GERMAN;

    static String item(int i) {
        return "Beratungsleistung Nr. " + i;
    }

    /**
     * Made-up content with the given number of items.
     */
    static DocumentContent content(int items) {
        DocumentContent c = new DocumentContent();
        c.values.putAll(OverlayTest.values());
        c.values.put("note", "Leistungen gemäß Vertrag vom 01.09.2024.");
        c.values.put("paymentTerms", "Zahlbar innerhalb von 14 Tagen ohne Abzug.");
        c.values.put("seller.accountHolder", "Kelomi Testfirma GmbH");
        c.values.put("seller.iban", "DE71 3933 6053 0432 7394 89");
        c.values.put("seller.bic", "COBADEFFXXX");
        ItemsTable table = new ItemsTable();
        for (int i = 1; i <= items; ++i)
            table.addRow(String.valueOf(i), item(i), "8", "Std.", "95,00 €", "19 %", "760,00 €");
        c.blocks.put("lines", table);
        Sums sums = new Sums();
        sums.add(new Sums.Row("Nettobetrag", "1.520,00 €", false));
        sums.add(new Sums.Row("USt. 19 %", "288,80 €", false));
        sums.add(new Sums.Row("Gesamtbetrag", "1.808,80 €", true));
        c.blocks.put("totals", sums);
        return c;
    }

    /**
     * The default layout with a closing text and a signature in the body flow.
     */
    public static Layout layout() throws Exception {
        Layout l = DocumentTypes.INVOICE.layout(Layout.Form.B);
        Element closing = new Element();
        closing.type = Element.Type.TEXT;
        closing.text.put("de", "Mit freundlichen Grüßen");
        closing.text.put("en", "Kind regards");
        l.parts.add(closing);
        Element signature = new Element();
        signature.type = Element.Type.IMAGE;
        signature.image = "signature";
        signature.width = 40.0;
        l.parts.add(signature);
        l.putImage("signature", new LayoutImage(LayoutImage.PNG, TestTemplates.signaturePng()));
        return l;
    }

    static TemplateEngine.Result render(byte[] template, Layout l, DocumentContent c, PdfStandardProfile level)
            throws Exception {
        return TemplateEngine.render(template, l, c, DE, level, List.of());
    }

    static TemplateEngine.Result render(Layout l, DocumentContent c) throws Exception {
        return render(TestTemplates.letterhead(false), l, c, PdfStandardProfile.PDFA_3U);
    }

    public static String pageText(byte[] pdf, int page) throws Exception {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            PDFTextStripper s = new PDFTextStripper();
            s.setLineSeparator("\n");
            s.setStartPage(page);
            s.setEndPage(page);
            return s.getText(doc);
        }
    }

    static int pages(byte[] pdf) throws Exception {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            return doc.getNumberOfPages();
        }
    }

    /**
     * The page a text is on, 0 if none; fails if it is on several pages.
     */
    static int pageOf(byte[] pdf, String text) throws Exception {
        int found = 0;
        for (int p = 1; p <= pages(pdf); ++p)
            if (pageText(pdf, p).contains(text)) {
                Assertions.assertEquals(0, found, text + " on pages " + found + " and " + p);
                found = p;
            }
        return found;
    }

    static int count(String text, String part) {
        int n = 0;
        for (int i = text.indexOf(part); i >= 0; i = text.indexOf(part, i + 1))
            ++n;
        return n;
    }

    static void assertNoProblems(TemplateEngine.Result r) {
        Assertions.assertTrue(r.problems().isEmpty(), r.problems().toString());
        Assertions.assertFalse(r.choiceNeeded());
    }

    @Test
    void test_manyItems() throws Exception {
        int previous = 0;
        for (int items : new int[]{10, 60, 150}) {
            TemplateEngine.Result r = render(layout(), content(items));
            assertNoProblems(r);
            int n = pages(r.pdf());
            Assertions.assertEquals(r.pageCount(), n);
            Assertions.assertTrue(n > previous, items + " items: " + n + " pages");
            previous = n;
            // Every item exactly once and in order.
            int lastPage = 1;
            for (int i = 1; i <= items; ++i) {
                int p = pageOf(r.pdf(), item(i) + " ");
                Assertions.assertTrue(p >= lastPage, item(i));
                lastPage = p;
            }
            for (int p = 1; p <= n; ++p) {
                String text = pageText(r.pdf(), p);
                // The table header on every page with items.
                if (text.contains("Beratungsleistung"))
                    Assertions.assertEquals(1, count(text, "Bezeichnung"), "page " + p);
                if (p > 1) {
                    Assertions.assertTrue(text.contains("Seite " + p + " von " + n), text);
                    Assertions.assertTrue(text.contains("T-2024-17"), text);
                }
            }
        }
    }

    @Test
    void test_totalsNeverAlone() throws Exception {
        Layout l = layout();
        for (int items = 14; items <= 44; ++items) {
            TemplateEngine.Result r = render(l, content(items));
            assertNoProblems(r);
            int totals = pageOf(r.pdf(), "Gesamtbetrag");
            Assertions.assertEquals(pageOf(r.pdf(), item(items) + " "), totals, items + " items");
            Assertions.assertEquals(totals, pageOf(r.pdf(), "COBADEFFXXX"), items + " items");
            Assertions.assertEquals(totals, pageOf(r.pdf(), "Mit freundlichen Grüßen"), items + " items");
            Assertions.assertEquals(totals, r.pageCount(), items + " items");
            // The signature is on the last page, below the closing text.
            try (PDDocument doc = Loader.loadPDF(r.pdf())) {
                Assertions.assertTrue(hasSignature(doc.getPage(totals - 1)), items + " items");
            }
        }
    }

    static boolean hasSignature(PDPage page) throws Exception {
        for (COSName name : page.getResources().getXObjectNames())
            if (page.getResources().getXObject(name) instanceof PDImageXObject image
                    && image.getWidth() == 200 && image.getHeight() == 80)
                return true;
        return false;
    }

    // ------------------------------------------------------------------------------------------- continuation

    @Test
    void test_continuationSources() throws Exception {
        byte[] other = TestTemplates.continuationPdf();
        byte[] template = TestTemplates.letterhead(false);
        for (Layout.Continuation source : Layout.Continuation.values()) {
            Layout l = layout();
            l.continuation = source;
            l.continuationPdf = other;
            TemplateEngine.Result r = render(template, l, content(40), PdfStandardProfile.PDFA_3U);
            assertNoProblems(r);
            Assertions.assertTrue(r.pageCount() >= 2, source.toString());
            for (int p = 2; p <= r.pageCount(); ++p) {
                String text = pageText(r.pdf(), p);
                // Fixed fields of the first page are never on a following page.
                Assertions.assertFalse(text.contains("Rechnungsdatum"), source + " page " + p);
                Assertions.assertTrue(text.contains("Seite " + p), source + " page " + p);
                Assertions.assertEquals(source == Layout.Continuation.PAGE1, text.contains("Tel. +49 123 456789"),
                        source + ": sender block of page 1");
                Assertions.assertEquals(source == Layout.Continuation.PDF, text.contains("Kelomi - Fortsetzung"),
                        source + ": the other PDF");
                Assertions.assertEquals(source == Layout.Continuation.TEMPLATE || source == Layout.Continuation.PAGE1,
                        text.contains("www.example.com"),
                        source + ": footer");
            }
            Assertions.assertTrue(pageText(r.pdf(), 1).contains("Tel. +49 123 456789"));
            Assertions.assertFalse(pageText(r.pdf(), 1).contains("Kelomi - Fortsetzung"));
        }
    }

    // ----------------------------------------------------------------------------------------------- PDF/A

    // ---------------------------------------------------------------------------------------------- problems
}
