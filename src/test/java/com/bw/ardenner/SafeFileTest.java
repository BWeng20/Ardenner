package com.bw.ardenner;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

class SafeFileTest {

    @TempDir
    Path dir;

    @Test
    void failure_keepsExistingFile() throws IOException {
        Path file = dir.resolve("existing.txt");
        Files.writeString(file, "old");
        Assertions.assertThrows(IOException.class, () -> SafeFile.write(file, os -> {
            os.write("partial".getBytes(StandardCharsets.UTF_8));
            throw new IOException("failed");
        }));
        Assertions.assertEquals("old", Files.readString(file));
        assertNoTempFiles();
    }

    @Test
    void failure_saysWhy() throws IOException {
        Path file = dir.resolve("existing.txt");
        Files.writeString(file, "old");
        Assertions.assertTrue(file.toFile().setReadOnly());
        Assertions.assertEquals(I18n.t("file.readOnly", "existing.txt"), failure(file));
        Assertions.assertTrue(file.toFile().setWritable(true));
        Assertions.assertEquals("old", Files.readString(file));
        Path folder = dir.resolve("missing");
        Assertions.assertEquals(I18n.t("file.noFolder", folder), failure(folder.resolve("new.txt")));
        assertNoTempFiles();
    }

    /**
     * Only Windows refuses to replace a file another program has open, and it only gives the names of the files.
     */
    @Test
    @EnabledOnOs(OS.WINDOWS)
    void openFile_saysWhy() throws IOException {
        Path file = dir.resolve("existing.txt");
        Files.writeString(file, "old");
        try (RandomAccessFile open = new RandomAccessFile(file.toFile(), "r")) {
            Assertions.assertEquals(I18n.t("file.inUse", "existing.txt"), failure(file));
        }
        Assertions.assertEquals("old", Files.readString(file));
        assertNoTempFiles();
    }

    /**
     * What is written is the user's own, as a new file of any other program: it takes over no permissions of the file it
     * replaces. A link still leads to it.
     */
    @Test
    @EnabledOnOs(OS.LINUX)
    void write_keepsLinks_notPermissions() throws IOException {
        Path file = dir.resolve("existing.txt"), link = dir.resolve("link.txt");
        Files.writeString(file, "old");
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rwx------"));
        Files.createSymbolicLink(link, file.getFileName());
        SafeFile.write(link, os -> os.write("new".getBytes(StandardCharsets.UTF_8)));
        Assertions.assertTrue(Files.isSymbolicLink(link));
        Assertions.assertEquals("new", Files.readString(file));
        Path created = dir.resolve("new.txt"), other = dir.resolve("other.txt");
        SafeFile.write(created, os -> os.write(1));
        Files.writeString(other, "x");
        Assertions.assertEquals(Files.getPosixFilePermissions(other), Files.getPosixFilePermissions(file));
        Assertions.assertEquals(Files.getPosixFilePermissions(other), Files.getPosixFilePermissions(created));
        assertNoTempFiles();
    }

    private static String failure(Path file) {
        return Assertions.assertThrows(IOException.class, () -> SafeFile.write(file, os -> os.write(1))).getMessage();
    }

    private void assertNoTempFiles() {
        try (var files = Files.list(dir)) {
            Assertions.assertTrue(files.noneMatch(f -> f.getFileName().toString().endsWith(".tmp")), "temp file left");
        } catch (IOException e) {
            Assertions.fail(e);
        }
    }
}
