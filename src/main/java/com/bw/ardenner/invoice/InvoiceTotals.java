package com.bw.ardenner.invoice;

import org.w3c.dom.Element;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static com.bw.ardenner.invoice.CiiXml.children;
import static com.bw.ardenner.invoice.CiiXml.ensure;
import static com.bw.ardenner.invoice.CiiXml.find;
import static com.bw.ardenner.invoice.CiiXml.insert;
import static com.bw.ardenner.invoice.CiiXml.set;
import static com.bw.ardenner.invoice.CiiXml.text;

/**
 * Calculates the sums of a CII invoice from its items, as EN 16931 defines them, and writes them into the XML:
 * the line totals, the VAT breakdown and the document totals.<br>
 * Allowances and charges (on items and on the document), prepaid and rounding amounts are taken into account. The
 * {@link Discount} on the invoice is written with them.
 */
final class InvoiceTotals {

    /**
     * VAT categories that need an exemption reason (EN 16931 BR-E-10, BR-AE-10, BR-IC-10, BR-G-10, BR-O-10).
     */
    static final Set<String> EXEMPT_CATEGORIES = Set.of("E", "AE", "K", "G", "O");

    private InvoiceTotals() {
    }

    private record TaxKey(String category, BigDecimal rate) {
        TaxKey {
            // Category "O" (outside of scope) has no rate: one with and one without rate are the same entry.
            rate = rate == null || "O".equals(category) ? null : rate.stripTrailingZeros();
        }
    }

    /**
     * Calculates and writes the sums. An invoice without items (e.g. profile MINIMUM) is not changed.
     *
     * @param root            The invoice.
     * @param zeroVat         Why the items with 0 % have no VAT, null if each keeps the category it has.
     * @param exemptionReason The text of the reason, null or blank for the usual one.
     * @param discount        The discount on the invoice.
     * @return The sums.
     */
    static InvoiceData.Totals update(Element root, ZeroVat zeroVat, String exemptionReason, Discount discount) {
        Element tx = find(root, "SupplyChainTradeTransaction");
        Element settlement = ensure(tx, "ApplicableHeaderTradeSettlement");
        List<Element> lines = children(tx, "IncludedSupplyChainTradeLineItem");
        if (lines.isEmpty())
            return read(settlement);

        Map<TaxKey, BigDecimal> basis = basisOf(lines);
        BigDecimal lineSum = BigDecimal.ZERO;
        for (Element line : lines) {
            Element ls = ensure(line, "SpecifiedLineTradeSettlement");
            BigDecimal total = lineTotal(line);
            setAmount(ensure(ls, "SpecifiedTradeSettlementLineMonetarySummation"), total, "LineTotalAmount");
            lineSum = lineSum.add(total);
        }
        // If it is right already, it stays as it is.
        if (!isWritten(discount, basis))
            writeDiscount(settlement, basis, discount);

        BigDecimal charges = BigDecimal.ZERO;
        BigDecimal allowances = BigDecimal.ZERO;
        for (Element ac : allowancesOf(settlement)) {
            BigDecimal amount = round(orZero(decimal(text(ac, isShipping(ac) ? "AppliedAmount" : "ActualAmount"))));
            boolean charge = isCharge(ac);
            if (charge)
                charges = charges.add(amount);
            else
                allowances = allowances.add(amount);
            // Without a VAT category the amount belongs to no entry of the breakdown.
            Element tax = find(ac, isShipping(ac) ? "AppliedTradeTax" : "CategoryTradeTax");
            // The reason for 0 % is the same as that of the items. Category "O" has no rate (BR-O-6, BR-O-7).
            String category = text(tax, "CategoryCode");
            if (zeroVat != null && ZeroVat.of(category, null) != null && !category.equals(zeroVat.category)) {
                set(tax, zeroVat.category, "CategoryCode");
                set(tax, zeroVat == ZeroVat.NOT_SUBJECT ? null : "0.00", "RateApplicablePercent");
            }
            if (tax != null)
                basis.merge(new TaxKey(text(tax, "CategoryCode"), decimal(text(tax, "RateApplicablePercent"))),
                        charge ? amount : amount.negate(), BigDecimal::add);
        }

        // VAT breakdown: one entry per category and rate. Existing entries keep their other data (e.g. exemption reason).
        Map<TaxKey, Element> oldTax = new LinkedHashMap<>();
        for (Element t : children(settlement, "ApplicableTradeTax")) {
            oldTax.putIfAbsent(new TaxKey(text(t, "CategoryCode"), decimal(text(t, "RateApplicablePercent"))), t);
            settlement.removeChild(t);
        }
        BigDecimal taxSum = BigDecimal.ZERO;
        for (var e : basis.entrySet()) {
            TaxKey key = e.getKey();
            BigDecimal base = round(e.getValue());
            BigDecimal rate = orZero(key.rate());
            BigDecimal amount = round(base.multiply(rate).divide(BigDecimal.valueOf(100), 10, RoundingMode.HALF_UP));
            taxSum = taxSum.add(amount);

            writeTax(root, settlement, oldTax.get(key), key, base, amount, zeroVat, exemptionReason);
        }

        BigDecimal taxBasis = lineSum.add(charges).subtract(allowances);
        BigDecimal grand = taxBasis.add(taxSum);
        Element sum = ensure(settlement, "SpecifiedTradeSettlementHeaderMonetarySummation");
        BigDecimal prepaid = orZero(decimal(text(sum, "TotalPrepaidAmount")));
        BigDecimal rounding = orZero(decimal(text(sum, "RoundingAmount")));
        BigDecimal due = grand.subtract(prepaid).add(rounding);

        setAmount(sum, lineSum, "LineTotalAmount");
        setOptionalAmount(sum, charges, "ChargeTotalAmount");
        setOptionalAmount(sum, allowances, "AllowanceTotalAmount");
        setAmount(sum, taxBasis, "TaxBasisTotalAmount");
        setTaxTotal(sum, taxSum, text(settlement, "InvoiceCurrencyCode"));
        setAmount(sum, grand, "GrandTotalAmount");
        setAmount(sum, due, "DuePayableAmount");
        return new InvoiceData.Totals(taxBasis, taxSum, grand, due);
    }

    /**
     * The net totals of the items per VAT category and rate.
     */
    private static Map<TaxKey, BigDecimal> basisOf(List<Element> lines) {
        Map<TaxKey, BigDecimal> basis = new LinkedHashMap<>();
        for (Element line : lines) {
            Element tax = find(line, "SpecifiedLineTradeSettlement", "ApplicableTradeTax");
            basis.merge(new TaxKey(text(tax, "CategoryCode"), decimal(text(tax, "RateApplicablePercent"))),
                    lineTotal(line), BigDecimal::add);
        }
        return basis;
    }

    /**
     * Writes the discount on the invoice, one allowance per VAT category and rate.
     */
    private static void writeDiscount(Element settlement, Map<TaxKey, BigDecimal> basis, Discount discount) {
        discount.removeFromXml();
        List<BigDecimal> parts = discount.split(List.copyOf(basis.values()));
        int i = 0;
        for (var e : basis.entrySet()) {
            BigDecimal part = parts.get(i++);
            if (part.signum() == 0)
                continue;
            Element a = insert(settlement, CiiXml.create(settlement.getOwnerDocument(), "SpecifiedTradeAllowanceCharge"));
            writeAllowance(a, discount.percent, e.getValue(), part, discount.reason);
            set(a, "VAT", "CategoryTradeTax", "TypeCode");
            set(a, e.getKey().category(), "CategoryTradeTax", "CategoryCode");
            InvoiceData.setDecimal(a, e.getKey().rate(), 2, "CategoryTradeTax", "RateApplicablePercent");
            discount.elements.add(a);
        }
    }

    /**
     * If the allowances of the discount in the XML are those that belong to it.
     */
    private static boolean isWritten(Discount discount, Map<TaxKey, BigDecimal> basis) {
        List<BigDecimal> parts = discount.split(List.copyOf(basis.values()));
        int found = 0, i = 0;
        for (TaxKey key : basis.keySet()) {
            BigDecimal part = parts.get(i++);
            if (part.signum() == 0)
                continue;
            boolean right = false;
            for (Element a : discount.elements) {
                TaxKey k = new TaxKey(text(a, "CategoryTradeTax", "CategoryCode"),
                        decimal(text(a, "CategoryTradeTax", "RateApplicablePercent")));
                BigDecimal percent = decimal(text(a, "CalculationPercent"));
                String reason = text(a, "Reason");
                right |= a.getParentNode() != null && k.equals(key)
                        && part.compareTo(orZero(decimal(text(a, "ActualAmount")))) == 0
                        && (percent == null ? discount.percent == null
                        : discount.percent != null && percent.compareTo(discount.percent) == 0)
                        && (reason == null ? !isSet(discount.reason) && find(a, "ReasonCode") != null
                        : reason.equals(isSet(discount.reason) ? discount.reason.trim() : Discount.usualReason()));
            }
            if (!right)
                return false;
            ++found;
        }
        return found == discount.elements.size();
    }

    /**
     * The discount of an invoice that was read. Allowances that this program would write in another way belong to none:
     * they stay as they are, like the charges.
     */
    static Discount readDiscount(Element root) {
        Element tx = find(root, "SupplyChainTradeTransaction");
        Discount d = new Discount();
        BigDecimal sum = BigDecimal.ZERO;
        for (Element a : children(find(tx, "ApplicableHeaderTradeSettlement"), "SpecifiedTradeAllowanceCharge"))
            if (!isCharge(a)) {
                d.elements.add(a);
                sum = sum.add(orZero(decimal(text(a, "ActualAmount"))));
            }
        if (d.elements.isEmpty())
            return d;
        d.percent = decimal(text(d.elements.get(0), "CalculationPercent"));
        d.amount = d.percent == null ? sum : null;
        d.reason = text(d.elements.get(0), "Reason");
        if (Discount.usualReason().equals(d.reason))
            d.reason = null;
        return isWritten(d, basisOf(children(tx, "IncludedSupplyChainTradeLineItem"))) ? d : new Discount();
    }

    /**
     * The discount of an item that was read: the allowance whose amount is its percentage of quantity × price. Others stay
     * as they are.
     *
     * @return Null if there is none.
     */
    static Element lineDiscount(Element line) {
        for (Element a : children(find(line, "SpecifiedLineTradeSettlement"), "SpecifiedTradeAllowanceCharge")) {
            BigDecimal percent = decimal(text(a, "CalculationPercent"));
            if (!isCharge(a) && percent != null && percent.signum() > 0
                    && Discount.part(price(line), percent).compareTo(orZero(decimal(text(a, "ActualAmount")))) == 0)
                return a;
        }
        return null;
    }

    /**
     * Writes a discount in percent of an item.
     */
    static void writeLineDiscount(Element line, Element allowance, BigDecimal percent) {
        BigDecimal price = price(line);
        writeAllowance(allowance, percent, price, Discount.part(price, percent), null);
    }

    /**
     * Writes a discount into its allowance.
     *
     * @param percent Null if the discount is an amount.
     * @param basis   The amount the percentage is from.
     * @param reason  For a new allowance: null or blank for the usual one. An existing one keeps its reason.
     */
    private static void writeAllowance(Element allowance, BigDecimal percent, BigDecimal basis, BigDecimal amount,
                                       String reason) {
        if (find(allowance, "ChargeIndicator") == null) {
            set(allowance, "false", "ChargeIndicator", "Indicator");
            // The code for "discount" (UNTDID 5189).
            set(allowance, "95", "ReasonCode");
            set(allowance, isSet(reason) ? reason : Discount.usualReason(), "Reason");
        }
        if (percent != null) {
            InvoiceData.setDecimal(allowance, percent, 2, "CalculationPercent");
            setAmount(allowance, basis, "BasisAmount");
        }
        setAmount(allowance, amount, "ActualAmount");
    }

    private static boolean isSet(String s) {
        return s != null && !s.isBlank();
    }

    /**
     * The allowances and charges of an item or of the document. The profile EXTENDED has the shipping costs as an element
     * of their own, they are a charge.
     */
    private static List<Element> allowancesOf(Element settlement) {
        List<Element> result = children(settlement, "SpecifiedTradeAllowanceCharge");
        result.addAll(children(settlement, "SpecifiedLogisticsServiceCharge"));
        return result;
    }

    private static boolean isShipping(Element allowanceCharge) {
        return "SpecifiedLogisticsServiceCharge".equals(allowanceCharge.getLocalName());
    }

    /**
     * The allowances and charges of an item or of the document, as they are in the XML.
     */
    static List<InvoiceData.Allowance> allowances(Element settlement) {
        List<InvoiceData.Allowance> result = new ArrayList<>();
        for (Element ac : allowancesOf(settlement)) {
            boolean shipping = isShipping(ac), charge = isCharge(ac);
            BigDecimal amount = round(orZero(decimal(text(ac, shipping ? "AppliedAmount" : "ActualAmount"))));
            Element tax = find(ac, shipping ? "AppliedTradeTax" : "CategoryTradeTax");
            result.add(new InvoiceData.Allowance(text(ac, shipping ? "Description" : "Reason"),
                    decimal(text(ac, "CalculationPercent")), charge ? amount : amount.negate(), charge,
                    text(tax, "CategoryCode"), decimal(text(tax, "RateApplicablePercent"))));
        }
        return result;
    }

    /**
     * What the allowances and charges of an item change its total, without its discount.
     */
    static BigDecimal otherAllowances(Element line, Element discount) {
        BigDecimal sum = BigDecimal.ZERO;
        for (Element ac : children(find(line, "SpecifiedLineTradeSettlement"), "SpecifiedTradeAllowanceCharge"))
            if (ac != discount) {
                BigDecimal amount = round(orZero(decimal(text(ac, "ActualAmount"))));
                sum = isCharge(ac) ? sum.add(amount) : sum.subtract(amount);
            }
        return sum;
    }

    /**
     * VAT category for a rate.
     *
     * @param existing The category in the XML that was read, null if new.
     * @param zeroVat  Why there is no VAT with 0 %. Null if it isn't chosen: a category for 0 % is kept then, and as long
     *                 as there is none the item is "zero rated" (Z).
     */
    static String category(String existing, BigDecimal rate, ZeroVat zeroVat) {
        if (rate == null)
            return existing == null ? "S" : existing;
        if (rate.signum() > 0)
            return existing != null && Set.of("S", "L", "M").contains(existing) ? existing : "S";
        if (zeroVat != null)
            return zeroVat.category;
        return ZeroVat.isCategory(existing) ? existing : ZeroVat.ZERO_RATED.category;
    }

    /**
     * Writes the sums of an invoice without items (profiles MINIMUM and BASIC WL) from the net amounts per VAT rate.
     * Nothing is changed if there are no amounts.
     *
     * @param breakdown True to write the VAT breakdown and the item total (BASIC WL). MINIMUM only has the totals.
     */
    static InvoiceData.Totals updateWithoutItems(Element root, List<InvoiceData.VatAmount> amounts, boolean breakdown,
                                                 ZeroVat zeroVat, String exemptionReason) {
        Element settlement = ensure(find(root, "SupplyChainTradeTransaction"), "ApplicableHeaderTradeSettlement");
        if (amounts.isEmpty())
            return read(settlement);

        BigDecimal net = BigDecimal.ZERO;
        BigDecimal vat = BigDecimal.ZERO;
        boolean hasVat = false;
        Map<TaxKey, BigDecimal[]> groups = new LinkedHashMap<>();
        for (InvoiceData.VatAmount a : amounts) {
            BigDecimal n = round(orZero(a.net));
            BigDecimal v = a.vat();
            hasVat |= v != null;
            net = net.add(n);
            vat = vat.add(orZero(v));
            String cat = category(a.category, a.vatPercent, zeroVat);
            groups.merge(new TaxKey(cat, a.vatPercent), new BigDecimal[]{n, orZero(v)},
                    (x, y) -> new BigDecimal[]{x[0].add(y[0]), x[1].add(y[1])});
        }

        Element sum = ensure(settlement, "SpecifiedTradeSettlementHeaderMonetarySummation");
        if (breakdown) {
            Map<TaxKey, Element> oldTax = new LinkedHashMap<>();
            for (Element t : children(settlement, "ApplicableTradeTax")) {
                oldTax.putIfAbsent(new TaxKey(text(t, "CategoryCode"), decimal(text(t, "RateApplicablePercent"))), t);
                settlement.removeChild(t);
            }
            for (var e : groups.entrySet())
                writeTax(root, settlement, oldTax.get(e.getKey()), e.getKey(), e.getValue()[0], e.getValue()[1],
                        zeroVat, exemptionReason);

            // The item total is the tax basis without document allowances and charges.
            BigDecimal charges = BigDecimal.ZERO;
            BigDecimal allowances = BigDecimal.ZERO;
            for (Element ac : children(settlement, "SpecifiedTradeAllowanceCharge")) {
                BigDecimal amount = round(orZero(decimal(text(ac, "ActualAmount"))));
                if (isCharge(ac))
                    charges = charges.add(amount);
                else
                    allowances = allowances.add(amount);
            }
            setAmount(sum, net.subtract(charges).add(allowances), "LineTotalAmount");
            setOptionalAmount(sum, charges, "ChargeTotalAmount");
            setOptionalAmount(sum, allowances, "AllowanceTotalAmount");
        } else {
            for (String name : List.of("LineTotalAmount", "ChargeTotalAmount", "AllowanceTotalAmount"))
                set(sum, null, name);
        }

        BigDecimal grand = net.add(vat);
        BigDecimal prepaid = orZero(decimal(text(sum, "TotalPrepaidAmount")));
        BigDecimal rounding = orZero(decimal(text(sum, "RoundingAmount")));
        BigDecimal due = grand.subtract(prepaid).add(rounding);
        setAmount(sum, net, "TaxBasisTotalAmount");
        if (hasVat || !children(sum, "TaxTotalAmount").isEmpty())
            setTaxTotal(sum, vat, text(settlement, "InvoiceCurrencyCode"));
        setAmount(sum, grand, "GrandTotalAmount");
        setAmount(sum, due, "DuePayableAmount");
        return new InvoiceData.Totals(net, vat, grand, due);
    }

    /**
     * Writes one entry of the VAT breakdown. An existing entry keeps its other data.
     */
    private static void writeTax(Element root, Element settlement, Element old, TaxKey key, BigDecimal base,
                                 BigDecimal amount, ZeroVat zeroVat, String exemptionReason) {
        Element t = old;
        if (t == null) {
            t = CiiXml.create(root.getOwnerDocument(), "ApplicableTradeTax");
            insert(settlement, t);
            set(t, "VAT", "TypeCode");
            set(t, key.category() == null ? "S" : key.category(), "CategoryCode");
            // Category "O" needs no rate, only XRechnung wants it (BR-DE-14).
            set(t, orZero(key.rate()).setScale(2, RoundingMode.HALF_UP).toPlainString(), "RateApplicablePercent");
        } else {
            insert(settlement, t);
        }
        setAmount(t, amount, "CalculatedAmount");
        setAmount(t, base, "BasisAmount");
        if (EXEMPT_CATEGORIES.contains(key.category()))
            writeReason(t, old == null, zeroVat, exemptionReason);
    }

    /**
     * Writes why an entry of the VAT breakdown has no VAT.
     *
     * @param created   True for a new entry.
     * @param zeroVat   The reason, null if the entries have different ones: each keeps its own.
     * @param ownText   The text of the user, null or blank for the usual one.
     */
    private static void writeReason(Element t, boolean created, ZeroVat zeroVat, String ownText) {
        boolean own = ownText != null && !ownText.isBlank();
        String oldText = text(t, "ExemptionReason");
        String oldCode = text(t, "ExemptionReasonCode");
        if (zeroVat == null) {
            if (own && oldText == null && oldCode == null)
                set(t, ownText.trim(), "ExemptionReason");
            return;
        }
        // Only a code, as it was read: it says enough.
        if (!own && oldText == null && oldCode != null)
            return;
        String text = own ? ownText.trim() : zeroVat.text();
        set(t, text, "ExemptionReason");
        // The code of another reason doesn't fit any more.
        if (created || oldText != null && !oldText.equals(text))
            set(t, zeroVat.code, "ExemptionReasonCode");
    }

    /**
     * Net amount of an item: quantity × price + charges − allowances.
     */
    private static BigDecimal lineTotal(Element line) {
        return price(line).add(otherAllowances(line, null));
    }

    /**
     * Quantity × price (per basis quantity) of an item, rounded to cents.
     */
    private static BigDecimal price(Element line) {
        BigDecimal quantity = orZero(decimal(text(line, "SpecifiedLineTradeDelivery", "BilledQuantity")));
        Element price = find(line, "SpecifiedLineTradeAgreement", "NetPriceProductTradePrice");
        BigDecimal amount = orZero(decimal(text(price, "ChargeAmount")));
        BigDecimal basisQuantity = decimal(text(price, "BasisQuantity"));
        if (basisQuantity == null || basisQuantity.signum() == 0)
            basisQuantity = BigDecimal.ONE;
        return round(quantity.multiply(amount).divide(basisQuantity, 10, RoundingMode.HALF_UP));
    }

    private static boolean isCharge(Element allowanceCharge) {
        return isShipping(allowanceCharge)
                || "true".equalsIgnoreCase(text(allowanceCharge, "ChargeIndicator", "Indicator"));
    }

    /**
     * Reads the sums of an invoice without items.
     */
    private static InvoiceData.Totals read(Element settlement) {
        Element sum = find(settlement, "SpecifiedTradeSettlementHeaderMonetarySummation");
        BigDecimal net = orZero(decimal(text(sum, "TaxBasisTotalAmount")));
        BigDecimal vat = BigDecimal.ZERO;
        String currency = text(settlement, "InvoiceCurrencyCode");
        for (Element t : children(sum, "TaxTotalAmount"))
            if (currency == null || !t.hasAttribute("currencyID") || currency.equals(t.getAttribute("currencyID")))
                vat = orZero(decimal(text(t)));
        BigDecimal gross = orZero(decimal(text(sum, "GrandTotalAmount")));
        BigDecimal due = decimal(text(sum, "DuePayableAmount"));
        return new InvoiceData.Totals(net, vat, gross, due == null ? gross : due);
    }

    /**
     * Writes the VAT total in the invoice currency. A second VAT total in another (tax) currency is not touched.
     */
    private static void setTaxTotal(Element sum, BigDecimal value, String currency) {
        Element target = null;
        for (Element t : children(sum, "TaxTotalAmount"))
            if (!t.hasAttribute("currencyID") || Objects.equals(currency, t.getAttribute("currencyID"))) {
                target = t;
                break;
            }
        if (target == null)
            target = insert(sum, CiiXml.create(sum.getOwnerDocument(), "TaxTotalAmount"));
        if (currency != null)
            target.setAttribute("currencyID", currency);
        BigDecimal old = decimal(text(target));
        if (old == null || old.compareTo(value) != 0)
            target.setTextContent(money(value));
    }

    /**
     * Writes an amount. An equal amount in another notation (e.g. "100" for "100.00") is kept.
     */
    private static void setAmount(Element parent, BigDecimal value, String name) {
        BigDecimal old = decimal(text(parent, name));
        if (old == null || old.compareTo(value) != 0)
            set(parent, money(value), name);
    }

    /**
     * Like {@link #setAmount}, but zero is only written if the element exists (the element is optional).
     */
    private static void setOptionalAmount(Element parent, BigDecimal value, String name) {
        if (value.signum() != 0 || find(parent, name) != null)
            setAmount(parent, value, name);
    }

    static BigDecimal decimal(String s) {
        if (s == null)
            return null;
        try {
            return new BigDecimal(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static BigDecimal orZero(BigDecimal d) {
        return d == null ? BigDecimal.ZERO : d;
    }

    private static BigDecimal round(BigDecimal d) {
        return d.setScale(2, RoundingMode.HALF_UP);
    }

    private static String money(BigDecimal d) {
        return round(d).toPlainString();
    }

    /**
     * The VAT breakdown as it is in the XML.
     */
    static List<InvoiceData.VatBreakdown> breakdown(Element root) {
        List<InvoiceData.VatBreakdown> result = new ArrayList<>();
        Element settlement = find(root, "SupplyChainTradeTransaction", "ApplicableHeaderTradeSettlement");
        for (Element t : children(settlement, "ApplicableTradeTax"))
            result.add(new InvoiceData.VatBreakdown(text(t, "CategoryCode"), decimal(text(t, "RateApplicablePercent")),
                    orZero(decimal(text(t, "BasisAmount"))), orZero(decimal(text(t, "CalculatedAmount")))));
        return result;
    }

    /**
     * The net totals of the items as they are in the XML, in the order of the items (null for an item without).
     */
    static List<BigDecimal> lineTotals(Element root) {
        List<BigDecimal> result = new ArrayList<>();
        for (Element line : children(find(root, "SupplyChainTradeTransaction"), "IncludedSupplyChainTradeLineItem"))
            result.add(decimal(text(line, "SpecifiedLineTradeSettlement", "SpecifiedTradeSettlementLineMonetarySummation",
                    "LineTotalAmount")));
        return result;
    }
}
