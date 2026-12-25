package com.bw.ardenner.invoicemanager;

import com.bw.ardenner.Errors;
import com.bw.ardenner.I18n;
import com.bw.ardenner.Log;
import com.bw.ardenner.QrCodes;
import com.bw.ardenner.SafeFile;
import com.bw.ardenner.invoice.InvoiceData;
import com.bw.ardenner.invoice.InvoiceEntry;
import com.bw.ardenner.invoice.PaymentCode;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A received invoice whose PDF has no invoice data: the values the user typed. They are stored beside the PDF, as
 * "name.invoice.json" to "name.pdf"; the PDF stays as it was received. No UI involved.
 */
public final class TypedInvoice {

    private static final String FORMAT = "ardenner-received-invoice";
    private static final int VERSION = 1;
    private static final String EXTENSION = ".invoice.json";
    /**
     * QR codes are searched on the first pages only, it takes about a second for each.
     */
    private static final int CODE_PAGES = 5;
    /**
     * An IBAN with or without blanks. It may go on with the next words, see {@link #ibans}.
     */
    private static final Pattern IBAN = Pattern.compile("\\b[A-Z]{2}[0-9]{2}[A-Z0-9]*( [A-Z0-9]+){0,8}");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public String seller;
    public String number;
    public LocalDate date;
    public LocalDate dueDate;
    /**
     * The amount to pay, with VAT. Negative for a credit note.
     */
    public BigDecimal amount;
    public String currency = "EUR";
    public String iban;
    /**
     * The remittance information of the transfer, null for the number of the invoice.
     */
    public String reference;

    /**
     * The file with the values of this PDF, it may not exist.
     */
    public static Path file(Path pdf) {
        String name = pdf.getFileName().toString();
        if (name.toLowerCase(Locale.ROOT).endsWith(".pdf"))
            name = name.substring(0, name.length() - 4);
        return pdf.resolveSibling(name + EXTENSION);
    }

    static boolean isFile(Path file) {
        return file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(EXTENSION);
    }

    /**
     * Reads the values of a PDF.
     *
     * @return Null if there are none.
     */
    public static TypedInvoice read(Path pdf) throws IOException {
        Path file = file(pdf);
        if (!Files.isRegularFile(file))
            return null;
        JsonNode n = MAPPER.readTree(Files.readAllBytes(file));
        if (!FORMAT.equals(n.path("format").asText()))
            throw new IOException(I18n.t("typedInvoice.invalid", file.getFileName()));
        if (n.path("version").asInt() > VERSION)
            throw new IOException(I18n.t("typedInvoice.newerVersion", file.getFileName()));
        TypedInvoice t = new TypedInvoice();
        try {
            t.seller = InvoiceCache.text(n, "seller");
            t.number = InvoiceCache.text(n, "number");
            t.date = InvoiceCache.date(n, "date");
            t.dueDate = InvoiceCache.date(n, "dueDate");
            t.amount = InvoiceCache.decimal(n, "amount");
            t.currency = InvoiceCache.text(n, "currency");
            t.iban = InvoiceCache.text(n, "iban");
            t.reference = InvoiceCache.text(n, "reference");
        } catch (RuntimeException e) {
            // A date or an amount that is none.
            throw new IOException(I18n.t("typedInvoice.invalid", file.getFileName()), e);
        }
        return t;
    }

    /**
     * Writes the values beside the PDF.
     */
    public void write(Path pdf) throws IOException {
        ObjectNode n = MAPPER.createObjectNode();
        n.put("format", FORMAT);
        n.put("version", VERSION);
        InvoiceCache.put(n, "seller", seller);
        InvoiceCache.put(n, "number", number);
        InvoiceCache.put(n, "date", date == null ? null : date.toString());
        InvoiceCache.put(n, "dueDate", dueDate == null ? null : dueDate.toString());
        InvoiceCache.put(n, "amount", amount == null ? null : amount.toPlainString());
        InvoiceCache.put(n, "currency", currency);
        InvoiceCache.put(n, "iban", iban);
        InvoiceCache.put(n, "reference", reference);
        byte[] json = MAPPER.writerWithDefaultPrettyPrinter().writeValueAsBytes(n);
        SafeFile.write(file(pdf), os -> os.write(json));
    }

    /**
     * What a list shows of it.
     */
    public InvoiceEntry entry(Path pdf) {
        return new InvoiceEntry(pdf, number, amount != null && amount.signum() < 0 ? "381" : "380", null, date, dueDate,
                seller, null, null, null, null, amount, amount, currency, List.of(), true, null);
    }

    /**
     * What the user typed for this PDF, or the error if it can't be read. Null if there is nothing.
     */
    static InvoiceEntry readEntry(Path pdf) {
        try {
            TypedInvoice t = read(pdf);
            return t == null ? null : t.entry(pdf);
        } catch (IOException e) {
            Log.debug("Typed values of %s: %s", pdf, e.getMessage());
            return InvoiceEntry.unreadable(pdf, Errors.reason(e));
        }
    }

    /**
     * The values as invoice data, e.g. for the payment code. The amount isn't in it: that comes from items there.
     */
    public InvoiceData toData() {
        InvoiceData d = new InvoiceData();
        d.seller.name = seller;
        d.seller.iban = iban;
        d.number = number;
        d.issueDate = date;
        d.dueDate = dueDate;
        d.currency = currency;
        d.paymentReference = reference;
        return d;
    }

    /**
     * What the PDF tells without guessing: the values of its payment code, else the IBAN if its text has exactly one.
     * The number, the dates and the amount are left to the user then: a text has many that look like them.
     *
     * @param own The IBANs of the business: it doesn't pay to itself.
     * @return The other values are null.
     */
    public static TypedInvoice proposal(PDDocument pdf, List<String> own) throws IOException {
        TypedInvoice t = new TypedInvoice();
        for (int i = 0; i < Math.min(pdf.getNumberOfPages(), CODE_PAGES); ++i)
            for (QrCodes.Found f : QrCodes.find(pdf, i))
                if (PaymentCode.isPaymentCode(f.text()))
                    try {
                        PaymentCode code = PaymentCode.parse(f.text());
                        t.seller = code.name();
                        t.iban = code.iban();
                        t.amount = code.amount();
                        t.reference = code.reference().isEmpty() ? code.text() : code.reference();
                        return t;
                    } catch (IllegalArgumentException e) {
                        Log.debug("Payment code: %s", e.getMessage());
                    }
        Set<String> ibans = ibans(new PDFTextStripper().getText(pdf));
        for (String iban : own)
            if (iban != null)
                ibans.remove(iban.replace(" ", ""));
        if (ibans.size() == 1)
            t.iban = ibans.iterator().next();
        return t;
    }

    /**
     * The IBANs of a text, without blanks. The next word after an IBAN looks like a part of it: the check digits tell
     * where it ends. If they fit twice, it isn't clear and left out.
     */
    static Set<String> ibans(String text) {
        Set<String> found = new LinkedHashSet<>();
        Matcher m = IBAN.matcher(text.replaceAll("\\h", " "));
        for (int from = 0; m.find(from); from = m.start() + 4) {
            StringBuilder iban = new StringBuilder();
            Set<String> valid = new LinkedHashSet<>();
            for (String word : m.group().split(" ")) {
                iban.append(word);
                if (PaymentCode.isIban(iban.toString()))
                    valid.add(iban.toString());
            }
            if (valid.size() == 1)
                found.addAll(valid);
        }
        return found;
    }
}
