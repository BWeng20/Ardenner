package com.bw.ardenner.letter;

import com.bw.ardenner.FileState;
import com.bw.ardenner.SafeFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * The data of a letter beside its PDF. A letter is sent to a customer, so its PDF carries nothing that is only for
 * the program: the data of the letter (to change it again, and to list it in the Invoice Manager) is a file of its own
 * next to the PDF, "name.letter.json" for "name.pdf".<br>
 */
public final class LetterFiles {

    private LetterFiles() {
    }

    /**
     * @return The file with the data of the letter in this PDF file, it may not exist.
     */
    public static Path dataFile(Path pdf) {
        String name = pdf.getFileName().toString();
        if (name.toLowerCase(Locale.ROOT).endsWith(".pdf"))
            name = name.substring(0, name.length() - 4);
        return pdf.resolveSibling(name + ".letter.json");
    }

    /**
     * Writes the data of the letter beside its PDF.
     */
    public static void write(Path pdf, LetterData data) throws IOException {
        byte[] json = data.toJson();
        SafeFile.write(dataFile(pdf), os -> os.write(json));
    }

    /**
     * The files of a letter as they are now, see {@link FileState}.
     */
    public static FileState state(Path pdf) throws IOException {
        return FileState.of(pdf, dataFile(pdf));
    }

    /**
     * Reads the data of a letter: from the file beside the PDF.
     *
     * @return The data, null if there is none.
     * @throws IOException If a file can't be read, or the data is damaged ({@link LetterData.LetterException}).
     */
    public static LetterData read(Path pdf) throws IOException {
        Path data = dataFile(pdf);
        if (Files.isRegularFile(data))
            return LetterData.fromJson(Files.readAllBytes(data));
        return null;
    }
}
