package com.bw.ardenner.ui.mailmerge;

import com.bw.ardenner.Errors;
import com.bw.ardenner.ui.LinkHandlerFactory;
import com.bw.ardenner.DocumentTypes;
import com.bw.ardenner.FileState;
import com.bw.ardenner.I18n;
import com.bw.ardenner.Log;
import com.bw.ardenner.PdfStandardProfile;
import com.bw.ardenner.Preferences;
import com.bw.ardenner.invoice.InvoiceData;
import com.bw.ardenner.invoice.Party;
import com.bw.ardenner.invoice.Role;
import com.bw.ardenner.invoicemanager.Business;
import com.bw.ardenner.letter.LetterDocument;
import com.bw.ardenner.plugin.PluginDescriptor;
import com.bw.ardenner.mailmerge.DataSource;
import com.bw.ardenner.mailmerge.DataSources;
import com.bw.ardenner.mailmerge.DataTable;
import com.bw.ardenner.mailmerge.MailMerge;
import com.bw.ardenner.mailmerge.MailMergeJob;
import com.bw.ardenner.mailmerge.MailMergeSettings;
import com.bw.ardenner.template.BlankTemplate;
import com.bw.ardenner.template.Problem;
import com.bw.ardenner.template.TemplateEngine;
import com.bw.ardenner.template.TemplateFile;
import com.bw.ardenner.template.model.DataField;
import com.bw.ardenner.template.model.FieldDef;
import com.bw.ardenner.template.model.Layout;
import com.bw.ardenner.ui.UI;
import com.bw.ardenner.ui.UnsavedWork;
import com.bw.ardenner.ui.invoice.BusinessChooser;
import com.bw.ardenner.ui.invoice.FormPanel;
import com.bw.ardenner.ui.invoice.PartyChooser;
import com.bw.ardenner.ui.invoice.PagesView;
import com.bw.ardenner.ui.invoice.TemplateStep;
import com.bw.ardenner.ui.plugin.PluginsDialog;
import com.bw.ardenner.ui.template.FieldMenu;
import com.bw.ardenner.ui.template.LayoutEditorDialog;
import com.bw.ardenner.ui.template.TemplateFiles;


import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.DefaultCellEditor;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.ProgressMonitor;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellEditor;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The mail merge: a template, a data file, which column fills which field, the rows to print and where the files go.
 * The preview shows the document of the selected row. The texts are those of the template; it is changed in the
 * layout editor.<br>
 * Opened from the Invoice Manager ({@link #showForContacts}) it writes letters to the contacts of a business: they are
 * the data, the sender is one of the business, and the letters are stored in it as its letters.
 */
public final class MailMergeDialog extends JDialog implements UnsavedWork {

    private static final String PREF_DATA_DIR = "mailmerge-data-dir";
    private static final String PREF_TARGET_DIR = "mailmerge-target-dir";
    private static final String PREF_ERRORS = "mailmerge-errors";
    /**
     * The PDF/A level of the documents, as for the other documents of the Toolbox.
     */
    private static final PdfStandardProfile LEVEL = PdfStandardProfile.PDFA_3U;
    /**
     * The columns of the table of the rows before those of the data file.
     */
    private static final int CHECK = 0, NUMBER = 1, STATUS = 2, FIRST_COLUMN = 3;
    private static final Color ERROR_COLOR = new Color(0xC62828);
    /**
     * A value that can't be read, with {@link MailMergeJob.Errors#EMPTY}: the row is printed without it.
     */
    private static final Color WARNING_COLOR = new Color(0xB26A00);

    /**
     * The business the letters are stored in, null in the Toolbox: then the documents go into the target folder.
     */
    private final Business storeIn;
    /**
     * With {@link #storeIn}: the contacts, a row each, and those of them that are customers.
     */
    private List<Party> contacts;
    private final List<Party> customers;
    /**
     * With {@link #storeIn}: called after letters were stored, so the business shows them.
     */
    private final Runnable stored;
    private Path templateFile;
    private TemplateFile.Template opened;
    /**
     * The template and the data (the data file, or the contacts of the business) as they were read, null before.
     */
    private FileState templateState;
    private FileState dataState;
    /**
     * True while the documents are made; {@link #stop} ends that after the document that is being made.
     */
    private boolean running;
    private volatile boolean stop;
    private Path dataFile;
    private DataSource source;
    private final Map<String, String> optionValues = new HashMap<>();
    private DataTable table;
    private List<FieldDef> fields = List.of();
    private final Map<String, Integer> assignment = new LinkedHashMap<>();
    /**
     * The values typed for the fields with {@link MailMerge#INPUT}, by field id.
     */
    private final Map<String, String> inputs = new HashMap<>();
    /**
     * The sender of letters: chosen from the identities of a business. The form shows it only for a letter template.
     */
    private final Party sender = new Party();
    private final BusinessChooser businessChooser = new BusinessChooser(true);
    private final PartyChooser senderChooser;
    private final JLabel senderSummary = new JLabel();
    private final FormPanel senderForm = new FormPanel(false);
    /**
     * Per row of the table: true if it is printed.
     */
    private final List<Boolean> checked = new ArrayList<>();
    /**
     * Per row of the table: the values that can't be read, empty if all can.
     */
    private final List<List<String>> rowErrors = new ArrayList<>();
    private int generation;

    private final JTextField templateName = readOnlyField();
    private final JButton editTemplate = new JButton(I18n.t("mailmerge.template.edit"));
    /**
     * Columns of the data file that fill no field, below the list of the fields; hidden if there are none.
     */
    private final JLabel missingColumns = new JLabel();
    private final JPanel missingRow = new JPanel(new BorderLayout(6, 0));
    private final JComboBox<Locale> language = new JComboBox<>(new Locale[]{Locale.GERMAN, Locale.ENGLISH});
    private final JTextField dataName = readOnlyField();
    private final JPanel optionsPanel = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 0));
    private final JComboBox<MailMerge.Numbers> numbers = new JComboBox<>(MailMerge.Numbers.values());
    private final AssignmentModel assignmentModel = new AssignmentModel();
    private final JTable assignmentTable = new JTable(assignmentModel) {
        @Override
        public TableCellEditor getCellEditor(int row, int column) {
            return column == 1 ? columnEditor(fields.get(row)) : super.getCellEditor(row, column);
        }
    };
    private final RowsModel rowsModel = new RowsModel();
    private final JTable rowsTable = new JTable(rowsModel);
    private final JLabel rowsCount = new JLabel();
    /**
     * The checked rows as ranges, like the pages of a print dialog: typing checks the rows, checking changes the text.
     */
    private final JTextField rowRange = new JTextField(14);
    /**
     * True while the checks follow the text of {@link #rowRange}, or the text follows the checks.
     */
    private boolean syncingRange;
    private final JTextField folder = readOnlyField();
    private final JButton chooseFolder = new JButton(I18n.t("mailmerge.choose"));
    private final JCheckBox perRow = new JCheckBox(I18n.t("mailmerge.perRow"), true);
    private final JTextField pattern = new JTextField(20);
    private final JLabel patternExample = new JLabel(" ");
    private final JCheckBox combined = new JCheckBox(I18n.t("mailmerge.combined"), true);
    private final JTextField combinedName = new JTextField(20);
    private final JCheckBox duplex = new JCheckBox(I18n.t("mailmerge.duplex"));
    private final JComboBox<MailMergeJob.Errors> errors = new JComboBox<>(MailMergeJob.Errors.values());
    private final PagesView pages = new PagesView();
    private final JPanel findings = new JPanel();
    private final JButton generate = new JButton(I18n.t("mailmerge.generate"));
    private final Timer previewTimer = new Timer(400, e -> renderPreview());

    private MailMergeDialog(Window owner, Business storeIn, List<Party> contacts, List<Party> customers,
                            Runnable stored) {
        super(owner, storeIn == null ? I18n.t("mailmerge.title") : I18n.t("mailmerge.contacts.title", storeIn.name()),
                ModalityType.MODELESS);
        this.storeIn = storeIn;
        this.contacts = contacts;
        this.customers = customers;
        this.stored = stored;
        previewTimer.setRepeats(false);
        language.setSelectedItem("de".equals(I18n.getLocale().getLanguage()) ? Locale.GERMAN : Locale.ENGLISH);
        numbers.setSelectedItem("de".equals(I18n.getLocale().getLanguage()) ? MailMerge.Numbers.GERMAN
                : MailMerge.Numbers.ENGLISH);

        JPanel content = new JPanel(new BorderLayout(10, 10));
        content.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        businessChooser.optional();
        if (storeIn != null) {
            // The letters are those of this business, so is the sender.
            businessChooser.select(storeIn);
            businessChooser.setEnabled(false);
        }
        Business business = businessChooser.business();
        List<Party> identities = PartyChooser.identities(business);
        if (!identities.isEmpty())
            sender.copyFrom(identities.get(0));
        senderChooser = new PartyChooser(Role.SELLER, business, sender, this::senderChanged);
        // Shown only; changes of the sender are made in the business.
        senderChooser.displayOnly();
        businessChooser.setOnChange(this::businessChanged);
        JComponent formContent = createForm();
        JScrollPane form = new JScrollPane(formContent, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER) {
            @Override
            public Dimension getPreferredSize() {
                return new Dimension(Math.max(620, formContent.getPreferredSize().width + getInsets().left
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
        });
        getRootPane().registerKeyboardAction(e -> close(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        setSize(1300, 880);
        setMinimumSize(new Dimension(900, 500));
        pages.setMessage(I18n.t("mailmerge.noTemplate"));
        updateState();
    }

    /**
     * Asks before the documents that are being made are stopped.
     */
    @Override
    public boolean mayClose() {
        if (!running)
            return true;
        if (JOptionPane.showConfirmDialog(this, I18n.t("mailmerge.running"), getTitle(), JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION)
            return false;
        stop = true;
        return true;
    }

    private void close() {
        if (mayClose())
            dispose();
    }

    /**
     * Opens the dialog.
     *
     * @param template The template to start with, null to choose one.
     */
    public static void show(Window owner, Path template) {
        MailMergeDialog dialog = new MailMergeDialog(owner, null, List.of(), List.of(), null);
        UI.place(dialog, owner);
        dialog.setVisible(true);
        if (template != null)
            dialog.selectTemplate(template);
    }

    /**
     * Opens the dialog for letters to the contacts of a business. All contacts are checked at first. The template is
     * the first letter template of the business without a password, else the empty page. The file with all letters
     * goes into {@link Business#mailMergeFolder()}.
     *
     * @param customers The contacts that are customers, checked by <i>Customers</i>.
     * @param sender    The identity of the business to start with, null for its first.
     * @param stored    Called after letters were stored.
     * @throws IOException If the contacts can't be read.
     */
    public static void showForContacts(Window owner, Business business, List<Party> customers, Party sender,
                                       Runnable stored) throws IOException {
        // First: a change that comes after this is noticed.
        FileState state = FileState.of(business.contactsFile());
        List<Party> contacts = InvoiceData.loadParties(business.contactsFile());
        // After reading: a folder that is gone has no contacts, but the business still has them.
        Business.check(business.folder());
        MailMergeDialog dialog = new MailMergeDialog(owner, business, contacts, List.copyOf(customers), stored);
        dialog.dataState = state;
        if (sender != null) {
            dialog.sender.copyFrom(sender);
            dialog.senderChooser.selectMatching();
            dialog.senderChanged();
        }
        dialog.setFolder(business.mailMergeFolder().toAbsolutePath());
        dialog.showContacts();
        UI.place(dialog, owner);
        dialog.setVisible(true);
        Path template = BlankTemplate.file(DocumentTypes.LETTER);
        for (Path f : TemplateFiles.ofBusiness(dialog, business, DocumentTypes.LETTER)) {
            try {
                TemplateFile.Info info = TemplateFile.info(f);
                if (info != null && !info.encrypted()) {
                    template = f;
                    break;
                }
            } catch (IOException e) {
                Log.debug("Template %s can't be read: %s", f, e.getMessage());
            }
        }
        dialog.selectTemplate(template);
    }

    private static JTextField readOnlyField() {
        JTextField f = new JTextField(20);
        f.setEditable(false);
        return f;
    }

    // ---------------------------------------------------------------------------------------------- form

    private JComponent createForm() {
        FormPanel top = new FormPanel(false);
        FormPanel form = new FormPanel(false);

        top.section(I18n.t("mailmerge.template"));
        JButton chooseTemplate = new JButton(I18n.t("mailmerge.choose"));
        chooseTemplate.addActionListener(e -> {
            Path file = storeIn != null && Files.isDirectory(storeIn.templatesFolder())
                    ? TemplateFiles.choose(this, storeIn.templatesFolder().toFile()) : TemplateFiles.choose(this);
            if (file != null)
                selectTemplate(file);
        });
        JButton newTemplate = new JButton(I18n.t("mailmerge.new"));
        newTemplate.setToolTipText(I18n.t("mailmerge.new.tip"));
        newTemplate.addActionListener(e -> newMenu().show(newTemplate, 0, newTemplate.getHeight()));
        editTemplate.setToolTipText(I18n.t("mailmerge.template.edit.tip"));
        editTemplate.addActionListener(e -> editTemplate());
        top.row(I18n.t("mailmerge.template.file"), withButtons(templateName, chooseTemplate, newTemplate,
                editTemplate));
        language.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected,
                                                          boolean hasFocus) {
                return super.getListCellRendererComponent(list,
                        ((Locale) value).getDisplayLanguage(I18n.getLocale()), index, isSelected, hasFocus);
            }
        });
        language.setToolTipText(I18n.t("mailmerge.language.tip"));
        language.addActionListener(e -> {
            computeRows();
            previewTimer.restart();
        });
        top.compactRow(I18n.t("mailmerge.language"), language);

        senderForm.section(I18n.t("letter.sender"));
        if (businessChooser.count() > 0)
            senderForm.row(I18n.t("party.business"), businessChooser);
        senderForm.row(I18n.t("party.fromBusiness"), senderChooser);
        senderForm.row("", senderSummary);
        senderForm.setVisible(false);
        senderChanged();

        form.section(I18n.t("mailmerge.data"));
        if (storeIn != null) {
            form.row(I18n.t("mailmerge.contacts"), dataName);
        } else {
            JButton chooseData = new JButton(I18n.t("mailmerge.choose"));
            chooseData.addActionListener(e -> chooseData());
            form.row(I18n.t("mailmerge.data.file"), withButtons(dataName, chooseData));
            form.row("", optionsPanel);
        }
        numbers.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected,
                                                          boolean hasFocus) {
                return super.getListCellRendererComponent(list,
                        I18n.t("mailmerge.numbers." + ((MailMerge.Numbers) value).name().toLowerCase(Locale.ROOT)),
                        index, isSelected, hasFocus);
            }
        });
        numbers.setToolTipText(I18n.t("mailmerge.numbers.tip"));
        numbers.addActionListener(e -> {
            computeRows();
            previewTimer.restart();
        });
        // The contacts have no numbers or dates to read.
        if (storeIn == null)
            form.compactRow(I18n.t("mailmerge.numbers"), numbers);

        form.section(I18n.t("mailmerge.assignment"));
        assignmentTable.setRowHeight(Math.max(assignmentTable.getRowHeight(), 24));
        assignmentTable.getColumnModel().getColumn(1).setCellRenderer(new DefaultTableCellRenderer() {
            @Override
            protected void setValue(Object value) {
                setText(value instanceof Integer i ? columnName(i) : "");
            }
        });
        // The names of the fields are the longest, e.g. "Empfänger: Anrede (Frau, Herr, divers)".
        assignmentTable.getColumnModel().getColumn(0).setPreferredWidth(250);
        assignmentTable.getColumnModel().getColumn(1).setPreferredWidth(130);
        assignmentTable.getColumnModel().getColumn(2).setPreferredWidth(140);
        assignmentTable.getColumnModel().getColumn(2).setCellRenderer(new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object value, boolean isSelected,
                                                           boolean hasFocus, int row, int column) {
                Component c = super.getTableCellRendererComponent(t, value, isSelected, hasFocus, row, column);
                // A value of the row is only shown; a typed one is black.
                boolean typed = assignment.getOrDefault(fields.get(row).id, MailMerge.NONE) == MailMerge.INPUT;
                if (!isSelected)
                    c.setForeground(typed ? t.getForeground() : UIManager.getColor("Label.disabledForeground"));
                setToolTipText(typed ? I18n.t("mailmerge.input.tip") : null);
                return c;
            }
        });
        assignmentTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int row = assignmentTable.rowAtPoint(e.getPoint());
                if (e.getClickCount() == 2 && row >= 0 && assignmentTable.columnAtPoint(e.getPoint()) == 2
                        && isLongInput(row))
                    editLongInput(row);
            }
        });
        assignmentTable.setToolTipText(I18n.t("mailmerge.assignment.tip"));
        JScrollPane assignmentScroll = new JScrollPane(assignmentTable);
        assignmentScroll.setPreferredSize(new Dimension(400, 170));
        form.row("", assignmentScroll);
        JButton addFields = new JButton(I18n.t("mailmerge.missing.add"));
        addFields.setToolTipText(I18n.t("mailmerge.missing.add.tip"));
        addFields.addActionListener(e -> addDataFields());
        missingColumns.setForeground(UIManager.getColor("Label.disabledForeground"));
        missingRow.add(missingColumns, BorderLayout.CENTER);
        missingRow.add(addFields, BorderLayout.EAST);
        missingRow.setVisible(false);
        form.row("", missingRow);

        form.section(I18n.t("mailmerge.rows"));
        rowsTable.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        rowsTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        rowsTable.setFillsViewportHeight(true);
        rowsTable.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object value, boolean isSelected, boolean hasFocus,
                                                           int row, int column) {
                Component c = super.getTableCellRendererComponent(t, value, isSelected, hasFocus, row, column);
                boolean error = column == STATUS && row < rowErrors.size() && !rowErrors.get(row).isEmpty();
                setToolTipText(error ? String.join("\n", rowErrors.get(row)) : null);
                if (!isSelected)
                    c.setForeground(!error ? t.getForeground()
                            : errorMode() == MailMergeJob.Errors.EMPTY ? WARNING_COLOR : ERROR_COLOR);
                return c;
            }
        });
        rowsTable.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                // The values of the row in the list of the fields.
                assignmentModel.fireTableRowsUpdated(0, Math.max(0, fields.size() - 1));
                previewTimer.restart();
            }
        });
        JScrollPane rowsScroll = new JScrollPane(rowsTable);
        rowsScroll.setPreferredSize(new Dimension(400, 220));
        JButton all = new JButton(I18n.t("mailmerge.rows.all"));
        all.addActionListener(e -> checkAll(true));
        JButton none = new JButton(I18n.t("mailmerge.rows.none"));
        none.addActionListener(e -> checkAll(false));
        rowRange.setToolTipText(I18n.t("mailmerge.rows.range.tip"));
        onChange(rowRange, this::rangeTyped);
        JPanel rowButtons = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 0));
        rowButtons.add(all);
        rowButtons.add(none);
        if (storeIn != null) {
            JButton onlyCustomers = new JButton(I18n.t("mailmerge.contacts.customers"));
            onlyCustomers.setToolTipText(I18n.t("mailmerge.contacts.customers.tip"));
            onlyCustomers.addActionListener(e -> checkCustomers());
            rowButtons.add(onlyCustomers);
        }
        rowButtons.add(new JLabel(I18n.t("mailmerge.rows.range")));
        rowButtons.add(rowRange);
        rowButtons.add(rowsCount);
        JPanel rows = new JPanel(new BorderLayout(0, 4));
        rows.add(rowsScroll, BorderLayout.CENTER);
        rows.add(rowButtons, BorderLayout.SOUTH);
        form.growingRow("", rows);

        form.section(I18n.t("mailmerge.output"));
        chooseFolder.addActionListener(e -> chooseFolder());
        if (storeIn != null) {
            // Each letter goes into the business; the file with all letters into its fixed folder.
            perRow.setSelected(false);
            combined.setSelected(false);
            JLabel storedHint = new JLabel(I18n.t("mailmerge.contacts.stored"));
            form.row("", storedHint);
            combined.setToolTipText(I18n.t("mailmerge.contacts.combined.tip"));
            combined.addActionListener(e -> updateState());
            form.row("", combined);
            form.row(I18n.t("mailmerge.folder"), folder);
        } else {
            folder.setToolTipText(I18n.t("mailmerge.folder.tip"));
            form.row(I18n.t("mailmerge.folder"), withButtons(folder, chooseFolder));
            perRow.setToolTipText(I18n.t("mailmerge.perRow.tip"));
            perRow.addActionListener(e -> updateState());
            form.row("", perRow);
            JButton insert = new JButton(I18n.t("template.text.insert"));
            insert.addActionListener(e -> {
                if (opened != null)
                    FieldMenu.create(pattern, opened.layout().fields()).show(insert, 0, insert.getHeight());
            });
            pattern.setToolTipText(I18n.t("mailmerge.pattern.tip"));
            onChange(pattern, () -> previewTimer.restart());
            form.row(I18n.t("mailmerge.pattern"), withButtons(pattern, insert));
            patternExample.setForeground(UIManager.getColor("Label.disabledForeground"));
            form.row("", patternExample);
            combined.setToolTipText(I18n.t("mailmerge.combined.tip"));
            combined.addActionListener(e -> updateState());
            form.row("", combined);
        }
        form.row(I18n.t("mailmerge.combinedName"), combinedName);
        duplex.setToolTipText(I18n.t("mailmerge.duplex.tip"));
        form.row("", duplex);
        errors.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected,
                                                          boolean hasFocus) {
                return super.getListCellRendererComponent(list, I18n.t("mailmerge.errors."
                        + ((MailMergeJob.Errors) value).name().toLowerCase(Locale.ROOT)), index, isSelected, hasFocus);
            }
        });
        try {
            errors.setSelectedItem(MailMergeJob.Errors.valueOf(Preferences.getInstance().getString(PREF_ERRORS,
                    MailMergeJob.Errors.SKIP.name())));
        } catch (IllegalArgumentException e) {
            errors.setSelectedItem(MailMergeJob.Errors.SKIP);
        }
        errors.setToolTipText(I18n.t("mailmerge.errors.tip"));
        errors.addActionListener(e -> {
            Preferences.getInstance().set(PREF_ERRORS, errorMode().name());
            rowsTable.repaint();
            previewTimer.restart();
        });
        form.compactRow(I18n.t("mailmerge.errors"), errors);

        FormPanel.alignCaptions(top, senderForm, form);
        JPanel column = new JPanel();
        column.setLayout(new BoxLayout(column, BoxLayout.Y_AXIS));
        for (FormPanel f : List.of(top, senderForm, form)) {
            f.setAlignmentX(Component.LEFT_ALIGNMENT);
            column.add(f);
        }
        return column;
    }

    // ---------------------------------------------------------------------------------------------- sender

    private void businessChanged() {
        Business business = businessChooser.business();
        senderChooser.setBusiness(business);
        List<Party> identities = PartyChooser.identities(business);
        if (identities.stream().noneMatch(p -> p.sameIdentity(sender))) {
            sender.copyFrom(identities.isEmpty() ? new Party() : identities.get(0));
            senderChooser.selectMatching();
        }
        senderChanged();
    }

    private void senderChanged() {
        String name = sender.fullName();
        String place = ((sender.zip == null ? "" : sender.zip) + " " + (sender.city == null ? "" : sender.city)).trim();
        String text = name == null ? I18n.t("letter.sender.none")
                : String.join(", ", Stream.of(name, sender.street, place)
                .filter(v -> v != null && !v.isBlank()).toList());
        senderSummary.setText(text);
        senderSummary.setToolTipText(text);
        computeRows();
        previewTimer.restart();
    }

    /**
     * The sender for the template: that of a letter, null for another kind.
     */
    private Party sender() {
        return opened != null && LetterDocument.ID.equals(opened.layout().document) ? sender : null;
    }

    private static JPanel withButtons(JComponent field, JButton... buttons) {
        JPanel row = new JPanel(new BorderLayout(6, 0));
        row.add(field, BorderLayout.CENTER);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 0));
        for (JButton b : buttons)
            right.add(b);
        row.add(right, BorderLayout.EAST);
        return row;
    }

    private static void onChange(JTextField field, Runnable action) {
        field.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                action.run();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                action.run();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                action.run();
            }
        });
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
        generate.setToolTipText(I18n.t("mailmerge.generate.tip"));
        generate.addActionListener(e -> generate());
        JButton close = new JButton(I18n.t("common.close"));
        close.addActionListener(e -> close());
        JPanel right = new JPanel(new FlowLayout(FlowLayout.TRAILING, 8, 0));
        right.add(generate);
        right.add(close);
        JPanel row = new JPanel(new BorderLayout());
        row.add(right, BorderLayout.EAST);
        return row;
    }

    private void updateState() {
        editTemplate.setEnabled(templateFile != null);
        pattern.setEnabled(perRow.isSelected());
        combinedName.setEnabled(combined.isSelected());
        duplex.setEnabled(combined.isSelected());
        int count = 0;
        for (boolean b : checked)
            if (b)
                ++count;
        rowsCount.setText(table == null ? "" : I18n.t("mailmerge.rows.count", count, checked.size()));
        rowRange.setEnabled(table != null);
        if (!syncingRange) {
            syncingRange = true;
            rowRange.setText(MailMerge.ranges(checked));
            rowRange.putClientProperty("JComponent.outline", null);
            rowRange.setToolTipText(I18n.t("mailmerge.rows.range.tip"));
            syncingRange = false;
        }
        if (storeIn != null) {
            folder.setEnabled(combined.isSelected());
            generate.setEnabled(!running && opened != null && table != null && count > 0
                    && (!combined.isSelected() || !folder.getText().isEmpty()));
            return;
        }
        generate.setEnabled(!running && opened != null && table != null && count > 0 && !folder.getText().isEmpty()
                && (perRow.isSelected() || combined.isSelected()));
    }

    // ---------------------------------------------------------------------------------------------- template

    private void selectTemplate(Path file) {
        TemplateFile.Template t;
        FileState state;
        try {
            if (BlankTemplate.isBlank(DocumentTypes.LETTER, file))
                BlankTemplate.create(DocumentTypes.LETTER);
            // First: a change that comes after this is noticed.
            state = FileState.of(file);
            t = TemplateFiles.open(this, file);
        } catch (Exception e) {
            Log.exception(e);
            JOptionPane.showMessageDialog(this, I18n.t("layoutEditor.openFailed", Errors.reason(e)), getTitle(),
                    JOptionPane.ERROR_MESSAGE);
            return;
        }
        if (t == null)
            return;
        if (storeIn != null && !LetterDocument.ID.equals(t.layout().document)) {
            // Only a letter has a recipient and can be stored as a letter of the business.
            JOptionPane.showMessageDialog(this, I18n.t("mailmerge.contacts.letterOnly", file.getFileName()),
                    getTitle(), JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (!MailMerge.supports(t.layout().document)) {
            JOptionPane.showMessageDialog(this, I18n.t("mailmerge.kindNotSupported", file.getFileName()), getTitle(),
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        // What was typed for the template before is remembered for it.
        remember();
        inputs.clear();
        templateFile = file.toAbsolutePath();
        opened = t;
        templateState = state;
        senderForm.setVisible(LetterDocument.ID.equals(t.layout().document));
        templateName.setText(BlankTemplate.isBlank(DocumentTypes.LETTER, file) ? I18n.t("letter.template.blank")
                : file.getFileName().toString());
        templateName.setToolTipText(templateFile.toString());
        String stem = templateStem();
        if (combinedName.getText().isBlank())
            combinedName.setText(I18n.t("mailmerge.combinedName.default", stem));
        if (pattern.getText().isBlank())
            pattern.setText(MailMerge.defaultPattern(t.layout(), stem));
        fieldsChanged();
    }

    /**
     * The name of the template file without ".pdf", for the names of the files; "Letter" for the empty page.
     */
    private String templateStem() {
        if (BlankTemplate.isBlank(DocumentTypes.LETTER, templateFile))
            return I18n.t("mailmerge.blankLetter.stem");
        String name = templateFile.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    /**
     * The menu of New…: a general template, a letter template, or a letter on the empty page, which needs no template
     * of its own.
     */
    private JPopupMenu newMenu() {
        JPopupMenu menu = new JPopupMenu();
        JMenuItem general = new JMenuItem(I18n.t("mailmerge.new.general"));
        general.setVisible(storeIn == null);
        general.setToolTipText(I18n.t("mailmerge.new.general.tip"));
        general.addActionListener(e -> {
            Path file = LayoutEditorDialog.createForMailMerge(this, table);
            if (file != null)
                selectTemplate(file);
        });
        menu.add(general);
        JMenuItem letter = new JMenuItem(I18n.t("mailmerge.new.letter"));
        letter.setToolTipText(I18n.t("mailmerge.new.letter.tip"));
        letter.addActionListener(e -> {
            Path file = LayoutEditorDialog.create(this, DocumentTypes.LETTER);
            if (file != null)
                selectTemplate(file);
        });
        menu.add(letter);
        JMenuItem blank = new JMenuItem(I18n.t("mailmerge.new.blankLetter"));
        blank.setToolTipText(I18n.t("mailmerge.new.blankLetter.tip"));
        blank.addActionListener(e -> selectTemplate(BlankTemplate.file(DocumentTypes.LETTER)));
        menu.add(blank);
        return menu;
    }

    /**
     * Shows the columns that fill no field, if the template and the data file are there.
     */
    private void updateMissing() {
        List<String> names = new ArrayList<>();
        if (opened != null && table != null)
            for (DataField d : MailMerge.missingDataFields(opened.layout(), table, assignment.values()))
                names.add(d.name());
        missingRow.setVisible(!names.isEmpty());
        if (names.isEmpty())
            return;
        String list = String.join(", ", names.subList(0, Math.min(5, names.size())))
                + (names.size() > 5 ? ", …" : "");
        missingColumns.setText(I18n.t("mailmerge.missing", names.size(), list));
        missingColumns.setToolTipText(String.join(", ", names));
    }

    /**
     * Opens the template in the layout editor with a data field for each column that fills no field. They are in the
     * template after Save; then they are placed or put into a text.
     */
    private void addDataFields() {
        if (opened == null || table == null)
            return;
        List<DataField> add = MailMerge.missingDataFields(opened.layout(), table, assignment.values());
        Path saved = add.isEmpty() ? null : LayoutEditorDialog.edit(this, templateFile, add);
        if (saved != null)
            selectTemplate(saved);
    }

    private void editTemplate() {
        if (templateFile == null)
            return;
        Path saved = LayoutEditorDialog.edit(this, templateFile);
        // Read again: the data fields and texts may have changed. It may also be saved under another name.
        selectTemplate(saved != null ? saved : templateFile);
    }

    /**
     * The fields of the template or the columns changed: the assignment the program proposes.
     */
    private void fieldsChanged() {
        if (opened == null)
            return;
        fields = MailMerge.fields(opened.layout());
        assignment.clear();
        assignment.putAll(MailMerge.assign(opened.layout(), fields,
                table == null ? List.of() : table.columns()));
        restore();
        MailMerge.defaultInputs(opened.layout(), printed()).forEach(inputs::putIfAbsent);
        assignmentModel.fireTableDataChanged();
        updateMissing();
        computeRows();
        updateState();
        previewTimer.restart();
    }

    // ---------------------------------------------------------------------------------------------- data

    private void chooseData() {
        JFileChooser chooser = new JFileChooser();
        String dir = Preferences.getInstance().getString(PREF_DATA_DIR, null);
        if (dir != null)
            chooser.setCurrentDirectory(new File(dir));
        List<String> extensions = DataSources.extensions();
        chooser.setFileFilter(new FileNameExtensionFilter(I18n.t("mailmerge.data.files"),
                extensions.toArray(new String[0])));
        chooser.setDialogTitle(I18n.t("mailmerge.data.choose"));
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION)
            return;
        Path file = chooser.getSelectedFile().toPath();
        if (file.getParent() != null)
            Preferences.getInstance().set(PREF_DATA_DIR, file.getParent().toString());
        loadData(file);
    }

    /**
     * Reads a data file with the options detected in it.
     */
    private void loadData(Path file) {
        // A file only a plugin reads, e.g. Excel: it is installed on demand.
        PluginDescriptor plugin = DataSources.plugin(file);
        if (plugin != null) {
            String name = file.getFileName().toString();
            if (!PluginsDialog.install(this, plugin, name.substring(name.lastIndexOf('.') + 1)))
                return;
        }
        DataSource s = DataSources.of(file);
        if (s == null) {
            JOptionPane.showMessageDialog(this, I18n.t("mailmerge.data.unknown", file.getFileName()), getTitle(),
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        List<DataSource.Option> options;
        try {
            options = s.options(file, I18n.getLocale());
        } catch (Exception e) {
            Log.exception(e);
            JOptionPane.showMessageDialog(this, I18n.t("mailmerge.data.failed", Errors.reason(e)), getTitle(),
                    JOptionPane.ERROR_MESSAGE);
            return;
        }
        dataFile = file;
        source = s;
        dataName.setText(file.getFileName().toString());
        dataName.setToolTipText(file.toString());
        optionValues.clear();
        optionsPanel.removeAll();
        for (DataSource.Option o : options) {
            optionValues.put(o.id(), o.value());
            JComboBox<DataSource.Choice> combo = new JComboBox<>(o.choices().toArray(new DataSource.Choice[0]));
            combo.setRenderer(new DefaultListCellRenderer() {
                @Override
                public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                              boolean isSelected, boolean hasFocus) {
                    String text = value instanceof DataSource.Choice c ? c.label() : "";
                    return super.getListCellRendererComponent(list, text, index, isSelected, hasFocus);
                }
            });
            for (DataSource.Choice c : o.choices())
                if (c.value().equals(o.value()))
                    combo.setSelectedItem(c);
            combo.addActionListener(e -> {
                if (combo.getSelectedItem() instanceof DataSource.Choice c) {
                    optionValues.put(o.id(), c.value());
                    readData();
                }
            });
            optionsPanel.add(new JLabel(o.label()));
            optionsPanel.add(combo);
        }
        optionsPanel.revalidate();
        optionsPanel.repaint();
        readData();
    }

    /**
     * Reads the data file with the chosen options. All rows are printed at first.
     */
    private void readData() {
        if (dataFile == null || source == null)
            return;
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        try {
            // First: a change that comes after this is noticed.
            dataState = FileState.of(dataFile);
            table = source.read(dataFile, optionValues);
        } catch (Exception e) {
            Log.exception(e);
            table = null;
            JOptionPane.showMessageDialog(this, I18n.t("mailmerge.data.failed", Errors.reason(e)), getTitle(),
                    JOptionPane.ERROR_MESSAGE);
        } finally {
            setCursor(null);
        }
        tableChanged();
    }

    /**
     * Shows the {@link #contacts} as the data.
     */
    private void showContacts() {
        dataName.setText(I18n.t("mailmerge.contacts.data", contacts.size()));
        table = MailMerge.contacts(contacts);
        tableChanged();
    }

    /**
     * Reads the template and the data again if they were changed since they were read, e.g. a data file in another
     * program or a contact in the main window. The user looks at the new ones first then.
     *
     * @return True if the documents can be made.
     */
    private boolean isCurrent() {
        List<String> changes = new ArrayList<>();
        try {
            if (templateState.isChanged()) {
                FileState before = templateState;
                selectTemplate(templateFile);
                if (templateState == before)
                    // It can't be used, the user was told.
                    return false;
                changes.add(I18n.t("mailmerge.template.changed"));
            }
        } catch (IOException e) {
            // It is read already, and the documents get what the preview shows.
            Log.debug("Template %s: %s", templateFile, e.getMessage());
        }
        try {
            Path file = storeIn == null ? dataFile : storeIn.contactsFile();
            if (dataState.isChanged()) {
                if (!Files.exists(file))
                    throw new NoSuchFileException(file.toString());
                FileState state = FileState.of(file);
                DataTable before = table;
                Map<String, Integer> assigned = new LinkedHashMap<>(assignment);
                if (storeIn == null) {
                    table = source.read(dataFile, optionValues);
                    tableChanged();
                } else {
                    contacts = InvoiceData.loadParties(file);
                    showContacts();
                }
                keepAssignment(assigned, before);
                dataState = state;
                changes.add(I18n.t("mailmerge.data.changed"));
            }
        } catch (Exception e) {
            Log.exception(e);
            if (JOptionPane.showConfirmDialog(this, I18n.t("mailmerge.data.gone", Errors.reason(e)), getTitle(),
                    JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION)
                return false;
        }
        if (changes.isEmpty())
            return true;
        JOptionPane.showMessageDialog(this, String.join("\n\n", changes), getTitle(),
                JOptionPane.INFORMATION_MESSAGE);
        return false;
    }

    /**
     * The data was read again: each field keeps its column, by the name of the column. A field the program found no
     * column for before gets the one that is proposed now.
     *
     * @param assigned The assignment before.
     * @param before   The data it belongs to.
     */
    private void keepAssignment(Map<String, Integer> assigned, DataTable before) {
        Map<String, Integer> proposed = MailMerge.assign(opened.layout(), fields, before.columns());
        for (String id : assignment.keySet()) {
            int source = assigned.getOrDefault(id, MailMerge.NONE);
            if (source == MailMerge.NONE && proposed.getOrDefault(id, MailMerge.NONE) == MailMerge.NONE)
                continue;
            int now = source < 0 ? source : table.columns().indexOf(before.columns().get(source));
            if (source < 0 || now >= 0)
                assignment.put(id, now);
        }
        assignmentModel.fireTableDataChanged();
        updateMissing();
        computeRows();
    }

    /**
     * Shows the rows of the {@link #table}, all checked, and proposes the assignment.
     */
    private void tableChanged() {
        checked.clear();
        if (table != null)
            for (int i = 0; i < table.rows().size(); ++i)
                checked.add(true);
        rowsModel.fireTableStructureChanged();
        rowsTable.getColumnModel().getColumn(CHECK).setPreferredWidth(30);
        rowsTable.getColumnModel().getColumn(NUMBER).setPreferredWidth(45);
        rowsTable.getColumnModel().getColumn(STATUS).setPreferredWidth(160);
        for (int c = FIRST_COLUMN; c < rowsTable.getColumnCount(); ++c)
            rowsTable.getColumnModel().getColumn(c).setPreferredWidth(110);
        if (table != null && !table.rows().isEmpty())
            rowsTable.getSelectionModel().setSelectionInterval(0, 0);
        fieldsChanged();
        computeRows();
        updateState();
    }

    /**
     * The text of the rows was changed: the rows it names are checked. A text that isn't a list of rows is marked and
     * changes nothing.
     */
    private void rangeTyped() {
        if (syncingRange || table == null)
            return;
        List<Integer> rows;
        try {
            rows = MailMerge.rows(rowRange.getText(), checked.size());
        } catch (IllegalArgumentException e) {
            rowRange.putClientProperty("JComponent.outline", "error");
            rowRange.setToolTipText(Errors.reason(e));
            return;
        }
        rowRange.putClientProperty("JComponent.outline", null);
        rowRange.setToolTipText(I18n.t("mailmerge.rows.range.tip"));
        for (int i = 0; i < checked.size(); ++i)
            checked.set(i, rows.contains(i));
        syncingRange = true;
        try {
            // Not fireTableDataChanged: the selected row stays, and with it the preview.
            if (!checked.isEmpty())
                rowsModel.fireTableRowsUpdated(0, checked.size() - 1);
            updateState();
        } finally {
            syncingRange = false;
        }
    }

    /**
     * Checks the contacts that are customers, see {@link #showForContacts}.
     */
    private void checkCustomers() {
        for (int i = 0; i < checked.size(); ++i) {
            Party p = contacts.get(i);
            checked.set(i, customers.stream().anyMatch(c -> c.sameIdentity(p)));
        }
        rowsModel.fireTableDataChanged();
        updateState();
    }

    private void checkAll(boolean value) {
        Collections.fill(checked, value);
        rowsModel.fireTableDataChanged();
        updateState();
    }

    /**
     * Reads the values of all rows, to show which can't be printed.
     */
    private void computeRows() {
        rowErrors.clear();
        if (table != null) {
            for (List<Object> cells : table.rows())
                rowErrors.add(opened == null ? List.of() : MailMerge.row(opened.layout(), assignment, inputs, sender(), table, cells,
                        numbers(), printed(), LocalDate.now()).errors());
        }
        rowsModel.fireTableRowsUpdated(0, Math.max(0, rowErrors.size() - 1));
    }

    private MailMerge.Numbers numbers() {
        return (MailMerge.Numbers) numbers.getSelectedItem();
    }

    private Locale printed() {
        return (Locale) language.getSelectedItem();
    }

    /**
     * The name of a choice of a field: a column, none or today.
     */
    private String columnName(int column) {
        if (column == MailMerge.NONE)
            return I18n.t("mailmerge.column.none");
        if (column == MailMerge.TODAY)
            return I18n.t("mailmerge.column.today");
        if (column == MailMerge.INPUT)
            return I18n.t("mailmerge.column.input");
        return table != null && column < table.columns().size() ? table.columns().get(column) : "";
    }

    /**
     * The editor of the column of a field: none, today for a date, and the columns.
     */
    private TableCellEditor columnEditor(FieldDef field) {
        List<Integer> choices = new ArrayList<>();
        choices.add(MailMerge.NONE);
        if (field.format == FieldDef.Format.DATE)
            choices.add(MailMerge.TODAY);
        choices.add(MailMerge.INPUT);
        if (table != null)
            for (int i = 0; i < table.columns().size(); ++i)
                choices.add(i);
        JComboBox<Integer> combo = new JComboBox<>(choices.toArray(new Integer[0]));
        combo.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected,
                                                          boolean hasFocus) {
                return super.getListCellRendererComponent(list, value instanceof Integer i ? columnName(i) : "",
                        index, isSelected, hasFocus);
            }
        });
        return new DefaultCellEditor(combo);
    }

    // ---------------------------------------------------------------------------------------------- output

    private void chooseFolder() {
        JFileChooser chooser = new JFileChooser();
        String dir = Preferences.getInstance().getString(PREF_TARGET_DIR, null);
        if (dir != null)
            chooser.setCurrentDirectory(new File(dir));
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setDialogTitle(I18n.t("mailmerge.folder.choose"));
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION)
            return;
        Path dirPath = chooser.getSelectedFile().toPath().toAbsolutePath();
        Preferences.getInstance().set(PREF_TARGET_DIR, dirPath.toString());
        setFolder(dirPath);
    }

    private void setFolder(Path dir) {
        folder.setText(dir.toString());
        folder.setToolTipText(dir.toString());
        updateState();
    }

    /**
     * The rows that are printed, in their order.
     */
    private List<Integer> checkedRows() {
        List<Integer> rows = new ArrayList<>();
        for (int i = 0; i < checked.size(); ++i)
            if (checked.get(i))
                rows.add(i);
        return rows;
    }

    private void generate() {
        if (opened == null || table == null || (folder.getText().isEmpty() && storeIn == null) || !isCurrent())
            return;
        Layout layout = opened.layout();
        String filePattern = null;
        if (perRow.isSelected()) {
            filePattern = pattern.getText();
            try {
                MailMerge.checkFileName(filePattern, layout);
            } catch (IllegalArgumentException e) {
                JOptionPane.showMessageDialog(this, I18n.t("mailmerge.pattern.error", Errors.reason(e)), getTitle(),
                        JOptionPane.WARNING_MESSAGE);
                return;
            }
        }
        String all = null;
        if (combined.isSelected()) {
            all = combinedName.getText().strip().replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_");
            if (all.isEmpty()) {
                JOptionPane.showMessageDialog(this, I18n.t("mailmerge.combinedName.empty"), getTitle(),
                        JOptionPane.WARNING_MESSAGE);
                return;
            }
            if (!all.toLowerCase(Locale.ROOT).endsWith(".pdf"))
                all += ".pdf";
        }
        // Letters into a business need the folder only for the file with all of them.
        Path target = folder.getText().isEmpty() || (storeIn != null && all == null) ? null
                : Path.of(folder.getText());
        if (storeIn != null && target != null) {
            try {
                storeIn.createFolder(target);
            } catch (IOException e) {
                Log.exception(e);
                JOptionPane.showMessageDialog(this, I18n.t("mailmerge.contacts.folderFailed", target, Errors.reason(e)),
                        getTitle(), JOptionPane.ERROR_MESSAGE);
                return;
            }
        }
        if ((storeIn == null || all != null) && (target == null || !Files.isDirectory(target))) {
            JOptionPane.showMessageDialog(this, I18n.t("mailmerge.folder.missing", target), getTitle(),
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        MailMergeJob job = new MailMergeJob(opened.letterhead(), layout, templateStem(), table, checkedRows(),
                assignment, inputs, sender(), numbers(), printed(), LEVEL,
                new MailMergeJob.Output(target, all, filePattern, combined.isSelected() && duplex.isSelected()),
                LocalDate.now());
        job.setErrors(errorMode());
        if (storeIn != null)
            job.storeIn(storeIn, BlankTemplate.isBlank(DocumentTypes.LETTER, templateFile) ? null
                    : templateFile.getFileName().toString());
        if (errorMode() == MailMergeJob.Errors.STOP) {
            List<MailMergeJob.RowResult> wrong = job.valueErrors();
            if (!wrong.isEmpty()) {
                List<String> lines = new ArrayList<>();
                for (MailMergeJob.RowResult r : wrong)
                    lines.add(I18n.t("mailmerge.summary.row", r.row(), String.join("; ", r.errors())));
                showDetails(I18n.t("mailmerge.errors.found", wrong.size()), lines, JOptionPane.WARNING_MESSAGE);
                return;
            }
        }
        List<Path> existing = job.existingFiles();
        if (!existing.isEmpty()) {
            String[] choices = {I18n.t("mailmerge.existing.overwrite"), I18n.t("mailmerge.existing.skip"),
                    I18n.t("common.cancel")};
            int answer = JOptionPane.showOptionDialog(this, I18n.t("mailmerge.existing", existing.size(), target),
                    getTitle(), JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, choices, choices[2]);
            if (answer == 0)
                job.setExisting(MailMergeJob.Existing.OVERWRITE);
            else if (answer == 1)
                job.setExisting(MailMergeJob.Existing.SKIP);
            else
                return;
        }
        remember();
        run(job, target);
    }

    /**
     * Makes the documents in the background, with a progress dialog that can stop it, and shows what happened.
     */
    private void run(MailMergeJob job, Path target) {
        running = true;
        stop = false;
        updateState();
        ProgressMonitor monitor = new ProgressMonitor(this, I18n.t("mailmerge.progress"), null, 0, job.size());
        monitor.setMillisToDecideToPopup(0);
        monitor.setMillisToPopup(0);
        List<MailMergeJob.RowResult> results = new ArrayList<>();
        new SwingWorker<Path, Integer>() {
            private boolean stopped;

            @Override
            protected Path doInBackground() throws Exception {
                try {
                    while (job.hasNext()) {
                        if (monitor.isCanceled() || stop) {
                            stopped = true;
                            return null;
                        }
                        MailMergeJob.RowResult r = job.next();
                        synchronized (results) {
                            results.add(r);
                        }
                        publish(results.size());
                    }
                    return job.finish();
                } finally {
                    job.close();
                }
            }

            @Override
            protected void process(List<Integer> chunks) {
                int n = chunks.get(chunks.size() - 1);
                monitor.setProgress(n);
                monitor.setNote(I18n.t("mailmerge.progress.note", n, job.size()));
            }

            @Override
            protected void done() {
                monitor.close();
                running = false;
                updateState();
                Path all = null;
                String failure = null;
                try {
                    all = get();
                } catch (Exception e) {
                    Log.exception(e);
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    failure = Errors.reason(cause);
                }
                List<MailMergeJob.RowResult> copy;
                synchronized (results) {
                    copy = List.copyOf(results);
                }
                if (stored != null && job.written() > 0)
                    stored.run();
                showSummary(job, copy, all, stopped, failure, target);
            }
        }.execute();
    }

    private MailMergeJob.Errors errorMode() {
        return (MailMergeJob.Errors) errors.getSelectedItem();
    }

    /**
     * A message with a list below it, e.g. of the rows with errors.
     */
    private void showDetails(String text, List<String> lines, int type) {
        JTextArea area = new JTextArea(String.join("\n", lines), Math.min(12, lines.size() + 1), 60);
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        JOptionPane.showMessageDialog(this, new Object[]{text, new JScrollPane(area)}, getTitle(), type);
    }

    private void showSummary(MailMergeJob job, List<MailMergeJob.RowResult> results, Path all, boolean stopped,
                             String failure, Path target) {
        if (job.failed() != null) {
            // Nothing was written.
            MailMergeJob.RowResult r = job.failed();
            showDetails(I18n.t("mailmerge.summary.nothing", r.row()), r.errors(), JOptionPane.WARNING_MESSAGE);
            return;
        }
        int made = job.written(), kept = 0;
        List<String> lines = new ArrayList<>();
        Set<String> notes = new LinkedHashSet<>();
        for (MailMergeJob.RowResult r : results) {
            if (r.made()) {
                if (r.exists())
                    ++kept;
            } else {
                lines.add(I18n.t("mailmerge.summary.row", r.row(), String.join("; ", r.errors())));
            }
            notes.addAll(r.notes());
        }
        StringBuilder text = new StringBuilder(I18n.t("mailmerge.summary.made", made, job.size()));
        if (kept > 0)
            text.append('\n').append(I18n.t("mailmerge.summary.kept", kept));
        if (all != null)
            text.append('\n').append(I18n.t("mailmerge.summary.combined", all.getFileName()));
        if (stopped)
            text.append('\n').append(I18n.t(job.hasCombined() ? "mailmerge.summary.stopped"
                    : "mailmerge.summary.canceled"));
        if (failure != null)
            text.append('\n').append(I18n.t("mailmerge.summary.failed", failure));
        if (storeIn != null && made > 0 && job.failed() == null)
            text.append('\n').append(I18n.t("mailmerge.contacts.summary"));
        List<Object> message = new ArrayList<>();
        message.add(text.toString());
        if (!lines.isEmpty() || !notes.isEmpty()) {
            List<String> details = new ArrayList<>(lines);
            details.addAll(notes);
            JTextArea area = new JTextArea(String.join("\n", details), Math.min(12, details.size() + 1), 60);
            area.setEditable(false);
            area.setLineWrap(true);
            area.setWrapStyleWord(true);
            message.add(new JScrollPane(area));
        }
        int type = lines.isEmpty() && failure == null ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE;
        if (target == null) {
            // The letters are in the business, there is no folder to show.
            JOptionPane.showMessageDialog(this, message.toArray(), getTitle(), type);
            return;
        }
        String[] choices = {I18n.t("mailmerge.summary.openFolder"), I18n.t("common.close")};
        int answer = JOptionPane.showOptionDialog(this, message.toArray(), getTitle(), JOptionPane.DEFAULT_OPTION,
                type, null, choices, choices[0]);
        if (answer == 0)
            LinkHandlerFactory.open(LinkHandlerFactory.folder(target), this);
    }

    // ---------------------------------------------------------------------------------------------- preview

    /**
     * The row the preview shows: the selected one, else the first that is printed, else the first. -1 if there is
     * none.
     */
    private int previewRow() {
        int view = rowsTable.getSelectedRow();
        if (view >= 0)
            return rowsTable.convertRowIndexToModel(view);
        List<Integer> rows = checkedRows();
        if (!rows.isEmpty())
            return rows.get(0);
        return table == null || table.rows().isEmpty() ? -1 : 0;
    }

    /**
     * Makes the document of the row of the preview in the background and shows it with the problems below.
     */
    private void renderPreview() {
        previewTimer.stop();
        if (opened == null)
            return;
        final int gen = ++generation;
        final byte[] letterhead = opened.letterhead();
        final Layout layout = opened.layout();
        final int row = previewRow();
        final DataTable data = table;
        final Map<String, Integer> assigned = Map.copyOf(assignment);
        final Map<String, String> typed = Map.copyOf(inputs);
        final Party from = sender() == null ? null : copy(sender);
        final MailMerge.Numbers style = numbers();
        final Locale lang = printed();
        final String filePattern = perRow.isSelected() ? pattern.getText() : null;
        final float dpi = pages.renderDpi();
        new SwingWorker<Object[], Void>() {
            @Override
            protected Object[] doInBackground() throws Exception {
                MailMerge.Row values;
                if (data == null || row < 0) {
                    // Without data: what is typed, and the names of the other data fields.
                    values = MailMerge.row(layout, assigned, typed, from, null, List.of(), style, lang, LocalDate.now());
                    MailMerge.sample(layout, values.content(), lang);
                } else {
                    values = MailMerge.row(layout, assigned, typed, from, data, data.rows().get(row), style, lang,
                            LocalDate.now());
                }
                String name = null;
                if (filePattern != null) {
                    try {
                        name = MailMerge.fileName(filePattern, layout, values.content(), lang);
                    } catch (IllegalArgumentException e) {
                        name = I18n.t("mailmerge.pattern.error", Errors.reason(e));
                    }
                }
                TemplateEngine.Result r = MailMerge.render(letterhead, layout, values.content(), lang, LEVEL);
                PagesView.Rendered rendered = r.pdf() == null ? null : PagesView.render(r.pdf(), dpi);
                return new Object[]{r, rendered, values.errors(), name};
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
                        pages.setMessage(I18n.t("mailmerge.noPreview"));
                    showFindings(r.problems(), (List<String>) result[2], errorMode());
                    String name = (String) result[3];
                    patternExample.setText(name == null ? " " : I18n.t("mailmerge.pattern.example",
                            name.isEmpty() ? "–" : name));
                } catch (Exception e) {
                    Log.exception(e);
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    pages.setMessage(I18n.t("mailmerge.previewFailed", Errors.reason(cause)));
                    showFindings(List.of(), List.of(), errorMode());
                }
            }
        }.execute();
    }

    private void showFindings(List<Problem> problems, List<String> valueErrors, MailMergeJob.Errors mode) {
        findings.removeAll();
        // With EMPTY the row is printed as the preview shows it, without these values.
        Problem.Severity severity = mode == MailMergeJob.Errors.EMPTY ? Problem.Severity.WARNING
                : Problem.Severity.ERROR;
        for (String e : valueErrors)
            findings.add(TemplateStep.row(TemplateStep.icon(severity), mode == MailMergeJob.Errors.EMPTY
                    ? I18n.t("mailmerge.emptied", e) : e));
        for (Problem p : problems)
            findings.add(TemplateStep.row(TemplateStep.icon(p.severity()), p.message()));
        findings.revalidate();
        findings.repaint();
    }

    private static Party copy(Party p) {
        Party c = new Party();
        c.copyFrom(p);
        return c;
    }

    // ---------------------------------------------------------------------------------------------- inputs

    /**
     * True if the field of a row of the list of fields is typed and may have several lines: it is edited in a
     * dialog.
     */
    private boolean isLongInput(int row) {
        FieldDef f = fields.get(row);
        return assignment.getOrDefault(f.id, MailMerge.NONE) == MailMerge.INPUT && f.kind == FieldDef.Kind.BLOCK;
    }

    /**
     * Edits a typed text of several lines, with the fields of the row it may contain.
     */
    private void editLongInput(int row) {
        FieldDef f = fields.get(row);
        JTextArea area = new JTextArea(inputs.getOrDefault(f.id, ""), 10, 50);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        JButton insert = new JButton(I18n.t("template.text.insert"));
        insert.addActionListener(e -> FieldMenu.create(area, opened.layout().fields()).show(insert, 0,
                insert.getHeight()));
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
        buttons.add(insert);
        JPanel panel = new JPanel(new BorderLayout(0, 6));
        panel.add(new JLabel(I18n.t("mailmerge.input.tip")), BorderLayout.NORTH);
        panel.add(new JScrollPane(area), BorderLayout.CENTER);
        panel.add(buttons, BorderLayout.SOUTH);
        String name = String.valueOf(assignmentModel.getValueAt(row, 0));
        if (JOptionPane.showConfirmDialog(this, panel, name, JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE)
                == JOptionPane.OK_OPTION)
            assignmentModel.setValueAt(area.getText(), row, 2);
    }

    /**
     * Remembers the assignment and the inputs of the template, see {@link MailMergeSettings}.
     */
    private void remember() {
        if (templateFile != null)
            MailMergeSettings.write(templateFile, assignment, inputs, table);
    }

    private void restore() {
        MailMergeSettings.restore(templateFile, assignment, inputs, table);
    }

    @Override
    public void dispose() {
        remember();
        super.dispose();
    }

    // ---------------------------------------------------------------------------------------------- tables

    /**
     * The fields and their columns.
     */
    private final class AssignmentModel extends AbstractTableModel {
        @Override
        public int getRowCount() {
            return fields.size();
        }

        @Override
        public int getColumnCount() {
            return 3;
        }

        @Override
        public String getColumnName(int column) {
            return I18n.t(column == 0 ? "mailmerge.assignment.field" : column == 1 ? "mailmerge.assignment.column"
                    : "mailmerge.assignment.value");
        }

        @Override
        public Object getValueAt(int row, int column) {
            FieldDef f = fields.get(row);
            int source = assignment.getOrDefault(f.id, MailMerge.NONE);
            if (column == 1)
                return source;
            if (column == 2) {
                if (source == MailMerge.INPUT)
                    return inputs.getOrDefault(f.id, "").replace('\n', ' ');
                if (source == MailMerge.TODAY)
                    return LocalDate.now().toString();
                int r = previewRow();
                if (source < 0 || table == null || r < 0)
                    return "";
                Object cell = table.rows().get(r).get(source);
                return cell instanceof BigDecimal b ? b.toPlainString() : cell == null ? "" : cell.toString();
            }
            return MailMerge.label(opened.layout(), f);
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            return column == 1 || (column == 2 && assignment.getOrDefault(fields.get(row).id, MailMerge.NONE)
                    == MailMerge.INPUT && !isLongInput(row));
        }

        @Override
        public void setValueAt(Object value, int row, int column) {
            String id = fields.get(row).id;
            if (column == 1 && value instanceof Integer i) {
                assignment.put(id, i);
                updateMissing();
            } else if (column == 2 && value != null) {
                inputs.put(id, value.toString());
            } else {
                return;
            }
            fireTableRowsUpdated(row, row);
            computeRows();
            previewTimer.restart();
        }
    }

    /**
     * The rows of the data file: printed or not, number, status and the cells.
     */
    private final class RowsModel extends AbstractTableModel {
        @Override
        public int getRowCount() {
            return table == null ? 0 : table.rows().size();
        }

        @Override
        public int getColumnCount() {
            return table == null ? FIRST_COLUMN : FIRST_COLUMN + table.columns().size();
        }

        @Override
        public String getColumnName(int column) {
            return switch (column) {
                case CHECK -> "";
                case NUMBER -> I18n.t("mailmerge.rows.number");
                case STATUS -> I18n.t("mailmerge.rows.status");
                default -> table.columns().get(column - FIRST_COLUMN);
            };
        }

        @Override
        public Class<?> getColumnClass(int column) {
            return column == CHECK ? Boolean.class : column == NUMBER ? Integer.class : Object.class;
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            return column == CHECK;
        }

        @Override
        public Object getValueAt(int row, int column) {
            return switch (column) {
                case CHECK -> checked.get(row);
                case NUMBER -> row + 1;
                case STATUS -> row >= rowErrors.size() ? "" : rowErrors.get(row).isEmpty()
                        ? I18n.t("mailmerge.rows.ok") : rowErrors.get(row).get(0);
                default -> {
                    Object cell = table.rows().get(row).get(column - FIRST_COLUMN);
                    yield cell instanceof BigDecimal b ? b.toPlainString() : cell == null ? "" : cell.toString();
                }
            };
        }

        @Override
        public void setValueAt(Object value, int row, int column) {
            if (column == CHECK && value instanceof Boolean b) {
                checked.set(row, b);
                fireTableCellUpdated(row, column);
                updateState();
            }
        }
    }
}
