package com.bw.ardenner.ui.invoice;

import com.bw.ardenner.Errors;
import com.bw.ardenner.I18n;
import com.bw.ardenner.Log;
import com.bw.ardenner.invoice.InvoiceData;
import com.bw.ardenner.invoice.Party;
import com.bw.ardenner.invoice.PartyMerge;
import com.bw.ardenner.invoice.PartyPresets;
import com.bw.ardenner.invoice.Role;
import com.bw.ardenner.invoicemanager.Business;
import com.bw.ardenner.invoicemanager.BusinessSettings;
import com.bw.ardenner.ui.WrappedText;

import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.UIManager;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import java.awt.Color;
import java.awt.Component;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Chooses a seller or a buyer from a business: one of its identities (seller) or contacts (buyer). Choosing a party
 * copies its values into the target party. Editing the target never changes the selection, "Save" takes the edited
 * values into the business, see {@link #updateSave()}.<br>
 * The business is given by the owner, e.g. by a {@link BusinessChooser}, see {@link #setBusiness}. "Manage…" changes
 * the parties of the business, see {@link #selectionOnly()}.
 */
public class PartyChooser extends JPanel {

    /**
     * Combo box entry for "no party".
     */
    private static final Party NO_PARTY = new Party();

    /**
     * All choosers, to fill them again when the parties of a business were changed.
     */
    private static final Set<PartyChooser> INSTANCES = Collections.newSetFromMap(new WeakHashMap<>());

    private final Role role;
    /**
     * The business the parties come from, null if there is none.
     */
    private Business business;
    private final Party target;
    /**
     * Called after a party was copied into the target.
     */
    private final Runnable onApplied;
    /**
     * Called after the text templates of the target were updated from its party, may be null.
     */
    private Runnable onTemplates;
    private final JComboBox<Party> combo = new JComboBox<>();
    private final JButton save = new JButton(I18n.t("preset.save"));
    private final JButton manage = new JButton(I18n.t("preset.manage"));
    /**
     * Why the parties can't be read, only shown then.
     */
    private final WrappedText problem = new WrappedText("");
    /**
     * The parties of the business as they were read last.
     */
    private List<Party> parties = List.of();
    /**
     * True if the party is only shown where the chooser is, see {@link #displayOnly()}.
     */
    private boolean displayOnly;
    private boolean updating;

    /**
     * @param role      Shows the identities of the business for a seller, its contacts for a buyer.
     * @param business  The business, null if there is none (yet).
     * @param target    Receives the values of a chosen party.
     * @param onApplied Called after a party was copied into the target (to show the new values).
     */
    public PartyChooser(Role role, Business business, Party target, Runnable onApplied) {
        super(new GridBagLayout());
        this.role = role;
        this.business = business;
        this.target = target;
        this.onApplied = onApplied;
        String roleKey = role.name().toLowerCase();

        combo.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected, boolean cellHasFocus) {
                String text = value == NO_PARTY || value == null ? "-" : PartySettingsDialog.displayName((Party) value);
                return super.getListCellRendererComponent(list, text, index, isSelected, cellHasFocus);
            }
        });
        combo.setToolTipText(I18n.t("preset.fill." + roleKey));

        GridBagConstraints gc = new GridBagConstraints();
        gc.gridy = 0;
        gc.gridx = 0;
        gc.anchor = GridBagConstraints.WEST;
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.weightx = 1;
        add(combo, gc);
        gc.gridx = 1;
        gc.fill = GridBagConstraints.NONE;
        gc.weightx = 0;
        gc.insets = new Insets(0, 6, 0, 0);
        add(save, gc);
        gc.gridx = 2;
        add(manage, gc);
        Color red = UIManager.getColor("Component.error.focusedBorderColor");
        problem.setForeground(red == null ? Color.RED : red);
        problem.setVisible(false);
        gc.gridx = 0;
        gc.gridy = 1;
        gc.gridwidth = 3;
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.weightx = 1;
        gc.insets = new Insets(4, 0, 0, 0);
        add(problem, gc);
        combo.addPopupMenuListener(new PopupMenuListener() {
            @Override
            public void popupMenuWillBecomeVisible(PopupMenuEvent e) {
                // Those that are in the file now: it may have been changed in another window or by another program.
                reload(keepSelection());
            }

            @Override
            public void popupMenuWillBecomeInvisible(PopupMenuEvent e) {
            }

            @Override
            public void popupMenuCanceled(PopupMenuEvent e) {
            }
        });

        reload(PartyPresets.find(load(), target, role));
        updateTemplates();
        combo.addActionListener(e -> {
            if (updating)
                return;
            if (combo.getSelectedItem() instanceof Party p && p != NO_PARTY) {
                target.copyFrom(p);
                onApplied.run();
            }
            updateSave();
        });

        save.addActionListener(e -> save());

        manage.setToolTipText(I18n.t("preset.manage.tip." + roleKey));
        manage.addActionListener(e -> manage());
        INSTANCES.add(this);
    }

    /**
     * The business the parties come from, null if there is none.
     */
    public Business business() {
        return business;
    }

    /**
     * Offers the parties of another business. The target is not changed, the party that fits it is selected.
     *
     * @param business The business, null for none.
     */
    public void setBusiness(Business business) {
        Path before = file();
        this.business = business;
        if (Objects.equals(before, file()))
            return;
        parties = List.of();
        reload(keepSelection());
        updateTemplates();
    }

    /**
     * The file of the parties offered, null if there is no business.
     */
    private Path file() {
        return business == null ? null : business.partiesFile(role);
    }

    /**
     * Reads the parties. If they can't be read, those that were read last stay and {@link #problem} says why.
     */
    private List<Party> load() {
        Path file = file();
        String why = null;
        try {
            parties = file == null ? List.of() : InvoiceData.loadParties(file, role);
        } catch (IOException e) {
            Log.exception(e);
            why = I18n.t("party.unreadable", Errors.reason(e));
        }
        problem.setText(why);
        problem.setVisible(why != null);
        return parties;
    }

    /**
     * The own identities of a business, for the values something new starts with, e.g. the sender of a letter. If they
     * can't be read there are none: the chooser that offers them says why.
     *
     * @param business Null for none.
     */
    public static List<Party> identities(Business business) {
        if (business == null)
            return List.of();
        try {
            return InvoiceData.loadParties(business.partiesFile(Role.SELLER), Role.SELLER);
        } catch (IOException e) {
            Log.error("Own data of %s: %s", business.folder(), e.getMessage());
            return List.of();
        }
    }

    /**
     * Opens the parties of the business. They may have changed, so all choosers (seller and buyer) of the same file are
     * filled again.
     */
    private void manage() {
        Path file = file();
        if (file == null)
            return;
        PartySettingsDialog.Result r = PartySettingsDialog.show(this, file);
        if (!r.saved()) {
            if (problem.isVisible())
                reload(keepSelection());
            return;
        }
        partiesChanged(file, r.selected() != null && r.selected().hasRole(role) ? r.selected() : null);
    }

    /**
     * Fills all choosers (seller and buyer) of the file again, after its parties were changed.
     *
     * @param select The party this chooser selects, null to keep the selection.
     */
    private void partiesChanged(Path file, Party select) {
        for (PartyChooser c : List.copyOf(INSTANCES)) {
            if (!file.equals(c.file()))
                continue;
            c.reload(c == this && select != null ? select : c.keepSelection());
            c.updateTemplates();
            if (c.displayOnly)
                c.takeOver();
        }
    }

    /**
     * The entry of the business the target belongs to: the selected one if it has the name of the target (the label
     * of an invoice that was read may be missing), else the one with the name and label of the target. Null if there is
     * none, the target is new then.
     */
    private Party entryOfTarget() {
        Party selected = getSelected();
        if (selected != null && Party.sameName(selected.fullName(), target.fullName()))
            return selected;
        for (int i = 0; i < combo.getItemCount(); ++i) {
            Party p = combo.getItemAt(i);
            if (p != NO_PARTY && p.sameIdentity(target))
                return p;
        }
        return null;
    }

    /**
     * Enables "Save" if the target has a name and differs from its entry in the business, or has none there. Call it
     * after the target was edited.
     */
    public void updateSave() {
        String roleKey = role.name().toLowerCase(Locale.ROOT);
        Party entry = target.fullName() == null ? null : entryOfTarget();
        boolean enabled = business != null && target.fullName() != null
                && (entry == null || !entry.sameDetails(target, role));
        save.setEnabled(enabled);
        if (!enabled)
            save.setToolTipText(I18n.t("preset.save.tip." + roleKey));
        else if (entry == null)
            save.setToolTipText(I18n.t("preset.save.add." + roleKey, target.displayName()));
        else
            save.setToolTipText(I18n.t("preset.save.update." + roleKey, entry.displayName()));
    }

    /**
     * Saves the values of the target into its entry of the business (see {@link #entryOfTarget()}), or adds it as a new
     * one. Label, payment defaults and text templates of an entry stay, see {@link Party#copyDetailsFrom}, also its
     * customer number if the target has none. A new contact without number gets the next one of the business, the
     * target too. What was changed elsewhere since the parties were read stays, see {@link PartySettingsDialog#merge}.
     */
    private void save() {
        Path file = file();
        if (file == null || target.fullName() == null)
            return;
        Party entry = entryOfTarget();
        Party stored = null;
        // True if it was changed elsewhere, and the user chose that version.
        boolean otherVersion = false;
        List<Party> parties = new ArrayList<>();
        // The settings with the next customer number, null if none was given.
        BusinessSettings draft = null;
        try {
            if (entry == null)
                // It may be there, but not be offered for this role.
                for (Party p : InvoiceData.loadParties(file))
                    if (!p.hasRole(role) && p.sameIdentity(target))
                        entry = p;
            Party changed = new Party();
            if (entry != null)
                changed.copyFrom(entry);
            else {
                changed.label = target.label;
                changed.asSeller = role == Role.SELLER;
                changed.asBuyer = role == Role.BUYER;
            }
            changed.copyDetailsFrom(target, role);
            changed.setRole(role, true);
            if (entry != null && !hasNumber(changed))
                // Invoices may have it already.
                changed.customerId = entry.customerId;

            Map<Party, Party> originals = new LinkedHashMap<>();
            for (int i = 0; i < combo.getItemCount(); ++i)
                if (combo.getItemAt(i) != NO_PARTY && combo.getItemAt(i) != entry)
                    originals.put(combo.getItemAt(i), combo.getItemAt(i));
            List<Party> mine = new ArrayList<>(originals.keySet());
            // As the first one: a new entry comes to the end then.
            mine.add(0, changed);
            if (entry != null)
                originals.put(changed, entry);
            List<PartyMerge.Entry> merged = PartySettingsDialog.merge(this, I18n.t("preset.save"), file, originals,
                    mine);
            if (merged == null)
                return;
            for (PartyMerge.Entry e : merged) {
                if (e.result() != null)
                    parties.add(e.result());
                if (e.isFor(changed)) {
                    stored = e.result();
                    otherVersion = stored != null && !e.useMine;
                }
            }
            if (role == Role.BUYER && stored != null && !hasNumber(stored)) {
                draft = business.edit();
                draft.assignCustomerNumbers(parties);
            }
            InvoiceData.saveParties(file, parties);
        } catch (IOException e) {
            JOptionPane.showMessageDialog(this, I18n.t("party.cannotSave", file, Errors.reason(e)),
                    I18n.t("preset.save"), JOptionPane.ERROR_MESSAGE);
            return;
        }
        // The party is saved now, also if the settings can't be. The target gets what the user doesn't know yet.
        if (otherVersion) {
            target.copyFrom(stored);
            onApplied.run();
        } else if (role == Role.BUYER && stored != null && !hasNumber(target)) {
            target.customerId = stored.customerId;
            onApplied.run();
        }
        partiesChanged(file, stored);
        try {
            if (draft != null)
                business.save(draft);
        } catch (IOException e) {
            JOptionPane.showMessageDialog(this, I18n.t("manager.saveFailed", business.settingsFile(), Errors.reason(e)),
                    I18n.t("preset.save"), JOptionPane.ERROR_MESSAGE);
        }
    }

    private static boolean hasNumber(Party p) {
        return p.customerId != null && !p.customerId.isBlank();
    }

    /**
     * Copies the selected party into the target, after the parties were changed.
     */
    private void takeOver() {
        Party p = getSelected();
        if (p != null) {
            target.copyFrom(p);
            onApplied.run();
        }
    }

    /**
     * Takes over the text templates, the logo and the signature of the selected seller: they are only in the business,
     * not in an invoice, and may have been edited there. For which texts they are used is up to the invoice, see
     * {@link InvoiceData#templateTexts}.
     */
    private void updateTemplates() {
        Party p = getSelected();
        if (role != Role.SELLER || p == null || !Party.sameName(p.fullName(), target.fullName()))
            return;
        Party before = target.copy();
        target.copyTemplates(p);
        if (onTemplates != null && !target.sameData(before))
            onTemplates.run();
    }

    void setOnTemplates(Runnable onTemplates) {
        this.onTemplates = onTemplates;
    }

    /**
     * Selects the party that fits the target, e.g. after the invoice was replaced by another one. Only the text
     * templates of the target are changed.
     */
    public void selectMatching() {
        reload(keepSelection());
        updateTemplates();
    }

    /**
     * The selected party if the target still belongs to it, else the one that fits the target best.
     * The selection comes from before the parties were changed, so the entry may have been renamed.
     */
    private Party keepSelection() {
        return PartyPresets.find(load(), target, role);
    }

    /**
     * The selected party, null if none is selected.
     */
    public Party getSelected() {
        return combo.getSelectedItem() instanceof Party p && p != NO_PARTY ? p : null;
    }

    /**
     * For a party that can't be edited where the chooser is (it is only shown): if the party is changed under
     * "Manage", the target gets the new values.
     */
    public void displayOnly() {
        displayOnly = true;
    }

    /**
     * For a chooser that only selects, e.g. a contact to import: no button that changes the business.
     */
    public void selectionOnly() {
        save.setVisible(false);
        manage.setVisible(false);
    }

    /**
     * Fills the combo box again, without changing the target.
     *
     * @param select Party to select (matched by name and label), null for none.
     */
    private void reload(Party select) {
        updating = true;
        try {
            combo.removeAllItems();
            combo.addItem(NO_PARTY);
            Party selected = NO_PARTY;
            for (Party p : load()) {
                combo.addItem(p);
                if (selected == NO_PARTY && select != null && p.sameIdentity(select))
                    selected = p;
            }
            combo.setSelectedItem(selected);
        } finally {
            updating = false;
        }
        boolean hasBusiness = business != null;
        combo.setEnabled(hasBusiness);
        manage.setEnabled(hasBusiness);
        updateSave();
    }
}
