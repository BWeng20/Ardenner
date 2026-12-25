package com.bw.ardenner.ui;

import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;

/**
 * The bottom line below the side tabs and the drawer: open and add a document on the left, on the right the
 * indicator of unsaved changes, store in the business and save.
 * It has the background of the strip of the {@link SideTabs}, so both look like one frame around the drawer. It is
 * always in reach. While the drawer is hidden it is as narrow as the tabs: the controls are symbols below each other,
 * their names are in the tooltips. The controls and what they do belong to the {@link UI}.
 */
final class ActionBar extends JPanel {

    private final UI ui;
    /**
     * The texts of the controls and their tooltips, kept while the bar is narrow.
     */
    private final String[] texts;
    private final String[] tips;
    private boolean compact;

    ActionBar(UI ui) {
        super(new GridBagLayout());
        this.ui = ui;
        JComponent[] controls = controls();
        texts = new String[controls.length];
        tips = new String[controls.length];
        layOut();
        setOpaque(true);
    }

    private JComponent[] controls() {
        return new JComponent[]{ui.browseButton, ui.browseAppendButton, ui.modifiedIndicator, ui.storeButton,
                ui.saveButton};
    }

    /**
     * Makes the bar narrow (symbols below each other) or wide again.
     */
    void setCompact(boolean compact) {
        if (this.compact == compact)
            return;
        this.compact = compact;
        JComponent[] controls = controls();
        for (int i = 0; i < controls.length; i++) {
            JComponent c = controls[i];
            if (compact) {
                texts[i] = text(c);
                tips[i] = c.getToolTipText();
                setText(c, null);
                c.setToolTipText(tips[i] != null ? tips[i] : texts[i]);
            } else {
                setText(c, texts[i]);
                c.setToolTipText(tips[i]);
            }
        }
        // Store and save have a symbol only in the narrow bar, the wide one has room for their names.
        ui.storeButton.setIcon(compact ? UI.getIcon("storePdf") : null);
        ui.saveButton.setIcon(compact ? UI.getIcon("savePdf") : null);
        removeAll();
        layOut();
        revalidate();
        repaint();
    }

    private static String text(JComponent c) {
        return c instanceof AbstractButton b ? b.getText() : ((JLabel) c).getText();
    }

    private static void setText(JComponent c, String text) {
        if (c instanceof AbstractButton b)
            b.setText(text);
        else
            ((JLabel) c).setText(text);
    }

    private void layOut() {
        GridBagConstraints gc = new GridBagConstraints();
        if (compact) {
            // One column below the tabs.
            gc.gridx = 0;
            gc.anchor = GridBagConstraints.CENTER;
            gc.insets = new Insets(3, 5, 3, 5);
            int row = 0;
            for (JComponent c : controls()) {
                gc.gridy = row++;
                add(c, gc);
            }
            return;
        }
        gc.gridy = 0;
        gc.fill = GridBagConstraints.VERTICAL;
        gc.anchor = GridBagConstraints.WEST;
        gc.insets = new Insets(5, 5, 5, 0);

        gc.gridx = 0;
        add(ui.browseButton, gc);
        gc.gridx = 1;
        gc.insets = new Insets(5, 5, 5, 5);
        add(ui.browseAppendButton, gc);

        // The space between: the save button stays at the right edge.
        gc.gridx = 2;
        gc.weightx = 1;
        add(javax.swing.Box.createGlue(), gc);

        gc.gridx = 3;
        gc.weightx = 0;
        gc.anchor = GridBagConstraints.EAST;
        gc.insets = new Insets(5, 5, 5, 10);
        add(ui.modifiedIndicator, gc);
        // The other way to keep the document: as invoice of a business.
        gc.gridx = 4;
        gc.insets = new Insets(5, 5, 5, 5);
        add(ui.storeButton, gc);
        gc.gridx = 5;
        add(ui.saveButton, gc);
    }

    /**
     * The indicator of unsaved changes comes and goes, the width of the column doesn't follow it: its room is always
     * kept, otherwise the buttons are cut when it shows.
     */
    @Override
    public Dimension getPreferredSize() {
        Dimension size = super.getPreferredSize();
        if (!compact && !ui.modifiedIndicator.isVisible())
            // Its insets in the layout: 5 left, 10 right.
            size.width += ui.modifiedIndicator.getPreferredSize().width + 15;
        return size;
    }

    @Override
    public void updateUI() {
        super.updateUI();
        // Called by the constructor of the panel, too.
        setBackground(SideTabs.stripBackground());
    }
}
