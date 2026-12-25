package com.bw.ardenner;

import com.bw.ardenner.ui.InstanceLink;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Start of Ardenner by its launcher (Ardenner.exe, also for PDF files opened by double click). If the program runs
 * already (a PDF window or the Invoice Manager), a start that only opens files hands them to it and ends; everything else goes to
 * {@link Main}.<br>
 * Keep this class small: it must not refer to more than {@link InstanceLink} and {@link Main}, so a start that hands
 * over loads nothing else of the program (no language, no command line parser, no user interface). The command line
 * launcher (Ardenner-cli.exe) starts {@link Main} directly and never hands over.
 */
public final class ArdennerLauncher {

    private ArdennerLauncher() {
    }

    public static void main(String[] args) {
        List<Path> files = uiFiles(args);
        if (files != null && InstanceLink.handOverOrListen(InstanceLink.APP_ARDENNER, files))
            System.exit(0);
        Main.main(args);
    }

    /**
     * The files of a start of the user interface: only file names and "--debug". Must match the rule in
     * {@link Main#call()}. Files that don't exist are left out, as there.
     *
     * @return The files, may be empty; null for a call of the command line.
     */
    static List<Path> uiFiles(String[] args) {
        List<Path> result = new ArrayList<>();
        for (String a : args) {
            if (a.equals("--debug"))
                continue;
            if (a.startsWith("-"))
                return null;
            try {
                Path p = Path.of(a);
                if (Files.exists(p))
                    result.add(p);
            } catch (InvalidPathException e) {
                // The parser of the command line reports it.
                return null;
            }
        }
        return result;
    }
}
