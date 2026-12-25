package com.bw.ardenner.ui;

import com.bw.ardenner.I18n;
import com.bw.ardenner.Log;
import com.bw.ardenner.Preferences;
import com.bw.ardenner.model.DocumentProxy;
import com.bw.ardenner.model.Page;
import org.apache.pdfbox.pdmodel.PDDocument;

import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.event.ChangeListener;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;
import java.awt.Dimension;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/**
 * Hosts Page-Widgets for all pages of the document. They are zoomed and moved like all views of pages, see
 * {@link ZoomView}; fitted, each page is as wide as the view.
 */
public class PageWidgetContainer extends ZoomView {

    private final java.util.List<PageWidget> widgets = new ArrayList<>();
    private final List<ListSelectionListener> selectionListenerList = new ArrayList<>();
    private DocumentProxy document;
    private int orgPageCount = -1;
    private int orgWidth = -1;
    private Dimension orgSize;
    private final int space = 5;
    private boolean refreshing = false;
    private PageWidget selectedPage;
    private final RenderingHints renderingHints = new RenderingHints(null);
    private final DocumentProxy.PageConsumer pageConsumer = page -> {
        PageWidget pw = getPageWidget(page.pageNb);
        if (pw != null) {
            pw.setPage(page);
            orgSize = null;
            refresh();
            if (pw == selectedPage)
                fireSelectionEvent(page.pageNb - 1);
        }
    };

    private final DocumentProxy.DocumentConsumer docConsumer = new DocumentProxy.DocumentConsumer() {
        @Override
        public void documentLoaded(PDDocument document) {
            // The document may be changed by a background task: the widgets are only changed on the event thread.
            if (!SwingUtilities.isEventDispatchThread()) {
                SwingUtilities.invokeLater(() -> documentLoaded(document));
                return;
            }
            int idx = getSelectedPageIndex();
            removeAll();
            widgets.clear();
            selectedPage = null;
            orgPageCount = -1;
            int newPageCount = document.getNumberOfPages();
            ensurePage(newPageCount);
            // The widgets know their pages before the images are rendered (again, e.g. after a rotation).
            // Otherwise the selected page counts as "none" until its image is ready: the page buttons
            // and the page tools were disabled and enabled again, they blinked.
            if (PageWidgetContainer.this.document != null) {
                for (int i = 0; i < widgets.size(); ++i) {
                    Page page = PageWidgetContainer.this.document.getPage(i + 1);
                    if (page != null)
                        widgets.get(i).setPage(page);
                }
            }
            if (widgets.isEmpty()) {
                if (idx >= 0)
                    setSelectedPage(null, true);
            } else {
                // Nothing selected before (e.g. a document was just loaded): the first page.
                setSelectedPage(widgets.get(Math.max(0, Math.min(idx, widgets.size() - 1))));
            }
            repaint();
        }

        @Override
        public void failed(String error) {
            if (!SwingUtilities.isEventDispatchThread()) {
                SwingUtilities.invokeLater(() -> failed(error));
                return;
            }
            setErrorText(error);
        }
    };

    public PageWidgetContainer() {
        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                refresh();
            }
        });
        updateRenderingHints();
    }

    private static final String[] HINT_PREFS = {
            Preferences.USER_PREF_VIEWER_ANTIALIASING,
            Preferences.USER_PREF_VIEWER_RENDER_QUALITY,
            Preferences.USER_PREF_VIEWER_INTERPOLATE_BI_CUBIC};

    private final java.beans.PropertyChangeListener hintListener = evt -> {
        Log.debug("PWC: changed " + evt.getPropertyName());
        updateRenderingHints();
        repaint();
    };

    // The listener lives only while the component is displayed, so a disposed window is not kept by the preferences.
    @Override
    public void addNotify() {
        super.addNotify();
        Preferences.getInstance().addPropertyChangeListener(hintListener, HINT_PREFS);
        updateRenderingHints();
        JScrollPane scrollPane = getScrollPane();
        if (scrollPane != null) {
            listenedViewport = scrollPane.getViewport();
            listenedViewport.addChangeListener(viewportListener);
        }
    }

    @Override
    public void removeNotify() {
        Preferences.getInstance().removePropertyChangeListener(hintListener, HINT_PREFS);
        if (listenedViewport != null) {
            listenedViewport.removeChangeListener(viewportListener);
            listenedViewport = null;
        }
        super.removeNotify();
    }

    protected void updateRenderingHints() {
        Preferences preferences = Preferences.getInstance();
        renderingHints.put(RenderingHints.KEY_RENDERING, preferences.getBoolean(Preferences.USER_PREF_VIEWER_RENDER_QUALITY, true)
                ? RenderingHints.VALUE_RENDER_QUALITY : RenderingHints.VALUE_RENDER_SPEED);
        renderingHints.put(RenderingHints.KEY_ANTIALIASING, preferences.getBoolean(Preferences.USER_PREF_VIEWER_ANTIALIASING, true)
                ? RenderingHints.VALUE_ANTIALIAS_ON : RenderingHints.VALUE_ANTIALIAS_OFF);
        renderingHints.put(RenderingHints.KEY_INTERPOLATION, preferences.getBoolean(Preferences.USER_PREF_VIEWER_INTERPOLATE_BI_CUBIC, true)
                ? RenderingHints.VALUE_INTERPOLATION_BICUBIC : RenderingHints.VALUE_INTERPOLATION_BILINEAR);
    }

    public int getSelectedPageIndex() {
        return widgets.indexOf(getSelectedPage());
    }

    public PageWidget getSelectedPage() {
        return selectedPage;
    }

    public void setSelectedPage(PageWidget selectedPage) {
        setSelectedPage(selectedPage, false);
    }

    protected void setSelectedPage(PageWidget selectedPage, boolean forced) {
        if (this.selectedPage != selectedPage || forced) {

            PageWidget old = this.selectedPage;

            if (this.selectedPage != null && this.selectedPage != selectedPage)
                this.selectedPage.setSelected(false);

            this.selectedPage = selectedPage;

            int idx = widgets.indexOf(selectedPage);
            if (selectedPage != null) {
                if (idx < 0)
                    throw new IllegalArgumentException("Selected page is not in list");
                selectedPage.setSelected(true);
            }

            if (selectedPage != null) {
                if (selectedPage.getPage() != null) {
                    fireSelectionEvent(idx);
                } else if (old != null) {
                    // Delay event until page is loaded
                    fireSelectionEvent(-1);
                }
                SwingUtilities.invokeLater(() -> {
                    var currentSelectedPage = getSelectedPage();
                    if (currentSelectedPage != null) {
                        var bounds = currentSelectedPage.getBounds();
                        // Check if the page has already some content.
                        // (to prevent us from "jumping" during initialisation)
                        if (!bounds.isEmpty()) {
                            // Show the selected page. Some Viewport-parent will handle this.
                            currentSelectedPage.scrollRectToVisible(
                                    new Rectangle(0, 0, currentSelectedPage.getWidth(), currentSelectedPage.getHeight()));
                        }
                    }
                });
            } else {
                fireSelectionEvent(-1);
            }
            // Fitted, the percent that is shown is the one of the selected page.
            fireShownZoom();
        }
    }

    private void fireSelectionEvent(int idx) {
        ListSelectionEvent e = new ListSelectionEvent(this, idx, idx, false);
        List<ListSelectionListener> tmp = new ArrayList<>(selectionListenerList);
        for (ListSelectionListener l : tmp) {
            l.valueChanged(e);
        }
    }

    public void addSelectionListener(ListSelectionListener l) {
        selectionListenerList.remove(l);
        selectionListenerList.add(l);
    }

    public PageWidget getPageWidget(int pageNb) {
        ensurePage(pageNb);
        return widgets.get(pageNb - 1);
    }


    private void ensurePage(int pageNb) {
        int cc = widgets.size();
        if (cc < pageNb) {
            while (cc < pageNb) {
                PageWidget widget = new PageWidget(++cc);
                widget.setRenderingHints(renderingHints);
                widget.addMouseListener(new MouseAdapter() {

                    final PageWidget w = widget;

                    @Override
                    public void mousePressed(MouseEvent e) {
                        // The right and middle button and Space with the left one move the pages, they don't select.
                        if (!isPanButton(e))
                            setSelectedPage(w);
                    }
                });
                panWith(widget);
                widgets.add(widget);
                add(widget);
            }
            refresh();
        }
    }


    public void clear() {
        // The pages of the old document are not on the screen any more.
        for (PageWidget w : widgets)
            if (w.getPage() != null)
                w.getPage().visible = false;
        removeAll();
        widgets.clear();
        if (document != null) {
            document.removePageConsumer(pageConsumer);
            document.removeDocumentConsumer(docConsumer);
            document = null;
        }
        orgPageCount = -1;
        setSelectedPage(null);
        revalidate();
        fireShownZoom();
    }

    public void setDocument(DocumentProxy file) {
        clear();
        document = file;
        document.addDocumentConsumer(docConsumer);
        document.addPageConsumer(pageConsumer);
    }

    @Override
    public Dimension getPreferredSize() {

        final int availableWidth = getAvailableWidth();
        int wc = widgets.size();
        if (orgSize == null ||
                wc != orgPageCount ||
                availableWidth != orgWidth) {

            int fitWidth = availableWidth - 8 - (2 * space);
            orgPageCount = wc;
            orgWidth = availableWidth;
            int x = 5;
            int y = 5;
            int w = 5;
            int h = 5;
            int widest = 0;
            for (int i = 0; i < wc; ++i) {

                PageWidget c = widgets.get(i);
                Page page = c.getPage();
                Insets insets = c.getBorder().getBorderInsets(this);
                // The size of the page in points; until it is known an A4 page.
                double widthPt = page != null && page.widthPt > 0 ? page.widthPt : 595;
                double heightPt = page != null && page.heightPt > 0 ? page.heightPt : 595 * 297.0 / 210.0;
                // Fitted, each page is as wide as the view. Zoomed, each page has its size times the zoom.
                int drawWidth = getZoom() > 0 ? (int) (0.5 + widthPt * getZoom() / 100.0) : fitWidth;
                int drawHeight = (int) (0.5 + drawWidth * heightPt / widthPt);
                BufferedImage shown = page == null ? null : page.shownImage();
                if (shown != null) {
                    // The full image or, until it is rendered, the preview, scaled to the size of the page.
                    page.scale = (double) drawWidth / shown.getWidth();
                    c.setScale(page.scale);
                    c.setImage(shown);
                }
                drawHeight += insets.top + insets.bottom;

                // A page narrower than the view is in its middle.
                c.setLocation(Math.max(x, (availableWidth - drawWidth - 8) / 2), y);
                c.setSize(drawWidth + 8, drawHeight + 4);

                widest = Math.max(widest, c.getWidth());
                h = y + c.getHeight();
                y = h + space;
            }
            // Fitted, the view gives the width. Zoomed, the pages may be wider: the view scrolls horizontally.
            if (getZoom() > 0)
                w = widest + 2 * space;
            orgSize = new Dimension(w, h);
            // The scale of a page is known only now (e.g. its image just came, the size of the view changed).
            fireShownZoom();
        }
        return orgSize;
    }

    /**
     * Tells the pages whether they are on the screen: those are rendered in full quality, the others show their
     * preview, and those that left the screen are not rendered in full any more. Called for each scroll and layout.
     */
    private void updateVisiblePages() {
        DocumentProxy doc = document;
        if (doc == null || doc.isClosed())
            return;
        Rectangle view = isShowing() ? getVisibleRect() : new Rectangle();
        long now = System.nanoTime();
        boolean missing = false;
        for (PageWidget w : widgets) {
            Page page = w.getPage();
            if (page == null)
                continue;
            boolean visible = !view.isEmpty() && w.getBounds().intersects(view);
            page.visible = visible;
            if (visible) {
                page.shownAt = now;
                missing |= page.image == null && page.error == null;
            }
        }
        if (missing)
            doc.requestRendering();
    }

    private final ChangeListener viewportListener = e -> updateVisiblePages();

    private JViewport listenedViewport;

    // ---------------------------------------------------------------- zoom

    @Override
    protected boolean hasContent() {
        return !widgets.isEmpty();
    }

    /**
     * Fitted, the selected page (else the first) gives the percent. The pages are not rendered again for a zoom: the
     * resolution of their images is the one from the preferences.
     */
    @Override
    protected int fittedZoom() {
        PageWidget pw = selectedPage != null ? selectedPage : (widgets.isEmpty() ? null : widgets.get(0));
        if (pw == null || pw.getPage() == null || pw.getPage().shownImage() == null || pw.getScale() <= 0)
            return 0;
        // Pixels per point (72 dpi) in percent.
        return (int) Math.round(pw.getScale() * pw.getPage().shownDpi() / 0.72);
    }

    @Override
    protected String fitToolTip() {
        return I18n.t("zoom.fitWidth.tip");
    }

    @Override
    protected void zoomChanged() {
        orgSize = null;
    }

    /**
     * The page below the point (or the last above it), and where on it as a share of its size: x is the share of the
     * width, y the index of the page plus the share of its height.
     */
    @Override
    protected Point2D contentAt(Point p) {
        int index = 0;
        for (int i = 0; i < widgets.size(); ++i) {
            index = i;
            PageWidget pw = widgets.get(i);
            if (pw.getY() + pw.getHeight() > p.y)
                break;
        }
        PageWidget below = widgets.get(index);
        if (below.getWidth() <= 0 || below.getHeight() <= 0)
            return new Point2D.Double(0, index);
        return new Point2D.Double((p.x - below.getX()) / (double) below.getWidth(),
                index + (p.y - below.getY()) / (double) below.getHeight());
    }

    @Override
    protected Point pointOf(Point2D content) {
        int index = Math.max(0, Math.min(widgets.size() - 1, (int) Math.floor(content.getY())));
        PageWidget pw = widgets.get(index);
        return new Point((int) Math.round(pw.getX() + content.getX() * pw.getWidth()),
                (int) Math.round(pw.getY() + (content.getY() - index) * pw.getHeight()));
    }

    /**
     * Gets the width for the pages: the width of the viewport, with room for the vertical scroll bar even if it
     * is hidden.<br>
     * The height of the pages follows their width. If the width depended on the scroll bar, a page a bit taller
     * than the viewport would switch the scroll bar on and off with each layout, the preview flickered.
     */
    private int getAvailableWidth() {
        JScrollPane scrollPane = getScrollPane();
        if (scrollPane == null)
            return getWidth();
        int width = scrollPane.getViewport().getWidth();
        JScrollBar bar = scrollPane.getVerticalScrollBar();
        if (bar != null && !bar.isVisible())
            width -= bar.getPreferredSize().width;
        return width;
    }

    /**
     * Triggers a refresh of scales and layout.
     */
    private void refresh() {
        if (!refreshing) {
            refreshing = true;
            SwingUtilities.invokeLater(() -> {
                refreshing = false;
                revalidate();
                repaint();
                // After the layout: which pages are on the screen now.
                SwingUtilities.invokeLater(this::updateVisiblePages);
            });
        }
    }

    /**
     * The part of the document at the top of the viewport as a share of the height of the pages, while the position
     * is held, see {@link #holdPosition()}. Negative if it is not held.
     */
    private double heldPosition = -1;
    private boolean restoringPosition;

    /**
     * Keeps the same part of the document at the top of the viewport while the width changes. The pages are as wide as
     * the viewport, so a change of the width changes the height of all pages and the scroll offset would show something
     * else. Call {@link #releasePosition()} when the width is stable again.
     */
    public void holdPosition() {
        JScrollPane scrollPane = getScrollPane();
        if (scrollPane == null || getHeight() <= 0)
            return;
        JViewport viewport = scrollPane.getViewport();
        heldPosition = (double) viewport.getViewPosition().y / getHeight();
        // Not added twice if the position is held again.
        viewport.removeChangeListener(positionHolder);
        viewport.addChangeListener(positionHolder);
    }

    public void releasePosition() {
        heldPosition = -1;
        JScrollPane scrollPane = getScrollPane();
        if (scrollPane != null)
            scrollPane.getViewport().removeChangeListener(positionHolder);
    }

    /**
     * The viewport reports each change of the size of the pages (and of its own size): put the held part of the
     * document at the top again. This is part of the layout, so there is no flicker between.
     */
    private final ChangeListener positionHolder = e -> {
        JScrollPane scrollPane = getScrollPane();
        if (heldPosition < 0 || restoringPosition || scrollPane == null)
            return;
        JViewport viewport = scrollPane.getViewport();
        int maximum = Math.max(0, getHeight() - viewport.getExtentSize().height);
        int y = Math.min(maximum, (int) Math.round(heldPosition * getHeight()));
        Point position = viewport.getViewPosition();
        if (position.y != y) {
            restoringPosition = true;
            try {
                viewport.setViewPosition(new Point(position.x, y));
            } finally {
                restoringPosition = false;
            }
        }
    };

    protected JScrollPane getScrollPane() {
        return ((JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, this));
    }

    public void setErrorText(String error) {
        Log.error("Failed to load the document: %s", error);
    }

}
