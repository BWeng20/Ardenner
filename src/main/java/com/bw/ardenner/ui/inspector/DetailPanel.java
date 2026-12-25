package com.bw.ardenner.ui.inspector;

import com.bw.ardenner.Errors;
import com.bw.ardenner.I18n;
import com.bw.ardenner.ui.UI;
import com.bw.ardenner.Log;
import com.bw.ardenner.SafeFile;
import com.bw.ardenner.inspector.CosEdit;
import com.bw.ardenner.inspector.CosFormat;
import com.bw.ardenner.inspector.PdfIndex;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSObject;
import org.apache.pdfbox.cos.COSObjectKey;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.pdmodel.common.PDStream;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.KeyStroke;
import javax.swing.SwingConstants;
import javax.swing.table.AbstractTableModel;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Image;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringWriter;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The selected object in the PDF Inspector: on top its number, type and way from the trailer; below its entries (of
 * a dictionary or array, or its value), for a stream also its data as text, XML, image and hex; at the bottom the
 * objects that refer to it. A double-click on an entry or a reference opens it, on a simple value edits it.<br>
 * The entries are changed with the buttons above them: edit, add, delete, move (in an array), and the whole object
 * is deleted by removing all references to it.
 */
final class DetailPanel extends JPanel {

    /**
     * The most bytes of a stream that are read for the views; export writes all of them.
     */
    private static final int READ_LIMIT = 8 * 1024 * 1024;
    /**
     * The most bytes shown as hex.
     */
    private static final int HEX_LIMIT = 64 * 1024;

    private final InspectorWindow window;
    private final JLabel header = new JLabel(" ");
    private final JTabbedPane tabs = new JTabbedPane();
    private final EntriesModel entriesModel = new EntriesModel();
    private final JTable entries = new JTable(entriesModel);
    private final DefaultListModel<PdfIndex.Use> usesModel = new DefaultListModel<>();
    private final JList<PdfIndex.Use> uses = new JList<>(usesModel);
    private final JLabel usesTitle = new JLabel(" ");
    private final JButton export = new JButton(I18n.t("inspector.export"));
    private final JButton editText = new JButton(I18n.t("inspector.editText"));
    private final JButton replace = new JButton(I18n.t("inspector.replace"));
    /**
     * The data of the shown stream as text and their character set, null if they are no text or not all were read.
     */
    private String streamText;
    private Charset streamCharset;
    private final JButton editButton = new JButton(I18n.t("inspector.edit"));
    private final JButton addButton = new JButton(I18n.t("inspector.add"));
    private final JButton deleteButton = new JButton(I18n.t("inspector.delete"));
    private final JButton upButton = new JButton(I18n.t("inspector.up"));
    private final JButton downButton = new JButton(I18n.t("inspector.down"));
    private final JButton deleteObjectButton = new JButton(I18n.t("inspector.deleteObject") + "…");
    private COSBase shown;
    /**
     * The dictionary or array whose entries are listed, null for a simple value: new entries go into it.
     */
    private COSBase listed;
    private PdfIndex index;

    DetailPanel(InspectorWindow window) {
        super(new BorderLayout(0, 4));
        this.window = window;
        header.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));

        entries.setAutoCreateRowSorter(false);
        entries.getColumnModel().getColumn(0).setPreferredWidth(120);
        entries.getColumnModel().getColumn(1).setPreferredWidth(80);
        entries.getColumnModel().getColumn(2).setPreferredWidth(400);
        entries.setSelectionMode(javax.swing.ListSelectionModel.SINGLE_SELECTION);
        entries.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int row = entries.rowAtPoint(e.getPoint());
                if (e.getClickCount() == 2 && row >= 0 && row < entriesModel.rows.size()) {
                    EntriesModel.Row r = entriesModel.rows.get(row);
                    if (r.container() == shownResolved() && opens(r.raw()))
                        window.openChild(r.step(), r.raw());
                    else
                        edit(r);
                }
            }
        });
        entries.getSelectionModel().addListSelectionListener(e -> updateButtons());
        entries.registerKeyboardAction(e -> {
                    if (selectedRow() != null)
                        edit(selectedRow());
                }, KeyStroke.getKeyStroke(KeyEvent.VK_F2, 0), WHEN_FOCUSED);
        entries.registerKeyboardAction(e -> delete(), KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), WHEN_FOCUSED);
        editButton.setToolTipText(I18n.t("inspector.edit.tip"));
        editButton.addActionListener(e -> {
            if (selectedRow() != null)
                edit(selectedRow());
        });
        addButton.setToolTipText(I18n.t("inspector.add.tip"));
        addButton.addActionListener(e -> add());
        deleteButton.setToolTipText(I18n.t("inspector.delete.tip"));
        deleteButton.addActionListener(e -> delete());
        upButton.setToolTipText(I18n.t("inspector.up.tip"));
        upButton.addActionListener(e -> move(false));
        downButton.setToolTipText(I18n.t("inspector.down.tip"));
        downButton.addActionListener(e -> move(true));
        deleteObjectButton.setToolTipText(I18n.t("inspector.deleteObject.tip"));
        deleteObjectButton.addActionListener(e -> {
            if (shown instanceof COSObject o && o.getKey() != null)
                window.deleteObject(o.getKey());
        });

        uses.setCellRenderer((list, use, i, selected, focus) -> {
            JLabel l = new JLabel((use.from() == null ? "Trailer" : CosFormat.ref(use.from()))
                    + (use.where().isEmpty() ? "" : "  ·  " + use.where()));
            l.setOpaque(true);
            l.setBorder(BorderFactory.createEmptyBorder(1, 4, 1, 4));
            l.setBackground(selected ? list.getSelectionBackground() : list.getBackground());
            l.setForeground(selected ? list.getSelectionForeground() : list.getForeground());
            return l;
        });
        uses.setToolTipText(I18n.t("inspector.usedBy.tip"));
        uses.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && uses.getSelectedValue() != null)
                    window.select(uses.getSelectedValue().from());
            }
        });
        JPanel usesPanel = new JPanel(new BorderLayout(0, 2));
        usesTitle.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
        usesPanel.add(usesTitle, BorderLayout.NORTH);
        usesPanel.add(new JScrollPane(uses), BorderLayout.CENTER);

        export.setToolTipText(I18n.t("inspector.export.tip"));
        export.addActionListener(e -> export());
        JPanel tabsPanel = new JPanel(new BorderLayout());
        tabsPanel.add(tabs, BorderLayout.CENTER);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 2));
        editText.setToolTipText(I18n.t("inspector.editText.tip"));
        editText.addActionListener(e -> editText());
        replace.setToolTipText(I18n.t("inspector.replace.tip"));
        replace.addActionListener(e -> replaceData());
        buttons.add(editText);
        buttons.add(replace);
        buttons.add(export);
        tabsPanel.add(buttons, BorderLayout.SOUTH);

        JPanel editing = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
        for (JButton b : new JButton[]{editButton, addButton, deleteButton, upButton, downButton})
            editing.add(b);
        editing.add(javax.swing.Box.createHorizontalStrut(12));
        editing.add(deleteObjectButton);
        JPanel north = new JPanel(new BorderLayout());
        north.add(header, BorderLayout.NORTH);
        north.add(editing, BorderLayout.SOUTH);

        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, tabsPanel, usesPanel);
        split.setResizeWeight(0.8);
        split.setBorder(BorderFactory.createEmptyBorder());
        add(north, BorderLayout.NORTH);
        add(split, BorderLayout.CENTER);
        clear();
    }

    void clear() {
        shown = null;
        listed = null;
        header.setText(" ");
        tabs.removeAll();
        entriesModel.setRows(List.of());
        usesModel.clear();
        usesTitle.setText(" ");
        export.setVisible(false);
        editText.setVisible(false);
        replace.setVisible(false);
        streamText = null;
        updateButtons();
    }

    private static boolean opens(COSBase raw) {
        COSBase resolved = raw instanceof COSObject o ? o.getObject() : raw;
        return resolved instanceof COSDictionary || resolved instanceof COSArray;
    }

    /**
     * Shows an object.
     *
     * @param raw   The object, a reference for a numbered one.
     * @param title Its number ("12 0 R"), or its key if it has no number.
     * @param path   Its way from the trailer, null if it can't be reached.
     * @param parent The dictionary or array it is in, null if not known: a simple value is changed there.
     * @param step   Its place in the parent.
     */
    void show(COSBase raw, String title, String path, PdfIndex index, COSBase parent, PdfIndex.Step step) {
        shown = raw;
        this.index = index;
        COSBase resolved = raw instanceof COSObject o ? o.getObject() : raw;
        String kind = resolved instanceof COSDictionary d ? " " + CosFormat.kind(d).trim() : "";
        header.setText("<html><b>" + UI.escapeHtml(title) + "</b> &nbsp;·&nbsp; " + CosFormat.type(resolved) + UI.escapeHtml(kind)
                + " &nbsp;·&nbsp; " + UI.escapeHtml(path == null ? I18n.t("inspector.unreferenced") : path) + "</html>");
        int selectedTab = tabs.getSelectedIndex();
        String selectedTitle = selectedTab >= 0 ? tabs.getTitleAt(selectedTab) : null;
        tabs.removeAll();

        List<EntriesModel.Row> rows = new ArrayList<>();
        listed = resolved instanceof COSDictionary || resolved instanceof COSArray ? resolved : null;
        if (resolved instanceof COSDictionary dict) {
            for (COSName name : dict.keySet())
                rows.add(new EntriesModel.Row(dict, new PdfIndex.Step(name, -1), "/" + name.getName(),
                        dict.getItem(name)));
        } else if (resolved instanceof COSArray array) {
            for (int i = 0; i < array.size(); i++)
                rows.add(new EntriesModel.Row(array, new PdfIndex.Step(null, i), "[" + i + "]", array.get(i)));
        } else {
            boolean inParent = parent instanceof COSDictionary || parent instanceof COSArray;
            rows.add(new EntriesModel.Row(inParent && step != null ? parent : null, step, I18n.t("inspector.value"),
                    raw));
        }
        entriesModel.setRows(rows);
        if (rows.size() == 1 && listed == null)
            entries.setRowSelectionInterval(0, 0);
        tabs.addTab(I18n.t(resolved instanceof COSStream ? "inspector.tab.dictionary" : "inspector.tab.entries"),
                new JScrollPane(entries));
        export.setVisible(resolved instanceof COSStream);
        replace.setVisible(resolved instanceof COSStream);
        editText.setVisible(false);
        streamText = null;
        if (resolved instanceof COSStream stream)
            addStreamTabs(stream);
        // The same kind of view stays selected, e.g. the text of the next content stream.
        for (int i = 0; i < tabs.getTabCount(); i++)
            if (tabs.getTitleAt(i).equals(selectedTitle))
                tabs.setSelectedIndex(i);

        usesModel.clear();
        COSObjectKey key = raw instanceof COSObject o ? o.getKey() : null;
        if (key != null && index != null) {
            List<PdfIndex.Use> list = index.usedBy(key);
            list.forEach(usesModel::addElement);
            usesTitle.setText(I18n.t("inspector.usedBy", list.size()));
        } else {
            usesTitle.setText(I18n.t("inspector.usedBy.direct"));
        }
        updateButtons();
    }

    // ------------------------------------------------------------------------------------------------ changes

    private COSBase shownResolved() {
        return shown instanceof COSObject o ? o.getObject() : shown;
    }

    private EntriesModel.Row selectedRow() {
        int row = entries.getSelectedRow();
        return row < 0 || row >= entriesModel.rows.size() ? null : entriesModel.rows.get(row);
    }

    private void updateButtons() {
        EntriesModel.Row row = selectedRow();
        boolean editable = row != null && row.container() != null;
        editButton.setEnabled(editable);
        deleteButton.setEnabled(editable);
        addButton.setEnabled(listed != null);
        boolean inArray = editable && row.container() instanceof COSArray;
        upButton.setVisible(listed instanceof COSArray || inArray);
        downButton.setVisible(listed instanceof COSArray || inArray);
        upButton.setEnabled(inArray && row.step().index() > 0);
        downButton.setEnabled(inArray && row.step().index() < ((COSArray) row.container()).size() - 1);
        deleteObjectButton.setEnabled(shown instanceof COSObject o && o.getKey() != null);
    }

    private static String place(EntriesModel.Row row) {
        return row.step().key() != null ? "/" + row.step().key().getName() : "[" + row.step().index() + "]";
    }

    private void edit(EntriesModel.Row row) {
        if (row.container() == null)
            return;
        CosEdit.Change change = EditDialog.edit(this, row.container(), row.step(), row.raw(), index);
        window.perform(change);
    }

    private void add() {
        if (listed == null)
            return;
        // In an array, after the selected element.
        EntriesModel.Row row = selectedRow();
        int at = listed instanceof COSArray array
                ? row != null && row.container() == listed ? row.step().index() + 1 : array.size() : -1;
        window.perform(EditDialog.add(this, listed, at, index));
    }

    private void delete() {
        EntriesModel.Row row = selectedRow();
        if (row == null || row.container() == null)
            return;
        String name = I18n.t("inspector.change.delete", place(row));
        CosEdit.Op op = row.container() instanceof COSDictionary dict
                ? new CosEdit.Put(dict, row.step().key(), null)
                : new CosEdit.Remove((COSArray) row.container(), row.step().index());
        window.perform(new CosEdit.Change(name, List.of(op)));
    }

    private void move(boolean down) {
        EntriesModel.Row row = selectedRow();
        if (row == null || !(row.container() instanceof COSArray array))
            return;
        window.perform(CosEdit.move(array, row.step().index(), down, I18n.t("inspector.change.move", place(row))));
    }

    // ------------------------------------------------------------------------------------------------ streams

    private void addStreamTabs(COSStream stream) {
        byte[] data;
        String error = null;
        try (InputStream in = stream.createInputStream()) {
            data = in.readNBytes(READ_LIMIT);
        } catch (IOException e) {
            data = new byte[0];
            error = Errors.reason(e);
        }
        if (error != null) {
            tabs.addTab(I18n.t("inspector.tab.text"), message(I18n.t("inspector.decodeFailed", error)));
            addHex(stream);
            return;
        }
        if (COSName.IMAGE.equals(stream.getCOSName(COSName.SUBTYPE)))
            tabs.addTab(I18n.t("inspector.tab.image"), image(stream));
        Charset charset = charset(data);
        String text = charset == null ? null : new String(data, charset);
        // Only data read in full can be edited as text: the rest would be lost.
        if (text != null && data.length < READ_LIMIT) {
            streamText = text;
            streamCharset = charset;
        }
        editText.setVisible(streamText != null);
        if (text != null) {
            String xml = xml(text);
            if (xml != null)
                tabs.addTab("XML", area(xml));
            tabs.addTab(I18n.t("inspector.tab.text"), area(text + (data.length == READ_LIMIT ? "\n…" : "")));
        }
        tabs.addTab("Hex", area(hex(data)));
    }

    /**
     * Hex of the raw (encoded) data if they couldn't be decoded.
     */
    private void addHex(COSStream stream) {
        try (InputStream in = stream.createRawInputStream()) {
            tabs.addTab("Hex", area(hex(in.readNBytes(HEX_LIMIT))));
        } catch (IOException e) {
            Log.error("Inspector: %s", e.getMessage());
        }
    }

    /**
     * @return The character set of the data if they are text (UTF-8, else Latin-1), null if they are binary.
     */
    private static Charset charset(byte[] data) {
        int n = Math.min(data.length, 4096);
        int control = 0;
        for (int i = 0; i < n; i++) {
            int b = data[i] & 0xff;
            if (b < 0x20 && b != '\n' && b != '\r' && b != '\t' && b != '\f')
                control++;
        }
        if (n > 0 && control * 20 > n)
            return null;
        try {
            StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(data));
            return StandardCharsets.UTF_8;
        } catch (CharacterCodingException e) {
            return StandardCharsets.ISO_8859_1;
        }
    }

    /**
     * @return The text indented as XML if it is XML (e.g. the XMP metadata), otherwise null.
     */
    private static String xml(String text) {
        String t = text.trim();
        if (!t.startsWith("<"))
            return null;
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            org.w3c.dom.Document doc = f.newDocumentBuilder().parse(new ByteArrayInputStream(t.getBytes(StandardCharsets.UTF_8)));
            TransformerFactory tf = TransformerFactory.newInstance();
            tf.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            tf.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");
            Transformer tr = tf.newTransformer();
            tr.setOutputProperty(OutputKeys.INDENT, "yes");
            tr.setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "2");
            StringWriter out = new StringWriter();
            tr.transform(new DOMSource(doc), new StreamResult(out));
            // The indent adds empty lines where the text had line breaks.
            return out.toString().replaceAll("(?m)^[ \\t]*\\r?\\n", "");
        } catch (Exception e) {
            return null;
        }
    }

    private static String hex(byte[] data) {
        int n = Math.min(data.length, HEX_LIMIT);
        StringBuilder sb = new StringBuilder();
        for (int line = 0; line < n; line += 16) {
            sb.append(String.format("%08X  ", line));
            StringBuilder ascii = new StringBuilder();
            for (int i = line; i < line + 16; i++) {
                if (i < n) {
                    int b = data[i] & 0xff;
                    sb.append(String.format("%02X ", b));
                    ascii.append(b >= 0x20 && b < 0x7f ? (char) b : '.');
                } else {
                    sb.append("   ");
                }
            }
            sb.append(' ').append(ascii).append('\n');
        }
        if (data.length > n)
            sb.append("… ").append(I18n.t("inspector.hexLimit", n / 1024));
        return sb.toString();
    }

    private JScrollPane image(COSStream stream) {
        try {
            BufferedImage img = new PDImageXObject(new PDStream(stream), null).getImage();
            Image shownImage = img;
            int most = 1200;
            if (img.getWidth() > most || img.getHeight() > most) {
                double scale = Math.min(most / (double) img.getWidth(), most / (double) img.getHeight());
                shownImage = img.getScaledInstance((int) (img.getWidth() * scale), (int) (img.getHeight() * scale),
                        Image.SCALE_SMOOTH);
            }
            JLabel label = new JLabel(new ImageIcon(shownImage));
            label.setVerticalAlignment(SwingConstants.TOP);
            label.setHorizontalAlignment(SwingConstants.LEFT);
            label.setText(img.getWidth() + " × " + img.getHeight());
            label.setVerticalTextPosition(SwingConstants.BOTTOM);
            label.setHorizontalTextPosition(SwingConstants.LEFT);
            return new JScrollPane(label);
        } catch (Exception e) {
            return message(I18n.t("inspector.decodeFailed", Errors.reason(e)));
        }
    }

    private static JScrollPane area(String text) {
        JTextArea area = new JTextArea(text);
        area.setEditable(false);
        area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, area.getFont().getSize()));
        area.setCaretPosition(0);
        return new JScrollPane(area);
    }

    private static JScrollPane message(String text) {
        JTextArea area = new JTextArea(text);
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        return new JScrollPane(area);
    }

    /**
     * Writes the data of the shown stream into a file: decoded, but images in JPEG or JPEG 2000 as they are, so the
     * file is a picture.
     */
    private void export() {
        COSBase resolved = shown instanceof COSObject o ? o.getObject() : shown;
        if (!(resolved instanceof COSStream stream))
            return;
        COSBase filter = stream.getFilters();
        COSName last = filter instanceof COSName n ? n
                : filter instanceof COSArray a && a.size() > 0 && a.getObject(a.size() - 1) instanceof COSName n ? n : null;
        boolean raw = COSName.DCT_DECODE.equals(last) || COSName.JPX_DECODE.equals(last);
        String extension = COSName.DCT_DECODE.equals(last) ? ".jpg" : COSName.JPX_DECODE.equals(last) ? ".jp2"
                : COSName.METADATA.equals(stream.getCOSName(COSName.TYPE)) ? ".xml" : ".bin";
        JFileChooser chooser = new JFileChooser();
        String name = shown instanceof COSObject o && o.getKey() != null ? "object-" + o.getKey().getNumber() : "stream";
        chooser.setSelectedFile(new File(chooser.getCurrentDirectory(), name + extension));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION
                || chooser.getSelectedFile().exists() && !UI.askOverwrite(this, chooser.getSelectedFile().toPath()))
            return;
        try (InputStream in = raw ? stream.createRawInputStream() : stream.createInputStream()) {
            SafeFile.write(chooser.getSelectedFile().toPath(), in::transferTo);
        } catch (IOException e) {
            Log.exception(e);
            JOptionPane.showMessageDialog(this, I18n.t("inspector.exportFailed", Errors.reason(e)),
                    I18n.t("inspector.export"), JOptionPane.ERROR_MESSAGE);
        }
    }

    /**
     * Edits the data of the shown stream as text, e.g. the XMP metadata or a content stream. They are written in the
     * character set they were read in.
     */
    private void editText() {
        if (!(shownResolved() instanceof COSStream stream) || streamText == null)
            return;
        JTextArea area = new JTextArea(streamText);
        area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, area.getFont().getSize()));
        area.setCaretPosition(0);
        JScrollPane scroll = new JScrollPane(area);
        scroll.setPreferredSize(new java.awt.Dimension(760, 480));
        String title = I18n.t("inspector.editText.title", header());
        if (JOptionPane.showConfirmDialog(this, scroll, title, JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION || area.getText().equals(streamText))
            return;
        try {
            window.perform(CosEdit.setData(stream, area.getText().getBytes(streamCharset), false,
                    I18n.t("inspector.change.data", header())));
        } catch (IOException e) {
            failed(e);
        }
    }

    /**
     * Replaces the data of the shown stream by a file. For a JPEG or JPEG 2000 image the file is stored as it is.
     */
    private void replaceData() {
        if (!(shownResolved() instanceof COSStream stream))
            return;
        COSName filter = CosEdit.lastFilter(stream);
        boolean asImage = COSName.DCT_DECODE.equals(filter) || COSName.JPX_DECODE.equals(filter);
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle(I18n.t("inspector.replace"));
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION)
            return;
        Path file = chooser.getSelectedFile().toPath();
        if (JOptionPane.showConfirmDialog(this, I18n.t(asImage ? "inspector.replace.image" : "inspector.replace.confirm",
                        file.getFileName().toString(), header()), I18n.t("inspector.replace"),
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.OK_OPTION)
            return;
        try {
            window.perform(CosEdit.setData(stream, Files.readAllBytes(file), asImage,
                    I18n.t("inspector.change.data", header())));
        } catch (IOException e) {
            failed(e);
        }
    }

    /**
     * @return "12 0 R", or the key of the shown object if it has no number.
     */
    private String header() {
        return shown instanceof COSObject o && o.getKey() != null ? CosFormat.ref(o.getKey()) : I18n.t("inspector.stream");
    }

    private void failed(Exception e) {
        Log.exception(e);
        JOptionPane.showMessageDialog(this, I18n.t("inspector.dataFailed", Errors.reason(e)),
                I18n.t("inspector.title"), JOptionPane.ERROR_MESSAGE);
    }

    // ------------------------------------------------------------------------------------------------ entries

    private static final class EntriesModel extends AbstractTableModel {

        /**
         * @param container The dictionary or array the entry is in, null if it can't be changed here.
         * @param step      The place in it, null for the value of a simple object not in one.
         */
        record Row(COSBase container, PdfIndex.Step step, String key, COSBase raw) {
        }

        List<Row> rows = List.of();

        void setRows(List<Row> rows) {
            this.rows = rows;
            fireTableDataChanged();
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return 3;
        }

        @Override
        public String getColumnName(int column) {
            return I18n.t("inspector.entries.col." + column);
        }

        @Override
        public Object getValueAt(int row, int column) {
            Row r = rows.get(row);
            return switch (column) {
                case 0 -> r.key();
                case 1 -> r.raw() instanceof COSObject ? "→ " + CosFormat.type(r.raw()) : CosFormat.type(r.raw());
                default -> CosFormat.value(r.raw());
            };
        }
    }
}
