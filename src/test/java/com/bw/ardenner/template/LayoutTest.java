package com.bw.ardenner.template;

import com.bw.ardenner.DocumentTypes;
import com.bw.ardenner.template.model.Element;
import com.bw.ardenner.template.model.Label;
import com.bw.ardenner.template.model.Layout;
import com.bw.ardenner.template.model.FieldCatalog;
import com.bw.ardenner.template.model.LayoutImage;
import com.bw.ardenner.template.model.Rect;
import com.bw.ardenner.template.model.Region;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

class LayoutTest {

    private static final FieldCatalog FIELDS = FieldCatalog.of("invoice");

    /**
     * The parts of the body of the invoice layouts of DIN 5008.
     */
    static final List<String> DEFAULT_PARTS = List.of("note", "lines", "totals", "vatExemptionReason",
            "buyer.vatId", "paymentTerms", "seller.accountHolder", "seller.iban", "seller.bic", "paymentReference");

    private static Element fixed(Layout l, String id, boolean next) {
        for (Element e : l.fields)
            if (id.equals(e.id) && e.next == next)
                return e;
        Assertions.fail("No field " + id + (next ? " on the following pages" : ""));
        return null;
    }

    @Test
    void test_din5008FormB() {
        Layout l = DocumentTypes.INVOICE.layout(Layout.Form.B);
        Element sender = fixed(l, "seller.address", false);
        Assertions.assertEquals(new Rect(25, 45, 80, 5), sender.rect);
        Assertions.assertTrue(sender.singleLine);
        Assertions.assertFalse(sender.isLabelShown(FIELDS));
        Assertions.assertEquals(new Rect(25, 62.7, 80, 27.3), fixed(l, "buyer.address", false).rect);
        Element number = fixed(l, "number", false);
        Assertions.assertEquals(125, number.rect.x());
        Assertions.assertEquals(50, number.rect.y());
        Assertions.assertEquals(Element.Align.RIGHT, number.align);
        Assertions.assertTrue(number.isLabelShown(FIELDS));
        fixed(l, "number", true);
        Assertions.assertFalse(fixed(l, "page", true).isLabelShown(FIELDS));
        Assertions.assertEquals(98.5, l.region(false).rect().y(), 1e-9);
        Assertions.assertEquals(265, l.region(false).rect().bottom(), 1e-9);
        Assertions.assertNotNull(l.region(true));
        Assertions.assertEquals(DEFAULT_PARTS, l.parts.stream().map(e -> e.id).toList());
        Assertions.assertNull(l.continuation);
        for (Element e : l.fields)
            Assertions.assertTrue(e.rect.isInside(210, 297), e.name());
        for (Region r : l.regions)
            Assertions.assertTrue(r.rect().isInside(210, 297));
    }

    /**
     * A layout with every kind of element and option.
     */
    static Layout full(byte[] continuationPdf) throws Exception {
        Layout l = DocumentTypes.INVOICE.layout(Layout.Form.B);
        l.pageCount = 2;
        l.pageWidth = 210.0;
        l.pageHeight = 297.0;
        l.continuation = Layout.Continuation.PDF;
        l.continuationPdf = continuationPdf;
        l.fontName = "Tinos";
        l.fontSize = 9.5f;
        fixed(l, "issueDate", false).label = new Label(false);
        Element number = fixed(l, "number", false);
        number.label = new Label();
        number.label.text = "Rechnung Nr.";
        number.label.rect = new Rect(100, 50, 25, 5);
        number.bold = true;
        number.size = 11f;
        fixed(l, "buyer.address", false).label = new Label(true);
        Element iban = l.parts.get(DEFAULT_PARTS.indexOf("seller.iban"));
        iban.label = new Label();
        iban.label.text = "IBAN";
        iban.label.position = Label.Position.ABOVE;
        iban.label.dx = 3.25;
        l.parts.get(0).label = new Label();
        l.parts.get(0).label.text = "Hinweis";
        Element closing = new Element();
        closing.type = Element.Type.TEXT;
        closing.text.put("de", "Mit freundlichen Grüßen");
        closing.text.put("en", "Kind regards");
        l.parts.add(closing);
        Element signature = new Element();
        signature.type = Element.Type.IMAGE;
        signature.image = "signature";
        signature.width = 40.0;
        signature.align = Element.Align.CENTER;
        l.parts.add(signature);
        Element stamp = new Element();
        stamp.type = Element.Type.TEXT;
        stamp.text.put("", "Vielen Dank");
        stamp.next = true;
        stamp.rect = new Rect(25, 270, 60, 5);
        stamp.group = 2;
        l.fields.add(stamp);
        l.putImage("signature", new LayoutImage(LayoutImage.PNG, new byte[]{(byte) 0x89, 'P', 'N', 'G', 1, 2, 3}));
        l.columns.clear();
        l.columns.addAll(List.of("pos", "name", "unit", "vatPercent", "total"));
        l.tableHeader = false;
        l.alignValues = false;
        return l;
    }

    @Test
    void test_roundTrip() throws Exception {
        byte[] page = TemplateFile.firstPage(TestTemplates.continuationPdf());
        Layout l = full(page);
        byte[] json = l.toJson();
        String text = new String(json, StandardCharsets.UTF_8);
        Assertions.assertTrue(text.contains("\"continuationPdf\" : \"JVBER"), text);
        Assertions.assertTrue(text.contains("\"format\" : \"ardenner-layout\""), text);
        // Whole numbers without decimals.
        Assertions.assertTrue(text.contains("[ 25, 45, 80, 5 ]"), text);
        // A field without options is written as its id.
        Assertions.assertTrue(text.contains("\"lines\""), text);

        Layout read = Layout.fromJson(json);
        Assertions.assertArrayEquals(json, read.toJson());
        Assertions.assertArrayEquals(page, read.continuationPdf);
        Assertions.assertEquals(Layout.Continuation.PDF, read.continuation);
        Assertions.assertFalse(read.alignValues);
        Assertions.assertEquals(2, read.fields.get(read.fields.size() - 1).group);
        Assertions.assertEquals("Tinos", read.fontName);
        Assertions.assertEquals(9.5f, read.fontSize);
        Assertions.assertEquals(2, read.pageCount);
        Assertions.assertFalse(fixed(read, "issueDate", false).isLabelShown(FIELDS));
        Assertions.assertTrue(fixed(read, "buyer.address", false).isLabelShown(FIELDS));
        Label moved = fixed(read, "number", false).label;
        Assertions.assertEquals("Rechnung Nr.", moved.text);
        Assertions.assertEquals(new Rect(100, 50, 25, 5), moved.rect);
        Element iban = read.parts.get(DEFAULT_PARTS.indexOf("seller.iban"));
        Assertions.assertEquals(Label.Position.ABOVE, iban.label.position);
        Assertions.assertEquals(3.25, iban.label.dx);
        Assertions.assertEquals("Hinweis", read.parts.get(0).label.text);
        Element closing = read.parts.get(read.parts.size() - 2);
        Assertions.assertEquals(Element.Type.TEXT, closing.type);
        Assertions.assertEquals("Mit freundlichen Grüßen", closing.text("de"));
        Assertions.assertEquals("Kind regards", closing.text("en"));
        // Unknown language: the first one.
        Assertions.assertEquals("Mit freundlichen Grüßen", closing.text("fr"));
        Element signature = read.parts.get(read.parts.size() - 1);
        Assertions.assertEquals(Element.Type.IMAGE, signature.type);
        Assertions.assertEquals(40.0, signature.width);
        Assertions.assertArrayEquals(l.images.get("signature").data(), read.images.get("signature").data());
        Element stamp = read.fields.get(read.fields.size() - 1);
        Assertions.assertTrue(stamp.next);
        Assertions.assertEquals("Vielen Dank", stamp.text("en"));
        Assertions.assertFalse(read.tableHeader);
        Assertions.assertEquals(l.columns, read.columns);
    }
}
