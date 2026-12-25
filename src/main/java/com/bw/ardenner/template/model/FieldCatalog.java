package com.bw.ardenner.template.model;

import com.bw.ardenner.DocumentTypes;
import com.bw.ardenner.I18n;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The fields of a kind of document, in groups: the members of its model that have a {@link TemplateField}. Example:
 * <pre>
 * public class LetterModel {
 *     &#64;TemplateField(order = 10)
 *     public LocalDate date;
 *     &#64;TemplateField(order = 100)
 *     public PrintedParty recipient;
 * }
 * </pre>
 * gives the fields "date", "recipient.name", "recipient.street" and so on. The fields of the model itself are in the
 * group of the kind of document (or the group of their annotation), the fields of an object in a group of its own,
 * named after the member, and the editor shows the name of the group in front of their names. Every kind has the field
 * "page", the page number made by the engine.<br>
 * The labels that are printed are the messages {@code print.<document>.label.<id>}, else {@code print.label.<id>},
 * else for a field of an object {@code print.label.<name of the field>} (e.g. {@code print.label.street}); the name
 * of a group is {@code layoutEditor.group.<group>}.
 */
public final class FieldCatalog {

    /**
     * A group of fields in the menus of the editor.
     *
     * @param prefix True if the names of its fields start with the name of the group.
     */
    public record Group(String id, boolean prefix, List<String> fields) {
    }

    /**
     * The id of the field of the page number.
     */
    public static final String PAGE = "page";

    /**
     * The group of the fields a layout defines itself, see {@link DataField}.
     */
    public static final String DATA = "data";

    private static final Map<String, Class<?>> MODELS = new HashMap<>();
    private static final Map<String, FieldCatalog> LOADED = new HashMap<>();

    /**
     * The id of the kind of document.
     */
    public final String document;
    /**
     * The class of the model of the kind.
     */
    public final Class<?> model;
    private final Map<String, FieldDef> fields = new LinkedHashMap<>();
    /**
     * How the value of a field is read: the members from the model to the value.
     */
    private final Map<String, List<Member>> paths = new LinkedHashMap<>();
    private final List<Group> groups = new ArrayList<>();

    private FieldCatalog(String document, Class<?> model) {
        this.document = document;
        this.model = model;
    }

    /**
     * Makes a kind of document known, see {@link com.bw.ardenner.template.DocumentType}.
     *
     * @param model The class of its model.
     */
    public static synchronized void register(String document, Class<?> model) {
        Class<?> known = MODELS.putIfAbsent(document, model);
        if (known != null && known != model)
            throw new IllegalArgumentException("Two models of the document \"" + document + "\"");
    }

    /**
     * The fields of a kind of document.
     *
     * @throws IllegalArgumentException If there is no such kind, or its model has an error: an error of the program.
     */
    public static FieldCatalog of(String document) {
        // Outside of the lock: the kinds register themselves while they are loaded.
        DocumentTypes.load();
        synchronized (FieldCatalog.class) {
            FieldCatalog c = LOADED.get(document);
            if (c == null) {
                Class<?> model = MODELS.get(document);
                if (model == null)
                    throw new IllegalArgumentException("No fields of the document \"" + document + "\"");
                c = read(document, model);
                LOADED.put(document, c);
            }
            return c;
        }
    }

    /**
     * True if there is a kind of document of this id.
     */
    public static boolean exists(String document) {
        DocumentTypes.load();
        synchronized (FieldCatalog.class) {
            return document != null && MODELS.containsKey(document);
        }
    }

    /**
     * The fields of the kind and the data fields of a layout, in a group of their own at the end. Their values are not
     * read from the model, a mail merge puts them into the content.
     */
    public FieldCatalog withData(List<DataField> data) {
        FieldCatalog c = new FieldCatalog(document, model);
        c.fields.putAll(fields);
        c.paths.putAll(paths);
        c.groups.addAll(groups);
        List<String> ids = new ArrayList<>();
        for (DataField d : data) {
            boolean text = d.format() == FieldDef.Format.TEXT;
            FieldDef def = new FieldDef(d.id(), text ? FieldDef.Kind.BLOCK : FieldDef.Kind.LINE,
                    FieldDef.Placement.ANY, false, true, d.format(), null, false, true, false, FieldDef.Style.NONE,
                    DATA);
            if (c.fields.putIfAbsent(def.id, def) == null)
                ids.add(def.id);
        }
        c.groups.add(new Group(DATA, true, List.copyOf(ids)));
        return c;
    }

    // ---------------------------------------------------------------------------------------------- reading

    private static FieldCatalog read(String document, Class<?> model) {
        FieldCatalog c = new FieldCatalog(document, model);
        Map<String, List<String>> groups = new LinkedHashMap<>();
        Set<String> prefixed = new HashSet<>();
        c.add(model, "", List.of(), null, groups, prefixed, new HashSet<>());
        c.fields.put(PAGE, new FieldDef(PAGE, FieldDef.Kind.PAGE, FieldDef.Placement.FIXED_ONLY, false, false,
                FieldDef.Format.TEXT, null, false, false, false, FieldDef.Style.NONE, document));
        groups.computeIfAbsent(document, g -> new ArrayList<>()).add(PAGE);
        groups.forEach((id, ids) -> c.groups.add(new Group(id, prefixed.contains(id), List.copyOf(ids))));
        for (FieldDef f : c.fields.values())
            if (f.keepWithPrevious != null && !f.keepWithPrevious.equals("*") && !c.fields.containsKey(f.keepWithPrevious))
                throw new IllegalArgumentException(document + ": " + f.id + " keeps with the unknown field "
                        + f.keepWithPrevious);
        return c;
    }

    /**
     * Adds the fields of a class of the model.
     *
     * @param prefix The ids of the objects it is in, each with a dot.
     * @param path   The members to an object of the class.
     * @param group  The group of the object, null for the model itself.
     * @param inside The classes it is in, to find a model that contains itself.
     */
    private void add(Class<?> type, String prefix, List<Member> path, String group, Map<String, List<String>> groups,
                     Set<String> prefixed, Set<Class<?>> inside) {
        if (!inside.add(type))
            throw new IllegalArgumentException(document + ": " + type.getName() + " contains itself");
        for (Member m : members(type)) {
            TemplateField a = annotation(m);
            String name = a.name().isEmpty() ? name(m) : a.name();
            Class<?> valueType = m instanceof Field f ? f.getType() : ((Method) m).getReturnType();
            List<Member> p = new ArrayList<>(path);
            p.add(m);
            if (isModel(valueType)) {
                String objectGroup = group == null ? name : group;
                prefixed.add(objectGroup);
                add(valueType, prefix + name + ".", p, objectGroup, groups, prefixed, inside);
                continue;
            }
            String id = prefix + name;
            String g = group != null ? group : a.group().isEmpty() ? document : a.group();
            boolean text = a.kind() == FieldDef.Kind.LINE || a.kind() == FieldDef.Kind.BLOCK;
            String keep = a.keepWithPrevious().isEmpty() ? null : a.keepWithPrevious();
            FieldDef def = new FieldDef(id, a.kind(), a.placement(), a.label(), text && a.inTexts(),
                    format(a, valueType), keep, a.keepFollowing(), a.shortName(), a.joinable(), a.style(), g);
            if (id.equals(PAGE) || fields.put(id, def) != null)
                throw new IllegalArgumentException(document + ": field " + id + " twice");
            paths.put(id, List.copyOf(p));
            groups.computeIfAbsent(g, x -> new ArrayList<>()).add(id);
        }
        inside.remove(type);
    }

    /**
     * The members of a class with a {@link TemplateField}, in their order.
     */
    private List<Member> members(Class<?> type) {
        List<Member> members = new ArrayList<>();
        for (Field f : type.getFields())
            if (f.isAnnotationPresent(TemplateField.class) && !Modifier.isStatic(f.getModifiers()))
                members.add(f);
        for (Method m : type.getMethods()) {
            if (annotation(m) == null || Modifier.isStatic(m.getModifiers()))
                continue;
            Class<?>[] parameters = m.getParameterTypes();
            if (parameters.length > 1 || (parameters.length == 1 && parameters[0] != Locale.class)
                    || m.getReturnType() == void.class)
                throw new IllegalArgumentException(document + ": " + type.getName() + "." + m.getName()
                        + ": a field needs a method without parameters or with a Locale, that returns a value");
            members.add(m);
        }
        members.sort(Comparator.comparingInt((Member m) -> annotation(m).order()).thenComparing(m -> {
            TemplateField a = annotation(m);
            return a.name().isEmpty() ? name(m) : a.name();
        }));
        return members;
    }

    /**
     * True if a class has fields.
     */
    private static boolean isModel(Class<?> type) {
        for (Field f : type.getFields())
            if (f.isAnnotationPresent(TemplateField.class))
                return true;
        for (Method m : type.getMethods())
            if (annotation(m) != null)
                return true;
        return false;
    }

    /**
     * The annotation of a member, also of a method it overrides.
     */
    private static TemplateField annotation(Member m) {
        if (m instanceof Field f)
            return f.getAnnotation(TemplateField.class);
        Method method = (Method) m;
        for (Class<?> c = method.getDeclaringClass(); c != null; c = c.getSuperclass()) {
            try {
                TemplateField a = c.getMethod(method.getName(), method.getParameterTypes())
                        .getAnnotation(TemplateField.class);
                if (a != null)
                    return a;
            } catch (NoSuchMethodException e) {
                return null;
            }
        }
        return null;
    }

    /**
     * The name of a member: of a method without "get" or "is".
     */
    private static String name(Member m) {
        String name = m.getName();
        if (m instanceof Method) {
            for (String start : new String[]{"get", "is"})
                if (name.length() > start.length() && name.startsWith(start)
                        && Character.isUpperCase(name.charAt(start.length())))
                    return Character.toLowerCase(name.charAt(start.length())) + name.substring(start.length() + 1);
        }
        return name;
    }

    private static FieldDef.Format format(TemplateField a, Class<?> type) {
        if (a.format() != FieldDef.Format.TEXT)
            return a.format();
        if (type == java.time.LocalDate.class)
            return FieldDef.Format.DATE;
        if (type == Amount.class)
            return FieldDef.Format.AMOUNT;
        if (type == DatePeriod.class)
            return FieldDef.Format.PERIOD;
        if (type.isEnum())
            return FieldDef.Format.CHOICE;
        return FieldDef.Format.TEXT;
    }

    // ---------------------------------------------------------------------------------------------- values

    /**
     * The values of the fields of a model, by id, as the model has them. Fields without a value (null) are left out,
     * also those of an object that is null.
     *
     * @param language The printed language, for the methods that need it.
     * @throws IllegalArgumentException If the model is not one of this kind.
     */
    public Map<String, Object> values(Object model, Locale language) {
        if (!this.model.isInstance(model))
            throw new IllegalArgumentException(model + " is no model of the document \"" + document + "\"");
        Map<String, Object> values = new LinkedHashMap<>();
        for (Map.Entry<String, List<Member>> e : paths.entrySet()) {
            Object value = model;
            for (Member m : e.getValue()) {
                value = read(m, value, language);
                if (value == null)
                    break;
            }
            if (value != null)
                values.put(e.getKey(), value);
        }
        return values;
    }

    private static Object read(Member m, Object o, Locale language) {
        try {
            if (m instanceof Field f)
                return f.get(o);
            Method method = (Method) m;
            return method.getParameterCount() == 0 ? method.invoke(o) : method.invoke(o, language);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(m + ": " + e.getMessage(), e);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof RuntimeException r)
                throw r;
            throw new IllegalStateException(m + ": " + e.getCause(), e.getCause());
        }
    }

    // ---------------------------------------------------------------------------------------------- access

    /**
     * The field of an id.
     *
     * @return The field, null if the document has none of that id.
     */
    public FieldDef field(String id) {
        return id == null ? null : fields.get(id);
    }

    /**
     * All fields, in the order of the groups.
     */
    public List<FieldDef> fields() {
        List<FieldDef> all = new ArrayList<>();
        for (Group g : groups)
            for (String id : g.fields())
                all.add(fields.get(id));
        return all;
    }

    public List<Group> groups() {
        return Collections.unmodifiableList(groups);
    }

    /**
     * The fields that can be used in texts, with their format, see {@code TextTemplate}.
     */
    public Map<String, FieldDef.Format> textFields() {
        Map<String, FieldDef.Format> m = new LinkedHashMap<>();
        for (FieldDef f : fields())
            if (f.inTexts)
                m.put(f.id, f.format);
        return m;
    }

    /**
     * The label that is printed in front of a value.
     *
     * @return The text, {@code [print.label.<id>]} if there is none.
     */
    public String label(String id, Locale language) {
        FieldDef data = field(id);
        if (data != null && DATA.equals(data.group))
            return id.substring(DATA.length() + 1);
        String own = I18n.t(language, "print." + document + ".label." + id);
        if (!own.startsWith("["))
            return own;
        String label = I18n.t(language, "print.label." + id);
        int dot = id.lastIndexOf('.');
        if (!label.startsWith("[") || dot < 0)
            return label;
        String general = I18n.t(language, "print.label." + id.substring(dot + 1));
        return general.startsWith("[") ? label : general;
    }

    /**
     * A readable name of a field in the language of the program, e.g. "Verkäufer: Straße". The id if it has no label.
     */
    public String name(String id) {
        String label = label(id, I18n.getLocale());
        if (label.startsWith("["))
            return id;
        FieldDef f = field(id);
        // A label of this field alone says itself whose it is.
        boolean own = id.indexOf('.') > 0 && !I18n.t("print.label." + id).startsWith("[");
        if (f == null || f.shortName || own)
            return label;
        for (Group g : groups)
            if (g.id().equals(f.group) && g.prefix())
                return I18n.t("layoutEditor.group." + g.id()) + ": " + label;
        return label;
    }
}
