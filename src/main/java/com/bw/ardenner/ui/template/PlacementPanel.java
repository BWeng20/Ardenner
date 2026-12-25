package com.bw.ardenner.ui.template;

import com.bw.ardenner.I18n;
import com.bw.ardenner.template.PageFit;
import com.bw.ardenner.template.model.PageSize;
import com.bw.ardenner.template.model.Position;
import com.bw.ardenner.ui.NumberSpinner;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JSpinner;
import javax.swing.UIManager;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;

/**
 * The choice of the paper for a letterhead, and how the letterhead is put on it: scaled to fit, or in its original size
 * at a position. The position is chosen from a list, typed, or dragged in the preview.
 */
final class PlacementPanel extends JPanel {

    /**
     * The positions of the list: the part of the free space that is at the left and above, 0, 0.5 or 1.
     */
    private enum Anchor {
        TOP_LEFT(0, 0), TOP(0.5, 0), TOP_RIGHT(1, 0),
        LEFT(0, 0.5), CENTER(0.5, 0.5), RIGHT(1, 0.5),
        BOTTOM_LEFT(0, 1), BOTTOM(0.5, 1), BOTTOM_RIGHT(1, 1),
        /**
         * Any other position.
         */
        CUSTOM(0, 0);

        final double x, y;

        Anchor(double x, double y) {
            this.x = x;
            this.y = y;
        }
    }

    private final BufferedImage letterhead;
    private final double width, height;
    private final PaperPanel paper = new PaperPanel(I18n.t("layoutEditor.paper.template"));
    private final JRadioButton scaled = new JRadioButton(I18n.t("layoutEditor.paper.scaled"));
    private final JRadioButton placed = new JRadioButton(I18n.t("layoutEditor.paper.placed"));
    private final JComboBox<Anchor> anchor = new JComboBox<>(Anchor.values());
    private final JSpinner x = spinner();
    private final JSpinner y = spinner();
    private final JLabel info = new JLabel(" ");
    private final Preview preview = new Preview();
    /**
     * True while the fields are changed by the program.
     */
    private boolean updating;

    /**
     * @param letterhead The page of the letterhead.
     * @param width      The width of that page in mm.
     * @param height     The height of that page in mm.
     * @param size       The current paper, null for the size of the letterhead.
     * @param position   The current position, null if the letterhead is scaled.
     * @param note       A note that is shown below the choices.
     */
    PlacementPanel(BufferedImage letterhead, double width, double height, PageSize size, Position position,
                   JComponent note) {
        super(new BorderLayout(16, 0));
        this.letterhead = letterhead;
        this.width = width;
        this.height = height;
        paper.setPaper(size);
        ButtonGroup group = new ButtonGroup();
        group.add(scaled);
        group.add(placed);
        (position == null ? scaled : placed).setSelected(true);
        x.setValue(position == null ? 0.0 : position.x());
        y.setValue(position == null ? 0.0 : position.y());
        anchor.setMaximumRowCount(Anchor.values().length);
        anchor.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected,
                                                          boolean cellHasFocus) {
                return super.getListCellRendererComponent(list, I18n.t("layoutEditor.paper.anchor." + value), index,
                        isSelected, cellHasFocus);
            }
        });
        showAnchor();

        // A position like "top right" is kept on other paper, one in mm as well.
        paper.setOnChange(() -> {
            if (anchor.getSelectedItem() == Anchor.CUSTOM)
                showAnchor();
            else
                useAnchor();
            showState();
        });
        scaled.addActionListener(e -> showState());
        placed.addActionListener(e -> showState());
        anchor.addActionListener(e -> {
            if (!updating) {
                useAnchor();
                showState();
            }
        });
        for (JSpinner spinner : new JSpinner[]{x, y})
            spinner.addChangeListener(e -> {
                if (!updating) {
                    showAnchor();
                    showState();
                }
            });

        JPanel mm = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 0));
        mm.add(new JLabel(I18n.t("layoutEditor.paper.left")));
        mm.add(x);
        mm.add(new JLabel(I18n.t("layoutEditor.paper.top")));
        mm.add(y);
        JPanel at = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 0));
        at.add(new JLabel(I18n.t("layoutEditor.paper.position")));
        at.add(anchor);
        info.setForeground(UIManager.getColor("Label.disabledForeground"));

        JPanel choices = new JPanel();
        choices.setLayout(new BoxLayout(choices, BoxLayout.Y_AXIS));
        Component[] rows = {paper, gap(10), scaled, placed, gap(4), at, gap(4), mm, gap(4), info, gap(10), note};
        for (Component row : rows) {
            ((JComponent) row).setAlignmentX(LEFT_ALIGNMENT);
            choices.add(row);
        }
        JPanel top = new JPanel(new BorderLayout());
        top.add(choices, BorderLayout.NORTH);
        add(top, BorderLayout.CENTER);
        add(preview, BorderLayout.EAST);
        showState();
    }

    private static Component gap(int height) {
        return Box.createRigidArea(new Dimension(0, height));
    }

    private static JSpinner spinner() {
        return new NumberSpinner(0.0, -Position.MAX, Position.MAX, 1.0);
    }

    /**
     * @return The chosen paper, null for the size of the letterhead.
     */
    PageSize getPaper() {
        return paper.getPaper();
    }

    /**
     * @return Where the letterhead is placed in its original size, null if it is scaled to fit (or there is no paper).
     */
    Position getPosition() {
        return getPaper() == null || scaled.isSelected() ? null
                : new Position(((Number) x.getValue()).doubleValue(), ((Number) y.getValue()).doubleValue());
    }

    /**
     * Sets the position of the selected entry of the list.
     */
    private void useAnchor() {
        Anchor a = (Anchor) anchor.getSelectedItem();
        PageSize size = getPaper();
        if (a != Anchor.CUSTOM && size != null)
            setPosition(a, (size.width() - width) * a.x, (size.height() - height) * a.y);
    }

    private void setPosition(Anchor a, double newX, double newY) {
        updating = true;
        try {
            x.setValue(limit(newX));
            y.setValue(limit(newY));
            anchor.setSelectedItem(a);
        } finally {
            updating = false;
        }
    }

    private static double limit(double mm) {
        return Math.round(Math.max(-Position.MAX, Math.min(Position.MAX, mm)) * 10) / 10.0;
    }

    /**
     * Selects the entry of the list for the current position.
     */
    private void showAnchor() {
        PageSize size = getPaper();
        Anchor found = Anchor.CUSTOM;
        if (size != null)
            for (Anchor a : Anchor.values())
                // The first one, if several are the same (paper of the same size).
                if (found == Anchor.CUSTOM && a != Anchor.CUSTOM
                        && Math.abs((size.width() - width) * a.x - ((Number) x.getValue()).doubleValue()) < 0.06
                        && Math.abs((size.height() - height) * a.y - ((Number) y.getValue()).doubleValue()) < 0.06)
                    found = a;
        updating = true;
        anchor.setSelectedItem(found);
        updating = false;
    }

    private void showState() {
        boolean hasPaper = getPaper() != null;
        boolean place = hasPaper && placed.isSelected();
        scaled.setEnabled(hasPaper);
        placed.setEnabled(hasPaper);
        anchor.setEnabled(place);
        x.setEnabled(place);
        y.setEnabled(place);
        PageFit.Fit fit = fit();
        info.setText(PageFit.isCutOff(width, height, getPaper(), getPosition()) ? I18n.t("layoutEditor.paper.cutOff")
                : I18n.t("layoutEditor.paper.percent", String.format(I18n.getLocale(), "%.1f", fit.scale() * 100)));
        preview.setCursor(Cursor.getPredefinedCursor(place ? Cursor.MOVE_CURSOR : Cursor.DEFAULT_CURSOR));
        preview.setToolTipText(place ? I18n.t("layoutEditor.paper.drag") : null);
        preview.repaint();
    }

    private PageFit.Fit fit() {
        return PageFit.of(width, height, getPaper(), getPosition());
    }

    /**
     * The paper with the letterhead. What is outside of the paper is only shown as a dashed frame. The letterhead can
     * be dragged if it is placed, to whole millimetres.
     */
    private final class Preview extends JComponent {
        private Point pressed;
        private Position before;

        Preview() {
            setPreferredSize(new Dimension(300, 340));
            MouseAdapter drag = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    pressed = e.getPoint();
                    before = getPosition();
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    if (before == null)
                        return;
                    double scale = pixelsPerMm();
                    double newX = limit(Math.round(before.x() + (e.getX() - pressed.x) / scale));
                    double newY = limit(Math.round(before.y() + (e.getY() - pressed.y) / scale));
                    setPosition(Anchor.CUSTOM, newX, newY);
                    showAnchor();
                    showState();
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    before = null;
                }
            };
            addMouseListener(drag);
            addMouseMotionListener(drag);
        }

        /**
         * There is room around the paper for a letterhead that sticks out. It doesn't depend on the position, so nothing
         * jumps while the letterhead is dragged.
         */
        private double pixelsPerMm() {
            PageSize size = getPaper();
            double w = size == null ? width : size.width();
            double h = size == null ? height : size.height();
            return Math.min(getWidth() / (w * 1.3), getHeight() / (h * 1.3));
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                PageSize size = getPaper();
                double scale = pixelsPerMm();
                double w = (size == null ? width : size.width()) * scale;
                double h = (size == null ? height : size.height()) * scale;
                double left = (getWidth() - w) / 2, top = (getHeight() - h) / 2;
                Rectangle2D sheet = new Rectangle2D.Double(left, top, w, h);
                g.setColor(Color.WHITE);
                g.fill(sheet);
                PageFit.Fit fit = fit();
                Rectangle2D page = new Rectangle2D.Double(left + fit.x() * scale, top + fit.y() * scale,
                        width * fit.scale() * scale, height * fit.scale() * scale);
                Shape clip = g.getClip();
                g.clip(sheet);
                g.drawImage(letterhead, (int) Math.round(page.getX()), (int) Math.round(page.getY()),
                        (int) Math.round(page.getWidth()), (int) Math.round(page.getHeight()), null);
                g.setClip(clip);
                g.setColor(Color.GRAY);
                g.draw(sheet);
                if (size != null) {
                    g.setColor(new Color(0x2f6fd0));
                    g.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f,
                            new float[]{5f, 4f}, 0f));
                    g.draw(page);
                }
            } finally {
                g.dispose();
            }
        }
    }
}
