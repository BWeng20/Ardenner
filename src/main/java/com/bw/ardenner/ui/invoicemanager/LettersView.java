package com.bw.ardenner.ui.invoicemanager;

import com.bw.ardenner.I18n;
import com.bw.ardenner.ui.invoicelist.InvoiceTable;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.RowFilter;
import javax.swing.RowSorter;
import javax.swing.SortOrder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableRowSorter;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Point;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The letters of the business, also the payment reminders: date, recipient, subject, our reference, file and the day of
 * the last e-mail with it. A double click opens a letter, the Delete key deletes it.
 */
final class LettersView extends JPanel {

    private final InvoiceManagerWindow window;
    private final List<Letter> letters = new ArrayList<>();
    private final Model model = new Model();
    private final JTable table = new JTable(model);
    private final TableRowSorter<Model> sorter = new TableRowSorter<>(model);
    private final JTextField search = new JTextField(16);
    private final JLabel count = new JLabel(" ");
    private final DateTimeFormatter dates = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
            .withLocale(I18n.getLocale());
    private Path folder;
    /**
     * The days the last e-mails were created, by the file of the letter (absolute).
     */
    private Map<Path, LocalDate> emails = Map.of();
    /**
     * The letter the menu was opened for: the list may be read again while the menu is shown.
     */
    private Letter menuLetter;

    private final class Model extends AbstractTableModel {
        @Override
        public int getRowCount() {
            return letters.size();
        }

        @Override
        public int getColumnCount() {
            return 6;
        }

        @Override
        public String getColumnName(int column) {
            return I18n.t("manager.letters.col." + column);
        }

        @Override
        public Class<?> getColumnClass(int column) {
            return column == 0 || column == 5 ? LocalDate.class : String.class;
        }

        @Override
        public Object getValueAt(int row, int column) {
            Letter l = letters.get(row);
            return switch (column) {
                case 0 -> l.date;
                case 1 -> l.recipient;
                case 2 -> l.problem != null ? I18n.t("manager.letters.unreadable", l.problem) : l.subject;
                case 3 -> l.reference;
                case 5 -> l.file == null ? null : emails.get(l.file.toAbsolutePath().normalize());
                default -> folder != null && l.file != null && l.file.startsWith(folder) ? folder.relativize(l.file).toString()
                        : l.file == null ? "" : l.file.toString();
            };
        }
    }

    LettersView(InvoiceManagerWindow window) {
        super(new BorderLayout(0, 8));
        this.window = window;
        setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));

        search.putClientProperty("JTextField.placeholderText", I18n.t("manager.letters.search"));
        search.putClientProperty("JTextField.showClearButton", true);
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                filter();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                filter();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                filter();
            }
        });
        JButton editLetter = new JButton(I18n.t("manager.editLetter"));
        editLetter.addActionListener( e -> window.editLetter(selected()));
        editLetter.setEnabled(false);
        JButton email = new JButton(I18n.t("manager.email"));
        email.setToolTipText(I18n.t("manager.email.tip"));
        email.addActionListener(e -> window.emailLetter(selected()));
        email.setEnabled(false);
        JButton deleteLetter = new JButton(I18n.t("manager.delete"));
        deleteLetter.setToolTipText(I18n.t("manager.letters.delete.tip"));
        deleteLetter.addActionListener(e -> window.deleteLetter(selected()));
        deleteLetter.setEnabled(false);
        JButton openFolder = new JButton(I18n.t("manager.openFolder"));
        openFolder.addActionListener(e -> window.openLettersFolder());
        add(new ButtonRow(List.of(search), List.of(editLetter, email, deleteLetter, openFolder)), BorderLayout.NORTH);

        table.setRowSorter(sorter);
        sorter.setSortKeys(List.of(new RowSorter.SortKey(0, SortOrder.DESCENDING)));
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setFillsViewportHeight(true);
        table.getSelectionModel().addListSelectionListener(e -> {
            Letter l = selected();
            editLetter.setEnabled(l != null && l.data != null);
            email.setEnabled(l != null);
            deleteLetter.setEnabled(l != null);
        });
        table.setDefaultRenderer(LocalDate.class, new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object value, boolean selected, boolean focus,
                                                           int row, int column) {
                return super.getTableCellRendererComponent(t, value == null ? "" : dates.format((LocalDate) value),
                        selected, focus, row, column);
            }
        });
        int[] widths = {90, 200, 320, 130, 220, 100};
        for (int c = 0; c < widths.length; ++c)
            table.getColumnModel().getColumn(c).setPreferredWidth(widths[c]);
        // The dates are never cut off, also in a small window.
        for (int c : new int[]{0, 5})
            table.getColumnModel().getColumn(c).setMinWidth(widths[c]);
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && selected() != null)
                    window.openFile(selected().file);
            }
        });
        table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "openLetter");
        table.getActionMap().put("openLetter", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (selected() != null)
                    window.openFile(selected().file);
            }
        });
        table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "deleteLetter");
        table.getActionMap().put("deleteLetter", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (selected() != null)
                    window.deleteLetter(selected());
            }
        });
        table.setComponentPopupMenu(createPopup());
        add(new JScrollPane(table), BorderLayout.CENTER);
        add(count, BorderLayout.SOUTH);
    }

    private JPopupMenu createPopup() {
        JPopupMenu popup = new JPopupMenu();
        JMenuItem open = new JMenuItem(I18n.t("invoiceList.open"));
        open.addActionListener(e -> window.openFile(menuLetter.file));
        JMenuItem system = new JMenuItem(I18n.t("invoiceList.openWithSystem"));
        system.addActionListener(e -> InvoiceTable.openWithSystem(this, menuLetter.file));
        JMenuItem show = new JMenuItem(I18n.t("manager.openContainingFolder"));
        show.addActionListener(e -> window.openContainingFolder(menuLetter.file));
        JMenuItem email = new JMenuItem(I18n.t("manager.email"));
        email.addActionListener(e -> window.emailLetter(menuLetter));
        JMenuItem invoice = new JMenuItem(I18n.t("manager.letters.showInvoice"));
        invoice.addActionListener(e -> window.showInvoice(menuLetter.reference));
        JMenuItem delete = new JMenuItem(I18n.t("manager.delete"));
        delete.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0));
        delete.addActionListener(e -> window.deleteLetter(menuLetter));
        for (JMenuItem i : new JMenuItem[]{open, system, show, email, invoice})
            popup.add(i);
        popup.addSeparator();
        popup.add(delete);
        popup.addPopupMenuListener(new PopupMenuListener() {
            @Override
            public void popupMenuWillBecomeVisible(PopupMenuEvent e) {
                Point p = table.getMousePosition();
                int row = p == null ? -1 : table.rowAtPoint(p);
                if (row >= 0)
                    table.setRowSelectionInterval(row, row);
                Letter l = selected();
                menuLetter = l;
                for (JMenuItem i : new JMenuItem[]{open, system, show, email, delete})
                    i.setEnabled(l != null);
                invoice.setEnabled(l != null && window.hasInvoice(l.reference));
            }

            @Override
            public void popupMenuWillBecomeInvisible(PopupMenuEvent e) {
            }

            @Override
            public void popupMenuCanceled(PopupMenuEvent e) {
            }
        });
        return popup;
    }

    void setLetters(Path folder, List<Letter> letters) {
        Letter keep = selected();
        this.folder = folder;
        this.letters.clear();
        this.letters.addAll(letters);
        model.fireTableDataChanged();
        if (keep != null)
            for (int i = 0; i < this.letters.size(); ++i)
                if (this.letters.get(i).file.equals(keep.file)) {
                    int row = table.convertRowIndexToView(i);
                    if (row >= 0)
                        table.setRowSelectionInterval(row, row);
                }
        count.setText(letters.isEmpty() ? I18n.t("manager.letters.none")
                : I18n.t("manager.letters.count", letters.size()));
    }

    /**
     * Selects a letter, e.g. a new one. A search that hides it is cleared.
     *
     * @param file Its file, null to select none.
     */
    void select(Path file) {
        if (file == null)
            table.clearSelection();
        for (int i = 0; i < letters.size(); ++i)
            if (letters.get(i).file.equals(file)) {
                if (table.convertRowIndexToView(i) < 0)
                    search.setText("");
                int row = table.convertRowIndexToView(i);
                table.setRowSelectionInterval(row, row);
                table.scrollRectToVisible(table.getCellRect(row, 0, true));
            }
    }

    void setEmails(Map<Path, LocalDate> emails) {
        this.emails = emails;
        if (!letters.isEmpty())
            // Not fireTableDataChanged: the selection stays.
            model.fireTableRowsUpdated(0, letters.size() - 1);
    }

    private Letter selected() {
        int row = table.getSelectedRow();
        return row < 0 ? null : letters.get(table.convertRowIndexToModel(row));
    }

    private void filter() {
        String text = search.getText().trim();
        sorter.setRowFilter(text.isEmpty() ? null : RowFilter.regexFilter("(?iu)" + Pattern.quote(text), 1, 2, 3, 4));
    }
}
