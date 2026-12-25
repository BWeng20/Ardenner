package com.bw.ardenner.mailmerge;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A kind of data file a mail merge reads its rows from, e.g. CSV. The sources are found with
 * {@link java.util.ServiceLoader}: those of the program are listed in
 * {@code META-INF/services/com.bw.ardenner.mailmerge.DataSource}; later plugins will add theirs the same way.<br>
 * A source uses nothing of the program but this interface and {@link DataTable}, and it shows nothing itself: what
 * the user can set is described by {@link Option}s, the mail merge dialog shows them.
 */
public interface DataSource {

    /**
     * A setting of a file, e.g. the separator of a CSV file.
     *
     * @param id      The id, the key in the options of {@link #read}.
     * @param label   The name the dialog shows, in the language of the program.
     * @param choices The values that can be chosen.
     * @param value   The value detected in the file, one of the choices.
     */
    record Option(String id, String label, List<Choice> choices, String value) {
    }

    /**
     * A value of an option.
     *
     * @param label The name the dialog shows.
     */
    record Choice(String value, String label) {
    }

    /**
     * The id, e.g. "csv".
     */
    String id();

    /**
     * The name of the kind of file, e.g. "CSV file".
     */
    String name(Locale language);

    /**
     * The extensions of its files in lower case, without the dot, e.g. "csv".
     */
    List<String> extensions();

    /**
     * The settings of a file, with the values detected in it.
     *
     * @param language The language of the labels.
     */
    List<Option> options(Path file, Locale language) throws IOException;

    /**
     * Reads the rows of a file.
     *
     * @param options The values of the options by id; a missing one is detected.
     * @throws IOException If it can't be read, with a message for the user.
     */
    DataTable read(Path file, Map<String, String> options) throws IOException;
}
