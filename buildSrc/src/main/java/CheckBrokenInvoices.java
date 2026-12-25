import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.options.Option;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Gradle task: checks broken invoices in German and in English with the check of the program (see BreakInvoices in
 * buildSrc/src/invoiceCheck). It fails if the check crashes, or if it finds something else in one language than in the
 * other. Texts that are the same in both languages are shown: the program has no words of its own for them.
 */
public abstract class CheckBrokenInvoices extends DefaultTask {

    private static final String[] LANGUAGES = {"de", "en"};
    /**
     * Programs that run at the same time for each language.
     */
    private static final int PARTS = 3;
    /**
     * How many problems are shown, the others are in the files.
     */
    private static final int SHOWN = 10;

    /**
     * BreakInvoices and the program.
     */
    @Classpath
    public abstract ConfigurableFileCollection getClasspath();

    /**
     * The invoices to break (XML files), besides the sample invoice of the program.
     */
    @InputFiles
    @PathSensitive(PathSensitivity.NAME_ONLY)
    public abstract ConfigurableFileCollection getInvoices();

    /**
     * The highest number of broken invoices, 0 for all.
     */
    @Input
    public abstract Property<Integer> getLimit();

    /**
     * The folder of the results: de.txt and en.txt.
     */
    @OutputDirectory
    public abstract DirectoryProperty getOutputDir();

    @Option(option = "folder", description = "Breaks the invoices (XML) of this folder, too, e.g. official samples.")
    public void setFolder(String folder) {
        File dir = getProject().file(folder);
        if (!dir.isDirectory())
            throw new GradleException("No folder: " + dir.getAbsolutePath());
        getInvoices().from(getProject().fileTree(dir, t -> t.include("**/*.xml")));
    }

    @Option(option = "limit", description = "The highest number of broken invoices, 0 for all.")
    public void setLimitText(String limit) {
        getLimit().set(Integer.valueOf(limit));
    }

    @TaskAction
    public void check() throws IOException, InterruptedException {
        Path dir = getOutputDir().get().getAsFile().toPath();
        List<Process> running = new ArrayList<>();
        try {
            for (String language : LANGUAGES)
                for (int part = 0; part < PARTS; part++)
                    running.add(start(dir, language, part));
            for (Process p : running)
                if (p.waitFor() != 0)
                    throw new GradleException("BreakInvoices stopped with an error, see the log files in " + dir);
        } finally {
            // Also if the build is cancelled.
            for (Process p : running)
                p.destroy();
        }
        compare(dir, join(dir, "de"), join(dir, "en"));
    }

    private Process start(Path dir, String language, int part) throws IOException {
        List<String> command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Xmx700m", "-Djava.awt.headless=true",
                // Nothing of the user: neither the preferences nor the files in the home folder.
                "-Djava.util.prefs.PreferencesFactory=MemPrefs", "-Duser.home=" + getTemporaryDir(),
                "BreakInvoices", language, String.valueOf(part), String.valueOf(PARTS), getLimit().get().toString(),
                partFile(dir, language, part).toString()));
        for (File f : getInvoices())
            command.add(f.getPath());
        ProcessBuilder builder = new ProcessBuilder(command);
        // As an argument it could be too long for Windows.
        builder.environment().put("CLASSPATH", getClasspath().getAsPath());
        builder.redirectErrorStream(true).redirectOutput(dir.resolve(language + "-" + part + ".log").toFile());
        return builder.start();
    }

    private static Path partFile(Path dir, String language, int part) {
        return dir.resolve(language + "-" + part + ".txt");
    }

    /**
     * Makes one file of the parts of a language.
     */
    private static List<String> join(Path dir, String language) throws IOException {
        List<String> lines = new ArrayList<>();
        for (int part = 0; part < PARTS; part++) {
            lines.addAll(Files.readAllLines(partFile(dir, language, part)));
            Files.delete(partFile(dir, language, part));
            Files.delete(dir.resolve(language + "-" + part + ".log"));
        }
        Files.write(dir.resolve(language + ".txt"), lines);
        return lines;
    }

    private void compare(Path dir, List<String> german, List<String> english) {
        if (german.isEmpty() || german.size() != english.size())
            throw new GradleException(german.size() + " results in German, " + english.size() + " in English, see " + dir);
        List<String> crashes = new ArrayList<>(), differences = new ArrayList<>(), sameTexts = new ArrayList<>();
        for (int i = 0; i < german.size(); i++) {
            // The broken invoice, the result, the texts.
            String[] de = german.get(i).split("\t", -1), en = english.get(i).split("\t", -1);
            if (de[1].startsWith("CRASH") || en[1].startsWith("CRASH"))
                crashes.add(de[0] + ": " + (de[1].startsWith("CRASH") ? de[1] : en[1]));
            else if (!de[0].equals(en[0]) || !de[1].equals(en[1]))
                differences.add(de[0] + "\n    de: " + de[1] + "\n    en: " + en[1]);
            List<String> englishTexts = List.of(en[2].split(" \\| "));
            for (String text : de[2].split(" \\| "))
                if (!text.isEmpty() && englishTexts.contains(text) && !sameTexts.contains(text))
                    sameTexts.add(text);
        }
        show("Crashes of the check", crashes);
        show("Different results in German and English", differences);
        show("Texts that are the same in German and English", sameTexts);
        String summary = german.size() + " broken invoices in German and English: " + crashes.size() + " crashes, "
                + differences.size() + " differences, " + sameTexts.size() + " texts without translation. Results: " + dir;
        if (!crashes.isEmpty() || !differences.isEmpty())
            throw new GradleException(summary);
        getLogger().lifecycle(summary);
    }

    private void show(String title, List<String> problems) {
        if (problems.isEmpty())
            return;
        getLogger().warn("{}: {}", title, problems.size());
        for (String p : problems.subList(0, Math.min(SHOWN, problems.size())))
            getLogger().warn("  {}", p);
    }
}
