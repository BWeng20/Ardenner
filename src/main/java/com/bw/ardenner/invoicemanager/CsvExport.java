package com.bw.ardenner.invoicemanager;

import com.bw.ardenner.I18n;
import com.bw.ardenner.SafeFile;
import com.bw.ardenner.invoice.InvoiceEntry;
import com.bw.ardenner.invoice.InvoiceFiles;
import com.bw.ardenner.invoice.InvoiceStatus;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The invoices and the payments of a business as CSV files, e.g. for the tax advisor. A spreadsheet of the language
 * opens them as they are: in German with ";" between the values, a decimal comma and dates as 31.12.2026; else with ","
 * and a decimal point and dates as 2026-12-31. UTF-8 with a byte order mark, so the umlauts come out right.
 */
public final class CsvExport {

    private final Locale language;
    private final char separator;
    private final DecimalFormat amounts;
    private final DateTimeFormatter dates;

    /**
     * @param language The language of the spreadsheet: the column names, the separator and the formats.
     */
    public CsvExport(Locale language) {
        this.language = language;
        boolean german = "de".equals(language.getLanguage());
        separator = german ? ';' : ',';
        DecimalFormatSymbols symbols = DecimalFormatSymbols.getInstance(Locale.ROOT);
        symbols.setDecimalSeparator(german ? ',' : '.');
        amounts = new DecimalFormat("0.00##", symbols);
        amounts.setGroupingUsed(false);
        dates = german ? DateTimeFormatter.ofPattern("dd.MM.yyyy") : DateTimeFormatter.ISO_LOCAL_DATE;
    }

    /**
     * One line per invoice that can be read: number, type, dates, customer, amounts, what was paid and when, status and
     * file.
     *
     * @param status   What {@link Ledger#status} returned; an invoice without status has no paid amount.
     * @param folder   The folder of the business: the files are relative to it.
     */
    public String invoices(List<InvoiceFiles> invoices, Map<Path, InvoiceStatus> status, Ledger ledger, Path folder) {
        StringBuilder sb = new StringBuilder();
        line(sb, t("number"), t("type"), t("date"), t("due"), t("customer"), t("customerId"), t("net"), t("tax"),
                t("gross"), t("currency"), t("paid"), t("paidOn"), t("open"), t("status"), t("preceding"), t("file"));
        for (InvoiceFiles i : invoices) {
            InvoiceEntry e = i.data();
            if (!e.isReadable())
                continue;
            InvoiceStatus s = status.get(e.file());
            LocalDate paidOn = null;
            if (e.number() != null)
                for (Ledger.Payment p : ledger.paymentsOf(e.number()))
                    paidOn = p.date();
            line(sb, e.number(), e.isCreditNote() ? I18n.t(language, "invoiceList.creditNote")
                            : I18n.t(language, "invoiceList.invoice"), date(e.issueDate()), date(s != null ? s.due() : e.dueDate()),
                    e.buyer(), e.buyerId(), amount(e.net()), amount(e.tax()), amount(e.gross()), e.currency(),
                    amount(s == null ? null : s.paid()), date(paidOn), amount(s == null ? null : s.open()),
                    s == null ? null : I18n.t(language, "invoiceList.status." + s.state().name().toLowerCase(Locale.ROOT)),
                    e.preceding(), relative(folder, i.files().get(0)));
        }
        return sb.toString();
    }

    /**
     * One line per payment, oldest first: date, invoice, customer, amount, currency, note.
     */
    public String payments(Ledger ledger, List<InvoiceFiles> invoices) {
        Map<String, InvoiceEntry> byNumber = new HashMap<>();
        for (InvoiceFiles i : invoices)
            if (i.data().isReadable() && i.data().number() != null)
                byNumber.putIfAbsent(i.data().number().trim(), i.data());
        List<Ledger.Payment> payments = new ArrayList<>(ledger.payments());
        payments.sort(Comparator.comparing(Ledger.Payment::date));
        StringBuilder sb = new StringBuilder();
        line(sb, t("paidOn"), t("number"), t("customer"), t("amount"), t("currency"), t("note"));
        for (Ledger.Payment p : payments) {
            InvoiceEntry e = byNumber.get(p.invoice());
            line(sb, date(p.date()), p.invoice(), e == null ? null : e.buyer(), amount(p.amount()),
                    e == null ? null : e.currency(), p.note());
        }
        return sb.toString();
    }

    /**
     * Writes a text of {@link #invoices} or {@link #payments}.
     */
    public static void write(Path file, String csv) throws IOException {
        SafeFile.write(file, os -> {
            os.write(new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF});
            os.write(csv.getBytes(StandardCharsets.UTF_8));
        });
    }

    private String t(String column) {
        return I18n.t(language, "csv." + column);
    }

    private String amount(BigDecimal value) {
        return value == null ? null : amounts.format(value);
    }

    private String date(LocalDate date) {
        return date == null ? null : dates.format(date);
    }

    private static String relative(Path folder, Path file) {
        return folder != null && file.startsWith(folder) ? folder.relativize(file).toString().replace('\\', '/')
                : file.toString();
    }

    /**
     * A line: values with the separator, a quote or a line break in quotes.
     */
    private void line(StringBuilder sb, String... values) {
        for (int i = 0; i < values.length; ++i) {
            if (i > 0)
                sb.append(separator);
            String v = values[i] == null ? "" : values[i];
            if (v.indexOf(separator) >= 0 || v.indexOf('"') >= 0 || v.indexOf('\n') >= 0 || v.indexOf('\r') >= 0)
                sb.append('"').append(v.replace("\"", "\"\"")).append('"');
            else
                sb.append(v);
        }
        sb.append("\r\n");
    }
}
