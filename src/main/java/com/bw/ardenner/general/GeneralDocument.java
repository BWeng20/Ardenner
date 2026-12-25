package com.bw.ardenner.general;

import com.bw.ardenner.template.DocumentContent;
import com.bw.ardenner.template.DocumentType;

import java.time.LocalDate;
import java.util.Locale;

/**
 * The general kind of document, for templates that are no invoice and no letter: its fields are those of
 * {@link GeneralModel}, its layouts and settings are the resources in {@code /documents/general/}.
 */
public final class GeneralDocument extends DocumentType {

    public static final String ID = "general";

    private static final String PARAGRAPH_DE = "Dies ist ein erfundener Text, der zeigt, wie der Text im Textbereich "
            + "fließt. Er geht auf den Folgeseiten weiter, wenn er nicht auf eine Seite passt.";
    private static final String PARAGRAPH_EN = "This is a made-up text that shows how the text flows in the text "
            + "area. It goes on on the following pages if it doesn't fit on one page.";

    public GeneralDocument() {
        super(ID, GeneralModel.class);
    }

    @Override
    public DocumentContent sample(boolean following, int items, Locale language) {
        boolean german = "de".equals(language.getLanguage());
        String paragraph = german ? PARAGRAPH_DE : PARAGRAPH_EN;
        GeneralModel m = new GeneralModel();
        m.date = LocalDate.of(2026, 3, 2);
        m.title = german ? "Titel des Dokuments" : "Title of the document";
        StringBuilder body = new StringBuilder(paragraph);
        for (int i = 0; i < (following ? 24 : 3); ++i)
            body.append("\n\n").append(paragraph);
        m.body = body.toString();
        return DocumentContent.of(fields(), m, language);
    }
}
