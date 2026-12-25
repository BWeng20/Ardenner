package com.bw.ardenner.ui.template;

import com.bw.ardenner.Errors;
import com.bw.ardenner.I18n;
import com.bw.ardenner.mailmerge.MailMerge;
import com.bw.ardenner.template.DocumentContent;
import com.bw.ardenner.template.DocumentType;
import com.bw.ardenner.template.TextTemplate;
import com.bw.ardenner.template.model.Layout;
import com.bw.ardenner.ui.UI;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.Locale;

/**
 * A text of the layout in a large window: for long texts, e.g. the text of a form letter. Fields are inserted as in
 * the properties; below, the text is shown as it is printed with the sample values, or why it can't be.
 */
public final class TextEditDialog {

    /**
     * What the user wrote.
     *
     * @param template True if fields are filled in ("Felder einsetzen").
     */
    public record Result(String text, boolean template) {
    }

    private TextEditDialog() {
    }

    /**
     * Edits a text.
     *
     * @param title    The title of the window, e.g. the name of the element and its language.
     * @param template True if fields are filled in.
     * @param type     The kind of document, for the sample values.
     * @param language The language of the text: of the sample values, months and amounts.
     * @return What the user wrote, null if canceled.
     */
    public static Result edit(Component parent, String title, String text, boolean template, Layout layout,
                              DocumentType type, Locale language) {
        // The ancestor of a window is its owner, not the window.
        Window owner = parent instanceof Window w ? w : SwingUtilities.getWindowAncestor(parent);
        JDialog dialog = new JDialog(owner, title, JDialog.ModalityType.APPLICATION_MODAL);
        JTextArea area = new JTextArea(text, 18, 72);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setCaretPosition(0);
        JTextArea preview = new JTextArea(6, 72);
        preview.setEditable(false);
        preview.setLineWrap(true);
        preview.setWrapStyleWord(true);
        preview.setBackground(UIManager.getColor("Panel.background"));
        JLabel status = new JLabel(" ");
        JCheckBox fields = new JCheckBox(I18n.t("layoutEditor.template"), template);

        // The sample values, as in the preview of the layout editor.
        DocumentContent sample = type.sample(false, 3, language);
        MailMerge.sample(layout, sample, language);
        Color normal = status.getForeground();
        Timer update = new Timer(250, e -> {
            if (!fields.isSelected()) {
                preview.setText(area.getText());
                status.setForeground(normal);
                status.setText(I18n.t("textEdit.preview.plain"));
                return;
            }
            try {
                preview.setText(TextTemplate.parse(area.getText(), layout.fields().textFields())
                        .fill(sample.values, sample.dates, sample.amounts, language));
                status.setForeground(normal);
                status.setText(I18n.t("textEdit.preview.sample"));
            } catch (IllegalArgumentException x) {
                status.setForeground(UIManager.getColor("Component.error.focusedBorderColor") != null
                        ? UIManager.getColor("Component.error.focusedBorderColor") : Color.RED);
                status.setText(Errors.reason(x));
            }
            preview.setCaretPosition(0);
        });
        update.setRepeats(false);
        area.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                update.restart();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                update.restart();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                update.restart();
            }
        });
        fields.addActionListener(e -> update.restart());

        JButton insert = new JButton(I18n.t("template.text.insert"));
        insert.addActionListener(e -> {
            // Without it the field would be printed as it is.
            if (!fields.isSelected())
                fields.doClick(0);
            FieldMenu.create(area, layout.fields()).show(insert, 0, insert.getHeight());
        });
        JPanel tools = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 0));
        tools.add(fields);
        tools.add(insert);

        JPanel below = new JPanel(new BorderLayout(0, 4));
        below.add(status, BorderLayout.NORTH);
        below.add(new JScrollPane(preview), BorderLayout.CENTER);
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(area), below);
        split.setResizeWeight(0.75);
        split.setBorder(null);

        Result[] result = {null};
        JButton ok = new JButton(I18n.t("common.ok"));
        ok.addActionListener(e -> {
            result[0] = new Result(area.getText(), fields.isSelected());
            dialog.dispose();
        });
        JButton cancel = new JButton(I18n.t("common.cancel"));
        cancel.addActionListener(e -> dialog.dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 6, 0));
        buttons.add(ok);
        buttons.add(cancel);

        JPanel content = new JPanel(new BorderLayout(0, 8));
        content.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        content.add(tools, BorderLayout.NORTH);
        content.add(split, BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        dialog.setContentPane(content);
        dialog.getRootPane().setDefaultButton(null);
        dialog.getRootPane().registerKeyboardAction(e -> dialog.dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        // Enter is a new line in the text: Ctrl+Enter takes it.
        dialog.getRootPane().registerKeyboardAction(e -> ok.doClick(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, InputEvent.CTRL_DOWN_MASK),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        dialog.pack();
        UI.place(dialog, parent);
        update.restart();
        area.requestFocusInWindow();
        dialog.setVisible(true);
        update.stop();
        return result[0];
    }
}
