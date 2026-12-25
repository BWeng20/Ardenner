package com.bw.ardenner.invoice;

import com.bw.ardenner.template.FlowBlock;
import com.bw.ardenner.template.FlowContext;
import com.bw.ardenner.template.FlowUnit;
import org.apache.pdfbox.pdmodel.font.PDFont;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The totals of an invoice in the body: one unit at the right; the emphasized row bold with a rule above (see
 * {@link com.bw.ardenner.template.model.TableStyle#totalsLine}).
 */
public final class Sums implements FlowBlock {

    /**
     * The width of the block at the right of the body in mm.
     */
    static final double WIDTH = 90;

    /**
     * A row, e.g. "USt 19 %" and "152,00 €".
     *
     * @param caption    The caption; printed only if the label of the field is shown.
     * @param amount     The amount.
     * @param emphasized True for the final amount: bold, with a rule above.
     */
    public record Row(String caption, String amount, boolean emphasized) {
    }

    final List<Row> rows = new ArrayList<>();

    public void add(Row row) {
        rows.add(row);
    }

    public List<Row> rows() {
        return rows;
    }

    @Override
    public boolean isEmpty() {
        return rows.isEmpty();
    }

    @Override
    public void build(FlowContext c) throws IOException {
        float width = c.width;
        float size = c.size;
        float lh = FlowContext.lineHeight(size);
        float blockWidth = Math.min(FlowContext.pt(WIDTH), width);
        float x0 = width - blockWidth;
        FlowUnit u = c.add();
        float y = 0;
        for (Row row : rows) {
            PDFont font = c.font(row.emphasized());
            if (row.emphasized() && y > 0) {
                y += FlowContext.pt(1);
                u.rule(x0, width, y, c.layout.tableStyle.totalsLine, 0f);
                y += FlowContext.pt(1);
            }
            float baseline = y + FlowContext.ascent(font, size);
            String amount = c.printable(u, font, row.amount().replace('\n', ' '));
            float aw = FlowContext.width(font, size, amount);
            u.text(font, size, width - aw, baseline, amount, false);
            int lines = 1;
            if (c.labelShown && row.caption() != null) {
                // The reason of a discount can be long.
                float free = blockWidth - aw - FlowContext.pt(ItemsTable.COLUMN_GAP);
                List<String> caption = FlowContext.wrap(font, size,
                        c.printable(u, font, row.caption().replace('\n', ' ')), Math.max(1, free));
                for (int i = 0; i < caption.size(); ++i)
                    u.text(font, size, x0, baseline + i * lh, caption.get(i), true);
                lines = Math.max(1, caption.size());
            }
            if (aw > blockWidth + FlowContext.TOLERANCE)
                u.error("template.fit.tooWide");
            y += lines * lh;
        }
        u.setHeight(y);
    }
}
