package com.bw.ardenner.ui.wizard;

import javax.swing.JComponent;
import java.util.List;

/**
 * One page of a wizard. The wizard that builds its steps owns the model they work on.
 */
public interface WizardStep {

    /**
     * The name of the step in the list of steps.
     */
    String title();

    /**
     * What the step shows. The same component is returned each time.
     */
    JComponent component();

    /**
     * What prevents the user from going on, as texts for the user. Empty if the step is complete. Asked from time to
     * time while the step is shown, so it must be cheap.
     */
    List<String> problems();

    /**
     * What the user should have a look at, as texts for the user, e.g. a probable typing error. It is shown as long as
     * there are no {@link #problems()}, and doesn't prevent the user from going on.
     */
    default List<String> hints() {
        return List.of();
    }

    /**
     * Called when the user wants to go on, before the {@link #problems()} are asked for: ends an input that is still
     * edited, e.g. in the cell of a table.
     */
    default void endInput() {
    }

    /**
     * Called each time the step is shown, to fill it from what the steps before have changed.
     */
    void onEnter();

    /**
     * If the step is left out for now, e.g. because of an earlier choice. Next and Back go past it.
     */
    default boolean skipped() {
        return false;
    }
}
