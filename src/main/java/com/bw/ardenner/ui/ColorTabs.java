package com.bw.ardenner.ui;

import com.bw.jtools.shape.Context;

import com.bw.ardenner.Preferences;

import javax.swing.JPanel;
import javax.swing.JToggleButton;
import javax.swing.UIManager;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A vertical strip of colored tabs. These tabs are the only colored part of the application.<br>
 * A click selects the tab. One tab is always selected, the first one at the start.
 * Each tab shows a symbol (an SVG) above its text.<br>
 * See {@link SideTabs} for tabs of which several can be open.
 */
public class ColorTabs extends JPanel {

    /**
     * Description of a tab.
     *
     * @param id       Identifier, used in the preferences.
     * @param title    The text on the tab.
     * @param resource The SVG of the symbol, a 24 x 24 drawing.
     * @param color    The color of the tab.
     */
    public record Spec(String id, String title, String resource, Color color) {
    }

    /**
     * Put in the list of tabs before the tabs that are at the bottom of the strip: the empty space separates them from
     * the ones above.
     */
    public static final Spec BOTTOM = new Spec("", "", null, null);

    /**
     * Part of the width that an inactive tab is shorter than the active one, as a multiple of the font height.
     */
    private static final double INACTIVE_INSET = 0.3;
    private static final double ARC_IN_FONT_HEIGHTS = 0.7;
    /**
     * Share of the tab color in an inactive tab, and while the mouse is over it.
     */
    private static final double INACTIVE_SHARE = 0.35;
    private static final double HOVER_SHARE = 0.55;

    private final Map<String, Tab> tabs = new LinkedHashMap<>();
    /**
     * The open tabs, the last one is the one that was opened last.
     */
    protected final LinkedHashSet<String> open = new LinkedHashSet<>();
    private final List<Runnable> listeners = new ArrayList<>();
    /**
     * @return True if the tabs have their own colors, false if they look like the tabs of the look and feel
     * ({@link Preferences#USER_PREF_COLORED_TABS}).
     */
    static boolean colored() {
        return Preferences.getInstance().getBoolean(Preferences.USER_PREF_COLORED_TABS,
                Preferences.USER_PREF_COLORED_TABS_DEFAULT);
    }

    /**
     * The color of a tab: its own, or the color the look and feel marks the selected tab with if the tabs are not
     * colored ({@link #colored}).
     */
    static Color color(Color own) {
        if (colored())
            return own;
        return laf(own, "TabbedPane.underlineColor", "Component.accentColor", "List.selectionBackground");
    }

    /**
     * @return The first color of the look and feel with one of these keys, otherwise the fallback.
     */
    private static Color laf(Color fallback, String... keys) {
        for (String key : keys) {
            Color c = UIManager.getColor(key);
            if (c != null)
                return c;
        }
        return fallback;
    }

    /**
     * Repaints the window when the user switches the colors of the tabs on or off. Registered while the tabs are shown,
     * so a closed window is not kept by the preferences.
     */
    private final java.beans.PropertyChangeListener colorsListener = e -> javax.swing.SwingUtilities.invokeLater(() -> {
        setBackground(stripBackground());
        Window w = javax.swing.SwingUtilities.getWindowAncestor(this);
        if (w != null)
            w.repaint();
    });

    @Override
    public void addNotify() {
        super.addNotify();
        Preferences.getInstance().addPropertyChangeListener(colorsListener, Preferences.USER_PREF_COLORED_TABS);
    }

    @Override
    public void removeNotify() {
        Preferences.getInstance().removePropertyChangeListener(colorsListener, Preferences.USER_PREF_COLORED_TABS);
        super.removeNotify();
    }

    public ColorTabs(List<Spec> specs) {
        super(new GridBagLayout());
        GridBagConstraints gc = new GridBagConstraints();
        gc.gridx = 0;
        gc.weightx = 1;
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.anchor = GridBagConstraints.NORTHWEST;
        gc.insets = new Insets(0, 0, 3, 0);
        int row = 0;
        boolean bottom = false;
        for (Spec spec : specs) {
            if (spec == BOTTOM) {
                // The empty space takes the height that is left.
                gc.gridy = row++;
                gc.weighty = 1;
                add(javax.swing.Box.createGlue(), gc);
                gc.weighty = 0;
                bottom = true;
                continue;
            }
            Tab tab = new Tab(spec);
            tabs.put(spec.id(), tab);
            if (open.isEmpty())
                open.add(spec.id());
            tab.setSelected(open.contains(spec.id()));
            gc.gridy = row++;
            add(tab, gc);
        }
        // The tabs keep their height, the space below is empty.
        if (!bottom) {
            gc.gridy = row;
            gc.weighty = 1;
            gc.fill = GridBagConstraints.BOTH;
            add(javax.swing.Box.createGlue(), gc);
        }
        setOpaque(true);
    }

    /**
     * @return The background of the strip: a little different from the panels, so the tabs stand out; that of the
     * tabs of the look and feel if the tabs are not colored.
     */
    static Color stripBackground() {
        if (!colored())
            return laf(UIManager.getColor("Panel.background"), "TabbedPane.background", "Panel.background");
        Color bg = UIManager.getColor("Panel.background");
        if (bg == null)
            bg = Color.LIGHT_GRAY;
        Color fg = UIManager.getColor("Panel.foreground");
        if (fg == null)
            fg = Color.BLACK;
        return mix(bg, fg, 0.06);
    }

    @Override
    public void updateUI() {
        super.updateUI();
        setBackground(stripBackground());
    }

    /**
     * @return The identifier of the selected tab.
     */
    public String selected() {
        return open.iterator().next();
    }

    /**
     * Selects the tab, an unknown one is ignored. No listener is called.
     */
    public void select(String id) {
        if (!tabs.containsKey(id))
            return;
        open.clear();
        open.add(id);
        syncButtons();
    }

    /**
     * A click on a tab.
     */
    void click(String id) {
        if (!tabs.containsKey(id))
            return;
        Set<String> before = new LinkedHashSet<>(open);
        change(id);
        syncButtons();
        if (before.equals(open))
            return;
        for (Runnable l : new ArrayList<>(listeners))
            l.run();
    }

    /**
     * Changes {@link #open} for a click on the tab.
     */
    void change(String id) {
        open.clear();
        open.add(id);
    }

    /**
     * Sets a small label on a tab, e.g. what the panel of the tab does at the moment.
     *
     * @param text The label, null or empty for none.
     */
    public void setBadge(String id, String text) {
        setBadge(id, text, null);
    }

    /**
     * Sets a small label on a tab in its own color, e.g. red for a problem.
     *
     * @param text  The label, null or empty for none.
     * @param color The color of the chip, the text is white; null for the colors of the text of the tab.
     */
    public void setBadge(String id, String text, Color color) {
        Tab tab = tabs.get(id);
        if (tab != null) {
            tab.badge = text == null || text.isBlank() ? null : text;
            tab.badgeColor = color;
            tab.revalidate();
            tab.repaint();
        }
    }

    /**
     * @param text The tooltip of a tab, null for its title.
     */
    public void setToolTip(String id, String text) {
        Tab tab = tabs.get(id);
        if (tab != null)
            tab.setToolTipText(text == null ? tab.spec.title() : text);
    }

    /**
     * @param listener Called if the user changed the selected tabs.
     */
    public void addChangeListener(Runnable listener) {
        listeners.add(listener);
    }

    void syncButtons() {
        tabs.forEach((id, tab) -> tab.setSelected(open.contains(id)));
        repaint();
    }

    static Color mix(Color a, Color b, double shareOfB) {
        return new Color(
                (int) Math.round(a.getRed() + (b.getRed() - a.getRed()) * shareOfB),
                (int) Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * shareOfB),
                (int) Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * shareOfB));
    }

    /**
     * @return Black or white, whatever is better readable on the color.
     */
    static Color textOn(Color background) {
        double luminance = (0.2126 * background.getRed() + 0.7152 * background.getGreen() + 0.0722 * background.getBlue()) / 255;
        return luminance > 0.55 ? new Color(0x1E1E1E) : Color.WHITE;
    }

    private final class Tab extends JToggleButton {
        private final Spec spec;
        /**
         * The focus came with Tab or Shift+Tab: only then the frame is drawn. The focus a window gives its first
         * component when it opens would make that tab look selected.
         */
        private boolean focusFromKeyboard;
        /**
         * A small label in the upper right corner, null for none.
         */
        private String badge;
        /**
         * The color of the chip of the badge, null for the colors of the text.
         */
        private Color badgeColor;

        Tab(Spec spec) {
            this.spec = spec;
            setText(spec.title());
            setToolTipText(spec.title());
            setFocusPainted(false);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setRolloverEnabled(true);
            setOpaque(false);
            setMargin(new Insets(0, 0, 0, 0));
            getAccessibleContext().setAccessibleName(spec.title());
            // The state is managed by the strip, the click only tells what the user wants.
            addActionListener((ActionEvent e) -> click(spec.id()));
            addFocusListener(new FocusAdapter() {
                @Override
                public void focusGained(FocusEvent e) {
                    focusFromKeyboard = switch (e.getCause()) {
                        case TRAVERSAL, TRAVERSAL_FORWARD, TRAVERSAL_BACKWARD, TRAVERSAL_UP, TRAVERSAL_DOWN -> true;
                        default -> false;
                    };
                    repaint();
                }

                @Override
                public void focusLost(FocusEvent e) {
                    focusFromKeyboard = false;
                    repaint();
                }
            });
        }

        private Font labelFont() {
            Font f = getFont();
            return f.deriveFont(f.getSize2D() * 0.9f);
        }

        private int iconSize() {
            return (int) Math.round(getFontMetrics(getFont()).getHeight() * 1.6);
        }

        private Font badgeFont() {
            Font font = labelFont();
            return font.deriveFont(Font.BOLD, font.getSize2D() * 0.8f);
        }

        /**
         * @return The height of the room above the symbol that the badge needs, 0 without a badge. The badge doesn't
         * cover the symbol.
         */
        private int badgeSpace() {
            return badge == null ? 0 : getFontMetrics(badgeFont()).getHeight() + 3;
        }

        @Override
        public Dimension getPreferredSize() {
            FontMetrics fm = getFontMetrics(labelFont());
            int pad = fm.getHeight() / 2;
            int chipW = badge == null ? 0 : getFontMetrics(badgeFont()).stringWidth(badge) + getFontMetrics(badgeFont()).getHeight() * 2 / 3 + 6;
            int w = Math.max(Math.max(fm.stringWidth(spec.title()), iconSize()), chipW) + 2 * pad;
            int h = iconSize() + fm.getHeight() + 2 * pad + badgeSpace();
            return new Dimension(w, h);
        }

        @Override
        public Dimension getMinimumSize() {
            return getPreferredSize();
        }

        /**
         * The label in the upper right corner: a chip in the colors of the text, so it stands out from the tab.
         */
        private void paintBadge(Graphics2D g2, int right, Color fill, Color text) {
            Font font = badgeFont();
            FontMetrics bm = getFontMetrics(font);
            int padX = bm.getHeight() / 3;
            int chipW = bm.stringWidth(badge) + 2 * padX;
            int chipH = bm.getHeight();
            int x = right - chipW - 3;
            int y = 3;
            g2.setColor(text);
            g2.fillRoundRect(x, y, chipW, chipH, chipH, chipH);
            g2.setColor(fill);
            g2.setFont(font);
            g2.drawString(badge, x + padX, y + bm.getAscent());
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                Context.initGraphics(g2);
                int w = getWidth();
                int h = getHeight();
                FontMetrics fm = getFontMetrics(labelFont());
                double fontHeight = fm.getHeight();
                boolean selected = isSelected();
                Color strip = stripBackground();

                // An inactive tab is a bit shorter: the active one reaches into the drawer.
                int right = selected ? w : w - (int) Math.round(fontHeight * INACTIVE_INSET);
                boolean colored = colored();
                Color own = color(spec.color());
                Color fill;
                if (colored)
                    fill = selected ? own : mix(strip, own, getModel().isRollover() ? HOVER_SHARE : INACTIVE_SHARE);
                else if (selected)
                    // As the tabs of the look and feel: the selected one in the color of its panel, with a line.
                    fill = laf(strip, "TabbedPane.selectedBackground", "Panel.background");
                else
                    fill = getModel().isRollover() ? laf(strip, "TabbedPane.hoverColor") : strip;
                double arc = fontHeight * ARC_IN_FONT_HEIGHTS;
                g2.setColor(fill);
                // The right corners are outside of the clip: only the left corners are round.
                g2.setClip(0, 0, right, h);
                g2.fill(new RoundRectangle2D.Double(0, 0, right + arc, h, arc, arc));
                g2.setClip(null);

                Color text = colored ? textOn(fill) : laf(textOn(fill),
                        selected ? "TabbedPane.selectedForeground" : "TabbedPane.foreground", "TabbedPane.foreground");
                if (!colored && selected) {
                    // The line of the look and feel on the selected tab, on the side of the strip.
                    int line = UIManager.getInt("TabbedPane.tabSelectionHeight");
                    g2.setColor(own);
                    g2.fillRect(0, 0, line > 0 ? line : Math.max(2, (int) Math.round(fontHeight / 5)), h);
                } else if (colored && !selected) {
                    // A thin line of the tab color on the left: the color is clear even in the pale state.
                    g2.setColor(own);
                    g2.fillRect(0, 0, Math.max(2, (int) Math.round(fontHeight / 5)), h);
                }

                int size = iconSize();
                int contentHeight = size + fm.getHeight();
                // The badge has its own room on top, the symbol and the text are centered in the rest.
                int space = badgeSpace();
                int top = space + (h - space - contentHeight) / 2;
                int iconX = (right - size) / 2;
                g2.translate(iconX, top);
                g2.scale(size / RoundSvgButton.GRID, size / RoundSvgButton.GRID);
                RoundSvgButton.painter(spec.resource()).paint(g2, text, fill, false, false);
                g2.scale(RoundSvgButton.GRID / size, RoundSvgButton.GRID / size);
                g2.translate(-iconX, -top);

                g2.setFont(labelFont());
                g2.setColor(text);
                g2.drawString(spec.title(), (right - fm.stringWidth(spec.title())) / 2, top + size + fm.getAscent());

                if (badge != null)
                    paintBadge(g2, right, badgeColor == null ? fill : Color.WHITE, badgeColor == null ? text : badgeColor);

                if (isFocusOwner() && focusFromKeyboard) {
                    Color focus = UIManager.getColor("Component.focusColor");
                    g2.setColor(focus == null ? text : focus);
                    g2.setStroke(new BasicStroke(2));
                    g2.drawRect(2, 2, right - 4, h - 4);
                }
            } finally {
                g2.dispose();
            }
        }
    }
}
