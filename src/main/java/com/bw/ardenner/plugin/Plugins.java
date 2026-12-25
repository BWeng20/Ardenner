package com.bw.ardenner.plugin;

import com.bw.ardenner.BuildVersion;
import com.bw.ardenner.Errors;
import com.bw.ardenner.I18n;
import com.bw.ardenner.Log;
import com.bw.ardenner.Preferences;
import com.bw.ardenner.SafeFile;
import com.bw.ardenner.mailmerge.DataSource;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.URI;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The plugins of the program: the sources of the mail merge that are not built in. A plugin is installed on demand:
 * its jar comes with the program (bundled) or from a Maven repository, its libraries always come from the repository
 * ({@link #repository()}, Maven Central unless the user set another, e.g. the mirror of a company or a folder). Every
 * file is checked against the SHA-256 of the descriptor, when it is downloaded and again when it is loaded.<br>
 * The folder (in the folder of the settings):
 * <pre>
 * plugins/&lt;id&gt;/plugin.json      the descriptor: the plugin is installed
 * plugins/&lt;id&gt;/&lt;jar&gt;            the jar of the plugin
 * plugins/repository/...          the libraries, in the layout of a Maven repository, shared by the plugins
 * </pre>
 */
public final class Plugins {

    public static final String MAVEN_CENTRAL = "https://repo1.maven.org/maven2/";
    private static final String PREF_REPOSITORY = "plugin-repository";
    private static final String DESCRIPTOR = "plugin.json";
    private static final String REPOSITORY = "repository";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final Progress QUIET = new Progress() {
        @Override
        public void done(long bytes) {
        }

        @Override
        public boolean canceled() {
            return false;
        }
    };

    private static Plugins instance;
    private static List<PluginDescriptor> bundled;

    private final Path folder;
    /**
     * The class loaders of the plugins that were loaded, by id. A removed plugin's loader is closed first: on
     * Windows its jars can't be deleted while it is open.
     */
    private final Map<String, PluginClassLoader> loaders = new HashMap<>();

    /**
     * What is done while a plugin is installed.
     */
    public interface Progress {
        /**
         * @param bytes The bytes downloaded or copied so far.
         */
        void done(long bytes);

        /**
         * True if the user stopped: the installation ends with an {@link InterruptedIOException}.
         */
        boolean canceled();
    }

    /**
     * @param folder The folder of the plugins, see the class.
     */
    Plugins(Path folder) {
        this.folder = folder;
    }

    static {
        // Apache POI logs with the API of Log4j, the program has no Log4j: its simple logger, without the message
        // that there is none (Log4j 2.24 and newer).
        if (System.getProperty("log4j.provider") == null)
            System.setProperty("log4j.provider", "org.apache.logging.log4j.simple.internal.SimpleProvider");
    }

    /**
     * The plugins of the user, in the folder of the settings; the tests set another folder (property
     * ardenner.plugins).
     */
    public static synchronized Plugins get() {
        if (instance == null) {
            String other = System.getProperty("ardenner.plugins");
            instance = new Plugins(other != null ? Path.of(other)
                    : Preferences.settingsDirectory().resolve("plugins"));
            instance.cleanUp();
        }
        return instance;
    }

    /**
     * The URL of the Maven repository the files are downloaded from, ending with "/".
     */
    public static String repository() {
        String url = Preferences.getInstance().getString(PREF_REPOSITORY, MAVEN_CENTRAL);
        return url.endsWith("/") ? url : url + "/";
    }

    /**
     * Sets the repository; blank or {@link #MAVEN_CENTRAL} for the default.
     *
     * @throws IllegalArgumentException If it is no http, https or file URL.
     */
    public static void setRepository(String url) {
        String u = url == null ? "" : url.strip();
        if (u.isEmpty() || u.equals(MAVEN_CENTRAL)) {
            Preferences.getInstance().remove(PREF_REPOSITORY);
            return;
        }
        checkRepository(u);
        Preferences.getInstance().set(PREF_REPOSITORY, u);
    }

    static void checkRepository(String url) {
        String scheme;
        try {
            scheme = URI.create(url).getScheme();
        } catch (IllegalArgumentException e) {
            scheme = null;
        }
        if (scheme == null || !List.of("https", "http", "file").contains(scheme.toLowerCase(Locale.ROOT)))
            throw new IllegalArgumentException(I18n.t("plugin.repository.invalid", url));
    }

    /**
     * The plugins that come with the program (resources plugins/index.txt and plugins/&lt;id&gt;/plugin.json).
     */
    public static synchronized List<PluginDescriptor> bundled() {
        if (bundled == null) {
            List<PluginDescriptor> found = new ArrayList<>();
            try (InputStream index = Plugins.class.getResourceAsStream("/plugins/index.txt")) {
                if (index != null)
                    for (String id : new String(index.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) {
                        if (id.isBlank())
                            continue;
                        try (InputStream in = Plugins.class.getResourceAsStream("/plugins/" + id.strip() + "/"
                                + DESCRIPTOR)) {
                            if (in == null)
                                throw new IOException("no descriptor");
                            found.add(PluginDescriptor.read(in));
                        } catch (IOException e) {
                            Log.error("Bundled plugin %s can't be read: %s", id, e.getMessage());
                        }
                    }
            } catch (IOException e) {
                Log.error("The list of the bundled plugins can't be read: %s", e.getMessage());
            }
            bundled = List.copyOf(found);
        }
        return bundled;
    }

    /**
     * True if the plugin is installed.
     */
    public boolean installed(String id) {
        return Files.isRegularFile(folder.resolve(id).resolve(DESCRIPTOR));
    }

    /**
     * True if a plugin is installed, but in another build than the one that comes with the program, e.g. after an
     * update of the program.
     */
    public boolean outdated(PluginDescriptor bundled) {
        Path file = folder.resolve(bundled.id()).resolve(DESCRIPTOR);
        if (!Files.isRegularFile(file))
            return false;
        try (InputStream in = Files.newInputStream(file)) {
            return !PluginDescriptor.read(in).plugin().sha256().equals(bundled.plugin().sha256());
        } catch (IOException e) {
            return true;
        }
    }

    /**
     * The installed plugins, by id.
     */
    public List<PluginDescriptor> installedPlugins() {
        return installedPlugins(new ArrayList<>());
    }

    /**
     * @param problems Receives why a plugin is missing in the result although it is installed, for the user.
     */
    private List<PluginDescriptor> installedPlugins(List<String> problems) {
        List<PluginDescriptor> plugins = new ArrayList<>();
        if (!Files.isDirectory(folder))
            return plugins;
        try (Stream<Path> dirs = Files.list(folder)) {
            for (Path dir : dirs.sorted().toList()) {
                Path file = dir.resolve(DESCRIPTOR);
                if (!Files.isRegularFile(file))
                    continue;
                try (InputStream in = Files.newInputStream(file)) {
                    plugins.add(PluginDescriptor.read(in));
                } catch (IOException e) {
                    Log.error("Plugin descriptor %s can't be read: %s", file, e.getMessage());
                    problems.add(I18n.t("plugin.loadFailed", dir.getFileName(), Errors.reason(e)));
                }
            }
        } catch (IOException e) {
            Log.error("The plugins in %s can't be listed: %s", folder, e.getMessage());
            problems.add(Errors.reason(e));
        }
        return plugins;
    }

    /**
     * The bytes to download to install a plugin: the libraries that are not there yet, e.g. from another plugin.
     */
    public long downloadSize(PluginDescriptor d) {
        long size = d.plugin().bundled() ? 0 : d.plugin().size();
        for (PluginDescriptor.Artifact a : d.libraries())
            if (!Files.isRegularFile(library(a)))
                size += a.size();
        return size;
    }

    /**
     * Installs a plugin: copies or downloads its jar and its libraries, checks them, then writes the descriptor.
     * Files of libraries that are there already and correct are kept.
     *
     * @param repository The URL of the Maven repository, see {@link #repository()}.
     * @throws IOException If the plugin doesn't work with this version of the program, a file can't be downloaded
     *                     or isn't the one of the descriptor; with a message for the user.
     */
    public synchronized void install(PluginDescriptor d, String repository, Progress progress) throws IOException {
        // An update: the jar of the loaded build can't be replaced while it is open (Windows).
        PluginClassLoader loader = loaders.remove(d.id());
        if (loader != null)
            loader.close();
        if (!d.compatible(BuildVersion.VERSION))
            throw new IOException(I18n.t("plugin.incompatible", d.name(I18n.getLocale()), d.app(),
                    BuildVersion.VERSION));
        checkRepository(repository);
        String base = repository.endsWith("/") ? repository : repository + "/";
        long[] done = {0};
        for (PluginDescriptor.Artifact a : d.libraries()) {
            Path target = library(a);
            if (Files.isRegularFile(target) && sha256(target).equals(a.sha256()))
                continue;
            fetch(a, URI.create(base + a.path()).toURL(), target, progress, done);
        }
        PluginDescriptor.Artifact p = d.plugin();
        Path jar = folder.resolve(d.id()).resolve(jarName(p));
        if (p.bundled()) {
            URL resource = Plugins.class.getResource("/plugins/" + d.id() + "/" + p.file());
            if (resource == null)
                throw new IOException(I18n.t("plugin.missing", p.file()));
            fetch(p, resource, jar, progress, done);
        } else {
            fetch(p, URI.create(base + p.path()).toURL(), jar, progress, done);
        }
        byte[] json = MAPPER.writerWithDefaultPrettyPrinter().writeValueAsBytes(d);
        SafeFile.write(folder.resolve(d.id()).resolve(DESCRIPTOR), os -> os.write(json));
        // The libraries of the build before.
        cleanUp();
    }

    /**
     * Copies a file to the target, checks its size and SHA-256. The target is only there if it is the right file.
     */
    private static void fetch(PluginDescriptor.Artifact a, URL url, Path target, Progress progress, long[] done)
            throws IOException {
        SafeFile.createFolder(target.getParent());
        Path part = target.resolveSibling(target.getFileName() + ".part");
        MessageDigest digest = digest();
        long size = 0;
        try {
            try {
                URLConnection connection = url.openConnection();
                connection.setConnectTimeout(15_000);
                connection.setReadTimeout(60_000);
                connection.setRequestProperty("User-Agent", "Ardenner/" + BuildVersion.VERSION);
                try (InputStream in = connection.getInputStream(); OutputStream out = Files.newOutputStream(part)) {
                    byte[] buffer = new byte[65536];
                    // One byte more than expected is enough to know it is the wrong file.
                    for (int n; size <= a.size() && (n = in.read(buffer)) > 0; ) {
                        if (progress.canceled())
                            throw new InterruptedIOException(I18n.t("plugin.canceled"));
                        size += n;
                        digest.update(buffer, 0, n);
                        out.write(buffer, 0, n);
                        done[0] += n;
                        progress.done(done[0]);
                    }
                }
            } catch (IOException e) {
                if (progress.canceled())
                    throw e;
                throw new IOException(I18n.t("plugin.downloadFailed", url, Errors.reason(e)), e);
            }
            if (size != a.size() || !HexFormat.of().formatHex(digest.digest()).equals(a.sha256()))
                throw new IOException(I18n.t("plugin.checksum", a, url));
            Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(part);
        }
    }

    /**
     * Removes a plugin, and the libraries no other installed plugin needs. The descriptor goes first, so the plugin
     * is removed also if a file can't be deleted yet (Windows keeps open jars): {@link #cleanUp} deletes it at the next
     * start.
     */
    public synchronized void remove(String id) throws IOException {
        PluginClassLoader loader = loaders.remove(id);
        if (loader != null)
            loader.close();
        Files.deleteIfExists(folder.resolve(id).resolve(DESCRIPTOR));
        cleanUp();
    }

    /**
     * Deletes the files no installed plugin needs: of removed plugins, and libraries of older versions. A file that
     * can't be deleted now is left for the next time.
     */
    synchronized void cleanUp() {
        if (!Files.isDirectory(folder))
            return;
        List<String> problems = new ArrayList<>();
        List<PluginDescriptor> plugins = installedPlugins(problems);
        if (!problems.isEmpty())
            // The files of a plugin that can't be read right now would look as if nothing needs them.
            return;
        Set<Path> used = new HashSet<>();
        for (PluginDescriptor d : plugins) {
            used.add(folder.resolve(d.id()).resolve(DESCRIPTOR));
            used.add(folder.resolve(d.id()).resolve(jarName(d.plugin())));
            for (PluginDescriptor.Artifact a : d.libraries())
                used.add(library(a));
        }
        try (Stream<Path> files = Files.walk(folder)) {
            for (Path f : files.sorted(Comparator.reverseOrder()).toList()) {
                if (f.equals(folder))
                    continue;
                try {
                    if (Files.isDirectory(f)) {
                        try (Stream<Path> rest = Files.list(f)) {
                            if (rest.findAny().isEmpty())
                                Files.delete(f);
                        }
                    } else if (!used.contains(f)) {
                        Files.delete(f);
                    }
                } catch (IOException e) {
                    Log.debug("Plugin file %s not deleted yet: %s", f, e.getMessage());
                }
            }
        } catch (IOException e) {
            Log.error("The plugins in %s can't be cleaned up: %s", folder, e.getMessage());
        }
    }

    /**
     * The sources of the installed plugins that work with this version of the program. A plugin whose files are
     * missing or changed is not loaded.
     *
     * @param problems Receives why a plugin isn't loaded, for the user.
     */
    public synchronized List<DataSource> sources(List<String> problems) {
        // Bundled plugins of an older build are updated, if nothing has to be downloaded for it.
        for (PluginDescriptor b : bundled()) {
            if (!outdated(b) || !b.compatible(BuildVersion.VERSION))
                continue;
            if (downloadSize(b) == 0) {
                try {
                    install(b, repository(), QUIET);
                    continue;
                } catch (IOException e) {
                    Log.error("Plugin %s not updated: %s", b.id(), e.getMessage());
                }
            }
            problems.add(I18n.t("plugin.update", b.name(I18n.getLocale())));
        }
        List<DataSource> sources = new ArrayList<>();
        for (PluginDescriptor d : installedPlugins(problems)) {
            String name = d.name(I18n.getLocale());
            if (!d.compatible(BuildVersion.VERSION)) {
                problems.add(I18n.t("plugin.incompatible", name, d.app(), BuildVersion.VERSION));
                continue;
            }
            try {
                PluginClassLoader loader = loaders.get(d.id());
                if (loader == null) {
                    loader = new PluginClassLoader(d.id(), jars(d), Plugins.class.getClassLoader());
                    loaders.put(d.id(), loader);
                }
                for (ServiceLoader.Provider<DataSource> p : ServiceLoader.load(DataSource.class, loader).stream()
                        .toList())
                    // The program's own sources are found through the parent, too.
                    if (p.type().getClassLoader() == loader)
                        sources.add(p.get());
            } catch (IOException | RuntimeException | ServiceConfigurationError e) {
                Log.error("Plugin %s can't be loaded: %s", d.id(), e);
                problems.add(I18n.t("plugin.loadFailed", name, Errors.reason(e)));
            }
        }
        return sources;
    }

    /**
     * The files of an installed plugin, checked against the descriptor.
     */
    private URL[] jars(PluginDescriptor d) throws IOException {
        List<URL> urls = new ArrayList<>();
        List<PluginDescriptor.Artifact> all = new ArrayList<>();
        all.add(d.plugin());
        all.addAll(d.libraries());
        for (PluginDescriptor.Artifact a : all) {
            Path file = a == d.plugin() ? folder.resolve(d.id()).resolve(jarName(a)) : library(a);
            if (!Files.isRegularFile(file) || !sha256(file).equals(a.sha256()))
                throw new IOException(I18n.t("plugin.damaged", file.getFileName()));
            urls.add(file.toUri().toURL());
        }
        return urls.toArray(URL[]::new);
    }

    private Path library(PluginDescriptor.Artifact a) {
        return folder.resolve(REPOSITORY).resolve(a.path());
    }

    private static String jarName(PluginDescriptor.Artifact a) {
        return a.file() != null ? a.file() : a.path().substring(a.path().lastIndexOf('/') + 1);
    }

    static String sha256(Path file) throws IOException {
        MessageDigest digest = digest();
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buffer = new byte[65536];
            for (int n; (n = in.read(buffer)) > 0; )
                digest.update(buffer, 0, n);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
