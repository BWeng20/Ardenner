package com.bw.ardenner.ui.template;

import com.bw.ardenner.I18n;
import com.bw.ardenner.template.TextTemplate;
import com.bw.ardenner.template.model.FieldCatalog;
import com.bw.ardenner.template.model.FieldDef;

import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.text.JTextComponent;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The menu that inserts fields of a document into a text, see {@link TextTemplate}. The fields and their groups are
 * those of the {@link FieldCatalog} of the document.
 */
public final class FieldMenu {

    private static final List<String> DATE_FORMATS = List.of("dd.MM.yyyy", "d. MMMM yyyy", "MMMM yyyy", "MM/yyyy",
            "yyyy");

    private FieldMenu() {
    }

    /**
     * Creates the menu with all fields that can be used in texts.
     *
     * @param text The chosen field replaces its selection.
     */
    public static JPopupMenu create(JTextComponent text, FieldCatalog catalog) {
        return create(text, catalog.textFields().keySet(), catalog);
    }

    /**
     * Creates the menu with some of the fields.
     *
     * @param text   The chosen field replaces its selection.
     * @param fields The ids of the fields that can be used.
     */
    public static JPopupMenu create(JTextComponent text, Collection<String> fields, FieldCatalog catalog) {
        JPopupMenu menu = new JPopupMenu();
        for (FieldCatalog.Group group : catalog.groups()) {
            JMenu sub = new JMenu(I18n.t("layoutEditor.group." + group.id()));
            for (String id : group.fields())
                if (fields.contains(id) && catalog.field(id).inTexts)
                    sub.add(item(text, catalog.field(id), catalog));
            if (sub.getItemCount() > 0)
                menu.add(sub);
        }
        menu.addSeparator();
        JMenuItem optional = new JMenuItem(I18n.t("template.text.optional"));
        optional.setToolTipText(I18n.t("template.text.optional.tip"));
        optional.addActionListener(e -> {
            String selected = text.getSelectedText();
            text.replaceSelection("[" + (selected == null ? "" : selected) + "]");
            // Go on inside of the brackets.
            text.setCaretPosition(text.getCaretPosition() - 1);
            text.requestFocusInWindow();
        });
        menu.add(optional);
        return menu;
    }

    /**
     * The item of a field; for one that can have a format a menu with examples of them.
     */
    private static JMenuItem item(JTextComponent text, FieldDef field, FieldCatalog catalog) {
        String id = field.id;
        List<String> formats = switch (field.format) {
            case DATE, PERIOD -> DATE_FORMATS;
            case AMOUNT -> TextTemplate.AMOUNT_FORMATS;
            case TEXT, COUNTRY, IBAN, CHOICE -> List.of();
        };
        if (field.format == FieldDef.Format.CHOICE)
            return insert(text, catalog.name(id), "{" + id + ":" + I18n.t("template.text.choices") + "}");
        if (formats.isEmpty())
            return insert(text, catalog.name(id), "{" + id + "}");
        JMenu menu = new JMenu(catalog.name(id));
        menu.add(insert(text, I18n.t("template.text.defaultFormat"), "{" + id + "}"));
        LocalDate start = LocalDate.of(2026, 2, 1);
        LocalDate end = LocalDate.of(2026, 2, 28);
        Map<String, LocalDate> dates = new HashMap<>();
        dates.put(id, end);
        dates.put(id + "Start", start);
        dates.put(id + "End", end);
        Map<String, BigDecimal> amounts = Map.of(id, new BigDecimal("1234.5"));
        for (String format : formats) {
            String inserted = "{" + id + ":" + format + "}";
            menu.add(insert(text, TextTemplate.parse(inserted, Map.of(id, field.format))
                    .fill(Map.of(), dates, amounts, I18n.getLocale()), inserted));
        }
        return menu;
    }

    private static JMenuItem insert(JTextComponent text, String name, String field) {
        JMenuItem item = new JMenuItem(name);
        item.addActionListener(e -> {
            text.replaceSelection(field);
            text.requestFocusInWindow();
        });
        return item;
    }
}
