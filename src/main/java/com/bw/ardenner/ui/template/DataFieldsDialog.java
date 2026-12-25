package com.bw.ardenner.ui.template;

import com.bw.ardenner.Errors;
import com.bw.ardenner.I18n;
import com.bw.ardenner.Log;
import com.bw.ardenner.Preferences;
import com.bw.ardenner.mailmerge.DataSource;
import com.bw.ardenner.mailmerge.DataSources;
import com.bw.ardenner.mailmerge.DataTable;
import com.bw.ardenner.mailmerge.MailMerge;
import com.bw.ardenner.template.model.DataField;
import com.bw.ardenner.template.model.FieldDef;
import com.bw.ardenner.ui.UI;

import javax.swing.BorderFactory;
import javax.swing.DefaultCellEditor;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Edits the data fields of a layout, the fields of a mail merge: their names and formats. They can be taken from the
 * columns of a data file.
 */
final class DataFieldsDialog extends JDialog {

    private static final String PREF_DATA_DIR = "mailmerge-data-dir";

    /**
     * The fields as edited.
     *
     * @param fields  The data fields in their order.
     * @param renamed The new names of renamed fields by their old names.
     */
    record Result(List<DataField> fields, Map<String, String> renamed) {
    }

    /**
     * A row of the table.
     */
    private static final class Row {
        /**
         * The name the field had, null for a new one.
         */
        final String original;
        String name;
        FieldDef.Format format;

        Row(String original, String name, FieldDef.Format format) {
            this.original = original;
            this.name = name;
            this.format = format;
        }
    }

    private final List<Row> rows = new ArrayList<>();
    private final Model model = new Model();
    private final JTable table = new JTable(model);
    private Result result;

    private DataFieldsDialog(Window owner, List<DataField> fields) {
        super(owner, I18n.t("dataFields.title"), ModalityType.APPLICATION_MODAL);
        for (DataField d : fields)
            rows.add(new Row(d.name(), d.name(), d.format()));

        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setRowHeight(Math.max(table.getRowHeight(), 24));
        table.setFillsViewportHeight(true);
        JComboBox<FieldDef.Format> formats = new JComboBox<>(DataField.FORMATS.toArray(new FieldDef.Format[0]));
        formats.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected,
                                                          boolean hasFocus) {
                return super.getListCellRendererComponent(list, formatName((FieldDef.Format) value), index,
                        isSelected, hasFocus);
            }
        });
        table.getColumnModel().getColumn(1).setCellEditor(new DefaultCellEditor(formats));
        table.getColumnModel().getColumn(1).setCellRenderer(new DefaultTableCellRenderer() {
            @Override
            protected void setValue(Object value) {
                setText(value instanceof FieldDef.Format f ? formatName(f) : "");
            }
        });
        table.getColumnModel().getColumn(0).setPreferredWidth(260);
        table.getColumnModel().getColumn(1).setPreferredWidth(120);
        JScrollPane scroll = new JScrollPane(table);
        scroll.setPreferredSize(new Dimension(420, 260));

        JButton add = new JButton(I18n.t("dataFields.add"));
        add.addActionListener(e -> addField());
        JButton remove = new JButton(I18n.t("dataFields.remove"));
        remove.addActionListener(e -> removeField());
        JButton fromFile = new JButton(I18n.t("dataFields.fromFile"));
        fromFile.setToolTipText(I18n.t("dataFields.fromFile.tip"));
        fromFile.addActionListener(e -> fromFile());
        JPanel edit = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 0));
        edit.add(add);
        edit.add(remove);
        edit.add(fromFile);

        JButton ok = new JButton(I18n.t("common.apply"));
        ok.addActionListener(e -> ok());
        JButton cancel = new JButton(I18n.t("common.cancel"));
        cancel.addActionListener(e -> dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 6, 0));
        buttons.add(ok);
        buttons.add(cancel);

        JLabel note = new JLabel(I18n.t("dataFields.note"));
        note.setBorder(BorderFactory.createEmptyBorder(0, 0, 6, 0));
        JPanel south = new JPanel(new BorderLayout(0, 8));
        south.add(edit, BorderLayout.NORTH);
        south.add(buttons, BorderLayout.SOUTH);
        JPanel content = new JPanel(new BorderLayout(0, 6));
        content.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        content.add(note, BorderLayout.NORTH);
        content.add(scroll, BorderLayout.CENTER);
        content.add(south, BorderLayout.SOUTH);
        setContentPane(content);
        getRootPane().setDefaultButton(ok);
        getRootPane().registerKeyboardAction(e -> dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        pack();
        UI.place(this, owner);
    }

    /**
     * Shows the dialog.
     *
     * @return The fields, null if the user cancelled.
     */
    static Result edit(Window owner, List<DataField> fields) {
        DataFieldsDialog d = new DataFieldsDialog(owner, fields);
        d.setVisible(true);
        return d.result;
    }

    private static String formatName(FieldDef.Format format) {
        return format == null ? "" : I18n.t("dataFields.format." + format.name().toLowerCase(Locale.ROOT));
    }

    private void stopEditing() {
        if (table.isEditing())
            table.getCellEditor().stopCellEditing();
    }

    private void addField() {
        stopEditing();
        String base = I18n.t("dataFields.newName");
        String name = base;
        for (int n = 2; exists(name); ++n)
            name = base + " " + n;
        rows.add(new Row(null, name, FieldDef.Format.TEXT));
        int i = rows.size() - 1;
        model.fireTableRowsInserted(i, i);
        table.getSelectionModel().setSelectionInterval(i, i);
        table.editCellAt(i, 0);
        if (table.getEditorComponent() != null)
            table.getEditorComponent().requestFocusInWindow();
    }

    private boolean exists(String name) {
        for (Row r : rows)
            if (r.name.equalsIgnoreCase(name))
                return true;
        return false;
    }

    private void removeField() {
        stopEditing();
        int i = table.getSelectedRow();
        if (i < 0)
            return;
        rows.remove(i);
        model.fireTableRowsDeleted(i, i);
    }

    /**
     * Adds a field for each column of a data file that has none, with the format its values suggest.
     */
    private void fromFile() {
        stopEditing();
        JFileChooser chooser = new JFileChooser();
        String dir = Preferences.getInstance().getString(PREF_DATA_DIR, null);
        if (dir != null)
            chooser.setCurrentDirectory(new File(dir));
        chooser.setFileFilter(new FileNameExtensionFilter(I18n.t("mailmerge.data.files"),
                DataSources.extensions().toArray(new String[0])));
        chooser.setDialogTitle(I18n.t("mailmerge.data.choose"));
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION)
            return;
        Path file = chooser.getSelectedFile().toPath();
        if (file.getParent() != null)
            Preferences.getInstance().set(PREF_DATA_DIR, file.getParent().toString());
        DataSource source = DataSources.of(file);
        if (source == null) {
            JOptionPane.showMessageDialog(this, I18n.t("mailmerge.data.unknown", file.getFileName()), getTitle(),
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        DataTable data;
        try {
            Map<String, String> options = new HashMap<>();
            for (DataSource.Option o : source.options(file, I18n.getLocale()))
                options.put(o.id(), o.value());
            data = source.read(file, options);
        } catch (Exception e) {
            Log.exception(e);
            JOptionPane.showMessageDialog(this, I18n.t("mailmerge.data.failed", Errors.reason(e)), getTitle(),
                    JOptionPane.ERROR_MESSAGE);
            return;
        }
        int added = 0;
        for (int c = 0; c < data.columns().size(); ++c) {
            String name = DataField.name(data.columns().get(c));
            if (name.isEmpty() || exists(name))
                continue;
            List<Object> values = new ArrayList<>();
            for (List<Object> row : data.rows())
                values.add(row.get(c));
            rows.add(new Row(null, name, MailMerge.guess(values)));
            ++added;
        }
        model.fireTableDataChanged();
        if (added == 0)
            JOptionPane.showMessageDialog(this, I18n.t("dataFields.fromFile.none"), getTitle(),
                    JOptionPane.INFORMATION_MESSAGE);
    }

    private void ok() {
        stopEditing();
        Set<String> names = new HashSet<>();
        List<DataField> fields = new ArrayList<>();
        Map<String, String> renamed = new LinkedHashMap<>();
        for (Row r : rows) {
            String name = DataField.name(r.name);
            if (name.isEmpty()) {
                JOptionPane.showMessageDialog(this, I18n.t("dataFields.emptyName"), getTitle(),
                        JOptionPane.WARNING_MESSAGE);
                return;
            }
            if (!names.add(name.toLowerCase(Locale.ROOT))) {
                JOptionPane.showMessageDialog(this, I18n.t("dataFields.twice", name), getTitle(),
                        JOptionPane.WARNING_MESSAGE);
                return;
            }
            fields.add(new DataField(name, r.format));
            if (r.original != null && !r.original.equals(name))
                renamed.put(r.original, name);
        }
        result = new Result(fields, renamed);
        dispose();
    }

    private final class Model extends AbstractTableModel {
        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return 2;
        }

        @Override
        public String getColumnName(int column) {
            return I18n.t(column == 0 ? "dataFields.name" : "dataFields.format");
        }

        @Override
        public Object getValueAt(int row, int column) {
            Row r = rows.get(row);
            return column == 0 ? r.name : r.format;
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            return true;
        }

        @Override
        public void setValueAt(Object value, int row, int column) {
            Row r = rows.get(row);
            if (column == 0 && value != null)
                r.name = DataField.name(value.toString());
            else if (column == 1 && value instanceof FieldDef.Format f)
                r.format = f;
            fireTableCellUpdated(row, column);
        }
    }
}
