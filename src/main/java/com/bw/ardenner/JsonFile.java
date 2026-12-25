package com.bw.ardenner;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Reads the JSON files the program keeps its data in, e.g. the settings and the contacts of a business.
 */
public final class JsonFile {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private JsonFile() {
    }

    /**
     * The content of a file.
     *
     * @throws IOException If the file isn't there, can't be read or is damaged. The message for the user (see
     *                     {@link Errors#reason}) names the file.
     */
    public static ObjectNode read(Path file) throws IOException {
        byte[] content;
        try {
            content = Files.readAllBytes(file);
        } catch (FileSystemException e) {
            // Has the name of the file.
            throw e;
        } catch (IOException e) {
            // E.g. another program has locked a part of it.
            throw new IOException(I18n.t("file.notReadable", file, Errors.reason(e)), e);
        }
        try {
            if (MAPPER.readTree(content) instanceof ObjectNode root)
                return root;
        } catch (JsonProcessingException e) {
            throw new IOException(I18n.t("file.damaged", file), e);
        }
        throw new IOException(I18n.t("file.damaged", file));
    }
}
