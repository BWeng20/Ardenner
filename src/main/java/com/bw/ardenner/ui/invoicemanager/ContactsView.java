package com.bw.ardenner.ui.invoicemanager;

import com.bw.ardenner.I18n;
import com.bw.ardenner.invoice.InvoiceEntry;
import com.bw.ardenner.invoice.InvoiceFiles;
import com.bw.ardenner.invoice.InvoiceStatus;
import com.bw.ardenner.invoice.Party;
import com.bw.ardenner.invoicemanager.Contacts;
import com.bw.ardenner.invoicemanager.Ledger;
import com.bw.ardenner.ui.LafStyle;
import com.bw.ardenner.ui.invoicelist.InvoiceTable;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.RowFilter;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableRowSorter;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * The address book of the business: the contacts with a search, and for the selected one its invoices and its history
 * (invoices, payments, reminders and letters by date). A new invoice or letter can be started for it.
 */
final class ContactsView extends JPanel {

    /**
     * A line of the history of a contact.
     *
     * @param file The file to open, null if there is none (a payment).
     */
    private record Event(LocalDate date, String kind, String text, String amount, Path file) {
    }

    private final List<Party> contacts = new ArrayList<>();
    private List<InvoiceFiles> invoices = List.of();
    private Map<Path, InvoiceStatus> statuses = Map.of();
    private Ledger ledger = new Ledger();
    private List<Letter> letters = List.of();
    /**
     * What is open per contact (index in the list), as text, e.g. "119,00 EUR".
     */
    private final List<String> openTexts = new ArrayList<>();
    private final NumberFormat amounts = InvoiceTable.amountFormat();
    private final DateTimeFormatter dates = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
            .withLocale(I18n.getLocale());
    private final Model model = new Model();
    private final JTable table = new JTable(model);
    private final TableRowSorter<Model> sorter = new TableRowSorter<>(model);
    private final JTextField search = new JTextField(16);
    private final JButton newInvoice = new JButton(I18n.t("manager.contacts.newInvoice"));
    private final JButton newLetter = new JButton(I18n.t("manager.contacts.newLetter"));
    private final JLabel invoicesTitle = new JLabel(" ");
    private final InvoiceTable invoiceTable;
    private final JLabel totals = new JLabel(" ");
    private final List<Event> history = new ArrayList<>();
    private final HistoryModel historyModel = new HistoryModel();
    private final JTable historyTable = new JTable(historyModel);

    private final class Model extends AbstractTableModel {
        @Override
        public int getRowCount() {
            return contacts.size();
        }

        @Override
        public int getColumnCount() {
            return 5;
        }

        @Override
        public String getColumnName(int column) {
            return switch (column) {
                case 0 -> I18n.t("party.name");
                case 1 -> I18n.t("invoiceList.col.customerId");
                case 2 -> I18n.t("party.city");
                case 3 -> I18n.t("party.email");
                default -> I18n.t("invoiceList.col.open");
            };
        }

        @Override
        public Object getValueAt(int row, int column) {
            Party p = contacts.get(row);
            return switch (column) {
                case 0 -> p.displayName();
                case 1 -> p.customerId;
                case 2 -> p.city;
                case 3 -> p.email;
                default -> row < openTexts.size() ? openTexts.get(row) : null;
            };
        }
    }

    private final class HistoryModel extends AbstractTableModel {
        @Override
        public int getRowCount() {
            return history.size();
        }

        @Override
        public int getColumnCount() {
            return 4;
        }

        @Override
        public String getColumnName(int column) {
            return I18n.t("manager.history.col." + column);
        }

        @Override
        public Object getValueAt(int row, int column) {
            Event e = history.get(row);
            return switch (column) {
                case 0 -> e.date() == null ? "" : dates.format(e.date());
                case 1 -> e.kind();
                case 2 -> e.text();
                default -> e.amount();
            };
        }
    }

    ContactsView(InvoiceManagerWindow window) {
        super(new BorderLayout(0, 8));
        invoiceTable = new InvoiceTable(window, InvoiceTable.NUMBER, InvoiceTable.DATE, InvoiceTable.DUE,
                InvoiceTable.GROSS, InvoiceTable.OPEN, InvoiceTable.LAST_PAYMENT, InvoiceTable.STATUS, InvoiceTable.CURRENCY, InvoiceTable.TYPE,
                InvoiceTable.FILES, InvoiceTable.NOTE);
        invoiceTable.setHideableColumns("manager-contact-invoices");
        JMenuItem inList = new JMenuItem(I18n.t("manager.contacts.showInList"));
        inList.addActionListener(e -> {
            InvoiceFiles i = invoiceTable.selectedInvoice();
            if (i != null && i.data().number() != null)
                window.showInvoice(i.data().number());
        });
        invoiceTable.addMenuItems(inList);
        setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));

        search.putClientProperty("JTextField.placeholderText", I18n.t("manager.contacts.search"));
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
        newInvoice.setToolTipText(I18n.t("manager.contacts.newInvoice.tip"));
        newInvoice.addActionListener(e -> {
            Party p = selected();
            if (p != null)
                window.newInvoice(p);
        });
        newLetter.setToolTipText(I18n.t("manager.contacts.newLetter.tip"));
        newLetter.addActionListener(e -> {
            Party p = selected();
            if (p != null)
                window.newLetter(p);
        });
        JButton mailMerge = new JButton(I18n.t("manager.contacts.mailMerge"));
        mailMerge.setToolTipText(I18n.t("manager.contacts.mailMerge.tip"));
        mailMerge.addActionListener(e -> window.mailMerge());
        JButton edit = new JButton(I18n.t("manager.contacts.edit"));
        edit.setToolTipText(I18n.t("manager.contacts.edit.tip"));
        edit.addActionListener(e -> window.editContacts());
        JButton importGlobal = new JButton(I18n.t("manager.contacts.import"));
        importGlobal.setToolTipText(I18n.t("manager.contacts.import.tip"));
        importGlobal.addActionListener(e -> window.importContacts());
        // Contacts from and for other address books (Outlook, Google, Apple, Thunderbird).
        JPopupMenu vcardMenu = new JPopupMenu();
        JMenuItem vcardImport = new JMenuItem(I18n.t("manager.contacts.vcard.import"));
        vcardImport.setToolTipText(I18n.t("manager.contacts.vcard.import.tip"));
        vcardImport.addActionListener(e -> window.importVCard());
        JMenuItem vcardExportOne = new JMenuItem(I18n.t("manager.contacts.vcard.exportOne"));
        vcardExportOne.setToolTipText(I18n.t("manager.contacts.vcard.exportOne.tip"));
        vcardExportOne.addActionListener(e -> window.exportVCard(selected()));
        JMenuItem vcardExportAll = new JMenuItem(I18n.t("manager.contacts.vcard.exportAll"));
        vcardExportAll.setToolTipText(I18n.t("manager.contacts.vcard.exportAll.tip"));
        vcardExportAll.addActionListener(e -> window.exportAllVCards());
        vcardMenu.add(vcardImport);
        vcardMenu.add(vcardExportOne);
        vcardMenu.add(vcardExportAll);
        JButton vcard = new JButton(I18n.t("manager.contacts.vcard") + " \u25BE");
        vcard.setToolTipText(I18n.t("manager.contacts.vcard.tip"));
        vcard.addActionListener(e -> {
            vcardExportOne.setEnabled(selected() != null);
            vcardMenu.show(vcard, 0, vcard.getHeight());
        });
        add(new ButtonRow(List.of(search, newInvoice, newLetter, mailMerge), List.of(edit, importGlobal, vcard)),
                BorderLayout.NORTH);

        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setRowSorter(sorter);
        table.setFillsViewportHeight(true);
        DefaultTableCellRenderer rightAligned = new DefaultTableCellRenderer();
        rightAligned.setHorizontalAlignment(SwingConstants.RIGHT);
        table.getColumnModel().getColumn(4).setCellRenderer(rightAligned);
        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting())
                showInvoices();
        });
        table.setToolTipText(I18n.t("manager.contacts.table.tip"));
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                Party p = selected();
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e) && p != null)
                    window.editContact(p);
            }
        });

        historyTable.setFillsViewportHeight(true);
        historyTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        historyTable.getColumnModel().getColumn(0).setPreferredWidth(90);
        historyTable.getColumnModel().getColumn(1).setPreferredWidth(110);
        historyTable.getColumnModel().getColumn(2).setPreferredWidth(260);
        historyTable.getColumnModel().getColumn(3).setPreferredWidth(100);
        historyTable.getColumnModel().getColumn(3).setCellRenderer(rightAligned);
        historyTable.setToolTipText(I18n.t("manager.history.tip"));
        historyTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int row = historyTable.getSelectedRow();
                if (e.getClickCount() == 2 && row >= 0 && history.get(row).file() != null)
                    window.openFile(history.get(row).file());
            }
        });

        JPanel invoicesPanel = new JPanel(new BorderLayout(0, 6));
        invoicesPanel.add(new JScrollPane(invoiceTable), BorderLayout.CENTER);
        invoicesPanel.add(totals, BorderLayout.SOUTH);
        JTabbedPane details = new JTabbedPane();
        details.addTab(I18n.t("manager.contacts.invoices"), invoicesPanel);
        details.addTab(I18n.t("manager.contacts.history"), new JScrollPane(historyTable));

        JPanel detailPanel = new JPanel(new BorderLayout(0, 6));
        LafStyle.font(invoicesTitle, "Label.font", Font.BOLD, 1f);
        detailPanel.add(invoicesTitle, BorderLayout.NORTH);
        detailPanel.add(details, BorderLayout.CENTER);

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, new JScrollPane(table), detailPanel);
        // The invoices have more columns than the contacts.
        table.setPreferredScrollableViewportSize(new Dimension(400, 400));
        table.getColumnModel().getColumn(0).setPreferredWidth(130);
        split.setResizeWeight(0.2);
        split.setBorder(null);
        add(split, BorderLayout.CENTER);
        showInvoices();
    }

    /**
     * Shows the contacts and the invoices. The selected contact stays selected if it is still there.
     *
     * @param statuses The status of the invoices, see {@link Ledger#status}.
     * @param letters  The letters of the business, for the history.
     */
    void setData(List<Party> contacts, List<InvoiceFiles> invoices, Map<Path, InvoiceStatus> statuses, Ledger ledger,
                 List<Letter> letters) {
        Party selected = selected();
        this.contacts.clear();
        this.contacts.addAll(contacts);
        this.invoices = invoices;
        this.statuses = statuses;
        this.ledger = ledger;
        this.letters = letters;
        openTexts.clear();
        for (Party p : contacts)
            openTexts.add(openText(Contacts.invoicesOf(p, invoices)));
        invoiceTable.setStatuses(statuses);
        model.fireTableDataChanged();
        if (selected != null)
            for (int i = 0; i < this.contacts.size(); ++i)
                if (this.contacts.get(i).sameIdentity(selected)) {
                    int row = table.convertRowIndexToView(i);
                    if (row >= 0)
                        table.getSelectionModel().setSelectionInterval(row, row);
                    break;
                }
        showInvoices();
    }

    /**
     * Selects a contact and shows its invoices. A search that hides it is cleared.
     *
     * @param contact One of the contacts, or a copy of it from before they were read again.
     */
    void select(Party contact) {
        int index = contacts.indexOf(contact);
        for (int i = 0; index < 0 && i < contacts.size(); ++i)
            if (contacts.get(i).sameIdentity(contact))
                index = i;
        if (index < 0)
            return;
        if (table.convertRowIndexToView(index) < 0)
            search.setText("");
        int row = table.convertRowIndexToView(index);
        table.setRowSelectionInterval(row, row);
        table.scrollRectToVisible(table.getCellRect(row, 0, true));
    }

    private void filter() {
        String text = search.getText().trim();
        sorter.setRowFilter(text.isEmpty() ? null : RowFilter.regexFilter("(?iu)" + Pattern.quote(text), 0, 1, 2, 3));
    }

    private Party selected() {
        int row = table.getSelectedRow();
        return row < 0 ? null : contacts.get(table.convertRowIndexToModel(row));
    }

    private void showInvoices() {
        Party p = selected();
        newInvoice.setEnabled(p != null);
        newLetter.setEnabled(p != null);
        history.clear();
        if (p == null) {
            invoicesTitle.setText(I18n.t("manager.contacts.choose"));
            invoiceTable.setInvoices(List.of());
            totals.setText(" ");
            historyModel.fireTableDataChanged();
            return;
        }
        List<InvoiceFiles> own = Contacts.invoicesOf(p, invoices);
        invoicesTitle.setText(I18n.t("manager.contacts.invoicesOf", p.displayName()));
        invoiceTable.setInvoices(own);
        totals.setText(InvoicesView.totals(own, statuses));
        fillHistory(p, own);
        historyModel.fireTableDataChanged();
    }

    /**
     * The invoices of the contact, their payments and reminders, and the letters to it, the latest first.
     */
    private void fillHistory(Party p, List<InvoiceFiles> own) {
        for (InvoiceFiles i : own) {
            InvoiceEntry e = i.data();
            String currency = e.currency() == null ? "" : " " + e.currency();
            history.add(new Event(e.issueDate(), I18n.t(e.isCreditNote() ? "invoiceList.creditNote"
                    : "invoiceList.invoice"), e.number(), amount(e.gross(), currency), i.document()));
            if (e.number() == null)
                continue;
            for (Ledger.Payment pay : ledger.paymentsOf(e.number()))
                history.add(new Event(pay.date(), I18n.t("manager.history.payment"),
                        e.number() + (pay.note() == null ? "" : " – " + pay.note()), amount(pay.amount(), currency),
                        null));
            for (Ledger.Reminder r : ledger.remindersOf(e.number()))
                history.add(new Event(r.date(), I18n.t("manager.history.reminder", r.level()), e.number(), "",
                        letterFile(r)));
        }
        for (Letter l : letters)
            if (l.recipient != null && Party.sameName(l.recipient, p.fullName()) && !isReminder(l))
                history.add(new Event(l.date, I18n.t("manager.history.letter"),
                        l.subject == null ? l.file.getFileName().toString() : l.subject, "", l.file));
        history.sort((a, b) -> a.date() == null ? 1 : b.date() == null ? -1 : b.date().compareTo(a.date()));
    }

    /**
     * The file of the letter of a reminder, null if there is none.
     */
    private Path letterFile(Ledger.Reminder r) {
        Letter l = Letter.of(r, letters);
        return l == null ? null : l.file;
    }

    /**
     * True if the letter is a payment reminder of the ledger, see {@link Letter#isLetterOf}.
     */
    private boolean isReminder(Letter l) {
        if (l.reference == null)
            return false;
        for (Ledger.Reminder r : ledger.remindersOf(l.reference))
            if (l.isLetterOf(r))
                return true;
        return false;
    }

    private String amount(BigDecimal value, String currency) {
        return value == null ? "" : amounts.format(value) + currency;
    }

    /**
     * What is open on the invoices, per currency; null if nothing.
     */
    private String openText(List<InvoiceFiles> own) {
        Map<String, BigDecimal> open = new TreeMap<>();
        for (InvoiceFiles i : own) {
            InvoiceStatus s = statuses.get(i.data().file());
            if (s != null && s.state().isOpen())
                open.merge(i.data().currency() == null ? "" : i.data().currency(), s.open(), BigDecimal::add);
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, BigDecimal> e : open.entrySet()) {
            if (!sb.isEmpty())
                sb.append(", ");
            sb.append(amounts.format(e.getValue())).append(e.getKey().isEmpty() ? "" : " " + e.getKey());
        }
        return sb.isEmpty() ? null : sb.toString();
    }
}
