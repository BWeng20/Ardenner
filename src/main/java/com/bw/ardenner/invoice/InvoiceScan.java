package com.bw.ardenner.invoice;

import com.bw.ardenner.Errors;
import com.bw.ardenner.FolderWatcher;
import com.bw.ardenner.I18n;
import com.bw.ardenner.Log;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import static com.bw.ardenner.invoice.CiiXml.children;
import static com.bw.ardenner.invoice.CiiXml.find;
import static com.bw.ardenner.invoice.CiiXml.text;

/**
 * Finds the e-invoices in a directory and reads the data of the invoice list ({@link InvoiceEntry}).<br>
 * Read are hybrid invoices (a PDF with the XML, e.g. ZUGFeRD) and pure XML invoices, both in the forms
 * {@link InvoiceData#fromXml} can read.
 */
public final class InvoiceScan {

    private InvoiceScan() {
    }

    /**
     * The files that can be e-invoices (*.pdf, *.xml), sorted by path.
     *
     * @param directory  The directory to search.
     * @param subfolders True to search the subfolders, too.
     * @param unreadable Receives the folders and files in it that can't be read, for the user: they are skipped.
     * @throws IOException If the directory itself can't be read.
     */
    public static List<Path> files(Path directory, boolean subfolders, List<Path> unreadable) throws IOException {
        if (!Files.isDirectory(directory))
            throw new IOException(I18n.t("file.noFolder", directory));
        Map<Path, IOException> failed = new LinkedHashMap<>();
        List<Path> files = FolderWatcher.files(directory, subfolders, true, failed);
        if (failed.containsKey(directory))
            throw failed.get(directory);
        failed.forEach((f, e) -> Log.debug("Skipped %s: %s", f, e.getMessage()));
        unreadable.addAll(failed.keySet());
        files.removeIf(f -> !isPdf(f) && !isXml(f));
        return files;
    }

    private static boolean isPdf(Path file) {
        return file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".pdf");
    }

    private static boolean isXml(Path file) {
        return file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".xml");
    }

    /**
     * Reads the invoice data of a file.
     *
     * @return The entry, with an error if the file can't be read. Null if the file is no e-invoice: a PDF without
     * invoice XML or an XML file that is no invoice.
     */
    public static InvoiceEntry read(Path file) {
        try {
            if (!isPdf(file))
                return fromXml(file, Files.readAllBytes(file));
            byte[] xml;
            try (PDDocument document = Loader.loadPDF(file.toFile())) {
                Optional<byte[]> attached = EInvoice.extractXml(document);
                if (attached.isEmpty())
                    return null;
                xml = attached.get();
            }
            InvoiceEntry entry = fromXml(file, xml);
            return entry != null ? entry : InvoiceEntry.unreadable(file, I18n.t("invoiceScan.unknownXml"));
        } catch (InvalidPasswordException e) {
            return InvoiceEntry.unreadable(file, I18n.t("invoiceScan.password"));
        } catch (Exception e) {
            // PDFBox also throws runtime exceptions for damaged files.
            Log.debug("Failed to read %s: %s", file, e.getMessage());
            return InvoiceEntry.unreadable(file, I18n.t("invoiceScan.unreadable", Errors.reason(e)));
        }
    }

    /**
     * Reads the invoice data of a PDF in memory, e.g. one that was just generated.
     *
     * @return The entry, without file. Null if the PDF has no invoice XML or an XML that is no invoice.
     * @throws IOException If the PDF or the XML can't be read.
     */
    public static InvoiceEntry readPdf(byte[] pdf) throws IOException {
        byte[] xml;
        try (PDDocument document = Loader.loadPDF(pdf)) {
            Optional<byte[]> attached = EInvoice.extractXml(document);
            if (attached.isEmpty())
                return null;
            xml = attached.get();
        }
        return fromXml(null, xml);
    }

    /**
     * Reads the invoice data from the XML.
     *
     * @return The entry or null if the XML is no invoice.
     * @throws IOException If the XML can't be parsed.
     */
    static InvoiceEntry fromXml(Path file, byte[] xml) throws IOException {
        Document document = CiiXml.parseXml(xml);
        CiiConverter converter = CiiConverter.convert(document);
        if (converter == null && !CiiXml.isInvoice(document))
            return null;
        Element root = (converter == null ? document : converter.cii).getDocumentElement();
        Element header = find(root, "ExchangedDocument");
        Element trade = find(root, "SupplyChainTradeTransaction");
        Element settlement = find(trade, "ApplicableHeaderTradeSettlement");
        Element sums = find(settlement, "SpecifiedTradeSettlementHeaderMonetarySummation");
        Element buyer = find(trade, "ApplicableHeaderTradeAgreement", "BuyerTradeParty");
        String buyerId = text(buyer, "ID");
        String documentCode = text(header, "TypeCode");
        String currency = text(settlement, "InvoiceCurrencyCode");
        boolean creditNote = documentCode != null && InvoiceEntry.CREDIT_NOTE_CODES.contains(documentCode);
        return new InvoiceEntry(file, text(header, "ID"), documentCode,
                text(settlement, "InvoiceReferencedDocument", "IssuerAssignedID"),
                date(find(header, "IssueDateTime", "DateTimeString")),
                date(find(settlement, "SpecifiedTradePaymentTerms", "DueDateDateTime", "DateTimeString")),
                text(trade, "ApplicableHeaderTradeAgreement", "SellerTradeParty", "Name"), text(buyer, "Name"),
                buyerId != null ? buyerId : text(buyer, "GlobalID"),
                signed(text(sums, "TaxBasisTotalAmount"), creditNote),
                signed(inCurrency(children(sums, "TaxTotalAmount"), currency), creditNote),
                signed(text(sums, "GrandTotalAmount"), creditNote),
                signed(text(sums, "DuePayableAmount"), creditNote), currency,
                CashDiscount.all(text(settlement, "SpecifiedTradePaymentTerms", "Description")), false, null);
    }

    private static LocalDate date(Element date) {
        return date == null ? null
                : InvoiceData.parseDate(date.getTextContent(), date.hasAttribute("format") ? date.getAttribute("format").trim() : null);
    }

    /**
     * The VAT total in the invoice currency (BT-110). A second one in the VAT accounting currency (BT-111) is ignored.
     */
    private static String inCurrency(List<Element> amounts, String currency) {
        for (Element amount : amounts) {
            if (currency != null && currency.equals(amount.getAttribute("currencyID").trim()))
                return text(amount);
        }
        return amounts.isEmpty() ? null : text(amounts.get(0));
    }

    private static BigDecimal signed(String amount, boolean creditNote) {
        BigDecimal d = InvoiceTotals.decimal(amount);
        return d != null && creditNote ? d.negate() : d;
    }
}
