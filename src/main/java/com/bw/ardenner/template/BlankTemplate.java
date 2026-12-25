package com.bw.ardenner.template;

import com.bw.ardenner.Preferences;
import com.bw.ardenner.SafeFile;
import com.bw.ardenner.template.model.Element;
import com.bw.ardenner.template.model.FieldCatalog;
import com.bw.ardenner.template.model.Layout;
import com.bw.ardenner.template.model.PageFormat;
import com.bw.ardenner.template.model.PageSize;
import com.bw.ardenner.template.model.Rect;
import com.bw.ardenner.template.model.Region;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.PDRectangle;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The generated template of a kind of document for a page without a letterhead: a template file with one empty page,
 * kept in the settings directory, so the layout can be edited and is used again for the next document, as with any
 * other template. Its layout is {@link DocumentType#blankLayout()}. The PDF is always A4; the size of the printed pages is the paper of the layout, see {@link #paper}.
 */
public final class BlankTemplate {

    /**
     * The size of text and of the table columns on a small page (A5), compared to the other pages: the columns don't
     * fit otherwise.
     */
    private static final double SMALL = 0.8;

    /**
     * A page is small if its shorter side is below this size in mm.
     */
    private static final double SMALL_WIDTH = 160;

    /**
     * Smaller text can't be read well, in points.
     */
    private static final float MIN_SIZE = 6;

    private BlankTemplate() {
    }

    /**
     * The file of the template of a kind of document. It exists after {@link #create}.
     */
    public static Path file(DocumentType type) {
        return Preferences.settingsDirectory().resolve("templates").resolve(type.blankFileName());
    }

    /**
     * Checks if a file is the generated template of a kind of document.
     */
    public static boolean isBlank(DocumentType type, Path file) {
        return file(type).equals(file);
    }

    /**
     * The size of the pages that are printed with the layout of the generated template, A4 if it has none.
     */
    public static PageSize paper(Layout layout) {
        return layout.paper == null ? PageSize.A4 : layout.paper;
    }

    /**
     * The size of text and table columns on a page, compared to A4.
     */
    static double textScale(double width, double height) {
        return Math.min(width, height) < SMALL_WIDTH ? SMALL : 1;
    }

    /**
     * Checks if the letterhead of a template is an empty page: the generated template, or a template that was made
     * without letterhead. Its paper can be chosen freely, see {@link #paper}.
     *
     * @param letterhead The pages, see {@link TemplateFile.Template#letterhead()}.
     */
    public static boolean isEmpty(byte[] letterhead) {
        try (PDDocument document = Loader.loadPDF(letterhead)) {
            if (document.getNumberOfPages() != 1)
                return false;
            PDPage page = document.getPage(0);
            return !page.hasContents() && page.getAnnotations().isEmpty();
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * The letterhead of a template without one: an empty A4 page.
     */
    public static byte[] letterhead() throws IOException {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage(new PDRectangle((float) Rect.toPoints(PageSize.A4.width()),
                    (float) Rect.toPoints(PageSize.A4.height())));
            page.setResources(new PDResources());
            document.addPage(page);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        }
    }

    /**
     * Creates the generated template of a kind of document, if it doesn't exist. An edited layout is kept.
     *
     * @throws IOException Also if there is one that can't be read: it isn't replaced, it may be an edited one.
     */
    public static void create(DocumentType type) throws IOException {
        create(file(type), type);
    }

    static void create(Path file, DocumentType type) throws IOException {
        if (Files.exists(file) && TemplateFile.isTemplate(file))
            return;
        SafeFile.createFolder(file.toAbsolutePath().getParent());
        TemplateFile.write(file, letterhead(), layout(type, PageSize.A4), null);
    }

    /**
     * The layout to start with: the one of the kind for A4 ({@link DocumentType#blankLayout()}), fitted to the page. What is below the body keeps
     * its distance to the lower edge, right aligned fields keep theirs to the right edge, and the body takes the rest.
     * On A5 everything is smaller, see {@link #SMALL}.
     */
    public static Layout layout(DocumentType type, PageSize page) {
        Layout l = type.blankLayout();
        l.paper = page;
        l.nextPaper = page;
        double scale = textScale(page.width(), page.height());
        boolean small = scale < 1;
        double left = small ? 15 : 25;
        double right = page.width() - (small ? 15 : 20);
        double rightAligned = page.width() - (small ? 12 : 10);
        double a4Height = PageFormat.A4.height;
        double bodyEnd = l.region(false).rect().bottom();
        l.fontSize *= (float) scale;
        l.tableStyle.columnScale = scale;
        double infoStart = right;
        for (Element e : l.fields) {
            Rect r = e.rect;
            // The return address is one line, it is above the fields at the right and has more room.
            double width = e.singleLine ? r.width() : r.width() * scale;
            double x;
            if (e.align == Element.Align.RIGHT) {
                x = rightAligned - width;
                infoStart = Math.min(infoStart, x);
            } else {
                x = left + (r.x() - 25) * scale;
                width = Math.min(width, right - x);
            }
            double y = r.y() > bodyEnd ? page.height() - (a4Height - r.y()) * scale : r.y() * scale;
            e.rect = new Rect(round(x), round(y), round(width), round(r.height() * scale));
            if (e.size != null)
                e.size = (float) round(Math.max(MIN_SIZE, e.size * scale));
        }
        // The recipient (an address in more than one line) is beside the fields at the right.
        FieldCatalog fields = l.fields();
        for (Element e : l.fields)
            if (!e.singleLine && e.field(fields) != null && e.field(fields).joinable && e.align != Element.Align.RIGHT) {
                Rect r = e.rect;
                e.rect = new Rect(r.x(), r.y(), round(Math.min(r.width(), infoStart - 2 - r.x())), r.height());
            }
        double end = page.height() - (a4Height - bodyEnd) * scale;
        l.regions.replaceAll(region -> {
            double y = region.rect().y() * scale;
            return new Region(region.next(), new Rect(left, round(y), round(right - left), round(end - y)));
        });
        return l;
    }

    private static double round(double mm) {
        return Math.round(mm * 100) / 100.0;
    }

}
