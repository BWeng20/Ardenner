package com.bw.ardenner.ui.invoicelist;

import com.bw.ardenner.ui.LinkHandlerFactory;
import com.bw.ardenner.I18n;
import com.bw.ardenner.Preferences;
import com.bw.ardenner.invoice.InvoiceEntry;
import com.bw.ardenner.invoice.InvoiceFiles;
import com.bw.ardenner.invoice.InvoiceList;
import com.bw.ardenner.invoice.InvoiceStatus;
import com.bw.ardenner.ui.wizard.WizardHost;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.RowSorter;
import javax.swing.SortOrder;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableColumn;
import javax.swing.table.TableColumnModel;
import java.awt.Color;
import java.awt.Component;
import java.awt.FontMetrics;
import java.awt.Point;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Collator;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Invoices in a table, see {@link InvoiceFiles}: one row per invoice, which can be expanded to show its files. Used by
 * the invoice overview and by the Invoice Manager; each chooses its columns.<br>
 * The table sorts and filters itself, so the files stay below their invoice. A double click opens a file with
 * {@link WizardHost#openFile}; on an invoice its PDF, or its XML if it has none.
 */
public final class InvoiceTable extends JTable {

    /**
     * The columns. {@link #STATUS}, {@link #OPEN}, {@link #REMINDER} and {@link #LAST_PAYMENT} need
     * {@link #setStatuses}, {@link #EMAIL} needs {@link #setEmails}.
     */
    public static final int NUMBER = 0, DATE = 1, DUE = 2, TYPE = 3, SELLER = 4, BUYER = 5, CUSTOMER = 6, NET = 7,
            TAX = 8, GROSS = 9, CURRENCY = 10, FILES = 11, FILE = 12, NOTE = 13, STATUS = 14, OPEN = 15, REMINDER = 16,
            LAST_PAYMENT = 17, EMAIL = 18;

    private static final String[] COLUMN_KEYS = {"number", "date", "due", "type", "seller", "buyer", "customerId", "net",
            "tax", "gross", "currency", "files", "file", "note", "status", "open", "reminder", "lastPayment", "email"};
    private static final int[] COLUMN_WIDTHS = {170, 75, 75, 110, 180, 180, 90, 75, 75, 75, 70, 80, 170, 110, 220, 75,
            120, 75, 75};

    /**
     * A line of the table: an invoice, or one of its files if file is not null.
     */
    private record Row(InvoiceFiles invoice, Path file) {
    }

    private final WizardHost host;
    private final int[] columns;
    private final List<InvoiceFiles> invoices = new ArrayList<>();
    private final List<InvoiceFiles> shown = new ArrayList<>();
    private final List<Row> rows = new ArrayList<>();
    /**
     * The files of the expanded invoices, so an invoice stays expanded when it is read again or gets another file.
     */
    private final Set<Path> expanded = new HashSet<>();
    private final Model model = new Model();
    private final Collator collator = Collator.getInstance(I18n.getLocale());
    private final NumberFormat amounts = amountFormat();
    private final DateTimeFormatter dates = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
            .withLocale(I18n.getLocale());
    private InvoiceList.Filter filter = InvoiceList.Filter.NONE;
    /**
     * The status of the invoices by the file of their data, for {@link #STATUS} and {@link #OPEN}.
     */
    private Map<Path, InvoiceStatus> statuses = Map.of();
    /**
     * The days the last e-mails were created, by the attached file, for {@link #EMAIL}.
     */
    private Map<Path, LocalDate> emails = Map.of();
    /**
     * Column names that differ from the usual ones, by column.
     */
    private final Map<Integer, String> names = new HashMap<>();
    private Path folder;
    private int sortColumn;
    private boolean ascending;
    private final JPopupMenu popup;
    /**
     * The columns by their index in the model. A column that is not in the column model is hidden, see
     * {@link #updateColumns}.
     */
    private final TableColumn[] allColumns;
    /**
     * The columns the user hid, e.g. {@link #NOTE}. Remembered under {@link #columnsKey}.
     */
    private final Set<Integer> hiddenColumns = new HashSet<>();
    /**
     * The key of the preference with the hidden columns, null if the user can't hide columns.
     */
    private String columnsKey;
    /**
     * True if all invoices have the same currency: {@link #CURRENCY} is not shown then, the sums name it.
     */
    private boolean oneCurrency;

    private final class Model extends AbstractTableModel {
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
            String name = names.get(columns[column]);
            return name != null ? name : columnName(columns[column]);
        }

        @Override
        public Class<?> getColumnClass(int column) {
            return columnClass(columns[column]);
        }

        @Override
        public Object getValueAt(int row, int column) {
            Row r = rows.get(row);
            if (r.file() == null)
                return value(r.invoice(), columns[column]);
            if (column == 0)
                return relativeName(r.invoice(), r.file());
            return columns[column] == TYPE ? fileKind(r.invoice(), r.file()) : null;
        }
    }

    /**
     * Only holds the sort order, for the arrow in the header: the table sorts the invoices, so the files stay below
     * their invoice. The rows of the view are those of the model.
     */
    private final class Sorter extends RowSorter<Model> {
        @Override
        public Model getModel() {
            return model;
        }

        @Override
        public void toggleSortOrder(int column) {
            ascending = column == sortColumn ? !ascending : columnClass(columns[column]) != LocalDate.class;
            sortColumn = column;
            showRows();
            fireSortOrderChanged();
        }

        @Override
        public int convertRowIndexToModel(int index) {
            return index;
        }

        @Override
        public int convertRowIndexToView(int index) {
            return index;
        }

        @Override
        public void setSortKeys(List<? extends SortKey> keys) {
            if (keys == null || keys.isEmpty())
                return;
            sortColumn = keys.get(0).getColumn();
            ascending = keys.get(0).getSortOrder() != SortOrder.DESCENDING;
            showRows();
            fireSortOrderChanged();
        }

        @Override
        public List<? extends SortKey> getSortKeys() {
            return List.of(new SortKey(sortColumn, ascending ? SortOrder.ASCENDING : SortOrder.DESCENDING));
        }

        @Override
        public int getViewRowCount() {
            return rows.size();
        }

        @Override
        public int getModelRowCount() {
            return rows.size();
        }

        @Override
        public void modelStructureChanged() {
        }

        @Override
        public void allRowsChanged() {
        }

        @Override
        public void rowsInserted(int firstRow, int endRow) {
        }

        @Override
        public void rowsDeleted(int firstRow, int endRow) {
        }

        @Override
        public void rowsUpdated(int firstRow, int endRow) {
        }

        @Override
        public void rowsUpdated(int firstRow, int endRow, int column) {
        }
    }

    /**
     * @param host    Opens the files, see {@link WizardHost#openFile}.
     * @param columns The columns, e.g. {@link #NUMBER}. The first one shows the files of an expanded invoice.
     */
    public InvoiceTable(WizardHost host, int... columns) {
        this.host = host;
        this.columns = columns.clone();
        setModel(model);
        setRowSorter(new Sorter());
        setSort(DATE, false);
        setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        setFillsViewportHeight(true);
        Cell cell = new Cell();
        setDefaultRenderer(Object.class, cell);
        setDefaultRenderer(String.class, cell);
        setDefaultRenderer(LocalDate.class, cell);
        setDefaultRenderer(BigDecimal.class, cell);
        allColumns = new TableColumn[columns.length];
        for (int c = 0; c < columns.length; ++c) {
            allColumns[c] = getColumnModel().getColumn(c);
            allColumns[c].setPreferredWidth(COLUMN_WIDTHS[columns[c]]);
            setHeader(c);
            // A number, a date or an amount that is cut off is of no use: if there is little room, the texts get less.
            FontMetrics fm = getFontMetrics(getFont());
            if (columns[c] == NUMBER)
                allColumns[c].setMinWidth(fm.stringWidth("RE-2026-0001") + 26);
            else if (columnClass(columns[c]) != String.class)
                allColumns[c].setMinWidth(fm.stringWidth("30.12.2000") + 10);
        }

        addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                Row r = toggleAt(e);
                if (r != null)
                    setExpanded(r.invoice(), !isExpanded(r.invoice()));
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e) && toggleAt(e) == null)
                    openSelected();
            }
        });
        bindKey(KeyEvent.VK_RIGHT, "expandInvoice", true);
        bindKey(KeyEvent.VK_LEFT, "collapseInvoice", false);
        getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "openInvoice");
        getActionMap().put("openInvoice", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                openSelected();
            }
        });
        popup = createPopup();
        setComponentPopupMenu(popup);
    }

    /**
     * Adds entries to the menu of a row, after a separator, e.g. the actions of the Invoice Manager on an invoice. The
     * row under the mouse is selected before the menu is shown: actions that follow the selection are up to date.
     */
    public void addMenuItems(JMenuItem... items) {
        popup.addSeparator();
        for (JMenuItem i : items)
            popup.add(i);
    }

    /**
     * The menu of a row: open it as with a double click, or in the program the system has for the file.
     */
    private JPopupMenu createPopup() {
        JPopupMenu popup = new JPopupMenu();
        JMenuItem open = new JMenuItem(I18n.t("invoiceList.open"));
        open.addActionListener(e -> openSelected());
        JMenuItem system = new JMenuItem(I18n.t("invoiceList.openWithSystem"));
        system.addActionListener(e -> {
            Path file = selectedFile();
            if (file != null)
                openWithSystem(this, file);
        });
        popup.add(open);
        popup.add(system);
        popup.addPopupMenuListener(new PopupMenuListener() {
            @Override
            public void popupMenuWillBecomeVisible(PopupMenuEvent e) {
                // The row under the mouse; null when the menu is opened by the keyboard.
                Point p = getMousePosition();
                int row = p == null ? -1 : rowAtPoint(p);
                if (row >= 0)
                    setRowSelectionInterval(row, row);
                boolean selected = getSelectedRow() >= 0;
                open.setEnabled(selected);
                system.setEnabled(selected);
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

    // ---------------------------------------------------------------- settings and data

    /**
     * Sorts by a column, see {@link #NUMBER}. Ignored if the table doesn't have the column.
     */
    public void setSort(int column, boolean ascending) {
        for (int c = 0; c < columns.length; ++c)
            if (columns[c] == column) {
                getRowSorter().setSortKeys(List.of(new RowSorter.SortKey(c,
                        ascending ? SortOrder.ASCENDING : SortOrder.DESCENDING)));
                return;
            }
    }

    /**
     * The folder that was read: the column {@link #FILE} shows the paths relative to it.
     */
    public void setFolder(Path folder) {
        this.folder = folder;
        showRows();
    }

    /**
     * Gives a column another name than the usual one, e.g. "Customer" for the buyer in the Invoice Manager.
     */
    public void setColumnName(int column, String name) {
        names.put(column, name);
        // Only the header: a new structure would lose the widths of the columns.
        for (int c = 0; c < columns.length; ++c)
            if (columns[c] == column)
                setHeader(c);
        if (getTableHeader() != null)
            getTableHeader().repaint();
    }

    /**
     * Shows the name of a column in the header. In a narrow column, a name that is wider than a date gets two lines, so
     * it doesn't take more room than the content.
     */
    private void setHeader(int c) {
        String name = model.getColumnName(c);
        int space = name.lastIndexOf(' ');
        FontMetrics fm = getFontMetrics(getFont());
        if (space < 0 || COLUMN_WIDTHS[columns[c]] > 90
                || fm.stringWidth(name) <= fm.stringWidth(dates.format(LocalDate.of(2000, 12, 30))) * 1.2) {
            allColumns[c].setHeaderRenderer(null);
            allColumns[c].setHeaderValue(name);
            return;
        }
        allColumns[c].setHeaderValue("<html><center>" + name.substring(0, space) + "<br>" + name.substring(space + 1)
                + "</center></html>");
        // The usual renderer, but set: the header takes its height only from the first column without own renderer.
        allColumns[c].setHeaderRenderer((table, value, selected, focus, row, column) -> table.getTableHeader()
                .getDefaultRenderer().getTableCellRendererComponent(table, value, selected, focus, row, column));
    }

    /**
     * Lets the user hide columns with the menu of the table header, except the first one. The hidden columns are
     * remembered.
     *
     * @param key The name the hidden columns of this table are remembered under, e.g. "manager-invoices".
     */
    public void setHideableColumns(String key) {
        columnsKey = "columns-hidden-" + key;
        hiddenColumns.clear();
        for (String id : Preferences.getInstance().getString(columnsKey, "").split(","))
            for (int c = 1; c < columns.length; ++c)
                if (COLUMN_KEYS[columns[c]].equals(id.trim()))
                    hiddenColumns.add(columns[c]);
        JPopupMenu menu = new JPopupMenu();
        menu.addPopupMenuListener(new PopupMenuListener() {
            @Override
            public void popupMenuWillBecomeVisible(PopupMenuEvent e) {
                menu.removeAll();
                for (int c = 1; c < columns.length; ++c) {
                    int column = columns[c];
                    JCheckBoxMenuItem item = new JCheckBoxMenuItem(model.getColumnName(c),
                            !hiddenColumns.contains(column));
                    // Shown only for several currencies: the user's choice counts then.
                    if (column == CURRENCY && oneCurrency) {
                        item.setEnabled(false);
                        item.setToolTipText(I18n.t("invoiceList.oneCurrency"));
                    }
                    item.addActionListener(a -> showColumn(column, item.isSelected()));
                    menu.add(item);
                }
            }

            @Override
            public void popupMenuWillBecomeInvisible(PopupMenuEvent e) {
            }

            @Override
            public void popupMenuCanceled(PopupMenuEvent e) {
            }
        });
        // A placeholder: an empty menu is not shown.
        menu.add(new JMenuItem());
        getTableHeader().setComponentPopupMenu(menu);
        getTableHeader().setToolTipText(I18n.t("invoiceList.columns.tip"));
        updateColumns();
    }

    /**
     * Shows or hides a column the user chose in the menu of the header, and remembers it.
     */
    private void showColumn(int column, boolean show) {
        if (show)
            hiddenColumns.remove(column);
        else
            hiddenColumns.add(column);
        StringBuilder ids = new StringBuilder();
        for (int c = 1; c < columns.length; ++c)
            if (hiddenColumns.contains(columns[c]))
                ids.append(ids.isEmpty() ? "" : ",").append(COLUMN_KEYS[columns[c]]);
        if (columnsKey != null)
            Preferences.getInstance().set(columnsKey, ids.toString());
        updateColumns();
    }

    /**
     * Puts the columns that are shown into the column model, in their order. The first column is always shown; a
     * column the user moved goes back to its place when another one is shown or hidden.
     */
    private void updateColumns() {
        // Sorting in the constructor shows the rows before the columns are known.
        if (allColumns == null)
            return;
        List<TableColumn> wanted = new ArrayList<>();
        for (int c = 0; c < columns.length; ++c)
            if (c == 0 || !(hiddenColumns.contains(columns[c]) || (columns[c] == CURRENCY && oneCurrency)))
                wanted.add(allColumns[c]);
        TableColumnModel cm = getColumnModel();
        List<TableColumn> current = new ArrayList<>(java.util.Collections.list(cm.getColumns()));
        if (new HashSet<>(current).equals(new HashSet<>(wanted)))
            return;
        for (TableColumn tc : current)
            cm.removeColumn(tc);
        for (TableColumn tc : wanted)
            cm.addColumn(tc);
    }

    /**
     * The status of the invoices, by the file of their data (see {@link InvoiceStatus}).
     */
    public void setStatuses(Map<Path, InvoiceStatus> statuses) {
        this.statuses = Map.copyOf(statuses);
        showRows();
    }

    /**
     * The days the last e-mails with the invoices were created, by the attached file (absolute).
     */
    public void setEmails(Map<Path, LocalDate> emails) {
        this.emails = Map.copyOf(emails);
        showRows();
    }

    /**
     * The invoice of the selected row (also if a file of it is selected), null if none.
     */
    public InvoiceFiles selectedInvoice() {
        int row = getSelectedRow();
        return row < 0 || row >= rows.size() ? null : rows.get(row).invoice();
    }

    /**
     * The invoices of the selected rows (also if only a file of one is selected), in the order of the table. For a
     * table that allows several rows to be selected.
     */
    public List<InvoiceFiles> selectedInvoices() {
        List<InvoiceFiles> list = new ArrayList<>();
        for (int row : getSelectedRows())
            if (row < rows.size() && !list.contains(rows.get(row).invoice()))
                list.add(rows.get(row).invoice());
        return list;
    }

    /**
     * Selects the invoice that has the file.
     *
     * @return False if it isn't in the list, e.g. because of the filter: the selection stays then.
     */
    public boolean select(Path file) {
        for (Row r : rows)
            if (r.file() == null && r.invoice().hasFile(file)) {
                select(r);
                return true;
            }
        return false;
    }

    public void setInvoices(List<InvoiceFiles> invoices) {
        this.invoices.clear();
        this.invoices.addAll(invoices);
        showRows();
    }

    /**
     * Shows only the invoices the filter accepts.
     */
    public void setFilter(InvoiceList.Filter filter) {
        this.filter = filter;
        showRows();
    }

    /**
     * All invoices, also those the filter doesn't show.
     */
    public List<InvoiceFiles> invoices() {
        return List.copyOf(invoices);
    }

    /**
     * The invoices the filter shows, in the order of the table.
     */
    public List<InvoiceFiles> shown() {
        return List.copyOf(shown);
    }

    static String columnName(int column) {
        return I18n.t("invoiceList.col." + COLUMN_KEYS[column]);
    }

    static Class<?> columnClass(int column) {
        return switch (column) {
            case DATE, DUE, LAST_PAYMENT, EMAIL -> LocalDate.class;
            case NET, TAX, GROSS, OPEN -> BigDecimal.class;
            default -> String.class;
        };
    }

    /**
     * The value of an invoice in a column, see {@link #NUMBER}.
     */
    Object value(InvoiceFiles invoice, int column) {
        InvoiceEntry e = invoice.data();
        if (!e.isReadable())
            return switch (column) {
                case NUMBER -> e.number() != null ? e.number() : e.file().getFileName().toString();
                case SELLER -> e.seller();
                case FILE -> path(e.file());
                case NOTE -> e.error();
                default -> null;
            };
        return switch (column) {
            case NUMBER -> e.number();
            case DATE -> e.issueDate();
            case DUE -> e.dueDate();
            case TYPE -> e.isCreditNote() ? I18n.t("invoiceList.creditNote") : I18n.t("invoiceList.invoice");
            case SELLER -> e.seller();
            case BUYER -> e.buyer();
            case CUSTOMER -> e.buyerId();
            case NET -> e.net();
            case TAX -> e.tax();
            case GROSS -> e.gross();
            case CURRENCY -> e.currency();
            case FILES -> formats(invoice);
            case FILE -> path(invoice.files().get(0));
            case STATUS -> {
                InvoiceStatus s = statuses.get(e.file());
                yield s == null ? null : s.remind() ? I18n.t("invoiceList.status.remind", statusText(s.state()))
                        : statusText(s.state());
            }
            case LAST_PAYMENT -> {
                InvoiceStatus s = statuses.get(e.file());
                yield s == null ? null : s.lastPayment();
            }
            case REMINDER -> {
                InvoiceStatus s = statuses.get(e.file());
                yield s == null || s.reminder() == 0 ? null : I18n.t("invoiceList.reminderValue", s.reminder(),
                        dates.format(s.reminded()));
            }
            case EMAIL -> {
                LocalDate created = null;
                for (Path f : invoice.files())
                    if (created == null)
                        created = emails.get(f.toAbsolutePath().normalize());
                yield created;
            }
            case OPEN -> {
                InvoiceStatus s = statuses.get(e.file());
                yield s == null || !s.state().isOpen() ? null : s.open();
            }
            case NOTE -> e.typed() ? I18n.t("invoiceList.typed") : null;
            default -> null;
        };
    }

    /**
     * The name of a state, e.g. "Overdue".
     */
    public static String statusText(InvoiceStatus.State state) {
        return I18n.t("invoiceList.status." + state.name().toLowerCase(Locale.ROOT));
    }

    private String path(Path file) {
        return folder != null && file.startsWith(folder) ? folder.relativize(file).toString() : file.toString();
    }

    public static NumberFormat amountFormat() {
        NumberFormat f = NumberFormat.getNumberInstance(I18n.getLocale());
        f.setMinimumFractionDigits(2);
        f.setMaximumFractionDigits(4);
        return f;
    }

    // ---------------------------------------------------------------- rows

    /**
     * Filters and sorts the invoices and lists them with the files of the expanded ones. The selection is kept.
     */
    private void showRows() {
        int selected = getSelectedRow();
        Row keep = selected < 0 || selected >= rows.size() ? null : rows.get(selected);
        shown.clear();
        for (InvoiceFiles i : invoices)
            if (filter.accepts(i.data()))
                shown.add(i);
        // Of all invoices, so the column doesn't come and go with the filter.
        Set<String> currencies = new HashSet<>();
        for (InvoiceFiles i : invoices)
            if (i.data().currency() != null)
                currencies.add(i.data().currency());
        oneCurrency = currencies.size() <= 1;
        updateColumns();
        shown.sort(order(columns[sortColumn], ascending));
        rows.clear();
        for (InvoiceFiles i : shown) {
            rows.add(new Row(i, null));
            if (isExpanded(i))
                for (Path f : i.files())
                    rows.add(new Row(i, f));
        }
        model.fireTableDataChanged();
        if (keep != null)
            select(keep);
    }

    /**
     * The order of a column. Invoices without value come last in both directions.
     */
    private Comparator<InvoiceFiles> order(int column, boolean ascending) {
        return (a, b) -> {
            Object x = value(a, column), y = value(b, column);
            if (x == null || y == null)
                return x == null ? (y == null ? 0 : 1) : -1;
            int c;
            if (x instanceof String s)
                c = collator.compare(s, y);
            else if (x instanceof LocalDate d)
                c = d.compareTo((LocalDate) y);
            else
                c = ((BigDecimal) x).compareTo((BigDecimal) y);
            return ascending ? c : -c;
        };
    }

    /**
     * The kinds of files, e.g. "PDF, XML".
     */
    private static String formats(InvoiceFiles invoice) {
        Set<String> kinds = new LinkedHashSet<>();
        for (Path f : invoice.files())
            kinds.add(extension(f));
        return String.join(", ", kinds);
    }

    private static String extension(Path file) {
        String name = file.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot > 0 && dot < name.length() - 1 ? name.substring(dot + 1).toUpperCase(Locale.ROOT)
                : I18n.t("invoiceList.file.other");
    }

    /**
     * The name of a file of the invoice; with its folder if it is in a folder below the one of the main file.
     */
    private static String relativeName(InvoiceFiles invoice, Path file) {
        Path base = invoice.files().get(0).getParent();
        return base != null && file.startsWith(base) ? base.relativize(file).toString() : file.getFileName().toString();
    }

    private static String fileKind(InvoiceFiles invoice, Path file) {
        if (!invoice.withData().contains(file))
            return extension(file);
        return extension(file).equals("XML") ? I18n.t("invoiceList.file.xml") : I18n.t("invoiceList.file.pdfWithXml");
    }

    private static boolean canExpand(InvoiceFiles invoice) {
        return invoice.data().isReadable();
    }

    private boolean isExpanded(InvoiceFiles invoice) {
        for (Path f : invoice.files())
            if (expanded.contains(f))
                return true;
        return false;
    }

    private void setExpanded(InvoiceFiles invoice, boolean expand) {
        if (expand == isExpanded(invoice))
            return;
        if (expand)
            expanded.addAll(invoice.files());
        else
            invoice.files().forEach(expanded::remove);
        showRows();
        if (!expand)
            select(new Row(invoice, null));
    }

    /**
     * Selects the row of the invoice (or of its file) that has the first file of the given one: after the invoices were
     * read again, it may have other files now.
     */
    private void select(Row row) {
        Path anchor = row.invoice().files().get(0);
        for (int i = 0; i < rows.size(); ++i) {
            Row r = rows.get(i);
            if (Objects.equals(r.file(), row.file()) && r.invoice().hasFile(anchor)) {
                getSelectionModel().setSelectionInterval(i, i);
                scrollRectToVisible(getCellRect(i, 0, true));
                return;
            }
        }
    }

    /**
     * The invoice whose sign to expand or collapse the mouse is on, null if it is not on one.
     */
    private Row toggleAt(MouseEvent e) {
        int row = rowAtPoint(e.getPoint());
        int column = columnAtPoint(e.getPoint());
        if (row < 0 || column < 0 || !SwingUtilities.isLeftMouseButton(e) || convertColumnIndexToModel(column) != 0)
            return null;
        Row r = rows.get(row);
        boolean onSign = e.getX() - getCellRect(row, column, false).x < expandIcon(false).getIconWidth() + 8;
        return r.file() == null && canExpand(r.invoice()) && onSign ? r : null;
    }

    /**
     * Right expands the selected invoice, left collapses it; on a file, left goes to its invoice.
     */
    private void bindKey(int key, String name, boolean expand) {
        getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(key, 0), name);
        getActionMap().put(name, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                int row = getSelectedRow();
                if (row < 0)
                    return;
                Row r = rows.get(row);
                if (r.file() != null) {
                    if (!expand)
                        select(new Row(r.invoice(), null));
                } else if (canExpand(r.invoice()))
                    setExpanded(r.invoice(), expand);
            }
        });
    }

    // ---------------------------------------------------------------- opening a file

    /**
     * The selected file, or the {@link InvoiceFiles#document} of the selected invoice; null if no row is selected.
     */
    private Path selectedFile() {
        int row = getSelectedRow();
        if (row < 0)
            return null;
        Row r = rows.get(row);
        return r.file() != null ? r.file() : r.invoice().document();
    }

    /**
     * Opens the file of {@link #selectedFile()} in the program.
     */
    private void openSelected() {
        Path file = selectedFile();
        if (file != null)
            host.openFile(file);
    }

    /**
     * Opens a file or a folder in the program the system has for it. Shows a message if that fails.
     */
    public static void openWithSystem(Component parent, Path file) {
        // A folder is shown in the file viewer, a file opened with its program; a failure is explained there.
        LinkHandlerFactory.open(Files.isDirectory(file) ? LinkHandlerFactory.folder(file) : LinkHandlerFactory.open(file),
                parent);
    }

    // ---------------------------------------------------------------- cells

    private Icon expandedIcon;
    private Icon collapsedIcon;

    private Icon expandIcon(boolean expanded) {
        Icon r;
        if ( expanded ) {
            if ( expandedIcon == null )
                expandedIcon = UIManager.getIcon("Tree.expandedIcon");
            if ( expandedIcon == null )
                expandedIcon = UIManager.getIcon("Tree.closedIcon");
            r = expandedIcon;
        } else {
            if ( collapsedIcon == null )
                collapsedIcon = UIManager.getIcon("Tree.collapsedIcon");
            if ( collapsedIcon == null )
                collapsedIcon = UIManager.getIcon("Tree.closedIcon");
            r = collapsedIcon;
        }
        return r;
    }

    @Override
    public void updateUI() {
        expandedIcon= null;
        collapsedIcon = null;
        super.updateUI();
    }

    static Color errorColor() {
        Color c = UIManager.getColor("Component.error.focusedBorderColor");
        return c != null ? c : new Color(0xcc3333);
    }

    /**
     * All cells: amounts right-aligned in the format of the language, dates in the medium format. The first column has
     * the sign to expand an invoice and the indented names of its files. Files that can't be read are shown in the
     * error color, and so are invoices whose files differ.
     */
    private final class Cell extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus,
                                                       int row, int column) {
            int modelColumn = convertColumnIndexToModel(column);
            int id = columns[modelColumn];
            Row r = rows.get(row);
            boolean unreadable = r.file() == null && !r.invoice().data().isReadable();
            InvoiceStatus status = r.file() == null && id == STATUS ? statuses.get(r.invoice().data().file()) : null;
            boolean overdue = status != null && status.state() == InvoiceStatus.State.OVERDUE;
            // Before super: the renderer keeps this color for the rows that are not selected, null is the table's.
            setForeground(unreadable || overdue ? errorColor() : null);
            Object text = value instanceof BigDecimal d ? amounts.format(d)
                    : value instanceof LocalDate d ? dates.format(d) : value;
            super.getTableCellRendererComponent(table, text, isSelected, hasFocus, row, column);
            setHorizontalAlignment(columnClass(id) == BigDecimal.class ? SwingConstants.RIGHT : SwingConstants.LEFT);
            setIcon(null);
            setToolTipText(null);
            if (modelColumn == 0) {
                int gap = 4;
                int indent = expandIcon(false).getIconWidth() + gap;
                if (r.file() != null) {
                    setBorder(BorderFactory.createEmptyBorder(0, 2 + 2 * indent, 0, 0));
                    setToolTipText(r.file().toString());
                } else if (canExpand(r.invoice())) {
                    setIcon(expandIcon(isExpanded(r.invoice())));
                    setIconTextGap(gap);
                    setBorder(BorderFactory.createEmptyBorder(0, 2, 0, 0));
                } else {
                    setBorder(BorderFactory.createEmptyBorder(0, 2 + indent, 0, 0));
                    setToolTipText(r.invoice().data().file().toString());
                }
            } else if (r.file() == null && id == FILE)
                setToolTipText(r.invoice().files().get(0).toString());
            else if (r.file() == null && id == NOTE && value != null)
                setToolTipText(r.invoice().data().filesDiffer() ? I18n.t("invoiceList.differTip")
                        : value.toString());
            return this;
        }
    }
}
