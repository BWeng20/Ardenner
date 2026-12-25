package com.bw.ardenner.ui;

import com.bw.ardenner.Errors;
import com.bw.ardenner.I18n;
import com.bw.ardenner.Log;
import com.bw.ardenner.PdfStandard;
import com.bw.ardenner.PdfStandardProfile;

import javax.swing.*;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Lets the user choose the PDF/A level of the document. For each level the dialog shows what would be changed
 * (a trial run on a copy of the document) and, in a warning color, what would be lost or can't be repaired.
 * Standards veraPDF can't validate are listed disabled: a repair could not be verified.
 */
public final class StandardDialog extends JDialog {

    /**
     * The chosen level.
     *
     * @param profile The level, null to remove the PDF/A declaration.
     * @param version The PDF version, null to keep it.
     */
    public record Choice(PdfStandardProfile profile, Float version) {
    }

    /**
     * Result of the trial run for one level.
     */
    private record Hints(PdfStandard.Impact impact, Map<String, Integer> changes, String error) {
    }

    private final byte[] pdf;
    private final PdfStandardProfile current;
    private final float currentVersion;
    /**
     * The level that is selected when the dialog opens, null for the current one.
     */
    private final PdfStandardProfile preselected;
    /**
     * The document declares a level a but has no structure: applying the level again adds the formal one.
     */
    private final boolean needsTags;
    private static final Float[] VERSIONS = {1.4f, 1.5f, 1.6f, 1.7f, 2.0f};
    private final JComboBox<Float> versions = new JComboBox<>();
    /**
     * Selectable: the errors may be copied. The icon is in {@link #hintsIcon}.
     */
    private final HtmlLabel hints = new HtmlLabel();
    private final JLabel hintsIcon = new JLabel();
    private final JButton apply = new JButton(I18n.t("common.apply"));
    private final List<JRadioButton> radios = new ArrayList<>();
    private final List<PdfStandardProfile> radioProfiles = new ArrayList<>();
    private SwingWorker<Hints, Void> worker;
    private Choice choice;

    private StandardDialog(Window owner, byte[] pdf, PdfStandardProfile current, float version, PdfStandardProfile preselected) {
        super(owner, I18n.t("ui.standard.title"), Dialog.ModalityType.APPLICATION_MODAL);
        this.pdf = pdf;
        this.current = current;
        this.currentVersion = version;
        this.preselected = preselected;
        boolean tags;
        try (var document = org.apache.pdfbox.Loader.loadPDF(pdf)) {
            tags = PdfStandard.needsFormalTags(document, current);
        } catch (java.io.IOException e) {
            tags = false;
        }
        this.needsTags = tags;
        setContentPane(createContent());
        pack();
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        getRootPane().registerKeyboardAction(e -> dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        getRootPane().setDefaultButton(apply);
    }

    /**
     * Shows the dialog (modal).
     *
     * @param pdf     The complete document, it is only read.
     * @param current The level the document declares, null for none.
     * @param version The PDF version of the document.
     * @return The choice, null if cancelled.
     */
    public static Choice showDialog(Component parent, byte[] pdf, PdfStandardProfile current,
                                    float version) {
        return showDialog(parent, pdf, current, version, null);
    }

    /**
     * Shows the dialog (modal) with a level selected.
     *
     * @param preselected The level that is selected at the start, null for the current one. For a PDF/A-3 level the
     *                    version is 1.7 if the document has a later one: PDF/A-3 is based on PDF 1.7.
     * @see #showDialog(Component, byte[], PdfStandardProfile, float)
     */
    public static Choice showDialog(Component parent, byte[] pdf, PdfStandardProfile current,
                                    float version, PdfStandardProfile preselected) {
        Window owner = parent instanceof Window w ? w : SwingUtilities.getWindowAncestor(parent);
        StandardDialog dialog = new StandardDialog(owner, pdf, current, version, preselected);
        UI.place(dialog, owner);
        dialog.setVisible(true);
        return dialog.choice;
    }

    private JPanel createContent() {
        JPanel content = new JPanel(new BorderLayout(0, 10));
        content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        // Two columns: the PDF/A levels, and the other standards.
        JPanel pdfa = column("PDF/A");
        JPanel other = column(I18n.t("standard.other"));
        ButtonGroup group = new ButtonGroup();
        addRadio(pdfa, group, null, I18n.t("standard.none"), I18n.t("standard.none.tip"));
        for (PdfStandardProfile p : PdfStandardProfile.values())
            addRadio(p.isPdfa() ? pdfa : other, group, p, p.toString(), p.description());
        JPanel list = new JPanel(new GridLayout(1, 2, 16, 0));
        list.add(pdfa);
        list.add(other);
        content.add(list, BorderLayout.NORTH);

        JPanel version = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 4));
        JLabel versionLabel = new JLabel(I18n.t("standard.version") + " ");
        versionLabel.setToolTipText(I18n.t("standard.version.tip"));
        versions.setToolTipText(I18n.t("standard.version.tip"));
        for (Float v : VERSIONS)
            versions.addItem(v);
        // The version of the document is selected, a version not in the list (e.g. 1.3) is added.
        Float cur = Math.round(currentVersion * 10) / 10f;
        if (!List.of(VERSIONS).contains(cur))
            versions.insertItemAt(cur, 0);
        versions.setSelectedItem(cur);
        if (preselected != null && preselected.isPdfa() && preselected.part() == 3 && cur > 1.7f)
            versions.setSelectedItem(1.7f);
        versions.setRenderer((jl, value, index, sel, focus) -> {
            JLabel l = new JLabel(String.format(Locale.ROOT, "%.1f", value));
            l.setOpaque(true);
            l.setBackground(sel ? jl.getSelectionBackground() : jl.getBackground());
            l.setForeground(sel ? jl.getSelectionForeground() : jl.getForeground());
            return l;
        });
        versions.addActionListener(e -> update());
        version.add(versionLabel);
        version.add(versions);
        JPanel top = new JPanel(new BorderLayout());
        top.add(list, BorderLayout.CENTER);
        top.add(version, BorderLayout.SOUTH);
        content.remove(list);
        content.add(top, BorderLayout.NORTH);

        JPanel hintsPanel = new JPanel(new BorderLayout(10, 0));
        hintsPanel.setPreferredSize(new Dimension(520, 190));
        hintsPanel.setBorder(BoxBorder.create(I18n.t("standard.whatHappens")));
        hintsIcon.setVerticalAlignment(JLabel.TOP);
        hintsPanel.add(hintsIcon, BorderLayout.WEST);
        hintsPanel.add(hints, BorderLayout.CENTER);
        content.add(hintsPanel, BorderLayout.CENTER);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        apply.addActionListener(e -> {
            choice = new Choice(selected(), version());
            dispose();
        });
        JButton cancel = new JButton(I18n.t("common.cancel"));
        cancel.addActionListener(e -> dispose());
        buttons.add(apply);
        buttons.add(cancel);
        content.add(buttons, BorderLayout.SOUTH);

        final PdfStandardProfile start = preselected != null ? preselected : current;
        for (int i = 0; i < radios.size(); ++i)
            if (radioProfiles.get(i) == start)
                radios.get(i).setSelected(true);
        update();
        return content;
    }

    private static JPanel column(String title) {
        JPanel column = new JPanel();
        column.setLayout(new BoxLayout(column, BoxLayout.Y_AXIS));
        column.setBorder(BoxBorder.create(title));
        return column;
    }

    private void addRadio(JPanel list, ButtonGroup group, PdfStandardProfile profile, String text, String tooltip) {
        JRadioButton r = new JRadioButton(profile == current ? I18n.t("standard.current", text) : text);
        r.setToolTipText(tooltip);
        r.setAlignmentX(Component.LEFT_ALIGNMENT);
        r.addActionListener(e -> update());
        group.add(r);
        list.add(r);
        radios.add(r);
        radioProfiles.add(profile);
    }

    /**
     * The chosen version, null if it is the one of the document or if the level forces one (PDF/A-4 needs 2.0).
     */
    private Float version() {
        Float v = (Float) versions.getSelectedItem();
        PdfStandardProfile target = selected();
        if (target != null && target.isPdfa() && target.part() == 4)
            return null;
        return v == null || Math.abs(v - currentVersion) < 0.01f ? null : v;
    }

    private PdfStandardProfile selected() {
        for (int i = 0; i < radios.size(); ++i)
            if (radios.get(i).isSelected())
                return radioProfiles.get(i);
        return current;
    }

    /**
     * Runs the trial run for the selected level in the background and shows the result.
     */
    private void update() {
        final PdfStandardProfile target = selected();
        if (worker != null)
            worker.cancel(true);
        final Float version = version();
        versions.setEnabled(target == null || !target.isPdfa() || target.part() != 4);
        if (target == current && version == null && !needsTags) {
            apply.setEnabled(false);
            hintsIcon.setVisible(false);
            hints.setText(I18n.t("standard.isCurrent"));
            return;
        }
        apply.setEnabled(false);
        hintsIcon.setVisible(false);
        hints.setText(I18n.t("standard.calculating"));
        worker = new SwingWorker<>() {
            @Override
            protected Hints doInBackground() throws Exception {
                try (var copy = org.apache.pdfbox.Loader.loadPDF(pdf)) {
                    PdfStandard.Impact impact = PdfStandard.impact(copy, target);
                    try {
                        return new Hints(impact, PdfStandard.convertTo(copy, target, version), null);
                    } catch (Exception e) {
                        return new Hints(impact, Map.of(), Errors.reason(e));
                    }
                }
            }

            @Override
            protected void done() {
                if (isCancelled())
                    return;
                try {
                    show(get());
                } catch (Exception e) {
                    Log.error("PDF standard preview failed: %s", e.getMessage());
                    hints.setText(I18n.t("standard.previewFailed", Errors.reason(e)));
                    apply.setEnabled(true);
                }
            }
        };
        worker.execute();
    }

    private void show(Hints result) {
        StringBuilder html = new StringBuilder("<html>");
        if (result.error() != null)
            html.append(I18n.t("standard.notPossible")).append(UI.escapeHtml(result.error())).append("<br>");
        if (!result.impact().lost().isEmpty()) {
            html.append(I18n.t("standard.lost"));
            result.impact().lost().forEach(s -> html.append("&bull; ").append(UI.escapeHtml(s)).append("<br>"));
        }
        if (!result.impact().notRepaired().isEmpty()) {
            html.append(I18n.t("standard.notRepaired"));
            result.impact().notRepaired().forEach(s -> html.append("&bull; ").append(UI.escapeHtml(s)).append("<br>"));
        }
        result.impact().info().forEach(s -> html.append("<i>").append(UI.escapeHtml(s)).append("</i><br>"));
        if (result.error() == null) {
            if (result.changes().isEmpty()) {
                html.append(I18n.t("standard.noFurther"));
            } else {
                html.append(I18n.t("standard.willChange"));
                result.changes().forEach((what, times) -> html.append("&bull; ").append(UI.escapeHtml(what))
                        .append(times > 1 ? " (" + times + "x)" : "").append("<br>"));
            }
        }
        html.append("</html>");
        hints.setText(html.toString());
        // The warning is shown by an icon and bold headings: the colors of the look and feel are not readable
        // on every background.
        boolean warn = result.error() != null || !result.impact().lost().isEmpty()
                || !result.impact().notRepaired().isEmpty();
        hintsIcon.setIcon(warn ? UIManager.getIcon(result.error() != null ? "OptionPane.errorIcon" : "OptionPane.warningIcon")
                : null);
        // Without an icon no gap before the text.
        hintsIcon.setVisible(warn);
        apply.setEnabled(result.error() == null);
    }
}
