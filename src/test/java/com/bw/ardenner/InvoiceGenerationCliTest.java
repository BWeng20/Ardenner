package com.bw.ardenner;

import com.bw.ardenner.invoice.EInvoice;
import com.bw.ardenner.invoice.InvoiceData;
import com.bw.ardenner.invoice.InvoiceRendererTest;
import com.bw.ardenner.template.TemplateFile;
import com.bw.ardenner.template.model.Layout;
import com.bw.ardenner.template.TestTemplates;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The CLI command {@code --generateInvoice}.
 */
class InvoiceGenerationCliTest {

    @TempDir
    Path dir;

    private Path write(String name, byte[] content) throws IOException {
        Path p = dir.resolve(name);
        Files.write(p, content);
        return p;
    }

    private int run(String... args) {
        Main main = new Main();
        int exitCode = new CommandLine(main).execute(args);
        return exitCode != 0 ? exitCode : main.executeCommands();
    }

    private Path invoice(int items) throws Exception {
        InvoiceData d = InvoiceRendererTest.sample();
        for (int i = 2; i < items; ++i)
            d.lines.add(new InvoiceData.Line("Position " + (i + 1), BigDecimal.ONE, "C62", new BigDecimal("10.00"),
                    new BigDecimal("19")));
        return write("invoice.xml", d.toXml());
    }

    /**
     * A template file of a letterhead.
     *
     * @param password Null for none.
     */
    private Path template(String name, byte[] letterhead, Layout layout, String password) throws Exception {
        Path p = dir.resolve(name);
        TemplateFile.write(p, letterhead, layout, password);
        return p;
    }

    private Path onePage() throws Exception {
        return template("one.pdf", TestTemplates.onePageLetterhead(), DocumentTypes.INVOICE.layout(Layout.Form.B), null);
    }

    private Path twoPage() throws Exception {
        return template("two.pdf", TestTemplates.letterhead(false), DocumentTypes.INVOICE.layout(Layout.Form.B), null);
    }

    private static String text(Path pdf) throws IOException {
        try (PDDocument doc = Loader.loadPDF(pdf.toFile())) {
            return new PDFTextStripper().getText(doc);
        }
    }

    private static PdfStandardProfile level(Path pdf) throws IOException {
        try (PDDocument doc = Loader.loadPDF(pdf.toFile())) {
            return PdfStandard.profile(doc);
        }
    }

    private static int pages(Path pdf) throws IOException {
        try (PDDocument doc = Loader.loadPDF(pdf.toFile())) {
            return doc.getNumberOfPages();
        }
    }

    private static boolean valid(Path pdf) throws IOException {
        return EInvoice.validate(Files.readAllBytes(pdf), "out.pdf").valid();
    }

    @Test
    void test_generateIsValidEInvoice() throws Exception {
        Path out = dir.resolve("out.pdf");
        Path template = twoPage();
        byte[] before = Files.readAllBytes(template);
        Assertions.assertEquals(0, run("--generateInvoice", invoice(2).toString(), "--template", template.toString(),
                "--pdfaLevel", "u", "--language", "de", "--out", out.toString()));
        Assertions.assertEquals(PdfStandardProfile.PDFA_3U, level(out));
        Assertions.assertTrue(valid(out));
        try (PDDocument doc = Loader.loadPDF(out.toFile())) {
            Assertions.assertTrue(EInvoice.hasInvoice(doc));
        }
        Assertions.assertTrue(text(out).contains("T-2024-17"));
        Assertions.assertTrue(text(out).contains("Rechnungsnummer"), text(out));
        // The template is not changed.
        Assertions.assertArrayEquals(before, Files.readAllBytes(template));
        // Nothing of the template file gets into the invoice: no layout, no watermark.
        try (PDDocument doc = Loader.loadPDF(out.toFile())) {
            Assertions.assertFalse(new String(Files.readAllBytes(out), StandardCharsets.ISO_8859_1)
                    .contains(TemplateFile.LAYOUT_FILE));
            for (var page : doc.getPages())
                for (var a : page.getAnnotations())
                    Assertions.assertNotEquals("Watermark", a.getSubtype());
        }
    }

    @Test
    void test_longInvoiceOnOnePageTemplateNeedsContinuation() throws Exception {
        Path xml = invoice(60);
        Path template = onePage();
        byte[] before = Files.readAllBytes(template);
        Path out = dir.resolve("out.pdf");
        Assertions.assertEquals(20, run("--generateInvoice", xml.toString(), "--template", template.toString(),
                "--language", "de", "--out", out.toString()));
        Assertions.assertFalse(Files.exists(out));

        for (String source : new String[]{"page1", "blank"}) {
            Assertions.assertEquals(0, run("--generateInvoice", xml.toString(), "--template", template.toString(),
                    "--continuation", source, "--pdfaLevel", "b", "--language", "de", "--out", out.toString()), source);
            Assertions.assertTrue(pages(out) > 1, source);
            Assertions.assertTrue(valid(out), source);
        }
        // The option does not change the template.
        Assertions.assertArrayEquals(before, Files.readAllBytes(template));
    }
}
