package com.bw.ardenner;

import com.bw.ardenner.invoice.PaymentCode;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.Binarizer;
import com.google.zxing.DecodeHintType;
import com.google.zxing.LuminanceSource;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.ReaderException;
import com.google.zxing.Result;
import com.google.zxing.ResultPoint;
import com.google.zxing.WriterException;
import com.google.zxing.common.GlobalHistogramBinarizer;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.multi.qrcode.QRCodeMultiReader;
import com.google.zxing.qrcode.QRCodeReader;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import com.google.zxing.qrcode.detector.FinderPattern;
import com.google.zxing.qrcode.encoder.ByteMatrix;
import com.google.zxing.qrcode.encoder.Encoder;
import com.google.zxing.qrcode.encoder.QRCode;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Creates QR codes and finds them on the pages of a PDF, as picture or as drawing. No UI involved.
 */
public final class QrCodes {

    /**
     * The free space around a QR code in modules.
     */
    public static final int QUIET_ZONE = 4;

    /**
     * The resolution to search with. Big pages get a lower one, see {@link #MAX_PIXELS}.
     */
    private static final double DPI = 300;

    /**
     * The maximum size of the image of a page, about A2 with {@link #DPI}.
     */
    private static final double MAX_PIXELS = 35_000_000;

    private QrCodes() {
    }

    /**
     * A QR code of a page.
     *
     * @param text The content. It comes from the document: never interpret it as HTML and never open it.
     * @param area The upright box around the code in points, from the upper left corner of the displayed page.
     */
    public record Found(String text, Rectangle2D area) {
    }

    // ---------------------------------------------------------------------------------------------- create

    /**
     * Creates a QR code with error correction level M. The text is stored as plain UTF-8 bytes, without an ECI
     * marker: payment codes tell their character set themselves, and not every banking app knows the marker.
     *
     * @return The modules [row][column] without the {@link #QUIET_ZONE}, true for dark.
     * @throws IllegalArgumentException If the text is too long for a QR code.
     */
    public static boolean[][] create(String text) {
        // The encoder writes ISO 8859-1 if nothing else is set: one byte for each char.
        String bytes = new String(text.getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1);
        QRCode code;
        try {
            code = Encoder.encode(bytes, ErrorCorrectionLevel.M);
        } catch (WriterException e) {
            throw new IllegalArgumentException(e.getMessage(), e);
        }
        ByteMatrix matrix = code.getMatrix();
        boolean[][] modules = new boolean[matrix.getHeight()][matrix.getWidth()];
        for (int y = 0; y < modules.length; ++y)
            for (int x = 0; x < modules[y].length; ++x)
                modules[y][x] = matrix.get(x, y) == 1;
        return modules;
    }

    // ---------------------------------------------------------------------------------------------- find

    /**
     * The resolution to render a page with for {@link #read}.
     */
    public static double dpi(PDDocument document, int pageIndex) {
        PDRectangle box = document.getPage(pageIndex).getCropBox();
        double squareInches = Math.max(1, box.getWidth() / 72.0 * box.getHeight() / 72.0);
        return Math.min(DPI, Math.sqrt(MAX_PIXELS / squareInches));
    }

    /**
     * Renders a page for {@link #read}. Nothing else may use the document meanwhile; reading the image takes longer
     * and doesn't need the document.
     */
    public static BufferedImage render(PDDocument document, int pageIndex, double dpi) throws IOException {
        return new PDFRenderer(document).renderImageWithDPI(pageIndex, (float) dpi, ImageType.GRAY);
    }

    /**
     * Finds all QR codes of a page, from top to bottom.
     */
    public static List<Found> find(PDDocument document, int pageIndex) throws IOException {
        double dpi = dpi(document, pageIndex);
        return read(render(document, pageIndex, dpi), dpi);
    }

    /**
     * Finds all QR codes of an image, from top to bottom. Some codes are only found in a smaller image (e.g. a noisy
     * scan) and some only in the big one, so both are searched. If there is none, it is searched once more with one
     * threshold for the whole image, and for light codes on a dark background.
     *
     * @param dpi The resolution of the image.
     */
    public static List<Found> read(BufferedImage image, double dpi) {
        List<Found> found = new ArrayList<>();
        BufferedImage half = gray(image, 0.5);
        LuminanceSource big = source(gray(image, 1));
        LuminanceSource small = source(half);
        double smallDpi = dpi * half.getWidth() / image.getWidth();
        add(found, new HybridBinarizer(big), dpi);
        add(found, new HybridBinarizer(small), smallDpi);
        if (found.isEmpty()) {
            add(found, new GlobalHistogramBinarizer(big), dpi);
            add(found, new HybridBinarizer(small.invert()), smallDpi);
        }
        found.sort(Comparator.comparingDouble(f -> f.area().getY()));
        return found;
    }

    /**
     * A copy of the image with one byte per pixel.
     */
    private static BufferedImage gray(BufferedImage image, double scale) {
        if (scale == 1 && image.getType() == BufferedImage.TYPE_BYTE_GRAY)
            return image;
        BufferedImage gray = new BufferedImage(Math.max(1, (int) (image.getWidth() * scale)),
                Math.max(1, (int) (image.getHeight() * scale)), BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D g = gray.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(image, 0, 0, gray.getWidth(), gray.getHeight(), null);
        g.dispose();
        return gray;
    }

    private static LuminanceSource source(BufferedImage gray) {
        int w = gray.getWidth(), h = gray.getHeight();
        byte[] pixels = ((DataBufferByte) gray.getRaster().getDataBuffer()).getData();
        return new PlanarYUVLuminanceSource(pixels, w, h, 0, 0, w, h, false);
    }

    /**
     * Adds the codes that are not in the list yet.
     */
    private static void add(List<Found> found, Binarizer binarizer, double dpi) {
        BinaryBitmap bitmap = new BinaryBitmap(binarizer);
        for (Result r : decode(bitmap, null)) {
            Rectangle2D area = area(r, dpi);
            if (area == null || r.getText() == null)
                continue;
            boolean known = false;
            for (Found f : found)
                known |= f.area().contains(area.getCenterX(), area.getCenterY());
            if (!known)
                found.add(new Found(inItsCharset(bitmap, r.getText(), area, dpi), area));
        }
    }

    /**
     * A payment code tells its character set in its text, the reader guesses it. If that matters, the code is read
     * again with the right one.
     */
    private static String inItsCharset(BinaryBitmap bitmap, String text, Rectangle2D area, double dpi) {
        Charset charset = PaymentCode.charset(text);
        if (charset == null || text.chars().allMatch(c -> c < 128))
            return text;
        for (Result r : decode(bitmap, charset)) {
            Rectangle2D other = area(r, dpi);
            if (other != null && r.getText() != null && area.contains(other.getCenterX(), other.getCenterY()))
                return r.getText();
        }
        return text;
    }

    /**
     * @param charset The character set of the codes, null to guess it.
     */
    private static List<Result> decode(BinaryBitmap bitmap, Charset charset) {
        Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
        hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        if (charset != null)
            hints.put(DecodeHintType.CHARACTER_SET, charset.name());
        try {
            Result[] results = new QRCodeMultiReader().decodeMultiple(bitmap, hints);
            if (results.length > 0)
                return List.of(results);
        } catch (ReaderException | RuntimeException e) {
            // None found, or what was found is no QR code: the reader for a single code is next.
        }
        try {
            return List.of(new QRCodeReader().decode(bitmap, hints));
        } catch (ReaderException | RuntimeException e) {
            return List.of();
        }
    }

    /**
     * The box around a code in points. The reader gives the centers of the three big squares in its corners, the code
     * goes on for three and a half modules from there.
     *
     * @return Null if the code has no position.
     */
    private static Rectangle2D area(Result result, double dpi) {
        ResultPoint[] p = result.getResultPoints();
        if (p == null || p.length < 3 || p[0] == null || p[1] == null || p[2] == null)
            return null;
        double x = p[1].getX(), y = p[1].getY();
        double downX = p[0].getX() - x, downY = p[0].getY() - y;
        double rightX = p[2].getX() - x, rightY = p[2].getY() - y;
        double side = Math.max(1, Math.hypot(rightX, rightY));
        double more = p[1] instanceof FinderPattern f ? 3.5 * f.getEstimatedModuleSize() / side : 0.1;
        Rectangle2D box = null;
        for (double right : new double[]{-more, 1 + more})
            for (double down : new double[]{-more, 1 + more}) {
                Rectangle2D corner = new Rectangle2D.Double(x + right * rightX + down * downX,
                        y + right * rightY + down * downY, 0, 0);
                if (box == null)
                    box = corner;
                else
                    box.add(corner);
            }
        double points = 72 / dpi;
        return new Rectangle2D.Double(box.getX() * points, box.getY() * points, box.getWidth() * points,
                box.getHeight() * points);
    }
}
