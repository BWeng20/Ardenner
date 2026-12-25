package com.bw.ardenner.mailmerge;

import com.bw.ardenner.Errors;
import com.bw.ardenner.I18n;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * CSV files, as Excel and LibreOffice write them: "CSV UTF-8" and the CSV of a German Excel (Windows-1252, separated by
 * semicolons). The first line has the names of the columns. A value in quotes may contain the separator, line breaks
 * and quotes (doubled). All values are texts.
 */
public final class CsvSource implements DataSource {

    public static final String ENCODING = "encoding", SEPARATOR = "separator";

    private static final String UTF8 = "UTF-8", WINDOWS = "windows-1252";

    /**
     * The largest file that is read.
     */
    private static final long MAX_BYTES = 100L * 1024 * 1024;

    private static final byte[] BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

    @Override
    public String id() {
        return "csv";
    }

    @Override
    public String name(Locale language) {
        return I18n.t(language, "mailmerge.csv");
    }

    @Override
    public List<String> extensions() {
        return List.of("csv", "txt", "tsv");
    }

    @Override
    public List<Option> options(Path file, Locale language) throws IOException {
        byte[] bytes = bytes(file);
        String encoding = encoding(bytes);
        String text = decode(bytes, encoding);
        return List.of(
                new Option(ENCODING, I18n.t(language, "mailmerge.csv.encoding"),
                        List.of(new Choice(UTF8, "UTF-8"), new Choice(WINDOWS, "Windows (ANSI)")), encoding),
                new Option(SEPARATOR, I18n.t(language, "mailmerge.csv.separator"),
                        List.of(new Choice(";", I18n.t(language, "mailmerge.csv.semicolon")),
                                new Choice(",", I18n.t(language, "mailmerge.csv.comma")),
                                new Choice("\t", I18n.t(language, "mailmerge.csv.tab"))),
                        String.valueOf(separator(text))));
    }

    @Override
    public DataTable read(Path file, Map<String, String> options) throws IOException {
        byte[] bytes = bytes(file);
        String encoding = options.getOrDefault(ENCODING, encoding(bytes));
        String text = decode(bytes, encoding);
        String separator = options.get(SEPARATOR);
        List<List<String>> records = parse(text, separator == null || separator.length() != 1
                ? separator(text) : separator.charAt(0));
        if (records.isEmpty())
            throw new IOException(I18n.t("mailmerge.csv.empty", file.getFileName()));
        List<String> header = records.get(0);
        int width = 0;
        for (List<String> r : records)
            width = Math.max(width, r.size());
        List<String> columns = new ArrayList<>();
        Set<String> names = new HashSet<>();
        for (int i = 0; i < width; ++i) {
            String name = i < header.size() ? header.get(i).replaceAll("\\s+", " ").strip() : "";
            if (name.isEmpty())
                name = I18n.t("mailmerge.column", i + 1);
            String unique = name;
            for (int n = 2; !names.add(unique.toLowerCase(Locale.ROOT)); ++n)
                unique = name + " (" + n + ")";
            columns.add(unique);
        }
        List<List<Object>> rows = new ArrayList<>();
        for (List<String> r : records.subList(1, records.size())) {
            if (r.stream().allMatch(String::isBlank))
                continue;
            List<Object> row = new ArrayList<>();
            for (int i = 0; i < width; ++i)
                row.add(i < r.size() && !r.get(i).isEmpty() ? r.get(i) : null);
            rows.add(row);
        }
        return new DataTable(List.copyOf(columns), rows);
    }

    private static byte[] bytes(Path file) throws IOException {
        if (Files.size(file) > MAX_BYTES)
            throw new IOException(I18n.t("mailmerge.csv.tooLarge", file.getFileName(), MAX_BYTES / (1024 * 1024)));
        return Files.readAllBytes(file);
    }

    /**
     * UTF-8 if the file starts with its mark or is valid UTF-8, else Windows-1252.
     */
    static String encoding(byte[] bytes) {
        if (startsWithBom(bytes))
            return UTF8;
        try {
            StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes));
            return UTF8;
        } catch (CharacterCodingException e) {
            return WINDOWS;
        }
    }

    private static boolean startsWithBom(byte[] bytes) {
        return bytes.length >= 3 && bytes[0] == BOM[0] && bytes[1] == BOM[1] && bytes[2] == BOM[2];
    }

    private static String decode(byte[] bytes, String encoding) throws IOException {
        int start = UTF8.equals(encoding) && startsWithBom(bytes) ? 3 : 0;
        try {
            return new String(bytes, start, bytes.length - start, Charset.forName(encoding));
        } catch (IllegalArgumentException e) {
            throw new IOException(Errors.reason(e), e);
        }
    }

    /**
     * The separator that is most often in the first line, outside of quotes. Semicolon if there is none.
     */
    static char separator(String text) {
        int semicolons = 0, commas = 0, tabs = 0;
        boolean quoted = false;
        for (int i = 0; i < text.length(); ++i) {
            char c = text.charAt(i);
            if (c == '"')
                quoted = !quoted;
            else if (!quoted && (c == '\n' || c == '\r'))
                break;
            else if (!quoted && c == ';')
                ++semicolons;
            else if (!quoted && c == ',')
                ++commas;
            else if (!quoted && c == '\t')
                ++tabs;
        }
        if (tabs > semicolons && tabs > commas)
            return '\t';
        return commas > semicolons ? ',' : ';';
    }

    /**
     * The records of the text: line breaks \n, \r\n or \r; quotes as in RFC 4180.
     *
     * @throws IOException If a quote is not closed.
     */
    static List<List<String>> parse(String text, char separator) throws IOException {
        List<List<String>> records = new ArrayList<>();
        List<String> record = new ArrayList<>();
        StringBuilder value = new StringBuilder();
        boolean quoted = false;
        int line = 1, quoteLine = 0;
        int n = text.length();
        for (int i = 0; i < n; ++i) {
            char c = text.charAt(i);
            if (quoted) {
                if (c == '"' && i + 1 < n && text.charAt(i + 1) == '"') {
                    value.append('"');
                    ++i;
                } else if (c == '"') {
                    quoted = false;
                } else {
                    if (c == '\n' || (c == '\r' && (i + 1 >= n || text.charAt(i + 1) != '\n')))
                        ++line;
                    // Line breaks in a value become \n.
                    if (c == '\r') {
                        value.append('\n');
                        if (i + 1 < n && text.charAt(i + 1) == '\n')
                            ++i;
                    } else {
                        value.append(c);
                    }
                }
            } else if (c == '"' && value.toString().isBlank()) {
                quoted = true;
                quoteLine = line;
                value.setLength(0);
            } else if (c == separator) {
                record.add(value.toString().strip());
                value.setLength(0);
            } else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < n && text.charAt(i + 1) == '\n')
                    ++i;
                ++line;
                record.add(value.toString().strip());
                value.setLength(0);
                records.add(record);
                record = new ArrayList<>();
            } else {
                value.append(c);
            }
        }
        if (quoted)
            throw new IOException(I18n.t("mailmerge.csv.quote", quoteLine));
        if (!value.isEmpty() || !record.isEmpty()) {
            record.add(value.toString().strip());
            records.add(record);
        }
        return records;
    }
}
