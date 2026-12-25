package com.bw.ardenner.invoice;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Grouping the files of the invoice folder. The files don't exist, only their names count. All data is made up.
 */
class InvoiceFilesTest {

    private static final Path FOLDER = Path.of("Lumi Handel", "invoices");

    private static Path file(String name) {
        return FOLDER.resolve(name);
    }

    private static InvoiceEntry invoice(Path file, String number, String gross) {
        return new InvoiceEntry(file, number, "380", null, LocalDate.of(2026, 3, 1), null, "Lumi Handel GmbH",
                "Rako Bau", null, new BigDecimal("10"), new BigDecimal("1.90"), new BigDecimal(gross), null, "EUR", null);
    }

    @Test
    void pdfAndXmlAreOneInvoice() {
        Path pdf = file("2026/RE-1.pdf"), xml = file("2026/RE-1.xml"), other = file("2026/RE-2.pdf");
        Map<Path, InvoiceEntry> read = new LinkedHashMap<>();
        read.put(pdf, invoice(pdf, "RE-1", "11.90"));
        read.put(xml, invoice(xml, "RE-1", "11.90"));
        read.put(other, invoice(other, "RE-2", "5"));
        List<InvoiceFiles> invoices = InvoiceFiles.group(FOLDER, read, true);
        Assertions.assertEquals(2, invoices.size());
        InvoiceFiles first = invoices.get(0);
        Assertions.assertEquals(List.of(xml, pdf), first.files(), "the XML first: the data comes from it");
        Assertions.assertEquals(xml, first.data().file());
        Assertions.assertEquals(Set.of(pdf, xml), first.withData());
        Assertions.assertTrue(first.data().isReadable());
    }

    /**
     * What was sent with an XRechnung stays with it when it is imported, also if another supplier has the same number.
     */
    @Test
    void attachmentsStayWithTheirInvoice() {
        Path xml = file("mail/xrechnung.xml"), pdf = file("mail/xrechnung.pdf");
        Path note = file("mail/RE-1 Lieferschein.pdf"), photo = file("mail/RE-1/Foto.jpg");
        Map<Path, InvoiceEntry> read = new LinkedHashMap<>();
        for (Path f : List.of(note, photo, pdf, file("mail/RE-10.pdf")))
            read.put(f, null);
        read.put(xml, invoice(xml, "RE-1", "11.90"));
        InvoiceFiles received = InvoiceFiles.group(FOLDER, read, false).get(0);
        Assertions.assertEquals(List.of(xml, pdf, note, photo), received.files(), "the PDF before the attachments");
        Assertions.assertEquals(pdf, received.document());
        read.remove(pdf);
        Assertions.assertEquals(xml, InvoiceFiles.group(FOLDER, read, false).get(0).document(), "no attachment");

        Path copy = file("2026/Lumi Handel GmbH RE-1.xml"), other = file("2026/Andere AG RE-1.xml");
        Map<Path, InvoiceEntry> stored = new LinkedHashMap<>();
        stored.put(other, new InvoiceEntry(other, "RE-1", "380", null, LocalDate.of(2026, 3, 1), null, "Andere AG",
                "Rako Bau", null, null, null, new BigDecimal("7"), null, "EUR", null));
        stored.put(copy, invoice(copy, "RE-1", "11.90"));
        for (Path f : List.of(note, photo, pdf))
            stored.put(copy.resolveSibling(received.nameBeside(f, copy)), null);
        List<InvoiceFiles> invoices = InvoiceFiles.group(FOLDER, stored, true);
        Assertions.assertEquals(2, invoices.size());
        Assertions.assertEquals(List.of("Lumi Handel GmbH RE-1.xml", "Lumi Handel GmbH RE-1.pdf",
                        "Lumi Handel GmbH RE-1 Foto.jpg", "Lumi Handel GmbH RE-1 Lieferschein.pdf"),
                invoices.get(1).files().stream().map(f -> f.getFileName().toString()).toList());
    }

    @Test
    void differentDataIsAnError() {
        Path pdf = file("2026/RE-1.pdf"), xml = file("2026/RE-1.xml");
        Map<Path, InvoiceEntry> read = new LinkedHashMap<>();
        read.put(pdf, invoice(pdf, "RE-1", "11.90"));
        read.put(xml, invoice(xml, "RE-1", "11.9"));
        Assertions.assertTrue(InvoiceFiles.group(FOLDER, read, true).get(0).data().isReadable(),
                "same amount, other scale");
        read.put(xml, invoice(xml, "RE-1", "12.90"));
        InvoiceFiles invoice = InvoiceFiles.group(FOLDER, read, true).get(0);
        Assertions.assertFalse(invoice.data().isReadable());
        Assertions.assertEquals("RE-1", invoice.data().number(), "the number stays, to find the invoice");
        Assertions.assertNull(invoice.data().gross(), "no amount: it isn't added up");
        Assertions.assertEquals(List.of(xml, pdf), invoice.files());
    }
}
