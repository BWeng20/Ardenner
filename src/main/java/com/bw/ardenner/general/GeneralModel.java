package com.bw.ardenner.general;

import com.bw.ardenner.template.model.FieldDef;
import com.bw.ardenner.template.model.TemplateField;

import java.time.LocalDate;

/**
 * What a template of the general kind can print: a title, a date and a text that flows over the pages. Everything else
 * of such a template are its own texts, pictures and lines. The fields are the members with {@link TemplateField},
 * see {@link com.bw.ardenner.template.model.FieldCatalog}; null is not printed.
 */
public class GeneralModel {

    @TemplateField(order = 10)
    public LocalDate date;

    @TemplateField(order = 20, kind = FieldDef.Kind.BLOCK, label = false, inTexts = false)
    public String title;

    @TemplateField(order = 30, kind = FieldDef.Kind.BLOCK, placement = FieldDef.Placement.FLOWING_ONLY, label = false,
            inTexts = false)
    public String body;
}
