package com.bw.ardenner.mailmerge;

import com.bw.ardenner.DocumentTypes;
import com.bw.ardenner.I18n;
import com.bw.ardenner.PdfStandardProfile;
import com.bw.ardenner.PdfaValidator;
import com.bw.ardenner.invoice.Party;
import com.bw.ardenner.invoicemanager.Business;
import com.bw.ardenner.invoicemanager.BusinessSettings;
import com.bw.ardenner.letter.LetterData;
import com.bw.ardenner.letter.LetterFiles;
import com.bw.ardenner.letter.LetterRenderer;
import com.bw.ardenner.template.BlankTemplate;
import com.bw.ardenner.template.Problem;
import com.bw.ardenner.template.TemplateCheck;
import com.bw.ardenner.template.model.DataField;
import com.bw.ardenner.template.model.Element;
import com.bw.ardenner.template.model.FieldDef;
import com.bw.ardenner.template.model.Layout;
import com.bw.ardenner.template.model.PageSize;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSObjectKey;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A mail merge from end to end: a CSV file of a German Excel, a general template with data fields and a text that
 * uses them, one file per row and one with all documents.
 */
class MailMergeTest {

    @Test
    void rowsOfCsvBecomeDocuments(@TempDir Path dir) throws Exception {
        // Windows-1252, semicolons, a quoted value with a line break and a semicolon; the last amount is wrong.
        String csv = "Name;Betrag;Fällig am;Notiz\r\n"
                + "Müller;1.234,50;31.12.2026;\"Zeile 1\r\nZeile 2; mit Semikolon\"\r\n"
                + "Schmidt;12,50;01.02.2027;\r\n"
                + "\r\n"
                + "Fehler;1.5;31.12.2026;x\r\n";
        Path data = dir.resolve("liste.csv");
        Files.write(data, csv.getBytes(Charset.forName("windows-1252")));
        DataSource source = DataSources.of(data);
        assertInstanceOf(CsvSource.class, source);
        Map<String, String> options = new HashMap<>();
        for (DataSource.Option o : source.options(data, Locale.GERMAN))
            options.put(o.id(), o.value());
        assertEquals("windows-1252", options.get(CsvSource.ENCODING));
        assertEquals(";", options.get(CsvSource.SEPARATOR));
        DataTable table = source.read(data, options);
        assertEquals(List.of("Name", "Betrag", "Fällig am", "Notiz"), table.columns());
        assertEquals(3, table.rows().size(), "the empty line is no row");
        assertEquals("Zeile 1\nZeile 2; mit Semikolon", table.rows().get(0).get(3));
        List<Object> dates = new ArrayList<>();
        for (List<Object> row : table.rows())
            dates.add(row.get(2));
        assertEquals(FieldDef.Format.DATE, MailMerge.guess(dates));

        // The template: data fields of the columns, the name in the text area and a letter text with the fields.
        Layout layout = DocumentTypes.GENERAL.layout("plain");
        layout.data.add(new DataField("Name", FieldDef.Format.TEXT));
        layout.data.add(new DataField("Betrag", FieldDef.Format.AMOUNT));
        layout.data.add(new DataField("Fällig am", FieldDef.Format.DATE));
        layout.data.add(new DataField("Notiz", FieldDef.Format.TEXT));
        // Not in the file: typed for all rows, e.g. to use the template again next year.
        layout.data.add(new DataField("Jahr", FieldDef.Format.TEXT));
        layout.parts.add(0, Element.field("data.Name"));
        Element text = new Element();
        text.type = Element.Type.TEXT;
        text.template = true;
        text.split = true;
        text.text.put("", "Ihr Beitrag {data.Jahr} von {data.Betrag:#,##0.00} € ist am {data.Fällig am:d. MMMM yyyy} fällig."
                + "[ Hinweis: {data.Notiz}]");
        layout.parts.add(text);
        layout = Layout.fromJson(layout.toJson());
        assertEquals(5, layout.data.size());
        assertTrue(layout.parts.get(layout.parts.size() - 1).split);

        Map<String, Integer> assignment = MailMerge.assign(layout, MailMerge.fields(layout), table.columns());
        assertEquals(MailMerge.TODAY, assignment.get("date"));
        assertEquals(2, assignment.get("data.Fällig am"));
        assertEquals(MailMerge.INPUT, assignment.get("data.Jahr"));
        // The title is typed, too, with a field of the row in it.
        assignment.put("title", MailMerge.INPUT);
        Map<String, String> inputs = Map.of("data.Jahr", "2027", "title", "Beitrag {data.Jahr} für {data.Name}");
        MailMergeJob job = new MailMergeJob(BlankTemplate.letterhead(), layout, "Beiträge", table, List.of(0, 1, 2),
                assignment, inputs, null, MailMerge.Numbers.GERMAN, Locale.GERMAN, PdfStandardProfile.PDFA_3U,
                new MailMergeJob.Output(dir, "alle.pdf", "Beitrag {data.Name}", true), LocalDate.of(2026, 12, 19));
        assertTrue(job.existingFiles().isEmpty());
        List<MailMergeJob.RowResult> results = new ArrayList<>();
        while (job.hasNext())
            results.add(job.next());
        Path all = job.finish();

        assertTrue(results.get(0).made(), results.get(0).errors().toString());
        assertTrue(results.get(1).made(), results.get(1).errors().toString());
        assertFalse(results.get(2).made(), "1.5 is no amount in German notation");
        assertTrue(results.get(2).errors().get(0).contains("1.5"), results.get(2).errors().toString());
        assertFalse(Files.exists(dir.resolve("Beitrag Fehler.pdf")));

        String mueller = text(dir.resolve("Beitrag Müller.pdf"));
        assertTrue(mueller.contains("Müller"), mueller);
        assertTrue(mueller.contains("Beitrag 2027 von 1.234,50 €"), mueller);
        assertTrue(mueller.contains("Beitrag 2027 für Müller"), "the typed title with the fields filled: " + mueller);
        assertTrue(mueller.contains("31. Dezember 2026"), mueller);
        assertTrue(mueller.contains("Hinweis: Zeile 1"), mueller);
        assertTrue(mueller.contains("19.12.2026"), "the date of the template is today: " + mueller);
        String schmidt = text(dir.resolve("Beitrag Schmidt.pdf"));
        assertTrue(schmidt.contains("12,50 €"), schmidt);
        assertFalse(schmidt.contains("Hinweis"), "the optional part without a note is left out: " + schmidt);

        assertEquals(dir.resolve("alle.pdf"), all);
        assertEquals(2, job.written());
        // The other ways with the wrong amount: nothing made, or the row made without it.
        Path stop = Files.createDirectories(dir.resolve("stop"));
        MailMergeJob stopping = new MailMergeJob(BlankTemplate.letterhead(), layout, "Beiträge", table, List.of(0, 1, 2),
                assignment, inputs, null, MailMerge.Numbers.GERMAN, Locale.GERMAN, PdfStandardProfile.PDFA_3U,
                new MailMergeJob.Output(stop, "alle.pdf", "Beitrag {data.Name}", false), LocalDate.of(2026, 12, 19));
        stopping.setErrors(MailMergeJob.Errors.STOP);
        assertEquals(3, stopping.valueErrors().get(0).row());
        while (stopping.hasNext())
            stopping.next();
        assertEquals(3, stopping.failed().row());
        stopping.finish();
        assertEquals(0, stopping.written());
        try (var files = Files.list(stop)) {
            assertEquals(0, files.count(), "nothing is written");
        }
        Path empty = Files.createDirectories(dir.resolve("empty"));
        MailMergeJob emptying = new MailMergeJob(BlankTemplate.letterhead(), layout, "Beiträge", table, List.of(2),
                assignment, inputs, null, MailMerge.Numbers.GERMAN, Locale.GERMAN, PdfStandardProfile.PDFA_3U,
                new MailMergeJob.Output(empty, null, "Beitrag {data.Name}", false), LocalDate.of(2026, 12, 19));
        emptying.setErrors(MailMergeJob.Errors.EMPTY);
        MailMergeJob.RowResult emptied = emptying.next();
        emptying.finish();
        assertTrue(emptied.made());
        assertTrue(emptied.notes().get(0).contains("1.5"), emptied.notes().toString());
        String fehler = text(empty.resolve("Beitrag Fehler.pdf"));
        assertTrue(fehler.contains("Beitrag 2027 von € ist am 31. Dezember 2026"), "the amount stays empty: " + fehler);
        byte[] combined = Files.readAllBytes(all);
        try (PDDocument doc = Loader.loadPDF(combined)) {
            // Each document has one page: an empty page after the first for two-sided printing.
            assertEquals(3, doc.getNumberOfPages());
        }
        assertEquals(fontFiles(Files.readAllBytes(dir.resolve("Beitrag Müller.pdf"))), fontFiles(combined),
                "the documents of the combined file share their fonts");
        assertTrue(PdfaValidator.validate(combined).isConform(), "the combined file is PDF/A");
    }

    @Test
    void newTemplateGetsTheColumnsAsDataFields() throws Exception {
        DataTable table = new DataTable(List.of("Mitglieds-Nr.", "Last name", "Beitrag", "[Notiz]"), List.of(
                List.of("00123", "Müller", "48,00", "x"),
                List.of("00124", "Schmidt", "60,00", "")));
        Layout layout = BlankTemplate.layout(DocumentTypes.GENERAL, PageSize.A4);
        MailMerge.startLayout(layout, table);
        assertEquals(List.of(new DataField("Mitglieds-Nr.", FieldDef.Format.TEXT),
                new DataField("Last name", FieldDef.Format.TEXT), new DataField("Beitrag", FieldDef.Format.AMOUNT),
                new DataField("Notiz", FieldDef.Format.TEXT)), layout.data, "a member number stays a text");
        // Title and text of the general kind make way for a text with an example field, which the check accepts.
        assertEquals(1, layout.parts.size());
        Element text = layout.parts.get(0);
        assertTrue(text.template && text.split);
        assertTrue(text.text("de").contains("{data.Mitglieds-Nr.}"), text.text("de"));
        assertTrue(TemplateCheck.check(BlankTemplate.letterhead(), layout).stream()
                .noneMatch(p -> p.severity() == Problem.Severity.ERROR), "no errors in the new template");

        // Later only the columns without a field are offered, and none that fills a field already.
        layout.data.remove(1);
        assertEquals(List.of(new DataField("Last name", FieldDef.Format.TEXT)),
                MailMerge.missingDataFields(layout, table, List.of()));
        assertTrue(MailMerge.missingDataFields(layout, table, List.of(1)).isEmpty());
    }

    @Test
    void lettersGetTheirRecipientFromTheColumns(@TempDir Path dir) throws Exception {
        // An export with the usual German column names; the country is left empty for the country of the sender.
        String csv = "Anrede;Titel;Vorname;Nachname;Straße;PLZ;Ort;Land\n"
                + "Frau;Dr.;Erika;Muster;Hauptstr. 1;12345;Berlin;\n"
                + "Herr;;Max;Beispiel;2 Rue de Rivoli;75001;Paris;Frankreich\n"
                + "Fräulein;;Anna;Alt;Weg 3;54321;Bonn;\n";
        Path data = dir.resolve("adressen.csv");
        Files.writeString(data, csv);
        DataSource source = DataSources.of(data);
        Map<String, String> options = new HashMap<>();
        for (DataSource.Option o : source.options(data, Locale.GERMAN))
            options.put(o.id(), o.value());
        DataTable table = source.read(data, options);

        Layout layout = DocumentTypes.LETTER.layout("B");
        Map<String, Integer> assignment = MailMerge.assign(layout, MailMerge.fields(layout), table.columns());
        assertEquals(0, assignment.get("recipient.gender"));
        assertEquals(4, assignment.get("recipient.street"));
        assertEquals(7, assignment.get("recipient.country"));
        assertEquals(MailMerge.INPUT, assignment.get("body"));
        Map<String, String> inputs = new HashMap<>(MailMerge.defaultInputs(layout, Locale.GERMAN));
        inputs.put("subject", "Einladung für {recipient.contactName}");
        inputs.put("body", "Wir laden Sie herzlich ein.");
        Party sender = new Party();
        sender.name = "Musterverein e.V.";
        sender.firstName = "Rita";
        sender.lastName = "Vorstand";
        sender.street = "Vereinsweg 5";
        sender.zip = "10115";
        sender.city = "Berlin";

        MailMergeJob job = new MailMergeJob(BlankTemplate.letterhead(), layout, "Einladung", table, List.of(0, 1, 2),
                assignment, inputs, sender, MailMerge.Numbers.GERMAN, Locale.GERMAN, PdfStandardProfile.PDFA_3U,
                new MailMergeJob.Output(dir, null, "Einladung {recipient.name}", false), LocalDate.of(2026, 12, 19));
        List<MailMergeJob.RowResult> results = new ArrayList<>();
        while (job.hasNext())
            results.add(job.next());
        job.finish();

        assertTrue(results.get(0).made(), results.get(0).errors().toString());
        assertTrue(results.get(1).made(), results.get(1).errors().toString());
        assertFalse(results.get(2).made(), "a form of address is not guessed");
        assertTrue(results.get(2).errors().get(0).contains("Fräulein"), results.get(2).errors().toString());

        String erika = text(dir.resolve("Einladung Erika Muster.pdf"));
        assertTrue(erika.contains("Frau Dr. Erika Muster"), erika);
        assertTrue(erika.contains("12345 Berlin"), erika);
        assertFalse(erika.toUpperCase(Locale.ROOT).contains("DEUTSCHLAND"), "no country at home: " + erika);
        assertTrue(erika.contains("Sehr geehrte Frau Dr. Muster,"), erika);
        assertTrue(erika.contains("Einladung für Erika Muster"), erika);
        assertTrue(erika.contains("Wir laden Sie herzlich ein."), erika);
        assertTrue(erika.contains("Mit freundlichen Grüßen"), erika);
        assertTrue(erika.contains("Rita Vorstand"), "the signer is the sender's person: " + erika);
        assertTrue(erika.contains("Musterverein e.V."), erika);
        String max = text(dir.resolve("Einladung Max Beispiel.pdf"));
        assertTrue(max.contains("Sehr geehrter Herr Beispiel,"), max);
        assertTrue(max.toUpperCase(Locale.ROOT).contains("FRANKREICH"), "the country abroad: " + max);
    }

    @Test
    void lettersToContactsAreStoredInTheBusiness(@TempDir Path dir) throws Exception {
        // The columns of the contacts are assigned by themselves, in both languages of the program.
        Layout layout = DocumentTypes.LETTER.layout("B");
        try {
            for (Locale ui : List.of(Locale.GERMAN, Locale.ENGLISH)) {
                I18n.init(ui);
                DataTable columns = MailMerge.contacts(List.of());
                Map<String, Integer> assignment = MailMerge.assign(layout, MailMerge.fields(layout), columns.columns());
                for (int c = 0; c < columns.columns().size(); ++c)
                    assertEquals(c, assignment.get(MailMerge.fields(layout).get(c).id), ui + ": " + assignment);
            }
        } finally {
            I18n.init();
        }

        Party erika = new Party();
        erika.formOfAddress = Party.FormOfAddress.FEMALE;
        erika.firstName = "Erika";
        erika.lastName = "Muster";
        erika.street = "Hauptstr. 1";
        erika.zip = "12345";
        erika.city = "Berlin";
        erika.country = "DE";
        Party firm = new Party();
        firm.name = "Beispiel {GmbH}";
        firm.street = "2 Rue de Rivoli";
        firm.zip = "75001";
        firm.city = "Paris";
        firm.country = "FR";
        DataTable table = MailMerge.contacts(List.of(erika, firm));
        Map<String, Integer> assignment = MailMerge.assign(layout, MailMerge.fields(layout), table.columns());
        Map<String, String> inputs = new HashMap<>(MailMerge.defaultInputs(layout, Locale.GERMAN));
        inputs.put("subject", "Frohe Weihnachten");
        inputs.put("body", "Wir danken {recipient.name} für das Jahr.");
        Party sender = new Party();
        sender.name = "Musterfirma";
        sender.firstName = "Rita";
        sender.lastName = "Chefin";
        sender.street = "Firmenweg 5";
        sender.zip = "10115";
        sender.city = "Berlin";
        sender.country = "DE";
        Business business = new Business(dir.resolve("business"));
        business.create(new BusinessSettings(), sender);
        Files.createDirectories(business.mailMergeFolder());

        MailMergeJob job = new MailMergeJob(BlankTemplate.letterhead(), layout, "Gruß", table, List.of(0, 1),
                assignment, inputs, sender, MailMerge.Numbers.GERMAN, Locale.GERMAN, PdfStandardProfile.PDFA_3U,
                new MailMergeJob.Output(business.mailMergeFolder(), "Gruß (alle).pdf", null, false),
                LocalDate.of(2026, 12, 19));
        job.storeIn(business, "Eigene.pdf");
        List<MailMergeJob.RowResult> results = new ArrayList<>();
        while (job.hasNext())
            results.add(job.next());
        job.finish();

        assertTrue(results.stream().allMatch(MailMergeJob.RowResult::made), results.toString());
        Path folder = business.lettersFolder().resolve("2026");
        Path all = business.mailMergeFolder().resolve("Gruß (alle).pdf");
        assertEquals(List.of(folder.resolve("2026-12-19 Beispiel {GmbH} - Frohe Weihnachten.pdf"),
                folder.resolve("2026-12-19 Erika Muster - Frohe Weihnachten.pdf"), all), business.letterFiles());
        // The file with all letters is no letter: the letter list shows the subject of its document information.
        assertNull(LetterFiles.read(all));
        try (PDDocument doc = Loader.loadPDF(all.toFile())) {
            assertEquals("Frohe Weihnachten", doc.getDocumentInformation().getSubject());
        }
        Path file = folder.resolve("2026-12-19 Erika Muster - Frohe Weihnachten.pdf");
        assertTrue(text(file).contains("Sehr geehrte Frau Muster,"), text(file));
        LetterData letter = LetterFiles.read(file);
        assertEquals(LocalDate.of(2026, 12, 19), letter.date);
        assertEquals("Muster", letter.recipient.lastName);
        assertEquals("Chefin", letter.sender.lastName);
        assertEquals("Eigene.pdf", letter.template);
        assertEquals("de", letter.language);
        // Typed with fields of the letter only: kept, as the letter window keeps it.
        assertEquals("{recipient.greeting}", letter.salutation);
        assertEquals("Wir danken {recipient.name} für das Jahr.", letter.body);
        // Printed again from its data, as Edit… does, the letter is the same.
        LetterData beispiel = LetterFiles.read(folder.resolve("2026-12-19 Beispiel {GmbH} - Frohe Weihnachten.pdf"));
        String printed = LetterRenderer.content(beispiel, Locale.GERMAN).values.get("body");
        assertEquals("Wir danken Beispiel {GmbH} für das Jahr.", printed);
    }

    /**
     * The number of embedded TrueType fonts.
     */
    private static int fontFiles(byte[] pdf) throws IOException {
        int n = 0;
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            for (COSObjectKey key : doc.getDocument().getXrefTable().keySet())
                if (doc.getDocument().getObjectFromPool(key).getObject() instanceof COSStream s
                        && s.containsKey(COSName.LENGTH1))
                    ++n;
        }
        return n;
    }

    private static String text(Path pdf) throws IOException {
        try (PDDocument doc = Loader.loadPDF(pdf.toFile())) {
            return new PDFTextStripper().getText(doc);
        }
    }
}
