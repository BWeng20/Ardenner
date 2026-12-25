package com.bw.ardenner.invoicemanager;

import com.bw.ardenner.Errors;
import com.bw.ardenner.invoice.CashDiscount;
import com.bw.ardenner.invoice.InvoiceEntry;
import com.bw.ardenner.invoice.InvoiceFiles;
import com.bw.ardenner.invoice.InvoiceStatus;
import com.bw.ardenner.invoice.Party;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.Text;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The money that came in, from a bank statement, and which open invoice it pays. Statements are read in the CAMT format
 * of ISO 20022 (camt.052, camt.053 or camt.054, the XML the banks of the EU give) and in the SWIFT format MT940 (what
 * many banks and banking programs like Hibiscus export, with the German structure of field 86).
 */
public final class BankStatement {

    /**
     * Money that came in.
     *
     * @param date     The booking date, else the value date.
     * @param amount   The amount, positive.
     * @param currency The currency.
     * @param payer    The name of the payer, null if the statement doesn't say.
     * @param text     The remittance information, all lines in one.
     */
    public record Credit(LocalDate date, BigDecimal amount, String currency, String payer, String text) {
    }

    /**
     * A credit and the invoice it pays.
     *
     * @param invoice The invoice, null if none fits.
     * @param byNumber True if the remittance information has the number of the invoice; false if only the amount and
     *                 the payer fit.
     * @param known   True if the ledger has this payment already.
     * @param cashDiscount True if the credit is the open amount less a cash discount that is in time.
     */
    public record Match(Credit credit, InvoiceFiles invoice, boolean byNumber, boolean known, boolean cashDiscount) {
    }

    private BankStatement() {
    }

    /**
     * The credits of a statement, CAMT or MT940; debits and reversals are left out. Single transactions of a batch
     * booking in CAMT come as their own credits.
     *
     * @param unreadable Gets the text of credits that can't be read, e.g. without a date: they are left out.
     * @throws IOException If the file is neither a CAMT nor an MT940 statement.
     */
    public static List<Credit> read(byte[] data, List<String> unreadable) throws IOException {
        return isXml(data) ? readCamt(data, unreadable) : readMt940(data, unreadable);
    }

    /**
     * @return True if the first character that is not white space (after a byte order mark) is '<'.
     */
    private static boolean isXml(byte[] data) {
        int i = data.length >= 3 && (data[0] & 0xFF) == 0xEF && (data[1] & 0xFF) == 0xBB && (data[2] & 0xFF) == 0xBF ? 3 : 0;
        while (i < data.length && Character.isWhitespace(data[i]))
            i++;
        return i < data.length && data[i] == '<';
    }

    private static List<Credit> readCamt(byte[] xml, List<String> unreadable) throws IOException {
        Element root = parse(xml).getDocumentElement();
        String ns = root.getNamespaceURI();
        if (ns == null || !ns.contains("camt.05"))
            throw new IOException("No CAMT bank statement: <" + root.getNodeName() + ">");
        List<Credit> result = new ArrayList<>();
        for (Element entry : all(root, "Ntry")) {
            if (!"CRDT".equals(text(child(entry, "CdtDbtInd"))) || "true".equals(text(child(entry, "RvslInd"))))
                continue;
            LocalDate date = dateOf(child(entry, "BookgDt"));
            if (date == null)
                date = dateOf(child(entry, "ValDt"));
            List<Element> transactions = new ArrayList<>();
            for (Element details : children(entry, "NtryDtls"))
                transactions.addAll(children(details, "TxDtls"));
            if (transactions.size() <= 1) {
                Element tx = transactions.isEmpty() ? null : transactions.get(0);
                add(result, unreadable, entry, date, child(entry, "Amt"), tx);
            } else
                for (Element tx : transactions) {
                    Element amt = child(child(child(tx, "AmtDtls"), "TxAmt"), "Amt");
                    if (amt == null)
                        amt = child(tx, "Amt");
                    add(result, unreadable, tx, date, amt, tx);
                }
        }
        return result;
    }

    /**
     * The texts of a booking, one by one: many banks write their files without spaces between the elements.
     */
    private static void texts(Node node, List<String> result) {
        if (node instanceof Text t && !t.getData().isBlank())
            result.add(t.getData().strip().replaceAll("\\s+", " "));
        for (Node n = node.getFirstChild(); n != null; n = n.getNextSibling())
            texts(n, result);
    }

    /**
     * @param booking The entry or the transaction, for a credit that can't be read.
     */
    private static void add(List<Credit> result, List<String> unreadable, Element booking, LocalDate date, Element amt,
                            Element tx) {
        BigDecimal amount = amount(amt);
        if (date == null || amount == null) {
            List<String> texts = new ArrayList<>();
            texts(booking, texts);
            unreadable.add(String.join(" ", texts));
            return;
        }
        if (amount.signum() <= 0)
            return;
        String payer = null;
        StringBuilder text = new StringBuilder();
        if (tx != null) {
            Element debtor = child(child(tx, "RltdPties"), "Dbtr");
            Element name = child(debtor, "Nm");
            if (name == null)
                name = child(child(debtor, "Pty"), "Nm");
            payer = text(name);
            for (Element info : children(tx, "RmtInf"))
                for (Element u : children(info, "Ustrd"))
                    text.append(text.isEmpty() ? "" : " ").append(text(u));
            for (Element ref : all(child(tx, "RmtInf"), "Ref"))
                text.append(text.isEmpty() ? "" : " ").append(text(ref));
        }
        result.add(new Credit(date, amount, amt.getAttribute("Ccy").isBlank() ? null : amt.getAttribute("Ccy"),
                payer, text.toString().trim()));
    }

    // ---------------------------------------------------------------- MT940

    /**
     * A booking line of field 61: value date, optional booking date (MMDD), debit or credit mark (R for a reversal),
     * optional funds code (third letter of the currency), amount with decimal comma.
     */
    private static final Pattern STATEMENT_LINE = Pattern.compile("^(\\d{6})(\\d{4})?(RC|RD|C|D)([A-Z])?(\\d+,\\d*)");
    /**
     * The balance of field 60: debit or credit mark, date, currency.
     */
    private static final Pattern BALANCE = Pattern.compile("^[CD]\\d{6}([A-Z]{3})");
    /**
     * The start of a field: its tag.
     */
    private static final Pattern FIELD = Pattern.compile("^:(\\d{2}[A-Z]?):(.*)$");
    /**
     * The keywords of SEPA in the remittance information, e.g. "EREF+" for the end-to-end reference.
     */
    private static final Pattern SEPA_KEYWORD = Pattern.compile("(EREF|KREF|MREF|CRED|DEBT|COAM|OAMT|SVWZ|ABWA|ABWE)\\+");

    /**
     * Reads an MT940 statement: the bookings of field 61 with the details of field 86 after them. A file may hold
     * several statements, with or without the SWIFT header blocks.
     */
    private static List<Credit> readMt940(byte[] data, List<String> unreadable) throws IOException {
        List<String[]> fields = mt940Fields(decode(data));
        boolean bookings = false;
        for (String[] f : fields)
            bookings |= f[0].equals("61") || f[0].equals("20");
        if (!bookings)
            throw new IOException("Neither a CAMT (XML) nor an MT940 bank statement");
        List<Credit> result = new ArrayList<>();
        String currency = null;
        for (int i = 0; i < fields.size(); i++) {
            String tag = fields.get(i)[0], value = fields.get(i)[1];
            if (tag.equals("20"))
                currency = null;
            else if (tag.startsWith("60")) {
                Matcher m = BALANCE.matcher(value);
                if (m.find())
                    currency = m.group(1);
            } else if (tag.equals("61")) {
                String details = i + 1 < fields.size() && fields.get(i + 1)[0].equals("86") ? fields.get(i + 1)[1] : "";
                Matcher booking = STATEMENT_LINE.matcher(value);
                boolean known = booking.find();
                if (known && !booking.group(3).equals("C"))
                    continue;
                Credit c = known ? mt940Credit(booking, details, currency) : null;
                if (c == null)
                    unreadable.add(value + " " + details);
                else if (c.amount().signum() > 0)
                    result.add(c);
            }
        }
        return result;
    }

    /**
     * @return The fields of the statement as tag and value. A line that starts no field continues the one before: for
     * field 86 directly (banks break it after 65 characters, also inside words), else after a line break.
     */
    private static List<String[]> mt940Fields(String text) {
        List<String[]> fields = new ArrayList<>();
        String[] current = null;
        for (String line : text.split("\\r?\\n|\\r")) {
            // SWIFT header blocks before the text block 4.
            int block = line.indexOf("{4:");
            if (line.startsWith("{"))
                line = block >= 0 ? line.substring(block + 3) : "";
            if (line.startsWith("-")) {
                current = null;
                continue;
            }
            Matcher m = FIELD.matcher(line);
            if (m.matches()) {
                current = new String[]{m.group(1), m.group(2)};
                fields.add(current);
            } else if (current != null && !line.isEmpty())
                current[1] += current[0].equals("86") ? line : "\n" + line;
        }
        return fields;
    }

    /**
     * @param m The groups of {@link #STATEMENT_LINE}.
     * @return The credit of a booking, null if its date can't be read.
     */
    private static Credit mt940Credit(Matcher m, String details, String currency) {
        LocalDate date;
        try {
            LocalDate value = LocalDate.of(2000 + Integer.parseInt(m.group(1).substring(0, 2)),
                    Integer.parseInt(m.group(1).substring(2, 4)), Integer.parseInt(m.group(1).substring(4, 6)));
            date = value;
            if (m.group(2) != null) {
                // The booking date has no year: the one of the value date, or the one before or after it at the turn
                // of the year.
                int month = Integer.parseInt(m.group(2).substring(0, 2));
                int day = Integer.parseInt(m.group(2).substring(2, 4));
                int year = value.getYear();
                if (month - value.getMonthValue() > 6)
                    year--;
                else if (value.getMonthValue() - month > 6)
                    year++;
                date = LocalDate.of(year, month, day);
            }
        } catch (java.time.DateTimeException | NumberFormatException e) {
            return null;
        }
        String number = m.group(5).replace(',', '.');
        BigDecimal amount = new BigDecimal(number.endsWith(".") ? number + "0" : number);
        String payer = null;
        String text = details.trim();
        // The German structure: business code, then subfields with a separator, mostly "?": ?20 to ?29 and ?60 to
        // ?63 the remittance information, ?32 and ?33 the name of the payer.
        if (details.length() > 4 && Character.isDigit(details.charAt(0)) && Character.isDigit(details.charAt(1))
                && Character.isDigit(details.charAt(2)) && !Character.isLetterOrDigit(details.charAt(3))) {
            char separator = details.charAt(3);
            StringBuilder purpose = new StringBuilder(), name = new StringBuilder();
            for (String part : details.substring(4).split(Pattern.quote(String.valueOf(separator)))) {
                if (part.length() < 2 || !Character.isDigit(part.charAt(0)) || !Character.isDigit(part.charAt(1)))
                    continue;
                int code = Integer.parseInt(part.substring(0, 2));
                String value = part.substring(2);
                if ((code >= 20 && code <= 29) || (code >= 60 && code <= 63))
                    purpose.append(value);
                else if (code == 32 || code == 33)
                    name.append(value);
            }
            payer = name.toString().trim().isEmpty() ? null : name.toString().trim();
            text = sepaText(purpose.toString());
        }
        return new Credit(date, amount, currency, payer, text);
    }

    /**
     * @return The remittance information without the SEPA keywords: the text of "SVWZ+" (a keyword may come several
     * times, e.g. once per line), and the end-to-end reference if the payer gave one. Without keywords the text as it is.
     */
    private static String sepaText(String purpose) {
        Matcher m = SEPA_KEYWORD.matcher(purpose);
        if (!m.find())
            return purpose.trim();
        String before = purpose.substring(0, m.start()).trim();
        Map<String, StringBuilder> values = new java.util.LinkedHashMap<>();
        String keyword = m.group(1);
        int start = m.end();
        while (true) {
            boolean more = m.find();
            values.computeIfAbsent(keyword, k -> new StringBuilder())
                    .append(purpose, start, more ? m.start() : purpose.length());
            if (!more)
                break;
            keyword = m.group(1);
            start = m.end();
        }
        StringBuilder text = new StringBuilder(before);
        StringBuilder svwz = values.get("SVWZ");
        if (svwz != null)
            text.append(text.isEmpty() ? "" : " ").append(svwz.toString().trim());
        StringBuilder eref = values.get("EREF");
        if (eref != null && !eref.toString().trim().equalsIgnoreCase("NOTPROVIDED")
                && !text.toString().contains(eref.toString().trim()))
            text.append(text.isEmpty() ? "" : " / ").append(eref.toString().trim());
        return text.toString().trim();
    }

    /**
     * @return The text of the file: UTF-8 if it is valid UTF-8, else ISO-8859-1 (what MT940 files mostly use).
     */
    private static String decode(byte[] data) {
        try {
            String s = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(data)).toString();
            return s.startsWith("\uFEFF") ? s.substring(1) : s;
        } catch (CharacterCodingException e) {
            return new String(data, StandardCharsets.ISO_8859_1);
        }
    }

    // ---------------------------------------------------------------- matching

    /**
     * Finds the invoice of each credit: an invoice whose number is in the remittance information (only letters and
     * digits count, not their case: banks often drop hyphens and spaces), else the only open invoice with that open
     * amount, also less a cash discount, whose customer has the name of the payer.
     *
     * @param status What {@link Ledger#status} returned for the invoices.
     */
    public static List<Match> match(List<Credit> credits, List<InvoiceFiles> invoices,
                                    Map<Path, InvoiceStatus> status, Ledger ledger) {
        List<Match> result = new ArrayList<>();
        for (Credit c : credits) {
            String text = norm(c.text());
            InvoiceFiles found = null;
            int length = 0;
            for (InvoiceFiles i : invoices) {
                InvoiceEntry e = i.data();
                InvoiceStatus s = status.get(e.file());
                String number = norm(e.number());
                // The longest number wins: RE-1 is in RE-12, too.
                if (s != null && !number.isEmpty() && contains(text, number) && number.length() > length
                        && s.state() != InvoiceStatus.State.CREDIT_NOTE && s.state() != InvoiceStatus.State.CANCELLED) {
                    found = i;
                    length = number.length();
                }
            }
            boolean byNumber = found != null;
            if (found == null) {
                for (InvoiceFiles i : invoices) {
                    InvoiceStatus s = status.get(i.data().file());
                    if (s != null && s.state().isOpen()
                            && (s.open().compareTo(c.amount()) == 0 || isReduced(c, i.data(), s))
                            && c.payer() != null && Party.sameName(c.payer(), i.data().buyer())) {
                        if (found != null) {
                            // More than one: the user chooses.
                            found = null;
                            break;
                        }
                        found = i;
                    }
                }
            }
            result.add(new Match(c, found, byNumber,
                    found != null && isKnown(c, ledger.paymentsOf(found.data().number())),
                    found != null && isReduced(c, found.data(), status.get(found.data().file()))));
        }
        return result;
    }

    /**
     * If the credit is the open amount less a cash discount that is in time.
     */
    private static boolean isReduced(Credit credit, InvoiceEntry invoice, InvoiceStatus status) {
        for (CashDiscount d : invoice.cashDiscounts())
            if (d.isInTime(invoice.issueDate(), credit.date())
                    && status.open().subtract(d.deduction(status.open())).compareTo(credit.amount()) == 0)
                return true;
        return false;
    }

    /**
     * True if the payments of an invoice have the credit already.
     */
    public static boolean isKnown(Credit credit, List<Ledger.Payment> payments) {
        for (Ledger.Payment p : payments)
            if (p.date().equals(credit.date()) && p.amount().compareTo(credit.amount()) == 0)
                return true;
        return false;
    }

    /**
     * Only letters and digits, in lower case.
     */
    private static String norm(String s) {
        return s == null ? "" : s.replaceAll("[^\\p{L}\\p{N}]", "").toLowerCase(Locale.ROOT);
    }

    /**
     * True if the text has the number, and not as part of a longer number: RE-2026-1 isn't in RE-2026-12.
     */
    private static boolean contains(String text, String number) {
        for (int i = text.indexOf(number); i >= 0; i = text.indexOf(number, i + 1)) {
            int end = i + number.length();
            boolean digitBefore = i > 0 && Character.isDigit(number.charAt(0)) && Character.isDigit(text.charAt(i - 1));
            boolean digitAfter = end < text.length() && Character.isDigit(number.charAt(number.length() - 1))
                    && Character.isDigit(text.charAt(end));
            if (!digitBefore && !digitAfter)
                return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- XML

    /**
     * Parses the XML; a document type is refused (no entities from outside).
     */
    private static Document parse(byte[] xml) throws IOException {
        try {
            DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
            dbf.setNamespaceAware(true);
            dbf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            dbf.setExpandEntityReferences(false);
            DocumentBuilder builder = dbf.newDocumentBuilder();
            builder.setErrorHandler(new DefaultHandler());
            return builder.parse(new ByteArrayInputStream(xml));
        } catch (ParserConfigurationException | SAXException e) {
            throw new IOException("No XML: " + Errors.reason(e), e);
        }
    }

    private static Element child(Element parent, String name) {
        if (parent == null)
            return null;
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling())
            if (n instanceof Element e && name.equals(e.getLocalName()))
                return e;
        return null;
    }

    private static List<Element> children(Element parent, String name) {
        List<Element> result = new ArrayList<>();
        if (parent != null)
            for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling())
                if (n instanceof Element e && name.equals(e.getLocalName()))
                    result.add(e);
        return result;
    }

    private static List<Element> all(Element parent, String name) {
        List<Element> result = new ArrayList<>();
        if (parent != null) {
            var list = parent.getElementsByTagNameNS("*", name);
            for (int i = 0; i < list.getLength(); ++i)
                result.add((Element) list.item(i));
        }
        return result;
    }

    private static String text(Element e) {
        return e == null ? null : e.getTextContent().trim();
    }

    private static BigDecimal amount(Element e) {
        try {
            return e == null ? null : new BigDecimal(text(e));
        } catch (NumberFormatException x) {
            return null;
        }
    }

    /**
     * The date of a BookgDt or ValDt: its Dt, else its DtTm.
     */
    private static LocalDate dateOf(Element e) {
        LocalDate d = date(child(e, "Dt"));
        return d != null ? d : date(child(e, "DtTm"));
    }

    private static LocalDate date(Element e) {
        String s = text(e);
        try {
            // A date with time (DtTm) has the date first.
            return s == null || s.length() < 10 ? null : LocalDate.parse(s.substring(0, 10));
        } catch (DateTimeParseException x) {
            return null;
        }
    }
}
