package com.bw.ardenner.ui.template;

import com.bw.ardenner.Errors;
import com.bw.ardenner.FolderWatcher;
import com.bw.ardenner.SafeFile;
import com.bw.ardenner.ui.RevealPasswordField;
import com.bw.ardenner.I18n;
import com.bw.ardenner.Log;
import com.bw.ardenner.Preferences;
import com.bw.ardenner.invoicemanager.Business;
import com.bw.ardenner.template.DocumentType;
import com.bw.ardenner.template.TemplateFile;
import com.bw.ardenner.template.model.PageFormat;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;

import javax.swing.JFileChooser;
import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.filechooser.FileSystemView;
import java.awt.Component;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Template files ({@link TemplateFile}) in the UI: their folder, opening them with a password, and the passwords of
 * this session. A password is never stored on disk.
 */
public final class TemplateFiles {

    /**
     * The passwords of the templates opened in this session.
     */
    private static final Map<Path, String> PASSWORDS = new HashMap<>();

    private TemplateFiles() {
    }

    /**
     * The folder of the template files: "Templates" in the folder of the program in the documents of the user. It is
     * fixed when it is first asked for, so it doesn't change with the language.
     */
    public static Path directory() {
        String dir = Preferences.getInstance().getString(Preferences.USER_PREF_TEMPLATE_DIR, null);
        if (dir != null)
            return Path.of(dir);
        Path documents = FileSystemView.getFileSystemView().getDefaultDirectory().toPath();
        Path folder = documents.resolve("Ardenner").resolve(I18n.t("template.folder"));
        Preferences.getInstance().set(Preferences.USER_PREF_TEMPLATE_DIR, folder.toString());
        return folder;
    }

    /**
     * The folder of the template files for a file chooser, created if it doesn't exist. Null if it can't be created.
     */
    static File chooserDirectory() {
        Path folder = directory();
        try {
            SafeFile.createFolder(folder);
            return folder.toFile();
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * The template folders that can't be read and the user knows it, see {@link #ofBusiness}.
     */
    private static final Set<Path> UNREADABLE = new HashSet<>();

    /**
     * The templates of a business to choose from, see {@link Business#templates}. If its folder can't be read, the user
     * is told once, until it can be read again.
     *
     * @param business Null for none.
     */
    public static List<Path> ofBusiness(Component parent, Business business, DocumentType type) {
        if (business == null)
            return List.of();
        Path folder = business.templatesFolder();
        try {
            List<Path> templates = business.templates(type.id);
            UNREADABLE.remove(folder);
            return templates;
        } catch (IOException e) {
            Log.exception(e);
            if (UNREADABLE.add(folder))
                JOptionPane.showMessageDialog(parent, I18n.t("template.folderUnreadable", business.name(),
                        Errors.reason(e)), I18n.t("ui.tab.templates"), JOptionPane.WARNING_MESSAGE);
            return List.of();
        }
    }

    /**
     * The templates in the folder of the templates of the program to choose from, as {@link TemplateFile#isFor} offers
     * them. If it can't be read, the user is told once, as with {@link #ofBusiness}.
     */
    public static List<Path> inFolder(Component parent, DocumentType type) {
        Path folder = directory();
        try {
            List<Path> templates = pdfsIn(folder);
            UNREADABLE.remove(folder);
            templates.removeIf(f -> !TemplateFile.isFor(f, type.id));
            return templates;
        } catch (IOException e) {
            Log.exception(e);
            if (UNREADABLE.add(folder))
                JOptionPane.showMessageDialog(parent, I18n.t("template.folderUnreadable.program", Errors.reason(e)),
                        I18n.t("ui.tab.templates"), JOptionPane.WARNING_MESSAGE);
            return List.of();
        }
    }

    /**
     * The PDF files in a folder, not those in its subfolders. Empty if there is no such folder.
     */
    public static List<Path> pdfsIn(Path folder) throws IOException {
        List<Path> pdfs = new ArrayList<>();
        for (Path file : FolderWatcher.files(folder, false))
            if (file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".pdf"))
                pdfs.add(file.toAbsolutePath().normalize());
        return pdfs;
    }

    /**
     * The password of a template in this session, null if it has none or it wasn't opened.
     */
    public static String password(Path file) {
        return PASSWORDS.get(key(file));
    }

    /**
     * Keeps the password of a template for this session.
     *
     * @param password Null or empty if it has none.
     */
    public static void remember(Path file, String password) {
        if (password == null || password.isEmpty())
            PASSWORDS.remove(key(file));
        else
            PASSWORDS.put(key(file), password);
    }

    private static Path key(Path file) {
        return file.toAbsolutePath().normalize();
    }

    /**
     * Opens a template file. If it has a password that is not known in this session, the user is asked.
     *
     * @return Null if the user cancelled the question for the password.
     * @throws IOException If it can't be read, e.g. {@link TemplateFile.NotATemplateException}.
     */
    public static TemplateFile.Template open(Component parent, Path file) throws IOException {
        String password = password(file);
        boolean wrong = false;
        while (true) {
            try {
                TemplateFile.Template template = TemplateFile.read(file, password);
                remember(file, password);
                return template;
            } catch (InvalidPasswordException e) {
                password = askPassword(parent, I18n.t(wrong ? "template.password.wrong" : "template.password.ask",
                        file.getFileName()));
                if (password == null)
                    return null;
                wrong = true;
            }
        }
    }

    private static String askPassword(Component parent, String message) {
        JPasswordField field = new RevealPasswordField(20);
        // The field gets the focus when the dialog is shown.
        field.addAncestorListener(new javax.swing.event.AncestorListener() {
            @Override
            public void ancestorAdded(javax.swing.event.AncestorEvent event) {
                SwingUtilities.invokeLater(field::requestFocusInWindow);
            }

            @Override
            public void ancestorRemoved(javax.swing.event.AncestorEvent event) {
            }

            @Override
            public void ancestorMoved(javax.swing.event.AncestorEvent event) {
            }
        });
        int answer = JOptionPane.showConfirmDialog(parent, new Object[]{message, field},
                I18n.t("template.password.title"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
        return answer == JOptionPane.OK_OPTION ? new String(field.getPassword()) : null;
    }

    /**
     * Asks for a template file in the folder of the templates.
     *
     * @return Null if the user cancelled.
     */
    public static Path choose(Component parent) {
        return choose(parent, chooserDirectory());
    }

    /**
     * Asks for a template file, starting in a folder, e.g. that of the templates of a business.
     *
     * @return Null if the user cancelled.
     */
    public static Path choose(Component parent, File folder) {
        JFileChooser chooser = new JFileChooser(folder);
        chooser.setFileFilter(new FileNameExtensionFilter(I18n.t("template.files"), "pdf"));
        chooser.setDialogTitle(I18n.t("template.choose"));
        if (chooser.showOpenDialog(parent) != JFileChooser.APPROVE_OPTION)
            return null;
        return chooser.getSelectedFile().toPath().toAbsolutePath();
    }

    /**
     * The name of a paper, e.g. "A4" or "A5 landscape", else its size in mm. Empty if it is not known.
     */
    public static String paper(double width, double height) {
        if (width <= 0 || height <= 0)
            return "";
        for (PageFormat f : PageFormat.values()) {
            if (Math.abs(f.width - width) < 1 && Math.abs(f.height - height) < 1)
                return f.title;
            if (Math.abs(f.height - width) < 1 && Math.abs(f.width - height) < 1)
                return I18n.t("templates.landscape", f.title);
        }
        return String.format("%.0f × %.0f mm", width, height);
    }
}
