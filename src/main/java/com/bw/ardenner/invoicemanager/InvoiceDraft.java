package com.bw.ardenner.invoicemanager;

import com.bw.ardenner.Errors;
import com.bw.ardenner.I18n;
import com.bw.ardenner.JsonFile;
import com.bw.ardenner.Log;
import com.bw.ardenner.invoice.InvoiceData;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/**
 * An invoice that isn't finished, the user goes on with it later: the data and what was chosen in the wizard. It is a
 * file of its own in the folder of the business, see {@link Business#draftsFolder()}. It uses up no invoice number: the
 * one it has is free until another invoice gets it. No UI involved.
 */
public final class InvoiceDraft {

    private static final String FORMAT = "ardenner-invoice-draft";
    private static final int VERSION = 1;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /**
     * The file, null if it isn't stored yet.
     */
    public Path file;
    public LocalDateTime saved = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);
    /**
     * Why the file can't be read, null if it was read. Then there are only the file and its time.
     */
    public String problem;

    public InvoiceData data;
    /**
     * What the data were made from, e.g. "Copy of RE-2026-001". Null if the user entered them new.
     */
    public String source;
    /**
     * True if the number is one the user typed, false if it is the next free one.
     */
    public boolean ownNumber;
    /**
     * True if the date is one the user chose, false if it is the day the invoice was started.
     */
    public boolean ownDate;
    /**
     * Where the pages come from, as the wizard names it, with the template or the PDF. Null for the usual ones.
     */
    public String pages;
    public Path template;
    public Path pdf;
    /**
     * The step of the wizard the user was in.
     */
    public int step;
    /**
     * The recurring invoice whose next one this is, null if none.
     */
    public BusinessSettings.Recurring recurring;

    /**
     * Reads a draft.
     *
     * @param folder The folder of the business.
     * @throws IOException Also if the draft is damaged or from a newer version of the program.
     */
    static InvoiceDraft read(Path file, Path folder) throws IOException {
        ObjectNode n = JsonFile.read(file);
        if (!FORMAT.equals(n.path("format").asText()))
            throw new IOException(I18n.t("draft.invalid", file.getFileName()));
        if (n.path("version").asInt() > VERSION)
            throw new IOException(I18n.t("draft.newerVersion", file.getFileName()));
        InvoiceDraft d = new InvoiceDraft();
        d.file = file;
        try {
            d.saved = LocalDateTime.parse(n.path("saved").asText());
            d.data = InvoiceData.fromDraft(n.path("invoice"));
            d.source = InvoiceCache.text(n, "source");
            d.ownNumber = n.path("ownNumber").asBoolean();
            d.ownDate = n.path("ownDate").asBoolean();
            d.pages = InvoiceCache.text(n, "pages");
            d.template = path(folder, InvoiceCache.text(n, "template"));
            d.pdf = path(folder, InvoiceCache.text(n, "pdf"));
            d.step = n.path("step").asInt();
            JsonNode r = n.path("recurring");
            if (r.isObject())
                d.recurring = new BusinessSettings.Recurring(r.path("invoice").asText(), r.path("months").asInt(),
                        LocalDate.parse(r.path("next").asText()));
        } catch (JsonProcessingException | RuntimeException e) {
            throw new IOException(I18n.t("draft.invalid", file.getFileName()), e);
        }
        return d;
    }

    /**
     * Reads a draft for a list: if that fails it has the reason, see {@link #problem}.
     */
    static InvoiceDraft readEntry(Path file, Path folder) {
        try {
            return read(file, folder);
        } catch (IOException e) {
            Log.debug("Draft %s: %s", file, e.getMessage());
            InvoiceDraft d = new InvoiceDraft();
            d.file = file;
            d.saved = LocalDateTime.ofEpochSecond(file.toFile().lastModified() / 1000, 0,
                    java.time.OffsetDateTime.now().getOffset());
            d.problem = Errors.reason(e);
            return d;
        }
    }

    /**
     * @param folder The folder of the business.
     */
    byte[] toJson(Path folder) throws IOException {
        ObjectNode n = MAPPER.createObjectNode();
        n.put("format", FORMAT);
        n.put("version", VERSION);
        n.put("saved", saved.toString());
        InvoiceCache.put(n, "source", source);
        n.put("ownNumber", ownNumber);
        n.put("ownDate", ownDate);
        InvoiceCache.put(n, "pages", pages);
        InvoiceCache.put(n, "template", text(folder, template));
        InvoiceCache.put(n, "pdf", text(folder, pdf));
        n.put("step", step);
        if (recurring != null)
            n.putObject("recurring").put("invoice", recurring.invoice()).put("months", recurring.months())
                    .put("next", recurring.next().toString());
        n.set("invoice", data.toDraft());
        return MAPPER.writerWithDefaultPrettyPrinter().writeValueAsBytes(n);
    }

    /**
     * A file in the folder of the business is written relative to it: the folder may be at another place on another
     * computer.
     */
    private static String text(Path folder, Path file) {
        if (file == null)
            return null;
        Path f = file.toAbsolutePath().normalize();
        return f.startsWith(folder) ? folder.relativize(f).toString().replace('\\', '/') : f.toString();
    }

    private static Path path(Path folder, String text) {
        try {
            return text == null ? null : folder.resolve(text);
        } catch (InvalidPathException e) {
            // From another operating system.
            Log.debug("Path in a draft: %s", e.getMessage());
            return null;
        }
    }
}
