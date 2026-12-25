package com.bw.ardenner.invoicemanager;

import com.bw.ardenner.SafeFile;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.Locale;
import java.util.UUID;

/**
 * Writes an e-mail with a file attached as an EML file (RFC 5322), to be opened and sent in a mail program.
 */
public final class EmailFile {

    private static final String EOL = "\r\n";

    /**
     * The most bytes of a text in one encoded word: it may have 75 characters, 12 of them for "=?UTF-8?B?" and "?=".
     */
    private static final int WORD_BYTES = 45;

    private EmailFile() {
    }

    /**
     * Writes the e-mail.
     *
     * @param target     The EML file, replaced if it exists.
     * @param from       The own address, null for none: Thunderbird takes the account with it, else the default one.
     * @param to         The address, null for none.
     * @param attachment The file to attach.
     */
    public static void write(Path target, String from, String to, String subject, String body, Path attachment)
            throws IOException {
        byte[] content = Files.readAllBytes(attachment);
        String name = attachment.getFileName().toString();
        String boundary = "=_" + UUID.randomUUID();
        StringBuilder sb = new StringBuilder();
        // Outlook opens the file as an e-mail to be sent, not as a received one.
        sb.append("X-Unsent: 1").append(EOL);
        sb.append("Date: ").append(DateTimeFormatter.RFC_1123_DATE_TIME.format(ZonedDateTime.now())).append(EOL);
        if (from != null && !from.isBlank())
            sb.append("From: ").append(oneLine(from)).append(EOL);
        if (to != null && !to.isBlank())
            sb.append("To: ").append(oneLine(to)).append(EOL);
        sb.append("Subject: ").append(encoded(oneLine(subject))).append(EOL);
        sb.append("MIME-Version: 1.0").append(EOL);
        sb.append("Content-Type: multipart/mixed; boundary=\"").append(boundary).append('"').append(EOL).append(EOL);

        sb.append("--").append(boundary).append(EOL);
        sb.append("Content-Type: text/plain; charset=UTF-8").append(EOL);
        sb.append("Content-Transfer-Encoding: base64").append(EOL).append(EOL);
        sb.append(base64(body.replaceAll("\\R", EOL).getBytes(StandardCharsets.UTF_8))).append(EOL);

        sb.append("--").append(boundary).append(EOL);
        // "filename*" is the standard for the name (RFC 2231), but Outlook has problems with it: also the simple forms.
        sb.append("Content-Type: ").append(type(name)).append(";").append(EOL)
                .append(" name=\"").append(encoded(name)).append('"').append(EOL);
        sb.append("Content-Transfer-Encoding: base64").append(EOL);
        sb.append("Content-Disposition: attachment;").append(EOL)
                .append(" filename=\"").append(encoded(name)).append("\";").append(EOL).append(" filename*=UTF-8''")
                .append(URLEncoder.encode(name, StandardCharsets.UTF_8).replace("+", "%20").replace("*", "%2A"))
                .append(EOL).append(EOL);
        sb.append(base64(content)).append(EOL);
        sb.append("--").append(boundary).append("--").append(EOL);
        SafeFile.write(target, os -> os.write(sb.toString().getBytes(StandardCharsets.UTF_8)));
    }

    private static String type(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.endsWith(".pdf") ? "application/pdf" : n.endsWith(".xml") ? "application/xml"
                : "application/octet-stream";
    }

    /**
     * A line break would start another header.
     */
    private static String oneLine(String s) {
        return s.replaceAll("\\s+", " ").trim();
    }

    private static String base64(byte[] content) {
        return Base64.getMimeEncoder().encodeToString(content);
    }

    /**
     * The text of a header: as it is if it is short and ASCII, else as encoded words (RFC 2047), one per line.
     */
    private static String encoded(String s) {
        if (s.length() <= 60 && s.chars().allMatch(c -> c >= ' ' && c < 127 && c != '"' && c != '\\')
                && !s.contains("=?"))
            return s;
        StringBuilder sb = new StringBuilder();
        StringBuilder word = new StringBuilder();
        int bytes = 0;
        // A character must not be split between two words.
        for (int c : s.codePoints().toArray()) {
            String character = Character.toString(c);
            int length = character.getBytes(StandardCharsets.UTF_8).length;
            if (bytes + length > WORD_BYTES) {
                sb.append(word(word)).append(EOL).append(' ');
                word.setLength(0);
                bytes = 0;
            }
            word.append(character);
            bytes += length;
        }
        return sb.append(word(word)).toString();
    }

    private static String word(StringBuilder text) {
        return "=?UTF-8?B?" + Base64.getEncoder().encodeToString(text.toString().getBytes(StandardCharsets.UTF_8))
                + "?=";
    }
}
