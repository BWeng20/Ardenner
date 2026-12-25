package com.bw.ardenner.mailmerge;

import com.bw.ardenner.Log;
import com.bw.ardenner.Preferences;
import com.bw.ardenner.SafeFile;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;

/**
 * What the mail merge remembers of a template: the column of each field (by the name of the column) and the typed
 * inputs, e.g. a year, for the next mail merge with it, in the dialog and on the command line. One file per template
 * in the folder "mailmerge" of the settings, named after the path of the template, as a template may be anywhere. The
 * preferences are too small for long texts.
 */
public final class MailMergeSettings {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private MailMergeSettings() {
    }

    static Path file(Path template) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(template.toString().getBytes(StandardCharsets.UTF_8));
            return Preferences.settingsDirectory().resolve("mailmerge")
                    .resolve(HexFormat.of().formatHex(digest, 0, 16) + ".json");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * What was remembered for the template, null if nothing.
     */
    private static JsonNode read(Path template) {
        Path file = file(template);
        if (!Files.isRegularFile(file))
            return null;
        try {
            return MAPPER.readTree(file.toFile());
        } catch (IOException e) {
            Log.debug("Mail merge settings %s can't be read: %s", file, e.getMessage());
            return null;
        }
    }

    /**
     * Remembers the assignment and the inputs of a template.
     *
     * @param table The data, null if none is chosen: then the columns remembered before stay.
     */
    public static void write(Path template, Map<String, Integer> assignment, Map<String, String> inputs,
                             DataTable table) {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("template", template.toString());
        ObjectNode sources = root.putObject("assignment");
        JsonNode last = read(template);
        JsonNode before = last == null ? null : last.path("assignment");
        for (Map.Entry<String, Integer> a : assignment.entrySet()) {
            int column = a.getValue();
            String value = column == MailMerge.TODAY ? "today" : column == MailMerge.INPUT ? "input"
                    : column == MailMerge.NONE ? "none"
                    : table != null && column < table.columns().size() ? "column:" + table.columns().get(column) : null;
            if (value == null && table == null && before != null && before.hasNonNull(a.getKey()))
                value = before.get(a.getKey()).asText();
            if (value != null)
                sources.put(a.getKey(), value);
        }
        ObjectNode typed = root.putObject("inputs");
        inputs.forEach(typed::put);
        Path file = file(template);
        try {
            SafeFile.createFolder(file.getParent());
            byte[] json = MAPPER.writerWithDefaultPrettyPrinter().writeValueAsBytes(root);
            SafeFile.write(file, os -> os.write(json));
        } catch (IOException e) {
            Log.debug("Mail merge settings %s can't be written: %s", file, e.getMessage());
        }
    }

    /**
     * Takes over what was remembered for a template: the inputs that are not set yet, and the assignment of each
     * field of the assignment whose column the data has.
     *
     * @param table The data, null if none is chosen.
     */
    public static void restore(Path template, Map<String, Integer> assignment, Map<String, String> inputs,
                               DataTable table) {
        JsonNode root = read(template);
        if (root == null)
            return;
        root.path("inputs").properties().forEach(e -> inputs.putIfAbsent(e.getKey(), e.getValue().asText()));
        root.path("assignment").properties().forEach(e -> {
            if (!assignment.containsKey(e.getKey()))
                return;
            String v = e.getValue().asText();
            Integer column = switch (v) {
                case "today" -> MailMerge.TODAY;
                case "input" -> MailMerge.INPUT;
                case "none" -> MailMerge.NONE;
                default -> table != null && v.startsWith("column:")
                        && table.columns().contains(v.substring(7)) ? table.columns().indexOf(v.substring(7))
                        : null;
            };
            if (column != null)
                assignment.put(e.getKey(), column);
        });
    }
}
