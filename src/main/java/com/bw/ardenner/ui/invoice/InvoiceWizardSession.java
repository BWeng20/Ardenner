package com.bw.ardenner.ui.invoice;

import com.bw.ardenner.DocumentTypes;
import com.bw.ardenner.Errors;
import com.bw.ardenner.FileState;
import com.bw.ardenner.I18n;
import com.bw.ardenner.Log;
import com.bw.ardenner.Preferences;
import com.bw.ardenner.invoice.InvoiceData;
import com.bw.ardenner.invoice.InvoiceFinding;
import com.bw.ardenner.invoice.InvoiceDocument;
import com.bw.ardenner.invoice.Party;
import com.bw.ardenner.invoice.Role;
import com.bw.ardenner.invoicemanager.Business;
import com.bw.ardenner.invoicemanager.BusinessSettings;
import com.bw.ardenner.invoicemanager.InvoiceDraft;
import com.bw.ardenner.template.TemplateFile;
import com.bw.ardenner.ui.UI;
import com.bw.ardenner.ui.template.LayoutEditorDialog;
import com.bw.ardenner.ui.wizard.WizardDialog;
import com.bw.ardenner.ui.wizard.WizardHost;
import com.bw.ardenner.ui.wizard.WizardStep;
import com.fasterxml.jackson.databind.node.ObjectNode;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.UIManager;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Window;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * One run of the e-invoice wizard: the invoice with its fields, the choices of the user (what to do, the template and
 * its layout) and the steps. The data steps (seller, buyer, items, payment) are made here from the invoice fields
 * ({@link InvoiceFields}), the others are classes of their own. For experts, a button below the steps shows all
 * values of the XML ({@link AllFieldsDialog}).<br>
 * The problems of the invoice are calculated after a change (the invoice is processed completely, so a moment after
 * typing) and kept per step: the dialog asks the steps for their problems all the time.<br>
 * The other windows can be used beside the wizard, also a second one: what the invoice belongs to is kept in its
 * {@link InvoiceContext}. An invoice that isn't finished can be stored as an {@link InvoiceDraft}.
 */
final class InvoiceWizardSession {

    /**
     * Where the pages of the invoice come from.
     */
    enum Pages {
        /**
         * The generated empty page, without letterhead, see {@link com.bw.ardenner.template.BlankTemplate}.
         */
        BLANK,
        /**
         * A template.
         */
        TEMPLATE,
        /**
         * An existing PDF, whose pages stay as they are: the invoice is attached to it.
         */
        EXISTING
    }

    static final int GOAL = 0;
    static final int SELLER = 1;
    static final int BUYER = 2;
    static final int ITEMS = 3;
    static final int PAYMENT = 4;
    static final int TEMPLATE = 5;
    static final int REVIEW = 6;

    final WizardHost host;
    final InvoiceData data;
    final InvoiceFields fields;
    final ItemsPanel items;
    Pages pages = Pages.TEMPLATE;
    /**
     * The PDF the invoice is attached to, for {@link Pages#EXISTING}.
     */
    Path existingPdf;
    /**
     * The template file and what it contains, null before a template was chosen and read.
     */
    Path template;
    TemplateFile.Template opened;

    private final List<WizardStep> steps = new ArrayList<>();
    private final GoalStep goal;
    private final ReviewStep review;
    private WizardDialog dialog;
    /**
     * With the file of the draft, once the invoice is stored in one.
     */
    private InvoiceContext context;
    /**
     * The next free number as the invoice got it: as long as it has this one, the user didn't choose the number.
     */
    private String proposedNumber;
    /**
     * The day the invoice got as its date: as long as it has this one, the user didn't choose the date. Null if they did
     * in the draft.
     */
    private LocalDate proposedDate = LocalDate.now();
    /**
     * The step a draft goes on with.
     */
    private int firstStep = GOAL;
    /**
     * What isn't as it was stored in the draft, for the user.
     */
    private final List<String> news = new ArrayList<>();

    /**
     * Discounts and charges on the whole invoice, only shown if there are any.
     */
    private final JLabel allowancesCaption = caption(I18n.t("print.totals.allowances"));
    private final JLabel allowancesValue = new JLabel(" ", SwingConstants.RIGHT);
    private final JLabel netValue = new JLabel(" ", SwingConstants.RIGHT);
    private final JLabel vatValue = new JLabel(" ", SwingConstants.RIGHT);
    private final JLabel grossValue = new JLabel(" ", SwingConstants.RIGHT);
    private final JLabel bankLine = new JLabel();
    private final Timer updateTimer = new Timer(200, e -> refresh());
    /**
     * The invoice as it was before the user changed it, see {@link #isChanged()}.
     */
    private ObjectNode unchanged;

    /**
     * The problems of the data per step.
     */
    private final List<List<String>> stepProblems = new ArrayList<>();
    /**
     * What the user should have a look at, per step.
     */
    private final List<List<String>> stepHints = new ArrayList<>();

    /**
     * A new invoice.
     */
    InvoiceWizardSession(WizardHost host, InvoiceContext context) {
        this(host, context, null, null);
    }

    /**
     * A new invoice to the buyer, e.g. a contact of the Invoice Manager: its payment conditions are used as with a
     * buyer chosen in the wizard.
     */
    InvoiceWizardSession(WizardHost host, InvoiceContext context, Party buyer) {
        this(host, context, null, null);
        data.buyer.copyFrom(buyer);
        data.applyBuyerPaymentDefaults();
        fields.reload();
        fields.selectMatchingPresets();
        refresh();
    }

    /**
     * Goes on with a draft. If the user didn't choose the number and the date, the invoice gets the next free number and
     * the date of today.
     */
    InvoiceWizardSession(WizardHost host, InvoiceContext context, InvoiceDraft draft) {
        this(host, context, draft.data, draft.source);
        DateTimeFormatter dates = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(I18n.getLocale());
        String number = data.number;
        LocalDate date = data.issueDate;
        LocalDate due = data.dueDate;
        if (draft.ownDate)
            proposedDate = null;
        else if (!proposedDate.equals(date)) {
            data.issueDate = proposedDate;
            data.updateDueDate();
            news.add(I18n.t("wizard.draft.date", dates.format(proposedDate), dates.format(date)));
            if (due == null)
                // It was empty, the user saw that.
                data.dueDate = null;
            else if (data.dueDate != null && !due.equals(data.dueDate))
                news.add(I18n.t("wizard.draft.due", dates.format(data.dueDate), dates.format(due)));
        }
        if (draft.ownNumber)
            proposedNumber = null;
        else {
            useNumber(proposeNumber(business(), data.issueDate));
            if (!Objects.equals(number, data.number))
                news.add(I18n.t("wizard.draft.number", data.number, number));
        }
        firstStep = draft.step;
        Path pdf = draft.pdf;
        if (pdf != null && !Files.isRegularFile(pdf)) {
            news.add(I18n.t("wizard.draft.noPdf", pdf));
            pdf = null;
            firstStep = GOAL;
        }
        for (Pages p : Pages.values())
            if (p.name().equals(draft.pages))
                goal.usePages(p, draft.template, pdf);
        // The template is loaded there.
        if (firstStep == REVIEW && pages != Pages.EXISTING)
            firstStep = TEMPLATE;
        fields.reload();
        refresh();
    }

    /**
     * @param start     The data to start with, e.g. a cancellation invoice made from the invoice it cancels, see
     *                  {@link InvoiceData#fromXml}. Null for a new invoice.
     * @param startName What the data is, shown in the first step as the name of the XML. Null if they are new.
     */
    InvoiceWizardSession(WizardHost host, InvoiceContext context, InvoiceData start, String startName) {
        this.host = host;
        this.context = context;
        data = start != null ? start : newInvoice(business());
        proposedNumber = data.number;
        data.businessPaymentDays = business() == null ? null : business().paymentDays();
        if (start == null)
            data.updateDueDate();
        fields = new InvoiceFields(data, business(), this::changed);
        items = new ItemsPanel(fields);
        updateTimer.setRepeats(false);
        for (int i = 0; i <= REVIEW; ++i) {
            stepProblems.add(List.of());
            stepHints.add(List.of());
        }

        goal = new GoalStep(this);
        // The due date and the terms stay as they were given, also if there are none.
        if (startName != null)
            goal.dataLoaded(startName);
        steps.add(goal);
        steps.add(new DataStep(I18n.t("ui.invoice.role.seller"), SELLER, sellerPanel()));
        steps.add(new DataStep(I18n.t("ui.invoice.role.buyer"), BUYER, buyerPanel()));
        steps.add(new DataStep(I18n.t("wizard.items"), ITEMS, itemsPanel()));
        steps.add(new DataStep(I18n.t("wizard.payment"), PAYMENT, paymentPanel()));
        steps.add(new TemplateStep(this));
        review = new ReviewStep(this);
        steps.add(review);
        // Fill the fields from the data.
        fields.reload();
        items.reload();
        refresh();
    }

    /**
     * The window of a session.
     */
    private final class SessionDialog extends WizardDialog {

        SessionDialog(String title) {
            super(host.window(), title, steps);
        }

        @Override
        protected boolean finish() {
            return review.finish();
        }

        @Override
        public boolean mayClose() {
            return !isChanged() || askDraft();
        }

        InvoiceContext context() {
            return context;
        }
    }

    /**
     * The windows of all sessions.
     */
    private static List<SessionDialog> openDialogs() {
        List<SessionDialog> dialogs = new ArrayList<>();
        for (Window w : Window.getWindows())
            if (w instanceof SessionDialog d && d.isVisible())
                dialogs.add(d);
        return dialogs;
    }

    /**
     * See {@link EInvoiceWizard#showDraft}.
     */
    static boolean showDraft(Path draft) {
        for (SessionDialog d : openDialogs())
            if (draft.equals(d.context().draft())) {
                d.toFront();
                return true;
            }
        return false;
    }

    /**
     * See {@link EInvoiceWizard#showRecurring}.
     */
    static boolean showRecurring(Business business, BusinessSettings.Recurring recurring) {
        for (SessionDialog d : openDialogs()) {
            BusinessSettings.Recurring r = d.context().recurring();
            if (r != null && r.isSameInvoice(recurring) && d.context().business().folder().equals(business.folder())) {
                d.toFront();
                return true;
            }
        }
        return false;
    }

    /**
     * Shows the wizard beside the other windows.
     */
    void open() {
        String title = I18n.t("wizard.invoice.title");
        if (context.draft() != null)
            title += " \u2013 " + I18n.t("wizard.draft.title");
        dialog = new SessionDialog(title);
        setUnchanged();
        review.setDialog(dialog);
        JButton allFields = new JButton(I18n.t("wizard.allFields"), UI.getIcon("svg/button-all-fields"));
        allFields.setToolTipText(I18n.t("wizard.allFields.tip"));
        allFields.addActionListener(e -> showAllFields(null));
        dialog.addStripButton(allFields, SELLER);
        dialog.setHelp("help.wizard.invoice.text");
        if (firstStep != GOAL)
            dialog.goTo(firstStep);
        dialog.open();
        if (!news.isEmpty())
            JOptionPane.showMessageDialog(dialog, I18n.t("wizard.draft.news") + "\n\n" + String.join("\n", news), title,
                    JOptionPane.INFORMATION_MESSAGE);
    }

    // ---------------------------------------------------------------- unfinished invoices

    /**
     * The invoice as it is now is what the wizard starts with: the user has entered nothing that could be lost.
     */
    void setUnchanged() {
        unchanged = state();
    }

    /**
     * What the user would lose: the invoice, and with a draft where its pages come from (a new invoice starts with the
     * last choice anyway).
     */
    private ObjectNode state() {
        ObjectNode state = data.toDraft();
        if (context.draft() != null)
            state.put("pages", pages + " " + template + " " + existingPdf);
        return state;
    }

    /**
     * True if the user changed the invoice since {@link #setUnchanged()}.
     */
    boolean isChanged() {
        if (!items.stopEditing() || !fields.invalidInput().isEmpty())
            // What the user typed would be lost.
            return true;
        try {
            return !state().equals(unchanged);
        } catch (RuntimeException e) {
            // The user has to be able to close the wizard in any case.
            Log.exception(e);
            return true;
        }
    }

    /**
     * Asks before an invoice that isn't finished is lost: it can be stored as a draft.
     *
     * @return True if the window may be closed.
     */
    private boolean askDraft() {
        String again = context.draft() == null ? "" : ".again";
        String message = I18n.t("wizard.draft.ask" + again);
        List<String> lost = new ArrayList<>(fields.invalidInput().values());
        if (items.invalidInput() != null)
            lost.add(items.invalidInput());
        if (!lost.isEmpty())
            message += "\n\n" + I18n.t("wizard.draft.invalid") + "\n" + String.join("\n", lost);
        Object[] options = {I18n.t("wizard.draft.store" + again), I18n.t("wizard.draft.discard" + again),
                I18n.t("wizard.draft.goOn")};
        int answer = JOptionPane.showOptionDialog(dialog, message, dialog.getTitle(), JOptionPane.DEFAULT_OPTION,
                JOptionPane.QUESTION_MESSAGE, null, options, options[0]);
        return answer == 0 ? storeDraft() : answer == 1;
    }

    /**
     * Stores the invoice as a draft, in the file it is in already or in a new one.
     *
     * @return False if it wasn't stored, the user knows why.
     */
    private boolean storeDraft() {
        InvoiceDraft draft = new InvoiceDraft();
        draft.data = data;
        draft.source = goal.source();
        draft.ownNumber = data.number == null || !data.number.equals(proposedNumber);
        draft.ownDate = data.issueDate == null || !data.issueDate.equals(proposedDate);
        draft.pages = pages.name();
        draft.template = pages == Pages.TEMPLATE ? template : null;
        draft.pdf = pages == Pages.EXISTING ? existingPdf : null;
        draft.step = dialog.step();
        draft.recurring = context.recurring();
        try {
            Path file = context.draft();
            if (file != null && context.opened().isChanged()) {
                Object[] options = {I18n.t("wizard.draft.changed.new"), I18n.t("wizard.draft.changed.replace"),
                        I18n.t("common.cancel")};
                int answer = JOptionPane.showOptionDialog(dialog, I18n.t("wizard.draft.changed"), dialog.getTitle(),
                        JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[0]);
                if (answer == 0)
                    file = null;
                else if (answer != 1)
                    return false;
            }
            FileState stored = business().storeDraft(draft, file);
            context = new InvoiceContext(business(), context.recurring(), draft.file, stored);
        } catch (IOException e) {
            Log.exception(e);
            JOptionPane.showMessageDialog(dialog, I18n.t("wizard.draft.failed", Errors.reason(e)), dialog.getTitle(),
                    JOptionPane.ERROR_MESSAGE);
            return false;
        }
        // It may stay open, e.g. if the program isn't closed after all.
        setUnchanged();
        host.draftStored(context);
        return true;
    }

    // ---------------------------------------------------------------- number

    /**
     * Gives the invoice the next free number, also in the remittance information if that is the number.
     */
    private void useNumber(String number) {
        if (data.number != null && data.number.equals(data.paymentReference))
            data.paymentReference = number;
        data.number = number;
        proposedNumber = number;
    }

    /**
     * The data were replaced by those of a new invoice.
     */
    void started(InvoiceData fresh) {
        proposedNumber = fresh.number;
        proposedDate = fresh.issueDate;
    }

    /**
     * If no other invoice of the business got the number since this one was started, e.g. one of a second wizard.
     */
    boolean isNumberFree() {
        return data.number == null || !usedNumbers(business()).contains(data.number.trim());
    }

    /**
     * Offers the next free number instead of one that is used.
     *
     * @return True if the invoice has it now.
     */
    boolean askNextNumber() {
        String next = proposeNumber(business(), data.issueDate);
        if (JOptionPane.showConfirmDialog(dialog, I18n.t("wizard.numberUsed", data.number, next), dialog.getTitle(),
                JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION)
            return false;
        useNumber(next);
        fields.reload();
        refresh();
        return true;
    }

    /**
     * Stores the finished invoice.
     *
     * @return False if it wasn't stored, the user knows why.
     */
    boolean store(byte[] pdf) {
        return host.openGenerated(pdf, context);
    }

    // ---------------------------------------------------------------- pages

    /**
     * Checks that a PDF that was chosen as template is one for invoices. If it is no template, the user is told so, and
     * the invoice is attached to the PDF instead ({@link Pages#EXISTING}): its pages stay as they are.
     *
     * @return True if it can be used, also if it has a password. False also if it is a template for letters or can't be
     * read, the user was told; the pages stay as they were chosen then.
     */
    boolean checkTemplate(Component parent, Path file) {
        try {
            TemplateFile.Info info = TemplateFile.info(file);
            if (info != null && (info.encrypted() || InvoiceDocument.ID.equals(info.document())))
                return true;
            if (info != null) {
                JOptionPane.showMessageDialog(parent, I18n.t("wizard.goal.letterTemplate", file.getFileName()),
                        I18n.t("wizard.invoice.title"), JOptionPane.WARNING_MESSAGE);
                return false;
            }
        } catch (IOException e) {
            Log.exception(e);
            JOptionPane.showMessageDialog(parent, I18n.t("wizard.goal.templateUnreadable", file.getFileName(),
                    Errors.reason(e)), I18n.t("wizard.invoice.title"), JOptionPane.ERROR_MESSAGE);
            return false;
        }
        JOptionPane.showMessageDialog(parent, I18n.t("wizard.goal.notTemplate", file.getFileName()),
                I18n.t("wizard.invoice.title"), JOptionPane.INFORMATION_MESSAGE);
        pages = Pages.EXISTING;
        existingPdf = file.toAbsolutePath();
        template = null;
        opened = null;
        Preferences.getInstance().set(Preferences.USER_PREF_WIZARD_PAGES, pages.name());
        return false;
    }

    /**
     * Takes a template for the pages of the invoice. It has to be opened then.
     */
    void useTemplate(Path file) {
        pages = Pages.TEMPLATE;
        Preferences.getInstance().set(Preferences.USER_PREF_WIZARD_PAGES, pages.name());
        template = file.toAbsolutePath();
        opened = null;
        Preferences.getInstance().addRecentTemplate(DocumentTypes.INVOICE, template.toString());
    }

    /**
     * Opens the layout editor of the template. If it was saved under another name, the invoice uses that template.
     */
    void editLayout() {
        Path saved = LayoutEditorDialog.edit(dialog, template);
        if (saved != null && !saved.toAbsolutePath().equals(template))
            useTemplate(saved);
    }

    WizardDialog dialog() {
        return dialog;
    }

    /**
     * The business sellers and buyers come from and the invoice is stored in.
     */
    Business business() {
        return context.business();
    }

    String stepTitle(int index) {
        return steps.get(index).title();
    }

    // ---------------------------------------------------------------- the data steps

    private JComponent sellerPanel() {
        return withHint(I18n.t("wizard.seller.hint"), fields.party(Role.SELLER));
    }

    private JComponent buyerPanel() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(fields.party(Role.BUYER), BorderLayout.CENTER);
        FormPanel reference = new FormPanel(true);
        reference.row(I18n.t("invoice.field.buyerReference"), fields.buyerReference());
        panel.add(reference, BorderLayout.SOUTH);
        return withHint(I18n.t("wizard.buyer.hint"), panel);
    }

    private JComponent itemsPanel() {
        FormPanel form = new FormPanel(false);
        form.pairRow(I18n.t("invoice.field.number"), fields.number(), I18n.t("invoice.field.currency"), fields.currency(), true);
        // Date fields keep their natural width: two of them in one row.
        form.compactRow(I18n.t("invoice.issueDate"), twoDates(fields.issueDate(), I18n.t("invoice.field.deliveryDate"),
                fields.deliveryDate()));
        form.compactRow(I18n.t("invoice.field.serviceFrom"), twoDates(fields.periodStart(), I18n.t("invoice.field.serviceTo"),
                fields.periodEnd()));
        form.row(I18n.t("invoice.field.note"), fields.note());
        // The choice doesn't grow with the lines of the text.
        JPanel choice = new JPanel(new BorderLayout());
        choice.add(fields.zeroVat(), BorderLayout.NORTH);
        JPanel zeroVat = new JPanel(new BorderLayout(6, 0));
        zeroVat.add(choice, BorderLayout.WEST);
        zeroVat.add(fields.vatExemptionReason(), BorderLayout.CENTER);
        form.row(I18n.t("invoice.field.zeroVat"), zeroVat);

        JPanel totals = new JPanel(new FlowLayout(FlowLayout.TRAILING, 14, 0));
        totals.add(allowancesCaption);
        totals.add(allowancesValue);
        totals.add(caption(I18n.t("invoice.netAmount")));
        totals.add(netValue);
        totals.add(caption(I18n.t("invoice.vat")));
        totals.add(vatValue);
        JLabel gross = caption(I18n.t("invoice.field.total"));
        gross.setFont(gross.getFont().deriveFont(Font.BOLD));
        grossValue.setFont(grossValue.getFont().deriveFont(Font.BOLD));
        totals.add(gross);
        totals.add(grossValue);

        JPanel panel = new JPanel(new BorderLayout(0, 6));
        panel.add(form, BorderLayout.NORTH);
        panel.add(items, BorderLayout.CENTER);
        panel.add(totals, BorderLayout.SOUTH);
        return panel;
    }

    private static JComponent twoDates(JComponent first, String caption, JComponent second) {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEADING, 10, 0));
        row.add(first);
        row.add(new JLabel(caption));
        row.add(second);
        return row;
    }

    private JComponent paymentPanel() {
        // Left aligned with the labels of the form below.
        JPanel bank = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
        bank.setBorder(BorderFactory.createEmptyBorder(6, 10, 4, 10));
        bank.add(bankLine);
        bank.add(Box.createHorizontalStrut(10));
        JButton edit = new JButton(I18n.t("wizard.payment.editSeller"));
        edit.addActionListener(e -> dialog.goTo(SELLER));
        bank.add(edit);
        // The bank account first: it is what the buyer pays to.
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(bank, BorderLayout.NORTH);
        panel.add(new PaymentPanel(fields), BorderLayout.CENTER);
        return withHint(I18n.t("wizard.payment.hint"), panel);
    }

    private static JComponent withHint(String hint, JComponent content) {
        JPanel panel = new JPanel(new BorderLayout(0, 4));
        JLabel label = new JLabel(hint);
        label.setBorder(BorderFactory.createEmptyBorder(0, 10, 0, 0));
        label.setForeground(UIManager.getColor("Label.disabledForeground"));
        panel.add(label, BorderLayout.NORTH);
        panel.add(content, BorderLayout.CENTER);
        return panel;
    }

    private static JLabel caption(String text) {
        JLabel l = new JLabel(text);
        l.setForeground(UIManager.getColor("Label.disabledForeground"));
        return l;
    }

    /**
     * A step with the form of the invoice data; it is complete if the data of its own step is.
     */
    private final class DataStep implements WizardStep {
        private final String title;
        private final int index;
        private final JComponent component;

        DataStep(String title, int index, JComponent component) {
            this.title = title;
            this.index = index;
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
        public List<String> problems() {
            return problemsOf(index);
        }

        @Override
        public List<String> hints() {
            return hintsOf(index);
        }

        @Override
        public void endInput() {
            items.stopEditing();
            refresh();
        }

        @Override
        public void onEnter() {
            endInput();
            if (index == PAYMENT) {
                String iban = data.seller.iban == null || data.seller.iban.isBlank() ? null
                        : InvoiceFormats.formatIban(data.seller.iban);
                bankLine.setText(iban == null ? I18n.t("wizard.payment.noIban") : I18n.t("wizard.payment.iban", iban));
            }
        }
    }

    /**
     * Shows all values of the XML, also those without a field in the steps.
     *
     * @param path The value to select, see {@link InvoiceData.XmlField#path()}. Null for none.
     */
    void showAllFields(String path) {
        AllFieldsDialog.show(dialog, this, path);
        // The step shows the changes, the review generates the invoice again.
        dialog.showStepAgain();
    }

    /**
     * After the XML was changed in {@link AllFieldsDialog}: the fields take the values over, the sums are calculated
     * again.
     */
    void xmlChanged() {
        data.readFromChangedDocument();
        fields.reload();
        items.reload();
        fields.selectMatchingPresets();
        refresh();
    }

    // ---------------------------------------------------------------- problems

    /**
     * Called after the user changed a value.
     */
    private void changed() {
        updateTimer.restart();
    }

    /**
     * Calculates the sums and the problems of the invoice, and adapts the fields to the profile.
     */
    void refresh() {
        updateTimer.stop();
        String totalsError = null;
        String currency = data.currency == null ? null : data.currency.trim().toUpperCase(Locale.ROOT);
        try {
            InvoiceData.Totals t = data.totals();
            Locale locale = fields.locale;
            BigDecimal allowances = BigDecimal.ZERO;
            for (InvoiceData.Allowance a : data.allowances())
                allowances = allowances.add(a.amount());
            allowancesValue.setText(InvoiceFormats.formatAmount(allowances.toPlainString(), currency, locale));
            allowancesCaption.setVisible(allowances.signum() != 0);
            allowancesValue.setVisible(allowances.signum() != 0);
            netValue.setText(InvoiceFormats.formatAmount(t.net().toPlainString(), currency, locale));
            vatValue.setText(InvoiceFormats.formatAmount(t.vat().toPlainString(), currency, locale));
            grossValue.setText(InvoiceFormats.formatAmount(t.gross().toPlainString(), currency, locale));
        } catch (Exception e) {
            Log.error("Failed to calculate the invoice sums: %s", e);
            totalsError = Errors.reason(e);
            netValue.setText("–");
            vatValue.setText("–");
            grossValue.setText("–");
        }
        // After the sums: a profile without items fills the amounts from the items.
        fields.updateForProfile();
        items.updateForProfile();

        stepProblems.replaceAll(p -> new ArrayList<>());
        fields.invalidInput().forEach((field, reason) -> stepProblems.get(
                SwingUtilities.isDescendingFrom(field, steps.get(PAYMENT).component()) ? PAYMENT : ITEMS).add(reason));
        if (totalsError != null)
            stepProblems.get(ITEMS).add(I18n.t("invoice.items.sumsError", totalsError));
        for (InvoiceData.DataProblem p : data.check()) {
            stepProblems.get(stepOf(p.part())).add(p.text());
            if (p.withItems())
                stepProblems.get(ITEMS).add(p.text());
        }
        stepHints.set(SELLER, data.hints(Role.SELLER));
        stepHints.set(BUYER, data.hints(Role.BUYER));
        stepHints.set(ITEMS, data.hints());
    }

    /**
     * What the user should have a look at in a step, without preventing them from going on.
     */
    List<String> hintsOf(int step) {
        return stepHints.get(step);
    }

    /**
     * The problems of a step. An invalid number in the table is known at once, the others since the last
     * {@link #refresh()}.
     */
    private List<String> problemsOf(int step) {
        String number = step == ITEMS ? items.invalidInput() : null;
        if (number == null)
            return stepProblems.get(step);
        List<String> all = new ArrayList<>(List.of(number));
        all.addAll(stepProblems.get(step));
        return all;
    }

    /**
     * All problems of the data, for the review: the input that can't be used first.
     */
    List<String> dataProblems() {
        List<String> all = new ArrayList<>();
        for (int i = SELLER; i <= PAYMENT; ++i)
            for (String p : problemsOf(i))
                // Some are shown in two steps.
                if (!all.contains(p))
                    all.add(p);
        return all;
    }

    /**
     * The step where a problem is fixed, -1 if it belongs to none.
     */
    int stepOfProblem(String message) {
        for (int i = SELLER; i <= PAYMENT; ++i)
            if (problemsOf(i).contains(message))
                return i;
        return -1;
    }

    /**
     * The step where a value is entered that the check of the invoice found something about.
     *
     * @return -1 if no step has a field for it.
     */
    int stepOfFinding(InvoiceFinding finding) {
        for (String term : finding.terms())
            for (int i = GOAL; i <= PAYMENT; ++i)
                if (TermHelp.find(steps.get(i).component(), term) != null)
                    return i;
        return -1;
    }

    /**
     * Goes to a step, and there to the field of the value the finding is about, if it has one.
     */
    void showFinding(int step, InvoiceFinding finding) {
        dialog.goTo(step);
        for (String term : finding.terms()) {
            JComponent field = TermHelp.find(steps.get(step).component(), term);
            if (field != null) {
                TermHelp.focus(field, term, finding.item());
                return;
            }
        }
    }

    /**
     * The step where the user enters this part of the data.
     */
    private static int stepOf(InvoiceData.Part part) {
        return switch (part) {
            case SELLER -> SELLER;
            case BUYER -> BUYER;
            case ITEMS -> ITEMS;
            case PAYMENT -> PAYMENT;
        };
    }

    /**
     * A new invoice, with the next invoice number and the seller used last time of the business, and one empty item.
     *
     * @param business The business number and seller come from, null for none: both are empty then.
     */
    static InvoiceData newInvoice(Business business) {
        InvoiceData data = new InvoiceData();
        applyLastSeller(data, business);
        data.number = proposeNumber(business, data.issueDate);
        data.lines.add(ItemsPanel.newLine(data));
        return data;
    }

    /**
     * The next invoice number of the business, from its pattern and counter; the numbers of the invoices in its folder
     * are skipped. The counter is not changed. The business is read again: the Invoice Manager may have changed the
     * counter since it was chosen.
     *
     * @param date The date of the invoice, null for today.
     * @return The number, null if there is no business.
     */
    private static String proposeNumber(Business business, LocalDate date) {
        if (business == null)
            return null;
        Business current = business;
        try {
            current = Business.open(business.folder());
        } catch (IOException e) {
            Log.error("Failed to read the business %s: %s", business.folder(), e);
        }
        return current.proposeInvoiceNumber(date == null ? LocalDate.now() : date, usedNumbers(current));
    }

    /**
     * The numbers of the invoices of the business. None if they can't be read: storing the invoice tells why.
     */
    private static Set<String> usedNumbers(Business business) {
        try {
            return Business.numbers(business.readInvoices());
        } catch (IOException e) {
            Log.error("Failed to read the invoices of %s: %s", business.folder(), e);
            return Set.of();
        }
    }

    /**
     * Fills the seller of a new invoice with the identity of the last invoice, if there is none with the first one. The
     * buyer is left empty, it usually changes from invoice to invoice.
     */
    private static void applyLastSeller(InvoiceData d, Business business) {
        List<Party> identities = PartyChooser.identities(business);
        if (identities.isEmpty())
            return;
        Party seller = identities.get(0);
        if (business.lastSeller() != null)
            for (Party p : identities)
                if (Party.sameName(p.fullName(), business.lastSeller())) {
                    seller = p;
                    break;
                }
        d.seller.copyFrom(seller);
    }
}
