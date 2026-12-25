package com.bw.ardenner.ui.plugin;

import com.bw.ardenner.BuildVersion;
import com.bw.ardenner.Errors;
import com.bw.ardenner.I18n;
import com.bw.ardenner.Log;
import com.bw.ardenner.mailmerge.DataSources;
import com.bw.ardenner.plugin.PluginDescriptor;
import com.bw.ardenner.plugin.Plugins;
import com.bw.ardenner.ui.UI;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.table.AbstractTableModel;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The plugins: which are installed, installing and removing them, and the repository their files come from. Also
 * the question to install a plugin when the user chooses a file only a plugin reads ({@link #install}).
 */
public final class PluginsDialog extends JDialog {

    private final List<PluginDescriptor> plugins = new ArrayList<>();
    private final Model model = new Model();
    private final JTable table = new JTable(model);
    private final JTextArea details = new JTextArea(8, 60);
    private final JButton installButton = new JButton(I18n.t("plugin.install"));
    private final JButton removeButton = new JButton(I18n.t("plugin.remove"));
    private final JTextField repository = new JTextField(Plugins.repository(), 40);

    private PluginsDialog(Window owner) {
        super(owner, I18n.t("plugin.title"), ModalityType.APPLICATION_MODAL);
        JPanel content = new JPanel(new BorderLayout(0, 8));
        content.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));

        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting())
                selectionChanged();
        });
        JScrollPane tableScroll = new JScrollPane(table);
        tableScroll.setPreferredSize(new Dimension(640, 120));
        details.setEditable(false);
        details.setLineWrap(true);
        details.setWrapStyleWord(true);
        JPanel center = new JPanel(new BorderLayout(0, 6));
        center.add(tableScroll, BorderLayout.NORTH);
        center.add(new JScrollPane(details), BorderLayout.CENTER);
        content.add(center, BorderLayout.CENTER);

        JPanel south = new JPanel(new BorderLayout(0, 8));
        JPanel repo = new JPanel(new BorderLayout(6, 0));
        repo.add(new JLabel(I18n.t("plugin.repository")), BorderLayout.WEST);
        repository.setToolTipText(I18n.t("plugin.repository.tip"));
        repo.add(repository, BorderLayout.CENTER);
        JButton central = new JButton(I18n.t("plugin.repository.default"));
        central.setToolTipText(I18n.t("plugin.repository.default.tip"));
        central.addActionListener(e -> repository.setText(Plugins.MAVEN_CENTRAL));
        repo.add(central, BorderLayout.EAST);
        south.add(repo, BorderLayout.NORTH);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 6, 0));
        installButton.addActionListener(e -> {
            PluginDescriptor d = selected();
            if (d != null && saveRepository() && run(this, d))
                refresh();
        });
        removeButton.addActionListener(e -> remove());
        JButton close = new JButton(I18n.t("common.close"));
        close.addActionListener(e -> {
            if (saveRepository())
                dispose();
        });
        buttons.add(installButton);
        buttons.add(removeButton);
        buttons.add(close);
        south.add(buttons, BorderLayout.SOUTH);
        content.add(south, BorderLayout.SOUTH);
        setContentPane(content);
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JPanel.WHEN_IN_FOCUSED_WINDOW);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        refresh();
        pack();
    }

    /**
     * Shows the plugins.
     */
    public static void show(Component parent) {
        // The ancestor of a window is its owner, not the window.
        PluginsDialog d = new PluginsDialog(parent instanceof Window w ? w : SwingUtilities.getWindowAncestor(parent));
        UI.place(d, parent);
        d.setVisible(true);
    }

    /**
     * Asks to install the plugin that reads a file, and installs it.
     *
     * @param extension The extension of the file, e.g. "xlsx".
     * @return True if the plugin is installed now.
     */
    public static boolean install(Component parent, PluginDescriptor d, String extension) {
        Locale l = I18n.getLocale();
        String question = I18n.t("plugin.install.question", extension.toUpperCase(Locale.ROOT), d.name(l),
                megabytes(Plugins.get().downloadSize(d)), Plugins.repository(), String.join(", ", d.licenseNames()));
        String[] choices = {I18n.t("plugin.install"), I18n.t("common.cancel")};
        int answer = JOptionPane.showOptionDialog(parent, question, I18n.t("plugin.title"),
                JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, choices, choices[0]);
        return answer == 0 && run(parent, d);
    }

    /**
     * Installs a plugin with a progress bar that can stop it.
     *
     * @return True if it is installed.
     */
    private static boolean run(Component parent, PluginDescriptor d) {
        Window owner = parent instanceof Window w ? w : SwingUtilities.getWindowAncestor(parent);
        JDialog progress = new JDialog(owner, I18n.t("plugin.title"), ModalityType.APPLICATION_MODAL);
        long total = Math.max(1, Plugins.get().downloadSize(d));
        JProgressBar bar = new JProgressBar(0, (int) Math.min(Integer.MAX_VALUE, total / 1024 + 1));
        bar.setStringPainted(true);
        boolean[] canceled = {false};
        JButton cancel = new JButton(I18n.t("common.cancel"));
        cancel.addActionListener(e -> canceled[0] = true);
        JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        panel.add(new JLabel(I18n.t("plugin.installing", d.name(I18n.getLocale()), Plugins.repository())),
                BorderLayout.NORTH);
        panel.add(bar, BorderLayout.CENTER);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 0, 0));
        buttons.add(cancel);
        panel.add(buttons, BorderLayout.SOUTH);
        progress.setContentPane(panel);
        progress.setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        progress.pack();
        progress.setSize(Math.max(progress.getWidth(), 460), progress.getHeight());
        UI.place(progress, parent);
        String repository = Plugins.repository();
        String[] failure = {null};
        new SwingWorker<Void, Long>() {
            @Override
            protected Void doInBackground() throws Exception {
                Plugins.get().install(d, repository, new Plugins.Progress() {
                    @Override
                    public void done(long bytes) {
                        publish(bytes);
                    }

                    @Override
                    public boolean canceled() {
                        return canceled[0];
                    }
                });
                return null;
            }

            @Override
            protected void process(List<Long> chunks) {
                long bytes = chunks.get(chunks.size() - 1);
                bar.setValue((int) Math.min(bar.getMaximum(), bytes / 1024));
                bar.setString(megabytes(bytes) + " / " + megabytes(total));
            }

            @Override
            protected void done() {
                try {
                    get();
                } catch (Exception e) {
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    Log.error("Plugin %s not installed: %s", d.id(), cause);
                    failure[0] = canceled[0] ? I18n.t("plugin.canceled") : Errors.reason(cause);
                }
                progress.dispose();
            }
        }.execute();
        progress.setVisible(true);
        DataSources.reload();
        if (failure[0] != null) {
            JOptionPane.showMessageDialog(parent, I18n.t("plugin.failed", d.name(I18n.getLocale()), failure[0]),
                    I18n.t("plugin.title"), canceled[0] ? JOptionPane.INFORMATION_MESSAGE
                            : JOptionPane.ERROR_MESSAGE);
            return false;
        }
        return true;
    }

    private void remove() {
        PluginDescriptor d = selected();
        if (d == null)
            return;
        String name = d.name(I18n.getLocale());
        if (JOptionPane.showConfirmDialog(this, I18n.t("plugin.remove.question", name), getTitle(),
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.OK_OPTION)
            return;
        try {
            Plugins.get().remove(d.id());
        } catch (Exception e) {
            Log.exception(e);
            JOptionPane.showMessageDialog(this, I18n.t("plugin.removeFailed", name, Errors.reason(e)), getTitle(),
                    JOptionPane.ERROR_MESSAGE);
        }
        DataSources.reload();
        refresh();
    }

    private boolean saveRepository() {
        try {
            Plugins.setRepository(repository.getText());
            return true;
        } catch (IllegalArgumentException e) {
            JOptionPane.showMessageDialog(this, Errors.reason(e), getTitle(), JOptionPane.WARNING_MESSAGE);
            return false;
        }
    }

    /**
     * The bundled plugins and those installed besides them.
     */
    private void refresh() {
        PluginDescriptor before = selected();
        plugins.clear();
        plugins.addAll(Plugins.bundled());
        for (PluginDescriptor d : Plugins.get().installedPlugins())
            if (plugins.stream().noneMatch(p -> p.id().equals(d.id())))
                plugins.add(d);
        model.fireTableDataChanged();
        int row = 0;
        for (int i = 0; i < plugins.size(); ++i)
            if (before != null && plugins.get(i).id().equals(before.id()))
                row = i;
        if (!plugins.isEmpty())
            table.setRowSelectionInterval(row, row);
        selectionChanged();
    }

    private PluginDescriptor selected() {
        int row = table.getSelectedRow();
        return row < 0 || row >= plugins.size() ? null : plugins.get(row);
    }

    /**
     * The libraries of the selected plugin, and why plugins weren't loaded.
     */
    private void selectionChanged() {
        PluginDescriptor d = selected();
        boolean installed = d != null && Plugins.get().installed(d.id());
        installButton.setEnabled(d != null && (!installed || Plugins.get().outdated(d)) && d.plugin().bundled()
                && d.compatible(BuildVersion.VERSION));
        removeButton.setEnabled(installed);
        StringBuilder text = new StringBuilder();
        for (String p : DataSources.problems())
            text.append(p).append("\n\n");
        if (d != null) {
            text.append(I18n.t("plugin.details", d.name(I18n.getLocale()), d.plugin(), d.app(),
                    String.join(", ", d.modules() == null ? List.of() : d.modules()))).append('\n');
            for (PluginDescriptor.Artifact a : d.libraries()) {
                text.append("  ").append(a).append("  (").append(megabytes(a.size()));
                if (a.license() != null && a.license().name() != null)
                    text.append(", ").append(a.license().name())
                            .append(a.license().url() == null || a.license().url().isEmpty() ? ""
                                    : " " + a.license().url());
                text.append(")\n");
            }
        }
        details.setText(text.toString());
        details.setCaretPosition(0);
    }

    static String megabytes(long bytes) {
        return String.format(I18n.getLocale(), "%.1f MB", bytes / 1024.0 / 1024.0);
    }

    private final class Model extends AbstractTableModel {
        private static final String[] COLUMNS = {"plugin.column.name", "plugin.column.files", "plugin.column.version",
                "plugin.column.status", "plugin.column.size"};

        @Override
        public int getRowCount() {
            return plugins.size();
        }

        @Override
        public int getColumnCount() {
            return COLUMNS.length;
        }

        @Override
        public String getColumnName(int column) {
            return I18n.t(COLUMNS[column]);
        }

        @Override
        public Object getValueAt(int row, int column) {
            PluginDescriptor d = plugins.get(row);
            return switch (column) {
                case 0 -> d.name(I18n.getLocale());
                case 1 -> String.join(", ", d.extensions());
                case 2 -> d.plugin().version();
                case 3 -> !d.compatible(BuildVersion.VERSION) ? I18n.t("plugin.status.incompatible", d.app())
                        : Plugins.get().outdated(d) ? I18n.t("plugin.status.outdated")
                        : Plugins.get().installed(d.id()) ? I18n.t("plugin.status.installed")
                        : I18n.t("plugin.status.available");
                default -> megabytes(d.librariesSize() + (d.plugin().bundled() ? 0 : d.plugin().size()));
            };
        }
    }
}
