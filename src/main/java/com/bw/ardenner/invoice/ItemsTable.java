package com.bw.ardenner.invoice;

import com.bw.ardenner.I18n;
import com.bw.ardenner.template.FlowBlock;
import com.bw.ardenner.template.FlowContext;
import com.bw.ardenner.template.FlowUnit;
import com.bw.ardenner.template.model.Layout;
import com.bw.ardenner.template.model.TableStyle;
import org.apache.pdfbox.pdmodel.font.PDFont;

import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * The table of the items of an invoice in the body: the header (if its label is shown) and one unit per row. The
 * columns and their look are those of the layout ({@link Layout#columns}, {@link Layout#tableStyle}); by default all
 * columns, the unit and the VAT rate belong on an invoice (§ 14 UStG).
 */
public final class ItemsTable implements FlowBlock {

    /**
     * The columns, in the order they have if the layout doesn't choose them.
     */
    public enum Column {
        POS("pos"), NAME("name"), QUANTITY("quantity"), UNIT("unit"), PRICE("price"), VAT_PERCENT("vatPercent"),
        TOTAL("total");

        /**
         * The id in {@link Layout#columns}.
         */
        public final String id;

        Column(String id) {
            this.id = id;
        }

        /**
         * The column of an id, null if there is none.
         */
        public static Column of(String id) {
            for (Column c : values())
                if (c.id.equals(id))
                    return c;
            return null;
        }
    }

    /**
     * Vertical padding of a row (sum of above and below) in mm.
     */
    static final double ROW_PADDING = 1.6;

    /**
     * Horizontal space between two columns in mm.
     */
    static final double COLUMN_GAP = 2;

    /**
     * The widths of the columns in mm; the description takes the rest.
     */
    public static final Map<Column, Double> COLUMN_WIDTHS = new EnumMap<>(Map.of(
            Column.POS, 10.0,
            Column.QUANTITY, 16.0,
            Column.UNIT, 20.0,
            Column.PRICE, 24.0,
            Column.VAT_PERCENT, 14.0,
            Column.TOTAL, 26.0));

    /**
     * The minimum width of the description column in mm.
     */
    static final double MIN_NAME_WIDTH = 30;

    /**
     * The rows, the cells by column. A missing cell is empty.
     */
    final List<Map<Column, String>> rows = new ArrayList<>();

    /**
     * Adds a row.
     *
     * @param cells The cells in the order of {@link Column}: pos, name, quantity, unit, price, vatPercent, total.
     */
    public void addRow(String... cells) {
        Map<Column, String> row = new EnumMap<>(Column.class);
        Column[] columns = Column.values();
        for (int i = 0; i < cells.length && i < columns.length; ++i)
            if (cells[i] != null)
                row.put(columns[i], cells[i]);
        rows.add(row);
    }

    /**
     * The rows, the cells by column.
     */
    public List<Map<Column, String>> rows() {
        return rows;
    }

    @Override
    public boolean isEmpty() {
        return rows.isEmpty();
    }

    /**
     * The columns of a layout. Ids that are no column are left out, {@link InvoiceDocument} reports them.
     */
    static List<Column> columns(Layout layout) {
        if (layout.columns.isEmpty())
            return List.of(Column.values());
        List<Column> columns = new ArrayList<>();
        for (String id : layout.columns) {
            Column col = Column.of(id);
            if (col != null)
                columns.add(col);
        }
        return columns;
    }

    /**
     * Whether a column is right-aligned (the numbers).
     */
    private static boolean rightAligned(Column c) {
        return c != Column.POS && c != Column.NAME && c != Column.UNIT;
    }

    @Override
    public void build(FlowContext c) throws IOException {
        List<Column> columns = columns(c.layout);
        float width = c.width;
        float size = c.size;
        float lh = FlowContext.lineHeight(size);
        float pad = FlowContext.pt(ROW_PADDING);
        float gap = FlowContext.pt(COLUMN_GAP);
        PDFont font = c.font(false);
        PDFont bold = c.font(true);
        TableStyle style = c.layout.tableStyle;
        float overhang = FlowContext.pt(style.overhang);
        double scale = style.columnScale;
        // The columns: x and width; the description takes what the others leave.
        float fixed = 0;
        for (Column col : columns)
            if (col != Column.NAME)
                fixed += FlowContext.pt(COLUMN_WIDTHS.get(col) * scale);
        float nameWidth = columns.contains(Column.NAME) ? width - fixed : 0;
        // Per column: x, width, and the space at its left: a left-aligned column behind a right-aligned one keeps
        // the gap at its left (e.g. the unit behind the quantity).
        Map<Column, float[]> geometry = new EnumMap<>(Column.class);
        float x = 0;
        Column previous = null;
        for (Column col : columns) {
            float w = col == Column.NAME ? nameWidth : FlowContext.pt(COLUMN_WIDTHS.get(col) * scale);
            float left = previous != null && rightAligned(previous) && !rightAligned(col) ? gap : 0;
            geometry.put(col, new float[]{x, w, left});
            x += w;
            previous = col;
        }
        boolean tooNarrow = nameWidth < FlowContext.pt(MIN_NAME_WIDTH * scale) - FlowContext.TOLERANCE
                && columns.contains(Column.NAME) || x > width + FlowContext.TOLERANCE;

        FlowUnit header = null;
        if (c.layout.tableHeader && c.labelShown) {
            header = c.add();
            float baseline = pad / 2 + FlowContext.ascent(bold, size);
            for (Column col : columns) {
                String text = c.printable(header, bold, I18n.t(c.language, "print.column." + col.id));
                cell(header, bold, size, col, geometry.get(col), baseline, text, true);
            }
            header.setHeight(lh + pad);
            header.setBackground(style.headerBackground, -overhang, width + overhang);
            header.rule(-overhang, width + overhang, header.height(), style.headerLine, 0f);
            if (tooNarrow)
                header.error("template.fit.tableTooNarrow");
            tooNarrow = false;
        }
        boolean first = true;
        for (int index = 0; index < rows.size(); ++index) {
            Map<Column, String> row = rows.get(index);
            FlowUnit u = c.add();
            if (tooNarrow)
                u.error("template.fit.tableTooNarrow");
            tooNarrow = false;
            int lines = 1;
            float baseline = pad / 2 + FlowContext.ascent(font, size);
            for (Column col : columns) {
                float[] g = geometry.get(col);
                String text = c.printable(u, font, row.getOrDefault(col, ""));
                if (col == Column.NAME || col == Column.UNIT) {
                    // Texts wrap; numbers that are too long for their column are printed smaller.
                    List<String> wrapped = FlowContext.wrap(font, size, text, Math.max(1, g[1] - gap - g[2]));
                    for (int k = 0; k < wrapped.size(); ++k)
                        u.text(font, size, g[0] + g[2], baseline + k * lh, wrapped.get(k), false);
                    lines = Math.max(lines, wrapped.size());
                } else {
                    text = text.replace('\n', ' ');
                    float cellSize = FlowContext.lineSize(font, size, text,
                            g[1] - gap - g[2] + FlowContext.TOLERANCE);
                    if (cellSize == 0) {
                        u.error("template.fit.tooWide");
                        cellSize = size;
                    }
                    cell(u, font, cellSize, col, g, baseline, text, false);
                }
            }
            u.setHeight(lines * lh + pad);
            if (!style.alternate || index % 2 == 1)
                u.setBackground(style.rowBackground, -overhang, width + overhang);
            if (index == rows.size() - 1 && style.endLine > 0)
                u.rule(-overhang, width + overhang, u.height(), style.endLine, 0f);
            else
                u.rule(-overhang, width + overhang, u.height(), style.rowLine, 0.7f);
            u.setHeader(header);
            u.setKeepWithPrevious(first && header != null);
            first = false;
        }
    }

    private static void cell(FlowUnit u, PDFont font, float size, Column c, float[] g, float baseline,
                             String text, boolean label) throws IOException {
        if (text.isEmpty())
            return;
        float w = FlowContext.width(font, size, text);
        // Right-aligned columns keep the gap at their left, the others at their right (and at their left behind a
        // right-aligned column).
        float x = rightAligned(c) ? g[0] + g[1] - w : g[0] + g[2];
        u.text(font, size, x, baseline, text, label);
    }
}
