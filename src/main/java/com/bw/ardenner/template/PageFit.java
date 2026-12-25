package com.bw.ardenner.template;

import com.bw.ardenner.template.model.Layout;
import com.bw.ardenner.template.model.PageSize;
import com.bw.ardenner.template.model.Position;
import com.bw.ardenner.template.model.Rect;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSFloat;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSNumber;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.common.PDStream;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;
import org.apache.pdfbox.util.Matrix;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Puts the pages of a template on paper of another size ({@link Layout#paper}): either scaled to fit, as big as
 * possible with their aspect ratio and in the middle, or in their original size at a position
 * ({@link Layout#paperPosition}). The file of the template is never changed.
 */
public final class PageFit {

    /**
     * A page is not changed if its size differs by less than this (mm).
     */
    private static final double TOLERANCE = 0.02;

    private PageFit() {
    }

    /**
     * Where a page is on the paper.
     *
     * @param scale Its size compared to the original.
     * @param x     The distance of its left edge from the one of the paper in mm.
     * @param y     The distance of its upper edge from the one of the paper in mm.
     */
    public record Fit(double scale, double x, double y) {
    }

    /**
     * Where a page is on the paper.
     *
     * @param width    The width of the displayed page in mm.
     * @param height   The height of the displayed page in mm.
     * @param paper    The paper, null for the size of the page (the position is not used then).
     * @param position Where the page is placed in its original size, null to scale it to fit.
     */
    public static Fit of(double width, double height, PageSize paper, Position position) {
        if (paper != null && position != null)
            return new Fit(1, position.x(), position.y());
        if (paper == null || isSame(width, height, paper))
            return new Fit(1, 0, 0);
        double scale = Math.min(paper.width() / width, paper.height() / height);
        return new Fit(scale, (paper.width() - width * scale) / 2, (paper.height() - height * scale) / 2);
    }

    private static boolean isSame(double width, double height, PageSize paper) {
        return Math.abs(width - paper.width()) < TOLERANCE && Math.abs(height - paper.height()) < TOLERANCE;
    }

    /**
     * Puts all pages on the paper of a layout: the first page on {@link Layout#paper}, the others on
     * {@link Layout#nextPaper}.
     *
     * @param next True for the PDF of the following pages: its first page is one of them, too.
     * @return The new PDF, or the given one if the layout has no paper.
     */
    public static byte[] apply(byte[] pdf, Layout layout, boolean next) throws IOException {
        if (layout.paper == null && layout.nextPaper == null)
            return pdf;
        try (PDDocument document = Loader.loadPDF(pdf)) {
            apply(document, layout, next);
            document.setAllSecurityToBeRemoved(true);
            ByteArrayOutputStream os = new ByteArrayOutputStream();
            document.save(os);
            return os.toByteArray();
        }
    }

    /**
     * Puts all pages of a document on the paper of a layout, see {@link #apply(byte[], Layout, boolean)}.
     */
    static void apply(PDDocument document, Layout layout, boolean next) throws IOException {
        boolean following = next;
        for (PDPage page : document.getPages()) {
            if (following && layout.nextPaper != null)
                apply(document, page, layout.nextPaper, layout.nextPaperPosition);
            else if (!following && layout.paper != null)
                apply(document, page, layout.paper, layout.paperPosition);
            following = true;
        }
    }

    /**
     * Checks if a part of a page is outside of the paper. The parameters are those of {@link #of}.
     */
    public static boolean isCutOff(double width, double height, PageSize paper, Position position) {
        if (paper == null)
            return false;
        Fit fit = of(width, height, paper, position);
        final double tolerance = 0.1;
        return fit.x() < -tolerance || fit.y() < -tolerance
                || fit.x() + width * fit.scale() > paper.width() + tolerance
                || fit.y() + height * fit.scale() > paper.height() + tolerance;
    }

    /**
     * The content becomes one object (a form) that is drawn scaled. If only the coordinates of the page were scaled,
     * patterns and gradients would stay where they are: they are relative to the page or to such a form. Nothing
     * outside the visible page (its crop box) gets visible. A rotated page stays rotated.
     */
    private static void apply(PDDocument document, PDPage page, PageSize paper, Position position)
            throws IOException {
        double[] size = TemplateCheck.sizeMm(page);
        Fit fit = of(size[0], size[1], paper, position);
        if (isSame(size[0], size[1], paper) && fit.x() == 0 && fit.y() == 0)
            return;
        PDRectangle crop = page.getCropBox();
        int rotation = ((page.getRotation() % 360) + 360) % 360;
        boolean turned = rotation % 180 != 0;
        float width = (float) Rect.toPoints(turned ? paper.height() : paper.width());
        float height = (float) Rect.toPoints(turned ? paper.width() : paper.height());
        // The distances to the edges of the paper as it is displayed.
        double left = fit.x(), top = fit.y();
        double right = paper.width() - left - size[0] * fit.scale();
        double bottom = paper.height() - top - size[1] * fit.scale();
        // The edges that are at the left and at the bottom before the page is rotated (clockwise).
        double fromLeft = switch (rotation) {
            case 90 -> top;
            case 180 -> right;
            case 270 -> bottom;
            default -> left;
        };
        double fromBottom = switch (rotation) {
            case 90 -> left;
            case 180 -> top;
            case 270 -> right;
            default -> bottom;
        };
        float scale = (float) fit.scale();
        float x = (float) Rect.toPoints(fromLeft) - crop.getLowerLeftX() * scale;
        float y = (float) Rect.toPoints(fromBottom) - crop.getLowerLeftY() * scale;

        PDFormXObject form;
        try (InputStream content = page.getContents()) {
            form = new PDFormXObject(new PDStream(document, content, COSName.FLATE_DECODE));
        }
        form.setBBox(new PDRectangle(crop.getLowerLeftX(), crop.getLowerLeftY(), crop.getWidth(), crop.getHeight()));
        PDResources resources = page.getResources();
        form.setResources(resources == null ? new PDResources() : resources);

        COSDictionary dictionary = page.getCOSObject();
        for (COSName box : new COSName[]{COSName.BLEED_BOX, COSName.TRIM_BOX, COSName.ART_BOX, COSName.getPDFName("Thumb")})
            dictionary.removeItem(box);
        PDRectangle media = new PDRectangle(width, height);
        page.setMediaBox(media);
        page.setCropBox(media);
        page.setResources(new PDResources());
        try (PDPageContentStream cs = new PDPageContentStream(document, page, PDPageContentStream.AppendMode.OVERWRITE,
                true)) {
            cs.transform(new Matrix(scale, 0, 0, scale, x, y));
            cs.drawForm(form);
        }
        COSArray annotations = dictionary.getCOSArray(COSName.ANNOTS);
        for (int i = 0; annotations != null && i < annotations.size(); ++i)
            if (annotations.getObject(i) instanceof COSDictionary annotation) {
                move(annotation, COSName.RECT, scale, x, y);
                move(annotation, COSName.getPDFName("QuadPoints"), scale, x, y);
            }
    }

    /**
     * Moves the points (x and y in turn) of an annotation, e.g. a link.
     */
    private static void move(COSDictionary annotation, COSName key, float scale, float x, float y) {
        COSArray points = annotation.getCOSArray(key);
        if (points == null)
            return;
        COSArray moved = new COSArray();
        for (int i = 0; i < points.size(); ++i)
            if (points.getObject(i) instanceof COSNumber n)
                moved.add(new COSFloat(n.floatValue() * scale + (i % 2 == 0 ? x : y)));
            else
                moved.add(points.get(i));
        annotation.setItem(key, moved);
    }
}
