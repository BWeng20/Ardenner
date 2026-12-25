package com.bw.ardenner.invoice;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;

/**
 * Reading the data of the invoice list from PDF and XML files. All invoice data is made up.
 */
class InvoiceScanTest {

    @TempDir
    Path dir;

    private static final String UBL_INVOICE = """
            <?xml version="1.0" encoding="UTF-8"?>
            <Invoice xmlns="urn:oasis:names:specification:ubl:schema:xsd:Invoice-2"
                     xmlns:cac="urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2"
                     xmlns:cbc="urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2">
              <cbc:CustomizationID>urn:cen.eu:en16931:2017#compliant#urn:xeinkauf.de:kosit:xrechnung_3.0</cbc:CustomizationID>
              <cbc:ID>UBL-7</cbc:ID>
              <cbc:IssueDate>2025-03-14</cbc:IssueDate>
              <cbc:InvoiceTypeCode>380</cbc:InvoiceTypeCode>
              <cbc:DocumentCurrencyCode>EUR</cbc:DocumentCurrencyCode>
              <cbc:TaxCurrencyCode>USD</cbc:TaxCurrencyCode>
              <cac:AccountingSupplierParty><cac:Party>
                <cac:PartyName><cbc:Name>Lumi Handel</cbc:Name></cac:PartyName>
                <cac:PartyLegalEntity><cbc:RegistrationName>Lumi Handel GmbH</cbc:RegistrationName></cac:PartyLegalEntity>
              </cac:Party></cac:AccountingSupplierParty>
              <cac:AccountingCustomerParty><cac:Party>
                <cac:PartyName><cbc:Name>Rako Bau</cbc:Name></cac:PartyName>
              </cac:Party></cac:AccountingCustomerParty>
              <cac:TaxTotal><cbc:TaxAmount currencyID="USD">8.20</cbc:TaxAmount></cac:TaxTotal>
              <cac:TaxTotal><cbc:TaxAmount currencyID="EUR">7.60</cbc:TaxAmount></cac:TaxTotal>
              <cac:LegalMonetaryTotal>
                <cbc:LineExtensionAmount currencyID="EUR">40.00</cbc:LineExtensionAmount>
                <cbc:TaxExclusiveAmount currencyID="EUR">40.00</cbc:TaxExclusiveAmount>
                <cbc:TaxInclusiveAmount currencyID="EUR">47.60</cbc:TaxInclusiveAmount>
                <cbc:PayableAmount currencyID="EUR">20.00</cbc:PayableAmount>
              </cac:LegalMonetaryTotal>
            </Invoice>
            """;

    private Path write(String name, String content) throws Exception {
        return write(name, content.getBytes(StandardCharsets.UTF_8));
    }

    private Path write(String name, byte[] content) throws Exception {
        Path file = dir.resolve(name);
        Files.createDirectories(file.getParent());
        Files.write(file, content);
        return file;
    }

    private static void assertAmounts(InvoiceEntry e, String net, String tax, String gross) {
        Assertions.assertEquals(0, new BigDecimal(net).compareTo(e.net()), "net");
        Assertions.assertEquals(0, new BigDecimal(tax).compareTo(e.tax()), "tax");
        Assertions.assertEquals(0, new BigDecimal(gross).compareTo(e.gross()), "gross");
    }

    @Test
    void hybridPdf() throws Exception {
        InvoiceEntry e = InvoiceScan.read(write("invoice.pdf", EInvoiceTest.invoicePdf(1)));
        Assertions.assertNotNull(e);
        Assertions.assertTrue(e.isReadable());
        Assertions.assertEquals("INV-2024-001", e.number());
        Assertions.assertEquals("Seller GmbH", e.seller());
        assertAmounts(e, "100", "19", "119");
    }

    @Test
    void ublInvoice() throws Exception {
        InvoiceEntry e = InvoiceScan.read(write("ubl.xml", UBL_INVOICE));
        Assertions.assertNotNull(e);
        Assertions.assertEquals("UBL-7", e.number());
        Assertions.assertEquals("380", e.documentCode());
        Assertions.assertEquals(LocalDate.of(2025, 3, 14), e.issueDate());
        Assertions.assertEquals("Lumi Handel GmbH", e.seller(), "legal name before trading name");
        Assertions.assertEquals("Rako Bau", e.buyer(), "trading name if there is no legal name");
        Assertions.assertEquals("EUR", e.currency());
        assertAmounts(e, "40", "7.60", "47.60");
    }
}
