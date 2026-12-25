package com.bw.ardenner.template;

import com.bw.ardenner.I18n;
import com.bw.ardenner.PdfStandardProfile;
import com.bw.ardenner.PdfTagger;
import com.bw.ardenner.fonts.ImportedFont;
import com.bw.ardenner.fonts.ImportedFonts;
import com.bw.ardenner.template.model.Layout;
import com.bw.ardenner.template.model.Rect;
import com.bw.ardenner.template.model.Region;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Generates the visible pages of a document from a template, a layout and the content:
 * <ol>
 * <li>prepare the template ({@link TemplatePreparer}: continuation PDF, PDF/A level, tags removed)</li>
 * <li>put its pages on the paper of the layout ({@link PageFit})</li>
 * <li>lay out the body ({@link BodyFlow}), which gives the page count</li>
 * <li>build the pages: copies of page 1 of the template and of the page of the following pages</li>
 * <li>draw the fixed elements ({@link Overlay}) and the body on each page, now that the page count is known</li>
 * <li>level a: the formal structure ({@link PdfTagger#tagPages})</li>
 * </ol>
 * The kind of document adds what else it needs, e.g. attachments. Errors don't stop the drawing, so a preview shows
 * them; the caller must not use a result with errors. Several documents can be written into one PDF, see
 * {@link Target}.
 */
public final class TemplateEngine {

    private TemplateEngine() {
    }

    /**
     * The result.
     *
     * @param pdf          The generated PDF, null if {@link #choiceNeeded}.
     * @param pageCount    The number of pages of the document.
     * @param problems     Errors and warnings with element and page.
     * @param choiceNeeded True if the document needs more than one page and the source of the following pages is not
     *                     known: the template has one page and the layout has no {@link Layout#continuation} (or the
     *                     PDF it names can't be read). The user has to choose, then the engine runs again.
     * @param placements   Where labels and values were drawn (for the layout editor), empty if there is no PDF.
     * @param pictures     The pictures of the layout that are in the PDF and their sizes, empty if there is no PDF.
     */
    public record Result(byte[] pdf, int pageCount, List<Problem> problems, boolean choiceNeeded,
                         List<Placement> placements, List<PictureSize> pictures) {
        public boolean hasErrors() {
            return choiceNeeded || problems.stream().anyMatch(p -> p.severity() == Problem.Severity.ERROR);
        }
    }

    /**
     * Generates the pages with the imported fonts of the user.
     */
    public static Result render(byte[] template, Layout layout, DocumentContent content, Locale language,
                                PdfStandardProfile level) throws IOException {
        return render(template, layout, content, language, level, ImportedFonts.fonts());
    }

    /**
     * Generates the pages.
     *
     * @param template The template PDF.
     * @param language The printed language.
     * @param level    The PDF/A level, see {@link TemplatePreparer#LEVELS}.
     * @param fonts    The imported fonts the font of the layout may refer to.
     * @throws com.bw.ardenner.fonts.FontEmbedException If a font of the template can't be embedded.
     * @throws org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException If the template needs a password.
     */
    public static Result render(byte[] template, Layout layout, DocumentContent content, Locale language,
                                PdfStandardProfile level, List<ImportedFont> fonts) throws IOException {
        try (Target target = Target.open(template, layout, language, level, fonts)) {
            Result r = render(target, content);
            if (r.choiceNeeded())
                return r;
            return new Result(target.save(), r.pageCount(), r.problems(), false, r.placements(), r.pictures());
        }
    }

    /**
     * A PDF that the engine writes documents into, one after the other ({@link #render(Target, DocumentContent)}):
     * e.g. all letters of a mail merge in one file. The template is prepared once; its pages, the fonts and the
     * pictures are in the PDF once, all documents use them.<br>
     * While it is open, the PDF also has the pages of the prepared template, before the pages of the documents:
     * {@link #save} removes them.
     */
    public static final class Target implements Closeable {
        private final TemplatePreparer.Prepared prepared;
        private final Layout layout;
        private final PdfStandardProfile level;
        private final Overlay overlay;
        /**
         * The pages of the prepared template: the template, then the page of the continuation PDF if there is one.
         */
        private final List<PDPage> templatePages = new ArrayList<>();
        private boolean saved;

        private Target(TemplatePreparer.Prepared prepared, Layout layout, Locale language, PdfStandardProfile level,
                       List<ImportedFont> fonts) throws IOException {
            this.prepared = prepared;
            this.layout = layout;
            this.level = level;
            PDDocument doc = prepared.document();
            PageFit.apply(doc, layout, false);
            doc.getPages().forEach(templatePages::add);
            overlay = new Overlay(doc, layout, language, fonts);
        }

        /**
         * Prepares a template for documents of a layout.
         *
         * @param language The printed language.
         * @param level    The PDF/A level, see {@link TemplatePreparer#LEVELS}.
         * @param fonts    The imported fonts the font of the layout may refer to.
         * @throws com.bw.ardenner.fonts.FontEmbedException If a font of the template can't be embedded.
         * @throws org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException If the template needs a password.
         */
        public static Target open(byte[] template, Layout layout, Locale language, PdfStandardProfile level,
                                  List<ImportedFont> fonts) throws IOException {
            byte[] continuationPdf = layout.continuation == Layout.Continuation.PDF ? layout.continuationPdf : null;
            TemplatePreparer.Prepared prepared = TemplatePreparer.prepare(template, continuationPdf, level);
            try {
                return new Target(prepared, layout, language, level, fonts);
            } catch (IOException | RuntimeException e) {
                prepared.close();
                throw e;
            }
        }

        public PDDocument document() {
            return prepared.document();
        }

        /**
         * The source of the following pages, null if the user has to choose, see {@link Result#choiceNeeded}.
         */
        public Layout.Continuation source() {
            return TemplateEngine.source(layout, prepared.templatePages(), prepared.continuationPdf());
        }

        /**
         * The number of pages of the documents so far.
         */
        public int pageCount() {
            return document().getNumberOfPages() - (saved ? 0 : templatePages.size());
        }

        /**
         * Removes the pages of the documents from a page on, e.g. those of a document with errors.
         *
         * @param from The first page to remove, counted from 0 as {@link #pageCount}.
         */
        public void removePages(int from) {
            check();
            while (pageCount() > from)
                document().removePage(templatePages.size() + from);
        }

        /**
         * Adds an empty page like the last page, e.g. so that the next document starts on an odd page.
         */
        public void addBlankPage() {
            check();
            PDDocument doc = document();
            doc.addPage(blankPage(doc.getPage(doc.getNumberOfPages() - 1)));
        }

        /**
         * The PDF of the documents: the pages of the template are removed, at level a the pages are tagged. Only once:
         * then the target takes no more documents.
         */
        public byte[] save() throws IOException {
            check();
            saved = true;
            PDDocument doc = document();
            for (PDPage p : templatePages)
                doc.removePage(p);
            if (level == PdfStandardProfile.PDFA_3A)
                PdfTagger.tagPages(doc);
            ByteArrayOutputStream os = new ByteArrayOutputStream();
            doc.save(os);
            return os.toByteArray();
        }

        private void check() {
            if (saved)
                throw new IllegalStateException("The target was saved.");
        }

        @Override
        public void close() throws IOException {
            prepared.close();
        }
    }

    /**
     * Generates the pages of a document and adds them to the target. The result has no PDF, see {@link Target#save}.
     * With errors the pages are added all the same, so a preview shows them; remove them with
     * {@link Target#removePages}. If the user has to choose the source of the following pages, nothing is added.
     */
    public static Result render(Target target, DocumentContent content) throws IOException {
        target.check();
        Layout layout = target.layout;
        PDDocument doc = target.document();
        PDPage first = target.templatePages.get(0);
        Layout.Continuation source = target.source();

        Overlay overlay = target.overlay;
        overlay.startDocument(content);
        List<Problem> problems = overlay.problems();
        checkNotes(layout, content, problems);
        Region firstRegion = layout.region(false);
        Rect nextRegion = nextRegion(layout, source);
        List<List<BodyFlow.Placed>> body;
        BodyFlow flow = null;
        if (firstRegion == null) {
            if (!layout.parts.isEmpty())
                problems.add(new Problem(Problem.Severity.ERROR, I18n.t("template.check.noBody"), null));
            body = List.of(List.of());
        } else {
            // The units are made for one width: the narrower region decides.
            double width = Math.min(firstRegion.rect().width(), nextRegion.width());
            flow = new BodyFlow(overlay, content, width);
            flow.build();
            body = flow.paginate(firstRegion.rect().height(), nextRegion.height());
        }
        int n = body.size();
        if (n > 1 && source == null)
            return new Result(null, n, List.copyOf(problems), true, List.of(), List.of());

        PDPage sourcePage = switch (source == null ? Layout.Continuation.BLANK : source) {
            case TEMPLATE -> target.templatePages.get(1);
            case PAGE1 -> first;
            case PDF -> target.templatePages.get(target.templatePages.size() - 1);
            case BLANK -> null;
        };
        // Copies: they share the content and the resources of the template pages, which stay unchanged for the next
        // document.
        List<PDPage> pages = new ArrayList<>();
        pages.add(copyPage(first));
        for (int i = 1; i < n; ++i)
            pages.add(sourcePage == null ? blankPage(first) : copyPage(sourcePage));
        for (PDPage p : pages)
            doc.addPage(p);

        for (int i = 0; i < n; ++i) {
            PDPage page = pages.get(i);
            overlay.drawFixed(page, i > 0, content.values, i + 1, n);
            if (flow != null)
                flow.draw(page, i == 0 ? firstRegion.rect() : nextRegion, body.get(i), i + 1);
        }
        return new Result(null, n, List.copyOf(problems), false, List.copyOf(overlay.placements()),
                overlay.pictures());
    }

    /**
     * Reports the notes of the content about the fields of the layout.
     */
    private static void checkNotes(Layout layout, DocumentContent content, List<Problem> problems) {
        for (DocumentContent.Note n : content.notes)
            if (layout.has(n.field()) && (n.unless() == null || !layout.has(n.unless())))
                problems.add(n.problem());
    }

    /**
     * The source of the following pages: the one of the layout, else page 2 of the template if it has one. Null if
     * the user has to choose: no choice and a one-page template, page 2 chosen but the template has one page, or the
     * chosen PDF can't be read.
     */
    static Layout.Continuation source(Layout layout, int templatePages, boolean continuationPdfRead) {
        Layout.Continuation c = layout.continuation;
        if (c == null)
            return templatePages >= 2 ? Layout.Continuation.TEMPLATE : null;
        if (c == Layout.Continuation.TEMPLATE && templatePages < 2)
            return null;
        if (c == Layout.Continuation.PDF && !continuationPdfRead)
            return null;
        return c;
    }

    /**
     * The body region of the following pages: the one of the layout; without one it is derived from the first:
     * the same region if page 1 is used again, otherwise the same left edge and width, from 25 mm below the top to
     * the lower edge of the first region.
     *
     * @return The region, null if the layout has no body region at all.
     */
    static Rect nextRegion(Layout layout, Layout.Continuation source) {
        Region next = layout.region(true);
        if (next != null)
            return next.rect();
        Region first = layout.region(false);
        if (first == null)
            return null;
        Rect r = first.rect();
        if (source == Layout.Continuation.PAGE1 || r.bottom() <= 25)
            return r;
        return new Rect(r.x(), 25, r.width(), r.bottom() - 25);
    }

    /**
     * An empty page like the first one (size, crop box, rotation).
     */
    static PDPage blankPage(PDPage first) {
        PDPage page = new PDPage(first.getMediaBox());
        page.setCropBox(first.getCropBox());
        page.setRotation(first.getRotation());
        page.setResources(new PDResources());
        return page;
    }

    /**
     * A shallow copy of a page: it shares the content streams and the objects of the resources (fonts and images are
     * stored once), with its own content array, its own resource sub-dictionaries (the overlay adds entries there),
     * its own copies of the annotations and without {@code StructParents}.
     */
    static PDPage copyPage(PDPage source) {
        COSDictionary d = new COSDictionary(source.getCOSObject());
        d.removeItem(COSName.PARENT);
        d.removeItem(COSName.STRUCT_PARENTS);
        COSBase contents = source.getCOSObject().getDictionaryObject(COSName.CONTENTS);
        if (contents instanceof COSArray a) {
            COSArray copy = new COSArray();
            for (int i = 0; i < a.size(); ++i)
                copy.add(a.get(i));
            d.setItem(COSName.CONTENTS, copy);
        }
        // Also inherited resources and boxes become entries of the copy.
        PDResources resources = source.getResources();
        if (resources != null) {
            COSDictionary copy = new COSDictionary(resources.getCOSObject());
            for (COSName key : resources.getCOSObject().keySet())
                if (resources.getCOSObject().getDictionaryObject(key) instanceof COSDictionary sub
                        && !(sub instanceof COSStream))
                    copy.setItem(key, new COSDictionary(sub));
            d.setItem(COSName.RESOURCES, copy);
        }
        d.setItem(COSName.MEDIA_BOX, source.getMediaBox().getCOSObject());
        d.setItem(COSName.CROP_BOX, source.getCropBox().getCOSObject());
        d.setInt(COSName.ROTATE, source.getRotation());
        COSArray annotations = source.getCOSObject().getCOSArray(COSName.ANNOTS);
        if (annotations != null) {
            COSArray copy = new COSArray();
            for (int i = 0; i < annotations.size(); ++i)
                if (annotations.getObject(i) instanceof COSDictionary a) {
                    COSDictionary c = new COSDictionary(a);
                    c.setItem(COSName.P, d);
                    c.removeItem(COSName.STRUCT_PARENT);
                    // A popup belongs to its markup annotation on the original page.
                    c.removeItem(COSName.POPUP);
                    copy.add(c);
                }
            d.setItem(COSName.ANNOTS, copy);
        }
        return new PDPage(d);
    }
}
