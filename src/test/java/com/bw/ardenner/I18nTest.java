package com.bw.ardenner;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.*;

class I18nTest {

    private static Properties load(String name) throws Exception {
        Properties p = new Properties();
        try (InputStream in = I18nTest.class.getResourceAsStream("/" + name);
             InputStreamReader r = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            p.load(r);
        }
        return p;
    }

    private static TreeSet<String> placeholders(String text) {
        TreeSet<String> s = new TreeSet<>();
        Matcher m = Pattern.compile("\\{\\d+|%\\d*\\$?[-0-9.]*[sdf]").matcher(text);
        while (m.find())
            s.add(m.group());
        return s;
    }

    @Test
    void everyLanguageIsCompleteAndHasTheSamePlaceholders() throws Exception {
        Properties base = load("messages.properties");
        for (String code : I18n.availableLanguages()) {
            if (code.equals("en"))
                continue;
            Properties p = load("messages_" + code + ".properties");
            Map<String, String> missing = new HashMap<>();
            for (String key : base.stringPropertyNames()) {
                String t = p.getProperty(key);
                if (t == null || t.isBlank())
                    missing.put(key, "missing");
                else if (!placeholders(t).equals(placeholders(base.getProperty(key))))
                    missing.put(key, "placeholders differ");
            }
            assertTrue(missing.isEmpty(), code + ": " + missing);
            for (String key : p.stringPropertyNames())
                assertTrue(base.containsKey(key), code + ": key not in the default file: " + key);
        }
    }

    /**
     * Apostrophes are written once in all texts, and each text with placeholders shows its values.
     */
    @Test
    void textsWithValuesCanBeFilledIn() throws Exception {
        List<String> wrong = new ArrayList<>();
        try {
            for (String code : I18n.availableLanguages()) {
                I18n.init(Locale.forLanguageTag(code));
                Properties p = load(code.equals("en") ? "messages.properties" : "messages_" + code + ".properties");
                for (String key : p.stringPropertyNames()) {
                    String text = p.getProperty(key);
                    if (text.contains("''"))
                        wrong.add(code + " " + key + ": two apostrophes");
                    if (!PLACEHOLDER.matcher(text).find())
                        continue;
                    try {
                        String filled = I18n.t(key, 1, 2, 3, 4, 5, 6, 7, 8, 9);
                        if (PLACEHOLDER.matcher(filled).find()
                                || filled.chars().filter(c -> c == '\'').count() != text.chars().filter(c -> c == '\'').count())
                            wrong.add(code + " " + key + ": " + filled);
                    } catch (IllegalArgumentException e) {
                        wrong.add(code + " " + key + ": " + e.getMessage());
                    }
                }
            }
        } finally {
            I18n.init();
        }
        assertEquals(List.of(), wrong);
    }

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\d");
    private static final Pattern CALL = Pattern.compile("I18n\\.t\\(\\s*(?:[\\w.()]+,\\s*)?\"([\\w.]+)\"\\s*([),])");

    /**
     * The program hands over values to all texts with placeholders, and only to these.
     */
    @Test
    void callsFitToTheTexts() throws Exception {
        Properties texts = load("messages.properties");
        List<String> wrong = new ArrayList<>();
        int calls = 0;
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList())
                for (Matcher m = CALL.matcher(Files.readString(file)); m.find(); ++calls) {
                    String text = texts.getProperty(m.group(1));
                    // A key with a comma or bracket behind it is complete.
                    if (text == null)
                        wrong.add(file.getFileName() + ": there is no text " + m.group(1));
                    else if (PLACEHOLDER.matcher(text).find() != m.group(2).equals(","))
                        wrong.add(file.getFileName() + ": " + m.group(1));
                }
        }
        assertEquals(List.of(), wrong);
        assertTrue(calls > 1000, "the calls are found: " + calls);
    }
}
