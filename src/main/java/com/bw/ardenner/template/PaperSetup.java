package com.bw.ardenner.template;

import com.bw.ardenner.template.model.Layout;
import com.bw.ardenner.template.model.PageSize;
import com.bw.ardenner.template.model.Position;
import com.bw.ardenner.template.model.Rect;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;

import java.io.IOException;
import java.util.Objects;

/**
 * Changes the paper of a layout, or the source of its following pages. A layout has one arrangement, for the paper that
 * is set: all elements are always taken along, nothing is kept for the paper before.<br>
 * The following pages have a paper of their own if they are made from a page of their own (page 2 of the template or
 * another PDF). If they are made from page 1 or are empty, they have the paper of page 1.
 */
public final class PaperSetup {

    private final Layout layout;
    private final boolean blank;
    private final int pages;
    /**
     * The sizes of the first two pages of the template in mm, null if there is no such page.
     */
    private final double[] first, second;

    /**
     * @param layout   The layout to change.
     * @param template The template PDF.
     * @param blank    True for the generated empty page: there is no letterhead the elements could follow.
     */
    public PaperSetup(Layout layout, byte[] template, boolean blank) throws IOException {
        this.layout = layout;
        this.blank = blank;
        try (PDDocument document = Loader.loadPDF(template)) {
            pages = document.getNumberOfPages();
            first = pages > 0 ? TemplateCheck.sizeMm(document.getPage(0)) : null;
            second = pages > 1 ? TemplateCheck.sizeMm(document.getPage(1)) : null;
        }
    }

    /**
     * Checks if the following pages are made from a page of their own, so they have their own paper.
     */
    public boolean isSeparate() {
        Layout.Continuation source = TemplateEngine.source(layout, pages, layout.continuationPdf != null);
        return source == Layout.Continuation.TEMPLATE || source == Layout.Continuation.PDF;
    }

    /**
     * The paper that is set.
     *
     * @param next True for the following pages.
     * @return Null for the size of the template.
     */
    public PageSize paper(boolean next) {
        if (next && isSeparate())
            return layout.nextPaper;
        return blank ? BlankTemplate.paper(layout) : layout.paper;
    }

    /**
     * Where the page of the template is placed on the paper, null if it is scaled to fit.
     */
    public Position position(boolean next) {
        return next && isSeparate() ? layout.nextPaperPosition : layout.paperPosition;
    }

    /**
     * The size of the page of the template in mm.
     *
     * @param next True for the page the following pages are made from.
     * @return Null if the PDF of the following pages can't be read.
     */
    public double[] templateSize(boolean next) {
        if (!next || !isSeparate())
            return first;
        if (layout.continuation != Layout.Continuation.PDF)
            return second;
        if (layout.continuationPdf == null)
            return null;
        try (PDDocument document = Loader.loadPDF(layout.continuationPdf)) {
            return document.getNumberOfPages() > 0 ? TemplateCheck.sizeMm(document.getPage(0)) : null;
        } catch (IOException e) {
            // Reported by the check.
            return null;
        }
    }

    /**
     * Sets the paper of page 1, and of the following pages if they have none of their own.
     *
     * @param paper    Null for the size of the template.
     * @param position Where the page of the template is placed in its original size, null to scale it to fit.
     * @param nextToo  True to set it for the following pages, too, if they have their own.
     */
    public void setPaper(PageSize paper, Position position, boolean nextToo) {
        LayoutResizer.Sheet before = sheet(false), nextBefore = sheet(true);
        Rect nextRegion = TemplateEngine.nextRegion(layout, layout.continuation);
        layout.paper = paper;
        layout.paperPosition = position;
        if (nextToo || !isSeparate())
            copyToNext();
        transfer(before, nextBefore, sheet(true), nextRegion);
    }

    /**
     * Sets the paper of the following pages, only if they have their own ({@link #isSeparate()}).
     */
    public void setNextPaper(PageSize paper, Position position) {
        if (!isSeparate())
            throw new IllegalStateException("The following pages have the paper of page 1");
        LayoutResizer.Sheet before = sheet(false), nextBefore = sheet(true);
        Rect nextRegion = TemplateEngine.nextRegion(layout, layout.continuation);
        layout.nextPaper = paper;
        layout.nextPaperPosition = position;
        transfer(before, nextBefore, sheet(true), nextRegion);
    }

    /**
     * Sets the source of the following pages. Their elements are taken along if the page has another size then. They
     * don't follow the letterhead: it is another one.
     *
     * @param source Null for the default.
     * @param pdf    The PDF, only for {@link Layout.Continuation#PDF}: its first page is stored in the layout.
     * @throws IOException If the PDF can't be read.
     */
    public void setContinuation(Layout.Continuation source, byte[] pdf) throws IOException {
        byte[] page = source == Layout.Continuation.PDF ? TemplateFile.firstPage(pdf) : null;
        LayoutResizer.Sheet before = sheet(false), nextBefore = sheet(true);
        Rect nextRegion = TemplateEngine.nextRegion(layout, layout.continuation);
        layout.continuation = source;
        layout.continuationPdf = page;
        if (!isSeparate())
            copyToNext();
        LayoutResizer.Sheet nextAfter = sheet(true);
        transfer(before, withoutLetterhead(nextBefore), withoutLetterhead(nextAfter), nextRegion);
    }

    /**
     * Fits another layout, e.g. a preset, to the paper of this one. Only its elements, body regions and sizes are
     * changed.
     *
     * @param preset The layout.
     * @param size   The page it is made for.
     */
    public void fit(Layout preset, PageSize size) {
        LayoutResizer.Sheet before = LayoutResizer.Sheet.of(size.width(), size.height(), null, null);
        LayoutResizer.Sheet after = target(false, size), nextAfter = target(true, size);
        LayoutResizer.transfer(preset, before, after, before, nextAfter == null ? before : nextAfter,
                TemplateEngine.nextRegion(preset, layout.continuation));
    }

    /**
     * The page as it is printed. The preset only follows the letterhead if it is made for a letterhead of that size.
     */
    private LayoutResizer.Sheet target(boolean next, PageSize size) {
        LayoutResizer.Sheet sheet = sheet(next);
        double[] template = templateSize(next);
        return template != null && LayoutResizer.isSameSize(template[0], template[1], size.width(), size.height())
                ? sheet : withoutLetterhead(sheet);
    }

    private void copyToNext() {
        layout.nextPaper = layout.paper;
        layout.nextPaperPosition = layout.paperPosition;
    }

    private void transfer(LayoutResizer.Sheet before, LayoutResizer.Sheet nextBefore, LayoutResizer.Sheet nextAfter,
                          Rect nextRegion) {
        // A PDF that can't be read: its size is not known, so the elements of the following pages stay.
        boolean known = nextBefore != null && nextAfter != null;
        LayoutResizer.transfer(layout, before, sheet(false), known ? nextBefore : before, known ? nextAfter : before,
                nextRegion);
    }

    /**
     * The page as it is printed now.
     *
     * @return Null if its size is not known: it is the one of a PDF that can't be read.
     */
    private LayoutResizer.Sheet sheet(boolean next) {
        PageSize paper = paper(next);
        boolean empty = blank && !(next && isSeparate());
        double[] size = empty ? null : templateSize(next);
        if (size != null)
            return LayoutResizer.Sheet.of(size[0], size[1], paper, position(next));
        return paper == null ? null : new LayoutResizer.Sheet(paper.width(), paper.height(), null);
    }

    private static LayoutResizer.Sheet withoutLetterhead(LayoutResizer.Sheet sheet) {
        return sheet == null ? null : new LayoutResizer.Sheet(sheet.width(), sheet.height(), null);
    }

    /**
     * Checks if the following pages have the same setting as the given one.
     */
    public boolean isNext(PageSize paper, Position position) {
        return Objects.equals(paper(true), paper) && Objects.equals(position(true), position);
    }
}
