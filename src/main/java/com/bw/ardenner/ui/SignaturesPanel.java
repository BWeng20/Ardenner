package com.bw.ardenner.ui;

import com.bw.ardenner.I18n;
import com.bw.ardenner.SignatureCheck;
import com.bw.ardenner.Trust;

import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.beans.PropertyChangeListener;
import java.text.DateFormat;
import java.util.List;

/**
 * The signatures the opened file has, one line each, and a button for their details with the certificate chains. It
 * is not about signing the file: that is the {@link SigningPanel}.
 */
final class SignaturesPanel extends JPanel {

    private final UI ui;
    private final JButton details = new JButton(I18n.t("signatures.details"));
    private SignatureCheck.Result result;

    /**
     * The user changed what is trusted (in this window or another one): the file is checked again.
     */
    private final PropertyChangeListener trustChanged = evt -> SwingUtilities.invokeLater(this::trustChanged);

    SignaturesPanel(UI ui) {
        super(new GridBagLayout());
        this.ui = ui;
        details.addActionListener(e -> {
            if (result != null)
                new SignatureDetailsDialog(SwingUtilities.getWindowAncestor(this), result, ui.keptBy())
                        .setVisible(true);
        });
        setBorder(BoxBorder.create(I18n.t("signatures.title")));
        showNothing();
    }

    // The listener lives only while the panel is displayed, so a closed window is not kept.
    @Override
    public void addNotify() {
        super.addNotify();
        Trust.addListener(trustChanged);
    }

    @Override
    public void removeNotify() {
        Trust.removeListener(trustChanged);
        super.removeNotify();
    }

    private void trustChanged() {
        if (result != null)
            ui.recheckSignatures();
    }

    /**
     * No file is open.
     */
    void showNothing() {
        result = null;
        removeAll();
        addLine(new JLabel(" "), 0, false);
        revalidate();
        repaint();
    }

    /**
     * The check runs.
     *
     * @param text What it does, e.g. that it loads the EU Trusted Lists.
     */
    void showChecking(String text) {
        removeAll();
        addLine(new JLabel(text), 0, false);
        revalidate();
        repaint();
    }

    /**
     * The check failed.
     */
    void showError(String error) {
        result = null;
        removeAll();
        addLine(new JLabel(I18n.t("signatures.failed", error), UI.getIcon("svg/status-error"), JLabel.LEADING), 0,
                false);
        revalidate();
        repaint();
    }

    /**
     * Shows the result of a check: one line per signature, and one if the file was extended after the last one.
     */
    void showResult(SignatureCheck.Result result) {
        this.result = result;
        removeAll();
        List<SignatureCheck.Signature> signatures = result.signatures();
        if (signatures.isEmpty()) {
            addLine(new JLabel(I18n.t("signatures.none")), 0, false);
        } else {
            String tip = I18n.t("signatures.tip", SignatureDetailsDialog.trustedIn(result));
            DateFormat format = DateFormat.getDateInstance(DateFormat.MEDIUM, I18n.getLocale());
            int row = 0;
            for (SignatureCheck.Signature s : signatures) {
                String signer = s.signer() == null ? I18n.t("signatures.unknownSigner") : s.signer();
                String state = I18n.t("signatures.state." + s.state().name());
                // E.g. "qualified electronic signature": only if the EU Trusted Lists were used.
                if (s.qualification() != null && s.state() == SignatureCheck.State.TRUSTED)
                    state += " · " + SignatureDetailsDialog.qualification(s.qualification(), true);
                String text = s.time() == null
                        ? I18n.t("signatures.line", signer, state)
                        : I18n.t("signatures.lineDate", signer, format.format(s.time().getTime()), state);
                JLabel line = new JLabel(text, UI.getIcon(SignatureDetailsDialog.stateIcon(s.state())), JLabel.LEADING);
                line.setToolTipText(tip);
                addLine(line, row, row == 0);
                row++;
            }
            if (result.extended()) {
                JLabel line = new JLabel(I18n.t("signatures.extended"), UI.getIcon("svg/status-error"),
                        JLabel.LEADING);
                line.setToolTipText(I18n.t("signatures.extended.tip"));
                addLine(line, row++, false);
            }
            if (result.eu() != null && !result.eu().available()) {
                JLabel line = new JLabel(I18n.t("signatures.euMissing.short"), UI.getIcon("svg/status-warning"),
                        JLabel.LEADING);
                line.setToolTipText(I18n.t("signatures.euMissing"));
                addLine(line, row, false);
            }
        }
        revalidate();
        repaint();
    }

    private void addLine(JLabel line, int row, boolean withButton) {
        GridBagConstraints gc = new GridBagConstraints();
        gc.gridx = 0;
        gc.gridy = row;
        gc.weightx = 1;
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.anchor = GridBagConstraints.WEST;
        gc.insets = new Insets(0, 5, 5, 5);
        add(line, gc);
        if (withButton) {
            gc.gridx = 1;
            gc.weightx = 0;
            gc.fill = GridBagConstraints.NONE;
            gc.anchor = GridBagConstraints.NORTHEAST;
            add(details, gc);
        }
    }
}
