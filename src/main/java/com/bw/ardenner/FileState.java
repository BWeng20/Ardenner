package com.bw.ardenner;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * The content of files at one time, e.g. when the user opened them. Before they are replaced it tells whether they were
 * changed since: by another program, or on another computer that has the same folder.
 */
public final class FileState {

    private final Path[] files;
    /**
     * The content of each file, null if it isn't there.
     */
    private final byte[][] contents;

    private FileState(Path[] files, byte[][] contents) {
        this.files = files;
        this.contents = contents;
    }

    /**
     * The files as they are now.
     */
    public static FileState of(Path... files) throws IOException {
        return new FileState(files, read(files));
    }

    /**
     * A file that was just written with this content.
     */
    public static FileState written(Path file, byte[] content) {
        return new FileState(new Path[]{file}, new byte[][]{content});
    }

    /**
     * True if one of the files has another content now, is gone, or wasn't there before. The times of the files don't
     * count: a program that syncs folders may change them.
     */
    public boolean isChanged() throws IOException {
        return !Arrays.deepEquals(contents, read(files));
    }

    private static byte[][] read(Path[] files) throws IOException {
        byte[][] contents = new byte[files.length][];
        for (int i = 0; i < files.length; ++i)
            if (Files.exists(files[i]))
                contents[i] = Files.readAllBytes(files[i]);
        return contents;
    }
}
