package com.bw.ardenner.ui.inspector;

import com.bw.ardenner.Errors;
import com.bw.ardenner.I18n;
import com.bw.ardenner.inspector.CosEdit;
import com.bw.ardenner.inspector.CosFormat;
import com.bw.ardenner.inspector.PdfIndex;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSObject;
import org.apache.pdfbox.cos.COSStream;

import javax.swing.DefaultListCellRenderer;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextField;
import java.awt.Component;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.ArrayList;
import java.util.List;

/**
 * The dialog of the PDF Inspector to edit or add an entry of a dictionary or an element of an array: key, type and
 * value. It refuses only what is no value of the chosen type; what a change does is said, not prevented. An array or a
 * dictionary keeps its content unless another type is chosen: its elements and entries are changed one by one.
 */
final class EditDialog {

    private EditDialog() {
    }

    /**
     * Edits an entry.
     *
     * @return The change, null if cancelled or nothing changed.
     */
    static CosEdit.Change edit(Component parent, COSBase container, PdfIndex.Step step, COSBase raw, PdfIndex index) {
        String place = step.key() != null ? "/" + step.key().getName() : "[" + step.index() + "]";
        return show(parent, container, step, raw, -1, index, I18n.t("inspector.change.edit", place));
    }

    /**
     * Adds an entry to a dictionary, or an element to an array.
     *
     * @param at The index in an array, ignored for a dictionary.
     * @return The change, null if cancelled.
     */
    static CosEdit.Change add(Component parent, COSBase container, int at, PdfIndex index) {
        return show(parent, container, null, null, at, index, null);
    }

    private static CosEdit.Change show(Component parent, COSBase container, PdfIndex.Step step, COSBase raw, int at,
                                       PdfIndex index, String name) {
        boolean dictionary = container instanceof COSDictionary;
        JTextField key = new JTextField(step != null && step.key() != null ? step.key().getName() : "", 30);
        // An array or dictionary in the entry itself: the first choice keeps it as it is.
        boolean hasContent = raw instanceof COSArray || raw instanceof COSDictionary;
        int size = raw instanceof COSArray a ? a.size() : raw instanceof COSDictionary d ? d.size() : 0;
        String kind = raw instanceof COSArray ? "array" : "dictionary";
        String keep = hasContent ? I18n.t("inspector.keep." + kind, size) : null;
        JComboBox<Object> type = new JComboBox<>();
        if (keep != null)
            type.addItem(keep);
        for (CosEdit.Type t : CosEdit.Type.values())
            // An empty array needs no other choice for an empty one.
            if (keep == null || size > 0 || t != CosEdit.Type.of(raw))
                type.addItem(t);
        type.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int i, boolean selected,
                                                          boolean focus) {
                super.getListCellRendererComponent(list, value, i, selected, focus);
                if (value instanceof CosEdit.Type t)
                    setText(t.label());
                return this;
            }
        });
        type.setSelectedItem(keep != null ? keep : raw == null ? CosEdit.Type.NAME : CosEdit.Type.of(raw));
        String content = keep == null ? null : content(raw);
        JTextField value = new JTextField(raw == null ? "" : CosEdit.text(raw), 40);
        JLabel contentHint = new JLabel();
        Runnable typeChanged = () -> {
            if (keep != null && type.getSelectedItem() == keep) {
                value.setText(content);
                value.setCaretPosition(0);
                value.setEnabled(false);
                value.setToolTipText(null);
                contentHint.setText(hint(I18n.t("inspector.hint.keep." + kind)));
                return;
            }
            // The content was only shown, it is no value to start with.
            if (value.getText().equals(content))
                value.setText("");
            if (size > 0)
                contentHint.setText(hint("<b>" + I18n.t("inspector.hint.lost." + kind, size) + "</b>"));
            else
                contentHint.setText(hint("&nbsp;"));
            CosEdit.Type t = (CosEdit.Type) type.getSelectedItem();
            value.setEnabled(t != CosEdit.Type.NULL && t != CosEdit.Type.DICTIONARY && t != CosEdit.Type.ARRAY);
            value.setToolTipText(I18n.t("inspector.value.tip." + t.name().toLowerCase(java.util.Locale.ROOT)));
        };
        type.addActionListener(e -> typeChanged.run());
        typeChanged.run();

        JPanel panel = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 3, 3, 3);
        c.anchor = GridBagConstraints.WEST;
        c.fill = GridBagConstraints.HORIZONTAL;
        int y = 0;
        if (dictionary) {
            c.gridx = 0;
            c.gridy = y;
            panel.add(new JLabel(I18n.t("inspector.entries.col.0")), c);
            c.gridx = 1;
            panel.add(key, c);
            y++;
        }
        c.gridx = 0;
        c.gridy = y;
        panel.add(new JLabel(I18n.t("inspector.entries.col.1")), c);
        c.gridx = 1;
        panel.add(type, c);
        y++;
        c.gridx = 0;
        c.gridy = y;
        panel.add(new JLabel(I18n.t("inspector.entries.col.2")), c);
        c.gridx = 1;
        panel.add(value, c);
        y++;
        List<String> hints = new ArrayList<>();
        if (raw instanceof COSObject o && o.getKey() != null)
            hints.add(I18n.t("inspector.hint.reference", CosFormat.ref(o.getKey())));
        if (container instanceof COSStream && step != null && step.key() != null) {
            if (COSName.FILTER.equals(step.key()) || COSName.DECODE_PARMS.equals(step.key()))
                hints.add(I18n.t("inspector.hint.filter"));
            else if (COSName.LENGTH.equals(step.key()))
                hints.add(I18n.t("inspector.hint.length"));
        }
        c.gridx = 0;
        c.gridwidth = 2;
        if (keep != null) {
            c.gridy = y++;
            panel.add(contentHint, c);
        }
        if (!hints.isEmpty()) {
            c.gridy = y;
            panel.add(new JLabel(hint(String.join("<br>", hints))), c);
        }

        String title = name != null ? name : I18n.t("inspector.add");
        while (true) {
            if (JOptionPane.showConfirmDialog(parent, panel, title, JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION)
                return null;
            COSBase newValue;
            try {
                newValue = type.getSelectedItem() instanceof CosEdit.Type t
                        ? CosEdit.parse(t, value.getText(), index) : raw;
            } catch (IllegalArgumentException e) {
                JOptionPane.showMessageDialog(parent, Errors.reason(e), title, JOptionPane.ERROR_MESSAGE);
                continue;
            }
            if (container instanceof COSArray array) {
                if (step != null) {
                    if (newValue.equals(raw))
                        return null;
                    return new CosEdit.Change(name, List.of(new CosEdit.SetElement(array, step.index(), newValue)));
                }
                return new CosEdit.Change(I18n.t("inspector.change.add", "[" + at + "]"),
                        List.of(new CosEdit.Insert(array, at, newValue)));
            }
            COSDictionary dict = (COSDictionary) container;
            String typed = key.getText().strip();
            COSName newKey = COSName.getPDFName(typed.startsWith("/") ? typed.substring(1) : typed);
            COSName oldKey = step == null ? null : step.key();
            if (!newKey.equals(oldKey) && dict.containsKey(newKey)
                    && JOptionPane.showConfirmDialog(parent, I18n.t("inspector.keyExists", newKey.getName()), title,
                    JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION)
                continue;
            List<CosEdit.Op> ops = new ArrayList<>();
            if (oldKey != null && !oldKey.equals(newKey))
                ops.add(new CosEdit.Put(dict, oldKey, null));
            else if (oldKey != null && newValue.equals(raw))
                return null;
            ops.add(new CosEdit.Put(dict, newKey, newValue));
            return new CosEdit.Change(name != null ? name : I18n.t("inspector.change.add", "/" + newKey.getName()),
                    ops);
        }
    }

    private static String hint(String html) {
        return "<html><div style='width:380px'>" + html + "</div></html>";
    }

    /**
     * What is in an array or a dictionary, in short: the first elements or keys.
     */
    private static String content(COSBase raw) {
        if (!(raw instanceof COSDictionary dict))
            return CosFormat.value(raw);
        StringBuilder sb = new StringBuilder("<<");
        for (COSName name : dict.keySet()) {
            if (sb.length() > 60)
                return sb.append(" … >>").toString();
            sb.append(" /").append(name.getName());
        }
        return sb.append(" >>").toString();
    }
}
