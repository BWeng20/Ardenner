package com.bw.ardenner.mailmerge;

import com.bw.ardenner.Errors;
import com.bw.ardenner.I18n;
import com.bw.ardenner.PdfStandardProfile;
import com.bw.ardenner.general.GeneralDocument;
import com.bw.ardenner.invoice.Party;
import com.bw.ardenner.letter.LetterData;
import com.bw.ardenner.letter.LetterDocument;
import com.bw.ardenner.letter.LetterRenderer;
import com.bw.ardenner.template.DocumentContent;
import com.bw.ardenner.template.Problem;
import com.bw.ardenner.template.TemplateEngine;
import com.bw.ardenner.template.TextTemplate;
import com.bw.ardenner.template.model.DataField;
import com.bw.ardenner.template.model.Element;
import com.bw.ardenner.template.model.FieldCatalog;
import com.bw.ardenner.template.model.FieldDef;
import com.bw.ardenner.template.model.Layout;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A mail merge: a template printed once per row of a data file. The texts are in the template, the values of its
 * fields come from the columns of the row. Which column fills which field is the <i>assignment</i>: for each field the
 * index of a column, {@link #NONE}, {@link #TODAY} or {@link #INPUT}. The <i>inputs</i> are the values the user typed
 * for the fields with {@link #INPUT}, the same for all rows, e.g. the year of a template used every year.
 */
public final class MailMerge {

    /**
     * How numbers and dates are written as text in the file.
     */
    public enum Numbers {
        /**
         * 1.234,56 and 31.12.2026.
         */
        GERMAN,
        /**
         * 1,234.56 and 12/31/2026, as an English Excel writes them.
         */
        ENGLISH
    }

    /**
     * The field gets no value.
     */
    public static final int NONE = -1;
    /**
     * A date field gets the date of the day the documents are made.
     */
    public static final int TODAY = -2;
    /**
     * The field gets the value the user typed, the same for all rows. A text may contain fields, see
     * {@link TextTemplate}: they are filled with the values of the row.
     */
    public static final int INPUT = -3;

    /**
     * The most decimals of an amount; more could only be printed rounded.
     */
    private static final int MAX_DECIMALS = 4;

    private static final DateTimeFormatter GERMAN_DATE = DateTimeFormatter.ofPattern("d.M.uuuu")
            .withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter ENGLISH_DATE = DateTimeFormatter.ofPattern("M/d/uuuu")
            .withResolverStyle(ResolverStyle.STRICT);

    private MailMerge() {
    }

    /**
     * The parts of the recipient of a letter that a column can fill, in the order of the list of fields: the ids of
     * the letter's fields, set into a {@link Party}. "recipient.name" is the company, or the name of a person without
     * first and last name.
     */
    private static final List<String> RECIPIENT = List.of("recipient.name", "recipient.gender", "recipient.title",
            "recipient.firstName", "recipient.lastName", "recipient.street", "recipient.zip", "recipient.city",
            "recipient.state", "recipient.country", "recipient.email", "recipient.phone", "recipient.customerId",
            "recipient.greeting");
    /**
     * Usual names of the columns of the recipient's parts, German and English: the columns of an export are named in
     * the language of who made it, not in that of the program.
     */
    private static final Map<String, List<String>> RECIPIENT_COLUMNS = Map.ofEntries(
            Map.entry("recipient.name", List.of("Firma", "Unternehmen", "Name", "Company", "Organisation",
                    "Organization")),
            Map.entry("recipient.gender", List.of("Anrede", "Geschlecht", "Salutation", "Gender")),
            Map.entry("recipient.title", List.of("Titel", "Title")),
            Map.entry("recipient.firstName", List.of("Vorname", "First name", "Given name")),
            Map.entry("recipient.lastName", List.of("Nachname", "Familienname", "Last name", "Surname")),
            Map.entry("recipient.street", List.of("Straße", "Strasse", "Adresse", "Street", "Address")),
            Map.entry("recipient.zip", List.of("PLZ", "Postleitzahl", "Zip", "Postcode", "Postal code")),
            Map.entry("recipient.city", List.of("Ort", "Stadt", "Wohnort", "City", "Town")),
            Map.entry("recipient.state", List.of("Bundesland", "State", "Region")),
            Map.entry("recipient.country", List.of("Land", "Country")),
            Map.entry("recipient.email", List.of("E-Mail", "Email", "Mail")),
            Map.entry("recipient.phone", List.of("Telefon", "Phone")),
            Map.entry("recipient.customerId", List.of("Kundennummer", "Kunden-Nr.", "Customer number",
                    "Customer ID")),
            Map.entry("recipient.greeting", List.of("Briefanrede", "Begrüßung", "Greeting")));
    /**
     * The texts of a letter: typed by default, the same for all rows, with fields of the row in them.
     */
    private static final Set<String> LETTER_TEXTS = Set.of("subject", "salutation", "body", "closing", "signer");

    /**
     * True if templates of a kind of document can be used: the general kind and letters. An invoice needs its XML.
     */
    public static boolean supports(String document) {
        return GeneralDocument.ID.equals(document) || LetterDocument.ID.equals(document);
    }

    private static boolean letter(Layout layout) {
        return LetterDocument.ID.equals(layout.document);
    }

    /**
     * The name of a field in the list of fields, e.g. "Empfänger: Nachname" or "Dokument: Titel".
     */
    public static String label(Layout layout, FieldDef f) {
        FieldCatalog catalog = layout.fields();
        if (FieldCatalog.DATA.equals(f.group))
            return catalog.name(f.id);
        if (RECIPIENT.contains(f.id))
            return I18n.t("mailmerge." + f.id);
        return I18n.t("layoutEditor.group." + catalog.document) + ": " + catalog.name(f.id);
    }

    /**
     * The typed values a template starts with: for a letter the usual salutation, closing and signer.
     */
    public static Map<String, String> defaultInputs(Layout layout, Locale language) {
        Map<String, String> inputs = new LinkedHashMap<>();
        if (letter(layout)) {
            inputs.put("salutation", "{recipient.greeting}");
            inputs.put("closing", I18n.t(language, "letter.default.closing"));
            inputs.put("signer", "{sender.contactName}");
        }
        return inputs;
    }

    /**
     * The values of a row.
     *
     * @param content What the engine prints.
     * @param errors  The values that can't be read, for the user; the row must not be printed then.
     * @param letter  For a letter template: the letter as the letter window would store it, so it can be stored with
     *                its data ({@link com.bw.ardenner.letter.LetterFiles}) and changed later; null for another kind.
     */
    public record Row(DocumentContent content, List<String> errors, LetterData letter) {
    }

    /**
     * The fields that can get a value from a column: all data fields of the layout, and the fields of the kind of
     * document that the layout uses (placed or in a text) and that take a text, a date or an amount.
     */
    public static List<FieldDef> fields(Layout layout) {
        FieldCatalog catalog = layout.fields();
        Set<String> used = TextTemplate.usedFields(layout);
        List<FieldDef> fields = new ArrayList<>();
        // A letter: the parts of the recipient first. Its address and greeting are made of them, the sender comes
        // from a business.
        boolean letter = letter(layout);
        if (letter)
            for (String id : RECIPIENT)
                fields.add(catalog.field(id));
        for (FieldDef f : catalog.fields()) {
            boolean data = FieldCatalog.DATA.equals(f.group);
            boolean kind = f.kind == FieldDef.Kind.LINE || f.kind == FieldDef.Kind.BLOCK || f.kind == FieldDef.Kind.CODE;
            boolean format = f.format != FieldDef.Format.PERIOD && f.format != FieldDef.Format.CHOICE;
            boolean party = letter && (f.id.startsWith("recipient.") || f.id.startsWith("sender."));
            if (data || (used.contains(f.id) && kind && format && !party))
                fields.add(f);
        }
        return fields;
    }

    /**
     * The assignment the program proposes: a column of the same name (case and spaces don't count), for a field of
     * the kind also of its name in the editor, for the recipient of a letter also of its usual names. Without such a
     * column a date of the kind gets {@link #TODAY}, a data field {@link #INPUT}. The texts of a letter are always
     * {@link #INPUT}.
     *
     * @return For each field its column, see the class.
     */
    public static Map<String, Integer> assign(Layout layout, List<FieldDef> fields, List<String> columns) {
        FieldCatalog catalog = layout.fields();
        Map<String, Integer> assignment = new LinkedHashMap<>();
        for (FieldDef f : fields) {
            boolean data = FieldCatalog.DATA.equals(f.group);
            String name = catalog.name(f.id);
            int column = NONE;
            // The texts of a letter are typed: "Anrede" is the column of the form of address, not the salutation.
            if (letter(layout) && LETTER_TEXTS.contains(f.id)) {
                assignment.put(f.id, INPUT);
                continue;
            }
            List<String> names = new ArrayList<>(List.of(name));
            if (!data)
                names.add(f.id);
            names.addAll(RECIPIENT_COLUMNS.getOrDefault(f.id, List.of()));
            for (int i = 0; i < columns.size() && column == NONE; ++i) {
                String c = key(DataField.name(columns.get(i)));
                for (String n : names)
                    if (c.equals(key(n)))
                        column = i;
            }
            if (column == NONE && !data && f.format == FieldDef.Format.DATE)
                column = TODAY;
            else if (column == NONE && data)
                column = INPUT;
            assignment.put(f.id, column);
        }
        return assignment;
    }

    private static String key(String name) {
        return name.replaceAll("[\\s._-]", "").toLowerCase(Locale.ROOT);
    }

    /**
     * The values of a row.
     *
     * @param inputs   The values the user typed, by field id, see the class.
     * @param sender   The sender of a letter, null for another kind of document.
     * @param table    The data file, null if there is none yet: then only the inputs and today are filled in.
     * @param cells    The cells of the row, see {@link DataTable#rows()}; empty without a data file.
     * @param language The printed language.
     * @param today    The date for {@link #TODAY}.
     */
    public static Row row(Layout layout, Map<String, Integer> assignment, Map<String, String> inputs, Party sender,
                          DataTable table, List<Object> cells, Numbers numbers, Locale language, LocalDate today) {
        FieldCatalog catalog = layout.fields();
        DocumentContent content = new DocumentContent();
        List<String> errors = new ArrayList<>();
        LetterData d = null;
        if (letter(layout)) {
            // Sender and recipient as a letter prints them: address, greeting and the like.
            d = new LetterData();
            if (sender != null)
                d.sender.copyFrom(sender);
            recipient(d.recipient, d.sender, assignment, inputs, table, cells, errors);
            if (table != null && d.recipient.fullName() == null)
                errors.add(I18n.t("letter.check.recipient"));
            content = LetterRenderer.content(d, language);
        }
        // Texts that are typed may contain fields of the row: they are filled in when the row is read.
        List<FieldDef> typedTexts = new ArrayList<>();
        for (Map.Entry<String, Integer> a : assignment.entrySet()) {
            FieldDef f = catalog.field(a.getKey());
            int column = a.getValue();
            if (f == null || column == NONE || (letter(layout) && RECIPIENT.contains(f.id)))
                continue;
            if (column == TODAY) {
                content.put(f, today, language);
                continue;
            }
            if (column == INPUT) {
                String typed = inputs.get(f.id);
                if (f.format == FieldDef.Format.TEXT) {
                    typedTexts.add(f);
                    continue;
                }
                try {
                    Object value = value(typed, f.format, numbers);
                    if (value != null)
                        content.put(f, value, language);
                } catch (IllegalArgumentException e) {
                    errors.add(I18n.t("mailmerge.inputError", catalog.name(f.id), typed, Errors.reason(e)));
                }
                continue;
            }
            if (table == null)
                continue;
            Object cell = column < cells.size() ? cells.get(column) : null;
            try {
                Object value = value(cell, f.format, numbers);
                if (value != null)
                    content.put(f, value, language);
            } catch (IllegalArgumentException e) {
                errors.add(I18n.t("mailmerge.valueError", table.columns().get(column), cell, Errors.reason(e)));
            }
        }
        // Those without fields first, so that a typed text can use another one, e.g. a typed year.
        List<FieldDef> withFields = new ArrayList<>();
        Map<FieldDef, TextTemplate> parsed = new LinkedHashMap<>();
        for (FieldDef f : typedTexts) {
            String typed = inputs.get(f.id);
            if (typed == null || typed.isBlank())
                continue;
            try {
                TextTemplate t = TextTemplate.parse(typed, catalog.textFields());
                parsed.put(f, t);
                if (t.fields().isEmpty())
                    content.put(f, t.fill(content.values, content.dates, content.amounts, language), language);
                else
                    withFields.add(f);
            } catch (IllegalArgumentException e) {
                errors.add(I18n.t("mailmerge.inputError", catalog.name(f.id), typed, Errors.reason(e)));
            }
        }
        for (FieldDef f : withFields)
            content.put(f, parsed.get(f).fill(content.values, content.dates, content.amounts, language), language);
        if (d != null)
            letterTexts(d, assignment, inputs, content, language);
        return new Row(content, errors, d);
    }

    /**
     * Puts the date, the references and the texts of a row into its letter. A typed text that only has fields of the
     * letter is kept as it is, as the letter window keeps it, e.g. "{recipient.greeting}". Other texts are stored as
     * printed, with their brackets doubled so that the letter prints them as they are.
     */
    private static void letterTexts(LetterData d, Map<String, Integer> assignment, Map<String, String> inputs,
                                    DocumentContent content, Locale language) {
        d.date = content.dates.get("date");
        d.yourReference = content.values.get("yourReference");
        d.ourReference = content.values.get("ourReference");
        d.language = language.getLanguage();
        Map<String, FieldDef.Format> letterFields = FieldCatalog.of(LetterDocument.ID).textFields();
        Map<String, String> texts = new LinkedHashMap<>();
        for (String id : LETTER_TEXTS) {
            String text = null;
            String typed = assignment.getOrDefault(id, NONE) == INPUT ? inputs.get(id) : null;
            if (typed != null && !typed.isBlank()) {
                try {
                    TextTemplate.parse(typed, letterFields);
                    text = typed;
                } catch (IllegalArgumentException e) {
                    // A field of the data: as printed.
                }
            }
            String printed = content.values.get(id);
            if (text == null && printed != null)
                text = TextTemplate.escapeBrackets(printed);
            texts.put(id, text);
        }
        d.subject = texts.get("subject");
        d.salutation = texts.get("salutation");
        d.body = texts.get("body");
        d.closing = texts.get("closing");
        d.signer = texts.get("signer");
    }

    /**
     * The contacts of a business as data of a mail merge: a row per contact, a column per part of the recipient of a
     * letter. The names of the columns are among the usual ones, so the parts are assigned without the user.
     */
    public static DataTable contacts(List<Party> contacts) {
        List<String> columns = new ArrayList<>();
        for (String id : RECIPIENT)
            columns.add(I18n.t("mailmerge.contacts." + id));
        boolean german = "de".equals(I18n.getLocale().getLanguage());
        List<List<Object>> rows = new ArrayList<>();
        for (Party p : contacts) {
            String gender = p.formOfAddress == null ? null : switch (p.formOfAddress) {
                case FEMALE -> german ? "Frau" : "Ms";
                case MALE -> german ? "Herr" : "Mr";
                case NEUTRAL -> german ? "divers" : "diverse";
            };
            // In the order of RECIPIENT.
            List<Object> row = new ArrayList<>();
            for (String v : new String[]{p.name, gender, p.title, p.firstName, p.lastName, p.street, p.zip, p.city,
                    p.state, p.country, p.email, p.phone, p.customerId, p.greeting})
                row.add(v == null ? "" : v);
            rows.add(row);
        }
        return new DataTable(columns, rows);
    }

    /**
     * Sets the parts of the recipient of a letter from the row. A country left empty is that of the sender.
     */
    private static void recipient(Party p, Party sender, Map<String, Integer> assignment, Map<String, String> inputs,
                                  DataTable table, List<Object> cells, List<String> errors) {
        p.country = sender.country;
        for (String id : RECIPIENT) {
            int column = assignment.getOrDefault(id, NONE);
            Object cell;
            String source;
            if (column == INPUT) {
                cell = inputs.get(id);
                source = I18n.t("mailmerge." + id);
            } else if (column >= 0 && table != null) {
                cell = column < cells.size() ? cells.get(column) : null;
                source = table.columns().get(column);
            } else {
                continue;
            }
            String text = cell == null ? "" : (cell instanceof BigDecimal b ? b.toPlainString() : cell.toString())
                    .strip();
            if (text.isEmpty())
                continue;
            try {
                switch (id.substring("recipient.".length())) {
                    case "name" -> p.name = text;
                    case "gender" -> p.formOfAddress = formOfAddress(text);
                    case "title" -> p.title = text;
                    case "firstName" -> p.firstName = text;
                    case "lastName" -> p.lastName = text;
                    case "street" -> p.street = text;
                    case "zip" -> p.zip = text;
                    case "city" -> p.city = text;
                    case "state" -> p.state = text;
                    case "country" -> p.country = country(text);
                    case "email" -> p.email = text;
                    case "phone" -> p.phone = text;
                    case "customerId" -> p.customerId = text;
                    case "greeting" -> p.greeting = text;
                    default -> throw new IllegalStateException(id);
                }
            } catch (IllegalArgumentException e) {
                errors.add(I18n.t(column == INPUT ? "mailmerge.inputError" : "mailmerge.valueError", source, text,
                        Errors.reason(e)));
            }
        }
    }

    /**
     * The form of address of a text as an export has it: "Frau", "Herr", "divers", "w", "m", "d", "Mr" and the like.
     *
     * @throws IllegalArgumentException If it is none of them: it is not guessed.
     */
    static Party.FormOfAddress formOfAddress(String text) {
        String t = text.strip().replaceAll("\\.$", "").toLowerCase(Locale.ROOT);
        return switch (t) {
            case "frau", "f", "w", "weiblich", "female", "ms", "mrs", "miss" -> Party.FormOfAddress.FEMALE;
            case "herr", "m", "männlich", "maennlich", "male", "mr" -> Party.FormOfAddress.MALE;
            case "d", "x", "divers", "diverse", "neutral", "nonbinary", "non-binary" -> Party.FormOfAddress.NEUTRAL;
            default -> throw new IllegalArgumentException(I18n.t("mailmerge.noFormOfAddress"));
        };
    }

    /**
     * The code of a country: a code like "DE", or its name in German or English like "Deutschland".
     *
     * @throws IllegalArgumentException If it is no country.
     */
    static String country(String text) {
        String t = text.strip();
        for (String code : Locale.getISOCountries()) {
            Locale l = new Locale("", code);
            if (code.equalsIgnoreCase(t) || l.getDisplayCountry(Locale.GERMAN).equalsIgnoreCase(t)
                    || l.getDisplayCountry(Locale.ENGLISH).equalsIgnoreCase(t))
                return code;
        }
        throw new IllegalArgumentException(I18n.t("mailmerge.noCountry"));
    }

    /**
     * The value of a cell for a field of a format.
     *
     * @return A text, a {@link LocalDate} or a {@link BigDecimal}; null if the cell is empty.
     * @throws IllegalArgumentException If it is no date or amount, with a readable message.
     */
    static Object value(Object cell, FieldDef.Format format, Numbers numbers) {
        if (cell == null || cell.toString().isBlank())
            return null;
        return switch (format) {
            case DATE -> cell instanceof LocalDate d ? d : date(cell.toString().strip(), numbers);
            case AMOUNT -> cell instanceof BigDecimal b ? amount(b) : amount(cell.toString(), numbers);
            default -> cell instanceof BigDecimal b ? b.toPlainString() : cell.toString();
        };
    }

    private static LocalDate date(String text, Numbers numbers) {
        try {
            if (text.matches("\\d{4}-\\d{2}-\\d{2}"))
                return LocalDate.parse(text);
            return LocalDate.parse(text, numbers == Numbers.GERMAN ? GERMAN_DATE : ENGLISH_DATE);
        } catch (DateTimeException e) {
            throw new IllegalArgumentException(I18n.t(numbers == Numbers.GERMAN ? "mailmerge.noDate.de"
                    : "mailmerge.noDate.en"));
        }
    }

    /**
     * An amount written as text. The separators must be those of the format, the groups of thousands complete, so
     * that "1.500" is never read as 1.5 or 1500 by mistake. A currency at the start or end is left out.
     */
    private static BigDecimal amount(String text, Numbers numbers) {
        String s = text.replaceAll("[\\s\\u00a0\\u202f]", "").replaceAll("^(€|EUR|\\$|USD|CHF|£)|(€|EUR|\\$|USD|CHF|£)$", "");
        boolean german = numbers == Numbers.GERMAN;
        String group = german ? "\\." : ",";
        String decimal = german ? "," : "\\.";
        if (!s.matches("-?(\\d{1,3}(" + group + "\\d{3})+|\\d+)(" + decimal + "\\d+)?"))
            throw new IllegalArgumentException(I18n.t(german ? "mailmerge.noAmount.de" : "mailmerge.noAmount.en"));
        s = s.replaceAll(group, "");
        if (german)
            s = s.replace(',', '.');
        return amount(new BigDecimal(s));
    }

    private static BigDecimal amount(BigDecimal value) {
        if (value.stripTrailingZeros().scale() > MAX_DECIMALS)
            throw new IllegalArgumentException(I18n.t("mailmerge.decimals", MAX_DECIMALS));
        return value;
    }

    /**
     * The format of a data field for the values of a column: a date if all are dates, an amount if all are numbers
     * with two decimals (a postcode or a customer number stays a text), else a text.
     */
    public static FieldDef.Format guess(List<Object> values) {
        boolean any = false, dates = true, amounts = true;
        for (Object v : values) {
            if (v == null || v.toString().isBlank())
                continue;
            any = true;
            String s = v.toString().strip();
            dates &= v instanceof LocalDate || s.matches("\\d{4}-\\d{2}-\\d{2}|\\d{1,2}\\.\\d{1,2}\\.\\d{4}|\\d{1,2}/\\d{1,2}/\\d{4}");
            amounts &= (v instanceof BigDecimal b && b.scale() == 2) || s.matches("-?[\\d.,]*\\d[.,]\\d{2}");
        }
        if (!any)
            return FieldDef.Format.TEXT;
        return dates ? FieldDef.Format.DATE : amounts ? FieldDef.Format.AMOUNT : FieldDef.Format.TEXT;
    }

    /**
     * Data fields for the columns of a data file that have no field yet: no field is assigned to the column, and no
     * data field of the layout has its name. The format is the one the values suggest, see {@link #guess}.
     *
     * @param used The columns that fill a field, see the assignment; empty to compare the names only.
     */
    public static List<DataField> missingDataFields(Layout layout, DataTable table, Collection<Integer> used) {
        Set<String> names = new HashSet<>();
        for (DataField d : layout.data)
            names.add(d.name().toLowerCase(Locale.ROOT));
        List<DataField> fields = new ArrayList<>();
        for (int c = 0; c < table.columns().size(); ++c) {
            String name = DataField.name(table.columns().get(c));
            if (name.isEmpty() || used.contains(c) || !names.add(name.toLowerCase(Locale.ROOT)))
                continue;
            List<Object> values = new ArrayList<>();
            for (List<Object> row : table.rows())
                values.add(c < row.size() ? row.get(c) : null);
            fields.add(new DataField(name, guess(values)));
        }
        return fields;
    }

    /**
     * Prepares the layout of a new general template for a mail merge: a data field for each column of the data file,
     * and in the text area a text to start with instead of the title and the text of the general kind. The text may go
     * on on the next page and shows how a field is written.
     *
     * @param table The data file, null if none is chosen yet: then there are no data fields.
     */
    public static void startLayout(Layout layout, DataTable table) {
        if (table != null)
            layout.data.addAll(missingDataFields(layout, table, List.of()));
        String example = null;
        for (DataField d : layout.data)
            if (example == null && d.format() == FieldDef.Format.TEXT)
                example = "{" + d.id() + "}";
        if (example == null && !layout.data.isEmpty())
            example = "{" + layout.data.get(0).id() + "}";
        Element text = new Element();
        text.type = Element.Type.TEXT;
        text.template = true;
        text.split = true;
        text.text.put("", example == null
                ? I18n.t("mailmerge.new.text.noFields", I18n.t("layoutEditor.add"), I18n.t("layoutEditor.group.data"),
                I18n.t("layoutEditor.dataFields"))
                : I18n.t("mailmerge.new.text", I18n.t("template.text.insert"), example));
        layout.parts.removeIf(e -> e.type == Element.Type.FIELD && ("title".equals(e.id) || "body".equals(e.id)));
        layout.parts.add(0, text);
    }

    /**
     * Puts placeholders for the data fields without a value into a content, e.g. of the editor's sample: the name in
     * angle quotes, a date and an amount.
     */
    public static void sample(Layout layout, DocumentContent content, Locale language) {
        FieldCatalog catalog = layout.fields();
        for (DataField d : layout.data) {
            if (content.values.containsKey(d.id()))
                continue;
            Object value = switch (d.format()) {
                case DATE -> LocalDate.of(2026, 3, 2);
                case AMOUNT -> new BigDecimal("1234.50");
                default -> "\u2039" + d.name() + "\u203a";
            };
            content.put(catalog.field(d.id()), value, language);
        }
    }

    /**
     * A row or a range of rows: 3, 1-4 or 10-.
     */
    private static final Pattern ROW_RANGE = Pattern.compile("(\\d+)(?:\\s*(-)\\s*(\\d*))?");

    /**
     * The rows to print, as the dialog counts them (from 1, without the row of the column names): numbers and ranges,
     * separated by commas, like the pages of a print dialog, e.g. "1-4,7,10-"; a range without end goes to the last
     * row. Blank for none.
     *
     * @param count The number of rows of the data.
     * @return The indexes of the rows, from 0, in order, each once.
     * @throws IllegalArgumentException If it is no such list, or a row isn't in the data; with a message for the user.
     */
    public static List<Integer> rows(String spec, int count) {
        TreeSet<Integer> rows = new TreeSet<>();
        if (spec.isBlank())
            return new ArrayList<>();
        for (String part : spec.split(",")) {
            String p = part.strip();
            Matcher m = ROW_RANGE.matcher(p);
            if (!m.matches())
                throw new IllegalArgumentException(I18n.t("mailmerge.rows.bad", spec));
            int from = Integer.parseInt(m.group(1));
            int to = m.group(2) == null ? from : m.group(3).isEmpty() ? count : Integer.parseInt(m.group(3));
            if (from < 1 || from > to)
                throw new IllegalArgumentException(I18n.t("mailmerge.rows.bad", spec));
            if (to > count)
                throw new IllegalArgumentException(I18n.t("mailmerge.rows.beyond", p, count));
            for (int r = from; r <= to; ++r)
                rows.add(r - 1);
        }
        return new ArrayList<>(rows);
    }

    /**
     * The checked rows as {@link #rows} reads them, e.g. "1-4,7".
     */
    public static String ranges(List<Boolean> checked) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < checked.size(); ++i) {
            if (!checked.get(i))
                continue;
            int end = i;
            while (end + 1 < checked.size() && checked.get(end + 1))
                ++end;
            if (!b.isEmpty())
                b.append(',');
            b.append(i + 1);
            if (end > i)
                b.append('-').append(end + 1);
            i = end;
        }
        return b.toString();
    }

    /**
     * The name of the file of a row the program proposes: the name of the template and the first data field, the
     * recipient for a letter.
     *
     * @param stem The name of the template file without ".pdf".
     */
    public static String defaultPattern(Layout layout, String stem) {
        String name = TextTemplate.escapeBrackets(stem);
        if (LetterDocument.ID.equals(layout.document))
            return name + " {recipient.name}";
        return layout.data.isEmpty() ? name : name + " {" + layout.data.get(0).id() + "}";
    }

    /**
     * Checks the name of the files of the rows, see {@link #fileName}.
     *
     * @throws IllegalArgumentException If it has an error, with a readable message.
     */
    public static void checkFileName(String pattern, Layout layout) {
        if (pattern.isBlank())
            throw new IllegalArgumentException(I18n.t("mailmerge.fileName.empty"));
        TextTemplate.parse(pattern, layout.fields().textFields());
    }

    /**
     * The name of the file of a row: the pattern with the fields of the row filled in, characters a file name can't
     * have replaced by "_", with ".pdf".
     *
     * @param pattern A text with fields, e.g. <code>{data.Nummer} {data.Name}</code>; see {@link TextTemplate}.
     * @return The name, empty if the pattern gives nothing.
     */
    public static String fileName(String pattern, Layout layout, DocumentContent content, Locale language) {
        String name = TextTemplate.parse(pattern, layout.fields().textFields())
                .fill(content.values, content.dates, content.amounts, language);
        name = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").replaceAll("\\s+", " ").strip();
        // Windows removes dots and spaces at the end.
        name = name.replaceAll("[. ]+$", "");
        if (name.toLowerCase(Locale.ROOT).endsWith(".pdf"))
            name = name.substring(0, name.length() - 4);
        return name.isEmpty() ? "" : name + ".pdf";
    }

    /**
     * Makes the pages of a row. If it needs a following page and the template doesn't say where it comes from, it is
     * an empty page; a note says so.
     */
    public static TemplateEngine.Result render(byte[] letterhead, Layout layout, DocumentContent content,
                                               Locale language, PdfStandardProfile level) throws IOException {
        TemplateEngine.Result r = TemplateEngine.render(letterhead, layout, content, language, level);
        if (!r.choiceNeeded())
            return r;
        Layout blank = Layout.fromJson(layout.toJson());
        blank.continuation = Layout.Continuation.BLANK;
        r = TemplateEngine.render(letterhead, blank, content, language, level);
        List<Problem> problems = new ArrayList<>(r.problems());
        problems.add(new Problem(Problem.Severity.INFO, I18n.t("mailmerge.blankFollowing"), null));
        return new TemplateEngine.Result(r.pdf(), r.pageCount(), problems, false, r.placements(), r.pictures());
    }
}
