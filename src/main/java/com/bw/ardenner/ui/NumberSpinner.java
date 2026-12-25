package com.bw.ardenner.ui;

import com.bw.ardenner.I18n;
import com.bw.ardenner.NumberInput;

import javax.swing.JComponent;
import javax.swing.JFormattedTextField;
import javax.swing.JSpinner;
import javax.swing.SpinnerModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.text.NumberFormatter;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.ParsePosition;

/**
 * A spinner for a decimal or a whole number. It reads what is typed like all other fields, see {@link NumberInput}. The
 * editor of Java leaves the separators of the thousands out wherever they are, so in German it makes 15 of 1.5.<br>
 * A text that is no such number stays in the field, with a red border. The value is the last valid one then.
 */
public final class NumberSpinner extends JSpinner {

    /**
     * The name of the property that changes with {@link #isWrong()}: the red border of FlatLaf.
     */
    public static final String OUTLINE = "JComponent.outline";

    /**
     * Shows numbers as usual and reads them with {@link NumberInput}.
     */
    private static final class Format extends DecimalFormat {
        /**
         * Refuses decimals.
         */
        private final boolean whole;

        Format(String pattern, boolean whole) {
            super(pattern, DecimalFormatSymbols.getInstance(I18n.getLocale()));
            this.whole = whole;
        }

        @Override
        public Number parse(String text, ParsePosition pos) {
            BigDecimal number = null;
            try {
                number = NumberInput.parse(text.substring(pos.getIndex()), I18n.getLocale());
            } catch (NumberFormatException e) {
                // Reported below.
            }
            if (number == null || whole && number.stripTrailingZeros().scale() > 0)
                pos.setErrorIndex(pos.getIndex());
            else
                pos.setIndex(text.length());
            return number;
        }
    }

    public NumberSpinner(double value, double min, double max, double step) {
        super(new SpinnerNumberModel(value, min, max, step));
    }

    /**
     * For whole numbers.
     */
    public NumberSpinner(int value, int min, int max, int step) {
        super(new SpinnerNumberModel(value, min, max, step));
    }

    @Override
    protected JComponent createEditor(SpinnerModel model) {
        NumberEditor editor = new NumberEditor(this);
        JFormattedTextField field = editor.getTextField();
        // This is called from the constructor of JSpinner, so only the model knows if the numbers are whole.
        ((NumberFormatter) field.getFormatter()).setFormat(new Format(editor.getFormat().toPattern(),
                model.getValue() instanceof Integer));
        field.setFocusLostBehavior(JFormattedTextField.COMMIT);
        field.addPropertyChangeListener("editValid",
                e -> putClientProperty(OUTLINE, field.isEditValid() ? null : "error"));
        return editor;
    }

    public JFormattedTextField textField() {
        return ((NumberEditor) getEditor()).getTextField();
    }

    /**
     * True if the text in the field is no number the spinner takes.
     */
    public boolean isWrong() {
        return !textField().isEditValid();
    }

    /**
     * What is wrong with the text in the field of a whole number, null if nothing is.
     */
    public String problem() {
        SpinnerNumberModel m = (SpinnerNumberModel) getModel();
        return isWrong() ? I18n.t("ui.wholeNumber", m.getMinimum(), m.getMaximum()) : null;
    }

    /**
     * Sets the value. It also replaces a wrong text, even if the value stays the same.
     */
    @Override
    public void setValue(Object value) {
        super.setValue(value);
        if (isWrong())
            textField().setValue(getValue());
    }
}
