package com.bw.ardenner;

import com.bw.ardenner.invoice.EInvoiceTest;
import com.bw.ardenner.invoice.EInvoice;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

class EInvoiceCliTest {

    @TempDir
    Path dir;

    private Path write(String name, byte[] content) throws IOException {
        Path p = dir.resolve(name);
        Files.write(p, content);
        return p;
    }

    /**
     * Parses and executes like {@link Main#main}.
     */
    private int run(String... args) {
        Main main = new Main();
        int exitCode = new CommandLine(main).execute(args);
        return exitCode != 0 ? exitCode : main.executeCommands();
    }

    private static boolean hasInvoice(Path pdf) throws IOException {
        try (PDDocument doc = Loader.loadPDF(pdf.toFile())) {
            return EInvoice.hasInvoice(doc);
        }
    }

    @Test
    void test_attachValidateExtract() throws Exception {
        Path in = write("in.pdf", EInvoiceTest.plainPdf(2));
        Path xml = write("invoice.xml", EInvoiceTest.sampleXml());
        Path out = dir.resolve("out.pdf");

        Assertions.assertEquals(0, run("-ai", xml.toString(), "-vi", "-out", out.toString(), in.toString()));
        Assertions.assertTrue(hasInvoice(out));

        Path extracted = dir.resolve("extracted.xml");
        Path out2 = dir.resolve("out2.pdf");
        Assertions.assertEquals(0, run("-ei", extracted.toString(), "-out", out2.toString(), out.toString()));
        Assertions.assertArrayEquals(EInvoiceTest.sampleXml(), Files.readAllBytes(extracted));
    }
}
