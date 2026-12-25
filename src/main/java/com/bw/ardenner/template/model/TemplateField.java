package com.bw.ardenner.template.model;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Makes a public member of a model a field of the document, see {@link FieldCatalog}. Only annotated members are
 * fields.
 * <ul>
 * <li>On a field: its value.</li>
 * <li>On a method without parameters, or with one {@link java.util.Locale} (the printed language): what it returns.
 * The id is the name of the method without "get" or "is".</li>
 * <li>On a member whose type has fields itself (e.g. a party): an object. Its fields have the id of the member in front,
 * e.g. "seller.street", and are a group of their own in the editor.</li>
 * </ul>
 * The format comes from the type of the value: {@link java.time.LocalDate} is a date, {@link Amount} an amount,
 * {@link DatePeriod} a period, an enum a choice. Other values are printed as text.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.FIELD, ElementType.METHOD})
public @interface TemplateField {

    /**
     * The id, if it is not the name of the member.
     */
    String name() default "";

    /**
     * The position in the menus of the editor: lower first, the same by name.
     */
    int order() default 0;

    /**
     * The group of a field of the model itself, if it is not the kind of document, e.g. "payment".
     */
    String group() default "";

    FieldDef.Kind kind() default FieldDef.Kind.LINE;

    FieldDef.Placement placement() default FieldDef.Placement.ANY;

    /**
     * {@link FieldDef.Format#TEXT}: the format of the type of the value.
     */
    FieldDef.Format format() default FieldDef.Format.TEXT;

    /**
     * True if the label is shown when the layout says nothing about it.
     */
    boolean label() default true;

    /**
     * False if the field can't be used in the texts of a layout. Only lines and blocks can.
     */
    boolean inTexts() default true;

    /**
     * See {@link FieldDef#shortName}.
     */
    boolean shortName() default false;

    /**
     * See {@link FieldDef#joinable}.
     */
    boolean joinable() default false;

    /**
     * See {@link FieldDef#keepWithPrevious}: empty for none, "*" always, otherwise the id of a field.
     */
    String keepWithPrevious() default "";

    /**
     * See {@link FieldDef#keepFollowing}.
     */
    boolean keepFollowing() default false;

    FieldDef.Style style() default FieldDef.Style.NONE;
}
