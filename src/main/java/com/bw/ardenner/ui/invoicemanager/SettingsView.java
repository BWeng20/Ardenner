package com.bw.ardenner.ui.invoicemanager;

import com.bw.ardenner.Errors;
import com.bw.ardenner.I18n;
import com.bw.ardenner.NumberInput;
import com.bw.ardenner.PdfStandardProfile;
import com.bw.ardenner.Preferences;
import com.bw.ardenner.SignatureCheck;
import com.bw.ardenner.Trust;
import com.bw.ardenner.invoice.Party;
import com.bw.ardenner.invoicemanager.Business;
import com.bw.ardenner.invoicemanager.BusinessSettings;
import com.bw.ardenner.invoicemanager.ReminderLevel;
import com.bw.ardenner.template.TemplatePreparer;
import com.bw.ardenner.ui.LafStyle;
import com.bw.ardenner.ui.NumberSpinner;
import com.bw.ardenner.ui.TrustedCertificatesDialog;
import com.bw.ardenner.ui.UI;
import com.bw.ardenner.ui.invoicelist.InvoiceTable;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.DefaultListCellRenderer;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.JTextComponent;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The settings of the business, on tabs: name and own data (sellers), invoice and customer numbers, payment, the levels
 * of payment reminders, the PDF standard of letters and e-mails, and the check of signatures. Backup, close and the
 * language are in the menu of the window. Changes on all tabs are kept until they are saved or discarded together; the
 * window asks before they would be lost (see {@link #isChanged}). A tab with changes or with a wrong value is marked, see
 * {@link #markTab}. The own data, the texts of e-mails and the own certificates have dialogs that save at once.
 */
final class SettingsView extends JPanel {

    private final JTabbedPane tabs = new JTabbedPane();
    /**
     * The titles of the {@link #tabs} without marks.
     */
    private final List<String> titles = new ArrayList<>();
    private final Icon wrongIcon = UI.getIcon("svg/status-error", 14);
    private final JTextField name = new JTextField(30);
    private final JLabel folder = new JLabel();
    private final JTextField invoicePattern = new JTextField(20);
    private final NumberSpinner nextInvoice = new NumberSpinner(1, 1, 99_999_999, 1);
    private final JLabel invoiceExample = new JLabel();
    private final JTextField customerPattern = new JTextField(20);
    private final NumberSpinner nextCustomer = new NumberSpinner(1, 1, 99_999_999, 1);
    private final JLabel customerExample = new JLabel();
    private final NumberSpinner paymentDays = new NumberSpinner(14, 0, 365, 1);
    private final JTextField interestRate = new JTextField(6);
    private final JComboBox<String> vatTaxation = new JComboBox<>(new String[]{
            I18n.t("manager.settings.vat.accrual"), I18n.t("manager.settings.vat.receipts")});
    /**
     * The levels of payment reminders as they are edited; the one shown is {@link #shownLevel}.
     */
    private final List<ReminderLevel> levels = new ArrayList<>();
    private int shownLevel = -1;
    private final JComboBox<String> level = new JComboBox<>();
    private final NumberSpinner levelDays = new NumberSpinner(14, 0, 365, 1);
    private final NumberSpinner deadlineDays = new NumberSpinner(7, 0, 365, 1);
    private final JTextField levelFee = new JTextField(8);
    /**
     * The language of the texts that are shown, see {@link ReminderLevel#texts}.
     */
    private final JComboBox<Locale> textLanguage = new JComboBox<>(ReminderLevel.LANGUAGES.toArray(new Locale[0]));
    private Locale shownLanguage = "en".equals(I18n.getLocale().getLanguage()) ? Locale.ENGLISH : Locale.GERMAN;
    private final JTextField levelSubject = new JTextField();
    private final JTextArea levelText = new JTextArea(7, 50);
    private final JButton removeLevel = new JButton(I18n.t("manager.settings.reminder.remove"));
    private final JLabel identities = new JLabel();
    private final JLabel problem = new JLabel(" ");
    private final JButton save = new JButton(I18n.t("manager.settings.save"));
    private final JButton discard = new JButton(I18n.t("manager.settings.discard"));
    /**
     * Discard and save, at the lower right.
     */
    final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 6, 0));
    private final InvoiceManagerWindow window;
    private final JComboBox<PdfStandardProfile> letterPdfStandard;
    private final JCheckBox emailLink = new JCheckBox(I18n.t("manager.settings.email.link"));
    /**
     * How signatures in the files of the business are checked, see {@link Trust}. Each switch is first "as in
     * Ardenner" (no value of its own), then the root certificates of the system (1) or those of Java (2), and on (1) or
     * off (2).
     */
    private final JComboBox<String> roots = new JComboBox<>();
    private final JLabel ownCertificates = new JLabel();
    private final JComboBox<String> euTrustedLists = new JComboBox<>();
    private final JComboBox<String> onlineRevocation = new JComboBox<>();
    /**
     * The year the next invoice number is for, as shown: the page may stay open with changes over New Year.
     */
    private int year = LocalDate.now().getYear();
    private final JLabel nextInvoiceCaption = new JLabel();
    /**
     * The values of the {@link #fields()} and the levels as they were loaded or saved. Only what was changed here since
     * then is saved, see {@link #apply}.
     */
    private final Map<JComponent, Object> loaded = new HashMap<>();
    private List<ReminderLevel> loadedLevels = List.of();
    private boolean loading;

    SettingsView(InvoiceManagerWindow window) {
        super(new BorderLayout());
        this.window = window;
        setBorder(BorderFactory.createEmptyBorder(14, 16, 14, 16));
        JPanel form = new JPanel(new GridBagLayout());
        int row = 0;
        row = row(form, row, I18n.t("manager.settings.name"), name);
        JButton openFolder = new JButton(I18n.t("manager.openFolder"));
        openFolder.addActionListener(e -> InvoiceTable.openWithSystem(this, window.business().folder()));
        row = row(form, row, I18n.t("manager.settings.folder"), line(folder, openFolder));
        JButton editIdentities = new JButton(I18n.t("manager.settings.editIdentities"));
        editIdentities.setToolTipText(I18n.t("manager.settings.editIdentities.tip"));
        editIdentities.addActionListener(e -> window.editIdentities());
        JButton identityVCard = new JButton(I18n.t("manager.settings.identityVCard"));
        identityVCard.setToolTipText(I18n.t("manager.settings.identityVCard.tip"));
        identityVCard.addActionListener(e -> window.exportIdentityVCard());
        row = row(form, row, I18n.t("manager.settings.identities"), line(identities, editIdentities, identityVCard));
        addTab(I18n.t("manager.settings.general"), form, row);

        form = new JPanel(new GridBagLayout());
        row = section(form, 0, I18n.t("manager.settings.section.invoiceNumbers"));
        row = row(form, row, I18n.t("manager.settings.pattern"), line(invoicePattern, new JLabel(I18n.t("manager.settings.pattern.help"))));
        row = row(form, row, nextInvoiceCaption, line(nextInvoice, invoiceExample));

        row = section(form, row, I18n.t("manager.settings.section.customerNumbers"));
        row = row(form, row, I18n.t("manager.settings.pattern"), customerPattern);
        row = row(form, row, I18n.t("manager.settings.nextCustomer"), line(nextCustomer, customerExample));
        addTab(I18n.t("manager.settings.numbers"), form, row);

        form = new JPanel(new GridBagLayout());
        row = row(form, 0, I18n.t("manager.settings.paymentDays"),
                line(paymentDays, new JLabel(I18n.t("manager.settings.paymentDays.help"))));
        interestRate.setToolTipText(I18n.t("manager.settings.interest.tip"));
        row = row(form, row, I18n.t("manager.settings.interest"),
                line(interestRate, new JLabel(I18n.t("manager.settings.interest.help"))));
        vatTaxation.setToolTipText(I18n.t("manager.settings.vat.tip"));
        row = row(form, row, I18n.t("manager.settings.vat"),
                line(vatTaxation, new JLabel(I18n.t("manager.settings.vat.help"))));
        addTab(I18n.t("manager.settings.payment"), form, row);

        form = new JPanel(new GridBagLayout());
        JButton addLevel = new JButton(I18n.t("manager.settings.reminder.add"));
        addLevel.addActionListener(e -> addLevel());
        removeLevel.addActionListener(e -> removeLevel());
        level.addActionListener(e -> showLevel(level.getSelectedIndex()));
        row = row(form, 0, I18n.t("manager.settings.reminder.level"), line(level, addLevel, removeLevel));
        row = row(form, row, I18n.t("manager.settings.reminder.days"),
                line(levelDays, new JLabel(I18n.t("manager.settings.reminder.days.help"))));
        row = row(form, row, I18n.t("manager.settings.reminder.deadline"),
                line(deadlineDays, new JLabel(I18n.t("manager.settings.reminder.deadline.help"))));
        row = row(form, row, I18n.t("manager.settings.reminder.fee"),
                line(levelFee, new JLabel(I18n.t("manager.settings.reminder.fee.help"))));
        textLanguage.setSelectedItem(shownLanguage);
        textLanguage.setRenderer(languageNames());
        textLanguage.addActionListener(e -> showLanguage((Locale) textLanguage.getSelectedItem()));
        row = row(form, row, I18n.t("manager.settings.reminder.language"),
                line(textLanguage, new JLabel(I18n.t("manager.settings.reminder.language.help"))));
        row = row(form, row, I18n.t("manager.settings.reminder.subject"), levelSubject);
        levelText.setLineWrap(true);
        levelText.setWrapStyleWord(true);
        JScrollPane levelScroll = new JScrollPane(levelText);
        sameWidth(levelSubject, levelScroll);
        row = row(form, row, I18n.t("manager.settings.reminder.text"), levelScroll);
        JLabel fields = new JLabel(I18n.t("manager.settings.reminder.fields",
                "{" + String.join("}, {", ReminderLevel.FIELDS) + "}", "{recipient.name}"));
        LafStyle.font(fields, "Label.font", Font.PLAIN, 0.9f);
        JButton preview = new JButton(I18n.t("manager.settings.reminder.preview"));
        preview.setToolTipText(I18n.t("manager.settings.reminder.preview.tip"));
        preview.addActionListener(e -> preview());
        row = row(form, row, "", fields);
        row = row(form, row, "", preview);
        addTab(I18n.t("manager.settings.reminders"), form, row);

        form = new JPanel(new GridBagLayout());
        letterPdfStandard = new JComboBox<>(TemplatePreparer.LEVELS.toArray(new PdfStandardProfile[0]));
        row = row(form, 0, I18n.t("manager.settings.letter.pdfstandard"), line(letterPdfStandard));

        row = gap(form, row);
        JButton emailTexts = new JButton(I18n.t("manager.settings.email.texts"));
        emailTexts.setToolTipText(I18n.t("manager.settings.email.texts.tip"));
        emailTexts.addActionListener(e -> window.editEmailTexts());
        JButton testEmail = new JButton(I18n.t("manager.settings.email.test"));
        testEmail.setToolTipText(I18n.t("manager.settings.email.test.tip"));
        testEmail.addActionListener(e -> window.testEmail(emailLink.isSelected()));
        row = row(form, row, I18n.t("manager.settings.email"), line(emailTexts, testEmail));
        // The box starts where the fields do.
        emailLink.setMargin(new Insets(2, 0, 2, 2));
        emailLink.setToolTipText(I18n.t("manager.settings.email.link.tip"));
        row = row(form, row, "", line(emailLink, new JLabel(I18n.t("manager.settings.email.link.help"))));
        addTab(I18n.t("manager.settings.letters"), form, row);

        form = new JPanel(new GridBagLayout());
        SignatureCheck.RootStore system = SignatureCheck.systemStore();
        String systemName = I18n.t("trust.store." + system.kind().name());
        // The first items are "as in Ardenner", their texts are set when a business is loaded.
        roots.addItem("");
        roots.addItem(system.available() ? systemName : I18n.t("menu.trust.notAvailable", systemName));
        roots.addItem(I18n.t("trust.store.JAVA"));
        roots.setToolTipText(I18n.t("manager.settings.roots.tip"));
        row = row(form, 0, I18n.t("manager.settings.roots"), line(roots));
        JButton manageCertificates = new JButton(I18n.t("manager.settings.ownCertificates.manage"));
        manageCertificates.setToolTipText(I18n.t("manager.settings.ownCertificates.tip"));
        manageCertificates.addActionListener(e -> {
            Business b = window.business();
            new TrustedCertificatesDialog(SwingUtilities.getWindowAncestor(this), b.name(), b.trustFile())
                    .setVisible(true);
            showOwnCertificates(b);
        });
        row = row(form, row, I18n.t("manager.settings.ownCertificates"), line(ownCertificates, manageCertificates));
        for (JComboBox<String> box : List.of(euTrustedLists, onlineRevocation)) {
            box.addItem("");
            box.addItem(I18n.t("manager.settings.on"));
            box.addItem(I18n.t("manager.settings.off"));
        }
        euTrustedLists.setToolTipText(I18n.t("menu.trust.eu.tip"));
        onlineRevocation.setToolTipText(I18n.t("menu.trust.online.tip"));
        JButton updateEu = new JButton(I18n.t("menu.trust.euUpdate"));
        updateEu.setToolTipText(I18n.t("menu.trust.euUpdate.tip"));
        updateEu.addActionListener(e -> UI.updateEuTrustedLists(this));
        row = row(form, row, I18n.t("manager.settings.eu"), line(euTrustedLists, updateEu));
        row = row(form, row, I18n.t("manager.settings.online"), line(onlineRevocation));
        addTab(I18n.t("manager.settings.signatures"), form, row);
        add(tabs, BorderLayout.CENTER);

        save.addActionListener(e -> window.saveSettings(this));
        discard.setToolTipText(I18n.t("manager.settings.discard.tip"));
        discard.addActionListener(e -> window.discardSettings());
        JPanel bottom = new JPanel(new BorderLayout(12, 0));
        bottom.add(problem, BorderLayout.CENTER);
        buttons.add(discard);
        buttons.add(save);
        bottom.add(buttons, BorderLayout.EAST);
        add(bottom, BorderLayout.SOUTH);

        DocumentListener update = new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                updateExamples();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                updateExamples();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                updateExamples();
            }
        };
        for (JTextComponent t : new JTextComponent[]{name, invoicePattern, customerPattern, interestRate, levelFee,
                levelSubject, levelText})
            t.getDocument().addDocumentListener(update);
        for (NumberSpinner sp : new NumberSpinner[]{nextInvoice, nextCustomer, paymentDays, levelDays, deadlineDays}) {
            sp.addChangeListener(e -> updateExamples());
            // With a wrong text, the value stays the same.
            sp.addPropertyChangeListener(NumberSpinner.OUTLINE, e -> updateExamples());
        }

        letterPdfStandard.addItemListener(e -> updateExamples());
        emailLink.addItemListener(e -> updateExamples());
        vatTaxation.addItemListener(e -> updateExamples());
        roots.addItemListener(e -> updateExamples());
        euTrustedLists.addItemListener(e -> updateExamples());
        onlineRevocation.addItemListener(e -> updateExamples());
    }

    /**
     * Shows languages by their names in the language of the program.
     */
    static DefaultListCellRenderer languageNames() {
        return new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected,
                                                          boolean hasFocus) {
                return super.getListCellRendererComponent(list, value == null ? "" :
                        ((Locale) value).getDisplayLanguage(I18n.getLocale()), index, isSelected, hasFocus);
            }
        };
    }

    /**
     * Shows the names in the own data. They are stored by their dialog at once, not with the other settings.
     */
    void showIdentities(List<Party> sellers) {
        StringBuilder names = new StringBuilder();
        for (Party p : sellers) {
            if (!names.isEmpty())
                names.append(", ");
            names.append(p.displayName());
        }
        identities.setText(names.isEmpty() ? I18n.t("manager.settings.noIdentity") : names.toString());
    }

    /**
     * Shows how many own certificates the business trusts. They are stored by their dialog at once, not with the
     * other settings.
     */
    private void showOwnCertificates(Business m) {
        try {
            ownCertificates.setText(I18n.t("manager.settings.ownCertificates.count", Trust.read(m.trustFile()).size()));
            ownCertificates.setToolTipText(null);
        } catch (IOException e) {
            ownCertificates.setText(I18n.t("manager.settings.ownCertificates.unreadable"));
            ownCertificates.setToolTipText(Errors.reason(e));
        }
    }

    /**
     * Sets the first item of a switch: "as in Ardenner", with what the program does now.
     */
    private static void asProgram(JComboBox<String> box, String now) {
        box.removeItemAt(0);
        box.insertItemAt(I18n.t("manager.settings.asProgram", now), 0);
    }

    /**
     * The item of a switch of the business: 0 if it has no value of its own, 1 if true, 2 if false.
     */
    private static int item(Boolean value) {
        return value == null ? 0 : value ? 1 : 2;
    }

    /**
     * The value of a switch of the business: null for the first item ("as in Ardenner"), true for the second.
     */
    private static Boolean value(JComboBox<String> box) {
        return box.getSelectedIndex() <= 0 ? null : box.getSelectedIndex() == 1;
    }

    /**
     * Makes the subject as wide as its text.
     */
    private static void sameWidth(JTextField subject, JScrollPane text) {
        subject.setPreferredSize(new Dimension(text.getPreferredSize().width, subject.getPreferredSize().height));
    }

    /**
     * Adds a tab. It scrolls if the window is too small for it.
     *
     * @param rows The number of rows in the form.
     */
    private void addTab(String title, JPanel form, int rows) {
        GridBagConstraints gc = new GridBagConstraints();
        gc.gridy = rows;
        gc.weighty = 1;
        form.add(new JPanel(), gc);
        form.setBorder(BorderFactory.createEmptyBorder(14, 4, 8, 4));
        JScrollPane scroll = new JScrollPane(form);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        titles.add(title);
        tabs.addTab(title, scroll);
    }

    /**
     * Marks a tab: a dot behind its title if it has changes that aren't saved, an icon if it has a wrong value. The
     * tooltip says what the mark means.
     */
    private void markTab(int index) {
        Component tab = tabs.getComponentAt(index);
        boolean changed = isChanged(tab);
        JComponent wrong = wrongField(tab);
        tabs.setTitleAt(index, changed ? titles.get(index) + " •" : titles.get(index));
        tabs.setIconAt(index, wrong == null ? null : wrongIcon);
        tabs.setToolTipTextAt(index, wrong != null ? problem(wrong)
                : changed ? I18n.t("manager.settings.unsaved") : null);
    }

    /**
     * Shows the tab of a field, with the cursor in the field.
     */
    private void showField(JComponent field) {
        for (int i = 0; i < tabs.getTabCount(); ++i)
            if (SwingUtilities.isDescendingFrom(field, tabs.getComponentAt(i)))
                tabs.setSelectedIndex(i);
        (field instanceof NumberSpinner spinner ? spinner.textField() : field).requestFocusInWindow();
    }

    /**
     * Shows the levels of payment reminders.
     */
    void showReminders() {
        showField(level);
    }

    private static JPanel line(JComponent... components) {
        // No FlowLayout: it has a gap before the first component too, so the line would not start where a field does.
        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints gc = new GridBagConstraints();
        for (JComponent c : components) {
            p.add(c, gc);
            gc.insets = new Insets(0, 8, 0, 0);
        }
        return p;
    }

    private static int section(JPanel form, int row, String title) {
        JLabel label = new JLabel(title);
        LafStyle.font(label, "Label.font", Font.BOLD, 1f);
        GridBagConstraints gc = new GridBagConstraints();
        gc.gridy = row;
        gc.gridwidth = 2;
        gc.anchor = GridBagConstraints.WEST;
        gc.insets = new Insets(row == 0 ? 0 : 16, 0, 6, 0);
        form.add(label, gc);
        return row + 1;
    }

    /**
     * A gap between rows that don't belong together.
     */
    private static int gap(JPanel form, int row) {
        GridBagConstraints gc = new GridBagConstraints();
        gc.gridy = row;
        form.add(Box.createVerticalStrut(16), gc);
        return row + 1;
    }

    private static int row(JPanel form, int row, String caption, JComponent field) {
        return row(form, row, new JLabel(caption), field);
    }

    private static int row(JPanel form, int row, JLabel caption, JComponent field) {
        GridBagConstraints gc = new GridBagConstraints();
        gc.gridx = 0;
        gc.gridy = row;
        // The caption of a text area is at its first line.
        boolean area = field instanceof JScrollPane;
        gc.anchor = area ? GridBagConstraints.NORTHWEST : GridBagConstraints.WEST;
        gc.insets = new Insets(area ? 6 : 3, 12, 3, 12);
        form.add(caption, gc);
        gc.anchor = GridBagConstraints.WEST;
        gc.gridx = 1;
        gc.weightx = 1;
        gc.insets = new Insets(3, 0, 3, 0);
        form.add(field, gc);
        return row + 1;
    }

    /**
     * Shows the settings of the business, without its own data, see {@link #showIdentities}.
     */
    void load(Business m) {
        loading = true;
        year = LocalDate.now().getYear();
        nextInvoiceCaption.setText(I18n.t("manager.settings.nextInvoice", String.valueOf(year)));
        name.setText(m.name());
        folder.setText(m.folder().toString());
        invoicePattern.setText(m.invoicePattern());
        nextInvoice.setValue(m.nextInvoiceCounter(year));
        customerPattern.setText(m.customerPattern());
        nextCustomer.setValue(m.lastCustomerNumber() + 1);
        paymentDays.setValue(m.paymentDays());
        interestRate.setText(m.interestRate() == null ? "" : InvoiceTable.amountFormat().format(m.interestRate()));
        levels.clear();
        levels.addAll(m.reminderLevels());
        shownLevel = -1;
        fillLevels(0);
        letterPdfStandard.setSelectedItem( m.letterPdfStandard() );
        emailLink.setSelected(m.emailLink());
        vatTaxation.setSelectedIndex(m.vatOnReceipts() ? 1 : 0);
        Preferences program = Preferences.getInstance();
        asProgram(roots, roots.getItemAt(program.getBoolean(Trust.PREF_JAVA_ROOTS, false) ? 2 : 1));
        asProgram(euTrustedLists, euTrustedLists.getItemAt(program.getBoolean(Trust.PREF_EU_TRUSTED_LISTS, false) ? 1 : 2));
        asProgram(onlineRevocation, onlineRevocation.getItemAt(program.getBoolean(Trust.PREF_ONLINE_REVOCATION, false) ? 1 : 2));
        // The roots are system (1) or Java (2): the opposite order of the other switches.
        roots.setSelectedIndex(m.javaRoots() == null ? 0 : m.javaRoots() ? 2 : 1);
        euTrustedLists.setSelectedIndex(item(m.euTrustedLists()));
        onlineRevocation.setSelectedIndex(item(m.onlineRevocation()));
        showOwnCertificates(m);

        loading = false;
        keepLevel();
        loadedLevels = List.copyOf(levels);
        for (JComponent f : fields())
            loaded.put(f, content(f));
        updateExamples();
    }

    /**
     * True if a value differs from the one that was loaded or saved.
     */
    boolean isChanged() {
        return isChanged(tabs);
    }

    /**
     * True if a value on a tab differs from the one that was loaded or saved.
     *
     * @param tab A component of {@link #tabs}, or the tabs themselves for the values on all of them.
     */
    private boolean isChanged(Component tab) {
        keepLevel();
        // Wrong values aren't in the levels, but the user typed them.
        if ((!levels.equals(loadedLevels) || wrongLevelField() != null) && SwingUtilities.isDescendingFrom(level, tab))
            return true;
        for (JComponent f : fields())
            if (changed(f) && SwingUtilities.isDescendingFrom(f, tab))
                return true;
        return false;
    }

    /**
     * The fields with the settings, without those of the levels of payment reminders.
     */
    private JComponent[] fields() {
        return new JComponent[]{name, invoicePattern, nextInvoice, customerPattern, nextCustomer, paymentDays,
                interestRate, letterPdfStandard, emailLink, vatTaxation, roots, euTrustedLists, onlineRevocation};
    }

    private static Object content(JComponent field) {
        if (field instanceof JTextField text)
            return text.getText().trim();
        if (field instanceof NumberSpinner spinner)
            return spinner.isWrong() ? spinner.textField().getText() : spinner.getValue();
        if (field instanceof JComboBox<?> box)
            return box.getSelectedIndex();
        return ((JCheckBox) field).isSelected();
    }

    /**
     * True if the field has another value than the one that was loaded or saved.
     */
    private boolean changed(JComponent field) {
        return !content(field).equals(loaded.get(field));
    }

    /**
     * Puts the values that were changed here into the draft (not saved). All others stay as they are in it: another
     * program may have changed them meanwhile.
     *
     * @return False if a value is wrong: nothing was changed then, and the page shows the field with it.
     */
    boolean apply(BusinessSettings draft) {
        JComponent wrong = wrongField(tabs);
        if (wrong != null) {
            showField(wrong);
            return false;
        }
        if (changed(name))
            draft.name = name.getText().trim();
        if (changed(invoicePattern) || changed(nextInvoice)) {
            // Another pattern may have its own counter, see BusinessSettings#lastInvoiceNumbers: it goes on where the
            // one before is now.
            int next = changed(nextInvoice) ? (Integer) nextInvoice.getValue() : draft.nextInvoiceCounter(year);
            if (changed(invoicePattern))
                draft.invoicePattern = invoicePattern.getText().trim();
            draft.setNextInvoiceCounter(year, next);
        }
        if (changed(customerPattern))
            draft.customerPattern = customerPattern.getText().trim();
        if (changed(nextCustomer))
            draft.lastCustomerNumber = (Integer) nextCustomer.getValue() - 1;
        if (changed(paymentDays))
            draft.paymentDays = (Integer) paymentDays.getValue();
        if (changed(interestRate)) {
            BigDecimal rate = amount(interestRate.getText());
            draft.interestRate = rate == null || rate.signum() == 0 ? null : rate;
        }
        keepLevel();
        draft.reminderLevels = ReminderLevel.merge(loadedLevels, levels, draft.reminderLevels);
        if (changed(letterPdfStandard))
            draft.letterPdfStandard = (PdfStandardProfile) letterPdfStandard.getSelectedItem();
        if (changed(emailLink))
            draft.emailLink = emailLink.isSelected();
        if (changed(vatTaxation))
            draft.vatOnReceipts = vatTaxation.getSelectedIndex() == 1;
        if (changed(roots))
            draft.javaRoots = roots.getSelectedIndex() <= 0 ? null : roots.getSelectedIndex() == 2;
        if (changed(euTrustedLists))
            draft.euTrustedLists = value(euTrustedLists);
        if (changed(onlineRevocation))
            draft.onlineRevocation = value(onlineRevocation);
        return true;
    }

    /**
     * An amount as the user typed it, see {@link NumberInput}; null if the field is empty or it is no amount.
     */
    private static BigDecimal amount(String text) {
        try {
            return NumberInput.parse(text, I18n.getLocale());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * The level that is shown, as it is edited; null if there is none.
     */
    ReminderLevel shownLevel() {
        keepLevel();
        return shownLevel < 0 || shownLevel >= levels.size() ? null : levels.get(shownLevel);
    }

    private void preview() {
        ReminderLevel l = shownLevel();
        if (l != null)
            window.previewReminder(l, shownLevel + 1, amount(interestRate.getText()), shownLanguage);
    }

    // ---------------------------------------------------------------- reminder levels

    /**
     * Fills the list of levels and shows one of them.
     */
    private void fillLevels(int show) {
        shownLevel = -1;
        level.removeAllItems();
        for (int i = 1; i <= levels.size(); ++i)
            level.addItem(I18n.t("manager.settings.reminder.levelName", i));
        removeLevel.setEnabled(levels.size() > 1);
        if (!levels.isEmpty())
            level.setSelectedIndex(Math.min(show, levels.size() - 1));
    }

    /**
     * Shows a level, after the shown one is kept.
     */
    private void showLevel(int index) {
        if (index < 0 || index == shownLevel)
            return;
        if (hasWrongLevel()) {
            level.setSelectedIndex(shownLevel);
            return;
        }
        keepLevel();
        shownLevel = index;
        ReminderLevel l = levels.get(index);
        boolean wasLoading = loading;
        loading = true;
        levelDays.setValue(l.days());
        deadlineDays.setValue(l.deadlineDays());
        levelFee.setText(l.fee().signum() == 0 ? "" : InvoiceTable.amountFormat().format(l.fee()));
        showTexts(l);
        loading = wasLoading;
        updateExamples();
    }

    /**
     * Shows the texts of the shown level in another language, after those of the language before are kept.
     */
    private void showLanguage(Locale language) {
        if (language == null || language.equals(shownLanguage))
            return;
        keepLevel();
        shownLanguage = language;
        if (shownLevel < 0 || shownLevel >= levels.size())
            return;
        boolean wasLoading = loading;
        loading = true;
        showTexts(levels.get(shownLevel));
        loading = wasLoading;
        updateExamples();
    }

    private void showTexts(ReminderLevel l) {
        ReminderLevel.Texts t = l.texts(shownLanguage);
        levelSubject.setText(t.subject());
        levelText.setText(t.text());
        levelText.setCaretPosition(0);
    }

    /**
     * Takes the fields into the level that is shown.
     */
    private void keepLevel() {
        if (shownLevel < 0 || shownLevel >= levels.size())
            return;
        if (loading)
            return;
        BigDecimal fee = amount(levelFee.getText());
        ReminderLevel l = levels.get(shownLevel);
        levels.set(shownLevel, new ReminderLevel((Integer) levelDays.getValue(), (Integer) deadlineDays.getValue(),
                fee == null || fee.signum() < 0 ? BigDecimal.ZERO : fee, l.german(), l.english())
                .withTexts(shownLanguage, new ReminderLevel.Texts(levelSubject.getText().trim(), levelText.getText())));
    }

    /**
     * True if the level that is shown has a wrong value. Then it stays, with the cursor in that field, until it is right:
     * with another level in the fields, the value would be lost without a word.
     */
    private boolean hasWrongLevel() {
        JComponent wrong = shownLevel < 0 ? null : wrongLevelField();
        if (wrong == null)
            return false;
        showField(wrong);
        return true;
    }

    /**
     * The first field of the shown level with a wrong value, null if there is none.
     */
    private JComponent wrongLevelField() {
        for (JComponent f : new JComponent[]{levelDays, deadlineDays, levelFee})
            if (problem(f) != null)
                return f;
        return null;
    }

    /**
     * A new last level, a copy of the last one.
     */
    private void addLevel() {
        if (hasWrongLevel())
            return;
        keepLevel();
        ReminderLevel last = levels.isEmpty() ? ReminderLevel.defaults().get(0) : levels.get(levels.size() - 1);
        levels.add(last);
        fillLevels(levels.size() - 1);
        updateExamples();
    }

    /**
     * Removes the last level; there is at least one.
     */
    private void removeLevel() {
        if (levels.size() <= 1)
            return;
        // A wrong value of the last level is removed with it.
        if (shownLevel < levels.size() - 1 && hasWrongLevel())
            return;
        keepLevel();
        levels.remove(levels.size() - 1);
        fillLevels(Math.min(shownLevel, levels.size() - 1));
        updateExamples();
    }

    /**
     * The first field with a wrong value on a tab, null if there is none.
     *
     * @param tab A component of {@link #tabs}, or the tabs themselves for the fields on all of them.
     */
    private JComponent wrongField(Component tab) {
        for (JComponent f : new JComponent[]{name, invoicePattern, nextInvoice, customerPattern, nextCustomer,
                paymentDays, interestRate, levelDays, deadlineDays, levelFee})
            if (problem(f) != null && SwingUtilities.isDescendingFrom(f, tab))
                return f;
        return null;
    }

    /**
     * What is wrong with the value of a field, null if nothing is.
     */
    private String problem(JComponent field) {
        if (field instanceof NumberSpinner spinner)
            return spinner.problem();
        String text = ((JTextField) field).getText();
        if (field == name)
            return text.isBlank() ? I18n.t("manager.problem.name") : null;
        if (field == invoicePattern || field == customerPattern)
            return BusinessSettings.isValidPattern(text) ? null : I18n.t("manager.problem.pattern");
        // The interest and the fee may be empty.
        if (text.isBlank())
            return null;
        BigDecimal value = amount(text);
        if (field == interestRate)
            return value == null || value.signum() < 0 || value.compareTo(BigDecimal.valueOf(100)) > 0
                    ? I18n.t("manager.problem.interest") : null;
        return value == null || value.signum() < 0 ? I18n.t("manager.problem.fee") : null;
    }

    private void updateExamples() {
        if (loading)
            return;
        JComponent wrong = wrongField(tabs);
        boolean changed = isChanged();
        problem.setText(wrong != null ? problem(wrong) : changed ? I18n.t("manager.settings.unsaved") : " ");
        save.setEnabled(wrong == null && changed);
        discard.setEnabled(changed);
        for (int i = 0; i < tabs.getTabCount(); ++i)
            markTab(i);
        window.settingsChanged(changed);
        invoiceExample.setText(example(invoicePattern.getText().trim(), nextInvoice));
        customerExample.setText(example(customerPattern.getText().trim(), nextCustomer));
    }

    private String example(String pattern, NumberSpinner next) {
        return BusinessSettings.isValidPattern(pattern) && !next.isWrong() ? I18n.t("manager.settings.example",
                BusinessSettings.format(pattern, year, (Integer) next.getValue())) : "";
    }
}
