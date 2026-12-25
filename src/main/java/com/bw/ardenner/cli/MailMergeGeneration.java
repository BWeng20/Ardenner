package com.bw.ardenner.cli;

import com.bw.ardenner.Errors;
import com.bw.ardenner.I18n;
import com.bw.ardenner.PdfStandardProfile;
import com.bw.ardenner.Preferences;
import com.bw.ardenner.invoice.InvoiceData;
import com.bw.ardenner.invoice.Party;
import com.bw.ardenner.invoice.Role;
import com.bw.ardenner.invoicemanager.Business;
import com.bw.ardenner.letter.LetterDocument;
import com.bw.ardenner.mailmerge.DataSource;
import com.bw.ardenner.mailmerge.DataSources;
import com.bw.ardenner.mailmerge.DataTable;
import com.bw.ardenner.mailmerge.MailMerge;
import com.bw.ardenner.mailmerge.MailMergeJob;
import com.bw.ardenner.mailmerge.MailMergeSettings;
import com.bw.ardenner.plugin.PluginDescriptor;
import com.bw.ardenner.plugin.Plugins;
import com.bw.ardenner.template.TemplateFile;
import com.bw.ardenner.template.model.FieldDef;
import com.bw.ardenner.template.model.Layout;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The CLI command "mail merge": one document per row of a data file on a template, as in the dialog. The columns are
 * those remembered for the template in the dialog or matched by name, the typed values those remembered or given
 * with {@code --set}. Never asks: files that exist are an error unless {@code --existing} says what to do.
 */
public final class MailMergeGeneration {

    /**
     * Exit code: rows were skipped because of errors; the other documents were made.
     */
    public static final int EXIT_ROWS = 21;
    /**
     * Exit code: files exist already and {@code --existing} is not given. Nothing is written.
     */
    public static final int EXIT_EXISTING = 22;

    /**
     * The PDF/A level of the documents, as in the dialog.
     */
    private static final PdfStandardProfile LEVEL = PdfStandardProfile.PDFA_3U;

    /**
     * What the command line says.
     *
     * @param template    The template file.
     * @param password    The password of the template, null if it has none.
     * @param data        The data file.
     * @param dataOptions Options of the source by id, e.g. sheet=Mitglieder; the value or the label of a choice.
     * @param folder      The target folder; it must exist.
     * @param pattern     The name of the file of a row; null for none if there is a combined file, else the one
     *                    the dialog proposes ({@link MailMerge#defaultPattern}).
     * @param combined    The name of the file with all documents, null for none.
     * @param duplex      True to start each document of the combined file on an odd page.
     * @param columns     Field id → name of a column, beside those remembered or matched.
     * @param values      Field id → typed value, for all rows.
     * @param errors      stop, skip or empty; null for skip.
     * @param existing    overwrite or skip; null to stop if files exist.
     * @param numbers     de or en, how numbers and dates are written in the data; null for the language of the
     *                    program.
     * @param language    The printed language.
     * @param business    The name of the business whose own data is the sender of a letter; null for the default.
     * @param rows        The rows to print, see {@link MailMerge#rows}; null for all.
     */
    public record Request(Path template, String password, Path data, Map<String, String> dataOptions, Path folder,
                          String pattern, String combined, boolean duplex, Map<String, String> columns,
                          Map<String, String> values, String errors, String existing, String numbers,
                          Locale language, String business, String rows) {
    }

    private MailMergeGeneration() {
    }

    /**
     * Parses field=value.
     *
     * @throws IllegalArgumentException If there is no "=".
     */
    public static Map<String, String> pairs(List<String> arguments, String option) {
        Map<String, String> map = new LinkedHashMap<>();
        for (String a : arguments) {
            int eq = a.indexOf('=');
            if (eq <= 0)
                throw new IllegalArgumentException(I18n.t("cli.mailmerge.badPair", option, a));
            map.put(a.substring(0, eq).strip(), a.substring(eq + 1));
        }
        return map;
    }

    /**
     * Makes the documents. Messages go to the standard streams.
     *
     * @return The exit code, 0 for success.
     */
    public static int generate(Request r) throws IOException {
        MailMergeJob.Errors errorMode;
        MailMergeJob.Existing existingMode;
        MailMerge.Numbers numbers;
        try {
            errorMode = r.errors == null ? MailMergeJob.Errors.SKIP : switch (r.errors.toLowerCase(Locale.ROOT)) {
                case "stop" -> MailMergeJob.Errors.STOP;
                case "skip" -> MailMergeJob.Errors.SKIP;
                case "empty" -> MailMergeJob.Errors.EMPTY;
                default -> throw new IllegalArgumentException(I18n.t("cli.mailmerge.badValue", "--errors", r.errors,
                        "stop, skip, empty"));
            };
            existingMode = r.existing == null ? null : switch (r.existing.toLowerCase(Locale.ROOT)) {
                case "overwrite" -> MailMergeJob.Existing.OVERWRITE;
                case "skip" -> MailMergeJob.Existing.SKIP;
                default -> throw new IllegalArgumentException(I18n.t("cli.mailmerge.badValue", "--existing",
                        r.existing, "overwrite, skip"));
            };
            String n = r.numbers != null ? r.numbers : I18n.getLocale().getLanguage();
            numbers = switch (n.toLowerCase(Locale.ROOT)) {
                case "de" -> MailMerge.Numbers.GERMAN;
                case "en" -> MailMerge.Numbers.ENGLISH;
                default -> throw new IllegalArgumentException(I18n.t("cli.mailmerge.badValue", "--numbers", n,
                        "de, en"));
            };
        } catch (IllegalArgumentException e) {
            System.err.println(Errors.reason(e));
            return InvoiceGeneration.EXIT_ARGUMENTS;
        }
        if (!Files.isDirectory(r.folder)) {
            System.err.println(I18n.t("mailmerge.folder.missing", r.folder));
            return InvoiceGeneration.EXIT_ARGUMENTS;
        }

        // The template.
        TemplateFile.Template opened;
        try {
            opened = TemplateFile.read(r.template, r.password);
        } catch (InvalidPasswordException e) {
            System.err.println(I18n.t("cli.generate.templatePassword", r.template));
            return InvoiceGeneration.EXIT_TEMPLATE;
        } catch (IOException e) {
            System.err.println(I18n.t("cli.generate.layoutFailed", r.template, Errors.reason(e)));
            return InvoiceGeneration.EXIT_TEMPLATE;
        }
        Layout layout = opened.layout();
        if (!MailMerge.supports(layout.document)) {
            System.err.println(I18n.t("mailmerge.kindNotSupported", r.template));
            return InvoiceGeneration.EXIT_TEMPLATE;
        }

        // The data.
        DataSource source = DataSources.of(r.data);
        if (source == null) {
            PluginDescriptor plugin = DataSources.plugin(r.data);
            System.err.println(plugin != null
                    ? I18n.t("cli.mailmerge.pluginMissing", plugin.name(I18n.getLocale()), plugin.id())
                    : I18n.t("mailmerge.data.unknown", r.data.getFileName()));
            return InvoiceGeneration.EXIT_DATA;
        }
        DataTable table;
        try {
            Map<String, String> options = options(source, r.data, r.dataOptions);
            if (options == null)
                return InvoiceGeneration.EXIT_ARGUMENTS;
            table = source.read(r.data, options);
        } catch (IOException e) {
            System.err.println(I18n.t("mailmerge.data.failed", Errors.reason(e)));
            return InvoiceGeneration.EXIT_DATA;
        }

        // Fields and columns: matched by name, then as remembered, then as given.
        List<FieldDef> fields = MailMerge.fields(layout);
        Map<String, Integer> assignment = new HashMap<>(MailMerge.assign(layout, fields, table.columns()));
        Map<String, String> inputs = new HashMap<>();
        MailMergeSettings.restore(r.template, assignment, inputs, table);
        MailMerge.defaultInputs(layout, r.language).forEach(inputs::putIfAbsent);
        for (Map.Entry<String, String> c : r.columns.entrySet()) {
            if (!known(fields, c.getKey(), layout))
                return InvoiceGeneration.EXIT_ARGUMENTS;
            int column = table.columns().indexOf(c.getValue());
            if (column < 0) {
                System.err.println(I18n.t("cli.mailmerge.noColumn", c.getValue(), String.join(", ",
                        table.columns())));
                return InvoiceGeneration.EXIT_ARGUMENTS;
            }
            assignment.put(c.getKey(), column);
        }
        for (Map.Entry<String, String> v : r.values.entrySet()) {
            if (!known(fields, v.getKey(), layout))
                return InvoiceGeneration.EXIT_ARGUMENTS;
            assignment.put(v.getKey(), MailMerge.INPUT);
            inputs.put(v.getKey(), v.getValue());
        }

        // The sender of a letter.
        Party sender = null;
        if (LetterDocument.ID.equals(layout.document)) {
            sender = sender(r.business);
            if (sender == null)
                return InvoiceGeneration.EXIT_ARGUMENTS;
        }

        String pattern = r.pattern;
        if (pattern == null && r.combined == null)
            pattern = MailMerge.defaultPattern(layout, stem(r.template));
        if (pattern != null) {
            try {
                MailMerge.checkFileName(pattern, layout);
            } catch (IllegalArgumentException e) {
                System.err.println(I18n.t("mailmerge.pattern.error", Errors.reason(e)));
                return InvoiceGeneration.EXIT_ARGUMENTS;
            }
        }
        String combined = r.combined;
        if (combined != null && !combined.toLowerCase(Locale.ROOT).endsWith(".pdf"))
            combined += ".pdf";

        List<Integer> rows = new ArrayList<>();
        if (r.rows != null) {
            try {
                rows = MailMerge.rows(r.rows, table.rows().size());
            } catch (IllegalArgumentException e) {
                System.err.println(Errors.reason(e));
                return InvoiceGeneration.EXIT_ARGUMENTS;
            }
        } else {
            for (int i = 0; i < table.rows().size(); ++i)
                rows.add(i);
        }
        MailMergeJob job = new MailMergeJob(opened.letterhead(), layout, stem(r.template), table, rows, assignment,
                inputs, sender, numbers, r.language, LEVEL,
                new MailMergeJob.Output(r.folder, combined, pattern, r.duplex), LocalDate.now());
        try {
            job.setErrors(errorMode);
            if (errorMode == MailMergeJob.Errors.STOP) {
                List<MailMergeJob.RowResult> wrong = job.valueErrors();
                if (!wrong.isEmpty()) {
                    System.err.println(I18n.t("mailmerge.errors.found", wrong.size()));
                    for (MailMergeJob.RowResult w : wrong)
                        System.err.println("  " + I18n.t("mailmerge.summary.row", w.row(),
                                String.join("; ", w.errors())));
                    return InvoiceGeneration.EXIT_DATA;
                }
            }
            List<Path> existing = job.existingFiles();
            if (!existing.isEmpty()) {
                if (existingMode == null) {
                    System.err.println(I18n.t("cli.mailmerge.existing", existing.size(), r.folder));
                    return EXIT_EXISTING;
                }
                job.setExisting(existingMode);
            }
            int made = 0, skipped = 0, kept = 0;
            Set<String> notes = new HashSet<>();
            while (job.hasNext()) {
                MailMergeJob.RowResult row = job.next();
                if (row.made()) {
                    ++made;
                    if (row.exists())
                        ++kept;
                } else {
                    ++skipped;
                    System.err.println(I18n.t("mailmerge.summary.row", row.row(), String.join("; ", row.errors())));
                }
                // The same for many rows, e.g. about a long sender: once is enough.
                for (String note : row.notes())
                    if (notes.add(note))
                        System.err.println(I18n.t("finding.warning", note));
            }
            Path all = job.finish();
            if (job.failed() != null) {
                System.err.println(I18n.t("mailmerge.summary.nothing", job.failed().row()));
                return InvoiceGeneration.EXIT_DATA;
            }
            System.out.println(I18n.t("mailmerge.summary.made", made, job.size()));
            if (kept > 0)
                System.out.println(I18n.t("mailmerge.summary.kept", kept));
            if (all != null)
                System.out.println(I18n.t("mailmerge.summary.combined", all));
            return skipped > 0 ? EXIT_ROWS : 0;
        } finally {
            job.close();
        }
    }

    /**
     * The options of the source: those it finds in the file, with those given.
     *
     * @return Null if a given option or value isn't one of the source; the message is printed.
     */
    private static Map<String, String> options(DataSource source, Path file, Map<String, String> given)
            throws IOException {
        Map<String, String> values = new HashMap<>();
        List<DataSource.Option> options = source.options(file, I18n.getLocale());
        for (DataSource.Option o : options)
            values.put(o.id(), o.value());
        for (Map.Entry<String, String> g : given.entrySet()) {
            DataSource.Option option = null;
            for (DataSource.Option o : options)
                if (o.id().equalsIgnoreCase(g.getKey()))
                    option = o;
            if (option == null) {
                List<String> ids = new ArrayList<>();
                for (DataSource.Option o : options)
                    ids.add(o.id() + " (" + o.label() + ")");
                System.err.println(I18n.t("cli.mailmerge.noOption", g.getKey(),
                        ids.isEmpty() ? "–" : String.join(", ", ids)));
                return null;
            }
            String value = null;
            List<String> choices = new ArrayList<>();
            for (DataSource.Choice c : option.choices()) {
                if (c.value().equalsIgnoreCase(g.getValue()) || c.label().equalsIgnoreCase(g.getValue()))
                    value = c.value();
                choices.add(c.value().equals(c.label()) ? c.value() : c.value() + " (" + c.label() + ")");
            }
            if (value == null) {
                System.err.println(I18n.t("cli.mailmerge.badValue", option.id(), g.getValue(),
                        String.join(", ", choices)));
                return null;
            }
            values.put(option.id(), value);
        }
        return values;
    }

    /**
     * True if the field is one of the template; else the fields are printed.
     */
    private static boolean known(List<FieldDef> fields, String id, Layout layout) {
        for (FieldDef f : fields)
            if (f.id.equals(id))
                return true;
        System.err.println(I18n.t("cli.mailmerge.noField", id));
        for (FieldDef f : fields)
            System.err.println("  " + f.id + "  " + MailMerge.label(layout, f));
        return false;
    }

    /**
     * The first own data of a business; the business by its name, null for the default.
     *
     * @return Null if there is no such business or its own data can't be read; the message is printed.
     */
    private static Party sender(String name) {
        List<Business> offered = Business.offered();
        // The default business is the last one.
        Business business = name == null && !offered.isEmpty() ? offered.get(offered.size() - 1) : null;
        List<String> names = new ArrayList<>();
        for (Business b : offered) {
            names.add(b.name());
            if (name != null && name.equalsIgnoreCase(b.name()))
                business = b;
        }
        if (business == null) {
            System.err.println(I18n.t("cli.mailmerge.noBusiness", name, String.join(", ", names)));
            // The one that is meant may be among those that can't be read.
            for (String folder : Preferences.getInstance().getBusinesses())
                try {
                    Business.open(Path.of(folder));
                } catch (Exception e) {
                    System.err.println(I18n.t("cli.mailmerge.unreadable", Errors.reason(e)));
                }
            return null;
        }
        try {
            List<Party> identities = InvoiceData.loadParties(business.partiesFile(Role.SELLER), Role.SELLER);
            return identities.isEmpty() ? new Party() : identities.get(0);
        } catch (IOException e) {
            System.err.println(Errors.reason(e));
            return null;
        }
    }

    private static String stem(Path file) {
        String name = file.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    /**
     * Installs a bundled plugin from the repository of the settings, with the progress on the standard output.
     *
     * @return The exit code, 0 for success.
     */
    public static int installPlugin(String id) {
        PluginDescriptor plugin = null;
        List<String> ids = new ArrayList<>();
        for (PluginDescriptor d : Plugins.bundled()) {
            ids.add(d.id());
            if (d.id().equalsIgnoreCase(id))
                plugin = d;
        }
        if (plugin == null) {
            System.err.println(I18n.t("cli.mailmerge.noPlugin", id, String.join(", ", ids)));
            return InvoiceGeneration.EXIT_ARGUMENTS;
        }
        String repository = Plugins.repository();
        System.out.println(I18n.t("plugin.installing", plugin.name(I18n.getLocale()), repository));
        try {
            Plugins.get().install(plugin, repository, new Plugins.Progress() {
                @Override
                public void done(long bytes) {
                }

                @Override
                public boolean canceled() {
                    return false;
                }
            });
        } catch (IOException e) {
            System.err.println(I18n.t("plugin.failed", plugin.name(I18n.getLocale()), Errors.reason(e)));
            return 1;
        }
        System.out.println(I18n.t("cli.mailmerge.pluginInstalled", plugin.name(I18n.getLocale())));
        return 0;
    }
}
