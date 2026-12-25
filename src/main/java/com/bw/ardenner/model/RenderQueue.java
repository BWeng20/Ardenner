package com.bw.ardenner.model;

import com.bw.ardenner.Errors;
import com.bw.ardenner.I18n;
import com.bw.ardenner.Log;
import com.bw.ardenner.Preferences;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.rendering.PDFRenderer;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.beans.PropertyChangeListener;
import java.util.concurrent.LinkedBlockingDeque;

/**
 * Worker-Queue with background thread to render pages.
 */
public class RenderQueue {

    private final LinkedBlockingDeque<DocumentProxy> documentQueue = new LinkedBlockingDeque<>();
    private boolean running = false;
    private int dpi = 300;

    /**
     * Starts the queue worker.
     * The thread will be marked as daemon.
     */
    public void start() {
        if (!running) {
            var prefs = Preferences.getInstance();
            dpi = prefs.getDpi();
            prefs.addPropertyChangeListener(propertyChangeListener, Preferences.USER_PREF_DPI);
            running = true;
            worker = new PdfRenderWorker();
            worker.setDaemon(true);
            worker.setName("PdfRenderer");
            worker.start();
        }
    }

    private final PropertyChangeListener propertyChangeListener =
            evt -> dpi = Preferences.getInstance().getDpi();

    public void stop() {
        Preferences.getInstance().removePropertyChangeListener(propertyChangeListener, Preferences.USER_PREF_DPI);
        if (running) {
            running = false;
            documentQueue.clear();
            // Wakes the worker from take(), so it can see that it should end.
            if (worker != null)
                worker.interrupt();
            worker = null;
        }
    }

    private Thread worker;

    public void addDocument(DocumentProxy document) {
        if (document != null)
            documentQueue.offer(document);
    }


    protected class PdfRenderWorker extends Thread {

        @Override
        public void run() {
            while (running) {
                DocumentProxy proxy;

                try {

                    try {
                        proxy = documentQueue.take();
                    } catch (InterruptedException ignored) {
                        continue;
                    }
                    if (proxy.isClosed())
                        continue;
                    PDDocument document = proxy.getDocument();
                    if (document != null) {
                        Log.debug("Render document started");
                        PDFRenderer renderer = new PDFRenderer(document);

                        RenderingHints renderingHints = new RenderingHints(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                        renderingHints.put(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                        renderingHints.put(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
                        renderer.setRenderingHints(renderingHints);

                        // The next page is chosen again after each one: pages that came onto the screen meanwhile
                        // come first, pages that left it are not rendered in full any more.
                        while (true) {
                            if (proxy.isClosed())
                                break;
                            if (proxy.getDocument() != document) {
                                // The document was replaced (e.g. by a repair): start again with the new one.
                                documentQueue.offer(proxy);
                                break;
                            }
                            Page page = proxy.nextPageToRender();
                            if (page == null)
                                break;
                            render(proxy, document, renderer, page);
                        }
                        Log.debug("Render document finished");
                    }
                } catch (Exception e) {
                    Log.error("Render document failed: %s", e.getMessage());
                    Log.exception(e);
                }
            }
        }

        /**
         * Renders the page: in full quality if it is on the screen, else its preview.
         */
        private void render(DocumentProxy proxy, PDDocument document, PDFRenderer renderer, Page page) {
            int index = page.pageNb - 1;
            boolean full = page.visible && page.image == null;
            int resolution = full ? dpi : Page.PREVIEW_DPI;
            try {
                final int generation = proxy.getRedrawGeneration();
                BufferedImage image;
                PDRectangle box;
                int rotation;
                // Not while the document is saved or changed, see DocumentProxy.getDocumentLock.
                synchronized (proxy.getDocumentLock()) {
                    if (index >= document.getNumberOfPages()) {
                        page.error = I18n.t("render.range");
                        pageRendered(page);
                        return;
                    }
                    Log.debug("Render page #%d at %d dpi", index, resolution);
                    image = renderer.renderImageWithDPI(index, resolution);
                    PDPage pd = document.getPage(index);
                    box = pd.getCropBox();
                    rotation = pd.getRotation();
                }
                if (generation != proxy.getRedrawGeneration()) {
                    // The content changed while rendering (e.g. a font was replaced): the page is rendered again.
                    return;
                }
                if (image == null) {
                    page.error = I18n.t("render.unknown");
                    pageRendered(page);
                    return;
                }
                boolean turned = Math.floorMod(rotation, 180) == 90;
                page.widthPt = turned ? box.getHeight() : box.getWidth();
                page.heightPt = turned ? box.getWidth() : box.getHeight();
                page.error = null;
                if (full) {
                    page.dpi = resolution;
                    page.image = image;
                    if (page.preview == null)
                        page.preview = scaled(image, Page.PREVIEW_DPI / (double) resolution);
                } else {
                    page.preview = image;
                }
                pageRendered(page);
                if (full)
                    proxy.dropHiddenImages();
            } catch (Exception e) {
                if (proxy.getDocument() != document) {
                    // The old document was closed meanwhile: not an error of the page.
                    return;
                }
                page.error = Errors.reason(e);
                pageRendered(page);
            }
        }

        private static BufferedImage scaled(BufferedImage image, double factor) {
            int w = Math.max(1, (int) Math.round(image.getWidth() * factor));
            int h = Math.max(1, (int) Math.round(image.getHeight() * factor));
            BufferedImage small = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = small.createGraphics();
            try {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(image, 0, 0, w, h, null);
            } finally {
                g.dispose();
            }
            return small;
        }

        private void pageRendered(Page page) {
            page.document.firePageRendered(page);
        }
    }
}
