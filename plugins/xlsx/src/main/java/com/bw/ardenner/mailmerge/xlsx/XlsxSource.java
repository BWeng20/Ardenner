package com.bw.ardenner.mailmerge.xlsx;

import com.bw.ardenner.mailmerge.DataSource;
import com.bw.ardenner.mailmerge.DataTable;
import org.apache.poi.EncryptedDocumentException;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.math.MathContext;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Excel files (XLSX, XLSM and the old XLS), read with Apache POI. One sheet is read. The names of the columns are in
 * the row the user chose, or found ({@link #HEADER_AUTO}): the first row with more than one filled cell, so a title
 * above the table (often merged over the columns) is skipped. Rows above the names are not read. A cell is read as
 * Excel shows its value:
 * <ul>
 * <li>a date ({@link java.time.LocalDate}, the time of day is dropped),</li>
 * <li>a number ({@link BigDecimal}) with at least the decimals of its format, so 12.5 in the format 0.00 is 12.50;
 * a number with leading zeros in its format, like a postcode 01234, is a text,</li>
 * <li>a text; a formula gives its last calculated value.</li>
 * </ul>
 * The source is a plugin: it uses nothing of the program but the interface, its texts are its own.
 */
public final class XlsxSource implements DataSource {

    public static final String SHEET = "sheet";
    public static final String HEADER = "header";
    public static final String HEADER_AUTO = "auto";

    /**
     * The rows the names of the columns can be chosen from, counted as Excel shows them.
     */
    private static final int HEADER_ROWS = 20;

    /**
     * The largest file that is read: Excel files are read into memory.
     */
    private static final long MAX_BYTES = 100L * 1024 * 1024;

    /**
     * Excel computes with 15 significant digits: 0.1 + 0.2 is 0.3, not 0.30000000000000004.
     */
    private static final MathContext EXCEL = new MathContext(15);

    private static final Pattern DECIMALS = Pattern.compile("\\.([0#?]+)");

    /**
     * The language of the messages of {@link #read}: that of the last {@link #options}.
     */
    private Locale language = Locale.getDefault();

    @Override
    public String id() {
        return "xlsx";
    }

    @Override
    public String name(Locale language) {
        return text(language, "name");
    }

    @Override
    public List<String> extensions() {
        return List.of("xlsx", "xlsm", "xls");
    }

    @Override
    public List<Option> options(Path file, Locale language) throws IOException {
        this.language = language;
        try (Workbook workbook = open(file)) {
            List<Choice> sheets = new ArrayList<>();
            for (int i = 0; i < workbook.getNumberOfSheets(); ++i)
                sheets.add(new Choice(String.valueOf(i), workbook.getSheetName(i)));
            List<Choice> headers = new ArrayList<>();
            headers.add(new Choice(HEADER_AUTO, text(language, "header.auto")));
            for (int r = 1; r <= HEADER_ROWS; ++r)
                headers.add(new Choice(String.valueOf(r), text(language, "header.row", r)));
            return List.of(new Option(SHEET, text(language, "sheet"), sheets,
                            String.valueOf(workbook.getActiveSheetIndex())),
                    new Option(HEADER, text(language, "header"), headers, HEADER_AUTO));
        }
    }

    @Override
    public DataTable read(Path file, Map<String, String> options) throws IOException {
        try (Workbook workbook = open(file)) {
            int index = workbook.getActiveSheetIndex();
            String chosen = options.get(SHEET);
            if (chosen != null && chosen.matches("\\d+") && Integer.parseInt(chosen) < workbook.getNumberOfSheets())
                index = Integer.parseInt(chosen);
            Sheet sheet = workbook.getSheetAt(index);
            DataFormatter formatter = new DataFormatter(Locale.ROOT);
            // The rows that aren't empty, with their number as Excel shows it.
            List<List<Object>> all = new ArrayList<>();
            List<Integer> numbers = new ArrayList<>();
            for (Row row : sheet) {
                List<Object> cells = new ArrayList<>();
                boolean any = false;
                for (int c = 0; c < Math.max(0, row.getLastCellNum()); ++c) {
                    Object value = value(row.getCell(c), formatter);
                    cells.add(value);
                    any |= value != null;
                }
                if (any) {
                    all.add(cells);
                    numbers.add(row.getRowNum() + 1);
                }
            }
            if (all.isEmpty())
                throw new IOException(text(language, "empty", sheet.getSheetName()));
            int first = headerRow(all, numbers, options.getOrDefault(HEADER, HEADER_AUTO));
            if (first < 0)
                throw new IOException(text(language, "header.empty", options.get(HEADER), sheet.getSheetName()));
            List<String> header = new ArrayList<>();
            for (Object v : all.get(first))
                header.add(v == null ? "" : v.toString());
            List<List<Object>> rows = new ArrayList<>(all.subList(first + 1, all.size()));
            int width = header.size();
            for (List<Object> r : rows)
                width = Math.max(width, r.size());
            List<String> columns = columns(header, width);
            for (List<Object> r : rows)
                while (r.size() < width)
                    r.add(null);
            return new DataTable(columns, rows);
        }
    }

    /**
     * The index in the rows of the one with the names of the columns.
     *
     * @param numbers The numbers of the rows as Excel shows them.
     * @param chosen  {@link #HEADER_AUTO} or the number of a row.
     * @return -1 if the chosen row is empty.
     */
    private static int headerRow(List<List<Object>> rows, List<Integer> numbers, String chosen) {
        if (chosen.matches("\\d+"))
            return numbers.indexOf(Integer.parseInt(chosen));
        for (int i = 0; i < rows.size() && i < HEADER_ROWS; ++i) {
            int filled = 0;
            for (Object v : rows.get(i))
                if (v != null)
                    ++filled;
            if (filled > 1)
                return i;
        }
        // A table of one column.
        return 0;
    }

    private Workbook open(Path file) throws IOException {
        if (Files.size(file) > MAX_BYTES)
            throw new IOException(text(language, "tooLarge", MAX_BYTES / 1024 / 1024));
        try {
            return WorkbookFactory.create(file.toFile(), null, true);
        } catch (EncryptedDocumentException e) {
            throw new IOException(text(language, "encrypted"), e);
        } catch (IOException | RuntimeException e) {
            throw new IOException(text(language, "unreadable", e.getMessage()), e);
        }
    }

    /**
     * The names of the columns: an empty one gets its number, a name used twice a number after it.
     */
    private List<String> columns(List<String> header, int width) {
        List<String> columns = new ArrayList<>();
        Set<String> used = new HashSet<>();
        for (int i = 0; i < width; ++i) {
            String name = i < header.size() ? header.get(i).replaceAll("\\s+", " ").strip() : "";
            if (name.isEmpty())
                name = text(language, "column", i + 1);
            String unique = name;
            for (int n = 2; !used.add(unique.toLowerCase(Locale.ROOT)); ++n)
                unique = name + " (" + n + ")";
            columns.add(unique);
        }
        return columns;
    }

    /**
     * The value of a cell, see the class; null if it is empty or an error.
     */
    static Object value(Cell cell, DataFormatter formatter) {
        if (cell == null)
            return null;
        CellType type = cell.getCellType() == CellType.FORMULA ? cell.getCachedFormulaResultType() : cell.getCellType();
        return switch (type) {
            case STRING -> {
                String s = cell.getStringCellValue().strip();
                yield s.isEmpty() ? null : s;
            }
            case NUMERIC -> {
                if (DateUtil.isCellDateFormatted(cell))
                    yield cell.getLocalDateTimeCellValue().toLocalDate();
                double d = cell.getNumericCellValue();
                String shown = formatter.formatCellValue(cell);
                // A postcode or a customer number with leading zeros.
                if (d >= 1 && shown.matches("0\\d+"))
                    yield shown;
                yield number(d, cell.getCellStyle().getDataFormatString());
            }
            case BOOLEAN -> String.valueOf(cell.getBooleanCellValue());
            default -> null;
        };
    }

    /**
     * A number with at least the decimals of the format of its cell, e.g. 12.50 for 12.5 in the format #,##0.00.
     */
    static BigDecimal number(double d, String format) {
        BigDecimal value = new BigDecimal(d, EXCEL).stripTrailingZeros();
        if (value.scale() < 0)
            value = value.setScale(0);
        // The format of positive numbers: the part before the first semicolon.
        String positive = format == null ? "" : format.split(";", 2)[0].replaceAll("\"[^\"]*\"", "");
        Matcher m = DECIMALS.matcher(positive);
        if (m.find() && m.group(1).length() > value.scale())
            value = value.setScale(m.group(1).length());
        return value;
    }

    /**
     * A text of the plugin in German or English. Apostrophes are written as usual in it, once. Read with {@link Class#getResourceAsStream}, not as a
     * {@link java.util.ResourceBundle}: that keeps the jar open, and the program couldn't delete it when the plugin
     * is removed (Windows).
     */
    private static String text(Locale language, String key, Object... args) {
        String file = "de".equals(language.getLanguage()) ? "messages_de.properties" : "messages.properties";
        Properties texts = new Properties();
        try (InputStream in = XlsxSource.class.getResourceAsStream(file)) {
            texts.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException e) {
            return key;
        }
        String pattern = texts.getProperty(key, key);
        return args.length == 0 ? pattern : new MessageFormat(pattern.replace("'", "''"), language).format(args);
    }
}
