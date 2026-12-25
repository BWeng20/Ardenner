package com.bw.ardenner.ui;

import com.bw.ardenner.I18n;
import com.bw.ardenner.model.MergeOptions;

import javax.swing.Box;
import javax.swing.ButtonGroup;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;

public class MergeOptionPanel extends JPanel {

    private final JRadioButton append = new JRadioButton(I18n.t("merge.append"));
    private final JRadioButton mix = new JRadioButton(I18n.t("merge.mix"));
    private final JSpinner mixerStart = new NumberSpinner(2, 1, 100, 1);
    private final JSpinner mixerGapSize = new NumberSpinner(1, 1, 20, 1);
    private final JSpinner mixerSegSize = new NumberSpinner(1, 1, 20, 1);

    private final JLabel mergeIconLabel = new JLabel();
    private MergeOptionIcon mergeIcon;
    private int originalPageCount;

    public MergeOptionPanel() {
        super(new GridBagLayout());

        ButtonGroup options = new ButtonGroup();
        options.add(append);
        options.add(mix);

        append.setSelected(true);

        append.addActionListener(e -> updateIcon());
        mix.addActionListener(e -> updateIcon());

        mixerStart.getModel().addChangeListener(e -> updateIcon());
        mixerGapSize.getModel().addChangeListener(e -> updateIcon());
        mixerSegSize.getModel().addChangeListener(e -> updateIcon());

        GridBagConstraints gc = new GridBagConstraints();
        gc.insets = new Insets(5, 5, 0, 0);
        gc.anchor = GridBagConstraints.NORTHWEST;
        gc.weightx = 1;
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.gridx = 0;
        gc.gridy = 0;
        gc.gridwidth = 2;
        add(append, gc);
        gc.gridy++;
        add(mix, gc);

        gc.gridy++;
        gc.gridx = 0;
        gc.gridwidth = 1;
        gc.weightx = 0;

        JLabel mixerStartLabel = new JLabel(I18n.t("merge.insertBefore"));
        mixerStartLabel.setLabelFor(mixerStart);
        add(mixerStartLabel, gc);

        gc.weightx = 1;
        gc.gridx = 1;
        add(mixerStart, gc);

        gc.gridy++;

        gc.weightx = 0;
        gc.gridx = 0;
        JLabel mixerSegLabel = new JLabel(I18n.t("merge.segmentPages"));
        mixerSegLabel.setLabelFor(mixerSegSize);
        add(mixerSegLabel, gc);

        gc.weightx = 1;
        gc.gridx = 1;
        add(mixerSegSize, gc);

        gc.gridy++;

        gc.weightx = 0;
        gc.gridx = 0;
        JLabel mixerGapLabel = new JLabel(I18n.t("merge.gapPages"));
        mixerGapLabel.setLabelFor(mixerGapSize);
        add(mixerGapLabel, gc);

        gc.weightx = 1;
        gc.gridx = 1;
        add(mixerGapSize, gc);

        gc.gridy++;
        gc.gridx = 0;
        gc.gridwidth = 2;
        mergeIconLabel.setHorizontalAlignment(JLabel.LEFT);
        mergeIconLabel.setIcon(mergeIcon);
        mergeIconLabel.setToolTipText(I18n.t("merge.iconTip"));
        add(mergeIconLabel, gc);

        gc.weightx = 0;
        gc.weighty = 1;
        gc.gridy++;
        gc.gridx = 0;
        add(Box.createGlue(), gc);
    }

    protected void updateIcon() {
        boolean enableMixer = mix.isSelected();
        if (mixerStart.isEnabled() != enableMixer) {
            mixerStart.setEnabled(enableMixer);
            mixerGapSize.setEnabled(enableMixer);
            mixerSegSize.setEnabled(enableMixer);
        }
        mergeIcon.setMergeOptions(getMergeOptions());
        mergeIconLabel.repaint();

    }

    public void setOriginalPageCount(int numberOfPages) {
        this.originalPageCount = numberOfPages;
        ((SpinnerNumberModel) mixerStart.getModel()).setMaximum(numberOfPages + 1);
        ((SpinnerNumberModel) mixerGapSize.getModel()).setMaximum(numberOfPages);
        mergeIcon.setMergeOptions(getMergeOptions());
    }

    public MergeOptions getMergeOptions() {
        MergeOptions mergeOptions = new MergeOptions();
        if (append.isSelected()) {
            mergeOptions.startPageNb = originalPageCount + 1;
            mergeOptions.segmentLength = -1;
            mergeOptions.gapLength = -1;
        } else {
            mergeOptions.startPageNb = ((Number) mixerStart.getValue()).intValue();
            mergeOptions.segmentLength = ((Number) mixerSegSize.getValue()).intValue();
            mergeOptions.gapLength = ((Number) mixerGapSize.getValue()).intValue();
        }
        return mergeOptions;
    }

    public void install(JFileChooser chooser) {
        chooser.setAccessory(this);
    }

    public void uninstall(JFileChooser chooser) {
        chooser.setAccessory(null);
    }

    @Override
    public void updateUI() {
        super.updateUI();
        mergeIcon = new MergeOptionIcon(this);
        if (mergeIconLabel != null)
            mergeIconLabel.setIcon(mergeIcon);
    }

}
