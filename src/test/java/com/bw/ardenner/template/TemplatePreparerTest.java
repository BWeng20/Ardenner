package com.bw.ardenner.template;

import com.bw.ardenner.PdfStandard;
import com.bw.ardenner.PdfStandardProfile;
import com.bw.ardenner.PdfTagger;
import com.bw.ardenner.PdfaValidator;
import com.bw.ardenner.ValidationResult;
import com.bw.ardenner.fonts.PdfFonts;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.LinkedHashMap;
import java.util.Map;

class TemplatePreparerTest {

    private static Map<String, byte[]> templates() throws Exception {
        Map<String, byte[]> t = new LinkedHashMap<>();
        t.put("plain", TestTemplates.letterhead(false));
        t.put("tagged", TestTemplates.letterhead(true));
        t.put("3a", TestTemplates.letterhead(PdfStandardProfile.PDFA_3A));
        t.put("1b", TestTemplates.letterhead(PdfStandardProfile.PDFA_1B));
        return t;
    }

    private static byte[] save(PDDocument doc) throws Exception {
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        doc.save(os);
        return os.toByteArray();
    }

    private static void assertNoStructure(PDDocument doc, String what) {
        Assertions.assertFalse(PdfTagger.isTagged(doc), what);
        Assertions.assertNull(doc.getDocumentCatalog().getCOSObject().getItem(COSName.STRUCT_TREE_ROOT), what);
        Assertions.assertNull(doc.getDocumentCatalog().getCOSObject().getItem(COSName.MARK_INFO), what);
        for (PDPage page : doc.getPages())
            Assertions.assertFalse(page.getCOSObject().containsKey(COSName.STRUCT_PARENTS), what);
    }

    /**
     * Every start state to every level: the level is declared, the tags are gone, the fonts embedded. With b and u the
     * prepared template is valid already; a needs the formal structure, which the engine adds at the end.
     */
    @Test
    void test_everyTemplateToEveryLevel() throws Exception {
        for (var t : templates().entrySet())
            for (PdfStandardProfile level : TemplatePreparer.LEVELS) {
                String what = t.getKey() + " to " + level;
                try (TemplatePreparer.Prepared prepared = TemplatePreparer.prepare(t.getValue(), null, level)) {
                    PDDocument doc = prepared.document();
                    Assertions.assertEquals(2, prepared.templatePages(), what);
                    Assertions.assertFalse(prepared.continuationPdf(), what);
                    Assertions.assertEquals(level, PdfStandard.profile(doc), what);
                    assertNoStructure(doc, what);
                    Assertions.assertTrue(PdfFonts.list(doc).stream().allMatch(PdfFonts.FontInfo::embedded), what);
                    if (level == PdfStandardProfile.PDFA_3A)
                        PdfTagger.tagPages(doc);
                    ValidationResult v = PdfaValidator.validate(save(doc));
                    Assertions.assertTrue(v.isConform(), what + ": " + v);
                }
            }
    }
}
