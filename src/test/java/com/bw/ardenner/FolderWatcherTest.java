package com.bw.ardenner;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FolderWatcherTest {

    /**
     * The interval of the watcher in the test, in milliseconds.
     */
    private static final long INTERVAL = 100;

    /**
     * A folder that doesn't exist yet, appears, and gets files, also in a new subfolder, that are changed and removed:
     * the action runs for each, but not for hidden files and not after the watcher was stopped.
     */
    @Test
    void reportsAddedChangedAndRemovedFiles(@TempDir Path dir) throws Exception {
        Path folder = dir.resolve("business");
        Semaphore runs = new Semaphore(0);
        FolderWatcher watcher = new FolderWatcher(folder, true, INTERVAL, runs::release);
        watcher.start();
        try {
            // The watcher looks at the folder first.
            Thread.sleep(3 * INTERVAL);
            Files.createDirectories(folder);
            assertRuns(runs, "the folder appeared");

            Path file = folder.resolve("a.pdf");
            Files.writeString(file, "1");
            assertRuns(runs, "a file was added");
            Files.writeString(file, "22");
            assertRuns(runs, "the file was changed");
            Files.delete(file);
            assertRuns(runs, "the file was removed");

            Path year = Files.createDirectories(folder.resolve("invoices").resolve("2026"));
            Files.writeString(year.resolve("R-1.pdf"), "1");
            assertRuns(runs, "a file in a new subfolder was added");

            Files.writeString(folder.resolve(".lock"), "me");
            Files.writeString(year.resolve("~$R-1.docx"), "1");
            Files.writeString(Files.createDirectories(folder.resolve(".cache")).resolve("x"), "1");
            assertFalse(runs.tryAcquire(5 * INTERVAL, TimeUnit.MILLISECONDS), "hidden files don't count");
        } finally {
            watcher.stop();
        }
        Files.writeString(folder.resolve("b.pdf"), "1");
        assertFalse(runs.tryAcquire(5 * INTERVAL, TimeUnit.MILLISECONDS), "stopped");
    }

    /**
     * Folders can be links to another place: their files count, each of them once. A link that leads to nothing isn't
     * passed over in silence.
     */
    @Test
    void files_ofLinks(@TempDir Path dir) throws Exception {
        Path invoices = Files.createDirectories(dir.resolve("business/invoices"));
        Path archive = Files.createDirectories(dir.resolve("archive/Old"));
        Files.writeString(Files.createDirectories(invoices.resolve("2026")).resolve("R-3.pdf"), "3");
        Files.writeString(archive.resolve("R-1.pdf"), "1");
        Files.writeString(dir.resolve("archive/R-2.pdf"), "2");
        Path year = link(invoices.resolve("2025"), dir.resolve("archive"));
        // To what is there already, and in a circle.
        Path now = link(invoices.resolve("now"), invoices.resolve("2026"));
        Path back = link(archive.resolve("back"), dir);
        Path link = link(dir.resolve("link"), dir.resolve("business"));
        try {
            assertEquals(List.of("invoices/2025/Old/R-1.pdf", "invoices/2025/R-2.pdf", "invoices/2026/R-3.pdf"),
                    FolderWatcher.files(link, true).stream()
                            .map(f -> link.relativize(f).toString().replace('\\', '/')).toList());

            long before = FolderWatcher.signature(link, true);
            Files.writeString(archive.resolve("R-1.pdf"), "changed");
            assertNotEquals(before, FolderWatcher.signature(link, true), "a change behind the links");

            Files.delete(back);
            Files.move(dir.resolve("archive"), dir.resolve("moved"));
            IOException e = assertThrows(IOException.class, () -> FolderWatcher.files(link, true));
            assertTrue(e.getMessage().contains("2025"), e.getMessage());
        } finally {
            // Only the links: what clears the folder of the test would go through them.
            for (Path l : List.of(back, year, now, link))
                Files.deleteIfExists(l);
        }
    }

    /**
     * Makes a link to a folder. On Windows it is a junction: only an administrator can make symbolic links there.
     */
    private static Path link(Path link, Path target) throws Exception {
        if (!OS.WINDOWS.isCurrentOs())
            return Files.createSymbolicLink(link, target);
        Process p = new ProcessBuilder("cmd", "/c", "mklink", "/J", link.toString(), target.toString())
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        assertEquals(0, p.waitFor(), "mklink");
        return link;
    }

    /**
     * Waits for the action, and then a little, so that the next step is seen as a change of its own.
     */
    private static void assertRuns(Semaphore runs, String what) throws InterruptedException {
        assertTrue(runs.tryAcquire(10, TimeUnit.SECONDS), what);
        Thread.sleep(2 * INTERVAL);
        runs.drainPermits();
    }
}
