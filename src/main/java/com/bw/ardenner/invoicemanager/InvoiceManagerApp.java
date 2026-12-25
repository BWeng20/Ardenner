package com.bw.ardenner.invoicemanager;

import com.bw.ardenner.I18n;
import com.bw.ardenner.ui.InstanceLink;
import com.bw.ardenner.ui.UI;
import com.bw.ardenner.ui.invoicemanager.InvoiceManagerWindow;

import javax.swing.SwingUtilities;
import java.awt.Frame;
import java.awt.Rectangle;
import java.nio.file.Path;

/**
 * Ardenner Invoice Manager: invoices, letters and contacts of businesses, each in a folder of its own. An app of its own with a
 * launcher of its own ({@link InvoiceManagerLauncher}), but it runs in one program with the PDF windows of Ardenner: if one of
 * them is open, a start of the Invoice Manager opens its window there. It uses the same settings, wizards and templates.
 */
public final class InvoiceManagerApp {

    /**
     * The window, null until it is made, disposed when it was closed (only used on the event dispatch thread).
     */
    private static InvoiceManagerWindow window;

    private InvoiceManagerApp() {
    }

    public static void main(String[] args) {
        I18n.init();
        UI.initPlatformDefaults();
        UI.showUnexpectedErrors();
        SwingUtilities.invokeLater(() -> {
            open();
            // Requests of other starts that came while the program was starting.
            InstanceLink.ready();
        });
    }

    /**
     * Another start of the Invoice Manager (see {@link InstanceLink}) or the button in a PDF window: the window comes to the
     * front, or it is made if it isn't open (e.g. only PDF windows are). On the event dispatch thread.
     */
    public static void show() {
        if (window == null || !window.isDisplayable()) {
            open();
            return;
        }
        if ((window.getExtendedState() & Frame.ICONIFIED) != 0)
            window.setExtendedState(window.getExtendedState() & ~Frame.ICONIFIED);
        window.toFront();
        window.requestFocus();
    }

    /**
     * Shows a business in the window, e.g. after an invoice was stored in it from a PDF window: the window is opened or
     * comes to the front, the business is opened if another one is (the user may keep unsaved settings, then nothing
     * changes), and with a number the invoice is shown in the list. On the event dispatch thread.
     *
     * @param number The number of the invoice to show, null to show the overview.
     */
    public static void show(Path folder, String number) {
        if (window == null || !window.isDisplayable()) {
            UI.setupLookAndFeel();
            UI.windowOpened();
            window = new InvoiceManagerWindow();
            window.setVisible(true);
        } else {
            show();
        }
        window.showBusiness(folder, number);
    }

    /**
     * Makes the window anew if it is open, e.g. after the language was changed: with the business, the tab, the place and
     * the size it had. On the event dispatch thread.
     */
    public static void restart() {
        if (window == null || !window.isDisplayable())
            return;
        InvoiceManagerWindow old = window;
        Path folder = old.folder();
        String tab = old.selectedTab();
        Rectangle bounds = old.getBounds();
        int state = old.getExtendedState();
        // Still open for the program: not counted as closed.
        old.release();
        window = new InvoiceManagerWindow();
        window.setBounds(bounds);
        window.setExtendedState(state);
        window.setVisible(true);
        if (folder != null)
            window.open(folder);
        window.selectTab(tab);
    }

    /**
     * Asks about unsaved work in the window before the program ends, see {@link InvoiceManagerWindow#mayClose()}.
     *
     * @return True if the program may end, also if the window isn't open.
     */
    public static boolean mayClose() {
        return window == null || !window.isDisplayable() || window.mayClose();
    }

    /**
     * True if the window is open and its settings were changed but not saved: making it anew would lose them.
     */
    public static boolean hasUnsavedSettings() {
        return window != null && window.isDisplayable() && window.hasUnsavedSettings();
    }

    private static void open() {
        UI.setupLookAndFeel();
        UI.windowOpened();
        window = new InvoiceManagerWindow();
        window.setVisible(true);
        window.openLast();
    }
}
