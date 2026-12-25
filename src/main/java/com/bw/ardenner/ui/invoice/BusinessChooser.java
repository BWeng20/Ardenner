package com.bw.ardenner.ui.invoice;

import com.bw.ardenner.Errors;
import com.bw.ardenner.I18n;
import com.bw.ardenner.Preferences;
import com.bw.ardenner.invoicemanager.Business;
import com.bw.ardenner.ui.WrappedText;

import javax.swing.DefaultListCellRenderer;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.UIManager;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Chooses a business from the registry or "Private", the default business (see {@link Business#offered()}).
 * The {@link PartyChooser}s of the owner offer the parties of the chosen business. New businesses are made with the
 * business wizard (start page, Invoice Manager), see {@link #businessCreated}.
 */
public class BusinessChooser extends JPanel {

    /**
     * All choosers, to fill them again when a business was created.
     */
    private static final Set<BusinessChooser> INSTANCES = Collections.newSetFromMap(new WeakHashMap<>());

    private final JComboBox<Business> combo = new JComboBox<>();
    /**
     * Says that the business that would be chosen can't be read, so another one is shown. Only visible then.
     */
    private final WrappedText problem = new WrappedText("");
    /**
     * True if the chosen business is remembered: the next chooser starts with it.
     */
    private final boolean remember;
    /**
     * The folder of a business that is not offered, e.g. the one contacts are imported into. Null if all are offered.
     */
    private Path excluded;
    /**
     * True if the default business is not offered, see {@link #businessesOnly()}.
     */
    private boolean businessesOnly;
    /**
     * True if "no business" can be chosen, see {@link #optional()}.
     */
    private boolean optional;
    /**
     * Called after the user chose another business, may be null.
     */
    private Runnable onChange;
    private boolean updating;

    /**
     * Selects the business chosen last, else the first one.
     *
     * @param remember True to remember the chosen business for the next time; false for a chooser that only selects,
     *                 e.g. a business to take a contact from.
     */
    public BusinessChooser(boolean remember) {
        super(new GridBagLayout());
        this.remember = remember;
        combo.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected, boolean cellHasFocus) {
                String text = value instanceof Business b ? b.name() : I18n.t("party.noBusiness");
                return super.getListCellRendererComponent(list, text, index, isSelected, cellHasFocus);
            }
        });
        combo.setToolTipText(I18n.t("party.business.tip"));
        combo.getAccessibleContext().setAccessibleName(I18n.t("party.business"));

        GridBagConstraints gc = new GridBagConstraints();
        gc.gridx = 0;
        gc.gridy = 0;
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.weightx = 1;
        add(combo, gc);
        Color red = UIManager.getColor("Component.error.focusedBorderColor");
        problem.setForeground(red == null ? Color.RED : red);
        gc.gridy = 1;
        gc.insets = new Insets(4, 0, 0, 0);
        add(problem, gc);
        fill(rememberedFolder());
        combo.addActionListener(e -> {
            if (updating)
                return;
            chosen();
        });
        INSTANCES.add(this);
    }

    private static Path rememberedFolder() {
        String folder = Preferences.getInstance().getString(Preferences.USER_PREF_INVOICE_BUSINESS, null);
        try {
            return folder == null ? null : Path.of(folder).toAbsolutePath().normalize();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * The chosen business, null if there is none.
     */
    public Business business() {
        return combo.getSelectedItem() instanceof Business b ? b : null;
    }

    /**
     * Chooses the business as if the user had chosen it. Nothing happens if it is chosen already or not offered.
     */
    public void select(Business business) {
        Business shown = business();
        if (business == null || (shown != null && shown.folder().equals(business.folder())))
            return;
        for (int i = 0; i < combo.getItemCount(); ++i)
            if (combo.getItemAt(i) != null && combo.getItemAt(i).folder().equals(business.folder())) {
                updating = true;
                try {
                    combo.setSelectedIndex(i);
                } finally {
                    updating = false;
                }
                chosen();
                return;
            }
    }

    /**
     * @param onChange Called after the user chose another business (also a new one), may be null.
     */
    public void setOnChange(Runnable onChange) {
        this.onChange = onChange;
    }

    /**
     * The number of businesses offered.
     */
    public int count() {
        return combo.getItemCount() - (optional ? 1 : 0);
    }

    /**
     * Offers "no business" as first entry, for something that works without one, e.g. a letter. It is not chosen at
     * the start if there is a business.
     */
    public void optional() {
        optional = true;
        Business shown = business();
        fill(shown == null ? rememberedFolder() : shown.folder());
    }

    /**
     * Doesn't offer the business, e.g. the one contacts are imported into.
     */
    public void exclude(Path folder) {
        excluded = folder.toAbsolutePath().normalize();
        Business shown = business();
        fill(shown == null ? rememberedFolder() : shown.folder());
    }

    /**
     * Doesn't offer the default business, e.g. to file an invoice: it has no invoice folder.
     */
    public void businessesOnly() {
        businessesOnly = true;
        Business shown = business();
        fill(shown == null ? rememberedFolder() : shown.folder());
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        combo.setEnabled(enabled);
    }

    /**
     * The business chooser above the party chooser, for a form row that offers both.
     */
    public static JPanel stacked(BusinessChooser business, JComponent party) {
        JPanel panel = new JPanel(new BorderLayout(0, 4));
        panel.setOpaque(false);
        panel.add(business, BorderLayout.NORTH);
        panel.add(party, BorderLayout.CENTER);
        return panel;
    }

    /**
     * Fills the list of businesses again, without events.
     *
     * @param select The folder of the business to select; if it isn't there, the first one is selected (or none if
     *               there is none).
     */
    private void fill(Path select) {
        updating = true;
        try {
            combo.removeAllItems();
            if (optional)
                combo.addItem(null);
            Business selected = null;
            for (Business b : Business.offered()) {
                if (b.folder().equals(excluded) || (businessesOnly && b.isDefault()))
                    continue;
                combo.addItem(b);
                if (selected == null && b.folder().equals(select))
                    selected = b;
            }
            String why = null;
            if (selected == null && select != null && !select.equals(excluded))
                try {
                    Business.open(select);
                } catch (Exception e) {
                    why = I18n.t("party.business.unreadable", select.getFileName(), Errors.reason(e));
                }
            problem.setText(why);
            problem.setVisible(why != null);
            if (selected != null)
                combo.setSelectedItem(selected);
            else if (count() > 0)
                combo.setSelectedIndex(optional ? 1 : 0);
            else
                combo.setSelectedIndex(combo.getItemCount() - 1);
        } finally {
            updating = false;
        }
    }

    private void chosen() {
        problem.setVisible(false);
        Business b = business();
        if (remember && b != null)
            Preferences.getInstance().set(Preferences.USER_PREF_INVOICE_BUSINESS, b.folder().toString());
        if (onChange != null)
            onChange.run();
    }

    /**
     * Offers a new business in all choosers. Each keeps what it shows; one that had no business shows the new one, an
     * optional one stays at "no business". One that showed the default business while there was no other shows the
     * new one: the user made a business to work with.
     */
    public static void businessCreated() {
        boolean first = Business.registered().size() == 1;
        for (BusinessChooser c : List.copyOf(INSTANCES)) {
            Business shown = c.business();
            boolean leaveDefault = first && shown != null && shown.isDefault();
            c.fill(shown == null || leaveDefault ? null : shown.folder());
            if (leaveDefault) {
                c.chosen();
                continue;
            }
            if (shown != null)
                continue;
            if (c.optional) {
                c.updating = true;
                c.combo.setSelectedIndex(0);
                c.updating = false;
            } else if (c.business() != null) {
                c.chosen();
            }
        }
    }
}
