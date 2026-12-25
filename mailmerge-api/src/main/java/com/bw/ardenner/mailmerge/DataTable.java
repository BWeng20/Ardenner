package com.bw.ardenner.mailmerge;

import java.util.List;

/**
 * The content of a data file: the names of the columns and the rows.
 *
 * @param columns The names of the columns, unique and not empty, e.g. the headers of a CSV file.
 * @param rows    The rows, each with one cell per column. A cell is a {@link String}, a {@link java.math.BigDecimal}, a
 *                {@link java.time.LocalDate} or null for none. A CSV file only has texts; a spreadsheet can give
 *                numbers and dates.
 */
public record DataTable(List<String> columns, List<List<Object>> rows) {
}
