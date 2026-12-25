import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.options.Option;
import org.gradle.work.DisableCachingByDefault;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeSet;

/**
 * Gradle task: writes the code lists of the program (invoice-code-lists.properties) from the Excel file of the European
 * Commission with the code lists of EN 16931, and tells what has changed. MAINTENANCE.adoc says when to do it.
 */
@DisableCachingByDefault(because = "Run by hand")
public abstract class UpdateCodeLists extends DefaultTask {

    private static final String SOURCE = "https://ec.europa.eu/digital-building-blocks/sites/display/DIGITAL/"
            + "Registry+of+supporting+artefacts+to+implement+EN16931";
    /**
     * The first row with a list in the sheet "Index".
     */
    private static final int FIRST_LIST = 6;
    /**
     * Longer lists only get the number of codes: the help can't show them.
     */
    private static final int MAX_CODES = 260;
    /**
     * This one is too long, too, but the program checks the units: it gets the codes without names.
     */
    private static final String UNITS = "Unit";

    /**
     * Where a sheet has the codes, all counted from 0.
     */
    private record Columns(int firstRow, int code, int name) {
    }

    private static final Columns DEFAULT = new Columns(1, 0, 1);
    /**
     * The sheets that are different. Some have the codes for UBL and those for CII: the program writes CII.
     */
    private static final Map<String, Columns> COLUMNS = Map.of(
            "Country", new Columns(1, 1, 0),
            "Currency", new Columns(1, 1, 0),
            "VAT ID", new Columns(3, 2, 3),
            "VAT CAT", new Columns(2, 2, 3),
            "Time", new Columns(2, 2, 3),
            UNITS, new Columns(1, 1, 2));

    private final DataFormatter formatter = new DataFormatter();
    private File excelFile;

    @Option(option = "file", description = "The Excel file of the European Commission (EN16931 code lists values).")
    public void setExcelFile(String file) {
        excelFile = getProject().file(file);
    }

    /**
     * The file of the program that is written.
     */
    @Internal
    public abstract RegularFileProperty getCodeLists();

    /**
     * The files that name the version of the lists by hand.
     */
    @Internal
    public abstract ConfigurableFileCollection getMentions();

    @TaskAction
    public void update() throws IOException {
        if (excelFile == null || !excelFile.isFile())
            throw new GradleException((excelFile == null ? "The Excel file is missing" : "No file: " + excelFile)
                    + ". Download it from " + SOURCE + " and use --file=<file>");
        Path target = getCodeLists().get().getAsFile().toPath();
        Properties old = new Properties();
        try (Reader r = Files.newBufferedReader(target)) {
            old.load(r);
        }
        List<String> lines = new ArrayList<>();
        LocalDate effective;
        try (InputStream in = Files.newInputStream(excelFile.toPath()); Workbook book = new XSSFWorkbook(in)) {
            Sheet index = sheet(book, "Index");
            effective = date(index, 1, "Effective date");
            lines.addAll(header(date(index, 0, "Publication date"), effective));
            for (int r = FIRST_LIST; !text(index, r, 1).isEmpty(); r++)
                addList(lines, book, text(index, r, 1), text(index, r, 0), text(index, r, 6));
        }
        Properties now = new Properties();
        now.load(new StringReader(String.join("\n", lines)));
        showChanges(old, now);
        Files.writeString(target, String.join(System.lineSeparator(), lines) + System.lineSeparator());
        getLogger().lifecycle("Written: {}, effective {}", target, effective);
        for (File f : getMentions()) {
            String text = Files.readString(f.toPath());
            if (!text.contains(effective.toString()) && !text.contains(effective.format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))))
                getLogger().warn("Still names another version of the lists, please change it: {}", f);
        }
    }

    private static List<String> header(LocalDate published, LocalDate effective) {
        return List.of("# Code lists of EN 16931 (names in English, as published), from the listing of the European Commission:",
                "# \"Full listing of the code lists as used in EN16931\", published " + published + ", effective " + effective + ",",
                "# " + SOURCE,
                "# The codes are maintained by ISO (3166-1, 4217, 6523), UN/ECE (UNTDID, Recommendations 20 and 21),",
                "# IANA (MIME types) and the European Commission (EAS, VATEX).",
                "# <list>.name, <list>.ids (business terms that use the list), <list>.count and, for lists up to " + MAX_CODES + " entries,",
                "# <list>.codes (\"code<TAB>name\" per line). Unit.all: the codes of the long list of units, without names.",
                "# Written by the Gradle task updateCodeLists (buildSrc), see MAINTENANCE.adoc. Don't edit.",
                "");
    }

    private void addList(List<String> lines, Workbook book, String sheetName, String name, String terms) {
        Sheet sheet = sheet(book, sheetName);
        Columns columns = COLUMNS.getOrDefault(sheetName, DEFAULT);
        Map<String, String> codes = new LinkedHashMap<>();
        for (int r = columns.firstRow; r <= sheet.getLastRowNum(); r++) {
            String code = text(sheet, r, columns.code);
            if (code.isEmpty())
                continue;
            // A name in the place of a code: the columns of the sheet have changed.
            if (!code.matches("[\\w./+-]+") || codes.put(code, text(sheet, r, columns.name)) != null)
                throw new GradleException("Sheet \"" + sheetName + "\", row " + (r + 1) + ": \"" + code
                        + "\" is no code or occurs twice. If the sheet has changed, adapt UpdateCodeLists.COLUMNS.");
        }
        if (codes.isEmpty() || !terms.matches("BT-[\\d-]+(, *BT-[\\d-]+)*"))
            throw new GradleException("Sheet \"" + sheetName + "\": " + codes.size() + " codes for \"" + terms + "\"");
        String key = sheetName.replace(' ', '_');
        lines.add(key + ".name=" + escape(name));
        lines.add(key + ".ids=" + terms.replace(" ", ""));
        lines.add(key + ".count=" + codes.size());
        if (sheetName.equals(UNITS)) {
            lines.add(key + ".all=" + String.join(" ", new TreeSet<>(codes.keySet())));
        } else if (codes.size() <= MAX_CODES) {
            List<String> entries = new ArrayList<>();
            codes.forEach((code, n) -> entries.add(escape(code) + (n.isEmpty() ? "" : "\\t" + escape(n))));
            lines.add(key + ".codes=" + String.join("\\n", entries));
        }
    }

    private static String escape(String text) {
        return text.replace("\\", "\\\\");
    }

    /**
     * Tells for each list which codes are new, gone or have another name.
     */
    private void showChanges(Properties old, Properties now) {
        TreeSet<String> keys = new TreeSet<>(old.stringPropertyNames());
        keys.addAll(now.stringPropertyNames());
        boolean changed = false;
        for (String key : keys) {
            String before = old.getProperty(key), after = now.getProperty(key);
            if (after != null && after.equals(before))
                continue;
            changed = true;
            String list = key.substring(0, key.lastIndexOf('.'));
            if (key.endsWith(".name") && (before == null || after == null)) {
                getLogger().warn("{}: {}", list, before == null ? "new list" : "the list is gone, does the program need it?");
            } else if (before != null && after != null && (key.endsWith(".codes") || key.endsWith(".all"))) {
                Map<String, String> a = codes(before), b = codes(after);
                List<String> added = new ArrayList<>(b.keySet()), removed = new ArrayList<>(a.keySet()), renamed = new ArrayList<>();
                added.removeAll(a.keySet());
                removed.removeAll(b.keySet());
                b.forEach((code, name) -> {
                    if (a.containsKey(code) && !a.get(code).equals(name))
                        renamed.add(code);
                });
                getLogger().lifecycle("{}: added {}, removed {}, other name {}", list, added, removed, renamed);
            } else if (!key.endsWith(".codes") && !key.endsWith(".all")) {
                getLogger().lifecycle("{}: {} -> {}", key, before, after);
            }
        }
        if (!changed)
            getLogger().lifecycle("The codes are the same as before.");
    }

    /**
     * The codes with their names of a value, with a code in each line or, without names, separated by blanks.
     */
    private static Map<String, String> codes(String value) {
        Map<String, String> result = new LinkedHashMap<>();
        for (String entry : value.contains("\t") || value.contains("\n") ? value.split("\n") : value.split(" ")) {
            String[] parts = entry.split("\t", 2);
            result.put(parts[0], parts.length > 1 ? parts[1] : "");
        }
        return result;
    }

    private static Sheet sheet(Workbook book, String name) {
        Sheet sheet = book.getSheet(name);
        if (sheet == null)
            throw new GradleException("The Excel file has no sheet \"" + name + "\". Is it the right one?");
        return sheet;
    }

    private LocalDate date(Sheet index, int row, String label) {
        if (!text(index, row, 0).equals(label))
            throw new GradleException("Sheet \"Index\", row " + (row + 1) + ": \"" + label + "\" expected");
        return index.getRow(row).getCell(1).getLocalDateTimeCellValue().toLocalDate();
    }

    /**
     * The text of a cell on one line, empty if there is none.
     */
    private String text(Sheet sheet, int row, int column) {
        Row r = sheet.getRow(row);
        Cell cell = r == null ? null : r.getCell(column);
        return cell == null ? "" : formatter.formatCellValue(cell).replaceAll("[\\s\\u00a0]+", " ").trim();
    }
}
