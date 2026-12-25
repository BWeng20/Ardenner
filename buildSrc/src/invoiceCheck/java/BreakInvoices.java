import com.bw.ardenner.I18n;
import com.bw.ardenner.invoice.EInvoice;
import com.bw.ardenner.invoice.InvoiceFinding;
import com.bw.ardenner.invoice.SampleInvoice;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Breaks invoices on purpose, each copy in one place, and writes what the check of the program says about it: one line
 * for each, with the kind of damage, the result and the texts, separated by tabs. The Gradle task checkBrokenInvoices
 * runs it in both languages and compares the results.
 * <p>
 * Arguments: language, part, number of parts, highest number of cases (0: all), output file, invoices (XML). The sample
 * invoice of the program is always one of them.
 */
public class BreakInvoices {

    private static final String[] KINDS = {"remove", "twice", "rename", "empty", "attribute", "swap", "abc", "noattribute"};

    private record Case(int invoice, int element, String kind) {
    }

    public static void main(String[] args) throws Exception {
        I18n.init(Locale.forLanguageTag(args[0]));
        int part = Integer.parseInt(args[1]), parts = Integer.parseInt(args[2]), limit = Integer.parseInt(args[3]);
        List<String> names = new ArrayList<>(List.of("sample"));
        List<byte[]> invoices = new ArrayList<>(List.of(SampleInvoice.create(2).toXml()));
        for (int i = 5; i < args.length; i++) {
            names.add(Path.of(args[i]).getFileName().toString());
            invoices.add(Files.readAllBytes(Path.of(args[i])));
        }
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        DocumentBuilder builder = factory.newDocumentBuilder();
        List<Case> cases = new ArrayList<>();
        for (int n = 0; n < invoices.size(); n++) {
            NodeList elements = builder.parse(new ByteArrayInputStream(invoices.get(n))).getElementsByTagName("*");
            for (int i = 1; i < elements.getLength(); i++)
                for (String kind : KINDS)
                    if (isPossible((Element) elements.item(i), kind))
                        cases.add(new Case(n, i, kind));
        }
        // Always the same order: the results of both languages are compared, and a limit takes some of everything.
        Collections.shuffle(cases, new Random(11));
        if (limit > 0 && limit < cases.size())
            cases = cases.subList(0, limit);
        try (PrintStream out = new PrintStream(args[4], StandardCharsets.UTF_8)) {
            for (int i = part; i < cases.size(); i += parts) {
                Case c = cases.get(i);
                Document d = builder.parse(new ByteArrayInputStream(invoices.get(c.invoice)));
                String where = damage(d, c.element, c.kind);
                out.println(names.get(c.invoice) + " " + c.element + " " + c.kind + " " + where + "\t" + check(d));
            }
        }
        System.exit(0);
    }

    private static boolean isPossible(Element e, String kind) {
        boolean leaf = e.getElementsByTagName("*").getLength() == 0;
        return switch (kind) {
            case "swap" -> nextOf(e) != null;
            case "abc" -> leaf;
            case "noattribute" -> leaf && e.getAttributes().getLength() > 0;
            default -> true;
        };
    }

    private static Node nextOf(Element e) {
        Node next = e.getNextSibling();
        while (next != null && !(next instanceof Element))
            next = next.getNextSibling();
        return next;
    }

    /**
     * Damages one element.
     *
     * @return Where that is.
     */
    private static String damage(Document d, int element, String kind) {
        Element e = (Element) d.getElementsByTagName("*").item(element);
        String where = e.getParentNode().getLocalName() + "/" + e.getLocalName();
        switch (kind) {
            case "remove" -> e.getParentNode().removeChild(e);
            case "twice" -> e.getParentNode().insertBefore(e.cloneNode(true), e);
            case "rename" -> d.renameNode(e, e.getNamespaceURI(),
                    (e.getPrefix() == null ? "" : e.getPrefix() + ":") + "Unknown");
            case "empty" -> e.setTextContent("");
            case "attribute" -> e.setAttribute("foo", "x");
            case "swap" -> e.getParentNode().insertBefore(nextOf(e), e);
            case "abc" -> e.setTextContent("abc");
            case "noattribute" -> e.removeAttribute(e.getAttributes().item(0).getNodeName());
            default -> throw new IllegalArgumentException(kind);
        }
        return where;
    }

    /**
     * What the program says: first what must be the same in every language, after a tab the texts.
     */
    private static String check(Document d) throws Exception {
        ByteArrayOutputStream xml = new ByteArrayOutputStream();
        TransformerFactory.newInstance().newTransformer().transform(new DOMSource(d), new StreamResult(xml));
        StringBuilder result = new StringBuilder(), texts = new StringBuilder();
        try {
            EInvoice.Validation v = EInvoice.validate(xml.toByteArray(), "invoice.xml");
            result.append(v.valid() ? "valid" : "invalid");
            for (InvoiceFinding f : v.findings()) {
                result.append(" | ").append(f.error() ? "E" : "W").append(f.terms()).append(' ').append(f.path())
                        .append(' ').append(f.item());
                texts.append(" | ").append(f.text().replaceAll("\\s", " "));
            }
        } catch (Exception | StackOverflowError e) {
            result.append("CRASH ").append(e.getClass().getSimpleName());
            for (StackTraceElement s : e.getStackTrace())
                if (s.getClassName().startsWith("com.bw") && result.length() < 200)
                    result.append(" < ").append(s.getFileName()).append(':').append(s.getLineNumber());
        }
        return result + "\t" + texts;
    }
}
