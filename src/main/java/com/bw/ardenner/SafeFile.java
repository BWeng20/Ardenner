package com.bw.ardenner;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.UUID;

/**
 * Writes files so that a failure never leaves a broken or empty file behind.<br>
 * The content is written to a temporary file in the same directory, which replaces the target only if
 * writing was successful. An existing target is untouched on failure.<br>
 * A link stays a link, and a write-protected file isn't replaced. Linux does neither by itself.<br>
 * On Linux, what is written is the user's own: it has their group and the permissions the system gives a new file
 * (umask), also if it replaces a file. The content is new, so nothing of the protection of the old file is taken over.
 * Only the files and folders of the settings are always for the user alone.
 */
public final class SafeFile {

    private SafeFile() {
    }

    /**
     * Writes the content.
     */
    @FunctionalInterface
    public interface ContentWriter {
        void write(OutputStream os) throws IOException;
    }

    /**
     * Writes a file.
     *
     * @param target The file to create or replace.
     * @param writer Writes the content. If it throws, the target is not changed.
     * @throws IOException If that fails. When the file can't be made or replaced, the message tells the user why: the
     *                     one of the system often has only the names of the files.
     */
    public static void write(Path target, ContentWriter writer) throws IOException {
        final Path file = linked(target.toAbsolutePath());
        checkWritable(file);
        Path tmp = createTemp(file);
        try {
            try (OutputStream os = new BufferedOutputStream(Files.newOutputStream(tmp))) {
                writer.write(os);
            }
            replace(file, tmp);
            tmp = null;
        } finally {
            if (tmp != null)
                Files.deleteIfExists(tmp);
        }
    }

    /**
     * Deletes a file if it is there. If that isn't allowed, the message says why, as in {@link #write}.
     */
    public static void delete(Path file) throws IOException {
        checkWritable(file);
        try {
            Files.deleteIfExists(file);
        } catch (AccessDeniedException e) {
            throw denied(file, e);
        }
    }

    /**
     * Makes a folder if it isn't there, also those above it. If that isn't allowed, the message says so, as in
     * {@link #write}.
     */
    public static void createFolder(Path folder) throws IOException {
        // Java before version 20 refuses a folder that is a link.
        if (exists(folder) && Files.isDirectory(folder))
            return;
        try {
            // Windows has no such permissions: there a folder has those of the one it is in.
            if (folder.startsWith(Preferences.settingsDirectory())
                    && folder.getFileSystem().supportedFileAttributeViews().contains("posix"))
                Files.createDirectories(folder,
                        PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
            else
                Files.createDirectories(folder);
        } catch (AccessDeniedException e) {
            // Its file is the folder that couldn't be made.
            throw new IOException(I18n.t("file.folderDenied", Path.of(e.getFile()).getParent()), e);
        }
    }

    /**
     * Whether a file or folder is there.
     *
     * @throws IOException If it is a link and what it leads to isn't there, e.g. on a drive that isn't connected: that is
     *                     something that can't be read, it doesn't count as missing.
     */
    public static boolean exists(Path file) throws IOException {
        if (Files.exists(file))
            return true;
        if (Files.isSymbolicLink(file))
            throw new IOException(I18n.t("file.brokenLink", file, Files.readSymbolicLink(file)));
        return false;
    }

    /**
     * The file a link leads to: this one is replaced, the link stays.
     */
    private static Path linked(Path file) throws IOException {
        Path f = file;
        for (int i = 0; i < 40 && Files.isSymbolicLink(f); ++i)
            f = f.resolveSibling(Files.readSymbolicLink(f));
        return f;
    }

    /**
     * On Linux only the folder counts: a write-protected file would be replaced or deleted without a word.
     */
    private static void checkWritable(Path file) throws IOException {
        // Not Files.isWritable: on Windows it can be wrong for files on a network drive.
        if (Files.exists(file) && !file.toFile().canWrite())
            throw new IOException(I18n.t("file.readOnly", file.getFileName()));
    }

    private static Path createTemp(Path file) throws IOException {
        Path folder = file.getParent();
        String name = "." + file.getFileName() + "-";
        try {
            // On Linux only the user can read a file made this way: right for the settings, but a document may be for
            // others too.
            if (file.startsWith(Preferences.settingsDirectory()))
                return Files.createTempFile(folder, name, ".tmp");
            return Files.createFile(folder.resolve(name + UUID.randomUUID().toString().substring(0, 8) + ".tmp"));
        } catch (AccessDeniedException | NoSuchFileException e) {
            throw new IOException(I18n.t(Files.isDirectory(folder) ? "file.folderDenied" : "file.noFolder", folder), e);
        }
    }

    private static void replace(Path file, Path tmp) throws IOException {
        try {
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (AccessDeniedException e) {
            throw denied(file, e);
        }
    }

    private static IOException denied(Path file, AccessDeniedException e) {
        return new IOException(I18n.t("file.inUse", file.getFileName()), e);
    }
}
