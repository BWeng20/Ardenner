package com.bw.ardenner.template;

import com.bw.ardenner.DocumentTypes;
import javax.imageio.ImageIO;
import java.util.Random;
import com.bw.ardenner.PdfStandardProfile;
import com.bw.ardenner.PdfTagger;
import com.bw.ardenner.PdfaValidator;
import com.bw.ardenner.Redactor;
import com.bw.ardenner.ValidationResult;
import com.bw.ardenner.fonts.ImportedFont;
import com.bw.ardenner.fonts.PdfFonts;
import com.bw.ardenner.template.model.Crop;
import com.bw.ardenner.template.model.Element;
import com.bw.ardenner.template.model.Layout;
import com.bw.ardenner.template.model.LayoutImage;
import com.bw.ardenner.template.model.Rect;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.text.PDFTextStripperByArea;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

class OverlayTest {

    @TempDir
    Path tmp;

    private static final Locale DE = Locale.GERMAN;

    static Map<String, String> values() {
        Map<String, String> v = new HashMap<>();
        v.put("number", "T-2024-17");
        v.put("issueDate", "01.10.2024");
        v.put("deliveryDate", "30.09.2024");
        v.put("buyerReference", "04011000-12345-34");
        v.put("seller.address", "Kelomi Testfirma GmbH\nRasoweg 12\n12345 Vizostadt");
        v.put("buyer.address", "Banuke Testfirma AG\nz. Hd. Łucja Żółć\nLunweg 3\n54321 Mitestadt");
        return v;
    }

    /**
     * The result of drawing the fixed elements over a prepared template.
     */
    record Result(byte[] pdf, List<Problem> problems) {
    }

    static Result draw(byte[] template, Layout layout, Locale language, Map<String, String> values,
                       PdfStandardProfile level, List<ImportedFont> fonts) throws Exception {
        try (var prepared = TemplatePreparer.prepare(template, null, level)) {
            PDDocument doc = prepared.document();
            Overlay overlay = new Overlay(doc, layout, language, fonts);
            int n = doc.getNumberOfPages();
            for (int i = 0; i < n; ++i)
                overlay.drawFixed(doc.getPage(i), i > 0, values, i + 1, n);
            if (level == PdfStandardProfile.PDFA_3A)
                PdfTagger.tagPages(doc);
            ByteArrayOutputStream os = new ByteArrayOutputStream();
            doc.save(os);
            return new Result(os.toByteArray(), overlay.problems());
        }
    }

    static Result draw(Layout layout, Locale language, Map<String, String> values) throws Exception {
        return draw(TestTemplates.letterhead(false), layout, language, values, PdfStandardProfile.PDFA_3U, List.of());
    }

    static Element fixed(Layout l, String id, boolean next) {
        return l.fields.stream().filter(e -> id.equals(e.id) && e.next == next).findFirst().orElseThrow();
    }

    /**
     * The text inside a rectangle of the layout.
     */
    static String textIn(byte[] pdf, int page, Rect r) throws Exception {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            PDFTextStripperByArea stripper = new PDFTextStripperByArea();
            Rectangle2D p = r.toPoints();
            stripper.addRegion("r", new Rectangle2D.Double(p.getX() - 0.5, p.getY() - 0.5, p.getWidth() + 1,
                    p.getHeight() + 1));
            stripper.extractRegions(doc.getPage(page - 1));
            return stripper.getTextForRegion("r");
        }
    }

    /**
     * Where a text is on a page, in points from the top left corner (the box of the glyphs, about).
     */
    static Rectangle2D find(byte[] pdf, int page, String text) throws Exception {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            for (Redactor.Region r : Redactor.findText(doc, Pattern.compile(Pattern.quote(text))))
                if (r.pageNb == page) {
                    PDPage p = doc.getPage(page - 1);
                    Rectangle2D view = Redactor.pageToView(r.area, p.getCropBox(), p.getRotation());
                    // findText adds a point around the glyphs.
                    return new Rectangle2D.Double(view.getX() + 1, view.getY() + 1, view.getWidth() - 2,
                            view.getHeight() - 2);
                }
        }
        return null;
    }

    @Test
    void test_fieldsInTheirRegions() throws Exception {
        Layout l = DocumentTypes.INVOICE.layout(Layout.Form.B);
        Result r = draw(l, DE, values());
        Assertions.assertTrue(r.problems().isEmpty(), r.problems().toString());

        String number = textIn(r.pdf(), 1, fixed(l, "number", false).rect);
        Assertions.assertTrue(number.contains("Rechnungsnummer") && number.contains("T-2024-17"), number);
        // Right aligned: the value ends at the right edge of the region.
        Rectangle2D value = find(r.pdf(), 1, "T-2024-17");
        Assertions.assertEquals(Rect.toPoints(200), value.getMaxX(), 1);
        // The label starts at the left edge.
        Assertions.assertEquals(Rect.toPoints(125), find(r.pdf(), 1, "Rechnungsnummer").getX(), 1);
        Assertions.assertTrue(textIn(r.pdf(), 1, fixed(l, "issueDate", false).rect).contains("01.10.2024"));

        // The return address on one line, no label.
        String sender = textIn(r.pdf(), 1, fixed(l, "seller.address", false).rect);
        Assertions.assertTrue(sender.contains("Kelomi Testfirma GmbH · Rasoweg 12 · 12345 Vizostadt"), sender);
        Assertions.assertFalse(sender.contains("Absender"), sender);
        // The buyer line by line, no label.
        String buyer = textIn(r.pdf(), 1, fixed(l, "buyer.address", false).rect);
        Assertions.assertTrue(buyer.contains("Banuke Testfirma AG") && buyer.contains("z. Hd. Łucja Żółć")
                && buyer.contains("54321 Mitestadt"), buyer);
        Assertions.assertFalse(buyer.contains("Empfänger"), buyer);
        Assertions.assertEquals(Rect.toPoints(25), find(r.pdf(), 1, "Lunweg 3").getX(), 1);

        // The following page: number and page.
        Assertions.assertTrue(textIn(r.pdf(), 2, fixed(l, "number", true).rect).contains("T-2024-17"));
        Assertions.assertTrue(textIn(r.pdf(), 2, fixed(l, "page", true).rect).contains("Seite 2 von 2"));
        Assertions.assertNull(find(r.pdf(), 1, "Seite 1 von"), "page is only on the following pages");
        assertNoTextOutside(r.pdf(), l);
    }

    /**
     * A value that doesn't fit its region is printed smaller. It is never cut off: if that doesn't help, it is an error.
     */
    @Test
    void test_longValuesArePrintedSmaller() throws Exception {
        Layout l = DocumentTypes.INVOICE.layout(Layout.Form.B);
        Map<String, String> v = values();
        // The reference stays on one line, the sender needs two.
        v.put("buyerReference", "04011000-1234512345-06");
        v.put("seller.address", "Softwareentwicklung und Beratung Dr. Mustermann GmbH & Co. KG\n"
                + "Friedrich-Ebert-Straße 123a\n53177 Bonn-Bad Godesberg");
        Result r = draw(l, DE, v);
        Assertions.assertEquals(List.of("buyerReference INFO", "seller.address INFO"),
                r.problems().stream().map(p -> p.element() + " " + p.severity()).sorted().toList());
        Assertions.assertNotNull(find(r.pdf(), 1, "04011000-1234512345-06"));
        String sender = textIn(r.pdf(), 1, fixed(l, "seller.address", false).rect).replaceAll("\\s+", " ");
        Assertions.assertTrue(sender.contains("GmbH & Co. KG · Friedrich-Ebert-Straße 123a · 53177 Bonn-Bad Godesberg"),
                sender);
        assertNoTextOutside(r.pdf(), l);
        // The others stay as they are.
        Assertions.assertEquals(find(draw(l, DE, values()).pdf(), 1, "T-2024-17"), find(r.pdf(), 1, "T-2024-17"));

        v.put("buyerReference", "1234567890".repeat(20));
        Assertions.assertTrue(draw(l, DE, v).problems().stream().anyMatch(p -> "buyerReference".equals(p.element())
                && p.severity() == Problem.Severity.ERROR));
    }

    /**
     * Every word of the result is a word of the template or lies inside a region of the layout.
     */
    static void assertNoTextOutside(byte[] pdf, Layout l) throws Exception {
        List<Redactor.Region> template;
        try (PDDocument doc = Loader.loadPDF(TestTemplates.letterhead(false))) {
            template = Redactor.findText(doc, Pattern.compile("\\S+"));
        }
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            for (Redactor.Region word : Redactor.findText(doc, Pattern.compile("\\S+"))) {
                if (template.stream().anyMatch(t -> t.pageNb == word.pageNb && t.area.intersects(word.area)))
                    continue;
                boolean next = word.pageNb > 1;
                double cx = word.area.getCenterX(), cy = word.area.getCenterY();
                boolean inside = false;
                for (Element e : l.fields)
                    if (e.next == next && (e.rect.toPoints().contains(cx, cy)
                            || e.label != null && e.label.rect != null && e.label.rect.toPoints().contains(cx, cy)))
                        inside = true;
                Assertions.assertTrue(inside, "text outside the regions on page " + word.pageNb + " at " + word.area);
            }
        }
    }

    @Test
    void test_bundledAndImportedFonts() throws Exception {
        Path ttf = tmp.resolve("Hausschrift.ttf");
        try (InputStream is = getClass().getResourceAsStream("/fonts/Tinos-Regular.ttf")) {
            Files.copy(is, ttf);
        }
        List<ImportedFont> imported = List.of(new ImportedFont("Hausschrift", ttf));
        for (String font : List.of("Arimo", "Tinos", "Hausschrift")) {
            Layout l = DocumentTypes.INVOICE.layout(Layout.Form.B);
            l.fontName = font;
            fixed(l, "number", false).bold = true;
            Result r = draw(TestTemplates.letterhead(false), l, DE, values(), PdfStandardProfile.PDFA_3U, imported);
            Assertions.assertTrue(r.problems().isEmpty(), font + ": " + r.problems());
            try (PDDocument doc = Loader.loadPDF(r.pdf())) {
                List<String> names = PdfFonts.list(doc).stream().map(PdfFonts.FontInfo::name).toList();
                String expected = font.equals("Hausschrift") ? "Tinos" : font;
                Assertions.assertTrue(names.stream().anyMatch(n -> n.contains(expected)), names.toString());
                if (!font.equals("Hausschrift"))
                    Assertions.assertTrue(names.stream().anyMatch(n -> n.contains(expected + "-Bold")), names.toString());
                Assertions.assertTrue(PdfFonts.list(doc).stream().allMatch(PdfFonts.FontInfo::embedded));
            }
            ValidationResult v = PdfaValidator.validate(r.pdf());
            Assertions.assertTrue(v.isConform(), font + ": " + v);
        }
    }

    static Layout layoutWithPictures() throws Exception {
        Layout l = DocumentTypes.INVOICE.layout(Layout.Form.B);
        l.putImage("signature", new LayoutImage(LayoutImage.PNG, TestTemplates.signaturePng()));
        l.putImage("stamp", new LayoutImage(LayoutImage.JPEG, TestTemplates.stampJpeg()));
        for (boolean next : new boolean[]{false, true}) {
            Element signature = new Element();
            signature.type = Element.Type.IMAGE;
            signature.image = "signature";
            signature.next = next;
            signature.rect = new Rect(25, 240, 50, 30);
            signature.align = Element.Align.RIGHT;
            l.fields.add(signature);
        }
        Element stamp = new Element();
        stamp.type = Element.Type.IMAGE;
        stamp.image = "stamp";
        stamp.rect = new Rect(140, 240, 30, 20);
        l.fields.add(stamp);
        Element text = new Element();
        text.type = Element.Type.TEXT;
        text.text.put("", "Mit freundlichen Grüßen");
        text.rect = new Rect(25, 230, 80, 5);
        l.fields.add(text);
        return l;
    }

    /**
     * A picture that gets much smaller if it is reduced, e.g. a photo. The left half is dark, the right one bright.
     */
    private static byte[] noisy(String format, int imageType, int width, int height) throws Exception {
        BufferedImage img = new BufferedImage(width, height, imageType);
        Random random = new Random(1);
        for (int y = 0; y < height; ++y)
            for (int x = 0; x < width; ++x) {
                int v = (x < width / 2 ? 50 : 190) + random.nextInt(20);
                // Not with setRGB: it converts the values of a gray picture.
                for (int band = 0; band < img.getRaster().getNumBands(); ++band)
                    img.getRaster().setSample(x, y, band, band == 3 ? 255 : v);
            }
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        Assertions.assertTrue(ImageIO.write(img, format, os));
        return os.toByteArray();
    }

    private static Element picture(String name, Rect rect, Integer dpi) {
        Element e = new Element();
        e.type = Element.Type.IMAGE;
        e.image = name;
        e.rect = rect;
        e.dpi = dpi;
        return e;
    }

    @Test
    void test_changedPicturesAndFoldMarksValidInEveryLevel() throws Exception {
        Layout l = layoutWithPictures();
        l.foldMarks = Layout.Form.B;
        for (Element e : l.fields)
            if (e.type == Element.Type.IMAGE) {
                e.crop = new Crop(10, 5, 20, 15);
                e.rotation = 30;
                e.opacity = 50;
                e.dpi = 60;
            }
        l.putImage("photo", new LayoutImage("png", noisy("png", BufferedImage.TYPE_INT_ARGB, 400, 300)));
        l.fields.add(picture("photo", new Rect(30, 200, 40, 30), 72));
        for (PdfStandardProfile level : TemplatePreparer.LEVELS) {
            Result r = draw(TestTemplates.letterhead(true), l, DE, values(), level, List.of());
            Assertions.assertTrue(r.problems().isEmpty(), r.problems().toString());
            ValidationResult v = PdfaValidator.validate(r.pdf());
            Assertions.assertTrue(v.isConform(), level + ": " + v);
        }
    }
}
