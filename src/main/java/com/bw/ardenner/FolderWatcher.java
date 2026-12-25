package com.bw.ardenner;

import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitOption;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.DosFileAttributes;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Watches a folder, and its subfolders if wanted, and runs an action when files in it were added, removed or changed.
 * <p>
 * It looks every {@link #INTERVAL_MS} whether the {@link #signature} of the folder changed: the names, sizes and times
 * of its files. Polling works the same on every system and also on network drives, where another computer may change
 * the files, and it keeps no folder open. The notification services of the systems don't: macOS has none for Java (the
 * JDK polls there itself), Linux doesn't see changes made by other computers on a network drive, and on Windows a
 * watched folder keeps its parent from being renamed.
 * <p>
 * Hidden files and folders don't count, see {@link #isHidden}: e.g. a lock or a cache the program writes itself. A
 * folder that appears or is removed counts as a change.
 * <p>
 * The action runs in the thread of the watcher; an action that changes the UI passes itself to the event thread. A
 * watcher is started once and stopped once; to watch again, make a new one.
 */
public final class FolderWatcher {

    /**
     * How often the folder is looked at, in milliseconds.
     */
    public static final long INTERVAL_MS = 6000;

    private final Path folder;
    private final boolean subfolders;
    private final long interval;
    private final Runnable action;
    private Thread thread;
    private volatile boolean stopped;

    /**
     * @param folder     The folder.
     * @param subfolders True to watch the subfolders, and theirs, as well.
     * @param action     What runs after changes.
     */
    public FolderWatcher(Path folder, boolean subfolders, Runnable action) {
        this(folder, subfolders, INTERVAL_MS, action);
    }

    /**
     * A watcher that looks more often, for tests.
     */
    FolderWatcher(Path folder, boolean subfolders, long interval, Runnable action) {
        this.folder = folder.toAbsolutePath().normalize();
        this.subfolders = subfolders;
        this.interval = interval;
        this.action = action;
    }

    /**
     * True if a file or folder is hidden: its name starts with "." or "~", e.g. a lock, a cache or the temporary file
     * of an office program.
     */
    public static boolean isHidden(Path file) {
        Path name = file.getFileName();
        if (name == null)
            return false;
        String text = name.toString();
        return text.startsWith(".") || text.startsWith("~");
    }

    /**
     * The files in a folder that aren't hidden, sorted by path.
     *
     * @param subfolders True for the files in the subfolders as well, except in hidden ones.
     * @return The files, empty if the folder doesn't exist.
     * @throws IOException Also if a subfolder can't be read: its files would be missing and nobody would know.
     */
    public static List<Path> files(Path folder, boolean subfolders) throws IOException {
        Map<Path, IOException> failed = new LinkedHashMap<>();
        List<Path> files = files(folder, subfolders, false, failed);
        for (IOException e : failed.values())
            throw e;
        return files;
    }

    /**
     * The files in a folder, sorted by path.
     *
     * @param hidden True for hidden files and those in hidden subfolders as well.
     * @param failed Receives the folders that can't be read, with the reason, and the links that lead to nothing.
     * @return The files, empty if the folder doesn't exist.
     */
    public static List<Path> files(Path folder, boolean subfolders, boolean hidden, Map<Path, IOException> failed)
            throws IOException {
        Search search = new Search(folder, subfolders, hidden, failed);
        search.walk(folder, subfolders ? Integer.MAX_VALUE : 1);
        search.files.sort(null);
        return search.files;
    }

    /**
     * True for folders of the system nobody can read and that have no documents: those at the top of a drive, and the
     * links to other folders (junctions) Windows has in the folder of a user.
     */
    public static boolean isSystemFolder(Path folder) {
        Path name = folder.getFileName();
        if (name != null && List.of("system volume information", "$recycle.bin", "lost+found")
                .contains(name.toString().toLowerCase(Locale.ROOT)))
            return true;
        try {
            return Files.readAttributes(folder, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS)
                    instanceof DosFileAttributes attrs && attrs.isOther() && attrs.isSystem();
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Collects the files of a folder. A link counts as what it leads to: that way a folder can be somewhere else, e.g.
     * the invoices of a year on another drive. They have the path of the link.
     */
    private static final class Search extends SimpleFileVisitor<Path> {

        private final Path folder;
        private final boolean subfolders;
        private final boolean hidden;
        private final Map<Path, IOException> failed;
        private final List<Path> files = new ArrayList<>();
        /**
         * What is gone through right now: the folder itself and what the links to here lead to, as real paths.
         */
        private final List<Path> inside = new ArrayList<>();

        Search(Path folder, boolean subfolders, boolean hidden, Map<Path, IOException> failed) {
            this.folder = folder;
            this.subfolders = subfolders;
            this.hidden = hidden;
            this.failed = failed;
        }

        void walk(Path start, int depth) throws IOException {
            Files.walkFileTree(start, EnumSet.noneOf(FileVisitOption.class), depth, this);
        }

        private boolean isLeftOut(Path file) {
            return !hidden && !file.equals(folder) && isHidden(file);
        }

        @Override
        public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
            if (isLeftOut(dir))
                return FileVisitResult.SKIP_SUBTREE;
            if (!attrs.isOther())
                return FileVisitResult.CONTINUE;
            // A junction: Windows has these links to folders besides the symbolic links, for Java they are folders.
            follow(dir);
            return FileVisitResult.SKIP_SUBTREE;
        }

        @Override
        public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
            if (attrs.isSymbolicLink())
                follow(file);
            else if (attrs.isRegularFile() && !isLeftOut(file))
                files.add(file);
            return FileVisitResult.CONTINUE;
        }

        @Override
        public FileVisitResult visitFileFailed(Path file, IOException e) {
            // One that isn't there was removed since its folder was listed. With a junction it is the folder it leads to.
            if (e instanceof NoSuchFileException && Files.exists(file, LinkOption.NOFOLLOW_LINKS))
                e = new IOException(I18n.t("file.brokenJunction", file));
            if (!(e instanceof NoSuchFileException) && !isLeftOut(file) && (file.equals(folder) || !isSystemFolder(file)))
                failed.put(file, e);
            return FileVisitResult.CONTINUE;
        }

        @Override
        public FileVisitResult postVisitDirectory(Path dir, IOException e) {
            if (e != null)
                failed.put(dir, e);
            return FileVisitResult.CONTINUE;
        }

        private void follow(Path link) throws IOException {
            boolean start = link.equals(folder);
            if (!start) {
                // Programs have links of their own in hidden folders, even to the whole system.
                for (Path name : folder.relativize(link))
                    if (isHidden(name))
                        return;
            }
            Path target;
            try {
                if (!start && inside.isEmpty())
                    inside.add(folder.toRealPath());
                target = SafeFile.exists(link) ? link.toRealPath() : link;
            } catch (IOException e) {
                failed.put(link, e);
                return;
            }
            // A part of the folder is there already, and with a folder around it everything would begin again.
            for (Path p : inside)
                if (target.startsWith(p) || p.startsWith(target))
                    return;
            if (Files.isRegularFile(target))
                files.add(link);
            if (!Files.isDirectory(target) || !start && !subfolders)
                return;
            List<Path> content = new ArrayList<>();
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(link)) {
                stream.forEach(content::add);
            } catch (IOException e) {
                failed.put(link, e);
                return;
            } catch (DirectoryIteratorException e) {
                failed.put(link, e.getCause());
                return;
            }
            inside.add(target);
            for (Path p : content)
                walk(p, subfolders ? Integer.MAX_VALUE : 0);
            inside.remove(target);
        }
    }

    /**
     * A value that changes when a file of a folder is added, removed or changed, see {@link #files}. Subfolders that
     * can't be read count as empty: so it changes as well when that begins or ends.
     *
     * @return 0 if the folder doesn't exist.
     */
    public static long signature(Path folder, boolean subfolders) {
        if (!Files.isDirectory(folder))
            return 0;
        long value = 17;
        try {
            for (Path f : files(folder, subfolders, false, new HashMap<>())) {
                BasicFileAttributes attrs = Files.readAttributes(f, BasicFileAttributes.class);
                value = 31 * (31 * (31 * value + f.hashCode()) + attrs.size()) + attrs.lastModifiedTime().toMillis();
            }
        } catch (IOException e) {
            // E.g. a file removed while it was looked at: the next look sees the rest.
            Log.debug("Signature of %s: %s", folder, e.getMessage());
        }
        return value;
    }

    /**
     * Starts watching, in a thread of its own that doesn't keep the program running. The folder is looked at first
     * there: what it holds then is the state the changes are compared with.
     */
    public synchronized void start() {
        if (thread != null || stopped)
            return;
        thread = new Thread(this::run, "Folder watcher " + folder);
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * Stops watching. The action doesn't run any more, unless it is running right now.
     */
    public synchronized void stop() {
        stopped = true;
        if (thread != null)
            thread.interrupt();
    }

    private void run() {
        long known = signature(folder, subfolders);
        try {
            while (!stopped) {
                Thread.sleep(interval);
                long now = signature(folder, subfolders);
                if (now != known && !stopped) {
                    known = now;
                    try {
                        action.run();
                    } catch (RuntimeException e) {
                        Log.exception(e);
                    }
                }
            }
        } catch (InterruptedException e) {
            // Stopped.
        }
    }
}
