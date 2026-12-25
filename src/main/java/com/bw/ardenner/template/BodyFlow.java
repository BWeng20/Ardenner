package com.bw.ardenner.template;

import com.bw.ardenner.QrCodes;
import com.bw.ardenner.template.model.Element;
import com.bw.ardenner.template.model.FieldCatalog;
import com.bw.ardenner.template.model.FieldDef;
import com.bw.ardenner.template.model.Label;
import com.bw.ardenner.template.model.Layout;
import com.bw.ardenner.template.model.Rect;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.graphics.color.PDColor;
import org.apache.pdfbox.pdmodel.graphics.PDXObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The body of a document: the flowing parts of the layout ({@link Layout#parts}) laid out in the body regions and
 * split over the pages.<br>
 * The parts are cut into <i>units</i> ({@link FlowUnit}), the pieces that are never split: a line of a field, a line
 * of a text block, a picture, the units of a {@link FlowBlock} (e.g. the header and the rows of a table). A unit that
 * must stay on the page of the unit before it is marked ({@link FlowUnit#keepWithPrevious}):
 * <ul>
 * <li>the label of a block and its first line</li>
 * <li>free elements (closing text, signature) with the part before them, all lines of a free text together unless
 * it may go on on the next page ({@link Element#split})</li>
 * <li>a field with the part before it as its {@link FieldDef#keepWithPrevious} says, and every part after a field
 * with {@link FieldDef#keepFollowing}</li>
 * <li>what a {@link FlowBlock} marks, e.g. the header of a table and its first row</li>
 * </ul>
 * The header of a unit is repeated at the top of every page it continues on. A chain of units that doesn't fit on
 * an empty page is split anyway; a single unit that doesn't fit an empty region is an error.<br>
 * First {@link #build()} measures, {@link #paginate} gives the pages (so the page count is known), then
 * {@link #draw} draws page by page.
 */
final class BodyFlow {

    /**
     * Width of a flowing picture without a width in the layout, in mm.
     */
    static final double DEFAULT_IMAGE_WIDTH = 40;

    static final float TOLERANCE = 0.05f;

    /**
     * A text in a unit.
     *
     * @param x        From the left edge of the region.
     * @param baseline Below the top of the unit.
     * @param label    True for a label (also a column header or a caption), see {@link Placement}.
     */
    record Run(PDFont font, float size, float x, float baseline, String text, boolean label) {
    }

    /**
     * A horizontal line in a unit, {@code y} below the top of the unit.
     */
    record Rule(float x1, float x2, float y, float lineWidth, float gray) {
    }

    /**
     * A picture in a unit.
     *
     * @param x      The left edge of the box around the turned picture, from the left edge of the region.
     * @param width  The width before the picture is turned.
     * @param height The height before the picture is turned.
     */
    record Picture(PDXObject image, float x, float width, float height) {
    }

    /**
     * A QR code in a unit.
     *
     * @param x    The left edge, from the left edge of the region.
     * @param side The width and height.
     */
    record Code(boolean[][] modules, float x, float side) {
    }

    /**
     * A unit on a page.
     *
     * @param y        The top of the unit below the top of the region.
     * @param tooHigh  True if the unit is higher than the region.
     */
    record Placed(FlowUnit unit, float y, boolean tooHigh) {
    }

    private final Overlay overlay;
    private final DocumentContent content;
    private final FieldCatalog fields;
    /**
     * Units whose error was reported (a repeated header is drawn several times).
     */
    private final java.util.Set<FlowUnit> reported = new java.util.HashSet<>();
    /**
     * The width the units are made for, in points.
     */
    private final float width;
    final List<FlowUnit> units = new ArrayList<>();

    /**
     * @param width The width of the body regions in mm.
     */
    BodyFlow(Overlay overlay, DocumentContent content, double width) {
        this.overlay = overlay;
        this.content = content;
        this.fields = overlay.layout.fields();
        this.width = (float) Rect.toPoints(width);
    }

    private float pt(double mm) {
        return (float) Rect.toPoints(mm);
    }

    private static float lineHeight(float size) {
        return size * TextLayout.LINE_SPACING;
    }

    // ------------------------------------------------------------------------------------------------- measure

    /**
     * True if the part prints something (or must report an error).
     */
    private boolean produces(Element e) {
        return switch (e.type) {
            case FIELD -> {
                FieldDef f = e.field(fields);
                if (f == null || f.placement == FieldDef.Placement.FIXED_ONLY)
                    yield true;
                if (f.kind == FieldDef.Kind.IMAGE)
                    yield content.images.containsKey(e.id);
                if (f.kind == FieldDef.Kind.TABLE) {
                    FlowBlock block = content.blocks.get(e.id);
                    yield block != null && !block.isEmpty();
                }
                String v = content.values.get(e.id);
                yield v != null && !v.isBlank();
            }
            case TEXT -> !overlay.text(e).isBlank();
            case IMAGE -> true;
        };
    }

    private boolean isLine(Element e) {
        FieldDef f = e.field(fields);
        return f != null && !e.isCode(fields) && (f.kind == FieldDef.Kind.LINE || e.singleLine);
    }

    private boolean labelLeft(Element e) {
        return e.isLabelShown(fields) && (e.label == null || e.label.position == null
                || e.label.position == Label.Position.LEFT);
    }

    /**
     * Cuts the parts into units.
     */
    void build() throws IOException {
        List<Element> parts = new ArrayList<>();
        for (Element e : overlay.layout.parts)
            if (produces(e))
                parts.add(e);
        boolean keepFollowing = false;
        Set<String> before = new HashSet<>();
        boolean previousWasLine = false;
        for (int i = 0; i < parts.size(); ++i) {
            Element e = parts.get(i);
            int first = units.size();
            FieldDef f = e.field(fields);
            boolean line = false;
            switch (e.type) {
                case FIELD -> {
                    if (f == null) {
                        overlay.reportOnce(e, "template.check.unknownField");
                        continue;
                    }
                    if (f.placement == FieldDef.Placement.FIXED_ONLY) {
                        overlay.reportOnce(e, "template.check.fixedOnly");
                        continue;
                    }
                    if (f.kind == FieldDef.Kind.TABLE) {
                        content.blocks.get(e.id).build(new FlowContext(this, overlay, e, width));
                    } else if (f.kind == FieldDef.Kind.IMAGE) {
                        image(e);
                    } else if (e.isCode(fields)) {
                        code(e);
                    } else if (isLine(e)) {
                        lineField(e, labelColumn(parts, i));
                        line = true;
                    } else {
                        block(e, content.values.get(e.id), e.isLabelShown(fields) ? overlay.labelText(e) : null,
                                false);
                    }
                }
                case TEXT -> block(e, overlay.text(e), null, !e.split);
                case IMAGE -> image(e);
            }
            if (units.size() == first)
                continue;
            FlowUnit start = units.get(first);
            if (e.spaceBefore != null)
                start.gapBefore = pt(e.spaceBefore);
            else
                start.gapBefore = line && previousWasLine ? 0 : pt(Element.DEFAULT_SPACE);
            start.keepWithPrevious = keepFollowing || e.type != Element.Type.FIELD || f.keepsWith(before);
            if (keepFollowing)
                for (int k = first; k < units.size(); ++k)
                    units.get(k).keepWithPrevious = true;
            previousWasLine = line;
            if (f != null) {
                before.add(f.id);
                keepFollowing |= f.keepFollowing;
            }
        }
        if (!units.isEmpty())
            units.get(0).keepWithPrevious = false;
    }

    /**
     * The x where the values of a run of consecutive single-line fields with the label in front start: behind the
     * widest label; without {@link Layout#alignValues} behind its own label. 0 if the part has no label in front.
     */
    private float labelColumn(List<Element> parts, int index) throws IOException {
        if (!labelLeft(parts.get(index)))
            return 0;
        int from = index, to = index;
        if (overlay.layout.alignValues) {
            while (from > 0 && isLine(parts.get(from - 1)) && labelLeft(parts.get(from - 1)))
                --from;
            while (to + 1 < parts.size() && isLine(parts.get(to + 1)) && labelLeft(parts.get(to + 1)))
                ++to;
        }
        float column = 0;
        for (int i = from; i <= to; ++i) {
            Element e = parts.get(i);
            String label = TextLayout.withoutMissing(overlay.fonts.regular(), TextLayout.clean(overlay.labelText(e)));
            float dx = e.label == null ? 0 : pt(e.label.dx);
            column = Math.max(column, dx + TextLayout.width(overlay.fonts.regular(), overlay.size(e), label));
        }
        return column + pt(Overlay.LABEL_GAP);
    }

    /**
     * Checks the characters of a text; the first missing one is noted as error of the unit.
     */
    String glyphs(FlowUnit u, PDFont font, String text) {
        String missing = TextLayout.missingCharacter(font, text);
        if (missing == null)
            return text;
        u.error("template.fit.missingGlyph", overlay.fonts.name(),
                missing + String.format(" (U+%04X)", missing.codePointAt(0)));
        return TextLayout.withoutMissing(font, text);
    }

    private float alignedX(Element.Align align, float from, float to, float w) {
        return switch (align == null ? Element.Align.LEFT : align) {
            case LEFT -> from;
            case CENTER -> from + (to - from - w) / 2;
            case RIGHT -> to - w;
        };
    }

    /**
     * A single-line field: label and value on one line, or the label above. A value that is wider than the rest of the
     * line, e.g. a long payment reference, goes on below its start.
     */
    private void lineField(Element e, float column) throws IOException {
        float size = overlay.size(e);
        float lh = lineHeight(size);
        PDFont font = overlay.fonts.get(e.bold);
        PDFont labelFont = overlay.fonts.regular();
        FlowUnit u = new FlowUnit(e);
        String value = glyphs(u, font, TextLayout.clean(content.values.get(e.id)));
        value = String.join(Overlay.LINE_JOINER, value.lines().map(String::trim).filter(s -> !s.isEmpty()).toList());
        float valueStart = 0;
        if (e.isLabelShown(fields)) {
            String label = glyphs(u, labelFont, TextLayout.clean(overlay.labelText(e)).replace('\n', ' '));
            float dx = e.label == null ? 0 : pt(e.label.dx);
            float lw = TextLayout.width(labelFont, size, label);
            if (labelLeft(e)) {
                u.runs.add(new Run(labelFont, size, dx, TextLayout.ascent(labelFont, size), label, true));
                valueStart = column;
            } else {
                FlowUnit lu = new FlowUnit(e);
                lu.runs.add(new Run(labelFont, size, dx, TextLayout.ascent(labelFont, size), label, true));
                lu.height = lh;
                if (dx + lw > width + TOLERANCE)
                    lu.error("template.fit.labelTooWide");
                units.add(lu);
                u.keepWithPrevious = true;
            }
        }
        List<String> lines = List.of(value);
        if (valueStart + TextLayout.width(font, size, value) > width + TOLERANCE) {
            if (width - valueStart > size)
                lines = TextLayout.wrap(font, size, value, width - valueStart);
            else
                u.error("template.fit.tooWide");
        }
        for (String line : lines) {
            u.runs.add(new Run(font, size, alignedX(e.align, valueStart, width, TextLayout.width(font, size, line)),
                    u.height + TextLayout.ascent(font, size), line, false));
            u.height += lh;
        }
        units.add(u);
    }

    /**
     * A wrapping text: the label on a line of its own, then one unit per line.
     *
     * @param together True to keep all lines together (free text), false to allow a page break between lines.
     */
    private void block(Element e, String text, String label, boolean together) throws IOException {
        float size = overlay.size(e);
        float lh = lineHeight(size);
        PDFont font = overlay.fonts.get(e.bold);
        PDFont labelFont = overlay.fonts.regular();
        boolean keep = false;
        if (label != null) {
            FlowUnit lu = new FlowUnit(e);
            label = glyphs(lu, labelFont, TextLayout.clean(label).replace('\n', ' '));
            float dx = e.label == null ? 0 : pt(e.label.dx);
            if (dx + TextLayout.width(labelFont, size, label) > width + TOLERANCE)
                lu.error("template.fit.labelTooWide");
            lu.runs.add(new Run(labelFont, size, dx, TextLayout.ascent(labelFont, size), label, true));
            lu.height = lh;
            units.add(lu);
            keep = true;
        }
        FlowUnit check = new FlowUnit(e);
        String clean = glyphs(check, font, TextLayout.clean(text));
        boolean first = true;
        for (String line : TextLayout.wrap(font, size, clean, width)) {
            FlowUnit u = new FlowUnit(e);
            if (first && check.errorKey != null)
                u.error(check.errorKey, check.errorArgs);
            float w = TextLayout.width(font, size, line);
            u.runs.add(new Run(font, size, alignedX(e.align, 0, width, w), TextLayout.ascent(font, size), line, false));
            u.height = lh;
            u.keepWithPrevious = keep || (together && !first);
            keep = false;
            first = false;
            units.add(u);
        }
    }

    /**
     * A picture: the width of the layout, the height from the aspect ratio. If it is turned, it takes the place of the
     * upright box around it.
     */
    private void image(Element e) throws IOException {
        Overlay.Picture picture = overlay.image(e, 0);
        if (picture == null)
            return;
        FlowUnit u = new FlowUnit(e);
        float w = pt(e.width != null ? e.width : DEFAULT_IMAGE_WIDTH);
        float h = w * picture.size().height() / picture.size().width();
        float[] box = Overlay.turnedSize(e, w, h);
        if (box[0] > width + TOLERANCE)
            u.error("template.fit.tooWide");
        u.picture = new Picture(picture.image(), alignedX(e.align, 0, width, box[0]), w, h);
        u.height = box[1];
        units.add(u);
    }

    private void code(Element e) {
        FlowUnit u = new FlowUnit(e);
        float side = pt(e.width != null ? e.width : Element.DEFAULT_CODE_WIDTH);
        if (side > width + TOLERANCE)
            u.error("template.fit.tooWide");
        u.code = new Code(QrCodes.create(content.values.get(e.id)), alignedX(e.align, 0, width, side), side);
        u.height = side;
        units.add(u);
    }

    // ------------------------------------------------------------------------------------------------ paginate

    /**
     * Distributes the units over the pages.
     *
     * @param firstHeight The height of the body region of the first page in mm.
     * @param nextHeight  The height of the body region of the following pages in mm.
     * @return The units of each page; at least one page.
     */
    List<List<Placed>> paginate(double firstHeight, double nextHeight) {
        Pager pager = new Pager(pt(firstHeight), pt(nextHeight));
        int n = units.size();
        int i = 0;
        while (i < n) {
            int j = i + 1;
            while (j < n && units.get(j).keepWithPrevious)
                ++j;
            if (pager.fits(i, j)) {
                pager.place(i, j);
            } else if (pager.mayStartNewPage() && pager.fitsOnNewPage(i, j)) {
                pager.newPage();
                pager.place(i, j);
            } else {
                // The chain doesn't fit on a page at all: split it where needed.
                for (int k = i; k < j; ++k) {
                    if (!pager.fits(k, k + 1) && pager.mayStartNewPage())
                        pager.newPage();
                    pager.place(k, k + 1);
                }
            }
            i = j;
        }
        return pager.pages;
    }

    private final class Pager {
        final float firstHeight, nextHeight;
        final List<List<Placed>> pages = new ArrayList<>();
        List<Placed> current = new ArrayList<>();
        float y;

        Pager(float firstHeight, float nextHeight) {
            this.firstHeight = firstHeight;
            this.nextHeight = nextHeight;
            pages.add(current);
        }

        float available() {
            return pages.size() == 1 ? firstHeight : nextHeight;
        }

        /**
         * A new page helps unless the current page is an empty following page. An empty first page is left if its
         * region is too small (its body stays empty).
         */
        boolean mayStartNewPage() {
            return !current.isEmpty() || pages.size() == 1;
        }

        void newPage() {
            current = new ArrayList<>();
            pages.add(current);
            y = 0;
        }

        /**
         * The bottom of the units from..to placed from (empty, y).
         */
        float end(int from, int to, boolean empty, float start) {
            float end = start;
            for (int k = from; k < to; ++k) {
                FlowUnit u = units.get(k);
                if (!empty)
                    end += u.gapBefore;
                if (empty && u.header != null)
                    end += u.header.height;
                end += u.height;
                empty = false;
            }
            return end;
        }

        boolean fits(int from, int to) {
            return end(from, to, current.isEmpty(), y) <= available() + TOLERANCE;
        }

        boolean fitsOnNewPage(int from, int to) {
            return end(from, to, true, 0) <= nextHeight + TOLERANCE;
        }

        void place(int from, int to) {
            for (int k = from; k < to; ++k) {
                FlowUnit u = units.get(k);
                if (current.isEmpty() && u.header != null) {
                    current.add(new Placed(u.header, y, false));
                    y += u.header.height;
                }
                if (!current.isEmpty())
                    y += u.gapBefore;
                boolean tooHigh = y + u.height > available() + TOLERANCE;
                current.add(new Placed(u, y, tooHigh));
                y += u.height;
            }
        }
    }

    // ---------------------------------------------------------------------------------------------------- draw

    /**
     * The index of a part in {@link Layout#parts} (the same object), -1 if it isn't there.
     */
    private int partIndex(Element e) {
        List<Element> parts = overlay.layout.parts;
        for (int i = 0; i < parts.size(); ++i)
            if (parts.get(i) == e)
                return i;
        return -1;
    }

    /**
     * Draws the units of a page into its body region.
     *
     * @param pageNumber For the reports (1-based).
     */
    void draw(PDPage page, Rect region, List<Placed> placed, int pageNumber) throws IOException {
        if (placed.isEmpty())
            return;
        try (PDPageContentStream cs = new PDPageContentStream(overlay.document, page,
                PDPageContentStream.AppendMode.APPEND, true, true)) {
            Overlay.Canvas canvas = new Overlay.Canvas(cs, page, overlay, pageNumber);
            PDRectangle box = canvas.box(region);
            float x0 = box.getLowerLeftX();
            float top = box.getUpperRightY();
            drawBackgrounds(cs, placed, x0, top);
            for (Placed p : placed) {
                FlowUnit u = p.unit();
                float unitTop = top - p.y();
                canvas.target(false, partIndex(u.element));
                for (Run r : u.runs) {
                    canvas.label = r.label();
                    canvas.text(r.font(), r.size(), x0 + r.x(), unitTop - r.baseline(), r.text());
                }
                for (Rule r : u.rules) {
                    cs.setStrokingColor(r.gray());
                    cs.setLineWidth(r.lineWidth());
                    cs.moveTo(x0 + r.x1(), unitTop - r.y());
                    cs.lineTo(x0 + r.x2(), unitTop - r.y());
                    cs.stroke();
                }
                if (u.picture != null) {
                    Picture pic = u.picture;
                    canvas.label = false;
                    Overlay.drawPicture(canvas, u.element, pic.image(), x0 + pic.x(), unitTop, pic.width(),
                            pic.height());
                }
                if (u.code != null) {
                    canvas.label = false;
                    overlay.drawCode(canvas, u.element, u.code.modules(), x0 + u.code.x(), unitTop, u.code.side(),
                            pageNumber);
                }
                String name = overlay.name(u.element);
                if (u.errorKey != null && reported.add(u)) {
                    Object[] args = new Object[u.errorArgs.length + 2];
                    args[0] = name;
                    args[1] = pageNumber;
                    System.arraycopy(u.errorArgs, 0, args, 2, u.errorArgs.length);
                    overlay.error(u.element, pageNumber, u.errorKey, args);
                }
                if (p.tooHigh())
                    overlay.error(u.element, pageNumber, "template.fit.bodyTooHigh", name, pageNumber);
            }
        }
    }

    /**
     * Draws all backgrounds of a page. They come before everything else: the line below a row reaches into the next
     * one, whose background would cover it.
     */
    private void drawBackgrounds(PDPageContentStream cs, List<Placed> placed, float x0, float top) throws IOException {
        for (Placed p : placed) {
            FlowUnit u = p.unit();
            if (u.background == null)
                continue;
            cs.saveGraphicsState();
            // DeviceRGB is forbidden in PDF/A with a CMYK output intent.
            cs.setNonStrokingColor(new PDColor(u.background.getRGBColorComponents(null), overlay.srgb()));
            cs.addRect(x0 + u.backgroundFrom, top - p.y() - u.height, u.backgroundTo - u.backgroundFrom, u.height);
            cs.fill();
            cs.restoreGraphicsState();
        }
    }
}
