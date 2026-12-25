package com.bw.ardenner.invoice;

import com.bw.ardenner.template.DocumentContent;
import com.bw.ardenner.template.TextTemplate;
import com.bw.ardenner.template.model.Amount;
import com.bw.ardenner.template.model.DatePeriod;
import com.bw.ardenner.template.model.FieldCatalog;
import com.bw.ardenner.template.model.FieldDef;
import com.bw.ardenner.I18n;
import com.bw.ardenner.JsonFile;
import com.bw.ardenner.SafeFile;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static com.bw.ardenner.invoice.CiiXml.children;
import static com.bw.ardenner.invoice.CiiXml.ensure;
import static com.bw.ardenner.invoice.CiiXml.find;
import static com.bw.ardenner.invoice.CiiXml.insert;
import static com.bw.ardenner.invoice.CiiXml.set;
import static com.bw.ardenner.invoice.CiiXml.text;
import static com.bw.ardenner.invoice.InvoiceTotals.decimal;

/**
 * The data of an e-invoice (ZUGFeRD/Factur-X/XRechnung, CII), as the invoice wizard fills it in and the views show
 * it.<br>
 * The invoice XML holds all data. The fields of this class are a view on the most important values:
 * {@link #readFromDocument()} fills them from the XML, {@link #applyToDocument()} writes changed values back.
 * Everything else in the XML is kept; {@link #xmlFields()} lists all values.
 * <p>
 * Text fields are null or blank if not set.
 */
public final class InvoiceData {

    /**
     * Guideline ids (BT-24) of the profiles the invoice wizard offers. Not every profile is valid as e-invoice in every
     * country (e.g. MINIMUM and BASIC WL usually are not), the user has to know which are legal.
     */
    public static final String PROFILE_MINIMUM = "urn:factur-x.eu:1p0:minimum";
    public static final String PROFILE_BASIC_WL = "urn:factur-x.eu:1p0:basicwl";
    public static final String PROFILE_BASIC = "urn:cen.eu:en16931:2017#compliant#urn:factur-x.eu:1p0:basic";
    public static final String PROFILE_EN16931 = "urn:cen.eu:en16931:2017";
    public static final String PROFILE_EXTENDED = "urn:cen.eu:en16931:2017#conformant#urn:factur-x.eu:1p0:extended";
    public static final String PROFILE_XRECHNUNG = "urn:cen.eu:en16931:2017#compliant#urn:xeinkauf.de:kosit:xrechnung_3.0";
    /**
     * Business process (BT-23) that XRechnung expects.
     */
    static final String XRECHNUNG_PROCESS = "urn:fdc:peppol.eu:2017:poacc:billing:01:1.0";

    public static final String TYPE_INVOICE = "380";
    public static final String TYPE_CREDIT_NOTE = "381";

    /**
     * The key of the list of parties in a file, e.g. <code>{"parties": [{"name": ..., "asSeller": true, "asBuyer": false},
     * ...]}</code>: the identities and the contacts of a business.
     */
    private static final String PARTIES_KEY = "parties";

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .enable(SerializationFeature.INDENT_OUTPUT)
            .setDefaultPropertyInclusion(JsonInclude.Value.construct(JsonInclude.Include.NON_EMPTY, JsonInclude.Include.NON_EMPTY));

    /**
     * Reads all presets.
     *
     * @return The parties, empty if the file doesn't exist.
     * @throws IOException If the file exists, but can't be read or is damaged.
     */
    public static List<Party> loadParties(Path file) throws IOException {
        if (!SafeFile.exists(file))
            return new ArrayList<>();
        ObjectNode root = JsonFile.read(file);
        try {
            return readList(root.get(PARTIES_KEY));
        } catch (IllegalArgumentException e) {
            throw new IOException(I18n.t("file.damaged", file), e);
        }
    }

    private static List<Party> readList(JsonNode list) {
        List<Party> parties = new ArrayList<>();
        if (list != null && list.isArray())
            for (Party p : MAPPER.convertValue(list, new TypeReference<List<Party>>() {
            }))
                if (p != null)
                    parties.add(p);
        return parties;
    }

    /**
     * Reads the presets offered for a role, see {@link #loadParties(Path)}.
     *
     * @param file The parties, e.g. the contacts of a business.
     */
    public static List<Party> loadParties(Path file, Role role) throws IOException {
        List<Party> parties = loadParties(file);
        parties.removeIf(p -> !p.hasRole(role));
        return parties;
    }

    /**
     * Writes all presets. The folder must be there: one that was moved meanwhile isn't made again.
     * Other content of an existing file is kept, lists of the old format are replaced.
     *
     * @throws IOException Also if an existing file can't be read or is damaged. It isn't replaced then: it may have more
     *                     than parties, e.g. the settings of a business.
     */
    public static void saveParties(Path file, List<Party> parties) throws IOException {
        ObjectNode root = Files.exists(file) ? JsonFile.read(file) : MAPPER.createObjectNode();
        root.set(PARTIES_KEY, MAPPER.valueToTree(parties));
        byte[] json = MAPPER.writeValueAsBytes(root);
        SafeFile.write(file, os -> os.write(json));
    }


    public static final class Line {
        public String name;
        public BigDecimal quantity = BigDecimal.ONE;
        /**
         * Unit code (UN/ECE Recommendation 20), e.g. "C62" (piece) or "HUR" (hour).
         */
        public String unit = "C62";
        /**
         * Net price per unit.
         */
        public BigDecimal price;
        /**
         * The discount on this item, null if there is none.
         */
        public BigDecimal discountPercent;
        public BigDecimal vatPercent;
        /**
         * The VAT category as read from the XML, null for a new item. With 0 % it counts only as long as
         * {@link InvoiceData#zeroVat} is not chosen.
         */
        public String category;

        /**
         * The item in the XML, null for a new item.
         */
        Element element;
        /**
         * The price as read from the XML. The price is only written if it was changed, as a price per
         * basis quantity (e.g. per 100 pieces) can't always be converted back exactly.
         */
        BigDecimal readPrice;
        /**
         * The discount in the XML, null if there is none.
         */
        private Element discount;

        public Line() {
        }

        public Line(String name, BigDecimal quantity, String unit, BigDecimal price, BigDecimal vatPercent) {
            this.name = name;
            this.quantity = quantity;
            this.unit = unit;
            this.price = price;
            this.vatPercent = vatPercent;
        }

        /**
         * Quantity × price, rounded to cents, less the discount. Other allowances and charges the item has in the XML are
         * included. Null if quantity or price is missing.
         */
        public BigDecimal total() {
            if (quantity == null || price == null)
                return null;
            BigDecimal total = quantity.multiply(price).setScale(2, RoundingMode.HALF_UP);
            if (discountPercent != null)
                total = total.subtract(Discount.part(total, discountPercent));
            return total.add(InvoiceTotals.otherAllowances(element, discount));
        }

        /**
         * The discount and the other allowances and charges of the item as they are in the XML, see
         * {@link InvoiceData#totals()}.
         */
        public List<Allowance> allowances() {
            return InvoiceTotals.allowances(find(element, "SpecifiedLineTradeSettlement"));
        }
    }

    /**
     * An allowance (discount) or a charge, of an item or of the whole invoice.
     *
     * @param reason   Null if the XML has none.
     * @param percent  Null if the XML has none.
     * @param amount   What it adds to the net amount: negative for an allowance.
     * @param charge   True for a charge.
     * @param category The VAT category. Null for one of an item, it has that of the item.
     * @param rate     The VAT rate in percent, null if there is none.
     */
    public record Allowance(String reason, BigDecimal percent, BigDecimal amount, boolean charge, String category,
                            BigDecimal rate) {
    }

    /**
     * Sums of the invoice, as they are written to the XML.
     *
     * @param net   Sum without VAT (tax basis).
     * @param vat   VAT.
     * @param gross Total with VAT.
     * @param due   Amount due: total minus prepaid amount plus rounding.
     */
    public record Totals(BigDecimal net, BigDecimal vat, BigDecimal gross, BigDecimal due) {
    }

    /**
     * An entry of the VAT breakdown of the XML.
     *
     * @param category The VAT category code (S, Z, E, AE, K, G, O, ...).
     * @param rate     The rate in percent, null if the category has none.
     * @param basis    The net amount the VAT is calculated from.
     * @param tax      The VAT.
     */
    public record VatBreakdown(String category, BigDecimal rate, BigDecimal basis, BigDecimal tax) {
    }

    /**
     * Net amount for one VAT rate. Used instead of items by the profiles MINIMUM and BASIC WL,
     * which only carry the sums of an invoice.
     */
    public static final class VatAmount {
        public BigDecimal net;
        public BigDecimal vatPercent;

        /**
         * VAT category from the XML, null for a new amount.
         */
        @JsonProperty
        String category;
        /**
         * Values as read from the XML. The VAT is only calculated again if net amount or rate were changed,
         * so an unchanged invoice keeps its sums exactly.
         */
        BigDecimal readNet;
        BigDecimal readRate;
        BigDecimal readVat;

        public VatAmount() {
        }

        public VatAmount(BigDecimal net, BigDecimal vatPercent) {
            this.net = net;
            this.vatPercent = vatPercent;
        }

        private static boolean same(BigDecimal a, BigDecimal b) {
            return a != null && b != null && a.compareTo(b) == 0;
        }

        /**
         * The VAT of this amount, rounded to cents. Null if net amount or rate is missing.
         */
        public BigDecimal vat() {
            if (readVat != null && same(net, readNet) && (same(vatPercent, readRate) || Objects.equals(vatPercent, readRate)))
                return readVat;
            if (net == null || vatPercent == null)
                return null;
            return net.multiply(vatPercent).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        }
    }

    /**
     * The fields the text templates of the seller can use, with their formats (see {@link TextTemplate}): the lines
     * of an invoice. Not the texts that are made of the templates, and no blocks.
     */
    public static Map<String, FieldDef.Format> templateFields() {
        Map<String, FieldDef.Format> fields = new LinkedHashMap<>();
        for (FieldDef f : FieldCatalog.of(InvoiceDocument.ID).fields())
            if (f.inTexts && f.kind == FieldDef.Kind.LINE)
                fields.put(f.id, f.format);
        fields.remove("paymentReference");
        return fields;
    }

    /**
     * The texts a seller can have a template for.
     */
    public enum TemplateText {
        REFERENCE, TERMS, NOTE
    }

    /**
     * The texts the templates of the {@link #seller} are used for if they are empty. All of them for a new invoice.
     * None for an invoice that was read, so it is never changed by them, until the user chooses a preset as its seller
     * (all of them) or empties a text (this one).
     */
    public final Set<TemplateText> templateTexts = EnumSet.allOf(TemplateText.class);

    /**
     * Guideline id (BT-24), see {@link #PROFILE_EN16931} and {@link #PROFILE_XRECHNUNG}.
     * An invoice may use another one.
     */
    public String profile = PROFILE_EN16931;
    public String documentCode = TYPE_INVOICE;
    public String number;
    public LocalDate issueDate = LocalDate.now();
    public LocalDate deliveryDate;
    /**
     * Invoicing period (BG-14), e.g. the month of a service. Either end may be missing.
     */
    public LocalDate periodStart;
    public LocalDate periodEnd;
    public LocalDate dueDate;
    /**
     * Dates of the XML that couldn't be read (caption to text), e.g. a month format without a day.
     */
    private final Map<String, String> unreadableDates = new HashMap<>();
    /**
     * The caption of the due date in {@link #unreadableDates}.
     */
    private static final String DUE_DATE = "Due date";
    public String currency = "EUR";
    /**
     * Reference of the buyer (BT-10). For XRechnung this is the "Leitweg-ID".
     */
    public String buyerReference;
    /**
     * The remittance information (BT-83): what the buyer should put in the payment. See {@link #remittance()}.
     */
    public String paymentReference;
    public String paymentTerms;
    /**
     * The payment term of the business: the days until a new invoice is due if the buyer has none of their own, see
     * {@link #daysUntilDue()}. Null for none. Not part of the invoice.
     */
    public Integer businessPaymentDays;
    /**
     * The values that were set by {@link #applyBuyerPaymentDefaults} and {@link #updateDueDate}, null if there was
     * nothing to set. As long as the invoice has them, they follow the buyer and the issue date; other values are those
     * of the user.
     */
    private String defaultTerms;
    private LocalDate defaultDueDate;
    public String note;
    /**
     * Number of the preceding invoice (BT-25), e.g. the invoice a cancellation invoice (credit note) cancels.
     */
    public String precedingInvoice;
    /**
     * Why the items with 0 % have no VAT, for all of them. Null if it isn't chosen, or if the items of an XML have
     * different reasons: then each keeps its own.
     */
    public ZeroVat zeroVat;
    /**
     * The text of the reason (BT-120), null or blank for the usual one, see {@link #vatExemptionText()}.
     */
    public String vatExemptionReason;
    /**
     * The texts of the reasons chosen before, see {@link #chooseZeroVat}.
     */
    private final Map<ZeroVat, String> otherReasons = new HashMap<>();

    public final Party seller = new Party();
    public final Party buyer = new Party();

    /**
     * The items. Not used by the profiles MINIMUM and BASIC WL, see {@link #hasItems()}.
     */
    public final List<Line> lines = new ArrayList<>();

    /**
     * The discount on all items. It is replaced when the XML is read again. Not used by the profiles without items: their
     * amounts are those with the discount.
     */
    public Discount discount = new Discount();

    /**
     * What the buyer may deduct for paying within {@link #cashDiscountDays} days, in percent. Null if there is no such
     * offer. See {@link CashDiscount}.
     */
    public BigDecimal cashDiscountPercent;
    public Integer cashDiscountDays;

    /**
     * Net amounts per VAT rate, used instead of the items by the profiles MINIMUM and BASIC WL.
     */
    public final List<VatAmount> vatAmounts = new ArrayList<>();

    /**
     * The invoice XML with all data.
     */
    private Document document;
    /**
     * Where the XML comes from if the invoice was read from another form (UBL, ZUGFeRD 1), null if not.
     */
    private CiiConverter converter;
    /**
     * If the place of delivery in the XML is the one of {@link #writeDeliverTo}: it follows the buyer.
     */
    private boolean deliverToBuyer;
    /**
     * The VAT breakdown and the allowances and charges of the whole invoice, while the profile is MINIMUM, which doesn't
     * have them. They come back with another profile.
     */
    private final List<Element> notInMinimum = new ArrayList<>();

    /**
     * Creates an empty invoice.
     */
    public InvoiceData() {
        this(CiiXml.newDocument());
    }

    private InvoiceData(Document document) {
        this.document = document;
    }

    private static boolean isSet(String s) {
        return s != null && !s.isBlank();
    }

    private static String trim(String s) {
        return isSet(s) ? s.trim() : null;
    }

    private static String upper(String s) {
        return isSet(s) ? s.trim().toUpperCase(Locale.ROOT) : null;
    }

    /**
     * Checks if the profile is XRechnung.
     */
    public boolean isXRechnung() {
        return profile != null && profile.toLowerCase(Locale.ROOT).contains("xrechnung");
    }

    private boolean isProfile(String part) {
        return profile != null && profile.toLowerCase(Locale.ROOT).contains(part);
    }

    /**
     * If the profile had items at the last update. Used to detect a change to a profile without items.
     */
    private boolean itemsShown = true;
    /**
     * True if the numbers of the items (BT-126) follow their order, as on the page: also after one was moved or removed.
     * Other numbers of an invoice that was read stay as they are.
     */
    private boolean numberedInOrder = true;

    /**
     * Checks if the profile has items. MINIMUM and BASIC WL have none, they use {@link #vatAmounts}.
     */
    public boolean hasItems() {
        return !isProfile("minimum") && !isProfile("basicwl");
    }

    /**
     * Groups of fields that not every profile has.
     */
    public enum Field {
        NOTE, DELIVERY_DATE,
        /**
         * Invoicing period, the start and the end of the service.
         */
        PERIOD,
        /**
         * Due date and payment terms.
         */
        PAYMENT,
        /**
         * IBAN of the seller.
         */
        BANK_ACCOUNT,
        /**
         * Account holder and BIC.
         */
        ACCOUNT_DETAILS,
        /**
         * VAT category and reason of items or amounts without VAT.
         */
        VAT_EXEMPTION,
        /**
         * Street, postcode, city and state of the seller.
         */
        SELLER_ADDRESS, SELLER_EMAIL,
        /**
         * Contact person and phone of the seller.
         */
        SELLER_CONTACT,
        /**
         * Address, country, VAT ID and e-mail of the buyer.
         */
        BUYER_DETAILS
    }

    /**
     * Checks if the profile has these fields. Fields the profile doesn't have are not written,
     * their elements are removed from the XML (the schema of the profile doesn't allow them).
     * MINIMUM has only names, tax registrations of the seller and the sums. BASIC and BASIC WL have no contact person,
     * account holder and BIC.
     */
    public boolean supports(Field field) {
        if (isProfile("minimum"))
            return false;
        return (field != Field.SELLER_CONTACT && field != Field.ACCOUNT_DETAILS) || !isProfile("basic");
    }

    /**
     * BASIC WL has a VAT breakdown without items. MINIMUM only has the totals.
     */
    private boolean hasVatBreakdownWithoutItems() {
        return isProfile("basicwl");
    }

    /**
     * The data the user enters together. The wizard has a step for each.
     */
    public enum Part {
        SELLER, BUYER, ITEMS, PAYMENT
    }

    /**
     * Something that is missing or wrong, see {@link #check()}.
     *
     * @param part      Where it is corrected.
     * @param text      What is wrong, in the language of the program.
     * @param withItems True if the items show it, too: the reason for 0 % needs it, and that is chosen there.
     */
    public record DataProblem(Part part, String text, boolean withItems) {

        DataProblem(Part part, String text) {
            this(part, text, false);
        }
    }

    /**
     * Lists what is missing or wrong for a valid invoice of the selected profile.
     *
     * @return The problems, empty if the data is complete.
     */
    public List<DataProblem> check() {
        List<DataProblem> problems = new ArrayList<>();
        if (!isSet(number))
            problems.add(new DataProblem(Part.ITEMS, I18n.t("check.number")));
        if (issueDate == null)
            problems.add(new DataProblem(Part.ITEMS, unreadableDates.containsKey("Issue date")
                    ? I18n.t("check.issueDate.unreadable", unreadableDates.get("Issue date"))
                    : I18n.t("check.issueDate.missing")));
        if (!isSet(currency) || !currency.trim().matches("[A-Za-z]{3}"))
            problems.add(new DataProblem(Part.ITEMS, I18n.t("check.currency")));
        else if (!BusinessTerms.isCode("Currency", upper(currency)))
            problems.add(new DataProblem(Part.ITEMS, I18n.t("check.currency.unknown", currency.trim())));
        if (supports(Field.PERIOD) && periodStart != null && periodEnd != null && periodEnd.isBefore(periodStart))
            problems.add(new DataProblem(Part.ITEMS, I18n.t("check.period")));
        // MINIMUM and BASIC WL only carry the sums: no items, and less data of the parties.
        boolean itemless = !hasItems();
        checkParty(problems, Part.SELLER, seller, supports(Field.SELLER_ADDRESS), true, hasVatIds());
        checkParty(problems, Part.BUYER, buyer, supports(Field.BUYER_DETAILS), supports(Field.BUYER_DETAILS),
                supports(Field.BUYER_DETAILS) && hasVatIds());
        if (!isSet(seller.vatId) && !isSet(seller.taxId))
            problems.add(new DataProblem(Part.SELLER, I18n.t("check.sellerTax")));
        else if (!supports(Field.SELLER_ADDRESS) && !isSet(seller.vatId) && !isRegistered("SellerTradeParty"))
            // MINIMUM has no other identifier of the seller, see writeSellerId.
            problems.add(new DataProblem(Part.SELLER, I18n.t("check.minimum.vatId")));
        checkZeroVat(problems);
        if (itemless) {
            // Without amounts, they are taken from the items when writing.
            if (vatAmounts.isEmpty() && lines.stream().noneMatch(l -> l.total() != null && l.vatPercent != null))
                problems.add(new DataProblem(Part.ITEMS, I18n.t("check.noAmounts")));
            for (int i = 0; i < vatAmounts.size(); ++i) {
                VatAmount a = vatAmounts.get(i);
                final int n = i + 1;
                if (a.net == null)
                    problems.add(new DataProblem(Part.ITEMS, I18n.t("check.amount.net", n)));
                if (a.vatPercent == null)
                    problems.add(new DataProblem(Part.ITEMS, I18n.t("check.amount.vat", n)));
                else if (a.vatPercent.signum() < 0)
                    problems.add(new DataProblem(Part.ITEMS, I18n.t("check.amount.vatNegative", n)));
                else if (a.vatPercent.signum() == 0 && supports(Field.VAT_EXEMPTION) && zeroCategory(a.category) == null)
                    problems.add(new DataProblem(Part.ITEMS, I18n.t("check.amount.zeroVat", n)));
            }
        } else if (lines.isEmpty()) {
            problems.add(new DataProblem(Part.ITEMS, I18n.t("check.noItems")));
        }
        for (int i = 0; i < (itemless ? 0 : lines.size()); ++i) {
            Line l = lines.get(i);
            final int n = i + 1;
            if (!isSet(l.name))
                problems.add(new DataProblem(Part.ITEMS, I18n.t("check.item.name", n)));
            if (l.quantity == null)
                problems.add(new DataProblem(Part.ITEMS, I18n.t("check.item.quantity", n)));
            if (l.price == null)
                problems.add(new DataProblem(Part.ITEMS, I18n.t("check.item.price", n)));
            else if (l.price.signum() < 0 && !isProfile("extended"))
                problems.add(new DataProblem(Part.ITEMS, I18n.t("check.item.priceNegative", n)));
            if (l.discountPercent != null && l.discountPercent.signum() < 0)
                problems.add(new DataProblem(Part.ITEMS, I18n.t("check.item.discount", n)));
            if (l.vatPercent == null)
                problems.add(new DataProblem(Part.ITEMS, I18n.t("check.item.vat", n)));
            else if (l.vatPercent.signum() < 0)
                problems.add(new DataProblem(Part.ITEMS, I18n.t("check.item.vatNegative", n)));
            else if (l.vatPercent.signum() == 0 && zeroCategory(l.category) == null)
                problems.add(new DataProblem(Part.ITEMS, I18n.t("check.item.zeroVat", n)));
            if (!isSet(l.unit))
                problems.add(new DataProblem(Part.ITEMS, I18n.t("check.item.unit", n)));
            else if (!BusinessTerms.isCode("Unit", upper(l.unit)))
                problems.add(new DataProblem(Part.ITEMS, I18n.t("check.item.unitUnknown", n, l.unit.trim())));
        }
        if (!itemless && (discount.percent != null && discount.percent.signum() < 0
                || discount.amount != null && discount.amount.signum() < 0))
            problems.add(new DataProblem(Part.ITEMS, I18n.t("check.discount")));
        if (supports(Field.PAYMENT) && (cashDiscountPercent != null || cashDiscountDays != null)
                && !CashDiscount.isValid(cashDiscountPercent, cashDiscountDays))
            problems.add(new DataProblem(Part.PAYMENT, I18n.t("check.cashDiscount")));
        if (supports(Field.NOTE))
            checkTemplate(problems, note, TemplateText.NOTE, seller.noteTemplate, I18n.t("invoice.field.note"));
        if (supports(Field.PAYMENT)) {
            checkTemplate(problems, paymentTerms, TemplateText.TERMS, seller.termsTemplate,
                    I18n.t("invoice.paymentTerms"));
            checkTemplate(problems, paymentReference, TemplateText.REFERENCE, seller.referenceTemplate,
                    I18n.t("paymentCode.text"));
        }
        if (supports(Field.PAYMENT) && dueDate == null && !isSet(paymentTermsText()))
            problems.add(new DataProblem(Part.PAYMENT, I18n.t("check.dueOrTerms")));
        if (isXRechnung()) {
            if (!isSet(buyerReference))
                problems.add(new DataProblem(Part.BUYER, I18n.t("check.xr.ref")));
            if (!isSet(seller.contactName()) || !isSet(seller.phone) || !isSet(seller.email))
                problems.add(new DataProblem(Part.SELLER, I18n.t("check.xr.contact")));
            if (!isSet(buyer.email))
                problems.add(new DataProblem(Part.BUYER, I18n.t("check.xr.buyerEmail")));
            if (!isSet(seller.iban) && isPaidByTransfer())
                problems.add(new DataProblem(Part.SELLER, I18n.t("check.xr.iban")));
        }
        return problems;
    }

    /**
     * What an invoice needs with the reasons of the items with 0 %, e.g. the VAT IDs of both parties for an
     * intra-Community supply.
     */
    private void checkZeroVat(List<DataProblem> problems) {
        Set<String> categories = zeroCategories();
        if (zeroVat == ZeroVat.EXEMPT && categories.contains("E") && vatExemptionText() == null && !hasExemptionCode())
            problems.add(new DataProblem(Part.ITEMS, I18n.t("check.zeroVat.reason")));
        if (categories.contains("K") && !hasServiceDate())
            problems.add(new DataProblem(Part.ITEMS, I18n.t("check.zeroVat.date", ZeroVat.INTRA_COMMUNITY.label())));
        if (categories.contains("O") && (categories.size() > 1 || hasVat()) && !isProfile("extended"))
            problems.add(new DataProblem(Part.ITEMS, I18n.t("check.zeroVat.all", ZeroVat.NOT_SUBJECT.label())));
        // The rules about the parties are rules of the items.
        if (!hasItems())
            return;
        for (ZeroVat reason : List.of(ZeroVat.INTRA_COMMUNITY, ZeroVat.EXPORT))
            if (categories.contains(reason.category) && !isSet(seller.vatId) && !hasTaxRepresentative())
                problems.add(new DataProblem(Part.SELLER, I18n.t("check.zeroVat.sellerVatId", reason.label()), true));
        for (ZeroVat reason : List.of(ZeroVat.REVERSE_CHARGE, ZeroVat.INTRA_COMMUNITY))
            if (categories.contains(reason.category) && !isSet(buyer.vatId)
                    && !(reason == ZeroVat.REVERSE_CHARGE && isRegistered("BuyerTradeParty")))
                problems.add(new DataProblem(Part.BUYER, I18n.t("check.zeroVat.buyerVatId", reason.label()), true));
        if (categories.contains("O") && isSet(seller.vatId) && !isSet(seller.taxId) && !isRegistered("SellerTradeParty"))
            problems.add(new DataProblem(Part.SELLER, I18n.t("check.zeroVat.taxNumber", ZeroVat.NOT_SUBJECT.label()), true));
    }

    /**
     * What looks like a mistake in the data of a party. The invoice is valid with it, so these are no problems of
     * {@link #check()}.
     */
    public List<String> hints(Role role) {
        boolean isSeller = role == Role.SELLER;
        Party p = isSeller ? seller : buyer;
        List<String> hints = new ArrayList<>();
        if (supports(isSeller ? Field.SELLER_ADDRESS : Field.BUYER_DETAILS) && !isXRechnung() && !isSet(p.zip))
            hints.add(I18n.t(isSeller ? "check.seller.zip" : "check.buyer.zip"));
        if (isSeller || supports(Field.BUYER_DETAILS))
            hints.add(p.vatIdProblem());
        if (supports(isSeller ? Field.SELLER_EMAIL : Field.BUYER_DETAILS))
            hints.add(p.emailProblem());
        if (isSeller && supports(Field.BANK_ACCOUNT))
            hints.add(p.ibanProblem());
        if (isSeller && supports(Field.ACCOUNT_DETAILS))
            hints.add(p.bicProblem());
        hints.removeIf(Objects::isNull);
        return hints;
    }

    /**
     * What looks like a mistake in the invoice itself, or is missing although most invoices need it. The invoice is
     * valid with it, as with {@link #hints(Role)}.
     */
    public List<String> hints() {
        List<String> hints = new ArrayList<>();
        if (zeroVat != null && supports(Field.VAT_EXEMPTION) && zeroCategories().isEmpty())
            hints.add(I18n.t("invoice.zeroVat.unused"));
        // A credit note is about another invoice, and a small business doesn't have to say it (§ 34a UStDV).
        if (supports(Field.DELIVERY_DATE) && !TYPE_CREDIT_NOTE.equals(documentCode)
                && zeroVat != ZeroVat.SMALL_BUSINESS && !hasServiceDate() && !itemsHaveServiceDates())
            hints.add(I18n.t("check.serviceDate"));
        if (hasItems()) {
            BigDecimal hundred = BigDecimal.valueOf(100);
            BigDecimal sum = BigDecimal.ZERO;
            for (int i = 0; i < lines.size(); ++i) {
                Line l = lines.get(i);
                sum = sum.add(l.total() == null ? BigDecimal.ZERO : l.total());
                if (l.discountPercent != null && l.discountPercent.compareTo(hundred) > 0)
                    hints.add(I18n.t("check.item.discountHigh", i + 1));
            }
            if (discount.percent != null && discount.percent.compareTo(hundred) > 0
                    || discount.amount != null && discount.amount.compareTo(sum) > 0)
                hints.add(I18n.t("check.discountHigh"));
        }
        if (converter != null && !converter.lost.isEmpty()) {
            List<String> names = new ArrayList<>();
            for (String name : converter.lost)
                names.add(I18n.has("invoice.lost." + name) ? I18n.t("invoice.lost." + name) : name);
            hints.add(I18n.t("invoice.lost", String.join(", ", names)));
        }
        return hints;
    }

    /**
     * If the invoice says when the goods were delivered or the service was done, also with a date of the XML that can't
     * be read.
     */
    private boolean hasServiceDate() {
        return deliveryDate != null || periodStart != null || periodEnd != null
                || unreadableDates.containsKey("Delivery date") || unreadableDates.containsKey("Period start")
                || unreadableDates.containsKey("Period end");
    }

    /**
     * If every item of the XML has a date or period of its own.
     */
    private boolean itemsHaveServiceDates() {
        if (!hasItems() || lines.isEmpty())
            return false;
        for (Line l : lines)
            if (find(l.element, "SpecifiedLineTradeSettlement", "BillingSpecifiedPeriod") == null
                    && find(l.element, "SpecifiedLineTradeDelivery", "ActualDeliverySupplyChainEvent") == null)
                return false;
        return true;
    }

    // ---------------------------------------------------------------- items without VAT

    /**
     * The VAT category of an item or amount with 0 %.
     *
     * @param existing Its category in the XML.
     * @return Null if it isn't known: the reason has to be chosen, see {@link #zeroVat}.
     */
    private String zeroCategory(String existing) {
        return zeroVat != null ? zeroVat.category : ZeroVat.isCategory(existing) ? existing : null;
    }

    /**
     * Chooses why the items with 0 % have no VAT. The text belongs to the reason: the one of the reason before comes back
     * if that is chosen again.
     *
     * @param reason Null for none. Items of an XML with different reasons have their own again then.
     */
    public void chooseZeroVat(ZeroVat reason) {
        otherReasons.put(zeroVat, vatExemptionReason);
        zeroVat = reason;
        vatExemptionReason = otherReasons.get(reason);
        if (reason == null && !hasDifferentZeroVat()) {
            for (Line l : lines)
                if (ZeroVat.of(l.category, null) != null)
                    l.category = null;
            for (VatAmount a : vatAmounts)
                if (ZeroVat.of(a.category, null) != null)
                    a.category = null;
        }
    }

    /**
     * The VAT categories of the items or amounts with 0 %, with null for those that aren't known.
     */
    private Set<String> zeroCategories() {
        Set<String> own = ownZeroCategories();
        return zeroVat == null || own.isEmpty() ? own : Set.of(zeroVat.category);
    }

    /**
     * The VAT categories the items or amounts with 0 % have in the XML, without the chosen reason. Null for those that
     * have none.
     */
    private Set<String> ownZeroCategories() {
        Set<String> categories = new HashSet<>();
        if (!supports(Field.VAT_EXEMPTION))
            return categories;
        // Without amounts, they are taken from the items when writing.
        if (hasItems() || vatAmounts.isEmpty()) {
            for (Line l : lines)
                if (l.vatPercent != null && l.vatPercent.signum() == 0)
                    categories.add(ZeroVat.isCategory(l.category) ? l.category : null);
        } else {
            for (VatAmount a : vatAmounts)
                if (a.vatPercent != null && a.vatPercent.signum() == 0)
                    categories.add(ZeroVat.isCategory(a.category) ? a.category : null);
        }
        return categories;
    }

    /**
     * If the VAT ID of the buyer has to be on the invoice, as with reverse charge and an intra-Community supply (§ 14a
     * UStG).
     */
    boolean needsBuyerVatId() {
        Set<String> categories = zeroCategories();
        return categories.contains("AE") || categories.contains("K");
    }

    /**
     * If the items of the XML have different reasons for 0 %. They keep them as long as {@link #zeroVat} is not set.
     */
    public boolean hasDifferentZeroVat() {
        Set<String> own = ownZeroCategories();
        own.remove(null);
        return own.size() > 1;
    }

    /**
     * If items or amounts have another rate than 0 %.
     */
    private boolean hasVat() {
        if (hasItems() || vatAmounts.isEmpty())
            return lines.stream().anyMatch(l -> l.vatPercent != null && l.vatPercent.signum() != 0);
        return vatAmounts.stream().anyMatch(a -> a.vatPercent != null && a.vatPercent.signum() != 0);
    }

    /**
     * The text why there is no VAT (BT-120), as it is written and printed: the one of the user or the usual one of
     * {@link #zeroVat}. Null if there is none.
     */
    public String vatExemptionText() {
        // The rate is 0 % then, that needs no reason and must not have one.
        if (zeroVat == ZeroVat.ZERO_RATED)
            return null;
        return isSet(vatExemptionReason) ? vatExemptionReason.trim() : zeroVat == null ? null : zeroVat.text();
    }

    /**
     * If the XML says with a code (BT-121) why items are exempt.
     */
    private boolean hasExemptionCode() {
        for (Element t : children(settlement(), "ApplicableTradeTax"))
            if ("E".equals(text(t, "CategoryCode")) && text(t, "ExemptionReasonCode") != null)
                return true;
        return false;
    }

    private Element agreement() {
        return find(document.getDocumentElement(), "SupplyChainTradeTransaction", "ApplicableHeaderTradeAgreement");
    }

    /**
     * If the XML has the VAT ID of a tax representative of the seller (BT-63). It counts like the one of the seller.
     */
    private boolean hasTaxRepresentative() {
        return find(agreement(), "SellerTaxRepresentativeTradeParty") != null;
    }

    /**
     * If the XML has the registration number of a party (BT-30, BT-47), e.g. of the commercial register.
     */
    private boolean isRegistered(String party) {
        return text(agreement(), party, "SpecifiedLegalOrganization", "ID") != null;
    }

    /**
     * If the VAT IDs are written: an invoice that is not subject to VAT must not have them (BR-O-2).
     */
    private boolean hasVatIds() {
        return !hasItems() || !zeroCategories().contains("O");
    }

    /**
     * Takes the default payment terms of the buyer (from a preset) over into the invoice: the terms and the due date
     * (days after the issue date), each if it is empty or still the one of the buyer before. If the new buyer has none,
     * the terms of the buyer before are removed, and the due date is that of the business.
     *
     * @return True if something was changed.
     */
    public boolean applyBuyerPaymentDefaults() {
        if (!supports(Field.PAYMENT))
            return false;
        boolean changed = false;
        if (!isSet(paymentTerms) || paymentTerms.equals(defaultTerms)) {
            defaultTerms = isSet(buyer.paymentTerms) ? buyer.paymentTerms.trim() : null;
            if (defaultTerms != null || isSet(paymentTerms)) {
                changed = !Objects.equals(paymentTerms, defaultTerms);
                paymentTerms = defaultTerms;
            }
        }
        if (dueDate == null || dueDate.equals(defaultDueDate))
            changed |= setDefaultDueDate();
        return changed;
    }

    /**
     * Tells which preset the buyer belongs to, after a new invoice was started from the data of another one. A missing
     * due date is calculated. Terms and a due date that are those of the preset follow the buyer and the issue date
     * from now on, all others stay as they are.
     *
     * @param preset Null if the buyer belongs to none.
     * @return True if the due date was changed.
     */
    public boolean useBuyerPreset(Party preset) {
        buyer.paymentTerms = preset == null ? null : preset.paymentTerms;
        buyer.paymentDays = preset == null ? null : preset.paymentDays;
        // A due date that can't be read is not missing.
        if (!supports(Field.PAYMENT) || unreadableDates.containsKey(DUE_DATE))
            return false;
        if (isSet(paymentTerms) && isSet(buyer.paymentTerms) && paymentTerms.trim().equals(buyer.paymentTerms.trim()))
            defaultTerms = paymentTerms;
        if (dueDate == null)
            return setDefaultDueDate();
        Integer days = daysUntilDue();
        if (issueDate != null && days != null && dueDate.equals(issueDate.plusDays(days)))
            defaultDueDate = dueDate;
        return false;
    }

    /**
     * Calculates the due date again after something it depends on was changed: the issue date, the type of the document
     * or the seller with its text templates. One that was entered or removed by the user stays as it is.
     *
     * @return True if it was changed.
     */
    public boolean updateDueDate() {
        // While a date is typed there is none for a moment.
        if (!supports(Field.PAYMENT) || issueDate == null || unreadableDates.containsKey(DUE_DATE))
            return false;
        return Objects.equals(dueDate, defaultDueDate) && setDefaultDueDate();
    }

    private boolean setDefaultDueDate() {
        Integer days = daysUntilDue();
        defaultDueDate = issueDate == null || days == null ? null : issueDate.plusDays(days);
        boolean changed = !Objects.equals(dueDate, defaultDueDate);
        dueDate = defaultDueDate;
        return changed;
    }

    /**
     * The days until the invoice is due: those of the buyer, else those of the business. The latter are only for an
     * invoice that doesn't say otherwise when it is to be paid.
     *
     * @return Null if there are none.
     */
    private Integer daysUntilDue() {
        if (buyer.paymentDays != null)
            return buyer.paymentDays;
        // The buyer doesn't pay a credit note.
        if (TYPE_CREDIT_NOTE.equals(documentCode))
            return null;
        // Terms say it themselves: those of the buyer, terms without a due date, and a template that doesn't print it.
        if (isSet(buyer.paymentTerms))
            return null;
        if (isSet(paymentTerms))
            return dueDate == null ? null : businessPaymentDays;
        boolean template = templateTexts.contains(TemplateText.TERMS) && isSet(seller.termsTemplate);
        return template && !seller.termsTemplate.contains("{dueDate") ? null : businessPaymentDays;
    }

    /**
     * @param address        True if the address is required.
     * @param countryNeeded  True if the country is required even without the address.
     * @param vatId          True if the VAT ID is written.
     */
    private void checkParty(List<DataProblem> problems, Part part, Party p, boolean address, boolean countryNeeded,
                            boolean vatId) {
        String key = part == Part.SELLER ? "check.seller." : "check.buyer.";
        if (!isSet(p.fullName()))
            problems.add(new DataProblem(part, I18n.t(key + "name")));
        if (address && !isSet(p.city))
            problems.add(new DataProblem(part, I18n.t(key + "city")));
        // Some countries have no postcodes, see hints(). Only XRechnung needs one (BR-DE-4, BR-DE-9).
        if (address && isXRechnung() && !isSet(p.zip))
            problems.add(new DataProblem(part, I18n.t(key + "zip")));
        if ((address || countryNeeded || isSet(p.country)) && (!isSet(p.country) || !p.country.trim().matches("[A-Za-z]{2}")))
            problems.add(new DataProblem(part, I18n.t(key + "country")));
        else if (countryNeeded && !BusinessTerms.isCode("Country", upper(p.country)))
            problems.add(new DataProblem(part, I18n.t(key + "countryUnknown", p.country.trim())));
        if (vatId && !p.hasVatCountry())
            problems.add(new DataProblem(part, I18n.t(key + "vatId")));
    }

    /**
     * Writes the fields into the XML and calculates the sums, see {@link #applyToDocument()}.
     */
    public Totals totals() {
        return applyToDocument();
    }

    /**
     * Writes the fields into the XML, calculates the sums and gives the VAT breakdown as it is in the XML.
     */
    public List<VatBreakdown> vatBreakdown() {
        applyToDocument();
        return InvoiceTotals.breakdown(document.getDocumentElement());
    }

    /**
     * Writes the fields into the XML, calculates the sums and gives the net totals of the items as they are in the XML
     * (allowances and charges of the items included), in the order of {@link #lines}.
     */
    public List<BigDecimal> lineTotals() {
        applyToDocument();
        return InvoiceTotals.lineTotals(document.getDocumentElement());
    }

    /**
     * The discount and the other allowances and charges of the whole invoice as they are in the XML, see
     * {@link #totals()}. One for several VAT rates has a part for each.
     */
    public List<Allowance> allowances() {
        return InvoiceTotals.allowances(settlement());
    }

    /**
     * Creates the invoice XML (CII). Use {@link #check()} before.
     */
    public byte[] toXml() {
        applyToDocument();
        return CiiXml.serialize(document);
    }

    /**
     * Reads an invoice XML: CII, UBL or ZUGFeRD 1. All data is kept, also the data without a field in this class. From
     * UBL and ZUGFeRD 1 that is what CII has a place for, see {@link #fileFields()} for the rest.
     *
     * @throws IOException If the XML can't be read or is no invoice in one of these forms.
     */
    public static InvoiceData fromXml(byte[] xml) throws IOException {
        Document file = CiiXml.parseXml(xml);
        CiiConverter converter = CiiConverter.convert(file);
        if (converter == null && !CiiXml.isInvoice(file))
            throw new IOException(I18n.t("invoice.xml.unknown", file.getDocumentElement().getNodeName()));
        InvoiceData d = new InvoiceData(converter == null ? file : converter.cii);
        d.converter = converter;
        d.templateTexts.clear();
        d.readFromDocument();
        return d;
    }

    /**
     * Replaces the whole content by another invoice XML, see {@link #fromXml}. This object is not changed if the XML is
     * not valid.
     *
     * @throws IOException If the XML can't be read or is no invoice.
     */
    public void replaceXml(byte[] xml) throws IOException {
        // Reading is the real test: it must work before anything of this object is replaced.
        InvoiceData read = fromXml(xml);
        document = read.document;
        converter = read.converter;
        defaultTerms = null;
        defaultDueDate = null;
        templateTexts.clear();
        // They belong to the seller before.
        seller.copyTemplates(new Party());
        readFromDocument();
    }

    // ---------------------------------------------------------------- write

    /**
     * Writes the fields into the XML. Only values that differ from the XML are written, everything else
     * keeps its form. Empty fields remove their element. Afterwards the sums are calculated.
     *
     * @return The sums.
     */
    public Totals applyToDocument() {
        Element root = document.getDocumentElement();

        Element context = ensure(root, "ExchangedDocumentContext");
        set(context, profile, "GuidelineSpecifiedDocumentContextParameter", "ID");
        if (isXRechnung() && find(context, "BusinessProcessSpecifiedDocumentContextParameter") == null)
            set(context, XRECHNUNG_PROCESS, "BusinessProcessSpecifiedDocumentContextParameter", "ID");

        Element exchanged = ensure(root, "ExchangedDocument");
        set(exchanged, number, "ID");
        set(exchanged, isSet(documentCode) ? documentCode : TYPE_INVOICE, "TypeCode");
        setDate(exchanged, issueDate, "IssueDateTime");

        Element tx = ensure(root, "SupplyChainTradeTransaction");
        boolean items = hasItems();
        // Changing from a profile with items to one without: the amounts follow from the items.
        if (!items && itemsShown) {
            vatAmounts.clear();
            amountsFromItems(find(tx, "ApplicableHeaderTradeSettlement"));
        }
        itemsShown = items;
        // MINIMUM and BASIC WL allow no items. The items stay in the list, in case the profile is changed back.
        writeLines(tx, items ? lines : List.of());

        Element agreement = ensure(tx, "ApplicableHeaderTradeAgreement");
        set(agreement, buyerReference, "BuyerReference");
        writeParty(ensure(agreement, "SellerTradeParty"), seller, true);
        writeParty(ensure(agreement, "BuyerTradeParty"), buyer, false);

        Element delivery = ensure(tx, "ApplicableHeaderTradeDelivery");
        setDate(delivery, supports(Field.DELIVERY_DATE) ? deliveryDate : null, "ActualDeliverySupplyChainEvent", "OccurrenceDateTime");
        writeDeliverTo(delivery);

        Element settlement = ensure(tx, "ApplicableHeaderTradeSettlement");
        setDate(settlement, supports(Field.PERIOD) ? periodStart : null, "BillingSpecifiedPeriod", "StartDateTime");
        setDate(settlement, supports(Field.PERIOD) ? periodEnd : null, "BillingSpecifiedPeriod", "EndDateTime");
        set(settlement, upper(currency), "InvoiceCurrencyCode");
        writeBankAccount(settlement);
        setDate(settlement, supports(Field.PAYMENT) ? dueDate : null, "SpecifiedTradePaymentTerms", "DueDateDateTime");
        set(settlement, isProfile("minimum") ? null : precedingInvoice, "InvoiceReferencedDocument", "IssuerAssignedID");

        if (isProfile("minimum")) {
            for (String name : List.of("ApplicableTradeTax", "SpecifiedTradeAllowanceCharge",
                    "SpecifiedLogisticsServiceCharge"))
                for (Element e : children(settlement, name)) {
                    settlement.removeChild(e);
                    notInMinimum.add(e);
                }
        } else {
            for (Element e : notInMinimum)
                insert(settlement, e);
            notInMinimum.clear();
        }

        Totals totals = items ? InvoiceTotals.update(root, zeroVat, vatExemptionReason, discount)
                : InvoiceTotals.updateWithoutItems(root, vatAmounts, hasVatBreakdownWithoutItems(), zeroVat,
                vatExemptionReason);
        // After the sums: a template can contain the amount due.
        writeNote(exchanged);
        set(settlement, supports(Field.PAYMENT) ? referenceText() : null, "PaymentReference");
        writePaymentTerms(settlement);
        return totals;
    }

    private void writePaymentTerms(Element settlement) {
        Element e = set(settlement, supports(Field.PAYMENT) ? paymentTermsText() : null, "SpecifiedTradePaymentTerms",
                "Description");
        // XRechnung wants the line break behind a cash discount, set() removes it.
        if (e != null && CashDiscount.endsWithCode(e.getTextContent()) && !e.getTextContent().endsWith("\n"))
            e.setTextContent(e.getTextContent() + "\n");
    }

    // ---------------------------------------------------------------- text templates

    /**
     * Fills a template with the values of this invoice. The result is part of the XML, so the values don't depend on
     * the printed language: dates are like 2026-02-28, amounts like 931.15 EUR, countries are codes. Names of months
     * (only with a format) are in the language of the program. Call {@link #totals()} before if the amount due
     * matters.
     *
     * @throws IllegalArgumentException If there is an error in the template, with a readable message.
     */
    public String fill(String template) {
        TextTemplate parsed = TextTemplate.parse(template, templateFields());
        InvoiceModel m = new InvoiceModel();
        m.number = number;
        m.issueDate = issueDate;
        m.deliveryDate = deliveryDate;
        m.period = new DatePeriod(periodStart, periodEnd);
        m.periodStart = periodStart;
        m.periodEnd = periodEnd;
        m.dueDate = dueDate;
        m.due = new Amount(xmlDue(), currency);
        m.buyerReference = buyerReference;
        m.seller = new PrintedParty(seller, false, false);
        m.buyer = new PrintedParty(buyer, true, false);
        DocumentContent c = DocumentContent.plain(FieldCatalog.of(InvoiceDocument.ID), m, I18n.getLocale());
        return parsed.fill(c.values, c.dates, c.amounts, I18n.getLocale());
    }

    /**
     * The text of the invoice if it has one, otherwise the one of the template.
     *
     * @return Null if there is none, or if there is an error in the template (see {@link #check()}).
     */
    private String textOr(String text, TemplateText which, String template) {
        if (isSet(text) || !templateTexts.contains(which) || !isSet(template))
            return text;
        try {
            String filled = fill(template).trim();
            return filled.isEmpty() ? null : filled;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * The note (BT-22) as it is written and printed: the {@link #note} or the text of the template of the seller.
     */
    public String noteText() {
        return textOr(note, TemplateText.NOTE, seller.noteTemplate);
    }

    /**
     * The payment terms (BT-20) as they are written: the {@link #paymentTerms} or the text of the template of the seller,
     * and the cash discount. See {@link CashDiscount#readable} for the printed ones.
     */
    public String paymentTermsText() {
        String text = termsWithoutCashDiscount();
        if (supports(Field.PAYMENT) && CashDiscount.isValid(cashDiscountPercent, cashDiscountDays)) {
            String offer = new CashDiscount(cashDiscountPercent, cashDiscountDays).text(I18n.getLocale());
            text = isSet(text) ? text.stripTrailing() + "\n" + offer : offer;
        }
        return isXRechnung() ? CashDiscount.coded(text) : text;
    }

    /**
     * What the buyer may deduct for paying early, from the payment terms. Empty if nothing.
     */
    public List<CashDiscount> cashDiscounts() {
        return CashDiscount.all(paymentTermsText());
    }

    /**
     * The payment terms without the {@link CashDiscount}.
     */
    public String termsWithoutCashDiscount() {
        return textOr(paymentTerms, TemplateText.TERMS, seller.termsTemplate);
    }

    /**
     * Moves the cash discount at the end of the payment terms that were read to its fields. It stays in the text if it
     * would be written in another way.
     */
    private void readCashDiscount() {
        cashDiscountPercent = null;
        cashDiscountDays = null;
        if (paymentTerms == null)
            return;
        String all = paymentTerms;
        int last = all.lastIndexOf('\n') + 1;
        CashDiscount offer = CashDiscount.of(all.substring(last));
        if (offer == null)
            return;
        cashDiscountPercent = offer.percent().stripTrailingZeros();
        cashDiscountDays = offer.days();
        paymentTerms = trim(all.substring(0, last));
        if (!sameText(all, paymentTermsText())) {
            cashDiscountPercent = null;
            cashDiscountDays = null;
            paymentTerms = all;
        }
    }

    /**
     * The remittance information (BT-83) as it is written: the {@link #paymentReference} or the text of the template
     * of the seller. Banks know neither line breaks nor the dash of a period.
     */
    private String referenceText() {
        if (isSet(paymentReference))
            return paymentReference;
        String text = textOr(null, TemplateText.REFERENCE, seller.referenceTemplate);
        return text == null ? null : text.replaceAll("\\s+", " ").replace('\u2013', '-');
    }

    /**
     * Adds a problem if a template is used that has an error.
     */
    private void checkTemplate(List<DataProblem> problems, String text, TemplateText which, String template,
                               String caption) {
        if (isSet(text) || !templateTexts.contains(which) || !isSet(template))
            return;
        try {
            TextTemplate.parse(template, templateFields());
        } catch (IllegalArgumentException e) {
            problems.add(new DataProblem(Part.SELLER, I18n.t("check.template", caption, e.getMessage())));
        }
    }

    /**
     * Fills the amounts from the items: the net totals per VAT rate and category, with the discount and the other
     * allowances and charges of the invoice. Used when the profile is changed to one without items.
     */
    private void amountsFromItems(Element settlement) {
        for (Line l : lines) {
            if (l == null || l.vatPercent == null || l.total() == null)
                continue;
            String category = l.vatPercent.signum() == 0 ? zeroCategory(l.category)
                    : InvoiceTotals.category(l.category, l.vatPercent, zeroVat);
            VatAmount amount = null;
            for (VatAmount a : vatAmounts)
                if (a.vatPercent.compareTo(l.vatPercent) == 0 && Objects.equals(a.category, category))
                    amount = a;
            if (amount == null) {
                amount = new VatAmount(BigDecimal.ZERO, l.vatPercent.stripTrailingZeros());
                amount.category = category;
                vatAmounts.add(amount);
            }
            amount.net = amount.net.add(l.total());
        }
        List<BigDecimal> nets = new ArrayList<>();
        for (VatAmount a : vatAmounts)
            nets.add(a.net);
        List<BigDecimal> parts = discount.split(nets);
        for (int i = 0; i < parts.size(); ++i)
            vatAmounts.get(i).net = nets.get(i).subtract(parts.get(i));
        // It is part of the amounts now.
        discount.removeFromXml();
        for (Allowance other : InvoiceTotals.allowances(settlement))
            for (VatAmount a : vatAmounts)
                if (Objects.equals(a.category, other.category())
                        && a.vatPercent.compareTo(other.rate() == null ? BigDecimal.ZERO : other.rate()) == 0)
                    a.net = a.net.add(other.amount());
    }

    /**
     * The general note: the first note without subject code (notes with a subject code are e.g. legal notes).
     */
    private static Element generalNote(Element exchanged) {
        for (Element n : children(exchanged, "IncludedNote"))
            if (text(n, "SubjectCode") == null)
                return n;
        return null;
    }

    private void writeNote(Element exchanged) {
        String text = supports(Field.NOTE) ? noteText() : null;
        Element n = generalNote(exchanged);
        if (n == null) {
            if (!isSet(text))
                return;
            n = insert(exchanged, CiiXml.create(document, "IncludedNote"));
        }
        set(n, text, "Content");
        if (children(n).isEmpty())
            exchanged.removeChild(n);
    }

    /**
     * The element of the identifier of the buyer (BT-46): there is only one, with a scheme (e.g. a GLN) it is the
     * global one.
     */
    private static String customerIdElement(Element buyer) {
        return find(buyer, "ID") == null && find(buyer, "GlobalID") != null ? "GlobalID" : "ID";
    }

    /**
     * Writes a party. Values the profile doesn't support are written as empty, which removes them.
     */
    private void writeParty(Element tp, Party p, boolean isSeller) {
        boolean address = supports(isSeller ? Field.SELLER_ADDRESS : Field.BUYER_DETAILS);
        boolean details = isSeller || supports(Field.BUYER_DETAILS);
        boolean contact = details && supports(Field.SELLER_CONTACT);

        set(tp, p.fullName(), "Name");
        set(tp, address ? p.zip : null, "PostalTradeAddress", "PostcodeCode");
        set(tp, address ? p.street : null, "PostalTradeAddress", "LineOne");
        set(tp, address ? p.city : null, "PostalTradeAddress", "CityName");
        set(tp, details ? upper(p.country) : null, "PostalTradeAddress", "CountryID");
        set(tp, address ? p.state : null, "PostalTradeAddress", "CountrySubDivisionName");
        if (isSeller)
            writeSellerId(tp, p);
        writeTaxRegistration(tp, "VA", details && hasVatIds() ? Party.compact(p.vatId) : null);
        // EN 16931 has no tax number of the buyer, it makes the invoice invalid. Only XRechnung lets it pass: one that
        // is in such an XML stays.
        boolean taxNumber = isSeller
                || isXRechnung() && Objects.equals(trim(p.taxId), text(taxRegistration(tp, "FC"), "ID"));
        writeTaxRegistration(tp, "FC", details && taxNumber ? p.taxId : null);

        String email = supports(isSeller ? Field.SELLER_EMAIL : Field.BUYER_DETAILS) ? trim(p.email) : null;
        if (isEmailUri(find(tp, "URIUniversalCommunication", "URIID"))
                && !Objects.equals(text(tp, "URIUniversalCommunication", "URIID"), email)) {
            Element id = set(tp, email, "URIUniversalCommunication", "URIID");
            if (id != null)
                id.setAttribute("schemeID", "EM");
        }
        if (!isSeller)
            set(tp, details ? p.customerId : null, customerIdElement(tp));
        set(tp, contact ? p.contactName() : null, "DefinedTradeContact", "PersonName");
        if (isSeller) {
            set(tp, contact ? p.phone : null, "DefinedTradeContact", "TelephoneUniversalCommunication", "CompleteNumber");
            if (find(tp, "DefinedTradeContact") != null)
                set(tp, contact ? email : null, "DefinedTradeContact", "EmailURIUniversalCommunication", "URIID");
        }
    }

    /**
     * Identifies a seller without VAT ID by its tax number (BT-29): EN 16931 wants an identifier of the seller, and the
     * tax number itself (BT-32) doesn't count as one (BR-CO-26). Another identifier of the XML stays. Call it before the
     * tax number is written.
     */
    private void writeSellerId(Element tp, Party p) {
        String id = text(tp, "ID");
        if (id != null && !id.equals(text(taxRegistration(tp, "FC"), "ID")))
            return;
        boolean needed = (!isSet(p.vatId) || !hasVatIds())
                && find(tp, "GlobalID") == null && !isRegistered("SellerTradeParty");
        // It stays with the tax number, but not if there is another seller now. MINIMUM doesn't have it.
        boolean same = id != null && id.equals(trim(p.taxId));
        set(tp, (needed || same) && supports(Field.SELLER_ADDRESS) ? p.taxId : null, "ID");
    }

    /**
     * Writes where the goods go to (BG-15): an intra-Community supply needs the country (BR-IC-12), XRechnung also
     * postcode and city. It is the place of the buyer, unless the XML has another one.
     */
    private void writeDeliverTo(Element delivery) {
        boolean needed = zeroCategories().contains("K");
        Element shipTo = find(delivery, "ShipToTradeParty");
        if (needed && (shipTo == null || deliverToBuyer)) {
            set(delivery, buyer.zip, "ShipToTradeParty", "PostalTradeAddress", "PostcodeCode");
            set(delivery, buyer.city, "ShipToTradeParty", "PostalTradeAddress", "CityName");
            set(delivery, upper(buyer.country), "ShipToTradeParty", "PostalTradeAddress", "CountryID");
            deliverToBuyer = true;
        } else if (!needed && deliverToBuyer) {
            if (shipTo != null)
                delivery.removeChild(shipTo);
            deliverToBuyer = false;
        }
    }

    /**
     * If the XML has the place of the buyer as the one of an intra-Community supply, as {@link #writeDeliverTo} writes
     * it: without anything else.
     */
    private boolean isDeliveredToBuyer(Element delivery) {
        Element shipTo = find(delivery, "ShipToTradeParty");
        Element address = find(shipTo, "PostalTradeAddress");
        if (address == null || children(shipTo).size() > 1 || !zeroCategories().contains("K"))
            return false;
        for (Element e : children(address))
            if (!List.of("PostcodeCode", "CityName", "CountryID").contains(e.getLocalName()))
                return false;
        return Objects.equals(text(address, "PostcodeCode"), trim(buyer.zip))
                && Objects.equals(text(address, "CityName"), trim(buyer.city))
                && Objects.equals(text(address, "CountryID"), upper(buyer.country));
    }

    /**
     * Writes the tax registration with this scheme ("VA" VAT ID, "FC" tax number).
     */
    private void writeTaxRegistration(Element tp, String scheme, String value) {
        Element reg = taxRegistration(tp, scheme);
        String v = trim(value);
        if (reg == null) {
            if (v == null)
                return;
            reg = insert(tp, CiiXml.create(document, "SpecifiedTaxRegistration"));
        }
        Element id = set(reg, v, "ID");
        if (id == null)
            tp.removeChild(reg);
        else
            id.setAttribute("schemeID", scheme);
    }

    private static Element taxRegistration(Element tp, String scheme) {
        for (Element r : children(tp, "SpecifiedTaxRegistration")) {
            Element id = find(r, "ID");
            if (id != null && scheme.equals(id.getAttribute("schemeID")))
                return r;
        }
        return null;
    }

    /**
     * What the buyer should put in the payment: {@link #paymentReference}, the text of the template of the seller if it
     * is not set, or the invoice number if there is none, either (or the profile doesn't have it). The number alone is
     * not written to the XML as BT-83.
     */
    public String remittance() {
        String text = supports(Field.PAYMENT) ? referenceText() : null;
        return isSet(text) ? text.trim() : trim(number);
    }

    private Element settlement() {
        return find(document.getDocumentElement(), "SupplyChainTradeTransaction", "ApplicableHeaderTradeSettlement");
    }

    /**
     * How the invoice is paid (BT-81, UNTDID 4461), as it is in the XML: e.g. "58" for a SEPA credit transfer.
     *
     * @return The code, null if the XML has none.
     */
    public String paymentMeansCode() {
        Element settlement = settlement();
        return settlement == null ? null : text(paymentMeans(settlement), "TypeCode");
    }

    /**
     * If the invoice is paid by a credit transfer, so it needs an account: also if the XML doesn't say how. An account in
     * the XML without IBAN is one, too.
     */
    private boolean isPaidByTransfer() {
        String code = paymentMeansCode();
        return (code == null || code.equals("30") || code.equals("58"))
                && text(paymentMeans(settlement()), "PayeePartyCreditorFinancialAccount", "ProprietaryID") == null;
    }

    /**
     * If the seller collects the amount: the XML has a mandate (BT-89), the identifier of the seller for direct debits
     * (BT-90) or the account of the buyer (BT-91).
     */
    boolean hasDirectDebit() {
        Element settlement = settlement();
        if (settlement == null)
            return false;
        if (text(settlement, "CreditorReferenceID") != null)
            return true;
        for (Element terms : children(settlement, "SpecifiedTradePaymentTerms"))
            if (text(terms, "DirectDebitMandateID") != null)
                return true;
        for (Element means : children(settlement, "SpecifiedTradeSettlementPaymentMeans"))
            if (text(means, "PayerPartyDebtorFinancialAccount", "IBANID") != null)
                return true;
        return false;
    }

    /**
     * The IBANs of all accounts of the seller, as they are in the XML but without blanks.
     */
    public List<String> xmlIbans() {
        List<String> ibans = new ArrayList<>();
        Element settlement = settlement();
        if (settlement != null)
            for (Element means : children(settlement, "SpecifiedTradeSettlementPaymentMeans")) {
                String iban = Party.compact(text(means, "PayeePartyCreditorFinancialAccount", "IBANID"));
                if (iban != null && !ibans.contains(iban))
                    ibans.add(iban);
            }
        return ibans;
    }

    /**
     * The amount due (BT-115) as it is in the XML; {@link #totals()} calculates it.
     *
     * @return Null if the XML has none.
     */
    public BigDecimal xmlDue() {
        return decimal(text(settlement(), "SpecifiedTradeSettlementHeaderMonetarySummation", "DuePayableAmount"));
    }

    /**
     * The payment means with the seller's bank account, or the first one.
     */
    private static Element paymentMeans(Element settlement) {
        List<Element> means = children(settlement, "SpecifiedTradeSettlementPaymentMeans");
        for (Element m : means)
            if (find(m, "PayeePartyCreditorFinancialAccount") != null)
                return m;
        return means.isEmpty() ? null : means.get(0);
    }

    private void writeBankAccount(Element settlement) {
        // Profiles without bank account: an empty account removes it.
        Party bank = supports(Field.BANK_ACCOUNT) ? seller : new Party();
        String iban = Party.compact(bank.iban);
        Element m = paymentMeans(settlement);
        if (m == null) {
            if (iban == null)
                return;
            m = insert(settlement, CiiXml.create(document, "SpecifiedTradeSettlementPaymentMeans"));
            // SEPA credit transfer
            set(m, "58", "TypeCode");
        }
        if (!Objects.equals(Party.compact(text(m, "PayeePartyCreditorFinancialAccount", "IBANID")), iban))
            set(m, iban, "PayeePartyCreditorFinancialAccount", "IBANID");
        boolean details = supports(Field.ACCOUNT_DETAILS);
        set(m, details ? bank.accountHolder : null, "PayeePartyCreditorFinancialAccount", "AccountName");
        set(m, details ? bank.bic : null, "PayeeSpecifiedCreditorFinancialInstitution", "BICID");
        // A credit transfer without account says nothing.
        if (iban == null && "58".equals(text(m, "TypeCode")) && children(m).size() == 1)
            settlement.removeChild(m);
    }

    private void writeLines(Element tx, List<Line> lines) {
        int nextId = 1;
        for (Line l : lines) {
            if (l.element != null) {
                try {
                    nextId = Math.max(nextId, Integer.parseInt(text(l.element, "AssociatedDocumentLineDocument", "LineID")) + 1);
                } catch (Exception ignored) {
                    // Not numeric
                }
            }
        }
        // Removed items disappear, the others are put in the order of the list.
        for (Element e : children(tx, "IncludedSupplyChainTradeLineItem"))
            tx.removeChild(e);
        for (int i = 0; i < lines.size(); ++i) {
            Line l = lines.get(i);
            boolean added = l.element == null || l.element.getOwnerDocument() != document;
            if (added)
                l.element = CiiXml.create(document, "IncludedSupplyChainTradeLineItem");
            insert(tx, l.element);
            if (numberedInOrder || added)
                set(l.element, String.valueOf(numberedInOrder ? i + 1 : nextId++), "AssociatedDocumentLineDocument",
                        "LineID");
            writeLine(l);
        }
    }

    /**
     * If the items are numbered 1, 2, 3 … in their order, and none refers to the number of another one.
     */
    private boolean isNumberedInOrder() {
        for (int i = 0; i < lines.size(); ++i) {
            Element e = lines.get(i).element;
            if (!String.valueOf(i + 1).equals(text(e, "AssociatedDocumentLineDocument", "LineID"))
                    || text(e, "AssociatedDocumentLineDocument", "ParentLineID") != null)
                return false;
        }
        return true;
    }

    private void writeLine(Line l) {
        Element e = l.element;
        set(e, l.name, "SpecifiedTradeProduct", "Name");

        String unit = upper(l.unit);
        Element quantity = setDecimal(e, l.quantity, 0, "SpecifiedLineTradeDelivery", "BilledQuantity");
        if (quantity != null && unit != null && !unit.equals(quantity.getAttribute("unitCode")))
            quantity.setAttribute("unitCode", unit);

        Element price = find(e, "SpecifiedLineTradeAgreement", "NetPriceProductTradePrice");
        Element basisQuantity = find(price, "BasisQuantity");
        if (l.price == null || l.readPrice == null || l.price.compareTo(l.readPrice) != 0 || price == null) {
            BigDecimal basis = basisQuantity == null ? null : decimal(text(basisQuantity));
            BigDecimal amount = l.price == null ? null
                    : basis == null || basis.signum() == 0 ? l.price : l.price.multiply(basis);
            setDecimal(e, amount, 2, "SpecifiedLineTradeAgreement", "NetPriceProductTradePrice", "ChargeAmount");
            l.readPrice = l.price;
        }
        if (basisQuantity != null && unit != null && basisQuantity.getParentNode() != null
                && !unit.equals(basisQuantity.getAttribute("unitCode")))
            basisQuantity.setAttribute("unitCode", unit);

        Element tax = ensure(e, "SpecifiedLineTradeSettlement", "ApplicableTradeTax");
        set(tax, "VAT", "TypeCode");
        String category = InvoiceTotals.category(l.category, l.vatPercent, zeroVat);
        set(tax, category, "CategoryCode");
        if ("O".equals(category))
            set(tax, null, "RateApplicablePercent");
        else
            setDecimal(tax, l.vatPercent, 2, "RateApplicablePercent");

        Element settlement = find(e, "SpecifiedLineTradeSettlement");
        // The item may have a new element.
        if (l.discount != null && l.discount.getParentNode() != settlement)
            l.discount = null;
        if (l.discountPercent != null && l.discountPercent.signum() != 0) {
            if (l.discount == null)
                l.discount = insert(settlement, CiiXml.create(document, "SpecifiedTradeAllowanceCharge"));
            InvoiceTotals.writeLineDiscount(e, l.discount, l.discountPercent);
        } else if (l.discount != null) {
            settlement.removeChild(l.discount);
            l.discount = null;
        }
    }

    /**
     * Writes a number, if it differs from the number in the XML.
     *
     * @param minScale Minimal number of decimal places for new values (e.g. 2 for amounts).
     * @return The element, null if removed.
     */
    static Element setDecimal(Element parent, BigDecimal value, int minScale, String... path) {
        BigDecimal old = decimal(text(parent, path));
        if (value != null && old != null && value.compareTo(old) == 0)
            return find(parent, path);
        String v = null;
        if (value != null) {
            BigDecimal d = value.stripTrailingZeros();
            if (d.scale() < minScale)
                d = d.setScale(minScale, RoundingMode.UNNECESSARY);
            v = d.toPlainString();
        }
        return set(parent, v, path);
    }

    private static final DateTimeFormatter DATE_102 = DateTimeFormatter.BASIC_ISO_DATE;

    /**
     * Writes a date in format 102 ("yyyyMMdd") into "DateTimeString" below the path.
     * A date the XML has in another format is only replaced if a new date is set.
     */
    private static void setDate(Element parent, LocalDate date, String... path) {
        String[] full = java.util.Arrays.copyOf(path, path.length + 1);
        full[path.length] = "DateTimeString";
        Element container = find(parent, path);
        String old = dateText(container);
        LocalDate oldDate = parseDate(old, dateFormat(container));
        if (Objects.equals(oldDate, date))
            return;
        // DateTimeString and DateTime are alternatives: don't leave the old one next to the new one.
        if (container != null)
            for (Element dt : children(container, "DateTime"))
                container.removeChild(dt);
        Element e = set(parent, date == null ? null : date.format(DATE_102), full);
        if (e != null)
            e.setAttribute("format", "102");
    }

    /**
     * Text of the date element: "DateTimeString", or "DateTime" (xs:dateTime).
     */
    private static String dateText(Element container) {
        String s = text(container, "DateTimeString");
        return s != null ? s : text(container, "DateTime");
    }

    /**
     * Format code (UN/CEFACT 2379) of the date element, null if not given.
     */
    private static String dateFormat(Element container) {
        Element e = find(container, "DateTimeString");
        return e == null || !isSet(e.getAttribute("format")) ? null : e.getAttribute("format").trim();
    }

    /**
     * Reads the date at the path. EN 16931 only allows format 102 ("yyyyMMdd"), but other files
     * use further formats, e.g. 203 ("yyyyMMddHHmm") or ISO dates.
     * A date that can't be read is remembered in {@link #unreadableDates}.
     */
    private LocalDate readDate(String caption, Element parent, String... path) {
        Element container = find(parent, path);
        String s = dateText(container);
        LocalDate d = parseDate(s, dateFormat(container));
        if (d == null && s != null)
            unreadableDates.put(caption, s);
        return d;
    }

    /**
     * Parses a date of the XML.
     *
     * @param format The format code, null if unknown. Month or week formats (e.g. 610) have no day.
     * @return The date, null if it is not given or has no day or an unknown form.
     */
    static LocalDate parseDate(String s, String format) {
        if (s == null)
            return null;
        String t = s.trim();
        try {
            // 102 (yyyyMMdd), 203 (yyyyMMddHHmm), 204 (yyyyMMddHHmmss): the date comes first.
            if (t.matches("\\d{8}(\\d{4}(\\d{2})?)?") && (format == null || format.matches("102|203|204")))
                return LocalDate.parse(t.substring(0, 8), DATE_102);
            // ISO date, with or without time and time zone.
            if (t.matches("\\d{4}-\\d{2}-\\d{2}([T Z+-].*)?"))
                return LocalDate.parse(t.substring(0, 10));
        } catch (Exception e) {
            // not a valid date
        }
        return null;
    }

    // ---------------------------------------------------------------- drafts

    private static final ObjectMapper DRAFTS = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    static {
        // Exactly as they were typed.
        DRAFTS.configOverride(BigDecimal.class).setFormat(JsonFormat.Value.forShape(JsonFormat.Shape.STRING));
    }

    /**
     * The invoice as it is now, whatever is missing, to go on with it later: its XML and what that doesn't have, e.g. a
     * discount on an item without a price, or which values follow others. See {@link #fromDraft}.
     */
    public ObjectNode toDraft() {
        ObjectNode draft = DRAFTS.createObjectNode();
        List<TemplateText> texts = List.copyOf(templateTexts);
        String chosen = profile;
        try {
            // Only what the user wrote: the text of a template has values that may still change.
            templateTexts.clear();
            // It has the same amounts, and a place for the values that MINIMUM only hides.
            if (isProfile("minimum"))
                profile = PROFILE_BASIC_WL;
            draft.put("xml", new String(toXml(), StandardCharsets.UTF_8));
        } finally {
            profile = chosen;
            templateTexts.addAll(texts);
        }
        applyToDocument();
        draft.put("profile", profile);
        Party withoutImages = seller.copy();
        // They are in the business.
        withoutImages.logo = null;
        withoutImages.signature = null;
        draft.set("seller", DRAFTS.valueToTree(withoutImages));
        draft.set("buyer", DRAFTS.valueToTree(buyer));
        draft.set("lines", DRAFTS.valueToTree(lines));
        draft.set("vatAmounts", DRAFTS.valueToTree(vatAmounts));
        draft.set("discount", DRAFTS.valueToTree(discount));
        draft.set("cashDiscountPercent", DRAFTS.valueToTree(cashDiscountPercent));
        draft.put("cashDiscountDays", cashDiscountDays);
        draft.put("zeroVat", zeroVat == null ? null : zeroVat.name());
        draft.put("vatExemptionReason", vatExemptionReason);
        draft.set("templateTexts", DRAFTS.valueToTree(texts));
        draft.put("defaultTerms", defaultTerms);
        draft.put("defaultDueDate", defaultDueDate == null ? null : defaultDueDate.toString());
        return draft;
    }

    /**
     * The invoice of a draft, see {@link #toDraft}.
     *
     * @throws IOException Also if the draft is damaged.
     */
    public static InvoiceData fromDraft(JsonNode draft) throws IOException {
        InvoiceData d = fromXml(draft.path("xml").asText().getBytes(StandardCharsets.UTF_8));
        d.profile = draft.path("profile").asText();
        d.seller.copyFrom(DRAFTS.treeToValue(draft.path("seller"), Party.class));
        d.buyer.copyFrom(DRAFTS.treeToValue(draft.path("buyer"), Party.class));
        // The XML has the same items, and none with a profile without items.
        List<Line> typed = List.of(DRAFTS.treeToValue(draft.path("lines"), Line[].class));
        for (int i = 0; i < typed.size(); ++i) {
            if (i == d.lines.size())
                d.lines.add(new Line());
            Line l = d.lines.get(i), t = typed.get(i);
            l.name = t.name;
            l.quantity = t.quantity;
            l.unit = t.unit;
            l.price = t.price;
            l.discountPercent = t.discountPercent;
            l.vatPercent = t.vatPercent;
            l.category = t.category;
        }
        List<VatAmount> amounts = List.of(DRAFTS.treeToValue(draft.path("vatAmounts"), VatAmount[].class));
        for (int i = 0; i < amounts.size(); ++i) {
            if (i == d.vatAmounts.size())
                d.vatAmounts.add(new VatAmount());
            VatAmount a = d.vatAmounts.get(i), t = amounts.get(i);
            a.net = t.net;
            a.vatPercent = t.vatPercent;
            a.category = t.category;
        }
        while (d.vatAmounts.size() > amounts.size())
            d.vatAmounts.remove(d.vatAmounts.size() - 1);
        Discount discount = DRAFTS.treeToValue(draft.path("discount"), Discount.class);
        d.discount.percent = discount.percent;
        d.discount.amount = discount.amount;
        d.discount.reason = discount.reason;
        d.cashDiscountPercent = DRAFTS.treeToValue(draft.path("cashDiscountPercent"), BigDecimal.class);
        d.cashDiscountDays = DRAFTS.treeToValue(draft.path("cashDiscountDays"), Integer.class);
        d.zeroVat = DRAFTS.treeToValue(draft.path("zeroVat"), ZeroVat.class);
        d.vatExemptionReason = DRAFTS.treeToValue(draft.path("vatExemptionReason"), String.class);
        d.templateTexts.addAll(List.of(DRAFTS.treeToValue(draft.path("templateTexts"), TemplateText[].class)));
        d.defaultTerms = DRAFTS.treeToValue(draft.path("defaultTerms"), String.class);
        String due = DRAFTS.treeToValue(draft.path("defaultDueDate"), String.class);
        d.defaultDueDate = due == null ? null : LocalDate.parse(due);
        return d;
    }

    // ---------------------------------------------------------------- read

    /**
     * Fills the fields from the XML after some of its values were changed directly, see {@link #xmlFields()}.
     * Unlike {@link #readFromDocument()}, the note, the payment terms and the payment reference keep their text, e.g.
     * a template with the invoice number, if their value in the XML is still the one written from it: otherwise they
     * would keep the old number when the number is changed. Call it before the fields are written again, the values
     * are compared with what the fields give now.
     */
    public void readFromChangedDocument() {
        String oldNote = note;
        String oldTerms = paymentTerms;
        String oldReference = paymentReference;
        String oldReason = vatExemptionReason;
        String noteWritten = supports(Field.NOTE) ? noteText() : null;
        String termsWritten = supports(Field.PAYMENT) ? termsWithoutCashDiscount() : null;
        String referenceWritten = supports(Field.PAYMENT) ? referenceText() : null;
        String reasonWritten = vatExemptionText();
        readFromDocument();
        if (sameText(note, noteWritten))
            note = oldNote;
        if (sameText(paymentTerms, termsWritten))
            paymentTerms = oldTerms;
        if (sameText(paymentReference, referenceWritten))
            paymentReference = oldReference;
        if (sameText(vatExemptionReason, reasonWritten))
            vatExemptionReason = oldReason;
    }

    private static boolean sameText(String a, String b) {
        return (a == null ? "" : a.strip()).equals(b == null ? "" : b.strip());
    }

    /**
     * Fills the fields from the XML, e.g. after another XML was loaded.
     */
    public void readFromDocument() {
        Element root = document.getDocumentElement();
        Element context = find(root, "ExchangedDocumentContext");
        profile = Objects.requireNonNullElse(text(context, "GuidelineSpecifiedDocumentContextParameter", "ID"), PROFILE_EN16931);

        Element exchanged = find(root, "ExchangedDocument");
        number = text(exchanged, "ID");
        documentCode = Objects.requireNonNullElse(text(exchanged, "TypeCode"), TYPE_INVOICE);
        unreadableDates.clear();
        issueDate = readDate("Issue date", exchanged, "IssueDateTime");
        note = text(generalNote(exchanged), "Content");

        Element tx = find(root, "SupplyChainTradeTransaction");
        Element agreement = find(tx, "ApplicableHeaderTradeAgreement");
        buyerReference = text(agreement, "BuyerReference");
        readParty(find(agreement, "SellerTradeParty"), seller, supports(Field.SELLER_CONTACT));
        Element buyerParty = find(agreement, "BuyerTradeParty");
        readParty(buyerParty, buyer, supports(Field.SELLER_CONTACT));
        buyer.customerId = buyerParty == null ? null : text(buyerParty, customerIdElement(buyerParty));

        deliveryDate = readDate("Delivery date", tx, "ApplicableHeaderTradeDelivery", "ActualDeliverySupplyChainEvent",
                "OccurrenceDateTime");

        Element settlement = find(tx, "ApplicableHeaderTradeSettlement");
        periodStart = readDate("Period start", settlement, "BillingSpecifiedPeriod", "StartDateTime");
        periodEnd = readDate("Period end", settlement, "BillingSpecifiedPeriod", "EndDateTime");
        paymentReference = text(settlement, "PaymentReference");
        currency = text(settlement, "InvoiceCurrencyCode");
        Element means = paymentMeans(settlement);
        seller.iban = text(means, "PayeePartyCreditorFinancialAccount", "IBANID");
        seller.accountHolder = text(means, "PayeePartyCreditorFinancialAccount", "AccountName");
        seller.bic = text(means, "PayeeSpecifiedCreditorFinancialInstitution", "BICID");
        paymentTerms = text(settlement, "SpecifiedTradePaymentTerms", "Description");
        readCashDiscount();
        dueDate = readDate(DUE_DATE, settlement, "SpecifiedTradePaymentTerms", "DueDateDateTime");
        precedingInvoice = text(settlement, "InvoiceReferencedDocument", "IssuerAssignedID");
        // Items with different reasons: each keeps its own in the XML, all of them are printed.
        List<String> reasons = new ArrayList<>();
        for (Element t : children(settlement, "ApplicableTradeTax")) {
            String reason = text(t, "ExemptionReason");
            if (reason != null && !reasons.contains(reason))
                reasons.add(reason);
        }
        vatExemptionReason = reasons.isEmpty() ? null : String.join("; ", reasons);
        otherReasons.clear();
        notInMinimum.clear();

        lines.clear();
        for (Element e : children(tx, "IncludedSupplyChainTradeLineItem")) {
            Line l = new Line();
            l.element = e;
            l.name = text(e, "SpecifiedTradeProduct", "Name");
            Element quantity = find(e, "SpecifiedLineTradeDelivery", "BilledQuantity");
            l.quantity = decimal(text(quantity));
            l.unit = quantity != null && isSet(quantity.getAttribute("unitCode")) ? quantity.getAttribute("unitCode") : "C62";
            Element price = find(e, "SpecifiedLineTradeAgreement", "NetPriceProductTradePrice");
            BigDecimal amount = decimal(text(price, "ChargeAmount"));
            BigDecimal basis = decimal(text(price, "BasisQuantity"));
            // The price may be given for a basis quantity (e.g. per 100 pieces).
            if (amount != null && basis != null && basis.signum() > 0 && basis.compareTo(BigDecimal.ONE) != 0)
                amount = amount.divide(basis, 6, RoundingMode.HALF_UP).stripTrailingZeros();
            l.price = amount;
            l.readPrice = amount;
            Element tax = find(e, "SpecifiedLineTradeSettlement", "ApplicableTradeTax");
            l.vatPercent = decimal(text(tax, "RateApplicablePercent"));
            l.category = text(tax, "CategoryCode");
            if (l.vatPercent == null && "O".equals(l.category))
                l.vatPercent = BigDecimal.ZERO;
            l.discount = InvoiceTotals.lineDiscount(e);
            l.discountPercent = l.discount == null ? null
                    : decimal(text(l.discount, "CalculationPercent")).stripTrailingZeros();
            lines.add(l);
        }
        numberedInOrder = isNumberedInOrder();
        discount = InvoiceTotals.readDiscount(root);

        vatAmounts.clear();
        if (!hasItems())
            readVatAmounts(settlement);
        itemsShown = hasItems();
        zeroVat = null;
        Set<String> categories = zeroCategories();
        if (!categories.isEmpty())
            // An allowance or charge of the document may have another reason than the items.
            for (Element ac : children(settlement, "SpecifiedTradeAllowanceCharge")) {
                String category = text(ac, "CategoryTradeTax", "CategoryCode");
                if (ZeroVat.of(category, null) != null)
                    categories.add(category);
            }
        if (categories.size() == 1)
            zeroVat = ZeroVat.of(categories.iterator().next(), vatExemptionReason);
        deliverToBuyer = isDeliveredToBuyer(find(tx, "ApplicableHeaderTradeDelivery"));
    }

    /**
     * Reads the amounts of an invoice without items: from the VAT breakdown (BASIC WL), or from the totals (MINIMUM).
     */
    private void readVatAmounts(Element settlement) {
        for (Element t : children(settlement, "ApplicableTradeTax")) {
            VatAmount a = new VatAmount(decimal(text(t, "BasisAmount")), decimal(text(t, "RateApplicablePercent")));
            a.category = text(t, "CategoryCode");
            if (a.vatPercent == null && "O".equals(a.category))
                a.vatPercent = BigDecimal.ZERO;
            a.readNet = a.net;
            a.readRate = a.vatPercent;
            a.readVat = decimal(text(t, "CalculatedAmount"));
            vatAmounts.add(a);
        }
        if (!vatAmounts.isEmpty())
            return;

        // MINIMUM: one amount with the total. The rate follows from net amount and VAT.
        Element sum = find(settlement, "SpecifiedTradeSettlementHeaderMonetarySummation");
        BigDecimal net = decimal(text(sum, "TaxBasisTotalAmount"));
        if (net == null)
            return;
        BigDecimal vat = null;
        String currency = text(settlement, "InvoiceCurrencyCode");
        for (Element t : children(sum, "TaxTotalAmount"))
            if (vat == null && (currency == null || !t.hasAttribute("currencyID") || currency.equals(t.getAttribute("currencyID"))))
                vat = decimal(text(t));
        VatAmount a = new VatAmount(net, null);
        if (vat != null)
            a.vatPercent = net.signum() == 0 ? BigDecimal.ZERO
                    : vat.multiply(BigDecimal.valueOf(100)).divide(net, 2, RoundingMode.HALF_UP).stripTrailingZeros();
        a.readNet = net;
        a.readRate = a.vatPercent;
        a.readVat = vat;
        vatAmounts.add(a);
    }

    /**
     * Indents the XML for display. The stored attachment is not changed.
     *
     * @return The indented XML, or the XML as it is if it can't be parsed.
     */
    public static String prettyXml(byte[] xml) {
        return CiiXml.pretty(xml);
    }

    /**
     * True if the URI element is absent or holds an e-mail address. Other values are endpoint IDs (BT-34, e.g. Peppol)
     * and must neither be read as nor overwritten by the e-mail.
     */
    private static boolean isEmailUri(Element uri) {
        if (uri == null)
            return true;
        String scheme = uri.getAttribute("schemeID");
        final String turi =  text(uri);
        return scheme.isEmpty() ? turi == null || turi.contains("@") : "EM".equals(scheme);
    }

    private static void readParty(Element tp, Party p, boolean withPerson) {
        String before = p.fullName();
        p.name = text(tp, "Name");
        p.street = text(tp, "PostalTradeAddress", "LineOne");
        p.zip = text(tp, "PostalTradeAddress", "PostcodeCode");
        p.city = text(tp, "PostalTradeAddress", "CityName");
        p.country = text(tp, "PostalTradeAddress", "CountryID");
        p.state = text(tp, "PostalTradeAddress", "CountrySubDivisionName");
        p.vatId = text(taxRegistration(tp, "VA"), "ID");
        p.taxId = text(taxRegistration(tp, "FC"), "ID");
        Element uri = find(tp, "URIUniversalCommunication", "URIID");
        p.email = isEmailUri(uri) ? text(uri) : null;
        String person = text(tp, "DefinedTradeContact", "PersonName");
        // First and last name stay as they are if the XML has the same person, or if its profile has none.
        boolean keep = person == null ? !withPerson && Party.sameName(before, p.name)
                : Party.sameName(person, p.contactName());
        if (!keep)
            p.setContactName(person);
        // A private person: the name of the party is the one of the person, there is no company.
        if (Party.sameName(p.name, p.contactName()))
            p.name = null;
        // Another party: how the one before was addressed doesn't apply.
        if (!Party.sameName(before, p.fullName()))
            p.copySalutation(new Party());
        p.phone = text(tp, "DefinedTradeContact", "TelephoneUniversalCommunication", "CompleteNumber");
        if (p.email == null)
            p.email = text(tp, "DefinedTradeContact", "EmailURIUniversalCommunication", "URIID");
    }

    // ---------------------------------------------------------------- generic access

    /**
     * Elements that are never removed by {@link #remove(XmlField)}: every invoice has them.
     */
    static final Set<String> STRUCTURE = Set.of(CiiXml.ROOT, "ExchangedDocumentContext", "ExchangedDocument",
            "SupplyChainTradeTransaction", "ApplicableHeaderTradeAgreement", "ApplicableHeaderTradeDelivery",
            "ApplicableHeaderTradeSettlement");

    /**
     * A value of the XML: an element without child elements.<br>
     * After changes, call {@link #readFromDocument()} to update the fields.
     */
    public static final class XmlField {
        final Element element;
        private final String path;
        /**
         * The value in the file if the XML has another one, and the attributes only the file has, see
         * {@link #fileFields()}.
         */
        private String fileValue;
        private Map<String, String> fileAttributes = Map.of();

        XmlField(Element element, String path) {
            this.element = element;
            this.path = path;
        }

        void setFileValue(String value, Map<String, String> attributes) {
            fileValue = value;
            fileAttributes = attributes;
        }

        /**
         * Path below the root, e.g. "SupplyChainTradeTransaction/ApplicableHeaderTradeAgreement/SellerTradeParty/Name".
         * Elements that occur more than once get their index, e.g. "IncludedSupplyChainTradeLineItem[2]".
         */
        public String path() {
            return path;
        }

        public String value() {
            return fileValue != null ? fileValue : element.getTextContent();
        }

        public void setValue(String value) {
            element.setTextContent(value == null ? "" : value.trim());
        }

        /**
         * The attributes as "name=value", separated by "; ". Namespace declarations are not shown.
         */
        public String attributes() {
            StringBuilder sb = new StringBuilder();
            attributeMap().forEach((name, value) -> {
                if (!sb.isEmpty())
                    sb.append("; ");
                sb.append(name).append('=').append(value);
            });
            return sb.toString();
        }

        /**
         * The attributes by name, in the order of the XML. Namespace declarations are left out.
         */
        public Map<String, String> attributeMap() {
            Map<String, String> map = CiiXml.attributes(element);
            map.putAll(fileAttributes);
            return map;
        }

        /**
         * Replaces the attributes.
         *
         * @param attributes "name=value", separated by ";".
         * @throws IllegalArgumentException If the text has the wrong format.
         */
        public void setAttributes(String attributes) {
            List<String[]> parsed = new ArrayList<>();
            if (attributes != null) {
                for (String part : attributes.split(";")) {
                    if (part.isBlank())
                        continue;
                    int idx = part.indexOf('=');
                    String name = idx < 0 ? "" : part.substring(0, idx).trim();
                    if (!name.matches("[A-Za-z_][\\w.-]*"))
                        throw new IllegalArgumentException(I18n.t("xml.attributes.format"));
                    parsed.add(new String[]{name, part.substring(idx + 1).trim()});
                }
            }
            CiiXml.attributes(element).keySet().forEach(element::removeAttribute);
            for (String[] a : parsed)
                element.setAttribute(a[0], a[1]);
        }

        /**
         * Checks if the element is part of the structure every invoice has and can't be removed.
         */
        public boolean isRemovable() {
            return !STRUCTURE.contains(element.getLocalName());
        }
    }

    /**
     * All values of the XML in document order.
     */
    public List<XmlField> xmlFields() {
        return fields(document);
    }

    static List<XmlField> fields(Document document) {
        List<XmlField> fields = new ArrayList<>();
        collect(document.getDocumentElement(), "", fields);
        return fields;
    }

    private static void collect(Element e, String path, List<XmlField> fields) {
        List<Element> children = children(e);
        if (children.isEmpty()) {
            if (!path.isEmpty())
                fields.add(new XmlField(e, path));
            return;
        }
        for (Element c : children)
            collect(c, path.isEmpty() ? CiiXml.step(c) : path + "/" + CiiXml.step(c), fields);
    }

    /**
     * All values of the file the invoice was read from, to show them. For CII these are the {@link #xmlFields()}. Of
     * another form the values have the paths of CII too, but are as in the file; those CII has no place for are at the
     * end, with the names of the file.
     */
    public List<XmlField> fileFields() {
        return converter == null ? xmlFields() : converter.fields;
    }

    /**
     * Removes a value from the XML, with parents that get empty.
     * After that, call {@link #readFromDocument()} to update the fields.
     */
    public void remove(XmlField field) {
        if (!field.isRemovable() || field.element.getParentNode() == null)
            return;
        Node stop = field.element.getParentNode();
        while (stop instanceof Element se && !STRUCTURE.contains(se.getLocalName()))
            stop = stop.getParentNode();
        if (stop instanceof Element stopElement)
            CiiXml.removeAndPrune(field.element, stopElement);
    }
}
