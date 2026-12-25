package com.bw.ardenner.template;

import com.bw.ardenner.I18n;
import com.bw.ardenner.PdfStandard;
import com.bw.ardenner.QrCodes;
import com.bw.ardenner.fonts.ImportedFont;
import com.bw.ardenner.fonts.ImportedFonts;
import com.bw.ardenner.template.model.Crop;
import com.bw.ardenner.template.model.Element;
import com.bw.ardenner.template.model.Label;
import com.bw.ardenner.template.model.Layout;
import com.bw.ardenner.template.model.FieldCatalog;
import com.bw.ardenner.template.model.FieldDef;
import com.bw.ardenner.template.model.LayoutImage;
import com.bw.ardenner.template.model.Rect;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSObject;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.multipdf.LayerUtility;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDFormContentStream;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.graphics.color.PDColorSpace;
import org.apache.pdfbox.pdmodel.graphics.color.PDDeviceCMYK;
import org.apache.pdfbox.pdmodel.graphics.color.PDDeviceRGB;
import org.apache.pdfbox.pdmodel.graphics.color.PDICCBased;
import org.apache.pdfbox.pdmodel.graphics.image.JPEGFactory;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.PDXObject;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState;
import org.apache.pdfbox.util.Matrix;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.Rectangle2D;
import java.awt.color.ColorSpace;
import java.awt.image.BufferedImage;
import java.awt.image.ColorModel;
import java.awt.image.ComponentColorModel;
import java.awt.image.Raster;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Draws the fixed elements of a layout on top of the pages of a prepared template (see {@link TemplatePreparer}). The
 * content of the template is never read or changed; new content is appended.<br>
 * A value that doesn't fit its region is printed smaller, see {@link TextLayout#fittingSize}. It is never clipped: one
 * that doesn't fit with the smallest size either is drawn anyway (so a preview shows it) and reported as an error, see
 * {@link #problems()}.<br>
 * Text is black (DeviceGray); pictures and colours use an ICCBased sRGB colour space, so the result is valid PDF/A
 * also with a CMYK output intent. One instance per document: fonts and pictures are embedded once (a PNG or JPEG
 * that is cropped in different ways once for each).
 */
public class Overlay {

    /**
     * The gap between a label and its value on the same line, in mm.
     */
    public static final double LABEL_GAP = 2;

    /**
     * Fields whose left edges are at most this far apart, in mm, stand in one column for {@link Layout#alignValues}.
     */
    static final double SAME_X = 0.5;

    /**
     * Joins the lines of a value that is printed on one line, e.g. the return address.
     */
    public static final String LINE_JOINER = " · ";

    /**
     * Rounding tolerance when checking that something fits, in points.
     */
    private static final float TOLERANCE = 0.05f;

    /**
     * The quality of a cropped JPEG, it has to be compressed again.
     */
    private static final float JPEG_QUALITY = 0.95f;

    /**
     * The line width of the fold marks in points.
     */
    private static final float FOLD_MARK_WIDTH = 0.5f;

    /**
     * A warning is given if the modules of a QR code are smaller than this (mm): hard to scan when printed.
     */
    private static final double MIN_MODULE = 0.3;

    /**
     * A picture as it is embedded.
     *
     * @param name The name in {@link Layout#images}.
     * @param crop Null for the whole picture.
     */
    private record Embedded(String name, Crop crop) {
    }

    /**
     * A picture in the document. It is placed by its original size ({@link PictureSize#width()} and
     * {@link PictureSize#height()}), so it has the same place if it is reduced.
     */
    record Picture(PDXObject image, PictureSize size) {
    }

    /**
     * A picture made of the data of a layout picture or a picture field. It is used again for the same data, also
     * in the next document of the same PDF ({@link #startDocument}).
     */
    private record Made<T>(LayoutImage data, T made) {
        boolean isOf(LayoutImage other) {
            return data == other || (other != null && data.format().equals(other.format())
                    && Arrays.equals(data.data(), other.data()));
        }
    }

    final PDDocument document;
    final Layout layout;
    final Locale language;
    final LayoutFonts fonts;
    /**
     * The values for the fields in texts.
     */
    DocumentContent content = new DocumentContent();
    private final List<Problem> problems = new ArrayList<>();
    /**
     * Where the labels and values were drawn, see {@link Placement}.
     */
    private final List<Placement> placements = new ArrayList<>();
    private final Set<String> reported = new HashSet<>();
    private final Map<Embedded, Made<Picture>> images = new HashMap<>();
    /**
     * The vector pictures as forms, by their names in {@link Layout#images}: each is imported once, also if it is
     * cropped in different ways.
     */
    private final Map<String, Made<PDFormXObject>> vectors = new HashMap<>();
    /**
     * The pictures of the document that can't be used: tried and reported once.
     */
    private final Set<Embedded> failed = new HashSet<>();
    private PDColorSpace srgb;

    /**
     * An overlay with the imported fonts of the user.
     *
     * @param language The printed language (labels, page numbers, texts of free elements).
     */
    public Overlay(PDDocument document, Layout layout, Locale language) {
        this(document, layout, language, ImportedFonts.fonts());
    }

    /**
     * @param imported The imported fonts the font of the layout may refer to.
     */
    public Overlay(PDDocument document, Layout layout, Locale language, List<ImportedFont> imported) {
        this.document = document;
        this.layout = layout;
        this.language = language;
        this.fonts = new LayoutFonts(document, layout.fontName, imported);
        if (fonts.problem != null)
            problems.add(new Problem(Problem.Severity.ERROR, fonts.problem, null));
    }

    /**
     * Starts the next document in the same PDF, see {@link TemplateEngine.Target}: the problems and placements are
     * those of the new document. Fonts and pictures stay, so they are in the PDF once.
     */
    void startDocument(DocumentContent content) {
        this.content = content;
        problems.clear();
        if (fonts.problem != null)
            problems.add(new Problem(Problem.Severity.ERROR, fonts.problem, null));
        placements.clear();
        reported.clear();
        failed.clear();
    }

    /**
     * Everything found so far that doesn't fit or can't be drawn.
     */
    public List<Problem> problems() {
        return problems;
    }

    /**
     * Where the labels and values were drawn so far.
     */
    public List<Placement> placements() {
        return placements;
    }

    /**
     * Adds an area to the placement of an element part on a page, see {@link Placement}.
     */
    void place(boolean fixed, int index, boolean label, int page, Rectangle2D area) {
        for (int i = 0; i < placements.size(); ++i) {
            Placement p = placements.get(i);
            if (p.fixed() == fixed && p.index() == index && p.label() == label && p.page() == page) {
                placements.set(i, new Placement(fixed, index, label, page, p.area().createUnion(area)));
                return;
            }
        }
        placements.add(new Placement(fixed, index, label, page, area));
    }

    /**
     * The label text of a field: the one of the layout (with its fields filled in) or the default one.
     */
    public String labelText(Element e) {
        if (e.label != null && e.label.text != null && !e.label.text.isBlank())
            return e.label.template ? fill(e, e.label.text) : e.label.text;
        return layout.fields().label(e.id, language);
    }

    /**
     * The text of a text element in the printed language, with its fields filled in.
     */
    String text(Element e) {
        String text = e.text(language.getLanguage());
        return e.template ? fill(e, text) : text;
    }

    /**
     * Fills in the fields of a text. If it has an error, that is reported and the text stays as it is.
     */
    private String fill(Element e, String text) {
        try {
            return TextTemplate.parse(text, layout.fields().textFields()).fill(content.values, content.dates,
                    content.amounts, language);
        } catch (IllegalArgumentException ex) {
            // A text is read several times, and all texts have the same name.
            if (reported.add(System.identityHashCode(e) + "/" + text))
                problems.add(new Problem(Problem.Severity.ERROR,
                        I18n.t("template.text.error", text, ex.getMessage()), e, 0));
            return text;
        }
    }

    /**
     * The value of the page number, e.g. "Seite 1 von 2".
     */
    public String pageText(int page, int pageCount) {
        return I18n.t(language, "print.page", page, pageCount);
    }

    /**
     * Draws the fixed elements of the first page or of a following page, on the first page also the fold marks.
     *
     * @param page       The page.
     * @param next       False for the first page, true for a following page.
     * @param values     The values by field id; a missing or blank value is not printed, and neither is its label.
     *                   The value of {@code page} is made here.
     * @param pageNumber The number of the page (1-based).
     * @param pageCount  The number of pages of the document.
     */
    public void drawFixed(PDPage page, boolean next, Map<String, String> values, int pageNumber, int pageCount)
            throws IOException {
        try (PDPageContentStream cs = new PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND,
                true, true)) {
            Canvas canvas = new Canvas(cs, page, this, pageNumber);
            valueShifts = valueShifts(next);
            Map<Element, Double> closed = closeGaps(next, values, pageNumber, pageCount);
            if (!next && layout.foldMarks != null) {
                drawFoldMark(canvas, layout.foldMarks.upperFold);
                drawFoldMark(canvas, layout.foldMarks.lowerFold);
            }
            for (int index = 0; index < layout.fields.size(); ++index) {
                Element e = layout.fields.get(index);
                if (e.next != next)
                    continue;
                canvas.target(true, index);
                canvas.shift = closed.getOrDefault(e, 0.0);
                switch (e.type) {
                    case FIELD -> {
                        FieldDef f = e.field(layout.fields());
                        if (f == null) {
                            reportOnce(e, "template.check.unknownField");
                            continue;
                        }
                        if (f.placement == FieldDef.Placement.FLOWING_ONLY) {
                            reportOnce(e, "template.check.flowingOnly");
                            continue;
                        }
                        if (f.kind == FieldDef.Kind.IMAGE) {
                            drawImage(canvas, e, pageNumber);
                            continue;
                        }
                        String value = f.kind == FieldDef.Kind.PAGE ? pageText(pageNumber, pageCount) : values.get(e.id);
                        if (value == null || value.isBlank())
                            continue;
                        if (f.kind == FieldDef.Kind.CODE) {
                            PDRectangle box = canvas.box(e.rect);
                            float side = Math.min(box.getWidth(), box.getHeight());
                            float x = switch (e.align == null ? Element.Align.LEFT : e.align) {
                                case LEFT -> box.getLowerLeftX();
                                case CENTER -> box.getLowerLeftX() + (box.getWidth() - side) / 2;
                                case RIGHT -> box.getUpperRightX() - side;
                            };
                            drawCode(canvas, e, QrCodes.create(value), x, box.getUpperRightY(), side, pageNumber);
                            continue;
                        }
                        boolean line = f.kind == FieldDef.Kind.LINE || f.kind == FieldDef.Kind.PAGE || e.singleLine;
                        drawText(canvas, e, value, line, e.isLabelShown(layout.fields()) ? labelText(e) : null,
                                pageNumber);
                    }
                    case TEXT -> {
                        String text = text(e);
                        if (!text.isBlank())
                            drawText(canvas, e, text, false, null, pageNumber);
                    }
                    case IMAGE -> drawImage(canvas, e, pageNumber);
                }
            }
        }
    }

    /**
     * How far the fixed fields move up to close the gaps of fields without a value, see {@link Element#closeGap}: the
     * flagged single-line fields (not in a group; a label of its own moves with its field) that stand one below the other with the same
     * left edge, at most the height of the upper one apart. The fields with a value take the places of the column from
     * the top, in their order.
     *
     * @return For the fields that move, the distance in mm (negative: up).
     */
    private Map<Element, Double> closeGaps(boolean next, Map<String, String> values, int pageNumber, int pageCount) {
        Map<Element, Double> shifts = new IdentityHashMap<>();
        List<Element> candidates = new ArrayList<>();
        for (Element e : layout.fields) {
            if (e.next != next || !e.closeGap || e.rect == null || e.type != Element.Type.FIELD || e.group != null)
                continue;
            FieldDef f = e.field(layout.fields());
            if (f != null && (f.kind == FieldDef.Kind.LINE || f.kind == FieldDef.Kind.PAGE || e.singleLine)
                    && f.kind != FieldDef.Kind.CODE && f.placement != FieldDef.Placement.FLOWING_ONLY)
                candidates.add(e);
        }
        candidates.sort(Comparator.comparingDouble(c -> c.rect.x()));
        for (int from = 0; from < candidates.size(); ) {
            int to = from + 1;
            while (to < candidates.size() && candidates.get(to).rect.x() - candidates.get(from).rect.x() <= SAME_X)
                ++to;
            List<Element> column = new ArrayList<>(candidates.subList(from, to));
            column.sort(Comparator.comparingDouble(c -> c.rect.y()));
            int start = 0;
            for (int i = 1; i <= column.size(); ++i) {
                if (i < column.size()) {
                    Rect above = column.get(i - 1).rect, below = column.get(i).rect;
                    if (below.y() - (above.y() + above.height()) <= above.height())
                        continue;
                }
                if (i - start > 1)
                    closeRun(column.subList(start, i), values, pageNumber, pageCount, shifts);
                start = i;
            }
            from = to;
        }
        return shifts;
    }

    private void closeRun(List<Element> run, Map<String, String> values, int pageNumber, int pageCount,
                          Map<Element, Double> shifts) {
        int slot = 0;
        for (Element e : run) {
            FieldDef f = e.field(layout.fields());
            String value = f.kind == FieldDef.Kind.PAGE ? pageText(pageNumber, pageCount) : values.get(e.id);
            if (value == null || value.isBlank())
                continue;
            double shift = run.get(slot++).rect.y() - e.rect.y();
            if (shift != 0)
                shifts.put(e, shift);
        }
    }

    /**
     * Where the values of the fixed fields of the page start that stand in a column, see {@link #valueShifts(boolean)}.
     */
    private Map<Element, Float> valueShifts = Map.of();

    /**
     * The columns of fixed fields for {@link Layout#alignValues}: single-line fields with the label in front, left
     * aligned, whose left edges are the same (see {@link #SAME_X}) and that stand one below the other, at most the height
     * of the upper one apart. In a column all values start behind the widest label, as in a table. All fields of the
     * column count, also those without a value in this document: the values stay at the same place in every document.
     *
     * @return For the fields of a column, the distance from the left edge of the field to its value in points.
     */
    Map<Element, Float> valueShifts(boolean next) throws IOException {
        Map<Element, Float> shifts = new IdentityHashMap<>();
        if (layout.alignValues)
            for (List<Element> column : columns(next))
                align(column, shifts);
        return shifts;
    }

    /**
     * The columns of fixed fields whose values are aligned, see {@link #valueShifts(boolean)}, each from top to bottom.
     */
    private List<List<Element>> columns(boolean next) {
        List<List<Element>> columns = new ArrayList<>();
        List<Element> candidates = new ArrayList<>();
        for (Element e : layout.fields)
            if (e.next == next && e.rect != null && labelInFront(layout.fields(), e))
                candidates.add(e);
        candidates.sort(Comparator.comparingDouble(c -> c.rect.x()));
        for (int from = 0; from < candidates.size(); ) {
            int to = from + 1;
            while (to < candidates.size() && candidates.get(to).rect.x() - candidates.get(from).rect.x() <= SAME_X)
                ++to;
            List<Element> column = new ArrayList<>(candidates.subList(from, to));
            column.sort(Comparator.comparingDouble(c -> c.rect.y()));
            int start = 0;
            for (int i = 1; i <= column.size(); ++i) {
                if (i < column.size()) {
                    Rect above = column.get(i - 1).rect, below = column.get(i).rect;
                    if (below.y() - (above.y() + above.height()) <= above.height())
                        continue;
                }
                if (i - start > 1)
                    columns.add(List.copyOf(column.subList(start, i)));
                start = i;
            }
            from = to;
        }
        return columns;
    }

    private void align(List<Element> run, Map<Element, Float> shifts) throws IOException {
        PDFont font = fonts.regular();
        float column = 0;
        for (Element e : run) {
            String label = TextLayout.withoutMissing(font, TextLayout.clean(labelText(e)).replace('\n', ' '));
            column = Math.max(column, (float) Rect.toPoints(e.rect.x()) + TextLayout.width(font, size(e), label));
        }
        column += (float) Rect.toPoints(LABEL_GAP);
        for (Element e : run)
            shifts.put(e, column - (float) Rect.toPoints(e.rect.x()));
    }

    /**
     * Replaces the label of a fixed field by a text element with the label text where the label is printed, and
     * switches the label off: then the label can be moved, formatted and changed like any text. The field gets the room
     * of its value, so the document looks as before. A field in a column (see {@link Layout#alignValues}) is converted
     * with all fields of its column, so that their values stay aligned. The fields and the texts are put into a new
     * group, with the elements of the groups they were in.
     * <p>
     * The room of a label in front is wide enough for German and English. A label of its own place keeps it; a label
     * above the value gets the first line of the field.
     *
     * @param layout The layout, changed here.
     * @param field  A fixed field of the layout with a label that is shown.
     * @return The new text elements, empty if the field has no label to convert.
     */
    public static List<Element> labelsToTexts(Layout layout, Element field) throws IOException {
        FieldCatalog fields = layout.fields();
        if (field.type != Element.Type.FIELD || field.field(fields) == null || field.isCode(fields)
                || !field.isLabelShown(fields)
                || !layout.fields.contains(field) || field.rect == null)
            return List.of();
        List<Element> members = List.of(field);
        Map<Element, Float> shift = new IdentityHashMap<>();
        try (PDDocument document = new PDDocument()) {
            for (Locale language : new Locale[]{Locale.GERMAN, Locale.ENGLISH}) {
                Overlay overlay = new Overlay(document, layout, language);
                if (labelInFront(fields, field))
                    for (List<Element> column : layout.alignValues ? overlay.columns(field.next) : List.<List<Element>>of())
                        if (column.contains(field))
                            members = column;
                Map<Element, Float> shifts = overlay.valueShifts(field.next);
                for (Element e : members) {
                    Float s = shifts.get(e);
                    if (s == null) {
                        String label = TextLayout.withoutMissing(overlay.fonts.regular(),
                                TextLayout.clean(overlay.labelText(e)).replace('\n', ' '));
                        s = TextLayout.width(overlay.fonts.regular(), overlay.size(e), label)
                                + (float) Rect.toPoints(LABEL_GAP);
                    }
                    shift.merge(e, s, Math::max);
                }
            }
        }

        // A new group, the groups of the members join it.
        int group = 1;
        Set<Integer> joined = new HashSet<>();
        for (Element e : layout.fields) {
            if (e.group != null)
                group = Math.max(group, e.group + 1);
            if (e.group != null && members.contains(e))
                joined.add(e.group);
        }
        for (Element e : layout.fields)
            if (e.group != null && joined.contains(e.group))
                e.group = group;

        List<Element> texts = new ArrayList<>();
        for (Element e : members) {
            Element text = new Element();
            text.type = Element.Type.TEXT;
            text.next = e.next;
            text.size = e.size;
            text.group = group;
            if (e.label != null && e.label.text != null && !e.label.text.isBlank()) {
                text.text.put("", e.label.text);
                text.template = e.label.template;
            } else {
                text.text.put("de", fields.label(e.id, Locale.GERMAN));
                text.text.put("en", fields.label(e.id, Locale.ENGLISH));
            }
            Rect r = e.rect;
            if (e.label != null && e.label.rect != null) {
                text.rect = e.label.rect;
            } else if (isLine(fields, e)) {
                // Rounded up to a tenth of a millimetre: the label still fits.
                double w = Math.min(r.width(), Math.ceil(Rect.toMm(shift.get(e)) * 10) / 10);
                text.rect = new Rect(r.x(), r.y(), w, r.height());
                e.rect = new Rect(r.x() + w, r.y(), r.width() - w, r.height());
            } else {
                float size = e.size != null ? e.size : layout.fontSize;
                double h = Math.min(r.height(), Math.ceil(Rect.toMm(size * TextLayout.LINE_SPACING) * 10) / 10);
                text.rect = new Rect(r.x(), r.y(), r.width(), h);
                e.rect = new Rect(r.x(), r.y() + h, r.width(), r.height() - h);
            }
            e.label = new Label(false);
            e.group = group;
            layout.fields.add(layout.fields.indexOf(e), text);
            texts.add(text);
        }
        return texts;
    }

    /**
     * True for a fixed field that is printed on one line.
     */
    private static boolean isLine(FieldCatalog fields, Element e) {
        FieldDef f = e.field(fields);
        return f != null && (f.kind == FieldDef.Kind.LINE || f.kind == FieldDef.Kind.PAGE || e.singleLine);
    }

    /**
     * True for a fixed field that is printed on one line with its label in front and its value left aligned.
     */
    private static boolean labelInFront(FieldCatalog fields, Element e) {
        FieldDef f = e.field(fields);
        return f != null && !e.isCode(fields) && f.placement != FieldDef.Placement.FLOWING_ONLY
                && isLine(fields, e) && e.isLabelShown(fields)
                && (e.label == null || e.label.rect == null) && (e.align == null || e.align == Element.Align.LEFT);
    }

    /**
     * Draws a fold mark: a line from the left edge of the page.
     *
     * @param position The distance from the top of the page in mm.
     */
    private void drawFoldMark(Canvas canvas, double position) throws IOException {
        float y = canvas.height - (float) Rect.toPoints(position);
        canvas.cs.setStrokingColor(0f);
        canvas.cs.setLineWidth(FOLD_MARK_WIDTH);
        canvas.cs.moveTo(0, y);
        canvas.cs.lineTo((float) Rect.toPoints(layout.foldMarkLength), y);
        canvas.cs.stroke();
    }

    void reportOnce(Element e, String key) {
        if (reported.add(key + "/" + e.name()))
            problems.add(new Problem(Problem.Severity.ERROR, I18n.t(key, name(e)), e, 0));
    }

    /**
     * The name of an element for the messages, see {@link Layout#name}.
     */
    String name(Element e) {
        return layout.name(e, language);
    }

    /**
     * Draws a QR code as one black shape on a white square. The free space around the code is inside of the square,
     * so it can be scanned also on a background.
     *
     * @param x    The left edge of the square.
     * @param top  The upper edge of the square.
     * @param side The side of the square.
     * @param page For the reports (1-based).
     */
    void drawCode(Canvas canvas, Element e, boolean[][] modules, float x, float top, float side, int page)
            throws IOException {
        float m = side / (modules.length + 2 * QrCodes.QUIET_ZONE);
        if (Rect.toMm(m) < MIN_MODULE)
            problems.add(new Problem(Problem.Severity.WARNING, I18n.t("template.fit.codeSmall", name(e), page,
                    (int) Math.ceil(MIN_MODULE * (modules.length + 2 * QrCodes.QUIET_ZONE))), e, page));
        PDPageContentStream cs = canvas.cs;
        cs.saveGraphicsState();
        cs.setNonStrokingColor(1f);
        cs.addRect(x, top - side, side, side);
        cs.fill();
        cs.setNonStrokingColor(0f);
        for (int row = 0; row < modules.length; ++row) {
            float bottom = top - (QrCodes.QUIET_ZONE + row + 1) * m;
            // Neighbours in a row are one rectangle.
            for (int from = 0; from < modules.length; ++from) {
                if (!modules[row][from])
                    continue;
                int to = from;
                while (to < modules.length && modules[row][to])
                    ++to;
                cs.addRect(x + (QrCodes.QUIET_ZONE + from) * m, bottom, (to - from) * m, m);
                from = to;
            }
        }
        // All at once: no thin light lines between the rows.
        cs.fill();
        cs.restoreGraphicsState();
        canvas.place(x, top, side, side);
    }

    void error(Element e, int page, String key, Object... args) {
        problems.add(new Problem(Problem.Severity.ERROR, I18n.t(key, args), e, page));
    }

    float size(Element e) {
        return e.size != null ? e.size : layout.fontSize;
    }

    /**
     * Draws a value with its label.
     *
     * @param line  True if the value is one line (lines of the value are joined), false if it wraps.
     * @param label The label text, null for none.
     */
    private void drawText(Canvas canvas, Element e, String value, boolean line, String label, int page)
            throws IOException {
        float size = size(e);
        PDFont font = fonts.get(e.bold);
        PDFont labelFont = fonts.regular();
        value = checkGlyphs(e, page, font, TextLayout.clean(value));
        if (line)
            value = String.join(LINE_JOINER, value.lines().map(String::trim).filter(s -> !s.isEmpty()).toList());
        if (label != null)
            label = checkGlyphs(e, page, labelFont, TextLayout.clean(label).replace('\n', ' '));

        PDRectangle region = canvas.box(e.rect);
        float x = region.getLowerLeftX();
        float width = region.getWidth();
        float top = region.getUpperRightY();
        float lineHeight = size * TextLayout.LINE_SPACING;
        Element.Align align = e.align == null ? Element.Align.LEFT : e.align;
        int labelLines = 0;

        canvas.label = true;
        if (label != null && e.label != null && e.label.rect != null) {
            // A label that was moved: in its own rectangle.
            PDRectangle box = canvas.box(e.label.rect);
            float w = TextLayout.width(labelFont, size, label);
            if (w > box.getWidth() + TOLERANCE || lineHeight > box.getHeight() + TOLERANCE)
                error(e, page, "template.fit.labelTooWide", name(e), page);
            canvas.text(labelFont, size, box.getLowerLeftX(), box.getUpperRightY() - TextLayout.ascent(labelFont, size),
                    label);
        } else if (label != null && line) {
            // In front of the value on the same line; in a column the values start behind the widest label.
            float w = TextLayout.width(labelFont, size, label);
            canvas.text(labelFont, size, x, top - TextLayout.ascent(labelFont, size), label);
            Float aligned = valueShifts.get(e);
            float shift = aligned != null ? aligned : w + (float) Rect.toPoints(LABEL_GAP);
            x += shift;
            width -= shift;
        } else if (label != null) {
            // On a line of its own above the value.
            if (TextLayout.width(labelFont, size, label) > width + TOLERANCE)
                error(e, page, "template.fit.labelTooWide", name(e), page);
            canvas.text(labelFont, size, x, top - TextLayout.ascent(labelFont, size), label);
            labelLines = 1;
        }

        canvas.label = false;
        float wrapWidth = Math.max(width, 1);
        float height = region.getHeight() - labelLines * lineHeight + TOLERANCE;
        List<String> lines = line ? List.of(value) : TextLayout.wrap(font, size, value, wrapWidth);
        float ascent = TextLayout.ascent(font, size);
        if (lines.size() * lineHeight > height || line && TextLayout.width(font, size, value) > width + TOLERANCE) {
            float fitting = TextLayout.fittingSize(font, size, value, wrapWidth, height);
            if (fitting == 0) {
                error(e, page, "template.fit.tooLong", name(e), page);
            } else {
                lines = TextLayout.wrap(font, fitting, value, wrapWidth);
                // A single line stays on the baseline of its label and of the fields beside it.
                if (lines.size() > 1 || lineHeight > height)
                    ascent = TextLayout.ascent(font, fitting);
                if (fitting < size && reported.add("smaller/" + System.identityHashCode(e)))
                    problems.add(new Problem(Problem.Severity.INFO,
                            I18n.t("template.fit.smaller", name(e)), e, page));
                size = fitting;
            }
        }
        float baseline = top - ascent - labelLines * lineHeight;
        for (String l : lines) {
            float w = TextLayout.width(font, size, l);
            float lx = switch (align) {
                case LEFT -> x;
                case CENTER -> x + (width - w) / 2;
                case RIGHT -> x + width - w;
            };
            canvas.text(font, size, lx, baseline, l);
            baseline -= size * TextLayout.LINE_SPACING;
        }
    }

    /**
     * Reports the first character the font doesn't have and removes all of them.
     */
    private String checkGlyphs(Element e, int page, PDFont font, String text) {
        String missing = TextLayout.missingCharacter(font, text);
        if (missing == null)
            return text;
        error(e, page, "template.fit.missingGlyph", name(e), page, fonts.name(),
                missing + String.format(" (U+%04X)", missing.codePointAt(0)));
        return TextLayout.withoutMissing(font, text);
    }

    /**
     * Draws a picture into its rectangle: as large as possible with its aspect ratio (also if it is turned), at the
     * top, aligned horizontally.
     */
    private void drawImage(Canvas canvas, Element e, int page) throws IOException {
        Picture picture = image(e, page);
        if (picture == null)
            return;
        int width = picture.size().width(), height = picture.size().height();
        PDRectangle box = canvas.box(e.rect);
        float[] turned = turnedSize(e, width, height);
        float scale = Math.min(box.getWidth() / turned[0], box.getHeight() / turned[1]);
        float w = turned[0] * scale;
        Element.Align align = e.align == null ? Element.Align.LEFT : e.align;
        float x = switch (align) {
            case LEFT -> box.getLowerLeftX();
            case CENTER -> box.getLowerLeftX() + (box.getWidth() - w) / 2;
            case RIGHT -> box.getUpperRightX() - w;
        };
        drawPicture(canvas, e, picture.image(), x, box.getUpperRightY(), width * scale, height * scale);
    }

    /**
     * The size of the upright box around a picture that is turned.
     *
     * @param width  The width of the picture before it is turned.
     * @param height The height of the picture before it is turned.
     * @return Width and height of the box.
     */
    static float[] turnedSize(Element e, float width, float height) {
        double angle = Math.toRadians(e.rotation);
        double sin = Math.abs(Math.sin(angle)), cos = Math.abs(Math.cos(angle));
        return new float[]{(float) (width * cos + height * sin), (float) (width * sin + height * cos)};
    }

    /**
     * Draws a picture with the rotation and opacity of its element.
     *
     * @param x      The left edge of the box around the turned picture, see {@link #turnedSize}.
     * @param top    The upper edge of that box.
     * @param width  The width of the picture before it is turned.
     * @param height The height of the picture before it is turned.
     */
    static void drawPicture(Canvas canvas, Element e, PDXObject image, float x, float top, float width,
                            float height) throws IOException {
        float[] box = turnedSize(e, width, height);
        // Turned around its center; positive angles of PDF are counterclockwise.
        Matrix m = Matrix.getRotateInstance(-Math.toRadians(e.rotation), x + box[0] / 2, top - box[1] / 2);
        m.translate(-width / 2, -height / 2);
        m.scale(width, height);
        canvas.cs.saveGraphicsState();
        if (e.opacity < 100) {
            PDExtendedGraphicsState state = new PDExtendedGraphicsState();
            state.setNonStrokingAlphaConstant(e.opacity / 100f);
            canvas.cs.setGraphicsStateParameters(state);
        }
        if (image instanceof PDFormXObject form) {
            // A vector picture, it fills a square of 1 x 1 as well.
            canvas.cs.transform(m);
            canvas.cs.drawForm(form);
        } else {
            canvas.cs.drawImage((PDImageXObject) image, m);
        }
        canvas.cs.restoreGraphicsState();
        canvas.place(x, top, box[0], box[1]);
    }

    /**
     * The picture of an image element or a picture field, created once per document. What is cropped of a PNG or JPEG
     * is not embedded, so it can't be recovered from the document; it is reduced to the resolution of its elements,
     * if it gets smaller. A vector picture is embedded whole, what is cropped is only hidden, see {@link #cropped}.
     *
     * @return The picture, null if it can't be used (reported) or a field has none (e.g. a sender without logo).
     */
    Picture image(Element e, int page) throws IOException {
        String name = e.pictureName();
        Embedded key = new Embedded(name, e.crop);
        LayoutImage data = e.type == Element.Type.IMAGE ? layout.images.get(e.image) : content.images.get(e.id);
        Made<Picture> made = images.get(key);
        if (made != null && made.isOf(data))
            return made.made();
        if (failed.contains(key))
            return null;
        Picture picture = null;
        if (data == null) {
            if (e.type == Element.Type.IMAGE)
                reportOnce(e, "template.check.missingImage");
        } else if (data.isVector()) {
            try {
                Made<PDFormXObject> vector = vectors.get(name);
                PDFormXObject whole;
                if (vector != null && vector.isOf(data)) {
                    whole = vector.made();
                } else {
                    whole = importVector(data);
                    vectors.put(name, new Made<>(data, whole));
                }
                PDRectangle box = whole.getBBox();
                int width = Math.round(box.getWidth()), height = Math.round(box.getHeight());
                Rectangle area = e.crop == null ? new Rectangle(width, height) : e.crop.area(width, height);
                long bytes = data.data().length;
                picture = new Picture(cropped(whole, area), new PictureSize(name, e.crop, area.width, area.height,
                        bytes, area.width, area.height, bytes));
            } catch (IOException | RuntimeException ex) {
                error(e, page, "template.fit.image", name(e), ex.getMessage());
            }
        } else {
            try {
                // The file of a whole JPEG is used as it is.
                PDImageXObject original = LayoutImage.JPEG.equals(data.format()) && e.crop == null
                        ? JPEGFactory.createFromByteArray(document, data.data())
                        : embed(read(data, e.crop), data.format());
                if (original.getColorSpace() instanceof PDDeviceCMYK) {
                    error(e, page, "template.fit.image", name(e), "CMYK");
                } else {
                    PDImageXObject image = reduced(e, data, original);
                    picture = new Picture(image, new PictureSize(name, e.crop, original.getWidth(),
                            original.getHeight(), bytes(original), image.getWidth(), image.getHeight(),
                            bytes(image)));
                    if (image.getColorSpace() instanceof PDDeviceRGB) {
                        // DeviceRGB is forbidden in PDF/A with a CMYK output intent.
                        image.setColorSpace(srgb());
                    }
                }
            } catch (IOException | RuntimeException ex) {
                error(e, page, "template.fit.image", name(e), ex.getMessage());
                picture = null;
            }
        }
        // Missing and faulty pictures are not kept for the next document: it reports them, too.
        if (picture != null)
            images.put(key, new Made<>(data, picture));
        else
            failed.add(key);
        return picture;
    }

    /**
     * The page of a vector picture as a form of the document. Its colour space, an ICCBased sRGB, is replaced by the
     * one of the document ({@link #srgb()}): one ICC profile for all uses.
     */
    private PDFormXObject importVector(LayoutImage data) throws IOException {
        try (PDDocument source = Loader.loadPDF(data.data())) {
            PDFormXObject form = new LayerUtility(document).importPageAsForm(source, 0);
            useSrgb(form.getCOSObject(), Collections.newSetFromMap(new IdentityHashMap<>()));
            return form;
        }
    }

    private void useSrgb(COSBase base, Set<COSBase> seen) throws IOException {
        if (base instanceof COSObject o)
            base = o.getObject();
        if (base == null || !seen.add(base))
            return;
        if (base instanceof COSDictionary d) {
            for (COSName key : new ArrayList<>(d.keySet())) {
                COSBase value = d.getDictionaryObject(key);
                if (isSrgb(value))
                    d.setItem(key, srgb());
                else
                    useSrgb(value, seen);
            }
        } else if (base instanceof COSArray a) {
            for (int i = 0; i < a.size(); ++i) {
                COSBase value = a.getObject(i);
                if (isSrgb(value))
                    a.set(i, srgb());
                else
                    useSrgb(value, seen);
            }
        }
    }

    /**
     * True for an ICCBased colour space with 3 components, the sRGB of a vector picture.
     */
    private boolean isSrgb(COSBase value) throws IOException {
        return value instanceof COSArray a && a != srgb().getCOSObject() && a.size() == 2
                && COSName.ICCBASED.equals(a.getObject(0)) && a.getObject(1) instanceof COSStream s
                && s.getInt(COSName.N) == 3;
    }

    /**
     * A vector picture that fills a square of 1 x 1, as an image. What is cropped is hidden by the box of the form; it
     * is still in the document.
     *
     * @param area The part that is shown, in the units of the picture from its upper left corner.
     */
    private PDFormXObject cropped(PDFormXObject whole, Rectangle area) throws IOException {
        PDRectangle box = whole.getBBox();
        float left = box.getLowerLeftX() + area.x;
        float bottom = box.getUpperRightY() - area.y - area.height;
        PDFormXObject form = new PDFormXObject(document);
        form.setResources(new PDResources());
        form.setBBox(new PDRectangle(left, bottom, area.width, area.height));
        Matrix m = Matrix.getScaleInstance(1f / area.width, 1f / area.height);
        m.translate(-left, -bottom);
        form.setMatrix(m.createAffineTransform());
        try (PDFormContentStream cs = new PDFormContentStream(form)) {
            cs.drawForm(whole);
        }
        return form;
    }

    /**
     * The pictures that are in the document.
     */
    List<PictureSize> pictures() {
        return images.values().stream().map(m -> m.made().size()).toList();
    }

    private static BufferedImage read(LayoutImage data, Crop crop) throws IOException {
        BufferedImage img = ImageIO.read(new ByteArrayInputStream(data.data()));
        if (img == null)
            throw new IOException("not readable");
        if (crop != null) {
            Rectangle r = crop.area(img.getWidth(), img.getHeight());
            img = img.getSubimage(r.x, r.y, r.width, r.height);
        }
        return LayoutImage.PNG.equals(data.format()) ? grayToRgb(img) : img;
    }

    /**
     * Changes a gray picture to RGB with the same values, and keeps its transparency. Java takes gray values as linear,
     * but those of a PNG usually have the curve of sRGB. {@link LosslessFactory} gets them with
     * {@link BufferedImage#getRGB}, which converts them, or embeds the linear colour space of Java if the picture is
     * transparent: both ways it would get too bright. Gray JPEGs are written with their own values.
     *
     * @return The given picture if it isn't gray. One with a palette has RGB colours, also if they are gray.
     */
    static BufferedImage grayToRgb(BufferedImage img) {
        ColorModel model = img.getColorModel();
        if (!(model instanceof ComponentColorModel) || model.getColorSpace().getType() != ColorSpace.TYPE_GRAY)
            return img;
        int width = img.getWidth(), height = img.getHeight();
        Raster raster = img.getRaster();
        boolean alpha = model.hasAlpha();
        // 8 or 16 bits for each sample.
        double max = (1 << model.getComponentSize(0)) - 1;
        BufferedImage rgb = new BufferedImage(width, height,
                alpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        int[] row = new int[width];
        for (int y = 0; y < height; ++y) {
            for (int x = 0; x < width; ++x) {
                int gray = (int) Math.round(raster.getSample(x, y, 0) * 255 / max);
                int opacity = alpha ? (int) Math.round(raster.getSample(x, y, 1) * 255 / max) : 255;
                row[x] = opacity << 24 | gray << 16 | gray << 8 | gray;
            }
            rgb.setRGB(0, y, width, 1, row, 0, width);
        }
        return rgb;
    }

    private PDImageXObject embed(BufferedImage img, String format) throws IOException {
        return LayoutImage.JPEG.equals(format) ? JPEGFactory.createFromImage(document, plain(img), JPEG_QUALITY)
                : LosslessFactory.createFromImage(document, img);
    }

    /**
     * Reduces a picture to the resolution that is needed, see {@link Element#dpi}.
     *
     * @return The original one if it has no more pixels than needed, or if it doesn't get smaller: the edges of a
     * drawing with few colours get many more colours.
     */
    private PDImageXObject reduced(Element e, LayoutImage data, PDImageXObject original) throws IOException {
        int width = neededWidth(e, original.getWidth(), original.getHeight());
        if (width >= original.getWidth())
            return original;
        int height = Math.max(1, (int) Math.round((double) original.getHeight() * width / original.getWidth()));
        BufferedImage img;
        try {
            img = read(data, e.crop);
        } catch (IOException ex) {
            // A JPEG that can only be used as it is.
            return original;
        }
        PDImageXObject reduced = embed(scaled(img, width, height), data.format());
        return bytes(reduced) < bytes(original) ? reduced : original;
    }

    /**
     * The width that is needed, in pixels. The picture is embedded once, so the element that needs most decides.
     *
     * @param width  The original width in pixels.
     * @param height The original height in pixels.
     */
    private int neededWidth(Element element, int width, int height) {
        double needed = 0;
        for (Element e : layout.fields)
            if (isSamePicture(e, element)) {
                float[] turned = turnedSize(e, width, height);
                double scale = Math.min(Rect.toPoints(e.rect.width()) / turned[0],
                        Rect.toPoints(e.rect.height()) / turned[1]);
                needed = Math.max(needed, e.dpi == null ? width : width * scale / 72 * e.dpi);
            }
        for (Element e : layout.parts)
            if (isSamePicture(e, element)) {
                double printed = Rect.toPoints(e.width != null ? e.width : BodyFlow.DEFAULT_IMAGE_WIDTH);
                needed = Math.max(needed, e.dpi == null ? width : printed / 72 * e.dpi);
            }
        return needed == 0 ? width : (int) Math.min(width, Math.ceil(needed - 0.001));
    }

    private static boolean isSamePicture(Element a, Element b) {
        return a.type != Element.Type.TEXT && b.type != Element.Type.TEXT && Objects.equals(a.pictureName(),
                b.pictureName()) && Objects.equals(a.crop, b.crop);
    }

    /**
     * Makes a picture smaller, in steps of a half: all pixels count, otherwise thin lines would get lost. The gray of
     * a JPEG and transparency are kept.
     */
    static BufferedImage scaled(BufferedImage img, int width, int height) {
        int type = img.getColorModel().hasAlpha() ? BufferedImage.TYPE_INT_ARGB
                : img.getType() == BufferedImage.TYPE_BYTE_GRAY ? BufferedImage.TYPE_BYTE_GRAY
                : BufferedImage.TYPE_INT_RGB;
        BufferedImage result = img;
        do {
            int w = Math.max(width, (result.getWidth() + 1) / 2);
            int h = Math.max(height, (result.getHeight() + 1) / 2);
            BufferedImage step = new BufferedImage(w, h, type);
            Graphics2D g = step.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(result, 0, 0, w, h, null);
            g.dispose();
            result = step;
        } while (result.getWidth() > width || result.getHeight() > height);
        return result;
    }

    /**
     * The size of a picture in the PDF, with its transparency.
     */
    private static long bytes(PDImageXObject image) throws IOException {
        PDImageXObject mask = image.getSoftMask();
        return image.getCOSObject().getLength() + (mask == null ? 0 : mask.getCOSObject().getLength());
    }

    /**
     * A copy of the picture of a JPEG as sRGB or gray: others can't be written as JPEG again.
     */
    private static BufferedImage plain(BufferedImage img) {
        BufferedImage copy = new BufferedImage(img.getWidth(), img.getHeight(),
                img.getType() == BufferedImage.TYPE_BYTE_GRAY ? BufferedImage.TYPE_BYTE_GRAY : BufferedImage.TYPE_INT_RGB);
        Graphics2D g = copy.createGraphics();
        g.drawImage(img, 0, 0, null);
        g.dispose();
        return copy;
    }

    /**
     * The ICCBased sRGB colour space of the document, one ICC stream for all uses.
     */
    PDColorSpace srgb() throws IOException {
        if (srgb == null) {
            COSStream stream = document.getDocument().createCOSStream();
            try (InputStream icc = PdfStandard.openSrgbProfile();
                 OutputStream os = stream.createOutputStream(COSName.FLATE_DECODE)) {
                icc.transferTo(os);
            }
            stream.setInt(COSName.N, 3);
            COSArray array = new COSArray();
            array.add(COSName.ICCBASED);
            array.add(stream);
            srgb = PDICCBased.create(array, null);
        }
        return srgb;
    }

    /**
     * The content stream of a page with the coordinates of the displayed page: the origin in the lower left corner of
     * the visible page, also if the page is rotated or its crop box doesn't start at 0, 0.
     */
    static final class Canvas {
        final PDPageContentStream cs;
        /**
         * Width and height of the displayed page in points.
         */
        final float width, height;
        private final Overlay owner;
        private final int pageNumber;
        /**
         * The element the text that is drawn now belongs to, see {@link Placement}.
         */
        private boolean fixed;
        private int index = -1;
        boolean label;
        /**
         * How far the elements that are drawn now move down in mm, see {@link Element#closeGap}.
         */
        double shift;

        /**
         * @param owner      Receives the placements of what is drawn.
         * @param pageNumber The number of the page (1-based).
         */
        Canvas(PDPageContentStream cs, PDPage page, Overlay owner, int pageNumber) throws IOException {
            this.cs = cs;
            this.owner = owner;
            this.pageNumber = pageNumber;
            PDRectangle box = page.getCropBox();
            float llx = box.getLowerLeftX(), lly = box.getLowerLeftY(), w = box.getWidth(), h = box.getHeight();
            int rotation = ((page.getRotation() % 360) + 360) % 360;
            Matrix m = switch (rotation) {
                case 90 -> new Matrix(0, 1, -1, 0, llx + w, lly);
                case 180 -> new Matrix(-1, 0, 0, -1, llx + w, lly + h);
                case 270 -> new Matrix(0, -1, 1, 0, llx, lly + h);
                default -> new Matrix(1, 0, 0, 1, llx, lly);
            };
            boolean turned = rotation == 90 || rotation == 270;
            width = turned ? h : w;
            height = turned ? w : h;
            cs.transform(m);
            cs.setNonStrokingColor(0f);
        }

        /**
         * A rectangle of the layout in the coordinates of the canvas.
         */
        PDRectangle box(Rect r) {
            float w = (float) Rect.toPoints(r.width());
            float h = (float) Rect.toPoints(r.height());
            return new PDRectangle((float) Rect.toPoints(r.x()), height - (float) Rect.toPoints(r.y() + shift) - h, w, h);
        }

        /**
         * The element the following texts belong to.
         *
         * @param fixed True for an element of {@link Layout#fields}, false for one of {@link Layout#parts}.
         */
        void target(boolean fixed, int index) {
            this.fixed = fixed;
            this.index = index;
            this.label = false;
        }

        /**
         * Records a drawn area (in the coordinates of the canvas) for the current element.
         */
        void place(float x, float top, float w, float h) {
            if (index >= 0)
                owner.place(fixed, index, label, pageNumber, new Rectangle2D.Double(x, height - top, w, h));
        }

        void text(PDFont font, float size, float x, float baseline, String text) throws IOException {
            if (text.isEmpty())
                return;
            float ascent = TextLayout.ascent(font, size);
            place(x, baseline + ascent, TextLayout.width(font, size, text), ascent + TextLayout.descent(font, size));
            cs.beginText();
            cs.setFont(font, size);
            cs.newLineAtOffset(x, baseline);
            cs.showText(text);
            cs.endText();
        }
    }
}
