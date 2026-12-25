package com.bw.ardenner.letter;

import com.bw.ardenner.invoice.PrintedParty;
import com.bw.ardenner.template.model.FieldDef;
import com.bw.ardenner.template.model.TemplateField;

import java.time.LocalDate;

/**
 * What a template can print of a letter: its fields are the members with {@link TemplateField}, see
 * {@link com.bw.ardenner.template.model.FieldCatalog}. Made by {@link LetterRenderer#content}; null is not printed.
 * The texts are those of the letter, their fields are filled after.
 */
public class LetterModel {

    @TemplateField(order = 10)
    public LocalDate date;

    @TemplateField(order = 20)
    public String yourReference;

    @TemplateField(order = 30)
    public String ourReference;

    @TemplateField(order = 40, kind = FieldDef.Kind.BLOCK, label = false, inTexts = false)
    public String subject;

    @TemplateField(order = 50, kind = FieldDef.Kind.BLOCK, label = false, inTexts = false)
    public String salutation;

    @TemplateField(order = 60, kind = FieldDef.Kind.BLOCK, placement = FieldDef.Placement.FLOWING_ONLY, label = false,
            inTexts = false)
    public String body;

    @TemplateField(order = 70, kind = FieldDef.Kind.BLOCK, label = false, inTexts = false, keepWithPrevious = "*")
    public String closing;

    @TemplateField(order = 80, kind = FieldDef.Kind.BLOCK, label = false, inTexts = false, keepWithPrevious = "*")
    public String signer;

    @TemplateField(order = 100)
    public PrintedParty sender;

    @TemplateField(order = 200)
    public PrintedParty recipient;
}
