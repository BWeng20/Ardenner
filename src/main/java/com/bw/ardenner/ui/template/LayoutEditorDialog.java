package com.bw.ardenner.ui.template;

import com.bw.ardenner.DocumentTypes;
import com.bw.ardenner.Errors;
import com.bw.ardenner.FileState;
import com.bw.ardenner.I18n;
import com.bw.ardenner.Log;
import com.bw.ardenner.PdfStandardProfile;
import com.bw.ardenner.Preferences;
import com.bw.ardenner.fonts.ImportedFont;
import com.bw.ardenner.fonts.ImportedFonts;
import com.bw.ardenner.fonts.PdfFontEmbedder;
import com.bw.ardenner.mailmerge.DataTable;
import com.bw.ardenner.mailmerge.MailMerge;
import com.bw.ardenner.template.BlankTemplate;
import com.bw.ardenner.template.DocumentContent;
import com.bw.ardenner.template.DocumentType;
import com.bw.ardenner.template.TemplateFile;
import com.bw.ardenner.template.LayoutImages;
import com.bw.ardenner.template.PageFit;
import com.bw.ardenner.template.PaperSetup;
import com.bw.ardenner.template.PictureSize;
import com.bw.ardenner.template.Placement;
import com.bw.ardenner.template.Problem;
import com.bw.ardenner.template.SvgImport;
import com.bw.ardenner.template.TemplateEngine;
import com.bw.ardenner.template.model.Crop;
import com.bw.ardenner.template.model.Element;
import com.bw.ardenner.template.model.Label;
import com.bw.ardenner.template.model.DataField;
import com.bw.ardenner.template.model.Layout;
import com.bw.ardenner.template.model.FieldCatalog;
import com.bw.ardenner.template.model.FieldDef;
import com.bw.ardenner.template.model.LayoutImage;
import com.bw.ardenner.template.model.PageSize;
import com.bw.ardenner.template.model.Position;
import com.bw.ardenner.template.model.Rect;
import com.bw.ardenner.template.model.Region;
import com.bw.ardenner.template.model.TableStyle;
import com.bw.ardenner.ui.AreaCanvas;
import com.bw.ardenner.ui.NumberSpinner;
import com.bw.ardenner.ui.HelpDialog;
import com.bw.ardenner.ui.RevealPasswordField;
import com.bw.ardenner.ui.RoundSvgButton;
import com.bw.ardenner.ui.UI;
import com.bw.ardenner.ui.ViewArea;
import com.bw.ardenner.ui.ZoomBar;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.text.JTextComponent;
import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Map;
import java.util.Set;

/**
 * The layout editor: the user places the fields of a kind of document on the pages of a letterhead and saves
 * both as one template file ({@link TemplateFile}). A new template gets its file when it is saved first; the PDF of its
 * letterhead is never changed. What the template is for (see {@link Layout#document}) is chosen when it is made.<br>
 * The page shows the template with a live preview: the engine fills it with a made-up document
 * ({@link DocumentType#sample}). Fixed elements and body regions are rectangles that can be moved and resized; labels and the
 * flowing parts are shown where the preview drew them and can be selected, moved (labels) and deleted.
 */
public final class LayoutEditorDialog extends JDialog {

    /**
     * Resolution of the page image, a big zoom needs a higher one (see {@link #neededDpi()}).
     */
    private static final double DPI = 150;
    /**
     * Resolution of the letterhead in the choice of the paper.
     */
    private static final double PREVIEW_DPI = 50;
    /**
     * Rows of the tables of the sample: few show the first page with all parts, many give following pages.
     */
    private static final int ITEMS_FIRST_PAGE = 3;
    private static final int ITEMS_FOLLOWING_PAGES = 45;

    /**
     * The template file, null until a new template is saved.
     */
    private Path file;
    /**
     * The file as it was opened or saved here last, null as long as there is none.
     */
    private FileState known;
    /**
     * The name a new template is offered to be saved as.
     */
    private final String suggestedName;
    /**
     * The folder a new template is offered to be saved in, e.g. the template folder of a business; null for the
     * folder of the templates.
     */
    private final Path saveFolder;
    /**
     * The pages of the letterhead, see {@link TemplateFile.Template#letterhead()}.
     */
    private final byte[] template;
    /**
     * The letterhead is an empty page: its paper can be chosen freely.
     */
    private final boolean blank;
    /**
     * The password of the template, null for none.
     */
    private String password;
    private final JButton passwordButton = new JButton();
    private final int templatePages;
    private final Layout layout;
    /**
     * Changes the paper of the layout.
     */
    private final PaperSetup setup;
    private boolean dirty;
    private boolean saved;
    /**
     * Tells next to the buttons that the template was saved, until the next change.
     */
    private final JLabel savedNote = new JLabel();

    /**
     * False: page 1 is shown; true: the following pages.
     */
    private boolean next;
    private Locale language = Locale.GERMAN;

    private final LayoutCanvas canvas = new LayoutCanvas() {
        @Override
        protected void guidesChanged() {
            dirty = true;
            savedNote.setText("");
        }
    };
    private final JScrollPane canvasScroll = new JScrollPane(canvas);
    private final Ruler upperRuler = new Ruler(canvas, true);
    private final Ruler leftRuler = new Ruler(canvas, false);
    private final DefaultListModel<Entry> entries = new DefaultListModel<>();
    private final JList<Entry> list = new JList<>(entries);
    private final JPanel properties = new JPanel(new GridBagLayout());
    private final DefaultListModel<Problem> problems = new DefaultListModel<>();
    private final JList<Problem> problemList = new JList<>(problems);
    private final JCheckBox sample = new JCheckBox(I18n.t("layoutEditor.sample"), true);
    private final JSpinner sampleItems = new NumberSpinner(ITEMS_FIRST_PAGE, 1, 500, 1);
    private final JComboBox<String> font = new JComboBox<>();
    private final JComboBox<Object> continuation = new JComboBox<>();
    private final JLabel paperName = new JLabel();
    private final JLabel nextPaperName = new JLabel();
    /**
     * Only shown if the following pages have a paper of their own.
     */
    private final JPanel nextPaperRow = new JPanel(new BorderLayout(8, 0));
    private final JComboBox<Object> foldMarks = new JComboBox<>();
    private final JSpinner foldMarkLength = new NumberSpinner(Layout.MIN_FOLD_MARK, Layout.MIN_FOLD_MARK,
            Layout.MAX_FOLD_MARK, 1.0);
    private final JCheckBox alignValues = new JCheckBox(I18n.t("layoutEditor.alignValues"));
    /**
     * Shows the window of a window envelope on page 1, see {@link LayoutCanvas#setEnvelopeWindow}.
     */
    private final JCheckBox envelope = new JCheckBox(I18n.t("layoutEditor.envelope"));
    private final JComboBox<Layout.Form> envelopeForm = new JComboBox<>(Layout.Form.values());
    private final JToggleButton page1 = new JToggleButton(I18n.t("layoutEditor.page1"), true);
    private final JToggleButton following = new JToggleButton(I18n.t("layoutEditor.following"));
    private final ZoomBar zoomBar = new ZoomBar(canvas, false);

    /**
     * What the canvas shows now, parallel to its areas.
     */
    private final List<Shown> shown = new ArrayList<>();
    /**
     * Where the last preview drew labels and values on the shown page; empty while a new preview is made.
     */
    private List<Placement> placements = List.of();
    /**
     * The sizes of the pictures in the document of the last preview.
     */
    private List<PictureSize> pictures = List.of();
    /**
     * Shows the size of the picture of the selected element, null if no picture is selected.
     */
    private JLabel pictureInfo;
    private Element pictureElement;
    private int generation;
    private final Timer previewTimer = new Timer(250, e -> renderPreview());
    private boolean updating;
    /**
     * Where "Add" puts a new element: on the shown page if a fixed element was selected last, into the body if a part
     * of it or a body region was. See {@link #place}.
     */
    private boolean addToPage;

    /**
     * An entry of the element list: a fixed element, a flowing part or a body region.
     *
     * @param element The element, null for a body region.
     * @param fixed   True for an element of {@link Layout#fields}.
     * @param next    For a body region: the one of the following pages.
     */
    private record Entry(Element element, boolean fixed, boolean next, String heading) {
        Entry(Element element, boolean fixed, boolean next) {
            this(element, fixed, next, null);
        }

        boolean isRegion() {
            return element == null && heading == null;
        }

        /**
         * A group title of the list, it can't be selected.
         */
        boolean isHeading() {
            return heading != null;
        }
    }

    /**
     * The kind of document of the layout.
     */
    private final DocumentType type;

    /**
     * What an area of the canvas shows.
     */
    private record Shown(LayoutCanvas.Kind kind, Element element, Rectangle2D drawn) {
    }

    /**
     * @param setup         Changes the paper of the layout.
     * @param layout       The layout to edit.
     */
    private LayoutEditorDialog(Window owner, Path file, FileState known, String suggestedName, Path saveFolder,
                               byte[] template, int templatePages, PaperSetup setup, Layout layout, String password) {
        super(owner, DocumentTypes.of(layout).text("layoutEditor.title", file != null ? file.getFileName()
                : suggestedName), ModalityType.APPLICATION_MODAL);
        this.type = DocumentTypes.of(layout);
        this.file = file;
        this.known = known;
        this.suggestedName = suggestedName;
        this.saveFolder = saveFolder;
        this.template = template;
        this.blank = BlankTemplate.isEmpty(template);
        this.password = password == null || password.isEmpty() ? null : password;
        this.templatePages = templatePages;
        this.setup = setup;
        this.layout = layout;
        previewTimer.setRepeats(false);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                cancel();
            }
        });

        canvas.setAreaListener(new AreaCanvas.AreaListener() {
            @Override
            public void added(ViewArea area) {
                // New regions come from the list (a placement or "Add"); drawing on the page adds nothing.
                rebuildAreas();
            }

            @Override
            public void changed(int index, ViewArea area) {
                areaChanged(index, area.rect());
            }

            @Override
            public void removed(int index) {
                areaRemoved(index);
            }

            @Override
            public void selectionChanged() {
                updateCompanions();
                if (updating)
                    return;
                int i = canvas.getSelected();
                if (i >= 0 && i < shown.size()) {
                    selectEntry(shown.get(i));
                } else if (canvas.getSelection().size() > 1) {
                    // The list and the properties are for one element.
                    updating = true;
                    list.clearSelection();
                    updating = false;
                    rebuildProperties();
                } else if (list.isSelectionEmpty()) {
                    rebuildProperties();
                }
            }

            @Override
            public void groupMoved(List<Integer> indices, double dx, double dy) {
                areasMoved(indices, dx, dy);
            }

            @Override
            public void groupRemoved(List<Integer> indices) {
                areasRemoved(indices);
            }
        });
        list.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean isSelected, boolean hasFocus) {
                Entry e = (Entry) value;
                if (e.isHeading()) {
                    JLabel title = (JLabel) super.getListCellRendererComponent(l, e.heading(), index, false, false);
                    title.setFont(title.getFont().deriveFont(Font.BOLD));
                    title.setForeground(UIManager.getColor("Label.disabledForeground"));
                    title.setBorder(BorderFactory.createCompoundBorder(
                            BorderFactory.createEmptyBorder(index == 0 ? 0 : 6, 0, 0, 0),
                            BorderFactory.createMatteBorder(0, 0, 1, 0, title.getForeground())));
                    return title;
                }
                JLabel row = (JLabel) super.getListCellRendererComponent(l, entryName(e), index, isSelected, hasFocus);
                row.setBorder(BorderFactory.createEmptyBorder(1, 10, 1, 2));
                return row;
            }
        });
        // Group titles are skipped by the selection.
        list.setSelectionModel(new DefaultListSelectionModel() {
            @Override
            public void setSelectionInterval(int index0, int index1) {
                if (index0 >= 0 && index0 < entries.size() && !entries.get(index0).isHeading())
                    super.setSelectionInterval(index0, index1);
            }
        });
        list.addListSelectionListener(e -> {
            Entry selected = list.getSelectedValue();
            if (selected != null)
                addToPage = selected.fixed();
            if (!e.getValueIsAdjusting() && !updating)
                entrySelected();
        });
        problemList.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean isSelected, boolean hasFocus) {
                Problem p = (Problem) value;
                JLabel label = (JLabel) super.getListCellRendererComponent(l, p.message(), index, isSelected, hasFocus);
                Icon icon = UIManager.getIcon(switch (p.severity()) {
                    case ERROR -> "OptionPane.errorIcon";
                    case WARNING -> "OptionPane.warningIcon";
                    case INFO -> "OptionPane.informationIcon";
                });
                label.setIcon(icon == null ? null : small(icon));
                return label;
            }
        });
        problemList.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                Problem p = problemList.getSelectedValue();
                if (p != null && p.source() != null)
                    selectElement(p.source());
            }
        });

        setContentPane(createContent());
        fillSettings();
        rebuildList();
        rebuildAreas();
        renderPreview();
        setSize(1200, 860);
        UI.place(this, owner);
    }

    /**
     * Opens the editor for a template file. If it is a PDF without layout, the user can make a new template of its
     * pages. Errors (e.g. a wrong password) are shown, the editor is not opened then.
     *
     * @return The template file if it was saved, null otherwise.
     */
    public static Path edit(Window owner, Path file) {
        return edit(owner, file, List.of());
    }

    /**
     * Opens the editor for a template file with data fields added, e.g. for the columns of a data file of a mail
     * merge. The editor counts them as a change: they are in the file only after Save.
     *
     * @return The template file if it was saved, null otherwise.
     */
    public static Path edit(Window owner, Path file, List<DataField> add) {
        TemplateFile.Template opened;
        FileState known;
        try {
            for (DocumentType t : DocumentTypes.ALL)
                if (BlankTemplate.isBlank(t, file))
                    BlankTemplate.create(t);
            // First: Save notices a change that comes after this.
            known = FileState.of(file);
            opened = TemplateFiles.open(owner, file);
            if (opened == null)
                return null;
        } catch (TemplateFile.NotATemplateException e) {
            if (JOptionPane.showConfirmDialog(owner, I18n.t("template.notTemplate.create", file.getFileName()),
                    I18n.t("layoutEditor.name"), JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE)
                    != JOptionPane.YES_OPTION)
                return null;
            DocumentType type = askType(owner);
            return type == null ? null : create(owner, file, type, null);
        } catch (Exception e) {
            Log.exception(e);
            JOptionPane.showMessageDialog(owner, I18n.t("layoutEditor.openFailed", Errors.reason(e)),
                    I18n.t("layoutEditor.name"), JOptionPane.ERROR_MESSAGE);
            return null;
        }
        // The generated empty page is a choice of its own in the wizard, it doesn't belong to the templates.
        if (!DocumentTypes.isBlank(file))
            Preferences.getInstance().addRecentTemplate(DocumentTypes.of(opened.layout()),
                    file.toAbsolutePath().toString());
        opened.layout().data.addAll(add);
        return show(owner, file, known, null, null, opened.letterhead(), opened.layout(),
                TemplateFiles.password(file), !add.isEmpty());
    }

    /**
     * Asks for a template file and opens the editor for it.
     */
    public static void chooseAndEdit(Window owner) {
        Path file = TemplateFiles.choose(owner);
        if (file != null)
            edit(owner, file);
    }

    /**
     * Asks what a new template is for.
     *
     * @return The kind of document, null if the user cancelled.
     */
    private static DocumentType askType(Window owner) {
        List<String> options = new ArrayList<>();
        for (DocumentType t : DocumentTypes.ALL)
            options.add(t.text("template.new.for"));
        options.add(I18n.t("common.cancel"));
        int answer = JOptionPane.showOptionDialog(owner, I18n.t("template.new.kind"), I18n.t("template.new.title"),
                JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, options.toArray(), options.get(0));
        return answer >= 0 && answer < DocumentTypes.ALL.size() ? DocumentTypes.ALL.get(answer) : null;
    }

    /**
     * Makes a new template: of the pages of a letterhead PDF, or of an empty page.
     *
     * @param type What the template is for, null to let the user choose a kind of the Invoice Manager.
     * @return The template file if it was saved, null otherwise.
     */
    public static Path create(Window owner, DocumentType type) {
        return create(owner, type, (Path) null);
    }

    /**
     * Makes a new template, see {@link #create(Window, DocumentType)}.
     *
     * @param folder The folder it is offered to be saved in, e.g. the template folder of a business; null for the
     *               folder of the templates.
     */
    public static Path create(Window owner, DocumentType type, Path folder) {
        return create(owner, type, folder, false, null);
    }

    /**
     * Makes a new general template for a mail merge: with a data field for each column of the data file and a text to
     * start with, see {@link MailMerge#startLayout}.
     *
     * @param data The data file, null if none is chosen yet.
     * @return The template file if it was saved, null otherwise.
     */
    public static Path createForMailMerge(Window owner, DataTable data) {
        return create(owner, DocumentTypes.GENERAL, null, true, data);
    }

    /**
     * Makes a new template, see {@link #create(Window, DocumentType)}.
     *
     * @param mailMerge True to prepare the layout for a mail merge, see {@link #createForMailMerge}.
     */
    private static Path create(Window owner, DocumentType type, Path folder, boolean mailMerge, DataTable data) {
        String[] options = {I18n.t("template.new.letterhead"), I18n.t("template.new.blank"),
                I18n.t("common.cancel")};
        Object message;
        // Without a kind: one button per kind of the Invoice Manager, the first is chosen.
        List<JRadioButton> kinds = new ArrayList<>();
        if (type != null) {
            message = type.text("template.new.question");
        } else {
            ButtonGroup group = new ButtonGroup();
            List<Object> parts = new ArrayList<>();
            parts.add(I18n.t("template.new.kind"));
            for (DocumentType t : DocumentTypes.MANAGER) {
                JRadioButton button = new JRadioButton(t.text("template.new.for"), kinds.isEmpty());
                group.add(button);
                kinds.add(button);
                parts.add(button);
            }
            parts.add(" ");
            parts.add(I18n.t("template.new.start"));
            message = parts.toArray();
        }
        int answer = JOptionPane.showOptionDialog(owner, message,
                I18n.t("template.new.title"), JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null,
                options, options[0]);
        if (type == null)
            for (int i = 0; i < kinds.size(); ++i)
                if (kinds.get(i).isSelected())
                    type = DocumentTypes.MANAGER.get(i);
        if (answer == 1) {
            try {
                Layout layout = BlankTemplate.layout(type, PageSize.A4);
                if (mailMerge)
                    MailMerge.startLayout(layout, data);
                return show(owner, null, null, type.text("template.new.blankName"), folder, BlankTemplate.letterhead(),
                        layout, null, mailMerge);
            } catch (IOException e) {
                Log.exception(e);
                JOptionPane.showMessageDialog(owner, I18n.t("layoutEditor.openFailed", Errors.reason(e)),
                        I18n.t("template.new.title"), JOptionPane.ERROR_MESSAGE);
                return null;
            }
        }
        if (answer != 0)
            return null;
        JFileChooser chooser = new JFileChooser();
        String dir = Preferences.getInstance().getString(Preferences.USER_PREF_LAST_TEMPLATE_DIR, null);
        if (dir != null)
            chooser.setCurrentDirectory(new File(dir));
        chooser.setFileFilter(new FileNameExtensionFilter("PDF", "pdf"));
        chooser.setDialogTitle(I18n.t("layoutEditor.chooseTemplate"));
        if (chooser.showOpenDialog(owner) != JFileChooser.APPROVE_OPTION)
            return null;
        File letterhead = chooser.getSelectedFile();
        if (letterhead.getParentFile() != null)
            Preferences.getInstance().set(Preferences.USER_PREF_LAST_TEMPLATE_DIR,
                    letterhead.getParentFile().getAbsolutePath());
        return create(owner, letterhead.toPath(), type, folder, mailMerge, data);
    }

    /**
     * Makes a new template for a kind of document of the pages of a PDF. The PDF is not changed.
     *
     * @param type   What the template is for, null to ask the user.
     * @param folder The folder it is offered to be saved in, null for the folder of the templates.
     * @return The template file if it was saved, null otherwise.
     */
    public static Path create(Window owner, Path letterheadFile, DocumentType type, Path folder) {
        return create(owner, letterheadFile, type, folder, false, null);
    }

    private static Path create(Window owner, Path letterheadFile, DocumentType type, Path folder, boolean mailMerge,
                               DataTable data) {
        if (type == null)
            type = askType(owner);
        if (type == null)
            return null;
        byte[] letterhead;
        try {
            letterhead = TemplateFile.letterhead(Files.readAllBytes(letterheadFile), null);
        } catch (Exception e) {
            Log.exception(e);
            String why = e instanceof org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException
                    ? I18n.t("template.check.encrypted") : Errors.reason(e);
            JOptionPane.showMessageDialog(owner, I18n.t("layoutEditor.openFailed", why), I18n.t("layoutEditor.name"),
                    JOptionPane.ERROR_MESSAGE);
            return null;
        }
        String name = letterheadFile.getFileName().toString();
        if (name.toLowerCase(Locale.ROOT).endsWith(".pdf"))
            name = name.substring(0, name.length() - 4);
        Layout layout = type.layout(Layout.Form.B);
        if (mailMerge)
            MailMerge.startLayout(layout, data);
        return show(owner, null, null, I18n.t("template.new.fileName", name), folder, letterhead, layout, null,
                mailMerge);
    }

    /**
     * Shows the editor.
     *
     * @param file          The template file, null for a new template.
     * @param known         The file as it was opened, null for a new template.
     * @param suggestedName The name of the file a new template is offered to be saved as.
     * @param saveFolder    The folder a new template is offered to be saved in, null for the folder of the templates.
     * @param changed       True if the layout was changed before, e.g. data fields were added: closing asks then.
     * @return The template file if it was saved, null otherwise.
     */
    private static Path show(Window owner, Path file, FileState known, String suggestedName, Path saveFolder,
                             byte[] letterhead, Layout layout, String password, boolean changed) {
        int pages;
        PaperSetup setup;
        try {
            try (PDDocument doc = Loader.loadPDF(letterhead)) {
                pages = doc.getNumberOfPages();
            }
            setup = new PaperSetup(layout, letterhead, BlankTemplate.isEmpty(letterhead));
        } catch (Exception e) {
            Log.exception(e);
            JOptionPane.showMessageDialog(owner, I18n.t("layoutEditor.openFailed", Errors.reason(e)),
                    I18n.t("layoutEditor.name"), JOptionPane.ERROR_MESSAGE);
            return null;
        }
        if (pages == 0) {
            JOptionPane.showMessageDialog(owner, I18n.t("template.check.noPages"), I18n.t("layoutEditor.name"),
                    JOptionPane.ERROR_MESSAGE);
            return null;
        }
        LayoutEditorDialog dialog = new LayoutEditorDialog(owner, file, known, suggestedName, saveFolder, letterhead,
                pages, setup, layout, password);
        if (changed)
            dialog.dirty = true;
        dialog.setVisible(true);
        return dialog.saved ? dialog.file : null;
    }

    /**
     * The folder for file choosers: the one of the template.
     */
    private File folder() {
        return file != null ? file.toAbsolutePath().getParent().toFile() : TemplateFiles.chooserDirectory();
    }

    // ---------------------------------------------------------------------------------------------- content

    private JComponent createContent() {
        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        // Left: the elements, their properties, the settings of the layout.
        JPanel left = new JPanel(new BorderLayout(0, 8));
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setVisibleRowCount(18);
        JPanel listPanel = new JPanel(new BorderLayout(0, 4));
        listPanel.add(new JLabel(I18n.t("layoutEditor.elements")), BorderLayout.NORTH);
        listPanel.add(new JScrollPane(list), BorderLayout.CENTER);
        JButton add = new JButton(I18n.t("layoutEditor.add"));
        add.addActionListener(e -> addMenu().show(add, 0, add.getHeight()));
        JButton remove = new JButton(I18n.t("redact.remove"));
        remove.addActionListener(e -> removeSelected());
        JButton up = new JButton("▲");
        up.setToolTipText(I18n.t("layoutEditor.up"));
        up.addActionListener(e -> movePart(-1));
        JButton down = new JButton("▼");
        down.setToolTipText(I18n.t("layoutEditor.down"));
        down.addActionListener(e -> movePart(1));
        JPanel listButtons = new JPanel(new FlowLayout(FlowLayout.LEADING, 4, 0));
        listButtons.add(add);
        listButtons.add(remove);
        listButtons.add(up);
        listButtons.add(down);
        listPanel.add(listButtons, BorderLayout.SOUTH);
        left.add(listPanel, BorderLayout.NORTH);

        properties.setBorder(BorderFactory.createTitledBorder(I18n.t("layoutEditor.properties")));
        JScrollPane propertiesScroll = new JScrollPane(properties, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        propertiesScroll.setBorder(null);
        left.add(propertiesScroll, BorderLayout.CENTER);

        JPanel settings = new JPanel(new GridBagLayout());
        settings.setBorder(BorderFactory.createTitledBorder(I18n.t("layoutEditor.settings")));
        GridBagConstraints gc = constraints();
        JButton changePaper = new JButton(I18n.t("layoutEditor.paper.change"));
        changePaper.addActionListener(e -> changePaper(false));
        JPanel paper = new JPanel(new BorderLayout(6, 0));
        paper.add(paperName, BorderLayout.CENTER);
        paper.add(changePaper, BorderLayout.EAST);
        addRow(settings, gc, I18n.t("layoutEditor.paper"), paper);
        addRow(settings, gc, I18n.t("layoutEditor.font"), font);
        addRow(settings, gc, I18n.t("layoutEditor.continuation"), continuation);
        JButton changeNextPaper = new JButton(I18n.t("layoutEditor.paper.change"));
        changeNextPaper.addActionListener(e -> changePaper(true));
        nextPaperRow.add(new JLabel(I18n.t("layoutEditor.paper.next")), BorderLayout.WEST);
        nextPaperRow.add(nextPaperName, BorderLayout.CENTER);
        nextPaperRow.add(changeNextPaper, BorderLayout.EAST);
        addRow(settings, gc, null, nextPaperRow);
        JPanel length = new JPanel(new BorderLayout(6, 0));
        length.add(new JLabel(I18n.t("layoutEditor.foldMarks.length")), BorderLayout.CENTER);
        length.add(foldMarkLength, BorderLayout.EAST);
        JPanel marks = new JPanel(new BorderLayout(6, 0));
        marks.add(foldMarks, BorderLayout.CENTER);
        marks.add(length, BorderLayout.EAST);
        addRow(settings, gc, I18n.t("layoutEditor.foldMarks"), marks);
        alignValues.setToolTipText(I18n.t("layoutEditor.alignValues.tip"));
        alignValues.addActionListener(e -> {
            layout.alignValues = alignValues.isSelected();
            changedSoft();
        });
        addRow(settings, gc, null, alignValues);
        addRow(settings, gc, null, envelopeWindow());
        left.add(settings, BorderLayout.SOUTH);
        left.setPreferredSize(new Dimension(360, 100));
        root.add(left, BorderLayout.WEST);

        // Center: the page.
        JPanel center = new JPanel(new BorderLayout(0, 4));
        JToolBar bar = new JToolBar();
        bar.setFloatable(false);
        ButtonGroup pages = new ButtonGroup();
        pages.add(page1);
        pages.add(following);
        page1.addActionListener(e -> showPage(false));
        following.addActionListener(e -> showPage(true));
        bar.add(page1);
        bar.add(following);
        bar.addSeparator();
        // The zoom like in the redaction dialog: fit the page to the window, or a step. Ctrl and the mouse wheel zoom
        // too, see ZoomView.
        zoomBar.addTo(bar);
        canvas.addPropertyChangeListener("zoom", e -> {
            updateRulers();
            // A sharper picture is rendered if the zoom needs it, the one we have is scaled until it is there. The
            // timer waits for the next turns of the wheel.
            if (neededDpi() > canvas.getPixelsPerPoint() * 72 + 0.5)
                previewTimer.restart();
        });
        bar.addSeparator();
        sample.setToolTipText(type.text("layoutEditor.sample.tip"));
        sample.addActionListener(e -> {
            sampleItems.setEnabled(sample.isSelected());
            renderPreview();
        });
        bar.add(sample);
        sampleItems.setToolTipText(I18n.t("layoutEditor.sampleItems.tip", ITEMS_FOLLOWING_PAGES));
        sampleItems.addChangeListener(e -> previewTimer.restart());
        // Without rows to choose, the sample is long enough for a following page when it is shown.
        if (type.hasSampleItems()) {
            bar.add(new JLabel(" " + I18n.t("layoutEditor.sampleItems") + " "));
            bar.add(sampleItems);
        }
        bar.addSeparator();
        JComboBox<Locale> languages = new JComboBox<>(new Locale[]{Locale.GERMAN, Locale.ENGLISH});
        languages.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean isSelected, boolean hasFocus) {
                return super.getListCellRendererComponent(l, ((Locale) value).getDisplayLanguage(I18n.getLocale()),
                        index, isSelected, hasFocus);
            }
        });
        languages.setToolTipText(I18n.t("layoutEditor.language.tip"));
        languages.setMaximumSize(languages.getPreferredSize());
        languages.addActionListener(e -> {
            language = (Locale) languages.getSelectedItem();
            renderPreview();
        });
        bar.add(languages);
        bar.addSeparator();
        JButton reset = new JButton(I18n.t("layoutEditor.reset"));
        reset.addActionListener(e -> {
            JPopupMenu menu = new JPopupMenu();
            if (blank) {
                PageSize blank = setup.paper(false);
                JMenuItem item = new JMenuItem(I18n.t("layoutEditor.reset.blank", blank.format().title,
                        I18n.t(blank.landscape() ? "wizard.template.landscape" : "wizard.template.portrait")));
                item.addActionListener(a -> resetTo(item.getText(), BlankTemplate.layout(type, blank), blank, null));
                menu.add(item);
                menu.addSeparator();
            }
            for (DocumentType.Preset preset : type.presets()) {
                JMenuItem item = new JMenuItem(preset.name());
                item.addActionListener(a -> resetTo(preset.name(), preset.layout(), PageSize.A4, preset.form()));
                menu.add(item);
            }
            menu.show(reset, 0, reset.getHeight());
        });
        bar.add(reset);
        bar.add(Box.createHorizontalGlue());
        center.add(bar, BorderLayout.NORTH);
        canvasScroll.setColumnHeaderView(upperRuler);
        canvasScroll.setRowHeaderView(leftRuler);
        canvas.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                updateRulers();
            }
        });
        center.add(canvasScroll, BorderLayout.CENTER);
        JLabel hint = new JLabel(I18n.t("layoutEditor.hint"));
        hint.setForeground(UIManager.getColor("Label.disabledForeground"));
        center.add(hint, BorderLayout.SOUTH);
        root.add(center, BorderLayout.CENTER);

        // Bottom: the warnings and the buttons.
        JPanel bottom = new JPanel(new BorderLayout(8, 0));
        problemList.setVisibleRowCount(4);
        problemList.setToolTipText(I18n.t("layoutEditor.problems.tip"));
        bottom.add(new JScrollPane(problemList), BorderLayout.CENTER);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 6, 0));
        JButton save = new JButton(I18n.t("layoutEditor.save"));
        save.addActionListener(e -> save(false));
        JButton saveAs = new JButton(I18n.t("layoutEditor.saveAs"));
        saveAs.setToolTipText(I18n.t("layoutEditor.saveAs.tip", TemplateFiles.directory()));
        saveAs.addActionListener(e -> save(true));
        // Closing asks if there are changes that are not saved.
        JButton cancel = new JButton(I18n.t("common.close"));
        cancel.addActionListener(e -> cancel());
        savedNote.setForeground(UIManager.getColor("Label.disabledForeground"));
        // Help button like in the redaction dialog.
        RoundSvgButton help = RoundSvgButton.createHelp();
        help.setToolTipText(I18n.t("common.help"));
        // The part of the kind of document is added at the end.
        help.addActionListener(e -> HelpDialog.show(this, "help.layoutEditor.text", type.text("help.layoutEditor"),
                true));
        buttons.add(savedNote);
        buttons.add(help);
        passwordButton.addActionListener(e -> changePassword());
        showPassword();
        buttons.add(passwordButton);
        buttons.add(save);
        buttons.add(saveAs);
        buttons.add(cancel);
        bottom.add(buttons, BorderLayout.EAST);
        root.add(bottom, BorderLayout.SOUTH);
        getRootPane().setDefaultButton(save);
        return root;
    }

    /**
     * The rulers are as long as the canvas and show where the page is.
     */
    private void updateRulers() {
        upperRuler.revalidate();
        upperRuler.repaint();
        leftRuler.revalidate();
        leftRuler.repaint();
    }

    /**
     * The resolution of the page image for the zoom.
     */
    private double neededDpi() {
        return Math.max(DPI, 72.0 * canvas.getZoom() / 100.0);
    }

    private static GridBagConstraints constraints() {
        GridBagConstraints gc = new GridBagConstraints();
        gc.gridy = 0;
        gc.insets = new Insets(2, 4, 2, 4);
        gc.anchor = GridBagConstraints.WEST;
        return gc;
    }

    private static void addRow(JPanel panel, GridBagConstraints gc, String caption, JComponent field) {
        gc.gridx = 0;
        gc.weightx = 0;
        gc.fill = GridBagConstraints.NONE;
        gc.gridwidth = 1;
        if (caption != null)
            panel.add(new JLabel(caption), gc);
        gc.gridx = caption != null ? 1 : 0;
        gc.gridwidth = caption != null ? 1 : 2;
        gc.weightx = 1;
        gc.fill = GridBagConstraints.HORIZONTAL;
        panel.add(field, gc);
        gc.gridy++;
    }

    private static Icon small(Icon icon) {
        int h = 16;
        if (icon.getIconHeight() <= h)
            return icon;
        BufferedImage img = new BufferedImage(icon.getIconWidth(), icon.getIconHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        icon.paintIcon(null, g, 0, 0);
        g.dispose();
        return new ImageIcon(img.getScaledInstance(-1, h, Image.SCALE_SMOOTH));
    }

    // ---------------------------------------------------------------------------------------------- settings

    /**
     * Shows the paper of page 1, and the one of the following pages if they have their own.
     */
    private void showPaper() {
        showPaper(false, paperName);
        nextPaperRow.setVisible(setup.isSeparate());
        if (setup.isSeparate())
            showPaper(true, nextPaperName);
    }

    private void showPaper(boolean following, JLabel name) {
        PageSize paper = setup.paper(following);
        Position position = setup.position(following);
        double[] size = setup.templateSize(following);
        NumberFormat mm = NumberFormat.getNumberInstance(I18n.getLocale());
        mm.setMaximumFractionDigits(1);
        name.setText(paper != null ? PaperPanel.name(paper) : I18n.t("layoutEditor.paper.template"));
        String tip = "";
        if (paper != null)
            tip = I18n.t("layoutEditor.paper.size", mm.format(paper.width()), mm.format(paper.height()));
        else if (size != null)
            tip = I18n.t("layoutEditor.paper.size", mm.format(size[0]), mm.format(size[1]));
        // How the letterhead is put on it.
        if (paper != null && size != null && (following || !blank))
            tip += "<br>" + (position != null
                    ? I18n.t("layoutEditor.paper.isPlaced", mm.format(position.x()), mm.format(position.y()))
                    : I18n.t("layoutEditor.paper.percent",
                    mm.format(PageFit.of(size[0], size[1], paper, null).scale() * 100)));
        name.setToolTipText(tip.isEmpty() ? null : "<html>" + tip + "</html>");
    }

    /**
     * Lets the user choose the paper of page 1 or of the following pages, and how the letterhead is put on it. All
     * elements are taken along. If the following pages have their own paper, a new one of page 1 can be for them, too.
     */
    private void changePaper(boolean following) {
        PageSize paper;
        Position position = null;
        if (!following && blank) {
            PaperPanel panel = new PaperPanel(null);
            panel.setPaper(setup.paper(false));
            if (!confirmPaper(panel, false))
                return;
            paper = panel.getPaper();
        } else {
            double[] size = setup.templateSize(following);
            BufferedImage page;
            try {
                if (!following)
                    page = render(template, 0, PREVIEW_DPI);
                else if (layout.continuation == Layout.Continuation.PDF && layout.continuationPdf != null)
                    page = render(layout.continuationPdf, 0, PREVIEW_DPI);
                else
                    page = render(template, 1, PREVIEW_DPI);
                if (size == null)
                    throw new IOException(I18n.t("template.check.continuationMissing"));
            } catch (IOException e) {
                Log.exception(e);
                JOptionPane.showMessageDialog(this, I18n.t("layoutEditor.previewFailed", Errors.reason(e)),
                        I18n.t("layoutEditor.name"), JOptionPane.ERROR_MESSAGE);
                return;
            }
            PlacementPanel panel = new PlacementPanel(page, size[0], size[1], setup.paper(following),
                    setup.position(following), note(I18n.t("layoutEditor.paper.note")));
            if (!confirmPaper(panel, following))
                return;
            paper = panel.getPaper();
            position = panel.getPosition();
        }
        if (Objects.equals(paper, setup.paper(following)) && Objects.equals(position, setup.position(following)))
            return;
        if (following) {
            setup.setNextPaper(paper, position);
        } else {
            Boolean nextToo = false;
            if (setup.isSeparate() && !setup.isNext(paper, position))
                nextToo = PaperPanel.askNext(this, setup.paper(true));
            if (nextToo == null)
                return;
            setup.setPaper(paper, position, nextToo);
        }
        showPaper();
        changed();
    }

    private boolean confirmPaper(JPanel panel, boolean following) {
        return JOptionPane.showConfirmDialog(this, panel,
                I18n.t(following ? "layoutEditor.paper.next" : "layoutEditor.paper"), JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION;
    }

    private void fillSettings() {
        showPaper();
        updating = true;
        try {
            font.removeAllItems();
            for (PdfFontEmbedder.Family f : PdfFontEmbedder.Family.values())
                font.addItem(new PdfFontEmbedder.Variant(f, false, false).displayName());
            try {
                for (ImportedFont f : ImportedFonts.fonts(ImportedFonts.file()))
                    font.addItem(f.getName());
            } catch (IOException e) {
                Log.exception(e);
                JOptionPane.showMessageDialog(this, Errors.reason(e), I18n.t("fonts.readFailed"),
                        JOptionPane.ERROR_MESSAGE);
            }
            boolean known = false;
            for (int i = 0; i < font.getItemCount(); ++i)
                known |= font.getItemAt(i).equalsIgnoreCase(layout.fontName);
            if (!known)
                font.addItem(layout.fontName);
            font.setSelectedItem(layout.fontName);

            continuation.removeAllItems();
            // Without a choice a template with two pages uses its page 2, a one-page template asks when needed.
            continuation.addItem(I18n.t(templatePages >= 2 ? "layoutEditor.continuation.default"
                    : "layoutEditor.continuation.none"));
            for (Layout.Continuation c : Layout.Continuation.values())
                continuation.addItem(c);
            continuation.setSelectedItem(layout.continuation == null ? continuation.getItemAt(0) : layout.continuation);

            foldMarks.addItem(I18n.t("layoutEditor.foldMarks.none"));
            for (Layout.Form f : Layout.Form.values())
                foldMarks.addItem(f);
            foldMarks.setSelectedItem(layout.foldMarks == null ? foldMarks.getItemAt(0) : layout.foldMarks);
            foldMarkLength.setModel(new SpinnerNumberModel(layout.foldMarkLength, Layout.MIN_FOLD_MARK,
                    Layout.MAX_FOLD_MARK, 1.0));
            foldMarkLength.setEnabled(layout.foldMarks != null);
            alignValues.setSelected(layout.alignValues);
        } finally {
            updating = false;
        }
        continuation.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean isSelected, boolean hasFocus) {
                String text = value instanceof Layout.Continuation c ? I18n.t("layoutEditor.continuation." + c.json)
                        : String.valueOf(value);
                return super.getListCellRendererComponent(l, text, index, isSelected, hasFocus);
            }
        });
        foldMarks.setRenderer(formRenderer());
        foldMarks.setToolTipText(I18n.t("layoutEditor.foldMarks.tip",
                Layout.Form.A.upperFold, Layout.Form.A.lowerFold, Layout.Form.B.upperFold, Layout.Form.B.lowerFold));
        foldMarks.addActionListener(e -> {
            layout.foldMarks = foldMarks.getSelectedItem() instanceof Layout.Form f ? f : null;
            foldMarkLength.setEnabled(layout.foldMarks != null);
            changedSoft();
        });
        foldMarkLength.setToolTipText(I18n.t("layoutEditor.foldMarks.length.tip"));
        foldMarkLength.addChangeListener(e -> {
            layout.foldMarkLength = ((Number) foldMarkLength.getValue()).doubleValue();
            changedSoft();
        });
        font.addActionListener(e -> {
            if (updating || font.getSelectedItem() == null)
                return;
            layout.fontName = (String) font.getSelectedItem();
            changed();
        });
        continuation.addActionListener(e -> {
            if (updating)
                return;
            Object v = continuation.getSelectedItem();
            Path nextPages = null;
            if (v == Layout.Continuation.PDF) {
                JFileChooser chooser = new JFileChooser(folder());
                chooser.setFileFilter(new FileNameExtensionFilter("PDF", "pdf"));
                chooser.setDialogTitle(I18n.t("layoutEditor.continuation.choose"));
                if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
                    updating = true;
                    continuation.setSelectedItem(layout.continuation == null ? continuation.getItemAt(0) : layout.continuation);
                    updating = false;
                    return;
                }
                nextPages = chooser.getSelectedFile().toPath();
            }
            try {
                setup.setContinuation(v instanceof Layout.Continuation c ? c : null,
                        nextPages == null ? null : Files.readAllBytes(nextPages));
            } catch (IOException | RuntimeException ex) {
                Log.exception(ex);
                JOptionPane.showMessageDialog(this, I18n.t("layoutEditor.continuation.failed",
                        Errors.reason(ex)), I18n.t("layoutEditor.name"), JOptionPane.ERROR_MESSAGE);
                updating = true;
                continuation.setSelectedItem(layout.continuation == null ? continuation.getItemAt(0) : layout.continuation);
                updating = false;
                return;
            }
            showPaper();
            changed();
        });
    }

    /**
     * Replaces the elements by those of a preset. The font, the following pages and the guides are kept, and the fold
     * marks, too, but they change to the form of the preset: the address must be in the window of the envelope.
     *
     * @param size The page the preset is made for, it is fitted to the paper of this layout.
     * @param form The form of the preset, null if it has none.
     */
    private void resetTo(String name, Layout preset, PageSize size, Layout.Form form) {
        if (JOptionPane.showConfirmDialog(this, I18n.t("layoutEditor.reset.question", name),
                I18n.t("layoutEditor.name"), JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION)
            return;
        setup.fit(preset, size);
        layout.fields.clear();
        layout.fields.addAll(preset.fields);
        layout.regions.clear();
        layout.regions.addAll(preset.regions);
        layout.parts.clear();
        layout.parts.addAll(preset.parts);
        layout.columns.clear();
        layout.columns.addAll(preset.columns);
        layout.tableHeader = preset.tableHeader;
        layout.tableStyle = preset.tableStyle;
        // The size of the text belongs to the size of the page.
        if (setup.paper(false) != null)
            layout.fontSize = preset.fontSize;
        if (layout.foldMarks != null && form != null)
            foldMarks.setSelectedItem(form);
        changed();
    }

    // ---------------------------------------------------------------------------------------------- names

    private String elementName(Element e) {
        return layout.name(e, language);
    }

    private String entryName(Entry e) {
        if (e.isRegion())
            return I18n.t(e.next() ? "layoutEditor.body.following" : "layoutEditor.body.page1");
        if (e.fixed() && e.element().group != null)
            return elementName(e.element()) + "  (" + I18n.t("layoutEditor.group.name", e.element().group) + ")";
        return elementName(e.element());
    }

    // ---------------------------------------------------------------------------------------------- list

    private void rebuildList() {
        Entry selected = list.getSelectedValue();
        updating = true;
        try {
            entries.clear();
            if (!layout.regions.isEmpty())
                entries.addElement(heading("layoutEditor.list.areas"));
            for (Region r : layout.regions)
                entries.addElement(new Entry(null, false, r.next()));
            for (boolean n : new boolean[]{false, true}) {
                boolean any = false;
                for (Element e : layout.fields)
                    if (e.next == n) {
                        if (!any)
                            entries.addElement(heading(n ? "layoutEditor.list.fixedNext" : "layoutEditor.list.fixed1"));
                        any = true;
                        entries.addElement(new Entry(e, true, n));
                    }
            }
            if (!layout.parts.isEmpty())
                entries.addElement(heading("layoutEditor.list.flow"));
            for (Element e : layout.parts)
                entries.addElement(new Entry(e, false, false));
            if (selected != null)
                for (int i = 0; i < entries.size(); ++i)
                    if (sameEntry(entries.get(i), selected))
                        list.setSelectedIndex(i);
        } finally {
            updating = false;
        }
        rebuildProperties();
    }

    private static Entry heading(String key) {
        return new Entry(null, false, false, I18n.t(key));
    }

    private static boolean sameEntry(Entry a, Entry b) {
        if (a.isHeading() || b.isHeading())
            return false;
        return a.isRegion() ? b.isRegion() && a.next() == b.next() : a.element() == b.element();
    }

    private void entrySelected() {
        rebuildProperties();
        Entry e = list.getSelectedValue();
        if (e == null)
            return;
        // Show the page of the element.
        boolean page = e.isRegion() ? e.next() : e.fixed() && e.element().next;
        if ((e.isRegion() || e.fixed()) && page != next)
            showPage(page);
        updating = true;
        try {
            for (int i = 0; i < shown.size(); ++i) {
                Shown s = shown.get(i);
                boolean match = e.isRegion() ? s.kind() == LayoutCanvas.Kind.BODY && s.element() == null
                        : s.element() == e.element() && s.kind() != LayoutCanvas.Kind.LABEL_PLACED
                        && s.kind() != LayoutCanvas.Kind.FLOW_LABEL && s.kind() != LayoutCanvas.Kind.LABEL_RECT;
                if (match) {
                    canvas.select(i);
                    return;
                }
            }
            canvas.select(-1);
        } finally {
            updating = false;
        }
    }

    private void selectEntry(Shown s) {
        for (int i = 0; i < entries.size(); ++i) {
            Entry e = entries.get(i);
            if (s.element() == null ? e.isRegion() && e.next() == next : e.element() == s.element()) {
                updating = true;
                list.setSelectedIndex(i);
                list.ensureIndexIsVisible(i);
                updating = false;
                rebuildProperties();
                return;
            }
        }
    }

    private void selectElement(Element element) {
        for (int i = 0; i < entries.size(); ++i) {
            if (entries.get(i).element() == element) {
                list.setSelectedIndex(i);
                list.ensureIndexIsVisible(i);
                return;
            }
        }
    }

    /**
     * The menu of the elements that can be added: the fields, grouped, a text and a picture. A field can be added
     * several times (the menu tells if it is used on the shown page or in the body), but the items and the totals only
     * once.
     */
    private JPopupMenu addMenu() {
        JPopupMenu menu = new JPopupMenu();
        FieldCatalog fields = layout.fields();
        for (FieldCatalog.Group group : fields.groups()) {
            JMenu sub = new JMenu(I18n.t("layoutEditor.group." + group.id()));
            for (String id : group.fields()) {
                boolean used = isUsedHere(id);
                if (used && fields.field(id).placement == FieldDef.Placement.FLOWING_ONLY)
                    continue;
                // Only for texts.
                if (fields.field(id).format == FieldDef.Format.CHOICE)
                    continue;
                String name = fields.name(id);
                JMenuItem item = new JMenuItem(used ? I18n.t("layoutEditor.addAgain", name) : name);
                item.addActionListener(e -> addField(id));
                sub.add(item);
            }
            if (FieldCatalog.DATA.equals(group.id()))
                addDataFieldsItem(sub);
            sub.setEnabled(sub.getItemCount() > 0);
            menu.add(sub);
        }
        // Without data fields there is no group of them: the menu that makes the first ones.
        if (layout.data.isEmpty() && MailMerge.supports(layout.document)) {
            JMenu sub = new JMenu(I18n.t("layoutEditor.group." + FieldCatalog.DATA));
            addDataFieldsItem(sub);
            menu.add(sub);
        }
        menu.addSeparator();
        JMenuItem text = new JMenuItem(I18n.t("layoutEditor.addText"));
        text.addActionListener(e -> addText());
        menu.add(text);
        JMenuItem image = new JMenuItem(I18n.t("layoutEditor.addImage"));
        image.addActionListener(e -> addImage(chooseImage()));
        menu.add(image);
        JMenuItem svg = new JMenuItem(I18n.t("layoutEditor.importSvg"));
        svg.setToolTipText(I18n.t("layoutEditor.importSvg.tip"));
        svg.addActionListener(e -> addImage(importSvg()));
        menu.add(svg);
        if (layout.region(next) == null) {
            menu.addSeparator();
            JMenuItem body = new JMenuItem(I18n.t(next ? "layoutEditor.body.following" : "layoutEditor.body.page1"));
            body.addActionListener(e -> {
                layout.regions.add(new Region(next, next ? new Rect(25, 35, 165, 230) : new Rect(25, 100, 165, 165)));
                changed();
            });
            menu.add(body);
        }
        return menu;
    }

    /**
     * The item that edits the data fields, at the end of their menu.
     */
    private void addDataFieldsItem(JMenu sub) {
        if (sub.getItemCount() > 0)
            sub.addSeparator();
        JMenuItem edit = new JMenuItem(I18n.t("layoutEditor.dataFields"));
        edit.setToolTipText(I18n.t("layoutEditor.dataFields.tip"));
        edit.addActionListener(e -> editDataFields());
        sub.add(edit);
    }

    /**
     * Edits the data fields. A renamed field keeps its places: the elements and the texts that use it get the new
     * name. A removed field that is still used is reported by the check.
     */
    private void editDataFields() {
        DataFieldsDialog.Result r = DataFieldsDialog.edit(this, layout.data);
        if (r == null)
            return;
        r.renamed().forEach((from, to) -> renameField(FieldCatalog.DATA + "." + from, FieldCatalog.DATA + "." + to));
        layout.data.clear();
        layout.data.addAll(r.fields());
        changed();
        rebuildProperties();
    }

    /**
     * Gives a field another id in all elements, texts and labels.
     */
    private void renameField(String from, String to) {
        for (List<Element> elements : List.of(layout.fields, layout.parts)) {
            for (Element e : elements) {
                if (e.type == Element.Type.FIELD && from.equals(e.id))
                    e.id = to;
                if (e.type == Element.Type.TEXT)
                    e.text.replaceAll((lang, text) -> renameInText(text, from, to));
                if (e.label != null && e.label.text != null)
                    e.label.text = renameInText(e.label.text, from, to);
            }
        }
    }

    private static String renameInText(String text, String from, String to) {
        return text.replace("{" + from + "}", "{" + to + "}").replace("{" + from + ":", "{" + to + ":");
    }

    /**
     * True if the field is in the body or fixed on the shown page.
     */
    private boolean isUsedHere(String id) {
        for (Element e : layout.parts)
            if (id.equals(e.id))
                return true;
        for (Element e : layout.fields)
            if (id.equals(e.id) && e.next == next)
                return true;
        return false;
    }

    /**
     * Adds a field where the last selected element is, see {@link #place}. The body takes a field only once, and only
     * one that may flow; a field that may only flow always goes there.
     */
    private void addField(String id) {
        FieldDef f = layout.fields().field(id);
        boolean inBody = layout.parts.stream().anyMatch(e -> id.equals(e.id));
        boolean toPage = f.placement == FieldDef.Placement.FIXED_ONLY
                || (f.placement == FieldDef.Placement.ANY && (addToPage || inBody));
        place(Element.field(id), toPage, insertIndex(), 5);
    }

    /**
     * Puts a new element on the shown page or into the body, and selects it. If an element is selected there, the new
     * one comes right after it: in the body as the next part, on the page below it, with its width. Otherwise it goes
     * into the body at the index, or to the first free place on the page.
     *
     * @param height Its height on the page, if it is no block or QR code.
     */
    private void place(Element e, boolean toPage, int bodyIndex, double height) {
        Entry selected = list.getSelectedValue();
        Element after = selected == null || selected.isHeading() || selected.isRegion() ? null : selected.element();
        if (toPage) {
            e.next = next;
            int i = after != null && selected.fixed() && after.next == next ? layout.fields.indexOf(after) : -1;
            if (i >= 0 && after.rect != null) {
                Rect r = after.rect;
                e.rect = newRect(e, r.x(), r.y() + r.height(), r.width(), height);
                layout.fields.add(i + 1, e);
            } else {
                e.rect = defaultRect(e, height);
                layout.fields.add(e);
            }
        } else {
            int i = after != null && !selected.fixed() ? layout.parts.indexOf(after) : -1;
            layout.parts.add(i >= 0 ? i + 1 : bodyIndex, e);
        }
        select(new Entry(e, toPage, toPage && next));
        changed();
    }

    /**
     * New parts go before the closing text and signature at the end, if there are any.
     */
    private int insertIndex() {
        int i = layout.parts.size();
        while (i > 0 && layout.parts.get(i - 1).type != Element.Type.FIELD)
            --i;
        return i;
    }

    /**
     * The first region of an element on the shown page. It doesn't start where another one starts: only one of them
     * could be seen if both show the same field.
     *
     * @param height The height, if the element is not a block or a QR code.
     */
    private Rect defaultRect(Element element, double height) {
        return newRect(element, 25, next ? 20 : 30, 70, height);
    }

    /**
     * A region for an element on the shown page that starts at x, y; lower down if another one starts there, see
     * {@link #defaultRect}. A block is 20 mm high, a QR code square.
     */
    private Rect newRect(Element element, double x, double y, double width, double height) {
        FieldDef field = element.field(layout.fields());
        if (field != null && field.kind == FieldDef.Kind.BLOCK)
            height = 20;
        if (element.isCode(layout.fields())) {
            width = Element.DEFAULT_CODE_WIDTH;
            height = Element.DEFAULT_CODE_WIDTH;
        }
        if (element.isImageField(layout.fields())) {
            width = 40;
            height = 20;
        }
        for (int i = 0; i < layout.fields.size(); ++i) {
            Element e = layout.fields.get(i);
            if (e.next == next && e.rect.x() == x && e.rect.y() == y) {
                y += 5;
                // The elements before may start there.
                i = -1;
            }
        }
        return new Rect(x, y, width, height);
    }

    private void addText() {
        Element e = new Element();
        e.type = Element.Type.TEXT;
        e.text.put("de", "Mit freundlichen Grüßen");
        e.text.put("en", "Kind regards");
        place(e, addToPage, layout.parts.size(), 5);
    }

    /**
     * Adds an image element with a new picture.
     *
     * @param image Null if the user chose none: nothing happens.
     */
    private void addImage(LayoutImage image) {
        if (image == null)
            return;
        String name = "image1";
        for (int n = 1; layout.images.containsKey(name); ++n)
            name = "image" + n;
        try {
            layout.putImage(name, image);
        } catch (Layout.LayoutException ex) {
            JOptionPane.showMessageDialog(this, Errors.reason(ex), I18n.t("layoutEditor.name"), JOptionPane.ERROR_MESSAGE);
            return;
        }
        Element e = new Element();
        e.type = Element.Type.IMAGE;
        e.image = name;
        e.width = 40.0;
        // On a page: a region 40 mm wide, as high as the picture is then.
        double height = 20;
        try {
            BufferedImage preview = LayoutImages.preview(image);
            height = 40.0 * preview.getHeight() / preview.getWidth();
        } catch (IOException | RuntimeException ex) {
            Log.debug("Picture size: %s", ex.getMessage());
        }
        place(e, addToPage, layout.parts.size(), height);
    }

    /**
     * A message that may have text of a file: with line breaks, and never shown as HTML.
     */
    private static JTextArea message(String text) {
        JTextArea area = new JTextArea(text, 0, 45);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setEditable(false);
        area.setOpaque(false);
        area.setFont(UIManager.getFont("Label.font"));
        // As high as the text with this width.
        area.setSize(area.getPreferredSize().width, Short.MAX_VALUE);
        return area;
    }

    /**
     * Replaces the picture of an image element, for all elements with that picture.
     *
     * @param image Null if the user chose none: nothing happens.
     */
    private void replaceImage(Element e, LayoutImage image) {
        if (image == null)
            return;
        try {
            layout.putImage(e.image, image);
            // What was cut off belongs to the picture before. A vector picture has no resolution.
            List<Element> all = new ArrayList<>(layout.fields);
            all.addAll(layout.parts);
            for (Element other : all)
                if (e.image.equals(other.image)) {
                    other.crop = null;
                    if (image.isVector())
                        other.dpi = null;
                }
            changed();
            rebuildProperties();
        } catch (Layout.LayoutException ex) {
            JOptionPane.showMessageDialog(this, Errors.reason(ex), I18n.t("layoutEditor.name"), JOptionPane.ERROR_MESSAGE);
        }
    }

    /**
     * Lets the user choose an SVG or SVGZ and shows the import, see {@link SvgImportDialog}.
     *
     * @return The PDF made of it, null if none was chosen, the user cancelled, or it can't be used (reported).
     */
    private LayoutImage importSvg() {
        JFileChooser chooser = new JFileChooser(folder());
        chooser.setFileFilter(new FileNameExtensionFilter(I18n.t("layoutEditor.svgFiles"), "svg", "svgz"));
        chooser.setDialogTitle(I18n.t("layoutEditor.importSvg"));
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION)
            return null;
        Path file = chooser.getSelectedFile().toPath();
        try {
            if (Files.size(file) > SvgImport.MAX_BYTES) {
                JOptionPane.showMessageDialog(this, I18n.t("svg.tooLarge", SvgImport.MAX_BYTES / (1024 * 1024)),
                        I18n.t("layoutEditor.name"), JOptionPane.ERROR_MESSAGE);
                return null;
            }
            return SvgImportDialog.show(this, file.getFileName().toString(), Files.readAllBytes(file));
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, message(Errors.reason(ex)), I18n.t("layoutEditor.name"),
                    JOptionPane.ERROR_MESSAGE);
            return null;
        }
    }

    /**
     * Lets the user choose a PNG or JPEG. Tells that it is stored in the layout file.
     *
     * @return The picture, null if none was chosen or it can't be used (reported).
     */
    private LayoutImage chooseImage() {
        JFileChooser chooser = new JFileChooser(folder());
        chooser.setFileFilter(new FileNameExtensionFilter(I18n.t("layoutEditor.imageFiles"), "png", "jpg", "jpeg"));
        chooser.setDialogTitle(I18n.t("layoutEditor.addImage"));
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION)
            return null;
        Path file = chooser.getSelectedFile().toPath();
        try {
            byte[] data = Files.readAllBytes(file);
            if (data.length > Layout.MAX_IMAGE_BYTES) {
                JOptionPane.showMessageDialog(this, I18n.t("layout.imageTooLarge", file.getFileName(),
                        Layout.MAX_IMAGE_BYTES / (1024 * 1024)), I18n.t("layoutEditor.name"), JOptionPane.ERROR_MESSAGE);
                return null;
            }
            LayoutImage image = LayoutImages.of(file.getFileName().toString(), data);
            JOptionPane.showMessageDialog(this, I18n.t("layoutEditor.imageStored"), I18n.t("layoutEditor.name"),
                    JOptionPane.INFORMATION_MESSAGE);
            return image;
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, message(Errors.reason(ex)), I18n.t("layoutEditor.name"),
                    JOptionPane.ERROR_MESSAGE);
            return null;
        }
    }

    private void removeSelected() {
        Entry e = list.getSelectedValue();
        if (e == null) {
            // Several elements are selected on the page only.
            if (canvas.getSelection().size() > 1)
                areasRemoved(canvas.getSelection());
            return;
        }
        if (e.isRegion())
            layout.regions.removeIf(r -> r.next() == e.next());
        else if (e.fixed())
            layout.fields.remove(e.element());
        else
            layout.parts.remove(e.element());
        changed();
    }

    /**
     * Moves the selected part of the body up or down.
     */
    private void movePart(int direction) {
        Entry e = list.getSelectedValue();
        if (e == null || e.isRegion() || e.fixed())
            return;
        int i = layout.parts.indexOf(e.element());
        int j = i + direction;
        if (i < 0 || j < 0 || j >= layout.parts.size())
            return;
        layout.parts.set(i, layout.parts.get(j));
        layout.parts.set(j, e.element());
        changed();
    }

    private void select(Entry entry) {
        rebuildList();
        for (int i = 0; i < entries.size(); ++i)
            if (sameEntry(entries.get(i), entry)) {
                list.setSelectedIndex(i);
                list.ensureIndexIsVisible(i);
            }
    }

    // ---------------------------------------------------------------------------------------------- properties

    private void rebuildProperties() {
        properties.removeAll();
        pictureInfo = null;
        pictureElement = null;
        GridBagConstraints gc = constraints();
        Entry entry = list.getSelectedValue();
        if (entry == null && canvas.getSelection().size() > 1) {
            addRow(properties, gc, null, note(I18n.t("layoutEditor.multiSelection", canvas.getSelection().size())));
            List<Element> members = selectedElements();
            if (members.size() > 1) {
                JButton group = new JButton(I18n.t("layoutEditor.group.create"));
                group.setToolTipText(I18n.t("layoutEditor.group.create.tip"));
                group.addActionListener(a -> group(members));
                addRow(properties, gc, null, group);
            }
        } else if (entry == null) {
            addRow(properties, gc, null, note(I18n.t("layoutEditor.noSelection")));
        } else if (entry.isRegion()) {
            addRow(properties, gc, null, note(I18n.t("layoutEditor.body.tip")));
            if (!entry.next() && layout.region(true) == null)
                addRow(properties, gc, null, note(I18n.t("layoutEditor.body.derived")));
        } else {
            elementProperties(entry, gc);
        }
        gc.weighty = 1;
        addRow(properties, gc, null, new JPanel());
        properties.revalidate();
        properties.repaint();
    }

    private static JComponent note(String text) {
        JLabel l = new JLabel("<html><body style='width: 230px'>" + text + "</body></html>");
        l.setForeground(UIManager.getColor("Label.disabledForeground"));
        return l;
    }

    private void elementProperties(Entry entry, GridBagConstraints gc) {
        Element e = entry.element();
        FieldDef field = e.field(layout.fields());

        // Where: page 1, following pages, body.
        JComboBox<String> where = new JComboBox<>(new String[]{I18n.t("layoutEditor.place.page1"),
                I18n.t("layoutEditor.place.following"), I18n.t("layoutEditor.place.body")});
        where.setSelectedIndex(entry.fixed() ? (e.next ? 1 : 0) : 2);
        boolean fixedOnly = field != null && field.placement == FieldDef.Placement.FIXED_ONLY;
        boolean flowingOnly = field != null && field.placement == FieldDef.Placement.FLOWING_ONLY;
        where.setEnabled(!flowingOnly);
        where.addActionListener(a -> {
            int w = where.getSelectedIndex();
            if (w == 2 && fixedOnly) {
                where.setSelectedIndex(entry.fixed() && e.next ? 1 : 0);
                return;
            }
            moveElement(entry, w);
        });
        addRow(properties, gc, I18n.t("layoutEditor.place"), where);
        if (!entry.fixed())
            spaceProperty(e, gc);
        if (entry.fixed() && e.group != null) {
            long others = layout.fields.stream().filter(o -> o != e && e.group.equals(o.group)).count();
            JButton ungroup = new JButton(I18n.t("layoutEditor.group.dissolve"));
            ungroup.setToolTipText(I18n.t("layoutEditor.group.dissolve.tip"));
            Integer group = e.group;
            ungroup.addActionListener(a -> ungroup(group));
            JPanel row = new JPanel(new BorderLayout(6, 0));
            row.add(new JLabel(I18n.t("layoutEditor.group.members", group, others)), BorderLayout.CENTER);
            row.add(ungroup, BorderLayout.EAST);
            addRow(properties, gc, I18n.t("layoutEditor.group"), row);
        }

        if (e.type == Element.Type.TEXT) {
            // The text a field is inserted into: the last one that was used.
            JTextComponent[] target = new JTextComponent[1];
            JCheckBox template = new JCheckBox(I18n.t("layoutEditor.template"), e.template);
            for (String lang : new String[]{"de", "en"}) {
                JTextArea area = new JTextArea(e.text.getOrDefault(lang, ""), 2, 18);
                area.setLineWrap(true);
                area.setWrapStyleWord(true);
                onChange(area, () -> {
                    if (area.getText().isEmpty())
                        e.text.remove(lang);
                    else
                        e.text.put(lang, area.getText());
                    changedSoft();
                });
                area.addFocusListener(new FocusAdapter() {
                    @Override
                    public void focusGained(FocusEvent event) {
                        target[0] = area;
                    }
                });
                if (target[0] == null || lang.equals(language.getLanguage()))
                    target[0] = area;
                // Long texts, e.g. of a form letter, in a large window.
                Runnable large = () -> {
                    TextEditDialog.Result r = TextEditDialog.edit(this,
                            elementName(e) + " – " + I18n.t("layoutEditor.text." + lang), area.getText(),
                            template.isSelected(), layout, type, Locale.forLanguageTag(lang));
                    if (r == null)
                        return;
                    if (r.template() != template.isSelected())
                        template.doClick(0);
                    area.setText(r.text());
                };
                area.addMouseListener(new MouseAdapter() {
                    @Override
                    public void mouseClicked(MouseEvent event) {
                        if (event.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(event))
                            large.run();
                    }
                });
                JButton edit = new JButton("…");
                edit.setToolTipText(I18n.t("textEdit.open.tip"));
                edit.addActionListener(a -> large.run());
                JPanel textRow = new JPanel(new BorderLayout(4, 0));
                textRow.add(new JScrollPane(area), BorderLayout.CENTER);
                JPanel side = new JPanel(new BorderLayout());
                side.add(edit, BorderLayout.NORTH);
                textRow.add(side, BorderLayout.EAST);
                addRow(properties, gc, I18n.t("layoutEditor.text." + lang), textRow);
            }
            template.addActionListener(a -> {
                e.template = template.isSelected();
                changedSoft();
            });
            JButton insert = new JButton(I18n.t("template.text.insert"));
            insert.addActionListener(a -> {
                // Without it the field would be printed as it is.
                if (!template.isSelected())
                    template.doClick(0);
                FieldMenu.create(target[0], layout.fields()).show(insert, 0,
                        insert.getHeight());
            });
            addTemplateRow(gc, template, insert);
            if (!entry.fixed()) {
                JCheckBox split = new JCheckBox(I18n.t("layoutEditor.split"), e.split);
                split.setToolTipText(I18n.t("layoutEditor.split.tip"));
                split.addActionListener(a -> {
                    e.split = split.isSelected();
                    changedSoft();
                });
                addRow(properties, gc, null, split);
            }
        }
        if (e.type == Element.Type.IMAGE) {
            if (!entry.fixed()) {
                JSpinner width = new NumberSpinner(e.width == null ? 40.0 : e.width, 5.0, 200.0, 1.0);
                width.addChangeListener(c -> {
                    e.width = ((Number) width.getValue()).doubleValue();
                    changedSoft();
                });
                width.setToolTipText(I18n.t("layoutEditor.width.tip"));
                addRow(properties, gc, I18n.t("layoutEditor.width"), width);
            }
            imageProperties(e, gc);
            JButton replace = new JButton(I18n.t("layoutEditor.replaceImage"));
            replace.addActionListener(a -> replaceImage(e, chooseImage()));
            JButton replaceSvg = new JButton(I18n.t("layoutEditor.replaceSvg"));
            replaceSvg.setToolTipText(I18n.t("layoutEditor.importSvg.tip"));
            replaceSvg.addActionListener(a -> replaceImage(e, importSvg()));
            JPanel replaceRow = new JPanel(new GridLayout(1, 2, 4, 0));
            replaceRow.add(replace);
            replaceRow.add(replaceSvg);
            addRow(properties, gc, null, replaceRow);
        }
        if (e.isImageField(layout.fields())) {
            if (!entry.fixed()) {
                JSpinner width = new NumberSpinner(e.width == null ? 40.0 : e.width, 5.0, 200.0, 1.0);
                width.addChangeListener(c -> {
                    e.width = ((Number) width.getValue()).doubleValue();
                    changedSoft();
                });
                width.setToolTipText(I18n.t("layoutEditor.width.tip"));
                addRow(properties, gc, I18n.t("layoutEditor.width"), width);
            }
            imageProperties(e, gc);
            addRow(properties, gc, null, note(I18n.t("layoutEditor.imageField.tip")));
        }
        if (e.isCode(layout.fields())) {
            if (!entry.fixed()) {
                JSpinner width = new NumberSpinner(
                        e.width == null ? Element.DEFAULT_CODE_WIDTH : (double) e.width, Element.MIN_CODE_WIDTH,
                        Element.MAX_CODE_WIDTH, 1.0);
                width.addChangeListener(c -> {
                    e.width = ((Number) width.getValue()).doubleValue();
                    changedSoft();
                });
                addRow(properties, gc, I18n.t("layoutEditor.width"), width);
            }
            addRow(properties, gc, null, note(I18n.t("layoutEditor.code.tip")));
        }
        if (!e.isPicture(layout.fields()) && !e.isCode(layout.fields())) {
            JSpinner size = new NumberSpinner(e.size != null ? e.size : layout.fontSize, 5.0, 36.0, 0.5);
            size.addChangeListener(c -> {
                float v = ((Number) size.getValue()).floatValue();
                e.size = v == layout.fontSize ? null : v;
                changedSoft();
            });
            addRow(properties, gc, I18n.t("layoutEditor.size"), size);
            JCheckBox bold = new JCheckBox(I18n.t("layoutEditor.bold"), e.bold);
            bold.addActionListener(a -> {
                e.bold = bold.isSelected();
                changedSoft();
            });
            addRow(properties, gc, null, bold);
        }
        JComboBox<Element.Align> align = new JComboBox<>(Element.Align.values());
        align.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean isSelected, boolean hasFocus) {
                return super.getListCellRendererComponent(l, I18n.t("layoutEditor.align." + value), index, isSelected, hasFocus);
            }
        });
        align.setSelectedItem(e.align == null ? Element.Align.LEFT : e.align);
        align.addActionListener(a -> {
            Element.Align v = (Element.Align) align.getSelectedItem();
            e.align = v == Element.Align.LEFT ? null : v;
            changedSoft();
        });
        addRow(properties, gc, I18n.t("layoutEditor.align"), align);
        if (field != null && field.joinable) {
            JCheckBox single = new JCheckBox(I18n.t("layoutEditor.singleLine"), e.singleLine);
            single.addActionListener(a -> {
                e.singleLine = single.isSelected();
                changedSoft();
            });
            addRow(properties, gc, null, single);
        }
        if (field != null && field.kind != FieldDef.Kind.CODE && e.type == Element.Type.FIELD
                && (field.kind == FieldDef.Kind.LINE || field.kind == FieldDef.Kind.PAGE || field.joinable)) {
            JCheckBox close = new JCheckBox(I18n.t("layoutEditor.closeGap"), e.closeGap);
            close.setToolTipText(I18n.t("layoutEditor.closeGap.tip"));
            close.addActionListener(a -> {
                e.closeGap = close.isSelected();
                changedSoft();
            });
            addRow(properties, gc, null, close);
        }
        if (field != null && field.style == FieldDef.Style.TABLE) {
            JCheckBox header = new JCheckBox(I18n.t("layoutEditor.tableHeader"), layout.tableHeader);
            header.addActionListener(a -> {
                layout.tableHeader = header.isSelected();
                changedSoft();
            });
            addRow(properties, gc, null, header);
            tableProperties(gc);
        }
        if (field != null && field.style == FieldDef.Style.SUMS) {
            JSpinner line = lineSpinner(layout.tableStyle.totalsLine);
            line.addChangeListener(c -> {
                layout.tableStyle.totalsLine = ((Number) line.getValue()).floatValue();
                changedSoft();
            });
            addRow(properties, gc, I18n.t("layoutEditor.table.totalsLine"), line);
        }
        if (e.type == Element.Type.FIELD && field != null && !e.isCode(layout.fields())
                && !e.isImageField(layout.fields()))
            labelProperties(entry, field, gc);
        JButton remove = new JButton(I18n.t("layoutEditor.removeElement"));
        remove.addActionListener(a -> removeSelected());
        addRow(properties, gc, null, remove);
    }

    /**
     * How a picture is turned and how opaque it is; for a picture of the layout also its resolution and what is cut
     * off. A picture field gets its picture when the document is made, so it has neither.
     */
    private void imageProperties(Element e, GridBagConstraints gc) {
        JSpinner rotation = new NumberSpinner(e.rotation, -180.0, 180.0, 1.0);
        rotation.setToolTipText(I18n.t("layoutEditor.rotation.tip"));
        rotation.addChangeListener(c -> {
            e.rotation = ((Number) rotation.getValue()).doubleValue();
            changedSoft();
        });
        JButton quarter = new JButton("+90°");
        quarter.setToolTipText(I18n.t("layoutEditor.rotation.quarter.tip"));
        quarter.addActionListener(a -> rotation.setValue(Element.normalizedRotation(e.rotation + 90)));
        JPanel row = new JPanel(new BorderLayout(6, 0));
        row.add(rotation, BorderLayout.CENTER);
        row.add(quarter, BorderLayout.EAST);
        addRow(properties, gc, I18n.t("layoutEditor.rotation"), row);

        JSpinner opacity = new NumberSpinner(e.opacity, Element.MIN_OPACITY, 100, 5);
        opacity.setToolTipText(I18n.t("layoutEditor.opacity.tip"));
        opacity.addChangeListener(c -> {
            e.opacity = (Integer) opacity.getValue();
            changedSoft();
        });
        addRow(properties, gc, I18n.t("layoutEditor.opacity"), opacity);
        if (e.type != Element.Type.IMAGE)
            return;

        if (!isVector(e))
            addRow(properties, gc, I18n.t("layoutEditor.dpi"), resolution(e));
        pictureInfo = new JLabel();
        pictureInfo.setForeground(UIManager.getColor("Label.disabledForeground"));
        pictureElement = e;
        showPictureInfo();
        addRow(properties, gc, null, pictureInfo);

        JButton crop = new JButton(I18n.t("layoutEditor.crop"));
        crop.setToolTipText(I18n.t("layoutEditor.crop.tip"));
        crop.addActionListener(a -> cropImage(e));
        addRow(properties, gc, null, crop);
    }

    private boolean isVector(Element e) {
        LayoutImage image = layout.images.get(e.image);
        return image != null && image.isVector();
    }

    private JComboBox<Integer> resolution(Element e) {
        // Null is the original resolution.
        JComboBox<Integer> dpi = new JComboBox<>(new Integer[]{null, 300, 200, 150, 100});
        if (e.dpi != null && ((DefaultComboBoxModel<Integer>) dpi.getModel()).getIndexOf(e.dpi) < 0)
            dpi.addItem(e.dpi);
        dpi.setSelectedItem(e.dpi);
        dpi.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean isSelected, boolean hasFocus) {
                return super.getListCellRendererComponent(l, value == null ? I18n.t("layoutEditor.dpi.original")
                        : value + " dpi", index, isSelected, hasFocus);
            }
        });
        dpi.setToolTipText(I18n.t("layoutEditor.dpi.tip"));
        dpi.addActionListener(a -> {
            e.dpi = (Integer) dpi.getSelectedItem();
            changedSoft();
        });
        return dpi;
    }

    /**
     * Shows how much the selected picture takes in the document of the preview, nothing if it isn't in it.
     */
    private void showPictureInfo() {
        if (pictureInfo == null)
            return;
        String text = " ";
        for (PictureSize p : pictures)
            if (p.name().equals(pictureElement.image) && Objects.equals(p.crop(), pictureElement.crop)) {
                if (isVector(pictureElement)) {
                    text = I18n.t("layoutEditor.vector", kilobytes(p.bytes()));
                    break;
                }
                text = "<html>" + I18n.t("layoutEditor.dpi.size", String.valueOf(p.width()),
                        String.valueOf(p.height()), kilobytes(p.bytes()));
                if (p.embeddedWidth() < p.width())
                    text += "<br>" + I18n.t("layoutEditor.dpi.reduced", String.valueOf(p.embeddedWidth()),
                            String.valueOf(p.embeddedHeight()), kilobytes(p.embeddedBytes()));
                else if (pictureElement.dpi != null)
                    text += "<br>" + I18n.t("layoutEditor.dpi.unchanged");
                text += "</html>";
            }
        pictureInfo.setText(text);
    }

    private static String kilobytes(long bytes) {
        return String.valueOf((bytes + 1023) / 1024);
    }

    private void cropImage(Element e) {
        LayoutImage image = layout.images.get(e.image);
        if (image == null) {
            JOptionPane.showMessageDialog(this, I18n.t("template.check.missingImage"),
                    I18n.t("layoutEditor.name"), JOptionPane.ERROR_MESSAGE);
            return;
        }
        try {
            BufferedImage picture = LayoutImages.preview(image);
            Crop crop = CropDialog.show(this, picture, e.crop);
            if (!Objects.equals(crop, e.crop)) {
                e.crop = crop;
                changedSoft();
            }
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, I18n.t("template.fit.image", e.name(), Errors.reason(ex)),
                    I18n.t("layoutEditor.name"), JOptionPane.ERROR_MESSAGE);
        }
    }

    /**
     * The check box to fill in the fields of a text, and the button to insert one.
     */
    private void addTemplateRow(GridBagConstraints gc, JCheckBox template, JButton insert) {
        template.setToolTipText(I18n.t("layoutEditor.template.tip"));
        insert.setToolTipText(I18n.t("template.text.insert.tip"));
        // The selection in the text is replaced, so it must stay visible.
        insert.setFocusable(false);
        addRow(properties, gc, null, optionRow(template, insert));
    }

    /**
     * The space above an element of the body: the default, or its own one.
     */
    private void spaceProperty(Element e, GridBagConstraints gc) {
        JCheckBox own = new JCheckBox(I18n.t("layoutEditor.space"), e.spaceBefore != null);
        own.setToolTipText(I18n.t("layoutEditor.space.tip", Element.DEFAULT_SPACE));
        JSpinner space = new NumberSpinner(
                e.spaceBefore != null ? (double) e.spaceBefore : Element.DEFAULT_SPACE, 0.0, Element.MAX_SPACE, 0.5);
        // Without an own space it would show a wrong value: the default depends on the element before.
        space.setVisible(own.isSelected());
        own.addActionListener(a -> {
            if (own.isSelected())
                e.spaceBefore = ((Number) space.getValue()).doubleValue();
            else
                e.spaceBefore = null;
            space.setVisible(own.isSelected());
            changedSoft();
        });
        space.addChangeListener(c -> {
            // A typed value is also taken over when the field loses the focus because it was switched off.
            if (!own.isSelected())
                return;
            e.spaceBefore = ((Number) space.getValue()).doubleValue();
            changedSoft();
        });
        addRow(properties, gc, null, optionRow(own, space));
    }

    /**
     * The lines and backgrounds of the table of items.
     */
    private void tableProperties(GridBagConstraints gc) {
        TableStyle style = layout.tableStyle;
        JSpinner headerLine = lineSpinner(style.headerLine);
        headerLine.addChangeListener(c -> {
            style.headerLine = ((Number) headerLine.getValue()).floatValue();
            changedSoft();
        });
        addRow(properties, gc, I18n.t("layoutEditor.table.headerLine"), headerLine);
        JSpinner rowLine = lineSpinner(style.rowLine);
        rowLine.addChangeListener(c -> {
            style.rowLine = ((Number) rowLine.getValue()).floatValue();
            changedSoft();
        });
        addRow(properties, gc, I18n.t("layoutEditor.table.rowLine"), rowLine);
        JSpinner endLine = lineSpinner(style.endLine);
        endLine.setToolTipText(I18n.t("layoutEditor.table.endLine.tip"));
        endLine.addChangeListener(c -> {
            style.endLine = ((Number) endLine.getValue()).floatValue();
            changedSoft();
        });
        addRow(properties, gc, I18n.t("layoutEditor.table.endLine"), endLine);

        JCheckBox headerBackground = new JCheckBox(I18n.t("layoutEditor.table.headerBackground"),
                style.headerBackground != null);
        JButton headerColor = new JButton(I18n.t("layoutEditor.table.color"));
        headerColor.setEnabled(style.headerBackground != null);
        headerBackground.addActionListener(a -> {
            style.headerBackground = headerBackground.isSelected() ? TableStyle.DEFAULT_BACKGROUND : null;
            headerColor.setEnabled(headerBackground.isSelected());
            changedSoft();
        });
        headerColor.addActionListener(a -> {
            style.headerBackground = chooseBackground(style.headerBackground);
            changedSoft();
        });
        addRow(properties, gc, null, optionRow(headerBackground, headerColor));

        JCheckBox rowBackground = new JCheckBox(I18n.t("layoutEditor.table.rowBackground"),
                style.rowBackground != null);
        JButton rowColor = new JButton(I18n.t("layoutEditor.table.color"));
        rowColor.setEnabled(style.rowBackground != null);
        JCheckBox alternate = new JCheckBox(I18n.t("layoutEditor.table.alternate"), style.alternate);
        alternate.setEnabled(style.rowBackground != null);
        rowBackground.addActionListener(a -> {
            style.rowBackground = rowBackground.isSelected() ? TableStyle.DEFAULT_BACKGROUND : null;
            rowColor.setEnabled(rowBackground.isSelected());
            alternate.setEnabled(rowBackground.isSelected());
            changedSoft();
        });
        rowColor.addActionListener(a -> {
            style.rowBackground = chooseBackground(style.rowBackground);
            changedSoft();
        });
        alternate.addActionListener(a -> {
            style.alternate = alternate.isSelected();
            changedSoft();
        });
        addRow(properties, gc, null, optionRow(rowBackground, rowColor));
        addRow(properties, gc, null, alternate);

        JSpinner overhang = new NumberSpinner(style.overhang, 0.0, TableStyle.MAX_OVERHANG, 0.5);
        overhang.setToolTipText(I18n.t("layoutEditor.table.overhang.tip"));
        overhang.addChangeListener(c -> {
            style.overhang = ((Number) overhang.getValue()).doubleValue();
            changedSoft();
        });
        addRow(properties, gc, I18n.t("layoutEditor.table.overhang"), overhang);
    }

    /**
     * A field for the width of a line in points. The value is rounded, 0.6f would be 0.6000000238418579.
     */
    private static JSpinner lineSpinner(float width) {
        JSpinner spinner = new NumberSpinner(Math.round(width * 100) / 100.0, 0.0, TableStyle.MAX_LINE, 0.1);
        spinner.setToolTipText(I18n.t("layoutEditor.table.line.tip"));
        return spinner;
    }

    private static JComponent optionRow(JCheckBox on, JComponent setting) {
        JPanel row = new JPanel(new BorderLayout(6, 0));
        row.add(on, BorderLayout.CENTER);
        row.add(setting, BorderLayout.EAST);
        return row;
    }

    /**
     * Lets the user choose a colour.
     *
     * @return The colour (always opaque), the current one if the user cancelled.
     */
    private Color chooseBackground(Color current) {
        Color chosen = JColorChooser.showDialog(this, I18n.t("layoutEditor.table.colorTitle"), current);
        return chosen == null ? current : new Color(chosen.getRGB());
    }

    private void labelProperties(Entry entry, FieldDef field, GridBagConstraints gc) {
        Element e = entry.element();
        JLabel caption = new JLabel(I18n.t("layoutEditor.label"));
        caption.setFont(caption.getFont().deriveFont(Font.BOLD));
        gc.gridx = 0;
        gc.gridwidth = 2;
        gc.insets = new Insets(10, 4, 2, 4);
        properties.add(caption, gc);
        gc.insets = new Insets(2, 4, 2, 4);
        gc.gridy++;
        gc.gridwidth = 1;

        JCheckBox shown = new JCheckBox(I18n.t("layoutEditor.label.shown"), e.isLabelShown(layout.fields()));
        shown.setToolTipText(I18n.t("layoutEditor.label.shown.tip"));
        shown.addActionListener(a -> {
            // Added again: with the default text at the default place.
            e.label = new Label(shown.isSelected());
            changed();
        });
        addRow(properties, gc, null, shown);
        if (!e.isLabelShown(layout.fields()))
            return;
        JTextField text = new JTextField(e.label != null && e.label.text != null ? e.label.text : "", 14);
        if (e.type == Element.Type.FIELD)
            text.putClientProperty("JTextField.placeholderText",
                    layout.fields().label(e.id, language));
        text.setToolTipText(I18n.t("layoutEditor.label.text.tip",
                layout.fields().label(e.id, language)));
        onChange(text, () -> {
            label(e).text = text.getText().isBlank() ? null : text.getText();
            changedSoft();
        });
        addRow(properties, gc, I18n.t("layoutEditor.label.text"), text);
        JCheckBox template = new JCheckBox(I18n.t("layoutEditor.template"), e.label != null && e.label.template);
        template.addActionListener(a -> {
            label(e).template = template.isSelected();
            changedSoft();
        });
        JButton insert = new JButton(I18n.t("template.text.insert"));
        insert.addActionListener(a -> {
            if (!template.isSelected())
                template.doClick(0);
            FieldMenu.create(text, layout.fields()).show(insert, 0, insert.getHeight());
        });
        addTemplateRow(gc, template, insert);
        if (entry.fixed()) {
            JCheckBox own = new JCheckBox(I18n.t("layoutEditor.label.own"), e.label != null && e.label.rect != null);
            own.setToolTipText(I18n.t("layoutEditor.label.own.tip"));
            own.addActionListener(a -> {
                Label l = label(e);
                if (own.isSelected()) {
                    Rect r = e.rect;
                    double w = Math.min(35, Math.max(10, r.x() - 2));
                    l.rect = new Rect(Math.max(0, r.x() - w - 1), r.y(), w, Math.max(r.height(), 5));
                } else {
                    l.rect = null;
                }
                changed();
            });
            addRow(properties, gc, null, own);
            if (e.type == Element.Type.FIELD && !e.isCode(layout.fields())) {
                JButton asText = new JButton(I18n.t("layoutEditor.label.asText"));
                asText.setToolTipText(I18n.t("layoutEditor.label.asText.tip"));
                asText.addActionListener(a -> labelsToTexts(e));
                addRow(properties, gc, null, asText);
            }
        } else if (field.kind == FieldDef.Kind.LINE || field.kind == FieldDef.Kind.PAGE || e.singleLine) {
            JComboBox<Label.Position> position = new JComboBox<>(Label.Position.values());
            position.setRenderer(new DefaultListCellRenderer() {
                @Override
                public Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean isSelected, boolean hasFocus) {
                    return super.getListCellRendererComponent(l, I18n.t("layoutEditor.label.position." + value), index,
                            isSelected, hasFocus);
                }
            });
            position.setSelectedItem(e.label == null || e.label.position == null ? Label.Position.LEFT : e.label.position);
            position.addActionListener(a -> {
                Label.Position p = (Label.Position) position.getSelectedItem();
                label(e).position = p == Label.Position.LEFT ? null : p;
                changedSoft();
            });
            addRow(properties, gc, I18n.t("layoutEditor.label.position"), position);
        }
        if (!entry.fixed()) {
            JSpinner dx = new NumberSpinner(e.label == null ? 0.0 : e.label.dx, -50.0, 150.0, 0.5);
            dx.setToolTipText(I18n.t("layoutEditor.label.dx.tip"));
            dx.addChangeListener(c -> {
                label(e).dx = ((Number) dx.getValue()).doubleValue();
                changedSoft();
            });
            addRow(properties, gc, I18n.t("layoutEditor.label.dx"), dx);
        }
    }

    /**
     * Replaces the label of a fixed field (and of the fields of its column) by text elements, see
     * {@link com.bw.ardenner.template.Overlay#labelsToTexts}. The field stays selected; its group moves with it.
     */
    private void labelsToTexts(Element e) {
        try {
            List<Element> texts = com.bw.ardenner.template.Overlay.labelsToTexts(layout, e);
            if (texts.isEmpty())
                return;
        } catch (IOException ex) {
            Log.exception(ex);
            JOptionPane.showMessageDialog(this, I18n.t("layoutEditor.labels.failed", Errors.reason(ex)),
                    I18n.t("layoutEditor.name"), JOptionPane.ERROR_MESSAGE);
            return;
        }
        changed();
    }

    /**
     * The label of a field, created with the defaults if the layout has none.
     */
    private Label label(Element e) {
        if (e.label == null)
            e.label = new Label(e.isLabelShown(layout.fields()));
        return e.label;
    }

    /**
     * Moves an element to page 1 (0), the following pages (1) or the body (2).
     */
    private void moveElement(Entry entry, int where) {
        Element e = entry.element();
        if (entry.fixed())
            layout.fields.remove(e);
        else
            layout.parts.remove(e);
        if (where == 2) {
            e.rect = null;
            e.next = false;
            if (e.label != null)
                e.label.rect = null;
            layout.parts.add(insertIndex(), e);
        } else {
            boolean wasNext = next;
            next = where == 1;
            e.next = next;
            e.spaceBefore = null;
            if (e.rect == null)
                e.rect = defaultRect(e, 8);
            next = wasNext;
            layout.fields.add(e);
        }
        select(new Entry(e, where != 2, where == 1));
        changed();
    }

    private static void onChange(javax.swing.text.JTextComponent field, Runnable r) {
        field.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                r.run();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                r.run();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                r.run();
            }
        });
    }

    // ---------------------------------------------------------------------------------------------- page

    /**
     * The check box and the form of the envelope window. Only a help on the screen: it is remembered for the user, not
     * in the template, and never printed.
     */
    private JComponent envelopeWindow() {
        Preferences prefs = Preferences.getInstance();
        envelope.setSelected(prefs.getBoolean(Preferences.USER_PREF_ENVELOPE_WINDOW, false));
        envelope.setToolTipText(I18n.t("layoutEditor.envelope.tip"));
        envelopeForm.setSelectedItem("A".equals(prefs.getString(Preferences.USER_PREF_ENVELOPE_FORM, null))
                ? Layout.Form.A : Layout.Form.B);
        envelopeForm.setRenderer(formRenderer());
        envelopeForm.setToolTipText(I18n.t("layoutEditor.envelope.form.tip", Layout.Form.A.addressTop,
                Layout.Form.B.addressTop));
        envelope.addActionListener(e -> {
            prefs.set(Preferences.USER_PREF_ENVELOPE_WINDOW, envelope.isSelected());
            showEnvelopeWindow();
        });
        envelopeForm.addActionListener(e -> {
            prefs.set(Preferences.USER_PREF_ENVELOPE_FORM, ((Layout.Form) envelopeForm.getSelectedItem()).name());
            showEnvelopeWindow();
        });
        showEnvelopeWindow();
        JPanel row = new JPanel(new BorderLayout(6, 0));
        row.add(envelope, BorderLayout.CENTER);
        row.add(envelopeForm, BorderLayout.EAST);
        return row;
    }

    private void showEnvelopeWindow() {
        envelopeForm.setEnabled(envelope.isSelected());
        canvas.setEnvelopeWindow(envelope.isSelected() ? (Layout.Form) envelopeForm.getSelectedItem() : null);
    }

    /**
     * Shows a form of DIN 5008 as "Form A", other values as they are.
     */
    private static DefaultListCellRenderer formRenderer() {
        return new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean isSelected,
                                                          boolean hasFocus) {
                String text = value instanceof Layout.Form f ? I18n.t("layoutEditor.foldMarks.form", f.name())
                        : String.valueOf(value);
                return super.getListCellRendererComponent(l, text, index, isSelected, hasFocus);
            }
        };
    }

    private void showPage(boolean following) {
        if (next == following)
            return;
        // The selected regions are on the other page.
        canvas.select(-1);
        next = following;
        // Also when the page is changed by selecting an element of the other page.
        (following ? this.following : page1).setSelected(true);
        placements = List.of();
        rebuildAreas();
        renderPreview();
    }

    /**
     * Shows the regions of the layout on the shown page, and the labels and flowing parts the last preview drew.
     */
    private void rebuildAreas() {
        // The same regions stay selected, also if their indices change. If one of them is gone, none is.
        List<Shown> selected = new ArrayList<>();
        for (int i : canvas.getSelection())
            if (i < shown.size())
                selected.add(shown.get(i));
        shown.clear();
        List<ViewArea> areas = new ArrayList<>();
        List<LayoutCanvas.Kind> kinds = new ArrayList<>();
        List<String> names = new ArrayList<>();
        Region body = layout.region(next);
        if (body != null)
            add(areas, kinds, names, new Shown(LayoutCanvas.Kind.BODY, null, null), body.rect().toPoints(),
                    I18n.t(next ? "layoutEditor.body.following" : "layoutEditor.body.page1"));
        for (Element e : layout.fields) {
            if (e.next != next || e.rect == null)
                continue;
            add(areas, kinds, names, new Shown(LayoutCanvas.Kind.FIELD, e, null), e.rect.toPoints(), elementName(e));
            if (e.isLabelShown(layout.fields()) && e.label != null && e.label.rect != null)
                add(areas, kinds, names, new Shown(LayoutCanvas.Kind.LABEL_RECT, e, null), e.label.rect.toPoints(),
                        I18n.t("layoutEditor.label") + ": " + elementName(e));
        }
        for (Placement p : placements) {
            List<Element> from = p.fixed() ? layout.fields : layout.parts;
            if (p.index() < 0 || p.index() >= from.size())
                continue;
            Element e = from.get(p.index());
            LayoutCanvas.Kind kind;
            if (p.fixed()) {
                if (!p.label() || (e.label != null && e.label.rect != null))
                    continue;
                kind = LayoutCanvas.Kind.LABEL_PLACED;
            } else {
                kind = p.label() ? LayoutCanvas.Kind.FLOW_LABEL : LayoutCanvas.Kind.FLOW_VALUE;
            }
            String name = p.label() ? I18n.t("layoutEditor.label") + ": " + elementName(e) : elementName(e);
            add(areas, kinds, names, new Shown(kind, e, p.area()), p.area(), name);
        }
        List<Integer> selection = new ArrayList<>();
        for (Shown s : selected)
            for (int i = 0; i < shown.size(); ++i)
                if (shown.get(i).kind() == s.kind() && shown.get(i).element() == s.element())
                    selection.add(i);
        if (selection.size() != selected.size())
            selection.clear();
        updating = true;
        try {
            canvas.setRegions(areas, kinds, names);
            canvas.setSelection(selection);
            canvas.setGuides(layout.guides, next);
        } finally {
            updating = false;
        }
        updateCompanions();
        // The properties told that several were selected.
        if (selected.size() > 1 && selection.isEmpty())
            rebuildProperties();
    }

    // ---------------------------------------------------------------------------------------------- groups

    /**
     * The other elements of the group of the selected one move with it on the page.
     */
    private void updateCompanions() {
        List<Integer> companions = new ArrayList<>();
        int i = canvas.getSelected();
        if (i >= 0 && i < shown.size() && shown.get(i).kind() == LayoutCanvas.Kind.FIELD) {
            Integer group = shown.get(i).element().group;
            for (int k = 0; group != null && k < shown.size(); ++k)
                if (k != i && shown.get(k).kind() == LayoutCanvas.Kind.FIELD
                        && group.equals(shown.get(k).element().group))
                    companions.add(k);
        }
        canvas.setCompanions(companions);
    }

    /**
     * The elements of the page that are selected on the canvas, without the body and the labels.
     */
    private List<Element> selectedElements() {
        List<Element> result = new ArrayList<>();
        for (int i : canvas.getSelection())
            if (i < shown.size() && shown.get(i).kind() == LayoutCanvas.Kind.FIELD
                    && !result.contains(shown.get(i).element()))
                result.add(shown.get(i).element());
        return result;
    }

    /**
     * Puts elements into a new group; the groups they were in join it.
     */
    private void group(List<Element> members) {
        int id = 1;
        Set<Integer> joined = new HashSet<>();
        for (Element e : layout.fields) {
            if (e.group != null)
                id = Math.max(id, e.group + 1);
            if (e.group != null && members.contains(e))
                joined.add(e.group);
        }
        for (Element e : layout.fields)
            if (members.contains(e) || (e.group != null && joined.contains(e.group)))
                e.group = id;
        changed();
    }

    private void ungroup(Integer group) {
        for (Element e : layout.fields)
            if (group.equals(e.group))
                e.group = null;
        changed();
    }

    /**
     * A group needs two elements on the page; a flowing element is in none.
     */
    private void cleanGroups() {
        for (Element e : layout.parts)
            e.group = null;
        Map<Integer, Integer> members = new HashMap<>();
        for (Element e : layout.fields)
            if (e.group != null)
                members.merge(e.group, 1, Integer::sum);
        for (Element e : layout.fields)
            if (e.group != null && members.get(e.group) < 2)
                e.group = null;
    }

    private void add(List<ViewArea> areas, List<LayoutCanvas.Kind> kinds, List<String> names, Shown s,
                     Rectangle2D area, String name) {
        shown.add(s);
        areas.add(new ViewArea(area));
        kinds.add(s.kind());
        names.add(name);
    }

    private static double mm(double points) {
        return Math.round(Rect.toMm(points) * 10) / 10.0;
    }

    private static Rect toRect(Rectangle2D r) {
        return new Rect(mm(r.getX()), mm(r.getY()), Math.max(1, mm(r.getWidth())), Math.max(1, mm(r.getHeight())));
    }

    /**
     * A region of the canvas was moved or resized.
     */
    private void areaChanged(int index, Rectangle2D area) {
        if (index < 0 || index >= shown.size())
            return;
        Shown s = shown.get(index);
        Element e = s.element();
        switch (s.kind()) {
            case BODY -> {
                layout.regions.removeIf(r -> r.next() == next);
                layout.regions.add(new Region(next, toRect(area)));
            }
            case FIELD -> e.rect = toRect(area);
            case LABEL_RECT -> label(e).rect = toRect(area);
            case LABEL_PLACED -> {
                // The label leaves the region of its field: it gets its own rectangle, a little wider than the text.
                // Its text starts at the upper left corner, so it stays where it was dropped (or has snapped).
                Rectangle2D r = new Rectangle2D.Double(area.getX(), area.getY(), area.getWidth() + Rect.toPoints(2),
                        area.getHeight() + 2);
                label(e).rect = toRect(r);
            }
            case FLOW_LABEL -> {
                FieldDef f = e.field(layout.fields());
                if (f != null && f.kind == FieldDef.Kind.TABLE)
                    break;
                Label l = label(e);
                l.dx = mm(Rect.toPoints(l.dx) + area.getX() - s.drawn().getX());
                double dy = area.getY() - s.drawn().getY();
                boolean line = f != null && (f.kind == FieldDef.Kind.LINE || f.kind == FieldDef.Kind.PAGE
                        || e.singleLine);
                if (line && dy < -s.drawn().getHeight() / 2)
                    l.position = Label.Position.ABOVE;
                else if (line && dy > s.drawn().getHeight() / 2)
                    l.position = null;
            }
            case FLOW_VALUE -> {
                // Flowing parts are placed by the body; the order is changed in the list.
            }
        }
        changed();
    }

    /**
     * Several regions of the canvas were moved together. All are moved by the same rounded distance, so their
     * distances to each other don't change.
     *
     * @param dx The distance in points.
     */
    private void areasMoved(List<Integer> indices, double dx, double dy) {
        double x = mm(dx), y = mm(dy);
        for (int index : indices) {
            if (index >= shown.size())
                continue;
            Shown s = shown.get(index);
            Element e = s.element();
            switch (s.kind()) {
                case BODY -> {
                    Rect r = moved(layout.region(next).rect(), x, y);
                    layout.regions.removeIf(region -> region.next() == next);
                    layout.regions.add(new Region(next, r));
                }
                case FIELD -> e.rect = moved(e.rect, x, y);
                case LABEL_RECT -> e.label.rect = moved(e.label.rect, x, y);
                default -> {
                    // The others have no rectangle of their own, they can't be selected together.
                }
            }
        }
        changed();
    }

    private static Rect moved(Rect r, double x, double y) {
        return new Rect(Math.round((r.x() + x) * 100) / 100.0, Math.round((r.y() + y) * 100) / 100.0, r.width(),
                r.height());
    }

    /**
     * Delete on a region of the canvas: an element is removed, a label is deleted.
     */
    private void areaRemoved(int index) {
        areasRemoved(List.of(index));
    }

    private void areasRemoved(List<Integer> indices) {
        for (int index : indices) {
            if (index < 0 || index >= shown.size())
                continue;
            Shown s = shown.get(index);
            switch (s.kind()) {
                case BODY -> layout.regions.removeIf(r -> r.next() == next);
                case FIELD -> layout.fields.remove(s.element());
                case LABEL_RECT, LABEL_PLACED, FLOW_LABEL -> s.element().label = new Label(false);
                case FLOW_VALUE -> layout.parts.remove(s.element());
            }
        }
        canvas.select(-1);
        changed();
    }

    // ---------------------------------------------------------------------------------------------- preview

    /**
     * A change of the structure: the list, the areas and the preview are made again.
     */
    private void changed() {
        cleanGroups();
        dirty = true;
        savedNote.setText("");
        rebuildList();
        placements = List.of();
        rebuildAreas();
        previewTimer.restart();
    }

    /**
     * A change of a property: only the areas and the preview.
     */
    private void changedSoft() {
        dirty = true;
        savedNote.setText("");
        list.repaint();
        rebuildAreas();
        previewTimer.restart();
    }

    /**
     * @param layout The copy of the layout that was checked and printed, the problems refer to its elements.
     */
    private record Rendered(BufferedImage image, List<Placement> placements, List<PictureSize> pictures,
                            List<Problem> problems, Layout layout) {
    }

    /**
     * The problem with the element of the edited layout instead of the one of the copy.
     *
     * @param copy   The copy of the layout.
     * @param fields The elements of {@link Layout#fields} when the copy was made.
     * @param parts  The elements of {@link Layout#parts} when the copy was made.
     */
    private static Problem withEdited(Problem p, Layout copy, List<Element> fields, List<Element> parts) {
        int field = copy.fields.indexOf(p.source());
        int part = copy.parts.indexOf(p.source());
        Element element = field >= 0 ? fields.get(field) : part >= 0 ? parts.get(part) : null;
        return new Problem(p.severity(), p.message(), p.element(), p.page(), element);
    }

    /**
     * A busy cursor and disabled controls instead of a text in the tool bar: a text changes the size of the bar and
     * moves its controls.
     */
    private void setRendering(boolean on) {
        Component field = sampleItems.getEditor().getComponent(0);
        if (on && field.isFocusOwner())
            spinnerHadFocus = true;
        setCursor(Cursor.getPredefinedCursor(on ? Cursor.WAIT_CURSOR : Cursor.DEFAULT_CURSOR));
        sample.setEnabled(!on);
        page1.setEnabled(!on);
        following.setEnabled(!on);
        sampleItems.setEnabled(!on && sample.isSelected());
        if (!on && spinnerHadFocus) {
            spinnerHadFocus = false;
            field.requestFocusInWindow();
        }
    }

    private boolean spinnerHadFocus;

    /**
     * Renders the shown page in the background: with the sample, or the template page alone.
     */
    private void renderPreview() {
        previewTimer.stop();
        final int gen = ++generation;
        final byte[] json = layout.toJson();
        final List<Element> fields = List.copyOf(layout.fields);
        final List<Element> parts = List.copyOf(layout.parts);
        final boolean following = next;
        final boolean withSample = sample.isSelected();
        final int count = (Integer) sampleItems.getValue();
        final Locale lang = language;
        final double dpi = neededDpi();
        final boolean withPassword = password != null;
        setRendering(true);
        new SwingWorker<Rendered, Void>() {
            @Override
            protected Rendered doInBackground() throws Exception {
                Layout copy = Layout.fromJson(json);
                List<Problem> found = new ArrayList<>(type.check(template, copy));
                if (copy.region(true) == null && !copy.parts.isEmpty())
                    found.add(new Problem(Problem.Severity.INFO, I18n.t("layoutEditor.body.derived"), null));
                // A picture may be a signature: anyone who has the file could use it.
                if (!withPassword && !copy.images.isEmpty())
                    found.add(new Problem(Problem.Severity.INFO, I18n.t("template.password.hint"), null));
                // The preview needs a following page even if the user hasn't chosen its source yet.
                if (copy.continuation == null && templatePages < 2)
                    copy.continuation = Layout.Continuation.PAGE1;
                if (!withSample)
                    return new Rendered(templatePage(copy, following, dpi), List.of(), List.of(), found, copy);
                DocumentContent content = type.sample(following,
                        following ? Math.max(count, ITEMS_FOLLOWING_PAGES) : count, lang);
                MailMerge.sample(copy, content, lang);
                TemplateEngine.Result r = TemplateEngine.render(template, copy, content, lang,
                        PdfStandardProfile.PDFA_3U);
                found.addAll(r.problems());
                if (r.pdf() == null)
                    return new Rendered(templatePage(copy, following, dpi), List.of(), List.of(), found, copy);
                try (PDDocument doc = Loader.loadPDF(r.pdf())) {
                    int page = following ? Math.min(1, doc.getNumberOfPages() - 1) : 0;
                    BufferedImage image = new PDFRenderer(doc).renderImageWithDPI(page, (float) dpi);
                    List<Placement> onPage = r.placements().stream().filter(p -> p.page() == page + 1).toList();
                    return new Rendered(image, onPage, r.pictures(), found, copy);
                }
            }

            @Override
            protected void done() {
                if (gen != generation)
                    return;
                setRendering(false);
                Rendered r;
                try {
                    r = get();
                } catch (Exception e) {
                    Log.exception(e);
                    problems.clear();
                    problems.addElement(new Problem(Problem.Severity.ERROR,
                            I18n.t("layoutEditor.previewFailed", Errors.reason(e)), null));
                    return;
                }
                // The zoom stays, also if the page has another size than the one before.
                canvas.setImage(r.image(), dpi / 72.0);
                updateRulers();
                placements = r.placements();
                pictures = r.pictures();
                showPictureInfo();
                rebuildAreas();
                problems.clear();
                for (Problem p : r.problems())
                    problems.addElement(withEdited(p, r.layout(), fields, parts));
            }
        }.execute();
    }

    /**
     * The page of the template that the shown page is made from, without the sample.
     */
    private BufferedImage templatePage(Layout copy, boolean following, double dpi) throws IOException {
        if (!following || copy.continuation == Layout.Continuation.PAGE1 || copy.continuation == null)
            return render(PageFit.apply(template, copy, false), 0, dpi);
        return switch (copy.continuation) {
            case TEMPLATE -> render(PageFit.apply(template, copy, false), Math.min(1, templatePages - 1), dpi);
            case PDF -> copy.continuationPdf != null
                    ? render(PageFit.apply(copy.continuationPdf, copy, true), 0, dpi)
                    : blank(copy, dpi);
            default -> blank(copy, dpi);
        };
    }

    private BufferedImage render(byte[] pdf, int page, double dpi) throws IOException {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            return new PDFRenderer(doc).renderImageWithDPI(page, (float) dpi);
        }
    }

    private BufferedImage blank(Layout copy, double dpi) throws IOException {
        BufferedImage first = render(PageFit.apply(template, copy, false), 0, dpi);
        BufferedImage image = new BufferedImage(first.getWidth(), first.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, image.getWidth(), image.getHeight());
        g.dispose();
        return image;
    }

    // ---------------------------------------------------------------------------------------------- save

    /**
     * Writes the template. The editor stays open and edits the file it was written to.
     *
     * @param as True to choose the file, in the folder of the templates; for a new template it is chosen anyway.
     */
    private void save(boolean as) {
        try (PDDocument doc = Loader.loadPDF(template)) {
            var box = doc.getPage(0).getCropBox();
            int rotation = ((doc.getPage(0).getRotation() % 360) + 360) % 360;
            double w = Rect.toMm(box.getWidth()), h = Rect.toMm(box.getHeight());
            layout.pageCount = doc.getNumberOfPages();
            layout.pageWidth = Math.round((rotation == 90 || rotation == 270 ? h : w) * 10) / 10.0;
            layout.pageHeight = Math.round((rotation == 90 || rotation == 270 ? w : h) * 10) / 10.0;
            // Pictures no element uses any more are not stored.
            layout.images.keySet().removeIf(name -> layout.fields.stream().noneMatch(e -> name.equals(e.image))
                    && layout.parts.stream().noneMatch(e -> name.equals(e.image)));
            Path target = file != null && !as ? askTarget() : chooseTarget();
            if (target == null)
                return;
            known = FileState.written(target, TemplateFile.write(target, template, layout, password));
            file = target;
            TemplateFiles.remember(file, password);
            if (!DocumentTypes.isBlank(file))
                Preferences.getInstance().addRecentTemplate(type, file.toAbsolutePath().toString());
            dirty = false;
            saved = true;
            // The editor stays open: Close ends it.
            setTitle(type.text("layoutEditor.title", file.getFileName()));
            savedNote.setText(I18n.t("layoutEditor.saved"));
            savedNote.setToolTipText(file.toString());
        } catch (IOException e) {
            Log.exception(e);
            JOptionPane.showMessageDialog(this, I18n.t("layoutEditor.saveFailed", Errors.reason(e)),
                    I18n.t("layoutEditor.name"), JOptionPane.ERROR_MESSAGE);
        }
    }

    /**
     * The file of the template. If it was changed elsewhere since it was opened or saved here, the user is asked
     * whether it is replaced.
     *
     * @return The file to write, another one if the user wants to keep both. Null if the user cancelled.
     */
    private Path askTarget() throws IOException {
        while (Files.exists(file) && known.isChanged()) {
            FileState now = FileState.of(file);
            Object[] options = {I18n.t("manager.letters.replace.yes"), I18n.t("layoutEditor.saveAs"),
                    I18n.t("common.cancel")};
            // The Enter key loses nothing.
            int answer = JOptionPane.showOptionDialog(this, I18n.t("layoutEditor.changed", file.getFileName()),
                    I18n.t("layoutEditor.name"), JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null,
                    options, options[1]);
            if (answer == 1)
                return chooseTarget();
            if (answer != 0)
                return null;
            // Asks again only if it is changed once more.
            known = now;
        }
        return file;
    }

    /**
     * Asks where the template is saved: in its folder, else in the folder it is offered to be saved in or in the folder
     * of the templates (it is created if needed). The name of the template is offered; the generated empty page has
     * none of its own.
     *
     * @return Null if the user cancelled.
     */
    private Path chooseTarget() {
        File start = TemplateFiles.chooserDirectory();
        if (file != null && !DocumentTypes.isBlank(file))
            start = file.toAbsolutePath().getParent().toFile();
        else if (saveFolder != null) {
            try {
                // Not those above it: a business whose folder was moved isn't made again.
                if (!Files.isDirectory(saveFolder))
                    Files.createDirectory(saveFolder);
                start = saveFolder.toFile();
            } catch (IOException e) {
                Log.debug("Folder %s can't be made: %s", saveFolder, e.getMessage());
            }
        }
        JFileChooser chooser = new JFileChooser(start);
        chooser.setFileFilter(new FileNameExtensionFilter(I18n.t("template.files"), "pdf"));
        chooser.setDialogTitle(I18n.t("template.saveAs"));
        String name = file != null && !DocumentTypes.isBlank(file)
                ? file.getFileName().toString() : suggestedName != null ? suggestedName
                : type.text("template.new.blankName");
        chooser.setSelectedFile(new File(chooser.getCurrentDirectory(), name));
        while (chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            Path target = chooser.getSelectedFile().toPath().toAbsolutePath();
            if (!target.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".pdf"))
                target = target.resolveSibling(target.getFileName() + ".pdf");
            if (!Files.exists(target) || JOptionPane.showConfirmDialog(this,
                    I18n.t("template.overwrite", target.getFileName()), I18n.t("template.saveAs"),
                    JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) == JOptionPane.YES_OPTION)
                return target;
        }
        return null;
    }

    /**
     * Sets, changes or removes the password of the template.
     */
    private void changePassword() {
        JPasswordField first = new RevealPasswordField(20), second = new RevealPasswordField(20);
        Object[] message = {note(I18n.t("template.password.explain")), Box.createVerticalStrut(8),
                new JLabel(I18n.t("template.password.new")), first, new JLabel(I18n.t("template.password.repeat")),
                second};
        String[] options = password == null
                ? new String[]{I18n.t("template.password.apply"), I18n.t("common.cancel")}
                : new String[]{I18n.t("template.password.apply"), I18n.t("template.password.remove"),
                I18n.t("common.cancel")};
        while (true) {
            int answer = JOptionPane.showOptionDialog(this, message, I18n.t("template.password.title"),
                    JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, options, options[0]);
            if (answer == 1 && password != null) {
                password = null;
                break;
            }
            if (answer != 0)
                return;
            String a = new String(first.getPassword()), b = new String(second.getPassword());
            if (a.isEmpty() || !a.equals(b)) {
                JOptionPane.showMessageDialog(this, I18n.t(a.isEmpty() ? "template.password.empty"
                        : "template.password.different"), I18n.t("template.password.title"),
                        JOptionPane.WARNING_MESSAGE);
                continue;
            }
            password = a;
            break;
        }
        showPassword();
        changed();
    }

    private void showPassword() {
        passwordButton.setText(I18n.t(password == null ? "template.password.button" : "template.password.change"));
        passwordButton.setToolTipText(I18n.t(password == null ? "template.password.none.tip"
                : "template.password.set.tip"));
    }

    /**
     * Asks if there are changes that are not saved.
     *
     * @return False if the user wants to keep them.
     */
    private boolean discardChanges() {
        return !dirty || JOptionPane.showConfirmDialog(this, I18n.t("layoutEditor.discard"),
                I18n.t("layoutEditor.name"), JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE)
                == JOptionPane.YES_OPTION;
    }

    private void cancel() {
        if (!discardChanges())
            return;
        previewTimer.stop();
        dispose();
    }
}
