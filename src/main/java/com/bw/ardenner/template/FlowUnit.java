package com.bw.ardenner.template;

import com.bw.ardenner.template.model.Element;
import org.apache.pdfbox.pdmodel.font.PDFont;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

/**
 * A piece of the body that is never split: a line of a field, a line of a text, a row of a table, a picture. Its
 * positions are in points from the left edge of the body region and from the top of the unit.
 */
public final class FlowUnit {
    final Element element;
    float height;
    /**
     * Space above the unit; dropped at the top of a page.
     */
    float gapBefore;
    boolean keepWithPrevious;
    final List<BodyFlow.Run> runs = new ArrayList<>();
    final List<BodyFlow.Rule> rules = new ArrayList<>();
    BodyFlow.Picture picture;
    BodyFlow.Code code;
    /**
     * The background, null for none, from {@link #backgroundFrom} to {@link #backgroundTo}.
     */
    Color background;
    float backgroundFrom, backgroundTo;
    /**
     * For a row of a table: the header that is repeated when the row starts a page.
     */
    FlowUnit header;
    /**
     * An error found while measuring, reported with the page the unit is drawn on.
     */
    String errorKey;
    Object[] errorArgs = {};

    FlowUnit(Element element) {
        this.element = element;
    }

    /**
     * Notes an error, reported with the page the unit is on. Only the first one counts.
     *
     * @param key  The message; its arguments are the name of the element, the page, then {@code args}.
     */
    public void error(String key, Object... args) {
        if (errorKey == null) {
            errorKey = key;
            errorArgs = args;
        }
    }

    /**
     * Adds a text.
     *
     * @param baseline Below the top of the unit.
     * @param label    True for a label (also a column header or a caption), see {@link Placement}.
     */
    public void text(PDFont font, float size, float x, float baseline, String text, boolean label) {
        runs.add(new BodyFlow.Run(font, size, x, baseline, text, label));
    }

    /**
     * Adds a horizontal line, none if its width is 0: a line of width 0 would be drawn as thin as possible.
     *
     * @param y    Below the top of the unit.
     * @param gray 0 for black, 1 for white.
     */
    public void rule(float x1, float x2, float y, float lineWidth, float gray) {
        if (lineWidth > 0)
            rules.add(new BodyFlow.Rule(x1, x2, y, lineWidth, gray));
    }

    public float height() {
        return height;
    }

    public void setHeight(float height) {
        this.height = height;
    }

    /**
     * Gives the unit a background, drawn below everything else of the page.
     */
    public void setBackground(Color color, float from, float to) {
        background = color;
        backgroundFrom = from;
        backgroundTo = to;
    }

    /**
     * The header that is repeated when this unit starts a page.
     */
    public void setHeader(FlowUnit header) {
        this.header = header;
    }

    /**
     * Keeps the unit on the page of the unit before it.
     */
    public void setKeepWithPrevious(boolean keep) {
        keepWithPrevious = keep;
    }
}
