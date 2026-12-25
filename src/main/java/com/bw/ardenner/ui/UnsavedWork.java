package com.bw.ardenner.ui;

import java.awt.Window;

/**
 * A window with work that is lost when it is closed, e.g. a letter that isn't finished yet.
 */
public interface UnsavedWork {

    /**
     * Asks the user about work that would be lost, if there is any.
     *
     * @return True if the window may be closed.
     */
    boolean mayClose();

    /**
     * Asks the windows that belong to a window before it is closed: they are closed with it.
     *
     * @return True if all of them may be closed.
     */
    static boolean mayCloseOwned(Window owner) {
        for (Window w : owner.getOwnedWindows()) {
            if (!mayCloseOwned(w))
                return false;
            if (w.isVisible() && w instanceof UnsavedWork work) {
                // The user sees what the question is about.
                w.toFront();
                if (!work.mayClose())
                    return false;
            }
        }
        return true;
    }
}
