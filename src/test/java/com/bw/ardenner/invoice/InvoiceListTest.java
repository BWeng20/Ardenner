package com.bw.ardenner.invoice;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Filter and totals of the invoice list. All data is made up.
 */
class InvoiceListTest {

    private static InvoiceEntry entry(String file, String number, LocalDate date, String seller, String buyer,
                                      String net, String tax, String gross, String currency) {
        return new InvoiceEntry(Path.of(file), number, "380", null, date, null, seller, buyer, null,
                net == null ? null : new BigDecimal(net), tax == null ? null : new BigDecimal(tax),
                gross == null ? null : new BigDecimal(gross), null, currency, null);
    }

    private static final InvoiceEntry A = entry("a.pdf", "1", LocalDate.of(2025, 1, 10), "Lumi Handel GmbH", "Rako Bau AG",
            "100.00", "19.00", "119.00", "EUR");
    private static final InvoiceEntry B = entry("b.pdf", "2", LocalDate.of(2025, 2, 20), "Vizo Werk KG", "Rako Bau AG",
            "50.00", "3.50", "53.50", "EUR");
    private static final InvoiceEntry CREDIT = new InvoiceEntry(Path.of("c.xml"), "3", "381", null, LocalDate.of(2025, 3, 1),
            null, "Lumi Handel GmbH", "Nura Laden", null, new BigDecimal("-10.00"), new BigDecimal("-1.90"), new BigDecimal("-11.90"),
            null, "EUR", null);
    private static final InvoiceEntry USD = entry("d.xml", "4", LocalDate.of(2025, 3, 5), "Lumi Handel GmbH", "Nura Laden",
            "20.00", "0", "20.00", "USD");
    private static final InvoiceEntry BROKEN = InvoiceEntry.unreadable(Path.of("e.pdf"), "damaged");

    @Test
    void totalsPerCurrency() {
        InvoiceEntry duplicate = entry("a.xml", "1", LocalDate.of(2025, 1, 10), "Lumi Handel GmbH", "Rako Bau AG",
                "100.00", "19.00", "119.00", "EUR");
        InvoiceEntry noCurrency = entry("g.xml", "7", null, "S", "B", "5", null, "5", null);
        Map<Path, InvoiceEntry> read = new LinkedHashMap<>();
        for (InvoiceEntry e : List.of(USD, A, duplicate, B, CREDIT, BROKEN, noCurrency))
            read.put(e.file(), e);
        List<InvoiceList.Total> totals = InvoiceList.totals(InvoiceFiles.group(Path.of(""), read, false));
        Assertions.assertEquals(3, totals.size());

        InvoiceList.Total eur = totals.get(0);
        Assertions.assertEquals("EUR", eur.currency());
        Assertions.assertEquals(3, eur.count(), "duplicate and broken file not counted, credit note counted");
        Assertions.assertEquals(0, new BigDecimal("140.00").compareTo(eur.net()));
        Assertions.assertEquals(0, new BigDecimal("20.60").compareTo(eur.tax()));
        Assertions.assertEquals(0, new BigDecimal("160.60").compareTo(eur.gross()));

        Assertions.assertEquals("USD", totals.get(1).currency());
        Assertions.assertEquals(0, new BigDecimal("20").compareTo(totals.get(1).gross()));

        InvoiceList.Total none = totals.get(2);
        Assertions.assertNull(none.currency());
        Assertions.assertEquals(0, BigDecimal.ZERO.compareTo(none.tax()), "missing amount counts as zero");
        Assertions.assertEquals(List.of(), InvoiceList.totals(List.of()));
    }
}
