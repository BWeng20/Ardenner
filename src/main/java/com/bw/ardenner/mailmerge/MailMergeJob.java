package com.bw.ardenner.mailmerge;

import com.bw.ardenner.AboutInfo;
import com.bw.ardenner.BuildVersion;
import com.bw.ardenner.DocumentInformation;
import com.bw.ardenner.I18n;
import com.bw.ardenner.PdfStandardProfile;
import com.bw.ardenner.invoice.Party;
import com.bw.ardenner.SafeFile;
import com.bw.ardenner.fonts.ImportedFonts;
import com.bw.ardenner.invoicemanager.Business;
import com.bw.ardenner.letter.LetterData;
import com.bw.ardenner.template.DocumentContent;
import com.bw.ardenner.template.Problem;
import com.bw.ardenner.template.TemplateEngine;
import com.bw.ardenner.template.model.Layout;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Makes the documents of a mail merge, one row after the other ({@link #next()}), so a dialog can show the progress
 * and stop. The files go into the target folder: one file per row and/or one file with all documents. Letters can be
 * stored in a business instead, see {@link #storeIn}. What happens to a row whose values can't be read says
 * {@link Errors}. A row the engine can't print without error is never made: nothing of it is cut off.
 */
public final class MailMergeJob {

    /**
     * What happens to a file of a row that exists already.
     */
    public enum Existing {
        OVERWRITE, SKIP
    }

    /**
     * What happens to rows with values that can't be read, e.g. "1.5" as an amount in German notation.
     */
    public enum Errors {
        /**
         * Nothing is made: the dialog asks {@link #valueErrors()} first. A row the engine can't print stops the
         * job, and no file is written; the files are only written by {@link #finish()}.
         */
        STOP,
        /**
         * The row is not made, the others are.
         */
        SKIP,
        /**
         * The row is made, the fields of these values stay empty; the summary names them.
         */
        EMPTY
    }

    /**
     * Where the documents go.
     *
     * @param folder   The target folder the user chose; null if there is no file to write there, see {@link #storeIn}.
     * @param combined The name of the file with all documents, null for none.
     * @param pattern  The name of the file of a row, see {@link MailMerge#fileName}; null for no files per row.
     * @param duplex   True to start each document of the combined file on an odd page, for printing on both sides.
     */
    public record Output(Path folder, String combined, String pattern, boolean duplex) {
    }

    /**
     * What happened to a row.
     *
     * @param row    The number of the row, from 1.
     * @param file   The file of the row, null if there is none.
     * @param errors Why the row was skipped; empty if it was made.
     * @param notes  Notes of the engine, e.g. that the following pages are empty pages.
     * @param exists True if its file existed and was left as it is.
     */
    public record RowResult(int row, Path file, List<String> errors, List<String> notes, boolean exists) {
        public boolean made() {
            return errors.isEmpty();
        }
    }

    private final byte[] letterhead;
    private final Layout layout;
    private final String title;
    private final DataTable table;
    private final List<Integer> rows;
    private final Map<String, Integer> assignment;
    private final Map<String, String> inputs;
    private final Party sender;
    private final MailMerge.Numbers numbers;
    private final Locale language;
    private final PdfStandardProfile level;
    private final Output output;
    private final LocalDate today;
    /**
     * The file name of each row, null for none.
     */
    private final List<String> names = new ArrayList<>();
    /**
     * The combined file while the documents are written into it, null until the first one. The engine writes all
     * documents into one PDF, so the template pages, fonts and pictures are in it once.
     */
    private TemplateEngine.Target combined;
    /**
     * True if the following pages of the combined file are empty pages, see {@link MailMerge#render}.
     */
    private boolean blankFollowing;
    /**
     * The subjects of the letters in the combined file, as printed; for its document information.
     */
    private final Set<String> subjects = new LinkedHashSet<>();
    /**
     * A document of a row as a temporary file, written by {@link #finish()}.
     *
     * @param file   The file it becomes, null if it goes into the business.
     * @param letter The letter, if it goes into the business.
     */
    private record Pending(Path temp, Path file, LetterData letter) {
    }

    /**
     * With {@link Errors#STOP}: the documents of the rows, written by {@link #finish()}.
     */
    private final List<Pending> pending = new ArrayList<>();
    /**
     * The business the letters are stored in, null for files in the target folder.
     */
    private Business business;
    /**
     * The file name of the template, stored with the letters; null for the empty page.
     */
    private String template;
    private Errors errors = Errors.SKIP;
    /**
     * With {@link Errors#STOP}: the row the engine couldn't print, null if there is none.
     */
    private RowResult failed;
    private Existing existing = Existing.OVERWRITE;
    private int index;
    /**
     * The number of documents in the combined file.
     */
    private int inCombined;
    /**
     * The number of documents that were written, see {@link #written()}.
     */
    private int written;

    /**
     * @param letterhead The pages of the template, see {@link com.bw.ardenner.template.TemplateFile.Template}.
     * @param title      The title of the combined file, e.g. the name of the template.
     * @param rows       The indexes of the rows of the table to make, in their order.
     * @param inputs     The typed values, see {@link MailMerge}.
     * @param sender     The sender of a letter, null for another kind of document.
     * @param language   The printed language.
     */
    public MailMergeJob(byte[] letterhead, Layout layout, String title, DataTable table, List<Integer> rows,
                        Map<String, Integer> assignment, Map<String, String> inputs, Party sender,
                        MailMerge.Numbers numbers, Locale language, PdfStandardProfile level, Output output, LocalDate today) {
        this.letterhead = letterhead;
        this.layout = layout;
        this.title = title;
        this.table = table;
        this.rows = List.copyOf(rows);
        this.assignment = Map.copyOf(assignment);
        this.inputs = Map.copyOf(inputs);
        this.sender = sender;
        this.numbers = numbers;
        this.language = language;
        this.level = level;
        this.output = output;
        this.today = today;
        // The names first: two rows with the same name get a number.
        Set<String> used = new HashSet<>();
        if (output.combined() != null)
            used.add(output.combined().toLowerCase(Locale.ROOT));
        for (int r : this.rows) {
            String name = null;
            if (output.pattern() != null) {
                MailMerge.Row row = row(r);
                name = MailMerge.fileName(output.pattern(), layout, row.content(), language);
                if (name.isEmpty())
                    name = I18n.t("mailmerge.rowFile", r + 1) + ".pdf";
                String stem = name.substring(0, name.length() - 4);
                for (int n = 2; !used.add(name.toLowerCase(Locale.ROOT)); ++n)
                    name = stem + " (" + n + ").pdf";
            }
            names.add(name);
        }
    }

    private MailMerge.Row row(int r) {
        return MailMerge.row(layout, assignment, inputs, sender, table, table.rows().get(r), numbers, language, today);
    }

    /**
     * The files that exist already: of the rows and the combined file.
     */
    public List<Path> existingFiles() {
        List<Path> files = new ArrayList<>();
        if (output.combined() != null && Files.exists(output.folder().resolve(output.combined())))
            files.add(output.folder().resolve(output.combined()));
        for (String name : names)
            if (name != null && Files.exists(output.folder().resolve(name)))
                files.add(output.folder().resolve(name));
        return files;
    }

    /**
     * What happens to the files of rows that exist already. The combined file is always replaced.
     */
    public void setExisting(Existing existing) {
        this.existing = existing;
    }

    /**
     * Stores the letters in a business, as its letters with their data ({@link Business#storeLetter}), instead of
     * files per row in the target folder; the output must have no pattern then. They get the name of a letter of the
     * business, a taken name a number. The combined file still goes into the target folder.
     *
     * @param template The file name of the template, null for the empty page.
     */
    public void storeIn(Business business, String template) {
        if (output.pattern() != null)
            throw new IllegalStateException("Files per row and the business");
        this.business = business;
        this.template = template;
    }

    /**
     * What happens to rows with values that can't be read. Default {@link Errors#SKIP}.
     */
    public void setErrors(Errors errors) {
        this.errors = errors;
    }

    /**
     * The rows with values that can't be read, with their file and the messages.
     */
    public List<RowResult> valueErrors() {
        List<RowResult> results = new ArrayList<>();
        for (int i = 0; i < rows.size(); ++i) {
            MailMerge.Row row = row(rows.get(i));
            if (!row.errors().isEmpty())
                results.add(new RowResult(rows.get(i) + 1, names.get(i) == null ? null
                        : output.folder().resolve(names.get(i)), row.errors(), List.of(), false));
        }
        return results;
    }

    /**
     * With {@link Errors#STOP}: the row that stopped the job, null if none did. Then nothing was written.
     */
    public RowResult failed() {
        return failed;
    }

    /**
     * The number of documents that were written: as files or letters of their own, else into the combined file. Files
     * that existed and were left count, too. With {@link Errors#STOP} and for the combined file nothing is written
     * before {@link #finish()}.
     */
    public int written() {
        return written;
    }

    /**
     * The number of rows to make.
     */
    public int size() {
        return rows.size();
    }

    /**
     * True if a file with all documents was asked for.
     */
    public boolean hasCombined() {
        return output.combined() != null;
    }

    public boolean hasNext() {
        return failed == null && index < rows.size();
    }

    /**
     * Makes the document of the next row.
     *
     * @throws IOException If a file can't be written or the template can't be read: the job can't go on.
     */
    public RowResult next() throws IOException {
        int i = index++;
        int r = rows.get(i);
        String name = names.get(i);
        Path file = name == null ? null : output.folder().resolve(name);
        MailMerge.Row row = row(r);
        List<String> notes = new ArrayList<>();
        if (!row.errors().isEmpty()) {
            if (errors != Errors.EMPTY)
                return stop(new RowResult(r + 1, file, row.errors(), List.of(), false));
            for (String e : row.errors())
                notes.add(I18n.t("mailmerge.summary.emptied", r + 1, e));
        }
        // A file of its own needs its own PDF; the combined file gets the document only if it can be made.
        TemplateEngine.Result result = file == null && business == null ? null
                : MailMerge.render(letterhead, layout, row.content(), language, level);
        if (output.combined() != null && (result == null || !result.hasErrors())) {
            TemplateEngine.Result added = addToCombined(row.content());
            if (!added.hasErrors())
                ++inCombined;
            if (result == null || added.hasErrors())
                result = added;
            else if (row.content().values.get("subject") != null)
                subjects.add(row.content().values.get("subject"));
        }
        List<String> problems = new ArrayList<>();
        for (Problem p : result.problems())
            (p.severity() == Problem.Severity.ERROR ? problems : notes).add(p.message());
        if (result.hasErrors())
            return stop(new RowResult(r + 1, file, problems.isEmpty() ? List.of(I18n.t("mailmerge.notMade"))
                    : problems, notes, false));
        boolean exists = false;
        if (business != null) {
            LetterData letter = row.letter();
            letter.template = template;
            byte[] pdf = finish(result.pdf(), Business.letterName(letter));
            if (errors == Errors.STOP) {
                Path temp = Files.createTempFile("ardenner-mailmerge-", ".pdf");
                Files.write(temp, pdf);
                pending.add(new Pending(temp, null, letter));
            } else {
                file = store(pdf, letter);
                ++written;
            }
        } else if (file != null) {
            byte[] pdf = finish(result.pdf(), name.substring(0, name.length() - 4));
            exists = Files.exists(file);
            if (errors == Errors.STOP) {
                // Written by finish, if no row stops the job.
                Path temp = Files.createTempFile("ardenner-mailmerge-", ".pdf");
                Files.write(temp, pdf);
                pending.add(new Pending(temp, file, null));
            } else {
                if (!exists || existing == Existing.OVERWRITE)
                    SafeFile.write(file, os -> os.write(pdf));
                ++written;
            }
        }
        return new RowResult(r + 1, file, List.of(), notes, exists && existing == Existing.SKIP);
    }

    private Path store(byte[] pdf, LetterData letter) throws IOException {
        return business.storeLetter(pdf, letter, Business.letterName(letter),
                letter.date != null ? letter.date : today);
    }

    /**
     * Writes a document into the combined file; with errors its pages are removed again. With
     * {@link Output#duplex} an empty page comes first if the documents before have an odd number of pages.
     */
    private TemplateEngine.Result addToCombined(DocumentContent content) throws IOException {
        if (combined == null) {
            combined = TemplateEngine.Target.open(letterhead, layout, language, level, ImportedFonts.fonts());
            if (combined.source() == null) {
                // No source of the following pages chosen: empty pages, as for the files of the rows.
                combined.close();
                Layout blank = Layout.fromJson(layout.toJson());
                blank.continuation = Layout.Continuation.BLANK;
                combined = TemplateEngine.Target.open(letterhead, blank, language, level, ImportedFonts.fonts());
                blankFollowing = true;
            }
        }
        int start = combined.pageCount();
        if (output.duplex() && start % 2 == 1)
            combined.addBlankPage();
        TemplateEngine.Result r = TemplateEngine.render(combined, content);
        if (r.hasErrors()) {
            combined.removePages(start);
        } else if (blankFollowing && r.pageCount() > 1) {
            List<Problem> problems = new ArrayList<>(r.problems());
            problems.add(new Problem(Problem.Severity.INFO, I18n.t("mailmerge.blankFollowing"), null));
            r = new TemplateEngine.Result(r.pdf(), r.pageCount(), problems, false, r.placements(), r.pictures());
        }
        return r;
    }

    /**
     * A row that wasn't made: with {@link Errors#STOP} it stops the job.
     */
    private RowResult stop(RowResult result) {
        if (errors == Errors.STOP)
            failed = result;
        return result;
    }

    /**
     * Writes the combined file of the documents made, if there is to be one and a document was made; with
     * {@link Errors#STOP} also the files of the rows. Nothing if a row stopped the job. Removes the temporary files.
     *
     * @return The combined file, null if none was written.
     */
    public Path finish() throws IOException {
        try {
            if (failed != null)
                return null;
            for (Pending p : pending) {
                if (p.file() == null)
                    store(Files.readAllBytes(p.temp()), p.letter());
                else if (!Files.exists(p.file()) || existing == Existing.OVERWRITE)
                    SafeFile.write(p.file(), os -> Files.copy(p.temp(), os));
                ++written;
            }
            if (combined == null || combined.pageCount() == 0)
                return null;
            Path file = output.folder().resolve(output.combined());
            DocumentInformation.apply(combined.document(), new DocumentInformation.Values(title, null,
                    combinedSubject(), null, program(), program()));
            byte[] pdf = combined.save();
            SafeFile.write(file, out -> out.write(pdf));
            if (output.pattern() == null && business == null)
                written = inCombined;
            return file;
        } finally {
            close();
        }
    }

    /**
     * Removes the temporary files and closes the combined file, e.g. if the user stopped.
     */
    public void close() {
        for (Pending p : pending) {
            try {
                Files.deleteIfExists(p.temp());
            } catch (IOException e) {
                // Left in the temporary folder.
            }
        }
        pending.clear();
        if (combined != null) {
            try {
                combined.close();
            } catch (IOException e) {
                // Nothing to keep.
            }
            combined = null;
        }
    }

    /**
     * Writes the document information.
     */
    private static byte[] finish(byte[] pdf, String title) throws IOException {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            DocumentInformation.apply(doc, information(title));
            ByteArrayOutputStream os = new ByteArrayOutputStream(pdf.length + 8192);
            doc.save(os);
            return os.toByteArray();
        }
    }

    private static DocumentInformation.Values information(String title) {
        return new DocumentInformation.Values(title, null, null, null, program(), program());
    }

    private static String program() {
        return AboutInfo.NAME + " " + BuildVersion.VERSION;
    }

    /**
     * The subject of the combined file, e.g. for the letter list of a business: that of its letters if they all have
     * the same, else the typed subject with its fields (e.g. "Offer for {recipient.name}"). Null for none.
     */
    private String combinedSubject() {
        if (subjects.size() == 1)
            return subjects.iterator().next();
        String typed = assignment.getOrDefault("subject", MailMerge.NONE) == MailMerge.INPUT ? inputs.get("subject")
                : null;
        return subjects.isEmpty() || typed == null || typed.isBlank() ? null : typed.strip();
    }
}
