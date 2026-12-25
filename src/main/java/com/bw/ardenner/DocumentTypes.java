package com.bw.ardenner;

import com.bw.ardenner.general.GeneralDocument;
import com.bw.ardenner.invoice.InvoiceDocument;
import com.bw.ardenner.letter.LetterDocument;
import com.bw.ardenner.template.BlankTemplate;
import com.bw.ardenner.template.DocumentType;
import com.bw.ardenner.template.model.Layout;

import java.nio.file.Path;
import java.util.List;

/**
 * The kinds of documents the program prints with templates. A new kind is added here.
 */
public final class DocumentTypes {

    public static final InvoiceDocument INVOICE = new InvoiceDocument();
    public static final LetterDocument LETTER = new LetterDocument();
    /**
     * For templates of Ardenner that are no invoice and no letter.
     */
    public static final GeneralDocument GENERAL = new GeneralDocument();

    /**
     * In the order of the menus.
     */
    public static final List<DocumentType> ALL = List.of(INVOICE, LETTER, GENERAL);
    /**
     * The kinds the Invoice Manager makes templates for.
     */
    public static final List<DocumentType> MANAGER = List.of(INVOICE, LETTER);

    private DocumentTypes() {
    }

    /**
     * Loads the kinds, if that has not been done: they make their fields known, see
     * {@link com.bw.ardenner.template.model.FieldCatalog}.
     */
    public static void load() {
        // Calling a static method loads the class.
    }

    /**
     * The kind of document of an id.
     *
     * @return The kind, null if there is none of that id.
     */
    public static DocumentType of(String id) {
        for (DocumentType t : ALL)
            if (t.id.equals(id))
                return t;
        return null;
    }

    /**
     * The kind of document a layout is made for. Layouts are only read for kinds that have fields, so there is one.
     */
    public static DocumentType of(Layout layout) {
        DocumentType t = of(layout.document);
        if (t == null)
            throw new IllegalArgumentException("No kind of document " + layout.document);
        return t;
    }

    /**
     * Checks if a file is the generated template for a page without letterhead of any kind.
     */
    public static boolean isBlank(Path file) {
        for (DocumentType t : ALL)
            if (BlankTemplate.isBlank(t, file))
                return true;
        return false;
    }
}
