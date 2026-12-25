package com.bw.ardenner.ui.wizard;

import com.bw.ardenner.ui.letter.LetterWizard;

import java.util.List;

/**
 * The wizards of Ardenner, in the order of the start page and of the wizards tab. A new wizard is added here. The
 * e-invoice wizard is started in the Invoice Manager only.
 */
public final class Wizards {

    public static final List<Wizard> ALL = List.of(new LetterWizard());

    private Wizards() {
    }
}
