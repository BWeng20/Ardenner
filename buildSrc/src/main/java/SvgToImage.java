import com.bw.jtools.shape.Context;
import com.bw.jtools.shape.ShapePainter;
import com.bw.jtools.svg.SVGConverter;
import com.bw.jtools.svg.SVGException;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;

/**
 * Gradle task: converts SVG files to pictures of the same name, e.g. BMP for the WiX dialogs of the installer, which
 * take no SVG, or PNG for the icon of the Linux package. Drawn with jSVGIcon, like the SVGs in the program, so it
 * supports the same SVG. Text is drawn with the fonts installed on the build machine: for the same result everywhere,
 * convert text to paths.
 */
public abstract class SvgToImage extends DefaultTask {

    /**
     * The SVG files.
     */
    @InputFiles
    @PathSensitive(PathSensitivity.NAME_ONLY)
    public abstract ConfigurableFileCollection getSvgFiles();

    /**
     * The format: "bmp" (24 bit, on white, as BMP has no transparency) or "png" (transparent).
     */
    @Input
    public abstract Property<String> getFormat();

    /**
     * The width in pixels; the height follows the SVG. Not set: the size of the SVG.
     */
    @Input
    @Optional
    public abstract Property<Integer> getWidth();

    /**
     * The folder of the pictures.
     */
    @OutputDirectory
    public abstract DirectoryProperty getOutputDir();

    @TaskAction
    public void convert() {
        File dir = getOutputDir().get().getAsFile();
        String format = getFormat().get();
        for (File svg : getSvgFiles()) {
            String name = svg.getName().replaceFirst("(?i)\\.svg$", "") + "." + format;
            try {
                convert(svg, new File(dir, name), format);
            } catch (IOException | SVGException e) {
                throw new GradleException("Can't convert " + svg + ": " + e.getMessage(), e);
            }
        }
    }

    private void convert(File svg, File file, String format) throws IOException, SVGException {
        ShapePainter painter;
        try (InputStream in = Files.newInputStream(svg.toPath())) {
            painter = new ShapePainter(SVGConverter.convert(in));
        }
        double scale = getWidth().isPresent() ? getWidth().get() / painter.getAreaWidth() : 1;
        int width = (int) Math.round(painter.getAreaWidth() * scale);
        int height = (int) Math.round(painter.getAreaHeight() * scale);
        boolean bmp = format.equals("bmp");
        BufferedImage image = new BufferedImage(width, height,
                bmp ? BufferedImage.TYPE_INT_RGB : BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        if (bmp) {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, width, height);
        }
        Context.initGraphics(g);
        g.scale(scale, scale);
        painter.paint(g, Color.BLACK, Color.WHITE, false);
        g.dispose();
        if (!ImageIO.write(image, format, file))
            throw new IOException("No writer for " + format);
        getLogger().info("{} -> {} ({} x {})", svg.getName(), file, width, height);
    }
}
