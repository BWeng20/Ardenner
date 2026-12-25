package com.bw.ardenner.ui.invoicemanager;

import com.bw.ardenner.Errors;
import com.bw.ardenner.I18n;
import com.bw.ardenner.Log;
import com.bw.ardenner.Preferences;
import com.bw.ardenner.invoice.InvoiceEntry;
import com.bw.ardenner.invoice.InvoiceFiles;
import com.bw.ardenner.invoice.InvoiceList;
import com.bw.ardenner.invoice.InvoiceScan;
import com.bw.ardenner.ui.HtmlLabel;
import com.bw.ardenner.ui.RoundSvgButton;
import com.bw.ardenner.ui.UI;
import com.bw.ardenner.ui.WrappedText;
import com.bw.ardenner.ui.invoice.DateField;
import com.bw.ardenner.ui.invoicelist.InvoiceTable;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.JTextComponent;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Collator;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;

/**
 * Imports received invoices from a folder: reads the e-invoices of the folder (see {@link InvoiceScan}), also of its
 * subfolders, and shows them in a table that can be sorted and filtered by date, seller and buyer. The selected
 * invoices, or all that are shown, are imported as with {@link InvoiceManagerWindow#importReceived}; invoices the
 * business has already are reported there and not imported again.<br>
 * The window is modal for the Invoice Manager only: a double-click opens a PDF in a Ardenner window.
 */
final class FolderImportDialog extends JDialog {

    private final InvoiceManagerWindow window;
    private final JTextField folder = new JTextField();
    private final JCheckBox subfolders = new JCheckBox(I18n.t("invoiceList.subfolders"));
    private final JButton scan = new JButton(I18n.t("invoiceList.scan"));
    private final DateField from = new DateField(I18n.getLocale());
    private final DateField to = new DateField(I18n.getLocale());
    private final JComboBox<String> seller = nameBox();
    private final JComboBox<String> buyer = nameBox();
    private final InvoiceTable table;
    private final JButton importSelected = new JButton();
    private final JButton importShown = new JButton();
    /**
     * The files read so far, with their invoice data: null for a file without.
     */
    private final Map<Path, InvoiceEntry> readFiles = new LinkedHashMap<>();
    /**
     * The folder that was read, null before the first scan.
     */
    private Path dir;
    /**
     * When the list was last grouped while reading, see {@link Scan#process}.
     */
    private long shownAt;
    private final WrappedText status = new WrappedText(" ");
    private final JProgressBar progress = new JProgressBar(0, 100);
    /**
     * The running scan, null if none.
     */
    private Scan worker;
    /**
     * The number of files of the last scan, invoices or not.
     */
    private int fileCount;

    private FolderImportDialog(InvoiceManagerWindow window) {
        super(window, I18n.t("manager.received.folder.title"), ModalityType.DOCUMENT_MODAL);
        this.window = window;
        table = new InvoiceTable(window, InvoiceTable.NUMBER, InvoiceTable.DATE, InvoiceTable.TYPE, InvoiceTable.SELLER,
                InvoiceTable.BUYER, InvoiceTable.NET, InvoiceTable.TAX, InvoiceTable.GROSS, InvoiceTable.CURRENCY,
                InvoiceTable.FILES, InvoiceTable.FILE, InvoiceTable.NOTE);
        table.setHideableColumns("invoice-list");
        table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        table.getSelectionModel().addListSelectionListener(e -> updateButtons());

        JPanel content = new JPanel(new BorderLayout(0, 8));
        content.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));
        JPanel top = new JPanel(new BorderLayout(0, 8));
        top.add(new HtmlLabel(I18n.t("manager.received.folder.text")), BorderLayout.NORTH);
        top.add(createFolderRow(), BorderLayout.CENTER);
        top.add(createFilterRow(), BorderLayout.SOUTH);
        content.add(top, BorderLayout.NORTH);
        table.setSort(InvoiceTable.DATE, true);
        table.setToolTipText(I18n.t("invoiceList.open.tip"));
        content.add(new JScrollPane(table, ScrollPaneConstants.VERTICAL_SCROLLBAR_ALWAYS,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER), BorderLayout.CENTER);
        content.add(createStatusRow(), BorderLayout.SOUTH);
        setContentPane(content);

        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                stopScan();
            }
        });
        getRootPane().registerKeyboardAction(e -> dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        updateStatus();
        setSize(1200, 680);
        // No smaller than the filter and the buttons need.
        setMinimumSize(new Dimension(getMinimumSize().width, 400));
    }

    /**
     * Shows the dialog over the Invoice Manager.
     */
    static void show(InvoiceManagerWindow window) {
        FolderImportDialog dialog = new FolderImportDialog(window);
        UI.place(dialog, window);
        dialog.setVisible(true);
    }

    // ---------------------------------------------------------------- parts of the window

    private JComponent createFolderRow() {
        Preferences prefs = Preferences.getInstance();
        String last = prefs.getString(Preferences.USER_PREF_INVOICE_LIST_DIR, null);
        folder.setText(last != null ? last : prefs.getString(Preferences.USER_PREF_LAST_IMPORT_DIR, ""));
        folder.addActionListener(e -> startScan());
        subfolders.setSelected(prefs.getBoolean(Preferences.USER_PREF_INVOICE_LIST_SUBFOLDERS, true));

        RoundSvgButton browse = new RoundSvgButton("/svg/button-browse.svg", RoundSvgButton.NAVIGATION_SIZE_IN_FONT_HEIGHTS);
        browse.setToolTipText(I18n.t("invoiceList.browse"));
        browse.getAccessibleContext().setAccessibleName(I18n.t("invoiceList.browse"));
        browse.addActionListener(e -> chooseFolder());

        scan.setToolTipText(I18n.t("invoiceList.scan.tip"));
        scan.addActionListener(e -> {
            if (worker != null)
                stopScan();
            else
                startScan();
        });

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        right.add(browse);
        right.add(subfolders);
        right.add(scan);
        JPanel row = new JPanel(new BorderLayout(8, 0));
        JLabel label = new JLabel(I18n.t("invoiceList.folder"));
        label.setLabelFor(folder);
        row.add(label, BorderLayout.WEST);
        row.add(folder, BorderLayout.CENTER);
        row.add(right, BorderLayout.EAST);
        return row;
    }

    private JComponent createFilterRow() {
        from.addChangeListener(this::applyFilter);
        to.addChangeListener(this::applyFilter);
        for (JComboBox<String> box : List.of(seller, buyer)) {
            editor(box).getDocument().addDocumentListener(new DocumentListener() {
                @Override
                public void insertUpdate(DocumentEvent e) {
                    applyFilter();
                }

                @Override
                public void removeUpdate(DocumentEvent e) {
                    applyFilter();
                }

                @Override
                public void changedUpdate(DocumentEvent e) {
                    applyFilter();
                }
            });
        }
        JButton reset = new JButton(I18n.t("invoiceList.reset"));
        reset.addActionListener(e -> {
            from.setDate(null);
            to.setDate(null);
            editor(seller).setText("");
            editor(buyer).setText("");
        });

        // The dates keep their size, the name boxes share the rest of the width.
        JPanel row = new JPanel(new GridBagLayout());
        GridBagConstraints gc = new GridBagConstraints();
        gc.fill = GridBagConstraints.HORIZONTAL;
        row.add(label(I18n.t("invoiceList.from"), from, 0), gc);
        row.add(from, gc);
        row.add(label(I18n.t("invoiceList.to"), to, 12), gc);
        row.add(to, gc);
        row.add(label(I18n.t("invoiceList.seller"), seller, 20), gc);
        gc.weightx = 1;
        row.add(seller, gc);
        gc.weightx = 0;
        row.add(label(I18n.t("invoiceList.buyer"), buyer, 16), gc);
        gc.weightx = 1;
        row.add(buyer, gc);
        gc.weightx = 0;
        gc.insets = new Insets(0, 16, 0, 0);
        row.add(reset, gc);
        return row;
    }

    private static JLabel label(String text, JComponent target, int space) {
        JLabel label = new JLabel(text);
        label.setLabelFor(target);
        label.setBorder(BorderFactory.createEmptyBorder(0, space, 0, 6));
        return label;
    }

    private static JComboBox<String> nameBox() {
        JComboBox<String> box = new JComboBox<>();
        box.setEditable(true);
        // The width the box starts with: the window makes it wider, long names are cut in the closed box.
        box.setPrototypeDisplayValue("Mmmmmmmmmmmm");
        return box;
    }

    private static JTextComponent editor(JComboBox<String> box) {
        return (JTextComponent) box.getEditor().getEditorComponent();
    }

    private JComponent createStatusRow() {
        progress.setVisible(false);
        progress.setPreferredSize(new Dimension(160, progress.getPreferredSize().height));
        importSelected.setToolTipText(I18n.t("manager.received.folder.selected.tip"));
        importSelected.addActionListener(e -> importInvoices(table.selectedInvoices()));
        importShown.setToolTipText(I18n.t("manager.received.folder.shown.tip"));
        importShown.addActionListener(e -> importInvoices(table.shown()));
        JButton cancel = new JButton(I18n.t("common.cancel"));
        cancel.addActionListener(e -> dispose());
        JPanel left = new JPanel(new BorderLayout(12, 0));
        left.add(status, BorderLayout.CENTER);
        left.add(progress, BorderLayout.EAST);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        right.add(importSelected);
        right.add(importShown);
        right.add(cancel);
        JPanel row = new JPanel(new BorderLayout());
        row.add(left, BorderLayout.CENTER);
        row.add(right, BorderLayout.EAST);
        return row;
    }

    // ---------------------------------------------------------------- reading the folder

    private void chooseFolder() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle(I18n.t("invoiceList.chooseFolder"));
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        File current = new File(folder.getText().trim());
        if (current.isDirectory())
            chooser.setCurrentDirectory(current);
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            folder.setText(chooser.getSelectedFile().getAbsolutePath());
            startScan();
        }
    }

    private void startScan() {
        stopScan();
        Path dir;
        try {
            dir = Path.of(folder.getText().trim()).toAbsolutePath();
        } catch (Exception e) {
            dir = null;
        }
        if (dir == null || folder.getText().isBlank() || !Files.isDirectory(dir)) {
            JOptionPane.showMessageDialog(this, I18n.t("invoiceList.noFolder", folder.getText().trim()),
                    getTitle(), JOptionPane.WARNING_MESSAGE);
            return;
        }
        Preferences prefs = Preferences.getInstance();
        prefs.set(Preferences.USER_PREF_INVOICE_LIST_DIR, dir.toString());
        prefs.set(Preferences.USER_PREF_INVOICE_LIST_SUBFOLDERS, subfolders.isSelected());

        this.dir = dir;
        readFiles.clear();
        table.setFolder(dir);
        table.setInvoices(List.of());
        fileCount = 0;
        worker = new Scan(dir, subfolders.isSelected());
        scan.setText(I18n.t("common.cancel"));
        progress.setValue(0);
        progress.setVisible(true);
        status.setText(I18n.t("invoiceList.reading"));
        updateButtons();
        worker.execute();
    }

    private void stopScan() {
        if (worker != null) {
            worker.cancel(false);
            fileCount = worker.read;
            scanEnded();
        }
    }

    private void scanEnded() {
        worker = null;
        table.setInvoices(InvoiceFiles.group(dir, readFiles, false));
        scan.setText(I18n.t("invoiceList.scan"));
        progress.setVisible(false);
        fillNames();
        updateStatus();
    }

    /**
     * A file and its invoice data, null if it has none.
     */
    private record Read(Path file, InvoiceEntry entry) {
    }

    /**
     * Reads the files in the background and adds the invoices to the list as they come.
     */
    private final class Scan extends SwingWorker<Integer, Read> {
        private final Path dir;
        private final boolean withSubfolders;
        /**
         * The number of files read so far.
         */
        private volatile int read;
        /**
         * What can't be read, filled in the background and used after it.
         */
        private final List<Path> unreadable = new ArrayList<>();

        Scan(Path dir, boolean withSubfolders) {
            this.dir = dir;
            this.withSubfolders = withSubfolders;
            addPropertyChangeListener(e -> {
                if ("progress".equals(e.getPropertyName()) && worker == this)
                    progress.setValue((Integer) e.getNewValue());
            });
        }

        @Override
        protected Integer doInBackground() throws Exception {
            List<Path> files = InvoiceScan.files(dir, withSubfolders, unreadable);
            for (Path file : files) {
                if (isCancelled())
                    break;
                publish(new Read(file, InvoiceScan.read(file)));
                setProgress(++read * 100 / files.size());
            }
            return files.size();
        }

        private void showUnreadable() {
            if (unreadable.isEmpty())
                return;
            final int most = 15;
            List<String> lines = new ArrayList<>();
            for (Path f : unreadable.subList(0, Math.min(most, unreadable.size())))
                lines.add(f.toString());
            if (unreadable.size() > most)
                lines.add("…");
            JOptionPane.showMessageDialog(FolderImportDialog.this,
                    I18n.t("invoiceList.unreadable", String.join("\n", lines)), getTitle(),
                    JOptionPane.WARNING_MESSAGE);
        }

        /**
         * Groups the files read so far again: a file read now can belong to an invoice shown before. At most four times
         * a second, the end of the scan shows all.
         */
        @Override
        protected void process(List<Read> files) {
            if (worker != this)
                return;
            for (Read r : files)
                readFiles.put(r.file(), r.entry());
            if (System.nanoTime() - shownAt > 250_000_000L) {
                table.setInvoices(InvoiceFiles.group(dir, readFiles, false));
                shownAt = System.nanoTime();
                updateStatus();
            }
        }

        @Override
        protected void done() {
            if (worker != this)
                return;
            boolean done = false;
            try {
                fileCount = get();
                done = true;
            } catch (CancellationException e) {
                // stopped by the user, see stopScan
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (ExecutionException e) {
                Log.exception(e);
                JOptionPane.showMessageDialog(FolderImportDialog.this,
                        I18n.t("invoiceList.failed", Errors.reason(e)),
                        getTitle(), JOptionPane.ERROR_MESSAGE);
            }
            scanEnded();
            if (done)
                showUnreadable();
        }
    }

    // ---------------------------------------------------------------- filter, status, import

    /**
     * Offers the sellers and buyers of the list in the boxes. The typed text stays.
     */
    private void fillNames() {
        Collator collator = Collator.getInstance(I18n.getLocale());
        Set<String> sellers = new TreeSet<>(collator);
        Set<String> buyers = new TreeSet<>(collator);
        for (InvoiceFiles i : table.invoices()) {
            InvoiceEntry e = i.data();
            if (e.seller() != null)
                sellers.add(e.seller());
            if (e.buyer() != null)
                buyers.add(e.buyer());
        }
        fillNames(seller, sellers);
        fillNames(buyer, buyers);
    }

    private static void fillNames(JComboBox<String> box, Set<String> names) {
        String text = editor(box).getText();
        DefaultComboBoxModel<String> items = new DefaultComboBoxModel<>();
        items.addElement("");
        items.addAll(names);
        box.setModel(items);
        editor(box).setText(text);
    }

    private void applyFilter() {
        InvoiceList.Filter filter = new InvoiceList.Filter(from.getDate(), to.getDate(), editor(seller).getText(),
                editor(buyer).getText());
        table.setFilter(filter);
        updateStatus();
    }

    /**
     * Updates the line below the table and the import buttons.
     */
    private void updateStatus() {
        updateButtons();
        if (worker != null)
            return;
        List<InvoiceFiles> all = table.invoices();
        long unreadable = all.stream().filter(i -> !i.data().isReadable()).count();
        int invoices = all.size() - (int) unreadable;
        status.setText(dir == null ? I18n.t("invoiceList.start")
                : I18n.t("invoiceList.status", fileCount, invoices, unreadable, table.shown().size()));
    }

    /**
     * The buttons name how many e-invoices they import: those that can't be read are left out.
     */
    private void updateButtons() {
        int selected = readable(table.selectedInvoices()).size();
        int shown = readable(table.shown()).size();
        importSelected.setText(I18n.t("manager.received.folder.selected", selected));
        importShown.setText(I18n.t("manager.received.folder.shown", shown));
        importSelected.setEnabled(worker == null && selected > 0);
        importShown.setEnabled(worker == null && shown > 0);
    }

    /**
     * The e-invoices that can be read.
     */
    private static List<InvoiceFiles> readable(List<InvoiceFiles> invoices) {
        return invoices.stream().filter(i -> i.data().isReadable()).toList();
    }

    /**
     * Closes the dialog and imports the invoices with all their files, see {@link InvoiceManagerWindow#importReceived}.
     */
    private void importInvoices(List<InvoiceFiles> invoices) {
        List<Path> files = new ArrayList<>();
        for (InvoiceFiles i : readable(invoices))
            files.addAll(i.files());
        if (files.isEmpty())
            return;
        dispose();
        window.importReceived(dir, files);
    }
}
