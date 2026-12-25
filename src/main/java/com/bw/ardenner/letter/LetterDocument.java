package com.bw.ardenner.letter;

import com.bw.ardenner.template.DocumentContent;
import com.bw.ardenner.template.DocumentType;

import java.util.Locale;

/**
 * The letter as a kind of document: its fields are those of {@link LetterModel}, its layouts and settings are the
 * resources in {@code /documents/letter/}.
 */
public final class LetterDocument extends DocumentType {

    public static final String ID = "letter";

    public LetterDocument() {
        super(ID, LetterModel.class);
    }

    @Override
    public DocumentContent sample(boolean following, int items, Locale language) {
        return LetterRenderer.content(SampleLetter.create(following), language);
    }
}
