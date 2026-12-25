package com.bw.ardenner.template;

import com.bw.ardenner.I18n;
import com.bw.ardenner.template.model.Element;
import com.bw.ardenner.template.model.FieldDef;
import com.bw.ardenner.template.model.Layout;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A text with fields of a document:
 * <ul>
 * <li><code>{number}</code> is the value of a field, empty if it has none</li>
 * <li><code>{issueDate:MM/yyyy}</code> is a date (or a period, or an amount) in a format, see {@link FieldDef.Format}</li>
 * <li><code>{buyer.gender:her|his|their}</code> is one of three texts, see {@link FieldDef.Format#CHOICE}</li>
 * <li><code>[, Ref. {buyerReference}]</code> is left out if one of its fields is empty; it can't be nested</li>
 * <li><code>{{ }} [[ ]]</code> are the brackets themselves</li>
 * </ul>
 * Values are put in as they are, brackets in them have no meaning. Only formats that can't give a wrong value are
 * allowed: e.g. not <code>YYYY</code> (the year of the week, another one around New Year) and not <code>0,00</code>
 * (a comma groups digits, it is never the decimal separator in a format).
 */
public final class TextTemplate {

    /**
     * The formats of an amount.
     */
    public static final List<String> AMOUNT_FORMATS = List.of("0.00", "#,##0.00");

    private static final Set<String> DATE_PARTS = Set.of("d", "dd", "M", "MM", "MMM", "MMMM", "yy", "yyyy");

    /**
     * The same letter once or several times.
     */
    private static final Pattern LETTERS = Pattern.compile("([A-Za-z])\\1*");

    /**
     * A text or a field.
     *
     * @param option The number of the optional part it is in, 0 if it is in none.
     * @param text   The text, null for a field.
     * @param field  The id of the field, null for a text.
     * @param format The format of the field, null for the default.
     * @param kind   What the value of the field is.
     */
    private record Part(int option, String text, String field, String format, FieldDef.Format kind) {
    }

    private final List<Part> parts = new ArrayList<>();

    private TextTemplate() {
    }

    /**
     * A plain text as a template that prints it as it is: its brackets doubled, so that "{" or "[" are no field or
     * optional part.
     */
    public static String escapeBrackets(String text) {
        return text.replace("{", "{{").replace("}", "}}").replace("[", "[[").replace("]", "]]");
    }

    /**
     * Reads a template.
     *
     * @param fields The fields that can be used, with their format, see
     *               {@link com.bw.ardenner.template.model.FieldCatalog#textFields()}.
     * @throws IllegalArgumentException If there is an error in it, with a readable message.
     */
    public static TextTemplate parse(String template, Map<String, FieldDef.Format> fields) {
        List<ParseError> errors = new ArrayList<>();
        TextTemplate t = parse(template, fields, errors);
        if (!errors.isEmpty())
            throw new IllegalArgumentException(errors.get(0).message());
        return t;
    }

    /**
     * An error in a template.
     *
     * @param part         The wrong part as it is in the template.
     * @param unknownField The id of the field if there is no such field, null for another error.
     * @param message      For the user.
     */
    public record ParseError(String part, String unknownField, String message) {
    }

    /**
     * Reads a template that is used in spite of errors: the wrong parts are printed as they are written, all others
     * have their meaning.
     *
     * @param errors Receives all errors.
     */
    public static TextTemplate parse(String template, Map<String, FieldDef.Format> fields, List<ParseError> errors) {
        TextTemplate t = new TextTemplate();
        StringBuilder text = new StringBuilder();
        int options = 0;
        boolean optional = false;
        boolean hasField = false;
        // Where the optional part starts, in the template and in the parts.
        int start = 0;
        int startPart = 0;
        for (int i = 0; i < template.length(); ++i) {
            char c = template.charAt(i);
            if ("{}[]".indexOf(c) < 0) {
                text.append(c);
                continue;
            }
            if (i + 1 < template.length() && template.charAt(i + 1) == c) {
                text.append(c);
                ++i;
                continue;
            }
            switch (c) {
                case '{' -> {
                    hasField = true;
                    int end = template.indexOf('}', i);
                    String inside = end < 0 ? null : template.substring(i + 1, end);
                    // Another bracket or line in the id: the closing one is missing, the one found is of another field.
                    if (inside == null || id(inside).matches("(?s).*[{\n].*")) {
                        String part = opening(template, i);
                        errors.add(new ParseError(part, null, bracket("{")));
                        text.append(part);
                        i += part.length() - 1;
                        continue;
                    }
                    if (!fields.containsKey(id(inside))) {
                        errors.add(new ParseError("{" + inside + "}", id(inside),
                                I18n.t("template.text.unknownField", id(inside))));
                        text.append('{').append(inside).append('}');
                    } else {
                        try {
                            Part field = field(optional ? options : 0, inside, fields);
                            t.addText(optional ? options : 0, text);
                            t.parts.add(field);
                        } catch (IllegalArgumentException e) {
                            errors.add(new ParseError("{" + inside + "}", null, e.getMessage()));
                            text.append('{').append(inside).append('}');
                        }
                    }
                    i = end;
                }
                case '[' -> {
                    if (optional) {
                        errors.add(new ParseError("[", null, I18n.t("template.text.nested")));
                        text.append(c);
                        continue;
                    }
                    t.addText(0, text);
                    optional = true;
                    hasField = false;
                    start = i;
                    startPart = t.parts.size();
                    ++options;
                }
                case ']' -> {
                    if (!optional) {
                        errors.add(new ParseError("]", null, bracket("]")));
                        text.append(c);
                        continue;
                    }
                    optional = false;
                    if (hasField) {
                        t.addText(options, text);
                    } else {
                        errors.add(new ParseError(template.substring(start, i + 1), null,
                                I18n.t("template.text.noField")));
                        text.insert(0, '[').append(c);
                    }
                }
                default -> {
                    errors.add(new ParseError("}", null, bracket("}")));
                    text.append(c);
                }
            }
        }
        if (optional) {
            errors.add(new ParseError(opening(template, start), null, bracket("[")));
            // No optional part: what follows the bracket is always printed.
            for (int i = startPart; i < t.parts.size(); ++i) {
                Part p = t.parts.get(i);
                t.parts.set(i, new Part(0, p.text, p.field, p.format, p.kind));
            }
            t.parts.add(startPart, new Part(0, "[", null, null, null));
        }
        t.addText(0, text);
        return t;
    }

    /**
     * An opening bracket without the closing one, with the word after it.
     */
    private static String opening(String template, int index) {
        int end = index + 1;
        while (end < template.length() && (Character.isLetterOrDigit(template.charAt(end))
                || template.charAt(end) == '.' && end + 1 < template.length()
                && Character.isLetterOrDigit(template.charAt(end + 1))))
            ++end;
        return template.substring(index, end);
    }

    /**
     * The id of a field from the inside of its braces.
     */
    private static String id(String inside) {
        int colon = inside.indexOf(':');
        return (colon < 0 ? inside : inside.substring(0, colon)).trim();
    }

    /**
     * The ids of the fields the text uses, in their order, each once.
     */
    public List<String> fields() {
        List<String> ids = new ArrayList<>();
        for (Part p : parts)
            if (p.field != null && !ids.contains(p.field))
                ids.add(p.field);
        return ids;
    }

    /**
     * The ids of the fields a layout prints: those it places, and those in its texts and labels.
     */
    public static Set<String> usedFields(Layout layout) {
        Set<String> ids = new HashSet<>();
        List<String> texts = new ArrayList<>();
        for (List<Element> elements : List.of(layout.fields, layout.parts)) {
            for (Element e : elements) {
                if (e.type == Element.Type.FIELD)
                    ids.add(e.id);
                if (e.type == Element.Type.TEXT && e.template)
                    texts.addAll(e.text.values());
                if (e.label != null && e.label.template && e.label.text != null)
                    texts.add(e.label.text);
            }
        }
        // The check of the template reports the errors.
        for (String text : texts)
            ids.addAll(parse(text, layout.fields().textFields(), new ArrayList<>()).fields());
        return ids;
    }

    private void addText(int option, StringBuilder text) {
        if (!text.isEmpty())
            parts.add(new Part(option, text.toString(), null, null, null));
        text.setLength(0);
    }

    /**
     * Reads the inside of a pair of braces: "id" or "id:format", with the id of one of the fields.
     *
     * @throws IllegalArgumentException If the format is wrong.
     */
    private static Part field(int option, String inside, Map<String, FieldDef.Format> fields) {
        int colon = inside.indexOf(':');
        String id = id(inside);
        FieldDef.Format kind = fields.get(id);
        if (colon < 0) {
            if (kind == FieldDef.Format.CHOICE)
                throw new IllegalArgumentException(I18n.t("template.text.choice", id));
            return new Part(option, null, id, null, kind);
        }
        String format = inside.substring(colon + 1).trim();
        switch (kind) {
            case DATE, PERIOD -> {
                if (!isDateFormat(format))
                    throw new IllegalArgumentException(I18n.t("template.text.dateFormat", format));
            }
            case AMOUNT -> {
                if (!AMOUNT_FORMATS.contains(format))
                    throw new IllegalArgumentException(I18n.t("template.text.amountFormat", format,
                            String.join(", ", AMOUNT_FORMATS)));
            }
            case CHOICE -> {
                if (format.split("\\|", -1).length != 3)
                    throw new IllegalArgumentException(I18n.t("template.text.choice", id));
            }
            case TEXT, COUNTRY, IBAN -> throw new IllegalArgumentException(I18n.t("template.text.noFormat", id));
        }
        return new Part(option, null, id, format, kind);
    }

    private static boolean isDateFormat(String format) {
        // These have a meaning in a pattern of Java.
        if (format.matches(".*['\\[\\]{}#].*"))
            return false;
        Matcher m = LETTERS.matcher(format);
        boolean any = false;
        while (m.find()) {
            if (!DATE_PARTS.contains(m.group()))
                return false;
            any = true;
        }
        return any;
    }

    private static String bracket(String bracket) {
        return I18n.t("template.text.bracket", bracket, bracket + bracket);
    }

    /**
     * Fills in the values.
     *
     * @param values The values by the id of the field, as they are printed without a format.
     * @param dates   The dates by the id of the field, for a field with a format: a date, or the start and end of a
     *                period ({@code <id>Start}, {@code <id>End}).
     * @param amounts The amounts by the id of the field, for a field with a format.
     * @param locale  The language of the names of months, and for the form of an amount with a format.
     */
    public String fill(Map<String, String> values, Map<String, LocalDate> dates, Map<String, BigDecimal> amounts,
                       Locale locale) {
        List<String> texts = new ArrayList<>();
        Set<Integer> leftOut = new HashSet<>();
        for (Part p : parts) {
            String value = p.text != null ? p.text : value(p, values, dates, amounts, locale);
            if (p.field != null && value.isBlank())
                leftOut.add(p.option);
            texts.add(value);
        }
        // What is not in an optional part is always printed.
        leftOut.remove(0);
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < parts.size(); ++i)
            if (!leftOut.contains(parts.get(i).option))
                result.append(texts.get(i));
        return result.toString();
    }

    private static String value(Part p, Map<String, String> values, Map<String, LocalDate> dates,
                                Map<String, BigDecimal> amounts, Locale locale) {
        if (p.format == null) {
            String value = values.get(p.field);
            return value == null ? "" : value;
        }
        if (p.kind == FieldDef.Format.CHOICE) {
            String value = values.get(p.field);
            String[] choices = p.format.split("\\|", -1);
            return choices["female".equals(value) ? 0 : "male".equals(value) ? 1 : 2];
        }
        if (p.kind == FieldDef.Format.AMOUNT) {
            BigDecimal amount = amounts.get(p.field);
            if (amount == null)
                return "";
            DecimalFormat f = new DecimalFormat(p.format, DecimalFormatSymbols.getInstance(locale));
            f.setRoundingMode(RoundingMode.HALF_UP);
            return f.format(amount);
        }
        DateTimeFormatter f = DateTimeFormatter.ofPattern(p.format, locale);
        if (p.kind == FieldDef.Format.PERIOD)
            return period(format(f, dates.get(p.field + "Start")), format(f, dates.get(p.field + "End")), locale);
        return format(f, dates.get(p.field));
    }

    private static String format(DateTimeFormatter f, LocalDate date) {
        return date == null ? "" : f.format(date);
    }

    /**
     * A period, only its start ("from ...") or its end ("until ...") if the other one is empty, or only one of them if
     * they are the same (a day, or a month if only months are printed).
     */
    public static String period(String start, String end, Locale locale) {
        if (end.isEmpty())
            return start.isEmpty() ? "" : I18n.t(locale, "print.period.from", start);
        if (start.isEmpty())
            return I18n.t(locale, "print.period.until", end);
        return start.equals(end) ? start : I18n.t(locale, "print.period", start, end);
    }
}
