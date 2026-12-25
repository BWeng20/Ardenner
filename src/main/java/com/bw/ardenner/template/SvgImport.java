package com.bw.ardenner.template;

import com.bw.ardenner.I18n;
import com.bw.ardenner.template.model.LayoutImage;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.rendering.PDFRenderer;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Imports an SVG into a layout in two steps: {@link #read} lets jSVG read and draw it, {@link #convert} makes a PDF of
 * paths of an area of it ({@link SvgPicture}). The user chooses the area, compares both and decides; the layout keeps
 * only the PDF ({@link LayoutImage#PDF}), never the SVG.<br>
 * The drawing shows more than the SVG: a margin around it and what lies outside of the area of the SVG, so the area of
 * the PDF can be made bigger. Areas are in pixels of the drawing.<br>
 * Each step runs in a thread of its own and may take {@link #TIMEOUT_SECONDS}: an SVG that takes longer is suspicious
 * and is not imported. The thread is interrupted then, reading the file stops at once; what jSVG does after reading
 * can't be stopped, its result is thrown away.<br>
 * The methods block, call them in a background thread.
 */
public final class SvgImport {

    /**
     * How long each step may take.
     */
    public static final int TIMEOUT_SECONDS = 2;

    /**
     * The longer side of the drawings in pixels.
     */
    public static final int PREVIEW_SIZE = 2400;

    /**
     * The margin of the drawing around the content and the area of the SVG, a part of their longer side.
     */
    private static final double MARGIN = 0.15;
    /**
     * What lies outside of the area of the SVG is shown up to this part of the longer side of the content and the area
     * of the SVG: a big shape far outside would make the drawing small.
     */
    private static final double MAX_OUTSIDE = 0.5;

    /**
     * The most an SVG file may have.
     */
    public static final int MAX_BYTES = SvgPicture.MAX_BYTES;

    private final SvgPicture picture;
    /**
     * What the drawing shows, in the coordinates of the SVG.
     */
    private final Rectangle2D shown;
    /**
     * Pixels of the drawing per unit of the SVG.
     */
    private final double pixels;
    private final BufferedImage drawing;

    /**
     * The result of {@link #convert}.
     *
     * @param image   The PDF for the layout.
     * @param preview The PDF drawn by PDFBox at its area, on white, as big as {@link #drawing()}.
     */
    public record Converted(LayoutImage image, BufferedImage preview) {
    }

    private SvgImport(SvgPicture picture) {
        this.picture = picture;
        Rectangle2D base = picture.content.getBounds2D();
        if (picture.viewport != null)
            base.add(picture.viewport);
        double longer = Math.max(base.getWidth(), base.getHeight());
        Rectangle2D outside = grown(base, longer * MAX_OUTSIDE).createIntersection(picture.all);
        if (!outside.isEmpty())
            base.add(outside);
        shown = grown(base, Math.max(base.getWidth(), base.getHeight()) * MARGIN);
        pixels = PREVIEW_SIZE / Math.max(shown.getWidth(), shown.getHeight());
        drawing = picture.draw(shown, Math.max(1, (int) Math.round(shown.getWidth() * pixels)),
                Math.max(1, (int) Math.round(shown.getHeight() * pixels)));
    }

    private static Rectangle2D grown(Rectangle2D r, double by) {
        return new Rectangle2D.Double(r.getX() - by, r.getY() - by, r.getWidth() + 2 * by, r.getHeight() + 2 * by);
    }

    /**
     * Reads an SVG or SVGZ with jSVG and draws it, see {@link #drawing()}.
     *
     * @throws IOException If it can't be read, draws nothing, or takes too long, with a message for the user.
     */
    public static SvgImport read(byte[] data) throws IOException {
        FutureTask<SvgImport> task = new FutureTask<>(() -> new SvgImport(SvgPicture.read(data)));
        return runInTime(task);
    }

    /**
     * What jSVG draws, on white, {@link #PREVIEW_SIZE} pixels on the longer side. What lies outside of the area of the
     * SVG is pale.
     */
    public BufferedImage drawing() {
        return drawing;
    }

    /**
     * The area that is visible in the SVG, without empty margins: the area of the PDF at first.
     */
    public Rectangle2D content() {
        return toPixels(picture.content);
    }

    /**
     * The area of the SVG (its viewBox), as a browser shows it; null if it has none.
     */
    public Rectangle2D svgArea() {
        return picture.viewport == null ? null : toPixels(picture.viewport);
    }

    private Rectangle2D toPixels(Rectangle2D r) {
        return new Rectangle2D.Double((r.getX() - shown.getX()) * pixels, (r.getY() - shown.getY()) * pixels,
                r.getWidth() * pixels, r.getHeight() * pixels);
    }

    /**
     * Makes the PDF of paths of an area and draws it with PDFBox.
     *
     * @param area The area in pixels of the drawing; what is outside of the drawing is ignored.
     * @throws IOException If it can't be made or it takes too long, with a message for the user.
     */
    public Converted convert(Rectangle2D area) throws IOException {
        Rectangle2D frame = area.createIntersection(
                new Rectangle2D.Double(0, 0, drawing.getWidth(), drawing.getHeight()));
        Rectangle2D units = new Rectangle2D.Double(shown.getX() + frame.getX() / pixels,
                shown.getY() + frame.getY() / pixels, frame.getWidth() / pixels, frame.getHeight() / pixels);
        if (!SvgPicture.hasSize(units))
            throw new IOException(I18n.t("svg.empty"));
        FutureTask<Converted> task = new FutureTask<>(() -> {
            LayoutImage image = new LayoutImage(LayoutImage.PDF, picture.toPdf(units));
            return new Converted(image, preview(image.data(), frame));
        });
        return runInTime(task);
    }

    /**
     * The PDF drawn by PDFBox at its area, on white.
     */
    private BufferedImage preview(byte[] pdf, Rectangle2D frame) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            PDRectangle box = document.getPage(0).getCropBox();
            BufferedImage image = new BufferedImage(drawing.getWidth(), drawing.getHeight(),
                    BufferedImage.TYPE_INT_RGB);
            Graphics2D g = image.createGraphics();
            try {
                g.setColor(Color.WHITE);
                g.fillRect(0, 0, image.getWidth(), image.getHeight());
                // PDFBox clears the page with the background.
                g.setBackground(Color.WHITE);
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.clip(frame);
                g.translate(frame.getX(), frame.getY());
                g.scale(frame.getWidth() / box.getWidth(), frame.getHeight() / box.getHeight());
                new PDFRenderer(document).renderPageToGraphics(0, g, 1);
            } finally {
                g.dispose();
            }
            return image;
        }
    }

    /**
     * Runs a step in a thread of its own and waits for it, at most {@link #TIMEOUT_SECONDS}.
     *
     * @return What the step made.
     */
    private static <T> T runInTime(FutureTask<T> task) throws IOException {
        Thread thread = new Thread(task, "SVG import");
        thread.setDaemon(true);
        thread.start();
        try {
            return task.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            task.cancel(true);
            throw new IOException(I18n.t("svg.timeout", TIMEOUT_SECONDS));
        } catch (InterruptedException e) {
            task.cancel(true);
            Thread.currentThread().interrupt();
            throw new InterruptedIOException();
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof IOException io)
                throw io;
            // Also an error, e.g. a stack overflow of a deep SVG or too little memory.
            throw new IOException(I18n.t("svg.invalid", String.valueOf(cause)), cause);
        }
    }
}
