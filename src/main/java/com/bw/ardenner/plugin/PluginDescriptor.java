package com.bw.ardenner.plugin;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What the program knows of a plugin before it is installed: written by the Gradle task pluginDescriptor
 * (gradle/mailmerge-plugin.gradle), shipped with the program for the bundled plugins.
 *
 * @param format     "ardenner-plugin".
 * @param version    The version of the format, 1.
 * @param name       The name in the user interface by language ("de", "en").
 * @param extensions The extensions of the files the plugin reads, e.g. "xlsx".
 * @param app        The versions of the program the plugin works with, a Maven version range like
 *                   {@code [1.0,2)}, see {@link #compatible}.
 * @param plugin     The jar of the plugin itself.
 * @param libraries  The libraries it needs at run time that the program doesn't have, in Maven repositories.
 * @param modules    The modules of the Java runtime it needs (for information, the build checks them).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PluginDescriptor(String format, int version, String id, Map<String, String> name,
                               List<String> extensions, String app, Artifact plugin, List<Artifact> libraries,
                               List<String> modules) {

    public static final String FORMAT = "ardenner-plugin";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /**
     * A jar in a Maven repository.
     *
     * @param classifier Null for none.
     * @param extension  Null for "jar".
     * @param file       The name of the file of a bundled plugin, null for a library.
     * @param bundled    True if the jar comes with the program, not from a repository.
     * @param license    The license its POM declares; null in descriptors without licenses.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Artifact(String group, String artifact, String version, String classifier, String extension,
                           String file, String sha256, long size, boolean bundled, License license) {

        /**
         * The path of the file in a Maven repository, e.g. {@code org/apache/poi/poi/6.0.1/poi-6.0.1.jar}.
         */
        public String path() {
            return group.replace('.', '/') + "/" + artifact + "/" + version + "/" + artifact + "-" + version
                    + (classifier == null || classifier.isEmpty() ? "" : "-" + classifier) + "."
                    + (extension == null || extension.isEmpty() ? "jar" : extension);
        }

        @Override
        public String toString() {
            return group + ":" + artifact + ":" + version;
        }
    }

    /**
     * A license, e.g. "Apache License, Version 2.0" and its URL.
     *
     * @param name Several licenses to choose from are joined with " or ".
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record License(String name, String url) {
    }

    /**
     * The licenses of the libraries, each once, e.g. for the question to install. POMs name the same license in
     * different ways ("Apache-2.0", "Apache License, Version 2.0"): licenses with the same URL are one, with the name
     * most of them use.
     */
    public List<String> licenseNames() {
        Map<String, Map<String, Integer>> byUrl = new LinkedHashMap<>();
        for (Artifact a : libraries()) {
            String name = a.license() == null || a.license().name() == null ? "?" : a.license().name();
            String url = a.license() == null || a.license().url() == null ? "" : a.license().url()
                    .toLowerCase(Locale.ROOT).replaceFirst("^https?://(www\\.)?", "").replaceFirst("(\\.txt|\\.html|/)$", "");
            byUrl.computeIfAbsent(url.isEmpty() ? name : url, k -> new LinkedHashMap<>()).merge(name, 1, Integer::sum);
        }
        List<String> names = new ArrayList<>();
        for (Map<String, Integer> counts : byUrl.values())
            names.add(counts.entrySet().stream().max(Map.Entry.comparingByValue()).orElseThrow().getKey());
        return names;
    }

    /**
     * Reads a descriptor.
     *
     * @throws IOException If it is none or misses a part.
     */
    public static PluginDescriptor read(InputStream in) throws IOException {
        PluginDescriptor d = MAPPER.readValue(in, PluginDescriptor.class);
        if (!FORMAT.equals(d.format) || d.version != 1 || d.id == null || !d.id.matches("[a-z0-9][a-z0-9._-]*")
                || d.plugin == null || d.app == null)
            throw new IOException("Not a plugin descriptor of format " + FORMAT + " 1.");
        for (Artifact a : d.libraries == null ? List.<Artifact>of() : d.libraries)
            if (a.sha256 == null || !a.sha256.matches("[0-9a-f]{64}"))
                throw new IOException("No SHA-256 for " + a);
        return d;
    }

    public List<Artifact> libraries() {
        return libraries == null ? List.of() : libraries;
    }

    public List<String> extensions() {
        return extensions == null ? List.of() : extensions;
    }

    /**
     * The name in a language, else the English one, else the id.
     */
    public String name(Locale language) {
        if (name == null)
            return id;
        String n = name.get(language.getLanguage());
        return n != null ? n : name.getOrDefault("en", id);
    }

    /**
     * The bytes of all libraries.
     */
    public long librariesSize() {
        long size = 0;
        for (Artifact a : libraries())
            size += a.size;
        return size;
    }

    /**
     * True if the plugin works with a version of the program: the version is in {@link #app}.
     */
    public boolean compatible(String programVersion) {
        return inRange(programVersion, app);
    }

    /**
     * True if a version is in a Maven version range: {@code [1.0,2.0)} from 1.0 to before 2.0, {@code [1.0,]} from
     * 1.0 on, {@code (,2.0]} up to 2.0, {@code [1.5]} exactly 1.5. A version without brackets is the least version.
     */
    static boolean inRange(String version, String range) {
        String r = range.strip();
        if (!r.startsWith("[") && !r.startsWith("("))
            return compare(version, r) >= 0;
        if (r.length() < 3 || !(r.endsWith("]") || r.endsWith(")")))
            throw new IllegalArgumentException("Not a version range: " + range);
        boolean lowerIncluded = r.startsWith("["), upperIncluded = r.endsWith("]");
        String inner = r.substring(1, r.length() - 1);
        int comma = inner.indexOf(',');
        if (comma < 0)
            return lowerIncluded && upperIncluded && compare(version, inner.strip()) == 0;
        String lower = inner.substring(0, comma).strip(), upper = inner.substring(comma + 1).strip();
        if (!lower.isEmpty()) {
            int c = compare(version, lower);
            if (c < 0 || (c == 0 && !lowerIncluded))
                return false;
        }
        if (!upper.isEmpty()) {
            int c = compare(version, upper);
            return c < 0 || (c == 0 && upperIncluded);
        }
        return true;
    }

    /**
     * Compares versions like 1.0 and 1.0.1: numbers as numbers, missing parts are 0, other parts as text.
     */
    static int compare(String a, String b) {
        String[] x = a.split("[.\\-]"), y = b.split("[.\\-]");
        for (int i = 0; i < Math.max(x.length, y.length); ++i) {
            String p = i < x.length ? x[i] : "0", q = i < y.length ? y[i] : "0";
            int c = p.matches("\\d+") && q.matches("\\d+") ? new BigInteger(p).compareTo(new BigInteger(q))
                    : p.compareTo(q);
            if (c != 0)
                return c;
        }
        return 0;
    }
}
