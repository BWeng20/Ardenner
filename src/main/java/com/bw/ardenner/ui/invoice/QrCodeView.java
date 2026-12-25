package com.bw.ardenner.ui.invoice;

import com.bw.ardenner.QrCodes;
import com.bw.ardenner.invoice.PaymentCode;
import com.bw.ardenner.ui.UI;
import com.formdev.flatlaf.util.UIScale;

import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.UIManager;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;

/**
 * A QR code big enough to scan it with a phone (e.g. a payment code for a banking app), dark on white whatever the
 * theme is, as banking apps read it best. A gray placeholder if there is none.
 */
public final class QrCodeView extends JComponent {

    /**
     * The side of the code with its quiet zone, before the scaling of the user interface: about 5 cm on a usual
     * screen.
     */
    private static final int CODE_SIDE = 200;

    private boolean[][] modules;
    /**
     * Shown without code, in the foreground color of this component.
     */
    private final Icon placeholder;

    public QrCodeView() {
        int side = UIScale.scale(CODE_SIDE);
        setPreferredSize(new Dimension(side, side));
        setMinimumSize(getPreferredSize());
        placeholder = UI.getIcon("svg/qr-placeholder", side - 2 * UIScale.scale(12));
        // A JComponent doesn't call it itself, only a change of the look and feel does.
        updateUI();
    }

    @Override
    public void updateUI() {
        super.updateUI();
        setForeground(UIManager.getColor("Label.disabledForeground"));
    }

    public void setPayment(PaymentCode p) {
        this.modules = p == null ? null : QrCodes.create(p.payload());
        repaint();
    }

    @Override
    protected void paintComponent(Graphics g) {
        if (modules == null) {
            if (placeholder != null)
                placeholder.paintIcon(this, g, (getWidth() - placeholder.getIconWidth()) / 2,
                        (getHeight() - placeholder.getIconHeight()) / 2);
            return;
        }
        int side = Math.min(getWidth(), getHeight());
        int count = modules.length + 2 * QrCodes.QUIET_ZONE;
        // Whole pixels for each module: sharp edges are read best.
        int m = Math.max(1, side / count);
        int size = m * count;
        int x0 = (getWidth() - size) / 2;
        int y0 = (getHeight() - size) / 2;
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, getWidth(), getHeight());
        g.setColor(Color.BLACK);
        for (int row = 0; row < modules.length; ++row)
            for (int col = 0; col < modules[row].length; ++col)
                if (modules[row][col])
                    g.fillRect(x0 + (QrCodes.QUIET_ZONE + col) * m, y0 + (QrCodes.QUIET_ZONE + row) * m, m, m);
    }
}
