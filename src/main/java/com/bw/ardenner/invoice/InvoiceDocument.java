package com.bw.ardenner.invoice;

import com.bw.ardenner.I18n;
import com.bw.ardenner.template.DocumentContent;
import com.bw.ardenner.template.DocumentType;
import com.bw.ardenner.template.Problem;
import com.bw.ardenner.template.model.Layout;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The e-invoice as a kind of document: its fields are those of {@link InvoiceModel}, its layouts and settings are the
 * resources in {@code /documents/invoice/}. The items and totals are {@link ItemsTable} and {@link Sums}, and a payment code needs
 * its data as text, too.
 */
public final class InvoiceDocument extends DocumentType {

    public static final String ID = "invoice";

    public InvoiceDocument() {
        super(ID, InvoiceModel.class);
    }

    @Override
    public DocumentContent sample(boolean following, int items, Locale language) {
        return InvoiceRenderer.content(SampleInvoice.create(items), language);
    }

    /**
     * The data of a payment code must also be printed as text (EPC069-12), so the payer can check the code. The
     * template may have some of it.
     */
    @Override
    protected void check(Layout layout, List<Problem> problems) {
        for (String column : layout.columns)
            if (ItemsTable.Column.of(column) == null)
                problems.add(new Problem(Problem.Severity.ERROR, I18n.t("template.check.column", column), null));
        if (!layout.has("paymentCode"))
            return;
        List<String> missing = new ArrayList<>();
        if (!layout.has("seller.iban"))
            missing.add("IBAN");
        if (!layout.has("seller.accountHolder") && !layout.has("seller.name") && !layout.has("seller.address"))
            missing.add(I18n.t("paymentCode.name"));
        if (!layout.has("totals"))
            missing.add(I18n.t("paymentCode.amountName"));
        if (!layout.has("paymentReference") && !layout.has("number"))
            missing.add(I18n.t("paymentCode.text"));
        if (!missing.isEmpty())
            problems.add(new Problem(Problem.Severity.WARNING,
                    I18n.t("template.check.codeText", String.join(", ", missing)), null));
    }
}
