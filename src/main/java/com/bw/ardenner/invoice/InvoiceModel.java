package com.bw.ardenner.invoice;

import com.bw.ardenner.template.model.Amount;
import com.bw.ardenner.template.model.DatePeriod;
import com.bw.ardenner.template.model.FieldDef;
import com.bw.ardenner.template.model.TemplateField;

import java.time.LocalDate;

/**
 * What a template can print of an invoice: its fields are the members with {@link TemplateField}, see
 * {@link com.bw.ardenner.template.model.FieldCatalog}. Made by {@link InvoiceRenderer#model}; null is not printed.
 */
public class InvoiceModel {

    @TemplateField(order = 10)
    public String number;

    @TemplateField(order = 20)
    public LocalDate issueDate;

    @TemplateField(order = 30)
    public LocalDate deliveryDate;

    @TemplateField(order = 40)
    public DatePeriod period;

    @TemplateField(order = 50)
    public LocalDate periodStart;

    @TemplateField(order = 60)
    public LocalDate periodEnd;

    @TemplateField(order = 70)
    public String buyerReference;

    @TemplateField(order = 80, kind = FieldDef.Kind.BLOCK)
    public String note;

    @TemplateField(order = 90, kind = FieldDef.Kind.BLOCK)
    public String vatExemptionReason;

    @TemplateField(order = 100, kind = FieldDef.Kind.TABLE, placement = FieldDef.Placement.FLOWING_ONLY,
            style = FieldDef.Style.TABLE)
    public ItemsTable lines;

    @TemplateField(order = 110, kind = FieldDef.Kind.TABLE, placement = FieldDef.Placement.FLOWING_ONLY,
            style = FieldDef.Style.SUMS, keepWithPrevious = "lines", keepFollowing = true)
    public Sums totals;

    @TemplateField(order = 200, group = "payment")
    public Amount due;

    @TemplateField(order = 210, group = "payment")
    public LocalDate dueDate;

    @TemplateField(order = 220, group = "payment", kind = FieldDef.Kind.BLOCK)
    public String paymentTerms;

    @TemplateField(order = 230, group = "payment")
    public String paymentReference;

    /**
     * The content of the payment QR code.
     */
    @TemplateField(order = 240, group = "payment", kind = FieldDef.Kind.CODE, label = false)
    public String paymentCode;

    @TemplateField(order = 300)
    public PrintedParty seller;

    @TemplateField(order = 400)
    public PrintedParty buyer;
}
