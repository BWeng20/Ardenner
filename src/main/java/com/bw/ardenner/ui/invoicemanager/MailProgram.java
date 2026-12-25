package com.bw.ardenner.ui.invoicemanager;

import com.bw.ardenner.I18n;
import com.bw.ardenner.Log;
import com.bw.ardenner.invoicemanager.EmailFile;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

import java.awt.Desktop;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Opens an e-mail with a file attached in the program the system has for .eml files: a mailto link can't attach one.
 * The e-mail is only handed over in a temporary file; from then on it is in the mail program.
 */
final class MailProgram {

    private static final String FOLDER = "ardenner-mail-";

    private MailProgram() {
    }

    /**
     * Opens the e-mail. It is not sent. For the parameters see {@link EmailFile#write}.
     *
     * @throws IOException If it can't be written or no program opens it.
     */
    static void open(String from, String to, String subject, String body, Path attachment) throws IOException {
        if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.OPEN))
            throw new IOException(I18n.t("manager.email.noProgram"));
        String name = attachment.getFileName().toString();
        int dot = name.lastIndexOf('.');
        Path email = folder().resolve((dot < 0 ? name : name.substring(0, dot)) + ".eml");
        EmailFile.write(email, from, to, subject, body, attachment);
        Desktop.getDesktop().open(email.toFile());
    }

    /**
     * Makes a simple PDF for a test e-mail, in a temporary folder.
     */
    static Path testPdf() throws IOException {
        Path file = folder().resolve("Ardenner-Test.pdf");
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            try (PDPageContentStream out = new PDPageContentStream(document, page)) {
                out.beginText();
                out.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 16);
                out.newLineAtOffset(70, 750);
                out.showText(I18n.t("manager.email.test.pdf"));
                out.endText();
            }
            document.save(file.toFile());
        }
        return file;
    }

    /**
     * A new temporary folder: an e-mail that is still open may lock its file. The mail program may read the file until
     * the e-mail is sent, so only folders older than a week are deleted.
     */
    private static Path folder() throws IOException {
        Path folder = Files.createTempDirectory(FOLDER);
        long old = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000;
        File[] folders = folder.getParent().toFile().listFiles((dir, name) -> name.startsWith(FOLDER));
        if (folders != null)
            for (File f : folders)
                if (f.lastModified() < old) {
                    File[] files = f.listFiles();
                    if (files != null)
                        for (File e : files)
                            if (!e.delete())
                                Log.debug("Not deleted: %s", e);
                    if (!f.delete())
                        Log.debug("Not deleted: %s", f);
                }
        return folder;
    }
}
