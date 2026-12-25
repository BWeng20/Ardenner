package com.bw.ardenner.invoice;

import com.bw.ardenner.I18n;
import org.w3c.dom.Element;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A discount on the whole invoice (BG-20): a percentage or an amount. In the XML it is one allowance per VAT rate of the
 * items, because each part lowers the VAT of its rate.
 */
public final class Discount {

    private static final String USUAL_REASON = "print.discount";

    /**
     * In percent of all items. Null if there is none, or if it is an {@link #amount}.
     */
    public BigDecimal percent;
    /**
     * The net amount. Null if there is none, or if it is a {@link #percent percentage}.
     */
    public BigDecimal amount;
    /**
     * Why there is a discount (BT-97), null or blank for the {@link #usualReason() usual text}.
     */
    public String reason;

    /**
     * Its allowances in the XML.
     */
    final List<Element> elements = new ArrayList<>();

    /**
     * The usual reason in the language of the program.
     */
    public static String usualReason() {
        return I18n.t(USUAL_REASON);
    }

    /**
     * A reason as it is printed: the usual one in the printed language, any other as it is.
     */
    static String printedReason(String reason, Locale language) {
        for (String known : I18n.availableLanguages())
            if (reason != null && reason.strip().equals(I18n.t(Locale.forLanguageTag(known), USUAL_REASON)))
                return I18n.t(language, USUAL_REASON);
        return reason;
    }

    /**
     * What a percentage takes off an amount, rounded to cents.
     */
    static BigDecimal part(BigDecimal amount, BigDecimal percent) {
        return amount.multiply(percent).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
    }

    /**
     * Splits the discount over the net amounts of the VAT rates.
     *
     * @return The part of each amount. The parts of an {@link #amount} are together exactly this amount: they are in
     * proportion to the net amounts, and the largest one takes what is left by rounding.
     */
    List<BigDecimal> split(List<BigDecimal> nets) {
        List<BigDecimal> parts = new ArrayList<>();
        BigDecimal sum = BigDecimal.ZERO;
        int largest = 0;
        for (int i = 0; i < nets.size(); ++i) {
            parts.add(percent == null ? BigDecimal.ZERO : part(nets.get(i), percent));
            sum = sum.add(nets.get(i).max(BigDecimal.ZERO));
            if (nets.get(i).compareTo(nets.get(largest)) > 0)
                largest = i;
        }
        if (percent != null || amount == null || nets.isEmpty())
            return parts;
        BigDecimal rest = amount.setScale(2, RoundingMode.HALF_UP);
        for (int i = 0; i < nets.size(); ++i)
            if (i != largest && nets.get(i).signum() > 0) {
                parts.set(i, amount.multiply(nets.get(i)).divide(sum, 2, RoundingMode.HALF_UP));
                rest = rest.subtract(parts.get(i));
            }
        parts.set(largest, rest);
        return parts;
    }

    /**
     * Removes the discount from the XML.
     */
    void removeFromXml() {
        for (Element e : elements)
            if (e.getParentNode() != null)
                e.getParentNode().removeChild(e);
        elements.clear();
    }
}
