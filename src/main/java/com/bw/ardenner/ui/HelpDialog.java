package com.bw.ardenner.ui;

import com.bw.ardenner.I18n;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JEditorPane;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.KeyStroke;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.text.Element;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import javax.swing.text.html.HTMLEditorKit;
import javax.swing.text.html.StyleSheet;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.FlowLayout;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.KeyEvent;

/**
 * Shows a help text (HTML) in a message dialog, optionally in justified alignment ("Blocksatz"). A justified text is
 * shown in a dialog of a third of the width of the monitor, scrollable and at most three quarters of its height.
 */
public final class HelpDialog {

    /**
     * The body text is a little larger than the font, like {@code <font size='+1'>} in the help texts.
     */
    private static final double BODY_SCALE = 1.15;

    private HelpDialog() {
    }

    /**
     * Shows the help text of a message key.
     *
     * @param justified True to justify the text. Swing justifies only lines that are wrapped by itself, so the line
     *                  breaks of the text are turned into spaces; a blank line ({@code <br><br>}) ends a paragraph and starts the next one.
     */
    public static void show(Component parent, String textKey, boolean justified) {
        showText(parent, I18n.t(textKey), justified);
    }

    /**
     * Shows a help text with a section added at its end, e.g. the part of a kind of document.
     *
     * @param section Paragraphs as in a help text, without its frame ({@code <html><font size='+1'>}).
     */
    public static void show(Component parent, String textKey, String section, boolean justified) {
        String text = I18n.t(textKey);
        int end = text.lastIndexOf("</font></html>");
        if (end < 0)
            throw new IllegalArgumentException("No help text: " + textKey);
        showText(parent, text.substring(0, end) + "<br><br>" + section + text.substring(end), justified);
    }

    private static void showText(Component parent, String text, boolean justified) {
        String title = I18n.t("common.help");
        if (!justified) {
            JOptionPane.showMessageDialog(parent, text, title, JOptionPane.INFORMATION_MESSAGE);
        } else {
            JEditorPane pane = new JEditorPane();
            pane.setEditable(false);
            pane.setOpaque(false);
            pane.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
            pane.setFont(UIManager.getFont("Label.font"));
            pane.setForeground(UIManager.getColor("Label.foreground"));
            // The size of the body text: a font tag would end with its paragraph. An own style sheet keeps the default
            // one, which is shared by all editor panes, unchanged.
            HTMLEditorKit kit = new HTMLEditorKit();
            StyleSheet styles = new StyleSheet();
            styles.addStyleSheet(kit.getStyleSheet());
            styles.addRule("body, p, li { font-size: " + Math.round(pane.getFont().getSize() * BODY_SCALE) + "px; }");
            kit.setStyleSheet(styles);
            pane.setEditorKit(kit);
            pane.setText(toParagraphs(text));
            SimpleAttributeSet justify = new SimpleAttributeSet();
            StyleConstants.setAlignment(justify, StyleConstants.ALIGN_JUSTIFIED);
            StyledDocument doc = (StyledDocument) pane.getDocument();
            justify(doc, doc.getDefaultRootElement(), justify);
            JScrollPane scroll = new JScrollPane(pane, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                    ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
            scroll.setBorder(BorderFactory.createEmptyBorder());
            scroll.setOpaque(false);
            scroll.getViewport().setOpaque(false);
            scroll.getVerticalScrollBar().setUnitIncrement(pane.getFontMetrics(pane.getFont()).getHeight());

            Window owner = parent == null ? null
                    : parent instanceof Window w ? w : SwingUtilities.getWindowAncestor(parent);
            JDialog dialog = new JDialog(owner, title, Dialog.ModalityType.APPLICATION_MODAL);
            JButton ok = new JButton(I18n.t("common.close"));
            ok.addActionListener(a -> dialog.dispose());
            JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 0, 0));
            buttons.setBorder(BorderFactory.createEmptyBorder(10, 0, 0, 0));
            buttons.add(ok);
            JPanel content = new JPanel(new BorderLayout());
            content.setBorder(BorderFactory.createEmptyBorder(12, 16, 12, 12));
            content.add(scroll, BorderLayout.CENTER);
            content.add(buttons, BorderLayout.SOUTH);
            dialog.setContentPane(content);
            dialog.getRootPane().setDefaultButton(ok);
            dialog.getRootPane().registerKeyboardAction(a -> dialog.dispose(),
                    KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
            dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);

            // A third of the width of the monitor and three quarters of its height; a short text gets less height.
            Rectangle screen = UI.usableScreen(owner);
            int width = screen.width / 3, height = screen.height * 3 / 4;
            dialog.setSize(width, height);
            dialog.validate();
            // The height of the text depends on the width: fix the width, then ask for the height.
            int viewWidth = scroll.getViewport().getWidth() - scroll.getVerticalScrollBar().getPreferredSize().width;
            pane.setSize(new Dimension(Math.max(viewWidth, 100), Short.MAX_VALUE));
            int extra = height - scroll.getHeight();
            dialog.setSize(width, Math.min(height, pane.getPreferredSize().height + extra + 4));
            UI.place(dialog, owner);
            pane.setCaretPosition(0);
            dialog.setVisible(true);
        }
    }

    /**
     * Makes real paragraphs of the text. A blank line ({@code <br><br>}) ends a paragraph, a line break is a space.
     * Lists are no part of a paragraph, otherwise Swing lays them out wrongly. The font tag of the body text is
     * removed, see {@link #BODY_SCALE}.
     */
    private static String toParagraphs(String text) {
        return text.replace("<font size='+1'>", "").replace("</font></html>", "</html>")
                .replace("<br><br>", "</p><p>").replace("<br>", " ")
                .replaceAll("(?i)(<[uo]l>)", "</p>$1").replaceAll("(?i)(</[uo]l>)", "$1<p>");
    }

    /**
     * Justifies the text, but not the items of lists: they inherit the alignment of the paragraph that contains the
     * list, and Swing lays out justified list items wrongly. The items stay left aligned.
     */
    private static void justify(StyledDocument doc, Element element, SimpleAttributeSet justify) {
        if (element.getParentElement() == null)
            doc.setParagraphAttributes(0, doc.getLength(), justify, false);
        if (element.getName().equals("li")) {
            SimpleAttributeSet left = new SimpleAttributeSet();
            StyleConstants.setAlignment(left, StyleConstants.ALIGN_LEFT);
            doc.setParagraphAttributes(element.getStartOffset(), element.getEndOffset() - element.getStartOffset(),
                    left, false);
            return;
        }
        for (int i = 0; i < element.getElementCount(); i++)
            justify(doc, element.getElement(i), justify);
    }
}
