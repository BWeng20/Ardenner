package com.bw.ardenner.invoice;

import com.bw.ardenner.I18n;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The content of a QR code for a SEPA credit transfer ("GiroCode"), as defined by the guideline EPC069-12 version 3.1
 * (19 March 2024) of the European Payments Council. Banking apps fill a transfer with it. Text fields are empty if
 * they are not set, never null.
 *
 * @param version     "001" or "002" (the version of the content, not of the guideline). "001" needs a BIC.
 * @param bic         The BIC of the bank of the beneficiary (AT-C002).
 * @param name        The name of the beneficiary (AT-E001).
 * @param iban        The IBAN of the beneficiary without blanks (AT-C001).
 * @param amount      The amount in euro (AT-T002), null if the payer enters it.
 * @param purpose     The purpose code, up to 4 characters (AT-T007).
 * @param reference   The structured creditor reference (AT-T009). There is either a reference or a text.
 * @param text        The unstructured remittance information (AT-T009).
 * @param information A hint of the beneficiary for the payer, not part of the transfer.
 */
public record PaymentCode(String version, String bic, String name, String iban, BigDecimal amount, String purpose,
                          String reference, String text, String information) {

    private static final int MAX_NAME = 70;
    private static final int MAX_TEXT = 140;
    private static final int MAX_REFERENCE = 35;
    private static final int MAX_PURPOSE = 4;
    private static final int MAX_INFORMATION = 70;
    /**
     * More doesn't fit the biggest allowed QR code (version 13 with level M).
     */
    private static final int MAX_BYTES = 331;

    private static final BigDecimal MIN_AMOUNT = new BigDecimal("0.01");
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("999999999.99");

    /**
     * The character sets by their number in the code, beginning with 1.
     */
    private static final List<String> CHARSETS = List.of("UTF-8", "ISO-8859-1", "ISO-8859-2", "ISO-8859-4",
            "ISO-8859-5", "ISO-8859-7", "ISO-8859-10", "ISO-8859-15");

    /**
     * The countries of the European Economic Area: an IBAN of another one needs a BIC.
     */
    private static final Set<String> EEA = Set.of("AT", "BE", "BG", "CY", "CZ", "DE", "DK", "EE", "ES", "FI", "FR",
            "GR", "HR", "HU", "IE", "IS", "IT", "LI", "LT", "LU", "LV", "MT", "NL", "NO", "PL", "PT", "RO", "SE", "SI",
            "SK");

    /**
     * The document types (UNTDID 1001) of credit notes: the seller pays.
     */
    private static final Set<String> CREDIT_NOTES = Set.of("81", "83", "261", "262", "296", "308", "381", "396", "420",
            "458", "532");

    /**
     * The payment means (UNTDID 4461) the buyer can use a transfer for: not defined, credit transfer, debit transfer (see
     * {@link #DEBIT_TRANSFER}), payment to a bank account, SEPA credit transfer, agreed by the parties. Not e.g. a direct
     * debit or a card.
     */
    private static final Set<String> TRANSFERS = Set.of("1", "30", "31", "42", "58", "ZZZ");
    /**
     * Its name leaves open who starts the payment. Invoices also use it for a transfer by the buyer.
     */
    private static final String DEBIT_TRANSFER = "31";

    /**
     * The payment code of an invoice.
     *
     * @param code   The code, null if the invoice can't have one.
     * @param reason Why not, null if there is a code.
     * @param error  True if the invoice should have a code, but a value is too long. False if a transfer makes no
     *               sense or its data is not complete.
     */
    public record Result(PaymentCode code, String reason, boolean error) {
    }

    /**
     * How a code and the XML of an invoice fit together.
     *
     * @param equal     The names of the values that are the same.
     * @param different A message for each value that differs.
     * @param missing   The names of the values that can't be compared, because one side doesn't have them.
     */
    public record Comparison(List<String> equal, List<String> different, List<String> missing) {
    }

    // ---------------------------------------------------------------------------------------------- create

    /**
     * The code to pay an invoice: its amount due to the account of the seller. The remittance information is
     * {@link InvoiceData#remittance()}, as structured reference if it is a valid creditor reference ("RF...").
     */
    public static Result of(InvoiceData d) {
        // Brings the XML up to date, too.
        return of(d, d.totals().due());
    }

    /**
     * The code to pay an invoice as {@link #of(InvoiceData)}, but with the given amount; nothing is calculated. For a
     * received invoice: its amount due as it is in the XML ({@link InvoiceData#xmlDue()}).
     *
     * @param due The amount to pay, null if unknown.
     */
    public static Result of(InvoiceData d, BigDecimal due) {
        if (!d.supports(InvoiceData.Field.BANK_ACCOUNT))
            return none("paymentCode.none.profile");
        if (d.documentCode != null && CREDIT_NOTES.contains(d.documentCode.trim()))
            return none("paymentCode.none.creditNote");
        // E.g. paid in advance.
        if (due != null && due.signum() <= 0)
            return none("paymentCode.none.nothing");
        if (!"EUR".equalsIgnoreCase(clean(d.currency)))
            return none("paymentCode.none.currency", clean(d.currency));
        String means = d.paymentMeansCode();
        if (means != null && !TRANSFERS.contains(means) || DEBIT_TRANSFER.equals(means) && d.hasDirectDebit())
            return none("paymentCode.none.means", means);
        boolean details = d.supports(InvoiceData.Field.ACCOUNT_DETAILS);
        String holder = details ? clean(d.seller.accountHolder) : "";
        String remittance = clean(d.remittance());
        boolean structured = isCreditorReference(remittance);
        PaymentCode code = new PaymentCode("002", details ? compact(d.seller.bic) : "",
                holder.isEmpty() ? clean(d.seller.fullName()) : holder, compact(d.seller.iban),
                due == null ? null : due.setScale(2, RoundingMode.HALF_UP), "",
                structured ? compact(remittance) : "", structured ? "" : remittance, "");
        if (code.amount == null)
            return none("paymentCode.amount", "-");
        String tooLong = code.tooLong();
        if (tooLong != null)
            return new Result(null, tooLong, true);
        int bytes = code.payload().getBytes(StandardCharsets.UTF_8).length;
        if (bytes > MAX_BYTES)
            return new Result(null, I18n.t("paymentCode.tooManyBytes", bytes, MAX_BYTES), true);
        String problem = code.problem();
        return problem != null ? new Result(null, problem, false) : new Result(code, null, false);
    }

    private static Result none(String key, Object... args) {
        return new Result(null, I18n.t(key, args), false);
    }

    /**
     * The text of the QR code. Empty values before the last one stay as empty lines, there is nothing after the last
     * one.
     */
    public String payload() {
        List<String> lines = new ArrayList<>(List.of("BCD", version, "1", "SCT", bic, name, iban,
                amount == null ? "" : "EUR" + amount.toPlainString(), purpose, reference, text, information));
        while (lines.get(lines.size() - 1).isEmpty())
            lines.remove(lines.size() - 1);
        return String.join("\n", lines);
    }

    // ---------------------------------------------------------------------------------------------- read

    /**
     * True if the text of a QR code starts as a payment code. It may be broken nevertheless, see {@link #parse}.
     */
    public static boolean isPaymentCode(String text) {
        return text.startsWith("BCD\n") || text.startsWith("BCD\r\n");
    }

    /**
     * The character set a payment code is written in.
     *
     * @return Null if it is no payment code, or the character set is unknown (also to Java).
     */
    public static Charset charset(String text) {
        if (!isPaymentCode(text))
            return null;
        String[] lines = text.split("\r?\n", -1);
        if (lines.length < 3 || !lines[2].matches("[1-8]"))
            return null;
        String name = CHARSETS.get(Integer.parseInt(lines[2]) - 1);
        return Charset.isSupported(name) ? Charset.forName(name) : null;
    }

    /**
     * Reads the text of a payment code. Its values may still be wrong, see {@link #problem()}.
     *
     * @throws IllegalArgumentException If it doesn't have the form of a payment code, with a readable message.
     */
    public static PaymentCode parse(String text) {
        String[] lines = text.split("\r?\n", -1);
        if (!isPaymentCode(text) || lines.length < 7 || lines.length > 12)
            throw new IllegalArgumentException(I18n.t("paymentCode.broken.form"));
        if (!lines[1].equals("001") && !lines[1].equals("002"))
            throw new IllegalArgumentException(I18n.t("paymentCode.broken.version", lines[1]));
        if (!lines[2].matches("[1-8]"))
            throw new IllegalArgumentException(I18n.t("paymentCode.broken.charset", lines[2]));
        if (!lines[3].equals("SCT"))
            throw new IllegalArgumentException(I18n.t("paymentCode.broken.form"));
        String[] v = new String[12];
        for (int i = 0; i < v.length; ++i)
            v[i] = i < lines.length ? lines[i].trim() : "";
        BigDecimal amount = null;
        if (!v[7].isEmpty()) {
            if (!v[7].matches("EUR[0-9]{1,12}(\\.[0-9]{1,2})?"))
                throw new IllegalArgumentException(I18n.t("paymentCode.amount", v[7]));
            amount = new BigDecimal(v[7].substring(3));
        }
        return new PaymentCode(v[1], compact(v[4]), v[5], compact(v[6]), amount, v[8], v[9], v[10], v[11]);
    }

    // ---------------------------------------------------------------------------------------------- check

    /**
     * What is wrong with the values according to the guideline.
     *
     * @return A readable message, null if everything is right.
     */
    public String problem() {
        if (iban.isEmpty())
            return I18n.t("paymentCode.noIban");
        if (!isIban(iban))
            return I18n.t("paymentCode.iban", iban);
        if (name.isEmpty())
            return I18n.t("paymentCode.noName");
        if (bic.isEmpty() && (version.equals("001") || !EEA.contains(iban.substring(0, 2))))
            return I18n.t("paymentCode.noBic");
        if (!bic.isEmpty() && !isBic(bic))
            return I18n.t("paymentCode.bic", bic);
        if (amount != null && (amount.compareTo(MIN_AMOUNT) < 0 || amount.compareTo(MAX_AMOUNT) > 0))
            return I18n.t("paymentCode.amount", amount.toPlainString());
        if (!reference.isEmpty() && !text.isEmpty())
            return I18n.t("paymentCode.twoReferences");
        return tooLong();
    }

    /**
     * @return A readable message if a value is too long, null otherwise.
     */
    private String tooLong() {
        if (length(name) > MAX_NAME)
            return I18n.t("paymentCode.tooLong", I18n.t("paymentCode.name"), length(name), MAX_NAME);
        if (length(text) > MAX_TEXT)
            return I18n.t("paymentCode.tooLong", I18n.t("paymentCode.text"), length(text), MAX_TEXT);
        if (length(reference) > MAX_REFERENCE)
            return I18n.t("paymentCode.tooLong", I18n.t("paymentCode.reference"), length(reference), MAX_REFERENCE);
        if (length(purpose) > MAX_PURPOSE)
            return I18n.t("paymentCode.tooLong", I18n.t("paymentCode.purpose"), length(purpose), MAX_PURPOSE);
        if (length(information) > MAX_INFORMATION)
            return I18n.t("paymentCode.tooLong", I18n.t("paymentCode.information"), length(information),
                    MAX_INFORMATION);
        return null;
    }

    /**
     * Compares the code with the XML of an invoice as it is, nothing is calculated. Only the values that decide where
     * the money goes to and how much it is, and the remittance information if the XML has one.
     */
    public Comparison compare(InvoiceData d) {
        Comparison c = new Comparison(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        List<String> ibans = d.xmlIbans();
        // An invoice may offer several accounts.
        compare(c, "IBAN", iban, ibans.contains(iban) ? iban : String.join(", ", ibans));
        BigDecimal due = d.xmlDue();
        String currency = clean(d.currency).toUpperCase(Locale.ROOT);
        compare(c, I18n.t("paymentCode.amountName"), amount == null ? "" : money(amount, "EUR"),
                due == null || currency.isEmpty() ? "" : money(due, currency));
        // Also a payment code of another program may store the reference as text, and with blanks.
        String expected = clean(d.paymentReference);
        String own = reference.isEmpty() ? text : reference;
        if (!expected.isEmpty()) {
            boolean same = isCreditorReference(expected) ? compact(own).equals(compact(expected))
                    : clean(own).equals(expected);
            compare(c, I18n.t("paymentCode.text"), own, same ? own : expected);
        }
        return c;
    }

    private static void compare(Comparison c, String what, String code, String xml) {
        if (code.isEmpty() || xml.isEmpty())
            c.missing.add(what);
        else if (code.equals(xml))
            c.equal.add(what);
        else
            c.different.add(I18n.t("paymentCode.differs", what, code, xml));
    }

    private static String money(BigDecimal amount, String currency) {
        BigDecimal v = amount.stripTrailingZeros();
        return v.setScale(Math.max(2, v.scale()), RoundingMode.UNNECESSARY).toPlainString() + " " + currency;
    }

    /**
     * The text on one line: a line break would start the next value of the code.
     */
    private static String clean(String s) {
        return s == null ? "" : s.replaceAll("[\\s\\p{Cntrl}]+", " ").trim();
    }

    /**
     * Without blanks, in upper case.
     */
    private static String compact(String s) {
        return clean(s).replace(" ", "").toUpperCase(Locale.ROOT);
    }

    private static int length(String s) {
        return s.codePointCount(0, s.length());
    }

    /**
     * Checks the form and the check digits of an IBAN without blanks. The length depends on the country and is not
     * checked.
     */
    public static boolean isIban(String iban) {
        return iban.matches("[A-Z]{2}[0-9]{2}[A-Z0-9]{11,30}") && hasCheckDigits(iban);
    }

    /**
     * Checks the form of a BIC without blanks.
     */
    static boolean isBic(String bic) {
        return bic.matches("[A-Z0-9]{4}[A-Z]{2}[A-Z0-9]{2}([A-Z0-9]{3})?");
    }

    /**
     * Checks if a text is a creditor reference (ISO 11649) with the right check digits, e.g. "RF18 5390 0754 7034".
     */
    static boolean isCreditorReference(String text) {
        String r = compact(text);
        return r.matches("RF[0-9]{2}[A-Z0-9]{1,21}") && hasCheckDigits(r);
    }

    /**
     * The check digits of an IBAN and of a creditor reference (ISO 7064, modulo 97-10): the first four characters go
     * to the end, letters become numbers from 10 to 35, then the remainder must be 1.
     */
    private static boolean hasCheckDigits(String s) {
        StringBuilder digits = new StringBuilder();
        for (char c : (s.substring(4) + s.substring(0, 4)).toCharArray())
            digits.append(Character.digit(c, 36));
        return new BigInteger(digits.toString()).mod(BigInteger.valueOf(97)).intValue() == 1;
    }
}
