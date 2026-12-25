package com.bw.ardenner.invoicemanager;

import com.bw.ardenner.invoice.CashDiscount;
import com.bw.ardenner.invoice.InvoiceEntry;
import com.bw.ardenner.invoice.InvoiceFiles;
import com.bw.ardenner.invoice.InvoiceStatus;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Payments from a bank statement, and the invoices as CSV. All data is made up.
 */
class BankStatementTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 6, 15);

    /**
     * The bookings that can't be read, see {@link BankStatement#read}.
     */
    private final List<String> unreadable = new ArrayList<>();

    private static InvoiceFiles invoice(String number, String buyer, String gross) {
        Path file = Path.of("invoices", "2026", number + ".pdf");
        InvoiceEntry e = new InvoiceEntry(file, number, "380", null, TODAY.minusDays(20), TODAY.minusDays(6),
                "Lumi Handel GmbH", buyer, null, new BigDecimal(gross).divide(new BigDecimal("1.19"), 2,
                java.math.RoundingMode.HALF_UP), null, new BigDecimal(gross), null, "EUR", null);
        return new InvoiceFiles(e, List.of(file), Set.of(file));
    }

    private static String entry(String amount, String direction, String date, String payer, String text) {
        return """
                <Ntry><Amt Ccy="EUR">%s</Amt><CdtDbtInd>%s</CdtDbtInd><BookgDt><Dt>%s</Dt></BookgDt>
                 <NtryDtls><TxDtls><RltdPties><Dbtr><Nm>%s</Nm></Dbtr></RltdPties>
                 <RmtInf><Ustrd>%s</Ustrd></RmtInf></TxDtls></NtryDtls></Ntry>
                """.formatted(amount, direction, date, payer, text);
    }

    @Test
    void creditsFindTheirInvoices() throws Exception {
        String xml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <Document xmlns="urn:iso:std:iso:20022:tech:xsd:camt.053.001.08"><BkToCstmrStmt><Stmt>
                """ + entry("119.00", "CRDT", "2026-06-10", "Rako Bau", "Rechnung RE 2026 0012 vielen Dank")
                + entry("50.00", "DBIT", "2026-06-11", "Strom AG", "RE-2026-0001")
                + entry("238.00", "CRDT", "2026-06-12", "Mira Kaya", "Danke")
                + entry("10.00", "CRDT", "2026-06-13", "Unbekannt", "Spende")
                + entry("98.00", "CRDT", "2026-06-12", "Nils Kern", "Danke")
                + "</Stmt></BkToCstmrStmt></Document>";
        List<BankStatement.Credit> credits = BankStatement.read(xml.getBytes(StandardCharsets.UTF_8), unreadable);
        Assertions.assertEquals(4, credits.size(), "the debit is left out");

        InvoiceFiles re1 = invoice("RE-2026-0001", "Rako Bau", "119.00");
        InvoiceFiles re12 = invoice("RE-2026-0012", "Rako Bau", "119.00");
        InvoiceFiles kaya = invoice("RE-2026-0013", "Mira Kaya", "238.00");
        InvoiceEntry k = invoice("RE-2026-0015", "Nils Kern", "100.00").data();
        InvoiceEntry withDiscount = new InvoiceEntry(k.file(), k.number(), "380", null, k.issueDate(), null, k.seller(),
                k.buyer(), null, k.net(), null, k.gross(), null, "EUR",
                List.of(CashDiscount.of("#SKONTO#TAGE=30#PROZENT=2.00#")), false, null);
        InvoiceFiles kern = new InvoiceFiles(withDiscount, List.of(k.file()), Set.of(k.file()));
        List<InvoiceFiles> invoices = List.of(re1, re12, kaya, kern);
        Ledger ledger = new Ledger();
        Map<Path, InvoiceStatus> status = ledger.status(invoices, 14, List.of(), TODAY);
        List<BankStatement.Match> matches = BankStatement.match(credits, invoices, status, ledger);

        Assertions.assertSame(re12, matches.get(0).invoice(), "not RE-2026-0001: hyphens and spaces don't count, a number isn't found in a longer one");
        Assertions.assertTrue(matches.get(0).byNumber());
        Assertions.assertSame(kaya, matches.get(1).invoice(), "the only open invoice of that amount and payer");
        Assertions.assertFalse(matches.get(1).byNumber());
        Assertions.assertNull(matches.get(2).invoice());
        Assertions.assertSame(kern, matches.get(3).invoice(), "less 2 % cash discount");
        Assertions.assertTrue(matches.get(3).cashDiscount());
        Assertions.assertFalse(matches.get(1).cashDiscount());

        ledger.add(new Ledger.Payment("RE-2026-0012", LocalDate.of(2026, 6, 10), new BigDecimal("119.00"), null));
        Assertions.assertTrue(BankStatement.match(credits, invoices, status, ledger).get(0).known(),
                "a payment noted already is marked");

        // The same invoices as CSV, German: semicolons, decimal comma, a value with the separator in quotes.
        status = ledger.status(invoices, 14, List.of(), TODAY);
        String csv = new CsvExport(Locale.GERMAN).invoices(List.of(re12, invoice("RE-2026-0014", "Bau; Holz", "11.90")),
                status, ledger, null);
        String[] lines = csv.split("\r\n");
        Assertions.assertEquals(3, lines.length);
        Assertions.assertTrue(lines[1].startsWith("RE-2026-0012;"), lines[1]);
        Assertions.assertTrue(lines[1].contains(";119,00;EUR;119,00;10.06.2026;0,00;"), lines[1]);
        Assertions.assertTrue(lines[2].contains(";\"Bau; Holz\";"), lines[2]);
    }

    @Test
    void mt940FromHibiscusAndFromABank() throws Exception {
        // As Hibiscus writes it: ISO-8859-1, field 86 in one line, "SVWZ+" before each line of 27 characters.
        String hibiscus = """
                :20:STARTUMS
                :25:50010517/123456789
                :28C:1
                :60F:C260610EUR1000,00
                :61:2606100610CR119,00NTRFNONREF
                :86:166?00GUTSCHR. UEBERWEISUNG?10931?20SVWZ+Rechnung RE-2026-0012 v?21SVWZ+ielen Dank?22EREF+NOTPROVIDED?30BYLADEM1001?31DE02120300000000202051?32Bauhaus Müller GmbH
                :62F:C260610EUR1119,00
                -""";
        List<BankStatement.Credit> credits = BankStatement.read(hibiscus.getBytes(StandardCharsets.ISO_8859_1), unreadable);
        Assertions.assertEquals(1, credits.size());
        BankStatement.Credit c = credits.get(0);
        Assertions.assertEquals(LocalDate.of(2026, 6, 10), c.date());
        Assertions.assertEquals(0, new BigDecimal("119.00").compareTo(c.amount()));
        Assertions.assertEquals("EUR", c.currency());
        Assertions.assertEquals("Bauhaus Müller GmbH", c.payer(), "ISO-8859-1");
        Assertions.assertEquals("Rechnung RE-2026-0012 vielen Dank", c.text(), "SVWZ+ of each line joined, keywords left out");

        // As a bank writes it: SWIFT blocks, field 86 broken after 65 characters (also inside a word), a debit, a
        // reversal, and a booking in the new year with the value date in the old one.
        String bank = """
                {1:F01INGDDEFFXXXX0000000000}{2:I940INGDDEFFXXXXN}{4:
                :20:STARTUMSE
                :25:50010517/123456789
                :28C:00001/001
                :60F:C261230EUR500,00
                :61:2612310102C238,00NTRFNONREF//0001
                :86:166?00Gutschrift?20EREF+RE-2026-0013?21SVWZ+Danke fuer die schnelle Li
                eferung?32Mira Kaya
                :61:2612310102D50,00NMSCNONREF
                :86:105?00Lastschrift?20SVWZ+Strom?32Strom AG
                :61:2612310102RC20,00NTRFNONREF
                :86:166?00Storno?20SVWZ+RE-2026-0012?32Rako Bau
                :61:2613010102C77,00NTRFNONREF
                :86:166?00Gutschrift?20SVWZ+RE-2026-0014?32Bau Holz
                :62F:C270102EUR688,00
                -}""";
        credits = BankStatement.read(bank.getBytes(StandardCharsets.UTF_8), unreadable);
        Assertions.assertEquals(1, credits.size(), "the debit and the reversal are left out");
        Assertions.assertEquals(1, unreadable.size(), "a credit with a date that can't be read is told, the debit isn't");
        Assertions.assertTrue(unreadable.get(0).contains("RE-2026-0014"), unreadable.get(0));
        c = credits.get(0);
        Assertions.assertEquals(LocalDate.of(2027, 1, 2), c.date(), "the booking date, in the next year");
        Assertions.assertEquals("Mira Kaya", c.payer());
        Assertions.assertEquals("Danke fuer die schnelle Lieferung / RE-2026-0013", c.text(),
                "a line break inside a word is joined, the end-to-end reference is kept");

        InvoiceFiles kaya = invoice("RE-2026-0013", "Mira Kaya", "238.00");
        Ledger ledger = new Ledger();
        List<BankStatement.Match> matches = BankStatement.match(credits, List.of(kaya),
                ledger.status(List.of(kaya), 14, List.of(), TODAY), ledger);
        Assertions.assertSame(kaya, matches.get(0).invoice());
        Assertions.assertTrue(matches.get(0).byNumber(), "the number in the end-to-end reference");
    }
}
