package com.bw.ardenner.ui;

import javax.swing.JComponent;
import javax.swing.UIManager;
import javax.swing.border.AbstractBorder;
import javax.swing.border.Border;
import javax.swing.border.LineBorder;
import javax.swing.border.MatteBorder;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Insets;

/**
 * Fonts, colors and borders that come from the look and feel and are changed for one component, e.g. a bold caption,
 * a gray hint or the line of a card. Set by hand they would stay as they are when the look and feel changes. Set here,
 * they follow it: a font or color is applied again whenever the component gets its new UI (all windows get it, see
 * {@link UI#setLaf}), a border looks its color up when it is painted.<br>
 * Colors are set as plain {@link Color}, not as {@link javax.swing.plaf.UIResource}: the look and feel never replaces
 * them with the default of the component.
 */
public final class LafStyle {

    private static final String FONT = "LafStyle.font";
    private static final String FOREGROUND = "LafStyle.foreground";
    private static final String BACKGROUND = "LafStyle.background";
    private static final String LISTENING = "LafStyle.listening";

    /**
     * A font of the look and feel, changed.
     *
     * @param key   The key of the font, e.g. "Label.font".
     * @param style The style, e.g. {@link Font#BOLD}.
     * @param scale The size relative to the font of the key.
     */
    private record FontSpec(String key, int style, float scale) {
    }

    private LafStyle() {
    }

    /**
     * Sets a font of the look and feel, changed, e.g. {@code font(caption, "Label.font", Font.BOLD, 1.3f)}.
     *
     * @param key   The key of the font, e.g. "Label.font".
     * @param style The style, e.g. {@link Font#BOLD} or {@link Font#PLAIN}.
     * @param scale The size relative to the font of the key, 1 for the same size.
     */
    public static void font(JComponent c, String key, int style, float scale) {
        c.putClientProperty(FONT, new FontSpec(key, style, scale));
        install(c);
    }

    /**
     * Sets a color of the look and feel as foreground, e.g. "Label.disabledForeground" for a hint.
     */
    public static void foreground(JComponent c, String key) {
        c.putClientProperty(FOREGROUND, key);
        install(c);
    }

    /**
     * Sets a color of the look and feel as background.
     */
    public static void background(JComponent c, String key) {
        c.putClientProperty(BACKGROUND, key);
        install(c);
    }

    /**
     * A line around the component, 1 pixel, in a color of the look and feel.
     *
     * @param key     The key of the color, e.g. "Component.borderColor".
     * @param rounded True for rounded corners.
     */
    public static Border lineBorder(String key, boolean rounded) {
        return new ColorBorder(key, 1, 1, 1, 1, rounded);
    }

    private static void install(JComponent c) {
        if (c.getClientProperty(LISTENING) == null) {
            c.putClientProperty(LISTENING, Boolean.TRUE);
            // Fired by setUI after the new UI has installed its defaults.
            c.addPropertyChangeListener("UI", e -> apply((JComponent) e.getSource()));
        }
        apply(c);
    }

    private static void apply(JComponent c) {
        if (c.getClientProperty(FONT) instanceof FontSpec f) {
            Font base = UIManager.getFont(f.key());
            if (base != null)
                c.setFont(base.deriveFont(f.style(), base.getSize2D() * f.scale()));
        }
        Color fg = color(c.getClientProperty(FOREGROUND));
        if (fg != null)
            c.setForeground(fg);
        Color bg = color(c.getClientProperty(BACKGROUND));
        if (bg != null)
            c.setBackground(bg);
    }

    /**
     * The color of the key as plain color, null if there is none.
     */
    private static Color color(Object key) {
        Color c = key instanceof String k ? UIManager.getColor(k) : null;
        return c == null ? null : new Color(c.getRGB(), true);
    }

    /**
     * A line border whose color is looked up when it is painted.
     */
    private static final class ColorBorder extends AbstractBorder {
        private final String key;
        private final int top;
        private final int left;
        private final int bottom;
        private final int right;
        private final boolean rounded;

        ColorBorder(String key, int top, int left, int bottom, int right, boolean rounded) {
            this.key = key;
            this.top = top;
            this.left = left;
            this.bottom = bottom;
            this.right = right;
            this.rounded = rounded;
        }

        @Override
        public void paintBorder(Component c, Graphics g, int x, int y, int width, int height) {
            Color color = UIManager.getColor(key);
            if (color == null)
                color = Color.GRAY;
            if (rounded)
                new LineBorder(color, 1, true).paintBorder(c, g, x, y, width, height);
            else
                new MatteBorder(top, left, bottom, right, color).paintBorder(c, g, x, y, width, height);
        }

        @Override
        public Insets getBorderInsets(Component c, Insets insets) {
            insets.set(top, left, bottom, right);
            return insets;
        }
    }
}
