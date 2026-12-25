package com.bw.ardenner.ui;

import com.bw.ardenner.I18n;
import com.formdev.flatlaf.FlatClientProperties;

import javax.swing.ButtonModel;
import javax.swing.JButton;
import javax.swing.JPasswordField;
import javax.swing.UIManager;
import java.awt.Cursor;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionAdapter;

/**
 * A password field with a button at its end: while it is held down, the password can be read. When it is let go,
 * the password is hidden again, so it can't be left open by mistake.
 */
public class RevealPasswordField extends JPasswordField {

    private final JButton reveal = new JButton();
    /**
     * The echo character while the password is shown, 0 when it is hidden.
     */
    private char hiddenWith;

    public RevealPasswordField() {
        this(0);
    }

    public RevealPasswordField(int columns) {
        super(columns);
        // The eye of FlatLaf, like its own reveal button, which stays on after a click.
        reveal.setIcon(UIManager.getIcon("PasswordField.revealIcon"));
        reveal.setFocusable(false);
        reveal.setToolTipText(I18n.t("password.reveal.tip"));
        reveal.getAccessibleContext().setAccessibleName(I18n.t("password.reveal"));
        reveal.getModel().addChangeListener(e -> {
            ButtonModel m = reveal.getModel();
            showPassword(m.isPressed() && m.isArmed());
        });
        putClientProperty(FlatClientProperties.TEXT_FIELD_TRAILING_COMPONENT, reveal);
        // After the property: FlatLaf sets the style class of the component when it is added.
        reveal.putClientProperty(FlatClientProperties.STYLE_CLASS, "inTextField revealButton");

        // The button doesn't cover the border of the field around it, where the field would show its text cursor:
        // on the way to the button the cursor would change twice. Right of the text it is the arrow everywhere.
        addMouseMotionListener(new MouseMotionAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                Cursor cursor = Cursor.getPredefinedCursor(reveal.isVisible() && e.getX() >= reveal.getX()
                        ? Cursor.DEFAULT_CURSOR : Cursor.TEXT_CURSOR);
                if (getCursor() != cursor)
                    setCursor(cursor);
            }
        });
    }

    /**
     * Allows to copy the password, e.g. a generated one into a password manager. Swing doesn't allow it in a password
     * field.
     */
    public void allowCopy() {
        putClientProperty("JPasswordField.cutCopyAllowed", Boolean.TRUE);
    }

    private void showPassword(boolean shown) {
        if (shown && hiddenWith == 0) {
            hiddenWith = getEchoChar();
            setEchoChar((char) 0);
        } else if (!shown && hiddenWith != 0) {
            setEchoChar(hiddenWith);
            hiddenWith = 0;
        }
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        reveal.setEnabled(enabled);
        if (!enabled)
            showPassword(false);
    }

    /**
     * The password as a string, as {@link #getText()} gives it, which is deprecated in a password field.
     */
    public String password() {
        return new String(getPassword());
    }
}
