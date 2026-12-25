package com.bw.ardenner.invoicemanager;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class EmailFileTest {

    @TempDir
    Path folder;

    /**
     * Subject, text and attachment are read back as they were, and a line break in a value adds no header.
     */
    @Test
    void writesMail() throws Exception {
        byte[] pdf = new byte[5000];
        for (int i = 0; i < pdf.length; ++i)
            pdf[i] = (byte) i;
        Path file = Files.write(folder.resolve("Rechnung Müller+1.pdf"), pdf);
        String subject = "Rechnung für Müller & Söhne über 1.190,00 € – zahlbar in den nächsten vierzehn Tagen 😀";
        String body = "Sehr geehrte Frau Müller,\n\nanbei \"die\" <Rechnung>.\n";
        Path eml = folder.resolve("mail.eml");
        EmailFile.write(eml, "max@example.org\r\nBcc: other@example.org", "erika@example.org\r\nBcc: other@example.org",
                subject, body, file);

        String mail = Files.readString(eml);
        for (String line : mail.split("\r\n"))
            assertTrue(line.length() <= 100 && !line.contains("\n"), line);
        String[] parts = mail.split("\r\n--=_[^\r]*\r\n");
        assertEquals(3, parts.length);
        assertFalse(parts[0].contains("\r\nBcc:"));
        assertTrue(parts[0].contains("\r\nFrom: max@example.org "));
        assertTrue(parts[0].contains("\r\nTo: erika@example.org "));

        String header = parts[0].substring(parts[0].indexOf("Subject: "), parts[0].indexOf("\r\nMIME-Version"));
        Matcher m = Pattern.compile("=\\?UTF-8\\?B\\?([^?]*)\\?=").matcher(header);
        StringBuilder read = new StringBuilder();
        while (m.find()) {
            assertTrue(m.group().length() <= 75);
            read.append(new String(Base64.getDecoder().decode(m.group(1)), StandardCharsets.UTF_8));
        }
        assertEquals(subject, read.toString());
        assertEquals(body.replace("\n", "\r\n"), new String(content(parts[1]), StandardCharsets.UTF_8));
        assertTrue(parts[2].contains(" filename=\"=?UTF-8?B?"));
        assertTrue(parts[2].contains("filename*=UTF-8''Rechnung%20M%C3%BCller%2B1.pdf"));
        assertArrayEquals(pdf, content(parts[2]));
    }

    private static byte[] content(String part) {
        return Base64.getMimeDecoder().decode(part.substring(part.indexOf("\r\n\r\n") + 4));
    }
}
