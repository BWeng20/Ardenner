package com.bw.ardenner.ui.invoicemanager;

import com.bw.ardenner.I18n;
import com.bw.ardenner.invoice.InvoiceEntry;
import com.bw.ardenner.invoice.InvoiceFiles;
import com.bw.ardenner.invoice.InvoiceList;
import com.bw.ardenner.invoice.InvoiceStatus;
import com.bw.ardenner.invoice.InvoiceStatus.State;
import com.bw.ardenner.ui.invoicelist.InvoiceTable;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * The invoices of the business: a table with their status; above it the search, the filters for the year and the
 * status, and the actions on the selected invoice, which the menu of a row has, too; below it the sums.
 */
final class InvoicesView extends JPanel {

    /**
     * The choices of the status filter, in the order of the list.
     */
    enum Show {
        ALL, OPEN, OVERDUE, REMIND, PAID, PAID_MONTH, CANCELLED, RECURRING;

        boolean accepts(InvoiceStatus s) {
            return switch (this) {
                case ALL, RECURRING, PAID_MONTH -> true;
                case OPEN -> s != null && s.state().isOpen();
                case OVERDUE -> s != null && s.state() == State.OVERDUE;
                case REMIND -> s != null && s.remind();
                case PAID -> s != null && s.state() == State.PAID;
                case CANCELLED -> s != null && (s.state() == State.CANCELLED || s.state() == State.CREDIT_NOTE);
            };
        }

        @Override
        public String toString() {
            return I18n.t("manager.show." + name().toLowerCase(Locale.ROOT));
        }
    }

    private final InvoiceManagerWindow window;
    private final InvoiceTable table;
    private final JTextField search = new JTextField(16);
    private final JComboBox<String> year = new JComboBox<>();
    private final JComboBox<Show> show = new JComboBox<>(Show.values());
    private final Action paid = action("manager.markPaid", InvoiceManagerWindow::markPaid);
    private final Action payments = action("manager.payments", PaymentsDialog::show);
    private final Action remind = action("manager.remind", InvoiceManagerWindow::remind);
    private final Action email = action("manager.email", InvoiceManagerWindow::email);
    private final Action openFolder = action("manager.openContainingFolder",
            InvoiceManagerWindow::openContainingFolder);
    private final Action copy = action("manager.copyInvoice", InvoiceManagerWindow::copyInvoice);
    private final Action repeat = action("manager.repeat", InvoiceManagerWindow::repeat);
    private final Action cancel = action("manager.cancelInvoice", InvoiceManagerWindow::cancelInvoice);
    private final JLabel totals = new JLabel(" ");
    private final JLabel unreadable = new JLabel();
    private List<InvoiceFiles> invoices = List.of();
    private Map<Path, InvoiceStatus> statuses = Map.of();
    private boolean filling;

    /**
     * An action on the selected invoice.
     */
    private interface InvoiceAction {
        void run(InvoiceManagerWindow window, InvoiceFiles invoice);
    }

    private Action action(String key, InvoiceAction run) {
        Action a = new AbstractAction(I18n.t(key)) {
            @Override
            public void actionPerformed(ActionEvent e) {
                InvoiceFiles i = table.selectedInvoice();
                if (i != null && isEnabled())
                    run.run(window, i);
            }
        };
        a.putValue(Action.SHORT_DESCRIPTION, I18n.t(key + ".tip"));
        return a;
    }

    InvoicesView(InvoiceManagerWindow window) {
        super(new BorderLayout(0, 8));
        this.window = window;
        setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
        table = new InvoiceTable(window, InvoiceTable.NUMBER, InvoiceTable.DATE, InvoiceTable.DUE, InvoiceTable.BUYER,
                InvoiceTable.CUSTOMER, InvoiceTable.GROSS, InvoiceTable.OPEN, InvoiceTable.LAST_PAYMENT,
                InvoiceTable.STATUS, InvoiceTable.REMINDER, InvoiceTable.EMAIL, InvoiceTable.CURRENCY,
                InvoiceTable.TYPE, InvoiceTable.FILES, InvoiceTable.NOTE);
        table.setColumnName(InvoiceTable.BUYER, I18n.t("manager.col.customer"));
        table.setHideableColumns("manager-invoices");
        table.addMenuItems(new JMenuItem(paid), new JMenuItem(payments), new JMenuItem(remind), new JMenuItem(email),
                new JMenuItem(openFolder), new JMenuItem(copy), new JMenuItem(repeat), new JMenuItem(cancel));

        search.putClientProperty("JTextField.placeholderText", I18n.t("manager.search"));
        search.putClientProperty("JTextField.showClearButton", true);
        search.setToolTipText(I18n.t("manager.search.tip"));
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                showFiltered();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                showFiltered();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                showFiltered();
            }
        });
        year.addActionListener(e -> {
            if (!filling)
                showFiltered();
        });
        show.addActionListener(e -> showFiltered());
        JButton folder = new JButton(I18n.t("manager.openFolder"));
        folder.addActionListener(e -> window.openInvoicesFolder());
        JButton export = new JButton(I18n.t("manager.export") + " ▾");
        export.setToolTipText(I18n.t("manager.export.tip"));
        JPopupMenu exportMenu = new JPopupMenu();
        JMenuItem exportInvoices = new JMenuItem(I18n.t("manager.export.invoices"));
        exportInvoices.addActionListener(e -> window.exportInvoices(table.shown(), statuses));
        JMenuItem exportPayments = new JMenuItem(I18n.t("manager.export.payments"));
        exportPayments.addActionListener(e -> window.exportPayments());
        exportMenu.add(exportInvoices);
        exportMenu.add(exportPayments);
        export.addActionListener(e -> exportMenu.show(export, 0, export.getHeight()));
        JButton bank = new JButton(I18n.t("manager.bank"));
        bank.setToolTipText(I18n.t("manager.bank.tip"));
        bank.addActionListener(e -> window.importBankStatement());

        JButton more = new JButton(I18n.t("manager.more") + " ▾");
        JPopupMenu moreMenu = new JPopupMenu();
        for (Action a : new Action[]{openFolder, copy, repeat, cancel})
            moreMenu.add(new JMenuItem(a));
        more.addActionListener(e -> moreMenu.show(more, 0, more.getHeight()));

        // First row: what is shown. Second row: what is done, to the selected invoice on the left, to all on the right.
        add(new ButtonRow(List.of(search, new JLabel("  " + I18n.t("manager.year")), year,
                new JLabel("  " + I18n.t("manager.show")), show), List.of()), BorderLayout.NORTH);
        JPanel list = new JPanel(new BorderLayout(0, 8));
        list.add(new ButtonRow(List.of(new JButton(paid), new JButton(payments), new JButton(remind), new JButton(email),
                more), List.of(bank, export, folder)), BorderLayout.NORTH);
        list.add(new JScrollPane(table), BorderLayout.CENTER);
        add(list, BorderLayout.CENTER);

        JPanel bottom = new JPanel(new BorderLayout(12, 0));
        bottom.add(totals, BorderLayout.CENTER);
        bottom.add(unreadable, BorderLayout.EAST);
        add(bottom, BorderLayout.SOUTH);

        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting())
                updateActions();
        });
        getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_F,
                InputEvent.CTRL_DOWN_MASK), "search");
        getActionMap().put("search", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (isShowing())
                    search.requestFocusInWindow();
            }
        });
        search.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "clearSearch");
        search.getActionMap().put("clearSearch", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                search.setText("");
            }
        });
        updateActions();
    }

    /**
     * Shows the invoices. The years of the filter are those of the invoices, the chosen one is kept if it is there.
     *
     * @param statuses The status of the invoices, see {@link com.bw.ardenner.invoicemanager.Ledger#status}.
     */
    void setInvoices(List<InvoiceFiles> invoices, Map<Path, InvoiceStatus> statuses) {
        this.invoices = invoices;
        this.statuses = statuses;
        Object chosen = year.getSelectedItem();
        TreeSet<Integer> years = new TreeSet<>();
        int errors = 0;
        for (InvoiceFiles i : invoices) {
            InvoiceEntry e = i.data();
            if (e.issueDate() != null)
                years.add(e.issueDate().getYear());
            if (!e.isReadable())
                ++errors;
        }
        filling = true;
        try {
            year.removeAllItems();
            year.addItem(I18n.t("manager.allYears"));
            for (Integer y : years.descendingSet())
                year.addItem(String.valueOf(y));
            year.setSelectedItem(chosen);
            if (year.getSelectedIndex() < 0)
                year.setSelectedIndex(0);
        } finally {
            filling = false;
        }
        unreadable.setText(errors == 0 ? "" : I18n.t("manager.unreadable", errors));
        table.setStatuses(statuses);
        showFiltered();
    }

    /**
     * The days the last e-mails with the invoices were created, see {@link InvoiceTable#setEmails}.
     */
    void setEmails(Map<Path, LocalDate> emails) {
        table.setEmails(emails);
    }

    /**
     * Shows the invoices of a status, of all years and without search; e.g. from the overview.
     */
    void show(Show what) {
        filling = true;
        try {
            year.setSelectedIndex(year.getItemCount() > 0 ? 0 : -1);
            search.setText("");
        } finally {
            filling = false;
        }
        show.setSelectedItem(what);
        showFiltered();
    }

    /**
     * Shows one invoice: the search for its number, all years and states.
     */
    void showInvoice(String number) {
        show(Show.ALL);
        search.setText(number);
    }

    /**
     * Selects the invoice that has the file, e.g. a new one. Filters and a search that hide it are reset.
     *
     * @param file Null to select none.
     */
    void select(Path file) {
        if (file == null) {
            table.clearSelection();
            return;
        }
        for (InvoiceFiles i : invoices)
            if (i.hasFile(file) && !table.select(file)) {
                show(Show.ALL);
                table.select(file);
            }
    }

    private void showFiltered() {
        if (filling)
            return;
        List<InvoiceFiles> shown = new ArrayList<>();
        int index = year.getSelectedIndex();
        String y = index <= 0 ? null : (String) year.getSelectedItem();
        Show what = (Show) show.getSelectedItem();
        String text = search.getText().trim().toLowerCase(Locale.ROOT);
        for (InvoiceFiles i : invoices) {
            LocalDate date = i.data().issueDate();
            if ((y == null || (date != null && String.valueOf(date.getYear()).equals(y)))
                    && (what == null || what.accepts(statuses.get(i.data().file())))
                    && (what != Show.RECURRING || window.isRecurring(i.data()))
                    && (what != Show.PAID_MONTH || window.hasPaymentThisMonth(i.data()))
                    && matches(i, text))
                shown.add(i);
        }
        table.setInvoices(shown);
        totals.setText(totals(shown, statuses));
        updateActions();
    }

    /**
     * True if the invoice has the text in its number, customer, customer number, file name or gross amount (as shown or
     * with a decimal point).
     */
    private static boolean matches(InvoiceFiles i, String text) {
        if (text.isEmpty())
            return true;
        InvoiceEntry e = i.data();
        List<String> values = new ArrayList<>();
        values.add(e.number());
        values.add(e.buyer());
        values.add(e.buyerId());
        values.add(i.files().get(0).getFileName().toString());
        if (e.gross() != null) {
            values.add(e.gross().toPlainString());
            values.add(InvoiceTable.amountFormat().format(e.gross()));
        }
        for (String v : values)
            if (v != null && v.toLowerCase(Locale.ROOT).contains(text))
                return true;
        return false;
    }

    /**
     * Payments for an invoice with a status; paid for one with an open amount; a reminder for an overdue one; cancel,
     * copy and repeat for an invoice that isn't a credit note and isn't cancelled.
     */
    private void updateActions() {
        InvoiceFiles i = table.selectedInvoice();
        InvoiceStatus s = i == null ? null : statuses.get(i.data().file());
        boolean invoice = s != null && s.state() != State.CREDIT_NOTE && s.state() != State.CANCELLED;
        paid.setEnabled(s != null && s.state().isOpen() && s.open().signum() > 0);
        payments.setEnabled(s != null);
        remind.setEnabled(s != null && s.state() == State.OVERDUE);
        email.setEnabled(i != null && i.data().isReadable());
        openFolder.setEnabled(i != null);
        copy.setEnabled(i != null && i.data().isReadable() && !i.data().isCreditNote());
        repeat.setEnabled(invoice);
        cancel.setEnabled(invoice);
    }

    /**
     * The sums of the invoices, per currency, as one line: e.g. "3 invoices: net 100.00, gross 119.00 EUR, open 19.00".
     * Invoices that can't be read aren't counted. If the user typed the values of some, they have no net amount: then
     * there is no sum of it.
     */
    static String totals(List<InvoiceFiles> invoices, Map<Path, InvoiceStatus> statuses) {
        List<InvoiceList.Total> totals = InvoiceList.totals(invoices);
        if (totals.isEmpty())
            return I18n.t("invoiceList.count", 0);
        Map<String, BigDecimal> open = new TreeMap<>();
        boolean typed = false;
        for (InvoiceFiles i : invoices) {
            typed |= i.data().typed();
            InvoiceStatus s = statuses.get(i.data().file());
            if (s != null && s.state().isOpen())
                open.merge(i.data().currency() == null ? "" : i.data().currency(), s.open(), BigDecimal::add);
        }
        NumberFormat amounts = InvoiceTable.amountFormat();
        StringBuilder sb = new StringBuilder();
        for (InvoiceList.Total t : totals) {
            if (!sb.isEmpty())
                sb.append("   |   ");
            String currency = t.currency() == null ? "" : t.currency();
            sb.append(I18n.t(typed ? "manager.total.gross" : "manager.total", I18n.t("invoiceList.count", t.count()),
                    amounts.format(t.net()),
                    amounts.format(t.gross()), t.currency() == null ? I18n.t("invoiceList.noCurrency") : t.currency(),
                    amounts.format(open.getOrDefault(currency, BigDecimal.ZERO))));
        }
        return sb.toString();
    }
}
