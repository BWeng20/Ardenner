package com.bw.ardenner.ui.inspector;

import com.bw.ardenner.Errors;
import com.bw.ardenner.I18n;
import com.bw.ardenner.Log;
import com.bw.ardenner.PdfStandard;
import com.bw.ardenner.inspector.CosFormat;
import com.bw.ardenner.inspector.PdfIndex;
import com.bw.ardenner.model.DocumentProxy;
import com.bw.ardenner.ui.UI;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSObject;
import org.apache.pdfbox.cos.COSObjectKey;
import org.apache.pdfbox.pdmodel.PDDocument;

import javax.swing.BorderFactory;
import com.bw.ardenner.inspector.CosEdit;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JOptionPane;
import javax.swing.UIManager;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JTree;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.RowFilter;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.TreeExpansionEvent;
import javax.swing.event.TreeWillExpandListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableRowSorter;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Image;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;

/**
 * The PDF Inspector: the objects of the document of a Toolbox window. On the left the objects as a tree from the
 * trailer (Structure) or as a list by number (Objects), on the right the selected one with its entries, the data of
 * a stream and the objects that refer to it ({@link DetailPanel}), where its entries are changed.<br>
 * A change marks the document as changed, like any other in the window; it is undone with Undo, as long as the
 * window has the same document.<br>
 * It follows the document: a change of it (also another document in the window) is shown after a short time, with
 * the same object selected. A page selected here is selected in the window too.
 */
public final class InspectorWindow extends JFrame {

    private static final String CARD_TREE = "tree";
    private static final String CARD_LIST = "list";

    private final UI ui;
    private DocumentProxy proxy;
    private PdfIndex index;

    private final JComboBox<String> view = new JComboBox<>(new String[]{I18n.t("inspector.view.structure"),
            I18n.t("inspector.view.objects")});
    private final JTextField search = new JTextField(22);
    private final CardLayout leftCards = new CardLayout();
    private final JPanel left = new JPanel(leftCards);
    private final DefaultTreeModel treeModel = new DefaultTreeModel(new DefaultMutableTreeNode());
    private final JTree tree = new JTree(treeModel);
    /**
     * The search the tree was built for, see {@link #buildTree()}.
     */
    private String treeQuery = "";
    /**
     * The tree is built anew for another search: the selected object stays, it needs not be shown again.
     */
    private boolean filteringTree;
    /**
     * So many of the objects found are opened in the tree, so a search with thousands of them stays fast. The others
     * are in the tree, too, but not opened.
     */
    private static final int MAX_OPENED = 100;
    private final ObjectsModel objectsModel = new ObjectsModel();
    private final JTable objects = new JTable(objectsModel);
    private final TableRowSorter<ObjectsModel> sorter = new TableRowSorter<>(objectsModel);
    private final DetailPanel detail;
    private final JLabel status = new JLabel(" ");
    private final JLabel signedNote = new JLabel(I18n.t("inspector.signed"));
    private final JButton undoButton = new JButton(I18n.t("inspector.undo"));
    private final JButton redoButton = new JButton(I18n.t("inspector.redo"));
    private final Deque<CosEdit.Change> undo = new ArrayDeque<>();
    private final Deque<CosEdit.Change> redo = new ArrayDeque<>();
    /**
     * The document the changes in {@link #undo} were made in: with another one, they can't be undone.
     */
    private PDDocument editedDocument;
    /**
     * The document changes in steps (e.g. while a page is rotated): it is read again when it is quiet.
     */
    private final Timer rebuild = new Timer(400, e -> read());

    private final DocumentProxy.DocumentConsumer consumer = new DocumentProxy.DocumentConsumer() {
        @Override
        public void documentLoaded(PDDocument document) {
            SwingUtilities.invokeLater(rebuild::restart);
        }

        @Override
        public void failed(String error) {
        }
    };

    /**
     * @param ui The Toolbox window: its document is shown, the pages selected here are selected there.
     */
    public InspectorWindow(UI ui) {
        super(I18n.t("inspector.title"));
        this.ui = ui;
        Image icon = UI.applicationIcon();
        if (icon != null)
            setIconImage(icon);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        rebuild.setRepeats(false);
        detail = new DetailPanel(this);

        JPanel find = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        find.add(view);
        find.add(new JLabel(I18n.t("inspector.search")));
        search.setToolTipText(I18n.t("inspector.search.tip"));
        find.add(search);
        JPanel history = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 4));
        undoButton.addActionListener(e -> undo());
        redoButton.addActionListener(e -> redo());
        history.add(undoButton);
        history.add(redoButton);
        updateHistory();
        signedNote.setForeground(UIManager.getColor("Component.error.focusedBorderColor"));
        signedNote.setBorder(BorderFactory.createEmptyBorder(0, 10, 4, 10));
        signedNote.setVisible(false);
        JPanel top = new JPanel(new BorderLayout());
        top.add(find, BorderLayout.WEST);
        top.add(history, BorderLayout.EAST);
        top.add(signedNote, BorderLayout.SOUTH);

        tree.setRootVisible(true);
        tree.setShowsRootHandles(true);
        tree.setCellRenderer(new DefaultTreeCellRenderer() {
            @Override
            public Component getTreeCellRendererComponent(JTree t, Object value, boolean sel, boolean expanded,
                                                          boolean leaf, int row, boolean hasFocus) {
                super.getTreeCellRendererComponent(t, value, sel, expanded, leaf, row, hasFocus);
                setIcon(null);
                // What the search found, among the objects on the way to it.
                setFont(t.getFont().deriveFont(value instanceof Node n && n.found ? Font.BOLD : Font.PLAIN));
                return this;
            }
        });
        tree.addTreeWillExpandListener(new TreeWillExpandListener() {
            @Override
            public void treeWillExpand(TreeExpansionEvent event) {
                load((Node) event.getPath().getLastPathComponent());
            }

            @Override
            public void treeWillCollapse(TreeExpansionEvent event) {
            }
        });
        tree.addTreeSelectionListener(e -> {
            if (!filteringTree && e.getNewLeadSelectionPath() != null)
                showNode((Node) e.getNewLeadSelectionPath().getLastPathComponent());
        });

        // By number, not by the text "12 0 R".
        sorter.setComparator(0, java.util.Comparator.comparingLong(
                (String s) -> Long.parseLong(s.substring(0, s.indexOf(' ')))));
        objects.setRowSorter(sorter);
        objects.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        objects.setAutoCreateRowSorter(false);
        objects.getColumnModel().getColumn(0).setPreferredWidth(80);
        objects.getColumnModel().getColumn(1).setPreferredWidth(160);
        objects.getColumnModel().getColumn(2).setPreferredWidth(260);
        objects.getColumnModel().getColumn(3).setPreferredWidth(60);
        objects.getSelectionModel().addListSelectionListener(e -> {
            if (e.getValueIsAdjusting() || objects.getSelectedRow() < 0 || index == null)
                return;
            COSObjectKey key = objectsModel.keys.get(objects.convertRowIndexToModel(objects.getSelectedRow()));
            COSObject o = index.object(key);
            String path = index.pathText(key);
            show(o, CosFormat.ref(key), path);
        });

        tree.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                popup(e);
            }

            @Override
            public void mouseReleased(java.awt.event.MouseEvent e) {
                popup(e);
            }

            private void popup(java.awt.event.MouseEvent e) {
                if (!e.isPopupTrigger())
                    return;
                TreePath path = tree.getPathForLocation(e.getX(), e.getY());
                if (path == null)
                    return;
                tree.setSelectionPath(path);
                Node node = (Node) path.getLastPathComponent();
                contextMenu(node.raw).show(tree, e.getX(), e.getY());
            }
        });
        objects.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                popup(e);
            }

            @Override
            public void mouseReleased(java.awt.event.MouseEvent e) {
                popup(e);
            }

            private void popup(java.awt.event.MouseEvent e) {
                int row = objects.rowAtPoint(e.getPoint());
                if (!e.isPopupTrigger() || row < 0 || index == null)
                    return;
                objects.setRowSelectionInterval(row, row);
                COSObjectKey key = objectsModel.keys.get(objects.convertRowIndexToModel(row));
                contextMenu(index.object(key)).show(objects, e.getX(), e.getY());
            }
        });

        left.add(new JScrollPane(tree), CARD_TREE);
        left.add(new JScrollPane(objects), CARD_LIST);
        view.addActionListener(e -> {
            leftCards.show(left, view.getSelectedIndex() == 0 ? CARD_TREE : CARD_LIST);
            filter();
        });
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                filter();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                filter();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                filter();
            }
        });

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, detail);
        split.setResizeWeight(0.4);
        split.setBorder(BorderFactory.createEmptyBorder());
        status.setBorder(BorderFactory.createEmptyBorder(3, 8, 3, 8));

        JPanel content = new JPanel(new BorderLayout());
        content.add(top, BorderLayout.NORTH);
        content.add(split, BorderLayout.CENTER);
        content.add(status, BorderLayout.SOUTH);
        setContentPane(content);
        // Ctrl+F jumps into the search, as in the lists of the program.
        int shortcut = java.awt.Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        content.registerKeyboardAction(e -> search.requestFocusInWindow(),
                KeyStroke.getKeyStroke(KeyEvent.VK_F, shortcut), JComponent.WHEN_IN_FOCUSED_WINDOW);
        content.registerKeyboardAction(e -> undo(), KeyStroke.getKeyStroke(KeyEvent.VK_Z, shortcut),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        content.registerKeyboardAction(e -> redo(), KeyStroke.getKeyStroke(KeyEvent.VK_Y, shortcut),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        content.registerKeyboardAction(e -> redo(),
                KeyStroke.getKeyStroke(KeyEvent.VK_Z, shortcut | KeyEvent.SHIFT_DOWN_MASK),
                JComponent.WHEN_IN_FOCUSED_WINDOW);

        setSize(new Dimension(1100, 720));
        UI.place(this, SwingUtilities.getWindowAncestor(ui));
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                rebuild.stop();
                if (proxy != null)
                    proxy.removeDocumentConsumer(consumer);
                proxy = null;
            }
        });
    }

    /**
     * Shows the document of this proxy, or none. Called by the Toolbox window when it has another document.
     */
    public void setProxy(DocumentProxy proxy) {
        if (proxy == this.proxy)
            return;
        if (this.proxy != null)
            this.proxy.removeDocumentConsumer(consumer);
        this.proxy = proxy;
        if (proxy != null)
            proxy.addDocumentConsumer(consumer);
        rebuild.restart();
    }

    /**
     * Reads the objects of the document in the background, then shows them with the object that was selected.
     */
    private void read() {
        final DocumentProxy read = proxy;
        PDDocument document = read == null ? null : read.getDocument();
        if (document == null) {
            index = null;
            treeModel.setRoot(new DefaultMutableTreeNode(I18n.t("inspector.noDocument")));
            objectsModel.setKeys(List.of());
            detail.clear();
            status.setText(I18n.t("inspector.noDocument"));
            return;
        }
        status.setText(I18n.t("inspector.reading"));
        new SwingWorker<PdfIndex, Void>() {
            @Override
            protected PdfIndex doInBackground() {
                synchronized (read.getDocumentLock()) {
                    return PdfIndex.of(read.getDocument());
                }
            }

            @Override
            protected void done() {
                if (read != proxy)
                    return;
                try {
                    apply(get());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException e) {
                    Log.exception(e);
                    status.setText(I18n.t("inspector.failed", Errors.reason(e)));
                }
            }
        }.execute();
    }

    private void apply(PdfIndex next) {
        // The selection is kept: as the same object (its number may have changed meanwhile), or as the same way from
        // the trailer.
        COSBase selectedObject = null;
        List<PdfIndex.Step> selectedSteps = null;
        if (view.getSelectedIndex() == 1 && objects.getSelectedRow() >= 0) {
            COSObject o = index.object(objectsModel.keys.get(objects.convertRowIndexToModel(objects.getSelectedRow())));
            selectedObject = o == null ? null : o.getObject();
        } else if (tree.getSelectionPath() != null) {
            selectedSteps = steps(tree.getSelectionPath());
        }
        index = next;
        PDDocument document = proxy.getDocument();
        if (document != editedDocument) {
            editedDocument = document;
            undo.clear();
            redo.clear();
            updateHistory();
        }
        boolean signed;
        try {
            signed = document != null && !document.getSignatureDictionaries().isEmpty();
        } catch (RuntimeException e) {
            signed = false;
        }
        signedNote.setVisible(signed);
        buildTree();
        objectsModel.setKeys(new ArrayList<>(index.keys()));
        filter();
        Object standard = document == null ? null : PdfStandard.profile(document);
        int unreachable = 0;
        for (COSObjectKey key : index.keys())
            if (index.pathText(key) == null)
                unreachable++;
        status.setText(I18n.t("inspector.status", index.keys().size(), String.valueOf(index.version()))
                + (unreachable == 0 ? "" : " · " + I18n.t("inspector.status.unreachable", unreachable))
                + (standard == null ? "" : " · " + standard));
        if (selectedObject != null) {
            COSObjectKey key = index.keyOf(selectedObject);
            if (key != null)
                select(key);
            else
                detail.clear();
        } else if (selectedSteps != null)
            selectSteps(selectedSteps);
        else
            tree.setSelectionPath(new TreePath(treeModel.getRoot()));
    }

    private List<PdfIndex.Step> steps(TreePath path) {
        List<PdfIndex.Step> steps = new ArrayList<>();
        for (Object o : path.getPath())
            if (o instanceof Node n && n.step != null)
                steps.add(n.step);
        return steps;
    }

    private String query() {
        return search.getText().trim().toLowerCase(Locale.ROOT);
    }

    /**
     * Applies the search to the list, and to the tree if it is shown: otherwise it follows when it is.
     */
    private void filter() {
        String query = query();
        if (index != null && view.getSelectedIndex() == 0 && !query.equals(treeQuery))
            filterTree();
        if (index == null || query.isEmpty()) {
            sorter.setRowFilter(null);
            return;
        }
        final PdfIndex in = index;
        sorter.setRowFilter(new RowFilter<>() {
            @Override
            public boolean include(Entry<? extends ObjectsModel, ? extends Integer> entry) {
                return in.matches(objectsModel.keys.get(entry.getIdentifier()), query);
            }
        });
    }

    /**
     * Builds the tree for the search. The selected object stays selected if it is still in the tree.
     */
    private void filterTree() {
        List<PdfIndex.Step> selected = tree.getSelectionPath() == null ? null : steps(tree.getSelectionPath());
        filteringTree = true;
        try {
            buildTree();
            if (selected == null)
                return;
            TreePath path = find(selected);
            if (path.getPathCount() == selected.size() + 1) {
                tree.setSelectionPath(path);
                tree.scrollPathToVisible(path);
            } else
                detail.clear();
        } finally {
            filteringTree = false;
        }
    }

    /**
     * Builds the tree from the trailer. With a search, it has only the objects found, with all that is in them, and
     * the first way to each of them.
     */
    private void buildTree() {
        treeQuery = query();
        List<List<PdfIndex.Step>> found = new ArrayList<>();
        Way ways = null;
        if (!treeQuery.isEmpty()) {
            ways = new Way();
            for (COSObjectKey key : index.keys()) {
                List<PdfIndex.Step> path = index.path(key);
                if (path == null || !index.matches(key, treeQuery))
                    continue;
                found.add(path);
                Way way = ways;
                for (PdfIndex.Step step : path)
                    way = way.next.computeIfAbsent(step, s -> new Way());
            }
        }
        Node root = new Node(null, "Trailer", index.trailer(), Set.of(), ways);
        treeModel.setRoot(root);
        load(root);
        tree.expandPath(new TreePath(root));
        for (List<PdfIndex.Step> path : found.subList(0, Math.min(found.size(), MAX_OPENED)))
            tree.expandPath(find(path).getParentPath());
    }

    /**
     * The places in an object that lead to what the search found.
     */
    private static final class Way {
        final Map<PdfIndex.Step, Way> next = new HashMap<>();
    }

    // ---------------------------------------------------------------------------------------------- changes

    /**
     * Makes a change in the document, so it can be undone, and shows the document again.
     */
    void perform(CosEdit.Change change) {
        if (proxy == null || change == null || change.ops().isEmpty())
            return;
        synchronized (proxy.getDocumentLock()) {
            change.apply();
        }
        undo.push(change);
        redo.clear();
        changed();
    }

    private void undo() {
        if (proxy == null || undo.isEmpty())
            return;
        CosEdit.Change change = undo.pop();
        synchronized (proxy.getDocumentLock()) {
            change.revert();
        }
        redo.push(change);
        changed();
    }

    private void redo() {
        if (proxy == null || redo.isEmpty())
            return;
        CosEdit.Change change = redo.pop();
        synchronized (proxy.getDocumentLock()) {
            change.apply();
        }
        undo.push(change);
        changed();
    }

    /**
     * The window is told about the change (it is written with the next "Save As…"), the objects are read again.
     */
    private void changed() {
        updateHistory();
        proxy.objectsChanged();
        rebuild.stop();
        read();
    }

    private void updateHistory() {
        undoButton.setEnabled(!undo.isEmpty());
        undoButton.setToolTipText(undo.isEmpty() ? null : I18n.t("inspector.undo.tip", undo.peek().name()));
        redoButton.setEnabled(!redo.isEmpty());
        redoButton.setToolTipText(redo.isEmpty() ? null : I18n.t("inspector.redo.tip", redo.peek().name()));
    }

    /**
     * Removes all references to a numbered object, after asking.
     */
    void deleteObject(COSObjectKey key) {
        if (index == null)
            return;
        String ref = CosFormat.ref(key);
        int uses = index.usedBy(key).size();
        if (uses == 0) {
            JOptionPane.showMessageDialog(this, I18n.t("inspector.deleteObject.unused", ref),
                    I18n.t("inspector.deleteObject"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (JOptionPane.showConfirmDialog(this, I18n.t("inspector.deleteObject.confirm", ref, uses),
                I18n.t("inspector.deleteObject"), JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.WARNING_MESSAGE) != JOptionPane.OK_OPTION)
            return;
        CosEdit.Change change;
        synchronized (proxy.getDocumentLock()) {
            change = CosEdit.deleteObject(index, key, I18n.t("inspector.change.deleteObject", ref));
        }
        perform(change);
    }

    /**
     * The menu of an object in the tree or the list: show its page, copy its number, delete it.
     */
    private javax.swing.JPopupMenu contextMenu(COSBase raw) {
        javax.swing.JPopupMenu menu = new javax.swing.JPopupMenu();
        COSBase resolved = raw instanceof COSObject o ? o.getObject() : raw;
        COSObjectKey key = raw instanceof COSObject o ? o.getKey() : null;
        Integer page = pageOf(resolved);
        javax.swing.JMenuItem showPage = new javax.swing.JMenuItem(page == null ? I18n.t("inspector.menu.page")
                : I18n.t("inspector.menu.page.n", page));
        showPage.setEnabled(page != null);
        showPage.addActionListener(e -> ui.showPage(page));
        menu.add(showPage);
        javax.swing.JMenuItem copy = new javax.swing.JMenuItem(key != null ? I18n.t("inspector.menu.copyRef")
                : I18n.t("inspector.menu.copyValue"));
        copy.addActionListener(e -> UI.copyToClipboard(this,
                key != null ? CosFormat.ref(key) : CosFormat.value(resolved)));
        menu.add(copy);
        menu.addSeparator();
        javax.swing.JMenuItem delete = new javax.swing.JMenuItem(I18n.t("inspector.deleteObject") + "…");
        delete.setEnabled(key != null);
        delete.setToolTipText(key == null ? I18n.t("inspector.menu.noNumber") : null);
        delete.addActionListener(e -> deleteObject(key));
        menu.add(delete);
        return menu;
    }

    /**
     * @return The number of the page an object is, or is on (an annotation by its /P), null if none.
     */
    private Integer pageOf(COSBase resolved) {
        if (index == null)
            return null;
        Integer page = index.pageNumber(resolved);
        if (page == null && resolved instanceof COSDictionary dict)
            page = index.pageNumber(dict.getDictionaryObject(COSName.P));
        return page;
    }

    // --------------------------------------------------------------------------------------------- selection

    private void showNode(Node node) {
        String header = node.key != null ? CosFormat.ref(node.key) : node.label;
        TreePath path = new TreePath(node.getPath());
        List<String> labels = new ArrayList<>();
        for (Object o : path.getPath())
            labels.add(((Node) o).label);
        // A simple value is changed in the dictionary or array it is in.
        COSBase parent = node.getParent() instanceof Node p ? p.resolved() : null;
        show(node.raw, header, String.join(" › ", labels), parent, node.step);
    }

    private void show(COSBase raw, String header, String path) {
        show(raw, header, path, null, null);
    }

    /**
     * @param parent The dictionary or array the object is in, null if not known.
     * @param step   The place of the object in it.
     */
    private void show(COSBase raw, String header, String path, COSBase parent, PdfIndex.Step step) {
        COSBase resolved = raw instanceof COSObject o ? o.getObject() : raw;
        if (proxy == null)
            return;
        // The data of a stream are decoded: not while the document is changed.
        synchronized (proxy.getDocumentLock()) {
            detail.show(raw, header, path, index, parent, step);
        }
        Integer page = index == null ? null : index.pageNumber(resolved);
        if (page != null)
            ui.showPage(page);
    }

    /**
     * Selects a numbered object: in the tree on its first way from the trailer, in the list by its number.
     *
     * @param key The object, null for the trailer.
     */
    void select(COSObjectKey key) {
        if (index == null)
            return;
        if (key == null) {
            view.setSelectedIndex(0);
            tree.setSelectionPath(new TreePath(treeModel.getRoot()));
            return;
        }
        List<PdfIndex.Step> path = index.path(key);
        if (view.getSelectedIndex() == 0 && path != null) {
            selectInTree(path);
            return;
        }
        view.setSelectedIndex(1);
        int row = objectsModel.keys.indexOf(key);
        if (row < 0)
            return;
        int viewRow = objects.convertRowIndexToView(row);
        if (viewRow < 0) {
            // Hidden by the search: the search is cleared.
            search.setText("");
            viewRow = objects.convertRowIndexToView(row);
        }
        objects.setRowSelectionInterval(viewRow, viewRow);
        objects.scrollRectToVisible(objects.getCellRect(viewRow, 0, true));
    }

    /**
     * Selects the content of the selected object at this place: its entry with this key, or its element with this
     * index. In the list, the object a reference refers to is selected; an array or a dictionary without a number is not
     * in the list, it is selected in the tree.
     */
    void openChild(PdfIndex.Step step, COSBase raw) {
        if (view.getSelectedIndex() == 1) {
            if (raw instanceof COSObject o && o.getKey() != null) {
                select(o.getKey());
                return;
            }
            if (objects.getSelectedRow() < 0)
                return;
            List<PdfIndex.Step> way = index.path(
                    objectsModel.keys.get(objects.convertRowIndexToModel(objects.getSelectedRow())));
            if (way == null) {
                // Not in the tree either: only its content is shown.
                show(raw, step.key() != null ? step.key().getName() : "[" + step.index() + "]", null);
                return;
            }
            List<PdfIndex.Step> path = new ArrayList<>(way);
            path.add(step);
            view.setSelectedIndex(0);
            selectInTree(path);
            return;
        }
        TreePath selected = tree.getSelectionPath();
        if (selected == null)
            return;
        Node node = (Node) selected.getLastPathComponent();
        load(node);
        for (int i = 0; i < node.getChildCount(); i++) {
            Node child = (Node) node.getChildAt(i);
            if (step.equals(child.step)) {
                if (child.link && child.key != null) {
                    // A reference back up the tree: the object it refers to is above.
                    select(child.key);
                    return;
                }
                TreePath path = selected.pathByAddingChild(child);
                tree.setSelectionPath(path);
                tree.scrollPathToVisible(path);
                return;
            }
        }
        if (!treeQuery.isEmpty()) {
            // Hidden by the search: the search is cleared, the selected object stays.
            search.setText("");
            openChild(step, raw);
        }
    }

    /**
     * @return The way in the tree, as far as it is there.
     */
    private TreePath find(List<PdfIndex.Step> steps) {
        Node node = (Node) treeModel.getRoot();
        TreePath path = new TreePath(node);
        for (PdfIndex.Step step : steps) {
            load(node);
            Node next = null;
            for (int i = 0; i < node.getChildCount(); i++) {
                Node child = (Node) node.getChildAt(i);
                if (step.equals(child.step)) {
                    next = child;
                    break;
                }
            }
            if (next == null)
                break;
            node = next;
            path = path.pathByAddingChild(node);
        }
        return path;
    }

    /**
     * Selects an object in the tree. If the search hides it, the search is cleared.
     */
    private void selectInTree(List<PdfIndex.Step> steps) {
        if (find(steps).getPathCount() <= steps.size())
            search.setText("");
        selectSteps(steps);
    }

    private void selectSteps(List<PdfIndex.Step> steps) {
        TreePath path = find(steps);
        view.setSelectedIndex(0);
        tree.expandPath(path.getParentPath());
        tree.setSelectionPath(path);
        tree.scrollPathToVisible(path);
    }

    // ------------------------------------------------------------------------------------------------- tree

    /**
     * An object in the tree. The children are read when it is opened.
     */
    private final class Node extends DefaultMutableTreeNode {
        final PdfIndex.Step step;
        final COSBase raw;
        final COSObjectKey key;
        /**
         * The numbered objects on the way to this node: a reference to one of them is a link, not opened again.
         */
        final Set<COSObjectKey> above;
        final boolean link;
        /**
         * The search found this object.
         */
        final boolean found;
        /**
         * What is shown of the content, null for all.
         */
        final Way way;
        final String label;
        boolean loaded;

        Node(PdfIndex.Step step, String label, COSBase raw, Set<COSObjectKey> above, Way way) {
            this.step = step;
            this.label = label;
            this.raw = raw;
            this.key = raw instanceof COSObject o ? o.getKey() : null;
            this.above = above;
            this.link = key != null && above.contains(key);
            this.found = key != null && !treeQuery.isEmpty() && index.matches(key, treeQuery);
            this.way = found ? null : way;
            if (!link && (resolved() instanceof COSDictionary || resolved() instanceof COSArray))
                // A placeholder until the node is opened.
                add(new DefaultMutableTreeNode(I18n.t("inspector.reading")));
            else
                loaded = true;
        }

        COSBase resolved() {
            return raw instanceof COSObject o ? o.getObject() : raw;
        }

        @Override
        public String toString() {
            COSBase resolved = resolved();
            Integer page = index == null ? null : index.pageNumber(resolved);
            StringBuilder sb = new StringBuilder(label);
            if (page != null)
                sb.append("  ").append(I18n.t("inspector.page", page));
            sb.append("  ").append(CosFormat.value(resolved));
            if (key != null)
                sb.append("  · ").append(CosFormat.ref(key));
            if (link)
                sb.append("  ").append(I18n.t("inspector.linkUp"));
            return sb.toString();
        }
    }

    /**
     * Reads the children of a node, if not yet done.
     */
    private void load(Node node) {
        if (node.loaded || proxy == null)
            return;
        node.loaded = true;
        node.removeAllChildren();
        Set<COSObjectKey> above = node.above;
        if (node.key != null) {
            above = new HashSet<>(above);
            above.add(node.key);
        }
        synchronized (proxy.getDocumentLock()) {
            COSBase resolved = node.resolved();
            if (resolved instanceof COSDictionary dict) {
                for (COSName name : dict.keySet())
                    addChild(node, new PdfIndex.Step(name, -1), name.getName(), dict.getItem(name), above);
            } else if (resolved instanceof COSArray array) {
                for (int i = 0; i < array.size(); i++)
                    addChild(node, new PdfIndex.Step(null, i), "[" + i + "]", array.get(i), above);
            }
        }
        treeModel.nodeStructureChanged(node);
    }

    /**
     * Adds what is in the object of the node, if the search doesn't hide it.
     */
    private void addChild(Node node, PdfIndex.Step step, String label, COSBase raw, Set<COSObjectKey> above) {
        Way way = node.way == null ? null : node.way.next.get(step);
        if (node.way == null || way != null)
            node.add(new Node(step, label, raw, above, way));
    }

    // ------------------------------------------------------------------------------------------------- list

    private final class ObjectsModel extends AbstractTableModel {
        List<COSObjectKey> keys = List.of();

        void setKeys(List<COSObjectKey> keys) {
            this.keys = keys;
            fireTableDataChanged();
        }

        @Override
        public int getRowCount() {
            return keys.size();
        }

        @Override
        public int getColumnCount() {
            return 4;
        }

        @Override
        public String getColumnName(int column) {
            return I18n.t("inspector.objects.col." + column);
        }

        @Override
        public Class<?> getColumnClass(int column) {
            return column == 3 ? Integer.class : String.class;
        }

        @Override
        public Object getValueAt(int row, int column) {
            COSObjectKey key = keys.get(row);
            return switch (column) {
                case 0 -> CosFormat.ref(key);
                case 1 -> {
                    COSObject o = index.object(key);
                    COSBase b = o == null ? null : o.getObject();
                    yield b instanceof COSDictionary d ? CosFormat.type(b) + " " + CosFormat.kind(d).trim()
                            : CosFormat.type(b);
                }
                case 2 -> {
                    String path = index.pathText(key);
                    yield path == null ? I18n.t("inspector.unreferenced") : path;
                }
                default -> index.usedBy(key).size();
            };
        }
    }
}
