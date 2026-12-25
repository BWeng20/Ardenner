package com.bw.ardenner.ui.invoice;

import com.bw.ardenner.I18n;
import com.bw.ardenner.invoice.EInvoice;
import com.bw.ardenner.invoice.InvoiceFinding;
import com.bw.ardenner.template.Problem;
import com.bw.ardenner.ui.CollapsibleTextPanel;
import com.bw.ardenner.ui.UI;

import javax.swing.*;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Window;
import java.awt.event.KeyEvent;

/**
 * Shows the result of an e-invoice validation: the verdict in bold with an indicator icon and what was found, and
 * below in an expandable text area what the validator itself says, with its complete report.
 */
public class ValidationDialog extends JDialog {

    /**
     * More lines of findings are scrolled.
     */
    private static final int MAX_LINES = 14;

    private final CollapsibleTextPanel details;

    private ValidationDialog(Window owner, EInvoice.Validation validation) {
        super(owner, I18n.t("validation.title"), Dialog.ModalityType.APPLICATION_MODAL);
        details = new CollapsibleTextPanel(detailText(validation), I18n.t("details.show"), I18n.t("details.hide"), false);
        setContentPane(createContent(validation));
        pack();
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        getRootPane().registerKeyboardAction(e -> dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
    }

    /**
     * Shows the dialog (modal).
     */
    public static void showDialog(Component parent, EInvoice.Validation validation) {
        Window owner = parent instanceof Window w ? w : javax.swing.SwingUtilities.getWindowAncestor(parent);
        ValidationDialog dialog = new ValidationDialog(owner, validation);
        UI.place(dialog, owner);
        dialog.setVisible(true);
    }

    /**
     * Text of the second line, e.g. "2 errors, 1 warning".
     */
    public static String summary(EInvoice.Validation validation) {
        return validation.findings().isEmpty() ? I18n.t("validation.none")
                : I18n.t("validation.counts", validation.errors(), validation.warnings());
    }

    /**
     * The verdict and what was found as text, e.g. for an e-mail to the supplier.
     */
    public static String text(EInvoice.Validation validation) {
        StringBuilder sb = new StringBuilder(I18n.t(validation.valid() ? "validation.valid" : "validation.invalid"));
        for (InvoiceFinding finding : validation.findings())
            sb.append('\n').append(finding.line());
        return sb.toString();
    }

    /**
     * What was found, one below the other with an icon. The texts wrap and can be copied.
     */
    public static JPanel findings(EInvoice.Validation validation) {
        JPanel list = new JPanel();
        list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
        for (InvoiceFinding finding : validation.findings())
            list.add(TemplateStep.row(TemplateStep.icon(finding.error() ? Problem.Severity.ERROR
                    : Problem.Severity.WARNING), finding.text()));
        return list;
    }

    private JPanel createContent(EInvoice.Validation validation) {
        JPanel main = new JPanel(new BorderLayout(0, 10));
        main.setBorder(BorderFactory.createEmptyBorder(12, 12, 10, 12));

        // Verdict: indicator icon left of the bold result.
        JLabel result = new JLabel(validation.valid()
                ? I18n.t("validation.valid")
                : I18n.t("validation.invalid"));
        // Standard icons of the look and feel, as in message dialogs. Swing has no "OK" icon, information is the closest.
        result.setIcon(UIManager.getIcon(validation.valid() ? "OptionPane.informationIcon" : "OptionPane.errorIcon"));
        result.setIconTextGap(10);
        Font font = result.getFont();
        result.setFont(font.deriveFont(Font.BOLD, font.getSize2D() * 1.3f));

        JLabel summary = new JLabel(summary(validation));
        // Align with the text of the result, not with the icon.
        summary.setBorder(BorderFactory.createEmptyBorder(0,
                result.getIcon() == null ? 0 : result.getIcon().getIconWidth() + result.getIconTextGap(), 0, 0));

        JPanel head = new JPanel();
        head.setLayout(new BoxLayout(head, BoxLayout.Y_AXIS));
        result.setAlignmentX(LEFT_ALIGNMENT);
        summary.setAlignmentX(LEFT_ALIGNMENT);
        head.add(result);
        head.add(Box.createVerticalStrut(4));
        head.add(summary);

        JPanel center = new JPanel(new BorderLayout(0, 10));
        center.add(head, BorderLayout.NORTH);
        if (!validation.findings().isEmpty()) {
            JScrollPane scroll = new JScrollPane(new ReviewStep.ScrollableColumn(findings(validation)),
                    ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
            // Most of them need two or three lines.
            int lines = Math.min(MAX_LINES, 3 * validation.findings().size() + 1);
            scroll.setPreferredSize(new Dimension(50 * summary.getFontMetrics(summary.getFont()).charWidth('m'),
                    lines * summary.getFontMetrics(summary.getFont()).getHeight()));
            center.add(scroll, BorderLayout.CENTER);
        }
        center.add(details, BorderLayout.SOUTH);

        JButton copy = new JButton(I18n.t("common.copy"));
        copy.setToolTipText(I18n.t("validation.copy.tip"));
        copy.addActionListener(e -> UI.copyToClipboard(this, text(validation)));
        JButton close = new JButton(I18n.t("about.close"));
        close.addActionListener(e -> dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 6, 0));
        if (!validation.findings().isEmpty())
            buttons.add(copy);
        buttons.add(close);
        getRootPane().setDefaultButton(close);

        main.add(center, BorderLayout.CENTER);
        main.add(buttons, BorderLayout.SOUTH);
        return main;
    }

    private static String detailText(EInvoice.Validation validation) {
        StringBuilder sb = new StringBuilder();
        if (!validation.messages().isEmpty()) {
            sb.append(I18n.t("validation.messages"));
            validation.messages().forEach(m -> sb.append(m).append('\n'));
            sb.append('\n');
        }
        sb.append(I18n.t("validation.report")).append(validation.report());
        return sb.toString();
    }
}
