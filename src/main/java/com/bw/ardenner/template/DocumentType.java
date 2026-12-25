package com.bw.ardenner.template;

import com.bw.ardenner.I18n;
import com.bw.ardenner.template.model.FieldCatalog;
import com.bw.ardenner.template.model.Layout;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * A kind of document that is printed with a template. The template engine knows nothing of the kinds, a kind is
 * registered in {@link com.bw.ardenner.DocumentTypes}. Its fields are the members of its model, see {@link FieldCatalog}.
 * What else a kind has is read from its resources in {@code /documents/<id>/}:
 * <ul>
 * <li>{@code settings.json}: the layouts to start with and the generated template for a page without letterhead, e.g.
 * <pre>
 * {"sampleItems": true,
 *  "blankLayout": "blank.json",
 *  "layouts": [
 *    {"id": "A", "form": "A", "file": "din5008-a.json"},
 *    {"id": "B", "form": "B", "file": "din5008-b.json"},
 *    {"id": "modern", "file": "modern.json"}]}
 * </pre>
 * Left out are: {@code blankFileName} "blank-&lt;id&gt;.pdf", {@code recentKey} "recent-&lt;id&gt;-template-",
 * {@code sampleItems} false. The name of a layout in the menu is the message {@code layoutEditor.reset.<id>}; "form"
 * is the form of DIN 5008, if it is one. A kind with forms has a layout of each form, a kind without (e.g. the general
 * one) starts a letterhead with its first layout.</li>
 * <li>The layouts: files as in a template, see {@link Layout#toJson()}.</li>
 * </ul>
 * A subclass only adds what can't be configured: a sample to fill the editor's page with, and its own checks.<br>
 * The texts of a kind are messages with its id at the end, e.g. {@code layoutEditor.title.<id>}, see
 * {@link #text}.
 */
public abstract class DocumentType {

    /**
     * A layout the editor offers to start again with.
     *
     * @param name The name in the menu.
     * @param form The form of DIN 5008, null if it is no layout of DIN 5008.
     */
    public record Preset(String id, String name, Layout layout, Layout.Form form) {
    }

    private static final Set<String> SETTINGS = Set.of("blankFileName", "recentKey", "sampleItems", "blankLayout",
            "layouts");
    private static final Set<String> LAYOUT_SETTINGS = Set.of("id", "form", "file");

    /**
     * The id: the value of {@link Layout#document}, and the name of the folder of the resources.
     */
    public final String id;

    private final String blankFileName;
    private final String recentKey;
    private final boolean sampleItems;
    private final byte[] blankLayout;
    /**
     * The layouts by their ids, in the order of the menu.
     */
    private final Map<String, byte[]> layouts = new LinkedHashMap<>();
    private final Map<String, Layout.Form> forms = new LinkedHashMap<>();

    /**
     * Reads the settings of the kind.
     *
     * @param model The class of the model: its fields, see {@link FieldCatalog}.
     * @throws IllegalArgumentException If they are missing or wrong: an error of the program.
     */
    protected DocumentType(String id, Class<?> model) {
        this.id = id;
        // Before the layouts are read: they need the fields.
        FieldCatalog.register(id, model);
        JsonNode settings;
        try {
            settings = new ObjectMapper().readTree(resource("settings.json"));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        known(settings, SETTINGS, "settings");
        blankFileName = settings.path("blankFileName").asText("blank-" + id + ".pdf");
        recentKey = settings.path("recentKey").asText("recent-" + id + "-template-");
        sampleItems = settings.path("sampleItems").asBoolean(false);
        blankLayout = layoutFile(settings.path("blankLayout").asText());
        for (JsonNode l : settings.path("layouts")) {
            known(l, LAYOUT_SETTINGS, "layout");
            String layoutId = l.path("id").asText();
            if (layoutId.isEmpty() || layouts.put(layoutId, layoutFile(l.path("file").asText())) != null)
                throw new IllegalArgumentException(id + ": layout without id or twice: " + l);
            if (l.has("form"))
                forms.put(layoutId, Layout.Form.valueOf(l.path("form").asText()));
        }
        for (Layout.Form form : Layout.Form.values())
            if (!forms.isEmpty() && !forms.containsValue(form))
                throw new IllegalArgumentException(id + ": no layout of form " + form);
    }

    private byte[] resource(String name) {
        try (InputStream in = DocumentType.class.getResourceAsStream("/documents/" + id + "/" + name)) {
            if (in == null)
                throw new IllegalArgumentException("No resource " + name + " of the document " + id);
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Reads a layout file, and checks that it can be used.
     */
    private byte[] layoutFile(String name) {
        byte[] json = resource(name);
        if (!id.equals(read(json, name).document))
            throw new IllegalArgumentException(id + ": " + name + " is a layout of another kind of document");
        return json;
    }

    private Layout read(byte[] json, String name) {
        try {
            return Layout.fromJson(json);
        } catch (Layout.LayoutException e) {
            throw new IllegalArgumentException(id + ": " + name + ": " + e.getMessage(), e);
        }
    }

    private void known(JsonNode node, Set<String> names, String where) {
        for (Iterator<String> i = node.fieldNames(); i.hasNext(); ) {
            String name = i.next();
            if (!names.contains(name))
                throw new IllegalArgumentException(id + ": unknown attribute " + name + " of " + where);
        }
    }

    /**
     * The fields of the kind.
     */
    public FieldCatalog fields() {
        return FieldCatalog.of(id);
    }

    /**
     * A text of the kind: the message {@code <key>.<id>}.
     */
    public String text(String key, Object... args) {
        return I18n.t(key + "." + id, args);
    }

    /**
     * A new layout of the kind on a letterhead after DIN 5008, for A4. A kind without forms gives its first layout.
     */
    public final Layout layout(Layout.Form form) {
        for (Map.Entry<String, Layout.Form> e : forms.entrySet())
            if (e.getValue() == form)
                return layout(e.getKey());
        return layout(layouts.keySet().iterator().next());
    }

    /**
     * A new layout of the settings.
     *
     * @param layoutId The id of the layout in the settings, e.g. "modern".
     * @throws IllegalArgumentException If there is none.
     */
    public final Layout layout(String layoutId) {
        byte[] json = layouts.get(layoutId);
        if (json == null)
            throw new IllegalArgumentException(id + ": no layout " + layoutId);
        return read(json, layoutId);
    }

    /**
     * The layouts the editor offers to start again with, in the order of the settings.
     */
    public final List<Preset> presets() {
        List<Preset> presets = new ArrayList<>();
        for (String layoutId : layouts.keySet())
            presets.add(new Preset(layoutId, I18n.t("layoutEditor.reset." + layoutId), layout(layoutId),
                    forms.get(layoutId)));
        return presets;
    }

    /**
     * The layout of the generated template for a page without letterhead, for A4: a layout of DIN 5008 with what is
     * otherwise printed on the letterhead. See {@link BlankTemplate}.
     */
    public final Layout blankLayout() {
        return read(blankLayout, "blankLayout");
    }

    /**
     * The file name of the generated template for a page without letterhead.
     */
    public final String blankFileName() {
        return blankFileName;
    }

    /**
     * Made-up content, to show a layout in the editor.
     *
     * @param following True if it should need a following page.
     * @param items     How many rows a table should have, if the kind has tables (see {@link #hasSampleItems}).
     */
    public abstract DocumentContent sample(boolean following, int items, Locale language);

    /**
     * True if the number of rows of the sample can be chosen.
     */
    public final boolean hasSampleItems() {
        return sampleItems;
    }

    /**
     * Checks a template: the checks of {@link TemplateCheck}, and those of the kind.
     *
     * @param letterhead The pages of the template.
     */
    public final List<Problem> check(byte[] letterhead, Layout layout) {
        List<Problem> problems = TemplateCheck.check(letterhead, layout);
        check(layout, problems);
        return problems;
    }

    /**
     * The checks of the layout that only this kind has.
     */
    protected void check(Layout layout, List<Problem> problems) {
    }

    /**
     * The start of the keys of the templates of this kind that were used last, see
     * {@link com.bw.ardenner.Preferences#getRecentTemplates}.
     */
    public final String recentKey() {
        return recentKey;
    }

    @Override
    public String toString() {
        return id;
    }
}
