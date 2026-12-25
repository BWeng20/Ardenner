package com.bw.ardenner.template;

import com.bw.ardenner.DocumentTypes;
import com.bw.ardenner.template.model.Layout;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.List;

class TemplateCheckTest {

    @Test
    void test_defaultLayoutFits() throws Exception {
        List<Problem> problems = TemplateCheck.check(TestTemplates.letterhead(false), DocumentTypes.INVOICE.layout(Layout.Form.B));
        Assertions.assertTrue(problems.isEmpty(), problems.toString());
        problems = TemplateCheck.check(TestTemplates.letterhead(false), DocumentTypes.INVOICE.layout(Layout.Form.A));
        Assertions.assertFalse(TemplateCheck.hasErrors(problems), problems.toString());
    }
}
