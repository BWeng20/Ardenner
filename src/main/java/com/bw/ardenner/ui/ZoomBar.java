package com.bw.ardenner.ui;

import com.bw.ardenner.I18n;

import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.SwingConstants;
import java.awt.Container;
import java.awt.Font;

/**
 * The controls of the zoom of a {@link ZoomView}: fit the content to the view, a step smaller, the percent, a step
 * bigger. They follow the view, also when Ctrl and the mouse wheel zoom. A view has them only where there is room:
 * where they are placed is up to the window, see {@link #addTo}.
 */
public final class ZoomBar {

    final AbstractButton fit;
    final AbstractButton out;
    final AbstractButton in;
    final JLabel label;
    private final ZoomView view;

    /**
     * @param round True for the round buttons with symbols of the page tools of the main window, false for buttons
     *              with text, e.g. in a tool bar of a dialog.
     */
    public ZoomBar(ZoomView view, boolean round) {
        this.view = view;
        if (round) {
            in = new RoundSvgButton("/svg/page-tool-zoom-in.svg", RoundSvgButton.NAVIGATION_SIZE_IN_FONT_HEIGHTS);
            out = new RoundSvgButton("/svg/page-tool-zoom-out.svg", RoundSvgButton.NAVIGATION_SIZE_IN_FONT_HEIGHTS);
            fit = new RoundSvgButton("/svg/page-tool-zoom-fit.svg", RoundSvgButton.NAVIGATION_SIZE_IN_FONT_HEIGHTS);
            for (AbstractButton b : new AbstractButton[]{in, out, fit})
                b.setOpaque(false);
            label = new JLabel(" ", SwingConstants.CENTER);
            // The strip of the page tools is narrow: a smaller font for the percent.
            LafStyle.font(label, "Label.font", Font.PLAIN, 0.85f);
        } else {
            fit = new JButton(I18n.t("zoom.fit"));
            out = new JButton("−");
            in = new JButton("+");
            // Always as wide as the longest text: the controls beside it stay where they are.
            label = new JLabel("400 %", SwingConstants.CENTER);
            label.setPreferredSize(label.getPreferredSize());
            label.setMinimumSize(label.getPreferredSize());
            label.setMaximumSize(label.getPreferredSize());
        }
        fit.setToolTipText(view.fitToolTip());
        fit.addActionListener(e -> view.setZoom(0, null));
        out.setToolTipText(I18n.t("zoom.out.tip"));
        out.addActionListener(e -> view.setZoom(view.nextZoom(false), null));
        in.setToolTipText(I18n.t("zoom.in.tip"));
        in.addActionListener(e -> view.setZoom(view.nextZoom(true), null));
        view.addPropertyChangeListener("zoom", e -> update());
        view.addPropertyChangeListener("shownZoom", e -> update());
        update();
    }

    /**
     * Adds the controls in a row: fit, smaller, the percent, bigger.
     */
    public void addTo(Container bar) {
        bar.add(fit);
        bar.add(out);
        bar.add(label);
        bar.add(in);
    }

    /**
     * Shows the zoom of the view. Fitted, the percent changes with the size of the view; the tooltip tells that the
     * content is fitted.
     */
    private void update() {
        boolean has = view.hasContent();
        int zoom = view.getZoom();
        int shown = has ? view.getShownZoom() : 0;
        label.setText(shown > 0 ? shown + " %" : " ");
        label.setEnabled(shown > 0);
        label.setToolTipText(shown > 0 && zoom == 0 ? I18n.t("zoom.fitted", shown) : null);
        fit.setEnabled(has && zoom != 0);
        out.setEnabled(shown > 0 && view.nextZoom(false) != zoom);
        in.setEnabled(shown > 0 && view.nextZoom(true) != zoom);
    }
}
