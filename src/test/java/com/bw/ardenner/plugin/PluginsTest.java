package com.bw.ardenner.plugin;

import com.bw.ardenner.BuildVersion;
import com.bw.ardenner.DocumentTypes;
import com.bw.ardenner.PdfStandardProfile;
import com.bw.ardenner.mailmerge.DataSource;
import com.bw.ardenner.mailmerge.DataTable;
import com.bw.ardenner.mailmerge.MailMerge;
import com.bw.ardenner.mailmerge.MailMergeJob;
import com.bw.ardenner.template.BlankTemplate;
import com.bw.ardenner.template.model.DataField;
import com.bw.ardenner.template.model.Element;
import com.bw.ardenner.template.model.FieldDef;
import com.bw.ardenner.template.model.Layout;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The bundled Excel plugin from end to end: installed from a repository in a folder, loaded with its own class
 * loader, an Excel file read and printed, removed again. A changed library is refused.
 */
class PluginsTest {

    private static final Plugins.Progress NONE = new Plugins.Progress() {
        @Override
        public void done(long bytes) {
        }

        @Override
        public boolean canceled() {
            return false;
        }
    };

    @Test
    void excelPluginIsInstalledLoadedAndRemoved(@TempDir Path dir) throws Exception {
        PluginDescriptor d = Plugins.bundled().stream().filter(p -> p.id().equals("xlsx")).findFirst().orElseThrow();
        assertTrue(d.compatible(BuildVersion.VERSION), d.app());
        assertTrue(d.extensions().contains("xlsx"));
        assertFalse(d.libraries().isEmpty());
        // Each library with the license of its POM; the same license, named in different ways, is one.
        assertTrue(d.libraries().stream().allMatch(l -> l.license() != null && !l.license().name().isBlank()));
        assertEquals(List.of("BSD License", "Apache License, Version 2.0"), d.licenseNames());
        assertTrue(PluginDescriptor.inRange("1.9.1", "[1.0,2)"));
        assertFalse(PluginDescriptor.inRange("2.0", "[1.0,2)"));
        assertFalse(PluginDescriptor.inRange("0.9", "[1.0,2)"));

        // A repository in a folder, with the jars of the libraries from the class path of the test.
        Path repository = dir.resolve("repository");
        for (PluginDescriptor.Artifact a : d.libraries()) {
            Path target = repository.resolve(a.path());
            Files.createDirectories(target.getParent());
            Files.copy(onClassPath(a), target);
        }
        Plugins plugins = new Plugins(dir.resolve("plugins"));
        plugins.install(d, repository.toUri().toString(), NONE);
        assertTrue(plugins.installed("xlsx"));
        assertEquals(0, plugins.downloadSize(d), "all files are there");

        // An older build of the plugin is installed: it is updated from the program before it is loaded.
        Path installed = dir.resolve("plugins/xlsx/plugin.json");
        Files.writeString(installed, Files.readString(installed).replace(d.plugin().sha256(), "0".repeat(64)));
        assertTrue(plugins.outdated(d));

        List<String> problems = new ArrayList<>();
        List<DataSource> sources = plugins.sources(problems);
        assertTrue(problems.isEmpty(), problems.toString());
        assertFalse(plugins.outdated(d), "updated");
        assertEquals(1, sources.size());
        DataSource excel = sources.get(0);
        assertTrue(excel.getClass().getClassLoader() instanceof PluginClassLoader, "loaded as a plugin");

        Path file = dir.resolve("Mitglieder.xlsx");
        writeWorkbook(file);
        List<DataSource.Option> options = excel.options(file, Locale.GERMAN);
        assertEquals("Mitglieder", options.get(0).choices().get(0).label());
        assertEquals("auto", options.get(1).value());
        DataTable table = excel.read(file, Map.of());
        assertEquals(List.of("Name", "Betrag", "Fällig am", "PLZ", "Summe"), table.columns(),
                "the title above the table is skipped");
        List<Object> row = table.rows().get(0);
        assertEquals(new BigDecimal("12.50"), row.get(1), "the decimals of the format");
        assertEquals(LocalDate.of(2027, 1, 31), row.get(2));
        assertEquals("01234", row.get(3), "a postcode keeps its leading zero");
        assertEquals(new BigDecimal("0.3"), row.get(4), "the value of the formula, as Excel shows it");

        Layout layout = DocumentTypes.GENERAL.layout("plain");
        layout.data.add(new DataField("Name", FieldDef.Format.TEXT));
        layout.data.add(new DataField("Betrag", FieldDef.Format.AMOUNT));
        layout.data.add(new DataField("Fällig am", FieldDef.Format.DATE));
        Element text = new Element();
        text.type = Element.Type.TEXT;
        text.template = true;
        text.text.put("", "{data.Name}: {data.Betrag:#,##0.00} € bis {data.Fällig am:d. MMMM yyyy}");
        layout.parts.add(text);
        Map<String, Integer> assignment = MailMerge.assign(layout, MailMerge.fields(layout), table.columns());
        Path out = Files.createDirectories(dir.resolve("out"));
        MailMergeJob job = new MailMergeJob(BlankTemplate.letterhead(), layout, "Beitrag", table, List.of(0),
                assignment, Map.of(), null, MailMerge.Numbers.GERMAN, Locale.GERMAN, PdfStandardProfile.PDFA_3U,
                new MailMergeJob.Output(out, null, "Beitrag {data.Name}", false), LocalDate.of(2026, 12, 19));
        MailMergeJob.RowResult result = job.next();
        job.finish();
        assertTrue(result.made(), result.errors().toString());
        try (PDDocument doc = Loader.loadPDF(out.resolve("Beitrag Müller.pdf").toFile())) {
            String printed = new PDFTextStripper().getText(doc);
            assertTrue(printed.contains("Müller: 12,50 € bis 31. Januar 2027"), printed);
        }

        // Its descriptor can't be read: nothing is cleaned up, its files would look unused. So it is repaired from them.
        Files.writeString(installed, "damaged");
        plugins.cleanUp();
        assertEquals(0, plugins.downloadSize(d), "all files are still there");
        assertEquals(1, plugins.sources(problems).size());
        assertTrue(problems.isEmpty(), problems.toString());

        // Removed while its class loader is open: it is closed first, else Windows keeps the jars.
        plugins.remove("xlsx");
        assertFalse(plugins.installed("xlsx"));
        try (var rest = Files.walk(dir.resolve("plugins"))) {
            assertTrue(rest.noneMatch(Files::isRegularFile), "no file of the plugin is left");
        }

        // A changed library is not installed.
        PluginDescriptor.Artifact first = d.libraries().get(0);
        byte[] bytes = Files.readAllBytes(repository.resolve(first.path()));
        bytes[bytes.length / 2] ^= 1;
        Files.write(repository.resolve(first.path()), bytes);
        Plugins other = new Plugins(dir.resolve("other"));
        IOException e = assertThrows(IOException.class,
                () -> other.install(d, repository.toUri().toString(), NONE));
        assertTrue(e.getMessage().contains(first.toString()), e.getMessage());
        assertFalse(other.installed("xlsx"));
        assertFalse(Files.exists(dir.resolve("other/repository").resolve(first.path())), "the wrong file is deleted");
    }

    /**
     * The jar of a library on the class path of the test, by its file name.
     */
    private static Path onClassPath(PluginDescriptor.Artifact a) {
        String name = a.path().substring(a.path().lastIndexOf('/') + 1);
        for (String entry : System.getProperty("java.class.path").split(File.pathSeparator))
            if (Path.of(entry).getFileName().toString().equals(name))
                return Path.of(entry);
        throw new IllegalStateException(name + " is not on the class path");
    }

    private static void writeWorkbook(Path file) throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook(); OutputStream os = Files.newOutputStream(file)) {
            Sheet sheet = workbook.createSheet("Mitglieder");
            // A title merged over the columns, then an empty row, as in many exports.
            sheet.createRow(0).createCell(0).setCellValue("Mitglieder 2027");
            sheet.addMergedRegion(new org.apache.poi.ss.util.CellRangeAddress(0, 0, 0, 4));
            Row header = sheet.createRow(2);
            String[] names = {"Name", "Betrag", "Fällig am", "PLZ", "Summe"};
            for (int i = 0; i < names.length; ++i)
                header.createCell(i).setCellValue(names[i]);
            Row row = sheet.createRow(3);
            row.createCell(0).setCellValue("Müller");
            CellStyle money = workbook.createCellStyle();
            money.setDataFormat(workbook.createDataFormat().getFormat("#,##0.00"));
            row.createCell(1).setCellValue(12.5);
            row.getCell(1).setCellStyle(money);
            CellStyle date = workbook.createCellStyle();
            date.setDataFormat(workbook.createDataFormat().getFormat("dd.mm.yyyy"));
            row.createCell(2).setCellValue(LocalDate.of(2027, 1, 31));
            row.getCell(2).setCellStyle(date);
            CellStyle zip = workbook.createCellStyle();
            zip.setDataFormat(workbook.createDataFormat().getFormat("00000"));
            row.createCell(3).setCellValue(1234);
            row.getCell(3).setCellStyle(zip);
            row.createCell(4).setCellFormula("0.1+0.2");
            workbook.getCreationHelper().createFormulaEvaluator().evaluateAll();
            workbook.write(os);
        }
    }
}
