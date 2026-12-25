package com.bw.ardenner.ui.invoicemanager;

import com.bw.ardenner.Errors;
import com.bw.ardenner.I18n;
import com.bw.ardenner.Log;
import com.bw.ardenner.Preferences;
import com.bw.ardenner.invoice.InvoiceData;
import com.bw.ardenner.invoice.Party;
import com.bw.ardenner.invoice.Role;
import com.bw.ardenner.invoicemanager.Business;
import com.bw.ardenner.invoicemanager.BusinessSettings;
import com.bw.ardenner.ui.NumberSpinner;
import com.bw.ardenner.ui.invoice.BusinessChooser;
import com.bw.ardenner.ui.invoice.PartyChooser;
import com.bw.ardenner.ui.invoice.PartyPanel;
import com.bw.ardenner.ui.wizard.WizardDialog;
import com.bw.ardenner.ui.wizard.WizardStep;

import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.JCheckBox;
import javax.swing.JRadioButton;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.ScrollPaneConstants;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * Makes a new business, empty or as copy of another one: name and folder, the own data (the first identity, which may
 * be taken over from another business) and the numbers. A copy takes the settings of the other business (see
 * {@link BusinessSettings#copyFrom}) and, as the user chooses, its identities, its contacts and its templates; never
 * its invoices, payments, letters or counters. The business is registered, see {@link Preferences#addBusiness}.
 */
public final class BusinessWizard {

    private final JTextField name = new JTextField(28);
    private final JTextField location = new JTextField(28);
    private final JLabel folderLabel = new JLabel(" ");
    private final Party identity = new Party();
    /**
     * The identity as the wizard filled it in: what differs was typed by the user.
     */
    private Party filled = new Party();
    private final PartyPanel identityPanel;
    private final JTextField invoicePattern = new JTextField(BusinessSettings.DEFAULT_INVOICE_PATTERN, 20);
    private final NumberSpinner nextInvoice = new NumberSpinner(1, 1, 99_999_999, 1);
    private final JTextField customerPattern = new JTextField(BusinessSettings.DEFAULT_CUSTOMER_PATTERN, 20);
    private final NumberSpinner nextCustomer = new NumberSpinner(1, 1, 99_999_999, 1);
    private final JLabel examples = new JLabel(" ");

    // The start: a new business or a copy.
    private final JRadioButton fresh = new JRadioButton(I18n.t("manager.wizard.fresh"), true);
    private final JRadioButton copy = new JRadioButton(I18n.t("manager.wizard.copy"));
    private final BusinessChooser source = new BusinessChooser(false);
    private final JCheckBox copyIdentities = new JCheckBox(I18n.t("manager.wizard.copy.identities"), true);
    private final JCheckBox copyContacts = new JCheckBox(I18n.t("manager.wizard.copy.contacts"));
    private final JCheckBox copyTemplates = new JCheckBox(I18n.t("manager.wizard.copy.templates"), true);
    /**
     * The business copied, null for a new one. Read again when the user chooses another.
     */
    private Business sourceBusiness;
    /**
     * Why it can't be read, null if it can or none is chosen.
     */
    private String sourceProblem;
    /**
     * Its identities, the first one is edited on the identity step.
     */
    private List<Party> sourceSellers = List.of();

    private BusinessWizard() {
        location.setText(new File(System.getProperty("user.home"), I18n.t("manager.folder.default")).getPath());
        // Only reads the identities of the other businesses, without the buttons that change them. The customer
        // number belongs to the other business.
        PartyPanel[] panel = new PartyPanel[1];
        BusinessChooser otherBusiness = new BusinessChooser(false);
        PartyChooser fromOther = new PartyChooser(Role.SELLER, otherBusiness.business(), identity, () -> {
            identity.customerId = null;
            filled = identity.copy();
            panel[0].reload();
        });
        fromOther.selectionOnly();
        otherBusiness.setOnChange(() -> fromOther.setBusiness(otherBusiness.business()));
        boolean others = otherBusiness.count() > 0;
        identityPanel = panel[0] = new PartyPanel(true, others ? I18n.t("party.fromBusiness") : null,
                others ? BusinessChooser.stacked(otherBusiness, fromOther) : null);
        identityPanel.setParty(identity);
        filled = identity.copy();
    }

    /**
     * Runs the wizard.
     *
     * @return The new business, null if the user cancelled.
     */
    public static Business run(Window owner) {
        BusinessWizard w = new BusinessWizard();
        Business[] created = new Business[1];
        List<WizardStep> steps = List.of(w.startStep(), w.nameStep(), w.identityStep(), w.numbersStep());
        WizardDialog dialog = new WizardDialog(owner, I18n.t("manager.wizard.title"), steps) {
            @Override
            protected boolean finish() {
                created[0] = w.create(this);
                return created[0] != null;
            }

            @Override
            public boolean mayClose() {
                return w.identity.sameData(w.filled) || askDiscard();
            }
        };
        dialog.run();
        if (created[0] != null)
            BusinessChooser.businessCreated();
        return created[0];
    }

    private Path folder() {
        String n = name.getText().trim().replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_");
        if (n.isEmpty() || location.getText().isBlank())
            return null;
        try {
            return Path.of(location.getText().trim()).resolve(n).toAbsolutePath().normalize();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * Makes the business. If something of it can't be made or copied, there is none: what was made already is removed, so
     * the user can try it again.
     *
     * @return Null if it failed, the user was told.
     */
    private Business create(Window parent) {
        Path folder = folder();
        boolean existed = Files.isDirectory(folder);
        boolean started = false;
        try {
            // Looked at some steps ago.
            if (existed && !isEmpty(folder))
                throw new IOException(I18n.t("manager.problem.notEmpty"));
            started = true;
            Business m = new Business(folder);
            Business from = copy.isSelected() ? sourceBusiness : null;
            BusinessSettings settings = new BusinessSettings();
            if (from != null)
                settings.copyFrom(from);
            settings.name = name.getText().trim();
            settings.invoicePattern = invoicePattern.getText().trim();
            settings.setNextInvoiceCounter(LocalDate.now().getYear(), (Integer) nextInvoice.getValue());
            settings.customerPattern = customerPattern.getText().trim();
            settings.lastCustomerNumber = (Integer) nextCustomer.getValue() - 1;
            m.create(settings, identity);
            if (from != null) {
                if (copyIdentities.isSelected() && sourceSellers.size() > 1) {
                    // The first one is the edited identity, the others are taken as they are.
                    List<Party> sellers = new ArrayList<>(InvoiceData.loadParties(m.settingsFile(), Role.SELLER));
                    for (Party p : sourceSellers.subList(1, sourceSellers.size()))
                        sellers.add(p.copy());
                    InvoiceData.saveParties(m.settingsFile(), sellers);
                }
                if (copyContacts.isSelected()) {
                    // The customer numbers are those of the new business.
                    List<Party> contacts = new ArrayList<>();
                    for (Party p : InvoiceData.loadParties(from.contactsFile())) {
                        Party c = p.copy();
                        c.customerId = null;
                        contacts.add(c);
                    }
                    settings.assignCustomerNumbers(contacts);
                    InvoiceData.saveParties(m.contactsFile(), contacts);
                    m.save(settings);
                }
                if (copyTemplates.isSelected())
                    m.copyTemplatesFrom(from);
            }
            Preferences.getInstance().addBusiness(m.folder().toString());
            return m;
        } catch (Exception e) {
            Log.exception(e);
            if (started)
                removeContent(folder, !existed);
            JOptionPane.showMessageDialog(parent, I18n.t("manager.createFailed", folder, Errors.reason(e)),
                    I18n.t("manager.wizard.title"), JOptionPane.ERROR_MESSAGE);
            return null;
        }
    }

    private static boolean isEmpty(Path folder) throws IOException {
        try (Stream<Path> content = Files.list(folder)) {
            return content.findAny().isEmpty();
        }
    }

    /**
     * Removes all that was made in a folder that was empty before.
     *
     * @param itself True to remove the folder, too.
     */
    private static void removeContent(Path folder, boolean itself) {
        if (!Files.isDirectory(folder))
            return;
        try (Stream<Path> files = Files.walk(folder)) {
            for (Path f : files.sorted(Comparator.reverseOrder()).toList())
                if (itself || !f.equals(folder))
                    Files.delete(f);
        } catch (IOException | UncheckedIOException e) {
            Log.exception(e);
        }
    }

    // ---------------------------------------------------------------- steps

    private static JPanel form() {
        JPanel p = new JPanel(new GridBagLayout());
        p.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
        return p;
    }

    private static void row(JPanel form, int row, String caption, JComponent field) {
        GridBagConstraints gc = new GridBagConstraints();
        gc.gridy = row;
        gc.anchor = GridBagConstraints.WEST;
        gc.insets = new Insets(4, 0, 4, 12);
        form.add(new JLabel(caption), gc);
        gc.gridx = 1;
        gc.weightx = 1;
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.insets = new Insets(4, 0, 4, 0);
        form.add(field, gc);
    }

    private static JPanel top(JComponent c) {
        JPanel p = new JPanel(new BorderLayout());
        p.add(c, BorderLayout.NORTH);
        return p;
    }

    private abstract static class Step implements WizardStep {
        private final String title;
        private final JComponent component;

        Step(String title, JComponent component) {
            this.title = title;
            this.component = component;
        }

        @Override
        public String title() {
            return title;
        }

        @Override
        public JComponent component() {
            return component;
        }

        @Override
        public void onEnter() {
        }
    }

    /**
     * Takes the values of the business to copy into the other steps: the number patterns and the first identity.
     */
    private void readSource() {
        sourceBusiness = null;
        sourceSellers = List.of();
        sourceProblem = null;
        Business chosen = copy.isSelected() ? source.business() : null;
        if (chosen == null) {
            invoicePattern.setText(BusinessSettings.DEFAULT_INVOICE_PATTERN);
            customerPattern.setText(BusinessSettings.DEFAULT_CUSTOMER_PATTERN);
            return;
        }
        try {
            Business b = Business.open(chosen.folder());
            sourceSellers = InvoiceData.loadParties(b.settingsFile(), Role.SELLER);
            sourceBusiness = b;
        } catch (IOException e) {
            Log.exception(e);
            sourceProblem = Errors.reason(e);
            return;
        }
        invoicePattern.setText(sourceBusiness.invoicePattern());
        customerPattern.setText(sourceBusiness.customerPattern());
        if (copyIdentities.isSelected() && !sourceSellers.isEmpty()) {
            identity.copyFrom(sourceSellers.get(0));
            identity.customerId = null;
            filled = identity.copy();
            identityPanel.reload();
        }
    }

    private WizardStep startStep() {
        ButtonGroup group = new ButtonGroup();
        group.add(fresh);
        group.add(copy);
        boolean others = source.count() > 0;
        copy.setEnabled(others);
        // The first business takes over what the user saved without one.
        if (source.count() == 1 && source.business() != null && source.business().isDefault()) {
            copy.setSelected(true);
            copyContacts.setSelected(true);
        }
        JPanel form = form();
        GridBagConstraints gc = new GridBagConstraints();
        gc.gridx = 0;
        gc.anchor = GridBagConstraints.WEST;
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.weightx = 1;
        gc.insets = new Insets(4, 0, 4, 0);
        form.add(fresh, gc);
        form.add(copy, gc);
        gc.insets = new Insets(4, 24, 4, 0);
        form.add(source, gc);
        form.add(copyIdentities, gc);
        form.add(copyContacts, gc);
        form.add(copyTemplates, gc);
        copyIdentities.setToolTipText(I18n.t("manager.wizard.copy.identities.tip"));
        copyContacts.setToolTipText(I18n.t("manager.wizard.copy.contacts.tip"));
        copyTemplates.setToolTipText(I18n.t("manager.wizard.copy.templates.tip"));
        Runnable update = () -> {
            boolean on = copy.isSelected();
            for (JComponent c : new JComponent[]{source, copyIdentities, copyContacts, copyTemplates})
                c.setEnabled(on);
            readSource();
        };
        fresh.addActionListener(e -> update.run());
        copy.addActionListener(e -> update.run());
        copyIdentities.addActionListener(e -> readSource());
        source.setOnChange(update);
        update.run();
        JPanel panel = top(form);
        panel.add(wrapped(I18n.t(others ? "manager.wizard.start.text" : "manager.wizard.start.noOther")),
                BorderLayout.CENTER);
        return new Step(I18n.t("manager.wizard.start"), panel) {
            @Override
            public List<String> problems() {
                if (sourceProblem != null)
                    return List.of(sourceProblem);
                return copy.isSelected() && sourceBusiness == null
                        ? List.of(I18n.t("manager.wizard.copy.none")) : List.of();
            }
        };
    }

    private WizardStep nameStep() {
        JPanel form = form();
        row(form, 0, I18n.t("manager.settings.name"), name);
        JButton browse = new JButton(I18n.t("invoiceList.browse"));
        browse.addActionListener(e -> {
            JFileChooser chooser = new JFileChooser(location.getText());
            chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            chooser.setDialogTitle(I18n.t("manager.wizard.location"));
            if (chooser.showOpenDialog(form) == JFileChooser.APPROVE_OPTION)
                location.setText(chooser.getSelectedFile().getPath());
        });
        JPanel locationRow = new JPanel(new BorderLayout(6, 0));
        locationRow.add(location, BorderLayout.CENTER);
        locationRow.add(browse, BorderLayout.EAST);
        row(form, 1, I18n.t("manager.wizard.location"), locationRow);
        row(form, 2, I18n.t("manager.settings.folder"), folderLabel);
        JPanel panel = top(form);
        panel.add(wrapped(I18n.t("manager.wizard.name.text")), BorderLayout.CENTER);
        return new Step(I18n.t("manager.wizard.name"), panel) {
            @Override
            public List<String> problems() {
                Path folder = folder();
                folderLabel.setText(folder == null ? " " : folder.toString());
                if (name.getText().isBlank())
                    return List.of(I18n.t("manager.problem.name"));
                if (folder == null)
                    return List.of(I18n.t("manager.problem.location"));
                if (Business.isBusiness(folder))
                    return List.of(I18n.t("manager.problem.exists"));
                if (Files.exists(folder) && !Files.isDirectory(folder))
                    return List.of(I18n.t("manager.problem.location"));
                if (Files.isDirectory(folder)) {
                    try {
                        if (!isEmpty(folder))
                            return List.of(I18n.t("manager.problem.notEmpty"));
                    } catch (IOException e) {
                        return List.of(Errors.reason(e));
                    }
                }
                return List.of();
            }
        };
    }

    private WizardStep identityStep() {
        JScrollPane scroll = new JScrollPane(identityPanel, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(null);
        JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.add(wrapped(I18n.t("manager.wizard.identity.text")), BorderLayout.NORTH);
        panel.add(scroll, BorderLayout.CENTER);
        return new Step(I18n.t("manager.wizard.identity"), panel) {
            @Override
            public List<String> problems() {
                return identity.fullName() == null
                        ? List.of(I18n.t("manager.problem.identityName")) : List.of();
            }

            @Override
            public void onEnter() {
                if (identity.fullName() == null && !name.getText().isBlank()) {
                    identity.name = name.getText().trim();
                    filled.name = identity.name;
                    identityPanel.reload();
                }
            }
        };
    }

    private WizardStep numbersStep() {
        JPanel form = form();
        row(form, 0, I18n.t("manager.settings.invoiceNumbers"), line(invoicePattern, new JLabel(I18n.t("manager.settings.pattern.help"))));
        row(form, 1, I18n.t("manager.settings.nextInvoice", String.valueOf(LocalDate.now().getYear())), line(nextInvoice));
        row(form, 2, I18n.t("manager.settings.customerNumbers"), line(customerPattern));
        row(form, 3, I18n.t("manager.settings.nextCustomer"), line(nextCustomer));
        row(form, 4, "", examples);
        JPanel panel = top(form);
        panel.add(wrapped(I18n.t("manager.wizard.numbers.text")), BorderLayout.CENTER);
        return new Step(I18n.t("manager.wizard.numbers"), panel) {
            @Override
            public List<String> problems() {
                String invoice = invoicePattern.getText().trim(), customer = customerPattern.getText().trim();
                boolean ok = BusinessSettings.isValidPattern(invoice) && BusinessSettings.isValidPattern(customer);
                String wrong = nextInvoice.isWrong() ? nextInvoice.problem() : nextCustomer.problem();
                int year = LocalDate.now().getYear();
                examples.setText(ok && wrong == null ? I18n.t("manager.wizard.examples",
                        BusinessSettings.format(invoice, year, (Integer) nextInvoice.getValue()),
                        BusinessSettings.format(customer, year, (Integer) nextCustomer.getValue())) : " ");
                if (!ok)
                    return List.of(I18n.t("manager.problem.pattern"));
                return wrong == null ? List.of() : List.of(wrong);
            }
        };
    }

    /**
     * A text that wraps at the width of a step.
     */
    private static JLabel wrapped(String text) {
        JLabel label = new JLabel("<html><div style='width:480px'>" + text + "</div></html>");
        label.setBorder(BorderFactory.createEmptyBorder(12, 0, 0, 0));
        label.setVerticalAlignment(JLabel.TOP);
        return label;
    }

    private static JPanel line(JComponent... components) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEADING, 8, 0));
        for (JComponent c : components)
            p.add(c);
        return p;
    }
}
