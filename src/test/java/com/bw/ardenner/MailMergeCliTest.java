package com.bw.ardenner;

import com.bw.ardenner.cli.InvoiceGeneration;
import com.bw.ardenner.cli.MailMergeGeneration;
import com.bw.ardenner.template.BlankTemplate;
import com.bw.ardenner.template.TemplateFile;
import com.bw.ardenner.template.model.DataField;
import com.bw.ardenner.template.model.Element;
import com.bw.ardenner.template.model.FieldDef;
import com.bw.ardenner.template.model.Layout;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The CLI command {@code --mailMerge}: a CSV file on a template, a typed value, skipped rows and existing files.
 */
class MailMergeCliTest {

    @TempDir
    Path dir;

    private int run(String... args) {
        Main main = new Main();
        int exitCode = new CommandLine(main).execute(args);
        return exitCode != 0 ? exitCode : main.executeCommands();
    }

    private static String text(Path pdf) throws IOException {
        try (PDDocument doc = Loader.loadPDF(pdf.toFile())) {
            return new PDFTextStripper().getText(doc);
        }
    }

    @Test
    void rowsOfACsvFileBecomeFiles() throws Exception {
        Layout layout = DocumentTypes.GENERAL.layout("plain");
        layout.data.add(new DataField("Name", FieldDef.Format.TEXT));
        layout.data.add(new DataField("Betrag", FieldDef.Format.AMOUNT));
        layout.data.add(new DataField("Jahr", FieldDef.Format.TEXT));
        Element text = new Element();
        text.type = Element.Type.TEXT;
        text.template = true;
        text.text.put("", "{data.Name}: {data.Betrag:#,##0.00} € für {data.Jahr}");
        layout.parts.add(text);
        Path template = dir.resolve("Beitrag.pdf");
        TemplateFile.write(template, BlankTemplate.letterhead(), layout, null);
        Path csv = dir.resolve("Mitglieder.csv");
        Files.writeString(csv, "Name;Betrag\nMüller;12,50\nSchmidt;1.5\nWeber;1.234,00\n");
        Path out = Files.createDirectories(dir.resolve("out"));

        String[] args = {"--mailMerge", csv.toString(), "--template", template.toString(), "--out", out.toString(),
                "--dataOption", "separator=;", "--numbers", "de", "--language", "de", "--set", "data.Jahr=2027",
                "--filePattern", "Beitrag {data.Name}"};
        assertEquals(MailMergeGeneration.EXIT_ROWS, run(args), "row 2 has no amount");
        String mueller = text(out.resolve("Beitrag Müller.pdf"));
        assertTrue(mueller.contains("Müller: 12,50 € für 2027"), mueller);
        assertTrue(text(out.resolve("Beitrag Weber.pdf")).contains("Weber: 1.234,00 € für 2027"));
        assertFalse(Files.exists(out.resolve("Beitrag Schmidt.pdf")));

        // The files exist now: nothing is written without --existing.
        assertEquals(MailMergeGeneration.EXIT_EXISTING, run(args));
        String[] again = new String[args.length + 6];
        System.arraycopy(args, 0, again, 0, args.length);
        System.arraycopy(new String[]{"--existing", "skip", "--combinedFile", "Alle", "--errors", "stop"}, 0,
                again, args.length, 6);
        assertEquals(InvoiceGeneration.EXIT_DATA, run(again), "stop: the error in row 2 is found first");
        assertFalse(Files.exists(out.resolve("Alle.pdf")));
        again[again.length - 1] = "empty";
        assertEquals(0, run(again));
        String all = text(out.resolve("Alle.pdf"));
        assertTrue(all.matches("(?s).*Schmidt: +€ für 2027.*"), "the amount stays empty: " + all);

        // Only some rows: row 2 with its error is left out.
        Path some = Files.createDirectories(dir.resolve("some"));
        String[] rows = args.clone();
        rows[5] = some.toString();
        String[] withRows = new String[rows.length + 2];
        System.arraycopy(rows, 0, withRows, 0, rows.length);
        withRows[rows.length] = "--rows";
        withRows[rows.length + 1] = "1,3-";
        assertEquals(0, run(withRows));
        try (var files = Files.list(some)) {
            assertEquals(2, files.count());
        }
        withRows[rows.length + 1] = "2-4";
        assertEquals(InvoiceGeneration.EXIT_ARGUMENTS, run(withRows), "the file has 3 rows");

        // A field the template doesn't have.
        args[args.length - 3] = "data.Year=2027";
        assertEquals(InvoiceGeneration.EXIT_ARGUMENTS, run(args));
    }
}
