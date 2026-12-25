package com.bw.ardenner.ui;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.Component;
import java.awt.Dimension;

/**
 * Vertical strip at the right edge of the window, beside the page preview. On top the page counter between the small buttons for the previous and the
 * next page (they only select, like a spinner), then the round buttons: rotate, rotate all, move up, move down
 * (a page with an arrow: they change the order of the pages), QR codes, images, redact, delete. At the bottom the zoom of the
 * pages: there are no controls above or below the pages, they keep the full height.
 * It has the background of the strip of the {@link SideTabs}, like the {@link ActionBar}: the controls around the
 * content are one family. The controls and what they do belong to the {@link UI}.
 */
final class PageToolsStrip extends JPanel {

    PageToolsStrip(UI ui) {
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        setBorder(BorderFactory.createEmptyBorder(0, 5, 0, 0));
        // The buttons have room around them to grow on hover, so they have a gap already. Only the groups get more, and
        // only in a window that is high enough: in a low one all buttons are still there.
        int groupGap = ui.rotateClockwiseButton.getPreferredSize().height * 2 / 5;

        add(ui.previousPageButton);
        add(ui.pageCounter);
        add(ui.nextPageButton);
        // The little page for the rotation belongs to the rotate buttons: small gap.
        add(ui.pageOrientation);
        add(gap(groupGap / 5));
        add(ui.rotateClockwiseButton);
        add(ui.rotateAllClockwiseButton);
        add(gap(groupGap));
        add(ui.moveUp);
        add(ui.moveDown);
        add(gap(groupGap));
        add(ui.qrButton);
        add(ui.imagesButton);
        add(ui.redactButton);
        // Delete is destructive, it is apart from the others.
        add(gap(groupGap));
        add(ui.deleteButton);
        add(Box.createVerticalGlue());
        // The zoom of the pages at the bottom, apart from the tools that change pages: bigger, the percent, smaller
        // (like the page counter between its buttons), then fit to the width.
        add(ui.zoomBar.in);
        add(ui.zoomBar.label);
        add(ui.zoomBar.out);
        add(gap(groupGap / 5));
        add(ui.zoomBar.fit);
        add(gap(groupGap / 5));

        for (Component c : getComponents())
            if (c instanceof RoundSvgButton || c instanceof PageCounter || c instanceof PageOrientation
                    || c == ui.zoomBar.label)
                ((JComponent) c).setAlignmentX(Component.CENTER_ALIGNMENT);
        setOpaque(true);
    }

    private static Component gap(int height) {
        return new Box.Filler(new Dimension(0, 0), new Dimension(0, height), new Dimension(Short.MAX_VALUE, height));
    }

    @Override
    public void updateUI() {
        super.updateUI();
        // Called by the constructor of the panel, too.
        setBackground(SideTabs.stripBackground());
    }
}
