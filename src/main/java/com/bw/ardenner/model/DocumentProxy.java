package com.bw.ardenner.model;

import com.bw.ardenner.Errors;
import com.bw.ardenner.I18n;
import com.bw.ardenner.invoice.EInvoice;
import com.bw.ardenner.DocumentInformation;
import com.bw.ardenner.Log;
import com.bw.ardenner.fonts.FontSource;
import com.bw.ardenner.fonts.PdfFontEmbedder;
import com.bw.ardenner.fonts.PdfFontMerger;
import com.bw.ardenner.fonts.PdfFonts;
import com.bw.ardenner.PdfRisk;
import com.bw.ardenner.PdfStandardProfile;
import com.bw.ardenner.PdfStandard;
import com.bw.ardenner.Preferences;
import com.bw.ardenner.Redactor;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.multipdf.PDFMergerUtility;
import org.apache.pdfbox.pdfwriter.compress.CompressParameters;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.PDPageTree;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.rendering.PDFRenderer;

import javax.swing.SwingUtilities;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;

/**
 * Simple proxy for lazy asynchronous handling of the pdf documents.
 */
public class DocumentProxy {

    public final List<Page> pages = new ArrayList<>();

    /**
     * True if the document was changed since it was loaded or {@link #clearModified} was called.
     */
    private volatile boolean modified;

    public boolean isModified() {
        return modified;
    }

    /**
     * Marks the document as changed, e.g. if it was carried over from another instance of the user interface.
     */
    public void setModified() {
        changeModified(true);
    }

    /**
     * Call after the document was saved.
     */
    public void clearModified() {
        changeModified(false);
    }

    /**
     * Called (from any thread) when the document becomes changed or unchanged, see {@link #isModified()}.
     */
    public Runnable modifiedListener;

    private void changeModified(boolean value) {
        if (modified == value)
            return;
        modified = value;
        if (modifiedListener != null)
            modifiedListener.run();
    }
    private final List<DocumentConsumer> docConsumerList = new ArrayList<>();
    private boolean closed = false;
    private PDDocument document;
    private final RenderQueue renderQueue;
    private final List<DocumentProxy.PageConsumer> pageConsumerList = new ArrayList<>();

    public final Deque<PdfLoadWorker> loadWorker = new ArrayDeque<>();
    public PdfLoadWorker currentLoader;

    public String error;
    /**
     * The password the last file was opened with, null for none: the signatures of an encrypted file are checked with
     * it.
     */
    public volatile String openPassword;

    /**
     * Optional check for documents that shall be appended to the effective document.
     * Returns an error message to refuse the document, null to accept it.
     */
    public java.util.function.Function<PDDocument, String> appendCheck;

    /**
     * Optional check before an invoice is added (attached, or by appending a document that has one): an invoice needs
     * PDF/A-3, so the hook may ask whether the document can be switched, and does so.
     * Returns an error message to abort the operation, null to continue.
     */
    public java.util.function.Supplier<String> invoiceStandardCheck;

    /**
     * Called (from any thread) with what was changed if the document had to be fixed for PDF/A before an
     * invoice was attached, see {@link #attachInvoice}.
     */
    public java.util.function.Consumer<Map<String, Integer>> pdfaFixListener;

    /**
     * Called (from any thread) with the file name and the warnings of {@link com.bw.ardenner.PdfRisk}
     * for each loaded file. Without a listener the warnings are written to stderr.
     */
    public java.util.function.BiConsumer<String, List<String>> riskListener;

    /**
     * Reports what is unsupported or gets lost in a loaded file, see {@link #riskListener}.
     */
    public void reportRisks(String fileName, List<String> risks) {
        if (risks.isEmpty())
            return;
        if (riskListener != null)
            riskListener.accept(fileName, risks);
        else
            risks.forEach(r -> Log.error("Warning (%s): %s", fileName, r));
    }

    /**
     * Checks a loaded document before it is appended, see {@link #appendCheck}.
     *
     * @return An error message if the document is refused, null if it can be used.
     * The first document is always accepted, it is not appended.
     */
    public String checkAppend(PDDocument candidate) {
        if (candidate == null || document == null || appendCheck == null)
            return null;
        return appendCheck.apply(candidate);
    }

    public DocumentProxy(RenderQueue renderQueue) {
        this.renderQueue = renderQueue;
    }

    /**
     * Guards the PDFBox document, which is not thread safe: rendering, saving (e.g. for veraPDF) and
     * changes of the document must not run at the same time. Otherwise a save can write the document while it is
     * changed and write broken bytes, e.g. a veraPDF check reports errors that are no errors.<br>
     * Held for every change of the document and when it is replaced or closed, so nobody saves or renders a
     * closed document.<br>
     * Lock order: the monitor of this object first, then this lock. Never call listeners or take the monitor of
     * this object while holding it.
     */
    private final Object documentLock = new Object();

    /**
     * @return The lock to hold while the document is read or changed outside of this class, see {@link #documentLock}.
     */
    public Object getDocumentLock() {
        return documentLock;
    }

    /**
     * Starts the next background loader task.
     * Document for document and if all documents are loaded, renders all pages.<br>
     * This is done parallel to the UI that shows the known pages.
     */
    public synchronized void startNextLoader() {
        if (currentLoader == null || currentLoader.isFinished()) {
            do {
                currentLoader = loadWorker.pollFirst();
            } while (currentLoader != null && currentLoader.isFinished());
            if (currentLoader != null) {
                currentLoader.execute();
            }
        }
        if (currentLoader == null && DocumentProxy.this.document != null) {
            int pageCount = DocumentProxy.this.document.getNumberOfPages();
            while (pages.size() < pageCount) {
                Page page = new Page(DocumentProxy.this, pages.size() + 1, pageCount);
                pages.add(page);
            }
            renderQueue.addDocument(this);
        }
    }

    /**
     * Get the effective document
     *
     * @return Null if no document was loaded yet.
     */
    public PDDocument getDocument() {
        return document;
    }

    /**
     * Set the effective document
     */
    public void setDocument(PDDocument document) {
        this.document = document;
    }


    /**
     * Adds a Page consumer.<br>
     * The method calls the consumer directly from this inside call
     * for already available pages.
     *
     * @param consumer The consumer.
     */
    public void addPageConsumer(PageConsumer consumer) {
        ensuredNotClosed();
        synchronized (pageConsumerList) {
            pageConsumerList.remove(consumer);
            pageConsumerList.add(consumer);
        }
        synchronized (this) {
            for (Page p : pages)
                if (p.shownImage() != null)
                    consumer.pageRendered(p);
        }
    }

    public void removePageConsumer(PageConsumer consumer) {
        synchronized (pageConsumerList) {
            pageConsumerList.remove(consumer);
        }
    }

    private boolean notificationTriggered = false;
    private final List<Page> renderedPages = new LinkedList<>();

    /**
     * Called by renderer if a page was finished.<br>
     * Called from worker threads.
     */
    public void firePageRendered(Page page) {
        if (closed || page == null)
            return;
        synchronized (renderedPages) {
            renderedPages.add(page);
            if (!notificationTriggered) {
                notificationTriggered = true;
                SwingUtilities.invokeLater(() -> {
                    List<Page> pages;
                    synchronized (renderedPages) {
                        notificationTriggered = false;
                        pages = new ArrayList<>(renderedPages);
                        renderedPages.clear();
                    }
                    List<PageConsumer> l;
                    synchronized (pageConsumerList) {
                        l = new ArrayList<>(pageConsumerList);
                    }
                    Log.debug("%d pages finished", pages.size());
                    for (Page p : pages) {
                        for (var pc : l) {
                            pc.pageRendered(p);
                        }
                    }
                });
            }
        }
    }

    /**
     * Adds a consumer. Calls the consumer directly from this call if the document was loaded.
     *
     * @param consumer The consumer.
     */
    public void addDocumentConsumer(DocumentConsumer consumer) {
        ensuredNotClosed();
        synchronized (docConsumerList) {
            docConsumerList.remove(consumer);
            docConsumerList.add(consumer);
        }
        synchronized (this) {
            if (document != null) {
                consumer.documentLoaded(document);
            } else if (error != null) {
                consumer.failed(error);
            }
        }
    }

    public void removeDocumentConsumer(DocumentConsumer consumer) {
        synchronized (docConsumerList) {
            docConsumerList.remove(consumer);
        }
    }

    /**
     * Incremented with each announced change that may change the conformance to a standard (e.g. PDF/A), see
     * {@link #fireDocumentLoaded()}. Rotating, moving and deleting pages don't count: the UI needs no new
     * veraPDF check for them.
     */
    private final java.util.concurrent.atomic.AtomicInteger contentGeneration = new java.util.concurrent.atomic.AtomicInteger();

    /**
     * @return The number of announced changes that may change the conformance, see {@link #contentGeneration}.
     */
    public int getContentGeneration() {
        return contentGeneration.get();
    }

    /**
     * Tells the listeners that the document was loaded or changed.
     */
    public void fireDocumentLoaded() {
        contentGeneration.incrementAndGet();
        fireDocumentChanged();
    }

    /**
     * Tells the listeners that the document changed, without counting it as a change of the content,
     * see {@link #contentGeneration}.
     */
    private void fireDocumentChanged() {
        if (closed)
            return;
        List<DocumentConsumer> l;
        synchronized (docConsumerList) {
            l = new ArrayList<>(docConsumerList);
        }
        for (var dc : l) {
            if (error == null) {
                if (document != null)
                    dc.documentLoaded(document);
            } else
                dc.failed(error);
        }
        List<Page> toFire;
        synchronized (this) {
            toFire = new ArrayList<>(pages);
        }
        for (Page p : toFire) {
            if (p.shownImage() != null)
                firePageRendered(p);
        }
    }

    /**
     * CLose all resources and stops any background activity.<br>
     * The proxy is not usable after this call and will throw IllegalStateExceptions if you try.
     */
    public synchronized void close() {
        closed = true;
        docConsumerList.clear();
        pageConsumerList.clear();
        synchronized (documentLock) {
            if (document != null) {
                try {
                    document.close();
                } catch (Exception e) {
                    Log.error("Error closing document: %s", e.getMessage());
                }
                document = null;
            }
        }
        loadWorker.clear();
        if (currentLoader != null) {
            var cl = currentLoader;
            currentLoader = null;
            if (!cl.isFinished())
                cl.cancel();
        }
    }

    /**
     * Moves a page by offset. The ensure no cache issues, the complete document is re-rendered.
     *
     * @param pageNb The 1-based page number.
     * @param offset The offset
     */
    public void movePage(int pageNb, int offset) {
        ensuredDocument();
        final int pageCount = pages.size();
        if (pageNb < 1 || pageNb > pageCount) {
            throw new IllegalArgumentException("Page " + pageNb + " is out of range");
        }

        PDPageTree tree = document.getDocumentCatalog().getPages();
        final int pageIndex = pageNb - 1;
        final int targetPrevPageIndex = (offset < 0) ? (pageIndex + offset - 1) : (pageIndex + offset);

        if (targetPrevPageIndex != pageIndex) {
            synchronized (documentLock) {
                if (targetPrevPageIndex >= 0) {
                    if (targetPrevPageIndex < pageCount) {
                        PDPage pdPage = tree.get(pageIndex);
                        PDPage prevPage = tree.get(targetPrevPageIndex);
                        tree.remove(pageIndex);
                        tree.insertAfter(pdPage, prevPage);
                    } else
                        return;
                } else if (pageIndex > 0) {
                    PDPage pdPage = tree.get(pageIndex);
                    PDPage nextPage = tree.get(0);
                    tree.remove(pageIndex);
                    tree.insertBefore(pdPage, nextPage);
                } else
                    return;
            }

            synchronized (this) {
                pages.clear();
                for (int i = 0; i < pageCount; ++i) {
                    Page page = new Page(DocumentProxy.this, i + 1, pageCount);
                    pages.add(page);
                }
            }
            setModified();
            refirePages(false);
        }
    }

    /**
     * Get the rotation of a page.
     *
     * @param pageNb The 1-based page number.
     * @return The rotation in degree 0,90,180 or 270.
     */
    public int getPageRotation(int pageNb) {
        ensuredDocument();

        if (document.getNumberOfPages() >= pageNb) {
            int pageIndex = pageNb - 1;
            PDPage pd = document.getPage(pageIndex);
            return pd.getRotation();
        } else
            return 0;
    }

    public void rotatePage(int pageNb, int degree) {
        ensuredDocument();

        if (document.getNumberOfPages() >= pageNb) {
            int pageIndex = pageNb - 1;

            Page p = pages.get(pageIndex);
            p.invalidate();
            synchronized (documentLock) {
                PDPage pd = document.getPage(pageIndex);
                pd.setRotation(pd.getRotation() + degree);
            }
            setModified();
            refirePages(false);
        }
    }

    public void rotatePages(int degree) {
        ensuredDocument();

        for (int pageIndex = 0; pageIndex < document.getNumberOfPages(); ++pageIndex) {
            Page p = pages.get(pageIndex);
            p.invalidate();
            synchronized (documentLock) {
                PDPage pd = document.getPage(pageIndex);
                pd.setRotation(pd.getRotation() + degree);
            }
        }
        setModified();
        refirePages(false);
    }

    private void renderPageToImage(PDFRenderer pdfRenderer, final int pageIndex) throws IOException {

        final PDPage oldPage = document.getPage(pageIndex);

        int rotation = oldPage.getRotation();
        oldPage.setRotation(0);

        PDRectangle mediaBox = oldPage.getMediaBox();
        PDPage newPage = new PDPage(mediaBox);

        int dpi = Preferences.getInstance().getDpi();

        BufferedImage bim = pdfRenderer.renderImageWithDPI(pageIndex, dpi);
        PDImageXObject pdImage = LosslessFactory.createFromImage(document, bim);

        try (PDPageContentStream contentStream = new PDPageContentStream(document, newPage)) {
            contentStream.drawImage(pdImage, 0, 0, mediaBox.getWidth(), mediaBox.getHeight());
        }
        newPage.setRotation(rotation);

        var pageTree = document.getPages();
        pageTree.insertAfter(newPage, oldPage);
        pageTree.remove(oldPage);

        // should visibly the same, but to ensure WYSIWYG, force to re-render the page
        pages.get(pageIndex).invalidate();
    }

    /**
     * Replaces a page by its rendered image.
     *
     * @param pageNb The 1-based page number.
     * @throws IOException If the page has images that can't be decoded (they would be blank in the image, nothing
     *                     is changed then) or rendering failed.
     */
    public void renderPageToImage(int pageNb) throws IOException {
        ensuredDocument();
        if (document.getNumberOfPages() >= pageNb) {
            checkDecodableImages(pageNb, pageNb);
            PDFRenderer pdfRenderer = new PDFRenderer(document);
            final boolean tagged = PdfRisk.isTagged(document);
            // The page is an image afterwards: check it before.
            List<String> risks = new ArrayList<>(PdfRisk.renderingRisks(document, List.of(pageNb)));
            synchronized (documentLock) {
                renderPageToImage(pdfRenderer, pageNb - 1);
            }
            setModified();
            // The page is an image now, its tags are gone.
            risks.addAll(PdfRisk.tagsLost(tagged, null));
            reportRisks(I18n.t("risk.toImage"), risks);
            refirePages();
        }
    }

    /**
     * Replaces all pages by their rendered images.
     *
     * @throws IOException If a page has images that can't be decoded (they would be blank in the image, nothing is
     *                     changed then) or rendering failed (the pages before are converted then).
     */
    public void renderAllPagesToImage() throws IOException {
        ensuredDocument();
        checkDecodableImages(1, document.getNumberOfPages());
        final boolean tagged = PdfRisk.isTagged(document);
        List<Integer> all = new ArrayList<>();
        for (int pageNb = 1; pageNb <= document.getNumberOfPages(); ++pageNb)
            all.add(pageNb);
        List<String> risks = new ArrayList<>(PdfRisk.renderingRisks(document, all));
        risks.addAll(PdfRisk.tagsLost(tagged, null));
        try {
            PDFRenderer pdfRenderer = new PDFRenderer(document);
            for (int pageIndex = 0; pageIndex < document.getNumberOfPages(); ++pageIndex) {
                synchronized (documentLock) {
                    renderPageToImage(pdfRenderer, pageIndex);
                }
            }
        } finally {
            setModified();
            reportRisks(I18n.t("risk.toImage"), risks);
            refirePages();
        }
    }

    /**
     * Refuses pages with images that PDFBox can't decode, see {@link PdfRisk#hasUndecodableImages(PDPage)}.
     *
     * @param from First 1-based page number.
     * @param to   Last 1-based page number.
     * @throws IOException With the numbers of these pages.
     */
    private void checkDecodableImages(int from, int to) throws IOException {
        List<String> undecodable = new ArrayList<>();
        for (int pageNb = from; pageNb <= to; ++pageNb) {
            if (PdfRisk.hasUndecodableImages(document.getPage(pageNb - 1)))
                undecodable.add(String.valueOf(pageNb));
        }
        if (!undecodable.isEmpty())
            throw new IOException(I18n.t("toImage.undecodableImages", String.join(", ", undecodable)));
    }

    /**
     * Permanently removes the regions, see {@link Redactor}. The affected pages are replaced by images.
     *
     * @param regions Regions in unrotated page coordinates.
     */
    public void redact(List<Redactor.Region> regions) throws IOException {
        ensuredDocument();
        Preferences prefs = Preferences.getInstance();
        final boolean tagged;
        final List<String> risks;
        synchronized (documentLock) {
            tagged = PdfRisk.isTagged(document);
            // The redacted pages are images afterwards: check them before.
            risks = new ArrayList<>(PdfRisk.renderingRisks(document, regions.stream().map(r -> r.pageNb).toList()));
            Redactor.redact(document, regions, prefs.getDpi(), prefs.getRedactionColor(), prefs.isRedactionAntialiasing());
        }
        if (!regions.isEmpty())
            setModified();
        // The redacted pages are images now, their tags are gone.
        risks.addAll(PdfRisk.tagsLost(tagged, null));
        if (!regions.isEmpty())
            reportRisks(I18n.t("risk.redaction"), risks);
        synchronized (this) {
            for (Redactor.Region r : regions) {
                pages.get(r.pageNb - 1).invalidate();
            }
        }
        refirePages();
    }

    /**
     * Attaches an invoice XML (ZUGFeRD/Factur-X) to the effective document, see {@link EInvoice#attachXml}.
     * An existing invoice is replaced. The visible pages are not changed.<br>
     * The document is fixed for PDF/A first, see {@link #fixPdfa}, then the invoice is attached.
     * The {@link #pdfaFixListener} gets what was fixed.
     *
     * @throws EInvoice.NotConformException If the result was no valid invoice. The PDF/A fixes are kept then.
     */
    public void attachInvoice(byte[] xml) throws IOException {
        attachInvoice(xml, true);
    }

    /**
     * Makes the document an e-invoice with the invoice data it has, as {@link #attachInvoice} does, but the result is
     * not validated: the invoice data stays as it is, its own errors are reported by the check of the invoice.
     *
     * @return False if the document has no invoice data.
     */
    public boolean repairInvoice() throws IOException {
        ensuredDocument();
        byte[] xml;
        synchronized (documentLock) {
            xml = EInvoice.extractXml(document).orElse(null);
        }
        if (xml == null)
            return false;
        attachInvoice(xml, false);
        return true;
    }

    private void attachInvoice(byte[] xml, boolean strict) throws IOException {
        ensuredDocument();
        String refused = invoiceStandardCheck == null ? null : invoiceStandardCheck.get();
        if (refused != null)
            throw new EInvoice.NotConformException(refused);
        Map<String, Integer> changes;
        try {
            changes = fixPdfa();
        } catch (com.bw.ardenner.fonts.FontEmbedException e) {
            throw new EInvoice.NotConformException(Errors.reason(e));
        }
        if (!changes.isEmpty() && pdfaFixListener != null)
            pdfaFixListener.accept(changes);
        PDDocument newDocument = Loader.loadPDF(strict ? EInvoice.attachXmlStrict(getBytes(), xml)
                : EInvoice.attachXml(getBytes(), xml));
        synchronized (this) {
            synchronized (documentLock) {
                // The library replaces the producer etc., keep the ones of the document.
                DocumentInformation.copy(document, newDocument);
            }
            replaceDocument(newDocument);
        }
        setModified();
        fireDocumentLoaded();
    }

    /**
     * Fixes what PDF/A forbids, see {@link PdfStandard#fixPdfaIssues}. The thumbnails are redrawn if the
     * document was changed.
     *
     * @return What was changed and how often, empty if nothing.
     */
    public Map<String, Integer> fixPdfa() throws IOException {
        return fixPdfa(false);
    }

    /**
     * Checks if a repair could switch the standard of the document to PDF/A-3 to keep attachments, see
     * {@link PdfStandard#hasAttachmentsBeforePdfa3}. The caller asks the user before it repairs with the switch.
     */
    public boolean pdfaUpgradeOffered() {
        ensuredDocument();
        return PdfStandard.hasAttachmentsBeforePdfa3(document);
    }

    /**
     * Like {@link #fixPdfa()}.
     *
     * @param upgradeToPdfa3 True to declare PDF/A-3 for a PDF/A-1 or PDF/A-2 document with attachments, see
     *                       {@link PdfStandard#repairPdfa(byte[], boolean)}. Only after the user agreed.
     */
    public Map<String, Integer> fixPdfa(boolean upgradeToPdfa3) throws IOException {
        ensuredDocument();
        PdfStandard.Repair repair = PdfStandard.repairPdfa(getBytes(), upgradeToPdfa3);
        if (repair.pdf() != null) {
            replaceDocument(Loader.loadPDF(repair.pdf()));
            setModified();
            redrawAllPages();
        }
        return repair.changes();
    }

    /**
     * Replaces the effective document and closes the old one. A save or rendering of the old document finishes
     * first, see {@link #documentLock}.
     */
    private synchronized void replaceDocument(PDDocument newDocument) {
        synchronized (documentLock) {
            PDDocument old = document;
            document = newDocument;
            IOUtils.closeQuietly(old);
        }
    }

    /**
     * Shows what {@link #fixPdfa} would change, without touching the document.
     *
     * @return What would be changed and how often, empty if nothing or if the document declares no PDF/A.
     */
    public Map<String, Integer> previewPdfaRepair() throws IOException {
        ensuredDocument();
        PdfStandardProfile profile = PdfStandard.profile(document);
        return profile == null || !profile.isPdfa() ? Map.of() : PdfStandard.repairPdfa(getBytes()).changes();
    }

    /**
     * Converts the document to a PDF/A level, see {@link PdfStandard#convertTo}. The thumbnails are redrawn and
     * listeners are told if the document was changed.
     *
     * @param target  The level, null to remove the PDF/A declaration.
     * @param version The PDF version, null to keep it.
     * @return What was changed and how often, empty if nothing.
     */
    public Map<String, Integer> convertToStandard(PdfStandardProfile target, Float version) throws IOException {
        Map<String, Integer> changes = convertToStandardQuietly(target, version);
        if (!changes.isEmpty())
            fireDocumentLoaded();
        return changes;
    }

    /**
     * Like {@link #convertToStandard}, but the listeners are not told: for operations which continue with the document.
     */
    public Map<String, Integer> convertToStandardQuietly(PdfStandardProfile target, Float version) throws IOException {
        ensuredDocument();
        // A conversion that fails halfway would leave the document changed (e.g. declared as PDF/A), so it is
        // tried on a copy first.
        try (PDDocument copy = Loader.loadPDF(getBytes())) {
            PdfStandard.convertTo(copy, target, version);
        }
        Map<String, Integer> changes;
        synchronized (documentLock) {
            changes = PdfStandard.convertTo(document, target, version);
        }
        if (!changes.isEmpty()) {
            setModified();
            redrawAllPages();
        }
        return changes;
    }

    /**
     * Checks the document with veraPDF, see {@link com.bw.ardenner.PdfaValidator}.
     *
     * @return The result of the verification.
     */
    public com.bw.ardenner.ValidationResult validatePdfa() throws IOException {
        ensuredDocument();
        return com.bw.ardenner.PdfaValidator.validate(getBytes());
    }

    /**
     * Incremented each time the content of the pages was changed in place (e.g. a font was replaced).
     * A page rendered while this changes is rendered again, see {@link RenderQueue}.
     */
    private volatile int redrawGeneration;

    public int getRedrawGeneration() {
        return redrawGeneration;
    }

    /**
     * The objects of the document were changed directly (e.g. in the PDF Inspector): marks it as changed, makes as
     * many pages as the document has now, redraws them and tells the listeners.
     */
    public void objectsChanged() {
        ensuredDocument();
        int pageCount;
        synchronized (documentLock) {
            pageCount = document.getNumberOfPages();
        }
        synchronized (this) {
            if (pages.size() != pageCount) {
                pages.clear();
                for (int i = 0; i < pageCount; ++i)
                    pages.add(new Page(this, i + 1, pageCount));
            }
        }
        setModified();
        redrawAllPages();
    }

    /**
     * Redraws all thumbnails after the content of the pages was changed in place.<br>
     * The document caches the loaded fonts and other resources, so the cache is dropped too, otherwise the
     * pages would be drawn with the old objects.
     */
    private void redrawAllPages() {
        synchronized (this) {
            ++redrawGeneration;
        }
        synchronized (documentLock) {
            document.setResourceCache(org.apache.pdfbox.pdmodel.ResourceCacheFactory.createResourceCache());
        }
        synchronized (this) {
            for (Page p : pages)
                p.invalidate();
        }
        refirePages();
    }

    /**
     * Lists the fonts of the effective document.
     */
    public List<PdfFonts.FontInfo> getFonts() {
        ensuredDocument();
        return PdfFonts.list(document);
    }

    /**
     * Counts the fonts which exist more than once with the same content, see {@link PdfFontMerger}.
     */
    public PdfFontMerger.Result findDuplicateFonts() throws IOException {
        ensuredDocument();
        return PdfFontMerger.find(document);
    }

    /**
     * Merges fonts which exist more than once with the same content, see {@link PdfFontMerger}.
     * The pages look the same, so the thumbnails stay.
     */
    public PdfFontMerger.Result mergeDuplicateFonts() throws IOException {
        ensuredDocument();
        PdfFontMerger.Result result;
        synchronized (documentLock) {
            result = PdfFontMerger.merge(document);
        }
        if (result.groups() > 0)
            setModified();
        return result;
    }

    /**
     * Replaces the font program of a font by a bundled font, see {@link PdfFontEmbedder#replace}.
     * The thumbnails are redrawn.
     *
     * @param font The font dictionary, see {@link #getFonts}.
     */
    public void replaceFont(org.apache.pdfbox.cos.COSDictionary font, FontSource source) throws IOException {
        ensuredDocument();
        synchronized (documentLock) {
            PdfFontEmbedder.replace(document, font, source);
        }
        setModified();
        redrawAllPages();
    }

    /**
     * Removes the invoice XML from the effective document.
     *
     * @return True if there was an invoice.
     */
    public boolean removeInvoice() throws IOException {
        ensuredDocument();
        boolean removed;
        synchronized (documentLock) {
            removed = EInvoice.removeXml(document);
        }
        if (removed)
            setModified();
        if (removed)
            // Let the UI update what depends on the invoice (e.g. the standards label).
            fireDocumentLoaded();
        return removed;
    }

    public void deletePage(int pageNb) {

        ensuredDocument();

        if (document.getNumberOfPages() >= pageNb) {

            int pageIndex = pageNb - 1;

            // 0-based index!
            synchronized (documentLock) {
                document.removePage(pageIndex);
            }
            setModified();
            pages.remove(pageIndex);
            int pageCount = pages.size();
            for (int i = 0; i < pageCount; ++i) {
                Page p = pages.get(i);
                p.pageNb = i + 1;
                p.pageCount = pageCount;
            }
            refirePages(false);
        }
    }

    private void refirePages() {
        refirePages(true);
    }

    /**
     * Tells the listeners about the change and renders the pages without image.
     *
     * @param contentChanged False if only pages were rotated, moved or deleted, see {@link #contentGeneration}.
     */
    private void refirePages(boolean contentChanged) {
        if (contentChanged)
            fireDocumentLoaded();
        else
            fireDocumentChanged();
        if (needsRendering())
            renderQueue.addDocument(this);
    }

    public void ensuredNotClosed() {
        if (closed)
            throw new IllegalStateException("Document is closed");
    }

    protected void ensuredDocument() {
        ensuredNotClosed();
        if (document == null)
            throw new IllegalStateException("No Document loaded");
    }

    public synchronized Page getPage(int pageNb) {
        ensuredDocument();
        if (pageNb <= pages.size())
            return pages.get(pageNb - 1);
        else
            return null;
    }


    public boolean isClosed() {
        return closed;
    }

    public int getPageCount() {
        return pages.size();
    }

    public synchronized boolean needsRendering() {
        return nextPageToRender() != null;
    }

    /**
     * The page to render next: first a page on the screen without its full image, then one without a preview.
     * Called again for each page, so a page that left the screen meanwhile is not rendered in full any more.
     *
     * @return The page, null if there is nothing to render.
     */
    public synchronized Page nextPageToRender() {
        // Closed documents don't have pages to render!
        if (closed)
            return null;
        for (Page p : pages)
            if (p.visible && p.image == null && p.error == null)
                return p;
        for (Page p : pages)
            if (p.preview == null && p.error == null)
                return p;
        return null;
    }

    /**
     * Asks for rendering, e.g. because pages without their full image came onto the screen.
     */
    public void requestRendering() {
        if (!closed)
            renderQueue.addDocument(this);
    }

    /**
     * How many pages that are not on the screen keep their full image, the ones shown last.
     */
    private static final int KEEP_HIDDEN = 6;

    /**
     * Drops the full images of pages that are not on the screen, except the ones shown last: at most
     * {@link #KEEP_HIDDEN}, and together with the shown ones at most a quarter of the memory. They keep their preview.
     */
    public void dropHiddenImages() {
        List<Page> hidden = new ArrayList<>();
        long used = 0;
        synchronized (this) {
            for (Page p : pages) {
                BufferedImage image = p.image;
                if (image == null)
                    continue;
                if (p.visible)
                    used += bytes(image);
                else
                    hidden.add(p);
            }
        }
        hidden.sort((a, b) -> Long.compare(b.shownAt, a.shownAt));
        long budget = Runtime.getRuntime().maxMemory() / 4;
        int kept = 0;
        for (Page p : hidden) {
            BufferedImage image = p.image;
            if (image == null)
                continue;
            long size = bytes(image);
            if (kept < KEEP_HIDDEN && used + size <= budget) {
                kept++;
                used += size;
            } else {
                p.image = null;
                // The view shows the preview again and lets the full image go.
                firePageRendered(p);
            }
        }
    }

    /**
     * The full image of a page, rendered now if it is not there (e.g. for a dialog that shows the page).
     *
     * @return The image, null if the page can't be rendered.
     */
    public BufferedImage fullImage(int pageNb) {
        Page p = getPage(pageNb);
        if (p == null)
            return null;
        BufferedImage image = p.image;
        if (image != null)
            return image;
        int dpi = Preferences.getInstance().getDpi();
        try {
            synchronized (documentLock) {
                image = new PDFRenderer(document).renderImageWithDPI(pageNb - 1, dpi);
            }
        } catch (IOException e) {
            Log.exception(e);
            return null;
        }
        p.dpi = dpi;
        p.image = image;
        p.shownAt = System.nanoTime();
        firePageRendered(p);
        dropHiddenImages();
        return image;
    }

    private static long bytes(BufferedImage image) {
        return (long) image.getWidth() * image.getHeight() * 4;
    }

    public synchronized void loaderFinished(PDDocument document, MergeOptions mo) {
        boolean fireLoaded = false;
        int oldPageCount = -1;
        if (!isClosed()) {
            {
                if (document != null) {
                    int pageCount;
                    if (this.getDocument() == null) {
                        this.setDocument(document);
                        this.pages.clear();
                        pageCount = this.getDocument().getNumberOfPages();
                    } else {
                        // Append pages
                        oldPageCount = this.getDocument().getNumberOfPages();
                        try {
                            if (EInvoice.hasInvoice(this.getDocument()) && EInvoice.hasInvoice(document)) {
                                // Both would use the same attachment name, one invoice must go.
                                Log.error("Both documents contain an invoice. Only the invoice of the first document is kept.");
                                EInvoice.removeXml(document);
                            }
                            final boolean tagged;
                            synchronized (documentLock) {
                                tagged = PdfRisk.isTagged(this.getDocument()) || PdfRisk.isTagged(document);
                                PDFMergerUtility pdfMergerUtility = new PDFMergerUtility();
                                pdfMergerUtility.appendDocument(this.getDocument(), document);
                            }
                            setModified();
                            reportRisks(I18n.t("risk.merge"), PdfRisk.tagsLost(tagged, this.getDocument()));
                        } catch (Exception e) {
                            Log.error("Failed to merge. %s", e.getMessage());
                            this.error = I18n.t("proxy.mergeFailed", Errors.reason(e));
                            oldPageCount = -1;
                        } finally {
                            IOUtils.closeQuietly(document);
                        }
                        // Count what was really appended, the merge may have failed.
                        pageCount = this.getDocument().getNumberOfPages();
                    }
                    // zipper merge if requested (start is 1-based "insert before page", so the last page is allowed)
                    if (oldPageCount > 0 && mo.startPageNb > 0 && mo.startPageNb <= oldPageCount) {
                        synchronized (documentLock) {
                            zipperMerge(oldPageCount, pageCount, mo);
                        }
                        this.pages.clear();
                    }

                    while (this.pages.size() < pageCount) {
                        Page page = new Page(this, this.pages.size() + 1, pageCount);
                        this.pages.add(page);
                    }

                    // Tell anyone, that a new document is loaded.
                    fireLoaded = true;
                } else if (this.error != null) {
                    fireLoaded = true;
                }
            }
        }
        if (fireLoaded) {
            fireDocumentLoaded();
        }
    }


    /**
     * Moves the appended pages between the original pages.<br>
     * The appended pages start at index oldPageCount. Starting before page {@link MergeOptions#startPageNb},
     * {@link MergeOptions#segmentLength} new pages are inserted, then {@link MergeOptions#gapLength}
     * original pages are skipped, and so on. New pages left over when the original pages run out stay at the end.
     * A segment length &lt;= 0 inserts all new pages in one block.
     *
     * @param oldPageCount Number of pages before the merge.
     * @param pageCount    Number of pages after the merge.
     */
    private void zipperMerge(int oldPageCount, int pageCount, MergeOptions mo) {
        PDPageTree tree = this.getDocument().getDocumentCatalog().getPages();
        int targetPageIndex = mo.startPageNb - 1;
        int segmentCount = 0;

        // Moving a page in front of the remaining new pages doesn't shift them,
        // so the next new page to move is always at the next index.
        for (int pageToMoveIndex = oldPageCount;
             pageToMoveIndex < pageCount && targetPageIndex < pageToMoveIndex;
             ++pageToMoveIndex) {

            PDPage pdPage = tree.get(pageToMoveIndex);
            tree.remove(pdPage);
            if (targetPageIndex > 0)
                tree.insertAfter(pdPage, tree.get(targetPageIndex - 1));
            else
                tree.insertBefore(pdPage, tree.get(0));
            ++targetPageIndex;

            if (mo.segmentLength > 0 && ++segmentCount >= mo.segmentLength) {
                segmentCount = 0;
                if (mo.gapLength > 0)
                    targetPageIndex += mo.gapLength;
            }
        }
    }

    /**
     * Interface to notify about rendered pages.
     */
    public interface PageConsumer {
        void pageRendered(Page page);
    }

    /**
     * Interface to notify if the document was loaded.
     */
    public interface DocumentConsumer {

        /**
         * Load operation was successful .
         *
         * @param document The effective main document, never null
         */
        void documentLoaded(PDDocument document);

        void failed(String error);
    }

    /**
     * Brute force copy. Writes to byte array and load it.
     *
     * @throws IOException If some write operation failed.
     */
    public PDDocument getCopy() throws IOException {
        byte[] bytes = getBytes();
        return bytes == null ? null : Loader.loadPDF(bytes);
    }

    /**
     * Writes the effective document (without any security) to memory.
     *
     * @return The PDF or null if no document is loaded.
     * @throws IOException If some write operation failed.
     */
    public byte[] getBytes() throws IOException {
        // The document is read inside the lock: it may be replaced (and the old one closed) meanwhile.
        synchronized (documentLock) {
            if (document == null)
                return null;
            ByteArrayOutputStream os = new ByteArrayOutputStream(5 * 1024 * 1024);
            document.setAllSecurityToBeRemoved(true);
            document.save(os, CompressParameters.NO_COMPRESSION);
            return os.toByteArray();
        }
    }

}
