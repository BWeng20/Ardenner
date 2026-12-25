package com.bw.ardenner.ui.invoicemanager;

import com.bw.ardenner.I18n;
import com.bw.ardenner.ui.UI;
import com.bw.ardenner.invoicemanager.Ledger;
import com.bw.ardenner.ui.LafStyle;
import com.bw.ardenner.ui.WrappedText;
import com.bw.ardenner.ui.invoicelist.InvoiceTable;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.List;
import java.util.Map;

/**
 * The overview of the business: what is open and overdue, which reminders are due, which invoice is due next, which
 * recurring invoices are to be written, what was paid, what was invoiced and to whom. A click on a box shows the
 * invoices it counts; buttons are only for other actions.
 */
final class OverviewView extends JPanel {

    private static final int CUSTOMERS = 3;

    private final Box open = new Box("manager.overview.open");
    private final Box overdue = new Box("manager.overview.overdue");
    private final Box remind = new Box("manager.overview.remind");
    private final Box nextDue = new Box("manager.overview.nextDue");
    private final Box recurring = new Box("manager.overview.recurring");
    private final Box paid = new Box("manager.overview.paidMonth");
    private final Box invoicedMonth = new Box("manager.overview.invoicedMonth");
    private final Box invoicedYear = new Box("manager.overview.invoicedYear");
    private final Box customers = new Box("manager.overview.customers");
    private final JButton writeRecurring = new JButton(I18n.t("manager.overview.writeRecurring"));
    private final NumberFormat amounts = InvoiceTable.amountFormat();
    /**
     * The currency of the amounts of the business, empty if it has none yet: for the sums that are zero.
     */
    private String currency = "";
    private final javax.swing.table.DefaultTableModel vatModel = new javax.swing.table.DefaultTableModel(
            new Object[]{I18n.t("manager.overview.vat.month"), I18n.t("manager.overview.vat.invoiced"),
                    I18n.t("manager.overview.vat.invoicedTax"), I18n.t("manager.overview.vat.paid"),
                    I18n.t("manager.overview.vat.paidTax")}, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final javax.swing.JTable vatTable = new javax.swing.JTable(vatModel);
    private final javax.swing.table.DefaultTableCellRenderer rightAligned = new javax.swing.table.DefaultTableCellRenderer();
    private final Text vatHint = new Text(Font.PLAIN);
    /**
     * Says how many files are in none of the sums, only shown if there are some.
     */
    private final Text missing = new Text(Font.PLAIN);
    private final DateTimeFormatter monthFormat = DateTimeFormatter.ofPattern("LLLL yyyy", I18n.getLocale());
    private final DateTimeFormatter dates = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
            .withLocale(I18n.getLocale());
    private String nextNumber;
    /**
     * The name of the largest customer of the year as in its invoices, null if there is none.
     */
    private String topCustomer;

    /**
     * A text that wraps. A click on it is one on what is behind it.
     */
    private static final class Text extends WrappedText {

        Text(int style) {
            super(" ");
            setFocusable(false);
            LafStyle.font(this, "Label.font", style, 1f);
        }

        @Override
        public boolean contains(int x, int y) {
            return false;
        }

        @Override
        public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
        }
    }

    /**
     * A box: a caption, a large value, a line below and the buttons. A box with {@link #onClick} can be clicked (or
     * focused and pressed with Enter or Space); its border shows that under the mouse and with the focus.
     */
    private static final class Box extends JPanel {
        final JLabel value = new JLabel(" ");
        final Text detail = new Text(Font.PLAIN);
        final JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 0));
        private Runnable click;
        private boolean hover;

        Box(String key) {
            setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
            showBorder();
            Text caption = new Text(Font.BOLD);
            caption.setText(I18n.t(key));
            LafStyle.font(value, "Label.font", Font.BOLD, 1.8f);
            actions.setOpaque(false);
            for (JComponent c : new JComponent[]{caption, value, detail, actions})
                c.setAlignmentX(Component.LEFT_ALIGNMENT);
            add(caption);
            add(javax.swing.Box.createVerticalStrut(6));
            add(value);
            add(javax.swing.Box.createVerticalStrut(4));
            add(detail);
            add(javax.swing.Box.createVerticalGlue());
            add(javax.swing.Box.createVerticalStrut(8));
            add(actions);
        }

        JButton button(String key) {
            JButton b = new JButton(I18n.t(key));
            actions.add(b);
            return b;
        }

        /**
         * Makes the box clickable.
         *
         * @param tipKey The message key of the tooltip that says what a click shows.
         */
        void onClick(String tipKey, Runnable run) {
            click = run;
            setToolTipText(I18n.t(tipKey));
            setFocusable(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e) && isEnabled())
                        click.run();
                }

                @Override
                public void mouseEntered(MouseEvent e) {
                    hover = true;
                    showBorder();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hover = false;
                    showBorder();
                }
            });
            addFocusListener(new FocusAdapter() {
                @Override
                public void focusGained(FocusEvent e) {
                    showBorder();
                    scrollRectToVisible(new Rectangle(getSize()));
                }

                @Override
                public void focusLost(FocusEvent e) {
                    showBorder();
                }
            });
            for (int key : new int[]{KeyEvent.VK_ENTER, KeyEvent.VK_SPACE})
                getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(key, 0), "click");
            getActionMap().put("click", new AbstractAction() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    if (Box.this.isEnabled())
                        click.run();
                }
            });
        }

        /**
         * A box that can't be clicked now (e.g. there is nothing to show) keeps its look, without hand and highlight.
         */
        @Override
        public void setEnabled(boolean enabled) {
            super.setEnabled(enabled);
            if (click != null)
                setCursor(Cursor.getPredefinedCursor(enabled ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
            showBorder();
        }

        private void showBorder() {
            boolean marked = click != null && isEnabled() && (hover || isFocusOwner());
            setBorder(BorderFactory.createCompoundBorder(
                    LafStyle.lineBorder(marked ? "Component.focusedBorderColor" : "Component.borderColor", true),
                    BorderFactory.createEmptyBorder(12, 14, 12, 14)));
        }
    }

    OverviewView(InvoiceManagerWindow window) {
        super(new BorderLayout());
        open.onClick("manager.overview.showInvoices.tip", () -> window.showInvoices(InvoicesView.Show.OPEN));
        overdue.onClick("manager.overview.showInvoices.tip", () -> window.showInvoices(InvoicesView.Show.OVERDUE));
        remind.onClick("manager.overview.showInvoices.tip", () -> window.showInvoices(InvoicesView.Show.REMIND));
        nextDue.onClick("manager.overview.showInvoice.tip", () -> {
            if (nextNumber != null)
                window.showInvoice(nextNumber);
        });
        writeRecurring.setToolTipText(I18n.t("manager.overview.writeRecurring.tip"));
        writeRecurring.addActionListener(e -> window.writeRecurring());
        recurring.actions.add(writeRecurring);
        recurring.onClick("manager.overview.showInvoices.tip",
                () -> window.showInvoices(InvoicesView.Show.RECURRING));
        paid.onClick("manager.overview.showInvoices.tip", () -> window.showInvoices(InvoicesView.Show.PAID_MONTH));
        invoicedYear.button("manager.export.invoices")
                .addActionListener(e -> window.exportInvoices(null, null));
        customers.onClick("manager.overview.showContacts.tip", () -> window.showCustomer(topCustomer));
        LafStyle.font(customers.value, "Label.font", Font.BOLD, 1.1f);

        JPanel grid = new JPanel(new GridLayout(0, 3, 14, 14));
        for (Box b : new Box[]{open, overdue, remind, nextDue, recurring, paid, invoicedMonth, invoicedYear, customers})
            grid.add(b);
        // The VAT advance return: what this month and the 3 before brought, invoiced and received.
        vatTable.setRowSelectionAllowed(false);
        vatTable.setFocusable(false);
        rightAligned.setHorizontalAlignment(javax.swing.SwingConstants.TRAILING);
        JPanel vatRows = new JPanel(new BorderLayout());
        vatRows.setBorder(LafStyle.lineBorder("Component.borderColor", false));
        vatRows.add(vatTable.getTableHeader(), BorderLayout.NORTH);
        vatRows.add(vatTable, BorderLayout.CENTER);
        JLabel vatCaption = new JLabel(I18n.t("manager.overview.vat"));
        LafStyle.font(vatCaption, "Label.font", Font.BOLD, 1.0f);
        vatHint.setForeground(UIManager.getColor("Label.disabledForeground"));
        JPanel vat = new JPanel(new BorderLayout(0, 6));
        vat.setBorder(BorderFactory.createEmptyBorder(18, 0, 0, 0));
        vat.add(vatCaption, BorderLayout.NORTH);
        vat.add(vatRows, BorderLayout.CENTER);
        vat.add(vatHint, BorderLayout.SOUTH);

        missing.setBorder(BorderFactory.createEmptyBorder(0, 0, 12, 0));
        missing.setVisible(false);
        JPanel sums = new JPanel(new BorderLayout());
        sums.add(missing, BorderLayout.NORTH);
        sums.add(grid, BorderLayout.CENTER);
        JPanel top = new JPanel(new BorderLayout());
        top.add(sums, BorderLayout.NORTH);
        top.add(vat, BorderLayout.CENTER);
        JPanel all = new JPanel(new BorderLayout()) {
            /**
             * As wide as there is room, only the height is scrolled.
             */
            @Override
            public Dimension getPreferredSize() {
                return new Dimension(getParent().getWidth(), super.getPreferredSize().height);
            }
        };
        all.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        all.add(top, BorderLayout.NORTH);
        JScrollPane scroll = new JScrollPane(all, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
                JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        add(scroll, BorderLayout.CENTER);
    }

    /**
     * @param recurringDue The recurring invoices whose next one is to be written.
     * @param recurringAll All recurring invoices.
     * @param unreadable   How many files have no invoice data that can be read: they are in none of the sums.
     */
    void setSummary(Ledger.Summary s, int recurringDue, int recurringAll, boolean vatOnReceipts, int unreadable) {
        missing.setText(I18n.t("manager.overview.unreadable", unreadable));
        missing.setVisible(unreadable > 0);
        // A zero gets the currency of the other amounts, so "0.00" stands beside "1,234.00 EUR" as "0.00 EUR".
        currency = "";
        for (Map<String, BigDecimal> m : List.of(s.openSums(), s.paidYear(), s.invoicedYear(), s.invoicedLastYear()))
            for (String c : m.keySet())
                if (currency.isEmpty() && !c.isEmpty())
                    currency = c;
        open.value.setText(sums(s.openSums()));
        open.detail.setText(I18n.t("invoiceList.count", s.open()));
        overdue.value.setText(sums(s.overdueSums()));
        overdue.detail.setText(I18n.t("invoiceList.count", s.overdue()));
        Color error = UIManager.getColor("Component.error.focusedBorderColor");
        if (error == null)
            error = new Color(0xcc3333);
        overdue.value.setForeground(s.overdue() > 0 ? error : null);
        remind.value.setText(String.valueOf(s.remind()));
        remind.detail.setText(I18n.t("manager.overview.remindDetail"));
        remind.value.setForeground(s.remind() > 0 ? error : null);
        paid.value.setText(sums(s.paidMonth()));
        paid.detail.setText(I18n.t("manager.overview.paidYear", sums(s.paidYear())));
        if (s.nextDue() == null) {
            nextNumber = null;
            nextDue.value.setText("–");
            nextDue.detail.setText(" ");
        } else {
            nextNumber = s.nextDue().data().number();
            nextDue.value.setText(dates.format(s.nextDueDate()));
            String buyer = s.nextDue().data().buyer();
            nextDue.detail.setText(nextNumber + (buyer == null ? "" : " – " + buyer));
        }
        nextDue.setEnabled(nextNumber != null);
        recurring.value.setText(String.valueOf(recurringDue));
        recurring.detail.setText(I18n.t("manager.overview.recurringDetail", recurringAll));
        writeRecurring.setEnabled(recurringDue > 0);
        invoicedMonth.value.setText(sums(s.invoicedMonth()));
        invoicedMonth.detail.setText(I18n.t("manager.overview.net"));
        invoicedYear.value.setText(sums(s.invoicedYear()));
        invoicedYear.detail.setText(I18n.t("manager.overview.lastYear", sums(s.invoicedLastYear())));
        List<Ledger.CustomerSum> top = s.customers();
        topCustomer = top.isEmpty() ? null : top.get(0).customer();
        if (top.isEmpty()) {
            customers.value.setText("–");
            customers.detail.setText(" ");
        } else {
            StringBuilder html = new StringBuilder("<html>");
            for (int i = 0; i < Math.min(CUSTOMERS, top.size()); ++i) {
                Ledger.CustomerSum c = top.get(i);
                html.append(i == 0 ? "" : "<br>").append(UI.escapeHtml(c.customer().isEmpty() ? "?" : c.customer()))
                        .append(": ").append(amounts.format(c.net()))
                        .append(c.currency().isEmpty() ? "" : " " + c.currency());
            }
            customers.value.setText(html.append("</html>").toString());
            customers.detail.setText(I18n.t("manager.overview.customersDetail", top.size()));
        }
        // The VAT the business pays: invoiced (accrual) or received (receipts), see the settings.
        vatModel.setRowCount(0);
        vatModel.setColumnIdentifiers(vatOnReceipts
                ? new Object[]{I18n.t("manager.overview.vat.month"), I18n.t("manager.overview.vat.invoiced"),
                I18n.t("manager.overview.vat.paidNet"), I18n.t("manager.overview.vat.paid"),
                I18n.t("manager.overview.vat.paidTax")}
                : new Object[]{I18n.t("manager.overview.vat.month"), I18n.t("manager.overview.vat.invoiced"),
                I18n.t("manager.overview.vat.invoicedTax"), I18n.t("manager.overview.vat.paidNet")});
        for (int c = 1; c < vatModel.getColumnCount(); ++c)
            vatTable.getColumnModel().getColumn(c).setCellRenderer(rightAligned);
        for (Ledger.VatMonth m : s.vat())
            vatModel.addRow(vatOnReceipts
                    ? new Object[]{monthFormat.format(m.month()), sums(m.invoiced()), sums(m.paidNet()), sums(m.paid()),
                    sums(m.paidTax())}
                    : new Object[]{monthFormat.format(m.month()), sums(m.invoiced()), sums(m.invoicedTax()),
                    sums(m.paidNet())});
        vatHint.setText(I18n.t(vatOnReceipts ? "manager.overview.vat.hint.receipts" : "manager.overview.vat.hint.accrual"));
    }

    /**
     * The sums per currency, e.g. "1.234,00 EUR"; "0,00" with the {@link #currency} of the business if there are none.
     */
    private String sums(Map<String, BigDecimal> sums) {
        if (sums.isEmpty())
            return amounts.format(BigDecimal.ZERO) + (currency.isEmpty() ? "" : " " + currency);
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, BigDecimal> e : sums.entrySet()) {
            if (!sb.isEmpty())
                sb.append("   ");
            sb.append(amounts.format(e.getValue()));
            if (!e.getKey().isEmpty())
                sb.append(' ').append(e.getKey());
        }
        return sb.toString();
    }
}
