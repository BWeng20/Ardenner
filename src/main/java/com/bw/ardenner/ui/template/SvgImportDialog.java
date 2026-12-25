package com.bw.ardenner.ui.template;

import com.bw.ardenner.Errors;
import com.bw.ardenner.I18n;
import com.bw.ardenner.template.SvgImport;
import com.bw.ardenner.template.model.LayoutImage;
import com.bw.ardenner.ui.AreaCanvas;
import com.bw.ardenner.ui.RoundSvgButton;
import com.bw.ardenner.ui.UI;
import com.bw.ardenner.ui.WrappedText;
import com.bw.ardenner.ui.ViewArea;
import com.bw.ardenner.ui.ZoomBar;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JToolBar;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.List;

/**
 * Imports an SVG, see {@link SvgImport}: on the left what jSVG draws, on the right the PDF of paths that goes into the
 * documents, drawn by PDFBox. Both are zoomed and moved together, as the pages in the layout editor. The user decides if
 * the PDF is used; the layout keeps only the PDF.<br>
 * A frame on the left is the area of the PDF, at first what is visible. The user makes it smaller or bigger, also over
 * what lies outside of the area of the SVG (shown pale); two buttons set it around the content or to the area of the
 * SVG. After each change the PDF is made again.
 */
final class SvgImportDialog extends JDialog {

    private final FrameCanvas drawing = new FrameCanvas();
    private final FrameCanvas pdf = new FrameCanvas();
    private final JScrollPane drawingScroll = new JScrollPane(drawing);
    private final JScrollPane pdfScroll = new JScrollPane(pdf);
    private final WrappedText status = new WrappedText("");
    private final JButton apply = new JButton(I18n.t("common.apply"));
    /**
     * The zoom of both views: 100 % is one pixel of the drawing per pixel of the screen.
     */
    private final ZoomBar zoomBar = new ZoomBar(drawing, false);
    private final RoundSvgButton contentButton = new RoundSvgButton("/svg/svg-frame-content.svg",
            RoundSvgButton.NAVIGATION_SIZE_IN_FONT_HEIGHTS);
    private final RoundSvgButton areaButton = new RoundSvgButton("/svg/svg-frame-area.svg",
            RoundSvgButton.NAVIGATION_SIZE_IN_FONT_HEIGHTS);
    /**
     * The size of the drawings in pixels, 0 until jSVG has drawn.
     */
    private int pictureWidth, pictureHeight;
    private SvgImport svg;
    /**
     * The area of the PDF, in pixels of the drawing.
     */
    private Rectangle2D frame;
    /**
     * Counts the conversions that were started: only the PDF of the last one is shown.
     */
    private int conversion;
    private boolean scrollingTogether;
    private LayoutImage result;
    private boolean applied;

    private SvgImportDialog(Window owner, String name) {
        super(owner, I18n.t("svgImport.title", name), ModalityType.APPLICATION_MODAL);
        pdf.setEditable(false);
        drawing.setRotationEnabled(false);
        drawing.setAreaListener(new AreaCanvas.AreaListener() {
            @Override
            public void added(ViewArea area) {
                setFrame(area.rect());
            }

            @Override
            public void changed(int index, ViewArea area) {
                setFrame(area.rect());
            }

            @Override
            public void removed(int index) {
                setFrame(svg.content());
            }

            @Override
            public void selectionChanged() {
                // The handles are always there, also after a click beside the frame.
                if (drawing.getSelected() < 0 && drawing.getAreaCount() > 0)
                    drawing.select(0);
            }
        });
        // Both views are zoomed together, with the bar or with Ctrl and the mouse wheel in either of them.
        drawing.zoomWith(pdf);

        JToolBar bar = new JToolBar();
        bar.setFloatable(false);
        zoomBar.addTo(bar);
        bar.addSeparator();
        contentButton.setToolTipText(I18n.t("svgImport.frameContent.tip"));
        contentButton.addActionListener(e -> setFrame(svg.content()));
        areaButton.setToolTipText(I18n.t("svgImport.frameArea.tip"));
        areaButton.addActionListener(e -> setFrame(svg.svgArea()));
        contentButton.setEnabled(false);
        areaButton.setEnabled(false);
        bar.add(contentButton);
        bar.add(areaButton);
        // The hint is long: it wraps below the tools.
        WrappedText hint = new WrappedText(I18n.t("svgImport.hint"));
        hint.setFocusable(false);
        hint.setForeground(UIManager.getColor("Label.disabledForeground"));
        JPanel top = new JPanel(new BorderLayout(0, 4));
        top.add(bar, BorderLayout.NORTH);
        top.add(hint, BorderLayout.CENTER);

        JPanel views = new JPanel(new GridLayout(1, 2, 8, 0));
        views.add(titled(I18n.t("svgImport.drawing"), drawingScroll));
        views.add(titled(I18n.t("svgImport.pdf"), pdfScroll));

        status.setRows(2);
        apply.setEnabled(false);
        apply.addActionListener(e -> {
            applied = true;
            dispose();
        });
        JButton cancel = new JButton(I18n.t("common.cancel"));
        cancel.addActionListener(e -> dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 6, 0));
        buttons.add(apply);
        buttons.add(cancel);
        JPanel bottom = new JPanel(new BorderLayout(8, 0));
        bottom.add(status, BorderLayout.CENTER);
        bottom.add(buttons, BorderLayout.EAST);

        JPanel root = new JPanel(new BorderLayout(0, 8));
        root.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        root.add(top, BorderLayout.NORTH);
        root.add(views, BorderLayout.CENTER);
        root.add(bottom, BorderLayout.SOUTH);
        setContentPane(root);
        getRootPane().setDefaultButton(apply);
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setSize(1100, 700);
        UI.place(this, owner);
    }

    private static JPanel titled(String title, JComponent content) {
        JPanel panel = new JPanel(new BorderLayout(0, 4));
        panel.add(new JLabel(title), BorderLayout.NORTH);
        panel.add(content, BorderLayout.CENTER);
        return panel;
    }

    /**
     * Shows the dialog (modal) and imports the SVG in the background.
     *
     * @param name The name of the file, for the title.
     * @param data The content of the SVG or SVGZ file.
     * @return The PDF for the layout, null if the user cancelled or the SVG can't be imported.
     */
    static LayoutImage show(Window owner, String name, byte[] data) {
        SvgImportDialog dialog = new SvgImportDialog(owner, name);
        dialog.start(data);
        dialog.setVisible(true);
        return dialog.applied ? dialog.result : null;
    }

    /**
     * Reads in a background thread, then converts the content; each step has its time limit in {@link SvgImport}.
     */
    private void start(byte[] data) {
        status.setText(I18n.t("svgImport.reading"));
        Thread thread = new Thread(() -> {
            try {
                SvgImport read = SvgImport.read(data);
                SwingUtilities.invokeLater(() -> showDrawing(read));
            } catch (IOException ex) {
                SwingUtilities.invokeLater(() -> status.setText(I18n.t("svgImport.failed", Errors.reason(ex))));
            }
        }, "SVG import dialog");
        thread.setDaemon(true);
        thread.start();
    }

    private void showDrawing(SvgImport read) {
        if (!isDisplayable())
            return;
        svg = read;
        BufferedImage image = read.drawing();
        pictureWidth = image.getWidth();
        pictureHeight = image.getHeight();
        Rectangle2D whole = new Rectangle2D.Double(0, 0, pictureWidth, pictureHeight);
        drawing.setImage(image, 1);
        drawing.setLimit(whole);
        pdf.setLimit(whole);
        contentButton.setEnabled(true);
        areaButton.setEnabled(read.svgArea() != null);
        setFrame(read.content());
    }

    /**
     * Sets the frame, as far as it is in the drawing, and makes the PDF of it. Without such a part the frame stays as
     * it was.
     */
    private void setFrame(Rectangle2D area) {
        Rectangle2D inside = area.createIntersection(new Rectangle2D.Double(0, 0, pictureWidth, pictureHeight));
        boolean changed = false;
        if (inside.getWidth() >= 1 && inside.getHeight() >= 1 && !inside.equals(frame)) {
            frame = inside;
            changed = true;
        }
        drawing.setAreas(List.of(new ViewArea(frame)));
        drawing.select(0);
        pdf.setAreas(List.of(new ViewArea(frame)));
        if (changed)
            convert();
    }

    /**
     * Makes the PDF of the frame in a background thread.
     */
    private void convert() {
        int number = ++conversion;
        SvgImport read = svg;
        Rectangle2D area = frame;
        apply.setEnabled(false);
        status.setText(I18n.t("svgImport.converting"));
        Thread thread = new Thread(() -> {
            try {
                SvgImport.Converted converted = read.convert(area);
                SwingUtilities.invokeLater(() -> showPdf(number, converted));
            } catch (IOException ex) {
                SwingUtilities.invokeLater(() -> {
                    if (number == conversion)
                        status.setText(I18n.t("svgImport.failed", Errors.reason(ex)));
                });
            }
        }, "SVG import dialog");
        thread.setDaemon(true);
        thread.start();
    }

    private void showPdf(int number, SvgImport.Converted converted) {
        if (!isDisplayable() || number != conversion)
            return;
        result = converted.image();
        pdf.setImage(converted.preview(), 1);
        if (!scrollingTogether) {
            // The PDF has the zoom of the drawing already, see zoomWith.
            validate();
            // Both views are as big now: they scroll together.
            pdfScroll.getHorizontalScrollBar().setModel(drawingScroll.getHorizontalScrollBar().getModel());
            pdfScroll.getVerticalScrollBar().setModel(drawingScroll.getVerticalScrollBar().getModel());
            scrollingTogether = true;
            apply.requestFocusInWindow();
        }
        status.setText(I18n.t("svgImport.done", (result.data().length + 1023) / 1024));
        apply.setEnabled(true);
    }
}
