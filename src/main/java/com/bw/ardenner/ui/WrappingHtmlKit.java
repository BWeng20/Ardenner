package com.bw.ardenner.ui;

import javax.swing.SizeRequirements;
import javax.swing.text.Document;
import javax.swing.text.Element;
import javax.swing.text.ParagraphView;
import javax.swing.text.View;
import javax.swing.text.ViewFactory;
import javax.swing.text.html.HTMLEditorKit;

/**
 * HTML whose long words wrap too, e.g. identifiers and paths. With the kit of Swing one of them makes a whole table wider
 * than the component, and all values in it are cut off.
 */
public final class WrappingHtmlKit extends HTMLEditorKit {

    /**
     * The text breaks after spaces, and in longer words where a line of text can break, e.g. after a colon.
     */
    @Override
    public Document createDefaultDocument() {
        Document document = super.createDefaultDocument();
        // Otherwise only at spaces, see GlyphView.getBreaker().
        document.putProperty("multiByte", Boolean.TRUE);
        return document;
    }

    @Override
    public ViewFactory getViewFactory() {
        return new HTMLFactory() {
            @Override
            public View create(Element e) {
                View v = super.create(e);
                if (v instanceof ParagraphView) {
                    v = new javax.swing.text.html.ParagraphView(e) {
                        @Override
                        protected SizeRequirements calculateMinorAxisRequirements(int axis, SizeRequirements r) {
                            SizeRequirements rs = super.calculateMinorAxisRequirements(axis, r);
                            // Not the width of the longest word.
                            rs.minimum = 20;
                            return rs;
                        }
                    };
                }
                return v;
            }
        };
    }
}
