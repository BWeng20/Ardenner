package com.bw.ardenner.ui;

import com.bw.ardenner.Attachments;
import com.bw.ardenner.Errors;
import com.bw.ardenner.I18n;
import com.bw.ardenner.Log;
import com.bw.ardenner.PdfStandard;
import com.bw.ardenner.PdfStandardProfile;
import com.bw.ardenner.Preferences;
import com.bw.ardenner.SafeFile;
import com.bw.ardenner.invoice.EInvoice;
import com.bw.ardenner.model.DocumentProxy;
import com.bw.ardenner.toast.ToastType;
import com.bw.ardenner.ui.invoicelist.InvoiceTable;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.TransferHandler;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.DateFormat;
import javax.swing.KeyStroke;
import org.apache.pdfbox.pdmodel.PDDocument;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutionException;

/**
 * The files attached to the document, see {@link Attachments}: a list with name, description and size, and buttons to
 * open and save them. A double-click opens a file in the program the system has for it; files that program would run
 * are only saved.<br>
 * Files can be added (by a button or by drag and drop) with name, description, MIME type and relationship the user
 * checks for each, removed, and their name, description and relationship changed.
 * PDF/A-1 and PDF/A-2 don't allow attached files: nothing is added to these documents.<br>
 * The invoice data is listed too. Invoice data (a file with its name, or an XML file with a CII invoice) starts with
 * the details the invoice of the document gets; with that name it is attached as the invoice, as it is: it replaces
 * an invoice the document has, nothing else is changed. The Invoice tab shows the invoice of the document, checks it
 * and repairs the document; this is where its XML file is saved, replaced or removed.
 */
final class AttachmentsPanel extends JPanel {

    private final UI ui;
    private final List<Attachments.Attachment> attachments = new ArrayList<>();
    private DocumentProxy proxy;
    /**
     * The name of the attachment that is selected once the list is read, e.g. a new one; null to keep the selection.
     */
    private String selectName;
    private final JLabel info = new JLabel(" ");
    private final JTable table;
    private final JButton open = new JButton(I18n.t("ui.attachments.open"));
    private final JButton save = new JButton(I18n.t("ui.attachments.save"));
    private final JButton saveAll = new JButton(I18n.t("ui.attachments.saveAll"));
    private final JButton add = new JButton(I18n.t("ui.attachments.add"));
    private final JButton properties = new JButton(I18n.t("ui.attachments.properties"));
    private final JButton remove = new JButton(I18n.t("ui.attachments.remove"));

    private final AbstractTableModel model = new AbstractTableModel() {
        @Override
        public int getRowCount() {
            return attachments.size();
        }

        @Override
        public int getColumnCount() {
            return 3;
        }

        @Override
        public String getColumnName(int column) {
            return I18n.t("ui.attachments.col." + column);
        }

        @Override
        public Object getValueAt(int row, int column) {
            Attachments.Attachment a = attachments.get(row);
            return switch (column) {
                case 0 -> a.page() > 0 ? I18n.t("ui.attachments.onPage", a.name(), a.page()) : a.name();
                case 1 -> a.description() == null ? "" : a.description();
                default -> a.size() < 0 ? "" : sizeText(a.size());
            };
        }
    };

    AttachmentsPanel(UI ui) {
        super(new BorderLayout(0, 5));
        this.ui = ui;
        setBorder(BoxBorder.create(I18n.t("ui.border.attachments")));

        table = new JTable(model) {
            @Override
            public String getToolTipText(MouseEvent e) {
                int row = rowAtPoint(e.getPoint());
                return row < 0 ? null : tooltip(attachments.get(convertRowIndexToModel(row)));
            }
        };
        table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        table.setFillsViewportHeight(true);
        table.setAutoCreateRowSorter(true);
        DefaultTableCellRenderer right = new DefaultTableCellRenderer();
        right.setHorizontalAlignment(SwingConstants.RIGHT);
        table.getColumnModel().getColumn(2).setCellRenderer(right);
        table.getColumnModel().getColumn(0).setPreferredWidth(160);
        table.getColumnModel().getColumn(1).setPreferredWidth(140);
        table.getColumnModel().getColumn(2).setPreferredWidth(60);
        table.getSelectionModel().addListSelectionListener(e -> updateButtons());
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && table.rowAtPoint(e.getPoint()) >= 0)
                    openSelected();
            }
        });
        JScrollPane scroll = new JScrollPane(table);
        int rowHeight = table.getRowHeight();
        scroll.setPreferredSize(new Dimension(360, rowHeight * 7 + table.getTableHeader().getPreferredSize().height + 4));

        // Gray and italic like other hints.
        LafStyle.font(info, "Panel.font", Font.ITALIC, 1f);
        LafStyle.foreground(info, "Label.disabledForeground");
        info.setBorder(BorderFactory.createEmptyBorder(0, 5, 0, 5));

        open.setToolTipText(I18n.t("ui.attachments.open.tip"));
        save.setToolTipText(I18n.t("ui.attachments.save.tip"));
        open.addActionListener(e -> openSelected());
        save.addActionListener(e -> saveSelected());
        saveAll.addActionListener(e -> saveAll());
        add.setToolTipText(I18n.t("ui.attachments.add.tip"));
        properties.setToolTipText(I18n.t("ui.attachments.properties.tip"));
        remove.setToolTipText(I18n.t("ui.attachments.remove.tip"));
        add.addActionListener(e -> chooseAndAdd());
        properties.addActionListener(e -> editSelected());
        remove.addActionListener(e -> removeSelected());
        table.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "removeAttachments");
        table.getActionMap().put("removeAttachments", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                if (remove.isEnabled())
                    removeSelected();
            }
        });
        // F2 renames, as in file managers: the name is the first field of the properties.
        table.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_F2, 0), "attachmentProperties");
        table.getActionMap().put("attachmentProperties", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                if (properties.isEnabled())
                    editSelected();
            }
        });
        // Two rows: the panel is narrow. Reading and saving, then changing.
        JPanel buttons = new JPanel(new GridLayout(2, 3, 5, 5));
        buttons.setOpaque(false);
        buttons.add(open);
        buttons.add(save);
        buttons.add(saveAll);
        buttons.add(add);
        buttons.add(properties);
        buttons.add(remove);

        JPanel inner = new JPanel(new BorderLayout(0, 5));
        inner.setOpaque(false);
        inner.setBorder(BorderFactory.createEmptyBorder(0, 5, 5, 5));
        inner.add(scroll, BorderLayout.CENTER);
        inner.add(buttons, BorderLayout.SOUTH);
        add(info, BorderLayout.NORTH);
        add(inner, BorderLayout.CENTER);
        // Files from a file manager are attached by dropping them on the panel.
        TransferHandler drop = new TransferHandler() {
            @Override
            public boolean canImport(TransferSupport support) {
                return support.isDataFlavorSupported(DataFlavor.javaFileListFlavor) && canChange();
            }

            @Override
            public boolean importData(TransferSupport support) {
                if (!canImport(support))
                    return false;
                try {
                    @SuppressWarnings("unchecked")
                    List<File> files = (List<File>) support.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                    javax.swing.SwingUtilities.invokeLater(() -> addFiles(files));
                    return true;
                } catch (UnsupportedFlavorException | IOException e) {
                    return false;
                }
            }
        };
        for (JComponent c : List.of(this, table, scroll, scroll.getViewport()))
            c.setTransferHandler(drop);
        setAttachments(null, List.of());
    }

    /**
     * Shows the attachments of this document. The selected one stays selected, unless there is another one to select,
     * see {@link #selectName}; without one the first is selected.
     *
     * @param proxy The document they belong to, null if there is none.
     */
    void setAttachments(DocumentProxy proxy, List<Attachments.Attachment> list) {
        List<Attachments.Attachment> before = this.proxy == proxy ? selected() : List.of();
        String select = selectName != null ? selectName : before.isEmpty() ? null : before.get(0).name();
        selectName = null;
        this.proxy = proxy;
        attachments.clear();
        attachments.addAll(list);
        model.fireTableDataChanged();
        info.setToolTipText(null);
        if (proxy == null || proxy.getDocument() == null)
            info.setText(I18n.t("ui.attachments.noDocument"));
        else if (list.isEmpty())
            info.setText(I18n.t("ui.attachments.none"));
        else
            info.setText(I18n.t("ui.attachments.count", list.size()));
        if (!list.isEmpty()) {
            int row = 0;
            for (int i = 0; i < list.size(); ++i)
                if (list.get(i).name().equals(select))
                    row = table.convertRowIndexToView(i);
            table.setRowSelectionInterval(row, row);
        }
        updateButtons();
    }

    /**
     * The attachments of this document can't be read: an empty list alone would look as if it had none.
     */
    void showError(DocumentProxy proxy, String reason) {
        setAttachments(proxy, List.of());
        String text = I18n.t("ui.attachments.unreadable", reason);
        info.setText(text);
        info.setToolTipText(text);
    }

    private void updateButtons() {
        int selected = table.getSelectedRowCount();
        open.setEnabled(selected == 1);
        save.setEnabled(selected > 0);
        saveAll.setEnabled(!attachments.isEmpty());
        add.setEnabled(canChange());
        properties.setEnabled(canChange() && selected == 1);
        remove.setEnabled(canChange() && selected > 0);
    }

    /**
     * @return True if there is a document whose attachments can be changed.
     */
    private boolean canChange() {
        return proxy != null && proxy.getDocument() != null;
    }

    /**
     * @return Null if files can be attached to the document, otherwise why not: PDF/A-1 and PDF/A-2 and a few other
     * standards don't allow attached files.
     */
    private String refusal() {
        PDDocument document = proxy.getDocument();
        PdfStandardProfile profile;
        synchronized (proxy.getDocumentLock()) {
            profile = PdfStandard.profile(document);
        }
        if (profile == null || profile.embeddedFilesAllowed())
            return null;
        return I18n.t("ui.attachments.notAllowed", profile);
    }

    /**
     * Lets the user choose files and attaches them.
     */
    private void chooseAndAdd() {
        if (!canChange())
            return;
        JFileChooser chooser = chooser();
        chooser.setDialogTitle(I18n.t("ui.attachments.add"));
        chooser.setMultiSelectionEnabled(true);
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION)
            return;
        File[] files = chooser.getSelectedFiles();
        if (files.length > 0 && files[0].getParentFile() != null)
            remember(files[0].getParentFile().toPath());
        addFiles(List.of(files));
    }

    /**
     * What the user chose for a file to attach.
     *
     * @param type      The MIME type.
     * @param asInvoice True if the file is attached as the invoice of the document: it has the name the invoice data
     *                  gets.
     */
    private record Details(File file, String name, String description, String type, String relationship,
                           boolean asInvoice) {
    }

    /**
     * Attaches files after the user checked the details of each. The details start with what the program does
     * without asking: invoice data gets the details of the invoice of the document (see
     * {@link EInvoice#attachmentDefaults}) and is attached as it, the others those of a regular attachment. All are shown and can be changed.
     */
    private void addFiles(List<File> files) {
        if (!canChange() || files.isEmpty())
            return;
        List<File> existing = files.stream().filter(File::isFile).toList();
        ui.setBusy(true);
        new SwingWorker<List<Attachments.Attachment>, Void>() {
            /**
             * The details the invoice data would get, null for the files that are no invoice data.
             */
            @Override
            protected List<Attachments.Attachment> doInBackground() {
                List<Attachments.Attachment> defaults = new ArrayList<>();
                for (File f : existing)
                    defaults.add(invoiceDefaults(f));
                return defaults;
            }

            @Override
            protected void done() {
                ui.setBusy(false);
                try {
                    askAndAdd(existing, get());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException e) {
                    failed(existing.get(0).getName(), e.getCause() instanceof Exception ex ? ex : e);
                }
            }
        }.execute();
    }

    /**
     * @return The details the file gets as invoice data of the document, null if it is no invoice data.
     */
    private static Attachments.Attachment invoiceDefaults(File file) {
        String name = file.getName();
        boolean xml = name.toLowerCase(Locale.ROOT).endsWith(".xml");
        if (!xml && !EInvoice.isInvoiceName(name))
            return null;
        try {
            byte[] content = Files.readAllBytes(file.toPath());
            if (!EInvoice.isInvoiceName(name) && !EInvoice.isInvoiceXml(content))
                return null;
            return EInvoice.attachmentDefaults(content);
        } catch (IOException e) {
            // Not usable as invoice data: offered as a regular attachment.
            Log.error("No invoice data: %s: %s", name, e.getMessage());
            return null;
        }
    }

    /**
     * Asks for the details of each file, then attaches them: the invoice first. Documents whose standard allows no
     * attached files (PDF/A-1, PDF/A-2) get only the invoice: the tab Invoice can switch them to PDF/A-3.
     *
     * @param defaults For each file the details of invoice data, null if it is none.
     */
    private void askAndAdd(List<File> files, List<Attachments.Attachment> defaults) {
        // Only invoice data is attached to these documents: no need to ask for the others.
        String refused = refusal();
        if (refused != null && defaults.stream().allMatch(java.util.Objects::isNull)) {
            ui.toaster.toast(ToastType.WARNING, 10000, refused);
            return;
        }
        Details invoice = null;
        List<Details> regular = new ArrayList<>();
        for (int i = 0; i < files.size(); i++) {
            String title = I18n.t("ui.attachments.add.title")
                    + (files.size() > 1 ? " (" + (i + 1) + "/" + files.size() + ")" : "");
            // One invoice per document: the files after it are regular attachments.
            Attachments.Attachment invoiceDefaults = invoice == null ? defaults.get(i) : null;
            Object answer = askDetails(title, files.get(i), invoiceDefaults, i < files.size() - 1);
            if (answer == null)
                return;
            if (answer instanceof Details d) {
                if (d.asInvoice())
                    invoice = d;
                else
                    regular.add(d);
            }
        }
        if (invoice != null)
            addInvoice(invoice, regular);
        else
            addRegular(regular);
    }

    /**
     * Asks for the details of a file to attach, until they are valid.
     *
     * @param invoiceDefaults The details of the file as invoice data of the document, null if it is none: the dialog
     *                        starts with them, and with the name of invoice data the file becomes the invoice.
     * @param canSkip         True if more files follow: the file can be skipped.
     * @return The {@link Details}, an empty string if the file is skipped, null if the user cancelled.
     */
    private Object askDetails(String title, File file, Attachments.Attachment invoiceDefaults, boolean canSkip) {
        String name = safeName(file.getName());
        String description = "";
        String type = null;
        String relationship = "Supplement";
        if (invoiceDefaults != null) {
            name = invoiceDefaults.name();
            description = invoiceDefaults.description() == null ? "" : invoiceDefaults.description();
            type = invoiceDefaults.type();
            relationship = invoiceDefaults.relationship();
        } else {
            try {
                type = Files.probeContentType(file.toPath());
            } catch (IOException e) {
                // Unknown, as the default below.
            }
        }
        final String invoiceName = invoiceDefaults == null ? null : invoiceDefaults.name();
        JTextField nameField = new JTextField(name, 36);
        JTextField descriptionField = new JTextField(description, 36);
        descriptionField.setCaretPosition(0);
        JComboBox<String> typeBox = new JComboBox<>(MIME_TYPES);
        typeBox.setEditable(true);
        typeBox.setSelectedItem(type == null || type.isBlank() ? "application/octet-stream" : type);
        JComboBox<String> relationships = relationshipBox(relationship);
        // Says what the name means: with the name of the invoice data the file becomes the invoice of the document.
        JLabel invoiceHint = new JLabel(I18n.t("ui.attachments.asInvoice.hint"));
        LafStyle.foreground(invoiceHint, "Label.disabledForeground");
        Runnable update = () -> {
            boolean asInvoice = invoiceName != null && invoiceName.equals(nameField.getText().trim());
            if (invoiceHint.isVisible() != asInvoice) {
                invoiceHint.setVisible(asInvoice);
                java.awt.Window window = SwingUtilities.getWindowAncestor(invoiceHint);
                if (window != null)
                    window.pack();
            }
        };
        invoiceHint.setVisible(invoiceName != null && invoiceName.equals(name));
        nameField.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override
            public void insertUpdate(javax.swing.event.DocumentEvent e) {
                update.run();
            }

            @Override
            public void removeUpdate(javax.swing.event.DocumentEvent e) {
                update.run();
            }

            @Override
            public void changedUpdate(javax.swing.event.DocumentEvent e) {
                update.run();
            }
        });

        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints gc = new GridBagConstraints();
        gc.insets = new Insets(3, 0, 3, 8);
        gc.anchor = GridBagConstraints.WEST;
        gc.gridwidth = 2;
        JLabel path = new JLabel(file.getAbsolutePath());
        LafStyle.foreground(path, "Label.disabledForeground");
        form.add(path, gc);
        gc.gridwidth = 1;
        String[] labels = {"ui.attachments.col.0", "ui.attachments.col.1", "ui.attachments.mimeType",
                "ui.attachments.relationship"};
        JComponent[] fields = {nameField, descriptionField, typeBox, relationships};
        for (int i = 0; i < fields.length; i++) {
            gc.gridy = i + 1;
            gc.gridx = 0;
            gc.fill = GridBagConstraints.NONE;
            gc.weightx = 0;
            form.add(new JLabel(I18n.t(labels[i])), gc);
            gc.gridx = 1;
            gc.fill = GridBagConstraints.HORIZONTAL;
            gc.weightx = 1;
            form.add(fields[i], gc);
        }
        gc.gridy = fields.length + 1;
        gc.gridx = 1;
        form.add(invoiceHint, gc);

        String add = I18n.t("ui.attachments.add.ok");
        String skip = I18n.t("ui.attachments.skip");
        String cancel = I18n.t("common.cancel");
        Object[] options = canSkip ? new Object[]{add, skip, cancel} : new Object[]{add, cancel};
        while (true) {
            int answer = JOptionPane.showOptionDialog(this, form, title, JOptionPane.DEFAULT_OPTION,
                    JOptionPane.PLAIN_MESSAGE, null, options, add);
            if (answer < 0 || options[answer] == cancel)
                return null;
            if (options[answer] == skip)
                return "";
            String chosenName = nameField.getText().trim();
            String chosenType = String.valueOf(typeBox.getEditor().getItem()).trim();
            boolean asInvoice = chosenName.equals(invoiceName);
            String problem = null;
            if (chosenName.isEmpty())
                problem = I18n.t("ui.attachments.noName");
            else if (!asInvoice && EInvoice.isInvoiceName(chosenName) && !useInvoiceName(chosenName, title))
                continue;
            else if (!chosenType.matches("[\\w.+-]+/[\\w.+-]+"))
                problem = I18n.t("ui.attachments.badType");
            if (problem == null)
                return new Details(file, chosenName, descriptionField.getText(), chosenType,
                        (String) relationships.getSelectedItem(), asInvoice);
            JOptionPane.showMessageDialog(this, "<html>" + problem + "</html>", title, JOptionPane.WARNING_MESSAGE);
        }
    }

    /**
     * Attaches the invoice as it is, in place of an invoice the document has, then the other files. Nothing else is
     * changed: the tab Invoice checks the invoice and repairs the document if the user wants.
     */
    private void addInvoice(Details invoice, List<Details> regular) {
        boolean hadInvoice;
        try {
            byte[] xml = Files.readAllBytes(invoice.file().toPath());
            synchronized (proxy.getDocumentLock()) {
                PDDocument document = proxy.getDocument();
                hadInvoice = EInvoice.hasInvoice(document);
                for (Attachments.Attachment a : Attachments.list(document))
                    if (a.isInvoice())
                        Attachments.remove(document, a);
                selectName = Attachments.add(document, invoice.name(), xml, invoice.type(), invoice.description(),
                        invoice.relationship());
            }
        } catch (IOException e) {
            failed(invoice.file().getName(), e);
            return;
        }
        proxy.setModified();
        // The invoice is found by its name: the UI updates what depends on it (invoice tab, standards label).
        proxy.fireDocumentLoaded();
        ui.updateAttachments();
        ui.toaster.toast(ToastType.SUCCESS, 5000, I18n.t(hadInvoice ? "toast.invoice.updated" : "toast.invoice.attached"));
        addRegular(regular);
    }

    /**
     * MIME types offered in the details of an attachment; any other can be typed.
     */
    private static final String[] MIME_TYPES = {"application/pdf", "application/xml", "text/xml", "text/plain",
            "text/csv", "application/json", "image/png", "image/jpeg", "image/svg+xml", "application/zip",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "application/octet-stream"};

    /**
     * Attaches files with the details the user chose.
     */
    private void addRegular(List<Details> regular) {
        if (!canChange() || regular.isEmpty())
            return;
        String refused = refusal();
        if (refused != null) {
            ui.toaster.toast(ToastType.WARNING, 10000, refused);
            return;
        }
        int added = 0;
        for (Details d : regular) {
            try {
                byte[] content = Files.readAllBytes(d.file().toPath());
                synchronized (proxy.getDocumentLock()) {
                    selectName = Attachments.add(proxy.getDocument(), d.name(), content, d.type(), d.description(),
                            d.relationship());
                }
                added++;
            } catch (IOException e) {
                failed(d.file().getName(), e);
                break;
            }
        }
        if (added > 0) {
            proxy.setModified();
            ui.updateAttachments();
            ui.toaster.toast(ToastType.SUCCESS, 5000, I18n.t("ui.attachments.added", added));
        }
    }

    /**
     * Changes the name, the description and the relationship of the selected file.
     */
    private void editSelected() {
        List<Attachments.Attachment> list = selected();
        if (list.size() != 1 || !canChange())
            return;
        Attachments.Attachment a = list.get(0);
        String[] values = properties(a);
        if (values == null)
            return;
        try {
            synchronized (proxy.getDocumentLock()) {
                if (!values[0].equals(a.name()))
                    Attachments.rename(proxy.getDocument(), a, values[0]);
                Attachments.setProperties(a, values[1], values[2]);
                selectName = values[0];
            }
        } catch (IOException e) {
            failed(a.name(), e);
        }
        proxy.setModified();
        // The invoice is found by its name: the UI updates what depends on it (invoice tab, standards label).
        if (EInvoice.isInvoiceName(a.name()) != EInvoice.isInvoiceName(values[0]))
            proxy.fireDocumentLoaded();
        ui.updateAttachments();
    }

    /**
     * Removes the selected files from the document after the user agreed. If the invoice is removed, the document has
     * no e-invoice any more.
     */
    private void removeSelected() {
        List<Attachments.Attachment> list = selected();
        if (list.isEmpty() || !canChange())
            return;
        String[] options = {I18n.t("ui.attachments.remove"), I18n.t("common.cancel")};
        int answer = JOptionPane.showOptionDialog(this, I18n.t("ui.attachments.removeAsk", list.size()),
                I18n.t("ui.attachments.remove"), JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null,
                options, options[1]);
        if (answer != 0)
            return;
        try {
            synchronized (proxy.getDocumentLock()) {
                for (Attachments.Attachment a : list)
                    if (!a.isInvoice())
                        Attachments.remove(proxy.getDocument(), a);
            }
            // With the metadata that declares it.
            if (list.stream().anyMatch(Attachments.Attachment::isInvoice))
                proxy.removeInvoice();
        } catch (IOException e) {
            failed(list.get(0).name(), e);
        }
        proxy.setModified();
        ui.updateAttachments();
    }

    /**
     * Asks for the name, the description and the relationship of a file. Refused are only no name (a file
     * specification needs one) and a name another attachment of the document has: the names of the embedded files are
     * their keys, the other file would be lost. Characters a folder doesn't take are replaced only when a file is saved.
     *
     * @return The name, the description and the relationship, null if the user cancelled.
     */
    private String[] properties(Attachments.Attachment a) {
        String title = I18n.t("ui.attachments.properties");
        JTextField nameField = new JTextField(a.name(), 24);
        JTextField descriptionField = new JTextField(a.description() == null ? "" : a.description(), 24);
        JComboBox<String> relationships = relationshipBox(a.relationship() == null ? "Unspecified" : a.relationship());
        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints gc = new GridBagConstraints();
        gc.insets = new Insets(3, 0, 3, 8);
        gc.anchor = GridBagConstraints.WEST;
        form.add(new JLabel(I18n.t("ui.attachments.col.0")), gc);
        gc.gridx = 1;
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.weightx = 1;
        form.add(nameField, gc);
        gc.gridx = 0;
        gc.gridy = 1;
        gc.fill = GridBagConstraints.NONE;
        gc.weightx = 0;
        form.add(new JLabel(I18n.t("ui.attachments.col.1")), gc);
        gc.gridx = 1;
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.weightx = 1;
        form.add(descriptionField, gc);
        gc.gridx = 0;
        gc.gridy = 2;
        gc.fill = GridBagConstraints.NONE;
        gc.weightx = 0;
        form.add(new JLabel(I18n.t("ui.attachments.relationship")), gc);
        gc.gridx = 1;
        gc.fill = GridBagConstraints.HORIZONTAL;
        form.add(relationships, gc);
        while (true) {
            if (JOptionPane.showConfirmDialog(this, form, title, JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION)
                return null;
            String name = nameField.getText().trim();
            String problem = null;
            if (name.isEmpty())
                problem = I18n.t("ui.attachments.noName");
            else if (a.page() == 0 && attachments.stream().anyMatch(o -> o != a && o.page() == 0
                    && o.name().equals(name)))
                problem = I18n.t("ui.attachments.nameTaken", UI.escapeHtml(name));
            else if (!name.equals(a.name()) && EInvoice.isInvoiceName(name) && !useInvoiceName(name, title))
                continue;
            if (problem == null)
                return new String[]{name, descriptionField.getText(), (String) relationships.getSelectedItem()};
            JOptionPane.showMessageDialog(this, "<html>" + problem + "</html>", title, JOptionPane.WARNING_MESSAGE);
        }
    }

    /**
     * Says what an e-invoice name means for a regular attachment: the program takes the file for the invoice of the
     * document.
     *
     * @return True if the user takes the name anyway.
     */
    private boolean useInvoiceName(String name, String title) {
        return JOptionPane.showConfirmDialog(this, "<html>" + I18n.t("ui.attachments.invoiceName", UI.escapeHtml(name))
                + "</html>", title, JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) == JOptionPane.YES_OPTION;
    }

    /**
     * @return A box with the relationships, shown with their text for the user.
     */
    private static JComboBox<String> relationshipBox(String selected) {
        JComboBox<String> relationships = new JComboBox<>(Attachments.RELATIONSHIPS.toArray(new String[0]));
        relationships.setRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            public java.awt.Component getListCellRendererComponent(javax.swing.JList<?> list, Object value, int index,
                                                                   boolean isSelected, boolean cellHasFocus) {
                return super.getListCellRendererComponent(list, relationshipText((String) value), index,
                        isSelected, cellHasFocus);
            }
        });
        relationships.setSelectedItem(selected);
        return relationships;
    }

    private List<Attachments.Attachment> selected() {
        List<Attachments.Attachment> result = new ArrayList<>();
        for (int row : table.getSelectedRows())
            result.add(attachments.get(table.convertRowIndexToModel(row)));
        return result;
    }

    private static String tooltip(Attachments.Attachment a) {
        StringBuilder sb = new StringBuilder("<html><b>").append(UI.escapeHtml(a.name())).append("</b>");
        if (a.description() != null && !a.description().isBlank())
            sb.append("<br>").append(UI.escapeHtml(a.description()));
        if (a.page() > 0)
            sb.append("<br>").append(UI.escapeHtml(I18n.t("ui.attachments.page", a.page())));
        if (a.type() != null)
            sb.append("<br>").append(UI.escapeHtml(I18n.t("ui.attachments.type", a.type())));
        if (a.relationship() != null)
            sb.append("<br>").append(UI.escapeHtml(I18n.t("ui.attachments.relationshipTip", relationshipText(a.relationship()))));
        if (a.modified() != null)
            sb.append("<br>").append(UI.escapeHtml(I18n.t("ui.attachments.modified",
                    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, I18n.getLocale())
                            .format(a.modified().getTime()))));
        if (a.size() >= 0)
            sb.append("<br>").append(UI.escapeHtml(sizeText(a.size())));
        return sb.append("</html>").toString();
    }

    /**
     * Opens the selected file in the program the system has for it. A file that program would run is not opened, the
     * user can save it instead.
     */
    private void openSelected() {
        List<Attachments.Attachment> list = selected();
        if (list.size() != 1)
            return;
        Attachments.Attachment a = list.get(0);
        if (a.isExecutable()) {
            String[] options = {I18n.t("ui.attachments.save"), I18n.t("common.cancel")};
            int answer = JOptionPane.showOptionDialog(this, I18n.t("ui.attachments.executable", a.name()),
                    I18n.t("ui.attachments.open"), JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null,
                    options, options[1]);
            if (answer == 0)
                saveSelected();
            return;
        }
        try {
            byte[] content = content(a);
            if (content == null)
                return;
            Path dir = Files.createTempDirectory("ardenner-attachment-");
            Path file = dir.resolve(safeName(a.name()));
            Files.write(file, content);
            // Deleted in the reverse order: the file first, then its folder.
            dir.toFile().deleteOnExit();
            file.toFile().deleteOnExit();
            InvoiceTable.openWithSystem(this, file);
        } catch (IOException e) {
            failed(a.name(), e);
        }
    }

    /**
     * Saves the selected files: one file under a name the user chooses, several into a folder.
     */
    private void saveSelected() {
        List<Attachments.Attachment> list = selected();
        if (list.size() == 1) {
            Attachments.Attachment a = list.get(0);
            JFileChooser chooser = chooser();
            chooser.setDialogTitle(I18n.t("ui.attachments.save"));
            chooser.setSelectedFile(new File(chooser.getCurrentDirectory(), safeName(a.name())));
            if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION)
                return;
            Path file = chooser.getSelectedFile().toPath();
            remember(file.getParent());
            if (Files.exists(file) && !UI.askOverwrite(this, file))
                return;
            if (write(a, file))
                ui.toaster.toast(ToastType.SUCCESS, LINK_TOAST_MS, I18n.t("ui.attachments.saved", 1,
                        UI.escapeHtml(file.toString())) + "<br>"
                        + LinkHandlerFactory.link(LinkHandlerFactory.folder(file), I18n.t("link.folder")) + " &nbsp; "
                        + LinkHandlerFactory.link(LinkHandlerFactory.edit(file), I18n.t("link.edit")));
        } else if (!list.isEmpty())
            saveInto(list);
    }

    private void saveAll() {
        saveInto(new ArrayList<>(attachments));
    }

    /**
     * Saves files into a folder the user chooses. Two attachments of the same name get different file names.
     */
    private void saveInto(List<Attachments.Attachment> list) {
        JFileChooser chooser = chooser();
        chooser.setDialogTitle(I18n.t("ui.attachments.saveAll"));
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION)
            return;
        Path dir = chooser.getSelectedFile().toPath();
        remember(dir);
        Set<String> used = new HashSet<>();
        int saved = 0;
        Path lastSaved = null;
        for (Attachments.Attachment a : list) {
            String name = unique(safeName(a.name()), used);
            Path file = dir.resolve(name);
            if (Files.exists(file) && !UI.askOverwrite(this, file))
                continue;
            if (!write(a, file))
                return;
            saved++;
            lastSaved = file;
        }
        if (saved > 0)
            ui.toaster.toast(ToastType.SUCCESS, LINK_TOAST_MS, I18n.t("ui.attachments.saved", saved,
                    UI.escapeHtml(dir.toString())) + "<br>"
                    + LinkHandlerFactory.link(LinkHandlerFactory.folder(dir), I18n.t("link.folder"))
                    // One file: also to its editor.
                    + (saved == 1 && lastSaved != null ? " &nbsp; "
                    + LinkHandlerFactory.link(LinkHandlerFactory.edit(lastSaved), I18n.t("link.edit")) : ""));
    }

    /**
     * How long a toast with links stays: long enough to reach a link. It stays while the mouse is on it.
     */
    private static final int LINK_TOAST_MS = 8000;

    private boolean write(Attachments.Attachment a, Path file) {
        try {
            byte[] content = content(a);
            if (content == null)
                return false;
            SafeFile.write(file, os -> os.write(content));
            return true;
        } catch (IOException e) {
            failed(a.name(), e);
            return false;
        }
    }

    /**
     * @return The content of the file, read while the document isn't changed. Null if it isn't embedded (a message was
     * shown).
     */
    private byte[] content(Attachments.Attachment a) throws IOException {
        byte[] content;
        Object lock = proxy == null ? new Object() : proxy.getDocumentLock();
        synchronized (lock) {
            content = a.content();
        }
        if (content == null)
            failed(a.name(), new IOException(I18n.t("ui.attachments.notEmbedded")));
        return content;
    }

    private void failed(String name, Exception e) {
        Log.debug("Attachment %s: %s", name, e.getMessage());
        ui.toaster.toast(ToastType.ERROR, 10000, I18n.t("ui.attachments.failed", UI.escapeHtml(name),
                UI.escapeHtml(Errors.reason(e))));
    }

    private static JFileChooser chooser() {
        JFileChooser chooser = new JFileChooser();
        String lastDir = UI.getPref(Preferences.USER_PREF_LAST_PDF_DIR, null);
        if (lastDir != null)
            chooser.setCurrentDirectory(new File(lastDir));
        return chooser;
    }

    private static void remember(Path dir) {
        if (dir != null)
            Preferences.getInstance().set(Preferences.USER_PREF_LAST_PDF_DIR, dir.toString());
    }

    /**
     * @return The name without folders and without characters a file name can't have. The name comes from the PDF.
     */
    static String safeName(String name) {
        String s = name.replace('\\', '/');
        s = s.substring(s.lastIndexOf('/') + 1);
        s = s.replaceAll("[\\p{Cntrl}:*?\"<>|]", "_").trim();
        while (s.startsWith("."))
            s = s.substring(1);
        while (s.endsWith(".") || s.endsWith(" "))
            s = s.substring(0, s.length() - 1);
        return s.isEmpty() ? "attachment" : s;
    }

    private static String unique(String name, Set<String> used) {
        String result = name;
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 2; !used.add(result.toLowerCase(Locale.ROOT)); i++)
            result = base + " (" + i + ")" + ext;
        return result;
    }

    /**
     * @return The name of a relationship for the user; one the program doesn't know is shown as it is.
     */
    private static String relationshipText(String relationship) {
        return Attachments.RELATIONSHIPS.contains(relationship) ? I18n.t("ui.attachments.rel." + relationship) : relationship;
    }

    private static String sizeText(long bytes) {
        if (bytes < 1024)
            return I18n.t("size.bytes", bytes);
        if (bytes < 1024 * 1024)
            return String.format("%.0f KB", bytes / 1024.0);
        return String.format("%.1f MB", bytes / (1024.0 * 1024.0));
    }
}
