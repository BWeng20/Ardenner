package com.bw.ardenner.template;

import com.bw.ardenner.I18n;
import com.bw.ardenner.PdfTagger;
import com.bw.ardenner.Redactor;
import com.bw.ardenner.fonts.PdfFonts;
import com.bw.ardenner.template.model.Element;
import com.bw.ardenner.template.model.Layout;
import com.bw.ardenner.template.model.FieldDef;
import com.bw.ardenner.template.model.Rect;
import com.bw.ardenner.template.model.Region;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;

import java.awt.geom.Rectangle2D;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Checks a template: the PDF of the letterhead and its layout, for every kind of document. No UI involved.<br>
 * It sees no content: the data of a document is checked elsewhere (see below). Use it through
 * {@link DocumentType#check}, which adds the checks of the kind.<br>
 * Errors stop the generation; warnings and infos are shown to the user.
 *
 * <h2>The PDF</h2>
 * <ul>
 * <li>It can't be read, or needs a password: error.</li>
 * <li>It has no pages: error.</li>
 * <li>Its number of pages or the size of its first page is not the one the layout was made for
 * ({@link Layout#pageCount}, {@link Layout#pageWidth}, {@link Layout#pageHeight}, ±0.5 mm): the layout belongs to
 * another letterhead, error.</li>
 * <li>It is tagged: the tags are removed when it is printed on, info.</li>
 * <li>A font is not embedded and can't be replaced: error.</li>
 * </ul>
 *
 * <h2>Paper and following pages</h2>
 * The pages are first fitted to the paper of the layout ({@link PageFit}), all checks after this use the
 * positions as they are printed.
 * <ul>
 * <li>The letterhead doesn't fit on the paper ({@link Layout#paper}, {@link Layout#paperPosition}), on the first or
 * the following pages: warning.</li>
 * <li>The page of the following pages ({@link Layout#continuation}): {@code TEMPLATE} needs a second page in the
 * PDF, {@code PDF} needs the separate PDF ({@link Layout#continuationPdf}) with pages, else error. {@code PAGE1} uses
 * the first page again, {@code BLANK} an empty page.</li>
 * </ul>
 *
 * <h2>The elements</h2>
 * <ul>
 * <li>A fixed element or its shown label is not on its page: error. It lies on text of the letterhead: warning.</li>
 * <li>The id of a field is not in the {@link com.bw.ardenner.template.model.FieldCatalog} of the kind: error.</li>
 * <li>A field that may only flow (e.g. a table) is fixed, or a field that may only be fixed (e.g. the page number)
 * is in the body: error, see {@link FieldDef.Placement}.</li>
 * <li>A field is twice in the body: error.</li>
 * <li>The picture of an element is not in {@link Layout#images}: error.</li>
 * <li>A text or label that is a template, in each language: an unknown field, a wrong format or a missing bracket,
 * see {@link TextTemplate#parse}: error.</li>
 * </ul>
 *
 * <h2>The body</h2>
 * <ul>
 * <li>There are parts but no region on the first page: error.</li>
 * <li>A region is not on its page: error. It lies on text of the letterhead: warning.</li>
 * </ul>
 *
 * <h2>Checked elsewhere</h2>
 * <ul>
 * <li>The checks of a kind: {@link DocumentType#check(Layout, List)}, e.g. of what a field needs besides it, or of
 * the columns of a table.</li>
 * <li>The content, when it is rendered ({@link TemplateEngine}): a value that doesn't fit, a field of the layout
 * without a value, and the notes of the content ({@link DocumentContent}), e.g. why a field has no value.</li>
 * <li>The data itself, by the kind.</li>
 * </ul>
 */
public final class TemplateCheck {

    /**
     * Two-page sizes differ if they differ by more than this (mm).
     */
    private static final double SIZE_TOLERANCE = 0.5;

    private static final Pattern WORD = Pattern.compile("\\S+");

    private TemplateCheck() {
    }

    /**
     * True if one of the problems is an error.
     */
    public static boolean hasErrors(List<Problem> problems) {
        return problems.stream().anyMatch(p -> p.severity() == Problem.Severity.ERROR);
    }

    /**
     * Checks a template with a layout.
     *
     * @param template The template PDF.
     * @param layout   The layout.
     */
    public static List<Problem> check(byte[] template, Layout layout) {
        List<Problem> problems = new ArrayList<>();
        try (PDDocument document = Loader.loadPDF(template)) {
            check(document, layout, problems);
        } catch (InvalidPasswordException e) {
            problems.add(error("template.check.encrypted"));
        } catch (IOException e) {
            problems.add(error("template.check.unreadable", e.getMessage()));
        }
        return problems;
    }

    private static void check(PDDocument document, Layout layout, List<Problem> problems) throws IOException {
        int pages = document.getNumberOfPages();
        if (pages == 0) {
            problems.add(error("template.check.noPages"));
            return;
        }
        PDPage first = document.getPage(0);
        double[] size = sizeMm(first);
        if (layout.pageCount != null && layout.pageWidth != null && layout.pageHeight != null
                && (layout.pageCount != pages || Math.abs(layout.pageWidth - size[0]) > SIZE_TOLERANCE
                || Math.abs(layout.pageHeight - size[1]) > SIZE_TOLERANCE))
            problems.add(error("template.check.otherFile", layout.pageCount, mm(layout.pageWidth),
                    mm(layout.pageHeight), pages, mm(size[0]), mm(size[1])));
        if (PdfTagger.isTagged(document))
            problems.add(info("template.check.tagsRemoved"));
        for (PdfFonts.FontInfo font : PdfFonts.list(document)) {
            String reason = font.embedded() ? null : font.cannotReplaceReason();
            if (reason != null)
                problems.add(error("template.check.font", font.name(), reason));
        }

        // From here on: the pages as they are printed, the positions of the layout are on them.
        boolean cutOff = PageFit.isCutOff(size[0], size[1], layout.paper, layout.paperPosition);
        double[] secondSize = pages >= 2 ? sizeMm(document.getPage(1)) : null;
        PageFit.apply(document, layout, false);
        // The object of a page remembers its size before.
        first = document.getPage(0);
        size = sizeMm(first);

        // The page of the following pages: its size and its text.
        PDDocument otherDocument = null;
        try {
            PDPage nextPage = null;
            Layout.Continuation continuation = layout.continuation;
            if (continuation == null && pages >= 2)
                continuation = Layout.Continuation.TEMPLATE;
            if (continuation == Layout.Continuation.TEMPLATE) {
                if (pages >= 2) {
                    nextPage = document.getPage(1);
                    cutOff |= PageFit.isCutOff(secondSize[0], secondSize[1], layout.nextPaper,
                            layout.nextPaperPosition);
                } else
                    problems.add(error("template.check.noPage2"));
            } else if (continuation == Layout.Continuation.PAGE1) {
                nextPage = first;
            } else if (continuation == Layout.Continuation.PDF) {
                otherDocument = loadContinuation(layout, problems);
                if (otherDocument != null) {
                    double[] otherSize = sizeMm(otherDocument.getPage(0));
                    cutOff |= PageFit.isCutOff(otherSize[0], otherSize[1], layout.nextPaper,
                            layout.nextPaperPosition);
                    PageFit.apply(otherDocument, layout, true);
                    nextPage = otherDocument.getPage(0);
                }
            }
            if (cutOff)
                problems.add(new Problem(Problem.Severity.WARNING, I18n.t("template.check.cutOff"), null));
            double[] nextSize = nextPage == null ? size : sizeMm(nextPage);
            List<Redactor.Region> words = Redactor.findText(document, WORD);
            List<Rectangle2D> firstText = text(words, 1, first);
            List<Rectangle2D> nextText = List.of();
            if (nextPage == first)
                nextText = firstText;
            else if (nextPage != null && otherDocument == null)
                nextText = text(words, 2, nextPage);
            else if (nextPage != null)
                nextText = text(Redactor.findText(otherDocument, WORD), 1, nextPage);
            checkElements(layout, problems, size, nextSize, firstText, nextText);
        } finally {
            if (otherDocument != null)
                otherDocument.close();
        }
    }

    private static PDDocument loadContinuation(Layout layout, List<Problem> problems) {
        if (layout.continuationPdf != null) {
            try {
                PDDocument other = Loader.loadPDF(layout.continuationPdf);
                if (other.getNumberOfPages() > 0)
                    return other;
                other.close();
            } catch (IOException e) {
                // Reported below.
            }
        }
        problems.add(error("template.check.continuationMissing"));
        return null;
    }

    private static void checkElements(Layout layout, List<Problem> problems, double[] size, double[] nextSize,
                                      List<Rectangle2D> firstText, List<Rectangle2D> nextText) {
        // A field may have several regions, and be in the body too.
        for (Element e : layout.fields) {
            checkKind(layout, e, true, problems);
            double[] s = e.next ? nextSize : size;
            List<Rectangle2D> text = e.next ? nextText : firstText;
            checkRect(layout, e, e.rect, s, text, problems);
            if (e.label != null && e.label.rect != null && e.isLabelShown(layout.fields()))
                checkRect(layout, e, e.label.rect, s, text, problems);
        }
        Set<String> flowingIds = new HashSet<>();
        for (Element e : layout.parts) {
            checkKind(layout, e, false, problems);
            if (e.type == Element.Type.FIELD && !flowingIds.add(e.id))
                problems.add(error(layout, e, "template.check.duplicate"));
        }
        for (Element e : layout.fields)
            checkTexts(layout, e, problems);
        for (Element e : layout.parts)
            checkTexts(layout, e, problems);
        if (!layout.parts.isEmpty() && layout.region(false) == null)
            problems.add(error("template.check.noBody"));
        for (Region r : layout.regions) {
            String name = I18n.t("template.check.body");
            double[] s = r.next() ? nextSize : size;
            if (!r.rect().isInside(s[0], s[1]))
                problems.add(new Problem(Problem.Severity.ERROR, I18n.t("template.check.outsidePage", name), name));
            else if (containsText(r.rect(), r.next() ? nextText : firstText))
                problems.add(new Problem(Problem.Severity.WARNING, I18n.t("template.check.templateText", name), name));
        }
    }

    /**
     * Checks the fields in the text (in all languages) and in the label of an element.
     */
    private static void checkTexts(Layout layout, Element e, List<Problem> problems) {
        List<String> texts = new ArrayList<>();
        if (e.type == Element.Type.TEXT && e.template)
            texts.addAll(e.text.values());
        if (e.isLabelShown(layout.fields()) && e.label != null && e.label.template && e.label.text != null)
            texts.add(e.label.text);
        for (String text : texts) {
            try {
                TextTemplate.parse(text, layout.fields().textFields());
            } catch (IllegalArgumentException ex) {
                problems.add(new Problem(Problem.Severity.ERROR,
                        I18n.t("template.text.error", text, ex.getMessage()), e, 0));
            }
        }
    }

    /**
     * Checks the id, the placement and the picture of an element.
     */
    private static void checkKind(Layout layout, Element e, boolean fixed, List<Problem> problems) {
        switch (e.type) {
            case FIELD -> {
                FieldDef f = e.field(layout.fields());
                if (f == null)
                    problems.add(error(layout, e, "template.check.unknownField"));
                else if (fixed && f.placement == FieldDef.Placement.FLOWING_ONLY)
                    problems.add(error(layout, e, "template.check.flowingOnly"));
                else if (!fixed && f.placement == FieldDef.Placement.FIXED_ONLY)
                    problems.add(error(layout, e, "template.check.fixedOnly"));
            }
            case IMAGE -> {
                if (!layout.images.containsKey(e.image))
                    problems.add(error(layout, e, "template.check.missingImage"));
            }
            case TEXT -> {
            }
        }
    }

    private static void checkRect(Layout layout, Element e, Rect rect, double[] size, List<Rectangle2D> text,
                                  List<Problem> problems) {
        if (!rect.isInside(size[0], size[1]))
            problems.add(error(layout, e, "template.check.outsidePage"));
        else if (containsText(rect, text))
            problems.add(new Problem(Problem.Severity.WARNING,
                    I18n.t("template.check.templateText", layout.name(e, I18n.getLocale())), e, 0));
    }

    private static boolean containsText(Rect rect, List<Rectangle2D> text) {
        Rectangle2D r = rect.toPoints();
        for (Rectangle2D t : text)
            if (r.intersects(t))
                return true;
        return false;
    }

    /**
     * The areas of the text of a page in points from the top left corner of the displayed page.
     */
    private static List<Rectangle2D> text(List<Redactor.Region> words, int pageNb, PDPage page) {
        List<Rectangle2D> result = new ArrayList<>();
        PDRectangle box = page.getCropBox();
        for (Redactor.Region r : words)
            if (r.pageNb == pageNb) {
                Rectangle2D view = Redactor.pageToView(r.area, box, page.getRotation());
                // findText adds a point of margin around each line, don't let it touch a neighbouring region.
                result.add(new Rectangle2D.Double(view.getX() + 1, view.getY() + 1,
                        Math.max(0, view.getWidth() - 2), Math.max(0, view.getHeight() - 2)));
            }
        return result;
    }

    /**
     * Width and height of the displayed page in mm.
     */
    public static double[] sizeMm(PDPage page) {
        PDRectangle box = page.getCropBox();
        double w = Rect.toMm(box.getWidth());
        double h = Rect.toMm(box.getHeight());
        int rotation = ((page.getRotation() % 360) + 360) % 360;
        return rotation == 90 || rotation == 270 ? new double[]{h, w} : new double[]{w, h};
    }

    private static String mm(double v) {
        return String.format(Locale.ROOT, "%.0f", v);
    }

    private static Problem error(String key, Object... args) {
        return new Problem(Problem.Severity.ERROR, I18n.t(key, args), null);
    }

    private static Problem error(Layout layout, Element e, String key) {
        return new Problem(Problem.Severity.ERROR, I18n.t(key, layout.name(e, I18n.getLocale())), e, 0);
    }

    private static Problem info(String key, Object... args) {
        return new Problem(Problem.Severity.INFO, I18n.t(key, args), null);
    }
}
