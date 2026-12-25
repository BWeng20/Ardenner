package com.bw.ardenner.ui;

import com.bw.ardenner.DocumentTypes;
import com.bw.ardenner.I18n;
import com.bw.ardenner.invoicemanager.InvoiceManagerApp;
import com.bw.ardenner.ui.mailmerge.MailMergeDialog;
import com.bw.ardenner.ui.template.LayoutEditorDialog;
import com.bw.ardenner.ui.wizard.Wizard;
import com.bw.ardenner.ui.wizard.Wizards;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import java.awt.BorderLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;

/**
 * The panel of the wizards tab: tasks that start from a goal, not from the open document. The wizards, the mail
 * merge, the Invoice Manager and a new template are tiles in two rows, in the order of the start page. The templates have
 * a tab of their own, see {@link TemplatesPanel}.
 */
final class WizardsPanel extends JPanel {

    /**
     * The width of the symbols on the tiles. The start page shows the same ones in full size.
     */
    private static final int ICON_SIZE = 32;

    WizardsPanel(UI ui) {
        super(new GridBagLayout());
        GridBagConstraints gc = new GridBagConstraints();
        gc.gridx = 0;
        gc.weightx = 1;
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.anchor = GridBagConstraints.NORTHWEST;
        gc.insets = new Insets(0, 0, 5, 0);

        JPanel wizards = tiles();
        for (Wizard wizard : Wizards.ALL)
            addTile(wizards, wizard.title(), wizard.description(), wizard.icon(), () -> wizard.start(ui));
        // Without a template: the dialog offers to choose one or to make a new one.
        addTile(wizards, I18n.t("mailmerge.tile"), I18n.t("mailmerge.tile.tip"), "svg/card-mailmerge",
                () -> MailMergeDialog.show(ui.window(), null));
        // Opens the window of the Invoice Manager, or brings it to the front if it is open.
        addTile(wizards, I18n.t("menu.wizards.invoiceManager"), I18n.t("ui.wizards.invoiceManager.tip"),
                "svg/card-invoice-manager", InvoiceManagerApp::show);
        addTile(wizards, I18n.t("menu.wizards.newTemplate"), I18n.t("menu.wizards.newTemplate.tip"), "svg/card-layout",
                () -> LayoutEditorDialog.create(ui.window(), DocumentTypes.GENERAL));
        JPanel top = new JPanel(new BorderLayout());
        top.add(wizards, BorderLayout.WEST);
        gc.gridy = 0;
        add(top, gc);
    }

    /**
     * @return Tiles in two rows, all as large as the largest one.
     */
    private static JPanel tiles() {
        JPanel tiles = new JPanel(new GridLayout(2, 0, 5, 5));
        tiles.setBorder(BorderFactory.createEmptyBorder(0, 5, 5, 5));
        return tiles;
    }

    /**
     * Adds a tile: a button with the symbol of the card of the start page (smaller) and the text below it, as there.
     *
     * @param icon The class path resource of the symbol, e.g. "svg/card-layout".
     */
    private static void addTile(JPanel tiles, String text, String tip, String icon, Runnable action) {
        JButton button = new JButton(text, UI.getIcon(icon, ICON_SIZE));
        button.setVerticalTextPosition(SwingConstants.BOTTOM);
        button.setHorizontalTextPosition(SwingConstants.CENTER);
        button.setToolTipText(tip);
        button.addActionListener(e -> action.run());
        tiles.add(button);
    }
}
