package com.bw.ardenner.invoice;

import com.bw.ardenner.I18n;
import com.bw.ardenner.template.DocumentContent;
import com.bw.ardenner.template.Problem;
import com.bw.ardenner.template.TextTemplate;
import com.bw.ardenner.template.model.Layout;

import java.time.LocalDate;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Finds the values of an invoice that are only in the XML: the layout has no field for them, so the buyer doesn't see
 * them on the pages.
 */
final class UnprintedValues {

    /**
     * The values of the invoice itself. Those of the parties are left out: most of the seller is on the letterhead, and
     * not everything about the buyer is meant for the pages. Only the VAT ID of the buyer may have to be there.
     */
    private static final List<String> FIELDS = List.of("number", "issueDate", "deliveryDate", "period",
            "buyerReference", "note", "lines", "totals", "vatExemptionReason", "dueDate", "paymentTerms",
            "paymentReference");

    private UnprintedValues() {
    }

    /**
     * @param buyerVatId If the VAT ID of the buyer has to be on the pages, see {@link InvoiceData#needsBuyerVatId()}.
     * @return A warning that names all values that are not printed, empty if there are none.
     */
    static List<Problem> check(Layout layout, DocumentContent content, boolean buyerVatId) {
        Set<String> used = TextTemplate.usedFields(layout);
        String texts = texts(content, used);
        List<String> missing = new ArrayList<>();
        List<String> fields = new ArrayList<>(FIELDS);
        if (buyerVatId)
            fields.add("buyer.vatId");
        for (String id : fields) {
            String value = content.values.get(id);
            boolean shown = used.contains(id) || switch (id) {
                case "lines", "totals" -> !content.blocks.containsKey(id) || content.blocks.get(id).isEmpty();
                case "issueDate", "deliveryDate" -> value == null || names(texts, content.dates.get(id), true);
                case "dueDate" -> value == null || names(texts, content.dates.get(id), true)
                        || namesDaysUntilDue(texts, content);
                case "period" -> isShown("periodStart", content, used, texts)
                        && isShown("periodEnd", content, used, texts);
                // Without a reference of its own it is the number. Next to a payment code it is reported with the code.
                case "paymentReference" -> value == null || value.equals(content.values.get("number"))
                        || used.contains("paymentCode") && content.values.containsKey("paymentCode")
                        || texts.contains(value);
                default -> value == null || texts.contains(value);
            };
            if (!shown)
                missing.add(id);
        }
        if (missing.isEmpty())
            return List.of();
        String names = String.join(", ", missing.stream().map(layout.fields()::name).toList());
        return List.of(new Problem(Problem.Severity.WARNING, I18n.t("template.notPrinted", names), missing.get(0)));
    }

    /**
     * The printed texts of the user. They may name a value themselves, e.g. "Payable by 7 January 2027".
     */
    private static String texts(DocumentContent content, Set<String> used) {
        StringBuilder texts = new StringBuilder();
        for (String id : List.of("note", "paymentTerms"))
            if (used.contains(id))
                texts.append(content.values.getOrDefault(id, "")).append('\n');
        if (used.contains("lines") && content.blocks.get("lines") instanceof ItemsTable items)
            for (Map<ItemsTable.Column, String> row : items.rows())
                texts.append(row.getOrDefault(ItemsTable.Column.NAME, "")).append('\n');
        return texts.toString();
    }

    /**
     * Whether the start or the end of the period is printed. For a text the month is enough, e.g. "Services in December
     * 2026".
     */
    private static boolean isShown(String end, DocumentContent content, Set<String> used, String texts) {
        LocalDate date = content.dates.get(end);
        return date == null || used.contains(end) || names(texts, date, true) || names(texts, date, false);
    }

    /**
     * True if a text has the date, in any of the usual forms: 07.01.2027, 7. Januar 2027, January 7, 2027, 1/7/27 or
     * 2027-01-07.
     *
     * @param withDay False for the month alone, e.g. January 2027 or 01/2027, but not as a part of a date.
     */
    private static boolean names(String texts, LocalDate date, boolean withDay) {
        StringBuilder month = new StringBuilder("(?:0?" + date.getMonthValue());
        for (Locale language : List.of(I18n.getLocale(), Locale.GERMAN, Locale.ENGLISH)) {
            String name = date.getMonth().getDisplayName(TextStyle.FULL, language);
            month.append('|').append(Pattern.quote(name.substring(0, Math.min(3, name.length())))).append("\\p{L}*");
        }
        month.append(')');
        String year = "(?:" + date.getYear() + "|" + String.format(Locale.ROOT, "%02d", date.getYear() % 100) + ")";
        String day = "0?" + date.getDayOfMonth();
        String gap = "[\\s\\h./,-]+";
        String form = withDay
                ? day + gap + month + gap + year + "|" + month + gap + day + gap + year + "|" + year + gap + month + gap + day
                : "(?<!\\d[\\s\\h./-]{1,2})" + month + gap + year + "|" + year + gap + month + "(?![./-]\\d)";
        return Pattern.compile("(?<!\\d)(?:" + form + ")(?!\\d)", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE)
                .matcher(texts).find();
    }

    /**
     * True if a text has the days until the invoice is due, e.g. "14 Tage" or "within 14 days".
     */
    private static boolean namesDaysUntilDue(String texts, DocumentContent content) {
        LocalDate issued = content.dates.get("issueDate");
        return issued != null && Pattern.compile("(?<!\\d)" + ChronoUnit.DAYS.between(issued, content.dates.get("dueDate"))
                + "[\\s\\h]+(?:Tag|day)", Pattern.CASE_INSENSITIVE).matcher(texts).find();
    }
}
