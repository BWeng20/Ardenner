package com.bw.ardenner.invoice;


import com.bw.ardenner.Log;
import com.bw.ardenner.template.SvgImport;
import com.bw.ardenner.template.model.LayoutImage;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

/**
 * A made-up invoice for the preview of the layout editor: every field has a value, so the user sees every region
 * filled. No real names or numbers. The check digits of the IBAN are right, otherwise there would be no payment code,
 * but there is no bank with the number 00000000.
 */
public final class SampleInvoice {

    /**
     * The made-up logo and signature by resource, converted once.
     */
    private static final Map<String, LayoutImage> PICTURES = new HashMap<>();

    private SampleInvoice() {
    }

    /**
     * A made-up picture of the resources (an SVG), as the layout stores it. Null if it can't be made (logged).
     */
    static synchronized LayoutImage picture(String resource) {
        if (PICTURES.containsKey(resource))
            return PICTURES.get(resource);
        LayoutImage image = null;
        try (InputStream in = SampleInvoice.class.getResourceAsStream(resource)) {
            if (in != null) {
                SvgImport svg = SvgImport.read(in.readAllBytes());
                image = svg.convert(svg.svgArea() != null ? svg.svgArea() : svg.content()).image();
            }
        } catch (IOException | RuntimeException e) {
            Log.error("Sample picture %s: %s", resource, e.getMessage());
        }
        PICTURES.put(resource, image);
        return image;
    }

    /**
     * @param items The number of items: a few show the first page with everything, many give following pages.
     */
    public static InvoiceData create(int items) {
        InvoiceData d = new InvoiceData();
        d.number = "RE-2026-0042";
        d.issueDate = LocalDate.of(2026, 3, 2);
        d.deliveryDate = LocalDate.of(2026, 2, 27);
        d.periodStart = LocalDate.of(2026, 2, 1);
        d.periodEnd = LocalDate.of(2026, 2, 28);
        d.dueDate = LocalDate.of(2026, 3, 16);
        d.buyerReference = "991-12345-67";
        d.note = "Leistungen gemäß Angebot vom 15.01.2026.";
        d.paymentTerms = "Zahlbar innerhalb von 14 Tagen ohne Abzug.";
        d.vatExemptionReason = "Beispiel für einen Befreiungsgrund";
        d.seller.name = "Beispiel Handels GmbH";
        d.seller.street = "Musterweg 1";
        d.seller.zip = "12345";
        d.seller.city = "Beispielstadt";
        d.seller.state = "Beispielland";
        d.seller.country = "DE";
        d.seller.vatId = "DE000000000";
        d.seller.taxId = "000/000/00000";
        d.seller.email = "rechnung@example.com";
        d.seller.firstName = "Erika";
        d.seller.lastName = "Beispiel";
        d.seller.phone = "+49 000 000000";
        d.seller.iban = "DE36000000000000000000";
        d.seller.bic = "XXXXDEXXXXX";
        d.seller.logo = picture("/sample/logo.svg");
        d.seller.signature = picture("/sample/signature.svg");
        d.seller.accountHolder = "Beispiel Handels GmbH";
        d.buyer.name = "Kunde Muster AG";
        d.buyer.firstName = "Max";
        d.buyer.lastName = "Mustermann";
        d.buyer.formOfAddress = Party.FormOfAddress.MALE;
        d.buyer.customerId = "KD-1001";
        d.buyer.street = "Kundenstraße 7";
        d.buyer.zip = "54321";
        d.buyer.city = "Musterhausen";
        d.buyer.state = "Musterland";
        d.buyer.country = "DE";
        d.buyer.vatId = "DE111111111";
        d.buyer.taxId = "111/111/11111";
        d.buyer.email = "einkauf@example.org";
        for (int i = 1; i <= items; ++i)
            d.lines.add(new InvoiceData.Line(i == 1 ? "Beratung und Konzeption" : "Beispielposition " + i,
                    new BigDecimal(i % 3 == 0 ? "2.5" : "1"), i % 2 == 0 ? "HUR" : "C62", new BigDecimal("95.00"),
                    new BigDecimal(i % 4 == 0 ? "7" : "19")));
        return d;
    }
}
