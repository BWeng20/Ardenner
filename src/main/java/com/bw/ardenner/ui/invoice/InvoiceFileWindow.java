package com.bw.ardenner.ui.invoice;

import com.bw.ardenner.Errors;
import com.bw.ardenner.I18n;
import com.bw.ardenner.Log;
import com.bw.ardenner.toast.Toaster;
import com.bw.ardenner.ui.UI;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JScrollPane;
import javax.swing.KeyStroke;
import javax.swing.SwingWorker;
import java.awt.Dimension;
import java.awt.Frame;
import java.awt.Image;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.ExecutionException;

/**
 * An invoice that is only an XML file, e.g. an XRechnung, in a window of its own: read only, with the payment code and
 * all values, as the Invoice tab shows them for a PDF (see {@link InvoiceView}). It stays open without the window it was
 * opened from, like a PDF window.
 */
public final class InvoiceFileWindow extends JFrame {

    private final Path file;
    private final Toaster toaster = new Toaster();
    private InvoiceView view;

    private InvoiceFileWindow(Path file) {
        this.file = file;
        Image icon = UI.applicationIcon();
        if (icon != null)
            setIconImage(icon);
        toaster.attachFrame(this);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                toaster.clear();
                UI.windowClosed();
            }
        });
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        createContent();
        setSize(700, 860);
        // Narrower, the buttons beside seller and buyer would take the room of the values.
        int em = view.getFontMetrics(view.getFont()).charWidth('m');
        setMinimumSize(new Dimension(40 * em, 30 * em));
    }

    /**
     * True for a file that is opened here, not in a PDF window.
     */
    public static boolean isXml(Path file) {
        return file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".xml");
    }

    /**
     * Shows the invoice of an XML file. If the file is open already, its window comes to the front. On the event dispatch
     * thread.
     *
     * @param owner The window it is opened from: the first one is over it, the next ones a bit offset.
     */
    public static void open(Path file, Window owner) {
        InvoiceFileWindow last = null;
        for (Window w : Window.getWindows())
            if (w instanceof InvoiceFileWindow open && open.isDisplayable()) {
                if (open.file.equals(file)) {
                    open.setExtendedState(open.getExtendedState() & ~Frame.ICONIFIED);
                    open.toFront();
                    open.requestFocus();
                    // The file may have changed since.
                    open.read();
                    return;
                }
                last = open;
            }
        UI.windowOpened();
        InvoiceFileWindow window = new InvoiceFileWindow(file);
        UI.place(window, owner);
        if (last != null)
            UI.cascade(window, last);
        window.setVisible(true);
    }

    /**
     * Makes the content of the open windows anew, after the language of the program was changed. On the event dispatch
     * thread.
     */
    public static void languageChanged() {
        for (Window w : Window.getWindows())
            if (w instanceof InvoiceFileWindow open && open.isDisplayable())
                open.createContent();
    }

    private void createContent() {
        setTitle(file.getFileName() + " – " + I18n.t("manager.app"));
        view = new InvoiceView(toaster);
        view.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));
        // Empty until the file is read.
        view.showMessage("");
        JScrollPane scroll = new JScrollPane(new ReviewStep.ScrollableColumn(view));
        scroll.setBorder(BorderFactory.createEmptyBorder());
        setContentPane(scroll);
        validate();
        read();
    }

    /**
     * Reads the file, not in the event dispatch thread: it may be on a network drive.
     */
    private void read() {
        final InvoiceView shown = view;
        new SwingWorker<byte[], Void>() {
            @Override
            protected byte[] doInBackground() throws IOException {
                return Files.readAllBytes(file);
            }

            @Override
            protected void done() {
                try {
                    shown.showFile(get());
                } catch (ExecutionException e) {
                    Log.exception(e);
                    shown.showMessage(I18n.t("manager.preview.unreadable", Errors.reason(e.getCause())));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }
}
