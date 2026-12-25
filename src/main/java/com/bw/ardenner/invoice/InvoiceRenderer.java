package com.bw.ardenner.invoice;

import com.bw.ardenner.AboutInfo;
import com.bw.ardenner.BuildVersion;
import com.bw.ardenner.DocumentInformation;
import com.bw.ardenner.I18n;
import com.bw.ardenner.PdfStandardProfile;
import com.bw.ardenner.QrCodes;
import com.bw.ardenner.fonts.ImportedFont;
import com.bw.ardenner.fonts.ImportedFonts;
import com.bw.ardenner.template.DocumentContent;
import com.bw.ardenner.template.FieldFormats;
import com.bw.ardenner.template.Placement;
import com.bw.ardenner.template.Problem;
import com.bw.ardenner.template.TemplateEngine;
import com.bw.ardenner.template.model.Amount;
import com.bw.ardenner.template.model.DatePeriod;
import com.bw.ardenner.template.model.Element;
import com.bw.ardenner.template.model.FieldCatalog;
import com.bw.ardenner.template.model.Layout;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Currency;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Turns an invoice into what the engine prints ({@link DocumentContent}, the items and totals as {@link ItemsTable}
 * and {@link Sums}), formatted in the printed language, and
 * generates the e-invoice: the visible pages from the template, the XML attached, validated.<br>
 * The printed values are the values of the XML: the totals, the VAT breakdown and the line totals are read from the
 * XML after it was calculated. Fields the profile doesn't carry ({@link InvoiceData#supports}) are not printed.
 */
public final class InvoiceRenderer {

    private InvoiceRenderer() {
    }

    /**
     * Formats in the printed language.
     */
    static final class Formats {
        final Locale language;
        final String currency;
        private final NumberFormat money;
        private final NumberFormat price;
        private final NumberFormat number;

        Formats(Locale language, String currency) {
            this.language = language;
            this.currency = currency == null || currency.isBlank() ? "EUR" : currency.trim();
            NumberFormat m;
            try {
                m = NumberFormat.getCurrencyInstance(language);
                m.setCurrency(Currency.getInstance(this.currency));
            } catch (IllegalArgumentException e) {
                // Not an ISO currency Java knows: the number and the code.
                m = null;
            }
            money = m;
            if (m != null) {
                price = (NumberFormat) m.clone();
                price.setMaximumFractionDigits(4);
            } else {
                price = null;
            }
            number = NumberFormat.getNumberInstance(language);
            number.setMaximumFractionDigits(4);
        }

        String money(BigDecimal v) {
            if (v == null)
                return "";
            if (money == null)
                return plain(v, 2) + " " + currency;
            return money.format(v);
        }

        /**
         * A price: two decimals, more if the price has them (up to four).
         */
        String price(BigDecimal v) {
            if (v == null)
                return "";
            if (price == null)
                return plain(v, 4) + " " + currency;
            return price.format(v);
        }

        private String plain(BigDecimal v, int maxDecimals) {
            return FieldFormats.plain(v, maxDecimals, language);
        }

        String number(BigDecimal v) {
            return v == null ? "" : number.format(v);
        }

        String percent(BigDecimal v) {
            return v == null ? "" : I18n.t(language, "print.percent", number.format(v));
        }

        String unit(String code) {
            if (code == null || code.isBlank())
                return "";
            // The short form for the table, else the name, else the code.
            String name = I18n.t(language, "print.unit." + code.trim());
            if (name.startsWith("["))
                name = I18n.t(language, "unit." + code.trim());
            return name.startsWith("[") ? code.trim() : name;
        }
    }

    private static boolean isSet(String s) {
        return s != null && !s.isBlank();
    }

    /**
     * What the engine prints for an invoice.
     *
     * @param language The printed language.
     */
    public static DocumentContent content(InvoiceData d, Locale language) {
        InvoiceModel m = model(d, language);
        PaymentCode.Result payment = PaymentCode.of(d);
        if (payment.code() != null)
            m.paymentCode = payment.code().payload();
        DocumentContent c = DocumentContent.of(FieldCatalog.of(InvoiceDocument.ID), m, language);
        if (payment.code() != null) {
            // The payer checks the code with the remittance information: it must be readable, too.
            String reference = c.values.get("paymentReference");
            if (reference != null && !reference.equals(c.values.get("number")))
                c.notes.add(new DocumentContent.Note("paymentCode", "paymentReference", new Problem(
                        Problem.Severity.WARNING, I18n.t("template.code.reference", reference), null)));
        } else {
            // Why there is no code.
            c.notes.add(new DocumentContent.Note("paymentCode", null, new Problem(payment.error()
                    ? Problem.Severity.ERROR : Problem.Severity.WARNING,
                    I18n.t("template.code.none", payment.reason()), null)));
        }
        return c;
    }

    /**
     * The values of an invoice for a template, without the payment code. Fields the profile doesn't carry are left
     * out.
     */
    static InvoiceModel model(InvoiceData d, Locale language) {
        Formats f = new Formats(language, d.currency);
        InvoiceModel m = new InvoiceModel();
        // Brings the XML and the amounts of profiles without items (they follow a change of the profile) up to date.
        m.due = new Amount(d.totals().due(), d.currency);
        // MINIMUM is the only profile without a note.
        boolean minimum = !d.supports(InvoiceData.Field.NOTE);
        m.number = d.number;
        m.issueDate = d.issueDate;
        if (d.supports(InvoiceData.Field.DELIVERY_DATE))
            m.deliveryDate = d.deliveryDate;
        if (d.supports(InvoiceData.Field.PERIOD)) {
            m.period = new DatePeriod(d.periodStart, d.periodEnd);
            m.periodStart = d.periodStart;
            m.periodEnd = d.periodEnd;
        }
        if (d.supports(InvoiceData.Field.PAYMENT)) {
            m.dueDate = d.dueDate;
            m.paymentTerms = CashDiscount.readable(d.paymentTermsText(), language);
            m.paymentReference = d.remittance();
        }
        m.buyerReference = d.buyerReference;
        if (d.supports(InvoiceData.Field.NOTE))
            m.note = d.noteText();
        if (!minimum)
            m.vatExemptionReason = ZeroVat.printed(d.vatExemptionText(), language);

        boolean abroad = PrintedParty.abroad(d.seller, d.buyer);
        PrintedParty s = new PrintedParty(d.seller, false, abroad);
        if (!d.supports(InvoiceData.Field.SELLER_ADDRESS)) {
            s.street = null;
            s.zip = null;
            s.city = null;
            s.state = null;
        }
        if (!d.supports(InvoiceData.Field.SELLER_EMAIL))
            s.email = null;
        if (!d.supports(InvoiceData.Field.SELLER_CONTACT)) {
            // The name of the party stays.
            s.firstName = null;
            s.lastName = null;
            s.phone = null;
        }
        if (!d.supports(InvoiceData.Field.BANK_ACCOUNT))
            s.iban = null;
        if (!d.supports(InvoiceData.Field.ACCOUNT_DETAILS)) {
            s.accountHolder = null;
            s.bic = null;
        }
        // Not part of the seller of an invoice.
        s.customerId = null;
        m.seller = s;

        PrintedParty b = new PrintedParty(d.buyer, true, abroad);
        if (!d.supports(InvoiceData.Field.SELLER_CONTACT)) {
            b.firstName = null;
            b.lastName = null;
        }
        if (!d.supports(InvoiceData.Field.BUYER_DETAILS)) {
            b.customerId = null;
            b.street = null;
            b.zip = null;
            b.city = null;
            b.state = null;
            b.country = null;
            b.vatId = null;
            b.taxId = null;
            b.email = null;
        }
        // Not part of the buyer of an invoice.
        b.phone = null;
        b.iban = null;
        b.bic = null;
        b.accountHolder = null;
        m.buyer = b;

        ItemsTable table = new ItemsTable();
        m.lines = table;
        if (d.hasItems()) {
            List<BigDecimal> lineTotals = d.lineTotals();
            for (int i = 0; i < d.lines.size(); ++i) {
                InvoiceData.Line line = d.lines.get(i);
                BigDecimal total = i < lineTotals.size() && lineTotals.get(i) != null ? lineTotals.get(i) : line.total();
                table.addRow(String.valueOf(i + 1), description(line, f), f.number(line.quantity), f.unit(line.unit),
                        f.price(line.price), f.percent(line.vatPercent), f.money(total));
            }
        } else if (!minimum) {
            // BASIC WL: no items, the net amounts per rate. MINIMUM has only the totals.
            for (InvoiceData.VatAmount v : d.vatAmounts)
                table.addRow(null, I18n.t(language, "print.vatAmount", f.percent(v.vatPercent)), null, null, null,
                        f.percent(v.vatPercent), f.money(v.net));
        }
        Sums sums = new Sums();
        m.totals = sums;
        totals(sums, d, f);
        return m;
    }

    /**
     * The description of an item, with a line for each discount and charge.
     */
    private static String description(InvoiceData.Line line, Formats f) {
        StringBuilder sb = new StringBuilder(line.name == null ? "" : line.name);
        for (InvoiceData.Allowance a : line.allowances())
            sb.append('\n').append(caption(a, f)).append(": ").append(f.money(a.amount()));
        return sb.toString();
    }

    /**
     * What a discount or charge is called, e.g. "10 % Rabatt".
     */
    private static String caption(InvoiceData.Allowance a, Formats f) {
        String reason = isSet(a.reason()) ? Discount.printedReason(a.reason(), f.language)
                : I18n.t(f.language, a.charge() ? "print.charge" : "print.allowance");
        return a.percent() == null ? reason : f.percent(a.percent()) + " " + reason;
    }

    /**
     * Net, VAT per rate, gross, amount due, all from the XML. With discounts or charges on the whole invoice, the sum of
     * the items and these come first.
     */
    private static void totals(Sums c, InvoiceData d, Formats f) {
        InvoiceData.Totals t = d.totals();
        Locale l = f.language;
        // One row for the parts of the VAT rates.
        Map<String, BigDecimal> allowances = new LinkedHashMap<>();
        if (d.hasItems())
            for (InvoiceData.Allowance a : d.allowances())
                allowances.merge(caption(a, f), a.amount(), BigDecimal::add);
        if (!allowances.isEmpty()) {
            BigDecimal sum = BigDecimal.ZERO;
            for (BigDecimal v : d.lineTotals())
                if (v != null)
                    sum = sum.add(v);
            c.add(new Sums.Row(I18n.t(l, "print.totals.lines"), f.money(sum), false));
            allowances.forEach((caption, amount) -> c.add(new Sums.Row(caption, f.money(amount), false)));
        }
        c.add(new Sums.Row(I18n.t(l, "print.totals.net"), f.money(t.net()), false));
        List<InvoiceData.VatBreakdown> breakdown = d.vatBreakdown();
        if (breakdown.isEmpty()) {
            c.add(new Sums.Row(I18n.t(l, "print.totals.vat", ""), f.money(t.vat()), false));
        } else {
            for (InvoiceData.VatBreakdown v : breakdown) {
                // "Not subject to VAT" may have no rate.
                String rate = v.rate() != null ? f.percent(v.rate())
                        : "O".equals(v.category()) ? f.percent(BigDecimal.ZERO) : String.valueOf(v.category());
                c.add(new Sums.Row(I18n.t(l, "print.totals.vat", rate), f.money(v.tax()), false));
            }
        }
        boolean dueDiffers = t.due() != null && t.gross() != null && t.due().compareTo(t.gross()) != 0;
        c.add(new Sums.Row(I18n.t(l, "print.totals.gross"), f.money(t.gross()), !dueDiffers));
        if (dueDiffers)
            c.add(new Sums.Row(I18n.t(l, "print.totals.due"), f.money(t.due()), true));
    }

    // ---------------------------------------------------------------------------------------------- generate

    /**
     * The generated e-invoice.
     *
     * @param pdf        The e-invoice, null if the engine reported errors (see {@link #render}).
     * @param render     The result of the engine: problems, page count, choice needed.
     * @param validation The validation of {@link #pdf} (PDF/A-3 and EN 16931), null if there is no PDF.
     */
    public record Generated(byte[] pdf, TemplateEngine.Result render, EInvoice.Validation validation) {
        public boolean isValid() {
            return pdf != null && validation != null && validation.valid();
        }
    }

    /**
     * Generates an e-invoice with the imported fonts of the user, see
     * {@link #generate(byte[], Layout, InvoiceData, Locale, PdfStandardProfile, List)}.
     */
    public static Generated generate(byte[] template, Layout layout, InvoiceData data, Locale language,
                                     PdfStandardProfile level) throws IOException {
        return generate(template, layout, data, language, level, ImportedFonts.fonts());
    }

    /**
     * Generates an e-invoice: the visible pages from the template ({@link TemplateEngine}), the invoice XML attached
     * with the PDF/A-3 level, the document information written (title, author, creator, producer; Mustang's are
     * replaced), and the result validated. Use {@link InvoiceData#check()} and {@link InvoiceDocument#check} before.
     *
     * @param level {@link PdfStandardProfile#PDFA_3A}, {@link PdfStandardProfile#PDFA_3B} or
     *              {@link PdfStandardProfile#PDFA_3U}.
     */
    public static Generated generate(byte[] template, Layout layout, InvoiceData data, Locale language,
                                     PdfStandardProfile level, List<ImportedFont> fonts) throws IOException {
        DocumentContent content = content(data, language);
        TemplateEngine.Result render = TemplateEngine.render(template, layout, content, language, level, fonts);
        if (render.hasErrors())
            return new Generated(null, render, null);
        byte[] pdf = EInvoice.attachXml(render.pdf(), data.toXml(), level);
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            String program = AboutInfo.NAME + " " + BuildVersion.VERSION;
            DocumentInformation.apply(doc, new DocumentInformation.Values(title(data, language), data.seller.fullName(),
                    null, null, program, program));
            ByteArrayOutputStream os = new ByteArrayOutputStream(pdf.length + 4096);
            doc.save(os);
            pdf = os.toByteArray();
        }
        EInvoice.Validation validation = EInvoice.validate(pdf, isSet(data.number) ? data.number : "invoice");
        List<Problem> problems = new ArrayList<>(render.problems());
        problems.addAll(checkCodes(pdf, layout, content, render.placements()));
        problems.addAll(UnprintedValues.check(layout, content, data.needsBuyerVatId()));
        return new Generated(pdf, new TemplateEngine.Result(render.pdf(), render.pageCount(), problems,
                render.choiceNeeded(), render.placements(), render.pictures()), validation);
    }

    /**
     * Reads the pages with a payment code again, as a scanner would do: something may cover the code, or the template
     * may have a payment code of its own with other data.
     *
     * @return The warnings.
     */
    static List<Problem> checkCodes(byte[] pdf, Layout layout, DocumentContent content, List<Placement> placements)
            throws IOException {
        List<Problem> problems = new ArrayList<>();
        String expected = content.values.get("paymentCode");
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            Map<Integer, List<QrCodes.Found>> pages = new HashMap<>();
            for (Placement p : placements) {
                Element e = (p.fixed() ? layout.fields : layout.parts).get(p.index());
                if (!e.isCode(layout.fields()))
                    continue;
                boolean first = !pages.containsKey(p.page());
                if (first)
                    pages.put(p.page(), QrCodes.find(doc, p.page() - 1));
                boolean readable = false;
                for (QrCodes.Found f : pages.get(p.page())) {
                    readable |= f.text().equals(expected)
                            && p.area().contains(f.area().getCenterX(), f.area().getCenterY());
                    if (first && PaymentCode.isPaymentCode(f.text()) && !f.text().equals(expected))
                        problems.add(new Problem(Problem.Severity.WARNING,
                                I18n.t("template.code.other", p.page()), e, p.page()));
                }
                if (!readable)
                    problems.add(new Problem(Problem.Severity.WARNING,
                            I18n.t("template.code.unreadable", p.page()), e, p.page()));
            }
        }
        return problems;
    }

    /**
     * The title of the document, e.g. "Rechnung T-2024-17": the document type in the printed language and the
     * number.
     */
    static String title(InvoiceData data, Locale language) {
        String type = I18n.t(language, "print.title." + data.documentCode);
        if (type.startsWith("["))
            type = I18n.t(language, "print.title");
        return isSet(data.number) ? type + " " + data.number.trim() : type;
    }
}
