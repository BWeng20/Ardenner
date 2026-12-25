package com.bw.ardenner.ui;


import com.bw.ardenner.Errors;
import com.bw.jtools.svg.SVGConverter;
import com.bw.jtools.ui.ShapeIcon;
import com.bw.jtools.ui.ShapeMultiResolutionImage;
import com.bw.ardenner.*;
import com.bw.ardenner.invoice.EInvoice;
import com.bw.ardenner.invoice.InvoiceEntry;
import com.bw.ardenner.EuTrustedLists;
import com.bw.ardenner.invoicemanager.Business;
import com.bw.ardenner.model.DocumentProxy;
import com.bw.ardenner.model.MergeOptions;
import com.bw.ardenner.model.Page;
import com.bw.ardenner.model.RenderQueue;
import com.bw.ardenner.toast.Toast;
import com.bw.ardenner.toast.ToastType;
import com.bw.ardenner.toast.Toaster;
import com.bw.ardenner.ui.fonts.FontsDialog;
import com.bw.ardenner.ui.fonts.ImportedFontsDialog;
import com.bw.ardenner.ui.plugin.PluginsDialog;
import com.bw.ardenner.ui.invoice.InvoiceView;
import com.bw.ardenner.ui.invoicemanager.InvoiceFiling;
import com.bw.ardenner.ui.wizard.StartPage;
import com.bw.ardenner.ui.wizard.Wizard;
import com.bw.ardenner.ui.wizard.WizardHost;
import com.bw.ardenner.ui.wizard.Wizards;
import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.fonts.inter.FlatInterFont;
import com.formdev.flatlaf.fonts.jetbrains_mono.FlatJetBrainsMonoFont;
import com.formdev.flatlaf.fonts.roboto.FlatRobotoFont;
import com.formdev.flatlaf.fonts.roboto_mono.FlatRobotoMonoFont;
import com.formdev.flatlaf.util.SystemInfo;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.multipdf.Splitter;
import org.apache.pdfbox.pdfwriter.compress.CompressParameters;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.MenuEvent;
import javax.swing.event.MenuListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.dnd.DnDConstants;
import java.awt.dnd.DropTarget;
import java.awt.dnd.DropTargetAdapter;
import java.awt.dnd.DropTargetDropEvent;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.beans.PropertyChangeListener;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Main panel to show the pdf tool. Wrap this panel into a frame to create an app.
 * See {@link Main#main(String[])}.<br>
 * The UI holds the controls, the document and all actions. The panels ({@link DocumentPanel},
 * {@link StandardPanel}, {@link PageToolsStrip}, ...) only arrange the controls, they get them from here.
 */
public class UI extends JPanel implements WizardHost {

    /**
     * The windows of the apps that are open, the PDF windows and the Invoice Manager (only used on the event dispatch thread): the
     * program ends when the last one is closed.
     */
    private static int openWindows;

    /**
     * The PDF window that was active last, null if none is open (only used on the event dispatch thread). A start of
     * Ardenner without files brings it to the front.
     */
    private static UI lastActive;

    /**
     * True when the handler of the system's quit is installed (only used on the event dispatch thread).
     */
    private static boolean quitHandlerSet;

    /**
     * The window of this user interface.
     */
    private JFrame frame;

    /**
     * The file name of the document, shown in the title of the window; null without a document or for a generated one.
     */
    private String documentName;
    /**
     * The business that keeps the loaded file as issued or received invoice (see {@link Business#keeping}), null if
     * none does. The file must not be changed; the title of the window names the business.
     */
    private Business keptBy;
    /**
     * The business proposed when the document is filed in the Invoice Manager: the one of the wizard that made the
     * invoice, of the loaded issued invoice, or the one chosen last time. Null for none.
     */
    private Business filingBusiness;

    /**
     * True when {@link #setupLookAndFeel()} has run (only used on the event dispatch thread).
     */
    private static boolean lookAndFeelSet;

    private static final Map<String, Icon> icons = new HashMap<>();

    private int encryptionKeyLength = 256;

    final Toaster toaster = new Toaster();

    protected static JFileChooser savePdfChooser;
    protected static JFileChooser pdfChooser;
    protected static JFileChooser imageChooser;
    protected static JFileChooser signatureChooser;

    protected static FileNameExtensionFilter pdfFilter = new FileNameExtensionFilter(I18n.t("filter.pdf"), "pdf");
    protected static FileNameExtensionFilter imageFilter = new FileNameExtensionFilter(I18n.t("filter.image"), "jpeg", "jpg", "png");
    protected static FileNameExtensionFilter sigFilter = new FileNameExtensionFilter(I18n.t("filter.p12"), "p12");

    final RevealPasswordField ownerPasswordField = new RevealPasswordField();
    final RevealPasswordField userPasswordField = new RevealPasswordField();

    final JButton saveButton = new JButton(I18n.t("ui.save"));
    /**
     * Stores the document with its invoice in the invoice folder of a business, see
     * {@link #doStoreInBusiness()}.
     */
    final JButton storeButton = new JButton(I18n.t("filing.store"));
    /**
     * Shown next to the save button while the document has changes that are not saved.
     */
    final JLabel modifiedIndicator = new JLabel(I18n.t("ui.modified"), getIcon("svg/status-modified"), SwingConstants.LEADING);
    final JCheckBox compression = new JCheckBox(I18n.t("ui.compression"));

    final PageWidgetContainer pages = new PageWidgetContainer();
    /**
     * The zoom of the pages, at the bottom of the {@link PageToolsStrip} (the pages keep the full height), like in
     * the {@link RedactionDialog}: a step bigger or smaller, the percent between, fit the pages to the width.
     * Ctrl and the mouse wheel zoom too, see {@link ZoomView}.
     */
    final ZoomBar zoomBar = new ZoomBar(pages, true);
    private static final String CARD_START = "start";
    private static final String CARD_PAGES = "pages";
    /**
     * Shows the start page while there is no document, otherwise the pages.
     */
    private final JPanel pagesCards = new JPanel(new java.awt.CardLayout());
    private StartPage startPage;
    protected DocumentProxy documentProxy;
    final InvoiceActions invoiceActions = new InvoiceActions(this, toaster);
    private PageWidget selectedPage;

    final JLabel pdfStandard = new JLabel();
    final JButton standardButton = new JButton(I18n.t("ui.standardButton"));
    final JButton generateOwner = new JButton(getIcon("svg/button-generate"));
    /**
     * If the effective document declares PDF/A. Everything that would violate PDF/A is disabled then.
     */
    private volatile boolean pdfaMode;
    /**
     * Set for a new main document until it is loaded: a loaded document is not repaired.
     */
    private boolean initialLoad;
    /**
     * If the effective document contained an invoice at the last update. Adding one repairs the document.
     */
    private boolean hadInvoice;
    /**
     * True while the standard is switched: the check of the result is part of the switch.
     */
    private volatile boolean switchingStandard;
    /**
     * True while the PDF/A check runs.
     */
    private final java.util.concurrent.atomic.AtomicBoolean pdfaChecking = new java.util.concurrent.atomic.AtomicBoolean();
    /**
     * The violations the user was told about, so they are not shown again for the same document.
     */
    private DocumentProxy reportedProxy;
    private ValidationResult reportedResult = ValidationResult.conform();
    /**
     * The document state the last PDF/A check was done for, see {@link DocumentProxy#getContentGeneration()}.
     * Rotating, moving or deleting pages doesn't change it, so they start no check.
     */
    private DocumentProxy checkedProxy;
    private int checkedGeneration;
    final JCheckBox useDocumentInformation = new JCheckBox(I18n.t("ui.useDocInfo"));
    final JButton clearInformation = new JButton(I18n.t("ui.clearInfo"));
    final JButton exportXmp = new JButton(I18n.t("ui.exportXmp"));
    final JTextField title = new JTextField(15);
    final JTextField author = new JTextField(15);
    final JTextField creator = new JTextField(15);
    final JTextField producer = new JTextField(15);
    final JTextField subject = new JTextField(15);

    final JTextField keywords = new JTextField(15);
    /**
     * The error toasts of the current document. They stay until the user closes them or a new document is loaded.
     */
    private final java.util.List<Toast> documentErrors = new java.util.ArrayList<>();
    /**
     * The "Loading…" toast of the main document while it is loaded, closed if the loading fails.
     */
    private final Toast[] loadingToast = new Toast[1];

    /////////////////////////////////////////////
    // Signing
    /// //////////////////////////////////////////
    final JCheckBox sign = new JCheckBox(I18n.t("ui.sign"));
    final JLabel signatureKeyFileName = new JLabel();
    /**
     * The signatures of the opened file, see {@link #checkSignatures}.
     */
    private SignaturesPanel signaturesPanel;
    /**
     * The file whose signatures were checked last, and its time and length then: it is checked again with other root
     * certificates only if it is unchanged.
     */
    private File signaturesFile;
    /**
     * The files the open document was read from or written to, with their time and length then, see {@link #remember}.
     */
    private final Map<Path, String> ownFiles = new HashMap<>();
    private long signaturesFileTime;
    private long signaturesFileLength;
    private File signatureKeyFile;
    final RevealPasswordField signaturePasswordField = new RevealPasswordField();
    final JButton browseSignature = new JButton(I18n.t("ui.selectP12"));


    /////////////////////////////////////////////
    // Permissions
    /// //////////////////////////////////////////

    final JCheckBox allowPrinting = new JCheckBox(I18n.t("perm.print"));
    final JCheckBox allowExtraction = new JCheckBox(I18n.t("perm.extract"));
    final JCheckBox allowModification = new JCheckBox(I18n.t("perm.modify"));
    final JCheckBox allowFillIn = new JCheckBox(I18n.t("perm.fillIn"));
    final JCheckBox allowAssembly = new JCheckBox(I18n.t("perm.assemble"));
    final JCheckBox allowAnnotations = new JCheckBox(I18n.t("perm.annotations"));

    /////////////////////////////////////////////
    // Page manipulation
    /// //////////////////////////////////////////

    final RoundSvgButton deleteButton = new RoundSvgButton("/svg/page-tool-delete.svg");
    final JMenuItem renderToImageButton = new JMenuItem(I18n.t("ui.toImage.item"));
    final JMenuItem renderAllToImageButton = new JMenuItem(I18n.t("ui.allToImages.item"));
    final RoundSvgButton redactButton = new RoundSvgButton("/svg/page-tool-redact.svg");
    final RoundSvgButton qrButton = new RoundSvgButton("/svg/page-tool-qr.svg");
    final RoundSvgButton rotateClockwiseButton = new RoundSvgButton("/svg/page-tool-rotate.svg");
    final RoundSvgButton rotateAllClockwiseButton = new RoundSvgButton("/svg/page-tool-rotate-all.svg");
    /**
     * Change the order of the pages. Their symbols show a page with an arrow, so they don't look like the
     * {@link #previousPageButton} and the {@link #nextPageButton}, which only select.
     */
    final RoundSvgButton moveUp = new RoundSvgButton("/svg/page-tool-move-up.svg");
    final RoundSvgButton moveDown = new RoundSvgButton("/svg/page-tool-move-down.svg");
    /**
     * Select the previous and the next page, above and below the {@link #pageCounter}.
     */
    final RoundSvgButton previousPageButton = new RoundSvgButton("/svg/page-tool-previous.svg",
            RoundSvgButton.NAVIGATION_SIZE_IN_FONT_HEIGHTS);
    final RoundSvgButton nextPageButton = new RoundSvgButton("/svg/page-tool-next.svg",
            RoundSvgButton.NAVIGATION_SIZE_IN_FONT_HEIGHTS);
    final JMenuItem exportImages = new JMenuItem(I18n.t("ui.exportImages.item"));
    /**
     * Opens the menu with the image actions of the pages.
     */
    final RoundSvgButton imagesButton = new RoundSvgButton("/svg/page-tool-images.svg");
    private final JPopupMenu imagesMenu = new JPopupMenu();
    /**
     * Tells why passwords and permissions can't be set, on top of the {@link PermissionsPanel}. Empty if they can. It
     * always has the height of two lines, so the controls below don't move when the text changes.
     */
    final JLabel permissionsHint = new JLabel(" ") {
        @Override
        public Dimension getPreferredSize() {
            Dimension size = super.getPreferredSize();
            size.height = Math.max(size.height, 2 * getFontMetrics(getFont()).getHeight());
            return size;
        }
    };
    /**
     * Says where the checked permissions come from: the loaded file, below the {@link PermissionsPanel}. Empty
     * without a document.
     */
    final JLabel loadedPermissions = new JLabel(" ");
    /**
     * Selected page and page count, on top of the {@link PageToolsStrip}.
     */
    final PageCounter pageCounter = new PageCounter(rotateClockwiseButton);
    /**
     * The rotation of the selected page, below the {@link #pageCounter}.
     */
    final PageOrientation pageOrientation = new PageOrientation();
    final JButton browseButton = new JButton(I18n.t("menu.file.open"), getIcon("openPdf"));
    final JButton browseAppendButton = new JButton(I18n.t("menu.file.add"), getIcon("addPdf"));
    /**
     * The e-invoice of the document, read only, see {@link InvoicePanel}.
     */
    final InvoiceView invoiceView = new InvoiceView(toaster);
    /**
     * The result of the automatic check of the invoice of the document, or empty if there is none, see
     * {@link InvoiceActions}.
     */
    final JLabel invoiceStatus = new JLabel(" ");
    /**
     * Shows the messages and the report of the check of the invoice.
     */
    final JButton invoiceDetailsButton = new JButton(I18n.t("ui.invoice.details"));
    final JButton invoiceRepairButton = new JButton(I18n.t("ui.invoice.repair"));
    final JButton validatePdfaButton = new JButton(I18n.t("menu.validation.pdfa"));
    /**
     * Identifiers of the side tabs, see {@link SideTabs}. They are stored in the preferences.
     */
    private static final String TAB_DOCUMENT = "document";
    private static final String TAB_INVOICE = "invoice";
    private static final String TAB_PERMISSIONS = "permissions";
    private static final String TAB_ATTACHMENTS = "attachments";
    private static final String TAB_WIZARDS = "wizards";
    private static final String TAB_TEMPLATES = "templates";

    final RoundSvgButton invoiceHelp = RoundSvgButton.createBadge();

    final RoundSvgButton permissionHelp = RoundSvgButton.createBadge();
    final RoundSvgButton signingHelp = RoundSvgButton.createBadge();

    /////////////////////////////////////////////
    // Splitting
    /// //////////////////////////////////////////
    final JSpinner pagesPerDocument = new NumberSpinner(1, 1, 100, 1);
    final JButton splitDocument = new JButton(I18n.t("ui.split"));

    protected final RenderQueue renderQueue = new RenderQueue();

    /**
     * The controls on the left, the page preview on the right, see {@link #createLayout()}.
     */
    private JSplitPane splitPane;
    /**
     * The panels of the open tabs, left of the divider.
     */
    private TabDrawer drawer;
    /**
     * The colored tabs beside the drawer.
     */
    private SideTabs sideTabs;
    /**
     * Scrolls the drawer, hidden with it.
     */
    private JScrollPane controlsScroll;
    /**
     * Open, add and save below the tabs and the drawer.
     */
    private ActionBar actionBar;
    /**
     * The files attached to the document that are not shown elsewhere.
     */
    private AttachmentsPanel attachmentsPanel;
    /**
     * Counts the reads of the attachments: only the result of the last one is shown.
     */
    private int attachmentsGeneration;
    /**
     * Where the user put the divider (pixels from the left edge of the split pane), 0 if the user never moved it. The
     * divider is there, but never left of what the open tabs need, see {@link #dividerTarget(int)}. This value, not the
     * place of the divider, is what is stored.
     */
    private int userDivider;
    /**
     * The width of the controls as long as the user has no choice: the most that a tab other than the invoice needed so
     * far (the content grows, e.g. with the standard of a document). So the divider doesn't move between these tabs,
     * only for the invoice, which needs more. It is not stored.
     */
    private int defaultDivider;
    /**
     * Where the running move of the divider ends.
     */
    private int dividerMovesTo;
    /**
     * True while the program moves the divider, so it is not taken for a move of the user.
     */
    private boolean adjustingDivider;
    private javax.swing.Timer dividerAnimation;
    /**
     * Duration of the move of the divider if another tab needs more or less room.
     */
    private static final int DIVIDER_MOVE_MS = 150;
    /**
     * Writes the window state a moment after the last change of the size or the divider, see {@link #applyWindowState}.
     */
    private javax.swing.Timer windowStateTimer;
    /**
     * What the preferences hold, or what the window had when it was shown if nothing is stored. Only a change is written,
     * so a user who never changes the window has nothing stored and gets the default size at each start.
     */
    private int storedWidth;
    private int storedHeight;
    private int storedDivider;
    private boolean storedMaximized;

    protected final Deque<UIPdfLoadWorker> loadWorker = new ArrayDeque<>();
    protected UIPdfLoadWorker currentLoader;

    public void handleDrop(DropTargetDropEvent dtde, boolean append) {
        // Not files (e.g. text dragged over the window): nothing to do.
        if (!dtde.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
            dtde.rejectDrop();
            return;
        }
        try {
            dtde.acceptDrop(DnDConstants.ACTION_COPY_OR_MOVE);
            if (dtde.getTransferable().getTransferData(DataFlavor.javaFileListFlavor) instanceof java.util.List<?> droppedFiles) {
                for (Object item : droppedFiles) {
                    if (item instanceof File file) {
                        if (append && documentProxy != null) {
                            appendPdf(file, new MergeOptions());
                        } else {
                            if (!confirmDiscard(I18n.t("ui.confirm.load")))
                                break;
                            selectPdf(file);
                            append = true;
                        }
                    }
                }
            }
        } catch (Exception ex) {
            Log.exception(ex);
            toaster.toast(ToastType.ERROR, 20000, I18n.t("toast.error"), escapeHtmlKeepLines(Errors.reason(ex)));
        }

    }

    public UI() {
        super(new BorderLayout());

        saveButton.setEnabled(false);
        storeButton.setEnabled(false);
        storeButton.setToolTipText(I18n.t("filing.store.tip"));
        LafStyle.font(saveButton, "Panel.font", Font.BOLD, 1.5f);
        setPrimary(saveButton);
        modifiedIndicator.setToolTipText(I18n.t("ui.modified.tip"));
        modifiedIndicator.setVisible(false);
        browseAppendButton.setEnabled(false);
        splitDocument.setEnabled(false);

        wireDocumentControls();
        pages.addSelectionListener(e -> setSelectedPage(e.getFirstIndex() < 0 ? null : pages.getSelectedPage()));
        wirePageControls();
        wirePermissionControls();
        wireSigningControls();

        browseButton.addActionListener(e -> doBrowsePdf());
        browseAppendButton.addActionListener(e -> runInBusy(() -> {
            if (documentProxy == null)
                doBrowsePdf();
            else
                doBrowseAdditionalPdf();
        }));

        saveButton.addActionListener(e -> doSave());
        storeButton.addActionListener(e -> doStoreInBusiness());
        splitDocument.addActionListener(e -> doSplit());

        add(createLayout(), BorderLayout.CENTER);

        updatePermissions();
        setSelectedPage(null);

        pages.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                updatePageCounter();
            }
        });
        renderQueue.start();

        SwingUtilities.invokeLater(() -> {
                    toaster.attachFrame((JFrame) SwingUtilities.getWindowAncestor(this));

                    String sigFile = getPref(Preferences.USER_PREF_SIG_FILE, null);
                    if (sigFile != null)
                        loadSignature(new File(sigFile));
                }
        );
    }

    /**
     * Colored tabs on the left open the controls (document with signing and splitting, invoice, permissions) in a drawer
     * beside them, one at a time; a click on the open tab hides the drawer, the bar below gets narrow then. Without a
     * document the drawer is hidden at first, see {@link #showLastTab()}. The pages are beside it, the tools for them
     * at the right edge. The tabs are described in {@link SideTabs}.
     */
    private JSplitPane createLayout() {
        final FontMetrics fm = getFontMetrics(UIManager.getFont("Panel.font"));
        final int charWith = fm.charWidth('W');

        drawer = new TabDrawer();
        drawer.setBorder(BorderFactory.createEmptyBorder(4, 8, 0, 5));
        // The drawer grows if the open tabs need more room than the controls have (e.g. the standard of a loaded
        // document is a longer text): the divider follows, nothing is cut off.
        drawer.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                SwingUtilities.invokeLater(() -> {
                    if (splitPane != null)
                        updateDivider();
                });
            }
        });
        // The document: the settings of the file (standard, compression), its information, and what is done with it as
        // a whole: signing and splitting.
        JPanel documentTab = new JPanel(new GridBagLayout());
        GridBagConstraints dgc = new GridBagConstraints();
        dgc.gridx = 0;
        dgc.weightx = 1;
        dgc.fill = GridBagConstraints.HORIZONTAL;
        dgc.anchor = GridBagConstraints.NORTHWEST;
        dgc.insets = new Insets(0, 0, 5, 0);
        dgc.gridy = 0;
        documentTab.add(new StandardPanel(this), dgc);
        dgc.gridy = 1;
        documentTab.add(new DocumentPanel(this), dgc);
        dgc.gridy = 2;
        signaturesPanel = new SignaturesPanel(this);
        documentTab.add(signaturesPanel, dgc);
        dgc.gridy = 3;
        documentTab.add(new BadgedBox(new SigningPanel(this), signingHelp), dgc);
        dgc.gridy = 4;
        documentTab.add(new SplitPanel(this), dgc);
        Color documentColor = new Color(0x4A7FC1);
        Color invoiceColor = new Color(0x2E9C94);
        Color permissionsColor = new Color(0xD9962B);
        Color attachmentsColor = new Color(0x8A63B8);
        Color wizardsColor = new Color(0xC0587E);
        Color templatesColor = new Color(0x5E8C3A);
        drawer.addPanel(TAB_DOCUMENT, documentTab);
        // The e-invoice of the document, read only, and its check.
        drawer.addPanel(TAB_INVOICE, new InvoicePanel(this));
        // The invoice data uses the height of the window: the view grows with it.
        drawer.setFillsHeight(TAB_INVOICE);
        drawer.addPanel(TAB_PERMISSIONS, new BadgedBox(new PermissionsPanel(this), permissionHelp));
        // Other files attached to the document: listed, opened and saved.
        attachmentsPanel = new AttachmentsPanel(this);
        drawer.addPanel(TAB_ATTACHMENTS, attachmentsPanel);
        // The wizards and apps that work with documents, e.g. the Invoice Manager.
        drawer.addPanel(TAB_WIZARDS, new WizardsPanel(this));
        // The templates: new ones, and the list of those there are.
        drawer.addPanel(TAB_TEMPLATES, new TemplatesPanel(this));

        SideTabs tabs = new SideTabs(List.of(
                new SideTabs.Spec(TAB_DOCUMENT, I18n.t("ui.tab.document"), "/svg/tab-document.svg", documentColor),
                new SideTabs.Spec(TAB_INVOICE, I18n.t("ui.tab.invoice"), "/svg/tab-invoice.svg", invoiceColor),
                new SideTabs.Spec(TAB_PERMISSIONS, I18n.t("ui.tab.permissions"), "/svg/tab-permissions.svg", permissionsColor),
                new SideTabs.Spec(TAB_ATTACHMENTS, I18n.t("ui.tab.attachments"), "/svg/tab-attachments.svg", attachmentsColor),
                // The tabs above belong to the document, the ones at the bottom don't.
                SideTabs.BOTTOM,
                new SideTabs.Spec(TAB_WIZARDS, I18n.t("ui.tab.wizards"), "/svg/tab-wizards.svg", wizardsColor),
                new SideTabs.Spec(TAB_TEMPLATES, I18n.t("ui.tab.templates"), "/svg/tab-templates.svg", templatesColor)));
        sideTabs = tabs;
        // In a small window or with a big font the controls scroll, they are not cut off.
        // The divider can't be moved over the controls: the scroll pane is not narrower than they need.
        controlsScroll = new ProtectedScrollPane(drawer);
        controlsScroll.setBorder(BorderFactory.createEmptyBorder());
        controlsScroll.getVerticalScrollBar().setUnitIncrement(fm.getHeight());
        // The scroll bar takes room beside the controls: the divider follows if it comes or goes, so it doesn't cover
        // the right edge of the controls.
        controlsScroll.getVerticalScrollBar().addComponentListener(new ComponentAdapter() {
            @Override
            public void componentShown(ComponentEvent e) {
                scrollBarChanged();
            }

            @Override
            public void componentHidden(ComponentEvent e) {
                scrollBarChanged();
            }

            private void scrollBarChanged() {
                SwingUtilities.invokeLater(() -> {
                    if (splitPane != null) {
                        updateDivider();
                        updateMinimumWindowSize();
                    }
                });
            }
        });

        // Open, add and save are always in reach, also if the drawer is hidden.
        actionBar = new ActionBar(this);

        JPanel left = new JPanel(new BorderLayout());
        left.add(tabs, BorderLayout.WEST);
        left.add(controlsScroll, BorderLayout.CENTER);
        left.add(actionBar, BorderLayout.SOUTH);

        // The margin of the window. On the split pane itself: its divider location counts from its outer edge.
        // The divider has the background of the strips beside it (the tabs and the action bar), not the one of the
        // window: it would show as a gap. The divider of FlatLaf is transparent, so the split pane
        // paints the background behind it. The dividers of the other look and feels paint their own background, they
        // are replaced, see StripSplitPaneUI.
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT) {
            @Override
            public void updateUI() {
                super.updateUI();
                if (!isFlatLaf())
                    setUI(new StripSplitPaneUI());
            }

            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                if (getUI() instanceof javax.swing.plaf.basic.BasicSplitPaneUI basic) {
                    Rectangle r = basic.getDivider().getBounds();
                    g.setColor(SideTabs.stripBackground());
                    g.fillRect(r.x, r.y, r.width, r.height);
                }
            }
        };
        split.setBorder(BorderFactory.createEmptyBorder(5, 5, 5, 5));
        split.setLeftComponent(left);

        splitPane = split;
        // No document yet: the last tab opens with the first one.
        tabs.restore("");
        showDrawer();
        tabs.addChangeListener(() -> {
            // Without a document it is only a look at a tab: the one for the documents is kept.
            if (documentProxy != null)
                storeLastTab();
            tabChanged();
        });

        JScrollPane scrollPane = new JScrollPane(pages);
        scrollPane.getViewport().setPreferredSize(new Dimension(charWith * 50, fm.getHeight() * 40));
        // The window can't be made smaller than this for the pages: a usable preview.
        scrollPane.setMinimumSize(new Dimension(charWith * 20, fm.getHeight() * 10));
        // The selected page, the page count and the rotation are on top of the strip with the page tools. It is at the
        // right edge: beside the tabs it would look like a second column of them while the drawer is hidden.
        JPanel pagesArea = new JPanel(new BorderLayout());
        PageToolsStrip pageTools = new PageToolsStrip(this);
        pagesArea.add(pageTools, BorderLayout.EAST);
        toaster.setRightControls(pageTools);
        // Without a document the start page takes the place of the pages.
        startPage = new StartPage(startCards());
        pagesCards.add(startPage, CARD_START);
        pagesCards.add(scrollPane, CARD_PAGES);
        pagesArea.add(pagesCards, BorderLayout.CENTER);
        split.setRightComponent(pagesArea);
        // A bigger window gives the room to the pages, the controls keep their width.
        split.setResizeWeight(0);
        // As wide as the open tab needs, also with a big font, until the user chooses another width.
        split.setDividerLocation(dividerTarget(0));
        defaultDivider = split.getDividerLocation();
        return split;
    }

    /**
     * Shows the panel of the open tab, or hides the drawer if none is open.
     */
    private void showDrawer() {
        String open = sideTabs.openTab();
        drawer.setOpen(open);
        controlsScroll.setVisible(open != null);
        controlsScroll.getViewport().setViewPosition(new Point(0, 0));
        actionBar.setCompact(open == null);
        // Without the drawer there is nothing to make wider.
        splitPane.setEnabled(open != null);
        invoiceView.setShown(TAB_INVOICE.equals(open));
        splitPane.getLeftComponent().revalidate();
    }

    /**
     * Another tab is open, or none. The divider stays where the user put it. It only moves if the open tab needs more
     * room than that, and back if it needs less again. Without the drawer it is beside the tabs.
     */
    private void tabChanged() {
        showDrawer();
        updateDivider();
        SwingUtilities.invokeLater(this::updateMinimumWindowSize);
    }

    private void storeLastTab() {
        String open = sideTabs.openTab();
        Preferences.getInstance().set(Preferences.USER_PREF_TOOLBOX_TAB, open == null ? "" : open);
    }

    /**
     * Opens the tab that was open last with a document, or none if the drawer was hidden. For the first document of the
     * window. A tab the user has opened before stays open, e.g. to enter the password of a document, and is the last
     * one then.
     */
    private void showLastTab() {
        if (sideTabs.openTab() != null) {
            storeLastTab();
            return;
        }
        sideTabs.restore(Preferences.getInstance().getString(Preferences.USER_PREF_TOOLBOX_TAB, TAB_DOCUMENT));
        if (sideTabs.openTab() != null)
            tabChanged();
    }

    /**
     * Hides the drawer, e.g. if there is no document any more. The last tab is kept for the next one.
     */
    private void hideTabs() {
        if (sideTabs.openTab() == null)
            return;
        sideTabs.restore("");
        tabChanged();
    }

    /**
     * Where the divider is: where the user put it (at the start: where it was at the start), but not left of what the
     * open tabs need (also with a big font) and not so far right that the preview gets smaller than its minimum. The
     * tabs that are not open don't count. So the divider only moves if a tab needs more room than that, and goes back
     * if the next tab needs less.
     *
     * @param splitWidth The width of the split pane, 0 if it is not known yet.
     */
    private int dividerTarget(int splitWidth) {
        Insets in = splitPane.getInsets();
        int needed = neededDivider();
        if (sideTabs != null && sideTabs.openTab() == null)
            return needed;
        int target = Math.max(userDivider > 0 ? userDivider : defaultDivider, needed);
        if (splitWidth > 0) {
            int most = splitWidth - in.right - splitPane.getDividerSize()
                    - splitPane.getRightComponent().getMinimumSize().width;
            target = Math.min(target, most);
        }
        return Math.max(target, needed);
    }

    /**
     * Moves the divider to where it belongs, see {@link #dividerTarget(int)}. Call it if the open tabs or their content
     * changed.
     */
    private void updateDivider() {
        if (!drawer.isOpen(TAB_INVOICE))
            defaultDivider = Math.max(defaultDivider, neededDivider());
        moveDivider(dividerTarget(splitPane.getWidth()));
    }

    /**
     * @return The place of the divider that gives the open tabs the room they need.
     */
    private int neededDivider() {
        return splitPane.getLeftComponent().getPreferredSize().width + splitPane.getInsets().left;
    }

    /**
     * Moves the divider. The pages are as wide as the preview, so they are scaled: the part of the document at the top
     * stays at the top, and the move is animated (not if the user wants reduced motion): the controls slide in and out,
     * the preview doesn't jump.
     */
    private void moveDivider(int target) {
        // The move is already on its way (each step changes the size of the controls, which asks for the divider again).
        if (dividerAnimation != null && dividerAnimation.isRunning() && dividerMovesTo == target)
            return;
        if (dividerAnimation != null)
            dividerAnimation.stop();
        final int from = splitPane.getDividerLocation();
        if (from == target) {
            // Also ends the hold of a move that was stopped.
            SwingUtilities.invokeLater(pages::releasePosition);
            return;
        }
        dividerMovesTo = target;
        pages.holdPosition();
        boolean still = !splitPane.isShowing() || Preferences.getInstance().getBoolean(
                Preferences.USER_PREF_REDUCED_MOTION, Preferences.USER_PREF_REDUCED_MOTION_DEFAULT);
        if (still) {
            setDivider(target);
            // After the layout that follows.
            SwingUtilities.invokeLater(pages::releasePosition);
            return;
        }
        final long start = System.nanoTime();
        final javax.swing.Timer timer = new javax.swing.Timer(15, null);
        timer.addActionListener(e -> {
            double t = Math.min(1.0, (System.nanoTime() - start) / (DIVIDER_MOVE_MS * 1_000_000.0));
            // Fast at the start, slow at the end.
            double eased = 1 - (1 - t) * (1 - t) * (1 - t);
            setDivider((int) Math.round(from + (target - from) * eased));
            if (t >= 1.0) {
                timer.stop();
                SwingUtilities.invokeLater(pages::releasePosition);
            }
        });
        dividerAnimation = timer;
        timer.start();
    }

    private void setDivider(int location) {
        adjustingDivider = true;
        try {
            splitPane.setDividerLocation(location);
        } finally {
            adjustingDivider = false;
        }
    }

    // ---------------------------------------------------------------- size of the window

    /**
     * The size of the window if nothing is stored: half of the usable screen, but not smaller than the controls need.
     *
     * @param usable The usable area of the screen (without the task bar).
     * @param min    The minimum size of the window.
     */
    static Dimension defaultWindowSize(Rectangle usable, Dimension min) {
        return fitWindowSize(usable.width / 2, (int)(usable.height * 0.75), usable, min);
    }

    /**
     * The stored size of the window, or the default size if nothing is stored (a width or height of 0 or less).
     */
    static Dimension restoredWindowSize(int width, int height, Rectangle usable, Dimension min) {
        if (width <= 0 || height <= 0)
            return defaultWindowSize(usable, min);
        return fitWindowSize(width, height, usable, min);
    }

    /**
     * Not smaller than the minimum and not bigger than the screen. The screen wins if it is smaller than the minimum.
     */
    private static Dimension fitWindowSize(int width, int height, Rectangle usable, Dimension min) {
        return new Dimension(Math.min(Math.max(width, min.width), usable.width),
                Math.min(Math.max(height, min.height), usable.height));
    }

    /**
     * The area of the screen that windows can use: without the task bar.
     *
     * @param c Something on the screen, null for the default screen.
     */
    static Rectangle usableScreen(Component c) {
        GraphicsConfiguration screen = c == null ? null : c.getGraphicsConfiguration();
        if (screen == null)
            screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice().getDefaultConfiguration();
        Rectangle bounds = screen.getBounds();
        Insets bars = Toolkit.getDefaultToolkit().getScreenInsets(screen);
        return new Rectangle(bounds.x + bars.left, bounds.y + bars.top, bounds.width - bars.left - bars.right,
                bounds.height - bars.top - bars.bottom);
    }

    /**
     * Puts a window over its owner. Call it when the window has its size, before it is shown: where the screen has less
     * room the window gets smaller, or its buttons would be off the screen.
     *
     * @param owner The window it belongs to or something in it, null for the middle of the screen.
     */
    public static void place(Window window, Component owner) {
        Rectangle room = usableScreen(owner);
        if (window.isMinimumSizeSet()) {
            Dimension min = window.getMinimumSize();
            window.setMinimumSize(new Dimension(Math.min(min.width, room.width), Math.min(min.height, room.height)));
        }
        window.setSize(Math.min(window.getWidth(), room.width), Math.min(window.getHeight(), room.height));
        window.setLocationRelativeTo(owner);
        window.setLocation(Math.max(room.x, Math.min(window.getX(), room.x + room.width - window.getWidth())),
                Math.max(room.y, Math.min(window.getY(), room.y + room.height - window.getHeight())));
    }

    /**
     * Puts a window over another one of its kind, a bit offset. Call it when the window has its size.
     */
    public static void cascade(Window window, Window previous) {
        Point location = previous.getLocation();
        location.translate(30, 30);
        Rectangle usable = usableScreen(previous);
        if (location.x + window.getWidth() > usable.x + usable.width
                || location.y + window.getHeight() > usable.y + usable.height)
            location = usable.getLocation();
        window.setLocation(location);
    }

    /**
     * Sets size, state and divider of the window before it is shown, from the preferences or, if nothing is stored
     * there, half of the usable screen. After that the changes of the user are stored. Call it after the window is packed
     * and its minimum size is set, see {@link #updateMinimumWindowSize()}.
     */
    private void applyWindowState(JFrame frame) {
        Preferences prefs = Preferences.getInstance();
        Rectangle usable = usableScreen(null);
        Dimension size = restoredWindowSize(prefs.getInt(Preferences.USER_PREF_WINDOW_WIDTH, 0),
                prefs.getInt(Preferences.USER_PREF_WINDOW_HEIGHT, 0), usable, frame.getMinimumSize());
        frame.setSize(size);
        // The position is not stored: the window is in the middle of the screen, it can't be off the screen.
        place(frame, null);
        boolean maximized = prefs.getBoolean(Preferences.USER_PREF_WINDOW_MAXIMIZED, false);
        if (maximized)
            frame.setExtendedState(Frame.MAXIMIZED_BOTH);

        // The divider the user chose last time, see dividerTarget(). The split pane has the width of the window, it
        // has no size yet.
        userDivider = prefs.getInt(Preferences.USER_PREF_DIVIDER, 0);
        Insets frameInsets = frame.getInsets();
        setDivider(dividerTarget((maximized ? usable.width : size.width) - frameInsets.left - frameInsets.right));

        storedWidth = size.width;
        storedHeight = size.height;
        storedMaximized = maximized;
        storedDivider = userDivider;
        // Not for each pixel of a drag: the preferences are the registry on Windows.
        windowStateTimer = new javax.swing.Timer(500, e -> saveWindowState());
        windowStateTimer.setRepeats(false);
        frame.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                // A narrow window pushed the divider to the left (see below): it goes back to where the user put it
                // if there is room again. Without animation, the window is being resized.
                SwingUtilities.invokeLater(() -> {
                    int target = dividerTarget(splitPane.getWidth());
                    if (target != splitPane.getDividerLocation() && (dividerAnimation == null || !dividerAnimation.isRunning()))
                        setDivider(target);
                });
                windowStateTimer.restart();
            }
        });
        splitPane.addPropertyChangeListener(JSplitPane.DIVIDER_LOCATION_PROPERTY, e -> {
            // Only a drag of the user counts. Not a move of the program, and not the one of the split pane itself: a
            // window that gets narrow pushes the divider to the left, that is where dividerTarget() puts it, too.
            if (!adjustingDivider && splitPane.getDividerLocation() != dividerTarget(splitPane.getWidth())) {
                userDivider = splitPane.getDividerLocation();
                windowStateTimer.restart();
            }
        });
    }

    /**
     * Stores what the user changed: the size of the window (not while it is maximized, the size is the one of the
     * screen then), if it is maximized, and where the user put the divider (see {@link #userDivider}). It is also called
     * before the program exits or restarts, so the last change is not lost to the delay.
     */
    private void saveWindowState() {
        if (!(SwingUtilities.getWindowAncestor(this) instanceof JFrame frame) || !frame.isShowing() || splitPane == null)
            return;
        Preferences prefs = Preferences.getInstance();
        boolean maximized = (frame.getExtendedState() & Frame.MAXIMIZED_BOTH) == Frame.MAXIMIZED_BOTH;
        if (maximized != storedMaximized) {
            prefs.set(Preferences.USER_PREF_WINDOW_MAXIMIZED, maximized);
            storedMaximized = maximized;
        }
        if (userDivider > 0 && userDivider != storedDivider) {
            prefs.set(Preferences.USER_PREF_DIVIDER, userDivider);
            storedDivider = userDivider;
        }
        Dimension size = frame.getSize();
        if (!maximized && (size.width != storedWidth || size.height != storedHeight)) {
            prefs.set(Preferences.USER_PREF_WINDOW_WIDTH, size.width);
            prefs.set(Preferences.USER_PREF_WINDOW_HEIGHT, size.height);
            storedWidth = size.width;
            storedHeight = size.height;
        }
    }

    /**
     * Sets up the signing controls, see {@link SigningPanel}.
     */
    private void wireSigningControls() {
        browseSignature.addActionListener(e -> doBrowseSignatureFile());

        signaturePasswordField.setText(getPref(Preferences.USER_PREF_SIG_PASSWORD, ""));

        signingHelp.addActionListener(e -> HelpDialog.show(this, "help.signing.text", true));

        Preferences prefs = Preferences.getInstance();

        this.signaturePasswordField.setText(prefs.getString(Preferences.USER_PREF_SIG_PASSWORD, ""));
        this.sign.setSelected(prefs.getBoolean(Preferences.USER_PREF_SIG_ENABLED, false));

        this.sign.addActionListener(e -> Preferences.getInstance().set(Preferences.USER_PREF_SIG_ENABLED, this.sign.isSelected()));
    }

    /**
     * Sets up the password, compression and permission controls, see {@link PermissionsPanel}.
     */
    private void wirePermissionControls() {
        permissionHelp.addActionListener(e -> HelpDialog.show(this, "help.permissions.text", true));

        compression.setSelected(true);
        allowPrinting.setSelected(true);

        allowAnnotations.addItemListener(e -> SwingUtilities.invokeLater(this::updatePermissions));
        // Without a remembered password the field stays empty: a document is only encrypted if the user asks for it.
        String ownerPassword = "";

        Preferences prefs = Preferences.getInstance();
        generateOwner.setToolTipText(I18n.t("ui.generateOwner.tip"));
        generateOwner.setBorderPainted(false);
        generateOwner.setOpaque(false);
        generateOwner.setFocusPainted(false);
        generateOwner.addActionListener(e -> ownerPasswordField.setText(UUID.randomUUID().toString()));
        if (prefs.getBoolean(Preferences.USER_PREF_STORE_PASSWORDS, false)) {
            ownerPassword = prefs.getString(Preferences.USER_PREF_OWNER_PASSWORD, "");
            userPasswordField.setText(prefs.getString(Preferences.USER_PREF_USER_PASSWORD, ""));
            signaturePasswordField.setText(prefs.getString(Preferences.USER_PREF_SIG_PASSWORD, ""));
        }
        ownerPasswordField.setText(ownerPassword);

        DocumentListener passwordChecker = new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                updatePermissions();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                updatePermissions();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                updatePermissions();
            }
        };

        ownerPasswordField.getDocument().addDocumentListener(passwordChecker);
        userPasswordField.getDocument().addDocumentListener(passwordChecker);
        // They are given to others, a generated one is copied e.g. into a password manager.
        ownerPasswordField.allowCopy();
        userPasswordField.allowCopy();
    }

    /**
     * Sets up the document controls: open and add files (see {@link ActionBar}), standard and compression (see {@link StandardPanel}), document information (see {@link DocumentPanel}).
     */
    private void wireDocumentControls() {
        browseButton.setToolTipText(I18n.t("ui.browse.tip"));
        new DropTarget(browseButton, new DropTargetAdapter() {
            @Override
            public void drop(DropTargetDropEvent dtde) {
                handleDrop(dtde, false);
            }
        });

        browseAppendButton.setToolTipText(I18n.t("ui.browseAppend.tip"));
        new DropTarget(browseAppendButton, new DropTargetAdapter() {
            @Override
            public void drop(DropTargetDropEvent dtde) {
                handleDrop(dtde, true);
            }
        });

        // Dropped on the rest of the window: the first document is opened, later ones are added, nothing is replaced.
        // The buttons above replace the document, they keep their own targets.
        new DropTarget(this, new DropTargetAdapter() {
            @Override
            public void drop(DropTargetDropEvent dtde) {
                handleDrop(dtde, true);
            }
        });

        browseButton.setOpaque(false);
        browseAppendButton.setOpaque(false);
        invoiceDetailsButton.setToolTipText(I18n.t("ui.invoice.details.tip"));
        invoiceDetailsButton.addActionListener(e -> invoiceActions.doShowValidationDetails());
        invoiceDetailsButton.setVisible(false);
        invoiceRepairButton.setToolTipText(I18n.t("ui.invoice.repair.tip"));
        invoiceRepairButton.addActionListener(e -> invoiceActions.doRepair());
        invoiceRepairButton.setVisible(false);
        validatePdfaButton.setToolTipText(I18n.t("menu.validation.pdfa.tip"));
        validatePdfaButton.addActionListener(e -> invoiceActions.doValidatePdfa());
        invoiceHelp.setToolTipText(I18n.t("common.help"));
        invoiceHelp.addActionListener(e -> HelpDialog.show(this, "help.invoice.text", true));
        invoiceActions.documentChanged(documentProxy,  true);

        // Gray and italic like other hints.
        LafStyle.font(pdfStandard, "Panel.font", Font.ITALIC, 1f);
        LafStyle.foreground(pdfStandard, "Label.disabledForeground");
        pdfStandard.setToolTipText(I18n.t("ui.pdfStandard.tip"));
        standardButton.setEnabled(false);
        standardButton.setToolTipText(I18n.t("ui.standardButton.tip"));
        standardButton.addActionListener(e -> doChangeStandard());

        exportXmp.setToolTipText(I18n.t("ui.exportXmp.tip"));
        exportXmp.setEnabled(false);
        exportXmp.addActionListener(e -> doExportXmp());

        useDocumentInformation.setSelected(true);
        initDocumentInformation();
        useDocumentInformation.addItemListener(e -> initDocumentInformation());

        clearInformation.addActionListener(e -> {
            useDocumentInformation.setSelected(false);

            SwingUtilities.invokeLater(() -> {
                // Shall work also without invokeLater.
                // Only for the case we get some issue with checkbox change handling.
                title.setText("");
                author.setText("");
                creator.setText("");
                producer.setText("");
                subject.setText("");
                keywords.setText("");
            });
        });
    }

    /**
     * Sets up the buttons for the selected page, see {@link PageToolsStrip}.
     */
    private void wirePageControls() {
        deleteButton.setSymbolColor("Actions.Red", new Color(0xC0504D));
        deleteButton.setOpaque(false);
        deleteButton.setToolTipText(I18n.t("ui.delete.tip"));
        deleteButton.addActionListener(e -> doDeletePage());

        renderToImageButton.setToolTipText(I18n.t("ui.toImage.tip"));
        renderToImageButton.addActionListener(e -> doRenderToImage());

        renderAllToImageButton.setEnabled(false);
        renderAllToImageButton.setToolTipText(I18n.t("ui.allToImages.tip"));
        renderAllToImageButton.addActionListener(e -> {
            if (imagesAllowed())
                runInBusy(this::doRenderAllToImage);
        });

        redactButton.setOpaque(false);
        redactButton.setEnabled(false);
        redactButton.setToolTipText(I18n.t("ui.redact.tip"));
        redactButton.addActionListener(e -> doRedact());

        qrButton.setOpaque(false);
        qrButton.setEnabled(false);
        qrButton.setToolTipText(I18n.t("ui.qr.tip"));
        qrButton.addActionListener(e -> {
            PageWidget pw = pages.getSelectedPage();
            if (pw != null && documentProxy != null && documentProxy.getDocument() != null)
                QrCodesDialog.show(SwingUtilities.getWindowAncestor(this), documentProxy, pw.getPageNumber());
        });

        rotateClockwiseButton.setOpaque(false);
        rotateClockwiseButton.setToolTipText(I18n.t("ui.rotate.tip"));
        rotateClockwiseButton.addActionListener(e -> doRotateClockwise());

        rotateAllClockwiseButton.setEnabled(false);
        rotateAllClockwiseButton.setOpaque(false);
        rotateAllClockwiseButton.setToolTipText(I18n.t("ui.rotateAll.tip"));
        rotateAllClockwiseButton.addActionListener(e -> runInBusy(this::doRotateAllClockwise));

        moveUp.setOpaque(false);
        moveUp.setToolTipText(I18n.t("ui.moveUp.tip"));
        moveUp.addActionListener(e -> doMoveUp());

        moveDown.setOpaque(false);
        moveDown.setToolTipText(I18n.t("ui.moveDown.tip"));
        moveDown.addActionListener(e -> doMoveDown());

        previousPageButton.setOpaque(false);
        previousPageButton.setToolTipText(I18n.t("ui.previousPage.tip"));
        previousPageButton.addActionListener(e -> showPage(pages.getSelectedPageIndex()));

        nextPageButton.setOpaque(false);
        nextPageButton.setToolTipText(I18n.t("ui.nextPage.tip"));
        nextPageButton.addActionListener(e -> showPage(pages.getSelectedPageIndex() + 2));

        exportImages.setToolTipText(I18n.t("ui.exportImages.tip"));
        exportImages.addActionListener(e -> {
            PageWidget pw = pages.getSelectedPage();
            if (pw != null) {
                showImageExtractor(pw.getPage());
            }
        });

        imagesMenu.add(renderToImageButton);
        imagesMenu.add(renderAllToImageButton);
        imagesMenu.addSeparator();
        imagesMenu.add(exportImages);
        imagesButton.setToolTipText(I18n.t("ui.images.tip"));
        imagesButton.addActionListener(e -> imagesMenu.show(imagesButton, imagesButton.getWidth(), 0));
        // The button is usable if the menu has something to do.
        imagesButton.setEnabled(false);
        PropertyChangeListener updateImagesButton = e -> imagesButton.setEnabled(renderToImageButton.isEnabled()
                || renderAllToImageButton.isEnabled() || exportImages.isEnabled());
        renderToImageButton.addPropertyChangeListener("enabled", updateImagesButton);
        renderAllToImageButton.addPropertyChangeListener("enabled", updateImagesButton);
        exportImages.addPropertyChangeListener("enabled", updateImagesButton);

    }

    private final JRadioButtonMenuItem encryptionKeyLength40 = new JRadioButtonMenuItem("40-Bit");
    private final JRadioButtonMenuItem encryptionKeyLength128 = new JRadioButtonMenuItem("128-Bit");
    private final JRadioButtonMenuItem encryptionKeyLength256 = new JRadioButtonMenuItem("256-Bit");


    private final JRadioButtonMenuItem lafLight = new JRadioButtonMenuItem(I18n.t("laf.light"));
    private final JRadioButtonMenuItem lafDark = new JRadioButtonMenuItem(I18n.t("laf.dark"));
    private final JRadioButtonMenuItem lafSystem = new JRadioButtonMenuItem(I18n.t("laf.system"));
    private final JRadioButtonMenuItem lafCross = new JRadioButtonMenuItem(I18n.t("laf.cross"));

    private final JPrefCheckBoxMenuItem reducedMotion = new JPrefCheckBoxMenuItem(I18n.t("menu.reducedMotion"),
            Preferences.USER_PREF_REDUCED_MOTION, Preferences.USER_PREF_REDUCED_MOTION_DEFAULT);

    private final JCheckBoxMenuItem storePasswords = new JCheckBoxMenuItem(I18n.t("ui.storePasswords"));
    private final JCheckBoxMenuItem confirmExit = new JCheckBoxMenuItem(I18n.t("ui.confirmExit"));

    private final JPrefCheckBoxMenuItem viewQualityAA
            = new JPrefCheckBoxMenuItem("Antialiasing", Preferences.USER_PREF_VIEWER_ANTIALIASING,
            Preferences.USER_PREF_VIEWER_ANTIALIASING_DEFAULT);

    private final JRadioButtonMenuItem viewQualityInterpolBiCubic = new JPrefRadioButtonMenuItem(
            "Interpolation bi-cubic", Preferences.USER_PREF_VIEWER_INTERPOLATE_BI_CUBIC, false, true);
    private final JRadioButtonMenuItem viewQualityInterpolBiLinear = new JPrefRadioButtonMenuItem(
            "Interpolation bi-linear", Preferences.USER_PREF_VIEWER_INTERPOLATE_BI_CUBIC, true, false);

    private final JRadioButtonMenuItem viewQualityRenderFast = new JPrefRadioButtonMenuItem(
            "Rendering for speed", Preferences.USER_PREF_VIEWER_RENDER_QUALITY, true, false);
    private final JRadioButtonMenuItem viewQualityRenderQuality = new JPrefRadioButtonMenuItem(
            "Rendering for quality", Preferences.USER_PREF_VIEWER_RENDER_QUALITY, false, true);

    private JMenuBar menuBar;

    /**
     * Makes a button the main button of a window: filled with the accent color of the look and feel, white text.
     * FlatLaf fills a default button only in the dark theme, and a default button of the window is no option: Enter in
     * a text field would press it. Other look and feels keep the normal look. Call it again after
     * the look and feel changed, the colors are set now.
     */
    static void setPrimary(javax.swing.AbstractButton button) {
        Color accent = UIManager.getColor("Component.accentColor");
        if (!isFlatLaf() || accent == null) {
            button.putClientProperty(FlatClientProperties.STYLE, null);
            return;
        }
        // Lighter on dark themes, darker on light ones.
        boolean dark = SideTabs.textOn(UIManager.getColor("Panel.background")) == Color.WHITE;
        Color toward = dark ? Color.WHITE : Color.BLACK;
        String hover = hex(SideTabs.mix(accent, toward, 0.12));
        String pressed = hex(SideTabs.mix(accent, toward, 0.24));
        String fill = hex(accent);
        button.putClientProperty(FlatClientProperties.STYLE, "background: " + fill + "; foreground: #FFFFFF; "
                + "focusedBackground: " + fill + "; hoverBackground: " + hover + "; pressedBackground: " + pressed + "; "
                + "borderColor: " + fill + "; hoverBorderColor: " + hover + "; pressedBorderColor: " + pressed);
    }

    private static String hex(Color c) {
        return String.format("#%02X%02X%02X", c.getRed(), c.getGreen(), c.getBlue());
    }

    /**
     * Settings of the user interface that depend on the system. Call once at the start, before the first window.
     */
    public static void initPlatformDefaults() {
        // On Linux (WSLg, XWayland) the drop shadow that FlatLaf paints below popups (translucent windows) leaves old
        // menus on the screen for some time.
        if (System.getProperty("os.name", "").toLowerCase().contains("linux"))
            UIManager.put("Popup.dropShadowPainted", false);
    }

    public static boolean isFlatLaf() {
        return UIManager.getLookAndFeel() instanceof FlatLaf;
    }

    protected void setLaf(String laf) {
        try {
            if (!Objects.equals(UIManager.getLookAndFeel().getClass().getName(), laf)) {
                UIManager.setLookAndFeel(laf);
                // All windows, also hidden ones and those of dialogs. Each window updates in updateUI() what it
                // keeps outside of its components, fonts and colors of single components follow by LafStyle.
                FlatLaf.updateUILater();
                Preferences.getInstance().set(Preferences.USER_PREF_LAF, laf);
                Log.info("Switched to %s", laf);
            }
        } catch (Exception e) {
            System.err.println("Failed to switch LAF to " + laf);
            Log.exception(e);
        }
    }

    /**
     * The look and feel has changed ({@link #setLaf}): updates what is not in the component tree of the window, and,
     * once all components have their new UI, what depends on the new fonts and sizes.
     */
    @Override
    public void updateUI() {
        super.updateUI();
        // Also called by the constructor of JPanel, before the fields are set.
        if (mergeOptions == null)
            return;
        // Kept for the next use: not in a window now. The choosers are the same for all windows.
        for (JComponent c : new JComponent[]{pdfChooser, imageChooser, savePdfChooser, signatureChooser, mergeOptions,
                imagesMenu})
            if (c != null)
                SwingUtilities.updateComponentTreeUI(c);
        // The children get their new UI after this one.
        SwingUtilities.invokeLater(() -> {
            setPrimary(saveButton);
            setSelectedPage(selectedPage);
            Window window = SwingUtilities.getWindowAncestor(this);
            if (window instanceof Frame frame && (frame.getExtendedState() & Frame.MAXIMIZED_BOTH) == Frame.MAXIMIZED_BOTH) {
                window.validate();
            } else if (window != null) {
                // The new fonts may need more room, but the window keeps the size the user gave it.
                Dimension before = window.getSize();
                window.pack();
                window.setSize(Math.max(before.width, window.getWidth()), Math.max(before.height, window.getHeight()));
            }
            updateMinimumWindowSize();
            // The controls need more or less room with other fonts.
            updateDivider();
        });
    }

    public static String getPref(String key, String defaultValue) {
        return Preferences.getInstance().getString(key, defaultValue);
    }


    public void setEncryptionKeyLength(int bits) {
        if (bits != 40 && bits != 128 && bits != 256)
            throw new IllegalArgumentException("Encryption Key Length must be 40, 128 or 256");
        if (this.encryptionKeyLength != bits) {
            this.encryptionKeyLength = bits;
            Preferences.getInstance().set(Preferences.USER_ENCRYPTION_KEY_LENGTH, bits);
        }
    }

    /**
     * The choice of the root certificates the signatures are checked against: those of the operating system or those
     * of Java, and the own certificates trusted in addition. The items show where they come from and how many there
     * are, read when the menu opens. The system item is disabled if the system has none, and then those of Java are
     * shown as chosen, as they are used. The settings are those of the program ({@link Trust#program()}); if a business
     * keeps the open file, the first item says that it is checked with the settings of the business.
     */
    private JMenu createTrustMenu() {
        JMenu menu = new JMenu(I18n.t("menu.trust"));
        menu.setToolTipText(I18n.t("menu.trust.tip"));
        JMenuItem kept = new JMenuItem();
        kept.setEnabled(false);
        JPopupMenu.Separator keptLine = new JPopupMenu.Separator();
        menu.add(kept);
        menu.add(keptLine);
        JRadioButtonMenuItem system = new JRadioButtonMenuItem();
        JRadioButtonMenuItem javaRoots = new JRadioButtonMenuItem();
        ButtonGroup group = new ButtonGroup();
        group.add(system);
        group.add(javaRoots);
        menu.add(system);
        menu.add(javaRoots);
        JMenuItem own = new JMenuItem();
        own.setToolTipText(I18n.t("menu.trust.own.tip"));
        menu.addSeparator();
        menu.add(own);
        JCheckBoxMenuItem eu = new JCheckBoxMenuItem();
        JCheckBoxMenuItem online = new JCheckBoxMenuItem(I18n.t("menu.trust.online"));
        online.setToolTipText(I18n.t("menu.trust.online.tip"));
        JMenuItem euUpdate = new JMenuItem(I18n.t("menu.trust.euUpdate"));
        euUpdate.setToolTipText(I18n.t("menu.trust.euUpdate.tip"));
        euUpdate.addActionListener(e -> updateEuTrustedLists(this));
        menu.addSeparator();
        menu.add(eu);
        menu.add(euUpdate);
        menu.add(online);
        system.addActionListener(e -> changeTrust(Trust.PREF_JAVA_ROOTS, false));
        javaRoots.addActionListener(e -> changeTrust(Trust.PREF_JAVA_ROOTS, true));
        eu.addActionListener(e -> changeTrust(Trust.PREF_EU_TRUSTED_LISTS, eu.isSelected()));
        online.addActionListener(e -> changeTrust(Trust.PREF_ONLINE_REVOCATION, online.isSelected()));
        own.addActionListener(e -> new TrustedCertificatesDialog(SwingUtilities.getWindowAncestor(this),
                AboutInfo.NAME, Trust.programFile()).setVisible(true));
        menu.addMenuListener(new javax.swing.event.MenuListener() {
            @Override
            public void menuSelected(javax.swing.event.MenuEvent e) {
                Preferences prefs = Preferences.getInstance();
                kept.setText(keptBy == null ? "" : I18n.t("menu.trust.kept", keptBy.name()));
                kept.setVisible(keptBy != null);
                keptLine.setVisible(keptBy != null);
                SignatureCheck.RootStore systemStore = SignatureCheck.systemStore();
                SignatureCheck.RootStore javaStore = SignatureCheck.javaStore();
                system.setText(systemStore.available()
                        ? I18n.t("menu.trust.item", SignatureDetailsDialog.storeName(systemStore),
                        systemStore.anchors().size())
                        : I18n.t("menu.trust.notAvailable", SignatureDetailsDialog.storeName(systemStore)));
                javaRoots.setText(I18n.t("menu.trust.item", SignatureDetailsDialog.storeName(javaStore),
                        javaStore.anchors().size()));
                system.setEnabled(systemStore.available());
                String why = null;
                if (!systemStore.available()) {
                    why = I18n.t("menu.trust.unavailable." + systemStore.kind().name(),
                            systemStore.error() == null ? "" : systemStore.error());
                }
                system.setToolTipText(why);
                boolean useJava = !systemStore.available() || prefs.getBoolean(Trust.PREF_JAVA_ROOTS, false);
                system.setSelected(!useJava);
                javaRoots.setSelected(useJava);
                try {
                    own.setText(I18n.t("menu.trust.own", Trust.read(Trust.programFile()).size()));
                    own.setToolTipText(I18n.t("menu.trust.own.tip"));
                } catch (IOException ex) {
                    own.setText(I18n.t("menu.trust.own", "?"));
                    own.setToolTipText(Errors.reason(ex));
                }
                eu.setSelected(prefs.getBoolean(Trust.PREF_EU_TRUSTED_LISTS, false));
                online.setSelected(prefs.getBoolean(Trust.PREF_ONLINE_REVOCATION, false));
                eu.setText(euTrustedListsText());
                EuTrustedLists.Status lists = EuTrustedLists.loaded();
                if (lists != null && lists.outdated())
                    eu.setToolTipText(I18n.t("menu.trust.eu.outdated"));
                else
                    eu.setToolTipText(lists != null && lists.error() != null
                            && !EuTrustedLists.NOT_DOWNLOADED.equals(lists.error())
                            ? I18n.t("menu.trust.eu.problem", lists.error()) : I18n.t("menu.trust.eu.tip"));
            }

            @Override
            public void menuDeselected(javax.swing.event.MenuEvent e) {
            }

            @Override
            public void menuCanceled(javax.swing.event.MenuEvent e) {
            }
        });
        return menu;
    }

    /**
     * @return The name of the EU Trusted Lists, with the number of certificates and the date of the download if they
     * were read in this program run.
     */
    public static String euTrustedListsText() {
        EuTrustedLists.Status lists = EuTrustedLists.loaded();
        if (lists == null)
            return I18n.t("menu.trust.eu");
        if (!lists.available())
            return I18n.t("menu.trust.eu.missing");
        return I18n.t("menu.trust.eu.loaded", lists.certificates(), lists.updated() == null ? "–"
                : java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM, I18n.getLocale())
                .format(lists.updated()));
    }

    /**
     * Downloads the EU Trusted Lists, on the command of the user, with a wait dialog; then all windows check their
     * signatures again.
     */
    public static void updateEuTrustedLists(Component parent) {
        Window owner = parent instanceof Window w ? w : SwingUtilities.getWindowAncestor(parent);
        JDialog wait = new JDialog(owner, I18n.t("menu.trust.euUpdate"), Dialog.ModalityType.APPLICATION_MODAL);
        wait.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        JPanel content = new JPanel(new BorderLayout(0, 10));
        content.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        content.add(new JLabel(I18n.t("trust.eu.downloading")), BorderLayout.NORTH);
        JProgressBar bar = new JProgressBar();
        bar.setIndeterminate(true);
        content.add(bar, BorderLayout.CENTER);
        wait.setContentPane(content);
        wait.pack();
        place(wait, owner);
        new SwingWorker<EuTrustedLists.Status, Void>() {
            @Override
            protected EuTrustedLists.Status doInBackground() {
                return EuTrustedLists.update();
            }

            @Override
            protected void done() {
                wait.dispose();
                EuTrustedLists.Status s;
                try {
                    s = get();
                } catch (Exception e) {
                    Log.exception(e);
                    JOptionPane.showMessageDialog(owner, I18n.t("trust.eu.downloadFailed", Errors.reason(e)),
                            I18n.t("menu.trust.euUpdate"), JOptionPane.WARNING_MESSAGE);
                    return;
                }
                String message = s.error() == null ? I18n.t("trust.eu.downloaded", s.lists(), s.certificates())
                        : I18n.t(s.available() ? "trust.eu.downloadFailedOld" : "trust.eu.downloadFailed", s.error());
                if (s.outdated())
                    message += "\n\n" + I18n.t("trust.eu.outdated");
                JOptionPane.showMessageDialog(owner, message, I18n.t("menu.trust.euUpdate"),
                        s.error() == null && !s.outdated() ? JOptionPane.INFORMATION_MESSAGE
                                : JOptionPane.WARNING_MESSAGE);
                Trust.changed();
            }
        }.execute();
        wait.setVisible(true);
    }

    /**
     * Changes a switch of the trust of the program (see {@link Trust}); the windows check their signatures again.
     */
    private static void changeTrust(String key, boolean value) {
        Preferences.getInstance().set(key, value);
        Trust.changed();
    }

    /**
     * The business that keeps the open file, see {@link Business#keeping}: its signatures are checked with the trust
     * of the business. Null if no business keeps it.
     */
    Business keptBy() {
        return keptBy;
    }

    public synchronized JMenuBar getMenu() {
        if (menuBar == null) {

            encryptionKeyLength40.addActionListener(e -> setEncryptionKeyLength(40));
            encryptionKeyLength128.addActionListener(e -> setEncryptionKeyLength(128));
            encryptionKeyLength256.addActionListener(e -> setEncryptionKeyLength(256));

            lafDark.addActionListener(e -> setLaf(Preferences.LAF_DARK_CLASSNAME));
            lafLight.addActionListener(e -> setLaf(Preferences.LAF_LIGHT_CLASSNAME));
            lafSystem.addActionListener(e -> setLaf(UIManager.getSystemLookAndFeelClassName()));
            lafCross.addActionListener(e -> setLaf(UIManager.getCrossPlatformLookAndFeelClassName()));

            menuBar = new JMenuBar();

            JMenu encryptionKeyLengthMenu = new JMenu(I18n.t("menu.keyLength"));
            encryptionKeyLengthMenu.add(encryptionKeyLength40);
            encryptionKeyLengthMenu.add(encryptionKeyLength128);
            encryptionKeyLengthMenu.add(encryptionKeyLength256);
            ButtonGroup encryptionKeyLengthGroup = new ButtonGroup();
            encryptionKeyLengthGroup.add(encryptionKeyLength40);
            encryptionKeyLengthGroup.add(encryptionKeyLength128);
            encryptionKeyLengthGroup.add(encryptionKeyLength256);

            JMenu laf = new JMenu(I18n.t("menu.laf"));
            laf.add(lafLight);
            laf.add(lafDark);
            laf.add(lafCross);
            laf.add(lafSystem);
            ButtonGroup lafGroup = new ButtonGroup();
            lafGroup.add(lafLight);
            lafGroup.add(lafDark);
            lafGroup.add(lafCross);
            lafGroup.add(lafSystem);

            storePasswords.setToolTipText(
                    I18n.t("ui.storePasswords.tip"));
            confirmExit.setToolTipText(I18n.t("ui.confirmExit.tip"));
            confirmExit.addActionListener(e ->
                    Preferences.getInstance().set(Preferences.USER_PREF_CONFIRM_EXIT, confirmExit.isSelected()));

            storePasswords.addActionListener(e -> {
                boolean sop = storePasswords.isSelected();
                var prefs = Preferences.getInstance();
                if (sop != prefs.getBoolean(Preferences.USER_PREF_STORE_PASSWORDS, false)) {
                    prefs.set(Preferences.USER_PREF_STORE_PASSWORDS, sop);
                    if (!sop) {
                        prefs.remove(Preferences.USER_PREF_OWNER_PASSWORD);
                        prefs.remove(Preferences.USER_PREF_USER_PASSWORD);
                        prefs.remove(Preferences.USER_PREF_SIG_PASSWORD);
                    }
                }
            });

            JMenu renderQuality = new JMenu(I18n.t("menu.renderQuality"));

            int[] dpis = new int[]{150, 300, 600, 1200};

            ButtonGroup dpiGroup = new ButtonGroup();

            int dpiSetting = Preferences.getInstance().getDpi();

            for (int dpi : dpis) {
                JRadioButtonMenuItem dpiItem = new JRadioButtonMenuItem(String.format("%d dpi", dpi));
                dpiItem.setSelected(dpi == dpiSetting);
                dpiGroup.add(dpiItem);
                renderQuality.add(dpiItem);
                final int dpiFinal = dpi;
                dpiItem.addActionListener(e -> setDpi(dpiFinal));
            }

            this.encryptionKeyLength = Preferences.getInstance().getInt(Preferences.USER_ENCRYPTION_KEY_LENGTH, 256);
            switch (this.encryptionKeyLength) {
                case 40 -> encryptionKeyLength40.setSelected(true);
                case 128 -> encryptionKeyLength128.setSelected(true);
                case 256 -> encryptionKeyLength256.setSelected(true);
                default -> {
                    this.encryptionKeyLength = 256;
                    encryptionKeyLength256.setSelected(true);
                }
            }

            JMenuItem redactionColor = new JMenuItem(I18n.t("menu.redactionColor"));
            redactionColor.addActionListener(e -> RedactionDialog.chooseColor(this));

            JMenu options = new JMenu(I18n.t("menu.options"));
            options.add(storePasswords);
            options.add(confirmExit);
            options.add(encryptionKeyLengthMenu);
            options.add(createTrustMenu());
            JMenuItem plugins = new JMenuItem(I18n.t("menu.plugins"));
            plugins.setToolTipText(I18n.t("menu.plugins.tip"));
            plugins.addActionListener(e -> PluginsDialog.show(this));
            options.add(plugins);
            options.add(laf);
            options.add(createColoredTabsItem());
            options.add(createLanguageMenu(this));
            options.add(renderQuality);
            reducedMotion.setToolTipText(I18n.t("menu.reducedMotion.tip"));
            options.add(reducedMotion);
            options.add(redactionColor);

            if (Log.isDebug()) {
                JMenu viewerQuality = new JMenu("Viewer Quality (debug mode)");

                viewerQuality.add(viewQualityAA);
                viewerQuality.addSeparator();

                ButtonGroup interpolateGroup = new ButtonGroup();
                interpolateGroup.add(viewQualityInterpolBiLinear);
                viewerQuality.add(viewQualityInterpolBiLinear);
                interpolateGroup.add(viewQualityInterpolBiCubic);
                viewerQuality.add(viewQualityInterpolBiCubic);

                viewerQuality.addSeparator();

                ButtonGroup qualityRenderGroup = new ButtonGroup();
                qualityRenderGroup.add(viewQualityRenderFast);
                viewerQuality.add(viewQualityRenderFast);
                qualityRenderGroup.add(viewQualityRenderQuality);
                viewerQuality.add(viewQualityRenderQuality);

                options.add(viewerQuality);
            }
            menuBar.add(createFileMenu());
            menuBar.add(options);
            menuBar.add(createFontsMenu());
            menuBar.add(invoiceActions.createValidationMenu());
            menuBar.add(createHelpMenu(this, toaster, null));
        }

        LookAndFeel currentLaf = UIManager.getLookAndFeel();
        String currentLafClassName = currentLaf == null ? null : currentLaf.getClass().getName();

        if (Preferences.LAF_DARK_CLASSNAME.equals(currentLafClassName))
            lafDark.setSelected(true);
        else if (Preferences.LAF_LIGHT_CLASSNAME.equals(currentLafClassName))
            lafLight.setSelected(true);
        else if (UIManager.getCrossPlatformLookAndFeelClassName().equals(currentLafClassName))
            lafCross.setSelected(true);
        else if (UIManager.getSystemLookAndFeelClassName().equals(currentLafClassName))
            lafSystem.setSelected(true);

        storePasswords.setSelected(Preferences.getInstance().getBoolean(
                Preferences.USER_PREF_STORE_PASSWORDS, false));
        confirmExit.setSelected(Preferences.getInstance().getBoolean(Preferences.USER_PREF_CONFIRM_EXIT, true));
        return menuBar;
    }

    /**
     * The file menu: open, add and write, as in the {@link ActionBar}, with keyboard shortcuts. The items click the
     * buttons, so they do the same and are disabled when the buttons are.
     */
    private JMenu createFileMenu() {
        int shortcut = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        JMenu file = new JMenu(I18n.t("menu.file"));
        JMenuItem newWindow = new JMenuItem(I18n.t("menu.file.newWindow"));
        newWindow.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_N, shortcut));
        newWindow.addActionListener(e -> createWindow(List.of(), null));
        file.add(newWindow);
        file.addSeparator();
        file.add(createFileItem(I18n.t("menu.file.open"), browseButton,
                KeyStroke.getKeyStroke(KeyEvent.VK_O, shortcut)));
        file.add(createRecentMenu());
        file.add(createFileItem(I18n.t("menu.file.add"), browseAppendButton,
                KeyStroke.getKeyStroke(KeyEvent.VK_O, shortcut | InputEvent.SHIFT_DOWN_MASK)));
        file.add(createFileItem(I18n.t("ui.save"), saveButton,
                KeyStroke.getKeyStroke(KeyEvent.VK_S, shortcut)));
        file.add(createFileItem(I18n.t("filing.store"), storeButton, null));
        file.addSeparator();
        JMenuItem inspect = new JMenuItem(I18n.t("menu.file.inspect"));
        inspect.setToolTipText(I18n.t("menu.file.inspect.tip"));
        inspect.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_I, shortcut));
        // There is something to inspect when there is something to write.
        inspect.setEnabled(saveButton.isEnabled());
        saveButton.addPropertyChangeListener("enabled", e -> inspect.setEnabled(saveButton.isEnabled()));
        inspect.addActionListener(e -> showInspector());
        file.add(inspect);
        // On macOS the system menu has Quit.
        if (!SystemInfo.isMacOS) {
            file.addSeparator();
            JMenuItem exit = new JMenuItem(I18n.t("menu.file.exit"));
            // The whole program: all PDF windows, and the Invoice Manager.
            exit.addActionListener(e -> {
                if (confirmExitAll())
                    System.exit(0);
            });
            file.add(exit);
        }
        return file;
    }

    /**
     * File > Open Recent: the PDFs opened last, in any window, the latest first. It is filled each time it opens, so
     * it shows what other windows opened meanwhile. A file that doesn't exist any more is shown, but can't be chosen.
     */
    private JMenu createRecentMenu() {
        JMenu recent = new JMenu(I18n.t("menu.file.recent"));
        recent.addMenuListener(new javax.swing.event.MenuListener() {
            @Override
            public void menuSelected(javax.swing.event.MenuEvent e) {
                recent.removeAll();
                List<String> files = Preferences.getInstance().getRecentFiles();
                Color dim = UIManager.getColor("Label.disabledForeground");
                String grey = dim == null ? "gray" : String.format("#%06x", dim.getRGB() & 0xffffff);
                int n = 1;
                for (String path : files) {
                    Path p = Path.of(path);
                    String folder = p.getParent() == null ? "" : p.getParent().toString();
                    JMenuItem item = new JMenuItem("<html>" + n + "&nbsp; " + escapeHtml(p.getFileName().toString())
                            + " &nbsp;<font color='" + grey + "'>" + escapeHtml(folder) + "</font></html>");
                    if (n <= 9)
                        item.setMnemonic(KeyEvent.VK_0 + n);
                    n++;
                    boolean exists = Files.isRegularFile(p);
                    item.setEnabled(exists && browseButton.isEnabled());
                    item.setToolTipText(exists ? path : I18n.t("menu.file.recent.missing", path));
                    item.addActionListener(a -> {
                        if (confirmDiscard(I18n.t("ui.confirm.load")))
                            selectPdf(p.toFile());
                    });
                    recent.add(item);
                }
                if (files.isEmpty()) {
                    JMenuItem none = new JMenuItem(I18n.t("menu.file.recent.none"));
                    none.setEnabled(false);
                    recent.add(none);
                } else {
                    recent.addSeparator();
                    JMenuItem clear = new JMenuItem(I18n.t("menu.file.recent.clear"));
                    clear.addActionListener(a -> Preferences.getInstance().clearRecentFiles());
                    recent.add(clear);
                }
            }

            @Override
            public void menuDeselected(javax.swing.event.MenuEvent e) {
            }

            @Override
            public void menuCanceled(javax.swing.event.MenuEvent e) {
            }
        });
        return recent;
    }

    /**
     * The PDF Inspector of this window, null if it is not open.
     */
    private com.bw.ardenner.ui.inspector.InspectorWindow inspector;

    /**
     * Opens a side tab, e.g. for a link in a toast. A tab that is open stays open; an unknown one is ignored.
     *
     * @param id E.g. "attachments".
     */
    void openTab(String id) {
        if (sideTabs != null && !id.equals(sideTabs.openTab()))
            sideTabs.click(id);
    }

    /**
     * Opens the PDF Inspector for the document of this window, or brings it to the front.
     */
    void showInspector() {
        if (inspector == null || !inspector.isDisplayable())
            inspector = new com.bw.ardenner.ui.inspector.InspectorWindow(this);
        inspector.setProxy(documentProxy);
        inspector.setVisible(true);
        inspector.toFront();
    }

    private static JMenuItem createFileItem(String text, JButton button, KeyStroke accelerator) {
        JMenuItem item = new JMenuItem(text);
        item.setAccelerator(accelerator);
        item.setEnabled(button.isEnabled());
        item.addActionListener(e -> button.doClick());
        button.addPropertyChangeListener("enabled", e -> item.setEnabled(button.isEnabled()));
        return item;
    }

    protected void setDpi(int dpi) {
        Preferences.getInstance().set(Preferences.USER_PREF_DPI, dpi);
    }

    protected void doBrowseSignatureFile() {
        JFileChooser chooser = getSignatureChooser();
        chooser.setDialogTitle(I18n.t("chooser.signature"));
        int result = chooser.showOpenDialog(this);
        if (result == JFileChooser.APPROVE_OPTION) {
            File selectedFile = chooser.getSelectedFile();
            loadSignature(selectedFile);
        }
    }

    /**
     * Opens file browser to load another pdf.
     */
    protected void doBrowsePdf() {
        JFileChooser chooser = getPdfChooser();
        chooser.setDialogTitle(I18n.t("chooser.load"));
        chooser.setFileSelectionMode(JFileChooser.FILES_ONLY);
        chooser.setMultiSelectionEnabled(true);
        int result = chooser.showOpenDialog(this);
        if (result == JFileChooser.APPROVE_OPTION) {
            File[] selectedFiles = chooser.getSelectedFiles();
            MergeOptions mo = new MergeOptions();
            if (selectedFiles.length > 0 && confirmDiscard(I18n.t("ui.confirm.load"))) {
                selectPdf(selectedFiles[0]);
                for (int i = 1; i < selectedFiles.length; ++i)
                    appendPdf(selectedFiles[i], mo);
            }
        }
    }

    private final MergeOptionPanel mergeOptions = new MergeOptionPanel();

    /**
     * Opens file browser to load another pdf.
     */
    protected void doBrowseAdditionalPdf() {
        JFileChooser chooser = getPdfChooser();
        chooser.setDialogTitle(I18n.t("chooser.append"));
        chooser.setFileSelectionMode(JFileChooser.FILES_ONLY);
        chooser.setMultiSelectionEnabled(true);
        try {
            mergeOptions.setOriginalPageCount(documentProxy.getPageCount());
            mergeOptions.install(chooser);
            int result = chooser.showOpenDialog(this);
            if (result == JFileChooser.APPROVE_OPTION) {
                File[] selectedFiles = chooser.getSelectedFiles();
                MergeOptions mo = mergeOptions.getMergeOptions();
                for (File selectedFile : selectedFiles) appendPdf(selectedFile, mo);
            }
        } finally {
            mergeOptions.uninstall(chooser);
        }
    }

    /**
     * Moves the selected page.
     */
    protected void doMoveDown() {
        PageWidget pw = pages.getSelectedPage();
        if (pw != null) {
            int pageCount = documentProxy.getPageCount();
            int pageNb = pw.getPageNumber() + 1;
            if (pageNb > pageCount)
                pageNb = pageCount;
            pw.getPage().movePage(1);
            pages.setSelectedPage(pages.getPageWidget(pageNb));
        }
    }

    /**
     * Moves the selected page.
     */
    protected void doMoveUp() {
        PageWidget pw = pages.getSelectedPage();
        if (pw != null) {
            int pageNb = pw.getPageNumber() - 1;
            if (pageNb <= 0)
                pageNb = 1;
            pw.getPage().movePage(-1);
            pages.setSelectedPage(pages.getPageWidget(pageNb));
        }
    }

    /**
     * Rotates the selected page.
     */
    protected void doRotateClockwise() {
        PageWidget pw = pages.getSelectedPage();
        if (pw != null) {
            Page page = pw.getPage();
            page.rotatePage(90);
        }
    }

    /**
     * Rotates all pages.
     */
    protected void doRotateAllClockwise() {
        if (documentProxy != null)
            documentProxy.rotatePages(90);
    }

    /**
     * Deletes the selected page.
     */
    protected void doDeletePage() {
        PageWidget pw = pages.getSelectedPage();
        if (pw != null) {
            Page page = pw.getPage();
            page.document.deletePage(page.pageNb);
        }
    }

    /**
     * Renders a page as image.
     */
    protected void doRenderToImage() {
        PageWidget pw = pages.getSelectedPage();
        if (pw != null && imagesAllowed()) {
            Page page = pw.getPage();
            try {
                page.document.renderPageToImage(page.pageNb);
            } catch (IOException e) {
                Log.exception(e);
                toaster.toast(ToastType.ERROR, 20000, I18n.t("toast.imageFailed"), escapeHtmlKeepLines(Errors.reason(e)));
                return;
            }
            toaster.toast(ToastType.SUCCESS, 5000, I18n.t("toast.imageConverted"),
                    Preferences.getInstance().getDpi());
        }
    }

    /**
     * Opens the redaction dialog for the selected page and redacts the selected regions.
     */
    protected void doRedact() {
        PageWidget pw = pages.getSelectedPage();
        if (pw != null && documentProxy != null && documentProxy.getDocument() != null && imagesAllowed()) {
            Page page = pw.getPage();
            if (PdfRisk.hasUndecodableImages(documentProxy.getDocument().getPage(page.pageNb - 1))) {
                JOptionPane.showMessageDialog(this, I18n.t("redactor.undecodableImages", String.valueOf(page.pageNb)),
                        I18n.t("ui.redact"), JOptionPane.WARNING_MESSAGE);
                return;
            }
            List<Redactor.Region> regions = RedactionDialog.showDialog(
                    SwingUtilities.getWindowAncestor(this), documentProxy.getDocument(), page.pageNb);
            if (regions != null && EInvoice.hasInvoice(documentProxy.getDocument())) {
                int choice = JOptionPane.showOptionDialog(this,
                        I18n.t("ui.redact.invoiceWarning"),
                        I18n.t("common.invoice"), JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null,
                        new Object[]{I18n.t("ui.invoice.remove"), I18n.t("ui.invoice.keep"), I18n.t("common.cancel")}, I18n.t("ui.invoice.remove"));
                if (choice == 0) {
                    try {
                        documentProxy.removeInvoice();
                    } catch (IOException e) {
                        invoiceActions.invoiceError(I18n.t("ui.invoice.removeFailed"), e);
                        return;
                    }
                } else if (choice != 1) {
                    return;
                }
            }
            if (regions != null) {
                runInBusy(() -> {
                    try {
                        documentProxy.redact(regions);
                        toaster.toast(ToastType.SUCCESS, 5000, I18n.t("toast.redacted"), regions.size());
                    } catch (Exception e) {
                        Log.exception(e);
                        toaster.toast(ToastType.ERROR, 20000,
                                I18n.t("toast.redactionFailed"), escapeHtmlKeepLines(Errors.reason(e)));
                    }
                });
            }
        }
    }

    /**
     * The cards of the start page: the wizards, the mail merge, the Invoice Manager and a new template.
     */
    private List<StartPage.Card> startCards() {
        List<StartPage.Card> cards = new ArrayList<>();
        for (Wizard wizard : Wizards.ALL)
            cards.add(new StartPage.Card(wizard.title(), wizard.description(), wizard.icon(), () -> wizard.start(this)));
        cards.add(new StartPage.Card(I18n.t("start.mailmerge"), I18n.t("mailmerge.tile.tip"), "svg/card-mailmerge",
                () -> com.bw.ardenner.ui.mailmerge.MailMergeDialog.show(window(), null)));
        cards.add(new StartPage.Card(I18n.t("menu.wizards.invoiceManager"), I18n.t("ui.wizards.invoiceManager.tip"),
                "svg/card-invoice-manager", com.bw.ardenner.invoicemanager.InvoiceManagerApp::show));
        cards.add(new StartPage.Card(I18n.t("start.layout"), I18n.t("menu.wizards.newTemplate.tip"), "svg/card-layout",
                () -> com.bw.ardenner.ui.template.LayoutEditorDialog.create(SwingUtilities.getWindowAncestor(this), com.bw.ardenner.DocumentTypes.GENERAL)));
        return cards;
    }

    @Override
    public Window window() {
        return SwingUtilities.getWindowAncestor(this);
    }

    /**
     * None: the user chooses the business in the wizard.
     */
    @Override
    public Business business() {
        return null;
    }

    @Override
    public PdfStandardProfile profile() {
        return PdfStandardProfile.PDFA_3U;
    }

    /**
     * Hands a PDF that a wizard generated to the window: it becomes the current document, marked as changed, so the user
     * is asked to save it before it is lost. The same questions as for loading a file are asked first.
     *
     * @return False if the user declined to replace the current document, nothing happened then.
     */
    @Override
    public boolean openGenerated(byte[] pdf) {
        if (!confirmDiscard(I18n.t("ui.confirm.load")))
            return false;
        adopt(new Carry(pdf, true, null, null, Frame.NORMAL));
        return true;
    }

    /**
     * Opens a PDF file in the window, e.g. from a list of a wizard. The same questions as for loading a file are
     * asked first. The folder is not remembered as the one to load from.
     *
     * @return False if the user declined to replace the current document, nothing happened then.
     */
    @Override
    public boolean openFile(Path file) {
        if (!confirmDiscard(I18n.t("ui.confirm.load")))
            return false;
        selectPdf(file.toFile(), false);
        return true;
    }

    /**
     * Creates the menu to show the fonts of the document and to replace them.
     */
    private JMenu createFontsMenu() {
        JMenu menu = new JMenu(I18n.t("menu.fonts"));
        JMenuItem show = new JMenuItem(I18n.t("menu.fonts.show"));
        show.setToolTipText(I18n.t("menu.fonts.show.tip"));
        show.addActionListener(e -> {
            if (documentProxy != null && documentProxy.getDocument() != null)
                FontsDialog.show(this, documentProxy);
        });
        menu.add(show);
        JMenuItem imported = new JMenuItem(I18n.t("menu.fonts.manage"));
        imported.setToolTipText(I18n.t("menu.fonts.manage.tip"));
        imported.addActionListener(e -> ImportedFontsDialog.show(this));
        menu.add(imported);
        menu.addMenuListener(new MenuListener() {
            @Override
            public void menuSelected(MenuEvent e) {
                show.setEnabled(documentProxy != null && documentProxy.getDocument() != null);
            }

            @Override
            public void menuDeselected(MenuEvent e) {
            }

            @Override
            public void menuCanceled(MenuEvent e) {
            }
        });
        return menu;
    }


    /**
     * Renders all pages as images.
     */
    protected void doRenderAllToImage() {
        if (documentProxy != null) {
            try {
                documentProxy.renderAllPagesToImage();
            } catch (IOException e) {
                Log.exception(e);
                toaster.toast(ToastType.ERROR, 20000, I18n.t("toast.imageFailed"), escapeHtmlKeepLines(Errors.reason(e)));
                return;
            }
            toaster.toast(ToastType.SUCCESS, 5000, I18n.t("toast.allImagesConverted"),
                    Preferences.getInstance().getDpi());
        }
    }

    /**
     * Gets the passwords for saving.<br>
     * A document that declares PDF/A is written without encryption, the password fields are disabled then.
     *
     * @return {owner password, user password}, empty strings for no encryption.
     */
    protected String[] passwordsForSave() {
        if (pdfaMode())
            return new String[]{"", ""};
        return new String[]{ownerPasswordField.password().trim(), userPasswordField.password().trim()};
    }

    private static String partName(String prefix, int number, String postfix) {
        return String.format("%s%03d%s", prefix, number, postfix);
    }

    /**
     * Asks before files are replaced by the parts of a document, once for all.
     */
    private boolean mayReplaceParts(String prefix, String postfix, int count) {
        final int shown = 12;
        List<String> names = new ArrayList<>();
        int existing = 0;
        for (int i = 1; i <= count; ++i) {
            Path file = Paths.get(partName(prefix, i, postfix));
            if (Files.exists(file) && ++existing <= shown)
                names.add(file.getFileName().toString());
        }
        if (existing > shown)
            names.add("…");
        return existing == 0 || JOptionPane.showConfirmDialog(this,
                I18n.t("ui.split.replace", existing, String.join("\n", names)), I18n.t("ui.split"),
                JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) == JOptionPane.YES_OPTION;
    }

    /**
     * Requests a file template and creates multiple documents.
     */
    protected void doSplit() {
        if (pagesPerDocument.getValue() instanceof Number number) {
            int pagePerDocument = number.intValue();
            if (pagePerDocument > 0 && documentProxy != null) {
                if (pdfaMode() && JOptionPane.showConfirmDialog(this, I18n.t("ui.split.pdfaWarning"),
                        I18n.t("ui.split"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.OK_OPTION)
                    return;

                String[] passwords = passwordsForSave();
                if (passwords == null)
                    return;
                String ownerPwd = passwords[0];
                String userPwd = passwords[1];

                JFileChooser chooser = getSavePdfChooser();
                chooser.setMultiSelectionEnabled(false);
                chooser.setDialogTitle(I18n.t("chooser.split"));
                JLabel info = new JLabel(I18n.t("ui.split.info"));
                info.setBorder(BorderFactory.createEmptyBorder(5, 5, 5, 5));
                info.setVerticalAlignment(JLabel.TOP);
                chooser.setAccessory(info);
                int result = chooser.showSaveDialog(this);
                if (result == JFileChooser.APPROVE_OPTION) {
                    File selectedFile = chooser.getSelectedFile();
                    Business keeping = Business.keeping(selectedFile.toPath());
                    if (keeping != null) {
                        JOptionPane.showMessageDialog(this, I18n.t("keptBy.noWrite", keeping.name()),
                                I18n.t("chooser.split"), JOptionPane.WARNING_MESSAGE);
                        return;
                    }
                    String fprefix;
                    String fpostfix;
                    String fname = selectedFile.getName();
                    int idx = fname.lastIndexOf('.');
                    if (idx < 0) {
                        fprefix = selectedFile.getAbsolutePath();
                        fpostfix = ".pdf";
                    } else {
                        fprefix = new File(selectedFile.getParent(), fname.substring(0, idx)).getAbsolutePath();
                        fpostfix = fname.substring(idx);
                    }

                    if (!mayReplaceParts(fprefix, fpostfix,
                            (documentProxy.getPageCount() + pagePerDocument - 1) / pagePerDocument))
                        return;

                    int fileCount = 0;
                    try {
                        final PDDocument source = documentProxy.getCopy();
                        final byte[] invoiceXml = EInvoice.extractXml(source).orElse(null);
                        Splitter splitter = new Splitter();
                        splitter.setSplitAtPage(pagePerDocument);
                        List<PDDocument> splittedDocs = splitter.split(source);
                        if (!splittedDocs.isEmpty())
                            documentProxy.reportRisks(I18n.t("ui.split.risk"), PdfRisk.tagsLost(PdfRisk.isTagged(source), splittedDocs.get(0)));
                        for (PDDocument part : splittedDocs) {
                            PDDocument doc = part;
                            if (invoiceXml != null && fileCount == 0) {
                                Log.error("The document contains an invoice. It is only kept in the first of the split documents.");
                                doc = EInvoice.attach(doc, invoiceXml);
                            }
                            String docFile = partName(fprefix, fileCount + 1, fpostfix);
                            saveDocument(doc, Paths.get(docFile), ownerPwd, userPwd);
                            ++fileCount;
                            Log.info("Stored file '%s'", docFile);
                        }
                        source.close();

                        updatePreferences();

                        toaster.toast(ToastType.SUCCESS, 5000, I18n.t("toast.split"),
                                escapeHtml(fname), fileCount, escapeHtml(fpostfix));
                    } catch (Exception e) {
                        Log.exception(e);
                        toaster.toast(ToastType.ERROR, 20000, I18n.t("toast.pdfError"),
                                escapeHtmlKeepLines(Errors.reason(e) + (fileCount == 0 ? ""
                                        : "\n" + I18n.t("ui.split.partly", fileCount))));
                    }
                }
            }
        }
    }

    /**
     * Updates preferences that shall be updated only after a save operation.
     */
    protected void updatePreferences() {
        var prefs = Preferences.getInstance();
        prefs.set(Preferences.USER_PREF_SIG_ENABLED, this.sign.isSelected());
        if (prefs.getBoolean(Preferences.USER_PREF_STORE_PASSWORDS, false)) {
            prefs.set(Preferences.USER_PREF_OWNER_PASSWORD, this.ownerPasswordField.password().trim());
            prefs.set(Preferences.USER_PREF_USER_PASSWORD, this.userPasswordField.password().trim());
            prefs.set(Preferences.USER_PREF_SIG_PASSWORD, new String(this.signaturePasswordField.getPassword()));
        } else {
            prefs.remove(Preferences.USER_PREF_OWNER_PASSWORD);
            prefs.remove(Preferences.USER_PREF_USER_PASSWORD);
            prefs.remove(Preferences.USER_PREF_SIG_PASSWORD);
        }
    }

    /**
     * Triggers loading of the document in background
     */
    protected synchronized void load(Path file, MergeOptions mo, Consumer<PDDocument> r) {
        documentProxy.ensuredNotClosed();
        synchronized (this) {
            String pw = ownerPasswordField.password().trim();
            if (pw.isEmpty())
                pw = null;

            UIPdfLoadWorker lw = new UIPdfLoadWorker(documentProxy, file, pw, mo, r);
            loadWorker.addLast(lw);
            startNextLoader();
        }
    }


    /**
     * Starts the next background loader task.
     * Document for document and if all documents are loaded, renders all pages.<br>
     * This is done parallel to the UI that shows the known pages.
     */
    protected synchronized void startNextLoader() {
        if (currentLoader == null || currentLoader.isFinished()) {
            do {
                currentLoader = loadWorker.pollFirst();
            } while (currentLoader != null && currentLoader.isFinished());
            if (currentLoader != null)
                currentLoader.execute();
        }
        if (currentLoader != null && documentProxy.getDocument() != null) {
            int pageCount = documentProxy.getDocument().getNumberOfPages();
            while (documentProxy.pages.size() < pageCount) {
                Page page = new Page(documentProxy, documentProxy.pages.size() + 1, pageCount);
                documentProxy.pages.add(page);
            }
            renderQueue.addDocument(documentProxy);
        }
    }

    /**
     * The menu to choose the language of the user interface. A change is applied by a restart, which is offered. Also
     * in the menu of the Invoice Manager.
     *
     * @param parent The window to show the question in.
     */
    public static JMenu createLanguageMenu(Component parent) {
        JMenu menu = new JMenu(I18n.t("menu.language"));
        ButtonGroup group = new ButtonGroup();
        List<String> codes = new ArrayList<>();
        codes.add(I18n.SYSTEM);
        codes.addAll(I18n.availableLanguages());
        Map<String, JRadioButtonMenuItem> items = new HashMap<>();
        for (String code : codes) {
            // Language names are shown in their own language, so they can be found even if the language is unknown.
            JRadioButtonMenuItem item = new JRadioButtonMenuItem(
                    code.equals(I18n.SYSTEM) ? I18n.t("menu.language.system") : I18n.languageName(code));
            item.addActionListener(e -> changeLanguage(parent, code));
            group.add(item);
            menu.add(item);
            items.put(code, item);
        }
        // The choice may have been made in another window.
        menu.addMenuListener(new javax.swing.event.MenuListener() {
            @Override
            public void menuSelected(javax.swing.event.MenuEvent e) {
                JRadioButtonMenuItem item = items.get(I18n.getPreferredLanguage());
                if (item != null)
                    item.setSelected(true);
            }

            @Override
            public void menuDeselected(javax.swing.event.MenuEvent e) {
            }

            @Override
            public void menuCanceled(javax.swing.event.MenuEvent e) {
            }
        });
        return menu;
    }

    /**
     * Stores the language and offers to create the windows anew in it. Chosen again while it waits for a restart, it
     * is offered again. While a dialog is open (e.g. a letter, whose text would be lost) or the settings of the
     * Invoice Manager are not saved, only later is offered.
     *
     * @param parent The window to show the question in.
     */
    private static void changeLanguage(Component parent, String code) {
        I18n.setPreferredLanguage(code);
        if (I18n.isActive(code))
            return;
        String wait = null;
        if (com.bw.ardenner.invoicemanager.InvoiceManagerApp.hasUnsavedSettings())
            wait = "manager.settings.uiLanguage.unsaved";
        for (Window w : Window.getWindows())
            if (w instanceof Dialog && w.isShowing())
                wait = "language.restart.closeDialogs";
        Object[] options = wait != null ? new Object[]{I18n.t("language.restart.later")}
                : new Object[]{I18n.t("language.restart.now"), I18n.t("language.restart.later")};
        int choice = JOptionPane.showOptionDialog(parent, I18n.t(wait != null ? wait : "language.restart.message"),
                I18n.t("language.restart.title"), JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE,
                null, options, options[0]);
        if (wait != null || choice != 0)
            return;
        restartUI(parent, I18n.t("language.restart.title"));
    }

    /**
     * Creates all windows anew: each PDF window keeps its document with its unwritten changes, its place and its size;
     * the Invoice Manager keeps its business (see {@link Main#restartUI}).
     *
     * @param title The title of an error message.
     */
    private static void restartUI(Component parent, String title) {
        List<UI> uis = openUIs();
        List<Carry> carries = new ArrayList<>();
        for (UI ui : uis) {
            try {
                carries.add(ui.capture());
            } catch (Exception e) {
                JOptionPane.showMessageDialog(parent, I18n.t("common.errorPrefix", Errors.reason(e)),
                        title, JOptionPane.ERROR_MESSAGE);
                return;
            }
        }
        for (UI ui : uis)
            ui.shutdown();
        Main.restartUI(carries);
    }

    /**
     * The state that is carried over when the user interface is created anew, e.g. after the language was changed.
     *
     * @param pdf      The effective document, or null if there is none.
     * @param modified True if the document has unwritten changes.
     * @param name     The file name of the document for the title, or null.
     * @param bounds   Place and size of the window, or null for the ones of the preferences.
     * @param state    The state of the window, e.g. {@link Frame#MAXIMIZED_BOTH}.
     */
    public record Carry(byte[] pdf, boolean modified, String name, Rectangle bounds, int state) {
    }

    /**
     * Takes the document and the window of this user interface.
     */
    private Carry capture() throws IOException {
        byte[] pdf = documentProxy == null || documentProxy.getDocument() == null ? null : documentProxy.getBytes();
        return new Carry(pdf, pdf != null && documentProxy.isModified(), documentName, frame.getBounds(),
                frame.getExtendedState());
    }

    /**
     * Releases the resources of this user interface and closes its window. It doesn't end the program, see
     * {@link #exitIfNoWindow()}.
     */
    private void shutdown() {
        // The new window gets the size of this one.
        saveWindowState();
        if (windowStateTimer != null)
            windowStateTimer.stop();
        if (dividerAnimation != null)
            dividerAnimation.stop();
        renderQueue.stop();
        if (documentProxy != null)
            documentProxy.close();
        documentProxy = null;
        toaster.clear();
        if (imageExtractorDialog != null)
            imageExtractorDialog.dispose();
        if (inspector != null)
            inspector.dispose();
        // Also closes the dialogs that belong to the window.
        frame.dispose();
        --openWindows;
        if (lastActive == this)
            lastActive = null;
    }

    /**
     * Loads the document of {@link #capture()}. The file is only a vehicle: it is deleted when the document is loaded.
     */
    private void adopt(Carry carry) {
        try {
            final Path tmp = Files.createTempFile("Ardenner-", ".pdf");
            Files.write(tmp, carry.pdf());
            selectPdf(tmp.toFile(), false);
            // Not the name of the vehicle.
            setDocumentName(carry.name());
            documentProxy.addDocumentConsumer(new DocumentProxy.DocumentConsumer() {
                private boolean done;

                private void finish(boolean loaded) {
                    if (done)
                        return;
                    done = true;
                    if (loaded && carry.modified())
                        documentProxy.setModified();
                    try {
                        Files.deleteIfExists(tmp);
                    } catch (IOException e) {
                        Log.error("Failed to delete %s: %s", tmp, e.getMessage());
                    }
                }

                @Override
                public void documentLoaded(PDDocument document) {
                    finish(true);
                }

                @Override
                public void failed(String error) {
                    finish(false);
                }
            });
        } catch (IOException e) {
            toaster.toast(ToastType.ERROR, 10000, I18n.t("toast.readFailed"), escapeHtmlKeepLines(Errors.reason(e)));
        }
    }

    /**
     * The texts of these objects are created when they are needed. Called if the language has changed.
     */
    public static void resetLocalizedState() {
        savePdfChooser = null;
        pdfChooser = null;
        imageChooser = null;
        signatureChooser = null;
        pdfFilter = new FileNameExtensionFilter(I18n.t("filter.pdf"), "pdf");
        imageFilter = new FileNameExtensionFilter(I18n.t("filter.image"), "jpeg", "jpg", "png");
        sigFilter = new FileNameExtensionFilter(I18n.t("filter.p12"), "p12");
    }

    /**
     * Asks to save if the option is set and the document has unsaved changes.
     *
     * @return True if the program may exit.
     */
    protected boolean confirmExit() {
        return confirmDiscard(I18n.t("ui.confirm.exit"));
    }

    /**
     * Asks to save if the option is set and the document has unsaved changes, before they are lost
     * by exiting or by loading another document.
     *
     * @param title The title of the question dialog.
     * @return True if the changes may be discarded.
     */
    protected boolean confirmDiscard(String title) {
        if (documentProxy == null || !documentProxy.isModified()
                || !Preferences.getInstance().getBoolean(Preferences.USER_PREF_CONFIRM_EXIT, true))
            return true;
        Object[] options = {I18n.t("ui.confirm.write"), I18n.t("ui.confirm.dontWrite"), I18n.t("common.cancel")};
        int choice = JOptionPane.showOptionDialog(this, I18n.t("ui.confirm.unsaved"), title,
                JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[0]);
        if (choice == 0) {
            doSave();
            // Still modified if the file dialog was cancelled or writing failed.
            return !documentProxy.isModified();
        }
        return choice == 1;
    }

    /**
     * Requests a file name and saves the document.
     */
    protected void doSave() {
        if (documentProxy != null && documentProxy.getDocument() != null) {

            try {
                JFileChooser chooser = getSavePdfChooser();
                int result = chooser.showSaveDialog(this);
                if (result == JFileChooser.APPROVE_OPTION) {
                    File selectedFile = chooser.getSelectedFile();
                    Path selectedFilePath = selectedFile.toPath();

                    String fname = selectedFilePath.getFileName().toString();
                    int idx = fname.lastIndexOf('.');
                    if (idx < 0) {
                        selectedFilePath = selectedFilePath.getParent().resolve(fname + ".pdf");
                    }

                    // Issued and received invoices are never changed; an invoice gets into a business by "File in Invoice Manager".
                    Business keeping = Business.keeping(selectedFilePath);
                    if (keeping != null) {
                        JOptionPane.showMessageDialog(this, I18n.t("keptBy.noWrite", keeping.name()),
                                I18n.t("chooser.write"), JOptionPane.WARNING_MESSAGE);
                        return;
                    }

                    if (Files.exists(selectedFilePath) && !(isChangedElsewhere(selectedFilePath)
                            ? askOverwrite(this, selectedFilePath, "ui.overwrite.changed")
                            : askOverwrite(this, selectedFilePath))) {
                        return;
                    }

                    String[] passwords = passwordsForSave();
                    if (passwords == null)
                        return;
                    String ownerPwd = passwords[0];
                    String userPwd = passwords[1];

                    saveDocument(documentProxy.getCopy(), selectedFilePath, ownerPwd, userPwd);
                    remember(selectedFilePath);
                    documentProxy.clearModified();
                    Preferences.getInstance().addRecentFile(selectedFilePath.toAbsolutePath().toString());

                    updatePreferences();

                    // A message, no dialog: the written file can be opened or shown in its folder from it.
                    toaster.toast(ToastType.SUCCESS, 8000, I18n.t("ui.stored.message",
                            escapeHtml(selectedFilePath.toString())) + "<br>"
                            + LinkHandlerFactory.link(LinkHandlerFactory.open(selectedFilePath), I18n.t("link.open"))
                            + " &nbsp; "
                            + LinkHandlerFactory.link(LinkHandlerFactory.folder(selectedFilePath), I18n.t("link.folder")));


                }
            } catch (Exception ex) {
                Log.exception(ex);
                toaster.toast(ToastType.ERROR, 20000, I18n.t("toast.error"), escapeHtmlKeepLines(Errors.reason(ex)));
            }
        }
    }

    /**
     * "File in Invoice Manager" is possible if the document has an invoice.
     */
    private void updateStoreButton() {
        boolean loaded = documentProxy != null && documentProxy.getDocument() != null;
        storeButton.setEnabled(loaded && hadInvoice);
    }

    /**
     * Stores the document with its invoice in the invoice folder of a business, chosen in a question: this uses up the
     * invoice number. The document is written as for a file, but without passwords: an e-invoice must not be
     * encrypted.
     */
    protected void doStoreInBusiness() {
        if (documentProxy == null || documentProxy.getDocument() == null)
            return;
        String title = I18n.t("filing.title");
        if (Business.registered().isEmpty()) {
            JOptionPane.showMessageDialog(this, noBusiness(), title, JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (!EInvoice.hasInvoice(documentProxy.getDocument())) {
            JOptionPane.showMessageDialog(this, I18n.t("filing.noInvoice"), title, JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        try {
            Path temp = Files.createTempFile("ardenner-store", ".pdf");
            byte[] pdf;
            try {
                saveDocument(documentProxy.getCopy(), temp, "", "");
                pdf = Files.readAllBytes(temp);
            } finally {
                Files.deleteIfExists(temp);
            }
            InvoiceEntry entry = InvoiceFiling.read(this, title, pdf);
            if (entry == null)
                return;
            // The business is chosen here, where the user sees it; the one of the wizard (or the last one) is proposed.
            com.bw.ardenner.ui.invoice.BusinessChooser chooser = new com.bw.ardenner.ui.invoice.BusinessChooser(false);
            chooser.businessesOnly();
            chooser.select(filingBusiness);
            JPanel question = new JPanel(new BorderLayout(0, 8));
            question.add(new JLabel(I18n.t("filing.confirm", entry.number())), BorderLayout.NORTH);
            question.add(chooser, BorderLayout.CENTER);
            question.add(new JLabel(I18n.t("filing.confirm.note")), BorderLayout.SOUTH);
            if (JOptionPane.showConfirmDialog(this, question, title, JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.QUESTION_MESSAGE) != JOptionPane.OK_OPTION)
                return;
            Business business = chooser.business();
            if (business == null)
                return;
            filingBusiness = business;
            if (storeInvoice(pdf, business, entry))
                documentProxy.clearModified();
        } catch (Exception ex) {
            Log.exception(ex);
            toaster.toast(ToastType.ERROR, 20000, I18n.t("toast.error"), escapeHtmlKeepLines(Errors.reason(ex)));
        }
    }

    /**
     * Why there is no business to choose: there is none yet, or none can be read, e.g. because its folder was moved.
     */
    private static String noBusiness() {
        List<String> why = new ArrayList<>();
        for (String folder : Preferences.getInstance().getBusinesses())
            try {
                Business.open(Path.of(folder));
            } catch (Exception e) {
                why.add(Errors.reason(e));
            }
        return why.isEmpty() ? I18n.t("filing.noBusiness") : I18n.t("filing.unreadable", String.join("\n", why));
    }

    /**
     * Stores an invoice in the folder of the business and tells where.
     *
     * @return False if it was not stored, the user was told.
     */
    private boolean storeInvoice(byte[] pdf, Business business, InvoiceEntry entry) {
        Path file = InvoiceFiling.store(activeDialogOrThis(), I18n.t("filing.title"), business, pdf, entry, null);
        if (file == null)
            return false;
        com.bw.ardenner.toast.Toast toast = toaster.toast(ToastType.SUCCESS, 15000, I18n.t("filing.stored",
                escapeHtml(entry.number()), escapeHtml(business.name()),
                escapeHtml(business.folder().relativize(file).toString())));
        if (toast != null)
            toast.addAction(I18n.t("filing.show"),
                    () -> com.bw.ardenner.invoicemanager.InvoiceManagerApp.show(business.folder(), entry.number()));
        return true;
    }

    /**
     * A modal dialog of this window that is open (e.g. a wizard), else this panel: the parent of messages.
     */
    private Component activeDialogOrThis() {
        Window active = KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
        return active instanceof Dialog ? active : this;
    }

    /**
     * Saves one document. The document is closed during the call.
     */
    protected void saveDocument(PDDocument document, Path file, String ownerPwd, String userPwd) throws IOException {
        try {

            document = EInvoice.repair(document);
            setDocumentInformation(document);
            final boolean doSign = this.sign.isSelected();

            if ((!ownerPwd.isEmpty()) || (!userPwd.isEmpty())) {
                if (EInvoice.hasInvoice(document))
                    Log.error("The document contains an invoice. Encryption is not allowed for PDF/A-3, so it is no valid ZUGFeRD/Factur-X document any more.");
                AccessPermission ap = new AccessPermission();
                ap.setCanPrint(allowPrinting.isSelected());
                ap.setCanModify(allowModification.isSelected());
                ap.setCanExtractContent(allowExtraction.isSelected());
                ap.setCanExtractForAccessibility(allowExtraction.isSelected());
                ap.setCanFillInForm(allowFillIn.isSelected());
                ap.setCanAssembleDocument(allowAssembly.isSelected());
                ap.setCanModifyAnnotations(allowAnnotations.isSelected());

                StandardProtectionPolicy spp = new StandardProtectionPolicy(ownerPwd, userPwd, ap);
                Log.info("Encryption-key-length %d bits", this.encryptionKeyLength);
                spp.setEncryptionKeyLength(this.encryptionKeyLength);
                document.protect(spp);

                if (doSign) {
                    // For some reason the encryption breaks if we sign fresh protected document.
                    // If we reload it (in protected state) it works.
                    ByteArrayOutputStream os = new ByteArrayOutputStream(5 * 1024 * 1024);
                    document.save(os, CompressParameters.NO_COMPRESSION);
                    document.close();
                    document = Loader.loadPDF(os.toByteArray(), ownerPwd.isEmpty() ? userPwd : ownerPwd);
                }
            }

            // Signing happens while saving, if it fails, an existing file must stay as it is.
            final PDDocument toSave = document;
            if (doSign)
                sign(toSave);
            SafeFile.write(file, os -> {
                if (doSign)
                    toSave.saveIncremental(os);
                else
                    toSave.save(os);
            });
        } finally {
            if (document != null)
                document.close();
        }

    }

    /**
     * Prepares the signature, it is created by the next incremental save.
     *
     * @throws IOException If the key can't be used.
     */
    protected void sign(PDDocument document) throws IOException {
        char[] pw = signaturePasswordField.getPassword();
        try {
            SignatureTool createSignature = new SignatureTool();

            try (InputStream is = Files.newInputStream(signatureKeyFile.toPath())) {
                String alias = createSignature.addKey(is, pw);
                createSignature.addSignature(document, alias, pw);
            }
        } catch (Exception ex) {
            throw new IOException(I18n.t("ui.signingFailed", Errors.reason(ex)), ex);
        }
        Preferences pref = Preferences.getInstance();
        pref.set(Preferences.USER_PREF_SIG_PASSWORD, new String(pw));
    }

    public static boolean askOverwrite(Component comp, Path file) {
        return askOverwrite(comp, file, "ui.overwrite.message");
    }

    private static boolean askOverwrite(Component comp, Path file, String key) {
        int overwrite = JOptionPane.showConfirmDialog(
                comp,
                I18n.t(key, file),
                I18n.t("ui.overwrite.title"),
                JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE);

        return (overwrite == JOptionPane.YES_OPTION);
    }

    /**
     * Notes the time and length of a file the document was read from or written to, see {@link #isChangedElsewhere}.
     */
    private void remember(Path file) {
        Path f = file.toAbsolutePath().normalize();
        ownFiles.put(f, f.toFile().lastModified() + " " + f.toFile().length());
    }

    /**
     * True if the document was read from the file or written to it, and the file was changed since: by another program,
     * or on another computer. The user is told before it is replaced.
     */
    private boolean isChangedElsewhere(Path file) {
        Path f = file.toAbsolutePath().normalize();
        String known = ownFiles.get(f);
        return known != null && !known.equals(f.toFile().lastModified() + " " + f.toFile().length());
    }

    /**
     * Copies a text to the clipboard. If that fails, e.g. because another program uses it right now, the user is told.
     */
    public static void copyToClipboard(Component parent, String text) {
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard()
                    .setContents(new java.awt.datatransfer.StringSelection(text), null);
        } catch (Exception e) {
            Log.error("Can't copy to the clipboard: %s", e.getMessage());
            JOptionPane.showMessageDialog(parent, I18n.t("common.copyFailed", Errors.reason(e)),
                    I18n.t("toolbox.app"), JOptionPane.WARNING_MESSAGE);
        }
    }

    /**
     * Loads an SVG icon of its own (not the shared one of {@link #getIcon(String)}), scaled to the given width, e.g. the
     * symbol of a start page card for a button.
     *
     * @param name  The class path resource without ".svg", e.g. "svg/card-layout".
     * @param width The width in pixels.
     * @return The icon, null if it couldn't be loaded.
     */
    public static Icon getIcon(String name, int width) {
        try (InputStream is = UI.class.getResourceAsStream("/" + name + ".svg")) {
            ShapeIcon icon = new ShapeIcon(SVGConverter.convert(is));
            double scale = width / icon.getIconWidth2D();
            icon.setScale(scale, scale);
            return icon;
        } catch (Exception e) {
            Log.error("Error in getting icon '%s': %s", name, e.getMessage());
            return null;
        }
    }

    /**
     * Gets a svg icon by name. The svg file must exist in root folder of resources.
     *
     * @param name The name (filename without extension)
     * @return the icon, null if not found.
     */
    public static Icon getIcon(String name) {
        synchronized (icons) {
            Icon i = icons.get(name);
            if (i == null) {
                try (InputStream is = UI.class.getResourceAsStream("/" + name + ".svg")) {
                    ShapeIcon si = new ShapeIcon(SVGConverter.convert(is));
                    icons.put(name, si);
                    i = si;
                } catch (Exception e) {
                    Log.error("Error in getting icon '%s': %s", name, e.getMessage());
                }
            }
            return i;
        }
    }

    /**
     * The window is not smaller than the controls need (their width is protected in the split pane, they scroll only
     * vertically) plus a usable preview of the pages. Call it after the window is packed and after a change of the
     * font or the look and feel.
     */
    void updateMinimumWindowSize() {
        Window window = SwingUtilities.getWindowAncestor(this);
        if (window == null)
            return;
        // This panel may still have the minimum size it had before a tab was opened or closed.
        splitPane.revalidate();
        Dimension min = new Dimension(getMinimumSize());
        // The controls need the room of the open tabs. The window keeps its minimum if another tab is opened, it is the
        // one for the widest tab: only the divider moves then, never the window.
        if (drawer != null)
            min.width += Math.max(0, drawer.widestWidth() - drawer.getPreferredSize().width);
        Insets in = window.getInsets();
        // With the menu, and with the title if the look and feel draws it.
        int height = SwingUtilities.getRootPane(this).getMinimumSize().height;
        Rectangle room = usableScreen(this);
        window.setMinimumSize(new Dimension(Math.min(min.width + in.left + in.right, room.width),
                Math.min(height + in.top + in.bottom, room.height)));
    }

    private void setSelectedPage(PageWidget page) {
        selectedPage = page;
        boolean enabled = page != null;
        deleteButton.setEnabled(enabled);
        renderToImageButton.setEnabled(enabled);
        redactButton.setEnabled(enabled);
        qrButton.setEnabled(enabled);
        rotateClockwiseButton.setEnabled(enabled);
        exportImages.setEnabled(enabled);
        updatePageCounter();
    }

    /**
     * Shows the selected page, the page count and the rotation. The resolution and the scale of the page are
     * only in the tooltip, and only in debug mode.<br>
     * The buttons for the previous and the next page and for moving the page are only enabled if there is a page in
     * that direction.
     */
    private void updatePageCounter() {
        final PageWidget page = selectedPage;
        final int count = documentProxy == null ? 0 : documentProxy.getPageCount();
        final int pageNb = page == null ? 0 : page.getPageNumber();
        previousPageButton.setEnabled(pageNb > 1);
        moveUp.setEnabled(pageNb > 1);
        nextPageButton.setEnabled(pageNb > 0 && pageNb < count);
        moveDown.setEnabled(pageNb > 0 && pageNb < count);
        if (page == null) {
            pageCounter.setState(0, count);
            pageOrientation.setRotation(0);
            pageCounter.setToolTipText(I18n.t("ui.selectPage"));
            pageOrientation.setToolTipText(null);
            return;
        }
        final int rotation = page.getPage().getRotation();
        pageCounter.setState(pageNb, count);
        pageOrientation.setRotation(rotation);
        String tip = rotation % 360 == 0
                ? I18n.t("ui.pageCounter.tip", pageNb, count)
                : I18n.t("ui.pageCounter.rotated.tip", pageNb, count, Math.floorMod(rotation, 360));
        pageOrientation.setToolTipText(rotation % 360 == 0 ? null : tip);
        if (Log.isDebug())
            tip = String.format("%s (%d dpi, x %.2f)", tip, page.getPage().dpi, page.getScale());
        pageCounter.setToolTipText(tip);
    }

    /**
     * Selects a page and scrolls to its top, like the page keys of a viewer.
     *
     * @param pageNb The page (1 based). Nothing happens if there is no such page.
     */
    public void showPage(int pageNb) {
        if (documentProxy == null || pageNb < 1 || pageNb > documentProxy.getPageCount())
            return;
        PageWidget pw = pages.getPageWidget(pageNb);
        pages.setSelectedPage(pw);
        // The pages scroll the selected page into view later, but a page taller than the view is shown from its bottom
        // if it is above. This comes after that.
        SwingUtilities.invokeLater(() -> {
            JViewport viewport = (JViewport) SwingUtilities.getAncestorOfClass(JViewport.class, pw);
            if (viewport != null && !pw.getBounds().isEmpty())
                pw.scrollRectToVisible(new Rectangle(0, 0, pw.getWidth(),
                        Math.min(pw.getHeight(), viewport.getExtentSize().height)));
        });
    }

    protected void loadSignature(File file) {
        this.signatureKeyFileName.setText(file == null ? "" : file.getName());
        this.signatureKeyFile = file;
        Preferences pref = Preferences.getInstance();
        if (file != null) {
            String parent = file.getParent();
            if (parent != null)
                pref.set(Preferences.USER_PREF_LAST_SIG_DIR, parent);
            pref.set(Preferences.USER_PREF_SIG_FILE, file.toString());
        } else {
            pref.remove(Preferences.USER_PREF_SIG_FILE);
            pref.set(Preferences.USER_PREF_SIG_ENABLED, false);
            this.sign.setSelected(false);
        }
    }

    protected void appendPdf(File file, MergeOptions mo) {
        if (documentProxy == null)
            selectPdf(file);
        else {
            String parent = file.getParent();
            if (parent != null)
                Preferences.getInstance().set(Preferences.USER_PREF_LAST_PDF_DIR, parent);

            final String fileName = file.getName();
            Toast toast = toaster.toast(I18n.t("toast.appending"), escapeHtml(fileName));
            long start = System.currentTimeMillis();
            load(file.toPath(), mo, document -> {
                if (toast != null)
                    toast.setMessage(String.format(I18n.t("toast.appended"),
                            System.currentTimeMillis() - start,
                            escapeHtml(fileName)));
            });
        }
    }

    private boolean busy;

    private final MouseAdapter busyMouseAdapter = new MouseAdapter() {
    };

    private final KeyAdapter busyKeyAdapter = new KeyAdapter() {
    };

    /**
     * The windows that are blocked while busy.
     */
    private final List<Window> busyWindows = new ArrayList<>();

    public void setBusy(boolean busy) {
        if (this.busy != busy) {
            Log.info("setBusy(%s)", busy);
            this.busy = busy;
            if (busy) {
                // The main window and the windows it owns (e.g. the invoice window).
                List<Window> windows = new ArrayList<>();
                windows.add(frame);
                windows.addAll(List.of(frame.getOwnedWindows()));
                for (Window w : windows) {
                    if (!w.isShowing() || !(w instanceof RootPaneContainer rpc))
                        continue;
                    w.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
                    Component glassPane = rpc.getGlassPane();
                    glassPane.setVisible(true);
                    glassPane.addMouseListener(busyMouseAdapter);
                    glassPane.addKeyListener(busyKeyAdapter);
                    busyWindows.add(w);
                }
                frame.getGlassPane().requestFocusInWindow();
            } else {
                for (Window w : busyWindows) {
                    w.setCursor(Cursor.getPredefinedCursor(Cursor.DEFAULT_CURSOR));
                    Component glassPane = ((RootPaneContainer) w).getGlassPane();
                    glassPane.setVisible(false);
                    glassPane.removeMouseListener(busyMouseAdapter);
                    glassPane.removeKeyListener(busyKeyAdapter);
                }
                busyWindows.clear();
            }
        }
    }

    /**
     * Runs the code on the event dispatch thread: directly if already there, otherwise later.
     */
    private static void runOnDispatch(Runnable r) {
        if (SwingUtilities.isEventDispatchThread())
            r.run();
        else
            SwingUtilities.invokeLater(r);
    }

    public void runInBusy(final Runnable r) {
        setBusy(true);
        new SwingWorker<>() {
            @Override
            protected Object doInBackground() {
                r.run();
                return null;
            }

            @Override
            protected void done() {
                setBusy(false);
                try {
                    get();
                } catch (Exception e) {
                    unexpectedError(e.getCause() == null ? e : e.getCause());
                }
            }
        }.execute();
    }

    /**
     * Select a pdf file for preview and processing.
     */
    protected void selectPdf(File selectedFile) {
        selectPdf(selectedFile, true);
    }

    /**
     * Select a pdf file for preview and processing.
     *
     * @param rememberDirectory True to store the directory of the file as the one to start in next time.
     */
    protected void selectPdf(File selectedFile, boolean rememberDirectory) {
        keptBy = null;
        if (selectedFile != null) {
            selectedFile = selectedFile.getAbsoluteFile();
            // Not files in the temporary folder: they are gone soon, e.g. a document carried from another window.
            if (!selectedFile.toPath().startsWith(Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath()))
                Preferences.getInstance().addRecentFile(selectedFile.getPath());
            keptBy = Business.keeping(selectedFile.toPath());
            String parent = selectedFile.getParent();
            // Not the folder of a business: the next "Save As…" would start there.
            if (parent != null && rememberDirectory && keptBy == null)
                Preferences.getInstance().set(Preferences.USER_PREF_LAST_PDF_DIR, parent);
        }
        // The first document opens the last tab, without a document the pages or the start page have the room.
        if (selectedFile == null) {
            if (documentProxy != null)
                runOnDispatch(this::hideTabs);
        } else if (documentProxy == null) {
            runOnDispatch(this::showLastTab);
        }
        if (documentProxy != null) {
            documentProxy.close();
        }
        documentProxy = null;
        if (inspector != null && inspector.isDisplayable())
            inspector.setProxy(null);
        setDocumentName(selectedFile == null ? null : selectedFile.getName());
        if (keptBy != null) {
            boolean issued = selectedFile.toPath().startsWith(keptBy.invoicesFolder());
            // Changes are possible, but only as a new document: the stored one stays as it is.
            if (issued)
                filingBusiness = keptBy;
            String text = I18n.t(issued ? "keptBy.issued" : "keptBy.received", keptBy.name());
            // Later: a new window shows toasts only when it is complete.
            SwingUtilities.invokeLater(() -> toaster.toast(ToastType.INFO, 15000, text));
        }
        pages.clear();
        ((java.awt.CardLayout) pagesCards.getLayout()).show(pagesCards, selectedFile == null ? CARD_START : CARD_PAGES);
        // The errors belong to the old document.
        documentErrors.forEach(toaster::close);
        documentErrors.clear();
        signaturesPanel.showNothing();
        signaturesFile = null;
        ownFiles.clear();
        if (selectedFile != null)
            // First: a change that comes after this is noticed.
            remember(selectedFile.toPath());
        loadedPermissions.setText(" ");

        if (selectedFile != null) {
            final File openedFile = selectedFile;
            documentProxy = new DocumentProxy(renderQueue);
            if (inspector != null && inspector.isDisplayable())
                inspector.setProxy(documentProxy);
            initialLoad = true;
            hadInvoice = false;
            documentProxy.invoiceStandardCheck = this::checkInvoiceStandard;
            documentProxy.pdfaFixListener = changes -> runOnDispatch(() -> notifyPdfaFixes(changes));
            final DocumentProxy proxy = documentProxy;
            // A closed document may still report: only the current one is shown.
            proxy.modifiedListener = () -> runOnDispatch(() -> {
                if (proxy == documentProxy)
                    updateTitle();
            });
            documentProxy.riskListener = (fileName, risks) -> runOnDispatch(() -> {
                StringBuilder list = new StringBuilder();
                risks.forEach(r -> list.append("&bull; ").append(r).append("<br>"));
                toaster.toast(ToastType.WARNING, 15000,
                        I18n.t("toast.risks"), escapeHtml(fileName), list);
            });
            documentProxy.appendCheck = doc -> {
                if (!pdfaMode || PdfStandard.pdfaPart(doc) > 0)
                    return null;
                runOnDispatch(() -> documentError(I18n.t("toast.notAppended")));
                return I18n.t("ui.notAppended");
            };
            final java.util.function.Function<PDDocument, String> pdfaCheck = documentProxy.appendCheck;
            documentProxy.appendCheck = doc -> {
                String refused = pdfaCheck.apply(doc);
                if (refused != null || !EInvoice.hasInvoice(doc))
                    return refused;
                refused = checkInvoiceStandard();
                if (refused != null) {
                    // Declined by the user (no error) or the question failed.
                    final String reason = refused;
                    runOnDispatch(() -> toaster.toast(ToastType.WARNING, 10000, I18n.t("toast.notAppendedReason"),
                            escapeHtml(reason)));
                }
                return refused;
            };
            documentProxy.addDocumentConsumer(new DocumentProxy.DocumentConsumer() {

                @Override
                public void documentLoaded(PDDocument document) {
                    // This method is called each time some file wasloaded.
                    // "document" is always the main effective document.

                    renderAllToImageButton.setEnabled(true);
                    rotateAllClockwiseButton.setEnabled(document.getNumberOfPages() > 0);
                    saveButton.setEnabled(true);
                    browseAppendButton.setEnabled(true);
                    standardButton.setEnabled(true);
                    // May be called from background tasks (e.g. attaching an invoice).
                    final boolean hasInvoice = EInvoice.hasInvoice(document);
                    // The permissions the file was stored with, also if it was opened with the owner password;
                    // null if it isn't encrypted. Only used for the file as loaded, see below.
                    final AccessPermission filePermissions = document.isEncrypted() && document.getEncryption() != null
                            ? new AccessPermission(document.getEncryption().getPermissions()) : null;
                    runOnDispatch(() -> {
                        final boolean loaded = initialLoad;
                        initialLoad = false;
                        hadInvoice = hasInvoice;
                        if (loaded) {
                            checkSignatures(proxy, openedFile);
                            showFilePermissions(filePermissions);
                        }
                        invoiceActions.documentChanged(documentProxy, loaded);
                        updateStoreButton();
                        updatePdfAState();
                        updateAttachments();
                    });

                    initDocumentInformation();
                }

                @Override
                public void failed(String error) {
                    if (documentProxy == null)
                        // Force initialisation for case where loading the main file failed.
                        selectPdf(null);
                    runOnDispatch(() -> {
                        // The main document is not loading any more.
                        toaster.close(loadingToast[0]);
                        loadingToast[0] = null;
                        documentError(String.format(I18n.t("toast.loadFailed"), escapeHtmlKeepLines(error)));
                    });
                }
            });
            pages.setDocument(documentProxy);
            try {
                final String fileName = selectedFile.getName();
                Toast toast = toaster.toast(I18n.t("toast.loading"), escapeHtml(fileName));
                loadingToast[0] = toast;
                long start = System.currentTimeMillis();
                load(selectedFile.toPath(), new MergeOptions(), document -> {
                    loadingToast[0] = null;
                    if (toast != null)
                        toast.setMessage(String.format(I18n.t("toast.loaded"),
                                System.currentTimeMillis() - start, escapeHtml(fileName)));
                });
            } catch (Exception e) {
                toaster.close(loadingToast[0]);
                loadingToast[0] = null;
                selectPdf(null);
                // After the reset above, which closes the errors of the old document.
                documentError(String.format(I18n.t("toast.loadFailed"),
                        escapeHtmlKeepLines(Errors.reason(e))));
            }
        } else {
            initDocumentInformation();

            standardButton.setEnabled(false);
            pdfaMode = false;
            renderAllToImageButton.setEnabled(false);
            rotateAllClockwiseButton.setEnabled(false);
            saveButton.setEnabled(false);
            storeButton.setEnabled(false);
            splitDocument.setEnabled(false);
            browseAppendButton.setEnabled(false);
            runOnDispatch(() -> {
                invoiceActions.documentChanged(documentProxy, true);
                updateAttachments();
            });
        }
    }

    /**
     * The menu item that switches the own colors of the tabs on or off, in the Toolbox and the Invoice Manager, see
     * {@link ColorTabs#color}.
     */
    public static JMenuItem createColoredTabsItem() {
        JPrefCheckBoxMenuItem item = new JPrefCheckBoxMenuItem(I18n.t("menu.coloredTabs"),
                Preferences.USER_PREF_COLORED_TABS, Preferences.USER_PREF_COLORED_TABS_DEFAULT);
        item.setToolTipText(I18n.t("menu.coloredTabs.tip"));
        return item;
    }

    /**
     * Marks the tab Invoice if the document has an invoice that is no valid e-invoice: it failed the check, or the
     * document is not PDF/A-3.
     */
    void setInvoiceProblem(boolean problem) {
        if (sideTabs == null)
            return;
        Color red = UIManager.getColor("Component.error.focusedBorderColor");
        sideTabs.setBadge(TAB_INVOICE, problem ? "!" : null, red == null ? Color.RED : red);
        sideTabs.setToolTip(TAB_INVOICE, problem ? I18n.t("ui.tab.invoice.problem") : null);
    }

    /**
     * Reads the attachments of the document in the background and shows them in their tab; the tab shows how many
     * there are. Called on the event dispatch thread each time the document was loaded or changed.
     */
    void updateAttachments() {
        if (attachmentsPanel == null)
            return;
        final int generation = ++attachmentsGeneration;
        final DocumentProxy proxy = documentProxy;
        final PDDocument document = proxy == null ? null : proxy.getDocument();
        if (document == null) {
            attachmentsPanel.setAttachments(null, List.of());
            sideTabs.setBadge(TAB_ATTACHMENTS, null);
            return;
        }
        new SwingWorker<List<Attachments.Attachment>, Void>() {
            @Override
            protected List<Attachments.Attachment> doInBackground() throws Exception {
                synchronized (proxy.getDocumentLock()) {
                    return Attachments.list(proxy.getDocument());
                }
            }

            @Override
            protected void done() {
                if (generation != attachmentsGeneration)
                    return;
                List<Attachments.Attachment> list;
                try {
                    list = get();
                } catch (Exception e) {
                    Log.error("Failed to read the attachments: %s", e.getMessage());
                    attachmentsPanel.showError(proxy, Errors.reason(e));
                    Color red = UIManager.getColor("Component.error.focusedBorderColor");
                    sideTabs.setBadge(TAB_ATTACHMENTS, "!", red == null ? Color.RED : red);
                    return;
                }
                attachmentsPanel.setAttachments(proxy, list);
                sideTabs.setBadge(TAB_ATTACHMENTS, list.isEmpty() ? null : String.valueOf(list.size()));
            }
        }.execute();
    }

    /**
     * Writes the document information from the UI fields. The XMP metadata is kept and updated,
     * removing it would break PDF/A documents and e-invoices.
     */
    protected void setDocumentInformation(PDDocument pdDocument) {
        DocumentInformation.apply(pdDocument, new DocumentInformation.Values(
                title.getText(), author.getText(), subject.getText(), keywords.getText(),
                creator.getText(), producer.getText()));
    }

    /**
     * Saves the XMP metadata of the document to a file.
     */
    protected void doExportXmp() {
        final PDDocument document = documentProxy == null ? null : documentProxy.getDocument();
        if (document == null)
            return;
        try {
            byte[] xmp = DocumentInformation.extractXmp(document).orElse(null);
            if (xmp == null) {
                toaster.toast(ToastType.ERROR, 5000, I18n.t("toast.noXmp"));
                return;
            }
            JFileChooser chooser = new JFileChooser();
            String lastDir = getPref(Preferences.USER_PREF_LAST_PDF_DIR, null);
            if (lastDir != null)
                chooser.setCurrentDirectory(new File(lastDir));
            chooser.setDialogTitle(I18n.t("chooser.saveXmp"));
            chooser.setFileSelectionMode(JFileChooser.FILES_ONLY);
            chooser.setMultiSelectionEnabled(false);
            chooser.setFileFilter(new FileNameExtensionFilter(I18n.t("filter.xmp"), "xmp", "xml"));
            chooser.setSelectedFile(new File(chooser.getCurrentDirectory(), "metadata.xmp"));
            if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION)
                return;
            File file = chooser.getSelectedFile();
            if (!file.getName().contains("."))
                file = new File(file.getParentFile(), file.getName() + ".xmp");
            if (file.exists() && !askOverwrite(this, file.toPath()))
                return;
            SafeFile.write(file.toPath(), os -> os.write(xmp));
            toaster.toast(ToastType.SUCCESS, 5000, I18n.t("toast.xmpStored"), escapeHtml(file.getName()));
        } catch (Exception e) {
            Log.exception(e);
            toaster.toast(ToastType.ERROR, 20000, I18n.t("toast.xmpFailed"),
                    escapeHtmlKeepLines(Errors.reason(e)));
        }
    }

    protected void initDocumentInformation() {

        final boolean useDoc = useDocumentInformation.isSelected();
        final PDDocument document = documentProxy == null ? null : documentProxy.getDocument();
        final boolean hasXmp = document != null && document.getDocumentCatalog().getMetadata() != null;
        runOnDispatch(() -> exportXmp.setEnabled(hasXmp));
        if (document != null) {
            runOnDispatch(this::updatePageCounter);
            final String standard = PdfStandard.describe(document);
            SwingUtilities.invokeLater(() -> pdfStandard.setText(standard));

            if (useDoc) {
                PDDocumentInformation info = document.getDocumentInformation();

                String a = info.getTitle();
                title.setText(a == null ? "" : a);
                a = info.getAuthor();
                author.setText(a == null ? "" : a);
                a = info.getCreator();
                creator.setText(a == null ? "" : a);
                a = info.getProducer();
                producer.setText(a == null ? "" : a);
                a = info.getSubject();
                subject.setText(a == null ? "" : a);
                a = info.getKeywords();
                keywords.setText(a == null ? "" : a);
            }
        } else {
            runOnDispatch(this::updatePageCounter);
            pdfStandard.setText("");
            if (useDoc) {
                title.setText("");
                author.setText("");
                creator.setText("");
                producer.setText("");
                subject.setText("");
                keywords.setText("");
            }
        }
        if (title.isEditable() == useDoc) {
            title.setEditable(!useDoc);
            author.setEditable(!useDoc);
            creator.setEditable(!useDoc);
            producer.setEditable(!useDoc);
            subject.setEditable(!useDoc);
            keywords.setEditable(!useDoc);
        }

    }


    /**
     * @return True if the document declares PDF/A: everything that would violate it is disabled.
     */
    protected boolean pdfaMode() {
        return pdfaMode;
    }

    /**
     * Enables or disables everything that would violate PDF/A, depending on the PDF/A level the document declares.<br>
     * Nothing is repaired automatically. A document that declares PDF/A is validated, the user is asked to repair
     * it if that finds problems, see {@link #reportPdfaViolations}. Conversions are done by the user, see
     * {@link #doChangeStandard}; an invoice is repaired in the tab Invoice, see {@link InvoiceActions#doRepair}.
     */
    protected void updatePdfAState() {
        boolean hasDocument = documentProxy != null && documentProxy.getDocument() != null;
        if (hasDocument && PdfStandard.pdfaPart(documentProxy.getDocument()) > 0) {
            // The result of a switch is shown together with its changes, see doChangeStandard.
            if (!switchingStandard)
                reportPdfaViolations();
        }
        pdfaMode = hasDocument && PdfStandard.pdfaPart(documentProxy.getDocument()) > 0;
        // Compressed object streams are not allowed by every standard: off and not selectable then.
        PdfStandardProfile declared = hasDocument ? PdfStandard.profile(documentProxy.getDocument()) : null;
        final boolean compressionAllowed = declared == null || declared.allowsCompression();
        if (!compressionAllowed && compression.isSelected()) {
            compression.setSelected(false);
            toaster.toast(ToastType.INFO, 10000, I18n.t("toast.compressionOff", declared));
        }
        compression.setEnabled(compressionAllowed);
        compression.setToolTipText(compressionAllowed ? I18n.t("ui.compression.tip") : I18n.t("toast.compressionOff", declared));
        final boolean pdfa = pdfaMode;
        final String notAllowed = I18n.t("ui.pdfaNotAllowed");

        ownerPasswordField.setEnabled(!pdfa);
        userPasswordField.setEnabled(!pdfa);
        generateOwner.setEnabled(!pdfa);
        for (JRadioButtonMenuItem item : new JRadioButtonMenuItem[]{encryptionKeyLength40, encryptionKeyLength128, encryptionKeyLength256})
            item.setEnabled(!pdfa);
        ownerPasswordField.setToolTipText(pdfa ? notAllowed : null);
        userPasswordField.setToolTipText(pdfa ? notAllowed : null);

        // Splitting is possible for PDF/A too, but the parts are not PDF/A: it warns, see doSplit.
        splitDocument.setEnabled(hasDocument);
        splitDocument.setToolTipText(pdfa ? I18n.t("ui.split.pdfaWarning") : null);

        updatePermissions();
    }

    /**
     * Opens the dialog to change the PDF/A level of the document and converts it.
     */
    protected void doChangeStandard() {
        doChangeStandard(null);
    }

    /**
     * Opens the dialog to change the PDF standard of the document and converts it.
     *
     * @param preselected The level that is selected when the dialog opens, null for the current one.
     */
    protected void doChangeStandard(PdfStandardProfile preselected) {
        final DocumentProxy proxy = documentProxy;
        if (proxy == null || proxy.getDocument() == null)
            return;
        final byte[] bytes;
        try {
            bytes = proxy.getBytes();
        } catch (IOException e) {
            Log.exception(e);
            toaster.toast(ToastType.ERROR, 10000, I18n.t("toast.readFailed"), escapeHtmlKeepLines(Errors.reason(e)));
            return;
        }
        StandardDialog.Choice choice = StandardDialog.showDialog(this, bytes, PdfStandard.profile(proxy.getDocument()),
                proxy.getDocument().getVersion(), preselected);
        if (choice == null)
            return;
        reportedResult = ValidationResult.conform();
        // The document is announced as changed: that must not start a second check.
        switchingStandard = true;
        runInBusy(() -> {
            try {
                var changes = proxy.convertToStandard(choice.profile(), choice.version());
                final int generation = proxy.getContentGeneration();
                // Wait for veraPDF, the result is shown together with the changes.
                ValidationResult verification = ValidationResult.notDeclared();
                if (choice.profile() != null && choice.profile().verifiable()) {
                    try {
                        verification = proxy.validatePdfa();
                    } catch (Exception e) {
                        Log.error("PDF/A validation failed: %s", e.getMessage());
                        verification = ValidationResult.failed(Errors.reason(e));
                    }
                }
                final ValidationResult result = verification;
                runOnDispatch(() -> {
                    reportedProxy = proxy;
                    reportedResult = result;
                    checkedProxy = proxy;
                    checkedGeneration = generation;
                    showSwitchResult(choice.profile(), changes, result);
                });
            } catch (Exception e) {
                Log.error("PDF standard: %s", e.getMessage());
                runOnDispatch(() -> toaster.toast(ToastType.ERROR, 20000,
                        I18n.t("toast.notPossible"), escapeHtmlKeepLines(Errors.reason(e))));
            } finally {
                // After the update the announcement caused.
                runOnDispatch(() -> switchingStandard = false);
            }
        });
    }

    /**
     * Shows what switching the standard changed and the result of the veraPDF check.
     */
    private void showSwitchResult(PdfStandardProfile target, java.util.Map<String, Integer> changes,
                                  ValidationResult verification) {
        if (GraphicsEnvironment.isHeadless())
            return;
        // Copy: the fixer of veraPDF adds its changes while the dialog is open.
        final java.util.Map<String, Integer> shown = new java.util.LinkedHashMap<>(changes);
        final JLabel changesLabel = new JLabel(switchChangesHtml(target, shown));
        JPanel content = new JPanel(new BorderLayout(0, 10));
        content.add(changesLabel, BorderLayout.NORTH);
        VerificationResultPanel result = null;
        if (target != null && target.verifiable()) {
            result = new VerificationResultPanel();
            result.setResult(verification);
            content.add(result, BorderLayout.CENTER);
            // Only offered if the verification found violations.
            if (verification.getState() == ValidationResult.State.NOT_CONFORM)
                content.add(createVeraPdfFixerRow(result, actions -> {
                    actions.forEach(a -> shown.merge(a, 1, Integer::sum));
                    changesLabel.setText(switchChangesHtml(target, shown));
                }), BorderLayout.SOUTH);
        } else if (target != null) {
            content.add(new HtmlLabel("<html><i>" + escapeHtml(target.notVerifiableReason()) + "</i></html>"),
                    BorderLayout.CENTER);
        }
        final String close = I18n.t("common.close");
        if (result != null) {
            // The result panel shows the verdict with its icon. Copy sits in the button row, it doesn't close the dialog.
            JOptionPane.showOptionDialog(this, content, I18n.t("ui.standard.title"), JOptionPane.DEFAULT_OPTION,
                    JOptionPane.PLAIN_MESSAGE, null, new Object[]{result.createCopyButton(), close}, close);
        } else {
            JOptionPane.showMessageDialog(this, content, I18n.t("ui.standard.title"), JOptionPane.INFORMATION_MESSAGE);
        }
    }

    /**
     * The text above the verification result of the switch: the headline and the changes.
     */
    private static String switchChangesHtml(PdfStandardProfile target, java.util.Map<String, Integer> changes) {
        StringBuilder html = new StringBuilder("<html><b>")
                .append(target == null ? I18n.t("ui.switch.removed") : I18n.t("ui.switch.switched", target)).append("</b><br><br>");
        if (changes.isEmpty()) {
            html.append(I18n.t("ui.switch.noChanges"));
        } else {
            html.append(I18n.t("ui.switch.changes"));
            changes.forEach((what, times) -> html.append("&bull; ").append(escapeHtml(what))
                    .append(times > 1 ? " (" + times + "x)" : "").append("<br>"));
        }
        return html.append("</html>").toString();
    }

    /**
     * Creates the row with the button that repairs the document ({@link PdfStandard#repairPdfa}) and verifies again. The result panel shows the
     * new verification.
     *
     * @param onActions Called with the lines for the list of changes: what the fixer did, also if it could not
     *                  repair the document or failed.
     */
    JPanel createVeraPdfFixerRow(VerificationResultPanel result,
                                 java.util.function.Consumer<java.util.List<String>> onActions) {
        final DocumentProxy proxy = documentProxy;
        JButton run = new JButton(I18n.t("ui.fixer.run"));
        run.setToolTipText(I18n.t("ui.fixer.run.tip"));
        run.addActionListener(e -> {
            // Switching the standard needs the consent of the user.
            boolean upgrade = false;
            if (proxy.pdfaUpgradeOffered()) {
                Object[] options = {I18n.t("ui.upgrade.yes"), I18n.t("ui.upgrade.no"), I18n.t("common.cancel")};
                int answer = JOptionPane.showOptionDialog(run, I18n.t("ui.upgrade.question",
                                PdfStandard.pdfaLabel(proxy.getDocument())), I18n.t("common.pdfa"),
                        JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[0]);
                if (answer != 0 && answer != 1)
                    return;
                upgrade = answer == 0;
            }
            final boolean switchStandard = upgrade;
            run.setEnabled(false);
            run.setText(I18n.t("ui.fixer.running"));
            new SwingWorker<Object[], Void>() {
                @Override
                protected Object[] doInBackground() throws Exception {
                    var changes = proxy.fixPdfa(switchStandard);
                    final int generation = proxy.getContentGeneration();
                    ValidationResult verification;
                    try {
                        verification = proxy.validatePdfa();
                    } catch (Exception ex) {
                        verification = ValidationResult.failed(Errors.reason(ex));
                    }
                    return new Object[]{changes, verification, generation};
                }

                @Override
                protected void done() {
                    java.util.List<String> actions = new java.util.ArrayList<>();
                    try {
                        @SuppressWarnings("unchecked")
                        var changes = (java.util.Map<String, Integer>) get()[0];
                        ValidationResult verification = (ValidationResult) get()[1];
                        result.setResult(verification);
                        reportedProxy = proxy;
                        reportedResult = verification;
                        checkedProxy = proxy;
                        checkedGeneration = (Integer) get()[2];
                        changes.forEach((what, times) -> actions.add(what + (times > 1 ? " (" + times + "x)" : "")));
                        if (changes.isEmpty())
                            actions.add(I18n.t("ui.fixer.nothing"));
                    } catch (Exception ex) {
                        Log.error("PDF/A repair failed: %s", ex.getMessage());
                        actions.add(I18n.t("ui.fixer.failed", Errors.reason(ex)));
                    }
                    onActions.accept(actions);
                    run.setText(I18n.t("ui.fixer.run"));
                    run.setEnabled(true);
                    // Nothing left to repair: the button is no longer offered.
                    if (result.getResult() == null || result.getResult().getState() != ValidationResult.State.NOT_CONFORM)
                        run.getParent().setVisible(false);
                    // The dialog may need more room for the new result and the list.
                    Window window = SwingUtilities.getWindowAncestor(run);
                    if (window != null)
                        window.pack();
                }
            }.execute();
        });
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        row.add(run);
        return row;
    }

    /**
     * The kinds of unexpected errors that were shown, see {@link #unexpectedError}.
     */
    private static final java.util.Set<String> unexpectedErrors = java.util.Collections.synchronizedSet(new java.util.HashSet<>());

    /**
     * From now on errors nobody catches are shown to the user, in any thread: without that a click would do nothing and
     * nobody would know why. Called when the user interface starts.
     */
    public static void showUnexpectedErrors() {
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> unexpectedError(error));
    }

    /**
     * Shows an error nobody expected, with the details for a report. What the user does is told each time, what the
     * program does by itself (painting, timers) only once: it would come again and again.
     */
    public static void unexpectedError(Throwable error) {
        error.printStackTrace();
        boolean byUser = SwingUtilities.isEventDispatchThread()
                && EventQueue.getCurrentEvent() instanceof java.awt.event.InputEvent;
        StackTraceElement[] trace = error.getStackTrace();
        if (!unexpectedErrors.add(error.getClass().getName() + (trace.length == 0 ? "" : trace[0])) && !byUser)
            return;
        java.io.StringWriter details = new java.io.StringWriter();
        error.printStackTrace(new java.io.PrintWriter(details, true));
        SwingUtilities.invokeLater(() -> {
            JTextArea text = new JTextArea(details.toString(), 8, 60);
            text.setEditable(false);
            text.setCaretPosition(0);
            JOptionPane.showMessageDialog(KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow(),
                    new Object[]{I18n.t("error.unexpected", Errors.reason(error)), new JScrollPane(text)},
                    I18n.t("error.unexpected.title"), JOptionPane.ERROR_MESSAGE);
        });
    }

    /**
     * A plain text for HTML (labels, tooltips, toasts): {@code &}, {@code <}, {@code >} and {@code "} as entities,
     * so the text shows as it is and can't add tags, also inside an attribute value. Null gives an empty text.
     */
    public static String escapeHtml(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;");
    }

    /**
     * Like {@link #escapeHtml(String)}, and the line breaks of the text become {@code <br>}.
     */
    public static String escapeHtmlKeepLines(String s) {
        return escapeHtml(s).replace("\n", "<br>");
    }

    /**
     * Shows an error of the current document. It stays until the user closes it or a new document is loaded.
     */
    private void documentError(String html) {
        Toast t = toaster.toast(ToastType.ERROR, Toaster.UNTIL_CLOSED, html);
        if (t != null)
            documentErrors.add(t);
    }

    /**
     * Result of the PDF/A check: the violations and what a repair would change.
     */
    private record PdfaCheck(ValidationResult result, java.util.Map<String, Integer> repairs) {
    }

    /**
     * Starts a PDF/A check if the document changed (or another one was loaded) while the last check ran:
     * the announcements of these changes found the check running and were dropped.
     */
    private void checkPdfaAgainIfChanged() {
        final DocumentProxy proxy = documentProxy;
        if (proxy == null || proxy.getDocument() == null || switchingStandard)
            return;
        if (proxy == checkedProxy && proxy.getContentGeneration() == checkedGeneration)
            return;
        if (PdfStandard.pdfaPart(proxy.getDocument()) > 0)
            reportPdfaViolations();
    }

    /**
     * Checks the document with veraPDF in the background. If it finds violations and a repair would change
     * something, the user is asked to repair the document. Otherwise the violations are shown.
     */
    private void reportPdfaViolations() {
        final DocumentProxy proxy = documentProxy;
        if (proxy == null)
            return;
        final int generation = proxy.getContentGeneration();
        // Already checked: nothing changed that matters for the standard (e.g. only pages were rotated).
        if (proxy == checkedProxy && generation == checkedGeneration)
            return;
        // The document is announced as loaded many times: check one at a time.
        // A change during the check is checked when it is done, see checkPdfaAgainIfChanged.
        if (!pdfaChecking.compareAndSet(false, true))
            return;
        checkedProxy = proxy;
        checkedGeneration = generation;
        new SwingWorker<PdfaCheck, Void>() {
            @Override
            protected PdfaCheck doInBackground() throws Exception {
                ValidationResult result = proxy.validatePdfa();
                java.util.Map<String, Integer> repairs = java.util.Map.of();
                if (result.getState() == ValidationResult.State.NOT_CONFORM) {
                    try {
                        repairs = proxy.previewPdfaRepair();
                    } catch (Exception e) {
                        // E.g. a font that can't be embedded: the violations are shown without repair.
                        Log.error("PDF/A: no repair possible: %s", e.getMessage());
                    }
                }
                return new PdfaCheck(result, repairs);
            }

            @Override
            protected void done() {
                pdfaChecking.set(false);
                try {
                    showCheck();
                } finally {
                    checkPdfaAgainIfChanged();
                }
            }

            private void showCheck() {
                try {
                    PdfaCheck check = get();
                    if (check.result().getState() != ValidationResult.State.NOT_CONFORM) {
                        Log.info("PDF/A: veraPDF: %s", check.result().getState());
                        reportedResult = ValidationResult.conform();
                        return;
                    }
                    if (proxy == reportedProxy && check.result().equals(reportedResult))
                        // Already shown (or declined).
                        return;
                    reportedProxy = proxy;
                    reportedResult = check.result();
                    check.result().toLines().forEach(v -> Log.error("PDF/A: %s", v));
                    if (proxy != documentProxy || GraphicsEnvironment.isHeadless())
                        // The violations are logged.
                        return;
                    VerificationResultPanel result = new VerificationResultPanel();
                    result.setResult(check.result());
                    final String close = I18n.t("common.close");
                    // The result panel shows the verdict with its icon. Copy sits in the button row, it doesn't close the dialog.
                    final Object[] options = {result.createCopyButton(), close};
                    if (check.repairs().isEmpty()) {
                        JOptionPane.showOptionDialog(UI.this, result, I18n.t("ui.notConform"), JOptionPane.DEFAULT_OPTION,
                                JOptionPane.PLAIN_MESSAGE, null, options, close);
                        return;
                    }
                    StringBuilder changes = new StringBuilder(I18n.t("ui.repair.wouldChange"));
                    check.repairs().forEach((what, times) ->
                            changes.append("&bull; ").append(escapeHtml(what)).append(" (").append(times).append("x)<br>"));
                    changes.append("</html>");
                    final JLabel changesLabel = new JLabel(changes.toString());
                    JPanel message = new JPanel(new BorderLayout(0, 8));
                    message.add(result, BorderLayout.CENTER);
                    JPanel south = new JPanel(new BorderLayout(0, 8));
                    south.add(changesLabel, BorderLayout.NORTH);
                    // Like the dialogs of the standard switch and the verification: the repair is a button.
                    south.add(createVeraPdfFixerRow(result, actions -> {
                        StringBuilder done = new StringBuilder("<html>").append(I18n.t("ui.switch.changes"));
                        actions.forEach(a -> done.append("&bull; ").append(escapeHtml(a)).append("<br>"));
                        changesLabel.setText(done.append("</html>").toString());
                    }), BorderLayout.SOUTH);
                    message.add(south, BorderLayout.SOUTH);
                    JOptionPane.showOptionDialog(UI.this, message, I18n.t("common.pdfa"), JOptionPane.DEFAULT_OPTION,
                            JOptionPane.PLAIN_MESSAGE, null, options, close);
                } catch (Exception e) {
                    Log.error("PDF/A validation failed: %s", e.getMessage());
                    // Without a word it would look as if the document conforms. One that was closed doesn't matter.
                    if (proxy == documentProxy && !GraphicsEnvironment.isHeadless())
                        toaster.toast(ToastType.WARNING, 15000, "<html>%s</html>",
                                escapeHtmlKeepLines(I18n.t("verify.failed", Errors.reason(e))));
                }
            }
        }.execute();
    }

    /**
     * Checks before an invoice is added that the document is PDF/A-3, as e-invoices need. Otherwise the user is asked
     * to switch the document. May be called from any thread.
     *
     * @return Null to continue, otherwise the reason to abort the operation.
     */
    private String checkInvoiceStandard() {
        final DocumentProxy proxy = documentProxy;
        PDDocument document = proxy == null ? null : proxy.getDocument();
        if (document == null || PdfStandard.pdfaPart(document) == 3)
            return null;
        final boolean pdf2 = document.getVersion() > 1.7f;
        final String label = PdfStandard.pdfaLabel(document);
        final String message = pdf2 ? I18n.t("ui.invoice.needPdf17", String.format(java.util.Locale.ROOT, "%.1f", document.getVersion()))
                : I18n.t("ui.invoice.needPdfa3", label == null ? I18n.t("ui.invoice.noPdfa") : label);
        final int[] answer = {JOptionPane.NO_OPTION};
        try {
            if (SwingUtilities.isEventDispatchThread())
                answer[0] = JOptionPane.showConfirmDialog(this, message, I18n.t("common.invoice"), JOptionPane.YES_NO_OPTION);
            else
                SwingUtilities.invokeAndWait(() -> answer[0] = JOptionPane.showConfirmDialog(this, message, I18n.t("common.invoice"),
                        JOptionPane.YES_NO_OPTION));
        } catch (Exception e) {
            return I18n.t("ui.aborted", Errors.reason(e));
        }
        if (answer[0] != JOptionPane.YES_OPTION)
            return I18n.t("ui.invoice.abort.notPdfa3");
        try {
            // Without telling the listeners: the invoice operation continues with the document.
            // The conformance letter of the document is kept (a stays a, u stays u).
            proxy.convertToStandardQuietly(PdfStandard.pdfa3Level(document), pdf2 ? Float.valueOf(1.7f) : null);
        } catch (IOException e) {
            return I18n.t("ui.aborted", Errors.reason(e));
        }
        return null;
    }

    /**
     * Tells the user that the document was changed to be PDF/A-3 conform.
     */
    private void notifyPdfaFixes(java.util.Map<String, Integer> changes) {
        StringBuilder list = new StringBuilder();
        changes.forEach((what, times) -> list.append("\u2022 ").append(what).append(" (").append(times).append("x)\n"));
        final String message = I18n.t("ui.pdfaFixes.message", list.toString());
        if (GraphicsEnvironment.isHeadless())
            toaster.toast(ToastType.INFO, 10000, message);
        else
            // Later: this may be called while a document is loading.
            SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(this, message, I18n.t("common.pdfa"),
                    JOptionPane.INFORMATION_MESSAGE));
    }

    /**
     * The help menu of the Toolbox and the Invoice Manager: the manual and the About dialog.
     *
     * @param parent  A component of the window of the menu.
     * @param toaster Shows if the manual can't be opened.
     * @param chapter The anchor of the chapter the manual opens at, null for its start.
     */
    public static JMenu createHelpMenu(Component parent, Toaster toaster, String chapter) {
        JMenu help = new JMenu(I18n.t("common.help"));
        JMenuItem manual = new JMenuItem(I18n.t("menu.manual"));
        manual.setToolTipText(I18n.t("menu.manual.tip"));
        manual.addActionListener(e -> openManual(toaster, chapter));
        help.add(manual);
        help.addSeparator();
        JMenuItem about = new JMenuItem(I18n.t("menu.about", AboutInfo.NAME));
        about.addActionListener(e -> AboutDialog.show(parent));
        help.add(about);
        return help;
    }

    /**
     * Opens the manual (an HTML page beside the jar) in the browser.
     */
    private static void openManual(Toaster toaster, String chapter) {
        java.nio.file.Path page = Manual.find();
        if (page == null) {
            toaster.toast(ToastType.ERROR, 10000, I18n.t("toast.manualMissing"));
            return;
        }
        try {
            Desktop desktop = Desktop.isDesktopSupported() ? Desktop.getDesktop() : null;
            if (desktop != null && desktop.isSupported(Desktop.Action.BROWSE)) {
                desktop.browse(chapter == null ? page.toUri() : URI.create(page.toUri() + "#" + chapter));
            } else {
                toaster.toast(ToastType.INFO, 10000, I18n.t("toast.manualNoViewer"), page);
            }
        } catch (Exception e) {
            toaster.toast(ToastType.ERROR, 10000, I18n.t("toast.manualFailed"), escapeHtmlKeepLines(Errors.reason(e)));
        }
    }

    /**
     * Checks if pages may be converted to images. The images use device RGB colors, which PDF/A
     * allows only with an RGB output intent.
     *
     * @return True if allowed, otherwise the reason is shown.
     */
    protected boolean imagesAllowed() {
        PDDocument document = documentProxy == null ? null : documentProxy.getDocument();
        if (!pdfaMode || document == null || PdfStandard.hasRgbOutputIntent(document))
            return true;
        toaster.toast(ToastType.ERROR, 10000,
                I18n.t("toast.imagesNotPossible"));
        return false;
    }

    /**
     * Shows the permissions of the loaded file in the permission boxes: those it allows, or all if it isn't encrypted.
     * They are where the written file starts; it is only protected if an owner password is entered.
     *
     * @param permissions The permissions of the file, null if it isn't encrypted.
     */
    private void showFilePermissions(AccessPermission permissions) {
        boolean all = permissions == null;
        allowPrinting.setSelected(all || permissions.canPrint());
        allowModification.setSelected(all || permissions.canModify());
        allowExtraction.setSelected(all || permissions.canExtractContent());
        allowFillIn.setSelected(all || permissions.canFillInForm());
        allowAssembly.setSelected(all || permissions.canAssembleDocument());
        allowAnnotations.setSelected(all || permissions.canModifyAnnotations());
        loadedPermissions.setText(I18n.t(all ? "perm.loaded.none" : "perm.loaded.restricted"));
        updatePermissions();
    }

    protected void updatePermissions() {
        boolean rightsPossible = !pdfaMode && !ownerPasswordField.password().trim().isEmpty();
        permissionsHint.setText(rightsPossible ? " " : I18n.t(pdfaMode ? "perm.hint.pdfa" : "perm.hint.password"));
        allowPrinting.setEnabled(rightsPossible);
        allowExtraction.setEnabled(rightsPossible);
        allowModification.setEnabled(rightsPossible);
        allowFillIn.setEnabled(rightsPossible && !allowAnnotations.isSelected());
        allowAssembly.setEnabled(rightsPossible);
        allowAnnotations.setEnabled(rightsPossible);
    }

    public static JFileChooser getImageChooser() {
        if (imageChooser == null) {
            imageChooser = new JFileChooser();
        }
        imageChooser.setFileFilter(imageFilter);
        String lastDir = getPref(Preferences.USER_PREF_LAST_IMAGE_DIR, null);
        if (lastDir != null) {
            imageChooser.setCurrentDirectory(new File(lastDir));
        }
        imageChooser.setMultiSelectionEnabled(false);
        return imageChooser;
    }

    public static JFileChooser getPdfChooser() {
        if (pdfChooser == null) {
            pdfChooser = new JFileChooser();
        }
        pdfChooser.setFileFilter(pdfFilter);
        String lastDir = getPref(Preferences.USER_PREF_LAST_PDF_DIR, null);
        if (lastDir != null) {
            Log.debug("Last PDF Directory '%s'", lastDir);
            pdfChooser.setCurrentDirectory(new File(lastDir));
        }
        return pdfChooser;
    }

    public static JFileChooser getSignatureChooser() {
        if (signatureChooser == null) {
            signatureChooser = new JFileChooser();
        }
        String lastDir = getPref(Preferences.USER_PREF_LAST_SIG_DIR, null);
        if (lastDir != null) {
            Log.debug("Last Signature Directory '%s'", lastDir);
            signatureChooser.setCurrentDirectory(new File(lastDir));
        }
        signatureChooser.setDialogTitle(I18n.t("chooser.signatureFile"));
        signatureChooser.setFileSelectionMode(JFileChooser.FILES_ONLY);
        signatureChooser.setMultiSelectionEnabled(false);
        signatureChooser.setFileFilter(sigFilter);
        signatureChooser.setAccessory(null);
        return signatureChooser;

    }

    public static JFileChooser getSavePdfChooser() {
        if (savePdfChooser == null) {
            savePdfChooser = new JFileChooser();
        }
        String lastDir = getPref(Preferences.USER_PREF_LAST_PDF_DIR, null);
        if (lastDir != null) {
            Log.debug("Last PDF Directory '%s'", lastDir);
            savePdfChooser.setCurrentDirectory(new File(lastDir));
        }
        savePdfChooser.setDialogTitle(I18n.t("chooser.write"));
        savePdfChooser.setFileSelectionMode(JFileChooser.FILES_ONLY);
        savePdfChooser.setMultiSelectionEnabled(false);
        savePdfChooser.setFileFilter(pdfFilter);
        savePdfChooser.setAccessory(null);
        return savePdfChooser;
    }

    PageImageViewer pageImageViewer;
    JDialog imageExtractorDialog;

    protected void showImageExtractor(Page page) {
        if (pageImageViewer == null) {
            pageImageViewer = new PageImageViewer();
            imageExtractorDialog = new JDialog(SwingUtilities.getWindowAncestor(this));

            JPanel main = new JPanel(new BorderLayout(0, 5));
            JPanel buttons = new JPanel(new FlowLayout());
            buttons.add(new JButton(I18n.t("about.close")));

            main.add(BorderLayout.CENTER, pageImageViewer);
            main.add(BorderLayout.SOUTH, buttons);

            imageExtractorDialog.setContentPane(pageImageViewer);
            imageExtractorDialog.setModalityType(Dialog.ModalityType.APPLICATION_MODAL);
            imageExtractorDialog.setDefaultCloseOperation(JDialog.HIDE_ON_CLOSE);
            imageExtractorDialog.pack();
            place(imageExtractorDialog, this);
        }
        try {
            pageImageViewer.setPage(page);
        } catch (IOException e) {
            Log.exception(e);
            JOptionPane.showMessageDialog(this, Errors.reason(e), I18n.t("images.failed"), JOptionPane.ERROR_MESSAGE);
            return;
        }
        imageExtractorDialog.setVisible(true);
    }

    /**
     * Creates the user interface
     *
     * @param files Optional files.
     */
    public static void createUI(List<Path> files) {
        createUI(files, null);
    }

    /**
     * Installs the fonts and the look and feel of the preferences, once for the program: Ardenner and the Invoice Manager call it
     * before they make their window. On the event thread.
     */
    public static void setupLookAndFeel() {
        if (lookAndFeelSet)
            return;
        lookAndFeelSet = true;
        FlatInterFont.installLazy();
        FlatJetBrainsMonoFont.installLazy();
        // Not lazy: registered with Java at once, so the SVG pictures (jSVGIcon asks Java for its fonts) find Roboto.
        FlatRobotoFont.install();
        FlatRobotoMonoFont.installLazy();
        if (SystemInfo.isLinux) {
            JFrame.setDefaultLookAndFeelDecorated(true);
            JDialog.setDefaultLookAndFeelDecorated(true);
        }

        String lafClassName = UI.getPref(Preferences.USER_PREF_LAF, Preferences.DEFAULT_LAF);
        try {
            UIManager.setLookAndFeel(lafClassName);
        } catch (Exception e) {
            System.err.println("Failed to set LAF " + lafClassName);
        }
        UIManager.put("Panel.arc", 8);
        // Message dialogs show the application icon of their window in the title bar, as the other dialogs do.
        UIManager.put("OptionPane.showIcon", true);
    }

    /**
     * Opens files that another start of Ardenner handed over, see {@link InstanceLink}: always in a new window, the first
     * file is opened, the others are appended. Without files the PDF window that was active last comes to the front,
     * or a new one opens if none is. On the event dispatch thread.
     */
    static void openFromOtherStart(List<Path> files) {
        UI last = lastActive != null ? lastActive : openUIs().stream().reduce((a, b) -> b).orElse(null);
        if (!files.isEmpty() || last == null) {
            createWindow(files, null);
            return;
        }
        JFrame frame = last.frame;
        if ((frame.getExtendedState() & Frame.ICONIFIED) != 0)
            frame.setExtendedState(frame.getExtendedState() & ~Frame.ICONIFIED);
        frame.toFront();
        frame.requestFocus();
    }

    /**
     * Opens a PDF in a new PDF window of the program, e.g. an invoice from the Invoice Manager. On the event dispatch thread.
     */
    public static void openWindow(Path file) {
        createWindow(List.of(file), null);
    }

    /**
     * The PDF windows that are open, in the order they were made. On the event dispatch thread.
     */
    static List<UI> openUIs() {
        List<UI> uis = new ArrayList<>();
        for (Window w : Window.getWindows())
            if (w.isDisplayable() && w instanceof JFrame f && f.getContentPane() instanceof UI ui)
                uis.add(ui);
        return uis;
    }

    /**
     * Asks each PDF window and the Invoice Manager about unsaved changes, before the program ends, also about letters
     * that are being written.
     *
     * @return True if the program may end.
     */
    private static boolean confirmExitAll() {
        List<UI> uis = openUIs();
        for (UI ui : uis) {
            // The user sees which document the question is about.
            if ((ui.frame.getExtendedState() & Frame.ICONIFIED) != 0)
                ui.frame.setExtendedState(ui.frame.getExtendedState() & ~Frame.ICONIFIED);
            ui.frame.toFront();
            if (!UnsavedWork.mayCloseOwned(ui.frame) || !ui.confirmExit())
                return false;
        }
        if (!com.bw.ardenner.invoicemanager.InvoiceManagerApp.mayClose())
            return false;
        for (UI ui : uis)
            ui.saveWindowState();
        return true;
    }

    /**
     * Shows the name of the document in the title of the window.
     */
    private void setDocumentName(String name) {
        documentName = name;
        updateTitle();
    }

    /**
     * Shows the name of the document in the title of the window, with a "*" in front while it has changes that are
     * not saved; the {@link #modifiedIndicator} shows them, too.
     */
    private void updateTitle() {
        boolean modified = documentProxy != null && documentProxy.isModified();
        modifiedIndicator.setVisible(modified);
        if (frame != null)
            frame.setTitle(windowTitle(documentName == null || keptBy == null ? documentName
                    : I18n.t("keptBy.title", documentName, keptBy.name()), modified));
    }

    /**
     * Checks the signatures of the opened file in the background and shows the result in {@link #signaturesPanel}.
     * They are checked against the file on disk, so only after it was opened, or with other root certificates while it
     * is unchanged.
     */
    private void checkSignatures(DocumentProxy proxy, File file) {
        signaturesFile = file;
        signaturesFileTime = file.lastModified();
        signaturesFileLength = file.length();
        signaturesPanel.showChecking(I18n.t("signatures.checking"));
        final String password = proxy.openPassword;
        final Business keeping = keptBy;
        new SwingWorker<SignatureCheck.Result, String>() {
            @Override
            protected SignatureCheck.Result doInBackground() throws Exception {
                byte[] bytes = Files.readAllBytes(file.toPath());
                // A file a business keeps is checked as the business wants it, any other one as the program does.
                Trust trust = keeping == null ? Trust.program() : keeping.trust();
                SignatureCheck.RootStore store = SignatureCheck.store(trust.javaRoots());
                EuTrustedLists.Status eu = null;
                if (trust.euTrustedLists()) {
                    // Loaded once per program run, that takes a while.
                    if (EuTrustedLists.loaded() == null)
                        publish(I18n.t("signatures.loadingEu"));
                    eu = EuTrustedLists.get();
                    publish(I18n.t("signatures.checking"));
                }
                // The check reads the bytes, not the document: it doesn't block the window, even if it takes long.
                return SignatureCheck.check(bytes, password, store, trust.own(), eu, trust.onlineRevocation());
            }

            @Override
            protected void process(List<String> texts) {
                if (proxy == documentProxy)
                    signaturesPanel.showChecking(texts.get(texts.size() - 1));
            }

            @Override
            protected void done() {
                if (proxy != documentProxy)
                    return;
                try {
                    signaturesPanel.showResult(get());
                } catch (Exception e) {
                    Log.exception(e);
                    Throwable cause = e.getCause() == null ? e : e.getCause();
                    signaturesPanel.showError(Errors.reason(cause));
                }
            }
        }.execute();
    }

    /**
     * The user changed what is trusted (the root certificates or the own ones): the signatures of the opened file are
     * checked again, if it is unchanged on disk.
     */
    void recheckSignatures() {
        File file = signaturesFile;
        if (file != null && documentProxy != null && file.lastModified() == signaturesFileTime
                && file.length() == signaturesFileLength)
            checkSignatures(documentProxy, file);
    }

    private static String windowTitle(String documentName, boolean modified) {
        return documentName == null ? I18n.t("toolbox.app") + " – " + I18n.t("app.subtitle")
                : (modified ? "*" : "") + documentName + " – " + I18n.t("toolbox.app");
    }

    /**
     * The symbol of the program for the windows, null if it can't be made.
     */
    public static Image applicationIcon() {
        try {
            return new ShapeMultiResolutionImage(SVGConverter.convert(Main.class.getResourceAsStream("/icon.svg")));
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Creates the user interface.
     *
     * @param files Optional files.
     * @param carry Optional document of a user interface that was closed before. Replaces the files.
     */
    public static void createUI(List<Path> files, Carry carry) {
        SwingUtilities.invokeLater(() -> createWindow(files, carry));
    }

    /**
     * A window of an app opens, a PDF window, the Invoice Manager or an XML invoice: the program ends when the last one is
     * closed, see {@link #windowClosed()}. On the event dispatch thread.
     */
    public static void windowOpened() {
        ++openWindows;
    }

    /**
     * A window of an app was closed: the program ends if it was the last one. On the event dispatch thread.
     */
    public static void windowClosed() {
        --openWindows;
        exitIfNoWindow();
    }

    private static void exitIfNoWindow() {
        if (openWindows <= 0)
            System.exit(0);
    }

    /**
     * Makes a PDF window, see {@link #createUI(List, Carry)}. On the event dispatch thread.
     */
    private static void createWindow(List<Path> files, Carry carry) {
        setupLookAndFeel();
        // A new window opens over the one that was active, a bit offset.
        UI previous = lastActive;
        UI ui = new UI();
        windowOpened();

        JFrame frame = new JFrame(windowTitle(null, false));
        ui.frame = frame;
        Image icon = applicationIcon();
        if (icon != null)
            frame.setIconImage(icon);
        // The window closes in confirmExit(), which may ask to save first.
        frame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        frame.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e) {
                if (UnsavedWork.mayCloseOwned(frame) && ui.confirmExit()) {
                    // Only this window: other windows may still be open in the program.
                    ui.shutdown();
                    exitIfNoWindow();
                }
            }

            @Override
            public void windowActivated(java.awt.event.WindowEvent e) {
                lastActive = ui;
            }
        });

        // System quit (e.g. Cmd+Q on macOS, Dock menu) bypasses windowClosing. One handler for all windows.
        if (!quitHandlerSet) {
            quitHandlerSet = true;
            try {
                if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.APP_QUIT_HANDLER))
                    Desktop.getDesktop().setQuitHandler((e, response) -> {
                        if (confirmExitAll())
                            response.performQuit();
                        else
                            response.cancelQuit();
                    });
            } catch (Exception ex) {
                Log.error("Cannot install quit handler: %s", ex.getMessage());
            }
        }

        frame.setJMenuBar(ui.getMenu());
        frame.setContentPane(ui);
        frame.pack();
        // With a document the window opens with the tab, it doesn't slide in afterwards.
        if (!files.isEmpty() || carry != null && carry.pdf() != null)
            ui.showLastTab();
        ui.updateMinimumWindowSize();
        ui.applyWindowState(frame);
        if (carry != null && carry.bounds() != null) {
            // Created anew (e.g. after a change of the language): where it was.
            frame.setBounds(carry.bounds());
            frame.setExtendedState(carry.state());
        } else if (previous != null && previous.frame.isShowing()
                && (frame.getExtendedState() & Frame.MAXIMIZED_BOTH) == 0) {
            cascade(frame, previous.frame);
        }
        frame.setVisible(true);

        if (carry != null && carry.pdf() != null) {
            ui.adopt(carry);
        } else if (!files.isEmpty()) {
            MergeOptions mo = new MergeOptions();
            ui.selectPdf(files.get(0).toFile());
            for (int i = 1; i < files.size(); ++i)
                ui.appendPdf(files.get(i).toFile(), mo);
        }
        // Requests of other starts that came while the program was starting.
        InstanceLink.ready();
    }

}
