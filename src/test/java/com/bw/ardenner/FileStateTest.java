package com.bw.ardenner;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;

/**
 * Tests that files that were changed since they were opened are noticed.
 */
class FileStateTest {

    @Test
    void onlyAnotherContentIsAChange(@TempDir Path dir) throws Exception {
        Path pdf = Files.writeString(dir.resolve("a.pdf"), "pdf"), data = dir.resolve("a.json");
        FileState opened = FileState.of(pdf, data);
        Assertions.assertFalse(opened.isChanged());

        // Written again by a program that syncs the folder.
        Files.writeString(pdf, "pdf");
        Files.setLastModifiedTime(pdf, FileTime.fromMillis(0));
        Assertions.assertFalse(opened.isChanged());
        Files.writeString(pdf, "PDF");
        Assertions.assertTrue(opened.isChanged());

        // The other file comes later, then the first one is gone.
        opened = FileState.of(pdf, data);
        Files.writeString(data, "{}");
        Assertions.assertTrue(opened.isChanged());
        opened = FileState.of(pdf, data);
        Files.delete(pdf);
        Assertions.assertTrue(opened.isChanged());

        // What was just written is known without reading it again.
        Files.writeString(data, "new");
        Assertions.assertFalse(FileState.written(data, "new".getBytes()).isChanged());
    }
}
