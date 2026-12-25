package com.bw.ardenner.ui;

import com.bw.ardenner.Log;
import com.bw.ardenner.Preferences;
import com.bw.ardenner.invoicemanager.InvoiceManagerApp;

import javax.swing.SwingUtilities;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;

/**
 * Hands a second start to the program that runs already, e.g. when a PDF is opened by double click while Ardenner is
 * open: the file opens in the program that is there, no second program starts. Ardenner and Ardenner Invoice Manager are one
 * program: a start of the one while the other runs opens its window in the program that runs. Used by the launchers
 * ({@link com.bw.ardenner.ArdennerLauncher}, {@link com.bw.ardenner.invoicemanager.InvoiceManagerLauncher}) before anything else of
 * the program is loaded.<br>
 * The running program holds a lock file and listens on a Unix domain socket (AF_UNIX, on Windows 10 and later too) in
 * a directory of the user: no network port, and only the user can connect. Each installation (the location of the
 * program code) has a socket of its own, so a build that is started for development doesn't hand over to the
 * installed program.<br>
 * The message is UTF-8 text: the name of the app, the absolute paths of the files, one per line, and an empty line.
 * The answer is {@value #OK}. Requests that come before the first window of the program is there wait for it
 * ({@link #ready()}).
 */
public final class InstanceLink {

    /**
     * The app of the message: the PDF window.
     */
    public static final String APP_ARDENNER = "ardenner";

    /**
     * The app of the message: Ardenner Invoice Manager.
     */
    public static final String APP_INVOICE_MANAGER = "invoices";

    private static final String OK = "OK";
    private static final String UNKNOWN = "UNKNOWN";
    private static final int TIMEOUT_MS = 5000;
    private static final int RETRY_MS = 100;
    /**
     * The path of a Unix domain socket has at most 108 bytes on Linux and Windows, 104 on macOS, the trailing 0
     * included.
     */
    private static final int MAX_SOCKET_PATH_BYTES = 100;

    /**
     * Held while the program runs: other starts see that one runs. The operating system releases it when the
     * program ends, also after a crash. Never read, but it has to be a field: without a reference the lock would be
     * released by the garbage collector.
     */
    @SuppressWarnings({"unused", "FieldCanBeLocal"})
    private static FileLock lock;

    /**
     * The requests that came before the program was {@link #ready()}; guarded by itself.
     */
    private static final List<Runnable> waiting = new ArrayList<>();

    /**
     * True when the first window of the program is there; guarded by {@link #waiting}.
     */
    private static boolean ready;

    private InstanceLink() {
    }

    /**
     * Hands the start of an app to the program that runs already, or makes this start the program that takes the later
     * starts.
     *
     * @param app   {@link #APP_ARDENNER} or {@link #APP_INVOICE_MANAGER}: the program that runs opens its window.
     * @param files The files to open in Ardenner; empty brings the window to the front.
     * @return True if the program that runs took them: this start ends. False if this start opens its window itself, also
     * if the system has no Unix domain sockets (Windows before 10 version 1803): then every start opens its own window.
     */
    public static boolean handOverOrListen(String app, List<Path> files) {
        Path socket;
        try {
            Path dir = directory();
            // One link for all apps of the installation: they run in one program.
            String name = "ardenner-" + Integer.toHexString(codeLocation().hashCode());
            socket = dir.resolve(name + ".sock");
            if (socket.toString().getBytes(StandardCharsets.UTF_8).length > MAX_SOCKET_PATH_BYTES) {
                Log.error("Path too long for the socket of the instance link: %s", socket);
                return false;
            }
            if (!Files.isDirectory(dir)) {
                // On Linux for the user alone, as all in it, see SafeFile (a start that hands over doesn't load it).
                if (dir.getFileSystem().supportedFileAttributeViews().contains("posix"))
                    Files.createDirectories(dir, PosixFilePermissions.asFileAttribute(EnumSet.of(
                            PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE,
                            PosixFilePermission.OWNER_EXECUTE)));
                else
                    Files.createDirectories(dir);
            }
            FileChannel channel = FileChannel.open(dir.resolve(name + ".lock"), StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE);
            FileLock l = channel.tryLock();
            if (l != null) {
                try {
                    listen(socket);
                } catch (IOException | RuntimeException e) {
                    // No lock without a listener: later starts would wait for an answer in vain.
                    channel.close();
                    throw e;
                }
                lock = l;
                return false;
            }
            channel.close();
        } catch (IOException | RuntimeException e) {
            // E.g. UnsupportedOperationException without Unix domain sockets: the program starts anyway.
            Log.error("Can't link to other starts: %s", e);
            return false;
        }
        return send(socket, app, files);
    }

    /**
     * The directory of the socket: short (see {@link #MAX_SOCKET_PATH_BYTES}) and only for the user.
     */
    private static Path directory() {
        // A directory of its own for a check (HandOverCheck in the tests): apart from the Ardenner that runs.
        String own = System.getProperty("ardenner.instance.dir");
        if (own != null && !own.isBlank())
            return Path.of(own);
        if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows")) {
            String local = System.getenv("LOCALAPPDATA");
            if (local != null && !local.isBlank())
                return Path.of(local, "Ardenner");
        } else {
            // Only for the user (0700), and emptied when the user logs out.
            String runtime = System.getenv("XDG_RUNTIME_DIR");
            if (runtime != null && !runtime.isBlank())
                return Path.of(runtime);
        }
        return Preferences.settingsDirectory();
    }

    /**
     * Where the code of the program is, e.g. the jar of the installation or the classes folder of a build.
     */
    private static String codeLocation() {
        try {
            return InstanceLink.class.getProtectionDomain().getCodeSource().getLocation().toString();
        } catch (RuntimeException e) {
            return "";
        }
    }

    // ---------------------------------------------------------------- sending

    /**
     * Sends the files to the running program. It may still be starting: the connection is tried again until the
     * timeout.
     *
     * @return True if it took them.
     */
    private static boolean send(Path socket, String app, List<Path> files) {
        StringBuilder message = new StringBuilder(app).append('\n');
        for (Path f : files)
            message.append(f.toAbsolutePath().normalize()).append('\n');
        message.append('\n');

        long end = System.currentTimeMillis() + TIMEOUT_MS;
        SocketChannel channel = null;
        while (channel == null) {
            try {
                channel = SocketChannel.open(UnixDomainSocketAddress.of(socket));
            } catch (RuntimeException e) {
                // No Unix domain sockets: trying again doesn't help.
                Log.error("Can't link to the running Ardenner: %s", e);
                return false;
            } catch (IOException e) {
                if (System.currentTimeMillis() + RETRY_MS > end) {
                    Log.error("The running Ardenner doesn't answer: %s", e.getMessage());
                    return false;
                }
                try {
                    Thread.sleep(RETRY_MS);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
        }
        Thread watchdog = closeAfter(channel, end - System.currentTimeMillis());
        try (SocketChannel c = channel) {
            ByteBuffer out = StandardCharsets.UTF_8.encode(message.toString());
            while (out.hasRemaining())
                c.write(out);
            return OK.equals(readLine(c));
        } catch (IOException | RuntimeException e) {
            Log.error("The running Ardenner didn't take the files: %s", e.getMessage());
            return false;
        } finally {
            watchdog.interrupt();
        }
    }

    // ---------------------------------------------------------------- listening

    /**
     * The first window of the program is there: the requests that came before are opened now, later ones at once.
     * Called by each app when its window is made; on the event dispatch thread.
     */
    public static void ready() {
        List<Runnable> requests;
        synchronized (waiting) {
            if (ready)
                return;
            ready = true;
            requests = new ArrayList<>(waiting);
            waiting.clear();
        }
        for (Runnable r : requests)
            r.run();
    }

    /**
     * Opens what another start asked for: the files in Ardenner ({@link UI#openFromOtherStart}), or the window of
     * the Invoice Manager ({@link InvoiceManagerApp#show}). On the event dispatch thread.
     */
    private static void open(String app, List<Path> files) {
        if (app.equals(APP_INVOICE_MANAGER))
            InvoiceManagerApp.show();
        else
            UI.openFromOtherStart(files);
    }

    /**
     * Listens for the requests of other starts, see {@link #receive}.
     */
    private static void listen(Path socket) throws IOException {
        // Left behind by a program that ended without cleaning up: the lock says that none runs.
        Files.deleteIfExists(socket);
        ServerSocketChannel server = ServerSocketChannel.open(StandardProtocolFamily.UNIX);
        server.bind(UnixDomainSocketAddress.of(socket));
        try {
            Files.setPosixFilePermissions(socket,
                    EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE));
        } catch (UnsupportedOperationException e) {
            // Windows: the directory of the user is not open for others.
        }
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                server.close();
                Files.deleteIfExists(socket);
            } catch (IOException e) {
                // Deleted by the next start, the lock is free then.
            }
        }));
        Thread thread = new Thread(() -> accept(server), "Ardenner instance link");
        thread.setDaemon(true);
        thread.start();
    }

    private static void accept(ServerSocketChannel server) {
        while (server.isOpen()) {
            try {
                SocketChannel channel = server.accept();
                // A start that doesn't finish its message must not keep the others waiting.
                Thread t = new Thread(() -> receive(channel), "Ardenner instance request");
                t.setDaemon(true);
                t.start();
            } catch (IOException e) {
                if (server.isOpen())
                    Log.debug("Instance link: %s", e.getMessage());
            }
        }
    }

    /**
     * Takes one request, see {@link #open}. Before the program is {@link #ready()} it waits.
     */
    private static void receive(SocketChannel channel) {
        Thread watchdog = closeAfter(channel, TIMEOUT_MS);
        try (SocketChannel c = channel) {
            String requested = readLine(c);
            List<Path> files = new ArrayList<>();
            for (String line = readLine(c); line != null && !line.isEmpty(); line = readLine(c))
                files.add(Path.of(line));
            if (!APP_ARDENNER.equals(requested) && !APP_INVOICE_MANAGER.equals(requested)) {
                write(c, UNKNOWN);
                return;
            }
            Runnable request = () -> open(requested, files);
            synchronized (waiting) {
                if (ready)
                    SwingUtilities.invokeLater(request);
                else
                    waiting.add(request);
            }
            write(c, OK);
        } catch (IOException | RuntimeException e) {
            Log.debug("Request of another start failed: %s", e.getMessage());
        } finally {
            watchdog.interrupt();
        }
    }

    // ---------------------------------------------------------------- helpers

    /**
     * Reads one line, without the line feed; null at the end of the stream. Byte by byte, so nothing of the next
     * line is taken from the channel.
     */
    private static String readLine(SocketChannel channel) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        ByteBuffer b = ByteBuffer.allocate(1);
        while (true) {
            b.clear();
            if (channel.read(b) < 0)
                return line.size() == 0 ? null : line.toString(StandardCharsets.UTF_8);
            byte c = b.get(0);
            if (c == '\n')
                return line.toString(StandardCharsets.UTF_8);
            line.write(c);
        }
    }

    private static void write(SocketChannel channel, String line) throws IOException {
        ByteBuffer out = StandardCharsets.UTF_8.encode(line + "\n");
        while (out.hasRemaining())
            channel.write(out);
    }

    /**
     * Closes the channel after the time, which ends a read or write that waits; interrupt the returned thread to
     * keep the channel open.
     */
    private static Thread closeAfter(SocketChannel channel, long ms) {
        Thread t = new Thread(() -> {
            try {
                Thread.sleep(Math.max(ms, 1));
                channel.close();
            } catch (InterruptedException | IOException e) {
                // Done in time.
            }
        }, "Ardenner instance link timeout");
        t.setDaemon(true);
        t.start();
        return t;
    }
}
