package com.bw.ardenner.model;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class ModifiedFlagTest {

    @Test
    void test_modifiedAfterChangeUntilCleared() {
        PDDocument doc = new PDDocument();
        doc.addPage(new PDPage());
        doc.addPage(new PDPage());
        DocumentProxy proxy = new DocumentProxy(new RenderQueue());
        try {
            proxy.loaderFinished(doc, new MergeOptions());
            Assertions.assertFalse(proxy.isModified(), "loading is no change");

            proxy.rotatePage(1, 90);
            Assertions.assertTrue(proxy.isModified());

            proxy.clearModified();
            Assertions.assertFalse(proxy.isModified());

            proxy.deletePage(2);
            Assertions.assertTrue(proxy.isModified());
        } finally {
            proxy.close();
        }
    }
}
