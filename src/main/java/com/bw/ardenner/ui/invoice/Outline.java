package com.bw.ardenner.ui.invoice;

import javax.swing.JComponent;

/**
 * Marks fields with the outline of the look and feel (FlatLaf): errors, and in the party settings the values that
 * differ from the stored ones.
 */
final class Outline {

    private static final String PROPERTY = "JComponent.outline";

    private Outline() {
    }

    /**
     * Sets the outline of a field. An error is shown before a modified value.
     */
    static void apply(JComponent field, boolean error, boolean modified) {
        field.putClientProperty(PROPERTY, error ? "error" : modified ? "warning" : null);
    }

    /**
     * Compares two texts of a field: null and blank are the same, surrounding blanks are ignored.
     */
    static boolean same(String a, String b) {
        return (a == null ? "" : a.trim()).equals(b == null ? "" : b.trim());
    }
}
