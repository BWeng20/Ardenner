package com.bw.ardenner.cli;

import com.bw.ardenner.Errors;
import com.bw.ardenner.I18n;
import com.bw.ardenner.Log;
import com.bw.ardenner.PdfRisk;
import com.bw.ardenner.model.DocumentProxy;
import com.bw.ardenner.model.MergeOptions;
import com.bw.ardenner.model.PdfLoadWorker;
import com.bw.ardenner.model.PdfLoader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;

import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.function.Consumer;

/**
 * PDF load worker for CLI (not concurrently).
 */
public class CliPdfLoader implements PdfLoadWorker {

    private final DocumentProxy documentProxy;
    protected final Path file;
    protected final MergeOptions mo;
    protected Consumer<PDDocument> consumer;
    private final String ownerPassword;
    private boolean finished = false;

    public CliPdfLoader(DocumentProxy proxy, Path file, MergeOptions mo, String ownerPassword) {
        this.documentProxy = proxy;
        this.file = file;
        this.mo = mo;
        this.ownerPassword = ownerPassword;
    }

    @Override
    public void execute() {
        PDDocument document = null;
        try {
            byte[] data = Files.readAllBytes(file);
            document = PdfLoader.load(data, ownerPassword);
            documentProxy.error = null;
            documentProxy.reportRisks(file.getFileName().toString(), PdfRisk.inspect(document, data));
        } catch (InvalidPasswordException ep) {
            documentProxy.error = I18n.t("load.wrongPassword");
        } catch (NoSuchFileException fe) {
            documentProxy.error = I18n.t("load.notExist", file.getFileName());
        } catch (Exception e) {
            documentProxy.error = Errors.reason(e);
        }
        this.finished = true;

        try {
            if (!documentProxy.isClosed()) {
                if (document != null) {
                    if (consumer != null)
                        consumer.accept(document);
                }
                Log.debug("DONE (%s)", file);
                documentProxy.loaderFinished( document, mo);
            }
        } catch (Exception e) {
            documentProxy.error = Errors.reason(e);
            documentProxy.fireDocumentLoaded();
        }
    }

    @Override
    public void cancel() {
        // Not asynchronous, nothing to stop.
    }

    @Override
    public boolean isFinished() {
        return finished;
    }
}
