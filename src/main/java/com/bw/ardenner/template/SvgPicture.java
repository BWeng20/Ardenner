package com.bw.ardenner.template;

import com.bw.jtools.shape.AbstractShape;
import com.bw.jtools.shape.Context;
import com.bw.jtools.shape.ShapeGroup;
import com.bw.jtools.shape.StyledShape;
import com.bw.jtools.svg.SVGConverter;
import com.bw.jtools.svg.SVGException;
import com.bw.ardenner.I18n;
import com.bw.ardenner.PdfStandard;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBoolean;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSFloat;
import org.apache.pdfbox.cos.COSInteger;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDFormContentStream;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.common.function.PDFunction;
import org.apache.pdfbox.pdmodel.graphics.color.PDColor;
import org.apache.pdfbox.pdmodel.graphics.color.PDColorSpace;
import org.apache.pdfbox.pdmodel.graphics.color.PDDeviceGray;
import org.apache.pdfbox.pdmodel.graphics.color.PDICCBased;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;
import org.apache.pdfbox.pdmodel.graphics.shading.PDShading;
import org.apache.pdfbox.pdmodel.graphics.shading.PDShadingType2;
import org.apache.pdfbox.pdmodel.graphics.shading.PDShadingType3;
import org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState;
import org.apache.pdfbox.util.Matrix;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.LinearGradientPaint;
import java.awt.MultipleGradientPaint;
import java.awt.Paint;
import java.awt.RadialGradientPaint;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Line2D;
import java.awt.geom.PathIterator;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * An SVG as jSVG reads it, and its conversion to a PDF of paths. Used only when the user imports an SVG, see
 * {@link SvgImport}: the layout keeps the PDF, not the SVG.<br>
 * The PDF shows what jSVG draws. There is no check of the SVG; the user compares the drawing of jSVG with the PDF and
 * decides. Lines are written as their outlines, so they look as jSVG draws them. Nothing becomes pixels: gradients are
 * shadings, and a transparent gradient has a soft mask. jSVG puts the opacity of a group into the colours of its
 * shapes, the PDF does the same. Filters (e.g. a shadow) are not written: their shapes are drawn without them.<br>
 * The PDF shows an area of the drawing that the user chooses: at first {@link #content}, what is visible without empty
 * margins. It may be bigger, then the PDF has a transparent margin, or include what lies outside of the area of the
 * SVG ({@link #viewport}): jSVG cuts that off as a browser does, but often it is there by mistake, e.g. a letter that
 * is a bit too low.
 */
final class SvgPicture {

    /**
     * The longer side of the picture in its own units, the size of the page of the PDF. A tenth of a unit is exact
     * enough for any printed size.
     */
    static final int UNITS = 10_000;

    /**
     * The most an SVG may have, also after unpacking an SVGZ. Not a check of the SVG: an SVGZ of a few kilobytes can
     * unpack to gigabytes.
     */
    static final int MAX_BYTES = 16 * 1024 * 1024;

    /**
     * The short parts of a gradient between two stops with linear values, see {@link Writer#function}.
     */
    private static final int LINEAR_PARTS = 8;

    /**
     * The drawing without the clip of the area of the SVG.
     */
    private final AbstractShape root;
    /**
     * The area of the SVG (its viewBox), null if it has none.
     */
    final Rectangle2D viewport;
    /**
     * What is visible in the area of the SVG, without empty margins.
     */
    final Rectangle2D content;
    /**
     * Everything that is drawn, also outside of the area of the SVG.
     */
    final Rectangle2D all;

    /**
     * A shape that is painted, in the coordinates of its element.
     */
    private record Painted(Shape shape, Paint paint) {
    }

    private SvgPicture(AbstractShape svg) throws IOException {
        // jSVG puts the drawing into a group that is clipped to the area of the SVG.
        Shape clip = svg instanceof ShapeGroup g ? g.getClipping() : null;
        if (clip != null) {
            ShapeGroup g = (ShapeGroup) svg;
            ShapeGroup free = new ShapeGroup(g.id_, g.filter_, null, g.aft_);
            free.shapes_.addAll(g.shapes_);
            free.setVisible(g.isVisible());
            root = free;
        } else
            root = svg;
        viewport = clip == null ? null : Bounds.exact(clip);
        Bounds inside = new Bounds();
        inside.add(svg, new AffineTransform(), null);
        Bounds everything = new Bounds();
        everything.add(root, new AffineTransform(), null);
        all = everything.result;
        if (!hasSize(all))
            throw new IOException(I18n.t("svg.empty"));
        // If nothing is inside of the area, what is outside is shown.
        content = hasSize(inside.result) ? inside.result : all;
    }

    /**
     * True if an area can be the size of a picture.
     */
    static boolean hasSize(Rectangle2D area) {
        return area != null && Math.max(area.getWidth(), area.getHeight()) > 1e-6
                && Math.min(area.getWidth(), area.getHeight()) > 1e-9;
    }

    /**
     * The size of the PDF of an area: {@link #UNITS} on the longer side.
     *
     * @return Width and height, at least 1.
     */
    static int[] size(Rectangle2D area) {
        double scale = UNITS / Math.max(area.getWidth(), area.getHeight());
        return new int[]{Math.max(1, (int) Math.round(area.getWidth() * scale)),
                Math.max(1, (int) Math.round(area.getHeight() * scale))};
    }

    /**
     * Reads an SVG or an SVGZ with jSVG. Stops when the thread is interrupted.
     *
     * @throws IOException If jSVG can't read it or it draws nothing, with a message for the user.
     */
    static SvgPicture read(byte[] data) throws IOException {
        AbstractShape root;
        try (InputStream in = new Limited(unpacked(data))) {
            root = SVGConverter.convert(in);
        } catch (SVGException | RuntimeException e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            if (cause instanceof IOException io)
                throw io;
            throw new IOException(I18n.t("svg.invalid", String.valueOf(cause.getMessage())), e);
        }
        if (root == null)
            throw new IOException(I18n.t("svg.empty"));
        return new SvgPicture(root);
    }

    /**
     * An SVGZ is an SVG packed with gzip.
     */
    private static InputStream unpacked(byte[] data) throws IOException {
        InputStream in = new ByteArrayInputStream(data);
        if (data.length > 1 && (data[0] & 0xff) == 0x1f && (data[1] & 0xff) == 0x8b)
            return new GZIPInputStream(in);
        return in;
    }

    /**
     * Reads no more than {@link #MAX_BYTES}, and stops when the thread is interrupted (the import took too long).
     */
    private static final class Limited extends FilterInputStream {
        private long count;

        Limited(InputStream in) {
            super(in);
        }

        @Override
        public int read() throws IOException {
            byte[] b = new byte[1];
            return read(b, 0, 1) < 0 ? -1 : b[0] & 0xff;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            stopIfInterrupted();
            int n = super.read(b, off, len);
            if (n > 0 && (count += n) > MAX_BYTES)
                throw new IOException(I18n.t("svg.tooLarge", MAX_BYTES / (1024 * 1024)));
            return n;
        }
    }

    private static void stopIfInterrupted() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted())
            throw new InterruptedIOException();
    }

    /**
     * What a shape paints: its inside, then its line. The paints are those jSVG uses: {@link Context#translatePaint}
     * makes black of no paint, nothing of "none", and the current colour (black) of "currentColor".
     */
    private static List<Painted> painted(StyledShape s, Context colors) {
        List<Painted> result = new ArrayList<>();
        Paint fill = colors.translatePaint(s.fill_);
        if (isVisible(fill) && !(s.shape_ instanceof Line2D))
            result.add(new Painted(s.shape_, fill));
        // In Java a line without a width is a thin one, in SVG it is none.
        if (s.stroke_ instanceof BasicStroke stroke && s.paint_ != null && stroke.getLineWidth() > 0) {
            Paint line = colors.translatePaint(s.paint_);
            if (isVisible(line))
                result.add(new Painted(stroke.createStrokedShape(s.shape_), line));
        }
        return result;
    }

    private static boolean isVisible(Paint paint) {
        return paint != null && (!(paint instanceof Color c) || c.getAlpha() > 0);
    }

    /**
     * The colours as jSVG paints them, with black as the current colour.
     */
    private static Context colors() {
        Graphics2D g = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics();
        g.setPaint(Color.BLACK);
        return new Context(g, false);
    }

    /**
     * The bounds of what is visible. Not {@link Shape#getBounds2D()}: before Java 19 it contains the control points of
     * the curves, so the size of the picture would depend on the version.
     */
    private static final class Bounds {
        private final Context colors = colors();
        private Rectangle2D result;

        /**
         * @param at   From the coordinates of the parent to the ones of the drawing.
         * @param clip The bounds of the clip paths of the parents, null for none.
         */
        void add(AbstractShape s, AffineTransform at, Rectangle2D clip) throws IOException {
            stopIfInterrupted();
            if (!s.isVisible())
                return;
            Shape path = s instanceof ShapeGroup g ? g.getClipping() : ((StyledShape) s).clipping_;
            Rectangle2D visible = clip;
            if (path != null) {
                Rectangle2D b = exact(at.createTransformedShape(path));
                visible = clip == null || b == null ? b : clip.createIntersection(b);
                if (visible == null || visible.getWidth() < 0 || visible.getHeight() < 0)
                    return;
            }
            AffineTransform inner = new AffineTransform(at);
            if (s.aft_ != null)
                inner.concatenate(s.aft_);
            if (s instanceof ShapeGroup g) {
                for (AbstractShape child : g.shapes_)
                    add(child, inner, visible);
                return;
            }
            for (Painted p : painted((StyledShape) s, colors)) {
                Rectangle2D b = exact(inner.createTransformedShape(p.shape));
                if (b != null && visible != null)
                    b = b.createIntersection(visible);
                if (b == null || b.getWidth() < 0 || b.getHeight() < 0)
                    continue;
                if (result == null)
                    result = b;
                else
                    result.add(b);
            }
        }

        static Rectangle2D exact(Shape shape) {
            Rectangle2D rough = shape.getBounds2D();
            double size = Math.max(rough.getWidth(), rough.getHeight());
            double minX = Double.POSITIVE_INFINITY, minY = minX, maxX = Double.NEGATIVE_INFINITY, maxY = maxX;
            double[] p = new double[6];
            for (PathIterator i = shape.getPathIterator(null, Math.max(size / 100_000, 1e-9)); !i.isDone(); i.next())
                if (i.currentSegment(p) != PathIterator.SEG_CLOSE) {
                    minX = Math.min(minX, p[0]);
                    maxX = Math.max(maxX, p[0]);
                    minY = Math.min(minY, p[1]);
                    maxY = Math.max(maxY, p[1]);
                }
            return minX > maxX ? null : new Rectangle2D.Double(minX, minY, maxX - minX, maxY - minY);
        }
    }

    // ---------------------------------------------------------------------------------------------- jSVG

    /**
     * Makes what lies outside of the area of the SVG pale in {@link #draw}.
     */
    private static final Color OUTSIDE = new Color(255, 255, 255, 170);

    /**
     * Draws an area of the picture with jSVG on white. What lies outside of the area of the SVG is pale: it is not
     * part of the SVG as a browser shows it.
     *
     * @param area The area in the coordinates of the drawing.
     * @param w    The width in pixels.
     * @param h    The height in pixels.
     */
    BufferedImage draw(Rectangle2D area, int w, int h) {
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, w, h);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.scale(w / area.getWidth(), h / area.getHeight());
            g.translate(-area.getX(), -area.getY());
            // jSVG always draws inside its clip of the area of the SVG, which the root here doesn't have: a clip of
            // what is shown takes its place, so clip paths in the drawing end as jSVG expects.
            g.clip(area);
            g.setPaint(Color.BLACK);
            Context context = new Context(g);
            try {
                root.paint(context);
            } finally {
                context.dispose();
            }
            if (viewport != null) {
                java.awt.geom.Area outside = new java.awt.geom.Area(area);
                outside.subtract(new java.awt.geom.Area(viewport));
                g.setComposite(java.awt.AlphaComposite.SrcOver);
                g.setPaint(OUTSIDE);
                g.fill(outside);
            }
        } finally {
            g.dispose();
        }
        return image;
    }

    // ---------------------------------------------------------------------------------------------- PDF

    /**
     * An area of the picture as a PDF of one page, {@link #UNITS} on the longer side, see {@link #size}. Everything in
     * the area is in it, also what lies outside of the area of the SVG. The colours are in an ICCBased sRGB colour
     * space, see {@link Overlay#image}. Stops when the thread is interrupted.
     *
     * @param area The area in the coordinates of the drawing.
     */
    byte[] toPdf(Rectangle2D area) throws IOException {
        int[] size = size(area);
        int width = size[0], height = size[1];
        double scale = UNITS / Math.max(area.getWidth(), area.getHeight());
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage(new PDRectangle(width, height));
            document.addPage(page);
            Writer writer = new Writer(document, srgb(document), width, height);
            // The y axis of an SVG goes down.
            AffineTransform at = new AffineTransform(scale, 0, 0, -scale, -area.getX() * scale,
                    height + area.getY() * scale);
            PDFormXObject form = writer.form(root, at);
            try (PDPageContentStream cs = new PDPageContentStream(document, page)) {
                cs.drawForm(form);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        }
    }

    private static PDColorSpace srgb(PDDocument document) throws IOException {
        COSStream stream = document.getDocument().createCOSStream();
        try (InputStream icc = PdfStandard.openSrgbProfile();
             OutputStream os = stream.createOutputStream(COSName.FLATE_DECODE)) {
            icc.transferTo(os);
        }
        stream.setInt(COSName.N, 3);
        COSArray array = new COSArray();
        array.add(COSName.ICCBASED);
        array.add(stream);
        return PDICCBased.create(array, null);
    }

    /**
     * A content stream, with the colour and the opacity that are set in it.
     */
    private static final class Target {
        final PDFormContentStream cs;
        int rgb = -1;
        int alpha = 255;

        Target(PDFormContentStream cs) {
            this.cs = cs;
        }
    }

    /**
     * Writes shapes. All coordinates are those of the picture, so there is only one coordinate system, also in the
     * forms in it.
     */
    private static final class Writer {
        private final PDDocument document;
        private final PDColorSpace rgb;
        private final Context colors = colors();
        private final Map<Integer, PDExtendedGraphicsState> alphas = new HashMap<>();
        /**
         * The size of the page.
         */
        private final int width, height;

        Writer(PDDocument document, PDColorSpace rgb, int width, int height) {
            this.document = document;
            this.rgb = rgb;
            this.width = width;
            this.height = height;
        }

        private PDFormXObject group(PDColorSpace colorSpace) {
            PDFormXObject form = new PDFormXObject(document);
            form.setResources(new PDResources());
            form.setBBox(new PDRectangle(width, height));
            COSDictionary group = new COSDictionary();
            group.setItem(COSName.TYPE, COSName.GROUP);
            group.setItem(COSName.S, COSName.TRANSPARENCY);
            if (colorSpace != null)
                group.setItem(COSName.CS, colorSpace);
            form.getCOSObject().setItem(COSName.GROUP, group);
            return form;
        }

        /**
         * PDFBox doesn't compress the content of a form.
         */
        private void finish(PDFormXObject form) throws IOException {
            byte[] content;
            try (InputStream in = form.getContentStream().createInputStream()) {
                content = in.readAllBytes();
            }
            try (OutputStream os = form.getCOSObject().createOutputStream(COSName.FLATE_DECODE)) {
                os.write(content);
            }
        }

        /**
         * A transparency group with the whole picture.
         */
        PDFormXObject form(AbstractShape s, AffineTransform at) throws IOException {
            PDFormXObject form = group(null);
            try (PDFormContentStream cs = new PDFormContentStream(form)) {
                draw(new Target(cs), s, at);
            }
            finish(form);
            return form;
        }

        private void draw(Target t, AbstractShape s, AffineTransform at) throws IOException {
            stopIfInterrupted();
            if (!s.isVisible())
                return;
            Shape clip = s instanceof ShapeGroup g ? g.getClipping() : ((StyledShape) s).clipping_;
            int oldRgb = t.rgb, oldAlpha = t.alpha;
            if (clip != null) {
                // It is in the coordinates of the parent.
                Shape path = at.createTransformedShape(clip);
                if (isEmpty(path))
                    return;
                t.cs.saveGraphicsState();
                clip(t, path);
            }
            AffineTransform own = new AffineTransform(at);
            if (s.aft_ != null)
                own.concatenate(s.aft_);
            if (s instanceof ShapeGroup g)
                for (AbstractShape child : g.shapes_)
                    draw(t, child, own);
            else
                for (Painted p : painted((StyledShape) s, colors)) {
                    Shape path = own.createTransformedShape(p.shape);
                    if (!isEmpty(path))
                        paint(t, path, p.paint, own);
                }
            if (clip != null) {
                t.cs.restoreGraphicsState();
                t.rgb = oldRgb;
                t.alpha = oldAlpha;
            }
        }

        private static boolean isEmpty(Shape path) {
            return path.getPathIterator(null).isDone();
        }

        private void paint(Target t, Shape path, Paint paint, AffineTransform at) throws IOException {
            if (paint instanceof Color color) {
                fill(t, path, color);
            } else if (paint instanceof MultipleGradientPaint gradient) {
                Color[] colors = gradient.getColors();
                if (gradient instanceof LinearGradientPaint l && l.getStartPoint().equals(l.getEndPoint()))
                    fill(t, path, colors[colors.length - 1]);
                else
                    shade(t, path, gradient, at);
            } else {
                throw new IOException(I18n.t("svg.unsupported", paint.getClass().getSimpleName()));
            }
        }

        private void fill(Target t, Shape path, Color color) throws IOException {
            if (color.getAlpha() == 0)
                return;
            setAlpha(t, color.getAlpha());
            int value = color.getRGB() & 0xffffff;
            if (t.rgb != value) {
                t.cs.setNonStrokingColor(new PDColor(components(color), rgb));
                t.rgb = value;
            }
            if (write(t, path) == PathIterator.WIND_EVEN_ODD)
                t.cs.fillEvenOdd();
            else
                t.cs.fill();
        }

        private void setAlpha(Target t, int alpha) throws IOException {
            if (t.alpha == alpha)
                return;
            PDExtendedGraphicsState state = alphas.get(alpha);
            if (state == null) {
                state = new PDExtendedGraphicsState();
                state.setNonStrokingAlphaConstant(alpha / 255f);
                alphas.put(alpha, state);
            }
            t.cs.setGraphicsStateParameters(state);
            t.alpha = alpha;
        }

        private void shade(Target t, Shape path, MultipleGradientPaint paint, AffineTransform at) throws IOException {
            AffineTransform m = new AffineTransform(at);
            m.concatenate(paint.getTransform());
            // A gradient for the bounds of a shape without a width or a height draws nothing.
            if (!(Math.abs(m.getDeterminant()) > 1e-9))
                return;
            Color[] colors = paint.getColors();
            boolean sameAlpha = true;
            for (Color c : colors)
                sameAlpha &= c.getAlpha() == colors[0].getAlpha();
            int oldRgb = t.rgb, oldAlpha = t.alpha;
            t.cs.saveGraphicsState();
            clip(t, path);
            if (sameAlpha) {
                setAlpha(t, colors[0].getAlpha());
            } else {
                // The opacity is the brightness of a gray gradient.
                setAlpha(t, 255);
                PDFormXObject gray = group(PDDeviceGray.INSTANCE);
                try (PDFormContentStream cs = new PDFormContentStream(gray)) {
                    cs.transform(new Matrix(m));
                    cs.shadingFill(shading(paint, true));
                }
                finish(gray);
                COSDictionary mask = new COSDictionary();
                mask.setItem(COSName.TYPE, COSName.MASK);
                mask.setItem(COSName.S, COSName.LUMINOSITY);
                mask.setItem(COSName.G, gray);
                PDExtendedGraphicsState state = new PDExtendedGraphicsState();
                state.getCOSObject().setItem(COSName.SMASK, mask);
                t.cs.setGraphicsStateParameters(state);
            }
            t.cs.transform(new Matrix(m));
            t.cs.shadingFill(shading(paint, false));
            t.cs.restoreGraphicsState();
            t.rgb = oldRgb;
            t.alpha = oldAlpha;
        }

        /**
         * A gradient as jSVG has it, see {@link #function}.
         *
         * @param opacity True for the opacity as a gray gradient, false for the colours.
         */
        private PDShading shading(MultipleGradientPaint paint, boolean opacity) throws IOException {
            PDShading shading;
            if (paint instanceof RadialGradientPaint r) {
                Point2D center = r.getCenterPoint(), focus = r.getFocusPoint();
                double dx = focus.getX() - center.getX(), dy = focus.getY() - center.getY();
                // It must be inside of the circle.
                double distance = Math.hypot(dx, dy), max = r.getRadius() * 0.99;
                double factor = distance > max ? max / distance : 1;
                PDShadingType3 radial = new PDShadingType3(new COSDictionary());
                radial.setShadingType(PDShading.SHADING_TYPE3);
                radial.setCoords(numbers(center.getX() + dx * factor, center.getY() + dy * factor, 0, center.getX(),
                        center.getY(), r.getRadius()));
                shading = radial;
            } else {
                LinearGradientPaint l = (LinearGradientPaint) paint;
                PDShadingType2 linear = new PDShadingType2(new COSDictionary());
                linear.setShadingType(PDShading.SHADING_TYPE2);
                linear.setCoords(numbers(l.getStartPoint().getX(), l.getStartPoint().getY(), l.getEndPoint().getX(),
                        l.getEndPoint().getY()));
                shading = linear;
            }
            shading.setColorSpace(opacity ? PDDeviceGray.INSTANCE : rgb);
            shading.setFunction(PDFunction.create(function(paint, opacity)));
            COSArray extend = new COSArray();
            extend.add(COSBoolean.TRUE);
            extend.add(COSBoolean.TRUE);
            shading.getCOSObject().setItem(COSName.EXTEND, extend);
            return shading;
        }

        /**
         * The colours or opacities from 0 to 1: a part for each pair of stops. The first and the last one go on to the
         * ends.<br>
         * The colours change as in the gradient of jSVG: between linear values if it asks for them (SVG has the values
         * of sRGB by default). A PDF has only the values of sRGB, so each part is then made of short ones.
         */
        private COSDictionary function(MultipleGradientPaint paint, boolean opacity) {
            List<Float> offsets = new ArrayList<>();
            List<float[]> values = new ArrayList<>();
            float[] fractions = paint.getFractions();
            Color[] colors = paint.getColors();
            for (int i = 0; i < fractions.length; ++i) {
                float[] value = opacity ? new float[]{colors[i].getAlpha() / 255f} : components(colors[i]);
                if (i == 0 && fractions[i] > 0) {
                    offsets.add(0f);
                    values.add(value);
                }
                offsets.add(fractions[i]);
                values.add(value);
                if (i == fractions.length - 1 && fractions[i] < 1) {
                    offsets.add(1f);
                    values.add(value);
                }
            }
            boolean linear = !opacity
                    && paint.getColorSpace() == MultipleGradientPaint.ColorSpaceType.LINEAR_RGB;
            COSArray functions = new COSArray(), limits = new COSArray(), encode = new COSArray();
            for (int i = 0; i + 1 < offsets.size(); ++i) {
                float from = offsets.get(i), to = offsets.get(i + 1);
                int parts = linear && to > from ? LINEAR_PARTS : 1;
                for (int k = 0; k < parts; ++k) {
                    COSDictionary part = new COSDictionary();
                    part.setInt(COSName.FUNCTION_TYPE, 2);
                    part.setItem(COSName.DOMAIN, numbers(0, 1));
                    part.setItem(COSName.C0, numbers(between(values.get(i), values.get(i + 1), (float) k / parts,
                            linear)));
                    part.setItem(COSName.C1, numbers(between(values.get(i), values.get(i + 1),
                            (float) (k + 1) / parts, linear)));
                    part.setInt(COSName.N, 1);
                    functions.add(part);
                    if (functions.size() > 1)
                        limits.add(new COSFloat(from + (to - from) * k / parts));
                    encode.add(COSInteger.ZERO);
                    encode.add(COSInteger.ONE);
                }
            }
            if (functions.size() == 1)
                return (COSDictionary) functions.get(0);
            COSDictionary result = new COSDictionary();
            result.setInt(COSName.FUNCTION_TYPE, 3);
            result.setItem(COSName.DOMAIN, numbers(0, 1));
            result.setItem(COSName.FUNCTIONS, functions);
            result.setItem(COSName.BOUNDS, limits);
            result.setItem(COSName.ENCODE, encode);
            return result;
        }

        private void clip(Target t, Shape path) throws IOException {
            if (write(t, path) == PathIterator.WIND_EVEN_ODD)
                t.cs.clipEvenOdd();
            else
                t.cs.clip();
        }

        /**
         * Writes a path. A tenth of a unit is exact enough and makes the numbers short.
         *
         * @return Its winding rule.
         */
        private int write(Target t, Shape path) throws IOException {
            double[] p = new double[6];
            double x = 0, y = 0, startX = 0, startY = 0;
            PathIterator i = path.getPathIterator(null);
            for (; !i.isDone(); i.next()) {
                switch (i.currentSegment(p)) {
                    case PathIterator.SEG_MOVETO -> {
                        t.cs.moveTo(round(p[0]), round(p[1]));
                        x = startX = p[0];
                        y = startY = p[1];
                    }
                    case PathIterator.SEG_LINETO -> {
                        t.cs.lineTo(round(p[0]), round(p[1]));
                        x = p[0];
                        y = p[1];
                    }
                    case PathIterator.SEG_QUADTO -> {
                        t.cs.curveTo(round(x + (p[0] - x) * 2 / 3), round(y + (p[1] - y) * 2 / 3),
                                round(p[2] + (p[0] - p[2]) * 2 / 3), round(p[3] + (p[1] - p[3]) * 2 / 3),
                                round(p[2]), round(p[3]));
                        x = p[2];
                        y = p[3];
                    }
                    case PathIterator.SEG_CUBICTO -> {
                        t.cs.curveTo(round(p[0]), round(p[1]), round(p[2]), round(p[3]), round(p[4]), round(p[5]));
                        x = p[4];
                        y = p[5];
                    }
                    default -> {
                        t.cs.closePath();
                        x = startX;
                        y = startY;
                    }
                }
            }
            return i.getWindingRule();
        }
    }

    /**
     * @throws IOException For a number a PDF can't have, e.g. of a coordinate far outside of the picture.
     */
    private static float round(double value) throws IOException {
        if (!Double.isFinite(value))
            throw new IOException(I18n.t("svg.invalid", String.valueOf(value)));
        return Math.round(value * 10) / 10f;
    }

    /**
     * A value between two of sRGB.
     *
     * @param t      0 for the first, 1 for the second.
     * @param linear True to mix the linear values, false to mix those of sRGB.
     */
    private static float[] between(float[] a, float[] b, float t, boolean linear) {
        float[] result = new float[a.length];
        for (int i = 0; i < a.length; ++i)
            result[i] = linear ? toSrgb(toLinear(a[i]) + (toLinear(b[i]) - toLinear(a[i])) * t)
                    : a[i] + (b[i] - a[i]) * t;
        return result;
    }

    private static float toLinear(float v) {
        return v <= 0.04045f ? v / 12.92f : (float) Math.pow((v + 0.055) / 1.055, 2.4);
    }

    private static float toSrgb(float v) {
        return v <= 0.0031308f ? v * 12.92f : (float) (1.055 * Math.pow(v, 1 / 2.4) - 0.055);
    }

    private static float[] components(Color c) {
        return new float[]{c.getRed() / 255f, c.getGreen() / 255f, c.getBlue() / 255f};
    }

    private static COSArray numbers(double... values) {
        COSArray result = new COSArray();
        for (double v : values)
            result.add(new COSFloat((float) v));
        return result;
    }

    private static COSArray numbers(float[] values) {
        COSArray result = new COSArray();
        for (float v : values)
            result.add(new COSFloat(v));
        return result;
    }
}
