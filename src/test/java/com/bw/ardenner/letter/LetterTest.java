package com.bw.ardenner.letter;

import com.bw.ardenner.Attachments;
import com.bw.ardenner.DocumentTypes;
import com.bw.ardenner.PdfStandardProfile;
import com.bw.ardenner.PdfaValidator;
import com.bw.ardenner.ValidationResult;
import com.bw.ardenner.invoice.InvoiceData;
import com.bw.ardenner.invoice.Party;
import com.bw.ardenner.template.PictureSize;
import com.bw.ardenner.template.Problem;
import com.bw.ardenner.template.TestTemplates;
import com.bw.ardenner.template.model.Element;
import com.bw.ardenner.template.model.Layout;
import com.bw.ardenner.template.model.LayoutImage;
import com.bw.ardenner.template.model.Rect;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

class LetterTest {

    @TempDir
    Path dir;

    @Test
    void test_generate() throws Exception {
        byte[] letterhead = TestTemplates.letterhead(false);
        LetterData d = SampleLetter.create(false);
        LetterRenderer.Generated g = LetterRenderer.generate(letterhead, DocumentTypes.LETTER.layout(Layout.Form.B), d,
                Locale.GERMAN, PdfStandardProfile.PDFA_3U);
        Assertions.assertNotNull(g.pdf(), g.render().problems().toString());
        Assertions.assertEquals(1, g.render().pageCount());
        ValidationResult v = PdfaValidator.validate(g.pdf());
        Assertions.assertTrue(v.isConform(), v.toString());

        Assertions.assertTrue(Attachments.list(Loader.loadPDF(g.pdf())).isEmpty());
        Path pdf = dir.resolve("letter.pdf");
        Files.write(pdf, g.pdf());
        LetterFiles.write(pdf, d);
        Assertions.assertEquals("letter.letter.json", LetterFiles.dataFile(pdf).getFileName().toString());
        LetterData read = LetterFiles.read(pdf);
        Assertions.assertNotNull(read);
        Assertions.assertEquals(d.subject, read.subject);
        Assertions.assertEquals(d.body, read.body);
        Assertions.assertEquals(d.recipient.name, read.recipient.name);

        try (PDDocument doc = Loader.loadPDF(g.pdf())) {
            String text = new PDFTextStripper().getText(doc);
            Assertions.assertTrue(text.contains(d.recipient.name), text);
            Assertions.assertTrue(text.contains(d.closing), text);
            Assertions.assertEquals(d.subject, doc.getDocumentInformation().getTitle());
            Assertions.assertEquals(d.sender.name, doc.getDocumentInformation().getAuthor());
        }
    }

    /**
     * The y of the first line that contains the text, from the top of the page in points, -1 if there is none.
     */
    private static float lineY(byte[] pdf, String text) throws Exception {
        float[] y = {-1};
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            new PDFTextStripper() {
                @Override
                protected void writeString(String s, java.util.List<org.apache.pdfbox.text.TextPosition> positions)
                        throws java.io.IOException {
                    if (y[0] < 0 && s.contains(text))
                        y[0] = positions.get(0).getYDirAdj();
                    super.writeString(s, positions);
                }
            }.getText(doc);
        }
        return y[0];
    }

    @Test
    void test_emptyFieldsCloseGaps() throws Exception {
        byte[] letterhead = TestTemplates.letterhead(false);
        Layout layout = DocumentTypes.LETTER.layout(Layout.Form.B);
        LetterData d = SampleLetter.create(false);
        float full = lineY(LetterRenderer.generate(letterhead, layout, d, Locale.GERMAN, PdfStandardProfile.PDFA_3U).pdf(), d.ourReference);
        // Without "your reference" the next field takes its place: it is printed higher.
        d.yourReference = null;
        float closed = lineY(LetterRenderer.generate(letterhead, layout, d, Locale.GERMAN, PdfStandardProfile.PDFA_3U).pdf(), d.ourReference);
        Assertions.assertTrue(full > 0 && closed > 0 && closed < full - 5, full + " " + closed);
        // Without the flag on the fields the gap stays.
        layout.fields.forEach(f -> f.closeGap = false);
        float open = lineY(LetterRenderer.generate(letterhead, layout, d, Locale.GERMAN, PdfStandardProfile.PDFA_3U).pdf(), d.ourReference);
        Assertions.assertEquals(full, open, 0.5f);
    }

    @Test
    void test_longLetter() throws Exception {
        LetterData d = SampleLetter.create(true);
        // The blank letterhead says where the following pages come from.
        LetterRenderer.Generated g = LetterRenderer.generate(TestTemplates.onePageLetterhead(),
                DocumentTypes.LETTER.blankLayout(), d, Locale.GERMAN, PdfStandardProfile.PDFA_3U);
        Assertions.assertNotNull(g.pdf(), g.render().problems().toString());
        Assertions.assertTrue(g.render().pageCount() >= 2, "pages: " + g.render().pageCount());
        Assertions.assertTrue(PdfaValidator.validate(g.pdf()).isConform());

        // A template that doesn't: the following pages are empty, with a note.
        Layout l = DocumentTypes.LETTER.layout(Layout.Form.B);
        l.continuation = null;
        g = LetterRenderer.generate(TestTemplates.onePageLetterhead(), l, d, Locale.GERMAN, PdfStandardProfile.PDFA_3U);
        Assertions.assertNotNull(g.pdf(), g.render().problems().toString());
        Assertions.assertTrue(g.render().pageCount() >= 2);
        Assertions.assertTrue(g.render().problems().stream().anyMatch(p -> p.severity() == Problem.Severity.INFO));
    }

    /**
     * Logo and signature of the own data: stored with the entry, printed by the picture fields of the template (fixed
     * and flowing), kept in the data of the letter; without them nothing is printed and nothing is reported.
     */
    @Test
    void test_logoAndSignature() throws Exception {
        Party own = new Party();
        own.name = "Beispiel GmbH";
        own.logo = png(java.awt.Color.BLUE);
        own.signature = png(java.awt.Color.DARK_GRAY);
        Path settings = dir.resolve("business.json");
        InvoiceData.saveParties(settings, List.of(own));
        Party loaded = InvoiceData.loadParties(settings).get(0);
        Assertions.assertTrue(loaded.sameData(own));

        Layout layout = DocumentTypes.LETTER.layout(Layout.Form.B);
        Element logo = new Element();
        logo.id = "sender.logo";
        logo.rect = new Rect(150, 10, 40, 20);
        layout.fields.add(logo);
        Element signature = new Element();
        signature.id = "sender.signature";
        signature.width = 40.0;
        layout.parts.add(signature);

        LetterData d = SampleLetter.create(false);
        d.sender.copyFrom(loaded);
        LetterRenderer.Generated g = LetterRenderer.generate(TestTemplates.letterhead(false), layout, d,
                Locale.GERMAN, PdfStandardProfile.PDFA_3U);
        Assertions.assertNotNull(g.pdf(), g.render().problems().toString());
        Assertions.assertTrue(g.render().problems().stream().noneMatch(p -> p.severity() == Problem.Severity.ERROR),
                g.render().problems().toString());
        List<String> pictures = g.render().pictures().stream().map(PictureSize::name).toList();
        Assertions.assertTrue(pictures.containsAll(List.of("field:sender.logo", "field:sender.signature")),
                pictures.toString());
        Assertions.assertTrue(PdfaValidator.validate(g.pdf()).isConform());

        Path pdf = dir.resolve("letter.pdf");
        Files.write(pdf, g.pdf());
        LetterFiles.write(pdf, d);
        Assertions.assertTrue(LetterFiles.read(pdf).sender.sameData(d.sender));

        d.sender.copyTemplates(new Party());
        g = LetterRenderer.generate(TestTemplates.letterhead(false), layout, d, Locale.GERMAN,
                PdfStandardProfile.PDFA_3U);
        Assertions.assertNotNull(g.pdf(), g.render().problems().toString());
        Assertions.assertTrue(g.render().problems().isEmpty(), g.render().problems().toString());
        Assertions.assertTrue(g.render().pictures().isEmpty());
    }

    private static LayoutImage png(java.awt.Color color) throws Exception {
        BufferedImage image = new BufferedImage(60, 20, BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = image.createGraphics();
        g.setColor(color);
        g.fillRect(0, 0, 60, 20);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return new LayoutImage(LayoutImage.PNG, out.toByteArray());
    }
}
