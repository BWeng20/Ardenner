package com.bw.ardenner.ui.invoicemanager;

import javax.swing.JPanel;
import java.awt.Component;
import java.awt.Dimension;
import java.util.List;

/**
 * The buttons above a table: on the left those for the selected entry, on the right those for all. If the window is too
 * narrow for one line, those on the right get a line of their own, and a line that is still too long goes on in the next
 * one: how wide the buttons are depends on the language and on the font of the system. A {@link java.awt.FlowLayout}
 * would leave out what doesn't fit, without a word.
 * <p>
 * It belongs at the top of a {@link java.awt.BorderLayout}, which gives it the width first and then asks for the height.
 */
final class ButtonRow extends JPanel {

    private static final int GAP = 6;

    private final List<Component> left;
    private final List<Component> right;

    ButtonRow(List<Component> left, List<Component> right) {
        super(null);
        this.left = left;
        this.right = right;
        left.forEach(this::add);
        right.forEach(this::add);
    }

    @Override
    public Dimension getPreferredSize() {
        int line = width(left) + width(right);
        return new Dimension(line, place(getWidth() > 0 ? getWidth() : line, false));
    }

    @Override
    public Dimension getMinimumSize() {
        return new Dimension(0, getPreferredSize().height);
    }

    @Override
    public void doLayout() {
        place(getWidth(), true);
    }

    /**
     * Places the buttons.
     *
     * @param move False to get only the height.
     * @return The height of all lines.
     */
    private int place(int width, boolean move) {
        if (width(left) + width(right) <= width) {
            int height = Math.max(height(left), height(right));
            if (move) {
                line(left, GAP, 0, height);
                line(right, width - width(right) + GAP, 0, height);
            }
            return height;
        }
        int y = 0;
        for (List<Component> group : List.of(left, right))
            for (int from = 0, to; from < group.size(); from = to) {
                to = from + 1;
                while (to < group.size() && width(group.subList(from, to + 1)) <= width)
                    ++to;
                List<Component> line = group.subList(from, to);
                if (y > 0)
                    y += GAP;
                if (move)
                    line(line, group == left ? GAP : Math.max(GAP, width - width(line) + GAP), y, height(line));
                y += height(line);
            }
        return y;
    }

    private static void line(List<Component> line, int x, int y, int height) {
        for (Component c : line) {
            Dimension size = c.getPreferredSize();
            c.setBounds(x, y + (height - size.height) / 2, size.width, size.height);
            x += size.width + GAP;
        }
    }

    /**
     * The width of a line, with a gap at both ends.
     */
    private static int width(List<Component> line) {
        int width = line.isEmpty() ? 0 : GAP;
        for (Component c : line)
            width += c.getPreferredSize().width + GAP;
        return width;
    }

    private static int height(List<Component> line) {
        int height = 0;
        for (Component c : line)
            height = Math.max(height, c.getPreferredSize().height);
        return height;
    }
}
