package com.bw.ardenner.template;

import com.bw.ardenner.template.model.Element;

/**
 * A finding of the template check or of the engine.
 *
 * @param element The name of the element of the layout it refers to (see {@link Element#name()}), null if it refers
 *                to the template or the layout as a whole.
 * @param page    The page of the document it refers to (1-based), 0 if it refers to no page.
 * @param source  The element itself, in the layout that was checked or printed: several elements can have the same
 *                name. Null if it refers to no element.
 */
public record Problem(Severity severity, String message, String element, int page, Element source) {

    public enum Severity {
        /**
         * The document can't be generated.
         */
        ERROR,
        WARNING,
        INFO
    }

    public Problem(Severity severity, String message, String element) {
        this(severity, message, element, 0, null);
    }

    public Problem(Severity severity, String message, Element source, int page) {
        this(severity, message, source.name(), page, source);
    }

    @Override
    public String toString() {
        return severity + ": " + message;
    }
}
