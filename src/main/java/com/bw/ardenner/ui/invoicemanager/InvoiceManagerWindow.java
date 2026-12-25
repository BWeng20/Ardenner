package com.bw.ardenner.ui.invoicemanager;

import com.bw.ardenner.Errors;
import com.bw.ardenner.ui.LinkHandlerFactory;
import com.bw.ardenner.FileState;
import com.bw.ardenner.FolderWatcher;
import com.bw.ardenner.I18n;
import com.bw.ardenner.Log;
import com.bw.ardenner.PdfStandardProfile;
import com.bw.ardenner.Preferences;
import com.bw.ardenner.SafeFile;
import com.bw.ardenner.invoice.CashDiscount;
import com.bw.ardenner.invoice.EInvoice;
import com.bw.ardenner.invoice.InvoiceData;
import com.bw.ardenner.invoice.InvoiceEntry;
import com.bw.ardenner.invoice.InvoiceFiles;
import com.bw.ardenner.invoice.InvoiceFinding;
import com.bw.ardenner.invoice.InvoiceScan;
import com.bw.ardenner.invoice.InvoiceStatus;
import com.bw.ardenner.invoice.Party;
import com.bw.ardenner.invoice.PartyPresets;
import com.bw.ardenner.invoice.Salutations;
import com.bw.ardenner.invoice.Role;
import com.bw.ardenner.invoicemanager.BankStatement;
import com.bw.ardenner.invoicemanager.Business;
import com.bw.ardenner.invoicemanager.BusinessSettings;
import com.bw.ardenner.invoicemanager.Contacts;
import com.bw.ardenner.invoicemanager.CsvExport;
import com.bw.ardenner.invoicemanager.EmailTexts;
import com.bw.ardenner.invoicemanager.InvoiceDraft;
import com.bw.ardenner.invoicemanager.Ledger;
import com.bw.ardenner.invoicemanager.ReminderLevel;
import com.bw.ardenner.invoicemanager.TypedInvoice;
import com.bw.ardenner.invoicemanager.VCards;
import com.bw.ardenner.letter.LetterData;
import com.bw.ardenner.letter.LetterFiles;
import com.bw.ardenner.toast.Toast;
import com.bw.ardenner.toast.ToastType;
import com.bw.ardenner.toast.Toaster;
import com.bw.ardenner.ui.ColorTabs;
import com.bw.ardenner.ui.LafStyle;
import com.bw.ardenner.ui.UI;
import com.bw.ardenner.ui.UnsavedWork;
import com.bw.ardenner.ui.invoice.EInvoiceWizard;
import com.bw.ardenner.ui.invoice.BusinessChooser;
import com.bw.ardenner.ui.invoice.DateField;
import com.bw.ardenner.ui.invoice.InvoiceContext;
import com.bw.ardenner.ui.invoice.InvoiceFileWindow;
import com.bw.ardenner.ui.invoice.PartyChooser;
import com.bw.ardenner.ui.invoice.PartySettingsDialog;
import com.bw.ardenner.ui.invoice.ValidationDialog;
import com.bw.ardenner.ui.invoicelist.InvoiceTable;
import com.bw.ardenner.ui.letter.LetterContext;
import com.bw.ardenner.ui.letter.LetterWizard;
import com.bw.ardenner.ui.mailmerge.MailMergeDialog;
import com.bw.ardenner.ui.wizard.WizardHost;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.KeyStroke;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.Image;
import java.awt.KeyboardFocusManager;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * The main window of Ardenner Invoice Manager: the business chooser at the top, its invoices, contacts and settings below.
 * The wizards of Ardenner run in it: their presets come from the business, and what they make is stored in its folder.
 */
public final class InvoiceManagerWindow extends JFrame implements WizardHost, UnsavedWork {

    private static final String WELCOME = "welcome";
    private static final String BUSINESS = "business";
    /**
     * Identifiers of the tabs and of their views.
     */
    private static final String TAB_OVERVIEW = "overview";
    private static final String TAB_INVOICES = "invoices";
    private static final String TAB_RECEIVED = "received";
    private static final String TAB_LETTERS = "letters";
    private static final String TAB_CONTACTS = "contacts";
    private static final String TAB_TEMPLATES = "templates";
    private static final String TAB_SETTINGS = "settings";

    private Business business;
    private List<InvoiceFiles> invoices = List.of();
    private List<InvoiceFiles> received = List.of();
    private List<Letter> letters = List.of();
    /**
     * What was read from the letters, by file, with the time the file was changed: a letter is read only once.
     */
    private final Map<Path, CachedLetter> letterCache = new HashMap<>();
    private List<Party> contacts = List.of();
    private Ledger ledger = new Ledger();
    private Map<Path, InvoiceStatus> statuses = Map.of();
    /**
     * The invoices that aren't finished, the last one first.
     */
    private List<InvoiceDraft> drafts = List.of();
    /**
     * The names of the businesses in the chooser, by folder.
     */
    private final Map<String, String> businessNames = new HashMap<>();
    /**
     * The {@link Business#signature()} when the files were read last: if it changes, they are read again.
     */
    private long signature;
    private boolean checking;
    /**
     * True if a change was reported while {@link #checking}: it is checked once more afterwards.
     */
    private boolean recheck;
    /**
     * Watches the folder of the open business with its subfolders: a file stored or changed by another program, e.g.
     * in the file manager, is noticed after a few seconds, see {@link #checkForChanges}.
     */
    private FolderWatcher watcher;
    private final Toaster toaster = new Toaster();
    /**
     * The message what can't be read, and its text, null if everything could be read the last time, see
     * {@link #showProblems}.
     */
    private Toast cannotRead;
    private String cannotReadText;
    /**
     * Milliseconds until something that couldn't be read is read again.
     */
    private static final int PAUSE = 10_000;
    /**
     * Reads again what couldn't be read: a file another program had locked doesn't change when it is free again.
     */
    private final Timer retry = new Timer(PAUSE, e -> reload(true));
    /**
     * The documents that couldn't be read the last time, and the pause because of them, see {@link #readAgain}.
     */
    private Set<Path> unreadable = Set.of();
    private int pause = PAUSE;
    /**
     * The day the status of the invoices was calculated for.
     */
    private LocalDate shownDay;
    /**
     * Shows the status anew on the next day: invoices get overdue also while the window is just open.
     */
    private final Timer nextDay = new Timer(60_000, e -> checkDay());
    /**
     * True if contacts couldn't get their customer numbers the last time: the user is told only once.
     */
    private boolean notNumbered;
    /**
     * How many jobs the user waits for run in the background, see {@link #waiting}.
     */
    private int jobs;

    /**
     * @param modified     The time of the PDF.
     * @param dataModified The time of its data, 0 without data. -1 if they couldn't be read: the next time they are.
     */
    private record CachedLetter(long modified, long dataModified, Letter letter) {
    }

    private final JComboBox<String> chooser = new JComboBox<>();
    private boolean filling;
    /**
     * Shows the drafts, only there if there are some.
     */
    private final JButton draftsButton = new JButton();
    private final JButton newInvoice = new JButton(I18n.t("manager.newInvoice"));
    private final JButton newLetter = new JButton(I18n.t("manager.newLetter"));
    /**
     * The entries of the menu that need an open business.
     */
    private final JMenuItem backupItem = new JMenuItem(I18n.t("manager.settings.backup"));
    private final JMenuItem closeItem = new JMenuItem(I18n.t("manager.settings.close"));
    private final CardLayout cards = new CardLayout();
    private final JPanel center = new JPanel(cards);
    private final List<ColorTabs.Spec> specs = List.of(
            tab(TAB_OVERVIEW, "/svg/tab-overview.svg", 0x4A7FC1),
            tab(TAB_INVOICES, "/svg/tab-invoice.svg", 0x2E9C94),
            tab(TAB_RECEIVED, "/svg/tab-received.svg", 0x5E9E52),
            tab(TAB_LETTERS, "/svg/tab-letters.svg", 0x8A63B8),
            tab(TAB_CONTACTS, "/svg/tab-contacts.svg", 0xD9962B),
            tab(TAB_TEMPLATES, "/svg/tab-templates.svg", 0xB0577A),
            // The settings of the business at the bottom: the tabs above hold its documents and contacts.
            ColorTabs.BOTTOM,
            tab(TAB_SETTINGS, "/svg/tab-settings.svg", 0x6E7C8C));
    private final ColorTabs tabs = new ColorTabs(specs);
    private final CardLayout viewCards = new CardLayout();
    /**
     * The view of the selected tab.
     */
    private final JPanel views = new JPanel(viewCards);
    private final OverviewView overviewView = new OverviewView(this);
    private final InvoicesView invoicesView = new InvoicesView(this);
    private final ReceivedView receivedView = new ReceivedView(this);
    private final LettersView lettersView = new LettersView(this);
    private final ContactsView contactsView = new ContactsView(this);
    private final TemplatesView templatesView = new TemplatesView(this);
    private final SettingsView settingsView = new SettingsView(this);
    /**
     * Counts the scans of the invoices: only the result of the last one is shown.
     */
    private int scan;
    /**
     * True until the result of the last scan is shown.
     */
    private boolean reading;
    /**
     * The document an e-mail is created with once the lists are read, null for none, see {@link #email(Path)}.
     */
    private Path emailWhenRead;
    /**
     * The document that is selected once the lists are read, null for none, see {@link #reloadAndSelect}.
     */
    private Path selectWhenRead;
    /**
     * Unlocks the business when the program ends while the window is open.
     */
    private final Thread unlockAtEnd = new Thread(() -> {
        Business m = business;
        if (m != null)
            m.unlock();
    });

    public InvoiceManagerWindow() {
        super(I18n.t("manager.app"));
        Image icon = UI.applicationIcon();
        if (icon != null)
            setIconImage(icon);
        // Also when the program is ended otherwise, e.g. by Exit in a PDF window.
        Runtime.getRuntime().addShutdownHook(unlockAtEnd);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                if (!mayClose())
                    return;
                release();
                // Only this window: PDF windows may still be open in the program.
                UI.windowClosed();
            }

            @Override
            public void windowActivated(WindowEvent e) {
                checkForChanges();
                // The layout editor is a dialog: a template it saved is shown when the window is active again.
                if (business != null && TAB_TEMPLATES.equals(tabs.selected()))
                    templatesView.read();
            }
        });

        setJMenuBar(createMenuBar());
        JPanel content = new JPanel(new BorderLayout());
        content.add(createHeader(), BorderLayout.NORTH);
        views.add(overviewView, TAB_OVERVIEW);
        views.add(invoicesView, TAB_INVOICES);
        views.add(receivedView, TAB_RECEIVED);
        views.add(lettersView, TAB_LETTERS);
        views.add(contactsView, TAB_CONTACTS);
        views.add(templatesView, TAB_TEMPLATES);
        views.add(settingsView, TAB_SETTINGS);
        views.setBorder(BorderFactory.createEmptyBorder(4, 8, 0, 0));
        tabs.addChangeListener(this::showView);
        showView();
        JPanel businessPanel = new JPanel(new BorderLayout());
        businessPanel.add(tabs, BorderLayout.WEST);
        businessPanel.add(views, BorderLayout.CENTER);
        center.add(createWelcome(), WELCOME);
        center.add(businessPanel, BUSINESS);
        content.add(center, BorderLayout.CENTER);
        setContentPane(content);
        setSize(1240, 800);
        setMinimumSize(new Dimension(900, 560));
        UI.place(this, null);
        toaster.attachFrame(this);
        // Messages don't cover them, e.g. after a test e-mail with an option that isn't saved yet.
        toaster.setRightControls(settingsView.buttons);
        retry.setRepeats(false);
        nextDay.start();
        getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_F5, 0), "reload");
        getRootPane().getActionMap().put("reload", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                reload();
            }
        });
        fillChooser();
        showBusiness();
    }

    /**
     * On a new day: shows the status anew, and the settings, which have the next number of the year.
     */
    private void checkDay() {
        if (business == null || LocalDate.now().equals(shownDay))
            return;
        showStatus();
        if (!settingsView.isChanged())
            reloadSettings();
    }

    /**
     * Shows the wait cursor as long as a job runs that the user waits for.
     */
    private void waiting(boolean on) {
        jobs += on ? 1 : -1;
        setCursor(jobs > 0 ? Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR) : Cursor.getDefaultCursor());
    }

    // ---------------------------------------------------------------- parts of the window

    private JPanel createHeader() {
        chooser.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected, boolean cellHasFocus) {
                String text = value == null ? "" : displayName((String) value);
                Component c = super.getListCellRendererComponent(list, text, index, isSelected, cellHasFocus);
                if (c instanceof JLabel l)
                    l.setToolTipText(value == null ? null : value.toString());
                return c;
            }
        });
        chooser.setPrototypeDisplayValue("XXXXXXXXXXXXXXXXXXXXXXXXXXXXXX");
        chooser.setToolTipText(I18n.t("manager.chooser.tip"));
        chooser.addActionListener(e -> {
            if (!filling && chooser.getSelectedItem() instanceof String folder
                    && (business == null || !business.folder().equals(Path.of(folder).toAbsolutePath().normalize()))) {
                if (canLeaveSettings())
                    open(Path.of(folder));
                else
                    fillChooser();
            }
        });
        draftsButton.setToolTipText(I18n.t("manager.drafts.tip"));
        draftsButton.addActionListener(e -> DraftsDialog.show(this));
        draftsButton.setVisible(false);
        newInvoice.addActionListener(e -> newInvoice());
        newLetter.addActionListener(e -> newLetter());

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 0));
        JLabel caption = new JLabel(I18n.t("manager.business"));
        LafStyle.font(caption, "Label.font", Font.BOLD, 1f);
        left.add(caption);
        left.add(chooser);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.TRAILING, 6, 0));
        right.add(draftsButton);
        right.add(newInvoice);
        right.add(newLetter);
        JPanel header = new JPanel(new BorderLayout());
        header.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        header.add(left, BorderLayout.WEST);
        header.add(right, BorderLayout.EAST);
        return header;
    }

    /**
     * The menu bar: the businesses (new, open, back up, close) and the options, the language of the program as in
     * the PDF windows.
     */
    private JMenuBar createMenuBar() {
        JMenu businessMenu = new JMenu(I18n.t("manager.menu.business"));
        JMenuItem create = new JMenuItem(I18n.t("manager.create"));
        create.setToolTipText(I18n.t("menu.wizards.newBusiness.tip"));
        create.addActionListener(e -> createBusiness());
        JMenuItem openOther = new JMenuItem(I18n.t("manager.open"));
        openOther.setToolTipText(I18n.t("manager.open.tip"));
        openOther.addActionListener(e -> chooseBusiness());
        backupItem.setToolTipText(I18n.t("manager.settings.backup.tip"));
        backupItem.addActionListener(e -> backup());
        closeItem.setToolTipText(I18n.t("manager.settings.close.tip"));
        closeItem.addActionListener(e -> closeBusinessByUser());
        businessMenu.add(create);
        businessMenu.add(openOther);
        businessMenu.addSeparator();
        businessMenu.add(backupItem);
        businessMenu.add(closeItem);
        JMenu options = new JMenu(I18n.t("menu.options"));
        options.add(UI.createLanguageMenu(this));
        options.add(UI.createColoredTabsItem());
        JMenuBar bar = new JMenuBar();
        bar.add(businessMenu);
        bar.add(options);
        bar.add(UI.createHelpMenu(getRootPane(), toaster, "invoice-manager"));
        return bar;
    }

    /**
     * Asks about letters that are being written, a mail merge that is running and settings that aren't saved, before the
     * window is closed or the program ends.
     */
    @Override
    public boolean mayClose() {
        if ((getExtendedState() & Frame.ICONIFIED) != 0)
            setExtendedState(getExtendedState() & ~Frame.ICONIFIED);
        toFront();
        return UnsavedWork.mayCloseOwned(this) && canLeaveSettings();
    }

    /**
     * True if the settings of the open business were changed but not saved.
     */
    public boolean hasUnsavedSettings() {
        return business != null && settingsView.isChanged();
    }

    private static ColorTabs.Spec tab(String id, String symbol, int color) {
        return new ColorTabs.Spec(id, I18n.t("manager.tab." + id), symbol, new Color(color));
    }

    /**
     * Shows the view of the selected tab.
     */
    private void showView() {
        String id = tabs.selected();
        viewCards.show(views, id);
        if (TAB_TEMPLATES.equals(id) && business != null)
            templatesView.read();
    }

    private void showTab(String id) {
        tabs.select(id);
        showView();
    }

    private JPanel createWelcome() {
        JPanel box = new JPanel();
        box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
        JLabel title = new JLabel(I18n.t("manager.welcome.title"), SwingConstants.CENTER);
        LafStyle.font(title, "Label.font", Font.BOLD, 1.6f);
        title.setAlignmentX(Component.CENTER_ALIGNMENT);
        JLabel text = new JLabel("<html><div style='text-align:center;width:420px'>" + I18n.t("manager.welcome.text")
                + "</div></html>", SwingConstants.CENTER);
        text.setAlignmentX(Component.CENTER_ALIGNMENT);
        // With the symbol of the business wizard, the first step of a new user.
        JButton create = new JButton(I18n.t("manager.create"), UI.getIcon("svg/card-business", 32));
        create.setToolTipText(I18n.t("menu.wizards.newBusiness.tip"));
        create.addActionListener(e -> createBusiness());
        JButton openOther = new JButton(I18n.t("manager.open"));
        openOther.addActionListener(e -> chooseBusiness());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 0));
        buttons.add(create);
        buttons.add(openOther);
        buttons.setAlignmentX(Component.CENTER_ALIGNMENT);
        box.add(Box.createVerticalGlue());
        box.add(title);
        box.add(Box.createVerticalStrut(14));
        box.add(text);
        box.add(Box.createVerticalStrut(20));
        box.add(buttons);
        box.add(Box.createVerticalGlue());
        return box;
    }

    /**
     * The name of the business in the folder, as its settings have it; the folder name if they can't be read.
     */
    private String displayName(String folder) {
        String name = businessNames.get(folder);
        if (name == null)
            try {
                name = Business.open(Path.of(folder)).name();
                businessNames.put(folder, name);
            } catch (Exception e) {
                // Not kept: the next time they may be readable.
                Path p = Path.of(folder);
                name = p.getFileName() == null ? folder : p.getFileName().toString();
            }
        return name;
    }

    /**
     * Fills the chooser with the registered businesses that are there, and the open one, which is selected.
     */
    private void fillChooser() {
        filling = true;
        try {
            chooser.removeAllItems();
            for (String folder : Preferences.getInstance().getBusinesses()) {
                Path f = Path.of(folder).toAbsolutePath().normalize();
                if (f.equals(folder()) || Business.isBusiness(f))
                    chooser.addItem(f.toString());
            }
            chooser.setSelectedItem(business == null ? null : business.folder().toString());
            chooser.setEnabled(chooser.getItemCount() > 0);
        } finally {
            filling = false;
        }
    }

    private void showBusiness() {
        boolean open = business != null;
        cards.show(center, open ? BUSINESS : WELCOME);
        newInvoice.setEnabled(open);
        newLetter.setEnabled(open);
        backupItem.setEnabled(open);
        closeItem.setEnabled(open);
        setTitle(open ? I18n.t("manager.app") + " – " + business.name() : I18n.t("manager.app"));
    }

    // ---------------------------------------------------------------- opening and closing

    /**
     * Opens the business used last. If its folder is gone, e.g. on a drive that isn't connected yet, the user is told and
     * can try it again.
     */
    public void openLast() {
        List<String> recent = Preferences.getInstance().getBusinesses();
        if (recent.isEmpty())
            return;
        Path folder = Path.of(recent.get(0));
        try {
            Business.check(folder);
        } catch (IOException e) {
            toaster.toast(ToastType.WARNING, Toaster.UNTIL_CLOSED, "<html>" + I18n.t("manager.lastMissing",
                            UI.escapeHtml(Errors.reason(e))) + "</html>")
                    .addAction(I18n.t("manager.lastMissing.retry"), this::openLast);
            return;
        }
        open(folder);
    }

    /**
     * Closes the business and the window; the rest of the program goes on. Also before the window is made anew, e.g. after
     * the language was changed.
     */
    public void release() {
        closeBusiness();
        nextDay.stop();
        dispose();
        Runtime.getRuntime().removeShutdownHook(unlockAtEnd);
    }

    /**
     * The folder of the open business, null if none is open.
     */
    public Path folder() {
        return business == null ? null : business.folder();
    }

    /**
     * The tab that is shown, e.g. the invoices.
     */
    public String selectedTab() {
        return tabs.selected();
    }

    public void selectTab(String id) {
        showTab(id);
    }

    /**
     * Opens a business in the window, the one open before is closed. If another program seems to have it open, the user
     * decides.
     */
    public void open(Path folder) {
        Business m;
        try {
            m = Business.open(folder);
        } catch (Exception e) {
            Log.exception(e);
            JOptionPane.showMessageDialog(this, I18n.t("manager.openFailed", folder, Errors.reason(e)),
                    I18n.t("manager.app"), JOptionPane.ERROR_MESSAGE);
            // One whose folder is gone stays registered: the drive may only not be connected.
            if (Files.isDirectory(folder))
                Preferences.getInstance().removeBusiness(folder.toString());
            fillChooser();
            return;
        }
        String owner = m.lockOwner();
        if (owner != null && JOptionPane.showConfirmDialog(this, I18n.t("manager.locked", m.name(), owner),
                I18n.t("manager.app"), JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) {
            fillChooser();
            return;
        }
        closeBusiness();
        try {
            m.lock();
        } catch (IOException e) {
            Log.error("Can't write the lock of %s: %s", m.folder(), e.getMessage());
        }
        business = m;
        watcher = new FolderWatcher(m.folder(), true, () -> SwingUtilities.invokeLater(this::checkForChanges));
        watcher.start();
        businessNames.put(m.folder().toString(), m.name());
        Preferences.getInstance().addBusiness(m.folder().toString());
        fillChooser();
        showBusiness();
        reloadSettings();
        try {
            // The contacts already now, as reading the documents may take a while.
            contacts = InvoiceData.loadParties(m.contactsFile());
        } catch (IOException e) {
            // Told by reload().
            Log.debug("Contacts of %s: %s", m.folder(), e.getMessage());
        }
        contactsView.setData(contacts, invoices, statuses, ledger, letters);
        reload();
    }

    private void closeBusiness() {
        if (watcher != null) {
            watcher.stop();
            watcher = null;
        }
        if (business != null)
            business.unlock();
        business = null;
        invoices = List.of();
        received = List.of();
        letters = List.of();
        letterCache.clear();
        contacts = List.of();
        ledger = new Ledger();
        statuses = Map.of();
        showDrafts(List.of());
        emailWhenRead = null;
        selectWhenRead = null;
        settingsView.showIdentities(List.of());
        toaster.clear();
        cannotRead = null;
        cannotReadText = null;
        notNumbered = false;
        retry.stop();
    }

    private void createBusiness() {
        if (!canLeaveSettings())
            return;
        Business m = BusinessWizard.run(this);
        if (m != null)
            open(m.folder());
    }

    private void chooseBusiness() {
        if (!canLeaveSettings())
            return;
        JFileChooser fc = new JFileChooser(business == null ? null : business.folder().getParent().toFile());
        fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        fc.setDialogTitle(I18n.t("manager.open"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION)
            return;
        Path folder = fc.getSelectedFile().toPath();
        if (!Business.isBusiness(folder)) {
            JOptionPane.showMessageDialog(this, I18n.t("manager.noBusiness", folder), I18n.t("manager.open"),
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        open(folder);
    }

    /**
     * The open business: the wizards offer its identities and contacts.
     */
    @Override
    public Business business() {
        return business;
    }

    // ---------------------------------------------------------------- data

    /**
     * What {@link #reload} read. What is null couldn't be read.
     */
    private static final class Read {
        List<InvoiceFiles> invoices;
        List<InvoiceDraft> drafts;
        List<InvoiceFiles> received;
        List<Letter> letters;
        Ledger ledger;
        List<Party> contacts;
        /**
         * Why something couldn't be read, each reason once.
         */
        final Set<String> problems = new LinkedHashSet<>();
        /**
         * True if the folder of the business is gone.
         */
        boolean gone;

        void failed(IOException e) {
            Log.exception(e);
            problems.add(Errors.reason(e));
        }

        /**
         * The documents that couldn't be read: they are in the lists, with the reason.
         */
        Set<Path> unreadable() {
            Set<Path> files = new HashSet<>();
            if (invoices != null)
                for (InvoiceFiles i : invoices)
                    if (!i.data().isReadable())
                        files.addAll(i.files());
            if (received != null)
                for (InvoiceFiles i : received)
                    if (!i.data().isReadable())
                        files.addAll(i.files());
            if (letters != null)
                for (Letter l : letters)
                    if (l.problem != null)
                        files.add(l.file);
            return files;
        }
    }

    /**
     * Reads everything again and shows it, see {@link #reload(boolean)}.
     */
    void reload() {
        reload(false);
    }

    /**
     * Reads everything again after an invoice or a letter was stored, and selects it: the buttons act on it, not on the
     * one that was selected before. Until it is read nothing is selected.
     */
    private void reloadAndSelect(Path document) {
        invoicesView.select(null);
        receivedView.select(null);
        lettersView.select(null);
        selectWhenRead = document;
        reload();
    }

    /**
     * Reads everything again in the background and shows it: the invoices, the received invoices, the letters, the
     * payments, the contacts and the settings. The page of the settings stays as it is while it has changes that aren't
     * saved.<br>
     * What can't be read stays as it was read last: the user is told and it is tried again after a while. If the folder
     * is gone, that is everything; the {@link #watcher} notices when it is back.
     *
     * @param quiet True if the user didn't ask for it.
     */
    private void reload(boolean quiet) {
        if (business == null)
            return;
        retry.stop();
        if (TAB_TEMPLATES.equals(tabs.selected()))
            templatesView.read();
        final Business m = business;
        final int count = ++scan;
        reading = true;
        final Map<Path, CachedLetter> cache = new HashMap<>(letterCache);
        if (!quiet)
            waiting(true);
        new SwingWorker<Read, Void>() {
            private long found;

            @Override
            protected Read doInBackground() throws Exception {
                Read r = read();
                if (!r.problems.isEmpty()) {
                    // Once more: a network drive may have been away for a moment only, or a file locked.
                    Thread.sleep(1000);
                    r = read();
                }
                return r;
            }

            private Read read() {
                // Before anything is read: a change made since then is found the next time.
                found = m.signature();
                Read r = new Read();
                try {
                    r.invoices = m.readInvoices();
                } catch (IOException e) {
                    r.failed(e);
                }
                try {
                    r.drafts = m.readDrafts();
                } catch (IOException e) {
                    r.failed(e);
                }
                try {
                    r.received = m.readReceived();
                } catch (IOException e) {
                    r.failed(e);
                }
                try {
                    r.letters = readLetters(m, cache);
                } catch (IOException e) {
                    r.failed(e);
                }
                try {
                    r.ledger = m.loadLedger();
                } catch (IOException e) {
                    r.failed(e);
                }
                try {
                    r.contacts = InvoiceData.loadParties(m.contactsFile());
                } catch (IOException e) {
                    r.failed(e);
                }
                try {
                    m.edit();
                    m.templateFiles();
                } catch (IOException e) {
                    r.failed(e);
                }
                try {
                    Business.check(m.folder());
                } catch (IOException e) {
                    // A folder that is gone looks empty, but the business still has its documents.
                    r = new Read();
                    r.gone = true;
                    r.failed(e);
                }
                return r;
            }

            @Override
            protected void done() {
                if (!quiet)
                    waiting(false);
                if (count != scan || m != business)
                    return;
                reading = false;
                signature = found;
                Path document = emailWhenRead, stored = selectWhenRead;
                emailWhenRead = null;
                selectWhenRead = null;
                Read r;
                try {
                    r = get();
                } catch (Exception e) {
                    UI.unexpectedError(e.getCause() == null ? e : e.getCause());
                    return;
                }
                if (r.invoices != null)
                    invoices = r.invoices;
                if (r.drafts != null)
                    showDrafts(r.drafts);
                if (r.received != null)
                    received = r.received;
                if (r.letters != null) {
                    letters = r.letters;
                    letterCache.clear();
                    letterCache.putAll(cache);
                }
                if (r.ledger != null)
                    ledger = r.ledger;
                if (r.contacts != null) {
                    contacts = r.contacts;
                    numberContacts();
                }
                showProblems(r, !quiet);
                readAgain(r);
                readSettings();
                if (!settingsView.isChanged())
                    reloadSettings();
                lettersView.setLetters(m.folder(), letters);
                showStatus();
                if (stored != null) {
                    invoicesView.select(stored);
                    receivedView.select(stored);
                    lettersView.select(stored);
                }
                if (document != null)
                    email(document);
            }
        }.execute();
    }

    /**
     * Says what of the business can't be read, until it can be read again: it is tried again by itself.
     *
     * @param again True to show the message anew although it is shown already, or was closed by the user.
     */
    private void showProblems(Read read, boolean again) {
        StringBuilder reasons = new StringBuilder();
        for (String p : read.problems)
            reasons.append(reasons.isEmpty() ? "" : "<br>").append(UI.escapeHtmlKeepLines(p));
        String text = reasons.isEmpty() ? null
                : I18n.t(read.gone ? "manager.cannotRead" : "manager.cannotRead.part", reasons);
        if (Objects.equals(text, cannotReadText) && (text == null || !again))
            return;
        cannotReadText = text;
        toaster.close(cannotRead);
        cannotRead = null;
        if (text != null)
            cannotRead = toaster.toast(ToastType.WARNING, Toaster.UNTIL_CLOSED, "<html>" + text + "</html>");
        else
            // Other businesses may have been on the same drive.
            fillChooser();
    }

    /**
     * Reads everything again after a while if something couldn't be read: no file changes when another program closes
     * it or a cloud drive is connected. For single documents the pause gets longer each time, they may be damaged.
     */
    private void readAgain(Read read) {
        Set<Path> files = read.unreadable();
        pause = files.equals(unreadable) ? Math.min(2 * pause, 60 * PAUSE) : PAUSE;
        unreadable = files;
        if (read.problems.isEmpty() && files.isEmpty())
            return;
        retry.setInitialDelay(read.problems.isEmpty() ? pause : PAUSE);
        retry.restart();
    }

    /**
     * A file with all letters of a mail merge, see {@link Business#mailMergeFolder()}: it is no letter, it shows its
     * subject from the document information of the PDF.
     */
    private static void mailMergeFile(Letter letter) {
        letter.recipient = I18n.t("manager.letters.mailMerge");
        try (PDDocument doc = Loader.loadPDF(letter.file.toFile())) {
            String subject = doc.getDocumentInformation().getSubject();
            letter.subject = subject == null || subject.isBlank() ? null : subject.strip();
        } catch (IOException e) {
            Log.debug("Mail merge file %s: %s", letter.file, e.getMessage());
        }
    }

    /**
     * Reads the letters; those in the cache that weren't changed come from it. The cache is updated.
     */
    private static List<Letter> readLetters(Business m, Map<Path, CachedLetter> cache) throws IOException {
        List<Letter> result = new ArrayList<>();
        List<Path> files = m.letterFiles();
        cache.keySet().retainAll(files);
        for (Path f : files) {
            long modified;
            try {
                modified = Files.getLastModifiedTime(f).toMillis();
            } catch (NoSuchFileException e) {
                // Removed since the folder was listed.
                continue;
            }
            // The data may come later than the PDF, e.g. from another computer.
            long dataModified = LetterFiles.dataFile(f).toFile().lastModified();
            CachedLetter c = cache.get(f);
            if (c == null || c.modified() != modified || c.dataModified() != dataModified) {
                LetterData d = null;
                String problem = null;
                try {
                    d = LetterFiles.read(f);
                } catch (IOException e) {
                    Log.debug("Letter %s: %s", f, e.getMessage());
                    problem = Errors.reason(e);
                    dataModified = -1;
                }
                LocalDate date = d != null && d.date != null ? d.date
                        : LocalDate.ofInstant(Instant.ofEpochMilli(modified), java.time.ZoneId.systemDefault());
                Letter letter = new Letter(f, date, d);
                letter.problem = problem;
                Path mailMerge = m.mailMergeFolder().toAbsolutePath().normalize();
                if (d == null && f.toAbsolutePath().normalize().startsWith(mailMerge))
                    mailMergeFile(letter);
                c = new CachedLetter(modified, dataModified, letter);
                cache.put(f, c);
            }
            result.add(c.letter());
        }
        return result;
    }

    /**
     * Looks in the background whether a file of the business was changed, e.g. by another program or in the folder, and
     * reads everything again if so. Called by the {@link #watcher} and when the window is activated; the program's own
     * changes are read already, they don't change the signature any more.
     */
    private void checkForChanges() {
        if (checking) {
            recheck = true;
            return;
        }
        if (business == null || !isShowing())
            return;
        final Business m = business;
        final long known = signature;
        checking = true;
        new SwingWorker<Long, Void>() {
            @Override
            protected Long doInBackground() {
                return m.signature();
            }

            @Override
            protected void done() {
                checking = false;
                try {
                    if (m == business && get() != known && known == signature)
                        reload(true);
                } catch (Exception e) {
                    Log.debug("Check for changes: %s", e.getMessage());
                }
                if (recheck) {
                    recheck = false;
                    checkForChanges();
                }
            }
        }.execute();
    }

    /**
     * Calculates the status of the invoices from the payments and shows it in all views, also when e-mails were
     * created.
     */
    private void showStatus() {
        LocalDate today = LocalDate.now();
        shownDay = today;
        statuses = ledger.status(invoices, business.paymentDays(), business.reminderLevels(), today);
        Map<Path, LocalDate> emails = emailDates();
        invoicesView.setEmails(emails);
        lettersView.setEmails(emails);
        invoicesView.setInvoices(invoices, statuses);
        contactsView.setData(contacts, invoices, statuses, ledger, letters);
        int due = 0;
        for (BusinessSettings.Recurring r : business.recurring())
            if (!r.next().isAfter(today))
                ++due;
        overviewView.setSummary(ledger.summary(invoices, statuses, today), due, business.recurring().size(),
                business.vatOnReceipts(), unreadable(invoices));
        receivedView.setInvoices(business.receivedFolder(), received, receivedStatus(today));
    }

    /**
     * How many files have no invoice data that can be read: they are in no sum and in no export.
     */
    private static int unreadable(List<InvoiceFiles> invoices) {
        int n = 0;
        for (InvoiceFiles i : invoices)
            if (!i.data().isReadable())
                ++n;
        return n;
    }

    /**
     * The status of the received invoices: paid if the ledger says so or nothing is to be paid, else open or overdue by the
     * due date.
     */
    private Map<Path, InvoiceStatus> receivedStatus(LocalDate today) {
        Map<Path, InvoiceStatus> result = new HashMap<>();
        for (InvoiceFiles i : received) {
            InvoiceEntry e = i.data();
            if (!e.isReadable() || e.gross() == null)
                continue;
            LocalDate paidOn = ledger.settledOn(key(e.file()));
            InvoiceStatus.State state = e.isCreditNote() ? InvoiceStatus.State.CREDIT_NOTE
                    : paidOn != null || e.payable().signum() <= 0 ? InvoiceStatus.State.PAID
                    : e.dueDate() != null && e.dueDate().isBefore(today) ? InvoiceStatus.State.OVERDUE
                    : InvoiceStatus.State.OPEN;
            boolean open = state.isOpen();
            result.put(e.file(), new InvoiceStatus(state, paidOn != null ? e.payable() : BigDecimal.ZERO,
                    BigDecimal.ZERO, open ? e.payable() : BigDecimal.ZERO, e.dueDate(), paidOn, 0, null, false));
        }
        return result;
    }

    /**
     * A file of the business as the ledger names it: relative to the folder, with "/".
     */
    private String key(Path file) {
        return key(business, file);
    }

    private static String key(Business b, Path file) {
        return b.folder().relativize(file.toAbsolutePath().normalize()).toString().replace('\\', '/');
    }

    Ledger ledger() {
        return ledger;
    }

    /**
     * The status of an invoice, null if it has none (e.g. it can't be read).
     */
    InvoiceStatus status(InvoiceEntry invoice) {
        return statuses.get(invoice.file());
    }

    /**
     * Notes a payment and saves the payments at once. The file is read again before: another program may have changed
     * it. If that noted a payment of this invoice, the user looks at it first: it may be the same one.
     *
     * @param seen The payments of the invoice the user saw while entering this one. The lists may have been read again
     *             since then.
     * @return False if it wasn't noted, the user was told.
     */
    boolean addPayment(Ledger.Payment payment, List<Ledger.Payment> seen) {
        Ledger l = readLedgerForChange();
        if (l == null)
            return false;
        if (!l.paymentsOf(payment.invoice()).equals(seen)) {
            ledger = l;
            showStatus();
            JOptionPane.showMessageDialog(activeWindow(), I18n.t("manager.payments.changed", payment.invoice()),
                    I18n.t("manager.app"), JOptionPane.WARNING_MESSAGE);
            return false;
        }
        l.add(payment);
        return saveLedger(l);
    }

    boolean removePayment(Ledger.Payment payment) {
        Ledger l = readLedgerForChange();
        if (l == null)
            return false;
        l.remove(payment);
        return saveLedger(l);
    }

    private Ledger readLedgerForChange() {
        try {
            return business.loadLedger();
        } catch (IOException e) {
            ledgerFailed(e);
            return null;
        }
    }

    private boolean saveLedger(Ledger l) {
        try {
            l.save(business.ledgerFile());
        } catch (IOException e) {
            ledgerFailed(e);
            return false;
        }
        ledger = l;
        showStatus();
        return true;
    }

    private void ledgerFailed(IOException e) {
        Log.exception(e);
        JOptionPane.showMessageDialog(activeWindow(), I18n.t("manager.ledgerFailed", business.ledgerFile(),
                Errors.reason(e)), I18n.t("manager.app"), JOptionPane.ERROR_MESSAGE);
    }

    /**
     * Shows the invoices of a status, e.g. the overdue ones.
     */
    void showInvoices(InvoicesView.Show what) {
        showTab(TAB_INVOICES);
        invoicesView.show(what);
    }

    /**
     * Starts a cancellation invoice for the invoice: the invoice wizard, with the data of the invoice as a credit note
     * that refers to it (BT-25), the next number and today as date. It is stored like every invoice when the wizard
     * is finished; from then on the invoice counts as cancelled.
     */
    void cancelInvoice(InvoiceFiles invoice) {
        InvoiceEntry e = invoice.data();
        if (JOptionPane.showConfirmDialog(this, I18n.t("manager.cancel.confirm", e.number()),
                I18n.t("manager.cancelInvoice"), JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION)
            return;
        InvoiceData data;
        try {
            byte[] xml = xmlOf(e.file());
            if (xml == null) {
                JOptionPane.showMessageDialog(this, I18n.t("manager.cancel.noXml", e.file().getFileName()),
                        I18n.t("manager.cancelInvoice"), JOptionPane.WARNING_MESSAGE);
                return;
            }
            data = InvoiceData.fromXml(xml);
        } catch (IOException ex) {
            Log.exception(ex);
            JOptionPane.showMessageDialog(this, I18n.t("manager.cancel.failed", e.number(), Errors.reason(ex)),
                    I18n.t("manager.cancelInvoice"), JOptionPane.ERROR_MESSAGE);
            return;
        }
        LocalDate today = LocalDate.now();
        data.documentCode = InvoiceData.TYPE_CREDIT_NOTE;
        data.precedingInvoice = e.number();
        data.number = business.proposeInvoiceNumber(today, Business.numbers(invoices));
        data.issueDate = today;
        data.dueDate = null;
        // A due date makes no sense, the terms say what happens with the amount (an invoice needs one of both).
        data.paymentTerms = I18n.t("manager.cancel.terms", e.number());
        data.cashDiscountPercent = null;
        data.cashDiscountDays = null;
        data.note = I18n.t("manager.cancel.note", e.number(),
                e.issueDate() == null ? "" : e.issueDate().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
                        .withLocale(I18n.getLocale())));
        new EInvoiceWizard().start(this, data, I18n.t("manager.cancel.name", e.number()), null);
    }

    /**
     * Writes a payment reminder for the invoice: the letter wizard, with the next level of the business as subject and
     * text, the customer as recipient and the invoice number as our reference. The letter starts in the language of the
     * customer, if it has none in the language of the last letter, as a new letter does; switched to the other language,
     * it gets the texts of the level in that one. The
     * reminder is noted when the letter is stored. After the last level, the last level is used again. If a reminder for
     * the invoice is being written already, its window comes to the front.
     */
    void remind(InvoiceFiles invoice) {
        InvoiceEntry e = invoice.data();
        if (business.reminderLevels().isEmpty()) {
            JOptionPane.showMessageDialog(this, I18n.t("manager.remind.noLevels"), I18n.t("manager.remind"),
                    JOptionPane.INFORMATION_MESSAGE);
            showTab(TAB_SETTINGS);
            settingsView.showReminders();
            return;
        }
        if (LetterWizard.showReminder(business, e.number().trim()))
            return;
        InvoiceStatus s = currentStatus(e);
        if (s == null)
            return;
        int level = Math.min(s.reminder() + 1, business.reminderLevels().size());
        ReminderLevel l = business.reminderLevels().get(level - 1);
        LocalDate today = LocalDate.now();
        Party customer = contactOf(invoice);
        String last = Preferences.getInstance().getString(Preferences.USER_PREF_LETTER_LANGUAGE,
                I18n.getLocale().getLanguage());
        Locale language = customer != null && customer.locale() != null ? customer.locale()
                : "en".equals(last) ? Locale.ENGLISH : Locale.GERMAN;
        Locale otherLanguage = language == Locale.ENGLISH ? Locale.GERMAN : Locale.ENGLISH;
        LetterData letter = new LetterData();
        letter.language = language.getLanguage();
        letter.date = today;
        letter.ourReference = e.number();
        ReminderLevel.Texts t = l.texts(language);
        letter.subject = l.fill(t.subject(), e, s, level, today, business.interestRate(), language);
        letter.body = l.fill(t.text(), e, s, level, today, business.interestRate(), language);
        LetterData other = new LetterData();
        other.language = otherLanguage.getLanguage();
        t = l.texts(otherLanguage);
        other.subject = l.fill(t.subject(), e, s, level, today, business.interestRate(), otherLanguage);
        other.body = l.fill(t.text(), e, s, level, today, business.interestRate(), otherLanguage);
        for (Party p : PartyChooser.identities(business))
            if (Party.sameName(p.fullName(), e.seller())) {
                letter.sender.copyFrom(p);
                break;
            }
        if (customer != null)
            letter.recipient.copyFrom(customer);
        else
            letter.recipient.name = e.buyer();
        new LetterWizard().start(this, letter, other, new Ledger.Reminder(e.number().trim(), today, level),
                business.letterPdfStandard());
    }

    /**
     * The letter of a payment reminder, null if there is none (e.g. it was deleted).
     */
    Letter letterOf(Ledger.Reminder reminder) {
        return Letter.of(reminder, letters);
    }

    /**
     * Removes a payment reminder, e.g. one that was noted for the wrong invoice. If its letter is found, the user
     * chooses whether it is deleted too (proposed).
     *
     * @param parent The window the question is shown over.
     * @return True if the reminder was removed.
     */
    boolean removeReminder(Component parent, Ledger.Reminder reminder) {
        Letter letter = letterOf(reminder);
        JCheckBox withLetter = new JCheckBox(I18n.t("manager.reminder.removeLetter",
                letter == null ? "" : letter.file.getFileName().toString()), true);
        Object message = I18n.t("manager.reminder.removeConfirm", reminder.level(), formatDate(reminder.date()),
                reminder.invoice());
        if (letter != null)
            message = new Object[]{message, withLetter};
        if (JOptionPane.showConfirmDialog(parent, message, I18n.t("manager.remind"), JOptionPane.YES_NO_OPTION)
                != JOptionPane.YES_OPTION)
            return false;
        Ledger l = readLedgerForChange();
        if (l == null)
            return false;
        // Another program may have removed it already.
        l.remove(reminder);
        if (!saveLedger(l))
            return false;
        if (letter != null && withLetter.isSelected()) {
            if (deleteFiles(filesOf(letter)))
                forget(letter.file, null);
            reload();
        }
        return true;
    }

    private static String formatDate(LocalDate date) {
        return date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(I18n.getLocale()));
    }

    /**
     * The invoice XML of the file: the file itself, or the one in the PDF. Null if the PDF has none.
     */
    private static byte[] xmlOf(Path file) throws IOException {
        if (!Files.exists(file))
            throw new IOException(I18n.t("load.notExist", file));
        if (file.getFileName().toString().toLowerCase().endsWith(".xml"))
            return Files.readAllBytes(file);
        try (PDDocument document = Loader.loadPDF(file.toFile())) {
            return EInvoice.extractXml(document).orElse(null);
        }
    }

    /**
     * The contacts as they are in the file now, e.g. to change and save them: what another program changed meanwhile is
     * in them.
     *
     * @return Null if they can't be read; the user was told.
     */
    private List<Party> readContacts() {
        try {
            List<Party> list = InvoiceData.loadParties(business.contactsFile());
            // After reading: a folder that is gone has no contacts, but the business still has them.
            Business.check(business.folder());
            return list;
        } catch (IOException e) {
            contactsFailed(e);
            return null;
        }
    }

    private void contactsFailed(IOException e) {
        Log.exception(e);
        JOptionPane.showMessageDialog(this, I18n.t("manager.contacts.cannotRead", business.contactsFile(),
                Errors.reason(e)), I18n.t("manager.app"), JOptionPane.ERROR_MESSAGE);
    }

    /**
     * Reads the address book again after it was changed here. If it can't be read, the contacts that were read last
     * stay.
     */
    private void reloadContacts() {
        List<Party> list = readContacts();
        if (list == null)
            return;
        contacts = list;
        numberContacts();
        contactsView.setData(contacts, invoices, statuses, ledger, letters);
    }

    /**
     * Gives contacts without customer number the next ones. If that can't be saved they stay without, it is tried again
     * when they are read the next time.
     */
    private void numberContacts() {
        if (!BusinessSettings.needNumbers(contacts)) {
            notNumbered = false;
            return;
        }
        BusinessSettings draft;
        try {
            List<Party> numbered = InvoiceData.loadParties(business.contactsFile());
            draft = business.edit();
            draft.assignCustomerNumbers(numbered);
            InvoiceData.saveParties(business.contactsFile(), numbered);
            contacts = numbered;
            notNumbered = false;
        } catch (IOException e) {
            Log.exception(e);
            if (!notNumbered)
                toast(ToastType.WARNING, I18n.t("manager.contacts.notNumbered", UI.escapeHtmlKeepLines(Errors.reason(e))));
            notNumbered = true;
            return;
        }
        try {
            business.save(draft);
        } catch (IOException e) {
            // Nothing is lost: numbers that contacts have already are skipped.
            Log.error("Customer numbers of %s: %s", business.folder(), e.getMessage());
        }
    }

    /**
     * Saves changed contacts, not those in use: just read, see {@link #readContacts}, or copies. Those without customer
     * number get one.
     *
     * @return False if they couldn't be written; the user was told.
     */
    private boolean saveContacts(List<Party> changed) {
        BusinessSettings draft = editSettings();
        if (draft == null)
            return false;
        boolean numbered = draft.assignCustomerNumbers(changed);
        try {
            InvoiceData.saveParties(business.contactsFile(), changed);
        } catch (IOException e) {
            Log.exception(e);
            JOptionPane.showMessageDialog(this, I18n.t("party.cannotSave", business.contactsFile(), Errors.reason(e)),
                    I18n.t("manager.app"), JOptionPane.ERROR_MESSAGE);
            return false;
        }
        // The contacts are saved now, also if the settings can't be: numbers that are used are skipped.
        if (numbered)
            saveSettings(draft);
        return true;
    }

    private void reloadSettings() {
        settingsView.load(business);
        showIdentities();
        settingsChanged(false);
    }

    /**
     * Shows the names of the own data on the page of the settings. If they can't be read, those read last stay.
     */
    private void showIdentities() {
        try {
            settingsView.showIdentities(readIdentities());
        } catch (IOException e) {
            Log.error("Own data of %s: %s", business.folder(), e.getMessage());
        }
    }

    private List<Party> readIdentities() throws IOException {
        List<Party> list = InvoiceData.loadParties(business.settingsFile());
        Business.check(business.folder());
        list.removeIf(p -> !p.hasRole(Role.SELLER));
        return list;
    }

    /**
     * Reads the settings file again, e.g. after another program changed it. If that fails, the business keeps the
     * settings it has; {@link #reload} tells the user.
     */
    private void readSettings() {
        try {
            business.reload();
        } catch (IOException e) {
            Log.debug("Settings of %s: %s", business.folder(), e.getMessage());
        }
        showBusiness();
    }

    /**
     * A draft of the settings to change, see {@link Business#edit}.
     *
     * @return Null if they can't be read; the user was told.
     */
    private BusinessSettings editSettings() {
        try {
            return business.edit();
        } catch (IOException e) {
            settingsFailed(e);
            return null;
        }
    }

    /**
     * Saves a changed draft. If that fails, it is dropped, the business goes on with the settings it has.
     *
     * @return False if it failed, the user was told.
     */
    private boolean saveSettings(BusinessSettings draft) {
        try {
            business.save(draft);
        } catch (IOException e) {
            settingsFailed(e);
            return false;
        }
        return true;
    }

    private void settingsFailed(IOException e) {
        Log.exception(e);
        JOptionPane.showMessageDialog(activeWindow(), I18n.t("manager.saveFailed", business.settingsFile(),
                Errors.reason(e)), I18n.t("manager.app"), JOptionPane.ERROR_MESSAGE);
    }

    // ---------------------------------------------------------------- actions of the views

    void newInvoice() {
        if (business != null)
            new EInvoiceWizard().start(this);
    }

    /**
     * The invoices that aren't finished.
     */
    List<InvoiceDraft> drafts() {
        return drafts;
    }

    private void showDrafts(List<InvoiceDraft> drafts) {
        this.drafts = drafts;
        draftsButton.setText(I18n.t("manager.drafts", drafts.size()));
        draftsButton.setVisible(!drafts.isEmpty());
    }

    /**
     * Opens a draft in the wizard, as it is now: the list may be older. If it is open already, its window comes to the
     * front.
     */
    void continueDraft(InvoiceDraft draft) {
        if (EInvoiceWizard.showDraft(draft.file))
            return;
        FileState opened;
        InvoiceDraft d;
        try {
            // First: a change that comes after this is noticed when the draft is stored.
            opened = FileState.of(draft.file);
            d = business.readDraft(draft.file);
        } catch (IOException e) {
            Log.exception(e);
            JOptionPane.showMessageDialog(this, I18n.t("drafts.cannotRead", Errors.reason(e)), I18n.t("drafts.title"),
                    JOptionPane.ERROR_MESSAGE);
            reload();
            return;
        }
        new EInvoiceWizard().start(this, d, opened);
    }

    /**
     * Deletes a draft after asking the user.
     *
     * @return False if it is still there.
     */
    boolean deleteDraft(InvoiceDraft draft) {
        if (EInvoiceWizard.showDraft(draft.file)) {
            JOptionPane.showMessageDialog(activeWindow(), I18n.t("drafts.isOpen"), I18n.t("drafts.title"),
                    JOptionPane.INFORMATION_MESSAGE);
            return false;
        }
        String customer = draft.problem != null ? null : draft.data.buyer.fullName();
        String question = customer == null ? I18n.t("drafts.deleteConfirm")
                : I18n.t("drafts.deleteConfirm.customer", customer, DraftsDialog.amount(draft));
        if (!confirmDelete(question) || !deleteFiles(List.of(draft.file)))
            return false;
        List<InvoiceDraft> left = new ArrayList<>(drafts);
        left.remove(draft);
        showDrafts(left);
        return true;
    }

    /**
     * A new invoice to the contact.
     */
    void newInvoice(Party contact) {
        if (business != null)
            new EInvoiceWizard().start(this, contact);
    }

    void newLetter() {
        if (business != null)
            new LetterWizard().start(this);
    }

    /**
     * A letter to several contacts, e.g. a Christmas greeting: the mail merge with the contacts of the business as
     * data. The letters are stored as letters of the business. Customers are the contacts with an invoice.
     */
    void mailMerge() {
        if (business == null)
            return;
        List<Party> customers = new ArrayList<>();
        for (Party p : contacts)
            if (!Contacts.invoicesOf(p, invoices).isEmpty())
                customers.add(p);
        try {
            MailMergeDialog.showForContacts(this, business, customers, lastSeller(), this::reload);
        } catch (IOException e) {
            contactsFailed(e);
        }
    }

    /**
     * Opens a stored letter to change it. Its files are read for it: the list may be older.
     */
    void editLetter(Letter letter) {
        FileState opened;
        LetterData data;
        try {
            // First: a change that comes after this is noticed when the letter is stored.
            opened = LetterFiles.state(letter.file);
            data = LetterFiles.read(letter.file);
            if (data == null)
                throw new IOException(I18n.t("load.notExist", LetterFiles.dataFile(letter.file)));
        } catch (IOException e) {
            Log.exception(e);
            JOptionPane.showMessageDialog(this, I18n.t("manager.letters.cannotRead", letter.file.getFileName(),
                    Errors.reason(e)), I18n.t("manager.app"), JOptionPane.ERROR_MESSAGE);
            return;
        }
        new LetterWizard().edit(this, data, new LetterContext(business, null, letter.file, opened),
                business.letterPdfStandard());
    }

    /**
     * A new letter to the contact, from the identity of the last invoice, in the language of the contact; if it has
     * none in the language of the program.
     */
    void newLetter(Party contact) {
        if (business == null)
            return;
        LetterData letter = new LetterData();
        letter.language = contact.locale() != null ? contact.language
                : "de".equals(I18n.getLocale().getLanguage()) ? "de" : "en";
        letter.date = LocalDate.now();
        Party sender = lastSeller();
        if (sender != null)
            letter.sender.copyFrom(sender);
        letter.recipient.copyFrom(contact);
        new LetterWizard().start(this, letter, business.letterPdfStandard());
    }

    /**
     * The identity of the last invoice, else the first one; null if there is none.
     */
    private Party lastSeller() {
        List<Party> sellers = PartyChooser.identities(business);
        for (Party p : sellers)
            if (business.lastSeller() != null && Party.sameName(p.fullName(), business.lastSeller()))
                return p;
        return sellers.isEmpty() ? null : sellers.get(0);
    }

    /**
     * The contact an invoice was written to, null if none fits.
     */
    private Party contactOf(InvoiceFiles invoice) {
        for (Party p : contacts)
            if (Contacts.invoicesOf(p, List.of(invoice)).size() == 1)
                return p;
        return null;
    }

    void openInvoicesFolder() {
        openFolder(business.invoicesFolder());
    }

    void editContacts() {
        contactsEdited(PartySettingsDialog.show(this, business.contactsFile()));
    }

    /**
     * The address book with this contact selected, e.g. after a double click on it.
     */
    void editContact(Party contact) {
        contactsEdited(PartySettingsDialog.show(this, business.contactsFile(), contact));
    }

    /**
     * Shows the edited address book, with the contact selected that was selected there, e.g. a new one.
     */
    private void contactsEdited(PartySettingsDialog.Result result) {
        if (!result.saved())
            return;
        reloadContacts();
        if (result.selected() != null)
            contactsView.select(result.selected());
    }

    /**
     * Edits the own data; they are saved at once. Changes of the other settings stay as they are, saved or not.
     */
    void editIdentities() {
        if (PartySettingsDialog.showDialog(this, business.settingsFile()))
            showIdentities();
    }

    /**
     * Copies a contact the user chooses from another business into the address book, without its customer number.
     */
    void importContacts() {
        BusinessChooser other = new BusinessChooser(false);
        other.exclude(business.folder());
        if (other.count() == 0) {
            JOptionPane.showMessageDialog(this, I18n.t("manager.contacts.import.none"),
                    I18n.t("manager.contacts.import"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        PartyChooser chooser = new PartyChooser(Role.BUYER, other.business(), new Party(), () -> {
        });
        chooser.selectionOnly();
        other.setOnChange(() -> chooser.setBusiness(other.business()));
        JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.add(new JLabel(I18n.t("manager.contacts.import.text")), BorderLayout.NORTH);
        panel.add(BusinessChooser.stacked(other, chooser), BorderLayout.CENTER);
        if (JOptionPane.showConfirmDialog(this, panel, I18n.t("manager.contacts.import"), JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION || chooser.getSelected() == null)
            return;
        List<Party> list = readContacts();
        if (list == null)
            return;
        Contacts.copy(List.of(chooser.getSelected()), list);
        if (saveContacts(list)) {
            reloadContacts();
            contactsView.select(chooser.getSelected());
        }
    }

    /**
     * Takes contacts from a vCard file of another address book into the address book, after a preview in which the user
     * chooses them. A contact with the same name and label is updated with the values of the card, a new one gets the
     * next customer number, see {@link Contacts#merge}.
     */
    void importVCard() {
        String title = I18n.t("manager.contacts.vcard.import");
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle(title);
        chooser.setFileFilter(new FileNameExtensionFilter("vCard (*.vcf, *.vcard)", "vcf", "vcard"));
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION)
            return;
        List<Party> read;
        try {
            read = VCards.read(chooser.getSelectedFile().toPath());
        } catch (IOException | RuntimeException e) {
            Log.exception(e);
            JOptionPane.showMessageDialog(this, I18n.t("manager.contacts.vcard.readFailed", Errors.reason(e)), title,
                    JOptionPane.ERROR_MESSAGE);
            return;
        }
        if (read.isEmpty()) {
            JOptionPane.showMessageDialog(this, I18n.t("manager.contacts.vcard.none"), title,
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        // The preview: which contacts are taken, and whether they are new or update one there is.
        Object[][] rows = new Object[read.size()][];
        for (int i = 0; i < read.size(); ++i) {
            Party p = read.get(i);
            boolean known = contacts.stream().anyMatch(c -> c.sameIdentity(p));
            String place = String.join(" ", p.zip == null ? "" : p.zip, p.city == null ? "" : p.city).trim();
            rows[i] = new Object[]{Boolean.TRUE, p.displayName(), place,
                    I18n.t(known ? "manager.contacts.vcard.update" : "manager.contacts.vcard.new")};
        }
        javax.swing.table.DefaultTableModel model = new javax.swing.table.DefaultTableModel(rows, new Object[]{"",
                I18n.t("manager.contacts.vcard.name"), I18n.t("party.city"), I18n.t("manager.contacts.vcard.status")}) {
            @Override
            public Class<?> getColumnClass(int column) {
                return column == 0 ? Boolean.class : String.class;
            }

            @Override
            public boolean isCellEditable(int row, int column) {
                return column == 0;
            }
        };
        JTable table = new JTable(model);
        table.getColumnModel().getColumn(0).setMaxWidth(40);
        JScrollPane scroll = new JScrollPane(table);
        scroll.setPreferredSize(new Dimension(620, Math.min(400, 60 + read.size() * table.getRowHeight())));
        JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.add(new JLabel(I18n.t("manager.contacts.vcard.import.text")), BorderLayout.NORTH);
        panel.add(scroll, BorderLayout.CENTER);
        if (JOptionPane.showConfirmDialog(this, panel, title, JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION)
            return;
        if (table.isEditing())
            table.getCellEditor().stopCellEditing();
        List<Party> chosen = new ArrayList<>();
        for (int i = 0; i < read.size(); ++i)
            if (Boolean.TRUE.equals(model.getValueAt(i, 0)))
                chosen.add(read.get(i));
        if (chosen.isEmpty())
            return;
        List<Party> list = readContacts();
        if (list == null)
            return;
        int added = Contacts.merge(chosen, list);
        if (saveContacts(list)) {
            toast(ToastType.SUCCESS, I18n.t("manager.contacts.vcard.imported", added, chosen.size() - added));
            reloadContacts();
            contactsView.select(chosen.get(0));
        }
    }

    /**
     * Writes one contact as vCard file, for other address books.
     */
    void exportVCard(Party contact) {
        if (contact != null)
            exportVCard(List.of(contact), contact.displayName(), I18n.t("manager.contacts.vcard.exportOne"));
    }

    /**
     * Writes all contacts of the business as one vCard file, for other address books.
     */
    void exportAllVCards() {
        String title = I18n.t("manager.contacts.vcard.exportAll");
        if (contacts.isEmpty()) {
            JOptionPane.showMessageDialog(this, I18n.t("manager.contacts.vcard.noContacts"), title,
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        exportVCard(contacts, I18n.t("manager.contacts.vcard.fileName", business.name() == null ? "" : business.name()),
                title);
    }

    /**
     * Writes an own identity of the business as vCard file, e.g. for the own address book or for customers. With
     * several identities the user chooses one.
     */
    void exportIdentityVCard() {
        String title = I18n.t("manager.settings.identityVCard");
        List<Party> sellers;
        try {
            sellers = readIdentities();
        } catch (IOException e) {
            storeFailed(this, e);
            return;
        }
        if (sellers.isEmpty()) {
            JOptionPane.showMessageDialog(this, I18n.t("manager.settings.noIdentity"), title,
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        Party identity = sellers.get(0);
        if (sellers.size() > 1) {
            JComboBox<String> choice = new JComboBox<>();
            for (Party p : sellers)
                choice.addItem(p.displayName());
            JPanel panel = new JPanel(new BorderLayout(0, 8));
            panel.add(new JLabel(I18n.t("manager.settings.identityVCard.which")), BorderLayout.NORTH);
            panel.add(choice, BorderLayout.CENTER);
            if (JOptionPane.showConfirmDialog(this, panel, title, JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION)
                return;
            identity = sellers.get(choice.getSelectedIndex());
        }
        exportVCard(List.of(identity), identity.displayName(), title);
    }

    /**
     * Asks for the file, with the proposed name, and writes the parties as vCard 4.0 file.
     */
    private void exportVCard(List<Party> parties, String proposedName, String title) {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle(title);
        chooser.setFileFilter(new FileNameExtensionFilter("vCard (*.vcf)", "vcf"));
        String name = proposedName.isBlank() ? "contacts" : proposedName.trim();
        chooser.setSelectedFile(new java.io.File(name.replaceAll("[\\\\/:*?\"<>|]", "_") + ".vcf"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION)
            return;
        Path file = chooser.getSelectedFile().toPath();
        if (!file.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".vcf"))
            file = file.resolveSibling(file.getFileName() + ".vcf");
        if (java.nio.file.Files.exists(file) && !UI.askOverwrite(this, file))
            return;
        try {
            VCards.write(file, parties);
            toast(ToastType.SUCCESS, I18n.t("manager.contacts.vcard.exported", parties.size(),
                    UI.escapeHtml(file.getFileName().toString())));
        } catch (IOException e) {
            Log.exception(e);
            JOptionPane.showMessageDialog(this, I18n.t("manager.contacts.vcard.writeFailed", Errors.reason(e)), title,
                    JOptionPane.ERROR_MESSAGE);
        }
    }

    /**
     * Saves the page of the settings. If they can't be written, the page keeps the changes, marked as not saved, so the
     * user can try again.
     *
     * @return False if a value is wrong or they couldn't be written; the user was told.
     */
    boolean saveSettings(SettingsView view) {
        BusinessSettings draft = editSettings();
        if (draft == null || !view.apply(draft) || !saveSettings(draft))
            return false;
        businessNames.put(business.folder().toString(), business.name());
        toast(ToastType.SUCCESS, I18n.t("manager.settings.saved"));
        showBusiness();
        fillChooser();
        reloadSettings();
        showStatus();
        return true;
    }

    /**
     * Drops the changes of the settings: they are read from the file again.
     */
    void discardSettings() {
        if (business != null) {
            readSettings();
            reloadSettings();
        }
    }

    /**
     * Marks the tab of the settings while they have changes that aren't saved.
     */
    void settingsChanged(boolean changed) {
        tabs.setBadge(TAB_SETTINGS, changed ? I18n.t("manager.tab.settings.changed") : null);
    }

    /**
     * Asks what to do with changes of the settings that aren't saved, before the business is closed or another one
     * is opened: save them, drop them, or stay.
     *
     * @return True if the business may be closed.
     */
    private boolean canLeaveSettings() {
        if (business == null || !settingsView.isChanged())
            return true;
        showTab(TAB_SETTINGS);
        int answer = JOptionPane.showConfirmDialog(this, I18n.t("manager.settings.unsavedQuestion", business.name()),
                I18n.t("manager.app"), JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
        if (answer == JOptionPane.YES_OPTION)
            return saveSettings(settingsView);
        if (answer == JOptionPane.NO_OPTION) {
            reloadSettings();
            return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- more actions

    /**
     * The status of an open invoice with the payments and reminders as they are in the file now: another program may have
     * noted some since they were read.
     *
     * @return Null if they can't be read or the invoice isn't open any more; the user was told.
     */
    private InvoiceStatus currentStatus(InvoiceEntry invoice) {
        Ledger l = readLedgerForChange();
        if (l == null)
            return null;
        ledger = l;
        showStatus();
        InvoiceStatus s = status(invoice);
        if (s != null && s.open().signum() > 0)
            return s;
        toast(ToastType.INFO, I18n.t("manager.notOpen", UI.escapeHtml(invoice.number())));
        return null;
    }

    /**
     * Notes that the open amount of the invoice was paid, on the day the user enters.
     */
    void markPaid(InvoiceFiles invoice) {
        InvoiceEntry e = invoice.data();
        InvoiceStatus s = currentStatus(e);
        if (s == null)
            return;
        List<Ledger.Payment> seen = ledger.paymentsOf(e.number());
        Paid paid = askPaid(e, e.buyer(), s.open(), s.paid().signum() == 0 ? e.cashDiscounts() : List.of());
        if (paid != null && addPayment(new Ledger.Payment(e.number(), paid.date(), paid.amount(), null), seen))
            toast(ToastType.SUCCESS, I18n.t("manager.markPaid.done", UI.escapeHtml(e.number()),
                    InvoiceTable.amountFormat().format(paid.amount())));
    }

    private record Paid(LocalDate date, BigDecimal amount) {
    }

    /**
     * Asks for the day an invoice was paid, today is proposed.
     *
     * @param partner       The customer or the supplier, null if unknown.
     * @param open          The amount that is noted as paid.
     * @param cashDiscounts If there are any, the user can choose that the best one for the day was deducted.
     * @return Null if the user cancelled.
     */
    private Paid askPaid(InvoiceEntry invoice, String partner, BigDecimal open, List<CashDiscount> cashDiscounts) {
        String name = invoice.number() == null ? invoice.file().getFileName().toString() : invoice.number();
        String text = I18n.t("manager.markPaid.open",
                I18n.t(invoice.isCreditNote() ? "invoiceList.creditNote" : "invoiceList.invoice"),
                partner == null ? name : name + " (" + partner + ")", amountText(open, invoice));
        DateField date = new DateField(I18n.getLocale());
        date.setDate(LocalDate.now());
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
        row.add(new JLabel(I18n.t("csv.paidOn") + ":"));
        row.add(Box.createHorizontalStrut(8));
        row.add(date);
        JCheckBox deducted = new JCheckBox();
        deducted.setVisible(!cashDiscounts.isEmpty());
        Runnable showCashDiscount = () -> {
            CashDiscount best = bestCashDiscount(invoice, cashDiscounts, date.getDate());
            deducted.setEnabled(best != null);
            deducted.setText(best == null ? I18n.t("manager.markPaid.cashDiscountOver")
                    : I18n.t("manager.markPaid.cashDiscount", best.percentText(I18n.getLocale()),
                    amountText(open.subtract(best.deduction(open)), invoice)));
        };
        date.addChangeListener(showCashDiscount);
        showCashDiscount.run();
        JOptionPane pane = new JOptionPane(new Object[]{text, row, deducted}, JOptionPane.PLAIN_MESSAGE,
                JOptionPane.OK_CANCEL_OPTION) {
            @Override
            public void selectInitialValue() {
                super.selectInitialValue();
                // The day can be typed at once, Enter confirms.
                date.requestFocusInWindow();
            }
        };
        String title = I18n.t("manager.received.paid");
        while (true) {
            JDialog dialog = pane.createDialog(this, title);
            dialog.setVisible(true);
            dialog.dispose();
            if (!Integer.valueOf(JOptionPane.OK_OPTION).equals(pane.getValue()))
                return null;
            if (date.isInputValid() && !date.isEmpty()) {
                CashDiscount best = bestCashDiscount(invoice, cashDiscounts, date.getDate());
                return new Paid(date.getDate(), best != null && deducted.isSelected()
                        ? open.subtract(best.deduction(open)) : open);
            }
            JOptionPane.showMessageDialog(this, I18n.t("manager.payment.badDate"), title, JOptionPane.WARNING_MESSAGE);
        }
    }

    private static String amountText(BigDecimal amount, InvoiceEntry invoice) {
        return InvoiceTable.amountFormat().format(amount)
                + (invoice.currency() == null ? "" : " " + invoice.currency());
    }

    /**
     * The highest cash discount for a payment on this day, null if there is none.
     */
    private static CashDiscount bestCashDiscount(InvoiceEntry invoice, List<CashDiscount> cashDiscounts, LocalDate day) {
        CashDiscount best = null;
        for (CashDiscount c : cashDiscounts)
            if (c.isInTime(invoice.issueDate(), day) && (best == null || c.percent().compareTo(best.percent()) > 0))
                best = c;
        return best;
    }

    /**
     * Opens the business in the folder unless it is open, and shows one of its invoices or its overview.
     *
     * @param number The number of the invoice, null for the overview.
     */
    public void showBusiness(Path folder, String number) {
        Path f = folder.toAbsolutePath().normalize();
        if (business == null || !business.folder().equals(f)) {
            if (!canLeaveSettings())
                return;
            open(f);
        }
        if (business == null || !business.folder().equals(f))
            return;
        if (number != null)
            showInvoice(number);
        else
            showTab(TAB_OVERVIEW);
    }

    /**
     * Shows one invoice in the list of invoices.
     */
    void showInvoice(String number) {
        showTab(TAB_INVOICES);
        invoicesView.showInvoice(number);
    }

    /**
     * Shows the contacts with a customer selected, e.g. the largest one.
     *
     * @param name The name as in the invoices, null to select none.
     */
    void showCustomer(String name) {
        showTab(TAB_CONTACTS);
        if (name == null)
            return;
        // By the invoices: the contact may have another name, but the same customer number.
        for (InvoiceFiles i : invoices)
            if (i.data().buyer() != null && i.data().buyer().trim().equals(name)) {
                Party contact = contactOf(i);
                if (contact != null) {
                    contactsView.select(contact);
                    return;
                }
            }
        toast(ToastType.INFO, I18n.t("manager.contacts.noContact", UI.escapeHtml(name)));
    }

    /**
     * True if a payment of the invoice was noted for this month, also a partial one.
     */
    boolean hasPaymentThisMonth(InvoiceEntry invoice) {
        if (invoice.number() == null)
            return false;
        YearMonth now = YearMonth.now();
        for (Ledger.Payment p : ledger.paymentsOf(invoice.number()))
            if (YearMonth.from(p.date()).equals(now))
                return true;
        return false;
    }

    /**
     * True if the business has an invoice with the number.
     */
    boolean hasInvoice(String number) {
        return number != null && Business.numbers(invoices).contains(number.trim());
    }

    /**
     * An e-mail with an invoice or a letter.
     *
     * @param from The own address, null or empty if unknown.
     * @param to   The address of the recipient, null or empty if unknown.
     * @param file The file to attach.
     * @param note What the user should know about it, null if nothing.
     */
    private record Mail(String from, String to, String subject, String body, Path file, String note) {
    }

    /**
     * Creates an e-mail with an invoice or a letter of the business, e.g. from the message after it was stored.
     */
    public void email(Path document) {
        if (reading) {
            // Just stored: the lists don't have it yet, or still as it was before it was changed.
            emailWhenRead = document;
            return;
        }
        Path file = document.toAbsolutePath().normalize();
        for (InvoiceFiles i : invoices)
            for (Path f : i.files())
                if (f.toAbsolutePath().normalize().equals(file)) {
                    email(i);
                    return;
                }
        for (Letter l : letters)
            if (l.file.toAbsolutePath().normalize().equals(file)) {
                emailLetter(l);
                return;
            }
        if (cannotReadText != null)
            // The lists aren't complete, the message says why.
            reload();
        toast(ToastType.WARNING, UI.escapeHtml(I18n.t("link.missing", file)));
    }

    /**
     * Creates an e-mail with the invoice: to the address of the customer, with subject and text of the business in the
     * language of the customer, else in that of the program.
     */
    void email(InvoiceFiles invoice) {
        openMail(mailOf(invoice));
    }

    private Mail mailOf(InvoiceFiles invoice) {
        Party contact = contactOf(invoice);
        // As in the invoice, e.g. if the contact has another customer number now. Only names if it can't be read.
        Party buyer = new Party();
        Party seller = new Party();
        seller.name = invoice.data().seller();
        String note = null;
        try {
            byte[] xml = xmlOf(invoice.data().file());
            if (xml != null) {
                InvoiceData data = InvoiceData.fromXml(xml);
                buyer = data.buyer;
                seller = data.seller;
            }
        } catch (IOException e) {
            Log.debug("No parties in %s: %s", invoice.data().file(), e.getMessage());
            note = I18n.t("manager.email.unreadable", Errors.reason(e));
        }
        Party sender = senderOf(seller);
        Party customer = contact != null ? contact : buyer;
        String to = contact != null && contact.email != null && !contact.email.isBlank() ? contact.email : buyer.email;
        Locale language = languageOf(customer);
        String greeting = Salutations.greeting(customer, language);
        InvoiceStatus status = status(invoice.data());
        EmailTexts texts = business.emailTexts(language);
        return new Mail(sender.email, to,
                EmailTexts.fill(texts.subject(), invoice.data(), status, greeting, business.name(), sender, language),
                EmailTexts.fill(texts.text(), invoice.data(), status, greeting, business.name(), sender, language),
                invoice.document(), note);
    }

    private static Locale languageOf(Party customer) {
        return customer.locale() != null ? customer.locale() : I18n.getLocale();
    }

    /**
     * The sender of an e-mail, see {@link EmailTexts#sender}.
     */
    private Party senderOf(Party sender) {
        return EmailTexts.sender(sender, PartyChooser.identities(business));
    }

    /**
     * Creates an e-mail with the letter, in its language and with its subject.
     */
    void emailLetter(Letter letter) {
        openMail(mailOf(letter));
    }

    private Mail mailOf(Letter letter) {
        Party recipient = letter.data == null ? new Party() : letter.data.recipient;
        String to = recipient.email;
        // As it is in the contacts now; of several with the same name, e.g. branches, the one that fits best.
        Party contact = PartyPresets.find(contacts, recipient, Role.BUYER);
        if (contact != null) {
            recipient = contact;
            if (contact.email != null && !contact.email.isBlank())
                to = contact.email;
        }
        Locale language = letter.data == null ? languageOf(recipient)
                : "en".equals(letter.data.language) ? Locale.ENGLISH : Locale.GERMAN;
        String subject = letter.subject == null ? letter.file.getFileName().toString() : letter.subject;
        Party sender = senderOf(letter.data == null ? new Party() : letter.data.sender);
        return new Mail(sender.email, to, subject, EmailTexts.fillLetter(business.emailTexts(language).letterText(),
                letter.subject, letter.date, Salutations.greeting(recipient, language), business.name(), sender,
                language), letter.file,
                letter.problem == null ? null : I18n.t("manager.email.unreadable", letter.problem));
    }

    /**
     * Opens the e-mail in the mail program, the way the business wants it, and notes the day.
     */
    private void openMail(Mail mail) {
        String name = UI.escapeHtml(mail.file().getFileName().toString());
        if (openMail(mail, business.emailLink(), I18n.t("manager.email.opened", name)))
            noteEmail(mail.file(), LocalDate.now());
    }

    /**
     * Opens the e-mail in the mail program with the file attached, see {@link MailProgram}. If that fails, or if it is
     * wanted, a mail link opens the e-mail. It can't attach the file, so that is put on the clipboard, see
     * {@link FileSelection}.
     *
     * @param link   True to open the e-mail with a mail link.
     * @param opened What to say when the e-mail was opened with the file attached, as HTML.
     * @return False if no e-mail was opened; the user was told.
     */
    private boolean openMail(Mail mail, boolean link, String opened) {
        boolean hasAddress = mail.to() != null && !mail.to().isBlank();
        Path file = mail.file();
        if (!Files.exists(file)) {
            toast(ToastType.WARNING, UI.escapeHtml(I18n.t("link.missing", file)));
            return false;
        }
        String name = UI.escapeHtml(file.getFileName().toString());
        String notes = hasAddress ? "" : "<br>" + I18n.t("manager.email.noAddress");
        if (mail.note() != null)
            notes += "<br>" + UI.escapeHtml(mail.note());
        if (!link)
            try {
                MailProgram.open(mail.from(), mail.to(), mail.subject(), mail.body(), file);
                toast(ToastType.INFO, opened + notes);
                return true;
            } catch (IOException e) {
                Log.exception(e);
                notes += "<br>" + I18n.t("manager.email.notOpened", UI.escapeHtml(Errors.reason(e)));
            }
        boolean onClipboard = true;
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new FileSelection(file), null);
        } catch (IllegalStateException e) {
            // Another program uses it right now.
            Log.debug("Clipboard: %s", e.getMessage());
            onClipboard = false;
        }
        boolean linkOpened = false;
        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.MAIL))
            try {
                // RFC 6068: the "@" of an address is not encoded, and a line break is CR and LF.
                Desktop.getDesktop().mail(new URI("mailto:"
                        + (hasAddress ? encode(mail.to().trim()).replace("%40", "@") : "") + "?subject="
                        + encode(mail.subject()) + "&body=" + encode(mail.body().replaceAll("\\R", "\r\n"))));
                linkOpened = true;
            } catch (Exception e) {
                Log.debug("Mail: %s", e.getMessage());
            }
        if (linkOpened) {
            // The user still has to attach the file: the message is there when they come back from the mail program.
            toaster.toast(ToastType.INFO, 60000, "<html>"
                    + I18n.t(onClipboard ? "manager.email.attach" : "manager.email.attach.folder", name) + notes + "<br>"
                    + LinkHandlerFactory.link(LinkHandlerFactory.folder(file), I18n.t("link.folder")) + "</html>");
        } else {
            JOptionPane.showMessageDialog(this, I18n.t(onClipboard ? "manager.email.noMail"
                            : "manager.email.noMail.folder", file.getFileName()),
                    I18n.t("manager.email"), JOptionPane.INFORMATION_MESSAGE);
            openContainingFolder(file);
        }
        return linkOpened;
    }

    /**
     * Notes the day an e-mail with the file was created, null to forget it.
     */
    private void noteEmail(Path file, LocalDate date) {
        String key = key(file);
        if (date == null && ledger.emailedOn(key) == null)
            return;
        Ledger l = readLedgerForChange();
        if (l == null)
            return;
        l.setEmailed(key, date);
        saveLedger(l);
    }

    /**
     * The days the last e-mails with the invoices and letters were created, by their files (absolute).
     */
    private Map<Path, LocalDate> emailDates() {
        List<Path> files = new ArrayList<>();
        for (InvoiceFiles i : invoices)
            files.addAll(i.files());
        for (Letter l : letters)
            files.add(l.file);
        Map<Path, LocalDate> dates = new HashMap<>();
        for (Path f : files) {
            LocalDate date = ledger.emailedOn(key(f));
            if (date != null)
                dates.put(f.toAbsolutePath().normalize(), date);
        }
        return dates;
    }

    /**
     * Edits the texts of the e-mails; they are saved at once, not with the other settings.
     */
    void editEmailTexts() {
        new EmailTextsDialog(this, business).setVisible(true);
    }

    /**
     * Saves the texts of the e-mails. Changes of the other settings stay as they are, saved or not.
     *
     * @return False if they couldn't be written; the user was told.
     */
    boolean saveEmailTexts(EmailTextsDialog dialog) {
        BusinessSettings draft = editSettings();
        if (draft == null)
            return false;
        dialog.apply(draft);
        if (!saveSettings(draft))
            return false;
        toast(ToastType.SUCCESS, I18n.t("manager.settings.saved"));
        return true;
    }

    /**
     * Opens a test e-mail to the own address the way a real one is opened, with a PDF made for it: the text for invoices
     * in the language of the program, with made-up values.
     *
     * @param link True to open it with a mail link: as it is chosen in the settings now, saved or not.
     */
    void testEmail(boolean link) {
        Party own = lastSeller();
        String address = own == null ? null : own.email;
        EmailTexts example = business.emailTexts(I18n.getLocale()).example(business.name(), I18n.getLocale());
        try {
            openMail(new Mail(address, address, I18n.t("manager.email.test.subject", example.subject()), example.text(),
                    MailProgram.testPdf(), null), link, I18n.t("manager.email.test.started"));
        } catch (IOException e) {
            Log.exception(e);
            JOptionPane.showMessageDialog(this, I18n.t("manager.email.test.failed", Errors.reason(e)),
                    I18n.t("manager.settings.email.test"), JOptionPane.ERROR_MESSAGE);
        }
    }

    private static String encode(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
    }

    /**
     * A file on the clipboard, as the file manager copies it, and its path as text. Only some mail programs attach a
     * file that is pasted into the e-mail, but all have a dialog to attach files, and that takes the path as file name.
     * Web pages see only the file, so the path doesn't get in the way of webmail that attaches it.
     */
    private record FileSelection(Path file) implements Transferable {
        @Override
        public DataFlavor[] getTransferDataFlavors() {
            return new DataFlavor[]{DataFlavor.javaFileListFlavor, DataFlavor.stringFlavor};
        }

        @Override
        public boolean isDataFlavorSupported(DataFlavor flavor) {
            return DataFlavor.javaFileListFlavor.equals(flavor) || DataFlavor.stringFlavor.equals(flavor);
        }

        @Override
        public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException {
            if (DataFlavor.javaFileListFlavor.equals(flavor))
                return List.of(file.toFile());
            if (DataFlavor.stringFlavor.equals(flavor))
                return file.toAbsolutePath().toString();
            throw new UnsupportedFlavorException(flavor);
        }
    }

    /**
     * Opens the folder of the file in the file manager of the system.
     */
    void openContainingFolder(Path file) {
        LinkHandlerFactory.open(LinkHandlerFactory.folder(file), this);
    }

    /**
     * Opens the folder of the {@link InvoiceFiles#document} of the invoice.
     */
    void openContainingFolder(InvoiceFiles invoice) {
        openContainingFolder(invoice.document());
    }

    void openLettersFolder() {
        openFolder(business.lettersFolder());
    }

    void openTemplatesFolder() {
        openFolder(business.templatesFolder());
    }

    void openReceivedFolder() {
        openFolder(business.receivedFolder());
    }

    private void openFolder(Path folder) {
        try {
            business.createFolder(folder);
        } catch (IOException e) {
            Log.exception(e);
            JOptionPane.showMessageDialog(this, Errors.reason(e), I18n.t("manager.openFolder"),
                    JOptionPane.ERROR_MESSAGE);
            return;
        }
        InvoiceTable.openWithSystem(this, folder);
    }

    /**
     * The invoice data of the invoice, null if it can't be read; the user was told.
     */
    private InvoiceData dataOf(InvoiceFiles invoice, String title) {
        try {
            byte[] xml = xmlOf(invoice.data().file());
            if (xml != null)
                return InvoiceData.fromXml(xml);
            JOptionPane.showMessageDialog(this, I18n.t("manager.cancel.noXml", invoice.data().file().getFileName()),
                    title, JOptionPane.WARNING_MESSAGE);
        } catch (IOException e) {
            Log.exception(e);
            JOptionPane.showMessageDialog(this, I18n.t("manager.copy.failed", invoice.data().number(), Errors.reason(e)),
                    title, JOptionPane.ERROR_MESSAGE);
        }
        return null;
    }

    /**
     * Starts a new invoice with the data of the invoice: the next number, today as date, the same days until it is
     * due; a service period moves by the months since the old invoice.
     */
    void copyInvoice(InvoiceFiles invoice) {
        copyInvoice(invoice, null);
    }

    /**
     * @param recurring The recurring invoice whose next one this is, null for any other.
     */
    private void copyInvoice(InvoiceFiles invoice, BusinessSettings.Recurring recurring) {
        InvoiceEntry e = invoice.data();
        InvoiceData data = dataOf(invoice, I18n.t("manager.copyInvoice"));
        if (data == null)
            return;
        LocalDate today = LocalDate.now();
        LocalDate oldDate = data.issueDate;
        String oldNumber = data.number;
        data.number = business.proposeInvoiceNumber(today, Business.numbers(invoices));
        data.issueDate = today;
        data.dueDate = oldDate != null && data.dueDate != null
                ? today.plusDays(ChronoUnit.DAYS.between(oldDate, data.dueDate)) : null;
        if (data.deliveryDate != null)
            data.deliveryDate = today;
        if (oldDate != null && (data.periodStart != null || data.periodEnd != null)) {
            long months = ChronoUnit.MONTHS.between(oldDate.withDayOfMonth(1), today.withDayOfMonth(1));
            data.periodStart = data.periodStart == null ? null : data.periodStart.plusMonths(months);
            data.periodEnd = data.periodEnd == null ? null : data.periodEnd.plusMonths(months);
        }
        data.precedingInvoice = null;
        if (data.paymentReference != null && data.paymentReference.equals(oldNumber))
            data.paymentReference = null;
        new EInvoiceWizard().start(this, data, I18n.t("manager.copy.name", e.number()), recurring);
    }

    /**
     * Asks how often the invoice is to be written again. If that can't be saved, the repetition stays as it was.
     */
    void repeat(InvoiceFiles invoice) {
        InvoiceEntry e = invoice.data();
        BusinessSettings.Recurring now = business.recurringOf(e.number());
        int[] months = {0, 1, 3, 6, 12};
        String[] names = new String[months.length];
        int selected = 0;
        for (int i = 0; i < months.length; ++i) {
            names[i] = I18n.t("manager.repeat.months." + months[i]);
            if (now != null && now.months() == months[i])
                selected = i;
        }
        JComboBox<String> choice = new JComboBox<>(names);
        choice.setSelectedIndex(selected);
        if (JOptionPane.showConfirmDialog(this, new Object[]{I18n.t("manager.repeat.text", e.number()), choice},
                I18n.t("manager.repeat"), JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION)
            return;
        int m = months[choice.getSelectedIndex()];
        LocalDate next = null;
        if (m > 0) {
            LocalDate today = LocalDate.now();
            next = e.issueDate() == null ? today : e.issueDate();
            while (!next.isAfter(today))
                next = next.plusMonths(m);
        }
        BusinessSettings draft = editSettings();
        if (draft == null)
            return;
        draft.setRecurring(e.number(), m, next);
        if (!saveSettings(draft))
            return;
        showStatus();
        if (next != null)
            toast(ToastType.SUCCESS, I18n.t("manager.repeat.done", UI.escapeHtml(e.number()),
                    next.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(I18n.getLocale()))));
    }

    boolean isRecurring(InvoiceEntry invoice) {
        return business != null && invoice.number() != null && business.recurringOf(invoice.number().trim()) != null;
    }

    /**
     * Starts the next invoice of the first recurring invoice that is due; it is noted when the invoice is stored. Those
     * that were started already come last: the user goes on with them.
     */
    void writeRecurring() {
        LocalDate today = LocalDate.now();
        List<BusinessSettings.Recurring> started = new ArrayList<>();
        for (BusinessSettings.Recurring r : business.recurring()) {
            if (r.next().isAfter(today))
                continue;
            if (draftOf(r) != null || EInvoiceWizard.showRecurring(business, r)) {
                started.add(r);
                continue;
            }
            for (InvoiceFiles i : invoices)
                if (i.data().number() != null && i.data().number().trim().equals(r.invoice())) {
                    copyInvoice(i, r);
                    return;
                }
            if (cannotReadText != null) {
                // It may only not be readable, the message says why.
                reload();
                return;
            }
            // It was deleted: the others that are due would never be written.
            if (JOptionPane.showConfirmDialog(this, I18n.t("manager.repeat.missing", r.invoice()),
                    I18n.t("manager.repeat"), JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE)
                    != JOptionPane.YES_OPTION)
                return;
            BusinessSettings draft = editSettings();
            if (draft == null)
                return;
            draft.setRecurring(r.invoice(), 0, null);
            if (!saveSettings(draft))
                return;
            showStatus();
        }
        if (started.isEmpty() || EInvoiceWizard.showRecurring(business, started.get(0)))
            return;
        InvoiceDraft draft = draftOf(started.get(0));
        // None: its window has stored the invoice while a question was open here.
        if (draft != null)
            continueDraft(draft);
    }

    /**
     * The draft of the next invoice of a recurring one, null if there is none.
     */
    private InvoiceDraft draftOf(BusinessSettings.Recurring recurring) {
        for (InvoiceDraft d : drafts)
            if (d.recurring != null && d.recurring.isSameInvoice(recurring))
                return d;
        return null;
    }

    /**
     * Writes the invoices as CSV file, e.g. for the tax advisor.
     *
     * @param shown    The invoices, null for those of this year.
     * @param statuses Their status, null for the one of all invoices.
     */
    void exportInvoices(List<InvoiceFiles> shown, Map<Path, InvoiceStatus> statuses) {
        List<InvoiceFiles> list = shown;
        int year = LocalDate.now().getYear();
        if (list == null) {
            list = new ArrayList<>();
            for (InvoiceFiles i : invoices)
                if (i.data().issueDate() != null && i.data().issueDate().getYear() == year)
                    list.add(i);
        }
        Path file = chooseCsv(I18n.t("manager.export.invoicesFile", shown == null ? String.valueOf(year)
                : LocalDate.now().toString()));
        if (file == null)
            return;
        CsvExport export = new CsvExport(I18n.getLocale());
        writeCsv(file, export.invoices(list, statuses == null ? this.statuses : statuses, ledger, business.folder()),
                unreadable(shown == null ? invoices : shown));
    }

    void exportPayments() {
        Path file = chooseCsv(I18n.t("manager.export.paymentsFile", LocalDate.now().toString()));
        if (file != null)
            writeCsv(file, new CsvExport(I18n.getLocale()).payments(ledger, invoices), 0);
    }

    private Path chooseCsv(String name) {
        JFileChooser fc = new JFileChooser(business.folder().toFile());
        fc.setDialogTitle(I18n.t("manager.export"));
        fc.setSelectedFile(new File(business.folder().toFile(), InvoiceFiles.fileName(name) + ".csv"));
        fc.setFileFilter(new FileNameExtensionFilter("CSV", "csv"));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION)
            return null;
        File f = fc.getSelectedFile();
        if (!f.getName().toLowerCase(Locale.ROOT).endsWith(".csv"))
            f = new File(f.getParentFile(), f.getName() + ".csv");
        if (f.exists() && JOptionPane.showConfirmDialog(this, I18n.t("manager.replaceFile", f.getName()),
                I18n.t("manager.export"), JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION)
            return null;
        return f.toPath();
    }

    /**
     * @param missing How many files are left out because they can't be read: the user is told.
     */
    private void writeCsv(Path file, String csv, int missing) {
        try {
            CsvExport.write(file, csv);
            toast(missing == 0 ? ToastType.SUCCESS : ToastType.WARNING, I18n.t("manager.export.done",
                    UI.escapeHtml(file.getFileName().toString()))
                    + (missing == 0 ? "" : "<br>" + I18n.t("manager.export.unreadable", missing)));
        } catch (IOException e) {
            Log.exception(e);
            JOptionPane.showMessageDialog(this, I18n.t("manager.storeFailed", Errors.reason(e)), I18n.t("manager.export"),
                    JOptionPane.ERROR_MESSAGE);
        }
    }

    /**
     * Reads bank statements (CAMT), finds the invoices the credits pay and notes the payments the user confirms.
     */
    void importBankStatement() {
        JFileChooser fc = new JFileChooser(Preferences.getInstance().getString(Preferences.USER_PREF_LAST_IMPORT_DIR, null));
        fc.setDialogTitle(I18n.t("manager.bank"));
        fc.setMultiSelectionEnabled(true);
        fc.setFileFilter(new FileNameExtensionFilter(I18n.t("manager.bank.files"), "xml", "sta", "mt940", "940", "txt"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION)
            return;
        List<BankStatement.Credit> credits = new ArrayList<>();
        List<String> unreadable = new ArrayList<>();
        for (File f : fc.getSelectedFiles())
            try {
                credits.addAll(BankStatement.read(Files.readAllBytes(f.toPath()), unreadable));
                Preferences.getInstance().set(Preferences.USER_PREF_LAST_IMPORT_DIR, f.getParent());
            } catch (IOException e) {
                Log.debug("Bank statement %s: %s", f, e.getMessage());
                JOptionPane.showMessageDialog(this, I18n.t("manager.bank.unreadable", f.getName(), Errors.reason(e)),
                        I18n.t("manager.bank"), JOptionPane.WARNING_MESSAGE);
            }
        if (!unreadable.isEmpty()) {
            JTextArea text = new JTextArea(String.join("\n\n", unreadable), Math.min(16, 2 + unreadable.size() * 2), 70);
            text.setEditable(false);
            text.setLineWrap(true);
            text.setCaretPosition(0);
            JOptionPane.showMessageDialog(this, new Object[]{I18n.t("manager.bank.entries", unreadable.size()),
                    new JScrollPane(text)}, I18n.t("manager.bank"), JOptionPane.WARNING_MESSAGE);
        }
        if (credits.isEmpty()) {
            if (fc.getSelectedFiles().length > 0 && unreadable.isEmpty())
                toast(ToastType.INFO, I18n.t("manager.bank.none"));
            return;
        }
        List<BankStatement.Match> chosen = BankImportDialog.choose(this,
                BankStatement.match(credits, invoices, statuses, ledger));
        if (chosen.isEmpty())
            return;
        Ledger l = readLedgerForChange();
        if (l == null)
            return;
        // Another program may have noted some since the list was shown: not a second time.
        List<BankStatement.Match> added = new ArrayList<>();
        for (BankStatement.Match m : chosen)
            if (m.known() || !BankStatement.isKnown(m.credit(), l.paymentsOf(m.invoice().data().number())))
                added.add(m);
        for (BankStatement.Match m : added) {
            BankStatement.Credit c = m.credit();
            l.add(new Ledger.Payment(m.invoice().data().number(), c.date(), c.amount(),
                    c.payer() == null ? I18n.t("manager.bank.note") : I18n.t("manager.bank.noteFrom", c.payer())));
        }
        if (saveLedger(l))
            toast(ToastType.SUCCESS, I18n.t("manager.bank.done", added.size()) + (added.size() == chosen.size() ? ""
                    : "<br>" + I18n.t("manager.bank.done.known", chosen.size() - added.size())));
    }

    /**
     * Imports received invoices, see {@link #importReceived(Path, List)}.
     *
     * @param files The files, null to choose them.
     */
    void importReceived(List<Path> files) {
        if (business == null)
            return;
        if (files == null) {
            JFileChooser fc = new JFileChooser(Preferences.getInstance().getString(Preferences.USER_PREF_LAST_IMPORT_DIR, null));
            fc.setDialogTitle(I18n.t("manager.received.import"));
            fc.setMultiSelectionEnabled(true);
            fc.setFileFilter(new FileNameExtensionFilter(I18n.t("manager.received.files"), "pdf", "xml"));
            if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION)
                return;
            files = new ArrayList<>();
            for (File f : fc.getSelectedFiles())
                files.add(f.toPath());
            if (!files.isEmpty())
                Preferences.getInstance().set(Preferences.USER_PREF_LAST_IMPORT_DIR, files.get(0).getParent().toString());
        }
        if (!files.isEmpty())
            importReceived(files.get(0).toAbsolutePath().getParent(), files);
    }

    /**
     * Imports received invoices: checks them in the background, copies the e-invoices into the folder of the
     * business with the files that belong to them, and reports what was found. For a PDF without invoice data that
     * belongs to none the user types the values.
     *
     * @param folder The folder the files are from, see {@link InvoiceFiles#group}.
     */
    void importReceived(Path folder, List<Path> files) {
        final Business m = business;
        waiting(true);
        new SwingWorker<List<String>, Void>() {
            private final List<Path> stored = new ArrayList<>();
            private final List<Path> withoutData = new ArrayList<>();

            @Override
            protected List<String> doInBackground() {
                Map<Path, InvoiceEntry> read = new LinkedHashMap<>();
                for (Path f : files)
                    read.put(f, InvoiceFiles.isInvoiceFormat(f) ? InvoiceScan.read(f) : null);
                List<InvoiceFiles> invoices = InvoiceFiles.group(folder, read, false);
                // What belongs to an e-invoice comes with it, e.g. the PDF that was sent with an XRechnung.
                Set<Path> others = new HashSet<>();
                for (InvoiceFiles i : invoices)
                    if (i.data().isReadable())
                        others.addAll(i.files().subList(1, i.files().size()));
                List<String> report = new ArrayList<>();
                Map<Path, Path> copies = new HashMap<>();
                for (Path f : files) {
                    if (others.contains(f))
                        continue;
                    String result = importOne(m, f, read.get(f), stored, copies);
                    if (result == null)
                        withoutData.add(f);
                    else
                        report.add(f.getFileName() + ": " + result);
                }
                for (InvoiceFiles i : invoices)
                    for (Path f : i.files())
                        if (others.contains(f))
                            report.add(f.getFileName() + ": " + importOther(m, f, i, copies.get(i.data().file())));
                return report;
            }

            @Override
            protected void done() {
                waiting(false);
                List<String> report = new ArrayList<>();
                try {
                    report.addAll(get());
                } catch (Exception e) {
                    Log.exception(e);
                    report.add(Errors.reason(e));
                }
                for (int i = 0; i < withoutData.size(); ++i) {
                    TypedInvoiceDialog typed = new TypedInvoiceDialog(InvoiceManagerWindow.this, m, withoutData.get(i),
                            withoutData.size() - i - 1);
                    typed.setVisible(true);
                    if (typed.stored() != null) {
                        stored.add(typed.stored());
                        toast(ToastType.SUCCESS, I18n.t("typedInvoice.stored",
                                UI.escapeHtml(m.folder().relativize(typed.stored()).toString())));
                    }
                    if (typed.isCancelled())
                        break;
                }
                // By now another business may be open here, or none.
                if (business == null || !business.folder().equals(m.folder()))
                    report.add(0, I18n.t("manager.received.import.other", m.name()));
                else if (!stored.isEmpty() || !report.isEmpty()) {
                    showTab(TAB_RECEIVED);
                    if (stored.isEmpty())
                        reload();
                    else
                        reloadAndSelect(stored.get(0));
                }
                // What the user typed isn't in it: they know.
                if (report.isEmpty())
                    return;
                JTextArea text = new JTextArea(String.join("\n\n", report), Math.min(20, 3 + report.size() * 3), 70);
                text.setEditable(false);
                text.setLineWrap(true);
                text.setWrapStyleWord(true);
                JOptionPane.showMessageDialog(InvoiceManagerWindow.this, new JScrollPane(text),
                        I18n.t("manager.received.import"), JOptionPane.INFORMATION_MESSAGE);
            }
        }.execute();
    }

    /**
     * Checks and copies one received invoice.
     *
     * @param entry  What {@link InvoiceScan#read} returned for the file, null if it has no invoice data.
     * @param stored Gets the file in the folder of the business, if it was copied.
     * @param copies Gets it too, also if the invoice was there before.
     * @return What happened, for the report. Null for a PDF without invoice data: the user types the values.
     */
    private static String importOne(Business m, Path file, InvoiceEntry entry, List<Path> stored,
                                    Map<Path, Path> copies) {
        if (entry == null)
            return file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".pdf") ? null
                    : I18n.t("manager.received.noInvoice");
        if (!entry.isReadable())
            return I18n.t("manager.received.unreadable", entry.error());
        try {
            for (InvoiceFiles i : m.readReceived())
                if (i.data().isReadable() && entry.number() != null && entry.number().equals(i.data().number())
                        && Party.sameName(entry.seller(), i.data().seller())) {
                    copies.put(file, i.data().file());
                    return I18n.t("manager.received.known", entry.number());
                }
            byte[] content = Files.readAllBytes(file);
            EInvoice.Validation v = null;
            String notChecked = null;
            try {
                v = EInvoice.validate(content, file.getFileName().toString());
            } catch (RuntimeException e) {
                // An error in the check is no reason to refuse the invoice.
                Log.exception(e);
                notChecked = I18n.t("manager.preview.notChecked", Errors.reason(e));
            }
            Path target = m.storeReceived(file, entry);
            stored.add(target);
            copies.put(file, target);
            String result = I18n.t("manager.received.stored", entry.number(), entry.seller(),
                    m.folder().relativize(target));
            if (v == null)
                return result + "\n" + notChecked;
            if (v.findings().isEmpty())
                return result + "\n" + I18n.t("manager.received.valid");
            StringBuilder sb = new StringBuilder(result).append('\n').append(I18n.t(
                    v.valid() ? "manager.received.warnings" : "manager.received.findings", ValidationDialog.summary(v)));
            for (InvoiceFinding f : v.findings())
                sb.append("\n  ").append(f.line());
            return sb.toString();
        } catch (FileAlreadyExistsException e) {
            return I18n.t("manager.received.exists", e.getMessage());
        } catch (Exception e) {
            Log.exception(e);
            return I18n.t("manager.storeFailed", Errors.reason(e));
        }
    }

    /**
     * Copies a file that belongs to a received invoice, e.g. the PDF that was sent with an XRechnung.
     *
     * @param copy The file of the invoice in the folder of the business, null if it wasn't imported.
     * @return What happened, for the report.
     */
    private static String importOther(Business m, Path file, InvoiceFiles invoice, Path copy) {
        String number = invoice.data().number();
        if (copy == null)
            return I18n.t("manager.received.other.left", number);
        try {
            return I18n.t("manager.received.other", number, m.folder().relativize(m.storeReceived(file, invoice, copy)));
        } catch (FileAlreadyExistsException e) {
            return I18n.t("manager.received.exists", e.getMessage());
        } catch (Exception e) {
            Log.exception(e);
            return I18n.t("manager.storeFailed", Errors.reason(e));
        }
    }

    /**
     * The user types or changes the values of a received PDF without invoice data.
     */
    void typeReceived(InvoiceFiles invoice) {
        Path pdf = invoice.data().file();
        if (TypedInvoiceDialog.edit(this, business, pdf))
            reloadAndSelect(pdf);
    }

    /**
     * Notes a received invoice as paid, on the day the user enters, or as not paid.
     */
    void settleReceived(InvoiceFiles invoice, boolean paid) {
        InvoiceEntry e = invoice.data();
        Paid entered = paid ? askPaid(e, e.seller(), e.payable(), List.of()) : null;
        if (paid && entered == null)
            return;
        Ledger l = readLedgerForChange();
        if (l == null)
            return;
        l.settle(key(e.file()), entered == null ? null : entered.date());
        saveLedger(l);
    }

    // ---------------------------------------------------------------- deleting

    /**
     * Deletes a received invoice, e.g. one that was imported by mistake: all its files, and the note that it was paid.
     */
    void deleteReceived(InvoiceFiles invoice) {
        InvoiceEntry e = invoice.data();
        String name = e.number() == null ? invoice.files().get(0).getFileName().toString()
                : e.seller() == null ? e.number() : e.number() + " (" + e.seller() + ")";
        if (!confirmDelete(I18n.t("manager.received.deleteConfirm", name)))
            return;
        List<Path> files = new ArrayList<>(invoice.files());
        for (Path f : invoice.files())
            if (Files.exists(TypedInvoice.file(f)))
                files.add(TypedInvoice.file(f));
        if (deleteFiles(files))
            forget(e.file(), null);
        reload();
    }

    /**
     * Deletes a letter: its PDF and the file with its data. If it is the letter of a payment reminder, the user chooses
     * whether the reminder is removed too (proposed), e.g. when it was written for the wrong invoice.
     */
    void deleteLetter(Letter letter) {
        String name = letter.subject == null || letter.subject.isBlank() ? letter.file.getFileName().toString()
                : letter.subject.trim();
        Ledger.Reminder reminder = null;
        if (letter.reference != null)
            for (Ledger.Reminder r : ledger.remindersOf(letter.reference))
                if (letter.isLetterOf(r))
                    reminder = r;
        String where = I18n.t(hasTrash() ? "manager.delete.toTrash" : "manager.delete.forGood");
        Object message = I18n.t("manager.letters.deleteConfirm", name) + "\n" + where;
        JCheckBox withReminder = null;
        if (reminder != null) {
            withReminder = new JCheckBox(I18n.t("manager.letters.removeReminder", reminder.level(),
                    reminder.invoice()), true);
            message = new Object[]{message, withReminder};
        }
        if (JOptionPane.showConfirmDialog(this, message, I18n.t("manager.delete"), JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION)
            return;
        if (withReminder != null && !withReminder.isSelected())
            reminder = null;
        if (reminder != null)
            try {
                // Else only the letter would be gone.
                business.loadLedger();
            } catch (IOException e) {
                Log.exception(e);
                JOptionPane.showMessageDialog(this, I18n.t("manager.letters.notDeleted", business.ledgerFile(),
                        Errors.reason(e)), I18n.t("manager.delete"), JOptionPane.ERROR_MESSAGE);
                return;
            }
        if (deleteFiles(filesOf(letter)))
            forget(letter.file, reminder);
        reload();
    }

    /**
     * Removes what the payments have on a deleted document. If that fails, the document is deleted all the same, and the
     * user is told what is still noted.
     *
     * @param reminder The payment reminder to remove with its letter, null for none.
     */
    private void forget(Path file, Ledger.Reminder reminder) {
        String key = key(file);
        boolean paid = ledger.settledOn(key) != null;
        if (reminder == null && !paid && ledger.emailedOn(key) == null)
            return;
        try {
            Ledger l = business.loadLedger();
            l.settle(key, null);
            l.setEmailed(key, null);
            if (reminder != null)
                l.remove(reminder);
            l.save(business.ledgerFile());
        } catch (IOException e) {
            Log.exception(e);
            // The day of an e-mail does no harm: it is removed when the next document gets the file name.
            if (reminder == null && !paid)
                return;
            JOptionPane.showMessageDialog(activeWindow(), I18n.t("manager.deletedOnly", business.ledgerFile(),
                    Errors.reason(e)) + "\n\n" + (reminder == null ? I18n.t("manager.deletedOnly.paid")
                    : I18n.t("manager.deletedOnly.reminder", reminder.level(), reminder.invoice())),
                    I18n.t("manager.delete"), JOptionPane.WARNING_MESSAGE);
        }
    }

    /**
     * The PDF of the letter and the file with its data, if there is one.
     */
    private static List<Path> filesOf(Letter letter) {
        List<Path> files = new ArrayList<>();
        files.add(letter.file);
        Path data = LetterFiles.dataFile(letter.file);
        if (Files.exists(data))
            files.add(data);
        return files;
    }

    /**
     * True if the system has a trash the files can be moved to.
     */
    private static boolean hasTrash() {
        return Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.MOVE_TO_TRASH);
    }

    boolean confirmDelete(String question) {
        String where = I18n.t(hasTrash() ? "manager.delete.toTrash" : "manager.delete.forGood");
        return JOptionPane.showConfirmDialog(activeWindow(), question + "\n" + where, I18n.t("manager.delete"),
                JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) == JOptionPane.YES_OPTION;
    }

    /**
     * Moves the files to the trash of the system, or deletes them if it has none. Stops at the first one that fails,
     * e.g. because another program has it open; the user is told.
     *
     * @return True if all are gone.
     */
    boolean deleteFiles(List<Path> files) {
        boolean trash = hasTrash();
        for (Path f : files) {
            try {
                // If its folder is gone, the file isn't deleted: it is there again with the folder.
                Business.check(business.folder());
                if (trash) {
                    if (Files.exists(f) && !Desktop.getDesktop().moveToTrash(f.toFile()))
                        throw new IOException(I18n.t("manager.delete.notMoved"));
                } else
                    Files.deleteIfExists(f);
            } catch (Exception e) {
                Log.exception(e);
                JOptionPane.showMessageDialog(activeWindow(), I18n.t("manager.deleteFailed", business.folder().relativize(f),
                        Errors.reason(e)), I18n.t("manager.delete"), JOptionPane.ERROR_MESSAGE);
                return false;
            }
        }
        return true;
    }

    /**
     * Writes all files of the business into a ZIP file the user chooses.
     */
    void backup() {
        Path parent = business.folder().getParent();
        JFileChooser fc = new JFileChooser(parent == null ? null : parent.toFile());
        fc.setDialogTitle(I18n.t("manager.settings.backup"));
        fc.setFileFilter(new FileNameExtensionFilter("ZIP", "zip"));
        String name = InvoiceFiles.fileName(business.name() + " " + LocalDate.now()) + ".zip";
        fc.setSelectedFile(parent == null ? new File(name) : parent.resolve(name).toFile());
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION)
            return;
        File f = fc.getSelectedFile();
        if (!f.getName().toLowerCase(Locale.ROOT).endsWith(".zip"))
            f = new File(f.getParentFile(), f.getName() + ".zip");
        if (f.exists() && JOptionPane.showConfirmDialog(this, I18n.t("manager.replaceFile", f.getName()),
                I18n.t("manager.settings.backup"), JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION)
            return;
        final Path zip = f.toPath();
        final Business m = business;
        waiting(true);
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws Exception {
                m.backup(zip);
                return null;
            }

            @Override
            protected void done() {
                waiting(false);
                try {
                    get();
                    toast(ToastType.SUCCESS, I18n.t("manager.settings.backup.done", UI.escapeHtml(zip.toString())));
                } catch (Exception e) {
                    Log.exception(e);
                    JOptionPane.showMessageDialog(InvoiceManagerWindow.this,
                            I18n.t("manager.settings.backup.failed", Errors.reason(e)),
                            I18n.t("manager.settings.backup"), JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    /**
     * Closes the business; the window shows the start page.
     */
    void closeBusinessByUser() {
        if (!canLeaveSettings())
            return;
        closeBusiness();
        fillChooser();
        showBusiness();
    }

    /**
     * Shows subject and text of a reminder level with the values of an invoice: the first overdue one, else the
     * latest invoice. The texts and the format of dates and amounts are those of the language.
     */
    void previewReminder(ReminderLevel level, int number, BigDecimal interestRate, Locale language) {
        InvoiceFiles sample = null;
        for (InvoiceFiles i : invoices) {
            InvoiceStatus s = status(i.data());
            if (s == null || s.state() == InvoiceStatus.State.CREDIT_NOTE)
                continue;
            if (s.state() == InvoiceStatus.State.OVERDUE) {
                sample = i;
                break;
            }
            if (sample == null || (i.data().issueDate() != null && sample.data().issueDate() != null
                    && i.data().issueDate().isAfter(sample.data().issueDate())))
                sample = i;
        }
        if (sample == null) {
            JOptionPane.showMessageDialog(this, I18n.t("manager.settings.reminder.preview.none"),
                    I18n.t("manager.settings.reminder.preview"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        LocalDate today = LocalDate.now();
        InvoiceStatus s = status(sample.data());
        ReminderLevel.Texts t = level.texts(language);
        String text = level.fill(t.subject(), sample.data(), s, number, today, interestRate, language) + "\n\n"
                + level.fill(t.text(), sample.data(), s, number, today, interestRate, language);
        JTextArea area = new JTextArea(text, 16, 64);
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setCaretPosition(0);
        JOptionPane.showMessageDialog(this, new Object[]{I18n.t("manager.settings.reminder.preview.with",
                        sample.data().number()), new JScrollPane(area)}, I18n.t("manager.settings.reminder.preview"),
                JOptionPane.PLAIN_MESSAGE);
    }

    /**
     * Shows a message that goes away by itself. The text is HTML: escape values with {@link UI#escapeHtml}.
     */
    private void toast(ToastType type, String html) {
        toaster.toast(type, type == ToastType.ERROR ? 20000 : 6000, "<html>" + html + "</html>");
    }

    /**
     * Shows that an invoice or a letter was stored, with a link that creates an e-mail with it. It stays longer than
     * other messages: that is often the next step.
     */
    private void stored(String html, Path file) {
        toaster.toast(ToastType.SUCCESS, 15000, "<html>" + html + "<br>"
                + LinkHandlerFactory.link(LinkHandlerFactory.email(file), I18n.t("manager.email")) + "</html>");
    }

    // ---------------------------------------------------------------- WizardHost

    @Override
    public Window window() {
        return this;
    }

    @Override
    public PdfStandardProfile profile() {
        return business.letterPdfStandard();
    }

    /**
     * Stores a letter in the business it was started in; by now another one may be open here, or none. The letter of a
     * payment reminder is stored under the name of the reminder, which is noted with it. For a changed letter the user
     * chooses whether it is replaced: the old one may have been sent, or changed elsewhere since it was opened.
     */
    @Override
    public boolean openGenerated(byte[] pdf, LetterData letter, LetterContext context) {
        Component parent = activeWindow();
        Business b = context.business();
        LocalDate date = letter.date != null ? letter.date : LocalDate.now();
        Ledger.Reminder started = context.reminder();
        if (started != null) {
            Ledger.Reminder other = null;
            try {
                for (Ledger.Reminder r : b.loadLedger().remindersOf(started.invoice()))
                    if (r.level() >= started.level() && !r.date().isBefore(started.date()))
                        other = r;
            } catch (IOException e) {
                // Told by storeLetter().
                Log.debug("Payments of %s: %s", b.folder(), e.getMessage());
            }
            // Written here before, or elsewhere since this letter was started.
            if (other != null && JOptionPane.showConfirmDialog(parent, I18n.t("manager.reminder.again", other.level(),
                    other.invoice(), formatDate(other.date())), I18n.t("manager.remind"), JOptionPane.YES_NO_OPTION,
                    JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION)
                return false;
            return storeLetter(parent, b, pdf, letter,
                    I18n.t("manager.reminderFile", started.level(), started.invoice()), date,
                    new Ledger.Reminder(started.invoice(), date, started.level()));
        }
        Path edited = context.edited();
        if (edited != null && Files.exists(edited)) {
            FileState now;
            boolean changed;
            try {
                now = LetterFiles.state(edited);
                changed = context.opened().isChanged();
            } catch (IOException e) {
                Log.exception(e);
                Object[] options = {I18n.t("manager.letters.replace.new"), I18n.t("common.cancel")};
                if (JOptionPane.showOptionDialog(parent, I18n.t("manager.letters.replace.unreadable",
                                edited.getFileName(), Errors.reason(e)), I18n.t("manager.letters.replace.title"),
                        JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[1]) != 0)
                    return false;
                return storeLetter(parent, b, pdf, letter, Business.letterName(letter), date, null);
            }
            Ledger.Reminder reminder = null;
            String message = I18n.t("manager.letters.replace", edited.getFileName());
            if (changed)
                message += "\n\n" + I18n.t("manager.letters.replace.changed");
            try {
                reminder = letter.date == null ? null : movedReminder(b, edited, letter);
                if (reminder != null)
                    message += "\n\n" + I18n.t("manager.letters.replace.reminder", reminder.level(),
                            reminder.invoice(), formatDate(letter.date));
            } catch (IOException e) {
                Log.exception(e);
                message += "\n\n" + I18n.t("manager.letters.replace.unknown", b.ledgerFile(), Errors.reason(e));
            }
            Object[] options = {I18n.t("manager.letters.replace.yes"), I18n.t("manager.letters.replace.new"),
                    I18n.t("common.cancel")};
            // After a change elsewhere the Enter key keeps both.
            int answer = JOptionPane.showOptionDialog(parent, message, I18n.t("manager.letters.replace.title"),
                    JOptionPane.DEFAULT_OPTION, changed ? JOptionPane.WARNING_MESSAGE : JOptionPane.QUESTION_MESSAGE,
                    null, options, options[changed ? 1 : 0]);
            if (answer == 0)
                return replaceLetter(parent, pdf, letter, new LetterContext(b, null, edited, now), reminder);
            if (answer != 1)
                return false;
        }
        return storeLetter(parent, b, pdf, letter, Business.letterName(letter), date, null);
    }

    /**
     * The payment reminder a stored letter belongs to if the changed letter has another date, else null. The reminder
     * finds its letter by the date, so it has to get the new one.
     *
     * @throws IOException If the payments can't be read.
     */
    private Ledger.Reminder movedReminder(Business b, Path file, LetterData changed) throws IOException {
        LetterData old;
        try {
            old = LetterFiles.read(file);
        } catch (IOException e) {
            Log.debug("Letter %s: %s", file, e.getMessage());
            return null;
        }
        if (old == null || old.date == null || old.date.equals(changed.date))
            return null;
        Letter before = new Letter(file, old.date, old);
        // About another invoice now: it isn't the letter of this reminder any more.
        if (before.reference == null || !before.reference.equals(new Letter(file, changed.date, changed).reference))
            return null;
        for (Ledger.Reminder r : b.loadLedger().remindersOf(before.reference))
            if (before.isLetterOf(r))
                return r;
        return null;
    }

    /**
     * Replaces a letter of the business by the changed one.
     *
     * @param context  The letter with the files the user was asked about.
     * @param reminder The payment reminder that gets the date of the letter, null for none.
     */
    private boolean replaceLetter(Component parent, byte[] pdf, LetterData letter, LetterContext context,
                                  Ledger.Reminder reminder) {
        try {
            // Changed once more while the user was asked: asks again.
            if (context.opened().isChanged())
                return openGenerated(pdf, letter, context);
            context.business().replaceLetter(context.edited(), pdf, letter);
        } catch (IOException e) {
            storeFailed(parent, e);
            return false;
        }
        letterStored(context.business(), context.edited(), reminder,
                reminder == null ? null : new Ledger.Reminder(reminder.invoice(), letter.date, reminder.level()));
        return true;
    }

    private static void storeFailed(Component parent, IOException e) {
        Log.exception(e);
        JOptionPane.showMessageDialog(parent, I18n.t("manager.storeFailed", Errors.reason(e)), I18n.t("manager.app"),
                JOptionPane.ERROR_MESSAGE);
    }

    /**
     * Stores an invoice in the business that is open. The wizards say themselves which one it is.
     */
    @Override
    public boolean openGenerated(byte[] pdf) {
        return openGenerated(pdf, new InvoiceContext(business, null, null, null));
    }

    /**
     * Stores an invoice in the business it was started in, under its number in the folder of its year; by now another
     * business may be open here, or none. Its draft isn't needed any more.
     */
    @Override
    public boolean openGenerated(byte[] pdf, InvoiceContext context) {
        Component parent = activeWindow();
        Business b = context.business();
        InvoiceEntry entry;
        try {
            entry = InvoiceScan.readPdf(pdf);
        } catch (IOException e) {
            storeFailed(parent, e);
            return false;
        }
        if (entry == null)
            return storeLetter(parent, b, pdf, null, Business.letterName(null), LocalDate.now(), null);
        Path file = InvoiceFiling.store(parent, I18n.t("manager.app"), b, pdf, entry, context.recurring());
        if (file == null)
            return false;
        deleteStoredDraft(parent, context);
        String path = UI.escapeHtml(b.folder().relativize(file).toString());
        if (!isOpen(b)) {
            // Without the link for an e-mail: that needs the business to be open.
            toast(ToastType.SUCCESS, I18n.t("manager.invoiceStored.other", UI.escapeHtml(entry.number()),
                    UI.escapeHtml(b.name()), path));
            return true;
        }
        noteEmail(file, null);
        stored(I18n.t("manager.invoiceStored", UI.escapeHtml(entry.number()), path), file);
        showTab(TAB_INVOICES);
        reloadAndSelect(file);
        return true;
    }

    /**
     * Deletes the draft of an invoice that was stored. One that was changed elsewhere stays, the user decides.
     */
    private void deleteStoredDraft(Component parent, InvoiceContext context) {
        if (context.draft() == null)
            return;
        String problem;
        try {
            if (!Files.exists(context.draft()))
                return;
            if (!context.opened().isChanged()) {
                SafeFile.delete(context.draft());
                return;
            }
            problem = I18n.t("drafts.kept");
        } catch (IOException e) {
            Log.exception(e);
            problem = I18n.t("drafts.notDeleted", Errors.reason(e));
        }
        JOptionPane.showMessageDialog(parent, problem, I18n.t("drafts.title"), JOptionPane.WARNING_MESSAGE);
    }

    @Override
    public void draftStored(InvoiceContext context) {
        if (!isOpen(context.business()))
            return;
        toast(ToastType.SUCCESS, I18n.t("manager.draftStored"));
        reload(true);
    }

    /**
     * If this is the business that is open.
     */
    private boolean isOpen(Business b) {
        return business != null && business.folder().equals(b.folder());
    }

    /**
     * Stores a letter in the letter folder of its year, see {@link Business#storeLetter}.
     *
     * @param reminder The payment reminder that is noted with it, null for none. If it can't be noted because the
     *                 payments can't be read, the letter isn't stored either.
     */
    private boolean storeLetter(Component parent, Business b, byte[] pdf, LetterData letter, String name,
                                LocalDate date, Ledger.Reminder reminder) {
        if (reminder != null)
            try {
                b.loadLedger();
            } catch (IOException e) {
                Log.exception(e);
                JOptionPane.showMessageDialog(parent, I18n.t("manager.reminder.notStored", b.ledgerFile(),
                        Errors.reason(e)), I18n.t("manager.app"), JOptionPane.ERROR_MESSAGE);
                return false;
            }
        Path file;
        try {
            file = b.storeLetter(pdf, letter, name, date);
        } catch (IOException e) {
            storeFailed(parent, e);
            return false;
        }
        letterStored(b, file, null, reminder);
        return true;
    }

    /**
     * After a letter was stored or replaced in a business: notes what that changes in its ledger and tells the user. The
     * letter counts as stored, also if the ledger can't be saved then.
     *
     * @param before The payment reminder of the letter that was replaced, null for none.
     * @param now    The payment reminder of the letter now, null for none.
     */
    private void letterStored(Business b, Path file, Ledger.Reminder before, Ledger.Reminder now) {
        boolean open = isOpen(b);
        boolean changed = now != null;
        try {
            Ledger l = b.loadLedger();
            if (now != null && (before == null || l.remove(before)))
                l.add(now);
            // An e-mail had the letter as it was before.
            if (l.emailedOn(key(b, file)) != null) {
                l.setEmailed(key(b, file), null);
                changed = true;
            }
            if (changed) {
                l.save(b.ledgerFile());
                if (open) {
                    ledger = l;
                    showStatus();
                }
            }
        } catch (IOException e) {
            Log.exception(e);
            // Without a change nothing is missing; that they can't be read is told by reload().
            if (changed) {
                String message = I18n.t("manager.letterStoredOnly", b.ledgerFile(), Errors.reason(e));
                if (now != null)
                    message += "\n\n" + (before == null
                            ? I18n.t("manager.letterStoredOnly.reminder", now.level(), now.invoice())
                            : I18n.t("manager.letterStoredOnly.moved", now.level(), now.invoice(),
                            formatDate(before.date())));
                JOptionPane.showMessageDialog(activeWindow(), message, I18n.t("manager.app"),
                        JOptionPane.WARNING_MESSAGE);
            }
        }
        String path = UI.escapeHtml(b.folder().relativize(file).toString());
        if (open) {
            stored(I18n.t("manager.letterStored", path), file);
            reloadAndSelect(file);
        } else {
            // Without the link for an e-mail: that needs the business to be open.
            toast(ToastType.SUCCESS, I18n.t("manager.letterStored.other", UI.escapeHtml(b.name()), path));
        }
    }

    /**
     * Opens the file in a window of its own: a PDF in a PDF window of the program (the Invoice Manager runs in it, see
     * {@link UI#openWindow}), an XML invoice in an {@link InvoiceFileWindow}.
     */
    @Override
    public boolean openFile(Path file) {
        if (InvoiceFileWindow.isXml(file))
            InvoiceFileWindow.open(file, this);
        else
            UI.openWindow(file);
        return true;
    }

    /**
     * The window in front, e.g. the dialog of a wizard, for messages.
     */
    private Component activeWindow() {
        Window w = KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
        return w != null ? w : this;
    }
}
