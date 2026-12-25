package com.bw.ardenner.invoice;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Filter and totals of a list of invoices found by {@link InvoiceScan}, grouped by {@link InvoiceFiles}.
 */
public final class InvoiceList {

    private InvoiceList() {
    }

    /**
     * The invoices to show. A null or blank value doesn't filter.
     *
     * @param from   First issue date (inclusive).
     * @param to     Last issue date (inclusive).
     * @param seller Text the seller name contains, case is ignored.
     * @param buyer  Text the buyer name contains, case is ignored.
     */
    public record Filter(LocalDate from, LocalDate to, String seller, String buyer) {

        public static final Filter NONE = new Filter(null, null, null, null);

        public boolean isActive() {
            return from != null || to != null || !isBlank(seller) || !isBlank(buyer);
        }

        /**
         * True if the entry is shown. An entry without the filtered value (e.g. without date when a date is filtered,
         * or a file that can't be read) is not.
         */
        public boolean accepts(InvoiceEntry e) {
            if (from != null && (e.issueDate() == null || e.issueDate().isBefore(from)))
                return false;
            if (to != null && (e.issueDate() == null || e.issueDate().isAfter(to)))
                return false;
            return contains(e.seller(), seller) && contains(e.buyer(), buyer) && (e.isReadable() || !isActive());
        }

        private static boolean contains(String value, String part) {
            if (isBlank(part))
                return true;
            return value != null && value.toLowerCase(Locale.ROOT).contains(part.trim().toLowerCase(Locale.ROOT));
        }

        private static boolean isBlank(String s) {
            return s == null || s.isBlank();
        }
    }

    /**
     * The sums of the invoices in one currency.
     *
     * @param currency The currency code, null for invoices without one.
     * @param count    The number of invoices (credit notes included).
     */
    public record Total(String currency, int count, BigDecimal net, BigDecimal tax, BigDecimal gross) {
    }

    /**
     * The sums per currency, sorted by currency code, invoices without currency last. Files that can't be read are not
     * counted, an invoice in several files once (see {@link InvoiceFiles}). A missing amount counts as zero.
     *
     * @param invoices The invoices, usually those the filter accepts.
     */
    public static List<Total> totals(List<InvoiceFiles> invoices) {
        Map<String, Total> sums = new TreeMap<>();
        Total withoutCurrency = null;
        for (InvoiceFiles i : invoices) {
            InvoiceEntry e = i.data();
            if (!e.isReadable())
                continue;
            Total t = e.currency() == null ? withoutCurrency : sums.get(e.currency());
            t = t == null ? new Total(e.currency(), 1, orZero(e.net()), orZero(e.tax()), orZero(e.gross()))
                    : new Total(e.currency(), t.count() + 1, t.net().add(orZero(e.net())), t.tax().add(orZero(e.tax())),
                    t.gross().add(orZero(e.gross())));
            if (e.currency() == null)
                withoutCurrency = t;
            else
                sums.put(e.currency(), t);
        }
        List<Total> result = new ArrayList<>(sums.values());
        if (withoutCurrency != null)
            result.add(withoutCurrency);
        return result;
    }

    private static BigDecimal orZero(BigDecimal d) {
        return d == null ? BigDecimal.ZERO : d;
    }
}
