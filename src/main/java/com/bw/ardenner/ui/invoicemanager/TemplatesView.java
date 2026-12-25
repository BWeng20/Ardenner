package com.bw.ardenner.ui.invoicemanager;

import com.bw.ardenner.DocumentTypes;
import com.bw.ardenner.Errors;
import com.bw.ardenner.I18n;
import com.bw.ardenner.Log;
import com.bw.ardenner.SafeFile;
import com.bw.ardenner.invoicemanager.Business;
import com.bw.ardenner.template.DocumentType;
import com.bw.ardenner.template.TemplateFile;
import com.bw.ardenner.ui.UI;
import com.bw.ardenner.ui.template.LayoutEditorDialog;
import com.bw.ardenner.ui.template.TemplateFiles;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.BorderLayout;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * The templates of the business: the template files in its folder {@code templates}, with their kind, paper, password
 * and when they were changed. The invoice and letter wizards offer them first when the business is chosen. They are
 * made, edited, copied, renamed, deleted and imported here; the list is read again whenever the view is shown and
 * after each action.
 */
final class TemplatesView extends JPanel {

    /**
     * A template of the list.
     *
     * @param type The kind of document, null if it isn't known (a template with password).
     */
    private record Row(Path file, DocumentType type, String paper, boolean encrypted, LocalDateTime modified,
                       String problem) {
    }

    private final InvoiceManagerWindow window;
    private final Model model = new Model();
    private final JTable table = new JTable(model) {
        /**
         * Why a template can't be read.
         */
        @Override
        public String getToolTipText(MouseEvent e) {
            int view = rowAtPoint(e.getPoint());
            Row row = view < 0 ? null : model.rows.get(convertRowIndexToModel(view));
            return row == null || row.problem() == null ? null : I18n.t("templates.unreadable.tip",
                    UI.escapeHtml(row.file().toString()), UI.escapeHtmlKeepLines(row.problem()));
        }
    };
    private Path folder;
    /**
     * Counts the readings: a reading that was overtaken by a newer one is dropped.
     */
    private int reading;
    /**
     * The template that is selected once the list is read, e.g. a new one; null to keep the selection.
     */
    private Path selectWhenRead;

    private final class Model extends AbstractTableModel {
        private List<Row> rows = List.of();

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return 5;
        }

        @Override
        public String getColumnName(int column) {
            return I18n.t(switch (column) {
                case 0 -> "templates.column.name";
                case 1 -> "templates.column.kind";
                case 2 -> "templates.column.paper";
                case 3 -> "templates.column.password";
                default -> "templates.column.modified";
            });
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
                case 1 -> r.problem() != null ? I18n.t("templates.unreadable") : r.type() == null ? "?"
                        : r.type().text("templates.kind");
                case 2 -> r.paper();
                case 3 -> r.encrypted() ? I18n.t("templates.password.yes") : "";
                default -> r.modified();
            };
        }
    }

    TemplatesView(InvoiceManagerWindow window) {
        super(new BorderLayout(0, 8));
        this.window = window;
        setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));

        JButton create = new JButton(I18n.t("manager.templates.new"));
        create.setToolTipText(I18n.t("manager.templates.new.tip"));
        create.addActionListener(e -> create());
        JButton edit = new JButton(I18n.t("manager.templates.edit"));
        edit.addActionListener(e -> edit());
        JButton copy = new JButton(I18n.t("manager.templates.copy"));
        copy.setToolTipText(I18n.t("manager.templates.copy.tip"));
        copy.addActionListener(e -> copy());
        JButton rename = new JButton(I18n.t("manager.templates.rename"));
        rename.addActionListener(e -> rename());
        JButton delete = new JButton(I18n.t("manager.delete"));
        delete.addActionListener(e -> delete());
        JButton importTemplate = new JButton(I18n.t("manager.templates.import"));
        importTemplate.setToolTipText(I18n.t("manager.templates.import.tip"));
        importTemplate.addActionListener(e -> importTemplate());
        JButton openFolder = new JButton(I18n.t("manager.openFolder"));
        openFolder.addActionListener(e -> window.openTemplatesFolder());
        List<JButton> forSelected = List.of(edit, copy, rename, delete);
        for (JButton b : forSelected)
            b.setEnabled(false);
        add(new ButtonRow(List.of(create, edit, copy, rename, delete), List.of(importTemplate, openFolder)),
                BorderLayout.NORTH);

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
        table.getColumnModel().getColumn(0).setPreferredWidth(320);
        table.getColumnModel().getColumn(1).setPreferredWidth(90);
        table.getColumnModel().getColumn(2).setPreferredWidth(90);
        table.getColumnModel().getColumn(3).setPreferredWidth(70);
        table.getColumnModel().getColumn(4).setPreferredWidth(100);
        DefaultTableCellRenderer centered = new DefaultTableCellRenderer();
        centered.setHorizontalAlignment(SwingConstants.CENTER);
        table.getColumnModel().getColumn(3).setCellRenderer(centered);
        table.getSelectionModel().addListSelectionListener(e -> {
            for (JButton b : forSelected)
                b.setEnabled(selected() != null);
        });
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)
                        && table.rowAtPoint(e.getPoint()) >= 0)
                    edit();
            }
        });
        table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "editTemplate");
        table.getActionMap().put("editTemplate", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                edit();
            }
        });
        table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "deleteTemplate");
        table.getActionMap().put("deleteTemplate", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                delete();
            }
        });
        add(new JScrollPane(table), BorderLayout.CENTER);
    }

    /**
     * Shows the templates of the business, read in the background. The selected template stays selected, unless there is
     * another one to select, see {@link #selectWhenRead}. If the folder of the business is gone, the list stays as it
     * is; the window tells the user.
     */
    void read() {
        Business business = window.business();
        Path before = folder;
        folder = business == null ? null : business.templatesFolder();
        if (!Objects.equals(folder, before)) {
            // Those of another business.
            model.rows = List.of();
            model.fireTableDataChanged();
        }
        int count = ++reading;
        new SwingWorker<List<Row>, Void>() {
            @Override
            protected List<Row> doInBackground() throws IOException {
                return business == null ? List.of() : rows(business);
            }

            @Override
            protected void done() {
                if (count != reading)
                    return;
                List<Row> rows;
                try {
                    rows = get();
                } catch (Exception e) {
                    Log.error("Templates in %s: %s", folder, e.getMessage());
                    return;
                }
                Row before = selected();
                Path select = selectWhenRead != null ? selectWhenRead : before == null ? null : before.file();
                boolean scroll = selectWhenRead != null;
                selectWhenRead = null;
                model.rows = rows;
                model.fireTableDataChanged();
                for (int i = 0; i < model.rows.size(); ++i)
                    if (model.rows.get(i).file().equals(select)) {
                        int view = table.convertRowIndexToView(i);
                        table.getSelectionModel().setSelectionInterval(view, view);
                        if (scroll)
                            table.scrollRectToVisible(table.getCellRect(view, 0, true));
                    }
            }
        }.execute();
    }

    /**
     * The templates of the business, also those that can't be read. PDFs that are no templates are left out.
     */
    private static List<Row> rows(Business business) throws IOException {
        List<Row> rows = new ArrayList<>();
        for (Path file : business.templateFiles()) {
            LocalDateTime modified = null;
            try {
                modified = LocalDateTime.ofInstant(Files.getLastModifiedTime(file).toInstant(),
                        ZoneId.systemDefault());
                TemplateFile.Info info = TemplateFile.info(file);
                if (info == null)
                    continue;
                DocumentType type = info.document() == null ? null : DocumentTypes.of(info.document());
                rows.add(new Row(file, type, TemplateFiles.paper(info.width(), info.height()), info.encrypted(),
                        modified, null));
            } catch (IOException | RuntimeException e) {
                Log.debug("Template %s can't be read: %s", file, e.getMessage());
                rows.add(new Row(file, null, "", false, modified, Errors.reason(e)));
            }
        }
        // After reading: a folder that is gone has no templates, but the business still has them.
        Business.check(business.folder());
        return rows;
    }

    /**
     * The name of a template in the list: its path in the template folder, without ".pdf".
     */
    private String name(Path file) {
        String name = folder != null && file.startsWith(folder) ? folder.relativize(file).toString()
                : file.getFileName().toString();
        return name.toLowerCase(Locale.ROOT).endsWith(".pdf") ? name.substring(0, name.length() - 4) : name;
    }

    private Row selected() {
        int view = table.getSelectedRow();
        return view < 0 ? null : model.rows.get(table.convertRowIndexToModel(view));
    }

    private void create() {
        if (folder == null)
            return;
        selectWhenRead = LayoutEditorDialog.create(window, null, folder);
        read();
    }

    private void edit() {
        Row row = selected();
        if (row != null)
            // It may be saved under another name.
            selectWhenRead = LayoutEditorDialog.edit(window, row.file());
        read();
    }

    /**
     * Copies the selected template under a new name, e.g. to make a variant of it.
     */
    private void copy() {
        Row row = selected();
        if (row == null)
            return;
        Path target = askName(I18n.t("manager.templates.copy.title"),
                I18n.t("manager.templates.copyName", name(row.file()).replace('\\', '/')), row.file().getParent());
        if (target == null)
            return;
        try {
            SafeFile.write(target, os -> Files.copy(row.file(), os));
            selectWhenRead = target;
        } catch (IOException e) {
            failed(e);
        }
        read();
    }

    private void rename() {
        Row row = selected();
        if (row == null)
            return;
        String old = row.file().getFileName().toString();
        Path target = askName(I18n.t("manager.templates.rename"), old.substring(0, old.length() - 4),
                row.file().getParent());
        if (target == null)
            return;
        try {
            Files.move(row.file(), target);
            selectWhenRead = target;
        } catch (IOException e) {
            failed(e);
        }
        read();
    }

    private void delete() {
        Row row = selected();
        if (row == null || !window.confirmDelete(I18n.t("manager.templates.deleteConfirm", name(row.file()))))
            return;
        window.deleteFiles(List.of(row.file()));
        read();
    }

    /**
     * Copies a template file into the template folder. A PDF that is no template can be made one: the layout
     * editor opens with its pages, saved in the template folder.
     */
    private void importTemplate() {
        if (folder == null)
            return;
        JFileChooser chooser = new JFileChooser(TemplateFiles.directory().toFile());
        chooser.setFileFilter(new FileNameExtensionFilter(I18n.t("template.files"), "pdf"));
        chooser.setDialogTitle(I18n.t("manager.templates.import"));
        if (chooser.showOpenDialog(window) != JFileChooser.APPROVE_OPTION)
            return;
        Path file = chooser.getSelectedFile().toPath().toAbsolutePath();
        boolean template;
        try {
            template = TemplateFile.isTemplate(file);
        } catch (IOException e) {
            Log.exception(e);
            JOptionPane.showMessageDialog(window, I18n.t("manager.templates.importFailed", file.getFileName(),
                    Errors.reason(e)), I18n.t("manager.templates.import"), JOptionPane.ERROR_MESSAGE);
            return;
        }
        if (!template) {
            if (JOptionPane.showConfirmDialog(window, I18n.t("template.notTemplate.create", file.getFileName()),
                    I18n.t("manager.templates.import"), JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE)
                    == JOptionPane.YES_OPTION)
                selectWhenRead = LayoutEditorDialog.create(window, file, null, folder);
            read();
            return;
        }
        try {
            window.business().createFolder(folder);
            Path target = folder.resolve(file.getFileName().toString());
            for (int i = 2; Files.exists(target); ++i)
                target = folder.resolve(file.getFileName().toString().replaceFirst("(?i)\\.pdf$", "") + " (" + i
                        + ").pdf");
            SafeFile.write(target, os -> Files.copy(file, os));
            selectWhenRead = target;
        } catch (IOException e) {
            failed(e);
        }
        read();
    }

    /**
     * Asks for the name of a template file in a folder.
     *
     * @param proposal The name that is offered, without ".pdf".
     * @return The file, null if the user cancelled. It doesn't exist.
     */
    private Path askName(String title, String proposal, Path in) {
        String name = proposal;
        while (true) {
            Object answer = JOptionPane.showInputDialog(window, I18n.t("manager.templates.name"), title,
                    JOptionPane.PLAIN_MESSAGE, null, null, name);
            if (answer == null || answer.toString().isBlank())
                return null;
            name = answer.toString().trim();
            String file = name.toLowerCase(Locale.ROOT).endsWith(".pdf") ? name : name + ".pdf";
            if (file.contains("/") || file.contains("\\") || file.startsWith(".")) {
                JOptionPane.showMessageDialog(window, I18n.t("manager.templates.badName"), title,
                        JOptionPane.WARNING_MESSAGE);
                continue;
            }
            Path target = in.resolve(file);
            if (!Files.exists(target))
                return target;
            JOptionPane.showMessageDialog(window, I18n.t("manager.templates.exists", name), title,
                    JOptionPane.WARNING_MESSAGE);
        }
    }

    private void failed(IOException e) {
        Log.exception(e);
        JOptionPane.showMessageDialog(window, I18n.t("manager.templates.failed", Errors.reason(e)),
                I18n.t("manager.tab.templates"), JOptionPane.ERROR_MESSAGE);
    }
}
