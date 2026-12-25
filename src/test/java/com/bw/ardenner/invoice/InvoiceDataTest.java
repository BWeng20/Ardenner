package com.bw.ardenner.invoice;

import com.bw.ardenner.I18n;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mustangproject.ZUGFeRD.ZUGFeRDImporter;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

class InvoiceDataTest {

    /**
     * Complete invoice with made-up data.
     */
    static InvoiceData sample() {
        InvoiceData d = new InvoiceData();
        d.number = "T-2024-17";
        d.issueDate = LocalDate.of(2024, 10, 1);
        d.deliveryDate = LocalDate.of(2024, 9, 30);
        d.dueDate = LocalDate.of(2024, 10, 15);
        d.paymentTerms = "Payable within 14 days";
        d.buyerReference = "04011000-12345-34";
        d.seller.name = "Kelomi Testfirma GmbH";
        d.seller.street = "Rasoweg 12";
        d.seller.zip = "12345";
        d.seller.city = "Vizostadt";
        d.seller.vatId = "DE123456789";
        d.seller.email = "billing@example.com";
        d.seller.setContactName("Quala Frelun");
        d.seller.phone = "+49 123 456789";
        d.buyer.name = "Banuke Testfirma AG";
        d.buyer.street = "Lunweg 3";
        d.buyer.zip = "54321";
        d.buyer.city = "Mitestadt";
        d.buyer.email = "invoices@example.org";
        d.seller.iban = "DE71 3933 6053 0432 7394 89";
        d.seller.accountHolder = "Kelomi Testfirma GmbH";
        d.lines.add(new InvoiceData.Line("Consulting", new BigDecimal("8"), "HUR", new BigDecimal("95.00"), new BigDecimal("19")));
        d.lines.add(new InvoiceData.Line("Book", new BigDecimal("2"), "C62", new BigDecimal("12.50"), new BigDecimal("7")));
        return d;
    }

    @Test
    void roundTrip() throws Exception {
        InvoiceData d = sample();
        InvoiceData r = InvoiceData.fromXml(d.toXml());
        Assertions.assertEquals(d.number, r.number);
        Assertions.assertEquals(d.issueDate, r.issueDate);
        Assertions.assertEquals(d.dueDate, r.dueDate);
        Assertions.assertEquals(d.deliveryDate, r.deliveryDate);
        Assertions.assertEquals(d.buyerReference, r.buyerReference);
        Assertions.assertEquals(d.paymentTerms, r.paymentTerms);
        Assertions.assertEquals(d.seller.name, r.seller.name);
        Assertions.assertEquals(d.seller.city, r.seller.city);
        Assertions.assertEquals(d.seller.vatId, r.seller.vatId);
        Assertions.assertEquals(d.buyer.name, r.buyer.name);
        Assertions.assertEquals("DE71393360530432739489", r.seller.iban);
        Assertions.assertEquals(2, r.lines.size());
        Assertions.assertEquals("Consulting", r.lines.get(0).name);
        Assertions.assertEquals("HUR", r.lines.get(0).unit);
        Assertions.assertEquals(0, new BigDecimal("95").compareTo(r.lines.get(0).price));
        Assertions.assertEquals(0, new BigDecimal("8").compareTo(r.lines.get(0).quantity));
        Assertions.assertEquals(0, new BigDecimal("7").compareTo(r.lines.get(1).vatPercent));
        Assertions.assertEquals(d.totals(), r.totals());

        // Mustang reads it too.
        ZUGFeRDImporter importer = new ZUGFeRDImporter();
        importer.setRawXML(d.toXml());
        Assertions.assertEquals("T-2024-17", importer.getInvoiceID());
        Assertions.assertEquals("931.15", new BigDecimal(importer.getAmount()).setScale(2).toPlainString());
    }

    @Test
    void discountsAreWrittenAndRead() throws Exception {
        discountsAreWrittenAndRead(InvoiceData.PROFILE_XRECHNUNG);
        discountsAreWrittenAndRead(InvoiceData.PROFILE_EN16931);
        // EN 16931 has a sentence for the cash discount: with 2.5 in one of these regions, 2,5 in the other.
        try {
            for (String region : new String[]{"de-CH", "en-DE"}) {
                I18n.init(Locale.forLanguageTag(region));
                discountsAreWrittenAndRead(InvoiceData.PROFILE_EN16931);
            }
        } finally {
            I18n.init();
        }
    }

    private static void discountsAreWrittenAndRead(String profile) throws Exception {
        InvoiceData d = sample();
        d.profile = profile;
        // 760.00 less 10 % is 684.00, and 25.00; both less 4 %: 656.64 + 19 % and 24.00 + 7 %.
        d.lines.get(0).discountPercent = new BigDecimal("10");
        d.discount.percent = new BigDecimal("4");
        d.discount.reason = "Treuerabatt";
        d.cashDiscountPercent = new BigDecimal("2.5");
        d.cashDiscountDays = 7;
        Assertions.assertEquals(List.of(), d.check());
        Assertions.assertEquals("680.64", d.totals().net().toPlainString());
        Assertions.assertEquals("807.08", d.totals().gross().toPlainString());
        byte[] xml = d.toXml();
        EInvoice.Validation v = EInvoice.validate(xml, "invoice.xml");
        Assertions.assertTrue(v.valid(), () -> profile + ": " + v.findings());

        InvoiceData r = InvoiceData.fromXml(xml);
        Assertions.assertEquals(0, new BigDecimal("10").compareTo(r.lines.get(0).discountPercent));
        Assertions.assertEquals(0, new BigDecimal("4").compareTo(r.discount.percent));
        Assertions.assertEquals("Treuerabatt", r.discount.reason);
        Assertions.assertEquals(0, new BigDecimal("2.5").compareTo(r.cashDiscountPercent));
        Assertions.assertEquals(7, r.cashDiscountDays);
        Assertions.assertEquals(d.paymentTerms, r.paymentTerms, "without the line of the cash discount");
        Assertions.assertEquals(d.totals(), r.totals());
        List<CashDiscount> inTheList = InvoiceScan.fromXml(null, xml).cashDiscounts();
        Assertions.assertEquals(1, inTheList.size());
        Assertions.assertEquals("#SKONTO#TAGE=7#PROZENT=2.50#", inTheList.get(0).code());
    }

    /**
     * Each mistake is told once, in the language of the program, with the value to change first.
     */
    @Test
    void findingsSayWhatToChange() {
        byte[] xml = new String(sample().toXml(), StandardCharsets.UTF_8)
                .replaceFirst("(<rsm:ExchangedDocument>\\s*)<ram:ID>[^<]*</ram:ID>", "$1")
                .replaceFirst("<ram:GrandTotalAmount>[^<]*", "<ram:GrandTotalAmount>1.00")
                .replace("unitCode=\"C62\"", "unitCode=\"Stk\"").getBytes(StandardCharsets.UTF_8);
        List<String> texts = new ArrayList<>();
        try {
            for (Locale language : new Locale[]{Locale.GERMAN, Locale.ENGLISH}) {
                I18n.init(language);
                EInvoice.Validation v = EInvoice.validate(xml, "invoice.xml");
                Assertions.assertFalse(v.valid());
                Assertions.assertEquals(List.of("BT-1", "BT-112", "BT-115", "BT-130 in item 2"), v.findings().stream()
                        .map(f -> f.terms().get(0) + (f.item() == 0 ? "" : " in item " + f.item())).sorted().toList());
                for (InvoiceFinding f : v.findings()) {
                    Assertions.assertTrue(f.error() && f.text().matches("(?s).*\\[[A-Z-]+[0-9]+]"), f.text());
                    Assertions.assertEquals(f.text().contains("BT-1)"), f.path() == null, "no place if it is missing");
                    texts.add(f.text());
                }
            }
        } finally {
            I18n.init();
        }
        Assertions.assertEquals(8, Set.copyOf(texts).size(), "another text in each language");

        // The schema wants the total of the first item here, where an allowance or a charge could stand, too.
        byte[] incomplete = new String(sample().toXml(), StandardCharsets.UTF_8).replaceFirst("(?s)<ram:"
                + "SpecifiedTradeSettlementLineMonetarySummation>.*?</ram:SpecifiedTradeSettlementLineMonetarySummation>", "")
                .getBytes(StandardCharsets.UTF_8);
        Assertions.assertTrue(EInvoice.validate(incomplete, "invoice.xml").findings().stream()
                .anyMatch(f -> f.terms().contains("BT-131") && f.item() == 1));
    }

    @Test
    void xrechnungIsValid() throws Exception {
        InvoiceData d = sample();
        d.profile = InvoiceData.PROFILE_XRECHNUNG;
        byte[] xml = d.toXml();
        Assertions.assertEquals(InvoiceData.PROFILE_XRECHNUNG, InvoiceData.fromXml(xml).profile);
        Assertions.assertDoesNotThrow(() -> EInvoice.attachXmlStrict(EInvoiceTest.plainPdf(1), xml));
    }

    /**
     * EN 16931 only knows the VAT ID of a buyer: the tax number of a contact is not written, or the invoice would be
     * invalid. Only one that an XRechnung has already is kept, there it is valid.
     */
    @Test
    void taxNumberOfTheBuyerIsNotWritten() throws Exception {
        InvoiceData d = sample();
        d.seller.taxId = "12/345/67890";
        d.buyer.taxId = "98/765/43210";
        byte[] xml = d.toXml();
        Assertions.assertEquals("12/345/67890", InvoiceData.fromXml(xml).seller.taxId);
        Assertions.assertNull(InvoiceData.fromXml(xml).buyer.taxId);
        Assertions.assertDoesNotThrow(() -> EInvoice.attachXmlStrict(EInvoiceTest.plainPdf(1), xml));

        d.profile = InvoiceData.PROFILE_XRECHNUNG;
        String written = new String(d.toXml(), StandardCharsets.UTF_8);
        Assertions.assertFalse(written.contains("98/765/43210"));
        InvoiceData other = InvoiceData.fromXml(written.replace("</ram:BuyerTradeParty>", "<ram:SpecifiedTaxRegistration>"
                + "<ram:ID schemeID=\"FC\">98/765/43210</ram:ID></ram:SpecifiedTaxRegistration></ram:BuyerTradeParty>")
                .getBytes(StandardCharsets.UTF_8));
        Assertions.assertEquals("98/765/43210", InvoiceData.fromXml(other.toXml()).buyer.taxId);
        other.profile = InvoiceData.PROFILE_EN16931;
        Assertions.assertNull(InvoiceData.fromXml(other.toXml()).buyer.taxId);
    }

    /**
     * Each reason for 0 % VAT gives a valid invoice with its own VAT category, and what it needs is known before.
     */
    @Test
    void reasonsForZeroVatAreValid() throws Exception {
        for (ZeroVat reason : ZeroVat.values()) {
            InvoiceData d = sample();
            d.profile = InvoiceData.PROFILE_XRECHNUNG;
            d.seller.taxId = "12/345/67890";
            d.buyer.country = "FR";
            d.buyer.vatId = "FR83404833048";
            for (InvoiceData.Line l : d.lines)
                l.vatPercent = BigDecimal.ZERO;
            Assertions.assertEquals(2, d.check().size(), "each item needs a reason: " + d.check());
            d.chooseZeroVat(reason);
            if (reason == ZeroVat.EXEMPT) {
                Assertions.assertEquals(1, d.check().size(), "the user has to say why: " + d.check());
                d.vatExemptionReason = "Exempt under § 4 UStG";
            }
            Assertions.assertEquals(List.of(), d.check(), reason.name());

            byte[] xml = d.toXml();
            EInvoice.Validation validation = EInvoice.validate(xml, "x.xml");
            Assertions.assertTrue(validation.valid(), reason + ": " + validation.messages());
            InvoiceData read = InvoiceData.fromXml(xml);
            Assertions.assertEquals(reason, read.zeroVat);
            Assertions.assertArrayEquals(xml, read.toXml(), reason.name());
        }

        InvoiceData d = sample();
        d.lines.get(0).vatPercent = BigDecimal.ZERO;
        d.chooseZeroVat(ZeroVat.INTRA_COMMUNITY);
        d.deliveryDate = null;
        Assertions.assertEquals(2, d.check().size(), "VAT ID of the buyer and date: " + d.check());
        // Its other item has 7 %.
        d.chooseZeroVat(ZeroVat.NOT_SUBJECT);
        Assertions.assertEquals(2, d.check().size(), "tax number and other rate: " + d.check());
    }

    /**
     * The items of a read invoice may have different reasons for 0 % VAT. They keep them unless the user chooses one for
     * all, and get them back if the user takes that back.
     */
    @Test
    void differentReasonsForZeroVatStay() throws Exception {
        InvoiceData d = sample();
        d.lines.get(0).category = "E";
        d.lines.get(1).category = "AE";
        for (InvoiceData.Line l : d.lines)
            l.vatPercent = BigDecimal.ZERO;
        d.vatExemptionReason = "Training";
        byte[] xml = new String(d.toXml(), StandardCharsets.UTF_8)
                .replaceFirst("(?s)(.*)>Training<", "$1>Reverse charge<").getBytes(StandardCharsets.UTF_8);

        InvoiceData read = InvoiceData.fromXml(xml);
        Assertions.assertNull(read.zeroVat);
        Assertions.assertTrue(read.hasDifferentZeroVat());
        Assertions.assertEquals("Training; Reverse charge", read.vatExemptionText());
        Assertions.assertArrayEquals(xml, read.toXml());

        read.chooseZeroVat(ZeroVat.SMALL_BUSINESS);
        Assertions.assertEquals(1, read.vatBreakdown().size());
        Assertions.assertEquals(ZeroVat.SMALL_BUSINESS.text(), InvoiceData.fromXml(read.toXml()).vatExemptionReason);
        read.chooseZeroVat(null);
        Assertions.assertEquals(2, read.vatBreakdown().size());
        Assertions.assertEquals("Training; Reverse charge", read.vatExemptionText());
    }

    /**
     * Input that makes the invoice invalid is known before it is written, and what is probably wrong is a hint.
     */
    @Test
    void wrongInputIsFoundEarly() {
        InvoiceData d = sample();
        Assertions.assertEquals(List.of(), d.check());
        d.currency = "ABC";
        d.seller.country = "UK";
        d.buyer.vatId = "XX123456789";
        d.lines.get(0).unit = "Hour";
        d.lines.get(1).price = new BigDecimal("-1");
        Assertions.assertEquals(5, d.check().size(), d.check().toString());

        d = sample();
        d.discount.amount = new BigDecimal("-5");
        Assertions.assertEquals(List.of(InvoiceData.Part.ITEMS), d.check().stream().map(InvoiceData.DataProblem::part)
                .toList());

        d = sample();
        d.seller.vatId = "DE12345";
        d.seller.iban = "DE99123";
        d.seller.bic = "XY";
        d.seller.email = "billing";
        d.buyer.zip = null;
        Assertions.assertEquals(List.of(), d.check());
        Assertions.assertEquals(4, d.hints(Role.SELLER).size(), d.hints(Role.SELLER).toString());
        Assertions.assertEquals(1, d.hints(Role.BUYER).size(), d.hints(Role.BUYER).toString());

        // The tax number alone doesn't identify a seller (BR-CO-26).
        d = sample();
        d.seller.vatId = null;
        d.seller.taxId = "12/345/67890";
        Assertions.assertEquals(List.of(), d.check());
        EInvoice.Validation validation = EInvoice.validate(d.toXml(), "x.xml");
        Assertions.assertTrue(validation.valid(), validation.messages().toString());
        d.profile = InvoiceData.PROFILE_MINIMUM;
        Assertions.assertEquals(1, d.check().size(), d.check().toString());
    }

    /**
     * A missing delivery date is a hint, unless the invoice says it in another way or doesn't need it.
     */
    @Test
    void missingServiceDateIsAHint() throws Exception {
        InvoiceData d = sample();
        Assertions.assertEquals(List.of(), d.hints());
        // A month instead of a day can't be shown, but it is there.
        String xml = new String(d.toXml(), StandardCharsets.UTF_8);
        InvoiceData month = InvoiceData.fromXml(xml.replace("\"102\">20240930<", "\"610\">202409<")
                .getBytes(StandardCharsets.UTF_8));
        Assertions.assertNull(month.deliveryDate);
        Assertions.assertEquals(List.of(), month.hints());

        d.deliveryDate = null;
        Assertions.assertEquals(List.of(), d.check());
        Assertions.assertEquals(1, d.hints().size(), d.hints().toString());
        d.periodEnd = LocalDate.of(2024, 9, 30);
        Assertions.assertEquals(List.of(), d.hints());
        d.periodEnd = null;

        // The items can have their own dates, but then all of them.
        xml = new String(d.toXml(), StandardCharsets.UTF_8);
        String item = "<ram:SpecifiedTradeSettlementLineMonetarySummation>";
        String dated = "<ram:BillingSpecifiedPeriod><ram:EndDateTime><udt:DateTimeString format=\"102\">20240930"
                + "</udt:DateTimeString></ram:EndDateTime></ram:BillingSpecifiedPeriod>" + item;
        Assertions.assertEquals(1, InvoiceData.fromXml(xml.replaceFirst(item, dated).getBytes(StandardCharsets.UTF_8))
                .hints().size());
        Assertions.assertEquals(List.of(), InvoiceData.fromXml(xml.replace(item, dated)
                .getBytes(StandardCharsets.UTF_8)).hints());

        d.documentCode = InvoiceData.TYPE_CREDIT_NOTE;
        Assertions.assertEquals(List.of(), d.hints());
        d.documentCode = InvoiceData.TYPE_INVOICE;
        // The reason is a hint itself as long as no item has 0 %.
        d.chooseZeroVat(ZeroVat.SMALL_BUSINESS);
        Assertions.assertEquals(1, d.hints().size(), d.hints().toString());
        for (InvoiceData.Line l : d.lines)
            l.vatPercent = BigDecimal.ZERO;
        Assertions.assertEquals(List.of(), d.hints());
    }

    /**
     * The numbers of the items follow their order, like on the page, also after one was moved or removed. Numbers of
     * another program stay with their items, a new item gets the next one.
     */
    @Test
    void itemsAreNumberedInTheirOrder() throws Exception {
        InvoiceData d = sample();
        d.lines.add(new InvoiceData.Line("Travel", BigDecimal.ONE, "C62", new BigDecimal("30"), new BigDecimal("19")));
        Assertions.assertEquals(List.of("1 Consulting", "2 Book", "3 Travel"), items(d));
        Collections.swap(d.lines, 0, 2);
        Assertions.assertEquals(List.of("1 Travel", "2 Book", "3 Consulting"), items(d));
        d.lines.remove(1);
        Assertions.assertEquals(List.of("1 Travel", "2 Consulting"), items(d));

        String xml = new String(d.toXml(), StandardCharsets.UTF_8);
        InvoiceData other = InvoiceData.fromXml(xml.replace(">1</ram:LineID>", ">10</ram:LineID>")
                .replace(">2</ram:LineID>", ">20</ram:LineID>").getBytes(StandardCharsets.UTF_8));
        Collections.swap(other.lines, 0, 1);
        other.lines.add(new InvoiceData.Line("Book", BigDecimal.ONE, "C62", BigDecimal.TEN, new BigDecimal("7")));
        Assertions.assertEquals(List.of("20 Consulting", "10 Travel", "21 Book"), items(other));
    }

    /**
     * Number and name of the items in the XML.
     */
    private static List<String> items(InvoiceData d) {
        return Pattern.compile("<ram:LineID>(.*?)</ram:LineID>.*?<ram:Name>(.*?)</ram:Name>", Pattern.DOTALL)
                .matcher(new String(d.toXml(), StandardCharsets.UTF_8)).results()
                .map(r -> r.group(1) + " " + r.group(2)).toList();
    }

    /**
     * The due date of a new invoice: the days of the buyer, else those of the business, unless the terms or the type of
     * the document say otherwise. It follows the issue date until the user changes it.
     */
    @Test
    void dueDateFollowsThePaymentTerm() throws Exception {
        LocalDate issued = LocalDate.of(2024, 10, 1);
        InvoiceData d = new InvoiceData();
        d.issueDate = issued;
        d.businessPaymentDays = 14;
        d.updateDueDate();
        Assertions.assertEquals(issued.plusDays(14), d.dueDate);

        d.buyer.paymentDays = 30;
        d.applyBuyerPaymentDefaults();
        Assertions.assertEquals(issued.plusDays(30), d.dueDate);
        // Its terms say when to pay.
        d.buyer.paymentDays = null;
        d.buyer.paymentTerms = "Payable within 60 days";
        d.applyBuyerPaymentDefaults();
        Assertions.assertEquals("Payable within 60 days", d.paymentTerms);
        Assertions.assertNull(d.dueDate);
        d.buyer.paymentTerms = null;
        d.applyBuyerPaymentDefaults();
        Assertions.assertNull(d.paymentTerms);
        Assertions.assertEquals(issued.plusDays(14), d.dueDate);

        // So do the terms of the seller, unless they print the due date.
        d.seller.termsTemplate = "Payable within 7 days";
        d.updateDueDate();
        Assertions.assertNull(d.dueDate);
        d.seller.termsTemplate = "Payable by {dueDate}";
        d.updateDueDate();
        Assertions.assertEquals("Payable by 2024-10-15", d.paymentTermsText());
        d.documentCode = InvoiceData.TYPE_CREDIT_NOTE;
        d.updateDueDate();
        Assertions.assertNull(d.dueDate);
        d.documentCode = InvoiceData.TYPE_INVOICE;
        d.updateDueDate();

        // It follows the issue date, also with terms of the user.
        d.paymentTerms = "No discount";
        d.issueDate = issued.plusDays(5);
        d.updateDueDate();
        Assertions.assertEquals(issued.plusDays(19), d.dueDate);
        d.dueDate = null;
        d.issueDate = issued;
        Assertions.assertFalse(d.updateDueDate());
        Assertions.assertNull(d.dueDate);

        // An invoice that was read: only a missing due date is added, and not next to terms.
        InvoiceData read = InvoiceData.fromXml(d.toXml());
        read.businessPaymentDays = 14;
        read.useBuyerPreset(null);
        Assertions.assertNull(read.dueDate);
        read.paymentTerms = null;
        Party contact = new Party();
        contact.paymentTerms = "Payable within 60 days";
        read.useBuyerPreset(contact);
        Assertions.assertNull(read.dueDate);
        read.useBuyerPreset(null);
        Assertions.assertEquals(issued.plusDays(14), read.dueDate);
        read = InvoiceData.fromXml(read.toXml());
        read.businessPaymentDays = 14;
        read.useBuyerPreset(null);
        read.issueDate = issued.plusDays(1);
        read.updateDueDate();
        Assertions.assertEquals(issued.plusDays(15), read.dueDate);
    }
}
