package com.bw.ardenner.mailmerge;

import com.bw.ardenner.plugin.PluginDescriptor;
import com.bw.ardenner.plugin.Plugins;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.ServiceLoader;

/**
 * The kinds of data files the mail merge can read, see {@link DataSource}: those of the program and those of the
 * installed plugins ({@link Plugins}).
 */
public final class DataSources {

    private static List<DataSource> all;
    private static List<String> problems = List.of();

    private DataSources() {
    }

    /**
     * All sources, those of the program first.
     */
    public static synchronized List<DataSource> all() {
        if (all == null) {
            List<DataSource> found = new ArrayList<>();
            for (ServiceLoader.Provider<DataSource> p : ServiceLoader.load(DataSource.class,
                    DataSources.class.getClassLoader()).stream().toList())
                // Only those of the program: on the class path of the tests are plugins, they are loaded as plugins.
                if (p.type().getPackageName().equals(DataSources.class.getPackageName()))
                    found.add(p.get());
            List<String> why = new ArrayList<>();
            found.addAll(Plugins.get().sources(why));
            all = List.copyOf(found);
            problems = List.copyOf(why);
        }
        return all;
    }

    /**
     * Why installed plugins were not loaded, for the user; empty if all were.
     */
    public static synchronized List<String> problems() {
        all();
        return problems;
    }

    /**
     * Forgets the sources, after a plugin was installed or removed.
     */
    public static synchronized void reload() {
        all = null;
    }

    /**
     * The source of a file, by its extension.
     *
     * @return The source, null if none reads such files.
     */
    public static DataSource of(Path file) {
        String extension = extension(file);
        for (DataSource s : all())
            if (s.extensions().contains(extension))
                return s;
        return null;
    }

    /**
     * The plugin that would read a file but isn't installed.
     *
     * @return The plugin, null if there is none or a source reads the file.
     */
    public static PluginDescriptor plugin(Path file) {
        if (of(file) != null)
            return null;
        String extension = extension(file);
        for (PluginDescriptor d : Plugins.bundled())
            if (d.extensions().contains(extension) && !Plugins.get().installed(d.id()))
                return d;
        return null;
    }

    /**
     * The extensions of all sources and of the plugins that can be installed, e.g. for a file chooser.
     */
    public static List<String> extensions() {
        List<String> extensions = new ArrayList<>();
        for (DataSource s : all())
            extensions.addAll(s.extensions());
        for (PluginDescriptor d : Plugins.bundled())
            for (String e : d.extensions())
                if (!extensions.contains(e))
                    extensions.add(e);
        return extensions;
    }

    private static String extension(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1);
    }
}
