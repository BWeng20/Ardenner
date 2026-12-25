package com.bw.ardenner.ui;

import com.bw.ardenner.Errors;
import com.bw.ardenner.I18n;
import com.bw.ardenner.Log;
import com.bw.ardenner.Preferences;
import com.bw.ardenner.SignatureCheck;
import com.bw.ardenner.Trust;

import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.UIManager;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.nio.file.Path;
import java.security.cert.X509Certificate;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * The own certificates of the program or of a business (see {@link Trust}): signatures whose chain leads to one of
 * them are trusted, in addition to the root certificates of the system or of Java. Certificates are imported from PEM
 * or DER files (one or many, e.g. the certificate bundle of a Linux system or the root of an internal certificate
 * authority) and removed. Each change is stored at once, and the windows check their signatures again. The list only
 * shows what was read or stored: if a change fails, there is nothing to undo.
 */
public final class TrustedCertificatesDialog extends JDialog {

    /**
     * The name of the program or of the business, and the file of its own certificates.
     */
    private final String owner;
    private final Path file;
    private final DefaultListModel<X509Certificate> model = new DefaultListModel<>();
    private final JList<X509Certificate> list = new JList<>(model);
    private final JTextArea details = new JTextArea(6, 60);
    private final JButton remove = new JButton(I18n.t("trust.remove"));
    private final JLabel problem = new JLabel();

    /**
     * @param owner The name of the program or of the business whose certificates they are.
     * @param file  The file of the certificates: {@link Trust#programFile()} or the one of the business.
     */
    public TrustedCertificatesDialog(Window window, String owner, Path file) {
        super(window, I18n.t("trust.dialog.title", owner), Dialog.ModalityType.APPLICATION_MODAL);
        this.owner = owner;
        this.file = file;

        DateFormat dates = DateFormat.getDateInstance(DateFormat.MEDIUM, I18n.getLocale());
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setVisibleRowCount(8);
        list.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean selected,
                                                          boolean focus) {
                super.getListCellRendererComponent(l, value, index, selected, focus);
                X509Certificate c = (X509Certificate) value;
                boolean expired = c.getNotAfter().before(new Date());
                setText(I18n.t(expired ? "trust.expired" : "trust.validUntil", SignatureDetailsDialog.name(c),
                        dates.format(c.getNotAfter())));
                setIcon(UI.getIcon(expired ? "svg/status-warning" : "svg/status-ok"));
                return this;
            }
        });
        list.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting())
                showSelected();
        });
        details.setEditable(false);
        details.setLineWrap(true);
        details.setWrapStyleWord(true);
        details.setFont(UIManager.getFont("Label.font"));
        problem.setForeground(UIManager.getColor("Component.error.focusedBorderColor"));

        JLabel intro = new JLabel("<html><body style='width:420px'>"
                + UI.escapeHtml(file.equals(Trust.programFile())
                ? I18n.t("trust.dialog.introProgram", file.getParent())
                : I18n.t("trust.dialog.intro", Trust.CERTIFICATES_FILE)) + "</body></html>");

        JPanel center = new JPanel(new BorderLayout(0, 8));
        JScrollPane listScroll = new JScrollPane(list);
        listScroll.setPreferredSize(new Dimension(560, 170));
        center.add(listScroll, BorderLayout.CENTER);
        center.add(new JScrollPane(details), BorderLayout.SOUTH);

        JButton importButton = new JButton(I18n.t("trust.import"));
        importButton.setToolTipText(I18n.t("trust.import.tip"));
        importButton.addActionListener(e -> importCertificates());
        remove.addActionListener(e -> removeSelected());
        JButton close = new JButton(I18n.t("common.close"));
        close.addActionListener(e -> dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 6, 0));
        buttons.add(importButton);
        buttons.add(remove);
        buttons.add(close);
        JPanel bottom = new JPanel(new BorderLayout(12, 0));
        bottom.add(problem, BorderLayout.CENTER);
        bottom.add(buttons, BorderLayout.EAST);

        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        root.add(intro, BorderLayout.NORTH);
        root.add(center, BorderLayout.CENTER);
        root.add(bottom, BorderLayout.SOUTH);
        setContentPane(root);
        getRootPane().setDefaultButton(close);
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        showSelected();
        try {
            fill(Trust.read(file));
        } catch (IOException e) {
            Log.exception(e);
            problem.setText(Errors.reason(e));
        }
        pack();
        UI.place(this, window);
    }

    /**
     * Shows the certificates the file has now.
     */
    private void fill(List<X509Certificate> certificates) {
        model.clear();
        model.addAll(certificates);
        problem.setText(model.isEmpty() ? I18n.t("trust.none") : " ");
        if (!model.isEmpty())
            list.setSelectedIndex(0);
        showSelected();
    }

    private void showSelected() {
        X509Certificate c = list.getSelectedValue();
        remove.setEnabled(c != null);
        details.setText(c == null ? "" : SignatureDetailsDialog.describe(c, null));
        details.setCaretPosition(0);
    }

    private void failed(IOException e) {
        Log.exception(e);
        JOptionPane.showMessageDialog(this, I18n.t("trust.saveFailed", Errors.reason(e)), I18n.t("common.error"),
                JOptionPane.ERROR_MESSAGE);
    }

    /**
     * Reads a file the user chooses and adds the certificates that are new, after the user confirmed them.
     */
    private void importCertificates() {
        Preferences prefs = Preferences.getInstance();
        JFileChooser chooser = new JFileChooser(prefs.getString(Preferences.USER_PREF_LAST_SIG_DIR, null));
        chooser.setFileFilter(new FileNameExtensionFilter(I18n.t("trust.files"), "pem", "crt", "cer", "der", "p7b"));
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION)
            return;
        Path chosen = chooser.getSelectedFile().toPath();
        if (chosen.getParent() != null)
            prefs.set(Preferences.USER_PREF_LAST_SIG_DIR, chosen.getParent().toString());
        List<X509Certificate> read;
        try {
            read = SignatureCheck.readCertificates(chosen);
        } catch (Exception e) {
            Log.exception(e);
            JOptionPane.showMessageDialog(this, I18n.t("trust.import.failed", chosen, Errors.reason(e)),
                    I18n.t("common.error"), JOptionPane.ERROR_MESSAGE);
            return;
        }
        try {
            // The question is about those that are new now: another computer may have changed the file.
            fill(Trust.read(file));
        } catch (IOException e) {
            failed(e);
            return;
        }
        List<X509Certificate> added = new ArrayList<>();
        for (X509Certificate c : read)
            if (!model.contains(c) && !added.contains(c))
                added.add(c);
        if (added.isEmpty()) {
            JOptionPane.showMessageDialog(this, I18n.t("trust.import.known", chosen.getFileName()),
                    I18n.t("trust.import.title"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        String question;
        if (added.size() == 1) {
            question = I18n.t("trust.confirmOne", SignatureDetailsDialog.name(added.get(0)), owner) + "\n\n"
                    + SignatureDetailsDialog.describe(added.get(0), null);
        } else {
            StringBuilder names = new StringBuilder();
            for (int i = 0; i < added.size() && i < 10; i++)
                names.append("\n• ").append(SignatureDetailsDialog.name(added.get(i)));
            if (added.size() > 10)
                names.append("\n…");
            question = I18n.t("trust.confirmMany", added.size(), chosen.getFileName(), owner) + "\n" + names;
        }
        if (JOptionPane.showConfirmDialog(this, question, I18n.t("trust.import.title"), JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.WARNING_MESSAGE) != JOptionPane.OK_OPTION)
            return;
        try {
            fill(Trust.add(file, added));
        } catch (IOException e) {
            failed(e);
        }
    }

    private void removeSelected() {
        X509Certificate c = list.getSelectedValue();
        if (c == null)
            return;
        if (JOptionPane.showConfirmDialog(this, I18n.t("trust.confirmRemove", SignatureDetailsDialog.name(c),
                owner), I18n.t("trust.remove"), JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION)
            return;
        try {
            fill(Trust.remove(file, c));
        } catch (IOException e) {
            failed(e);
        }
    }
}
