package com.bw.ardenner.ui;

import com.bw.ardenner.DocumentTypes;
import com.bw.ardenner.Errors;
import com.bw.ardenner.FolderWatcher;
import com.bw.ardenner.I18n;
import com.bw.ardenner.Log;
import com.bw.ardenner.Preferences;
import com.bw.ardenner.SafeFile;
import com.bw.ardenner.template.DocumentType;
import com.bw.ardenner.mailmerge.MailMerge;
import com.bw.ardenner.template.TemplateFile;
import com.bw.ardenner.ui.mailmerge.MailMergeDialog;
import com.bw.ardenner.ui.template.LayoutEditorDialog;
import com.bw.ardenner.ui.template.TemplateFiles;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.UIManager;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellRenderer;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.HierarchyEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The panel of the templates tab: new templates, and the list of the templates with their kind, paper and password.
 * The list has the templates in the folder of the templates and those used last, also from other folders. It is read
 * anew whenever the panel is shown or its window is activated: templates are added by the layout editor and by the
 * wizards. While it is shown, it is also read when files in the folder of the templates are added, removed or changed,
 * e.g. in the file manager. PDFs in the folder that are no templates are listed too, grayed: the user put them there.
 */
final class TemplatesPanel extends JPanel {

    /**
     * The width of the symbols on the tiles, as in the wizards tab.
     */
    private static final int ICON_SIZE = 32;
    /**
     * The rows the list shows without scrolling.
     */
    private static final int VISIBLE_ROWS = 12;

    /**
     * A template of the list.
     *
     * @param type     The kind of document, null if it is not known (a template with password that wasn't used).
     * @param paper    The paper, e.g. "A4", empty if it is not known.
     * @param modified When the file was changed last.
     * @param template False for a PDF in the folder of the templates that has no layout, or a file that can't be read.
     * @param problem  Why it can't be read, null if it can.
     */
    private record Row(Path file, DocumentType type, String paper, boolean encrypted, LocalDateTime modified,
                       boolean template, String problem) {
    }

    /**
     * What was read.
     *
     * @param problem Why the folder of the templates can't be read, null if it can.
     */
    private record Listing(List<Row> rows, String problem) {
    }

    private final UI ui;
    private final Model model = new Model();
    private final JTable table = new JTable(model) {
        /**
         * The file of the row under the mouse, and how to open it.
         */
        @Override
        public String getToolTipText(MouseEvent e) {
            int view = rowAtPoint(e.getPoint());
            if (view < 0)
                return null;
            Row row = model.rows.get(convertRowIndexToModel(view));
            if (row.problem() != null)
                return I18n.t("templates.unreadable.tip", UI.escapeHtml(row.file().toString()),
                        UI.escapeHtmlKeepLines(row.problem()));
            return I18n.t(row.template() ? "templates.list.tip" : "templates.notTemplate.tip", row.file());
        }

        /**
         * PDFs that are no templates are grayed. Set for every row: a renderer keeps the color it was given last.
         */
        @Override
        public Component prepareRenderer(TableCellRenderer renderer, int row, int column) {
            Component c = super.prepareRenderer(renderer, row, column);
            if (!isRowSelected(row))
                c.setForeground(model.rows.get(convertRowIndexToModel(row)).template() ? getForeground()
                        : UIManager.getColor("Label.disabledForeground"));
            return c;
        }
    };
    private final JButton edit = new JButton(I18n.t("templates.edit"));
    /**
     * Why the folder of the templates can't be read, only shown then.
     */
    private final JLabel folderProblem = new JLabel();
    private Window listenedWindow;
    /**
     * Watches the folder of the templates while the panel is shown, see {@link #watch}.
     */
    private FolderWatcher watcher;
    /**
     * Counts the readings: a reading that was overtaken by a newer one is dropped.
     */
    private int reading;
    /**
     * The template that is selected once the list is read: a new one; null to keep the selection.
     */
    private Path selectWhenRead;

    TemplatesPanel(UI ui) {
        super(new BorderLayout(0, 5));
        this.ui = ui;

        JPanel tiles = new JPanel(new GridLayout(1, 0, 5, 0));
        tiles.setBorder(BorderFactory.createEmptyBorder(0, 5, 0, 5));
        tiles.add(tile(I18n.t("menu.wizards.newTemplate"), I18n.t("menu.wizards.newTemplate.tip"),
                "svg/card-layout", () -> {
                    selectWhenRead = LayoutEditorDialog.create(window(), DocumentTypes.GENERAL);
                    read();
                }));
        tiles.add(tile(I18n.t("templates.open"), I18n.t("templates.open.tip"),
                "svg/card-layout-edit", () -> LayoutEditorDialog.chooseAndEdit(window())));
        // Gets the selected template, if a mail merge can use it.
        tiles.add(tile(I18n.t("mailmerge.tile"), I18n.t("mailmerge.tile.tip"), "svg/card-mailmerge",
                () -> MailMergeDialog.show(window(), mailMergeTemplate())));
        JPanel top = new JPanel(new BorderLayout());
        top.add(tiles, BorderLayout.WEST);
        add(top, BorderLayout.NORTH);

        table.setAutoCreateRowSorter(true);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setFillsViewportHeight(true);
        // Registers the table for tool tips, the text is that of the row.
        table.setToolTipText("");
        table.setDefaultRenderer(LocalDateTime.class, new DefaultTableCellRenderer() {
            private final DateTimeFormatter format = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
                    .withLocale(I18n.getLocale());

            @Override
            protected void setValue(Object value) {
                setText(value instanceof LocalDateTime t ? t.format(format) : "");
            }
        });
        table.getColumnModel().getColumn(0).setPreferredWidth(210);
        table.getColumnModel().getColumn(1).setPreferredWidth(75);
        table.getColumnModel().getColumn(2).setPreferredWidth(95);
        table.getColumnModel().getColumn(3).setPreferredWidth(50);
        table.getColumnModel().getColumn(4).setPreferredWidth(90);
        DefaultTableCellRenderer centered = new DefaultTableCellRenderer();
        centered.setHorizontalAlignment(SwingConstants.CENTER);
        table.getColumnModel().getColumn(3).setCellRenderer(centered);
        table.setPreferredScrollableViewportSize(new Dimension(520, VISIBLE_ROWS * table.getRowHeight()));
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e) && table.rowAtPoint(e.getPoint()) >= 0)
                    editSelected();
            }
        });
        table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "editTemplate");
        table.getActionMap().put("editTemplate", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                editSelected();
            }
        });
        table.getSelectionModel().addListSelectionListener(e -> edit.setEnabled(selected() != null));
        JScrollPane scroll = new JScrollPane(table);
        JPanel list = new JPanel(new BorderLayout(0, 5));
        list.setBorder(BoxBorder.create(I18n.t("templates.list")));
        list.add(scroll, BorderLayout.CENTER);
        folderProblem.setIcon(UI.getIcon("svg/status-error"));
        folderProblem.setVisible(false);
        list.add(folderProblem, BorderLayout.NORTH);

        edit.setToolTipText(I18n.t("templates.edit.tip"));
        edit.setEnabled(false);
        edit.addActionListener(e -> editSelected());
        JButton folder = new JButton(I18n.t("templates.folder"));
        folder.setToolTipText(I18n.t("templates.folder.tip", TemplateFiles.directory()));
        folder.addActionListener(e -> openFolder());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEADING, 5, 0));
        buttons.add(edit);
        buttons.add(folder);
        list.add(buttons, BorderLayout.SOUTH);
        add(list, BorderLayout.CENTER);

        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) == 0)
                return;
            if (isShowing()) {
                read();
                watch();
            } else {
                stopWatching();
            }
        });
    }

    /**
     * Watches the folder of the templates while the panel is shown. A hidden panel needn't look: it reads the list when
     * it is shown.
     */
    private void watch() {
        if (watcher != null)
            return;
        watcher = new FolderWatcher(TemplateFiles.directory(), false, () -> SwingUtilities.invokeLater(() -> {
            if (isShowing())
                read();
        }));
        watcher.start();
    }

    private void stopWatching() {
        if (watcher != null) {
            watcher.stop();
            watcher = null;
        }
    }

    @Override
    public void addNotify() {
        super.addNotify();
        // The layout editor and the wizards are dialogs: when they close, the window is activated again.
        Window w = window();
        if (w != null && w != listenedWindow) {
            listenedWindow = w;
            w.addWindowListener(new WindowAdapter() {
                @Override
                public void windowActivated(WindowEvent e) {
                    if (isShowing())
                        read();
                }
            });
        }
    }

    @Override
    public void removeNotify() {
        stopWatching();
        super.removeNotify();
    }

    private Window window() {
        return SwingUtilities.getWindowAncestor(ui);
    }

    /**
     * A tile as in the wizards tab: the symbol of the card of the start page (smaller) and the text below it.
     */
    private static JButton tile(String text, String tip, String icon, Runnable action) {
        JButton button = new JButton(text, UI.getIcon(icon, ICON_SIZE));
        button.setVerticalTextPosition(SwingConstants.BOTTOM);
        button.setHorizontalTextPosition(SwingConstants.CENTER);
        button.setToolTipText(tip);
        button.addActionListener(e -> action.run());
        return button;
    }

    private Row selected() {
        int view = table.getSelectedRow();
        return view < 0 ? null : model.rows.get(table.convertRowIndexToModel(view));
    }

    /**
     * The selected template if a mail merge can use it (or it has a password, so its kind isn't known yet), else null.
     */
    private Path mailMergeTemplate() {
        Row row = selected();
        if (row == null || !row.template() || (row.type() != null && !MailMerge.supports(row.type().id)))
            return null;
        return row.file();
    }

    private void editSelected() {
        Row row = selected();
        if (row == null)
            return;
        if (Files.isRegularFile(row.file()))
            LayoutEditorDialog.edit(window(), row.file());
        else
            read();
    }

    private void openFolder() {
        Path folder = TemplateFiles.directory();
        try {
            SafeFile.createFolder(folder);
        } catch (Exception e) {
            Log.exception(e);
            JOptionPane.showMessageDialog(this, Errors.reason(e), I18n.t("ui.tab.templates"), JOptionPane.ERROR_MESSAGE);
            return;
        }
        LinkHandlerFactory.open(LinkHandlerFactory.folder(folder), this);
    }

    /**
     * Reads the list in the background. The selected template stays selected, unless there is a new one.
     */
    private void read() {
        int count = ++reading;
        new SwingWorker<Listing, Void>() {
            @Override
            protected Listing doInBackground() {
                return listing();
            }

            @Override
            protected void done() {
                if (count != reading)
                    return;
                try {
                    Listing listing = get();
                    folderProblem.setText(listing.problem());
                    folderProblem.setVisible(listing.problem() != null);
                    Row before = selected();
                    Path select = selectWhenRead != null ? selectWhenRead : before == null ? null : before.file();
                    boolean scroll = selectWhenRead != null;
                    selectWhenRead = null;
                    model.setRows(listing.rows());
                    for (int i = 0; i < model.rows.size(); ++i)
                        if (model.rows.get(i).file().equals(select)) {
                            int view = table.convertRowIndexToView(i);
                            table.getSelectionModel().setSelectionInterval(view, view);
                            if (scroll)
                                table.scrollRectToVisible(table.getCellRect(view, 0, true));
                        }
                } catch (Exception e) {
                    Log.exception(e);
                }
            }
        }.execute();
    }

    /**
     * The templates in the folder of the templates, then those used last that are elsewhere. The other PDFs in the
     * folder are listed as no templates, those that can't be read with the reason. Files that don't exist any more,
     * those elsewhere that are no templates and the generated empty pages are left out.
     */
    private static Listing listing() {
        // The kinds of the templates used last: for those with a password, whose layout can't be read.
        Map<Path, DocumentType> files = new LinkedHashMap<>();
        Set<Path> inFolder = new HashSet<>();
        String folderProblem = null;
        try {
            for (Path file : TemplateFiles.pdfsIn(TemplateFiles.directory())) {
                files.put(file, null);
                inFolder.add(file);
            }
        } catch (IOException e) {
            Log.debug("Template folder can't be read: %s", e.getMessage());
            folderProblem = Errors.reason(e);
        }
        Preferences prefs = Preferences.getInstance();
        for (DocumentType type : DocumentTypes.ALL)
            for (String path : prefs.getRecentTemplates(type)) {
                try {
                    files.put(Path.of(path).toAbsolutePath().normalize(), type);
                } catch (RuntimeException e) {
                    // Not a path, left out.
                }
            }
        List<Row> rows = new ArrayList<>();
        for (Map.Entry<Path, DocumentType> e : files.entrySet()) {
            Path file = e.getKey();
            if (!Files.isRegularFile(file) || DocumentTypes.isBlank(file))
                continue;
            TemplateFile.Info info = null;
            String problem = null;
            try {
                info = TemplateFile.info(file);
            } catch (IOException | RuntimeException ex) {
                Log.debug("Template %s can't be read: %s", file, ex.getMessage());
                problem = Errors.reason(ex);
            }
            if (info == null && problem == null && !inFolder.contains(file))
                continue;
            LocalDateTime modified;
            try {
                modified = LocalDateTime.ofInstant(Files.getLastModifiedTime(file).toInstant(), ZoneId.systemDefault());
            } catch (IOException ex) {
                modified = null;
            }
            if (info == null) {
                rows.add(new Row(file, problem == null ? null : e.getValue(), "", false, modified, false, problem));
            } else {
                DocumentType type = info.document() == null ? e.getValue() : DocumentTypes.of(info.document());
                rows.add(new Row(file, type, TemplateFiles.paper(info.width(), info.height()), info.encrypted(),
                        modified, true, null));
            }
        }
        return new Listing(rows, folderProblem);
    }

    private static final class Model extends AbstractTableModel {
        private final String[] columns = {I18n.t("templates.column.name"), I18n.t("templates.column.kind"),
                I18n.t("templates.column.paper"), I18n.t("templates.column.password"), I18n.t("templates.column.modified")};
        private List<Row> rows = List.of();
        /**
         * File names that are in the list more than once: these rows also show their folder.
         */
        private final Set<String> twice = new HashSet<>();

        void setRows(List<Row> rows) {
            this.rows = rows;
            twice.clear();
            Set<String> names = new HashSet<>();
            for (Row r : rows)
                if (!names.add(r.file().getFileName().toString()))
                    twice.add(r.file().getFileName().toString());
            fireTableDataChanged();
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return columns.length;
        }

        @Override
        public String getColumnName(int column) {
            return columns[column];
        }

        @Override
        public Class<?> getColumnClass(int column) {
            return column == 4 ? LocalDateTime.class : String.class;
        }

        @Override
        public Object getValueAt(int row, int column) {
            Row r = rows.get(row);
            return switch (column) {
                case 0 -> name(r.file());
                case 1 -> r.problem() != null ? I18n.t("templates.unreadable")
                        : !r.template() ? I18n.t("templates.notTemplate") : r.type() == null ? "?" : r.type().text("templates.kind");
                case 2 -> r.paper();
                case 3 -> r.encrypted() ? I18n.t("templates.password.yes") : "";
                default -> r.modified();
            };
        }

        /**
         * The file name without ".pdf", as in the list of the Invoice Manager. If another row has the same name, its
         * folder comes first, so the part that tells them apart is not cut off in a narrow column.
         */
        private String name(Path file) {
            String name = file.getFileName().toString();
            String shown = name.toLowerCase(Locale.ROOT).endsWith(".pdf") ? name.substring(0, name.length() - 4) : name;
            Path folder = file.getParent();
            return twice.contains(name) && folder != null && folder.getFileName() != null
                    ? folder.getFileName() + File.separator + shown : shown;
        }
    }
}
