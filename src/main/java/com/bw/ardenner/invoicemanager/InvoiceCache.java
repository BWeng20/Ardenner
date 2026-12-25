package com.bw.ardenner.invoicemanager;

import com.bw.ardenner.Log;
import com.bw.ardenner.SafeFile;
import com.bw.ardenner.invoice.CashDiscount;
import com.bw.ardenner.invoice.InvoiceEntry;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;

/**
 * What was read from the invoice files of a business, so only new and changed files are read again. A file counts as
 * unchanged while its size and its time of change stay the same. Files that couldn't be read aren't kept: they are
 * read again each time.<br>
 * The cache is only a copy: if it is lost or broken, all files are read again.
 */
final class InvoiceCache {

    /**
     * Changes when the content changes, an older file is not used then.
     */
    private static final int VERSION = 3;

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /**
     * What was read from a file: the data, null for a file without invoice data.
     */
    record Read(long size, long modified, InvoiceEntry entry) {
    }

    /**
     * By path relative to the invoice folder, with "/".
     */
    private final Map<String, Read> files = new HashMap<>();

    /**
     * Reads the cache. A file that isn't there, is broken or has another version gives an empty cache.
     */
    static InvoiceCache load(Path file) {
        InvoiceCache cache = new InvoiceCache();
        if (!Files.isRegularFile(file))
            return cache;
        try {
            JsonNode root = MAPPER.readTree(file.toFile());
            if (root == null || root.path("version").asInt() != VERSION)
                return cache;
            for (Entry<String, JsonNode> e : root.path("files").properties()) {
                JsonNode n = e.getValue();
                JsonNode d = n.get("data");
                List<CashDiscount> cashDiscounts = new ArrayList<>();
                for (JsonNode c : n.path("data").path("cashDiscounts"))
                    cashDiscounts.add(CashDiscount.of(c.asText()));
                InvoiceEntry entry = d == null || !d.isObject() ? null
                        : new InvoiceEntry(null, text(d, "number"), text(d, "type"), text(d, "preceding"),
                        date(d, "issueDate"), date(d, "dueDate"), text(d, "seller"), text(d, "buyer"),
                        text(d, "buyerId"), decimal(d, "net"), decimal(d, "tax"), decimal(d, "gross"),
                        decimal(d, "payable"), text(d, "currency"), cashDiscounts, false, null);
                cache.files.put(e.getKey(), new Read(n.path("size").asLong(-1), n.path("modified").asLong(-1), entry));
            }
        } catch (IOException | RuntimeException e) {
            Log.debug("Invoice cache %s not used: %s", file, e.getMessage());
            cache.files.clear();
        }
        return cache;
    }

    static String text(JsonNode n, String name) {
        JsonNode v = n.get(name);
        return v == null || v.isNull() ? null : v.asText();
    }

    static LocalDate date(JsonNode n, String name) {
        String s = text(n, name);
        return s == null ? null : LocalDate.parse(s);
    }

    static BigDecimal decimal(JsonNode n, String name) {
        String s = text(n, name);
        return s == null ? null : new BigDecimal(s);
    }

    void save(Path file) {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("version", VERSION);
        ObjectNode list = root.putObject("files");
        for (Entry<String, Read> e : files.entrySet()) {
            ObjectNode n = list.putObject(e.getKey());
            n.put("size", e.getValue().size());
            n.put("modified", e.getValue().modified());
            InvoiceEntry d = e.getValue().entry();
            if (d == null)
                continue;
            ObjectNode o = n.putObject("data");
            put(o, "number", d.number());
            put(o, "type", d.documentCode());
            put(o, "preceding", d.preceding());
            put(o, "issueDate", d.issueDate() == null ? null : d.issueDate().toString());
            put(o, "dueDate", d.dueDate() == null ? null : d.dueDate().toString());
            put(o, "seller", d.seller());
            put(o, "buyer", d.buyer());
            put(o, "buyerId", d.buyerId());
            put(o, "net", d.net() == null ? null : d.net().toPlainString());
            put(o, "tax", d.tax() == null ? null : d.tax().toPlainString());
            put(o, "gross", d.gross() == null ? null : d.gross().toPlainString());
            put(o, "payable", d.payable() == null ? null : d.payable().toPlainString());
            put(o, "currency", d.currency());
            if (!d.cashDiscounts().isEmpty()) {
                ArrayNode cashDiscounts = o.putArray("cashDiscounts");
                for (CashDiscount c : d.cashDiscounts())
                    cashDiscounts.add(c.code());
            }
        }
        try {
            SafeFile.write(file, os -> MAPPER.writeValue(os, root));
        } catch (IOException e) {
            Log.debug("Can't write the invoice cache %s: %s", file, e.getMessage());
        }
    }

    static void put(ObjectNode n, String name, String value) {
        if (value != null)
            n.put(name, value);
    }

    /**
     * What was read from the file, if it hasn't changed since; null if it must be read.
     */
    Read find(String key, long size, long modified) {
        Read r = files.get(key);
        return r != null && r.size() == size && r.modified() == modified ? r : null;
    }

    /**
     * Notes what was read from a file. An entry with an error isn't kept.
     */
    void put(String key, long size, long modified, InvoiceEntry entry) {
        if (entry == null || entry.isReadable())
            files.put(key, new Read(size, modified, entry));
    }

    int size() {
        return files.size();
    }
}
