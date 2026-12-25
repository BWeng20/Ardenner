package com.bw.ardenner.ui.template;

import com.bw.ardenner.I18n;
import com.bw.ardenner.template.model.PageFormat;
import com.bw.ardenner.template.model.PageSize;

import javax.swing.DefaultListCellRenderer;
import javax.swing.JComboBox;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import java.awt.Component;
import java.awt.FlowLayout;
import java.text.NumberFormat;

/**
 * The choice of a paper format and its orientation.
 */
public final class PaperPanel extends JPanel {

    private final JComboBox<Object> format = new JComboBox<>();
    private final JComboBox<Boolean> landscape = new JComboBox<>(new Boolean[]{false, true});

    /**
     * @param none The text of the first choice for no format, null if there must be one.
     */
    public PaperPanel(String none) {
        super(new FlowLayout(FlowLayout.LEADING, 6, 0));
        if (none != null)
            format.addItem(none);
        for (PageFormat f : PageFormat.values())
            format.addItem(f);
        format.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected,
                                                          boolean cellHasFocus) {
                NumberFormat mm = NumberFormat.getNumberInstance(I18n.getLocale());
                String text = value instanceof PageFormat f ? I18n.t("wizard.template.format", f.title,
                        mm.format(f.width), mm.format(f.height)) : String.valueOf(value);
                return super.getListCellRendererComponent(list, text, index, isSelected, cellHasFocus);
            }
        });
        landscape.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected,
                                                          boolean cellHasFocus) {
                return super.getListCellRendererComponent(list, orientation(Boolean.TRUE.equals(value)), index,
                        isSelected, cellHasFocus);
            }
        });
        format.addActionListener(e -> enableLandscape());
        add(format);
        add(landscape);
    }

    /**
     * The orientation only goes with a format.
     */
    private void enableLandscape() {
        landscape.setEnabled(isEnabled() && format.getSelectedItem() instanceof PageFormat);
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        format.setEnabled(enabled);
        enableLandscape();
    }

    private static String orientation(boolean landscape) {
        return I18n.t(landscape ? "wizard.template.landscape" : "wizard.template.portrait");
    }

    /**
     * A readable name, e.g. "A5, Querformat".
     */
    static String name(PageSize size) {
        return size.format().title + ", " + orientation(size.landscape());
    }

    /**
     * Asks if a new paper is for the following pages, too. Only for following pages that have a paper of their own.
     *
     * @param current The current paper of the following pages, null for the size of their template.
     * @return Null if the user doesn't want to change the paper at all.
     */
    public static Boolean askNext(Component parent, PageSize current) {
        int answer = JOptionPane.showConfirmDialog(parent, I18n.t("layoutEditor.paper.next.question",
                        current != null ? name(current) : I18n.t("layoutEditor.paper.template")),
                I18n.t("layoutEditor.paper"), JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
        return answer == JOptionPane.YES_OPTION ? Boolean.TRUE : answer == JOptionPane.NO_OPTION ? Boolean.FALSE : null;
    }

    /**
     * @param onChange Called when the user has chosen something, or {@link #setPaper} has changed it.
     */
    public void setOnChange(Runnable onChange) {
        format.addActionListener(e -> onChange.run());
        landscape.addActionListener(e -> onChange.run());
    }

    /**
     * @param paper Null to select the choice for no format.
     */
    public void setPaper(PageSize paper) {
        format.setSelectedItem(paper == null ? format.getItemAt(0) : paper.format());
        if (paper != null)
            landscape.setSelectedItem(paper.landscape());
        enableLandscape();
    }

    /**
     * @return The chosen size, null for no format.
     */
    public PageSize getPaper() {
        return format.getSelectedItem() instanceof PageFormat f
                ? new PageSize(f, Boolean.TRUE.equals(landscape.getSelectedItem())) : null;
    }
}
