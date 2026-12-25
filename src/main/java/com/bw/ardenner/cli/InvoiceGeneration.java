package com.bw.ardenner.cli;

import com.bw.ardenner.Errors;
import com.bw.ardenner.I18n;
import com.bw.ardenner.Preferences;
import com.bw.ardenner.PdfStandardProfile;
import com.bw.ardenner.SafeFile;
import com.bw.ardenner.invoice.InvoiceData;
import com.bw.ardenner.invoice.InvoiceDocument;
import com.bw.ardenner.invoice.InvoiceRenderer;
import com.bw.ardenner.invoice.Role;
import com.bw.ardenner.template.model.Layout;
import com.bw.ardenner.template.Problem;
import com.bw.ardenner.template.TemplateCheck;
import com.bw.ardenner.DocumentTypes;
import com.bw.ardenner.template.TemplateFile;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Locale;

/**
 * The CLI command "generate an invoice": renders an invoice XML on a template file ({@link TemplateFile}), attaches the
 * XML and writes the result. Never asks, never changes the template.
 */
public final class InvoiceGeneration {

    /**
     * Exit code: invalid arguments of the command (missing template, unknown value, combination with other options).
     */
    public static final int EXIT_ARGUMENTS = 17;
    /**
     * Exit code: the invoice XML can't be read, or the invoice data is incomplete.
     */
    public static final int EXIT_DATA = 18;
    /**
     * Exit code: the template, the layout or the engine reported errors. No output is written.
     */
    public static final int EXIT_TEMPLATE = 19;
    /**
     * Exit code: the invoice needs more pages than the template has and the source of the following pages is not
     * known (see {@code --continuation}).
     */
    public static final int EXIT_CONTINUATION = 20;

    private InvoiceGeneration() {
    }

    /**
     * Parses the level letter.
     *
     * @param letter a, b or u (any case); null for the level of the setting.
     * @return {@link PdfStandardProfile#PDFA_3A}, {@link PdfStandardProfile#PDFA_3B} or
     * {@link PdfStandardProfile#PDFA_3U}.
     * @throws IllegalArgumentException If it is something else.
     */
    public static PdfStandardProfile parseLevel(String letter) {
        if (letter == null)
            return Preferences.getInstance().getInvoicePdfaLevel();
        return switch (letter.trim().toLowerCase(Locale.ROOT)) {
            case "a" -> PdfStandardProfile.PDFA_3A;
            case "b" -> PdfStandardProfile.PDFA_3B;
            case "u" -> PdfStandardProfile.PDFA_3U;
            default -> throw new IllegalArgumentException(I18n.t("cli.generate.badLevel", letter));
        };
    }

    /**
     * Parses the printed language.
     *
     * @param code de or en (any case); null for the setting of the wizard, the language of the program if there is none.
     * @throws IllegalArgumentException If it is something else.
     */
    public static Locale parseLanguage(String code) {
        if (code == null)
            code = Preferences.getInstance().getString(Preferences.USER_PREF_INVOICE_PRINT_LANGUAGE,
                    I18n.getLocale().getLanguage());
        return switch (code.trim().toLowerCase(Locale.ROOT)) {
            case "de" -> Locale.GERMAN;
            case "en" -> Locale.ENGLISH;
            default -> throw new IllegalArgumentException(I18n.t("cli.generate.badLanguage", code));
        };
    }

    /**
     * Sets the source of the following pages, if the layout has none.
     *
     * @param value template, page1, blank or the name of a PDF file.
     * @throws IllegalArgumentException If it is no source, or the PDF doesn't exist or can't be read.
     */
    static void applyContinuation(Layout layout, String value) {
        if (layout.continuation != null) {
            System.err.println(I18n.t("cli.generate.continuationIgnored", layout.continuation.json));
            return;
        }
        switch (value.trim().toLowerCase(Locale.ROOT)) {
            case "template" -> layout.continuation = Layout.Continuation.TEMPLATE;
            case "page1" -> layout.continuation = Layout.Continuation.PAGE1;
            case "blank" -> layout.continuation = Layout.Continuation.BLANK;
            default -> {
                Path pdf = Paths.get(value);
                if (!value.toLowerCase(Locale.ROOT).endsWith(".pdf"))
                    throw new IllegalArgumentException(I18n.t("cli.generate.badContinuation", value));
                if (!Files.isRegularFile(pdf))
                    throw new IllegalArgumentException(I18n.t("cli.fileMissing", value));
                try {
                    layout.continuationPdf = TemplateFile.firstPage(Files.readAllBytes(pdf));
                } catch (IOException e) {
                    throw new IllegalArgumentException(I18n.t("cli.generate.continuationUnreadable", value,
                            Errors.reason(e)));
                }
                layout.continuation = Layout.Continuation.PDF;
            }
        }
    }

    private static void print(Problem p) {
        StringBuilder sb = new StringBuilder();
        if (p.element() != null || p.page() > 0) {
            sb.append('[');
            if (p.element() != null)
                sb.append(p.element());
            if (p.page() > 0)
                sb.append(p.element() != null ? ", " : "").append(I18n.t("cli.generate.page", p.page()));
            sb.append("] ");
        }
        sb.append(p.message());
        System.err.println(I18n.t(p.severity() == Problem.Severity.ERROR ? "finding.error" : "finding.warning", sb));
    }

    /**
     * Generates the invoice. Messages go to the standard streams.
     *
     * @param template     The template file.
     * @param password     The password of the template, null if it has none.
     * @param continuation The value of {@code --continuation}, null if not given.
     * @param level        The PDF/A-3 level.
     * @param language     The printed language.
     * @return The exit code, 0 for success.
     */
    public static int generate(Path xml, Path template, String password, String continuation,
                               PdfStandardProfile level, Locale language, Path out) throws IOException {
        InvoiceData data;
        try {
            data = InvoiceData.fromXml(Files.readAllBytes(xml));
        } catch (Exception e) {
            System.err.println(I18n.t("cli.generate.xmlFailed", xml, Errors.reason(e)));
            return EXIT_DATA;
        }
        List<InvoiceData.DataProblem> missing = data.check();
        if (!missing.isEmpty()) {
            System.err.println(I18n.t("cli.generate.dataIncomplete"));
            missing.forEach(m -> System.err.println("  " + m.text()));
            return EXIT_DATA;
        }
        for (Role role : Role.values())
            for (String hint : data.hints(role))
                print(new Problem(Problem.Severity.WARNING, hint, null));
        for (String hint : data.hints())
            print(new Problem(Problem.Severity.WARNING, hint, null));

        TemplateFile.Template opened;
        try {
            opened = TemplateFile.read(template, password);
        } catch (InvalidPasswordException e) {
            System.err.println(I18n.t("cli.generate.templatePassword", template));
            return EXIT_TEMPLATE;
        } catch (IOException e) {
            System.err.println(I18n.t("cli.generate.layoutFailed", template, Errors.reason(e)));
            return EXIT_TEMPLATE;
        }
        Layout layout = opened.layout();
        if (!layout.document.equals(InvoiceDocument.ID)) {
            System.err.println(I18n.t("template.check.letterTemplate"));
            return EXIT_TEMPLATE;
        }
        if (continuation != null) {
            try {
                applyContinuation(layout, continuation);
            } catch (IllegalArgumentException e) {
                System.err.println(Errors.reason(e));
                return EXIT_ARGUMENTS;
            }
        }

        List<Problem> problems = DocumentTypes.INVOICE.check(opened.letterhead(), layout);
        problems.stream().filter(p -> p.severity() != Problem.Severity.INFO).forEach(InvoiceGeneration::print);
        if (TemplateCheck.hasErrors(problems))
            return EXIT_TEMPLATE;

        InvoiceRenderer.Generated generated = InvoiceRenderer.generate(opened.letterhead(), layout, data,
                language, level);
        generated.render().problems().stream().filter(p -> p.severity() != Problem.Severity.INFO)
                .forEach(InvoiceGeneration::print);
        if (generated.render().choiceNeeded()) {
            System.err.println(I18n.t("cli.generate.choiceNeeded"));
            return EXIT_CONTINUATION;
        }
        if (generated.pdf() == null)
            return EXIT_TEMPLATE;
        if (!generated.isValid()) {
            generated.validation().findings().forEach(f -> System.err.println(f.line()));
            System.err.println(I18n.t("cli.invoiceInvalid"));
            return 12;
        }
        byte[] pdf = generated.pdf();
        SafeFile.write(out, os -> os.write(pdf));
        System.out.println(I18n.t("cli.generate.done", out, generated.render().pageCount(), level));
        return 0;
    }
}
