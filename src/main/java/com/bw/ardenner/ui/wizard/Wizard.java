package com.bw.ardenner.ui.wizard;

/**
 * A task that starts from a goal. A wizard is a plain class that builds its {@link WizardStep}s, owns their model and
 * shows them in a {@link WizardDialog}. The ones the user can choose are listed in {@link Wizards}.
 */
public interface Wizard {

    /**
     * The name, shown on the start page and in the menu.
     */
    String title();

    /**
     * One sentence about what the wizard does, shown on the start page.
     */
    String description();

    /**
     * The class path resource of the symbol, an SVG, e.g. "svg/card-layout".
     */
    String icon();

    /**
     * Runs the wizard, usually in a dialog. A generated PDF is handed to the host with
     * {@link WizardHost#openGenerated(byte[])}. A wizard that only shows data (the invoice overview) uses a window that
     * stays open beside the host's window.
     */
    void start(WizardHost host);
}
