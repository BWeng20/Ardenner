package com.bw.ardenner.template;

import com.bw.ardenner.template.model.Layout;

import java.io.IOException;
import java.nio.file.Path;

/**
 * The answer to the question "The document needs more than one page, the template has one": where do the following
 * pages come from. No UI involved, the dialog belongs to the wizard.
 */
public final class ContinuationChoice {

    private ContinuationChoice() {
    }

    /**
     * Sets the source of the following pages in the layout (in memory).
     *
     * @param source     {@link Layout.Continuation#PAGE1}, {@link Layout.Continuation#BLANK} or
     *                   {@link Layout.Continuation#PDF}.
     * @param pdf        The PDF whose first page is used, only for {@link Layout.Continuation#PDF}.
     * @param letterhead The pages of the template, see {@link TemplateFile.Template#letterhead()}.
     */
    public static void apply(Layout layout, Layout.Continuation source, byte[] pdf, byte[] letterhead)
            throws IOException {
        if (source == Layout.Continuation.PDF && pdf == null)
            throw new IllegalArgumentException("A PDF is needed");
        new PaperSetup(layout, letterhead, BlankTemplate.isEmpty(letterhead)).setContinuation(source, pdf);
    }

    /**
     * Sets the source in the template file, so the question is not asked again. The file is read for it: it may have
     * been changed since the template was opened, e.g. on another computer.
     *
     * @param file     The template file.
     * @param password The password of the template, null if it has none.
     */
    public static void remember(Path file, String password, Layout.Continuation source, byte[] pdf)
            throws IOException {
        TemplateFile.Template template = TemplateFile.read(file, password);
        apply(template.layout(), source, pdf, template.letterhead());
        TemplateFile.write(file, template.letterhead(), template.layout(), password);
    }
}
