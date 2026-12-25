package com.bw.ardenner.ui;

import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Insets;
import java.awt.LayoutManager;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The content beside the {@link SideTabs}: the panel of the open tab, the others are hidden.<br>
 * The drawer is as wide as the open panel. The user interface decides how wide it really is (see {@link UI}), so the
 * width doesn't jump if another tab is opened. {@link #widestWidth()} is the width of the widest of all panels.
 */
final class TabDrawer extends JPanel {

    private final Map<String, JComponent> panels = new LinkedHashMap<>();
    /**
     * Identifier of the panel that gets the height that is left if the drawer is higher than the panel needs, null for
     * none. The other panels keep their height.
     */
    private String fillsHeight;

    TabDrawer() {
        super(null);
        setLayout(new DrawerLayout());
    }

    /**
     * Adds a panel, it is hidden until it is opened.
     */
    void addPanel(String id, JComponent panel) {
        panels.put(id, panel);
        panel.setVisible(false);
        add(panel);
    }

    /**
     * Shows the panel with this identifier, hides the others.
     *
     * @param id Identifier of the panel, null to hide all.
     */
    void setOpen(String id) {
        panels.forEach((key, panel) -> panel.setVisible(key.equals(id)));
        revalidate();
        repaint();
    }

    /**
     * Sets the panel that is as high as the drawer, if the drawer is higher than the panel needs: its content (e.g. a
     * table) can use the room.
     *
     * @param id Identifier of the panel, null for none.
     */
    void setFillsHeight(String id) {
        this.fillsHeight = id;
        revalidate();
    }

    /**
     * @return True if the panel with this identifier is open.
     */
    boolean isOpen(String id) {
        JComponent panel = panels.get(id);
        return panel != null && panel.isVisible();
    }

    /**
     * @return The width the drawer would have if its widest panel was open, whatever is open now.
     */
    int widestWidth() {
        int widest = 0;
        for (JComponent panel : panels.values())
            widest = Math.max(widest, panel.getPreferredSize().width);
        Insets in = getInsets();
        return widest + in.left + in.right;
    }

    private final class DrawerLayout implements LayoutManager {

        @Override
        public void addLayoutComponent(String name, Component comp) {
        }

        @Override
        public void removeLayoutComponent(Component comp) {
        }

        @Override
        public Dimension preferredLayoutSize(Container parent) {
            Dimension size = new Dimension();
            for (Component c : parent.getComponents())
                if (c.isVisible())
                    size = c.getPreferredSize();
            Insets in = parent.getInsets();
            return new Dimension(size.width + in.left + in.right, size.height + in.top + in.bottom);
        }

        @Override
        public Dimension minimumLayoutSize(Container parent) {
            return preferredLayoutSize(parent);
        }

        @Override
        public void layoutContainer(Container parent) {
            Insets in = parent.getInsets();
            Component fills = fillsHeight == null ? null : panels.get(fillsHeight);
            for (Component c : parent.getComponents()) {
                if (!c.isVisible())
                    continue;
                int h = c.getPreferredSize().height;
                if (c == fills)
                    h = Math.max(h, parent.getHeight() - in.top - in.bottom);
                c.setBounds(in.left, in.top, parent.getWidth() - in.left - in.right, h);
            }
        }
    }
}
