package com.bw.ardenner.ui;

import com.bw.ardenner.AboutInfo;
import com.bw.ardenner.Errors;
import com.bw.ardenner.I18n;
import com.bw.ardenner.Log;
import com.bw.ardenner.Preferences;
import com.bw.ardenner.SafeFile;
import com.bw.ardenner.SignatureCheck;
import com.bw.ardenner.Trust;
import com.bw.ardenner.invoicemanager.Business;

import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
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
import javax.swing.JTree;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.UIManager;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeSelectionModel;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.text.DateFormat;
import java.util.Date;
import java.util.HexFormat;
import java.util.List;
import javax.naming.ldap.LdapName;
import javax.naming.ldap.Rdn;

/**
 * The details of the signatures of a file: for each one what was checked, and its certificate chain from the root
 * to the signer. A certificate can be trusted (added to the own certificates of the program or of the business that
 * keeps the file), or saved, e.g. to add it to the trusted ones of the system; the program never changes those
 * itself. All texts can be selected, and a button copies everything about the shown signature.
 */
final class SignatureDetailsDialog extends JDialog {

    /**
     * The width the texts wrap at when the dialog opens. If the user makes it wider, they use the new width.
     */
    private static final int TEXT_WIDTH = 600;

    private final SignatureCheck.Result result;
    private final DateFormat format = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT,
            I18n.getLocale());
    private final JPanel checks = new JPanel(new GridBagLayout());
    private final JTree tree = new JTree(new DefaultMutableTreeNode());
    private final JTextArea messagesText = new JTextArea(7, 60);
    private final CollapsibleTextPanel messages;
    /**
     * What was checked, a line each, for the clipboard.
     */
    private final StringBuilder checksText = new StringBuilder();
    private final JTextArea certificateText = new JTextArea(7, 60);
    private final JButton save = new JButton(I18n.t("signatures.saveCertificate"));
    private final JButton trust = new JButton(I18n.t("signatures.trustCertificate"));
    /**
     * The business that keeps the file, null if none does. A trusted certificate is added to its own certificates or
     * to those of the program, as the user chooses.
     */
    private final Business keeping;
    private SignatureCheck.Signature signature;
    private X509Certificate selected;

    /**
     * @param keeping The business that keeps the file (its trust was used, see {@link UI#keptBy()}), null if none
     *                does.
     */
    SignatureDetailsDialog(Window owner, SignatureCheck.Result result, Business keeping) {
        super(owner, I18n.t("signatures.dialog.title"), Dialog.ModalityType.APPLICATION_MODAL);
        this.result = result;
        this.keeping = keeping;

        tree.setRootVisible(true);
        tree.setShowsRootHandles(false);
        tree.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
        tree.setCellRenderer(new LinkRenderer());
        tree.addTreeSelectionListener(e -> {
            Object node = e.getPath() == null ? null : e.getPath().getLastPathComponent();
            showCertificate(node instanceof DefaultMutableTreeNode n
                    && n.getUserObject() instanceof SignatureCheck.Link link ? link : null);
        });
        certificateText.setEditable(false);
        certificateText.setLineWrap(true);
        certificateText.setWrapStyleWord(true);
        certificateText.setFont(UIManager.getFont("Label.font"));
        messagesText.setLineWrap(true);
        messagesText.setWrapStyleWord(true);
        messagesText.setFont(UIManager.getFont("Label.font"));
        messages = new CollapsibleTextPanel(messagesText, I18n.t("signatures.messages"),
                I18n.t("signatures.messages"), result.state() != SignatureCheck.State.TRUSTED);
        save.addActionListener(e -> saveCertificate());
        trust.setToolTipText(I18n.t("signatures.trustCertificate.tip"));
        trust.addActionListener(e -> trustCertificate());

        JPanel center = new JPanel(new GridBagLayout());
        GridBagConstraints gc = new GridBagConstraints();
        gc.gridx = 0;
        gc.gridy = 0;
        gc.weightx = 1;
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.anchor = GridBagConstraints.NORTHWEST;
        gc.insets = new Insets(0, 0, 8, 0);

        List<SignatureCheck.Signature> signatures = result.signatures();
        if (signatures.size() > 1) {
            JList<SignatureCheck.Signature> list = new JList<>(signatures.toArray(new SignatureCheck.Signature[0]));
            list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            list.setVisibleRowCount(Math.min(4, signatures.size()));
            list.setCellRenderer(new DefaultListCellRenderer() {
                @Override
                public Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean selected,
                                                              boolean focus) {
                    super.getListCellRendererComponent(l, value, index, selected, focus);
                    SignatureCheck.Signature s = (SignatureCheck.Signature) value;
                    setText(title(s));
                    setIcon(UI.getIcon(stateIcon(s.state())));
                    return this;
                }
            });
            list.addListSelectionListener(e -> {
                if (!e.getValueIsAdjusting() && list.getSelectedValue() != null)
                    showSignature(list.getSelectedValue());
            });
            center.add(new JScrollPane(list), gc);
            gc.gridy++;
            list.setSelectedIndex(signatures.size() - 1);
        }
        center.add(checks, gc);
        gc.gridy++;
        center.add(messages, gc);
        gc.gridy++;
        gc.insets = new Insets(0, 0, 4, 0);
        center.add(boldLabel(I18n.t("signatures.chain")), gc);
        gc.gridy++;
        gc.weighty = 1;
        gc.fill = GridBagConstraints.BOTH;
        gc.insets = new Insets(0, 0, 8, 0);
        JScrollPane treeScroll = new JScrollPane(tree);
        treeScroll.setPreferredSize(new Dimension(560, 110));
        center.add(treeScroll, gc);
        gc.gridy++;
        gc.weighty = 0;
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.insets = new Insets(0, 0, 4, 0);
        center.add(boldLabel(I18n.t("signatures.certificate")), gc);
        gc.gridy++;
        gc.insets = new Insets(0, 0, 8, 0);
        center.add(new JScrollPane(certificateText), gc);
        gc.gridy++;
        gc.insets = new Insets(0, 0, 0, 0);
        center.add(wrapped(checkedAgainst(result), TEXT_WIDTH), gc);

        JButton close = new JButton(I18n.t("common.close"));
        close.addActionListener(e -> dispose());
        JButton copy = new JButton(I18n.t("common.copy"), UI.getIcon("copy"));
        copy.setToolTipText(I18n.t("signatures.copy.tip"));
        copy.addActionListener(e -> UI.copyToClipboard(this, report()));
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 6, 0));
        buttons.add(copy);
        buttons.add(trust);
        buttons.add(save);
        buttons.add(close);

        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        root.add(center, BorderLayout.CENTER);
        root.add(buttons, BorderLayout.SOUTH);
        setContentPane(root);
        getRootPane().setDefaultButton(close);
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        if (signatures.size() == 1)
            showSignature(signatures.get(0));
        pack();
        UI.place(this, owner);
    }

    /**
     * The name of the root certificates for the user, e.g. "Windows root store".
     */
    static String storeName(SignatureCheck.RootStore store) {
        return I18n.t("trust.store." + store.kind().name());
    }

    /**
     * The name of the root certificates inside a sentence, e.g. "the Windows root store" ("dem Windows-Zertifikatspeicher"
     * in German).
     */
    static String storeIn(SignatureCheck.RootStore store) {
        return I18n.t("trust.in." + store.kind().name());
    }

    /**
     * A name in the quotes of the language, e.g. "ACME".
     */
    static String quoted(String name) {
        return I18n.t("trust.quoted", name);
    }

    /**
     * Whose own certificates there are, quoted: the program, the business or both, e.g. "Ardenner" and "ACME".
     */
    static String owners(SignatureCheck.OwnCertificates own) {
        boolean ofBusiness = own.business() != null && !own.ofBusiness().isEmpty();
        if (ofBusiness && !own.program().isEmpty())
            return I18n.t("trust.owners", quoted(AboutInfo.NAME), quoted(own.business()));
        return quoted(ofBusiness ? own.business() : AboutInfo.NAME);
    }

    /**
     * All that was trusted, inside a sentence: the root certificates, the own certificates if there are some, and the
     * EU Trusted Lists if they were used, e.g. "the Windows root store or the own certificates of "Ardenner"".
     */
    static String trustedIn(SignatureCheck.Result result) {
        String in = result.own().certificates().isEmpty() ? storeIn(result.store())
                : I18n.t("trust.in.withOwn", storeIn(result.store()), owners(result.own()));
        return result.eu() == null || !result.eu().available() ? in : I18n.t("trust.in.withEu", in);
    }

    /**
     * What the signatures were checked against, and whether revocation was checked, for the bottom line.
     */
    private static String checkedAgainst(SignatureCheck.Result result) {
        SignatureCheck.RootStore store = result.store();
        int own = result.own().certificates().size();
        StringBuilder text = new StringBuilder(own == 0
                ? I18n.t("signatures.checkedAgainst", storeName(store), store.anchors().size())
                : I18n.t("signatures.checkedAgainstOwn", storeName(store), store.anchors().size(),
                owners(result.own()), own));
        if (result.eu() != null)
            text.append(' ').append(result.eu().available()
                    ? I18n.t("signatures.checkedEu", result.eu().certificates()) : I18n.t("signatures.euMissing"));
        text.append(' ').append(I18n.t(result.online() ? "signatures.revocationOnline" : "signatures.revocationOff"));
        return text.toString();
    }

    /**
     * Where a certificate of a chain comes from, inside a sentence.
     */
    private String sourceIn(SignatureCheck.Link link) {
        return switch (link.source()) {
            case OWN -> I18n.t("trust.in.OWN", quoted(result.own().owner(link.certificate())));
            case EU -> I18n.t("trust.in.EU");
            default -> storeIn(result.store());
        };
    }

    /**
     * Where a certificate of a chain comes from, as a name.
     */
    private String sourceName(SignatureCheck.Link link) {
        return switch (link.source()) {
            case OWN -> I18n.t("trust.store.OWN", quoted(result.own().owner(link.certificate())));
            case EU -> I18n.t("trust.store.EU");
            default -> storeName(result.store());
        };
    }

    /**
     * The qualification of a signature by the EU Trusted Lists, as DSS calls it (English).
     *
     * @param name      A name of {@link eu.europa.esig.dss.enumerations.SignatureQualification}, e.g. "QESIG".
     * @param shortForm True for the short form, e.g. "QESig", else the long one.
     */
    static String qualification(String name, boolean shortForm) {
        try {
            var q = eu.europa.esig.dss.enumerations.SignatureQualification.valueOf(name);
            return shortForm ? q.getReadable() : q.getLabel();
        } catch (IllegalArgumentException e) {
            return name;
        }
    }

    /**
     * Why a signature didn't pass: the first helpful error of DSS (English), else the name DSS gives it.
     */
    private static String why(SignatureCheck.Signature s) {
        if (s.reason() != null)
            return s.reason();
        return s.subIndication() == null ? "" : s.subIndication();
    }

    /**
     * All errors and warnings of DSS, a line each, and the name DSS gives the result; empty if there are none.
     */
    private static String messages(SignatureCheck.Signature s) {
        StringBuilder text = new StringBuilder();
        for (String m : s.messages())
            text.append("• ").append(m).append('\n');
        if (s.subIndication() != null)
            text.append(I18n.t("signatures.dssResult", s.subIndication())).append('\n');
        return text.toString().stripTrailing();
    }

    /**
     * Everything about the shown signature as text: what was checked, the messages of DSS and the certificates.
     */
    private String report() {
        StringBuilder text = new StringBuilder(title(signature)).append('\n').append(checksText);
        String dss = messages(signature);
        if (!dss.isEmpty())
            text.append('\n').append(I18n.t("signatures.messages")).append('\n').append(dss).append('\n');
        text.append('\n').append(I18n.t("signatures.chain")).append('\n');
        if (signature.chain().isEmpty())
            text.append(I18n.t("signatures.noCertificate")).append('\n');
        for (SignatureCheck.Link link : signature.chain())
            text.append(describe(link)).append("\n\n");
        return text.append(checkedAgainst(result)).toString();
    }

    /**
     * The status icon of the state of a signature.
     */
    static String stateIcon(SignatureCheck.State state) {
        return switch (state) {
            case NONE, TRUSTED -> "svg/status-ok";
            case UNTRUSTED, UNKNOWN -> "svg/status-warning";
            case CHANGED, INVALID -> "svg/status-error";
        };
    }

    private String title(SignatureCheck.Signature s) {
        String signer = s.signer() == null ? I18n.t("signatures.unknownSigner") : s.signer();
        return s.time() == null ? signer : I18n.t("signatures.by", signer, format.format(s.time().getTime()));
    }

    private static JLabel boldLabel(String text) {
        JLabel label = new JLabel(text);
        label.setFont(label.getFont().deriveFont(java.awt.Font.BOLD));
        return label;
    }

    private void showSignature(SignatureCheck.Signature s) {
        signature = s;
        checks.removeAll();
        checksText.setLength(0);
        GridBagConstraints gc = new GridBagConstraints();
        gc.gridx = 0;
        gc.gridy = 0;
        gc.weightx = 1;
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.anchor = GridBagConstraints.WEST;
        gc.insets = new Insets(0, 0, 4, 0);
        WrappedText header = wrapped(title(s), TEXT_WIDTH);
        LafStyle.font(header, "Label.font", java.awt.Font.BOLD, 1.15f);
        checks.add(header, gc);

        // The signed bytes.
        gc.gridy++;
        gc.insets = new Insets(0, 10, 2, 0);
        if (s.state() == SignatureCheck.State.UNKNOWN)
            checks.add(check("svg/status-warning", I18n.t("signatures.check.unknown", why(s))), gc);
        else if (!s.intact())
            checks.add(check("svg/status-error", I18n.t("signatures.check.invalid")), gc);
        else
            checks.add(check("svg/status-ok", I18n.t("signatures.check.intact")), gc);

        // What the signature covers.
        gc.gridy++;
        boolean last = s == result.signatures().get(result.signatures().size() - 1);
        if (!last)
            checks.add(check(null, I18n.t("signatures.check.later")), gc);
        else if (result.extended())
            checks.add(check("svg/status-error", I18n.t("signatures.check.extended")), gc);
        else
            checks.add(check("svg/status-ok", I18n.t("signatures.check.whole")), gc);

        // The verdict: trusted, not trusted or not conclusive, or failed although the signed bytes are intact (e.g. the
        // PDF was changed after signing in a way that is not allowed). All messages of DSS follow below.
        JComponent verdict = null;
        if (s.state() == SignatureCheck.State.TRUSTED)
            verdict = check("svg/status-ok", trusted(s));
        else if (s.state() == SignatureCheck.State.UNTRUSTED)
            verdict = check("svg/status-warning", distrust(s, trustedIn(result)));
        else if (s.state() == SignatureCheck.State.INVALID && s.intact())
            verdict = check("svg/status-error", I18n.t("signatures.check.failed", why(s)));
        if (verdict != null) {
            gc.gridy++;
            checks.add(verdict, gc);
        }

        // The qualification (only with the EU Trusted Lists), the time stamp and the format.
        if (s.qualification() != null) {
            gc.gridy++;
            boolean qualified = s.qualification().startsWith("QES");
            checks.add(check(qualified ? "svg/status-ok" : null,
                    I18n.t("signatures.check.qualification", qualification(s.qualification(), false))), gc);
        }
        if (s.timestamp() != null) {
            gc.gridy++;
            checks.add(check(null, I18n.t("signatures.check.timestamp", format.format(s.timestamp()))), gc);
        }
        if (s.format() != null) {
            gc.gridy++;
            checks.add(check(null, I18n.t("signatures.check.format", s.format())), gc);
        }

        String dss = messages(s);
        messagesText.setText(dss);
        messagesText.setCaretPosition(0);
        messages.setVisible(!dss.isEmpty());

        // The chain, the signer at the bottom.
        DefaultMutableTreeNode top = null;
        DefaultMutableTreeNode parent = null;
        for (SignatureCheck.Link link : s.chain()) {
            DefaultMutableTreeNode node = new DefaultMutableTreeNode(link);
            if (parent == null)
                top = node;
            else
                parent.add(node);
            parent = node;
        }
        DefaultTreeModel model = new DefaultTreeModel(top == null ? new DefaultMutableTreeNode(
                I18n.t("signatures.noCertificate")) : top);
        tree.setModel(model);
        for (int i = 0; i < tree.getRowCount(); i++)
            tree.expandRow(i);
        if (parent != null)
            tree.setSelectionPath(new TreePath(parent.getPath()));
        else
            showCertificate(null);
        checks.revalidate();
        checks.repaint();
        // Another signature may need more lines.
        if (isShowing() && getPreferredSize().height > getHeight())
            setSize(getWidth(), getPreferredSize().height);
    }

    /**
     * What a trusted signer leads to: a root certificate of the store, or an own certificate.
     */
    private String trusted(SignatureCheck.Signature s) {
        SignatureCheck.Link top = s.chain().isEmpty() ? null : s.chain().get(0);
        if (top != null && top.source() == SignatureCheck.Source.OWN)
            return I18n.t("signatures.check.trustedOwn", name(top.certificate()),
                    quoted(result.own().owner(top.certificate())));
        if (top != null && top.source() == SignatureCheck.Source.EU)
            return I18n.t("signatures.check.trustedEu", name(top.certificate()));
        return I18n.t("signatures.check.trusted", storeIn(result.store()));
    }

    /**
     * Why a signer is not trusted or the check is not conclusive. If no trusted certificate was reached, from the
     * chain: the root is not trusted or the certificate of an issuer is missing. Else what the result of DSS means,
     * e.g. an algorithm is no longer secure.
     */
    private String distrust(SignatureCheck.Signature s, String store) {
        boolean noChain = s.subIndication() == null || s.subIndication().startsWith("NO_CERTIFICATE_CHAIN_FOUND");
        if (!noChain)
            return switch (s.subIndication()) {
                case "CRYPTO_CONSTRAINTS_FAILURE", "CRYPTO_CONSTRAINTS_FAILURE_NO_POE" ->
                        I18n.t("signatures.check.oldAlgorithm");
                case "OUT_OF_BOUNDS_NO_POE", "OUT_OF_BOUNDS_NOT_REVOKED" -> I18n.t("signatures.check.expired");
                case "REVOKED_NO_POE", "REVOKED_CA_NO_POE" -> I18n.t("signatures.check.revoked");
                case "REVOCATION_OUT_OF_BOUNDS_NO_POE", "TRY_LATER" -> I18n.t("signatures.check.noRevocationData");
                default -> I18n.t("signatures.check.indeterminate", why(s));
            };
        if (!result.store().available() && result.own().certificates().isEmpty()
                && (result.eu() == null || !result.eu().available()))
            return I18n.t("signatures.check.noRoots", store);
        if (!s.chain().isEmpty()) {
            X509Certificate top = s.chain().get(0).certificate();
            if (top.getSubjectX500Principal().equals(top.getIssuerX500Principal()) && !result.trusts(top))
                return I18n.t("signatures.check.rootUnknown", name(top), store);
            if (!top.getSubjectX500Principal().equals(top.getIssuerX500Principal()) && !result.trustsIssuerOf(top))
                return I18n.t("signatures.check.issuerMissing", name(top.getIssuerX500Principal().getName()));
        }
        return I18n.t("signatures.check.untrusted", why(s));
    }

    /**
     * A line of the checks: an icon (null for none) and a text that wraps and can be selected.
     */
    private JComponent check(String icon, String text) {
        checksText.append("- ").append(text).append('\n');
        JLabel label = new JLabel(icon == null ? null : UI.getIcon(icon));
        label.setVerticalAlignment(JLabel.TOP);
        int iconWidth = UI.getIcon("svg/status-ok").getIconWidth();
        label.setPreferredSize(new Dimension(iconWidth, label.getPreferredSize().height));
        JPanel line = new JPanel(new BorderLayout(label.getIconTextGap(), 0));
        line.add(label, BorderLayout.WEST);
        WrappedText area = wrapped(text, TEXT_WIDTH - iconWidth - label.getIconTextGap());
        // The first line in the middle of the icon.
        int top = (label.getPreferredSize().height - area.getFontMetrics(area.getFont()).getHeight()) / 2;
        area.setBorder(BorderFactory.createEmptyBorder(Math.max(0, top), 0, 0, 0));
        line.add(area, BorderLayout.CENTER);
        return line;
    }

    /**
     * A text that knows its height for a width before it is laid out, for the size of the dialog.
     */
    private static WrappedText wrapped(String text, int width) {
        WrappedText area = new WrappedText(text);
        area.setSize(width, Short.MAX_VALUE);
        return area;
    }

    /**
     * The common name of a certificate, else its whole subject.
     */
    static String name(X509Certificate c) {
        return name(c.getSubjectX500Principal().getName());
    }

    private static String name(String dn) {
        try {
            for (Rdn rdn : new LdapName(dn).getRdns())
                if (rdn.getType().equalsIgnoreCase("CN"))
                    return rdn.getValue().toString();
        } catch (Exception e) {
            // The whole name then.
        }
        return dn;
    }

    /**
     * A name as people read it: with spaces after the commas, and the e-mail address as text, not as an encoded OID.
     */
    static String readable(javax.security.auth.x500.X500Principal principal) {
        return principal.getName(javax.security.auth.x500.X500Principal.RFC1779,
                java.util.Map.of("1.2.840.113549.1.9.1", "EMAILADDRESS"));
    }

    /**
     * True if the certificate was valid when the signature was made.
     */
    private boolean validWhenSigned(X509Certificate c) {
        Date at = signature == null || signature.time() == null ? new Date() : signature.time().getTime();
        try {
            c.checkValidity(at);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void showCertificate(SignatureCheck.Link link) {
        selected = link == null ? null : link.certificate();
        save.setEnabled(selected != null);
        trust.setEnabled(selected != null && !result.trusts(selected));
        if (link == null) {
            certificateText.setText("");
            return;
        }
        certificateText.setText(describe(link));
        certificateText.setCaretPosition(0);
    }

    /**
     * A certificate of the chain, with whether it was valid when signed and where it comes from.
     */
    private String describe(SignatureCheck.Link link) {
        X509Certificate c = link.certificate();
        return describe(c, I18n.t(validWhenSigned(c)
                ? "signatures.cert.validWhenSigned" : "signatures.cert.invalidWhenSigned"))
                + (link.source() == SignatureCheck.Source.SIGNATURE ? I18n.t("signatures.cert.inSignature")
                : I18n.t("signatures.cert.fromStore", sourceName(link)));
    }

    /**
     * Subject, issuer, validity, serial number and fingerprint of a certificate, a line each.
     *
     * @param validNote Added to the validity, e.g. if it was valid when signed; null for none.
     */
    static String describe(X509Certificate c, String validNote) {
        DateFormat dates = DateFormat.getDateInstance(DateFormat.MEDIUM, I18n.getLocale());
        StringBuilder text = new StringBuilder();
        text.append(I18n.t("signatures.cert.subject", readable(c.getSubjectX500Principal()))).append('\n');
        text.append(I18n.t("signatures.cert.issuer", readable(c.getIssuerX500Principal()))).append('\n');
        String from = dates.format(c.getNotBefore());
        String to = dates.format(c.getNotAfter());
        text.append(validNote == null ? I18n.t("signatures.cert.validPlain", from, to)
                : I18n.t("signatures.cert.valid", from, to, validNote)).append('\n');
        text.append(I18n.t("signatures.cert.serial", c.getSerialNumber().toString(16).toUpperCase())).append('\n');
        try {
            byte[] sha = MessageDigest.getInstance("SHA-256").digest(c.getEncoded());
            text.append(I18n.t("signatures.cert.fingerprint", HexFormat.ofDelimiter(":").withUpperCase().formatHex(sha)))
                    .append('\n');
        } catch (Exception e) {
            Log.exception(e);
        }
        return text.toString();
    }

    /**
     * Adds the selected certificate to the own certificates of the program, after the user confirmed it. If a business
     * keeps the file, the user chooses: only for the business, or for all files. The windows check their signatures
     * again, so this dialog is closed: its result is outdated.
     */
    private void trustCertificate() {
        if (selected == null)
            return;
        Path file = Trust.programFile();
        if (keeping == null) {
            int answer = JOptionPane.showConfirmDialog(this,
                    I18n.t("trust.confirmOne", name(selected), AboutInfo.NAME) + "\n\n" + describe(selected, null),
                    I18n.t("signatures.trustCertificate"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
            if (answer != JOptionPane.OK_OPTION)
                return;
        } else {
            Object[] options = {I18n.t("trust.forBusiness", keeping.name()), I18n.t("trust.forAll"),
                    I18n.t("common.cancel")};
            int answer = JOptionPane.showOptionDialog(this,
                    I18n.t("trust.confirmChoice", name(selected), keeping.name()) + "\n\n" + describe(selected, null),
                    I18n.t("signatures.trustCertificate"), JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE,
                    null, options, options[0]);
            if (answer == 0)
                file = keeping.trustFile();
            else if (answer != 1)
                return;
        }
        try {
            Trust.add(file, List.of(selected));
            dispose();
        } catch (Exception e) {
            Log.exception(e);
            JOptionPane.showMessageDialog(this, I18n.t("trust.saveFailed", Errors.reason(e)), I18n.t("common.error"),
                    JOptionPane.ERROR_MESSAGE);
        }
    }

    private void saveCertificate() {
        if (selected == null)
            return;
        Preferences prefs = Preferences.getInstance();
        JFileChooser chooser = new JFileChooser(prefs.getString(Preferences.USER_PREF_LAST_SIG_DIR, null));
        chooser.setFileFilter(new FileNameExtensionFilter(I18n.t("signatures.cerFiles"), "cer", "crt"));
        chooser.setSelectedFile(new File(name(selected).replaceAll("[\\\\/:*?\"<>|]", "_") + ".cer"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION)
            return;
        Path file = chooser.getSelectedFile().toPath();
        if (!file.getFileName().toString().contains("."))
            file = file.resolveSibling(file.getFileName() + ".cer");
        if (Files.exists(file) && !UI.askOverwrite(this, file))
            return;
        try {
            byte[] certificate = selected.getEncoded();
            SafeFile.write(file, os -> os.write(certificate));
            if (file.getParent() != null)
                prefs.set(Preferences.USER_PREF_LAST_SIG_DIR, file.getParent().toString());
        } catch (Exception e) {
            Log.exception(e);
            JOptionPane.showMessageDialog(this, I18n.t("signatures.saveFailed", file, Errors.reason(e)),
                    I18n.t("common.error"), JOptionPane.ERROR_MESSAGE);
        }
    }

    /**
     * Shows a certificate of the chain: its name, where it is from, and if it was valid when it was signed.
     */
    private final class LinkRenderer extends DefaultTreeCellRenderer {
        @Override
        public Component getTreeCellRendererComponent(JTree t, Object value, boolean sel, boolean expanded,
                                                      boolean leaf, int row, boolean focus) {
            super.getTreeCellRendererComponent(t, value, sel, expanded, leaf, row, focus);
            if (!(value instanceof DefaultMutableTreeNode node)
                    || !(node.getUserObject() instanceof SignatureCheck.Link link)) {
                setIcon(null);
                return this;
            }
            X509Certificate c = link.certificate();
            String store = trustedIn(result);
            StringBuilder note = new StringBuilder(link.source() == SignatureCheck.Source.SIGNATURE
                    ? I18n.t("signatures.link.inSignature") : I18n.t("signatures.link.fromStore", sourceIn(link)));
            String icon = "svg/status-ok";
            boolean first = node.getParent() == null;
            boolean selfSigned = c.getSubjectX500Principal().equals(c.getIssuerX500Principal());
            if (first && signature != null && signature.state() == SignatureCheck.State.UNTRUSTED
                    && signature.chain().stream().allMatch(l -> l.source() == SignatureCheck.Source.SIGNATURE)) {
                if (selfSigned && !result.trusts(c)) {
                    note.append(" · ").append(I18n.t("signatures.link.notInStore", store));
                    icon = "svg/status-warning";
                } else if (!selfSigned && !result.trustsIssuerOf(c)) {
                    note.append(" · ").append(I18n.t("signatures.link.issuerMissing"));
                    icon = "svg/status-warning";
                }
            }
            if (!validWhenSigned(c)) {
                note.append(" · ").append(I18n.t("signatures.link.invalidWhenSigned"));
                icon = "svg/status-error";
            }
            if (signature != null && link == signature.chain().get(signature.chain().size() - 1))
                note.append(" · ").append(I18n.t("signatures.link.signer"));
            java.awt.Color gray = UIManager.getColor("Label.disabledForeground");
            // On the selected row the note has the color of the selection, gray would hardly be readable there.
            String color = gray == null ? "gray"
                    : String.format("#%02X%02X%02X", gray.getRed(), gray.getGreen(), gray.getBlue());
            setText(sel ? "<html>" + UI.escapeHtml(name(c)) + " – " + UI.escapeHtml(note.toString()) + "</html>"
                    : "<html>" + UI.escapeHtml(name(c)) + " <font color='" + color + "'>– "
                    + UI.escapeHtml(note.toString()) + "</font></html>");
            setIcon(UI.getIcon(icon));
            return this;
        }
    }
}
