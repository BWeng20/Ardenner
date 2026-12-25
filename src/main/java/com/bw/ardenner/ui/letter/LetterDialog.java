package com.bw.ardenner.ui.letter;

import com.bw.ardenner.DocumentTypes;
import com.bw.ardenner.Errors;
import com.bw.ardenner.FileState;
import com.bw.ardenner.I18n;
import com.bw.ardenner.Log;
import com.bw.ardenner.PdfStandardProfile;
import com.bw.ardenner.Preferences;
import com.bw.ardenner.invoice.Party;
import com.bw.ardenner.invoice.Role;
import com.bw.ardenner.invoicemanager.Business;
import com.bw.ardenner.invoicemanager.Ledger;
import com.bw.ardenner.letter.LetterData;
import com.bw.ardenner.letter.LetterDocument;
import com.bw.ardenner.letter.LetterRenderer;
import com.bw.ardenner.template.BlankTemplate;
import com.bw.ardenner.template.Problem;
import com.bw.ardenner.template.TemplateEngine;
import com.bw.ardenner.template.TemplateFile;
import com.bw.ardenner.template.model.Layout;
import com.bw.ardenner.ui.UI;
import com.bw.ardenner.ui.WrappedText;
import com.bw.ardenner.ui.UnsavedWork;
import com.bw.ardenner.ui.wizard.WizardHost;
import com.bw.ardenner.ui.invoice.BusinessChooser;
import com.bw.ardenner.ui.invoice.DateField;
import com.bw.ardenner.ui.invoice.FormPanel;
import com.bw.ardenner.ui.invoice.LinesField;
import com.bw.ardenner.ui.invoice.PagesView;
import com.bw.ardenner.ui.invoice.PartyChooser;
import com.bw.ardenner.ui.invoice.PartyPanel;
import com.bw.ardenner.ui.invoice.TemplateStep;
import com.bw.ardenner.ui.template.FieldMenu;
import com.bw.ardenner.ui.template.LayoutEditorDialog;
import com.bw.ardenner.ui.template.TemplateFiles;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.JTextComponent;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Writes a letter on a letter template: on the left the template, sender, recipient and the text, on the right the
 * pages as they are printed, made again a moment after each change. "Finish" hands the PDF to the main window, where
 * it is saved. A letter the Invoice Manager stored can be changed again, see {@link #edit}.<br>
 * The window is not modal: the main window can be used beside it.
 */
final class LetterDialog extends JDialog implements UnsavedWork {

    /**
     * The salutation of a new letter: it follows the recipient and the language.
     */
    private static final String GREETING = "{recipient.greeting}";

    private static final Locale[] LANGUAGES = {Locale.GERMAN, Locale.ENGLISH};

    private final WizardHost host;
    /**
     * The letter. The party panels write into its sender and recipient, the other fields are read by {@link #collect}.
     */
    private final LetterData data = new LetterData();
    /**
     * The letter in each language it was started with, by language, e.g. a payment reminder: when the language is
     * switched, a subject or text that wasn't changed becomes the one of the new language. Empty for other letters.
     */
    private final Map<String, LetterData> versions = new HashMap<>();
    /**
     * What the letter belongs to. The host gets it back with the letter; it isn't asked again for the business.
     */
    private final LetterContext context;

    // The width of the combo and of the sender line doesn't set the width of the form: a long name is cut.
    private final JComboBox<Path> templates = new JComboBox<>() {
        @Override
        public Dimension getPreferredSize() {
            Dimension d = super.getPreferredSize();
            d.width = Math.min(d.width, 10);
            return d;
        }
    };
    private final JComboBox<Locale> language = new JComboBox<>(LANGUAGES);
    private final JButton edit = new JButton(I18n.t("letter.template.edit"));
    /**
     * Chooses the business sender and recipient come from if the host has none (Ardenner), else null. A letter needs
     * no business: "no business" can be chosen.
     */
    private final BusinessChooser businessChooser;
    private final PartyChooser senderChooser;
    private final WrappedText senderSummary = summaryLabel();
    private final PartyChooser recipientChooser;
    private final WrappedText recipientSummary = summaryLabel();
    private final DateField date = new DateField(I18n.getLocale());
    private final JTextField yourReference = new JTextField(10);
    private final JTextField ourReference = new JTextField(10);
    private final JTextField subject = new JTextField(30);
    private final JTextField salutation = new JTextField(30);
    private final JTextArea body = new JTextArea(8, 30);
    private final JTextField closing = new JTextField(30);
    private final LinesField signer = new LinesField(30);
    /**
     * The text the "Insert field" button writes into: the last of subject, salutation, text, closing and signer that had the
     * focus.
     */
    private JTextComponent fieldTarget = body;
    private final PdfStandardProfile profile;

    private final PagesView pages = new PagesView();
    private final JPanel findings = new JPanel();
    private final JButton finish = new JButton(I18n.t("letter.finish"));

    /**
     * The template file and what it contains, null if none could be opened.
     */
    private Path templateFile;
    private TemplateFile.Template opened;
    /**
     * The template file as it was read.
     */
    private FileState openedState;
    /**
     * The letter as it was before the user changed it.
     */
    private byte[] unchanged;
    /**
     * True while the finished letter is made: it isn't stored yet.
     */
    private boolean finishing;

    private final Timer previewTimer = new Timer(400, e -> renderPreview());
    private int generation;
    /**
     * True while the fields are set from the data: that is no change of the user.
     */
    private boolean filling;
    /**
     * The language of the recipient when it was last looked at, see {@link #followRecipientLanguage()}.
     */
    private String recipientLanguage;

    private LetterDialog(WizardHost host, LetterContext context, PdfStandardProfile profile) {
        super(host.window(), I18n.t("wizard.letter.title"), ModalityType.MODELESS);
        this.host = host;
        this.context = context;
        this.profile = profile;
        previewTimer.setRepeats(false);
        Preferences prefs = Preferences.getInstance();
        String lang = prefs.getString(Preferences.USER_PREF_LETTER_LANGUAGE, I18n.getLocale().getLanguage());
        data.language = "en".equals(lang) ? "en" : "de";
        data.date = LocalDate.now();
        data.salutation = GREETING;
        data.closing = I18n.t(printed(), "letter.default.closing");
        // The sender of the last letters: the first identity of the business.
        businessChooser = context.business() == null ? new BusinessChooser(true) : null;
        if (businessChooser != null)
            businessChooser.optional();
        Business business = business();
        List<Party> sellers = PartyChooser.identities(business);
        if (!sellers.isEmpty())
            data.sender.copyFrom(sellers.get(0));
        data.signer = data.sender.contactName();

        senderChooser = new PartyChooser(Role.SELLER, business, data.sender, () -> {
            updateSender();
            changed();
        });
        // The sender is only shown here, so there are no changes to take over into the business.
        senderChooser.displayOnly();
        recipientChooser = new PartyChooser(Role.BUYER, business, data.recipient, () -> {
            updateRecipient();
            followRecipientLanguage();
            changed();
        });
        // As the sender: chosen from the contacts, shown in a line.
        recipientChooser.displayOnly();
        if (businessChooser != null)
            businessChooser.setOnChange(this::businessChanged);

        JPanel content = new JPanel(new BorderLayout(10, 10));
        content.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        JComponent formContent = createForm();
        JScrollPane form = new JScrollPane(formContent, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER) {
            @Override
            public Dimension getPreferredSize() {
                return new Dimension(Math.max(560, formContent.getPreferredSize().width + getInsets().left
                        + getVerticalScrollBar().getPreferredSize().width + getInsets().right), 600);
            }
        };
        form.getVerticalScrollBar().setUnitIncrement(16);
        content.add(form, BorderLayout.WEST);
        content.add(createPreview(), BorderLayout.CENTER);
        content.add(createButtons(), BorderLayout.SOUTH);
        setContentPane(content);

        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                close();
            }

            @Override
            public void windowActivated(WindowEvent e) {
                followTemplate();
            }
        });
        getRootPane().registerKeyboardAction(e -> close(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        setSize(1280, 860);
        setMinimumSize(new Dimension(900, 500));

        fillFields();
        updateSender();
        updateRecipient();
        String last = prefs.getString(Preferences.USER_PREF_LETTER_TEMPLATE, null);
        Path start = last != null && Files.isRegularFile(Path.of(last)) ? Path.of(last) : BlankTemplate.file(DocumentTypes.LETTER);
        fillTemplates(start);
        selectTemplate(start);
        setUnchanged();
    }

    /**
     * The letter as it is now is what the dialog starts with: the user has written nothing that could be lost.
     */
    private void setUnchanged() {
        collect();
        unchanged = data.toJson();
    }

    /**
     * Asks before a letter the user has changed is lost.
     */
    @Override
    public boolean mayClose() {
        return !finishing && !isChanged() || JOptionPane.showConfirmDialog(this, I18n.t("letter.discard"), getTitle(),
                JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) == JOptionPane.YES_OPTION;
    }

    private boolean isChanged() {
        collect();
        try {
            return !Arrays.equals(data.toJson(), unchanged);
        } catch (RuntimeException e) {
            // The user has to be able to close the window in any case.
            Log.exception(e);
            return true;
        }
    }

    private void close() {
        if (mayClose())
            dispose();
    }

    /**
     * Opens the dialog beside the main window.
     */
    static void show(WizardHost host, PdfStandardProfile profile) {
        show(host, null, null, null, profile);
    }

    /**
     * Opens the dialog beside the main window with a letter that is written already in part, e.g. a payment reminder.
     *
     * @param start    The values to start with; those that are null keep the defaults (e.g. salutation and closing).
     *                 Its language is the printed one.
     * @param other    The letter in the other language, null if there is none; see {@link #versions}.
     * @param reminder The payment reminder the letter is, null for any other letter.
     */
    static void show(WizardHost host, LetterData start, LetterData other, Ledger.Reminder reminder,
                     PdfStandardProfile profile) {
        LetterDialog dialog = new LetterDialog(host, new LetterContext(host.business(), reminder, null, null), profile);
        if (start != null)
            dialog.start(start, other);
        UI.place(dialog, dialog.getOwner());
        dialog.setVisible(true);
    }

    /**
     * Brings the dialog to the front in which the payment reminder of an invoice is being written.
     *
     * @return False if there is none.
     */
    static boolean showReminder(Business business, String invoice) {
        for (Window w : Window.getWindows())
            if (w instanceof LetterDialog d && d.isVisible() && d.context.reminder() != null
                    && d.context.reminder().invoice().equals(invoice)
                    && d.context.business().folder().equals(business.folder())) {
                d.toFront();
                d.requestFocus();
                return true;
            }
        return false;
    }

    /**
     * Opens the dialog beside the main window to change a stored letter.
     */
    static void edit(WizardHost host, LetterData letter, LetterContext context, PdfStandardProfile profile) {
        LetterDialog dialog = new LetterDialog(host, context, profile);
        UI.place(dialog, dialog.getOwner());
        dialog.setVisible(true);
        // Shown first: a message about a missing template belongs to it.
        dialog.load(letter);
    }

    private void start(LetterData start, LetterData other) {
        if (other != null && start.language != null && other.language != null) {
            versions.put(start.language, start);
            versions.put(other.language, other);
        }
        // The language first: a closing that isn't given is the default of it.
        if (start.language != null && !start.language.equals(data.language)) {
            data.language = "en".equals(start.language) ? "en" : "de";
            data.closing = I18n.t(printed(), "letter.default.closing");
        }
        if (start.sender.fullName() != null)
            data.sender.copyFrom(start.sender);
        if (start.recipient.fullName() != null)
            data.recipient.copyFrom(start.recipient);
        // The letter keeps its language, also if the recipient has another one.
        recipientLanguage = data.recipient.language;
        if (start.date != null)
            data.date = start.date;
        if (start.yourReference != null)
            data.yourReference = start.yourReference;
        if (start.ourReference != null)
            data.ourReference = start.ourReference;
        if (start.subject != null)
            data.subject = start.subject;
        if (start.salutation != null)
            data.salutation = start.salutation;
        if (start.body != null)
            data.body = start.body;
        if (start.closing != null)
            data.closing = start.closing;
        if (start.signer != null)
            data.signer = start.signer;
        else if (start.sender.fullName() != null)
            data.signer = data.sender.contactName();
        fillFields();
        senderChooser.selectMatching();
        recipientChooser.selectMatching();
        updateSender();
        updateRecipient();
        renderPreview();
        setUnchanged();
    }

    /**
     * The line of a party with the button that edits it.
     */
    private JPanel withEdit(WrappedText summary, Role role) {
        JButton edit = new JButton(I18n.t("letter.party.edit"));
        edit.setToolTipText(I18n.t("letter.party.edit.tip." + role.name().toLowerCase()));
        edit.addActionListener(e -> editParty(role));
        JPanel row = new JPanel(new BorderLayout(6, 0));
        row.setOpaque(false);
        row.add(summary, BorderLayout.CENTER);
        // At the top, not as high as a hint of several lines.
        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        top.add(edit, BorderLayout.NORTH);
        row.add(top, BorderLayout.EAST);
        return row;
    }

    /**
     * Edits sender or recipient in a dialog, with the fields of the invoice wizard. The values belong to this letter
     * only, the business is not changed (a letter can be written without one) unless the user saves them with the
     * chooser.
     */
    private void editParty(Role role) {
        boolean sender = role == Role.SELLER;
        Party target = sender ? data.sender : data.recipient;
        Party copy = target.copy();
        PartyPanel panel = new PartyPanel(sender, null, null);
        panel.setParty(copy);
        JScrollPane scroll = new JScrollPane(panel);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        if (JOptionPane.showConfirmDialog(this, scroll, I18n.t(sender ? "letter.sender" : "letter.recipient"),
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION)
            return;
        target.copyFrom(copy);
        if (sender) {
            senderChooser.selectMatching();
            updateSender();
        } else {
            recipientChooser.selectMatching();
            updateRecipient();
            followRecipientLanguage();
        }
        changed();
    }

    /**
     * The text of a party or the hint how to get one: it wraps at the width of the form and doesn't set it.
     */
    private static WrappedText summaryLabel() {
        WrappedText area = new WrappedText("") {
            @Override
            public Dimension getPreferredSize() {
                // As high as the text needs at the width it has, as wide as nothing: the form decides the width.
                Dimension d = super.getPreferredSize();
                d.width = 10;
                return d;
            }
        };
        area.setFocusable(false);
        return area;
    }

    private Locale printed() {
        return "en".equals(data.language) ? Locale.ENGLISH : Locale.GERMAN;
    }

    // ---------------------------------------------------------------------------------------------- form

    private JComponent createForm() {
        FormColumn column = new FormColumn();

        FormPanel top = new FormPanel(false);
        // First the business: sender and recipients come from it.
        if (businessChooser != null)
            top.row(I18n.t("party.business"), businessChooser);
        top.section(I18n.t("letter.templateSection"));
        templates.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected,
                                                          boolean hasFocus) {
                Path p = (Path) value;
                String text = p == null ? "" : BlankTemplate.isBlank(DocumentTypes.LETTER, p) ? I18n.t("letter.template.blank")
                        : p.getFileName().toString();
                Component c = super.getListCellRendererComponent(list, text, index, isSelected, hasFocus);
                if (p != null && !BlankTemplate.isBlank(DocumentTypes.LETTER, p))
                    ((JComponent) c).setToolTipText(p.toString());
                return c;
            }
        });
        templates.addActionListener(e -> {
            if (!filling && templates.getSelectedItem() instanceof Path p && !p.equals(templateFile))
                selectTemplate(p);
        });
        JButton choose = new JButton(I18n.t("letter.template.choose"));
        choose.addActionListener(e -> {
            Path file = TemplateFiles.choose(this);
            if (file != null)
                selectTemplate(file);
        });
        edit.setToolTipText(I18n.t("letter.template.edit.tip"));
        edit.addActionListener(e -> editTemplate());
        // Until a template is open, see selectTemplate.
        edit.setEnabled(false);
        finish.setEnabled(false);
        JButton create = new JButton(I18n.t("letter.template.new"));
        create.setToolTipText(I18n.t("letter.template.new.tip"));
        create.addActionListener(e -> {
            Path file = LayoutEditorDialog.create(this, DocumentTypes.LETTER, businessTemplates());
            if (file != null)
                selectTemplate(file);
        });
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 0));
        buttons.add(choose);
        buttons.add(edit);
        buttons.add(create);
        top.row(I18n.t("letter.template"), templates);
        top.row("", buttons);
        language.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected,
                                                          boolean hasFocus) {
                return super.getListCellRendererComponent(list,
                        ((Locale) value).getDisplayLanguage(I18n.getLocale()), index, isSelected, hasFocus);
            }
        });
        language.setToolTipText(I18n.t("letter.language.tip"));
        language.addActionListener(e -> {
            if (!filling)
                languageChanged();
        });
        top.compactRow(I18n.t("letter.language"), language);

        top.section(I18n.t("letter.sender"));
        top.row(I18n.t("party.fromBusiness"), senderChooser);
        top.row("", withEdit(senderSummary, Role.SELLER));
        top.section(I18n.t("letter.recipient"));
        top.row(I18n.t("party.fromBusiness"), recipientChooser);
        top.row("", withEdit(recipientSummary, Role.BUYER));

        FormPanel letter = new FormPanel(false);
        letter.section(I18n.t("letter.letter"));
        letter.pairRow(I18n.t("letter.yourReference"), yourReference, I18n.t("letter.ourReference"), ourReference,
                false);
        letter.compactRow(I18n.t("letter.date"), date);
        letter.row(I18n.t("letter.subject"), subject);
        letter.row(I18n.t("letter.salutation"), salutation);
        body.setLineWrap(true);
        body.setWrapStyleWord(true);
        JScrollPane bodyScroll = new JScrollPane(body) {
            @Override
            public Dimension getPreferredSize() {
                // Asked at layout time (real font); the width is set by the other fields.
                return new Dimension(300, body.getPreferredScrollableViewportSize().height);
            }
        };
        // The text takes the height that is left in a high window.
        letter.growingRow(I18n.t("letter.body"), bodyScroll);
        JButton insert = new JButton(I18n.t("template.text.insert"));
        insert.setToolTipText(I18n.t("letter.insert.tip"));
        insert.addActionListener(e -> FieldMenu.create(fieldTarget, DocumentTypes.LETTER.fields())
                .show(insert, 0, insert.getHeight()));
        JPanel insertRow = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
        insertRow.add(insert);
        letter.row("", insertRow);
        letter.row(I18n.t("letter.closing"), closing);
        letter.row(I18n.t("letter.signer"), signer);
        // One column of captions for all blocks, and no borders between them.
        FormPanel[] forms = {top, letter};
        FormPanel.alignCaptions(forms);
        for (FormPanel f : forms)
            f.setBorder(BorderFactory.createEmptyBorder(0, 10, 0, 10));
        column.setBorder(BorderFactory.createEmptyBorder(0, 0, 10, 0));
        column.addBlock(top, false);
        column.addBlock(letter, true);

        for (JTextComponent t : List.of(yourReference, ourReference, subject, salutation, body, closing, signer.area()))
            t.getDocument().addDocumentListener(new DocumentListener() {
                @Override
                public void insertUpdate(DocumentEvent e) {
                    changed();
                }

                @Override
                public void removeUpdate(DocumentEvent e) {
                    changed();
                }

                @Override
                public void changedUpdate(DocumentEvent e) {
                    changed();
                }
            });
        for (JTextComponent t : List.of(subject, salutation, body, closing, signer.area()))
            t.addFocusListener(new FocusAdapter() {
                @Override
                public void focusGained(FocusEvent e) {
                    fieldTarget = t;
                }
            });
        date.addChangeListener(this::changed);
        return column;
    }

    /**
     * The blocks of the form below each other. The block that grows takes the height that is left if the view is
     * higher than the blocks need, otherwise the view scrolls.
     */
    private static final class FormColumn extends JPanel implements Scrollable {
        private int row;

        FormColumn() {
            super(new GridBagLayout());
        }

        void addBlock(JComponent block, boolean grows) {
            GridBagConstraints gc = new GridBagConstraints();
            gc.gridx = 0;
            gc.gridy = row++;
            gc.weightx = 1;
            gc.weighty = grows ? 1 : 0;
            gc.fill = grows ? GridBagConstraints.BOTH : GridBagConstraints.HORIZONTAL;
            gc.anchor = GridBagConstraints.NORTH;
            add(block, gc);
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
            return 16;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
            return Math.max(16, visibleRect.height - 16);
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return getParent() instanceof JViewport viewport && viewport.getHeight() > getPreferredSize().height;
        }
    }

    private JComponent createPreview() {
        JPanel panel = new JPanel(new BorderLayout(0, 6));
        pages.setShowPageSize(true);
        JScrollPane scroll = new JScrollPane(pages);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        panel.add(scroll, BorderLayout.CENTER);
        findings.setLayout(new BoxLayout(findings, BoxLayout.Y_AXIS));
        panel.add(findings, BorderLayout.SOUTH);
        return panel;
    }

    private JComponent createButtons() {
        finish.setToolTipText(I18n.t("letter.finish.tip"));
        finish.addActionListener(e -> finishLetter());
        JButton close = new JButton(I18n.t("common.close"));
        close.addActionListener(e -> close());
        JPanel right = new JPanel(new FlowLayout(FlowLayout.TRAILING, 8, 0));
        right.add(finish);
        right.add(close);
        JPanel row = new JPanel(new BorderLayout());
        row.add(right, BorderLayout.EAST);
        getRootPane().setDefaultButton(null);
        return row;
    }

    /**
     * Another business, or none: the sender is its first identity (unless it is one of them already), without a
     * business there is none. The recipients come from the business, the recipient stays.
     */
    private void businessChanged() {
        Business business = businessChooser.business();
        senderChooser.setBusiness(business);
        recipientChooser.setBusiness(business);
        List<Party> identities = PartyChooser.identities(business);
        boolean known = identities.stream().anyMatch(p -> p.sameIdentity(data.sender));
        if (!known) {
            String before = data.sender.contactName();
            data.sender.copyFrom(identities.isEmpty() ? new Party() : identities.get(0));
            senderChooser.selectMatching();
            // The signer follows the sender unless the user typed another one.
            String typed = signer.area().getText().trim();
            if (typed.isEmpty() || typed.equals(before == null ? "" : before.trim())) {
                filling = true;
                signer.area().setText(nonNull(data.sender.contactName()));
                filling = false;
            }
            updateSender();
        }
        fillTemplates(templateFile);
        changed();
    }

    /**
     * Shows the sender of the letter below its preset, or how to make one.
     */
    private void updateSender() {
        Party s = data.sender;
        String text = summary(s);
        if (text == null) {
            senderSummary.setText(I18n.t("letter.sender.none"));
            senderSummary.setToolTipText(null);
            return;
        }
        senderSummary.setText(text);
        senderSummary.setToolTipText(text);
        if (!filling && (data.signer == null || data.signer.isBlank()) && s.contactName() != null) {
            filling = true;
            signer.area().setText(s.contactName());
            filling = false;
        }
    }

    /**
     * Switches the letter to the language of the recipient, if the recipient has one and it changed: another recipient
     * was chosen or its language was edited. A language the user chose stays while the recipient's one stays.
     */
    private void followRecipientLanguage() {
        String wanted = data.recipient.language;
        boolean changed = !Objects.equals(wanted, recipientLanguage);
        recipientLanguage = wanted;
        Locale l = data.recipient.locale();
        if (!changed || l == null || l.equals(language.getSelectedItem()))
            return;
        filling = true;
        language.setSelectedItem(l);
        filling = false;
        languageChanged();
    }

    /**
     * Shows the recipient of the letter below its preset, or how to make one.
     */
    private void updateRecipient() {
        String text = summary(data.recipient);
        recipientSummary.setText(text == null ? I18n.t("letter.recipient.none") : text);
        recipientSummary.setToolTipText(text);
    }

    /**
     * @return Name, street, postcode and city of a party in one line, null if it has no name.
     */
    private static String summary(Party p) {
        if (p.fullName() == null)
            return null;
        List<String> parts = new ArrayList<>();
        for (String v : new String[]{p.fullName(), p.street, ((p.zip == null ? "" : p.zip) + " " + (p.city == null ? "" : p.city)).trim()})
            if (v != null && !v.isBlank())
                parts.add(v.trim());
        return String.join(", ", parts);
    }

    /**
     * Shows the values of the letter in the fields.
     */
    private void fillFields() {
        filling = true;
        try {
            language.setSelectedItem(printed());
            date.setDate(data.date);
            yourReference.setText(nonNull(data.yourReference));
            ourReference.setText(nonNull(data.ourReference));
            subject.setText(nonNull(data.subject));
            salutation.setText(nonNull(data.salutation));
            body.setText(nonNull(data.body));
            body.setCaretPosition(0);
            closing.setText(nonNull(data.closing));
            signer.area().setText(nonNull(data.signer));
        } finally {
            filling = false;
        }
    }

    private static String nonNull(String s) {
        return s == null ? "" : s;
    }

    /**
     * Reads the fields into the letter. The parties are already there.
     */
    private void collect() {
        data.date = date.getDate();
        data.yourReference = yourReference.getText();
        data.ourReference = ourReference.getText();
        data.subject = subject.getText();
        data.salutation = salutation.getText();
        data.body = body.getText();
        data.closing = closing.getText();
        data.signer = signer.area().getText();
        data.language = ((Locale) language.getSelectedItem()).getLanguage();
    }

    /**
     * A salutation or closing that is still the default of the other language becomes the one of the new language; so do
     * a subject and text that are still those the letter was started with, see {@link #versions}.
     */
    private void languageChanged() {
        Locale before = printed();
        collect();
        Locale now = printed();
        filling = true;
        if (I18n.t(before, "letter.default.salutation").equals(salutation.getText()))
            salutation.setText(I18n.t(now, "letter.default.salutation"));
        if (I18n.t(before, "letter.default.closing").equals(closing.getText()))
            closing.setText(I18n.t(now, "letter.default.closing"));
        LetterData was = versions.get(before.getLanguage());
        LetterData next = versions.get(now.getLanguage());
        if (was != null && next != null) {
            if (nonNull(was.subject).equals(subject.getText()))
                subject.setText(nonNull(next.subject));
            if (nonNull(was.body).equals(body.getText())) {
                body.setText(nonNull(next.body));
                body.setCaretPosition(0);
            }
        }
        filling = false;
        changed();
    }

    private void changed() {
        if (!filling)
            previewTimer.restart();
    }

    // ---------------------------------------------------------------------------------------------- template

    /**
     * The business of the letter, null if it has none.
     */
    private Business business() {
        return businessChooser == null ? context.business() : businessChooser.business();
    }

    /**
     * The template folder of the business of the letter, null if it has none.
     */
    private Path businessTemplates() {
        Business business = business();
        return business == null ? null : business.templatesFolder();
    }

    /**
     * Fills the list of templates: the empty page, the letter templates of the business, the last letter templates,
     * the template of the letter.
     */
    private void fillTemplates(Path current) {
        filling = true;
        try {
            DefaultComboBoxModel<Path> model = new DefaultComboBoxModel<>();
            model.addElement(BlankTemplate.file(DocumentTypes.LETTER));
            for (Path p : TemplateFiles.ofBusiness(this, business(), DocumentTypes.LETTER))
                model.addElement(p);
            for (String path : Preferences.getInstance().getRecentTemplates(DocumentTypes.LETTER)) {
                Path p = Path.of(path).toAbsolutePath();
                if (model.getIndexOf(p) >= 0)
                    continue;
                // One that isn't there stays among the last ones: its drive may only not be connected.
                if (Files.isRegularFile(p) && TemplateFile.isFor(p, LetterDocument.ID))
                    model.addElement(p);
            }
            if (current != null && model.getIndexOf(current) < 0)
                model.addElement(current);
            templates.setModel(model);
            templates.setSelectedItem(current);
        } finally {
            filling = false;
        }
    }

    /**
     * Opens a template for the letter. A template that can't be used (no template, a template of an invoice, a wrong
     * password) is not taken: the one before stays.
     */
    private void selectTemplate(Path file) {
        TemplateFile.Template t;
        FileState state = null;
        try {
            if (BlankTemplate.isBlank(DocumentTypes.LETTER, file))
                BlankTemplate.create(DocumentTypes.LETTER);
            // First: a change that comes after this is noticed.
            state = FileState.of(file);
            t = TemplateFiles.open(this, file);
        } catch (TemplateFile.NotATemplateException e) {
            if (JOptionPane.showConfirmDialog(this, I18n.t("template.notTemplate.create", file.getFileName()),
                    getTitle(), JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) == JOptionPane.YES_OPTION) {
                Path created = LayoutEditorDialog.create(this, file, DocumentTypes.LETTER, businessTemplates());
                if (created != null)
                    selectTemplate(created);
                return;
            }
            t = null;
        } catch (Exception e) {
            Log.exception(e);
            JOptionPane.showMessageDialog(this, I18n.t("layoutEditor.openFailed", Errors.reason(e)), getTitle(),
                    JOptionPane.ERROR_MESSAGE);
            t = null;
        }
        if (t != null && !LetterDocument.ID.equals(t.layout().document)) {
            JOptionPane.showMessageDialog(this, I18n.t("letter.invoiceTemplate", file.getFileName()), getTitle(),
                    JOptionPane.WARNING_MESSAGE);
            t = null;
        }
        if (t == null) {
            // The list shows the template that is used.
            fillTemplates(templateFile);
            if (opened == null)
                pages.setMessage(I18n.t("letter.noTemplate"));
            return;
        }
        templateFile = file.toAbsolutePath();
        opened = t;
        openedState = state;
        edit.setEnabled(true);
        finish.setEnabled(!finishing);
        if (!BlankTemplate.isBlank(DocumentTypes.LETTER, templateFile))
            Preferences.getInstance().addRecentTemplate(DocumentTypes.LETTER, templateFile.toString());
        fillTemplates(templateFile);
        renderPreview();
    }

    /**
     * Reads the template again if it was changed, e.g. in the main window beside the letter: the letter is printed as
     * the preview shows it.
     */
    private void followTemplate() {
        if (templateFile == null || openedState == null || !Files.isRegularFile(templateFile))
            return;
        try {
            if (!openedState.isChanged())
                return;
        } catch (IOException e) {
            // Looked at again the next time.
            Log.debug("Template %s: %s", templateFile, e.getMessage());
            return;
        }
        // Only once for each change, also if it can't be used.
        openedState = null;
        selectTemplate(templateFile);
    }

    private void editTemplate() {
        if (templateFile == null)
            return;
        Path saved = LayoutEditorDialog.edit(this, templateFile);
        // Read again, also if it was not saved. Saved under another name, the letter uses that template.
        selectTemplate(saved != null ? saved : templateFile);
    }

    // ---------------------------------------------------------------------------------------------- preview

    /**
     * Makes the pages of the letter in the background and shows them with the problems below.
     */
    private void renderPreview() {
        previewTimer.stop();
        if (opened == null)
            return;
        collect();
        final int gen = ++generation;
        final byte[] letterhead = opened.letterhead();
        final Layout layout = opened.layout();
        final PdfStandardProfile profile = this.profile;
        final LetterData copy;
        try {
            copy = LetterData.fromJson(data.toJson());
        } catch (Exception e) {
            Log.exception(e);
            return;
        }
        final Locale lang = printed();
        // As sharp as the zoom of the preview needs: the pages are not rendered twice.
        final float dpi = pages.renderDpi();
        new SwingWorker<Object[], Void>() {
            @Override
            protected Object[] doInBackground() throws Exception {
                TemplateEngine.Result r = LetterRenderer.render(letterhead, layout, copy, lang, profile );
                PagesView.Rendered rendered = r.pdf() == null ? null : PagesView.render(r.pdf(), dpi);
                return new Object[]{r, rendered, LetterRenderer.check(copy)};
            }

            @Override
            @SuppressWarnings("unchecked")
            protected void done() {
                if (gen != generation)
                    return;
                try {
                    Object[] result = get();
                    TemplateEngine.Result r = (TemplateEngine.Result) result[0];
                    if (result[1] != null)
                        pages.setPages((PagesView.Rendered) result[1], null);
                    else
                        pages.setMessage(I18n.t("letter.noPreview"));
                    showFindings(r.problems(), (List<String>) result[2]);
                } catch (Exception e) {
                    Log.exception(e);
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    pages.setMessage(I18n.t("letter.failed", Errors.reason(cause)));
                    showFindings(List.of(), List.of());
                }
            }
        }.execute();
    }

    private void showFindings(List<Problem> problems, List<String> letterProblems) {
        findings.removeAll();
        for (String p : letterProblems)
            findings.add(TemplateStep.row(TemplateStep.icon(Problem.Severity.ERROR), p));
        for (Problem p : problems)
            findings.add(TemplateStep.row(TemplateStep.icon(p.severity()), p.message()));
        findings.revalidate();
        findings.repaint();
    }

    // ---------------------------------------------------------------------------------------------- finish, edit

    /**
     * Generates the letter and hands it to the main window, where it is saved. The dialog is closed then.
     */
    private void finishLetter() {
        if (opened == null)
            return;
        collect();
        List<String> problems = new ArrayList<>(LetterRenderer.check(data));
        if (!date.isInputValid())
            // The letter would have no date.
            problems.add(I18n.t("letter.check.date"));
        if (!problems.isEmpty()) {
            JOptionPane.showMessageDialog(this, String.join("\n", problems), getTitle(), JOptionPane.WARNING_MESSAGE);
            return;
        }
        data.template = BlankTemplate.isBlank(DocumentTypes.LETTER, templateFile) ? null : templateFile.getFileName().toString();
        final LetterData letter;
        try {
            letter = LetterData.fromJson(data.toJson());
        } catch (Exception e) {
            Log.exception(e);
            JOptionPane.showMessageDialog(this, I18n.t("letter.failed", Errors.reason(e)), getTitle(),
                    JOptionPane.ERROR_MESSAGE);
            return;
        }
        finishing = true;
        finish.setEnabled(false);
        setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.WAIT_CURSOR));
        final byte[] letterhead = opened.letterhead();
        final Layout layout = opened.layout();
        final Locale lang = printed();
        final PdfStandardProfile profile = this.profile;

        new SwingWorker<LetterRenderer.Generated, Void>() {
            @Override
            protected LetterRenderer.Generated doInBackground() throws Exception {
                return LetterRenderer.generate(letterhead, layout, letter, lang, profile);
            }

            @Override
            protected void done() {
                finishing = false;
                finish.setEnabled(true);
                setCursor(null);
                if (!isDisplayable())
                    // Closed meanwhile: the user doesn't want the letter.
                    return;
                LetterRenderer.Generated g;
                try {
                    g = get();
                } catch (Exception e) {
                    Log.exception(e);
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    JOptionPane.showMessageDialog(LetterDialog.this, I18n.t("letter.failed", Errors.reason(cause)),
                            getTitle(), JOptionPane.ERROR_MESSAGE);
                    return;
                }
                if (g.pdf() == null) {
                    showFindings(g.render().problems(), List.of());
                    JOptionPane.showMessageDialog(LetterDialog.this, I18n.t("letter.errors"), getTitle(),
                            JOptionPane.WARNING_MESSAGE);
                    return;
                }
                Preferences prefs = Preferences.getInstance();
                prefs.set(Preferences.USER_PREF_LETTER_LANGUAGE, data.language);
                prefs.set(Preferences.USER_PREF_LETTER_TEMPLATE,
                        BlankTemplate.isBlank(DocumentTypes.LETTER, templateFile) ? null : templateFile.toString());
                if (host.openGenerated(g.pdf(), letter, context)) {
                    Window main = host.window();
                    dispose();
                    if (main != null)
                        main.toFront();
                }
            }
        }.execute();
    }

    /**
     * Takes over a stored letter to change it. Its template is looked for by name, see {@link #findTemplate}; if it is
     * not found the letter gets the empty page.
     */
    private void load(LetterData loaded) {
        data.sender.copyFrom(loaded.sender);
        data.recipient.copyFrom(loaded.recipient);
        data.date = loaded.date;
        data.yourReference = loaded.yourReference;
        data.ourReference = loaded.ourReference;
        data.subject = loaded.subject;
        data.salutation = loaded.salutation;
        data.body = loaded.body;
        data.closing = loaded.closing;
        data.signer = loaded.signer;
        data.language = "en".equals(loaded.language) ? "en" : "de";
        // The letter keeps its language, also if the recipient has another one.
        recipientLanguage = data.recipient.language;
        fillFields();
        senderChooser.selectMatching();
        recipientChooser.selectMatching();
        updateSender();
        updateRecipient();
        Path template = findTemplate(loaded.template);
        if (template == null) {
            JOptionPane.showMessageDialog(this, I18n.t("letter.templateMissing", loaded.template), getTitle(),
                    JOptionPane.INFORMATION_MESSAGE);
            template = BlankTemplate.file(DocumentTypes.LETTER);
        }
        if (template.equals(templateFile))
            renderPreview();
        else
            selectTemplate(template);
        setUnchanged();
    }

    /**
     * The template file of a name: the empty page for none, else one of the business, one of the last letter templates
     * or one in the folder of the templates. Null if there is none of that name.
     */
    private Path findTemplate(String name) {
        if (name == null || name.isBlank())
            return BlankTemplate.file(DocumentTypes.LETTER);
        for (Path p : TemplateFiles.ofBusiness(this, business(), DocumentTypes.LETTER))
            if (p.getFileName().toString().equals(name))
                return p;
        for (String path : Preferences.getInstance().getRecentTemplates(DocumentTypes.LETTER)) {
            Path p = Path.of(path);
            if (p.getFileName() != null && p.getFileName().toString().equals(name) && Files.isRegularFile(p)
                    && TemplateFile.isFor(p, LetterDocument.ID))
                return p.toAbsolutePath();
        }
        for (Path p : TemplateFiles.inFolder(this, DocumentTypes.LETTER))
            if (p.getFileName().toString().equals(name))
                return p;
        return null;
    }
}
