package com.bw.ardenner.inspector;

import com.bw.ardenner.I18n;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSDocument;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSObject;
import org.apache.pdfbox.cos.COSObjectKey;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * What the PDF Inspector knows about the objects of a document, for one state of it: all numbered (indirect) objects,
 * the first way to each one from the trailer, which objects refer to each one, the number of each page and a text
 * of each object to search in. Built under the lock of the document; the objects themselves are read when they are
 * shown.
 */
public final class PdfIndex {

    /**
     * A reference to an object.
     *
     * @param from  The object it is in, null for the trailer.
     * @param where The place in that object, e.g. "Annots[0]" or "Resources › Font › F1".
     */
    public record Use(COSObjectKey from, String where) {
    }

    /**
     * A step from a dictionary or an array to what is in it.
     *
     * @param key   The key in a dictionary, null for an array.
     * @param index The index in an array, -1 for a dictionary.
     */
    public record Step(COSName key, int index) {

        static Step of(COSName key) {
            return new Step(key, -1);
        }

        static Step of(int index) {
            return new Step(null, index);
        }
    }

    /**
     * Longest text of one object to search in: the keys and the simple values in it, not the data of streams.
     */
    private static final int SEARCH_TEXT_LIMIT = 4000;

    private final COSDictionary trailer;
    private final Map<COSObjectKey, COSObject> objects = new TreeMap<>();
    private final Map<COSObjectKey, List<Use>> usedBy = new HashMap<>();
    private final Map<COSObjectKey, List<Step>> paths = new HashMap<>();
    private final Map<COSObjectKey, String> pathTexts = new HashMap<>();
    private final Map<COSObjectKey, String> searchTexts = new HashMap<>();
    private final Map<COSBase, Integer> pageNumbers = new IdentityHashMap<>();
    private final float version;

    private PdfIndex(PDDocument document) {
        COSDocument cos = document.getDocument();
        trailer = cos.getTrailer();
        version = document.getVersion();
        // The number an object has now: PDFBox numbers the objects anew each time the document is written (the
        // program writes it in memory, e.g. for a check), the table of the loaded file keeps the old numbers.
        for (COSObjectKey loaded : cos.getXrefTable().keySet()) {
            COSObject o = cos.getObjectFromPool(loaded);
            objects.putIfAbsent(o.getKey() != null ? o.getKey() : loaded, o);
        }
        int n = 1;
        for (PDPage page : document.getPages())
            pageNumbers.put(page.getCOSObject(), n++);
        scan(null, trailer, "", null);
        // Also the objects nothing refers to; new ones are found by the scan.
        for (Map.Entry<COSObjectKey, COSObject> e : new ArrayList<>(objects.entrySet())) {
            StringBuilder text = new StringBuilder(e.getKey().getNumber() + " " + e.getKey().getGeneration() + " R ");
            scan(e.getKey(), e.getValue().getObject(), "", text);
            searchTexts.put(e.getKey(), text.toString().toLowerCase(Locale.ROOT));
        }
        findPaths();
    }

    /**
     * Reads the objects of the document. The caller holds the lock of the document.
     */
    public static PdfIndex of(PDDocument document) {
        return new PdfIndex(document);
    }

    /**
     * Notes the references in an object, without following them, and collects the text to search in.
     *
     * @param from  The object, null for the trailer.
     * @param where The place in the object.
     * @param text  The text to search in, null for none.
     */
    private void scan(COSObjectKey from, COSBase base, String where, StringBuilder text) {
        if (base instanceof COSObject ref) {
            COSObjectKey key = ref.getKey();
            if (key == null)
                return;
            objects.putIfAbsent(key, ref);
            usedBy.computeIfAbsent(key, k -> new ArrayList<>()).add(new Use(from, where));
            return;
        }
        if (base instanceof COSDictionary dict) {
            for (Map.Entry<COSName, COSBase> e : dict.entrySet()) {
                if (text != null && text.length() < SEARCH_TEXT_LIMIT)
                    text.append('/').append(e.getKey().getName()).append(' ');
                scan(from, e.getValue(), where.isEmpty() ? e.getKey().getName() : where + " › " + e.getKey().getName(),
                        text);
            }
        } else if (base instanceof COSArray array) {
            for (int i = 0; i < array.size(); i++)
                scan(from, array.get(i), where + "[" + i + "]", text);
        } else if (base != null && text != null && text.length() < SEARCH_TEXT_LIMIT) {
            text.append(CosFormat.value(base)).append(' ');
        }
    }

    /**
     * The first way from the trailer to each object, breadth first: the shortest one.
     */
    private void findPaths() {
        record Item(COSBase container, List<Step> path, List<String> labels) {
        }
        Deque<Item> queue = new ArrayDeque<>();
        Set<COSObjectKey> seen = new HashSet<>();
        queue.add(new Item(trailer, List.of(), List.of()));
        while (!queue.isEmpty()) {
            Item item = queue.poll();
            List<Map.Entry<Step, COSBase>> children = new ArrayList<>();
            if (item.container() instanceof COSDictionary dict) {
                for (Map.Entry<COSName, COSBase> e : dict.entrySet())
                    children.add(Map.entry(Step.of(e.getKey()), e.getValue()));
            } else if (item.container() instanceof COSArray array) {
                for (int i = 0; i < array.size(); i++)
                    children.add(Map.entry(Step.of(i), array.get(i)));
            }
            for (Map.Entry<Step, COSBase> child : children) {
                COSBase raw = child.getValue();
                COSBase resolved = raw instanceof COSObject o ? o.getObject() : raw;
                if (!(resolved instanceof COSDictionary) && !(resolved instanceof COSArray))
                    continue;
                List<Step> path = new ArrayList<>(item.path());
                path.add(child.getKey());
                List<String> labels = new ArrayList<>(item.labels());
                Integer page = pageNumbers.get(resolved);
                if (page != null) {
                    // An element of Kids: the page is named by its number.
                    if (child.getKey().key() == null && !labels.isEmpty())
                        labels.remove(labels.size() - 1);
                    labels.add(I18n.t("inspector.page", page));
                } else if (child.getKey().key() != null) {
                    labels.add(child.getKey().key().getName());
                } else {
                    String last = labels.isEmpty() ? "" : labels.remove(labels.size() - 1);
                    labels.add(last + "[" + child.getKey().index() + "]");
                }
                if (raw instanceof COSObject ref) {
                    COSObjectKey key = ref.getKey();
                    if (key == null || !seen.add(key))
                        continue;
                    paths.put(key, path);
                    pathTexts.put(key, String.join(" › ", labels));
                }
                queue.add(new Item(resolved, path, labels));
            }
        }
    }

    public COSDictionary trailer() {
        return trailer;
    }

    public float version() {
        return version;
    }

    /**
     * @return The keys of all numbered objects, in the order of their numbers.
     */
    public Collection<COSObjectKey> keys() {
        return objects.keySet();
    }

    /**
     * @return The numbered object, null if there is none with this key.
     */
    public COSObject object(COSObjectKey key) {
        return objects.get(key);
    }

    /**
     * @return The number the object has now, null if it has none. Its number can change between two indexes: PDFBox
     * numbers the objects anew when the document is written.
     */
    public COSObjectKey keyOf(COSBase resolved) {
        for (Map.Entry<COSObjectKey, COSObject> e : objects.entrySet())
            if (e.getValue().getObject() == resolved)
                return e.getKey();
        return null;
    }

    /**
     * @return The references to the object, empty if there are none.
     */
    public List<Use> usedBy(COSObjectKey key) {
        return usedBy.getOrDefault(key, List.of());
    }

    /**
     * @return The steps from the trailer to the object, null if it can't be reached from the trailer.
     */
    public List<Step> path(COSObjectKey key) {
        return paths.get(key);
    }

    /**
     * @return The way from the trailer to the object, e.g. "Root › Pages › Page 1 › Annots[0]", null if it can't be
     * reached from the trailer.
     */
    public String pathText(COSObjectKey key) {
        return pathTexts.get(key);
    }

    /**
     * @return The number of the page (1 based) if the object is the dictionary of a page, otherwise null.
     */
    public Integer pageNumber(COSBase resolved) {
        return pageNumbers.get(resolved);
    }

    /**
     * @param query Lower case text, e.g. a key, a value or an object number ("12" or "12 0 r").
     * @return True if the object has the text in its number, its keys or its simple values.
     */
    public boolean matches(COSObjectKey key, String query) {
        if (query.isEmpty())
            return true;
        String text = searchTexts.get(key);
        if (text == null)
            return false;
        return text.startsWith(query + " ") || text.contains(query);
    }
}
