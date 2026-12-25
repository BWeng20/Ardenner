package com.bw.ardenner;

import com.bw.ardenner.invoice.EInvoiceTest;
import com.bw.ardenner.invoice.EInvoice;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

class DocumentInformationTest {

    private static final DocumentInformation.Values VALUES = new DocumentInformation.Values(
            "My Title", "Some Author", "The Subject", "a, b", "Creator App", "Producer App");

    private static byte[] save(PDDocument doc) throws IOException {
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        doc.save(os);
        return os.toByteArray();
    }

    /**
     * The bug: writing the document information removed the XMP metadata, saved e-invoices were invalid.
     */
    @Test
    void invoiceStaysValid() throws Exception {
        byte[] pdf = EInvoiceTest.invoicePdf(1);
        Assertions.assertTrue(EInvoice.validate(pdf, "before").valid(), "test needs a valid invoice");

        byte[] result;
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            DocumentInformation.apply(doc, VALUES);
            result = save(doc);
        }
        try (PDDocument doc = Loader.loadPDF(result)) {
            Assertions.assertNotNull(doc.getDocumentCatalog().getMetadata(), "XMP metadata must be kept");
            Assertions.assertTrue(EInvoice.hasInvoiceMetadata(doc));
        }
        EInvoice.Validation v = EInvoice.validate(result, "after");
        Assertions.assertTrue(v.valid(), String.join("\n", v.messages()));
    }
}
