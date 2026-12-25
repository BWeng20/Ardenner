package com.bw.ardenner.invoice;

import com.bw.ardenner.I18n;
import com.bw.ardenner.Log;
import org.mustangproject.validator.ESeverity;
import org.mustangproject.validator.ValidationResultItem;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.Locator;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

import javax.xml.parsers.SAXParserFactory;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Turns the messages of the validator into findings anybody can act on: in the language of the user interface, with the
 * names and values of the invoice, and each problem once. The validator uses several sets of rules, so it reports many
 * problems in two or three ways, most of them in English or as a rule about the structure of the XML.
 */
final class CheckMessages {

    /**
     * A finding while it is put together.
     */
    private static final class Draft {
        boolean error;
        /**
         * The rule as the validator names it, e.g. "BR-02", and as the texts do ("BR-2"). Empty if it has no name.
         */
        String rule = "";
        String base = "";
        String text;
        final List<String> terms = new ArrayList<>();
        /**
         * The place in the invoice, null if it is about the file.
         */
        Element at;
        /**
         * The lines or, for the PDF, the pages it is about: their numbers, and how the invoice names the lines.
         */
        final Map<Integer, String> lines = new TreeMap<>();
        final Map<Integer, String> pages = new TreeMap<>();
        /**
         * It is about the PDF.
         */
        boolean pdf;
        /**
         * An amount doesn't fit to the others.
         */
        boolean amounts;
        /**
         * It says that a value is missing or empty: a business rule about the same value says it better.
         */
        boolean structure;
        /**
         * Something that isn't expected here. Everything the profile doesn't have is one finding.
         */
        boolean unused;
        /**
         * The terms the schema expected instead.
         */
        final List<String> expected = new ArrayList<>();
    }

    /**
     * How many lines, pages or parts a text names.
     */
    private static final int MAX_NAMED = 6;
    /**
     * How much of a value a text shows.
     */
    private static final int MAX_VALUE = 60;
    /**
     * A longer number of a line isn't used as its name.
     */
    private static final int MAX_LINE_ID = 12;

    private static final Pattern RULE = Pattern.compile("^\\[([A-Z][\\w-]+)]\\s*-?\\s*");
    private static final Pattern TERM = Pattern.compile("\\b(B[TG]-(?:X-)?\\d+(?:-\\d+)?)\\b");
    private static final Pattern LOCATION_STEP = Pattern.compile(
            "/(?:\\*:|[\\w-]+:)?([A-Za-z]\\w*)(?:\\[namespace-uri\\(\\)='[^']*'])?(?:\\[(\\d+)])?");
    /**
     * The rules of the profile EXTENDED that replace one of EN 16931, e.g. "BR-FXEXT-S-08b" or "BR-FXEXT-CO-15". One is
     * spelled "BR-FXEXT-S08b".
     */
    private static final Pattern EXTENDED_RULE = Pattern.compile(
            "BR-FXEXT-(?:BR-(\\d+)(?:-\\d)?|([A-Z]{1,2})-?0*(\\d+)(?:[a-z]+)?)");
    private static final Pattern SUMS = Pattern.compile("BR-CO-1[0-7]|BR-(?:S|Z|E|AE|IC|G|IG|IP|O)-8"
            + "|BR-(?:S|IG|IP)-9|PEPPOL-EN16931-R(?:040|046|120)|BR-DEX-[29]|BR-FXEXT-8");

    // The forms of the texts that are only about the structure.
    private static final Pattern NOT_ALLOWED = Pattern.compile(
            "Value of '(@?)(?:\\w+:)?(\\w+)(?:\\[.*])?' is not allowed\\.");
    private static final Pattern OCCURS = Pattern.compile("Element (?:variant )?'(?:\\w+:)?(\\w+).*' (?:must|may) occur .*");
    private static final Pattern NEEDS_ATTRIBUTE = Pattern.compile("Attribute '@(\\w+)' is required in this context\\.");
    private static final Pattern NOT_USED = Pattern.compile("(?:Element (?:variant )?|Attribute )'?(@?)(?:\\w+:)?(\\w+).*marked as not used.*");
    private static final Pattern NOT_PRESENT = Pattern.compile(
            "(?i)(?:.*(?:should|shall) not include (?:(?:the|an?) )?(.+?)|(.+?) ?(?:should not be present|shall not be used))\\.?");
    private static final Pattern ONLY_ONCE = Pattern.compile("(?i)only one |at most once|maximum once|exactly once");
    /**
     * The rules about codes in an attribute.
     */
    private static final Map<String, String> CODE_ATTRIBUTES = Map.ofEntries(Map.entry("BR-CL-3", "currencyID"),
            Map.entry("BR-CL-7", "schemeID"), Map.entry("BR-CL-10", "schemeID"), Map.entry("BR-CL-11", "schemeID"),
            Map.entry("BR-CL-13", "listID"), Map.entry("BR-CL-21", "schemeID"), Map.entry("BR-CL-23", "unitCode"),
            Map.entry("BR-CL-24", "mimeCode"), Map.entry("BR-CL-25", "schemeID"), Map.entry("BR-CL-26", "schemeID"),
            Map.entry("BR-DEX-1", "mimeCode"), Map.entry("BR-DEX-4", "schemeID"), Map.entry("BR-DEX-5", "schemeID"),
            Map.entry("BR-DEX-6", "schemeID"), Map.entry("BR-DEX-7", "schemeID"), Map.entry("BR-DEX-8", "schemeID"));
    /**
     * Rules that say the same. The first one stays.
     */
    private static final List<List<String>> SAME = List.of(
            List.of("BR-61", "BR-50", "CII-SR-470", "BR-DE-23-a", "BR-DE-19"),
            List.of("BR-CO-17", "BR-S-9", "BR-IG-9", "BR-IP-9"),
            List.of("BR-33", "BR-CO-21"),
            List.of("BR-38", "BR-CO-22"),
            List.of("BR-42", "BR-CO-23"),
            List.of("BR-44", "BR-CO-24"),
            List.of("BR-32", "BR-37", "CII-SR-471"),
            List.of("PEPPOL-EN16931-R043", "PEPPOL-EN16931-R043-1", "PEPPOL-EN16931-R043-2", "CII-SR-463"),
            List.of("PEPPOL-EN16931-R044", "CII-SR-119"),
            List.of("BR-55", "UBL-SR-7"),
            List.of("BR-64", "CII-SR-46"),
            List.of("BR-CL-1", "BR-DE-17"),
            List.of("BR-DE-6", "BR-DE-27"),
            List.of("BR-DE-7", "BR-DE-28"),
            List.of("BR-S-2", "BR-S-3", "BR-S-4", "BR-Z-2", "BR-Z-3", "BR-Z-4", "BR-E-2", "BR-E-3", "BR-E-4",
                    "BR-IG-2", "BR-IG-3", "BR-IG-4", "BR-IP-2", "BR-IP-3", "BR-IP-4", "BR-DE-16"),
            List.of("BR-AE-2", "BR-AE-3", "BR-AE-4"),
            List.of("BR-IC-2", "BR-IC-3", "BR-IC-4"),
            List.of("BR-G-2", "BR-G-3", "BR-G-4"),
            List.of("BR-DE-29", "PEPPOL-EN16931-R061"),
            List.of("BR-48", "BR-DE-14"),
            List.of("BR-DE-18-a", "CII-SR-453"));
    /**
     * Rules that have the text of another one.
     */
    private static final Map<String, String> SAME_TEXT = Map.ofEntries(Map.entry("CII-SR-470", "BR-61"),
            Map.entry("CII-SR-471", "BR-32"), Map.entry("CII-SR-46", "BR-64"), Map.entry("UBL-SR-7", "BR-55"),
            Map.entry("CII-SR-463", "PEPPOL-EN16931-R043"), Map.entry("PEPPOL-EN16931-R043-1", "PEPPOL-EN16931-R043"),
            Map.entry("PEPPOL-EN16931-R043-2", "PEPPOL-EN16931-R043"),
            Map.entry("CII-SR-119", "PEPPOL-EN16931-R044"), Map.entry("UBL-SR-47", "CII-SR-467"),
            Map.entry("UBL-SR-20", "UBL-SR-19"), Map.entry("UBL-SR-21", "UBL-SR-19"));
    /**
     * The rules for CII that a value occurs only once, with the business term of the value.
     */
    private static final Map<String, String> ONCE_CII = Map.ofEntries(Map.entry("CII-SR-3", "BT-23"),
            Map.entry("CII-SR-9", "BT-24"), Map.entry("CII-SR-10", "BT-24"), Map.entry("CII-SR-14", "BT-3"),
            Map.entry("CII-SR-30", "BT-22"), Map.entry("CII-SR-39", "BT-127"), Map.entry("CII-SR-40", "BT-127"),
            Map.entry("CII-SR-69", "BT-160"), Map.entry("CII-SR-72", "BT-161"), Map.entry("CII-SR-90", "BT-159"),
            Map.entry("CII-SR-439", "BT-146"), Map.entry("CII-SR-440", "BT-147"), Map.entry("CII-SR-441", "BT-146"),
            Map.entry("CII-SR-449", "BT-71"), Map.entry("CII-SR-450", "BT-46"), Map.entry("CII-SR-451", "BT-60"),
            Map.entry("CII-SR-452", "BT-20"), Map.entry("CII-SR-453", "BT-20"), Map.entry("CII-SR-454", "BG-30"),
            Map.entry("CII-SR-455", "BG-6"), Map.entry("CII-SR-456", "BG-9"), Map.entry("CII-SR-457", "BT-17"),
            Map.entry("CII-SR-458", "BT-18"), Map.entry("CII-SR-459", "BT-34"), Map.entry("CII-SR-460", "BT-49"),
            Map.entry("CII-SR-461", "BT-7"));
    /**
     * The same for UBL.
     */
    private static final Map<String, String> ONCE_UBL = Map.ofEntries(Map.entry("UBL-SR-1", "BT-12"),
            Map.entry("UBL-SR-2", "BT-15"),
            Map.entry("UBL-SR-3", "BT-16"), Map.entry("UBL-SR-4", "BT-18"), Map.entry("UBL-SR-5", "BT-20"),
            Map.entry("UBL-SR-6", "BG-3"), Map.entry("UBL-SR-8", "BG-14"), Map.entry("UBL-SR-9", "BT-27"),
            Map.entry("UBL-SR-10", "BT-28"), Map.entry("UBL-SR-11", "BT-30"), Map.entry("UBL-SR-12", "BT-31"),
            Map.entry("UBL-SR-13", "BT-32"), Map.entry("UBL-SR-14", "BT-33"), Map.entry("UBL-SR-15", "BT-44"),
            Map.entry("UBL-SR-16", "BT-46"), Map.entry("UBL-SR-17", "BT-47"), Map.entry("UBL-SR-18", "BT-48"),
            Map.entry("UBL-SR-22", "BT-62"), Map.entry("UBL-SR-23", "BT-63"), Map.entry("UBL-SR-24", "BG-13"),
            Map.entry("UBL-SR-25", "BT-70"), Map.entry("UBL-SR-26", "BT-83"), Map.entry("UBL-SR-27", "BT-81"),
            Map.entry("UBL-SR-28", "BT-89"), Map.entry("UBL-SR-29", "BT-90"), Map.entry("UBL-SR-30", "BT-97"),
            Map.entry("UBL-SR-31", "BT-104"), Map.entry("UBL-SR-32", "BT-120"), Map.entry("UBL-SR-33", "BT-123"),
            Map.entry("UBL-SR-34", "BT-127"), Map.entry("UBL-SR-35", "BT-132"), Map.entry("UBL-SR-36", "BG-26"),
            Map.entry("UBL-SR-37", "BT-147"), Map.entry("UBL-SR-39", "BT-11"), Map.entry("UBL-SR-40", "BT-45"),
            Map.entry("UBL-SR-45", "BT-9"), Map.entry("UBL-SR-46", "BT-82"), Map.entry("UBL-SR-49", "BT-8"),
            Map.entry("UBL-SR-50", "BT-154"), Map.entry("UBL-SR-52", "BT-128"));
    /**
     * Terms of which one is enough: if one is there, none of them is missing.
     */
    private static final List<Set<String>> ONE_OF = List.of(Set.of("BT-31", "BT-32", "BT-63"),
            Set.of("BT-47", "BT-48"), Set.of("BT-9", "BT-20"));
    /**
     * What the schema of UBL demands, with the business term.
     */
    private static final Map<String, String> UBL_MANDATORY = Map.ofEntries(Map.entry("Invoice/ID", "BT-1"),
            Map.entry("CreditNote/ID", "BT-1"), Map.entry("Invoice/IssueDate", "BT-2"),
            Map.entry("CreditNote/IssueDate", "BT-2"), Map.entry("Invoice/AccountingSupplierParty", "BG-4"),
            Map.entry("CreditNote/AccountingSupplierParty", "BG-4"),
            Map.entry("Invoice/AccountingCustomerParty", "BG-7"),
            Map.entry("CreditNote/AccountingCustomerParty", "BG-7"),
            Map.entry("Invoice/LegalMonetaryTotal", "BG-22"), Map.entry("CreditNote/LegalMonetaryTotal", "BG-22"),
            Map.entry("Invoice/InvoiceLine", "BG-25"), Map.entry("CreditNote/CreditNoteLine", "BG-25"),
            Map.entry("InvoiceLine/ID", "BT-126"), Map.entry("CreditNoteLine/ID", "BT-126"),
            Map.entry("InvoiceLine/LineExtensionAmount", "BT-131"),
            Map.entry("CreditNoteLine/LineExtensionAmount", "BT-131"), Map.entry("InvoiceLine/Item", "BG-31"),
            Map.entry("CreditNoteLine/Item", "BG-31"), Map.entry("Price/PriceAmount", "BT-146"),
            Map.entry("LegalMonetaryTotal/PayableAmount", "BT-115"),
            Map.entry("PaymentMeans/PaymentMeansCode", "BT-81"), Map.entry("TaxTotal/TaxAmount", "BT-110"),
            Map.entry("TaxSubtotal/TaxAmount", "BT-117"));

    /**
     * A failure of the PDF/A check in the report: the standard, clause and test, the text, and where it is.
     */
    private static final Pattern PDFA_FAILURE = Pattern.compile("specification=([^,\\]]*), clause=([\\d.]+), "
            + "testNumber=(\\d+)], status=failed, message=(.*?), location=Location \\[(.*?)], locationContext=");
    private static final Pattern PAGE = Pattern.compile("pages\\[(\\d+)]");

    /**
     * The invoice as it is in the file, null if there is none that can be read.
     */
    private final byte[] xml;
    private final Element file;
    private final CiiConverter converter;
    /**
     * The invoice in CII, with the business terms of its values and their paths without indices.
     */
    private final Element cii;
    private final Map<Element, String> terms = new LinkedHashMap<>();
    private final Map<Element, String> paths = new LinkedHashMap<>();

    private final List<Draft> drafts = new ArrayList<>();
    private boolean notPdfa3;

    /**
     * @param items  The results of the validator.
     * @param report Its report: the result of the PDF/A check is only there.
     * @param xml    The invoice, null if there is none.
     */
    static List<InvoiceFinding> findings(List<ValidationResultItem> items, String report, byte[] xml) {
        CheckMessages c = new CheckMessages(xml);
        for (ValidationResultItem item : items)
            c.add(item);
        c.addPdfa(report);
        return c.result();
    }

    private CheckMessages(byte[] xml) {
        this.xml = xml;
        Document document = null;
        try {
            if (xml != null)
                document = CiiXml.parseXml(xml);
        } catch (IOException e) {
            // The validator says so too.
            Log.debug("No XML: %s", e.getMessage());
        }
        file = document == null ? null : document.getDocumentElement();
        converter = document == null ? null : CiiConverter.convert(document);
        cii = converter == null ? file : converter.cii.getDocumentElement();
        if (cii == null)
            return;
        for (InvoiceData.XmlField f : InvoiceData.fields(cii.getOwnerDocument())) {
            paths.put(f.element, plain(f.path()));
            String term = BusinessTerms.idOf(f.path(), f.element);
            if (term != null)
                terms.put(f.element, term);
        }
    }

    // ---------------------------------------------------------------- the messages

    private void add(ValidationResultItem item) {
        String message = EInvoice.cleanMessage(item.getMessage()).replaceFirst(" \\[ID [^]]*]$", "");
        Draft d = new Draft();
        d.error = item.getSeverity() != ESeverity.warning;
        if (item.getLocation() == null || file == null) {
            aboutFile(d, item.getSection(), message);
        } else {
            Matcher m = RULE.matcher(message);
            if (m.find()) {
                d.rule = m.group(1);
                message = message.substring(m.end());
            } else if (item.getID() != null && !message.contains("marked as not used")) {
                // These have no id, the validator gives them that of the message before.
                d.rule = item.getID();
            }
            d.base = base(d.rule);
            aboutInvoice(d, locate(item.getLocation()), message);
        }
        if (d.at != null && (d.terms.isEmpty() || isInLine(d.terms.get(0)))) {
            Element line = lineOf(d.at);
            if (line != null)
                d.lines.put(number(line), lineName(line));
        }
        drafts.add(d);
    }

    /**
     * The id of a rule as the texts have it: without leading zeros, and the one of EN 16931 for those that only replace
     * it.
     */
    private static String base(String rule) {
        String r = rule.replaceAll("-0+(?=\\d)", "-");
        Matcher m = EXTENDED_RULE.matcher(r);
        if (m.matches())
            r = "BR-" + (m.group(1) != null ? m.group(1) : m.group(2) + "-" + m.group(3));
        // The categories L (Canary Islands) and M (Ceuta and Melilla) have two names.
        return r.replace("BR-AF-", "BR-IG-").replace("BR-AG-", "BR-IP-");
    }

    private static String textOf(String base) {
        String rule = SAME_TEXT.getOrDefault(base, base);
        String text = BusinessTerms.rule(rule);
        return text != null ? text : I18n.has("rule." + rule) ? I18n.t("rule." + rule) : null;
    }

    /**
     * @param in The place in the file.
     */
    private void aboutInvoice(Draft d, Element in, String message) {
        d.at = inCii(in);
        String text = textOf(d.base);
        Matcher m;
        if (d.base.startsWith("BR-CL-") || CODE_ATTRIBUTES.containsKey(d.base)) {
            wrongValue(d, in, CODE_ATTRIBUTES.get(d.base));
        } else if ((m = NOT_ALLOWED.matcher(message)).matches()) {
            Element child = CiiXml.find(in, m.group(2));
            wrongValue(d, child == null ? in : child, m.group(1).isEmpty() ? null : m.group(2));
        } else if (d.base.startsWith("BR-DEC-") || d.base.equals("UBL-DT-1")) {
            decimals(d, in, message);
        } else if (d.base.equals("PEPPOL-EN16931-R008")) {
            d.structure = true;
            takeTerm(d, in);
            d.text = I18n.t("finding.empty", label(in));
        } else if (message.contains("shall be YYYYMMDD")) {
            takeTerm(d, in);
            d.text = I18n.t("finding.date", label(in), shorten(in.getTextContent()));
        } else if (text != null) {
            rule(d, text);
        } else if ((m = NEEDS_ATTRIBUTE.matcher(message)).matches()) {
            d.structure = true;
            takeTerm(d, in);
            String attribute = d.terms.isEmpty() ? null : BusinessTerms.attributeOf(d.terms.get(0), m.group(1));
            if (attribute != null)
                d.terms.add(0, attribute);
            d.text = I18n.t("finding.attribute", label(in), m.group(1));
        } else if ((m = OCCURS.matcher(message)).matches()) {
            occurs(d, in, m.group(1));
        } else if ((m = NOT_USED.matcher(message)).matches()) {
            d.unused = true;
            Element child = m.group(1).isEmpty() ? CiiXml.find(in, m.group(2)) : null;
            takeTerm(d, child == null ? in : child);
            d.text = m.group(1).isEmpty() ? label(child == null ? in : child) : label(in) + ", " + m.group(2);
        } else if ((m = NOT_PRESENT.matcher(message)).matches() && !message.contains("simultaneously")) {
            d.unused = true;
            String part = m.group(1) != null ? m.group(1) : m.group(2);
            // Those of CII name only the element, those of UBL all from the root.
            d.text = m.group(1) != null || part.contains("/") || in == file ? part.replace(' ', '/')
                    : in.getLocalName() + "/" + part;
        } else if (ONLY_ONCE.matcher(message).find()) {
            tooOften(d, in, message);
        } else {
            // No text of our own, e.g. for the rules of France.
            d.text = message;
            d.terms.addAll(termsIn(message));
        }
    }

    /**
     * A code that isn't in its list.
     *
     * @param attribute The attribute with the code, null if it is the value itself.
     */
    private void wrongValue(Draft d, Element in, String attribute) {
        d.at = inCii(in);
        takeTerm(d, in);
        String label = label(in);
        String value = in.getTextContent();
        if (attribute != null && !in.getAttribute(attribute).isEmpty()) {
            value = in.getAttribute(attribute);
            String term = d.terms.isEmpty() ? null : BusinessTerms.attributeOf(d.terms.get(0), attribute);
            if (term != null)
                d.terms.add(0, term);
            // The others are all called "scheme identifier".
            label = term != null && (attribute.equals("unitCode") || attribute.equals("mimeCode")) ? name(term)
                    : label + ", " + attribute;
        }
        d.text = I18n.t("finding.value", label, shorten(value));
        BusinessTerms.Help help = d.terms.isEmpty() ? null : BusinessTerms.help(d.terms.get(0));
        // What a right code looks like.
        if (help != null && help.use() != null && (help.use().contains("z. B.") || help.use().contains("e.g.")))
            d.text += " " + help.use();
    }

    private void decimals(Draft d, Element in, String message) {
        List<String> named = termsIn(message);
        String value = in.getTextContent();
        d.terms.addAll(named);
        if (named.isEmpty())
            takeTerm(d, in);
        else
            for (Element e : valuesOf(named.get(0), d.at))
                if (e.getTextContent().trim().matches(".*\\.\\d{3,}"))
                    value = e.getTextContent();
        d.text = I18n.t("finding.decimals", d.terms.isEmpty() ? label(in) : name(d.terms.get(0)),
                format(value, "amount"));
    }

    /**
     * An element occurs too often or not often enough.
     */
    private void occurs(Draft d, Element in, String name) {
        d.structure = true;
        int count = CiiXml.children(in, name).size();
        String term = termOfChild(in, name);
        if (term != null)
            addWithValues(d, term);
        String label = term == null ? in.getLocalName() + "/" + name : name(term);
        d.text = count > 1 ? I18n.t("finding.tooOften", label, count) : I18n.t("finding.missing", label);
    }

    private void tooOften(Draft d, Element in, String message) {
        d.terms.addAll(termsIn(message));
        String name = d.terms.isEmpty() ? null : d.terms.get(0);
        int count = name == null ? 0 : valuesOf(name, d.at).size();
        if (name == null) {
            // The names of the elements are in the text, e.g. "Only one SpecifiedTradePaymentTerms Description should be
            // present".
            Element group = in;
            for (String word : message.split("\\W+")) {
                List<Element> children = CiiXml.children(group, word);
                if (children.size() == 1)
                    group = children.get(0);
                if (children.size() > 1 && count == 0) {
                    count = children.size();
                    takeTerm(d, children.get(0));
                    name = label(children.get(0));
                }
            }
        } else {
            name = name(name);
        }
        if (count > 1) {
            d.text = I18n.t("finding.tooOften", name, count);
            return;
        }
        String term = (isUbl() ? ONCE_UBL : ONCE_CII).get(d.base);
        if (term == null) {
            d.text = name == null ? message : I18n.t("finding.once", name);
        } else if (!isUbl() && isMissing(term, d.at)) {
            // Some rules also demand that the value is there.
            d.structure = true;
            addWithValues(d, term);
            d.text = I18n.t("finding.missing", name(term));
        } else {
            // The CII made of a UBL invoice only has one of the values, and those of a group can't be counted.
            count = isUbl() || term.startsWith("BG-") ? 0 : valuesOf(term, d.at).size();
            addTerm(d, term);
            d.text = count > 1 ? I18n.t("finding.tooOften", name(term), count) : I18n.t("finding.once", name(term));
        }
    }

    /**
     * A business rule: its text, and the values of the invoice it is about.
     */
    private void rule(Draft d, String text) {
        // This one is about three VAT identifiers, the place says which.
        List<String> named = d.base.equals("BR-CO-9") && terms.containsKey(d.at) ? List.of(terms.get(d.at)) : termsIn(text);
        d.amounts = SUMS.matcher(d.base).matches();
        List<String> missing = new ArrayList<>();
        if (!d.amounts)
            for (String term : named)
                if (isMissing(term, d.at) && ONE_OF.stream().noneMatch(s -> s.contains(term)
                        && s.stream().anyMatch(t -> !isMissing(t, d.at))))
                    missing.add(term);
        // What isn't there has to be added, so it comes first.
        for (String term : missing)
            addWithValues(d, term);
        for (String term : named)
            addTerm(d, term);
        d.text = d.amounts ? I18n.t("finding.amounts", text) : text;
        String values = missing.isEmpty() ? values(d, named) : "";
        if (!values.isEmpty())
            d.text += " " + I18n.t("finding.inInvoice", values.replaceFirst("\\.$", ""));
    }

    /**
     * Messages without a place in the invoice.
     *
     * @param section The number of the validator for the kind of message.
     */
    private void aboutFile(Draft d, int section, String message) {
        if (message.startsWith("schema validation fails:")) {
            schema(d, message);
            return;
        }
        Matcher m;
        d.pdf = section >= 11 && section <= 16 || section == 19 || section == 21 || section == 23 || section == 28;
        d.text = switch (section) {
            case 3 -> I18n.t("finding.file.noInvoice");
            case 5 -> I18n.t("finding.file.size");
            case 7, 9, 22 -> {
                // The validator only tells what it can't work without.
                String missing = cii == null ? null
                        : CiiXml.text(cii, "ExchangedDocumentContext", "GuidelineSpecifiedDocumentContextParameter", "ID")
                        == null ? "BT-24" : isMissing("BG-22", null) ? "BG-22" : null;
                if (missing != null) {
                    d.structure = true;
                    addWithValues(d, missing);
                    yield I18n.t("finding.missing", name(missing));
                }
                d.base = "aborted";
                yield I18n.t("finding.aborted");
            }
            case 8, 20 -> I18n.t("finding.file.unknown");
            case 10 -> {
                if ((m = Pattern.compile("Payable total in XML is (\\S+), but calculated total is (\\S+) .*").matcher(
                        message.replaceFirst("^Arithmetical issue:", ""))).matches()) {
                    d.base = "calculated";
                    d.terms.add("BT-115");
                    yield I18n.t("finding.due", format(m.group(2), "amount"), format(m.group(1), "amount"));
                }
                if ((m = Pattern.compile(".*GROUP line (.+) has total (\\S+) but sum of child lines is (\\S+)")
                        .matcher(message)).matches())
                    yield I18n.t("finding.group", m.group(1), format(m.group(2), "amount"),
                            format(m.group(3), "amount"));
                yield message;
            }
            case 11, 13, 15, 21 -> I18n.t("finding.xmp.missing", xmpName(message));
            case 12, 14, 16, 19 -> I18n.t("finding.xmp.wrong", xmpName(message));
            case 17 -> I18n.t(message.contains("XMP") ? "finding.xmp.none"
                    : message.contains("CII only") ? "finding.file.ubl" : "finding.file.noInvoice");
            case 23 -> {
                notPdfa3 = true;
                yield I18n.t("finding.file.notPdfa3");
            }
            case 25 -> {
                addTerm(d, "BT-24");
                d.at = cii;
                yield I18n.t("finding.profile", shorten(message.replaceFirst("^Unsupported profile type ", "")));
            }
            case 26 -> I18n.t("finding.file.tooLittle");
            case 28 -> I18n.t("finding.xmp.broken");
            default -> message;
        };
    }

    private static String xmpName(String message) {
        Matcher m = Pattern.compile("XMP Metadata: (\\w+)").matcher(message);
        return m.find() ? m.group(1) : message;
    }

    // ---------------------------------------------------------------- the schema

    /**
     * What the schema check says: the element is found by its line in the file.
     */
    private void schema(Draft d, String message) {
        Matcher m = Pattern.compile(".*lineNumber: (\\d+); columnNumber: (\\d+); (?:(cvc-[\\w.-]+): )?(.*)").matcher(message);
        if (!m.matches()) {
            d.text = message;
            return;
        }
        int line = Integer.parseInt(m.group(1));
        String kind = m.group(3) == null ? "" : m.group(3), text = m.group(4);
        Element in = file == null ? null : elementAt(line, Integer.parseInt(m.group(2)));
        // The texts have the names in quotes: the element, then those that are expected.
        List<String> quoted = new ArrayList<>();
        for (Matcher q = Pattern.compile("'([^']*)'").matcher(text); q.find(); )
            quoted.add(q.group(1));
        if (in == null || in.getParentNode() == null || !kind.matches("cvc-complex-type\\.(2\\.4\\..|3\\.2\\.2|4)"
                + "|cvc-(datatype|pattern|enumeration|type|minLength|maxLength|attribute).*")) {
            d.text = I18n.t("finding.schema", line, text);
            return;
        }
        d.at = inCii(in);
        d.structure = true;
        if (kind.startsWith("cvc-complex-type.2.4")) {
            boolean incomplete = kind.endsWith(".b");
            Element parent = incomplete || !(in.getParentNode() instanceof Element p) ? in : p;
            List<String> names = new ArrayList<>();
            if (quoted.size() > 1)
                for (Matcher n = Pattern.compile("\":(\\w+)").matcher(quoted.get(1)); n.find(); )
                    names.add(n.group(1));
            misplaced(d, in, parent, names, incomplete);
        } else if (kind.equals("cvc-complex-type.3.2.2") && !quoted.isEmpty()) {
            d.structure = false;
            d.unused = true;
            takeTerm(d, in);
            d.text = label(in) + ", " + quoted.get(0);
        } else if (kind.equals("cvc-complex-type.4") && !quoted.isEmpty()) {
            takeTerm(d, in);
            d.text = I18n.t("finding.attribute", label(in), quoted.get(0));
        } else {
            takeTerm(d, in);
            d.text = CiiXml.children(in).isEmpty() && !in.getTextContent().isBlank()
                    ? I18n.t("finding.value", label(in), shorten(in.getTextContent()))
                    : I18n.t("finding.empty", label(in));
        }
    }

    /**
     * An element isn't expected where it is, or its content ends too early: usually because something before is missing.
     */
    private void misplaced(Draft d, Element in, Element parent, List<String> names, boolean incomplete) {
        List<String> labels = new ArrayList<>();
        String missing = null;
        for (String name : names) {
            String term = termOfChild(parent, name);
            labels.add(term == null ? name : name(term));
            if (term == null)
                continue;
            d.expected.add(term);
            BusinessTerms.Help help = BusinessTerms.help(term);
            if (missing == null && CiiXml.children(parent, name).isEmpty() && (converter != null && isUbl()
                    ? UBL_MANDATORY.containsKey(parent.getLocalName() + "/" + name)
                    : help != null && help.isMandatory()))
                missing = term;
        }
        if (missing != null) {
            d.at = inCii(parent);
            addWithValues(d, missing);
            d.text = I18n.t("finding.missing", name(missing));
            return;
        }
        // More are no help.
        String expected = labels.size() > 3 ? "" : String.join(", ", labels);
        takeTerm(d, in);
        Node before = in.getPreviousSibling();
        if (incomplete)
            d.text = I18n.t("finding.incomplete", label(in), String.join(", ", labels));
        else if (before instanceof Element b && b.getLocalName().equals(in.getLocalName()))
            d.text = I18n.t("finding.tooOften", label(in), CiiXml.children(parent, in.getLocalName()).size());
        else
            d.text = expected.isEmpty() ? I18n.t("finding.misplacedLast", label(in))
                    : I18n.t("finding.misplaced", label(in), expected);
    }

    private boolean isUbl() {
        return !file.getLocalName().startsWith("CrossIndustry");
    }

    /**
     * The element whose start or end tag ends at this place of the file.
     */
    private Element elementAt(int line, int column) {
        // Each element as its position among the elements of its parent, from the root.
        Deque<Integer> path = new ArrayDeque<>();
        List<Integer> found = new ArrayList<>();
        DefaultHandler handler = new DefaultHandler() {
            private final Deque<Integer> children = new ArrayDeque<>(List.of(0));
            private Locator locator;

            @Override
            public void setDocumentLocator(Locator l) {
                locator = l;
            }

            @Override
            public void startElement(String uri, String localName, String qName, Attributes attributes) {
                int index = children.pop();
                children.push(index + 1);
                children.push(0);
                path.addLast(index);
                check();
            }

            @Override
            public void endElement(String uri, String localName, String qName) {
                check();
                path.removeLast();
                children.pop();
            }

            private void check() {
                if (found.isEmpty() && locator.getLineNumber() == line && locator.getColumnNumber() == column)
                    found.addAll(path);
            }
        };
        try {
            SAXParserFactory factory = SAXParserFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.newSAXParser().parse(new InputSource(new ByteArrayInputStream(xml)), handler);
        } catch (SAXException | IOException | javax.xml.parsers.ParserConfigurationException e) {
            return null;
        }
        if (found.isEmpty())
            return null;
        Element e = file;
        for (int index : found.subList(1, found.size()))
            e = CiiXml.children(e).get(index);
        return e;
    }

    // ---------------------------------------------------------------- PDF/A

    /**
     * The failures of the PDF/A check. They are for the standard the document claims: if this isn't PDF/A-3, that is
     * the finding.
     */
    private void addPdfa(String report) {
        Matcher m = PDFA_FAILURE.matcher(report);
        while (m.find()) {
            if (notPdfa3 && !m.group(1).contains("19005-3"))
                continue;
            Draft d = new Draft();
            d.error = true;
            d.pdf = true;
            d.rule = "PDF/A " + m.group(2) + "-" + m.group(3);
            String clause = m.group(2);
            while (clause.contains(".") && !I18n.has("finding.pdfa." + clause))
                clause = clause.substring(0, clause.lastIndexOf('.'));
            d.text = clause.contains(".") ? I18n.t("finding.pdfa." + clause) : EInvoice.cleanMessage(m.group(4));
            Matcher page = PAGE.matcher(m.group(5));
            if (page.find()) {
                int number = Integer.parseInt(page.group(1)) + 1;
                d.pages.put(number, String.valueOf(number));
            }
            drafts.add(d);
        }
    }

    // ---------------------------------------------------------------- places and values

    /**
     * The element of the file at the place the validator names.
     */
    private Element locate(String location) {
        Element e = file;
        Matcher m = LOCATION_STEP.matcher(location);
        // The first one is the root.
        if (!m.find())
            return e;
        while (m.find()) {
            List<Element> children = CiiXml.children(e, m.group(1));
            int index = m.group(2) == null ? 0 : Integer.parseInt(m.group(2)) - 1;
            if (index >= children.size())
                break;
            e = children.get(index);
        }
        return e;
    }

    /**
     * The element in the CII, or that of the group it belongs to.
     */
    private Element inCii(Element in) {
        if (converter == null)
            return in;
        for (Node n = in; n instanceof Element e; n = n.getParentNode())
            if (converter.inCii(e) != null)
                return converter.inCii(e);
        return cii;
    }

    private static String plain(String path) {
        return path.replaceAll("\\[\\d+]", "");
    }

    /**
     * The path of an element of the CII below the root, with indices.
     */
    private String path(Element e) {
        StringBuilder path = new StringBuilder();
        for (Element x = e; x != cii && x.getParentNode() instanceof Element p; x = p)
            path.insert(0, CiiXml.step(x) + (path.isEmpty() ? "" : "/"));
        return path.toString();
    }

    /**
     * The business term of an element of the file, null if it has none.
     */
    private String termOf(Element in) {
        if (converter != null && converter.pathOfEmpty(in) != null) {
            List<String> ids = BusinessTerms.ids(converter.pathOfEmpty(in));
            return ids.isEmpty() ? null : ids.get(0);
        }
        Element e = converter == null ? in : converter.inCii(in);
        return e == null || e == cii ? null : terms.containsKey(e) ? terms.get(e) : BusinessTerms.idOf(path(e), e);
    }

    /**
     * The term of an element that may be missing.
     */
    private String termOfChild(Element parent, String name) {
        if (converter != null && isUbl())
            return UBL_MANDATORY.get(parent.getLocalName() + "/" + name);
        Element p = inCii(parent);
        String path = p == cii ? name : path(p) + "/" + name;
        String term = BusinessTerms.idOf(path, p);
        if (term != null)
            return term;
        // The value is deeper, e.g. that of a date.
        List<String> within = BusinessTerms.within(plain(path));
        return within.size() == 1 ? within.get(0) : null;
    }

    private void takeTerm(Draft d, Element in) {
        String term = termOf(in);
        if (term != null)
            addTerm(d, term);
    }

    private static void addTerm(Draft d, String term) {
        if (!d.terms.contains(term))
            d.terms.add(term);
    }

    /**
     * Adds the term of something that is missing. If it is a group, its values are missing.
     */
    private static void addWithValues(Draft d, String term) {
        addTerm(d, term);
        if (term.startsWith("BG-"))
            for (String path : BusinessTerms.paths(term))
                for (String t : BusinessTerms.within(path))
                    addTerm(d, t);
    }

    private static List<String> termsIn(String text) {
        Set<String> found = new LinkedHashSet<>();
        for (Matcher m = TERM.matcher(text); m.find(); )
            found.add(m.group(1));
        return new ArrayList<>(found);
    }

    /**
     * How an element of the file is called: by its business term, else as in the XML.
     */
    private String label(Element in) {
        String term = termOf(in);
        if (term != null)
            return name(term);
        return in.getParentNode() instanceof Element p && p != file ? p.getLocalName() + "/" + in.getLocalName()
                : in.getLocalName();
    }

    private static String name(String term) {
        BusinessTerms.Help help = BusinessTerms.help(term);
        return help == null || help.name() == null ? term : help.name() + " (" + term + ")";
    }

    private Element lineOf(Element e) {
        for (Node n = e; n instanceof Element x; n = n.getParentNode())
            if ("IncludedSupplyChainTradeLineItem".equals(x.getLocalName()))
                return x;
        return null;
    }

    private static int number(Element line) {
        return CiiXml.children((Element) line.getParentNode(), line.getLocalName()).indexOf(line) + 1;
    }

    /**
     * The number the invoice gives the line, usually the same. A long text isn't one that is printed.
     */
    private static String lineName(Element line) {
        String id = CiiXml.text(line, "AssociatedDocumentLineDocument", "LineID");
        return id == null || id.length() > MAX_LINE_ID ? String.valueOf(number(line)) : id;
    }

    private static boolean isInLine(String term) {
        return BusinessTerms.paths(term).stream().anyMatch(p -> p.contains("IncludedSupplyChainTradeLineItem/"));
    }

    /**
     * The elements with a term that belong to a place: those in the smallest group around it that can have the term.
     */
    private List<Element> valuesOf(String term, Element at) {
        List<String> all = BusinessTerms.paths(term);
        Element scope = at == null ? cii : at;
        while (scope != cii && scope.getParentNode() instanceof Element parent) {
            String path = plain(path(scope));
            if (all.stream().anyMatch(p -> p.equals(path) || p.startsWith(path + "/")))
                break;
            scope = parent;
        }
        List<Element> result = new ArrayList<>();
        boolean group = term.startsWith("BG-");
        String element = BusinessTerms.elementOf(term);
        for (Element e : paths.keySet())
            if ((group ? all.stream().anyMatch(p -> paths.get(e).startsWith(p + "/")) : element.equals(terms.get(e)))
                    && isIn(e, scope))
                result.add(e);
        return result;
    }

    private static boolean isIn(Element e, Element group) {
        for (Node n = e; n != null; n = n.getParentNode())
            if (n == group)
                return true;
        return false;
    }

    private boolean isMissing(String term, Element at) {
        return valuesOf(term, at).stream().allMatch(e -> valueOf(e, term).isBlank());
    }

    /**
     * The value for a term, which can be an attribute.
     */
    private static String valueOf(Element e, String term) {
        if (BusinessTerms.elementOf(term).equals(term))
            return e.getTextContent().trim();
        for (String attribute : List.of("schemeID", "unitCode", "mimeCode", "filename", "listID", "listVersionID"))
            if (term.equals(BusinessTerms.attributeOf(BusinessTerms.elementOf(term), attribute)))
                return e.getAttribute(attribute).trim();
        return "";
    }

    /**
     * The values a rule is about, e.g. "BT-112 = 119,00; BT-109 = 100,00". Amounts that occur more than once are added
     * up. Empty if there are too many.
     */
    private String values(Draft d, List<String> named) {
        List<String> parts = new ArrayList<>();
        // A sum for a category has only the lines, allowances and charges of this category.
        boolean ofCategory = d.base.matches("BR-[A-Z]+-8");
        Element breakdown = d.at;
        while (ofCategory && breakdown.getParentNode() instanceof Element p && !breakdown.getLocalName().equals("ApplicableTradeTax"))
            breakdown = p;
        Element tax = breakdown;
        String category = CiiXml.text(tax, "CategoryCode");
        String rate = d.base.matches("BR-(S|IG|IP)-8") ? CiiXml.text(tax, "RateApplicablePercent") : null;
        for (String term : named) {
            BusinessTerms.Help help = BusinessTerms.help(term);
            String type = help == null || help.type() == null ? "" : help.type();
            if (term.startsWith("BG-") || ofCategory && !type.equals("amount"))
                continue;
            List<Element> elements = valuesOf(term, d.at);
            if (ofCategory)
                elements.removeIf(e -> !isIn(e, tax) && !isOfCategory(e, category, rate));
            Set<String> values = new LinkedHashSet<>();
            for (Element e : elements)
                if (!valueOf(e, term).isEmpty())
                    values.add(format(valueOf(e, term), type));
            if (values.isEmpty())
                continue;
            if (d.amounts && elements.size() > 1) {
                BigDecimal sum = BigDecimal.ZERO;
                for (Element e : elements) {
                    BigDecimal n = InvoiceTotals.decimal(e.getTextContent());
                    sum = n == null || sum == null ? null : sum.add(n);
                }
                if (sum != null)
                    parts.add(I18n.t("finding.sum", term) + " = " + format(sum.toPlainString(), type));
                continue;
            }
            if (values.size() > 3)
                return "";
            parts.add(term + " = " + String.join(", ", values));
        }
        return String.join("; ", parts);
    }

    /**
     * If the line, allowance or charge of an amount has a VAT category.
     *
     * @param rate Null if the rate doesn't matter.
     */
    private boolean isOfCategory(Element amount, String category, String rate) {
        for (Node n = amount; n instanceof Element e; n = n.getParentNode()) {
            Element tax = switch (e.getLocalName()) {
                case "SpecifiedTradeAllowanceCharge" -> CiiXml.find(e, "CategoryTradeTax");
                case "SpecifiedLineTradeSettlement" -> CiiXml.find(e, "ApplicableTradeTax");
                default -> null;
            };
            if (tax == null)
                continue;
            BigDecimal wanted = InvoiceTotals.decimal(rate);
            BigDecimal there = InvoiceTotals.decimal(CiiXml.text(tax, "RateApplicablePercent"));
            return category != null && category.equals(CiiXml.text(tax, "CategoryCode"))
                    && (wanted == null || there != null && wanted.compareTo(there) == 0);
        }
        return false;
    }

    /**
     * A value as the user knows it.
     *
     * @param type See {@link BusinessTerms.Help#type()}.
     */
    private static String format(String value, String type) {
        String v = value.trim();
        if (type.equals("date")) {
            LocalDate date = InvoiceData.parseDate(v, null);
            return date == null ? shorten(v) : DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
                    .withLocale(I18n.getLocale()).format(date);
        }
        if (List.of("amount", "unitPrice", "quantity", "percentage", "rate").contains(type)) {
            BigDecimal number = InvoiceTotals.decimal(v);
            if (number != null) {
                int digits = Math.max(type.equals("amount") ? 2 : 0, number.scale());
                NumberFormat f = NumberFormat.getNumberInstance(I18n.getLocale());
                f.setMinimumFractionDigits(digits);
                f.setMaximumFractionDigits(digits);
                return f.format(number);
            }
        }
        return shorten(v);
    }

    private static String shorten(String value) {
        String v = value.trim().replaceAll("\\s+", " ");
        return v.length() <= MAX_VALUE ? v : v.substring(0, MAX_VALUE - 1) + "…";
    }

    /**
     * Joins the names, or only the first ones if there are many.
     */
    private static String some(List<String> names) {
        if (names.size() <= MAX_NAMED + 1)
            return String.join(", ", names);
        return I18n.t("finding.more", String.join(", ", names.subList(0, MAX_NAMED)), names.size() - MAX_NAMED);
    }

    // ---------------------------------------------------------------- each problem once

    private List<InvoiceFinding> result() {
        List<Draft> all = new ArrayList<>(drafts);
        // A business rule about the same value says it better.
        all.removeIf(d -> d.structure && drafts.stream().anyMatch(o -> o != d && !o.structure && !o.unused
                && o.error && isAbout(o, d)));
        all.removeIf(d -> d.structure && drafts.stream().anyMatch(o -> o != d && o.unused && o.at == d.at));
        for (List<String> same : SAME)
            all.removeIf(d -> same.contains(d.base) && all.stream().anyMatch(o -> same.contains(o.base)
                    && same.indexOf(o.base) < same.indexOf(d.base) && (isIn(o.at, d.at) || isIn(d.at, o.at))));
        if (all.stream().anyMatch(d -> d.amounts))
            all.removeIf(d -> d.base.equals("calculated"));
        // Without one of the amounts they can't fit.
        for (Draft missing : drafts)
            if (missing.error && !missing.amounts && missing.at != null)
                all.removeIf(d -> d.amounts && missing.terms.stream().anyMatch(t -> d.terms.contains(t)
                        && isMissing(t, d.at)));
        // The rules for the sums stop at a number they can't read, e.g. in a wrong cash discount.
        if (all.stream().anyMatch(d -> d.base.equals("BR-DE-18")))
            all.removeIf(d -> d.base.equals("aborted"));
        if (all.stream().anyMatch(d -> d.error && !d.base.equals("aborted")))
            for (Draft d : all)
                if (d.base.equals("aborted"))
                    d.text += " " + I18n.t("finding.aborted.others");
        // With a wrong currency (BT-5) the rules don't find the total VAT.
        if (all.stream().anyMatch(d -> d.error && !d.terms.isEmpty() && d.terms.get(0).equals("BT-5")))
            all.removeIf(d -> d.base.matches("BR-CO-1[45]|PEPPOL-EN16931-R05[34]"));

        // The same for several lines or pages is one finding, and so is everything the profile doesn't have.
        Map<String, Draft> merged = new LinkedHashMap<>();
        Map<Draft, Set<String>> unused = new LinkedHashMap<>();
        for (Draft d : all) {
            Draft first = merged.computeIfAbsent(d.unused ? "unused " + d.error : d.text, k -> d);
            first.error |= d.error;
            first.lines.putAll(d.lines);
            first.pages.putAll(d.pages);
            if (d.unused)
                unused.computeIfAbsent(first, k -> new LinkedHashSet<>()).add(d.text);
        }
        unused.forEach((d, parts) -> d.text = I18n.t("finding.unused", some(new ArrayList<>(parts))));

        List<Draft> sorted = new ArrayList<>(merged.values());
        // What is wrong with single values first: the sums often follow from it.
        sorted.sort(Comparator.comparingInt(d -> !d.error ? 2 : d.amounts ? 1 : 0));
        List<InvoiceFinding> result = new ArrayList<>();
        for (Draft d : sorted)
            result.add(finding(d));
        return result;
    }

    /**
     * If a finding is about the value another one misses.
     */
    private boolean isAbout(Draft d, Draft missing) {
        boolean sameLine = d.lines.isEmpty() || missing.lines.isEmpty()
                || !Collections.disjoint(d.lines.keySet(), missing.lines.keySet());
        return sameLine && !d.terms.isEmpty() && (!missing.terms.isEmpty() && d.terms.contains(missing.terms.get(0))
                || missing.terms.contains(d.terms.get(0)) || missing.expected.contains(d.terms.get(0)));
    }

    private InvoiceFinding finding(Draft d) {
        String text = d.text;
        if (!d.lines.isEmpty() && !d.unused)
            text = I18n.t(d.lines.size() == 1 ? "finding.item" : "finding.items", some(new ArrayList<>(d.lines.values())), text);
        if (!d.pages.isEmpty())
            text = I18n.t(d.pages.size() == 1 ? "finding.page" : "finding.pages", some(new ArrayList<>(d.pages.values())), text);
        if (!d.rule.isEmpty() && !d.unused)
            text += " [" + d.rule + "]";
        List<String> values = d.terms.stream().filter(t -> !t.startsWith("BG-")).collect(Collectors.toList());
        String path = null;
        if (d.at != null && values.isEmpty())
            path = path(d.at);
        else if (d.at != null && !valuesOf(values.get(0), d.at).isEmpty())
            path = path(valuesOf(values.get(0), d.at).get(0));
        return new InvoiceFinding(d.error, text, values, path == null || path.isEmpty() ? null : path,
                d.lines.isEmpty() ? 0 : d.lines.keySet().iterator().next(), d.pdf);
    }
}
