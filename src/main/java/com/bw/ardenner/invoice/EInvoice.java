package com.bw.ardenner.invoice;

import com.bw.ardenner.I18n;
import com.bw.ardenner.fonts.FontEmbedException;
import com.bw.ardenner.Log;
import com.bw.ardenner.PdfStandard;
import com.bw.ardenner.PdfStandardProfile;
import com.bw.ardenner.PdfTagger;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentCatalog;
import org.apache.pdfbox.pdmodel.PDDocumentNameDictionary;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.PDMetadata;
import org.apache.pdfbox.pdmodel.common.PDNameTreeNode;
import org.apache.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification;
import org.apache.pdfbox.pdmodel.common.filespecification.PDEmbeddedFile;
import org.apache.xmpbox.XMPMetadata;
import org.apache.xmpbox.schema.XMPSchema;
import org.apache.xmpbox.xml.DomXmpParser;
import org.apache.xmpbox.xml.XmpSerializer;
import org.mustangproject.ZUGFeRD.IZUGFeRDExporter;
import org.mustangproject.ZUGFeRD.PDFAConformanceLevel;
import org.mustangproject.ZUGFeRD.ZUGFeRDExporterFromA3;
import org.mustangproject.ZUGFeRD.ZUGFeRDExporterFromPDFA;
import org.mustangproject.validator.ESeverity;
import org.mustangproject.validator.IrrecoverableValidationError;
import org.mustangproject.validator.ValidationContext;
import org.mustangproject.validator.ValidationResultItem;
import org.mustangproject.validator.ZUGFeRDValidator;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.TreeMap;

/**
 * Support for hybrid e-invoices (ZUGFeRD / Factur-X): a PDF that carries the invoice as CII XML attachment.<br>
 * Pure XML invoices (XRechnung) are only checked, see {@link #validate}.
 */
public final class EInvoice {

    /**
     * Names the invoice XML is stored under (lower case): Factur-X / ZUGFeRD 2.1+, ZUGFeRD 1.0/2.0
     * and the XRECHNUNG profile of ZUGFeRD 2.1+.
     */
    private static final Set<String> XML_NAMES = Set.of("factur-x.xml", "zugferd-invoice.xml", "xrechnung.xml");

    static {
        // Mustang's PDF/A validator logs warnings via java.util.logging, Log silences them (unless debug).
        Log.init();
    }

    private EInvoice() {
    }

    public static boolean needsConversion(PDDocument document) {
        return document != null && PdfStandard.pdfaPart(document) != 3;
    }

    /**
     * Result of a validation.
     *
     * @param valid    True if the document is completely valid.
     * @param findings Errors and warnings to show, the errors first. Each problem once, without those nobody can avoid,
     *                 see {@link #isUnavoidable}.
     * @param messages The same as the validator says it, for the details.
     * @param report   The complete XML report of the validator, with all messages.
     */
    public record Validation(boolean valid, List<InvoiceFinding> findings, List<String> messages, String report) {

        public long errors() {
            return findings.stream().filter(InvoiceFinding::error).count();
        }

        public long warnings() {
            return findings.size() - errors();
        }
    }

    /**
     * Keeps the messages about the PDF too: the validator forgets them when it goes on with the invoice in it.
     */
    private static final class Validator extends ZUGFeRDValidator {
        final List<ValidationResultItem> items = new ArrayList<>();

        Validator() {
            context = new ValidationContext(null) {
                @Override
                public void addResultItem(ValidationResultItem item) throws IrrecoverableValidationError {
                    items.add(item);
                    super.addResultItem(item);
                }
            };
        }
    }

    /**
     * Gets the invoice XML from the attachments.
     *
     * @return The XML or empty if the document is no hybrid invoice.
     */
    public static Optional<byte[]> extractXml(PDDocument document) throws IOException {
        PDComplexFileSpecification spec = findSpec(document);
        if (spec == null)
            return Optional.empty();
        PDEmbeddedFile file = spec.getEmbeddedFile();
        if (file == null)
            return Optional.empty();
        return Optional.of(file.toByteArray());
    }


    /**
     * Checks if the document carries an invoice XML.
     */
    public static boolean hasInvoice(PDDocument document) {
        try {
            return findSpec(document) != null;
        } catch (IOException e) {
            return false;
        }
    }

    private static PDComplexFileSpecification findSpec(PDDocument document) throws IOException {
        PDDocumentNameDictionary names = document.getDocumentCatalog().getNames();
        if (names == null)
            return null;
        return findSpec(names.getEmbeddedFiles());
    }

    private static PDComplexFileSpecification findSpec(PDNameTreeNode<PDComplexFileSpecification> node) throws IOException {
        if (node == null)
            return null;
        Map<String, PDComplexFileSpecification> entries = node.getNames();
        if (entries != null) {
            for (var e : entries.entrySet()) {
                if (isInvoiceName(e.getKey()))
                    return e.getValue();
            }
        }
        List<PDNameTreeNode<PDComplexFileSpecification>> kids = node.getKids();
        if (kids != null) {
            for (PDNameTreeNode<PDComplexFileSpecification> kid : kids) {
                PDComplexFileSpecification spec = findSpec(kid);
                if (spec != null)
                    return spec;
            }
        }
        return null;
    }

    /**
     * @return True if an attached file of this name is the invoice data.
     */
    public static boolean isInvoiceName(String name) {
        return name != null && XML_NAMES.contains(name.toLowerCase(Locale.ROOT));
    }

    /**
     * @return True if the XML is invoice data that can be attached to a document: its root element is a CII invoice
     * (ZUGFeRD 2, Factur-X, XRechnung in CII), whatever the name of its file.
     */
    public static boolean isInvoiceXml(byte[] xml) {
        try {
            javax.xml.stream.XMLInputFactory factory = javax.xml.stream.XMLInputFactory.newFactory();
            factory.setProperty(javax.xml.stream.XMLInputFactory.SUPPORT_DTD, false);
            factory.setProperty(javax.xml.stream.XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
            javax.xml.stream.XMLStreamReader reader = factory.createXMLStreamReader(new ByteArrayInputStream(xml));
            try {
                while (reader.hasNext()) {
                    if (reader.next() == javax.xml.stream.XMLStreamConstants.START_ELEMENT)
                        return CiiXml.ROOT.equals(reader.getLocalName()) && CiiXml.RSM.equals(reader.getNamespaceURI());
                }
            } finally {
                reader.close();
            }
        } catch (javax.xml.stream.XMLStreamException e) {
            // No XML: no invoice.
        }
        return false;
    }

    /**
     * Removes the invoice XML including the Factur-X/ZUGFeRD part of the metadata.
     *
     * @return True if something was removed.
     */
    public static boolean removeXml(PDDocument document) throws IOException {
        PDDocumentCatalog catalog = document.getDocumentCatalog();
        PDDocumentNameDictionary names = catalog.getNames();
        if (names == null || names.getEmbeddedFiles() == null)
            return false;

        PDComplexFileSpecification spec = findSpec(names.getEmbeddedFiles());
        if (spec == null)
            return false;

        removeFromTree(names.getEmbeddedFiles());

        COSArray af = catalog.getCOSObject().getCOSArray(COSName.getPDFName("AF"));
        if (af != null) {
            for (int i = af.size() - 1; i >= 0; --i) {
                COSBase b = af.getObject(i);
                if (b == spec.getCOSObject() || (b instanceof COSDictionary d && isInvoiceName(
                        new PDComplexFileSpecification(d).getFilename())))
                    af.remove(i);
            }
            if (af.size() == 0)
                catalog.getCOSObject().removeItem(COSName.getPDFName("AF"));
        }
        removeInvoiceMetadata(catalog);
        return true;
    }

    private static void removeFromTree(PDNameTreeNode<PDComplexFileSpecification> node) throws IOException {
        Map<String, PDComplexFileSpecification> entries = node.getNames();
        if (entries != null) {
            Map<String, PDComplexFileSpecification> rest = new TreeMap<>(entries);
            if (rest.keySet().removeIf(EInvoice::isInvoiceName))
                node.setNames(rest);
        }
        List<PDNameTreeNode<PDComplexFileSpecification>> kids = node.getKids();
        if (kids != null)
            for (PDNameTreeNode<PDComplexFileSpecification> kid : kids)
                removeFromTree(kid);
    }

    /**
     * Removes the schema that declares the invoice file from the XMP metadata. Best effort.
     */
    private static void removeInvoiceMetadata(PDDocumentCatalog catalog) {
        PDMetadata metadata = catalog.getMetadata();
        if (metadata == null)
            return;
        try {
            XMPMetadata xmp = new DomXmpParser().parse(metadata.toByteArray());
            List<XMPSchema> toRemove = new ArrayList<>();
            for (XMPSchema s : xmp.getAllSchemas()) {
                String ns = s.getNamespace();
                if (mentionsInvoiceSchema(ns))
                    toRemove.add(s);
            }
            if (!toRemove.isEmpty()) {
                toRemove.forEach(xmp::removeSchema);
                ByteArrayOutputStream os = new ByteArrayOutputStream();
                new XmpSerializer().serialize(xmp, os, true);
                metadata.importXMPMetadata(os.toByteArray());
            }
        } catch (Exception e) {
            Log.error("Failed to clean metadata: %s", e.getMessage());
        }
    }

    /**
     * Thrown if a document is no valid e-invoice.
     */
    public static class NotConformException extends IOException {
        public NotConformException(String message) {
            super(message);
        }
    }

    /**
     * Checks that the XML is an invoice a PDF can have: ZUGFeRD and Factur-X need CII, not UBL.
     *
     * @throws NotConformException If it is something else.
     */
    public static void checkAttachable(byte[] xml) throws IOException {
        org.w3c.dom.Document document = CiiXml.parseXml(xml);
        org.w3c.dom.Element root = document.getDocumentElement();
        // The second is ZUGFeRD 1.
        if (!CiiXml.isInvoice(document) && !"CrossIndustryDocument".equals(root.getLocalName()))
            throw new NotConformException(I18n.t("cli.attachInvoice.notCii", root.getNodeName()));
    }

    /**
     * Attaches an invoice XML (CII) to a PDF. An existing invoice is replaced.<br>
     * The result is only a valid ZUGFeRD/Factur-X document if the PDF is PDF/A-3 compliant. Other PDFs are
     * accepted, but {@link #validate} will complain.
     *
     * @param pdf The PDF.
     * @param xml The invoice.
     * @return The new PDF.
     */
    public static byte[] attachXml(byte[] pdf, byte[] xml) throws IOException {
        return attachXml(pdf, xml, levelOf(pdf));
    }

    /**
     * Like {@link #attachXml(byte[], byte[])}, the result declares the given PDF/A-3 level.
     *
     * @param level {@link PdfStandardProfile#PDFA_3A}, {@link PdfStandardProfile#PDFA_3B} or
     *              {@link PdfStandardProfile#PDFA_3U}.
     */
    public static byte[] attachXml(byte[] pdf, byte[] xml, PdfStandardProfile level) throws IOException {
        PDFAConformanceLevel conformance = conformance(level);
        pdf = addMissingResources(pdf);
        pdf = fixPdfaIssues(pdf);
        if (level == PdfStandardProfile.PDFA_3A)
            pdf = withStructure(pdf);
        try (IZUGFeRDExporter exporter = loadExporter(pdf)) {
            // After load (which creates the inner exporter of the wrapper), before export (which writes the level).
            exporter.setConformanceLevel(conformance);
            ByteArrayOutputStream os = new ByteArrayOutputStream(pdf.length + xml.length + 64 * 1024);
            exporter.setXML(xml);
            exporter.export(os);
            return os.toByteArray();
        }
    }

    /**
     * Level a needs a logical structure: a document without one gets the formal one of {@link PdfTagger}.
     *
     * @return The same array if the document has a structure, otherwise the tagged PDF.
     */
    private static byte[] withStructure(byte[] pdf) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            if (PdfTagger.isTagged(document))
                return pdf;
            PdfTagger.tagPages(document);
            ByteArrayOutputStream os = new ByteArrayOutputStream(pdf.length + 4096);
            document.save(os);
            return os.toByteArray();
        }
    }

    private static PDFAConformanceLevel conformance(PdfStandardProfile level) {
        if (level == PdfStandardProfile.PDFA_3A)
            return PDFAConformanceLevel.ACCESSIBLE;
        if (level == PdfStandardProfile.PDFA_3B)
            return PDFAConformanceLevel.BASIC;
        if (level == PdfStandardProfile.PDFA_3U)
            return PDFAConformanceLevel.UNICODE;
        throw new IllegalArgumentException("Not a PDF/A-3 level: " + level);
    }

    /**
     * The PDF/A-3 level that keeps the conformance letter of the document, see {@link PdfStandard#pdfa3Level}.
     */
    public static PdfStandardProfile levelOf(PDDocument document) {
        return PdfStandard.pdfa3Level(document);
    }

    /**
     * The PDF/A-3 level that keeps the conformance letter of the document, see {@link PdfStandard#pdfa3Level}.
     */
    public static PdfStandardProfile levelOf(byte[] pdf) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return levelOf(document);
        }
    }

    /**
     * Gives pages without any resources (not even inherited ones) an empty resource dictionary.<br>
     * Mustang (2.26.0, ZUGFeRDExporterFromA3.removeCidSet) fails with a NullPointerException on such pages.
     * An empty dictionary is valid and doesn't change the appearance.
     *
     * @param pdf The PDF.
     * @return The same array if no page needs a change, otherwise the fixed PDF.
     */
    static byte[] addMissingResources(byte[] pdf) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            boolean changed = false;
            for (PDPage page : document.getPages()) {
                // getResources() includes resources inherited from the page tree.
                if (page.getResources() == null) {
                    page.setResources(new PDResources());
                    changed = true;
                }
            }
            if (!changed)
                return pdf;
            Log.debug("Added empty resources to pages without resources.");
            ByteArrayOutputStream os = new ByteArrayOutputStream(pdf.length + 1024);
            document.save(os);
            return os.toByteArray();
        }
    }

    /**
     * Makes the PDF as PDF/A-3 conform as possible, see {@link PdfStandard#fixPdfaIssues}.
     *
     * @param pdf The PDF.
     * @return The same array if nothing needs a change, otherwise the fixed PDF.
     */
    static byte[] fixPdfaIssues(byte[] pdf) throws IOException {
        try {
            byte[] fixed = PdfStandard.repairPdfa(pdf).pdf();
            return fixed == null ? pdf : fixed;
        } catch (FontEmbedException e) {
            throw new NotConformException(e.getMessage());
        }
    }

    /**
     * The details the invoice data gets when it is attached by {@link #attachXml}: name, description, MIME type and
     * relationship, as the library chooses them for the version and profile of the invoice. Found by attaching it to an
     * empty page in memory, so they are always the ones the library writes.
     *
     * @return The attachment of the invoice data, its file specification belongs to a closed document: only its
     * values can be used.
     */
    public static com.bw.ardenner.Attachments.Attachment attachmentDefaults(byte[] xml) throws IOException {
        byte[] blank;
        try (PDDocument document = new PDDocument()) {
            document.addPage(new PDPage());
            ByteArrayOutputStream os = new ByteArrayOutputStream();
            document.save(os);
            blank = os.toByteArray();
        }
        try (PDDocument document = Loader.loadPDF(attachXml(blank, xml, PdfStandardProfile.PDFA_3B))) {
            return com.bw.ardenner.Attachments.list(document).stream()
                    .filter(com.bw.ardenner.Attachments.Attachment::isInvoice).findFirst()
                    .orElseThrow(() -> new IOException("The invoice data was not attached."));
        }
    }

    /**
     * Like {@link #attachXml(byte[], byte[])}, but the result is validated.
     *
     * @throws NotConformException If the result is no valid ZUGFeRD/Factur-X document (e.g. the PDF is not PDF/A-3 conform).
     */
    public static byte[] attachXmlStrict(byte[] pdf, byte[] xml) throws IOException {
        return attachXmlStrict(pdf, xml, levelOf(pdf));
    }

    /**
     * Like {@link #attachXml(byte[], byte[], PdfStandardProfile)}, but the result is validated.
     *
     * @throws NotConformException If the result is no valid ZUGFeRD/Factur-X document.
     */
    public static byte[] attachXmlStrict(byte[] pdf, byte[] xml, PdfStandardProfile level) throws IOException {
        byte[] result = attachXml(pdf, xml, level);
        Validation v = validate(result, "result");
        if (!v.valid()) {
            // Warnings don't make a document invalid, so they only hide the real reason.
            String reason = v.findings().stream().filter(InvoiceFinding::error).map(InvoiceFinding::text)
                    .collect(Collectors.joining("\n"));
            throw new NotConformException(I18n.t("einvoice.notConform", reason));
        }
        return result;
    }

    /**
     * Attaches an invoice XML to the document, see {@link #attachXml}.
     *
     * @param document The document, it is closed by this call.
     * @param xml      The invoice.
     * @return The new document, the caller has to close it.
     */
    public static PDDocument attach(PDDocument document, byte[] xml) throws IOException {
        ByteArrayOutputStream os = new ByteArrayOutputStream(5 * 1024 * 1024);
        document.save(os);
        document.close();
        return Loader.loadPDF(attachXml(os.toByteArray(), xml));
    }

    /**
     * Checks if the metadata declares the invoice (Factur-X/ZUGFeRD extension schema).
     */
    public static boolean hasInvoiceMetadata(PDDocument document) throws IOException {
        PDMetadata metadata = document.getDocumentCatalog().getMetadata();
        if (metadata == null)
            return false;
        String xmp = new String(metadata.toByteArray(), StandardCharsets.UTF_8);
        return mentionsInvoiceSchema(xmp);
    }

    /**
     * Parts of the namespaces of the invoice metadata: Factur-X / ZUGFeRD 2.1+ ("urn:factur-x:pdfa:..."),
     * ZUGFeRD 2.0 ("urn:zugferd:pdfa:...") and ZUGFeRD 1.0 ("urn:ferd:pdfa:...").
     */
    private static final List<String> INVOICE_SCHEMA_MARKERS = List.of("factur-x", "zugferd", "urn:ferd:");

    /**
     * Checks if the text (a namespace or the complete XMP) refers to an invoice metadata schema.
     */
    private static boolean mentionsInvoiceSchema(String text) {
        return text != null && INVOICE_SCHEMA_MARKERS.stream().anyMatch(text::contains);
    }

    /**
     * Checks if the catalog lists associated files (/AF), required by PDF/A-3 for the invoice.
     */
    private static boolean hasAssociatedFiles(PDDocument document) {
        COSArray af = document.getDocumentCatalog().getCOSObject().getCOSArray(COSName.getPDFName("AF"));
        return af != null && af.size() > 0;
    }

    /**
     * Repairs a document that has an invoice XML, but no matching metadata.
     * This happens if a document without a ZUGFeRD metadata was merged with an invoice.
     *
     * @param document The document, it is closed by this call if a repair was needed.
     * @return The document to use further.
     */
    public static PDDocument repair(PDDocument document) throws IOException {
        if (hasInvoice(document) && !(hasInvoiceMetadata(document) && hasAssociatedFiles(document))) {
            Log.info("Invoice metadata or association is missing, recreating it.");
            byte[] xml = extractXml(document).orElseThrow();
            // The old attachment lacks the association to the document, don't let it conflict with the new one.
            removeXml(document);
            return attach(document, xml);
        }
        return document;
    }

    private static IZUGFeRDExporter loadExporter(byte[] pdf) throws IOException {
        try {
            // load() returns the exporter that fits to the PDF/A version, only that one can be used further.
            return new ZUGFeRDExporterFromPDFA().ignorePDFAErrors().load(pdf);
        } catch (IllegalArgumentException e) {
            // Not a PDF/A at all. Attach anyway, validation will report the missing conformance.
            return new ZUGFeRDExporterFromA3().ignorePDFAErrors().load(pdf);
        }
    }

    /**
     * Validates a PDF with its invoice (PDF/A-3 and EN 16931 rules), or the XML of an invoice.
     *
     * @param file The complete PDF or XML.
     * @param name Name for the report.
     */
    public static Validation validate(byte[] file, String name) {
        Validator validator = new Validator();
        String report = validator.validate(new ByteArrayInputStream(file), name);
        List<ValidationResultItem> items = new ArrayList<>(validator.items);
        items.removeIf(i -> i.getSeverity() == ESeverity.notice || isUnavoidable(i));
        Set<String> messages = new LinkedHashSet<>();
        for (ValidationResultItem item : items)
            messages.add(String.format("%s: %s%s", item.getSeverity(), cleanMessage(item.getMessage()),
                    item.getLocation() == null ? "" : " at " + readableLocation(item.getLocation())));
        // The PDF/A check is only part of the report: wasCompletelyValid() and the results don't cover it.
        Matcher failed = PDFA_FAILURE.matcher(report);
        while (failed.find())
            messages.add("PDF/A: " + failed.group(1));

        boolean valid = validator.wasCompletelyValid()
                && !report.contains("status=\"invalid\"")
                && !report.contains("isCompliant=false");
        List<InvoiceFinding> findings = messages.isEmpty() ? new ArrayList<>() : findings(items, report, file);
        if (!valid && findings.stream().noneMatch(InvoiceFinding::error))
            findings.add(0, new InvoiceFinding(true, I18n.t("einvoice.seeReport"), List.of(), null, 0, false));
        return new Validation(valid, findings, List.copyOf(messages), report);
    }

    private static List<InvoiceFinding> findings(List<ValidationResultItem> items, String report, byte[] file) {
        byte[] xml = file;
        if (file.length > 4 && file[0] == '%' && file[1] == 'P' && file[2] == 'D' && file[3] == 'F') {
            try (PDDocument document = Loader.loadPDF(file)) {
                xml = extractXml(document).orElse(null);
            } catch (IOException e) {
                // The findings say what is wrong with the PDF.
                xml = null;
            }
        }
        return CheckMessages.findings(items, report, xml);
    }

    /**
     * Checks for the warning about the empty delivery element (ApplicableHeaderTradeDelivery) of an invoice without a
     * delivery date (or address): the rule PEPPOL-EN16931-R008 allows no empty elements, but the schema demands this
     * one. The invoice would be invalid without it. Other empty elements are still reported.
     */
    private static boolean isUnavoidable(ValidationResultItem item) {
        return item.getSeverity() == ESeverity.warning && item.getMessage() != null && item.getLocation() != null
                && item.getMessage().contains("[PEPPOL-EN16931-R008]")
                && readableLocation(item.getLocation()).endsWith("/ApplicableHeaderTradeDelivery[1]");
    }

    private static final Pattern LOCATION_STEP = Pattern.compile("\\*:([A-Za-z]+)\\[namespace-uri\\(\\)='[^']*'\\]\\[(\\d+)\\]");

    /**
     * Collapses white space and removes the name of the used rule file.
     */
    static String cleanMessage(String message) {
        if (message == null)
            return "";
        String m = message.replaceAll("\\s+", " ").replace(" (still status warning)", "").trim();
        int idx = m.indexOf(" from /");
        return idx < 0 ? m : m.substring(0, idx).trim();
    }

    /**
     * Converts the verbose XPath of the validator to a short one like "SellerTradeParty[1]/ID[1]".
     */
    private static String readableLocation(String xpath) {
        Matcher m = LOCATION_STEP.matcher(xpath);
        StringBuilder sb = new StringBuilder();
        while (m.find())
            sb.append(sb.isEmpty() ? "" : "/").append(m.group(1)).append('[').append(m.group(2)).append(']');
        return sb.isEmpty() ? xpath : sb.toString();
    }

    private static final Pattern PDFA_FAILURE = Pattern.compile("status=failed, message=(.*?), location=");
}
