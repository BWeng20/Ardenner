package com.bw.ardenner.ui.template;

import com.bw.ardenner.I18n;
import com.bw.ardenner.template.model.Crop;
import com.bw.ardenner.ui.AreaCanvas;
import com.bw.ardenner.ui.UI;
import com.bw.ardenner.ui.ViewArea;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.UIManager;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.List;

/**
 * Lets the user choose which part of a picture is printed: a frame on the picture, what is outside of it is dark. The
 * picture is shown before it is turned. The frame can't leave the picture, and there is always one.
 */
final class CropDialog extends JDialog {

    /**
     * Space around the picture in pixels, so the handles at its edges can be grabbed.
     */
    private static final int MARGIN = 20;
    /**
     * A bigger picture is shown smaller, so dragging the frame stays fast.
     */
    private static final double MAX_SHOWN = 1600;

    /**
     * The whole picture, in pixels.
     */
    private final Rectangle whole;
    /**
     * The part that is printed, in pixels.
     */
    private Rectangle2D frame;
    private final FrameCanvas canvas = new FrameCanvas();
    private boolean applied;

    private CropDialog(Window owner, BufferedImage picture, Crop crop) {
        super(owner, I18n.t("layoutEditor.crop.title"), ModalityType.APPLICATION_MODAL);
        whole = new Rectangle(picture.getWidth(), picture.getHeight());
        frame = crop == null ? whole : crop.area(whole.width, whole.height);

        canvas.setLimit(whole);

        canvas.setRotationEnabled(false);
        double scale = Math.min(1, MAX_SHOWN / Math.max(whole.width, whole.height));
        canvas.setImage(onPaper(picture, scale), scale);
        canvas.setAreaListener(new AreaCanvas.AreaListener() {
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
                setFrame(whole);
            }

            @Override
            public void selectionChanged() {
                // The handles are always there, also after a click beside the frame.
                if (canvas.getSelected() < 0)
                    canvas.select(0);
            }
        });
        setFrame(frame);
        // The picture is as big as the window allows.
        canvas.setFitMargin(MARGIN);

        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        root.add(canvas, BorderLayout.CENTER);
        JLabel hint = new JLabel(I18n.t("layoutEditor.crop.hint"));
        hint.setForeground(UIManager.getColor("Label.disabledForeground"));
        JButton reset = new JButton(I18n.t("layoutEditor.crop.whole"));
        reset.addActionListener(e -> setFrame(whole));
        JButton apply = new JButton(I18n.t("common.apply"));
        apply.addActionListener(e -> {
            applied = true;
            dispose();
        });
        JButton cancel = new JButton(I18n.t("common.cancel"));
        cancel.addActionListener(e -> dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 6, 0));
        buttons.add(reset);
        buttons.add(apply);
        buttons.add(cancel);
        JPanel bottom = new JPanel(new BorderLayout(0, 8));
        bottom.add(hint, BorderLayout.CENTER);
        bottom.add(buttons, BorderLayout.SOUTH);
        root.add(bottom, BorderLayout.SOUTH);
        setContentPane(root);
        getRootPane().setDefaultButton(apply);
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setSize(720, 620);
        UI.place(this, owner);
    }

    /**
     * Shows the dialog (modal).
     *
     * @param picture The whole picture.
     * @param crop    What is cut off now, null for nothing.
     * @return What to cut off, null for nothing. The same as before if the user cancelled or didn't change the frame.
     */
    static Crop show(Window owner, BufferedImage picture, Crop crop) {
        CropDialog dialog = new CropDialog(owner, picture, crop);
        Rectangle2D before = dialog.frame;
        dialog.setVisible(true);
        if (!dialog.applied || dialog.frame.equals(before))
            return crop;
        return Crop.of(dialog.frame, dialog.whole.width, dialog.whole.height);
    }

    /**
     * Sets the frame, as far as it is inside the picture. Without such a part the frame stays as it was.
     */
    private void setFrame(Rectangle2D area) {
        Rectangle2D inside = area.createIntersection(whole);
        if (!inside.isEmpty())
            frame = inside;
        canvas.setAreas(List.of(new ViewArea(frame)));
        canvas.select(0);
    }

    /**
     * The picture on white: a dark signature without a background can't be seen in dark mode.
     */
    private static BufferedImage onPaper(BufferedImage picture, double scale) {
        BufferedImage paper = new BufferedImage(Math.max(1, (int) Math.round(picture.getWidth() * scale)),
                Math.max(1, (int) Math.round(picture.getHeight() * scale)), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = paper.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, paper.getWidth(), paper.getHeight());
        g.drawImage(picture, 0, 0, paper.getWidth(), paper.getHeight(), null);
        g.dispose();
        return paper;
    }
}
