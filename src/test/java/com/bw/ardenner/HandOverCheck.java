package com.bw.ardenner;

import com.bw.ardenner.ui.InstanceLink;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Checks that a start which only hands over to a running Ardenner stays small. Such a start may load of the program only
 * the launcher and {@link InstanceLink}, nothing of a library, no AWT, Swing or preferences, and not more than
 * {@link #MAX_CLASSES} classes in total. The time is reported; only a gross slowdown ({@link #MAX_MEDIAN_MS}) fails.
 * <br>
 * Run by the Gradle task checkHandOver (also after msi), not by the unit tests: it starts other JVMs. It checks the
 * classpath of the build on the JDK of Gradle, and the app image of jpackage with its own runtime, if one is built:
 * a module missing there only shows with that runtime.<br>
 * For each runtime a listener (this class with "listen") holds the link, in a directory of its own (system property
 * ardenner.instance.dir): a Ardenner that runs is not touched. It takes the starts of both apps; as it never makes a
 * window ({@link InstanceLink#ready()}), the requests only wait.<br>
 * Arguments: work directory, test classes directory, classpath of the program, optional: the folder of the app image.
 */
public final class HandOverCheck {

    private static final int RUNS = 5;
    private static final int MAX_CLASSES = 1400;
    private static final long MAX_MEDIAN_MS = 2000;
    private static final long TIMEOUT_S = 20;

    /**
     * The classes of the program a start that hands over may load (and their lambdas).
     */
    private static final List<String> ALLOWED = List.of("com.bw.ardenner.ArdennerLauncher",
            "com.bw.ardenner.invoicemanager.InvoiceManagerLauncher", "com.bw.ardenner.ui.InstanceLink");

    /**
     * AWT, Swing and preferences: also for classes of the shared archive of the JDK, whose module isn't logged.
     */
    private static final List<String> FORBIDDEN_PREFIXES = List.of("java.awt.", "javax.swing.", "sun.awt.",
            "sun.java2d.", "java.util.prefs.", "java.beans.");

    private HandOverCheck() {
    }

    public static void main(String[] args) throws Exception {
        if (args[0].equals("listen")) {
            listen(args[1]);
            return;
        }
        Path work = Path.of(args[0]).toAbsolutePath();
        String testClasses = args[1];
        String programCp = args[2];
        Files.createDirectories(work);
        Path file = work.resolve("check.pdf");
        if (!Files.exists(file))
            Files.writeString(file, "");

        List<String> failures = new ArrayList<>();
        String java = ProcessHandle.current().info().command().orElse("java");
        check("build", java, programCp + File.pathSeparator + testClasses, work, file, failures);
        if (args.length > 3) {
            Path image = Path.of(args[3]);
            // On Linux the runtime and the jars are in "lib" of the app image (and of the installation).
            if (Files.isDirectory(image.resolve("lib").resolve("runtime")))
                image = image.resolve("lib");
            boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
            Path imageJava = image.resolve("runtime").resolve("bin").resolve(windows ? "java.exe" : "java");
            if (Files.isRegularFile(imageJava))
                check("app image", imageJava.toString(),
                        image.resolve("app") + File.separator + "*" + File.pathSeparator + testClasses, work, file,
                        failures);
            else
                System.out.println("app image: not built, skipped (" + image + ")");
        }
        if (!failures.isEmpty()) {
            System.out.println("Hand-over check FAILED:");
            for (String f : failures)
                System.out.println("  " + f);
            System.exit(1);
        }
        System.out.println("Hand-over check passed.");
    }

    /**
     * Holds the link until the check closes the input.
     */
    private static void listen(String app) throws IOException {
        if (InstanceLink.handOverOrListen(app, List.of())) {
            System.out.println("BUSY");
            System.exit(2);
        }
        // handOverOrListen also returns false if it can't link at all (it has logged why).
        boolean listening;
        try (Stream<Path> files = Files.list(Path.of(System.getProperty("ardenner.instance.dir")))) {
            listening = files.anyMatch(f -> f.getFileName().toString().endsWith(".sock"));
        }
        if (!listening) {
            System.out.println("NOT LINKED");
            System.exit(3);
        }
        System.out.println("LISTENING");
        System.out.flush();
        while (System.in.read() >= 0) {
            // Waits.
        }
        System.exit(0);
    }

    private static void check(String name, String java, String cp, Path work, Path file, List<String> failures)
            throws Exception {
        // Short, the path of a socket is limited (InstanceLink.MAX_SOCKET_PATH_BYTES): not below the build folder.
        Path linkDir = Files.createTempDirectory("ardenner-link");
        String linkProperty = "-Dardenner.instance.dir=" + linkDir;
        Process listener = startListener(java, cp, linkProperty, InstanceLink.APP_ARDENNER, failures, name);
        try {
            if (listener != null) {
                runLauncher(name, java, cp, linkProperty, work, "com.bw.ardenner.ArdennerLauncher", file.toString(),
                        failures);
                runLauncher(name, java, cp, linkProperty, work, "com.bw.ardenner.invoicemanager.InvoiceManagerLauncher", null,
                        failures);
            }
        } finally {
            stop(listener);
            deleteTree(linkDir);
        }
    }

    private static Process startListener(String java, String cp, String linkProperty, String app,
                                         List<String> failures, String name) throws Exception {
        Process p = new ProcessBuilder(java, linkProperty, "-cp", cp, HandOverCheck.class.getName(), "listen", app)
                .redirectErrorStream(true).start();
        BufferedReader in = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));
        long end = System.currentTimeMillis() + TIMEOUT_S * 1000;
        String line;
        StringBuilder output = new StringBuilder();
        while ((line = in.readLine()) != null && System.currentTimeMillis() < end) {
            if (!line.startsWith("WARNING"))
                output.append(output.isEmpty() ? "" : " / ").append(line);
            if (line.equals("LISTENING")) {
                // Its later output isn't read: it must not block on a full pipe.
                Thread drain = new Thread(() -> {
                    try {
                        in.transferTo(Writer.nullWriter());
                    } catch (IOException e) {
                        // Ended.
                    }
                });
                drain.setDaemon(true);
                drain.start();
                return p;
            }
        }
        p.destroyForcibly();
        failures.add(name + ": the listener didn't start: " + output);
        return null;
    }

    private static void stop(Process p) throws InterruptedException {
        if (p == null)
            return;
        try {
            p.getOutputStream().close();
        } catch (IOException e) {
            // Ended already.
        }
        if (!p.waitFor(10, TimeUnit.SECONDS))
            p.destroyForcibly();
    }

    /**
     * Starts the launcher {@link #RUNS} times with the class loading logged, checks each run and reports the median
     * time.
     */
    private static void runLauncher(String name, String java, String cp, String linkProperty, Path work,
                                    String launcher, String file, List<String> failures) throws Exception {
        String shortName = launcher.substring(launcher.lastIndexOf('.') + 1);
        long[] times = new long[RUNS];
        int classes = 0;
        // What may not be loaded, by kind (e.g. "classes of library x.jar"): the classes.
        Map<String, Set<String>> violations = new TreeMap<>();
        for (int i = 0; i < RUNS; ++i) {
            String log = "classload-" + name.replace(' ', '-') + "-" + shortName + ".log";
            Files.deleteIfExists(work.resolve(log));
            List<String> cmd = new ArrayList<>(Arrays.asList(java, linkProperty, "-Xlog:class+load:file=" + log,
                    "-cp", cp, launcher));
            if (file != null)
                cmd.add(file);
            long start = System.nanoTime();
            Process p = new ProcessBuilder(cmd).directory(work.toFile()).redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            if (!p.waitFor(TIMEOUT_S, TimeUnit.SECONDS)) {
                // It didn't hand over and started the app.
                p.destroyForcibly();
                failures.add(name + ", " + shortName + ": didn't end, it didn't hand over");
                return;
            }
            times[i] = (System.nanoTime() - start) / 1_000_000;
            if (p.exitValue() != 0) {
                failures.add(name + ", " + shortName + ": exit code " + p.exitValue());
                return;
            }
            classes = Math.max(classes, analyze(work.resolve(log), violations));
        }
        long[] sorted = times.clone();
        Arrays.sort(sorted);
        long median = sorted[RUNS / 2];
        System.out.printf("%-9s %-15s classes %4d, median %4d ms, runs %s%n", name, shortName, classes, median,
                Arrays.toString(times));
        for (Map.Entry<String, Set<String>> v : violations.entrySet()) {
            List<String> examples = v.getValue().stream().limit(3).toList();
            failures.add(name + ", " + shortName + ": " + v.getValue().size() + " " + v.getKey() + ", e.g. "
                    + String.join(", ", examples));
        }
        if (classes > MAX_CLASSES)
            failures.add(name + ", " + shortName + ": " + classes + " classes loaded, more than " + MAX_CLASSES);
        if (median > MAX_MEDIAN_MS)
            failures.add(name + ", " + shortName + ": median " + median + " ms, more than " + MAX_MEDIAN_MS + " ms");
    }

    /**
     * Checks the classes of one run.
     *
     * @return The number of classes loaded.
     */
    private static int analyze(Path log, Map<String, Set<String>> violations) throws IOException {
        int count = 0;
        for (String line : Files.readAllLines(log, StandardCharsets.UTF_8)) {
            int s = line.indexOf(" source: ");
            if (s < 0)
                continue;
            ++count;
            // Without the address of a lambda, which changes from run to run.
            String cls = line.substring(0, s).replaceFirst("^(\\[[^]]*])*\\s*", "")
                    .replaceFirst("/0x\\p{XDigit}+$", "");
            String source = line.substring(s + " source: ".length());
            boolean allowed = false;
            for (String a : ALLOWED)
                if (cls.equals(a) || cls.startsWith(a + "$$Lambda"))
                    allowed = true;
            if (allowed)
                continue;
            String kind = null;
            if (cls.startsWith("com.bw.ardenner."))
                kind = "classes of the program";
            else if (source.startsWith("file:") || source.startsWith("jar:"))
                kind = "classes of library " + jarName(source);
            else if (source.startsWith("jrt:/java.desktop") || source.startsWith("jrt:/java.prefs"))
                kind = "classes of module " + source.substring(5).replaceFirst("/.*", "");
            else
                for (String prefix : FORBIDDEN_PREFIXES)
                    if (cls.startsWith(prefix))
                        kind = "classes of AWT, Swing or preferences";
            if (kind != null)
                violations.computeIfAbsent(kind, k -> new LinkedHashSet<>()).add(cls);
        }
        return count;
    }

    private static String jarName(String source) {
        String s = source.endsWith("/") ? source.substring(0, source.length() - 1) : source;
        return s.substring(s.lastIndexOf('/') + 1);
    }

    private static void deleteTree(Path dir) throws IOException {
        if (!Files.exists(dir))
            return;
        try (Stream<Path> paths = Files.walk(dir)) {
            for (Path p : paths.sorted(Comparator.reverseOrder()).toList())
                Files.delete(p);
        }
    }
}
