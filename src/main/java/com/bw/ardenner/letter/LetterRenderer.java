package com.bw.ardenner.letter;

import com.bw.ardenner.AboutInfo;
import com.bw.ardenner.BuildVersion;
import com.bw.ardenner.DocumentInformation;
import com.bw.ardenner.I18n;
import com.bw.ardenner.PdfStandardProfile;
import com.bw.ardenner.fonts.ImportedFont;
import com.bw.ardenner.fonts.ImportedFonts;
import com.bw.ardenner.invoice.PrintedParty;
import com.bw.ardenner.template.DocumentContent;
import com.bw.ardenner.template.Problem;
import com.bw.ardenner.template.TemplateEngine;
import com.bw.ardenner.template.TextTemplate;
import com.bw.ardenner.template.model.FieldCatalog;
import com.bw.ardenner.template.model.FieldDef;
import com.bw.ardenner.template.model.Layout;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Turns a letter into what the engine prints ({@link DocumentContent}) and generates the PDF: the pages from the
 * template ({@link TemplateEngine}).
 */
public final class LetterRenderer {

    private LetterRenderer() {
    }

    /**
     * The texts that may contain fields.
     */
    private static final List<String> TEMPLATE_TEXTS = List.of("subject", "salutation", "body", "closing", "signer");

    /**
     * What the engine prints for a letter. A text with an error in its fields is printed as it is, see
     * {@link #check}.
     *
     * @param language The printed language.
     */
    public static DocumentContent content(LetterData d, Locale language) {
        LetterModel m = new LetterModel();
        boolean abroad = PrintedParty.abroad(d.sender, d.recipient);
        m.sender = new PrintedParty(d.sender, false, abroad);
        m.recipient = new PrintedParty(d.recipient, true, abroad);
        m.date = d.date;
        m.yourReference = d.yourReference;
        m.ourReference = d.ourReference;
        FieldCatalog catalog = FieldCatalog.of(LetterDocument.ID);
        DocumentContent c = DocumentContent.of(catalog, m, language);
        // The texts last: their fields are the values above.
        Map<String, String> texts = texts(d);
        Map<String, FieldDef.Format> fields = catalog.textFields();
        for (String id : TEMPLATE_TEXTS) {
            String text = texts.get(id);
            if (text == null || text.isBlank())
                continue;
            try {
                text = TextTemplate.parse(text, fields).fill(c.values, c.dates, c.amounts, language);
            } catch (IllegalArgumentException e) {
                // Printed as it is, the check tells.
            }
            put(c, id, text);
        }
        return c;
    }

    private static Map<String, String> texts(LetterData d) {
        Map<String, String> texts = new HashMap<>();
        texts.put("subject", d.subject);
        texts.put("salutation", d.salutation);
        texts.put("body", d.body);
        texts.put("closing", d.closing);
        texts.put("signer", d.signer);
        return texts;
    }

    private static void put(DocumentContent c, String id, String value) {
        if (value != null && !value.isBlank())
            c.values.put(id, value.strip());
    }

    /**
     * What is wrong with the letter: errors in the fields of its texts, and a recipient without name.
     *
     * @return The messages, empty if there is nothing.
     */
    public static List<String> check(LetterData d) {
        List<String> problems = new ArrayList<>();
        if (d.recipient.fullName() == null)
            problems.add(I18n.t("letter.check.recipient"));
        Map<String, String> texts = texts(d);
        Map<String, FieldDef.Format> fields = FieldCatalog.of(LetterDocument.ID).textFields();
        for (String id : TEMPLATE_TEXTS) {
            String text = texts.get(id);
            if (text == null)
                continue;
            try {
                TextTemplate.parse(text, fields);
            } catch (IllegalArgumentException e) {
                problems.add(I18n.t("letter.check.fields", I18n.t("letter." + id), e.getMessage()));
            }
        }
        return problems;
    }

    /**
     * Makes the pages of a letter with the imported fonts of the user.
     */
    public static TemplateEngine.Result render(byte[] letterhead,
                                               Layout layout,
                                               LetterData data,
                                               Locale language,
                                               PdfStandardProfile profile)
            throws IOException {
        return render(letterhead, layout, data, language, profile, ImportedFonts.fonts());
    }

    /**
     * Makes the pages of a letter (without the attached data, e.g. for a preview). If the letter needs a following
     * page and the template doesn't say where it comes from, it is an empty page.
     */
    public static TemplateEngine.Result render(byte[] letterhead, Layout layout, LetterData data, Locale language,
                                               PdfStandardProfile profile,
                                               List<ImportedFont> fonts) throws IOException {
        DocumentContent content = content(data, language);
        TemplateEngine.Result r = TemplateEngine.render(letterhead, layout, content, language, profile, fonts);
        if (!r.choiceNeeded())
            return r;
        Layout blank = Layout.fromJson(layout.toJson());
        blank.continuation = Layout.Continuation.BLANK;
        r = TemplateEngine.render(letterhead, blank, content, language, profile, fonts);
        List<Problem> problems = new ArrayList<>(r.problems());
        problems.add(new Problem(Problem.Severity.INFO, I18n.t("letter.blankFollowing"), null));
        return new TemplateEngine.Result(r.pdf(), r.pageCount(), problems, false, r.placements(), r.pictures());
    }

    /**
     * The generated letter.
     *
     * @param pdf    The letter, null if the engine reported errors.
     * @param render The result of the engine.
     */
    public record Generated(byte[] pdf, TemplateEngine.Result render) {
    }

    /**
     * Generates a letter: the pages, the document information (title is the subject, author the sender) and the data
     * attached.
     */
    public static Generated generate(byte[] letterhead,
                                     Layout layout,
                                     LetterData data,
                                     Locale language,
                                     PdfStandardProfile profile)
            throws IOException {
        TemplateEngine.Result r = render(letterhead, layout, data, language, profile);
        if (r.hasErrors() || r.pdf() == null)
            return new Generated(null, r);
        return new Generated(finish(r.pdf(), data, language), r);
    }

    /**
     * Writes the document information of a letter. The letter data is not attached: the letter is sent to a customer,
     * see {@link LetterFiles}.
     */
    static byte[] finish(byte[] pdf, LetterData data, Locale language) throws IOException {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            String program = AboutInfo.NAME + " " + BuildVersion.VERSION;
            String subject = content(data, language).values.get("subject");
            String title = subject != null ? subject.replace('\n', ' ') : I18n.t(language, "letter.title");
            DocumentInformation.apply(doc, new DocumentInformation.Values(title, data.sender.fullName(), null, null,
                    program, program));
            ByteArrayOutputStream os = new ByteArrayOutputStream(pdf.length + 8192);
            doc.save(os);
            return os.toByteArray();
        }
    }

}
