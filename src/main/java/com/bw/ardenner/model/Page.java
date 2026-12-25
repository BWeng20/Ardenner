package com.bw.ardenner.model;

import com.bw.ardenner.ImageExtractor;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class Page {

    public final DocumentProxy document;
    public int pageNb;
    public int pageCount;

    /**
     * The resolution of the {@link #preview}.
     */
    public static final int PREVIEW_DPI = 24;

    /**
     * The resolution of {@link #image}.
     */
    public volatile int dpi = 0;
    /**
     * The scale the page is drawn with, relative to the image that is shown (see {@link #shownImage()}).
     */
    public double scale = 0;
    /**
     * The page in full quality, only while it is shown or was shown a short while ago, see
     * {@link DocumentProxy#dropHiddenImages()}. Null otherwise.
     */
    public volatile BufferedImage image;
    /**
     * The page in a very low resolution ({@link #PREVIEW_DPI}), for all pages: shown scaled until the full image is
     * there.
     */
    public volatile BufferedImage preview;
    /**
     * The size of the page as shown (rotated) in points, 0 if not known yet.
     */
    public volatile double widthPt;
    public volatile double heightPt;
    /**
     * True while the page is on the screen: then it is rendered in full quality.
     */
    public volatile boolean visible;
    /**
     * When the page was on the screen last ({@link System#nanoTime()}).
     */
    public volatile long shownAt;
    public volatile String error;

    public Page(DocumentProxy document, int pageNb, int pageCount) {
        this.pageNb = pageNb;
        this.document = document;
        this.pageCount = pageCount;
    }

    /**
     * @return The image to draw: the full one if it is there, else the preview, null if none is rendered yet.
     */
    public BufferedImage shownImage() {
        BufferedImage full = image;
        return full != null ? full : preview;
    }

    /**
     * @return The resolution of {@link #shownImage()}.
     */
    public int shownDpi() {
        return image != null && dpi > 0 ? dpi : PREVIEW_DPI;
    }

    /**
     * The page changed (e.g. rotated, redacted): its images and size are rendered again.
     */
    public void invalidate() {
        image = null;
        preview = null;
        widthPt = 0;
        heightPt = 0;
        scale = 0;
        error = null;
    }

    public void rotatePage(int degree) {
        document.rotatePage(pageNb, degree);
    }

    public int getRotation() {
        return document.getPageRotation(pageNb);
    }

    public void movePage(int i) {
        document.movePage(pageNb, i);
    }

    public static class ImageResource {
        public String name;
        public BufferedImage image;
        public String error;

        /**
         * True if the image was placed by a signature function, e.g. Adobe "Fill &amp; Sign"
         * or as appearance of a signature field.
         */
        public boolean signature;

        public double x;
        public double y;

        public double scaleX;
        public double scaleY;

        public String toString() {
            if (signature)
                return "(signature) " + toStringPlain();
            return toStringPlain();
        }

        private String toStringPlain() {
            if (image == null)
                return name + " " + x + "," + y + " scale " + scaleX + " x " + scaleY;
            else
                return name + " " + x + "," + y + " scale " + scaleX + " x " + scaleY + " size " + image.getWidth() + " x " + image.getHeight();
        }
    }

    public List<ImageResource> getImages() throws IOException {
        return new ArrayList<>(ImageExtractor.getImages(document.getDocument(), pageNb - 1));
    }
}
