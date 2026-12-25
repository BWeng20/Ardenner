package com.bw.ardenner.template;

import com.bw.ardenner.template.model.Element;
import com.bw.ardenner.template.model.Layout;
import com.bw.ardenner.template.model.Rect;
import org.apache.pdfbox.pdmodel.font.PDFont;

import java.io.IOException;
import java.util.List;
import java.util.Locale;

/**
 * What a {@link FlowBlock} needs to lay itself out: the element, the width of the body, the fonts, and the units it
 * adds. Sizes are in points.
 */
public final class FlowContext {

    /**
     * What a text may be wider than its room, in points: rounding.
     */
    public static final float TOLERANCE = BodyFlow.TOLERANCE;

    private final BodyFlow flow;
    private final Overlay overlay;
    public final Element element;
    public final Layout layout;
    /**
     * The printed language.
     */
    public final Locale language;
    /**
     * The width of the body.
     */
    public final float width;
    /**
     * The font size of the element.
     */
    public final float size;
    /**
     * True if the label of the element is printed.
     */
    public final boolean labelShown;

    FlowContext(BodyFlow flow, Overlay overlay, Element element, float width) {
        this.flow = flow;
        this.overlay = overlay;
        this.element = element;
        this.layout = overlay.layout;
        this.language = overlay.language;
        this.width = width;
        this.size = overlay.size(element);
        this.labelShown = element.isLabelShown(layout.fields());
    }

    public PDFont font(boolean bold) throws IOException {
        return overlay.fonts.get(bold);
    }

    /**
     * Adds a unit after the ones made so far.
     */
    public FlowUnit add() {
        FlowUnit u = new FlowUnit(element);
        flow.units.add(u);
        return u;
    }

    /**
     * A text as it can be printed: cleaned of control characters, and without the characters the font doesn't have;
     * the first missing one is an error of the unit.
     */
    public String printable(FlowUnit unit, PDFont font, String text) {
        return flow.glyphs(unit, font, TextLayout.clean(text));
    }

    public static float pt(double mm) {
        return (float) Rect.toPoints(mm);
    }

    public static float lineHeight(float size) {
        return size * TextLayout.LINE_SPACING;
    }

    public static float ascent(PDFont font, float size) throws IOException {
        return TextLayout.ascent(font, size);
    }

    public static float width(PDFont font, float size, String text) throws IOException {
        return TextLayout.width(font, size, text);
    }

    /**
     * The size with which a text fits the width on one line: the given one or a smaller one. 0 if there is none.
     */
    public static float lineSize(PDFont font, float size, String text, float width) throws IOException {
        return TextLayout.lineSize(font, size, text, width);
    }

    /**
     * The lines of a text wrapped to a width.
     */
    public static List<String> wrap(PDFont font, float size, String text, float width) throws IOException {
        return TextLayout.wrap(font, size, text, width);
    }
}
