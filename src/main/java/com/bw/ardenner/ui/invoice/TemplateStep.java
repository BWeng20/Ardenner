package com.bw.ardenner.ui.invoice;

import com.bw.ardenner.Errors;
import com.bw.ardenner.invoice.InvoiceDocument;
import com.bw.ardenner.DocumentTypes;
import com.bw.ardenner.I18n;
import com.bw.ardenner.Log;
import com.bw.ardenner.template.BlankTemplate;
import com.bw.ardenner.template.TemplateFile;
import com.bw.ardenner.ui.template.LayoutEditorDialog;
import com.bw.ardenner.ui.template.TemplateFiles;
import com.bw.ardenner.template.PageFit;
import com.bw.ardenner.template.Problem;
import com.bw.ardenner.ui.UI;
import com.bw.ardenner.ui.WrappedText;
import com.bw.ardenner.ui.wizard.WizardStep;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingWorker;
import javax.swing.UIManager;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Step 6: the template chosen in step 1 ({@link GoalStep}), a preview of its pages with the regions of the layout, what
 * the check of the template found, and the buttons to take another template and to edit the layout. The step is left
 * out if the invoice is attached to an existing PDF.<br>
 * The template is loaded in the background (check and preview); {@link #problems()} only reads the result.
 */
public final class TemplateStep implements WizardStep {

    private final InvoiceWizardSession session;
    private final JPanel component = new JPanel(new BorderLayout(0, 8));
    private final JLabel label = new JLabel();
    private final JButton other = new JButton(I18n.t("wizard.template.other"));
    private final JButton edit = new JButton(I18n.t("wizard.template.edit"));
    private final PagesView pages = new PagesView();
    private final JPanel findings = new JPanel();

    /**
     * The state of the loaded template, null/empty while it is loading.
     */
    private boolean loading;
    private String loadError;
    private List<Problem> problems = List.of();
    /**
     * Counts the loads, so the result of an older one is dropped.
     */
    private int loadCount;

    TemplateStep(InvoiceWizardSession session) {
        this.session = session;
        other.addActionListener(e -> other());
        edit.setEnabled(false);
        edit.addActionListener(e -> editLayout());

        JPanel top = new JPanel(new BorderLayout(8, 0));
        top.add(label, BorderLayout.CENTER);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 6, 0));
        buttons.add(other);
        buttons.add(edit);
        top.add(buttons, BorderLayout.EAST);

        findings.setLayout(new BoxLayout(findings, BoxLayout.Y_AXIS));
        // The whole page at a glance: the regions of the layout are seen in relation to the page.
        pages.setFitWholePage(true);
        pages.setShowPageSize(true);
        JScrollPane pageScroll = new JScrollPane(pages);
        pageScroll.setPreferredSize(new Dimension(620, 520));
        pageScroll.getVerticalScrollBar().setUnitIncrement(16);
        JScrollPane findingScroll = new JScrollPane(new ReviewStep.ScrollableColumn(findings),
                JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
                JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        findingScroll.setPreferredSize(new Dimension(340, 520));
        findingScroll.setBorder(BorderFactory.createTitledBorder(I18n.t("wizard.template.findings")));

        component.add(top, BorderLayout.NORTH);
        component.add(pageScroll, BorderLayout.CENTER);
        component.add(findingScroll, BorderLayout.EAST);
        pages.setMessage(I18n.t("wizard.template.none"));
    }

    @Override
    public String title() {
        return I18n.t("wizard.template");
    }

    @Override
    public JComponent component() {
        return component;
    }

    @Override
    public boolean skipped() {
        return session.pages == InvoiceWizardSession.Pages.EXISTING;
    }

    @Override
    public List<String> problems() {
        if (session.template == null)
            return List.of(I18n.t("wizard.template.choose"));
        // Also if another template or paper was chosen in the first step: it is loaded when this step is shown.
        if (loading || (session.opened == null && loadError == null))
            return List.of(I18n.t("wizard.template.loading"));
        if (loadError != null)
            return List.of(loadError);
        List<String> errors = new ArrayList<>();
        for (Problem p : problems)
            if (p.severity() == Problem.Severity.ERROR)
                errors.add(p.message());
        return errors;
    }

    /**
     * The file or its layout may have changed since the last time: it is loaded again.
     */
    @Override
    public void onEnter() {
        showName();
        if (session.template == null)
            clear();
        else
            load();
    }

    private void showName() {
        Path file = session.template;
        if (session.pages == InvoiceWizardSession.Pages.BLANK)
            label.setText(I18n.t("wizard.template.blank"));
        else
            label.setText(I18n.t("wizard.template.label") + ": " + (file == null ? "" : file.getFileName()));
        label.setToolTipText(file == null || BlankTemplate.isBlank(DocumentTypes.INVOICE, file) ? null : file.toString());
    }

    /**
     * No template: the user has to go back to step 1, or take one here.
     */
    private void clear() {
        session.opened = null;
        // Drops the result of a load that is still running.
        ++loadCount;
        loading = false;
        loadError = null;
        problems = List.of();
        edit.setEnabled(false);
        pages.setMessage(I18n.t("wizard.template.none"));
        findings.removeAll();
        findings.revalidate();
        findings.repaint();
    }

    /**
     * Takes another template file, also instead of the empty page. If the PDF is no template, the invoice is attached
     * to it: this step is left out then, the review follows. If it can't be used, the template before stays.
     */
    private void other() {
        Path file = TemplateFiles.choose(component);
        if (file == null)
            return;
        if (session.checkTemplate(component, file))
            choose(file);
        else if (session.pages == InvoiceWizardSession.Pages.EXISTING)
            session.dialog().goTo(InvoiceWizardSession.REVIEW);
    }

    private void choose(Path file) {
        session.useTemplate(file);
        showName();
        load();
    }

    private void editLayout() {
        if (session.template == null)
            return;
        session.editLayout();
        showName();
        load();
    }

    /**
     * Reads the template file, checks it and renders its pages, in the background. A password is asked for, and of a
     * PDF that is no template a new template can be made.
     */
    private void load() {
        final Path file = session.template;
        final int count = ++loadCount;
        loading = true;
        loadError = null;
        edit.setEnabled(false);
        pages.setMessage(I18n.t("wizard.template.loading"));
        final float dpi = pages.renderDpi();
        new SwingWorker<Loaded, Void>() {
            @Override
            protected Loaded doInBackground() throws Exception {
                if (BlankTemplate.isBlank(DocumentTypes.INVOICE, file))
                    BlankTemplate.create(DocumentTypes.INVOICE);
                TemplateFile.Template opened = TemplateFile.read(file, TemplateFiles.password(file));
                List<Problem> checked = new ArrayList<>(
                        DocumentTypes.of(opened.layout()).check(opened.letterhead(), opened.layout()));
                if (!opened.layout().document.equals(InvoiceDocument.ID))
                    checked.add(0, new Problem(Problem.Severity.ERROR, I18n.t("template.check.letterTemplate"), null));
                PagesView.Rendered rendered = null;
                try {
                    rendered = PagesView.render(PageFit.apply(opened.letterhead(), opened.layout(), false), dpi);
                } catch (Exception e) {
                    // Damaged: the check says why.
                    Log.info("Template preview: %s", e.getMessage());
                }
                return new Loaded(opened, checked, rendered);
            }

            @Override
            protected void done() {
                if (count != loadCount)
                    return;
                loading = false;
                try {
                    Loaded loaded = get();
                    session.opened = loaded.opened();
                    problems = loaded.problems();
                    if (loaded.rendered() != null)
                        pages.setPages(loaded.rendered(), loaded.opened().layout());
                    else
                        pages.setMessage(I18n.t("wizard.template.noPreview"));
                } catch (Exception e) {
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    if (cause instanceof org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException
                            || cause instanceof TemplateFile.NotATemplateException) {
                        // Asked after this load is finished: the answer may load again.
                        javax.swing.SwingUtilities.invokeLater(() -> unreadable(file, cause));
                    } else {
                        Log.exception(e);
                    }
                    loadError = I18n.t("wizard.template.loadFailed", Errors.reason(cause));
                    problems = List.of();
                    pages.setMessage(I18n.t("wizard.template.noPreview"));
                }
                edit.setEnabled(true);
                showFindings();
            }
        }.execute();
    }

    private record Loaded(TemplateFile.Template opened, List<Problem> problems, PagesView.Rendered rendered) {
    }

    /**
     * The template needs a password, or the PDF is no template: asks the user, and loads again if that helps.
     */
    private void unreadable(Path file, Throwable cause) {
        if (!file.equals(session.template))
            return;
        try {
            if (cause instanceof TemplateFile.NotATemplateException) {
                if (JOptionPane.showConfirmDialog(component, I18n.t("template.notTemplate.create",
                        file.getFileName()), I18n.t("wizard.invoice.title"), JOptionPane.YES_NO_OPTION,
                        JOptionPane.QUESTION_MESSAGE) != JOptionPane.YES_OPTION)
                    return;
                Path created = LayoutEditorDialog.create(javax.swing.SwingUtilities.getWindowAncestor(component),
                        file, DocumentTypes.INVOICE, null);
                if (created != null)
                    choose(created);
            } else if (TemplateFiles.open(component, file) != null) {
                load();
            }
        } catch (IOException e) {
            Log.exception(e);
        }
    }

    private void showFindings() {
        findings.removeAll();
        if (loadError != null)
            findings.add(row(UI.getIcon("svg/status-error"), loadError));
        for (Problem p : problems)
            findings.add(row(icon(p.severity()), p.message()));
        if (loadError == null && problems.isEmpty())
            findings.add(row(UI.getIcon("svg/status-ok"), I18n.t("wizard.template.noFindings")));
        findings.revalidate();
        findings.repaint();
    }

    public static Icon icon(Problem.Severity severity) {
        return switch (severity) {
            case ERROR -> UI.getIcon("svg/status-error");
            case WARNING -> smallWarning();
            case INFO -> smallInfo();
        };
    }

    public static JComponent row(Icon icon, String text) {
        JPanel row = new JPanel(new BorderLayout(6, 0));
        row.setBorder(BorderFactory.createEmptyBorder(3, 4, 3, 4));
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel symbol = new JLabel(icon);
        symbol.setVerticalAlignment(JLabel.TOP);
        row.add(symbol, BorderLayout.WEST);
        // The whole text, wrapped at the width of the column; it can be selected and copied.
        row.add(new WrappedText(text), BorderLayout.CENTER);
        return row;
    }

    /**
     * The warning icon of the look and feel, scaled to the height of a text line.
     */
    private static javax.swing.Icon smallWarning() {
        return smallIcon("OptionPane.warningIcon");
    }

    /**
     * The information icon of the look and feel, scaled to the height of a text line.
     */
    private static javax.swing.Icon smallInfo() {
        return smallIcon("OptionPane.informationIcon");
    }

    private static javax.swing.Icon smallIcon(String key) {
        javax.swing.Icon icon = UIManager.getIcon(key);
        if (icon == null)
            return null;
        int h = new JLabel().getFontMetrics(UIManager.getFont("Label.font")).getHeight();
        if (icon.getIconHeight() <= h)
            return icon;
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(icon.getIconWidth(), icon.getIconHeight(),
                java.awt.image.BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D g = img.createGraphics();
        icon.paintIcon(null, g, 0, 0);
        g.dispose();
        return new javax.swing.ImageIcon(img.getScaledInstance(-1, h, java.awt.Image.SCALE_SMOOTH));
    }
}
