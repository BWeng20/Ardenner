package com.bw.ardenner;

import com.fasterxml.jackson.core.JsonProcessingException;

import java.io.UncheckedIOException;
import java.net.ConnectException;
import java.net.UnknownHostException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.concurrent.ExecutionException;

/**
 * Explains errors to the user.
 */
public final class Errors {

    private Errors() {
    }

    /**
     * Why something failed, for a message to the user. Some errors of the system have only the name of a file or no
     * text at all: for those the kind of the error is put into words.
     *
     * @param error The error, also as a background thread passes it on (in an {@link ExecutionException}).
     */
    public static String reason(Throwable error) {
        Throwable e = error;
        while ((e instanceof ExecutionException || e instanceof UncheckedIOException) && e.getCause() != null)
            e = e.getCause();
        if (e instanceof NoSuchFileException f && f.getFile() != null)
            return I18n.t("file.missing", f.getFile());
        if (e instanceof FileAlreadyExistsException f && f.getFile() != null)
            return I18n.t("file.exists", f.getFile());
        if (e instanceof AccessDeniedException f && f.getFile() != null)
            return I18n.t(Files.isDirectory(Path.of(f.getFile())) ? "file.folderUnreadable" : "file.inUse", f.getFile());
        if (e instanceof JsonProcessingException j && j.getLocation() != null)
            return I18n.t("error.damaged", String.valueOf(j.getLocation().getLineNr()),
                    String.valueOf(j.getLocation().getColumnNr()));
        if (e instanceof UnknownHostException || e instanceof ConnectException)
            return I18n.t("error.noConnection");
        String message = e.getMessage();
        return message == null || message.isBlank() ? e.toString() : message;
    }
}
