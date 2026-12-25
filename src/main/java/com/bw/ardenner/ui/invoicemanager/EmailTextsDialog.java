package com.bw.ardenner.ui.invoicemanager;

import com.bw.ardenner.I18n;
import com.bw.ardenner.invoicemanager.Business;
import com.bw.ardenner.invoicemanager.BusinessSettings;
import com.bw.ardenner.invoicemanager.EmailTexts;
import com.bw.ardenner.invoicemanager.ReminderLevel;
import com.bw.ardenner.ui.LafStyle;
import com.bw.ardenner.ui.UI;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultCaret;
import javax.swing.text.DefaultHighlighter;
import javax.swing.text.Highlighter;
import javax.swing.text.JTextComponent;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The texts of the e-mails of a business in both languages, see {@link EmailTexts}: subject and text for invoices, and
 * the text for letters. On their right are the e-mails with made-up values, and below these what is wrong with the
 * texts; nothing of it prevents saving. They are saved at once, not with the other settings.
 */
final class EmailTextsDialog extends JDialog {

    private static final Color ERROR_COLOR = new Color(0xD32F2F);
    /**
     * Behind a wrong part of a text; half transparent, for light and dark themes.
     */
    private static final Color ERROR_BACKGROUND = new Color(0x70D32F2F, true);

    private final InvoiceManagerWindow window;
    private final Business business;
    /**
     * The texts as they are edited; the fields show those of {@link #shown}.
     */
    private EmailTexts german;
    private EmailTexts english;
    /**
     * The texts as they were loaded. Only those that were changed since then are saved, see {@link #apply}.
     */
    private final EmailTexts loadedGerman;
    private final EmailTexts loadedEnglish;
    private final JComboBox<Locale> language = new JComboBox<>(ReminderLevel.LANGUAGES.toArray(new Locale[0]));
    private Locale shown = "en".equals(I18n.getLocale().getLanguage()) ? Locale.ENGLISH : Locale.GERMAN;
    private final JTextField subject = new JTextField();
    private final JTextArea text = new JTextArea(9, 50);
    private final JTextArea letterText = new JTextArea(9, 50);
    private final JTextArea preview = new JTextArea(10, 40);
    private final JTextArea findings = new JTextArea(3, 40);
    private final JTextArea letterPreview = new JTextArea(8, 40);
    private final JTextArea letterFindings = new JTextArea(3, 40);
    /**
     * True while the fields are filled.
     */
    private boolean filling;

    EmailTextsDialog(InvoiceManagerWindow window, Business business) {
        super(window, I18n.t("manager.emailTexts.title", business.name()), ModalityType.DOCUMENT_MODAL);
        this.window = window;
        this.business = business;
        loadedGerman = german = business.emailTexts(Locale.GERMAN);
        loadedEnglish = english = business.emailTexts(Locale.ENGLISH);

        language.setSelectedItem(shown);
        language.setRenderer(SettingsView.languageNames());
        language.addActionListener(e -> showLanguage((Locale) language.getSelectedItem()));
        JPanel languages = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
        languages.add(language);
        languages.add(new JLabel("  " + I18n.t("manager.emailTexts.language.help")));

        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints gc = new GridBagConstraints();
        gc.gridy = 0;
        gc.anchor = GridBagConstraints.WEST;
        gc.insets = new Insets(0, 0, 8, 12);
        form.add(new JLabel(I18n.t("manager.settings.reminder.language")), gc);
        gc.gridx = 1;
        gc.gridwidth = 2;
        form.add(languages, gc);
        row(form, 1, I18n.t("manager.emailTexts.subject"), subject, 0);
        row(form, 2, I18n.t("manager.emailTexts.text"), area(text), 1);
        row(form, 3, "", fields(EmailTexts.INVOICE_FIELDS.keySet()), 0);
        preview(form, 1, 3, preview, findings);
        row(form, 4, I18n.t("manager.emailTexts.letterText"), area(letterText), 1);
        row(form, 5, "", fields(EmailTexts.LETTER_FIELDS.keySet()), 0);
        preview(form, 4, 2, letterPreview, letterFindings);

        JButton save = new JButton(I18n.t("common.save"));
        save.addActionListener(e -> save());
        JButton cancel = new JButton(I18n.t("common.cancel"));
        cancel.addActionListener(e -> cancel());
        getRootPane().setDefaultButton(save);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 6, 0));
        buttons.add(cancel);
        buttons.add(save);

        JPanel content = new JPanel(new BorderLayout(0, 10));
        content.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));
        content.add(form, BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        setContentPane(content);

        DocumentListener update = new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                update();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                update();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                update();
            }
        };
        for (JTextComponent t : new JTextComponent[]{subject, text, letterText})
            t.getDocument().addDocumentListener(update);
        fill();

        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                cancel();
            }
        });
        getRootPane().registerKeyboardAction(e -> cancel(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        pack();
        setMinimumSize(getSize());
        UI.place(this, window);
    }

    private static JScrollPane area(JTextArea area) {
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        return new JScrollPane(area);
    }

    /**
     * @param grow The share of the height the field gets when the dialog is made larger.
     */
    private static void row(JPanel form, int row, String caption, JComponent field, int grow) {
        GridBagConstraints gc = new GridBagConstraints();
        gc.gridx = 0;
        gc.gridy = row;
        // The caption of a text area is at its first line.
        boolean area = field instanceof JScrollPane;
        gc.anchor = area ? GridBagConstraints.NORTHWEST : GridBagConstraints.WEST;
        gc.insets = new Insets(area ? 6 : 3, 0, 3, 12);
        form.add(new JLabel(caption), gc);
        gc.gridx = 1;
        gc.anchor = GridBagConstraints.NORTHWEST;
        gc.fill = GridBagConstraints.BOTH;
        gc.weightx = 1;
        gc.weighty = grow;
        gc.insets = new Insets(3, 0, 3, 0);
        form.add(field, gc);
    }

    /**
     * Puts the preview of an e-mail on the right of its texts.
     *
     * @param row  The first row of the texts.
     * @param rows The number of their rows.
     */
    private static void preview(JPanel form, int row, int rows, JTextArea preview, JTextArea findings) {
        for (JTextArea area : List.of(preview, findings)) {
            area.setEditable(false);
            // Else each change of the text would scroll to its end.
            ((DefaultCaret) area.getCaret()).setUpdatePolicy(DefaultCaret.NEVER_UPDATE);
        }
        findings.setOpaque(false);
        JScrollPane findingsScroll = area(findings);
        findingsScroll.setBorder(BorderFactory.createEmptyBorder());
        findingsScroll.setOpaque(false);
        findingsScroll.getViewport().setOpaque(false);
        JPanel panel = new JPanel(new BorderLayout(0, 4));
        panel.add(new JLabel(I18n.t("manager.emailTexts.preview")), BorderLayout.NORTH);
        panel.add(area(preview), BorderLayout.CENTER);
        panel.add(findingsScroll, BorderLayout.SOUTH);
        GridBagConstraints gc = new GridBagConstraints();
        gc.gridx = 2;
        gc.gridy = row;
        gc.gridheight = rows;
        gc.weightx = 1;
        gc.fill = GridBagConstraints.BOTH;
        gc.insets = new Insets(3, 16, 3, 0);
        form.add(panel, gc);
    }

    /**
     * The fields a text may contain.
     */
    private static JLabel fields(Set<String> names) {
        JLabel label = new JLabel("<html>" + I18n.t("manager.emailTexts.fields",
                "{" + String.join("}, {", names) + "}").replace(" {sender},", "<br>{sender},") + "<br>"
                + I18n.t("manager.emailTexts.optional", "{sender.phone}",
                names.contains("dueDate") ? "{dueDate:dd.MM.yyyy}" : "{date:dd.MM.yyyy}") + "</html>");
        label.setToolTipText(I18n.t("template.text.insert.tip"));
        LafStyle.font(label, "Label.font", Font.PLAIN, 0.9f);
        return label;
    }

    /**
     * Shows the texts of another language.
     */
    private void showLanguage(Locale language) {
        if (language == null || language.equals(shown))
            return;
        shown = language;
        fill();
    }

    private void fill() {
        EmailTexts t = shown.equals(Locale.ENGLISH) ? english : german;
        filling = true;
        subject.setText(t.subject());
        text.setText(t.text());
        text.setCaretPosition(0);
        letterText.setText(t.letterText());
        letterText.setCaretPosition(0);
        filling = false;
        update();
    }

    /**
     * Takes the fields into the texts of the language that is shown, and shows the e-mails with made-up values and what
     * is wrong with their texts.
     */
    private void update() {
        if (filling)
            return;
        boolean isEnglish = shown.equals(Locale.ENGLISH);
        EmailTexts texts = new EmailTexts(subject.getText(), text.getText(), letterText.getText());
        if (isEnglish)
            english = texts;
        else
            german = texts;
        EmailTexts other = isEnglish ? german : english;
        String otherLanguage = (isEnglish ? Locale.GERMAN : Locale.ENGLISH).getDisplayLanguage(I18n.getLocale());
        EmailTexts example = texts.example(business.name(), shown);
        show(preview, findings, I18n.t("manager.emailTexts.preview.subject", example.subject()) + "\n\n"
                + example.text(), texts.checkInvoice(), other.checkInvoice().size(), otherLanguage);
        show(letterPreview, letterFindings, example.letterText(), texts.checkLetter(), other.checkLetter().size(),
                otherLanguage);
    }

    /**
     * @param others        The number of findings in the texts of the language that isn't shown.
     * @param otherLanguage The name of that language.
     */
    private static void show(JTextArea preview, JTextArea area, String text, List<EmailTexts.Finding> findings,
                             int others, String otherLanguage) {
        preview.setText(text);
        List<String> lines = new ArrayList<>();
        Highlighter.HighlightPainter painter = new DefaultHighlighter.DefaultHighlightPainter(ERROR_BACKGROUND);
        for (EmailTexts.Finding f : findings) {
            lines.add(f.message());
            if (f.part() == null)
                continue;
            for (int i = text.indexOf(f.part()); i >= 0; i = text.indexOf(f.part(), i + f.part().length()))
                try {
                    preview.getHighlighter().addHighlight(i, i + f.part().length(), painter);
                } catch (BadLocationException e) {
                    // Only without the mark.
                }
        }
        if (others > 0)
            lines.add(I18n.t("manager.emailTexts.preview.other", otherLanguage, others));
        area.setText(lines.isEmpty() ? I18n.t("manager.emailTexts.preview.ok") : String.join("\n", lines));
        area.setForeground(lines.isEmpty() ? UIManager.getColor("Label.disabledForeground") : ERROR_COLOR);
    }

    /**
     * Puts the texts that were changed here into the draft (not saved). The others stay as they are in it: another
     * program may have changed them meanwhile.
     */
    void apply(BusinessSettings draft) {
        draft.emailGerman = EmailTexts.merge(loadedGerman, german, draft.emailGerman);
        draft.emailEnglish = EmailTexts.merge(loadedEnglish, english, draft.emailEnglish);
    }

    private void save() {
        if (window.saveEmailTexts(this))
            dispose();
    }

    private void cancel() {
        if ((german.equals(loadedGerman) && english.equals(loadedEnglish))
                || JOptionPane.showConfirmDialog(this, I18n.t("party.discard"), getTitle(), JOptionPane.YES_NO_OPTION,
                JOptionPane.QUESTION_MESSAGE) == JOptionPane.YES_OPTION)
            dispose();
    }
}
