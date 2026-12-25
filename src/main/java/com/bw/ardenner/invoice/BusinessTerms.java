package com.bw.ardenner.invoice;

import com.bw.ardenner.I18n;
import com.bw.ardenner.Log;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.MissingResourceException;
import java.util.Optional;
import java.util.Properties;
import java.util.ResourceBundle;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The formal names of the values of an invoice XML: the business terms of EN 16931 (e.g. "BT-1 Invoice number")
 * for the paths of {@link InvoiceData.XmlField}, and their help texts: what to enter, if the value is mandatory,
 * its format, the allowed codes and the business rules.<br>
 * The texts are in the language of the user interface: short hints reworded from the standard (German version),
 * not its wording. Elements without business term (e.g. of the ZUGFeRD/Factur-X profile EXTENDED) have no help.<br>
 * The texts are in {@code business-terms*.properties} and {@code business-terms-help*.properties}, the codes in
 * {@code invoice-code-lists.properties}. The comments at the top of these files name the sources.
 */
public final class BusinessTerms {

    private static final String BUNDLE = "business-terms";
    private static final String HELP = "business-terms-help";
    private static final String CODE_LISTS = "/invoice-code-lists.properties";
    /**
     * The ids at the start of a business term, e.g. "BT-136 / BT-141" of "BT-136 / BT-141 Invoice line ...".
     */
    private static final Pattern IDS = Pattern.compile("^((?:B[TG]-(?:X-)?\\d+(?:-\\d+)*)(?: / B[TG]-(?:X-)?\\d+(?:-\\d+)*)*) ");

    private static volatile ResourceBundle bundle;
    private static volatile Locale bundleLocale;

    /**
     * Help texts: English (base) and those of the language, which may be missing.
     */
    private static volatile Properties helpBase;
    private static volatile Properties helpLanguage;
    private static volatile Locale helpLocale;
    private static volatile Properties codeLists;
    private static volatile java.util.Map<String, Optional<Help>> helpCache = new java.util.concurrent.ConcurrentHashMap<>();
    /**
     * The texts of the business rules by id, null until they are needed.
     */
    private static volatile java.util.Map<String, String> ruleTexts;
    /**
     * The paths of the business terms in an invoice by id, null until they are needed.
     */
    private static volatile java.util.Map<String, List<String>> paths;

    /**
     * A code list.
     *
     * @param name  Name of the list, e.g. "UNTDID 4461 - Payment means".
     * @param count Number of codes.
     * @param codes Code and name of the codes (names in English, as published). Empty for long lists.
     */
    public record CodeList(String name, int count, List<String[]> codes) {
    }

    /**
     * The help of a business term. Missing items are null.
     *
     * @param id          E.g. "BT-1".
     * @param name        Name in the language of the user interface.
     * @param use         What the value is.
     * @param useEnglish  True if the use is only available in English.
     * @param note        Remarks on the content.
     * @param noteEnglish True if the note is only available in English.
     * @param rules       Business rules: id and text, or only the ids if there is no text in the language.
     * @param cardinality E.g. "1..1" or "0..n".
     * @param type        The data type: amount, unitPrice, quantity, percentage, rate, date, code, identifier,
     *                    text, reference, binary or indicator.
     * @param codeLists   The lists of the allowed codes, empty if there are none.
     */
    public record Help(String id, String name, String use, boolean useEnglish, String note, boolean noteEnglish,
                       List<String> rules, String cardinality, String type, List<CodeList> codeLists) {

        /**
         * Checks if the value must be given (within its group).
         */
        public boolean isMandatory() {
            return cardinality != null && cardinality.startsWith("1");
        }

        /**
         * Checks if the value may occur more than once.
         */
        public boolean isRepeatable() {
            return cardinality != null && (cardinality.endsWith("n") || cardinality.endsWith("*"));
        }
    }

    private BusinessTerms() {
    }

    /**
     * The business term of a value.
     *
     * @param path Path of the value below the root, see {@link InvoiceData.XmlField#path()}. Indices are ignored.
     * @return Id and name of the business term, null if the element has none (e.g. structure or code list elements).
     */
    public static String of(String path) {
        if (path == null)
            return null;
        ResourceBundle b = bundle();
        // A sub line has the terms of a line.
        String key = path.replaceAll("\\[\\d+]", "").replaceAll("/" + CiiConverter.SUB_LINE + "(?=/)", "");
        return b != null && b.containsKey(key) ? b.getString(key) : null;
    }

    /**
     * The ids of the business terms of a value. Elements whose meaning depends on other values have more than one.
     *
     * @return The ids, empty if the element has no business term.
     */
    public static List<String> ids(String path) {
        String term = of(path);
        if (term == null)
            return List.of();
        Matcher m = IDS.matcher(term);
        return m.find() ? List.of(m.group(1).split(" / ")) : List.of();
    }

    /**
     * The business term of an element. If the path has several, other values decide, e.g. the same amount belongs to an
     * allowance or to a charge.
     *
     * @param path The path of the element, see {@link #of}.
     * @param e    The element, or its parent if the invoice doesn't have it.
     * @return The id, null if the element has none.
     */
    static String idOf(String path, Element e) {
        List<String> ids = ids(path);
        if (ids.size() < 2)
            return ids.isEmpty() ? null : ids.get(0);
        String name = path.substring(path.lastIndexOf('/') + 1).replaceAll("\\[\\d+]", "");
        Element parent = name.equals(e.getLocalName()) ? (Element) e.getParentNode() : e;
        switch (name) {
            case "TaxTotalAmount" -> {
                Element settlement = (Element) parent.getParentNode();
                String currency = e.getAttribute("currencyID").trim();
                return ids.get(!currency.isEmpty() && currency.equals(CiiXml.text(settlement, "TaxCurrencyCode"))
                        && !currency.equals(CiiXml.text(settlement, "InvoiceCurrencyCode")) ? 1 : 0);
            }
            case "IssuerAssignedID" -> {
                String type = CiiXml.text(parent, "TypeCode");
                return ids.get("50".equals(type) ? 0 : "130".equals(type) ? 1 : 2);
            }
            case "ID" -> {
                return ids.get("FC".equals(e.getAttribute("schemeID")) ? 1 : 0);
            }
            default -> {
                for (Node n = e; n instanceof Element x; n = n.getParentNode())
                    if (x.getLocalName().equals("SpecifiedTradeAllowanceCharge"))
                        return ids.get("true".equals(CiiXml.text(x, "ChargeIndicator", "Indicator")) ? 1 : 0);
                // The invoice has none here, so it can be an allowance or a charge.
                return ids.get(0);
            }
        }
    }

    /**
     * Where a business term is in the XML, see {@link #of}.
     *
     * @param id E.g. "BT-1". For the term of an attribute this is the path of the element.
     * @return Empty if the term is unknown.
     */
    static List<String> paths(String id) {
        java.util.Map<String, List<String>> all = paths;
        if (all == null) {
            all = new HashMap<>();
            ResourceBundle b = bundle();
            if (b != null)
                for (String path : new java.util.TreeSet<>(Collections.list(b.getKeys())))
                    for (String i : ids(path))
                        all.computeIfAbsent(i, k -> new ArrayList<>()).add(path);
            paths = all;
        }
        return all.getOrDefault(elementOf(id), List.of());
    }

    /**
     * The business terms within an element, e.g. those of an address.
     *
     * @param path The path of the element without indices.
     */
    static List<String> within(String path) {
        paths("BT-1");
        List<String> result = new ArrayList<>();
        for (var term : paths.entrySet())
            if (term.getValue().stream().anyMatch(p -> p.startsWith(path + "/")))
                result.add(term.getKey());
        // BT-9 before BT-20.
        result.sort(java.util.Comparator.comparingInt((String id) -> id.startsWith("BT-X") ? 1 : 0)
                .thenComparingInt(id -> Integer.parseInt(id.replaceFirst("^B[TG]-(?:X-)?(\\d+).*", "$1"))));
        return result;
    }

    /**
     * The term of the element a term belongs to: e.g. the unit (BT-130) is an attribute of the quantity (BT-129).
     *
     * @return The id itself if it isn't the term of an attribute.
     */
    static String elementOf(String id) {
        loadHelp();
        for (String key : helpBase.stringPropertyNames())
            if (key.endsWith(".attributes") && List.of(helpBase.getProperty(key).split(",")).contains(id))
                return key.substring(0, key.length() - ".attributes".length());
        return id;
    }

    /**
     * The term of an attribute.
     *
     * @param id        The term of the element, e.g. "BT-129".
     * @param attribute Name of the attribute, e.g. "unitCode".
     * @return E.g. "BT-130", null if the attribute has no term.
     */
    static String attributeOf(String id, String attribute) {
        loadHelp();
        String all = id == null ? null : helpBase.getProperty(id + ".attributes");
        if (all == null)
            return null;
        String[] terms = all.split(",");
        // The type and the name of an attached file, the scheme of a classification and its version.
        if (attribute.equals("filename") || attribute.equals("listVersionID"))
            return terms.length > 1 ? terms[1] : null;
        return List.of("schemeID", "unitCode", "mimeCode", "listID").contains(attribute) ? terms[0] : null;
    }

    /**
     * The text of a business rule of EN 16931.
     *
     * @param id E.g. "BR-2".
     * @return Null if it isn't one of them.
     */
    static String rule(String id) {
        loadHelp();
        java.util.Map<String, String> texts = ruleTexts;
        if (texts == null) {
            texts = new HashMap<>();
            addRules(helpBase, texts);
            if (helpLanguage != null)
                addRules(helpLanguage, texts);
            ruleTexts = texts;
        }
        return texts.get(id);
    }

    private static void addRules(Properties help, java.util.Map<String, String> texts) {
        for (String key : help.stringPropertyNames())
            if (key.endsWith(".rules"))
                for (String rule : help.getProperty(key).split("\n")) {
                    int colon = rule.indexOf(": ");
                    if (colon > 0)
                        texts.put(rule.substring(0, colon), rule.substring(colon + 2));
                }
    }

    /**
     * The help of a business term.
     *
     * @param id E.g. "BT-1".
     * @return The help, null if the id is unknown.
     */
    public static Help help(String id) {
        if (id == null)
            return null;
        loadHelp();
        java.util.Map<String, Optional<Help>> cache = helpCache;
        return cache.computeIfAbsent(id, i -> Optional.ofNullable(createHelp(i))).orElse(null);
    }

    private static Help createHelp(String id) {
        Properties base = helpBase;
        Properties lang = helpLanguage;
        if (java.util.stream.Stream.of(".name", ".use", ".type", ".card").noneMatch(s -> base.containsKey(id + s)))
            return null;
        String name = text(lang, base, id + ".name");
        String use = text(lang, null, id + ".use");
        String note = text(lang, null, id + ".note");
        String useEn = base.getProperty(id + ".use");
        String noteEn = base.getProperty(id + ".note");
        List<String> rules = new ArrayList<>();
        String r = text(lang, base, id + ".rules");
        if (r != null)
            rules.addAll(List.of(r.split("\n")));
        List<CodeList> lists = codeListsOf(id);
        return new Help(id, name, use != null ? use : useEn, use == null && useEn != null && lang != null,
                note != null ? note : noteEn, note == null && noteEn != null && lang != null,
                rules, base.getProperty(id + ".card"), base.getProperty(id + ".type"), lists);
    }

    /**
     * The help of all business terms of a value, see {@link #ids(String)}, each followed by the terms of its
     * attributes (e.g. "BT-29-1 Scheme identifier" after "BT-29 Seller identifier").
     */
    public static List<Help> helpOfPath(String path) {
        List<Help> result = new ArrayList<>();
        for (String id : ids(path)) {
            Help h = help(id);
            if (h == null)
                continue;
            result.add(h);
            String attributes = helpBase.getProperty(id + ".attributes");
            if (attributes != null)
                for (String a : attributes.split(",")) {
                    Help ah = help(a);
                    if (ah != null)
                        result.add(ah);
                }
        }
        return result;
    }

    private static String text(Properties lang, Properties base, String key) {
        String v = lang == null ? null : lang.getProperty(key);
        if ((v == null || v.isBlank()) && base != null)
            v = base.getProperty(key);
        return v == null || v.isBlank() ? null : v;
    }

    /**
     * The code lists of a business term: the lists whose "&lt;list&gt;.ids" contain the id.
     */
    private static List<CodeList> codeListsOf(String id) {
        Properties p = codeLists();
        List<CodeList> result = new ArrayList<>();
        for (String key : new java.util.TreeSet<>(p.stringPropertyNames())) {
            if (key.endsWith(".ids") && List.of(p.getProperty(key).split(",")).contains(id)) {
                CodeList list = codeList(key.substring(0, key.length() - 4));
                if (list != null)
                    result.add(list);
            }
        }
        return result;
    }

    /**
     * If a code is in a code list, e.g. "DE" in "Country".
     *
     * @param list "Country", "Currency" or "Unit".
     * @return True also if the program doesn't have the list: then nothing is known about the code.
     */
    static boolean isCode(String list, String code) {
        String all = codeLists().getProperty(list + ".all");
        if (all != null)
            return List.of(all.split(" ")).contains(code);
        CodeList codes = codeList(list);
        if (codes == null || codes.codes().isEmpty())
            return true;
        for (String[] c : codes.codes())
            if (c[0].equals(code))
                return true;
        return false;
    }

    private static Properties codeLists() {
        Properties p = codeLists;
        if (p == null) {
            p = load(CODE_LISTS);
            codeLists = p == null ? new Properties() : p;
            p = codeLists;
        }
        return p;
    }

    private static CodeList codeList(String key) {
        Properties p = codeLists();
        String name = p.getProperty(key + ".name");
        if (name == null)
            return null;
        List<String[]> codes = new ArrayList<>();
        String all = p.getProperty(key + ".codes");
        if (all != null)
            for (String line : all.split("\n")) {
                int tab = line.indexOf('\t');
                codes.add(tab < 0 ? new String[]{line, ""} : new String[]{line.substring(0, tab), line.substring(tab + 1)});
            }
        int count;
        try {
            count = Integer.parseInt(p.getProperty(key + ".count", String.valueOf(codes.size())));
        } catch (NumberFormatException e) {
            count = codes.size();
        }
        return new CodeList(name, count, List.copyOf(codes));
    }

    private static synchronized void loadHelp() {
        Locale l = I18n.getLocale();
        if (helpBase != null && l.equals(helpLocale))
            return;
        if (helpBase == null) {
            Properties p = load("/" + HELP + ".properties");
            helpBase = p == null ? new Properties() : p;
        }
        String language = l.getLanguage();
        helpLanguage = language.isEmpty() || language.equals("en") ? null : load("/" + HELP + "_" + language + ".properties");
        helpLocale = l;
        helpCache = new java.util.concurrent.ConcurrentHashMap<>();
        ruleTexts = null;
    }

    private static Properties load(String resource) {
        try (InputStream in = BusinessTerms.class.getResourceAsStream(resource)) {
            if (in == null)
                return null;
            Properties p = new Properties();
            p.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            return p;
        } catch (IOException e) {
            Log.error("Failed to read %s: %s", resource, e);
            return null;
        }
    }

    private static ResourceBundle bundle() {
        Locale l = I18n.getLocale();
        ResourceBundle b = bundle;
        if (!l.equals(bundleLocale)) {
            try {
                // Fallback to the English base file, not to the language of the system.
                b = ResourceBundle.getBundle(BUNDLE, l, ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
            } catch (MissingResourceException e) {
                // No business terms available: the values are shown without them.
                Log.debug("Business terms not found: %s", e);
                b = null;
            }
            bundle = b;
            bundleLocale = l;
        }
        return b;
    }
}
