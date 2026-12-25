package com.bw.ardenner;

import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.CodeSource;
import java.util.Objects;

/**
 * The manual of the tool: doc/manual.adoc as one HTML page, opened in the browser.<br>
 * The file is not part of the jar. The installer and the distributions have it beside the jar, so it is searched
 * there; when the program runs from a build, the system property {@link #PROPERTY} names it.
 */
public final class Manual {

    /**
     * Name of the page.
     */
    static final String FILE_NAME = "manual.html";


    /**
     * System property with the path of the page, used if the program is not started from a distribution
     * (e.g. by the Gradle task "run").
     */
    static final String PROPERTY = "ardenner.manual";

    private Manual() {
    }

    /**
     * Finds the manual.
     *
     * @return The file, null if there is none.
     */
    public static Path find() {

        final String language = I18n.getLocale().getLanguage();
        final String i18nFileName = language.equals("de") ? "manual_de.html" : FILE_NAME;

        String configured = System.getProperty(PROPERTY);
        if (configured != null && !configured.isBlank()) {
            try {
                Path p = Path.of(configured);
                if (Files.isRegularFile(p)) {
                    Path localized = p.toAbsolutePath().getParent().resolve(i18nFileName);
                    return Files.isRegularFile(localized) ? localized : p;
                }
            } catch (InvalidPathException e) {
                Log.debug("Bad path in %s: %s", PROPERTY, e.getMessage());
            }
        }

        // Beside the jar of the program: the installer (jpackage) and the distributions put it there. The folder is no
        // entry of the class path in the installer, only the jars are.
        Path folder = programFolder();
        if (folder != null) {
            for (String name : new String[]{i18nFileName, FILE_NAME}) {
                Path p = folder.resolve(name);
                if (Files.isRegularFile(p))
                    return p;
            }
        }

        // In a folder of the class path.
        URL manualURL = Main.class.getClassLoader().getResource(i18nFileName);
        if (manualURL == null || !"file".equals(manualURL.getProtocol()))
            return null;
        try {
            return Paths.get(manualURL.toURI());
        } catch (URISyntaxException | IllegalArgumentException e) {
            Log.debug("Can't access %s: %s", Objects.toString(manualURL), e.getMessage());
        }
        return null;
    }

    /**
     * The folder of the jar the program runs from (or of its classes, when started from a build), null if unknown.
     */
    private static Path programFolder() {
        try {
            CodeSource source = Main.class.getProtectionDomain().getCodeSource();
            if (source == null || source.getLocation() == null)
                return null;
            Path location = Paths.get(source.getLocation().toURI());
            return Files.isDirectory(location) ? location : location.getParent();
        } catch (URISyntaxException | RuntimeException e) {
            Log.debug("Can't find the folder of the program: %s", e.getMessage());
            return null;
        }
    }
}
