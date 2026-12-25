package com.bw.ardenner.invoicemanager;

import com.bw.ardenner.invoice.EInvoiceTest;
import com.bw.ardenner.invoice.InvoiceFiles;
import com.bw.ardenner.invoice.InvoiceScan;
import com.bw.ardenner.invoice.Party;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * The cache of what was read from the invoices of a business. All data is made up.
 */
class InvoiceCacheTest {

    @TempDir
    Path dir;

    @Test
    void businessReadsChangedFilesOnly() throws Exception {
        Business m = new Business(dir);
        BusinessSettings settings = new BusinessSettings();
        settings.name = "Seller";
        Party seller = new Party();
        seller.name = "Lumi Handel GmbH";
        m.create(settings, seller);
        byte[] pdf = EInvoiceTest.invoicePdf(1);
        Path stored = m.storeInvoice(pdf, InvoiceScan.readPdf(pdf));

        List<InvoiceFiles> first = m.readInvoices();
        Path cacheFile = dir.resolve(Business.CACHE_FILE);
        Assertions.assertTrue(Files.isRegularFile(cacheFile));
        Assertions.assertTrue(Files.readString(cacheFile).contains("INV-2024-001"));
        List<InvoiceFiles> second = m.readInvoices();
        Assertions.assertEquals(first, second, "the same data from the cache, with the real path");
        Assertions.assertEquals(stored, second.get(0).data().file());

        // A file that is no PDF any more: read again, not taken from the cache.
        Files.writeString(stored, "no pdf");
        Assertions.assertFalse(m.readInvoices().get(0).data().isReadable());
    }
}
