package com.bw.ardenner.invoicemanager;

import com.bw.ardenner.invoice.CashDiscount;
import com.bw.ardenner.invoice.InvoiceEntry;
import com.bw.ardenner.invoice.InvoiceFiles;
import com.bw.ardenner.invoice.InvoiceStatus;
import com.bw.ardenner.invoice.InvoiceStatus.State;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Payments and the status of invoices. All data is made up.
 */
class LedgerTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 6, 15);
    private static final Path FOLDER = Path.of("invoices");
    private static final ReminderLevel.Texts TEXTS = new ReminderLevel.Texts("Reminder {invoice}", "Open: {open}");

    /**
     * Level 1 seven days after the due date, level 2 fourteen days after level 1.
     */
    private static final List<ReminderLevel> LEVELS = List.of(
            new ReminderLevel(7, 7, BigDecimal.ZERO, TEXTS, TEXTS),
            new ReminderLevel(14, 10, BigDecimal.ZERO, TEXTS, TEXTS));

    @TempDir
    Path dir;

    /**
     * An invoice of 119.00 EUR.
     */
    private static InvoiceFiles invoice(String number, LocalDate issued, LocalDate due) {
        return entry(number, "380", null, issued, due, "119.00", null);
    }

    private static InvoiceFiles entry(String number, String code, String preceding, LocalDate issued, LocalDate due,
                                      String gross, String payable) {
        Path file = FOLDER.resolve(number + ".pdf");
        InvoiceEntry e = new InvoiceEntry(file, number, code, preceding, issued, due, "Lumi Handel GmbH", "Rako Bau",
                "K-0001", null, null, new BigDecimal(gross), payable == null ? null : new BigDecimal(payable), "EUR",
                null);
        return new InvoiceFiles(e, List.of(file), Set.of(file));
    }

    private static Ledger.Payment payment(String invoice, String amount, LocalDate date) {
        return new Ledger.Payment(invoice, date, new BigDecimal(amount), null);
    }

    private static State state(Map<Path, InvoiceStatus> status, InvoiceFiles i) {
        return status.get(i.data().file()).state();
    }

    @Test
    void statusFromPaymentsAndDates() {
        InvoiceFiles open = invoice("RE-1", TODAY.minusDays(3), TODAY.plusDays(10));
        InvoiceFiles partly = invoice("RE-2", TODAY.minusDays(3), TODAY.plusDays(10));
        InvoiceFiles paid = invoice("RE-3", TODAY.minusDays(30), TODAY.minusDays(5));
        InvoiceFiles overdue = invoice("RE-4", TODAY.minusDays(30), TODAY.minusDays(1));
        InvoiceFiles dueToday = invoice("RE-5", TODAY.minusDays(30), TODAY);
        Ledger ledger = new Ledger();
        ledger.add(payment("RE-2", "19.00", TODAY));
        ledger.add(payment("RE-3", "19.00", TODAY.minusDays(9)));
        ledger.add(payment("RE-3", "100.00", TODAY.minusDays(10)));
        ledger.add(payment("RE-4", "100.00", TODAY));

        Map<Path, InvoiceStatus> status = ledger.status(List.of(open, partly, paid, overdue, dueToday), 14, LEVELS, TODAY);
        Assertions.assertEquals(State.OPEN, state(status, open));
        Assertions.assertEquals(State.PARTLY_PAID, state(status, partly));
        Assertions.assertEquals(0, new BigDecimal("100.00").compareTo(status.get(partly.data().file()).open()));
        Assertions.assertEquals(State.PAID, state(status, paid));
        Assertions.assertEquals(TODAY.minusDays(9), status.get(paid.data().file()).lastPayment(), "the latest, not the last noted");
        Assertions.assertNull(status.get(open.data().file()).lastPayment());
        Assertions.assertEquals(State.OVERDUE, state(status, overdue), "also when paid in part");
        Assertions.assertEquals(0, new BigDecimal("19.00").compareTo(status.get(overdue.data().file()).open()));
        Assertions.assertEquals(State.OPEN, state(status, dueToday), "due today is not overdue yet");

        // What was paid in advance is not open.
        InvoiceFiles advance = entry("RE-6", "380", null, TODAY.minusDays(3), TODAY.plusDays(10), "119.00", "19.00");
        InvoiceFiles nothingDue = entry("RE-7", "380", null, TODAY.minusDays(30), TODAY.minusDays(1), "119.00", "0.00");
        status = ledger.status(List.of(advance, nothingDue), 14, LEVELS, TODAY);
        Assertions.assertEquals(0, new BigDecimal("19.00").compareTo(status.get(advance.data().file()).open()));
        Assertions.assertEquals(State.PAID, state(status, nothingDue));
    }

    @Test
    void cashDiscountSettlesAnInvoicePaidInTime() {
        InvoiceEntry e = invoice("RE-1", TODAY.minusDays(20), TODAY.plusDays(10)).data();
        // 3 % within 7 days, 2 % within 14 days.
        List<CashDiscount> discounts = List.of(CashDiscount.of("#SKONTO#TAGE=7#PROZENT=3.00#"),
                CashDiscount.of("2 % Skonto bei Zahlung innerhalb von 14 Tagen"));
        InvoiceEntry data = new InvoiceEntry(e.file(), e.number(), e.documentCode(), null, e.issueDate(), e.dueDate(),
                e.seller(), e.buyer(), e.buyerId(), null, null, e.gross(), null, "EUR", discounts, false, null);
        InvoiceFiles invoice = new InvoiceFiles(data, List.of(e.file()), Set.of(e.file()));

        // 119.00 less 2 % is 116.62, less 3 % is 115.43.
        Assertions.assertEquals(State.PAID, after(invoice, "116.62", TODAY.minusDays(6)), "on the last day");
        Assertions.assertEquals(State.PARTLY_PAID, after(invoice, "116.62", TODAY.minusDays(5)), "too late");
        Assertions.assertEquals(State.PARTLY_PAID, after(invoice, "115.43", TODAY.minusDays(12)), "3 % only for 7 days");
        Assertions.assertEquals(State.PAID, after(invoice, "115.43", TODAY.minusDays(13)));
    }

    private static State after(InvoiceFiles invoice, String amount, LocalDate day) {
        Ledger ledger = new Ledger();
        ledger.add(payment(invoice.data().number(), amount, day));
        return state(ledger.status(List.of(invoice), 14, LEVELS, TODAY), invoice);
    }

    @Test
    void daysOfEmailsAreKept() throws Exception {
        Path file = dir.resolve(Business.LEDGER_FILE);
        Ledger ledger = new Ledger();
        ledger.setEmailed("invoices/2026/a.pdf", LocalDate.of(2026, 12, 1));
        ledger.setEmailed("invoices/2026/a.pdf", LocalDate.of(2026, 12, 23));
        ledger.setEmailed("letters/2026/b.pdf", LocalDate.of(2026, 12, 23));
        ledger.setEmailed("letters/2026/b.pdf", null);
        ledger.save(file);

        ledger = Ledger.load(file);
        Assertions.assertEquals(LocalDate.of(2026, 12, 23), ledger.emailedOn("invoices/2026/a.pdf"), "the last one");
        Assertions.assertNull(ledger.emailedOn("letters/2026/b.pdf"), "forgotten with the letter");
    }

    @Test
    void reminderIsDueAfterTheDaysOfTheNextLevel() {
        InvoiceFiles i = invoice("RE-1", TODAY.minusDays(30), TODAY.minusDays(7));
        InvoiceFiles notYet = invoice("RE-2", TODAY.minusDays(30), TODAY.minusDays(6));
        Ledger ledger = new Ledger();
        InvoiceStatus s = ledger.status(List.of(i, notYet), 14, LEVELS, TODAY).get(i.data().file());
        Assertions.assertTrue(s.remind(), "7 days after the due date");
        Assertions.assertEquals(0, s.reminder());
        Assertions.assertFalse(ledger.status(List.of(notYet), 14, LEVELS, TODAY).get(notYet.data().file()).remind());

        ledger.add(new Ledger.Reminder(" RE-1 ", TODAY.minusDays(13), 1));
        s = ledger.status(List.of(i), 14, LEVELS, TODAY).get(i.data().file());
        Assertions.assertEquals(1, s.reminder());
        Assertions.assertEquals(TODAY.minusDays(13), s.reminded());
        Assertions.assertFalse(s.remind(), "level 2 is due 14 days after level 1");
        Assertions.assertTrue(ledger.status(List.of(i), 14, LEVELS, TODAY.plusDays(1)).get(i.data().file()).remind());

        ledger.add(new Ledger.Reminder("RE-1", TODAY, 2));
        s = ledger.status(List.of(i), 14, LEVELS, TODAY.plusDays(100)).get(i.data().file());
        Assertions.assertEquals(2, s.reminder());
        Assertions.assertFalse(s.remind(), "no level after the last");

        ledger.add(payment("RE-1", "119.00", TODAY));
        s = ledger.status(List.of(i), 14, LEVELS, TODAY).get(i.data().file());
        Assertions.assertEquals(State.PAID, s.state());
        Assertions.assertFalse(s.remind(), "a paid invoice isn't reminded");
    }

    @Test
    void vatOfTheLastMonthsInvoicedAndReceived() {
        Path file = FOLDER.resolve("R-1.pdf");
        InvoiceEntry e = new InvoiceEntry(file, "R-1", "380", null, LocalDate.of(2026, 5, 20), null, "Lumi Handel GmbH",
                "Rako Bau", "K-0001", new BigDecimal("100.00"), new BigDecimal("19.00"), new BigDecimal("119.00"), null,
                "EUR", null);
        Ledger ledger = new Ledger();
        // Half paid in May, the rest in June; a payment of February is too old for the 4 months.
        ledger.add(payment("R-1", "59.50", LocalDate.of(2026, 5, 30)));
        ledger.add(payment("R-1", "59.50", LocalDate.of(2026, 6, 2)));
        ledger.add(payment("R-1", "10.00", LocalDate.of(2026, 2, 2)));
        List<Ledger.VatMonth> vat = ledger.vat(List.of(new InvoiceFiles(e, List.of(file), Set.of(file))), TODAY);

        Assertions.assertEquals(Ledger.VAT_MONTHS, vat.size());
        Assertions.assertEquals(java.time.YearMonth.of(2026, 6), vat.get(0).month());
        Assertions.assertTrue(vat.get(0).invoiced().isEmpty());
        Assertions.assertEquals(new BigDecimal("9.50"), vat.get(0).paidTax().get("EUR"));
        Assertions.assertEquals(new BigDecimal("100.00"), vat.get(1).invoiced().get("EUR"));
        Assertions.assertEquals(new BigDecimal("19.00"), vat.get(1).invoicedTax().get("EUR"));
        Assertions.assertEquals(new BigDecimal("59.50"), vat.get(1).paid().get("EUR"));
        Assertions.assertEquals(new BigDecimal("9.50"), vat.get(1).paidTax().get("EUR"));
        Assertions.assertEquals(new BigDecimal("50.00"), vat.get(1).paidNet().get("EUR"));
        Assertions.assertTrue(vat.get(3).paid().isEmpty());
    }
}
