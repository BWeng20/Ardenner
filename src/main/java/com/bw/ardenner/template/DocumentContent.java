package com.bw.ardenner.template;

import com.bw.ardenner.template.model.Amount;
import com.bw.ardenner.template.model.DatePeriod;
import com.bw.ardenner.template.model.FieldCatalog;
import com.bw.ardenner.template.model.FieldDef;
import com.bw.ardenner.template.model.LayoutImage;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What the engine prints, already formatted in the printed language: the values of the fields by their id, and the
 * parts that lay themselves out. Made from the model of a kind of document, see {@link #of}.
 */
public class DocumentContent {

    /**
     * A message about a field of the layout, e.g. why it has no value. It is reported only if the layout has the
     * field.
     *
     * @param field  The id of the field.
     * @param unless The id of another field: not reported if the layout has it. Null for none.
     */
    public record Note(String field, String unless, Problem problem) {
    }

    /**
     * The values by field id; a missing or blank value is not printed.
     */
    public final Map<String, String> values = new HashMap<>();

    /**
     * The dates by field id, to print them in another format in a text of the layout (see {@link TextTemplate}). Only
     * those that are in {@link #values}, too.
     */
    public final Map<String, LocalDate> dates = new HashMap<>();

    /**
     * The amounts by field id, to print them in another format in a text of the layout.
     */
    public final Map<String, BigDecimal> amounts = new HashMap<>();

    /**
     * The parts that lay themselves out, by field id: the fields of the kind
     * {@link com.bw.ardenner.template.model.FieldDef.Kind#TABLE}.
     */
    public final Map<String, FlowBlock> blocks = new HashMap<>();

    /**
     * The pictures by field id: the fields of the kind {@link FieldDef.Kind#IMAGE}, e.g. the logo of the sender.
     */
    public final Map<String, LayoutImage> images = new HashMap<>();

    public final List<Note> notes = new ArrayList<>();

    /**
     * What the engine prints for a model: the values of its fields (see {@link FieldCatalog#values}), formatted in
     * the printed language. A {@link FlowBlock} is one of {@link #blocks}.
     */
    public static DocumentContent of(FieldCatalog fields, Object model, Locale language) {
        return of(fields, model, language, false);
    }

    /**
     * The values of a model as they are written in data, e.g. in the XML of an invoice: dates like 2026-02-28, amounts
     * like 931.15 EUR, countries as codes, an IBAN as it is.
     *
     * @param language The language of the methods of the model that need one, and of the words of a period.
     */
    public static DocumentContent plain(FieldCatalog fields, Object model, Locale language) {
        return of(fields, model, language, true);
    }

    private static DocumentContent of(FieldCatalog fields, Object model, Locale language, boolean plain) {
        DocumentContent c = new DocumentContent();
        fields.values(model, language).forEach((id, value) -> c.put(fields.field(id), value, language, plain));
        return c;
    }

    /**
     * Puts in the value of a field, formatted in the printed language: a text, a {@link LocalDate}, an
     * {@link Amount}, or a {@link BigDecimal} (an amount without currency, with two to four decimals). Used by a mail
     * merge, whose values don't come from a model.
     */
    public void put(FieldDef f, Object value, Locale language) {
        put(f, value, language, false);
    }

    private void put(FieldDef f, Object value, Locale language, boolean plain) {
        String id = f.id;
        if (value instanceof BigDecimal number) {
            amounts.put(id, number);
            text(id, plain ? number.toPlainString() : FieldFormats.plain(number, 4, language));
        } else if (value instanceof FlowBlock b) {
            blocks.put(id, b);
        } else if (value instanceof LayoutImage image) {
            images.put(id, image);
        } else if (value instanceof LocalDate d) {
            dates.put(id, d);
            text(id, plain ? d.toString() : FieldFormats.date(d, language));
        } else if (value instanceof Amount a) {
            if (a.value() == null)
                return;
            amounts.put(id, a.value());
            text(id, plain ? a.value().toPlainString() + " " + a.currency() : FieldFormats.money(a, language));
        } else if (value instanceof DatePeriod p) {
            if (p.start() != null)
                dates.put(id + "Start", p.start());
            if (p.end() != null)
                dates.put(id + "End", p.end());
            text(id, TextTemplate.period(date(p.start(), language, plain), date(p.end(), language, plain), language));
        } else if (value instanceof Enum<?> e) {
            text(id, e.name().toLowerCase(Locale.ROOT));
        } else if (f.kind == FieldDef.Kind.CODE) {
            // The content of a code as it is.
            if (!value.toString().isBlank())
                values.put(id, value.toString());
        } else {
            String s = value.toString().strip();
            if (f.format == FieldDef.Format.COUNTRY)
                s = plain ? s.toUpperCase(Locale.ROOT) : FieldFormats.country(s, language);
            else if (f.format == FieldDef.Format.IBAN && !plain)
                s = FieldFormats.iban(s);
            text(id, s);
        }
    }

    private static String date(LocalDate date, Locale language, boolean plain) {
        if (date == null)
            return "";
        return plain ? date.toString() : FieldFormats.date(date, language);
    }

    private void text(String id, String value) {
        if (value != null && !value.isBlank())
            values.put(id, value.strip());
    }
}
