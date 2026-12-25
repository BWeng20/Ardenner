package com.bw.ardenner.invoice;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;

/**
 * The XML based editing of {@link InvoiceData}: data without a field is kept, sums are recalculated.
 */
class InvoiceDataXmlTest {

    private static final String ALLOWANCE = "<ram:SpecifiedTradeAllowanceCharge><ram:ChargeIndicator><udt:Indicator>false</udt:Indicator>"
            + "</ram:ChargeIndicator><ram:ActualAmount>10.00</ram:ActualAmount><ram:Reason>Loyalty discount</ram:Reason>"
            + "<ram:CategoryTradeTax><ram:TypeCode>VAT</ram:TypeCode><ram:CategoryCode>S</ram:CategoryCode>"
            + "<ram:RateApplicablePercent>19.00</ram:RateApplicablePercent></ram:CategoryTradeTax></ram:SpecifiedTradeAllowanceCharge>\n";

    private static final String SHIP_TO = "<ram:ShipToTradeParty><ram:Name>Lager Nordstadt</ram:Name><ram:PostalTradeAddress>"
            + "<ram:PostcodeCode>11111</ram:PostcodeCode><ram:CityName>Nordstadt</ram:CityName><ram:CountryID>DE</ram:CountryID>"
            + "</ram:PostalTradeAddress></ram:ShipToTradeParty>";

    /**
     * A valid invoice (random, made-up data) with a delivery address, an item note and a document allowance.
     * The sums in the XML don't include the allowance yet.
     */
    private static byte[] invoiceWithHiddenData(long seed) {
        String xml = new InvoiceXmlGenerator(seed).create()
                .replace("<ram:SpecifiedTradePaymentTerms>", ALLOWANCE + "<ram:SpecifiedTradePaymentTerms>")
                .replace("<ram:ApplicableHeaderTradeDelivery>", "<ram:ApplicableHeaderTradeDelivery>" + SHIP_TO)
                .replaceFirst("</ram:LineID></ram:AssociatedDocumentLineDocument>",
                        "</ram:LineID><ram:IncludedNote><ram:Content>Delivered in two parts</ram:Content></ram:IncludedNote>"
                                + "</ram:AssociatedDocumentLineDocument>");
        return xml.getBytes(StandardCharsets.UTF_8);
    }

    private static String fieldsAsText(InvoiceData d) {
        return d.xmlFields().stream().map(f -> f.path() + "=" + f.value() + " " + f.attributes())
                .collect(Collectors.joining("\n"));
    }

    @Test
    void hiddenDataIsKept() throws Exception {
        for (long seed = 1; seed <= 5; ++seed) {
            InvoiceData d = InvoiceData.fromXml(invoiceWithHiddenData(seed));
            d.number = "EDITED-" + seed;
            d.lines.get(0).quantity = d.lines.get(0).quantity.add(BigDecimal.ONE);
            d.seller.city = "Neustadt";
            byte[] xml = d.toXml();
            String s = new String(xml, StandardCharsets.UTF_8);
            Assertions.assertTrue(s.contains("Lager Nordstadt"), "delivery address is kept");
            Assertions.assertTrue(s.contains("Delivered in two parts"), "item note is kept");
            Assertions.assertTrue(s.contains("Loyalty discount"), "allowance is kept");
            Assertions.assertTrue(s.contains("Neustadt") && s.contains("EDITED-" + seed));

            // The sums include the allowance.
            BigDecimal lineSum = d.lines.stream().map(InvoiceData.Line::total).reduce(BigDecimal.ZERO, BigDecimal::add);
            Assertions.assertEquals(lineSum.subtract(new BigDecimal("10.00")), d.totals().net(), "seed " + seed);

            // Valid PDF/A-3 + EN 16931 (checks the sums and the order of the elements).
            final byte[] result = xml;
            Assertions.assertDoesNotThrow(() -> EInvoice.attachXmlStrict(EInvoiceTest.plainPdf(1), result), "seed " + seed);
        }
    }

    @Test
    void unchangedInvoiceKeepsAllValues() throws Exception {
        byte[] original = new InvoiceXmlGenerator(42).create().getBytes(StandardCharsets.UTF_8);
        InvoiceData a = InvoiceData.fromXml(original);
        String before = fieldsAsText(a);
        InvoiceData b = InvoiceData.fromXml(a.toXml());
        Assertions.assertEquals(before, fieldsAsText(b));
    }

    @Test
    void switchToMinimumRemovesWhatTheProfileHasNot()  {
        InvoiceData d = InvoiceDataTest.sample();
        d.note = "A note";
        d.seller.bic = "COBADEFFXXX";
        d.profile = "urn:factur-x.eu:1p0:minimum";
        Assertions.assertFalse(d.supports(InvoiceData.Field.SELLER_ADDRESS));
        Assertions.assertEquals(List.of(), d.check());
        byte[] xml = d.toXml();
        String s = new String(xml, StandardCharsets.UTF_8);
        for (String gone : List.of("LineOne", "CityName", "DefinedTradeContact", "IBANID", "BICID", "A note",
                "DueDateDateTime", "OccurrenceDateTime", "URIUniversalCommunication", "ApplicableTradeTax"))
            Assertions.assertFalse(s.contains(gone), gone + " is removed:\n" + s);
        Assertions.assertTrue(s.contains("<ram:CountryID>DE</ram:CountryID>"), "the seller keeps the country");
        Assertions.assertDoesNotThrow(() -> EInvoice.attachXmlStrict(EInvoiceTest.plainPdf(1), xml));

        // The values are only hidden: back to EN 16931, they are written again.
        d.profile = InvoiceData.PROFILE_EN16931;
        String back = new String(d.toXml(), StandardCharsets.UTF_8);
        Assertions.assertTrue(back.contains("CityName") && back.contains("A note") && back.contains("BICID"), back);
        Assertions.assertDoesNotThrow(() -> EInvoice.attachXmlStrict(EInvoiceTest.plainPdf(1), back.getBytes(StandardCharsets.UTF_8)));
    }

    /**
     * The templates of the seller fill the texts that are empty, in the XML and in the payment code.
     */
    @Test
    void templates_fillEmptyTexts() throws Exception {
        InvoiceData d = InvoiceDataTest.sample();
        d.paymentTerms = null;
        d.buyer.customerId = "KD-12";
        d.periodStart = LocalDate.of(2024, 9, 1);
        d.periodEnd = LocalDate.of(2024, 9, 30);
        d.seller.referenceTemplate = "Rechnung {number}[, Kunde {buyer.customerId}] {period}";
        d.seller.termsTemplate = "Zahlbar bis {dueDate:dd.MM.yyyy}: {due}";
        d.seller.noteTemplate = "Leistungen {period:MM/yyyy}";
        byte[] xml = d.toXml();
        InvoiceData r = InvoiceData.fromXml(xml);
        // No dash and dates that don't depend on a language: it is for the bank.
        String reference = "Rechnung T-2024-17, Kunde KD-12 2024-09-01 - 2024-09-30";
        Assertions.assertEquals(reference, r.paymentReference);
        // The amount due is the new one, although the sums were never calculated before.
        Assertions.assertEquals("Zahlbar bis 15.10.2024: 931.15 EUR", r.paymentTerms);
        Assertions.assertEquals("Leistungen 09/2024", r.note);
        Assertions.assertEquals(reference, PaymentCode.of(d).code().text());
        Assertions.assertEquals(reference, PaymentCode.of(r).code().text());
        Assertions.assertDoesNotThrow(() -> EInvoice.attachXmlStrict(EInvoiceTest.plainPdf(1), xml));

        // They follow the invoice, the fields stay empty.
        Assertions.assertNull(d.paymentReference);
        d.number = "T-2024-18";
        d.buyer.customerId = null;
        d.lines.remove(1);
        r = InvoiceData.fromXml(d.toXml());
        Assertions.assertEquals("Rechnung T-2024-18 2024-09-01 - 2024-09-30", r.paymentReference);
        Assertions.assertEquals("Zahlbar bis 15.10.2024: 904.40 EUR", r.paymentTerms);

        // A text of the invoice wins, and is no template.
        d.paymentReference = "{number} [x]";
        d.note = "Own note";
        r = InvoiceData.fromXml(d.toXml());
        Assertions.assertEquals("{number} [x]", r.paymentReference);
        Assertions.assertEquals("Own note", r.note);
        Assertions.assertEquals("{number} [x]", d.remittance());

        // A profile without these texts.
        d = InvoiceDataTest.sample();
        d.seller.referenceTemplate = "Rechnung {number}";
        d.profile = InvoiceData.PROFILE_MINIMUM;
        Assertions.assertEquals("T-2024-17", d.remittance());
        Assertions.assertFalse(new String(d.toXml(), StandardCharsets.UTF_8).contains("PaymentReference"));

        // Values changed in the XML directly: the reference stays a template and follows the new number. A reference
        // changed there is taken as it is.
        d = InvoiceDataTest.sample();
        d.seller.referenceTemplate = "Rechnung {number}";
        d.totals();
        xmlField(d, "ExchangedDocument/ID").setValue("NEU-1");
        d.readFromChangedDocument();
        Assertions.assertNull(d.paymentReference);
        Assertions.assertEquals("Rechnung NEU-1", d.remittance());
        d.totals();
        xmlField(d, "SupplyChainTradeTransaction/ApplicableHeaderTradeSettlement/PaymentReference").setValue("Eigene");
        d.readFromChangedDocument();
        Assertions.assertEquals("Eigene", d.paymentReference);
    }

    private static InvoiceData.XmlField xmlField(InvoiceData d, String path) {
        return d.xmlFields().stream().filter(f -> f.path().equals(path)).findFirst().orElseThrow();
    }
}
