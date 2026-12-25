package com.bw.ardenner.invoicemanager;

import com.bw.ardenner.I18n;
import com.bw.ardenner.JsonFile;
import com.bw.ardenner.SafeFile;
import com.bw.ardenner.invoice.CashDiscount;
import com.bw.ardenner.invoice.InvoiceEntry;
import com.bw.ardenner.invoice.InvoiceFiles;
import com.bw.ardenner.invoice.InvoiceStatus;
import com.bw.ardenner.invoice.InvoiceStatus.State;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * What the invoices of a business don't say: the payments and the payment reminders that were sent. The status of the
 * invoices (open, paid, overdue, cancelled, reminded) is calculated from the invoices and these, see {@link #status};
 * it isn't stored. An invoice is also paid if the buyer paid in time for a cash discount and deducted it.<br>
 * The file has both as lists, and by their file in the folder of the business the received invoices that were paid and
 * the day an e-mail with an invoice or a letter was created last:
 * <pre>
 * { "payments": [ { "invoice": "RE-2026-0001", "date": "2026-12-01", "amount": "119.00", "note": "..." } ],
 *   "reminders": [ { "invoice": "RE-2026-0001", "date": "2026-12-10", "level": 1 } ],
 *   "settled": [ { "file": "received/2026/Lumi RE-77.pdf", "date": "2026-12-03" } ],
 *   "emails": [ { "file": "invoices/2026/RE-2026-0001.pdf", "date": "2026-11-20" } ] }
 * </pre>
 */
public final class Ledger {

    private static final ObjectMapper MAPPER = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    /**
     * A payment of an invoice.
     *
     * @param invoice The invoice number.
     * @param date    When it was paid.
     * @param amount  The amount, in the currency of the invoice.
     * @param note    A text of the user, may be null.
     */
    public record Payment(String invoice, LocalDate date, BigDecimal amount, String note) {
    }

    /**
     * A payment reminder that was sent.
     *
     * @param invoice The invoice number.
     * @param date    The date of the reminder.
     * @param level   Its level, from 1, see {@link ReminderLevel}.
     */
    public record Reminder(String invoice, LocalDate date, int level) {
    }

    /**
     * A received invoice that was paid.
     *
     * @param file The file of the invoice, relative to the folder of the business, with "/".
     * @param date When it was paid.
     */
    public record Settled(String file, LocalDate date) {
    }

    /**
     * What was invoiced to a customer.
     *
     * @param customer The name of the buyer.
     * @param currency The currency, "" if the invoices have none.
     * @param net      The net amounts, less the credit notes.
     */
    public record CustomerSum(String customer, String currency, BigDecimal net) {
    }

    /**
     * The numbers of the overview of a business. The sums are per currency; the key of invoices without currency is "".
     *
     * @param open        Invoices with an amount still to be paid, also the overdue ones.
     * @param openSums    What is still to be paid on them.
     * @param overdue     Invoices whose due date is past.
     * @param overdueSums What is still to be paid on them.
     * @param paidMonth   The payments of this month.
     * @param paidYear    The payments of this year.
     * @param nextDue     The open invoice that is due next and not overdue, null if there is none.
     * @param nextDueDate Its due date.
     * @param remind      The invoices whose next payment reminder is due.
     * @param invoicedMonth The net amounts invoiced this month, less the credit notes.
     * @param invoicedYear  The same for this year.
     * @param invoicedLastYear The same for last year.
     * @param customers   What was invoiced to the customers this year, the largest first.
     * @param vat         The VAT of this month and the 3 before, the latest first, for the VAT advance return.
     */
    public record Summary(int open, Map<String, BigDecimal> openSums, int overdue, Map<String, BigDecimal> overdueSums,
                          Map<String, BigDecimal> paidMonth, Map<String, BigDecimal> paidYear, InvoiceFiles nextDue,
                          LocalDate nextDueDate, int remind, Map<String, BigDecimal> invoicedMonth,
                          Map<String, BigDecimal> invoicedYear, Map<String, BigDecimal> invoicedLastYear,
                          List<CustomerSum> customers, List<VatMonth> vat) {
    }

    /**
     * What a month brings for the VAT advance return, per currency: invoiced by issue date (taxation on accrual) and
     * received by payment date (taxation on receipts). Credit notes count negative.
     *
     * @param invoiced    The net amounts invoiced.
     * @param invoicedTax Their VAT.
     * @param paid        The payments received (gross).
     * @param paidTax     The VAT in them: of each payment the share the VAT has in the gross amount of its invoice.
     */
    public record VatMonth(YearMonth month, Map<String, BigDecimal> invoiced, Map<String, BigDecimal> invoicedTax,
                           Map<String, BigDecimal> paid, Map<String, BigDecimal> paidTax) {

        /**
         * The payments received without the VAT in them.
         */
        public Map<String, BigDecimal> paidNet() {
            Map<String, BigDecimal> net = new TreeMap<>(paid);
            paidTax.forEach((currency, tax) -> net.merge(currency, tax.negate(), BigDecimal::add));
            return net;
        }
    }

    /**
     * Months shown for the VAT advance return: this one and the 3 before.
     */
    public static final int VAT_MONTHS = 4;

    private final List<Payment> payments = new ArrayList<>();
    private final List<Reminder> reminders = new ArrayList<>();
    private final List<Settled> settled = new ArrayList<>();
    /**
     * The day by the file, see {@link #emailedOn}.
     */
    private final Map<String, LocalDate> emails = new TreeMap<>();

    /**
     * What the file had: content this version doesn't know is written again.
     */
    private ObjectNode content = MAPPER.createObjectNode();

    /**
     * Reads the payments. A file that isn't there is an empty ledger.
     *
     * @throws IOException If the file can't be read, is damaged or has an entry that isn't complete: it would be lost
     *                     when the ledger is saved the next time.
     */
    public static Ledger load(Path file) throws IOException {
        Ledger ledger = new Ledger();
        if (!SafeFile.exists(file))
            return ledger;
        ObjectNode root = JsonFile.read(file);
        ledger.content = root;
        for (JsonNode p : root.path("payments")) {
            String invoice = text(p.get("invoice"));
            BigDecimal amount = decimal(text(p.get("amount")));
            LocalDate date = date(text(p.get("date")));
            require(invoice != null && amount != null && date != null, file, p);
            ledger.payments.add(new Payment(invoice, date, amount, text(p.get("note"))));
        }
        for (JsonNode r : root.path("reminders")) {
            String invoice = text(r.get("invoice"));
            LocalDate date = date(text(r.get("date")));
            int level = r.path("level").asInt(0);
            require(invoice != null && date != null && level > 0, file, r);
            ledger.reminders.add(new Reminder(invoice, date, level));
        }
        for (JsonNode r : root.path("settled")) {
            String settledFile = text(r.get("file"));
            LocalDate date = date(text(r.get("date")));
            require(settledFile != null && date != null, file, r);
            ledger.settled.add(new Settled(settledFile, date));
        }
        for (JsonNode r : root.path("emails")) {
            String mailedFile = text(r.get("file"));
            LocalDate date = date(text(r.get("date")));
            require(mailedFile != null && date != null, file, r);
            ledger.setEmailed(mailedFile, date);
        }
        return ledger;
    }

    private static void require(boolean complete, Path file, JsonNode entry) throws IOException {
        if (!complete)
            throw new IOException(I18n.t("file.damaged.entry", file, entry));
    }

    private static String text(JsonNode n) {
        return n == null || n.isNull() || n.asText().isBlank() ? null : n.asText().trim();
    }

    private static BigDecimal decimal(String s) {
        try {
            return s == null ? null : new BigDecimal(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static LocalDate date(String s) {
        try {
            return s == null ? null : LocalDate.parse(s);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    public void save(Path file) throws IOException {
        ObjectNode root = content.deepCopy();
        ArrayNode list = root.putArray("payments");
        for (Payment p : payments) {
            ObjectNode n = list.addObject();
            n.put("invoice", p.invoice());
            n.put("date", p.date().toString());
            n.put("amount", p.amount().toPlainString());
            if (p.note() != null && !p.note().isBlank())
                n.put("note", p.note());
        }
        ArrayNode sent = root.putArray("reminders");
        for (Reminder r : reminders) {
            ObjectNode n = sent.addObject();
            n.put("invoice", r.invoice());
            n.put("date", r.date().toString());
            n.put("level", r.level());
        }
        ArrayNode paid = root.putArray("settled");
        for (Settled r : settled) {
            ObjectNode n = paid.addObject();
            n.put("file", r.file());
            n.put("date", r.date().toString());
        }
        ArrayNode mailed = root.putArray("emails");
        emails.forEach((f, date) -> {
            ObjectNode n = mailed.addObject();
            n.put("file", f);
            n.put("date", date.toString());
        });
        SafeFile.write(file, os -> MAPPER.writeValue(os, root));
    }

    public List<Payment> payments() {
        return List.copyOf(payments);
    }

    /**
     * The payments of an invoice, oldest first.
     */
    public List<Payment> paymentsOf(String invoice) {
        List<Payment> result = new ArrayList<>();
        for (Payment p : payments)
            if (p.invoice().equals(invoice.trim()))
                result.add(p);
        result.sort(Comparator.comparing(Payment::date));
        return result;
    }

    /**
     * Adds a payment, as it is read again from the file: without spaces around, an empty note is none.
     */
    public void add(Payment payment) {
        String note = payment.note() == null || payment.note().isBlank() ? null : payment.note().trim();
        payments.add(new Payment(payment.invoice().trim(), payment.date(), payment.amount(), note));
    }

    public boolean remove(Payment payment) {
        return payments.remove(payment);
    }

    public List<Reminder> reminders() {
        return List.copyOf(reminders);
    }

    /**
     * The payment reminders of an invoice, oldest first.
     */
    public List<Reminder> remindersOf(String invoice) {
        List<Reminder> result = new ArrayList<>();
        for (Reminder r : reminders)
            if (r.invoice().equals(invoice.trim()))
                result.add(r);
        result.sort(Comparator.comparing(Reminder::date));
        return result;
    }

    public void add(Reminder reminder) {
        reminders.add(new Reminder(reminder.invoice().trim(), reminder.date(), reminder.level()));
    }

    public boolean remove(Reminder reminder) {
        return reminders.remove(reminder);
    }

    /**
     * When the received invoice was paid, null if it isn't.
     *
     * @param file Relative to the folder of the business, see {@link Settled}.
     */
    public LocalDate settledOn(String file) {
        for (Settled r : settled)
            if (r.file().equals(file))
                return r.date();
        return null;
    }

    /**
     * Notes a received invoice as paid on the date, or as not paid if the date is null.
     */
    public void settle(String file, LocalDate date) {
        settled.removeIf(r -> r.file().equals(file));
        if (date != null)
            settled.add(new Settled(file, date));
    }

    /**
     * The day an e-mail with the invoice or letter was created last, null if there was none. Whether it was sent isn't
     * known: that is done in the mail program.
     *
     * @param file The attached file, relative to the folder of the business as in {@link Settled}.
     */
    public LocalDate emailedOn(String file) {
        return emails.get(file);
    }

    /**
     * Notes the day an e-mail with the file was created, null to forget it, e.g. when the file is deleted.
     */
    public void setEmailed(String file, LocalDate date) {
        if (file == null)
            return;
        if (date == null)
            emails.remove(file);
        else
            emails.put(file, date);
    }

    // ---------------------------------------------------------------- status

    /**
     * The status of the invoices that can be read, by the file their data comes from. Invoices that can't be read
     * (also those whose files differ) and invoices without gross amount have none.
     *
     * @param paymentDays For invoices without due date: the days after the issue date until it is due.
     * @param levels      The levels of payment reminders: when the next one is due.
     * @param today       The day overdue is measured on.
     */
    public Map<Path, InvoiceStatus> status(List<InvoiceFiles> invoices, int paymentDays, List<ReminderLevel> levels,
                                           LocalDate today) {
        Map<String, BigDecimal> paid = new HashMap<>();
        Map<String, LocalDate> lastPayments = new HashMap<>();
        for (Payment p : payments) {
            paid.merge(p.invoice(), p.amount(), BigDecimal::add);
            lastPayments.merge(p.invoice(), p.date(), (a, b) -> b.isAfter(a) ? b : a);
        }
        // The last reminder per invoice: the highest level, the latest date.
        Map<String, Reminder> last = new HashMap<>();
        for (Reminder r : reminders)
            last.merge(r.invoice(), r, (a, b) -> b.level() > a.level()
                    || (b.level() == a.level() && b.date().isAfter(a.date())) ? b : a);
        // The credit notes per invoice they refer to; their amounts are negative.
        Map<String, BigDecimal> credited = new HashMap<>();
        for (InvoiceFiles i : invoices) {
            InvoiceEntry e = i.data();
            if (e.isReadable() && isCredit(e) && e.preceding() != null && e.gross() != null)
                credited.merge(e.preceding().trim(), e.gross().abs(), BigDecimal::add);
        }
        Map<Path, InvoiceStatus> result = new HashMap<>();
        for (InvoiceFiles i : invoices) {
            InvoiceEntry e = i.data();
            if (!e.isReadable() || e.gross() == null || e.number() == null)
                continue;
            String number = e.number().trim();
            BigDecimal p = paid.getOrDefault(number, BigDecimal.ZERO);
            BigDecimal c = credited.getOrDefault(number, BigDecimal.ZERO);
            LocalDate due = e.dueDate() != null ? e.dueDate()
                    : e.issueDate() != null ? e.issueDate().plusDays(paymentDays) : null;
            Reminder r = last.get(number);
            int reminder = r == null ? 0 : r.level();
            LocalDate reminded = r == null ? null : r.date();
            if (isCredit(e)) {
                result.put(e.file(), new InvoiceStatus(State.CREDIT_NOTE, p, c, BigDecimal.ZERO, due,
                        lastPayments.get(number), reminder, reminded, false));
                continue;
            }
            BigDecimal open = e.payable().subtract(p).subtract(c);
            if (open.signum() > 0 && isPaidWithCashDiscount(e, e.payable().subtract(c)))
                open = BigDecimal.ZERO;
            State state;
            if (c.signum() > 0 && c.compareTo(e.gross()) >= 0)
                state = State.CANCELLED;
            else if (open.signum() <= 0)
                state = State.PAID;
            else if (due != null && due.isBefore(today))
                state = State.OVERDUE;
            else if (p.signum() > 0 || c.signum() > 0)
                state = State.PARTLY_PAID;
            else
                state = State.OPEN;
            boolean remind = false;
            if (state == State.OVERDUE && reminder < levels.size()) {
                LocalDate from = reminded != null ? reminded : due;
                remind = !from.plusDays(levels.get(reminder).days()).isAfter(today);
            }
            result.put(e.file(), new InvoiceStatus(state, p, c, open.signum() > 0 ? open : BigDecimal.ZERO, due,
                    lastPayments.get(number), reminder, reminded, remind));
        }
        return result;
    }

    /**
     * If the buyer made use of a cash discount: the payments in time for it are enough with it.
     *
     * @param amount What is to be paid without it.
     */
    private boolean isPaidWithCashDiscount(InvoiceEntry e, BigDecimal amount) {
        for (CashDiscount c : e.cashDiscounts()) {
            BigDecimal paid = BigDecimal.ZERO;
            for (Payment p : paymentsOf(e.number().trim()))
                if (c.isInTime(e.issueDate(), p.date()))
                    paid = paid.add(p.amount());
            if (paid.signum() > 0 && paid.add(c.deduction(amount)).compareTo(amount) >= 0)
                return true;
        }
        return false;
    }

    private static boolean isCredit(InvoiceEntry e) {
        return e.isCreditNote() || (e.gross() != null && e.gross().signum() < 0);
    }

    /**
     * The numbers of the overview.
     *
     * @param status What {@link #status} returned for the invoices.
     */
    public Summary summary(List<InvoiceFiles> invoices, Map<Path, InvoiceStatus> status, LocalDate today) {
        int open = 0, overdue = 0, remind = 0;
        Map<String, BigDecimal> openSums = new TreeMap<>(), overdueSums = new TreeMap<>();
        Map<String, String> currencies = new HashMap<>();
        InvoiceFiles nextDue = null;
        LocalDate nextDueDate = null;
        for (InvoiceFiles i : invoices) {
            InvoiceEntry e = i.data();
            if (e.number() != null && e.isReadable())
                currencies.putIfAbsent(e.number().trim(), currency(e));
            InvoiceStatus s = status.get(e.file());
            if (s == null || !s.state().isOpen())
                continue;
            ++open;
            if (s.remind())
                ++remind;
            openSums.merge(currency(e), s.open(), BigDecimal::add);
            if (s.state() == State.OVERDUE) {
                ++overdue;
                overdueSums.merge(currency(e), s.open(), BigDecimal::add);
            } else if (s.due() != null && (nextDueDate == null || s.due().isBefore(nextDueDate))) {
                nextDue = i;
                nextDueDate = s.due();
            }
        }
        Map<String, BigDecimal> invoicedMonth = new TreeMap<>(), invoicedYear = new TreeMap<>(),
                invoicedLastYear = new TreeMap<>();
        Map<List<String>, BigDecimal> byCustomer = new HashMap<>();
        for (InvoiceFiles i : invoices) {
            InvoiceEntry e = i.data();
            if (!e.isReadable() || e.issueDate() == null || e.net() == null)
                continue;
            BigDecimal net = isCredit(e) ? e.net().abs().negate() : e.net();
            int year = e.issueDate().getYear();
            if (year == today.getYear() - 1)
                invoicedLastYear.merge(currency(e), net, BigDecimal::add);
            if (year != today.getYear())
                continue;
            invoicedYear.merge(currency(e), net, BigDecimal::add);
            if (e.issueDate().getMonth() == today.getMonth())
                invoicedMonth.merge(currency(e), net, BigDecimal::add);
            byCustomer.merge(List.of(e.buyer() == null ? "" : e.buyer().trim(), currency(e)), net, BigDecimal::add);
        }
        List<CustomerSum> customers = new ArrayList<>();
        for (Map.Entry<List<String>, BigDecimal> c : byCustomer.entrySet())
            customers.add(new CustomerSum(c.getKey().get(0), c.getKey().get(1), c.getValue()));
        customers.sort((a, b) -> b.net().compareTo(a.net()));
        Map<String, BigDecimal> paidMonth = new TreeMap<>(), paidYear = new TreeMap<>();
        for (Payment p : payments) {
            if (p.date().getYear() != today.getYear())
                continue;
            String currency = currencies.getOrDefault(p.invoice(), "");
            paidYear.merge(currency, p.amount(), BigDecimal::add);
            if (p.date().getMonth() == today.getMonth())
                paidMonth.merge(currency, p.amount(), BigDecimal::add);
        }
        return new Summary(open, openSums, overdue, overdueSums, paidMonth, paidYear, nextDue, nextDueDate, remind,
                invoicedMonth, invoicedYear, invoicedLastYear, customers, vat(invoices, today));
    }

    /**
     * The VAT of this month and the 3 before, the latest first.
     */
    List<VatMonth> vat(List<InvoiceFiles> invoices, LocalDate today) {
        YearMonth now = YearMonth.from(today);
        List<VatMonth> months = new ArrayList<>();
        for (int i = 0; i < VAT_MONTHS; ++i)
            months.add(new VatMonth(now.minusMonths(i), new TreeMap<>(), new TreeMap<>(), new TreeMap<>(),
                    new TreeMap<>()));
        Map<String, InvoiceEntry> byNumber = new HashMap<>();
        for (InvoiceFiles i : invoices) {
            InvoiceEntry e = i.data();
            if (!e.isReadable())
                continue;
            if (e.number() != null)
                byNumber.putIfAbsent(e.number().trim(), e);
            VatMonth m = e.issueDate() == null ? null : month(months, now, YearMonth.from(e.issueDate()));
            if (m == null || e.net() == null)
                continue;
            boolean credit = isCredit(e);
            m.invoiced().merge(currency(e), credit ? e.net().abs().negate() : e.net(), BigDecimal::add);
            BigDecimal tax = e.tax() == null ? BigDecimal.ZERO : e.tax();
            m.invoicedTax().merge(currency(e), credit ? tax.abs().negate() : tax, BigDecimal::add);
        }
        for (Payment p : payments) {
            VatMonth m = month(months, now, YearMonth.from(p.date()));
            if (m == null)
                continue;
            InvoiceEntry e = byNumber.get(p.invoice() == null ? "" : p.invoice().trim());
            String currency = e == null ? "" : currency(e);
            m.paid().merge(currency, p.amount(), BigDecimal::add);
            BigDecimal tax = BigDecimal.ZERO;
            if (e != null && e.tax() != null && e.gross() != null && e.gross().signum() != 0)
                tax = p.amount().multiply(e.tax().abs()).divide(e.gross().abs(), 2, RoundingMode.HALF_UP);
            m.paidTax().merge(currency, tax, BigDecimal::add);
        }
        return months;
    }

    private static VatMonth month(List<VatMonth> months, YearMonth now, YearMonth month) {
        long back = month.until(now, java.time.temporal.ChronoUnit.MONTHS);
        return back < 0 || back >= months.size() ? null : months.get((int) back);
    }

    private static String currency(InvoiceEntry e) {
        return e.currency() == null ? "" : e.currency().trim().toUpperCase();
    }
}
