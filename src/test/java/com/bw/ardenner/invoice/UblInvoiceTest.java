package com.bw.ardenner.invoice;

import com.bw.ardenner.I18n;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * An XRechnung in UBL is read like one in CII, and nothing of it is hidden.
 */
class UblInvoiceTest {

    private static final String LINE = "SupplyChainTradeTransaction/IncludedSupplyChainTradeLineItem/";
    private static final String UBL = """
            <Invoice xmlns="urn:oasis:names:specification:ubl:schema:xsd:Invoice-2"
                xmlns:cac="urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2"
                xmlns:cbc="urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2">
              <cbc:ID>UBL-8</cbc:ID><cbc:IssueDate>2026-03-14</cbc:IssueDate><cbc:InvoiceTypeCode>380</cbc:InvoiceTypeCode>
              <cbc:DocumentCurrencyCode>EUR</cbc:DocumentCurrencyCode>
              <cac:AccountingSupplierParty><cac:Party><cac:PartyLegalEntity>
                <cbc:RegistrationName>Muster GmbH</cbc:RegistrationName></cac:PartyLegalEntity></cac:Party></cac:AccountingSupplierParty>
              <cac:PaymentMeans><cbc:PaymentMeansCode>58</cbc:PaymentMeansCode><cac:PayeeFinancialAccount>
                <cbc:ID>DE02120300000000202051</cbc:ID></cac:PayeeFinancialAccount></cac:PaymentMeans>
              <cac:PrepaidPayment><cbc:PaidAmount currencyID="EUR">10.00</cbc:PaidAmount></cac:PrepaidPayment>
              <cac:LegalMonetaryTotal><cbc:TaxInclusiveAmount currencyID="EUR">119.00</cbc:TaxInclusiveAmount>
                <cbc:PayableAmount currencyID="EUR">129.00</cbc:PayableAmount></cac:LegalMonetaryTotal>
              <cac:InvoiceLine><cbc:ID>1</cbc:ID><cac:Item><cbc:Name>Bad</cbc:Name></cac:Item>
                <cac:SubInvoiceLine><cbc:ID>1.1</cbc:ID><cac:Item><cbc:Name>Fliesen</cbc:Name></cac:Item></cac:SubInvoiceLine>
              </cac:InvoiceLine>
            </Invoice>""";

    @Test
    void readsUbl() throws Exception {
        InvoiceData d = InvoiceData.fromXml(UBL.getBytes(StandardCharsets.UTF_8));
        assertEquals("UBL-8", d.number);
        assertEquals("Muster GmbH", d.seller.fullName());
        assertEquals(0, new BigDecimal("129.00").compareTo(d.xmlDue()));
        assertEquals("DE02120300000000202051", PaymentCode.of(d, d.xmlDue()).code().iban());
        assertThrows(EInvoice.NotConformException.class,
                () -> EInvoice.checkAttachable(UBL.getBytes(StandardCharsets.UTF_8)));
        InvoiceEntry entry = InvoiceScan.fromXml(null, UBL.getBytes(StandardCharsets.UTF_8));
        assertEquals(0, new BigDecimal("119.00").compareTo(entry.gross()));
        assertEquals(0, new BigDecimal("129.00").compareTo(entry.payable()));

        // What CII has no place for is shown, and a new invoice made of it says that it is missing there.
        assertEquals("Fliesen", value(d, LINE + "SubInvoiceLine/SpecifiedTradeProduct/Name"));
        assertEquals("10.00", value(d, "PrepaidPayment/PaidAmount"));
        assertEquals(BusinessTerms.of(LINE + "SpecifiedTradeProduct/Name"),
                BusinessTerms.of(LINE + "SubInvoiceLine[1]/SubInvoiceLine[2]/SpecifiedTradeProduct/Name"));
        String hints = String.join("\n", d.hints());
        assertTrue(hints.contains(I18n.t("invoice.lost.SubInvoiceLine")), hints);
        assertTrue(hints.contains(I18n.t("invoice.lost.PrepaidPayment")), hints);

        // "Debit transfer": the buyer pays, unless there is a mandate.
        String debit = UBL.replace(">58<", ">31<");
        assertNotNull(code(debit));
        assertNull(code(debit.replace("</cac:PaymentMeans>",
                "<cac:PaymentMandate><cbc:ID>M-1</cbc:ID></cac:PaymentMandate></cac:PaymentMeans>")));

        assertThrows(IOException.class, () -> InvoiceData.fromXml("<order/>".getBytes(StandardCharsets.UTF_8)));
    }

    private static PaymentCode code(String xml) throws Exception {
        InvoiceData d = InvoiceData.fromXml(xml.getBytes(StandardCharsets.UTF_8));
        return PaymentCode.of(d, d.xmlDue()).code();
    }

    private static String value(InvoiceData d, String path) {
        for (InvoiceData.XmlField f : d.fileFields())
            if (f.path().replaceAll("\\[\\d+]", "").equals(path))
                return f.value();
        return null;
    }
}
