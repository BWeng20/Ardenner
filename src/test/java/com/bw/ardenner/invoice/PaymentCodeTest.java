package com.bw.ardenner.invoice;

import com.bw.ardenner.QrCodes;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;

class PaymentCodeTest {

    /**
     * The examples of EPC069-12 version 3.1, section 2.3.
     */
    private static final String EXAMPLE_1 = "BCD\n001\n1\nSCT\nBHBLDEHHXXX\nFranz Mustermänn\n"
            + "DE71110220330123456789\nEUR12.3\nGDDS\nRF18539007547034";
    private static final String EXAMPLE_2 = "BCD\n002\n2\nSCT\n\nFrançois D'Alsace S.A.\n"
            + "FR1420041010050500013M02606\nEUR12.3\n\n\nClient:Marie Louise La Lune";

    @Test
    void test_examplesOfTheGuideline() {
        // As long as the guideline says: the form of the examples is right.
        Assertions.assertEquals(95, EXAMPLE_1.length());
        Assertions.assertEquals(96, EXAMPLE_1.getBytes(StandardCharsets.UTF_8).length);
        Assertions.assertEquals(103, EXAMPLE_2.getBytes(StandardCharsets.ISO_8859_1).length);
        // Version 6, 41 modules.
        Assertions.assertEquals(41, QrCodes.create(EXAMPLE_1).length);

        PaymentCode one = PaymentCode.parse(EXAMPLE_1);
        Assertions.assertEquals(new PaymentCode("001", "BHBLDEHHXXX", "Franz Mustermänn",
                "DE71110220330123456789", new BigDecimal("12.3"), "GDDS", "RF18539007547034", "", ""), one);
        Assertions.assertNull(one.problem());
        Assertions.assertEquals(EXAMPLE_1, one.payload());
        Assertions.assertTrue(PaymentCode.isCreditorReference(one.reference()));

        PaymentCode two = PaymentCode.parse(EXAMPLE_2.replace("\n", "\r\n"));
        Assertions.assertEquals("Client:Marie Louise La Lune", two.text());
        Assertions.assertEquals("", two.bic());
        Assertions.assertNull(two.problem());
        Assertions.assertEquals(StandardCharsets.ISO_8859_1, PaymentCode.charset(EXAMPLE_2));
    }
}
