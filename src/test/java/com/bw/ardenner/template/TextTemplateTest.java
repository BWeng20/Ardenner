package com.bw.ardenner.template;

import com.bw.ardenner.template.model.FieldDef;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

class TextTemplateTest {

    private static final Map<String, FieldDef.Format> FIELDS = Map.of("number", FieldDef.Format.TEXT,
            "buyerReference", FieldDef.Format.TEXT, "buyer.name", FieldDef.Format.TEXT, "issueDate", FieldDef.Format.DATE,
            "period", FieldDef.Format.PERIOD, "due", FieldDef.Format.AMOUNT);

    private final Map<String, String> values = new HashMap<>(Map.of("number", "T-17", "buyer.name", "Banuke",
            "issueDate", "printed date", "due", "printed amount"));
    private final Map<String, LocalDate> dates = new HashMap<>(Map.of("issueDate", LocalDate.of(2025, 12, 30)));
    private BigDecimal due = new BigDecimal("1931.15");

    private String fill(String template, Locale locale) {
        Map<String, BigDecimal> amounts = new HashMap<>();
        if (due != null)
            amounts.put("due", due);
        return TextTemplate.parse(template, FIELDS).fill(values, dates, amounts, locale);
    }

    private String fill(String template) {
        return fill(template, Locale.GERMAN);
    }

    @Test
    void test_fields() {
        Assertions.assertEquals("", fill(""));
        Assertions.assertEquals("Only text: 5 %, a\nb", fill("Only text: 5 %, a\nb"));
        Assertions.assertEquals("Rechnung T-17", fill("Rechnung {number}"));
        Assertions.assertEquals("T-17Banuke", fill("{number}{ buyer.name }"));
        Assertions.assertEquals("Ref. ", fill("Ref. {buyerReference}"));
        // Without a format: as it is printed.
        Assertions.assertEquals("printed date, printed amount", fill("{issueDate}, {due}"));
    }
}
