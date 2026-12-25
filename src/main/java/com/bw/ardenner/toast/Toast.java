package com.bw.ardenner.toast;

import com.bw.ardenner.I18n;
import com.bw.ardenner.Log;
import com.bw.ardenner.ui.UI;
import com.bw.ardenner.ui.WrappingHtmlKit;
import com.formdev.flatlaf.ui.FlatLineBorder;

import javax.swing.*;
import javax.swing.plaf.PanelUI;
import javax.swing.text.BadLocationException;
import java.awt.AWTEvent;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.event.MouseEvent;

/**
 * A panel that shows toast.<br>
 * <pre>
 *    +-----------------------+
 *    |       MULTI-LINE     X|
 *    | ICON  HTML-           |
 *    |       MESSAGE         |
 *    +-----------------------+
 * </pre>
 * For the used icon see {@link #getIconForType(ToastType)}.
 */
public class Toast extends JPanel {

    protected Animation animation;
    public final ToastType type;
    protected final JLabel label = new JLabel();

    protected JEditorPane textArea;


    @Override
    public void setUI(PanelUI ui) {
        super.setUI(ui);
        setToastBorder();
    }

    /**
     * Sets borders and icons according to current LAF.
     */
    protected void setToastBorder() {
        // Check if we are called by base class ctor,
        if (type == null)
            return;

        Color bc = UIManager.getColor("Component.borderColor");
        label.setIcon(getIconForType(type));
        if (UI.isFlatLaf()) {
            setBorder(new FlatLineBorder(new Insets(5, 5, 5, 6), bc, 2, 20));
            setOpaque(false);
            setBackground(UIManager.getColor("TextField.background"));
        } else {
            // Other look and feels have no "Component.borderColor": a soft thin line with round corners,
            // painted by this class (an opaque panel would fill the corners).
            setBackground(UIManager.getColor("TextField.background"));
            setBorder(new SoftRoundBorder(softBorderColor(), SOFT_ARC, new Insets(5, 5, 5, 6)));
            setOpaque(false);
        }
    }

    private static final int SOFT_ARC = 16;

    /**
     * A light line color made from the text and the background color, so it fits every look and feel.
     */
    private Color softBorderColor() {
        Color fg = UIManager.getColor("Label.foreground");
        Color bg = getBackground();
        if (fg == null || bg == null)
            return Color.GRAY;
        return new Color(
                (fg.getRed() * 25 + bg.getRed() * 75) / 100,
                (fg.getGreen() * 25 + bg.getGreen() * 75) / 100,
                (fg.getBlue() * 25 + bg.getBlue() * 75) / 100);
    }

    @Override
    protected void paintComponent(java.awt.Graphics g) {
        if (!UI.isFlatLaf() && getBorder() instanceof SoftRoundBorder) {
            // Not opaque: the background has the round corners of the border.
            java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
            try {
                g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(getBackground());
                g2.fill(new java.awt.geom.RoundRectangle2D.Double(0, 0, getWidth(), getHeight(), SOFT_ARC, SOFT_ARC));
            } finally {
                g2.dispose();
            }
        }
        super.paintComponent(g);
    }

    /**
     * A one pixel line with round corners.
     */
    static final class SoftRoundBorder extends javax.swing.border.AbstractBorder {
        private final Color color;
        private final int arc;
        private final Insets insets;

        SoftRoundBorder(Color color, int arc, Insets insets) {
            this.color = color;
            this.arc = arc;
            this.insets = insets;
        }

        @Override
        public void paintBorder(Component c, java.awt.Graphics g, int x, int y, int width, int height) {
            java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
            try {
                g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(java.awt.RenderingHints.KEY_STROKE_CONTROL, java.awt.RenderingHints.VALUE_STROKE_PURE);
                g2.setColor(color);
                g2.setStroke(new java.awt.BasicStroke(1f));
                g2.draw(new java.awt.geom.RoundRectangle2D.Double(x + 0.5, y + 0.5, width - 1, height - 1, arc, arc));
            } finally {
                g2.dispose();
            }
        }

        @Override
        public Insets getBorderInsets(Component c) {
            return (Insets) insets.clone();
        }

        @Override
        public Insets getBorderInsets(Component c, Insets i) {
            i.set(insets.top, insets.left, insets.bottom, insets.right);
            return i;
        }
    }

    public void setMessage(String message) {
        textArea.setText(message);
    }


    /**
     * Initialize a new toast message.
     *
     * @param message The text (should be html)
     * @param type    The type (determines the icon, see {@link #getIconForType(ToastType)})
     * @param onClose The callback to be triggered if the toast should close.
     * @param room    The width there is for the toast. Its size is calculated to fit the message, see {@link #fitSize}.
     */
    public Toast(ToastType type, int durationMS, String message, Runnable onClose, int room) {
        setLayout(new GridBagLayout());
        this.type = type;
        setToastBorder();

        JButton close = new ToastButton(UI.getIcon("close"));
        closeButton = close;

        if (onClose != null) {
            close.addActionListener(e -> {
                if (!closed) {
                    onClose.run();
                }

            });
            // Auto-close after the duration. Without a duration it stays until it is closed.
            if (durationMS > 0) {
                closeTimer = new Timer(durationMS, e -> {
                    if (!closed) {
                        onClose.run();
                    }
                });
                closeTimer.start();
            }
        }

        textArea = new JEditorPane();
        textArea.setEditorKit(new WrappingHtmlKit());
        textArea.setText(message);

        textArea.setOpaque(false);
        textArea.setEditable(false);
        // Links in the message: a folder, a file, another part of the program, see LinkHandlerFactory.
        com.bw.ardenner.ui.LinkHandlerFactory.install(textArea);

        GridBagConstraints gc = new GridBagConstraints();

        gc.insets = new Insets(0, 0, 0, 0);
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.gridx = 0;
        gc.anchor = GridBagConstraints.LINE_START;
        gc.weightx = 0;
        label.setBackground(Color.RED);
        gc.gridheight = 2;
        add(label, gc);
        gc.gridx = 1;
        gc.weightx = 1;
        gc.weighty = 0;
        add(textArea, gc);
        gc.gridx = 2;
        gc.gridheight = 1;
        gc.anchor = GridBagConstraints.NORTHEAST;
        gc.weightx = 0;
        gc.weighty = 0;
        add(close, gc);

        JButton openDialog = new ToastButton(UI.getIcon("openToast"));
        JButton copy = new ToastButton(UI.getIcon("copy"));
        copy.setToolTipText(I18n.t("toast.copy.tip"));
        copy.addActionListener(e -> copyToClipboard());

        JPanel actions = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.RIGHT, 6, 0));
        actions.setOpaque(false);
        actions.add(copy);
        actions.add(openDialog);
        gc.gridy = 1;
        gc.anchor = GridBagConstraints.SOUTHEAST;
        add(actions, gc);

        openDialog.addActionListener(e -> {
            int optype = switch (type) {
                case INFO -> JOptionPane.INFORMATION_MESSAGE;
                case WARNING -> JOptionPane.WARNING_MESSAGE;
                case ERROR -> JOptionPane.ERROR_MESSAGE;
                case SUCCESS -> JOptionPane.INFORMATION_MESSAGE;
            };

            JOptionPane.showMessageDialog(this,
                    new JLabel(textArea.getText()),
                    null, optype);
        });

        fitSize(message, room);

        enableEvents(AWTEvent.MOUSE_EVENT_MASK);

    }

    /**
     * The width of a toast, in sizes of the font: as narrow as possible, but wider if the message needs more than two
     * lines otherwise.
     */
    private static final int MIN_WIDTH = 25;
    private static final int MAX_WIDTH = 50;

    /**
     * Makes the toast as wide as the message needs for two lines, a line with links is not counted. A longer message
     * gets the smallest width at which it has no more lines than at the maximum width.
     */
    private void fitSize(String message, int room) {
        int em = textArea.getFont().getSize();
        int max = Math.min(MAX_WIDTH * em, room);
        int min = Math.min(MIN_WIDTH * em, max);

        // The height of a title and a line of text.
        JEditorPane lines = new JEditorPane();
        lines.setEditorKit(new WrappingHtmlKit());
        lines.setText("<html><font size='+1'><b>X</b></font><br>X" + (message.contains("<a ") ? "<br>X" : "") + "</html>");
        int allowed = Math.max(lines.getPreferredSize().height, textHeight(max));

        int width = min;
        while (width < max && textHeight(width) > allowed)
            width = Math.min(width + em, max);
        fitHeight(width);
    }

    /**
     * The height of the message if the toast has this width.
     */
    private int textHeight(int width) {
        setSize(new Dimension(width, 500));
        doLayout();
        return textArea.getPreferredSize().height;
    }

    /**
     * Gives the toast the height its content needs at this width.
     */
    private void fitHeight(int width) {
        int text = textHeight(width)
                + (actionButton == null ? 0 : actionButton.getPreferredSize().height + 4);
        setSize(new Dimension(width, Math.max(label.getPreferredSize().height, text) + 10));
    }

    /**
     * The button of {@link #addAction}, null if there is none.
     */
    private JButton actionButton;

    /**
     * Adds a button below the text, e.g. to show what was done. The toast closes when it is pressed. Call it right
     * after the toast was made, before it is shown.
     */
    public void addAction(String text, Runnable action) {
        actionButton = new JButton(text);
        actionButton.setFocusable(false);
        actionButton.addActionListener(e -> {
            action.run();
            if (closeTimer != null)
                closeTimer.stop();
            for (java.awt.event.ActionListener l : closeButton.getActionListeners())
                l.actionPerformed(e);
        });
        GridBagConstraints gc = new GridBagConstraints();
        gc.gridx = 1;
        gc.gridy = 2;
        gc.anchor = GridBagConstraints.LINE_START;
        gc.insets = new Insets(4, 0, 0, 0);
        add(actionButton, gc);
        fitHeight(getWidth());
    }

    /**
     * A flat icon button with a clearly visible hover and pressed state: the background is the text color with
     * some alpha (so it is visible in light and dark themes), the pressed icon is moved a pixel.
     */
    private static final class ToastButton extends JButton {
        ToastButton(Icon icon) {
            super(icon);
            setFocusable(false);
            setBorderPainted(false);
            setContentAreaFilled(false);
            setRolloverEnabled(true);
            setMargin(new Insets(3, 3, 3, 3));
        }

        @Override
        protected void paintComponent(java.awt.Graphics g) {
            boolean pressed = getModel().isPressed() && getModel().isArmed();
            if (pressed || getModel().isRollover()) {
                java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
                g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
                Color c = getForeground();
                g2.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), pressed ? 90 : 35));
                g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 8, 8);
                if (pressed) {
                    g2.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 160));
                    g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 8, 8);
                }
                g2.dispose();
            }
            if (pressed)
                g.translate(1, 1);
            super.paintComponent(g);
            if (pressed)
                g.translate(-1, -1);
        }
    }

    /**
     * Copies the text of the message (without the HTML markup) to the clipboard.
     */
    private void copyToClipboard() {
        try {
            UI.copyToClipboard(this, textArea.getDocument().getText(0, textArea.getDocument().getLength()).strip());
        } catch (BadLocationException e) {
            // The whole text is always there.
            throw new IllegalStateException(e);
        }
    }

    private Timer closeTimer;
    private boolean closed;
    private final JButton closeButton;

    public void cleanUp() {
        closed = true;
        removeAll();
        if (animation != null)
            animation.abort();
        if (closeTimer != null) {
            closeTimer.stop();
            closeTimer = null;
        }

    }

    static {
        // Register a global event listener to catch all sub-elements.
        try {
            Toolkit.getDefaultToolkit().addAWTEventListener(event -> {
                int id = event.getID();
                if ((id == MouseEvent.MOUSE_ENTERED || id == MouseEvent.MOUSE_EXITED) && event.getSource() instanceof Component component) {
                    Toast t;
                    if (component instanceof Toast toast)
                        t = toast;
                    else
                        t = (Toast) SwingUtilities.getAncestorOfClass(Toast.class, component);
                    if (t != null && t.closeTimer != null) {
                        if (id == MouseEvent.MOUSE_ENTERED) {
                            t.closeTimer.stop();
                        } else {
                            t.closeTimer.start();
                        }
                    }
                }
            }, AWTEvent.MOUSE_EVENT_MASK);
        } catch (SecurityException securityException) {
            Log.error("Can't register AWT Event Listener: %s", securityException.getMessage());
        }
    }

    private static int iconWidth() {
        Icon info = UIManager.getIcon("OptionPane.informationIcon");
        return info != null ? info.getIconWidth() : 32;
    }

    /**
     * Determines the icon for the message type. Currently, OptionPane icons are returned.
     *
     * @param type The type.
     * @return The icon.
     */
    public static Icon getIconForType(ToastType type) {
        return switch (type) {
            case INFO -> UIManager.getIcon("OptionPane.informationIcon");
            case WARNING -> UIManager.getIcon("OptionPane.warningIcon");
            case ERROR -> UIManager.getIcon("OptionPane.errorIcon");
            // The look and feel has no icon for success; the size of its other icons.
            case SUCCESS -> UI.getIcon("svg/status-ok", iconWidth());
        };
    }

    public void animateTo(int delayMS, int x, int y) {
        if (animation != null)
            animation.abort();
        animation = new Animation(this, delayMS, x, y);
    }

}