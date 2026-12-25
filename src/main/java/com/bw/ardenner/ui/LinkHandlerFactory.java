package com.bw.ardenner.ui;

import com.bw.ardenner.Errors;
import com.bw.ardenner.I18n;
import com.bw.ardenner.Log;
import com.bw.ardenner.invoicemanager.InvoiceManagerApp;
import com.bw.ardenner.ui.invoicemanager.InvoiceManagerWindow;

import javax.swing.JEditorPane;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.event.HyperlinkEvent;
import java.awt.Component;
import java.awt.Desktop;
import java.awt.Window;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;

/**
 * The links in texts of the program (e.g. in toasts) and the handler for each kind of link, by the protocol of the
 * link:
 * <ul>
 *     <li>{@code folder:} shows a folder in the file viewer of the system, for a file its folder, e.g.
 *     {@code folder:file:///C:/Users/me/Documents/}.</li>
 *     <li>{@code open:} opens a file with the program the system has for it.</li>
 *     <li>{@code edit:} opens a file in the editor the system has for it, else like {@code open:}.</li>
 *     <li>{@code app:} goes to another part of the program: {@code app:tab/attachments} opens a tab of the window,
 *     {@code app:inspector} the PDF Inspector, {@code app:invoice-manager} the Invoice Manager.</li>
 *     <li>{@code email:} creates an e-mail with an invoice or a letter, in the window of the Invoice Manager the link
 *     is in.</li>
 *     <li>{@code http:}, {@code https:} and {@code mailto:} go to the browser and the mail program.</li>
 * </ul>
 * The links are not {@link java.net.URL}s: no handler of {@code java.net} is installed for them, which could only be
 * done once for the whole program, also for the libraries in it. A text gets its links with {@link #link}, a text
 * pane follows them after {@link #install}.
 */
public final class LinkHandlerFactory {

    /**
     * Does what a link says.
     */
    public interface LinkHandler {

        /**
         * @param link   The link, e.g. {@code folder:file:///C:/Users/}.
         * @param source The component the link was clicked in: its window is the one the link is for.
         * @throws IOException If it can't be done, with the reason.
         */
        void open(URI link, Component source) throws IOException;
    }

    private static final Map<String, LinkHandler> HANDLERS = Map.of(
            "folder", new FolderHandler(),
            "open", new OpenHandler(),
            "edit", new EditHandler(),
            "app", new AppHandler(),
            "email", new EmailHandler(),
            "http", new WebHandler(),
            "https", new WebHandler(),
            "mailto", new WebHandler());

    private LinkHandlerFactory() {
    }

    /**
     * @return The handler for the protocol of a link, null if there is none.
     */
    public static LinkHandler handlerFor(URI link) {
        return link.getScheme() == null ? null : HANDLERS.get(link.getScheme().toLowerCase(Locale.ROOT));
    }

    /**
     * Follows a link. What fails is shown to the user.
     *
     * @param href   The link as written in the text.
     * @param source The component it was clicked in.
     */
    public static void open(String href, Component source) {
        try {
            URI link = new URI(href.strip());
            LinkHandler handler = handlerFor(link);
            if (handler == null)
                throw new IOException(I18n.t("link.unknown"));
            handler.open(link, source);
        } catch (Exception e) {
            Log.error("Link %s: %s", href, e.getMessage());
            JOptionPane.showMessageDialog(source, I18n.t("link.failed", href, Errors.reason(e)),
                    I18n.t("link.title"), JOptionPane.WARNING_MESSAGE);
        }
    }

    /**
     * Lets a text pane follow its links when they are clicked.
     */
    public static void install(JEditorPane pane) {
        pane.addHyperlinkListener(e -> {
            if (e.getEventType() == HyperlinkEvent.EventType.ACTIVATED)
                open(e.getDescription(), pane);
        });
    }

    // ------------------------------------------------------------------------------------------------- links

    /**
     * @return The HTML of a link, e.g. {@code <a href="folder:file:///C:/x/">Folder</a>}.
     */
    public static String link(String href, String text) {
        return "<a href=\"" + UI.escapeHtml(href) + "\">" + UI.escapeHtml(text) + "</a>";
    }

    /**
     * @return The link that shows a folder, or the folder of a file.
     */
    public static String folder(Path path) {
        return "folder:" + path.toAbsolutePath().toUri();
    }

    /**
     * @return The link that opens a file with its program.
     */
    public static String open(Path file) {
        return "open:" + file.toAbsolutePath().toUri();
    }

    /**
     * @return The link that opens a file in its editor.
     */
    public static String edit(Path file) {
        return "edit:" + file.toAbsolutePath().toUri();
    }

    /**
     * @param document An invoice or a letter of the business that is open in the window of the link.
     * @return The link that creates an e-mail with it.
     */
    public static String email(Path document) {
        return "email:" + document.toAbsolutePath().toUri();
    }

    /**
     * @param part E.g. {@code tab/attachments}, {@code inspector} or {@code invoice-manager}.
     * @return The link to a part of the program.
     */
    public static String app(String part) {
        return "app:" + part;
    }

    /**
     * @return The file of a link like {@code open:file:///C:/x.pdf}; it must exist.
     */
    private static Path path(URI link) throws IOException {
        Path path;
        try {
            path = Path.of(new URI(link.getRawSchemeSpecificPart()));
        } catch (Exception e) {
            throw new IOException(I18n.t("link.noFile"), e);
        }
        if (!Files.exists(path))
            throw new IOException(I18n.t("link.missing", path.toString()));
        return path;
    }

    private static Desktop desktop(Desktop.Action action) throws IOException {
        if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(action))
            throw new IOException(I18n.t("link.notSupported"));
        return Desktop.getDesktop();
    }

    // ---------------------------------------------------------------------------------------------- handlers

    /**
     * Shows a folder in the file viewer of the system; for a file its folder. The file isn't selected: Java can do that
     * only on some systems.
     */
    static final class FolderHandler implements LinkHandler {
        @Override
        public void open(URI link, Component source) throws IOException {
            Path path = path(link);
            Path folder = Files.isDirectory(path) ? path : path.getParent();
            desktop(Desktop.Action.OPEN).open(folder.toFile());
        }
    }

    /**
     * Opens a file with the program the system has for it.
     */
    static final class OpenHandler implements LinkHandler {
        @Override
        public void open(URI link, Component source) throws IOException {
            desktop(Desktop.Action.OPEN).open(path(link).toFile());
        }
    }

    /**
     * Opens a file in the editor the system has for it. Many kinds of files have none (e.g. PDFs on Windows): they are
     * opened with their program.
     */
    static final class EditHandler implements LinkHandler {
        @Override
        public void open(URI link, Component source) throws IOException {
            Path file = path(link);
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.EDIT)) {
                try {
                    Desktop.getDesktop().edit(file.toFile());
                    return;
                } catch (IOException e) {
                    Log.debug("No editor for %s: %s", file, e.getMessage());
                }
            }
            desktop(Desktop.Action.OPEN).open(file.toFile());
        }
    }

    /**
     * Goes to a part of the program, for the window the link is in.
     */
    static final class AppHandler implements LinkHandler {
        @Override
        public void open(URI link, Component source) throws IOException {
            String part = link.getSchemeSpecificPart();
            if (part.equals("invoice-manager")) {
                InvoiceManagerApp.show();
                return;
            }
            UI ui = toolbox(source);
            if (ui == null)
                throw new IOException(I18n.t("link.noWindow"));
            if (part.startsWith("tab/"))
                ui.openTab(part.substring("tab/".length()));
            else if (part.equals("inspector"))
                ui.showInspector();
            else
                throw new IOException(I18n.t("link.unknown"));
        }

        /**
         * @return The Toolbox window the component is in, null if it is in another window.
         */
        private static UI toolbox(Component source) {
            Window window = source instanceof Window w ? w : SwingUtilities.getWindowAncestor(source);
            for (UI ui : UI.openUIs())
                if (SwingUtilities.getWindowAncestor(ui) == window)
                    return ui;
            return null;
        }
    }

    /**
     * Creates an e-mail with a document of the business, for the window of the Invoice Manager the link is in.
     */
    static final class EmailHandler implements LinkHandler {
        @Override
        public void open(URI link, Component source) throws IOException {
            if (!(SwingUtilities.getWindowAncestor(source) instanceof InvoiceManagerWindow window))
                throw new IOException(I18n.t("link.unknown"));
            window.email(path(link));
        }
    }

    /**
     * Web pages go to the browser, mail addresses to the mail program.
     */
    static final class WebHandler implements LinkHandler {
        @Override
        public void open(URI link, Component source) throws IOException {
            if ("mailto".equalsIgnoreCase(link.getScheme()))
                desktop(Desktop.Action.MAIL).mail(link);
            else
                desktop(Desktop.Action.BROWSE).browse(link);
        }
    }
}
