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
import com.bw.ardenner.template.LayoutImages;
import com.bw.ardenner.template.model.LayoutImage;
import com.bw.ardenner.ui.HtmlLabel;
import com.bw.ardenner.ui.UI;
import com.bw.ardenner.ui.template.PictureChooser;

import javax.swing.*;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.Image;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Manages the parties of a business: its identities (sellers) or its contacts (buyers), and an editor for the
 * selected entry. Each entry says if it is offered as seller, as buyer or both.<br>
 * The parties are stored in their file (see {@link com.bw.ardenner.invoicemanager.Business#partiesFile}) when the dialog
 * is closed with "Save": only what was changed here, see {@link PartyMerge}. The own data of a business also has a logo
 * and a signature, for the picture fields of the templates (e.g. "sender.logo").
 */
public class PartySettingsDialog extends JDialog {

    private static String title() {
        return I18n.t("party.title");
    }

    private final Path file;

    /**
     * Outcome of the dialog.
     *
     * @param saved    True if the presets were saved.
     * @param selected The entry selected when saving, null if not saved or nothing selected.
     */
    public record Result(boolean saved, Party selected) {
    }

    private final DefaultListModel<Party> model = new DefaultListModel<>();
    private final JList<Party> list = new JList<>(model);
    private final Map<Role, JCheckBox> roleBoxes = new EnumMap<>(Role.class);
    private final PartyPanel editor;
    private final JButton remove = new JButton(I18n.t("redact.remove"));
    private final JButton copy = new JButton(I18n.t("party.copy"));
    /**
     * The entries that were loaded, in the order of the file, each with a copy of its values at that time. A party has no
     * equals, so every entry is a key of its own.
     */
    private final Map<Party, Party> originals = new LinkedHashMap<>();

    private boolean dirty;
    private Party savedSelection;
    private boolean saved;
    private boolean updating;
    /**
     * The logo and the signature of the selected entry; only for the own data of a business, else null.
     */
    private final PictureRow logo, signature;

    /**
     * A picture of the selected entry: a small view of it, Choose and Remove.
     */
    private final class PictureRow extends JPanel {
        private final boolean isSignature;
        private final JLabel view = new JLabel();
        private final JButton choose = new JButton(I18n.t("party.picture.choose"));
        private final JButton remove = new JButton(I18n.t("party.picture.remove"));

        PictureRow(boolean isSignature) {
            super(new BorderLayout(10, 0));
            this.isSignature = isSignature;
            view.setPreferredSize(new Dimension(PICTURE_WIDTH, PICTURE_HEIGHT));
            view.setHorizontalAlignment(SwingConstants.CENTER);
            view.setBorder(BorderFactory.createLineBorder(UIManager.getColor("Separator.foreground")));
            choose.addActionListener(e -> {
                LayoutImage image = PictureChooser.choose(PartySettingsDialog.this,
                        I18n.t(isSignature ? "party.signature" : "party.logo"));
                if (image != null)
                    set(image);
            });
            remove.addActionListener(e -> set(null));
            JPanel buttons = new JPanel(new GridLayout(0, 1, 0, 4));
            buttons.add(choose);
            buttons.add(remove);
            JPanel east = new JPanel(new BorderLayout());
            east.add(buttons, BorderLayout.NORTH);
            add(new JLabel(I18n.t(isSignature ? "party.signature" : "party.logo")), BorderLayout.WEST);
            add(view, BorderLayout.CENTER);
            add(east, BorderLayout.EAST);
        }

        private void set(LayoutImage image) {
            Party p = list.getSelectedValue();
            if (p == null)
                return;
            if (isSignature)
                p.signature = image;
            else
                p.logo = image;
            dirty = true;
            showPicture(p);
        }

        /**
         * Shows the picture of the entry, nothing if there is none.
         */
        void showPicture(Party p) {
            LayoutImage image = p == null ? null : isSignature ? p.signature : p.logo;
            view.setIcon(null);
            view.setText(image == null ? I18n.t("party.picture.none") : null);
            if (image != null) {
                try {
                    BufferedImage pixels = LayoutImages.preview(image);
                    double scale = Math.min((PICTURE_WIDTH - 8.0) / pixels.getWidth(),
                            (PICTURE_HEIGHT - 8.0) / pixels.getHeight());
                    view.setIcon(new ImageIcon(pixels.getScaledInstance(
                            Math.max(1, (int) (pixels.getWidth() * scale)),
                            Math.max(1, (int) (pixels.getHeight() * scale)), Image.SCALE_SMOOTH)));
                } catch (Exception e) {
                    Log.exception(e);
                    view.setText("?");
                }
            }
            choose.setEnabled(p != null);
            remove.setEnabled(image != null);
        }
    }

    /**
     * The size of the view of a picture in pixels.
     */
    private static final int PICTURE_WIDTH = 220, PICTURE_HEIGHT = 70;

    private PartySettingsDialog(Window owner, Path file, List<Party> parties) {
        super(owner, title(), Dialog.ModalityType.APPLICATION_MODAL);
        this.file = file;
        // Work on copies, "Cancel" leaves the presets untouched.
        for (Party s : parties) {
            Party c = s.copy();
            model.addElement(c);
            originals.put(c, s.copy());
        }

        JPanel roles = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
        for (Role role : Role.values()) {
            JCheckBox box = new JCheckBox(role.title());
            box.setToolTipText(I18n.t("party.offer." + role.name().toLowerCase()));
            box.addActionListener(e -> {
                Party p = list.getSelectedValue();
                if (updating || p == null)
                    return;
                p.setRole(role, box.isSelected());
                dirty = true;
                list.repaint();
            });
            roleBoxes.put(role, box);
            if (roles.getComponentCount() > 0)
                roles.add(Box.createHorizontalStrut(12));
            roles.add(box);
        }
        // Seller form: it has all fields, a buyer simply doesn't use contact and bank account.
        editor = new PartyPanel(true, I18n.t("party.useAs"), roles, true);

        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean isSelected, boolean cellHasFocus) {
                Party p = (Party) value;
                super.getListCellRendererComponent(l, displayName(p) + roleSuffix(p), index, isSelected, cellHasFocus);
                if (p != null && (p.fullName() == null || !(p.asSeller || p.asBuyer)))
                    setFont(getFont().deriveFont(Font.ITALIC));
                return this;
            }
        });
        list.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting())
                selectionChanged();
        });

        editor.setOnChange(() -> {
            dirty = true;
            // The name is shown in the list.
            list.repaint();
        });

        JButton add = new JButton(I18n.t("party.add"));
        add.addActionListener(e -> addParty());
        remove.addActionListener(e -> removeParty());
        copy.setToolTipText(I18n.t("party.copy.tip"));
        copy.addActionListener(e -> createCopy());
        JPanel listButtons = new JPanel(new GridLayout(1, 3, 6, 0));
        listButtons.add(add);
        listButtons.add(copy);
        listButtons.add(remove);

        JScrollPane listScroll = new JScrollPane(list);
        int em = list.getFontMetrics(list.getFont()).charWidth('m');
        listScroll.setPreferredSize(new Dimension(26 * em, 10));
        JPanel left = new JPanel(new BorderLayout(0, 6));
        left.add(listScroll, BorderLayout.CENTER);
        left.add(listButtons, BorderLayout.SOUTH);

        JPanel center = new JPanel(new BorderLayout(10, 0));
        center.add(left, BorderLayout.WEST);
        JPanel editorPanel = new JPanel(new BorderLayout());
        editorPanel.setBorder(BorderFactory.createLineBorder(UIManager.getColor("Separator.foreground")));
        editorPanel.add(editor, BorderLayout.NORTH);
        boolean ownData = Business.SETTINGS_FILE.equals(file.getFileName().toString());
        logo = ownData ? new PictureRow(false) : null;
        signature = ownData ? new PictureRow(true) : null;
        if (ownData) {
            JPanel rows = new JPanel(new GridLayout(0, 1, 0, 8));
            rows.add(logo);
            rows.add(signature);
            // A picture signature is no protection: the user should know where it can be copied from.
            HtmlLabel note = new HtmlLabel(I18n.t("party.signature.note"));
            note.setForeground(UIManager.getColor("Label.disabledForeground"));
            JPanel pictures = new JPanel(new BorderLayout(0, 8));
            pictures.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createTitledBorder(I18n.t("party.pictures")),
                    BorderFactory.createEmptyBorder(4, 8, 8, 8)));
            pictures.setToolTipText(I18n.t("party.pictures.tip"));
            pictures.add(rows, BorderLayout.CENTER);
            pictures.add(note, BorderLayout.SOUTH);
            editorPanel.add(pictures, BorderLayout.CENTER);
        }
        // The form grows with the lines of its texts.
        JScrollPane editorScroll = new JScrollPane(editorPanel, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
                JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        editorScroll.setBorder(null);
        editorScroll.getVerticalScrollBar().setUnitIncrement(16);
        center.add(editorScroll, BorderLayout.CENTER);

        HtmlLabel location = new HtmlLabel(I18n.t("party.storedIn", file.toAbsolutePath()));
        location.setForeground(UIManager.getColor("Label.disabledForeground"));
        JButton save = new JButton(I18n.t("common.save"));
        save.addActionListener(e -> save());
        JButton cancel = new JButton(I18n.t("common.cancel"));
        cancel.addActionListener(e -> cancel());
        getRootPane().setDefaultButton(save);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 6, 0));
        buttons.add(cancel);
        buttons.add(save);
        JPanel bottom = new JPanel(new BorderLayout(10, 0));
        bottom.add(location, BorderLayout.CENTER);
        bottom.add(buttons, BorderLayout.EAST);

        JPanel main = new JPanel(new BorderLayout(0, 10));
        main.setBorder(BorderFactory.createEmptyBorder(12, 12, 10, 12));
        main.add(center, BorderLayout.CENTER);
        main.add(bottom, BorderLayout.SOUTH);
        setContentPane(main);

        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                cancel();
            }
        });
        getRootPane().registerKeyboardAction(e -> cancel(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);

        if (!model.isEmpty())
            list.setSelectedIndex(0);
        selectionChanged();
        pack();
        // Room for the scroll bar, so it doesn't cover the form.
        setSize(getWidth() + editorScroll.getVerticalScrollBar().getPreferredSize().width, getHeight());
        setMinimumSize(getSize());
    }

    /**
     * Shows the dialog (modal).
     *
     * @param file The parties of a business.
     * @return True if the presets were saved.
     */
    public static boolean showDialog(Component parent, Path file) {
        return show(parent, file).saved();
    }

    /**
     * Shows the dialog (modal) with an entry selected, e.g. the contact that was double-clicked.
     *
     * @param file  The parties of a business.
     * @param party The entry to select: the one with the same name and label. The first one if there is none.
     * @return If the parties were saved, and the entry selected then.
     */
    public static Result show(Component parent, Path file, Party party) {
        PartySettingsDialog dialog = create(parent, file);
        if (dialog == null)
            return new Result(false, null);
        for (int i = 0; i < dialog.model.size(); ++i)
            if (dialog.model.get(i).sameIdentity(party)) {
                dialog.select(dialog.model.get(i));
                break;
            }
        return dialog.run();
    }

    /**
     * Shows the dialog (modal).
     *
     * @param file The parties of a business.
     * @return If the parties were saved, and the entry selected then.
     */
    public static Result show(Component parent, Path file) {
        PartySettingsDialog dialog = create(parent, file);
        return dialog == null ? new Result(false, null) : dialog.run();
    }

    /**
     * @return Null if the file can't be read; the user was told. Without its entries nothing could be edited.
     */
    private static PartySettingsDialog create(Component parent, Path file) {
        Window owner = parent instanceof Window w ? w : SwingUtilities.getWindowAncestor(parent);
        List<Party> parties;
        try {
            parties = InvoiceData.loadParties(file);
            Business.check(file.getParent());
        } catch (Exception e) {
            Log.exception(e);
            JOptionPane.showMessageDialog(owner,
                    I18n.t("party.cannotRead", file, Errors.reason(e)),
                    title(), JOptionPane.WARNING_MESSAGE);
            return null;
        }
        return new PartySettingsDialog(owner, file, parties);
    }

    private Result run() {
        UI.place(this, getOwner());
        setVisible(true);
        return new Result(saved, savedSelection);
    }

    /**
     * Name and label to show for a party in lists.
     */
    static String displayName(Party p) {
        if (p == null)
            return "";
        return p.fullName() == null ? I18n.t("party.noName") : p.displayName();
    }

    private void refreshModel(List<Party> entries) {
        model.clear();
        entries.forEach(model::addElement);
    }

    private void select(Party p) {
        list.setSelectedValue(p, true);
        selectionChanged();
    }

    private void createCopy() {
        Party p = list.getSelectedValue();
        if (p == null)
            return;
        List<Party> entries = Collections.list(model.elements());
        Party c = PartyPresets.createCopy(entries, p, originals.get(p));
        refreshModel(entries);
        select(c);
        dirty = true;
        editor.getLabelField().requestFocusInWindow();
        editor.getLabelField().selectAll();
    }

    /**
     * Shows the role in the list if the entry is not offered for both.
     */
    static String roleSuffix(Party p) {
        if (p == null || (p.asSeller && p.asBuyer))
            return "";
        if (p.asSeller)
            return "  " + I18n.t("party.suffix.seller");
        if (p.asBuyer)
            return "  " + I18n.t("party.suffix.buyer");
        return "  " + I18n.t("party.suffix.none");
    }

    private void selectionChanged() {
        Party p = list.getSelectedValue();
        // Fields that differ from the saved entry are marked, a new entry has nothing to compare with.
        editor.setBaseline(p == null ? null : originals.get(p));
        editor.setParty(p);
        updating = true;
        try {
            for (var e : roleBoxes.entrySet()) {
                e.getValue().setSelected(p != null && p.hasRole(e.getKey()));
                e.getValue().setEnabled(p != null);
            }
        } finally {
            updating = false;
        }
        remove.setEnabled(p != null);
        copy.setEnabled(p != null);
        if (logo != null) {
            logo.showPicture(p);
            signature.showPicture(p);
        }
    }

    private void addParty() {
        model.addElement(new Party());
        list.setSelectedIndex(model.size() - 1);
        list.ensureIndexIsVisible(model.size() - 1);
        dirty = true;
        editor.getNameField().requestFocusInWindow();
    }

    private void removeParty() {
        int idx = list.getSelectedIndex();
        if (idx < 0)
            return;
        int answer = JOptionPane.showConfirmDialog(this, I18n.t("party.removeQuestion", displayName(model.get(idx))),
                getTitle(), JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (answer != JOptionPane.YES_OPTION)
            return;
        model.remove(idx);
        dirty = true;
        if (!model.isEmpty())
            list.setSelectedIndex(Math.min(idx, model.size() - 1));
        selectionChanged();
    }

    /**
     * Saves only what was changed here, into the file as it is now: it may have been changed elsewhere since it was
     * read, e.g. on another computer. The user is asked about an entry only if it was changed in both places.
     */
    private void save() {
        String duplicate = PartyPresets.findDuplicate(Collections.list(model.elements()));
        if (duplicate != null) {
            JOptionPane.showMessageDialog(this,
                    I18n.t("party.duplicate", duplicate),
                    getTitle(), JOptionPane.WARNING_MESSAGE);
            return;
        }
        try {
            List<PartyMerge.Entry> merged = merge(this, getTitle(), file, originals,
                    Collections.list(model.elements()));
            if (merged == null)
                return;
            List<Party> entries = new ArrayList<>();
            Party selected = null;
            for (PartyMerge.Entry e : merged) {
                if (e.result() != null)
                    entries.add(e.result());
                if (e.isFor(list.getSelectedValue()))
                    selected = e.result();
            }
            duplicate = PartyPresets.findDuplicate(entries);
            if (duplicate != null) {
                JOptionPane.showMessageDialog(this,
                        I18n.t("party.duplicate.elsewhere", duplicate),
                        getTitle(), JOptionPane.WARNING_MESSAGE);
                return;
            }
            InvoiceData.saveParties(file, entries);
            savedSelection = selected;
            saved = true;
            dispose();
        } catch (Exception e) {
            Log.exception(e);
            JOptionPane.showMessageDialog(this,
                    I18n.t("party.cannotSave", file, Errors.reason(e)),
                    getTitle(), JOptionPane.ERROR_MESSAGE);
        }
    }

    /**
     * Brings the changes of the user into the entries as they are in the file now. The user is asked about an entry
     * only if it was changed in both places. The caller saves the result at once.
     *
     * @param originals The entries the user got, see {@link PartyMerge#merge}.
     * @param mine      The entries as the user left them.
     * @return The entries, null if the user cancelled.
     * @throws IOException If the file can't be read or its business is gone.
     */
    static List<PartyMerge.Entry> merge(Component parent, String title, Path file, Map<Party, Party> originals,
                                        List<Party> mine) throws IOException {
        Business.check(file.getParent());
        List<Party> now;
        List<PartyMerge.Entry> entries;
        do {
            now = readNow(file, originals);
            entries = PartyMerge.merge(originals, mine, now);
            for (PartyMerge.Entry e : entries)
                if (e.conflict() && !decide(parent, title, e))
                    return null;
            // Once more if it was changed while the user was asked.
        } while (!same(now, readNow(file, originals)));
        return entries;
    }

    /**
     * The entries as they are in the file now. If it is gone or empty, as the user got them: they may be nowhere else
     * any more.
     */
    private static List<Party> readNow(Path file, Map<Party, Party> originals) throws IOException {
        return Files.exists(file) && Files.size(file) > 0 ? InvoiceData.loadParties(file)
                : new ArrayList<>(originals.values());
    }

    private static boolean same(List<Party> a, List<Party> b) {
        if (a.size() != b.size())
            return false;
        for (int i = 0; i < a.size(); ++i)
            if (!a.get(i).sameData(b.get(i)))
                return false;
        return true;
    }

    /**
     * Asks which version of an entry is saved, after it was changed here and elsewhere.
     *
     * @return False if the user cancelled.
     */
    private static boolean decide(Component parent, String title, PartyMerge.Entry e) {
        String name = displayName(e.before != null ? e.before : e.mine);
        String question, mine, theirs;
        if (e.mine == null) {
            question = I18n.t("party.conflict.removedHere", name);
            mine = I18n.t("redact.remove");
            theirs = I18n.t("party.conflict.keep");
        } else if (e.theirs == null) {
            question = I18n.t("party.conflict.removedElsewhere", name);
            mine = I18n.t("party.conflict.keep");
            theirs = I18n.t("redact.remove");
        } else {
            mine = I18n.t("party.conflict.mine");
            theirs = I18n.t("party.conflict.other");
            question = "<html>" + UI.escapeHtmlKeepLines(I18n.t("party.conflict.changed", name)) + "<br><br>"
                    + differences(e.mine, e.theirs, mine, theirs) + "</html>";
        }
        Object[] options = {mine, theirs, I18n.t("common.cancel")};
        // The Enter key never removes the entry.
        int answer = JOptionPane.showOptionDialog(parent, question, title, JOptionPane.DEFAULT_OPTION,
                JOptionPane.QUESTION_MESSAGE, null, options, options[e.mine == null ? 1 : 0]);
        e.useMine = answer == 0;
        return answer == 0 || answer == 1;
    }

    /**
     * The values in which two versions of an entry differ, as HTML table. The captions are those of the form.
     */
    private static String differences(Party a, Party b, String titleA, String titleB) {
        String templates = I18n.t("party.templates") + ": ", asBuyer = I18n.t("party.paymentAsBuyer") + ": ";
        String[][] values = {
                {I18n.t("party.useAs"), roles(a), roles(b)},
                {I18n.t("party.label"), a.label, b.label},
                {I18n.t("party.company"), a.name, b.name},
                {I18n.t("party.formOfAddress"), formOfAddress(a), formOfAddress(b)},
                {I18n.t("party.personTitle"), a.title, b.title},
                {I18n.t("party.firstName"), a.firstName, b.firstName},
                {I18n.t("party.lastName"), a.lastName, b.lastName},
                {I18n.t("party.greeting"), a.greeting, b.greeting},
                {I18n.t("party.language"), language(a), language(b)},
                {I18n.t("party.street"), a.street, b.street},
                {I18n.t("party.postcode"), a.zip, b.zip},
                {I18n.t("party.city"), a.city, b.city},
                {I18n.t("party.state"), a.state, b.state},
                {I18n.t("party.country"), a.country, b.country},
                {I18n.t("party.vatId"), a.vatId, b.vatId},
                {I18n.t("party.taxNumber"), a.taxId, b.taxId},
                {I18n.t("party.email"), a.email, b.email},
                {I18n.t("party.phone"), a.phone, b.phone},
                {"IBAN", a.iban, b.iban},
                {I18n.t("party.bic"), a.bic, b.bic},
                {I18n.t("party.accountHolder"), a.accountHolder, b.accountHolder},
                {templates + I18n.t("paymentCode.text"), a.referenceTemplate, b.referenceTemplate},
                {templates + I18n.t("party.terms"), a.termsTemplate, b.termsTemplate},
                {templates + I18n.t("invoice.field.note"), a.noteTemplate, b.noteTemplate},
                {I18n.t("print.label.customerId"), a.customerId, b.customerId},
                {asBuyer + I18n.t("party.terms"), a.paymentTerms, b.paymentTerms},
                {asBuyer + I18n.t("party.daysUntilDue"), days(a), days(b)},
                {I18n.t("party.logo"), picture(a.logo), picture(b.logo)},
                {I18n.t("party.signature"), picture(a.signature), picture(b.signature)}};
        StringBuilder html = new StringBuilder("<table width=560 cellpadding=3><tr><td width=24%></td>")
                .append("<td width=38%><b>").append(UI.escapeHtml(titleA)).append("</b></td>")
                .append("<td width=38%><b>").append(UI.escapeHtml(titleB)).append("</b></td></tr>");
        for (String[] v : values)
            if (!Objects.equals(v[1], v[2]))
                html.append("<tr valign=top><td>").append(UI.escapeHtml(v[0]))
                        .append("</td><td>").append(v[1] == null ? "–" : UI.escapeHtmlKeepLines(v[1]))
                        .append("</td><td>").append(v[2] == null ? "–" : UI.escapeHtmlKeepLines(v[2]))
                        .append("</td></tr>");
        return html.append("</table>").toString();
    }

    private static String roles(Party p) {
        List<String> titles = new ArrayList<>();
        for (Role role : Role.values())
            if (p.hasRole(role))
                titles.add(role.title());
        return titles.isEmpty() ? null : String.join(", ", titles);
    }

    private static String formOfAddress(Party p) {
        return p.formOfAddress == null ? null
                : I18n.t("party.formOfAddress." + p.formOfAddress.name().toLowerCase(Locale.ROOT));
    }

    private static String language(Party p) {
        return p.locale() == null ? p.language : p.locale().getDisplayLanguage(I18n.getLocale());
    }

    private static String days(Party p) {
        return p.paymentDays == null ? null : String.valueOf(p.paymentDays);
    }

    private static String picture(LayoutImage image) {
        return image == null ? null : String.format(I18n.getLocale(), "%s, %,d Bytes",
                image.format().toUpperCase(Locale.ROOT), image.data().length);
    }

    private void cancel() {
        if (dirty) {
            int answer = JOptionPane.showConfirmDialog(this, I18n.t("party.discard"), getTitle(),
                    JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
            if (answer != JOptionPane.YES_OPTION)
                return;
        }
        dispose();
    }
}
