package com.bw.ardenner.template;

import com.bw.ardenner.I18n;
import com.bw.ardenner.template.model.LayoutImage;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.rendering.PDFRenderer;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;

/**
 * Reads the pictures of a layout ({@link LayoutImage}) from files and makes pixels of them for the editor. An SVG is
 * imported by {@link SvgImport}.
 */
public final class LayoutImages {

    /**
     * The longer side of the {@link #preview(LayoutImage)} of a vector picture in pixels.
     */
    private static final int PREVIEW_SIZE = 1200;

    private LayoutImages() {
    }

    /**
     * A PNG or JPEG from a file. Its content tells the format.
     *
     * @param name The name of the file.
     * @throws IOException If it is another format, with a message for the user.
     */
    public static LayoutImage of(String name, byte[] data) throws IOException {
        if (data.length > 3 && (data[0] & 0xff) == 0x89 && data[1] == 'P' && data[2] == 'N' && data[3] == 'G')
            return new LayoutImage(LayoutImage.PNG, data);
        if (data.length > 1 && (data[0] & 0xff) == 0xff && (data[1] & 0xff) == 0xd8)
            return new LayoutImage(LayoutImage.JPEG, data);
        throw new IOException(I18n.t("layout.imageFormat", name));
    }

    /**
     * The picture in pixels, for the editor. A vector picture is on white.
     */
    public static BufferedImage preview(LayoutImage image) throws IOException {
        BufferedImage pixels;
        if (image.isVector()) {
            PDRectangle box = size(image.data());
            double scale = PREVIEW_SIZE / Math.max(box.getWidth(), box.getHeight());
            pixels = render(image.data(), Math.max(1, (int) Math.round(box.getWidth() * scale)),
                    Math.max(1, (int) Math.round(box.getHeight() * scale)));
        } else {
            pixels = ImageIO.read(new ByteArrayInputStream(image.data()));
        }
        if (pixels == null)
            throw new IOException("not readable");
        return pixels;
    }

    /**
     * The size of the page of a vector picture, in its units.
     */
    static PDRectangle size(byte[] pdf) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return document.getPage(0).getCropBox();
        }
    }

    /**
     * Draws a vector picture with PDFBox on white.
     *
     * @param width  The width in pixels.
     * @param height The height in pixels.
     */
    static BufferedImage render(byte[] pdf, int width, int height) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            PDRectangle box = document.getPage(0).getCropBox();
            BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = image.createGraphics();
            try {
                g.setColor(Color.WHITE);
                g.fillRect(0, 0, width, height);
                // PDFBox clears the page with the background.
                g.setBackground(Color.WHITE);
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                // As wide and as high as asked, also if the aspect ratio differs by rounding.
                g.scale(width / box.getWidth(), height / box.getHeight());
                new PDFRenderer(document).renderPageToGraphics(0, g, 1);
            } finally {
                g.dispose();
            }
            return image;
        }
    }
}
