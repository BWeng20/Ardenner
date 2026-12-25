package com.bw.ardenner.ui.invoicemanager;

import com.bw.ardenner.I18n;
import com.bw.ardenner.NumberInput;
import com.bw.ardenner.invoice.InvoiceEntry;
import com.bw.ardenner.invoice.InvoiceFiles;
import com.bw.ardenner.invoice.InvoiceStatus;
import com.bw.ardenner.invoicemanager.Ledger;
import com.bw.ardenner.ui.UI;
import com.bw.ardenner.ui.invoice.DateField;
import com.bw.ardenner.ui.invoicelist.InvoiceTable;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.List;

/**
 * The payments of an invoice: they are listed, a new one is noted, a wrong one removed. Each change is saved at once by
 * {@link InvoiceManagerWindow#addPayment} and {@link InvoiceManagerWindow#removePayment}. Below them the payment reminders that were
 * sent with their letters; any one can be removed, e.g. if it was written for the wrong invoice, see
 * {@link InvoiceManagerWindow#removeReminder}.
 */
final class PaymentsDialog extends JDialog {

    private final InvoiceManagerWindow window;
    private final InvoiceEntry invoice;
    private final List<Ledger.Payment> payments = new ArrayList<>();
    private final Model model = new Model();
    private final JTable table = new JTable(model);
    private final JLabel summary = new JLabel(" ");
    private final List<Ledger.Reminder> reminders = new ArrayList<>();
    private final ReminderModel reminderModel = new ReminderModel();
    private final JTable reminderTable = new JTable(reminderModel);
    private final DateField date = new DateField(I18n.getLocale());
    private final JTextField amount = new JTextField(10);
    private final JTextField note = new JTextField(24);
    private final NumberFormat amounts = InvoiceTable.amountFormat();
    private final DateTimeFormatter dates = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
            .withLocale(I18n.getLocale());

    private final class Model extends AbstractTableModel {
        @Override
        public int getRowCount() {
            return payments.size();
        }

        @Override
        public int getColumnCount() {
            return 3;
        }

        @Override
        public String getColumnName(int column) {
            return I18n.t(switch (column) {
                case 0 -> "manager.payment.date";
                case 1 -> "manager.payment.amount";
                default -> "manager.payment.note";
            });
        }

        @Override
        public Object getValueAt(int row, int column) {
            Ledger.Payment p = payments.get(row);
            return switch (column) {
                case 0 -> dates.format(p.date());
                case 1 -> amounts.format(p.amount());
                default -> p.note();
            };
        }
    }

    /**
     * The payment reminders of the invoice: level, date and the file of the letter.
     */
    private final class ReminderModel extends AbstractTableModel {
        @Override
        public int getRowCount() {
            return reminders.size();
        }

        @Override
        public int getColumnCount() {
            return 3;
        }

        @Override
        public String getColumnName(int column) {
            return I18n.t(switch (column) {
                case 0 -> "manager.reminder.level";
                case 1 -> "manager.payment.date";
                default -> "manager.reminder.letter";
            });
        }

        @Override
        public Object getValueAt(int row, int column) {
            Ledger.Reminder r = reminders.get(row);
            return switch (column) {
                case 0 -> r.level();
                case 1 -> dates.format(r.date());
                default -> {
                    Letter l = window.letterOf(r);
                    yield l == null ? I18n.t("manager.reminder.noLetter") : l.file.getFileName().toString();
                }
            };
        }
    }

    /**
     * Shows the payments of the invoice; returns when the dialog is closed.
     */
    static void show(InvoiceManagerWindow window, InvoiceFiles invoice) {
        new PaymentsDialog(window, invoice).setVisible(true);
    }

    private PaymentsDialog(InvoiceManagerWindow window, InvoiceFiles files) {
        super(window, I18n.t("manager.payments.title", files.data().number()), ModalityType.APPLICATION_MODAL);
        this.window = window;
        this.invoice = files.data();

        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setFillsViewportHeight(true);
        DefaultTableCellRenderer right = new DefaultTableCellRenderer();
        right.setHorizontalAlignment(SwingConstants.RIGHT);
        table.getColumnModel().getColumn(1).setCellRenderer(right);
        table.getColumnModel().getColumn(2).setPreferredWidth(260);
        JButton remove = new JButton(I18n.t("manager.payment.remove"));
        remove.addActionListener(e -> removeSelected());
        remove.setEnabled(false);
        table.getSelectionModel().addListSelectionListener(e -> remove.setEnabled(table.getSelectedRow() >= 0));

        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createTitledBorder(I18n.t("manager.payment.new")));
        add(form, 0, I18n.t("manager.payment.date"), date);
        add(form, 1, I18n.t("manager.payment.amount"), amount);
        add(form, 2, I18n.t("manager.payment.note"), note);
        JButton addButton = new JButton(I18n.t("manager.payment.add"));
        addButton.addActionListener(e -> addPayment());
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 1;
        c.gridy = 3;
        c.anchor = GridBagConstraints.LINE_START;
        c.insets = new Insets(6, 4, 2, 4);
        form.add(addButton, c);

        JButton close = new JButton(I18n.t("manager.payment.close"));
        close.addActionListener(e -> dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 6, 0));
        buttons.add(remove);
        buttons.add(close);

        reminderTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        reminderTable.setFillsViewportHeight(true);
        reminderTable.getColumnModel().getColumn(0).setPreferredWidth(50);
        reminderTable.getColumnModel().getColumn(2).setPreferredWidth(300);
        JButton removeReminder = new JButton(I18n.t("manager.reminder.remove"));
        removeReminder.setEnabled(false);
        removeReminder.addActionListener(e -> {
            int row = reminderTable.getSelectedRow();
            if (row >= 0 && window.removeReminder(this, reminders.get(row)))
                refresh();
        });
        reminderTable.getSelectionModel().addListSelectionListener(
                e -> removeReminder.setEnabled(reminderTable.getSelectedRow() >= 0));
        JScrollPane reminderScroll = new JScrollPane(reminderTable);
        reminderScroll.setPreferredSize(new java.awt.Dimension(520, 90));
        JPanel reminderButtons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 6, 0));
        reminderButtons.add(removeReminder);
        JPanel reminderPanel = new JPanel(new BorderLayout(0, 6));
        reminderPanel.setBorder(BorderFactory.createTitledBorder(I18n.t("manager.reminder.sent")));
        reminderPanel.add(reminderScroll, BorderLayout.CENTER);
        reminderPanel.add(reminderButtons, BorderLayout.SOUTH);
        JPanel south = new JPanel(new BorderLayout(0, 8));
        south.add(buttons, BorderLayout.NORTH);
        south.add(reminderPanel, BorderLayout.SOUTH);

        JPanel center = new JPanel(new BorderLayout(0, 8));
        center.add(summary, BorderLayout.NORTH);
        JScrollPane scroll = new JScrollPane(table);
        scroll.setPreferredSize(new java.awt.Dimension(520, 160));
        center.add(scroll, BorderLayout.CENTER);
        center.add(south, BorderLayout.SOUTH);

        JPanel content = new JPanel(new BorderLayout(0, 10));
        content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        content.add(center, BorderLayout.CENTER);
        content.add(form, BorderLayout.SOUTH);
        setContentPane(content);
        getRootPane().setDefaultButton(addButton);

        refresh();
        date.setDate(LocalDate.now());
        pack();
        UI.place(this, window);
    }

    private static void add(JPanel form, int row, String label, JComponent field) {
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.gridy = row;
        c.anchor = GridBagConstraints.LINE_START;
        c.insets = new Insets(2, 4, 2, 8);
        form.add(new JLabel(label), c);
        c.gridx = 1;
        c.insets = new Insets(2, 4, 2, 4);
        form.add(field, c);
    }

    /**
     * Shows the payments and the open amount again; the amount of a new payment is what is open.
     */
    private void refresh() {
        payments.clear();
        payments.addAll(window.ledger().paymentsOf(invoice.number()));
        model.fireTableDataChanged();
        InvoiceStatus s = window.status(invoice);
        String currency = invoice.currency() == null ? "" : " " + invoice.currency();
        if (s == null)
            summary.setText(" ");
        else {
            String text = I18n.t("manager.payments.summary", amounts.format(invoice.gross()) + currency,
                    amounts.format(s.paid()) + currency, amounts.format(s.open()) + currency,
                    InvoiceTable.statusText(s.state()));
            if (invoice.payable().compareTo(invoice.gross()) != 0)
                text += "  " + I18n.t("manager.payments.payable", amounts.format(invoice.payable()) + currency);
            if (s.credited().signum() > 0)
                text += "  " + I18n.t("manager.payments.credited", amounts.format(s.credited()) + currency);
            BigDecimal deducted = invoice.payable().subtract(s.credited()).subtract(s.paid());
            if (s.state() == InvoiceStatus.State.PAID && deducted.signum() > 0)
                text += "  " + I18n.t("manager.payments.cashDiscount", amounts.format(deducted) + currency);
            summary.setText(text);
        }
        amount.setText(s == null || s.open().signum() <= 0 ? "" : amounts.format(s.open()));
        reminders.clear();
        reminders.addAll(window.ledger().remindersOf(invoice.number()));
        reminderModel.fireTableDataChanged();
        note.setText("");
    }

    private void addPayment() {
        LocalDate d = date.getDate();
        if (d == null || !date.isInputValid()) {
            JOptionPane.showMessageDialog(this, I18n.t("manager.payment.badDate"), getTitle(),
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        BigDecimal a = parseAmount(amount.getText());
        if (a == null || a.signum() == 0) {
            JOptionPane.showMessageDialog(this, I18n.t("manager.payment.badAmount"), getTitle(),
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        String n = note.getText().isBlank() ? null : note.getText().trim();
        boolean added = window.addPayment(new Ledger.Payment(invoice.number(), d, a, n), payments);
        refresh();
        // What the user typed stays, to try it again.
        if (!added)
            note.setText(n);
    }

    private void removeSelected() {
        int row = table.getSelectedRow();
        if (row < 0)
            return;
        Ledger.Payment p = payments.get(row);
        if (JOptionPane.showConfirmDialog(this, I18n.t("manager.payment.removeConfirm", dates.format(p.date()),
                amounts.format(p.amount())), getTitle(), JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION)
            return;
        if (window.removePayment(p))
            refresh();
    }

    /**
     * The amount the user typed, see {@link NumberInput}; null if it is none.
     */
    private static BigDecimal parseAmount(String text) {
        try {
            return NumberInput.parse(text, I18n.getLocale());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
