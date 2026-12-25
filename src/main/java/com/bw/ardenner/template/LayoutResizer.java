package com.bw.ardenner.template;

import com.bw.ardenner.template.model.Element;
import com.bw.ardenner.template.model.Guide;
import com.bw.ardenner.template.model.Layout;
import com.bw.ardenner.template.model.PageSize;
import com.bw.ardenner.template.model.Position;
import com.bw.ardenner.template.model.Rect;
import com.bw.ardenner.template.model.Region;
import com.bw.ardenner.template.model.TableStyle;

import java.util.ArrayList;
import java.util.List;

/**
 * Takes the elements of a layout along when its pages get another size, see {@link PaperSetup}. Page 1 and the
 * following pages can change differently.
 */
final class LayoutResizer {

    /**
     * The limits of font sizes in the layout editor, in points.
     */
    private static final double MIN_SIZE = 5, MAX_SIZE = 36;

    /**
     * An element that takes at least this part of the width of the page keeps its distance to both edges.
     */
    private static final double WIDE = 0.6;

    /**
     * An element is at the right if its distance to the right edge is less than this part of the width of the page. The
     * middle of the page doesn't tell: on a wide page, columns that belong to the left side reach beyond it.
     */
    private static final double NEAR = 0.2;

    private LayoutResizer() {
    }

    /**
     * A page as it is printed.
     *
     * @param width      Its width in mm.
     * @param height     Its height in mm.
     * @param letterhead Where the letterhead is on it. Null if the elements can't follow it: there is none, or a part
     *                   of it is outside of the page.
     */
    record Sheet(double width, double height, PageFit.Fit letterhead) {

        /**
         * A page with a letterhead.
         *
         * @param width    The width of the letterhead in mm.
         * @param height   The height of the letterhead in mm.
         * @param paper    See {@link Layout#paper}.
         * @param position See {@link Layout#paperPosition}.
         */
        static Sheet of(double width, double height, PageSize paper, Position position) {
            if (paper == null)
                return new Sheet(width, height, PageFit.of(width, height, null, null));
            return new Sheet(paper.width(), paper.height(), PageFit.isCutOff(width, height, paper, position) ? null
                    : PageFit.of(width, height, paper, position));
        }

        private boolean isSameSize(Sheet other) {
            return LayoutResizer.isSameSize(width, height, other.width, other.height);
        }

        private boolean isChangedBy(Sheet after) {
            return !equals(after) && (!isSameSize(after) || letterhead != null && after.letterhead != null);
        }
    }

    /**
     * Pages that differ less are the same, e.g. A4 in mm and in whole points.
     */
    static boolean isSameSize(double width, double height, double otherWidth, double otherHeight) {
        return Math.abs(width - otherWidth) < 0.5 && Math.abs(height - otherHeight) < 0.5;
    }

    /**
     * Adapts a layout to changed pages: moves and scales its elements, body regions and guides so that they fit the
     * pages as they are printed now. Page 1 and the following pages are handled separately, each one only if its page
     * changed. A page has changed if it got another size, or if its letterhead was moved or scaled on it. Getting or
     * losing a letterhead on a page of the same size is no change.<br>
     * The elements of a changed page:
     * <ol>
     * <li>follow the letterhead if it is completely on the page before and after: they are scaled and moved exactly
     * as the letterhead, so they keep their place on it. If that would push something off the page that was on it,
     * the next step is used instead, except if the page kept its size.</li>
     * <li>are fitted to the new size of the page otherwise, see {@link #adapt}.</li>
     * </ol>
     * Then the fonts, the table and the pictures are scaled by the factor of page 1: the body begins on page 1 and
     * continues on the following pages, its content has only one size. The layout has only one font size, so elements
     * of the following pages that use it get a size of their own if their page was scaled differently.<br>
     * Without a body region of its own, the following pages derive theirs from the one of page 1. If page 1 and the
     * following pages change differently, that no longer gives the right result, so the derived region is added to the
     * layout first and changes with the following pages.
     *
     * @param l          The layout, changed in place.
     * @param before     Page 1 before the change.
     * @param after      Page 1 after the change.
     * @param nextBefore The following pages before the change.
     * @param nextAfter  The following pages after the change.
     * @param nextRegion The body region of the following pages before the change, as {@link TemplateEngine#nextRegion}
     *                   gives it. Null if there is no body.
     */
    static void transfer(Layout l, Sheet before, Sheet after, Sheet nextBefore, Sheet nextAfter, Rect nextRegion) {
        if (!before.isChangedBy(after) && !nextBefore.isChangedBy(nextAfter))
            return;
        boolean same = before.equals(nextBefore) && after.equals(nextAfter);
        if (!same && l.region(true) == null && nextRegion != null)
            l.regions.add(new Region(true, nextRegion));
        double bodyEnd = l.region(false) != null ? l.region(false).rect().bottom() : before.height * 0.8;
        double nextEnd = l.region(true) != null ? l.region(true).rect().bottom()
                : nextRegion != null ? nextRegion.bottom() : nextBefore.height * 0.8;
        double factor = transfer(l, false, before, after, bodyEnd);
        double nextFactor = transfer(l, true, nextBefore, nextAfter, nextEnd);
        sizes(l, factor, nextFactor);
    }

    /**
     * Adapts the elements, the body region and the guides of one kind of page, see above. The fonts are not changed.
     *
     * @param next    True for the following pages, false for page 1.
     * @param before  The page before the change.
     * @param after   The page after the change.
     * @param bodyEnd The lower edge of the body region before the change, in mm. Without a body region it is at 80 % of
     *                the height of the page. What is below it stays at the bottom of the page, see {@link #adapt}.
     * @return The factor by which the elements got bigger (above 1) or smaller (below 1), 1 if the page didn't
     * change.
     */
    private static double transfer(Layout l, boolean next, Sheet before, Sheet after, double bodyEnd) {
        if (!before.isChangedBy(after))
            return 1;
        if (before.letterhead != null && after.letterhead != null) {
            double factor = after.letterhead.scale() / before.letterhead.scale();
            double dx = after.letterhead.x() - before.letterhead.x() * factor;
            double dy = after.letterhead.y() - before.letterhead.y() * factor;
            if (before.isSameSize(after) || staysInside(l, next, before, after, factor, dx, dy)) {
                follow(l, next, factor, dx, dy);
                return factor;
            }
        }
        return adapt(l, next, before, after, bodyEnd);
    }

    /**
     * Checks if nothing leaves the page that was on it before.
     */
    private static boolean staysInside(Layout l, boolean next, Sheet before, Sheet after, double factor, double dx,
                                       double dy) {
        List<Rect> rects = new ArrayList<>();
        for (Element e : l.fields)
            if (e.next == next) {
                rects.add(e.rect);
                if (e.label != null && e.label.rect != null)
                    rects.add(e.label.rect);
            }
        if (l.region(next) != null)
            rects.add(l.region(next).rect());
        for (Rect r : rects)
            if (r.isInside(before.width, before.height)
                    && !scaled(r, factor, dx, dy).isInside(after.width, after.height))
                return false;
        return true;
    }

    /**
     * Scales and moves everything in the same way, as the letterhead below it.
     */
    private static void follow(Layout l, boolean next, double factor, double dx, double dy) {
        for (Element e : l.fields)
            if (e.next == next) {
                e.rect = scaled(e.rect, factor, dx, dy);
                if (e.label != null && e.label.rect != null)
                    e.label.rect = scaled(e.label.rect, factor, dx, dy);
            }
        l.regions.replaceAll(r -> r.next() != next ? r : new Region(next, scaled(r.rect(), factor, dx, dy)));
        l.guides.replaceAll(g -> g.next() != next ? g : new Guide(next, g.vertical(),
                round(g.position() * factor + (g.vertical() ? dx : dy))));
    }

    private static Rect scaled(Rect r, double factor, double dx, double dy) {
        return new Rect(round(r.x() * factor + dx), round(r.y() * factor + dy), round(r.width() * factor),
                round(r.height() * factor));
    }

    /**
     * Fits everything to another page. There is no letterhead to follow, so the whole page is used: what is at the
     * right or below the body keeps its distance to that edge, what is wide to both sides, and the body takes the rest.
     * Text is only smaller on a small page, see {@link BlankTemplate#textScale}. Elements that would overlap now get
     * narrower.
     *
     * @param bodyEnd The lower edge of the body before.
     * @return How much smaller or bigger the elements are now.
     */
    private static double adapt(Layout l, boolean next, Sheet from, Sheet to, double bodyEnd) {
        if (from.isSameSize(to))
            return 1;
        double factor = BlankTemplate.textScale(to.width, to.height)
                / BlankTemplate.textScale(from.width, from.height);
        List<Rect> before = l.fields.stream().map(e -> e.rect).toList();
        for (Element e : l.fields) {
            if (e.next != next)
                continue;
            Rect rect = adapted(e.rect, e.align == Element.Align.RIGHT, bodyEnd, from, to, factor);
            if (e.singleLine) {
                // The return address: a small font can't get much smaller.
                double width = Math.max(rect.width(), Math.min(e.rect.width(), to.width() - rect.x() - 5));
                rect = new Rect(rect.x(), rect.y(), round(width), rect.height());
            }
            e.rect = rect;
            if (e.label != null && e.label.rect != null)
                e.label.rect = adapted(e.label.rect, false, bodyEnd, from, to, factor);
        }
        l.regions.replaceAll(region -> {
            if (region.next() != next)
                return region;
            Rect r = region.rect();
            Rect wide = adapted(r, false, Double.MAX_VALUE, from, to, factor);
            // Its upper edge stays below the head of the page, also if it was higher than the new page.
            double y = Math.min(r.y() * factor, to.height() - 10);
            double end = Math.min(to.height(), to.height() - (from.height() - r.bottom()) * factor);
            return new Region(next, new Rect(wide.x(), round(y), wide.width(), round(Math.max(10, end - y))));
        });
        separate(l, next, before);
        l.guides.replaceAll(g -> {
            if (g.next() != next)
                return g;
            double size = g.vertical() ? from.width() : from.height();
            double newSize = g.vertical() ? to.width() : to.height();
            boolean far = g.vertical() ? size - g.position() < size * NEAR : g.position() >= bodyEnd;
            return new Guide(next, g.vertical(),
                    round(far ? newSize - (size - g.position()) * factor : g.position() * factor));
        });
        return factor;
    }

    /**
     * Makes elements narrower that overlap another one at their right, if they didn't before. If a text doesn't fit any
     * more, that is reported; texts on top of each other are not.
     *
     * @param before The rectangles of {@link Layout#fields} on the other page.
     */
    private static void separate(Layout l, boolean next, List<Rect> before) {
        for (int i = 0; i < before.size(); ++i)
            for (int k = 0; k < before.size(); ++k) {
                Element left = l.fields.get(i), right = l.fields.get(k);
                if (left.next != next || right.next != next || left.rect.x() >= right.rect.x()
                        || !overlap(left.rect, right.rect) || overlap(before.get(i), before.get(k)))
                    continue;
                Rect r = left.rect;
                left.rect = new Rect(r.x(), r.y(), round(Math.max(5, right.rect.x() - 1 - r.x())), r.height());
            }
    }

    private static boolean overlap(Rect a, Rect b) {
        return Math.min(a.right(), b.right()) - Math.max(a.x(), b.x()) > 0.05
                && Math.min(a.bottom(), b.bottom()) - Math.max(a.y(), b.y()) > 0.05;
    }

    private static Rect adapted(Rect r, boolean right, double bodyEnd, Sheet from, Sheet to, double factor) {
        double width = r.width() * factor;
        double x = r.x() * factor;
        double farX = to.width() - (from.width() - r.right()) * factor;
        if (r.width() >= from.width() * WIDE)
            width = Math.max(10, farX - x);
        else if (right || from.width() - r.right() < from.width() * NEAR)
            x = farX - width;
        width = Math.min(width, to.width());
        x = Math.max(0, Math.min(x, to.width() - width));
        double height = Math.min(r.height() * factor, to.height());
        double y = r.y() >= bodyEnd - 0.5 ? to.height() - (from.height() - r.y()) * factor : r.y() * factor;
        y = Math.max(0, Math.min(y, to.height() - height));
        return new Rect(round(x), round(y), round(width), round(height));
    }

    /**
     * Scales the fonts, the table, the pictures and the distances, within the limits of the layout editor.
     */
    private static void sizes(Layout l, double factor, double nextFactor) {
        float nextSize = fontSize(l.fontSize, nextFactor);
        l.fontSize = fontSize(l.fontSize, factor);
        for (Element e : l.fields) {
            // The size of the layout is the one of page 1.
            if (e.next && e.size == null && nextSize != l.fontSize)
                e.size = nextSize;
            else
                sizes(e, e.next ? nextFactor : factor);
        }
        for (Element e : l.parts) {
            sizes(e, factor);
            if (factor == 1)
                continue;
            if (e.isCode(l.fields()))
                e.width = limit((e.width != null ? e.width : Element.DEFAULT_CODE_WIDTH) * factor,
                        Element.MIN_CODE_WIDTH, Element.MAX_CODE_WIDTH);
            else if (e.isPicture(l.fields()))
                e.width = limit((e.width != null ? e.width : BodyFlow.DEFAULT_IMAGE_WIDTH) * factor, 5, 200);
        }
        if (factor == 1)
            return;
        TableStyle style = l.tableStyle;
        style.columnScale = limit(style.columnScale * factor, TableStyle.MIN_COLUMN_SCALE, TableStyle.MAX_COLUMN_SCALE);
        style.overhang = limit(style.overhang * factor, 0, TableStyle.MAX_OVERHANG);
    }

    private static void sizes(Element e, double factor) {
        if (factor == 1)
            return;
        if (e.size != null)
            e.size = fontSize(e.size, factor);
        if (e.spaceBefore != null)
            e.spaceBefore = limit(e.spaceBefore * factor, 0, Element.MAX_SPACE);
        if (e.label != null)
            e.label.dx = limit(e.label.dx * factor, -50, 150);
    }

    private static float fontSize(float size, double factor) {
        return factor == 1 ? size : (float) limit(size * factor, MIN_SIZE, MAX_SIZE);
    }

    private static double limit(double value, double min, double max) {
        return round(Math.max(min, Math.min(max, value)));
    }

    private static double round(double value) {
        return Math.round(value * 100) / 100.0;
    }
}
