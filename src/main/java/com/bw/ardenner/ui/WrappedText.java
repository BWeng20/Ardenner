package com.bw.ardenner.ui;

import javax.swing.BorderFactory;
import javax.swing.JTextArea;
import javax.swing.text.DefaultCaret;
import java.awt.Font;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;

/**
 * A text that goes on in the next line where a label would cut it off. It can be selected and copied, and is never
 * read as HTML, so it may contain text of a file. For texts with HTML see {@link HtmlLabel}.
 */
public class WrappedText extends JTextArea {

    public WrappedText(String text) {
        // Else each text scrolls its list to itself when it is shown first.
        if (getCaret() instanceof DefaultCaret caret)
            caret.setUpdatePolicy(DefaultCaret.NEVER_UPDATE);
        setText(text);
        setLineWrap(true);
        setWrapStyleWord(true);
        setEditable(false);
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder());
        LafStyle.font(this, "Label.font", Font.PLAIN, 1f);
        // Only with its new width it knows how many lines it has.
        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                revalidate();
            }
        });
    }
}
