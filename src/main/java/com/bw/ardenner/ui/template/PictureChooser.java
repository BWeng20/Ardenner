package com.bw.ardenner.ui.template;

import com.bw.ardenner.Errors;
import com.bw.ardenner.I18n;
import com.bw.ardenner.template.LayoutImages;
import com.bw.ardenner.template.SvgImport;
import com.bw.ardenner.template.model.Layout;
import com.bw.ardenner.template.model.LayoutImage;

import javax.swing.JFileChooser;
import javax.swing.JOptionPane;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.Window;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Lets the user choose a picture outside of the layout editor, e.g. the logo of the own data of a business: a PNG or
 * JPEG as it is, an SVG made a vector picture with {@link SvgImportDialog}.
 */
public final class PictureChooser {

    private PictureChooser() {
    }

    /**
     * @param title The title of the file chooser and of messages.
     * @return The picture, null if none was chosen, the user cancelled, or it can't be used (reported).
     */
    public static LayoutImage choose(Window owner, String title) {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileFilter(new FileNameExtensionFilter(I18n.t("picture.files"), "png", "jpg", "jpeg", "svg",
                "svgz"));
        chooser.setDialogTitle(title);
        if (chooser.showOpenDialog(owner) != JFileChooser.APPROVE_OPTION)
            return null;
        Path file = chooser.getSelectedFile().toPath();
        String name = file.getFileName().toString();
        try {
            if (name.toLowerCase(Locale.ROOT).matches(".*\\.svgz?")) {
                if (Files.size(file) > SvgImport.MAX_BYTES) {
                    JOptionPane.showMessageDialog(owner, I18n.t("svg.tooLarge", SvgImport.MAX_BYTES / (1024 * 1024)),
                            title, JOptionPane.ERROR_MESSAGE);
                    return null;
                }
                return SvgImportDialog.show(owner, name, Files.readAllBytes(file));
            }
            byte[] data = Files.readAllBytes(file);
            if (data.length > Layout.MAX_IMAGE_BYTES) {
                JOptionPane.showMessageDialog(owner, I18n.t("layout.imageTooLarge", name,
                        Layout.MAX_IMAGE_BYTES / (1024 * 1024)), title, JOptionPane.ERROR_MESSAGE);
                return null;
            }
            return LayoutImages.of(name, data);
        } catch (IOException e) {
            JOptionPane.showMessageDialog(owner, Errors.reason(e), title, JOptionPane.ERROR_MESSAGE);
            return null;
        }
    }
}
