package com.bw.ardenner.invoice;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.bw.ardenner.invoice.CiiXml.children;
import static com.bw.ardenner.invoice.CiiXml.create;
import static com.bw.ardenner.invoice.CiiXml.ensure;
import static com.bw.ardenner.invoice.CiiXml.find;
import static com.bw.ardenner.invoice.CiiXml.insert;
import static com.bw.ardenner.invoice.CiiXml.text;

/**
 * Turns an invoice of another form into CII, the form this program works with: UBL 2 (Invoice and CreditNote, e.g. an
 * XRechnung in UBL) and ZUGFeRD 1. The file itself isn't changed.<br>
 * UBL and CII both have the values of EN 16931, only in other elements. These are taken over. A file can have more than
 * that, e.g. the sub lines of the XRechnung extension: these values are only in {@link #fields}, so they can be shown.
 */
final class CiiConverter {

    /**
     * A sub line of the XRechnung extension (BG-DEX-01), in {@link #fields}.
     */
    static final String SUB_LINE = "SubInvoiceLine";

    private static final String UBL_INVOICE = "urn:oasis:names:specification:ubl:schema:xsd:Invoice-2";
    private static final String UBL_CREDIT_NOTE = "urn:oasis:names:specification:ubl:schema:xsd:CreditNote-2";
    private static final String ZUGFERD_1 = "urn:ferd:CrossIndustryDocument:invoice:1p0";

    /**
     * A note with its subject code (BT-21), as UBL has it: "#AAI#Text".
     */
    private static final Pattern NOTE_WITH_CODE = Pattern.compile("#([A-Z]{3})#(.+)", Pattern.DOTALL);
    /**
     * When the VAT is due (BT-8): UBL uses the codes of UNTDID 2005, CII those of UNTDID 2475.
     */
    private static final Map<String, String> TAX_POINT_CODES = Map.of("3", "5", "35", "29", "432", "72");
    /**
     * The type codes of the documents an invoice refers to: a tender or lot (BT-17; in a UBL credit note the project,
     * BT-11), the invoiced object (BT-18, BT-128) and a supporting document (BG-24).
     */
    private static final String TENDER = "50";
    private static final String INVOICED_OBJECT = "130";
    private static final String SUPPORTING_DOCUMENT = "916";

    /**
     * Elements of UBL that a new invoice doesn't need: most are about the file, not about the invoice. The network of a
     * card is only there because UBL demands it, EN 16931 has no term for it.
     */
    private static final Set<String> NOT_NEEDED = Set.of("UBLExtensions", "UBLVersionID", "ProfileExecutionID",
            "UUID", "CopyIndicator", "LineCountNumeric", "Signature", "NetworkID");

    /**
     * The elements of ZUGFeRD 1 that have another name in CII, see also {@link #zugferd1Name}.
     */
    private static final Map<String, String> ZUGFERD_1_NAMES = Map.ofEntries(
            Map.entry("SpecifiedExchangedDocumentContext", "ExchangedDocumentContext"),
            Map.entry("HeaderExchangedDocument", "ExchangedDocument"),
            Map.entry("SpecifiedSupplyChainTradeTransaction", "SupplyChainTradeTransaction"),
            Map.entry("ApplicableSupplyChainTradeAgreement", "ApplicableHeaderTradeAgreement"),
            Map.entry("ApplicableSupplyChainTradeDelivery", "ApplicableHeaderTradeDelivery"),
            Map.entry("ApplicableSupplyChainTradeSettlement", "ApplicableHeaderTradeSettlement"),
            Map.entry("SpecifiedSupplyChainTradeAgreement", "SpecifiedLineTradeAgreement"),
            Map.entry("SpecifiedSupplyChainTradeDelivery", "SpecifiedLineTradeDelivery"),
            Map.entry("SpecifiedSupplyChainTradeSettlement", "SpecifiedLineTradeSettlement"),
            Map.entry("CustomerOrderReferencedDocument", "UltimateCustomerOrderReferencedDocument"),
            Map.entry("SpecifiedTradeAccountingAccount", "ReceivableSpecifiedTradeAccountingAccount"),
            Map.entry("ApplicablePercent", "RateApplicablePercent"));
    /**
     * The elements of ZUGFeRD 1 that CII doesn't have, with their parent.
     */
    private static final Set<String> ZUGFERD_1_ONLY = Set.of(
            "SpecifiedExchangedDocumentContext/TestIndicator",
            "HeaderExchangedDocument/Name",
            "SpecifiedLogisticsTransportMovement/ID",
            "SpecifiedTradeSettlementPaymentMeans/ID",
            "PayerPartyDebtorFinancialAccount/ProprietaryID",
            "PayerSpecifiedDebtorFinancialInstitution/GermanBankleitzahlID",
            "PayerSpecifiedDebtorFinancialInstitution/Name",
            "PayeeSpecifiedCreditorFinancialInstitution/GermanBankleitzahlID",
            "PayeeSpecifiedCreditorFinancialInstitution/Name",
            "ApplicableSupplyChainTradeSettlement/SpecifiedTradeSettlementMonetarySummation/TotalAllowanceChargeAmount");
    private static final Map<String, String> ZUGFERD_1_PROFILES = Map.of(
            ZUGFERD_1 + ":basic", InvoiceData.PROFILE_BASIC,
            ZUGFERD_1 + ":comfort", InvoiceData.PROFILE_EN16931,
            ZUGFERD_1 + ":extended", InvoiceData.PROFILE_EXTENDED);

    /**
     * The invoice as CII.
     */
    final Document cii = CiiXml.newDocument();
    /**
     * All values of the file, see {@link InvoiceData#fileFields()}.
     */
    final List<InvoiceData.XmlField> fields;
    /**
     * The elements of a UBL file that CII has no place for, e.g. "PrepaidPayment": a new invoice doesn't have them.
     */
    final Set<String> lost = new LinkedHashSet<>();

    /**
     * What the file has instead, by the elements of the CII that got another value, e.g. a code of another list.
     */
    private final Map<Element, String> values = new IdentityHashMap<>();
    /**
     * The attributes in the file that CII has no place for, by the elements of the CII.
     */
    private final Map<Element, Map<String, String>> attributes = new IdentityHashMap<>();
    /**
     * Elements of the CII that aren't in the file: CII needs them, e.g. the type of a supporting document.
     */
    private final Set<Element> added = Collections.newSetFromMap(new IdentityHashMap<>());
    /**
     * The elements of the file that were taken over, and those they are in.
     */
    private final Set<Element> used = Collections.newSetFromMap(new IdentityHashMap<>());
    /**
     * The groups of the file, e.g. a party, with their element in the CII.
     */
    private final Map<Element, Element> groups = new IdentityHashMap<>();
    /**
     * The values of the file with their element in the CII.
     */
    private final Map<Element, Element> targets = new IdentityHashMap<>();
    /**
     * The empty elements of the file that weren't taken over, with their paths in the CII.
     */
    private final Map<Element, String> empty = new IdentityHashMap<>();

    /**
     * @return Null if the document is no invoice in one of these forms, e.g. because it is CII already.
     */
    static CiiConverter convert(Document document) {
        Element root = document.getDocumentElement();
        String form = root.getNamespaceURI() + " " + root.getLocalName();
        return form.equals(UBL_INVOICE + " Invoice") || form.equals(UBL_CREDIT_NOTE + " CreditNote")
                || form.equals(ZUGFERD_1 + " CrossIndustryDocument") ? new CiiConverter(root) : null;
    }

    private CiiConverter(Element root) {
        Element trade = find(cii.getDocumentElement(), "SupplyChainTradeTransaction");
        switch (root.getLocalName()) {
            case "Invoice" -> ubl(root, "InvoiceTypeCode", "InvoiceLine", "InvoicedQuantity");
            case "CreditNote" -> ubl(root, "CreditNoteTypeCode", "CreditNoteLine", "CreditedQuantity");
            default -> zugferd1(root, cii.getDocumentElement());
        }
        fields = InvoiceData.fields(cii);
        // What only the CII has, also empty parts.
        fields.removeIf(f -> added.contains(f.element) || f.value().isBlank());
        for (InvoiceData.XmlField f : fields)
            f.setFileValue(values.get(f.element), attributes.getOrDefault(f.element, Map.of()));
        collectRest(root, !root.getLocalName().equals("CrossIndustryDocument"));
        // The sub lines were there to be shown.
        for (Element line : children(trade, "IncludedSupplyChainTradeLineItem"))
            for (Element sub : children(line, SUB_LINE)) {
                line.removeChild(sub);
                lost.add(SUB_LINE);
            }
    }

    /**
     * @param e An element of the file.
     * @return Its element in the CII, null if CII has no place for it.
     */
    Element inCii(Element e) {
        return targets.containsKey(e) ? targets.get(e) : groups.get(e);
    }

    /**
     * @param e An empty element of the file.
     * @return Its path in the CII, see {@link BusinessTerms#of}. Null if CII has no place for it.
     */
    String pathOfEmpty(Element e) {
        return empty.get(e);
    }

    // ---------------------------------------------------------------- UBL

    private void ubl(Element ubl, String typeCode, String line, String quantity) {
        Element root = cii.getDocumentElement();
        groups.put(ubl, root);
        Element context = find(root, "ExchangedDocumentContext");
        copy(ubl, "ProfileID", context, "BusinessProcessSpecifiedDocumentContextParameter/ID");
        copy(ubl, "CustomizationID", context, "GuidelineSpecifiedDocumentContextParameter/ID");

        Element document = find(root, "ExchangedDocument");
        copy(ubl, "ID", document, "ID");
        // The type of a credit note may be missing, its name says it all.
        if (copy(ubl, typeCode, document, "TypeCode") == null && typeCode.equals("CreditNoteTypeCode"))
            add(document, "TypeCode", InvoiceData.TYPE_CREDIT_NOTE);
        date(ubl, "IssueDate", document, "IssueDateTime/DateTimeString");
        for (Element note : children(ubl, "Note"))
            note(note, document);

        Element trade = find(root, "SupplyChainTradeTransaction");
        for (Element l : children(ubl, line))
            line(l, quantity, insert(trade, create(cii, "IncludedSupplyChainTradeLineItem")));
        Element settlement = find(trade, "ApplicableHeaderTradeSettlement");
        agreement(ubl, find(trade, "ApplicableHeaderTradeAgreement"), settlement);
        delivery(ubl, find(trade, "ApplicableHeaderTradeDelivery"));
        settlement(ubl, settlement);
    }

    private void note(Element note, Element document) {
        String text = text(note);
        if (text == null)
            return;
        Element e = insert(document, create(cii, "IncludedNote"));
        Matcher m = NOTE_WITH_CODE.matcher(text);
        if (!m.matches()) {
            copy(note, e, "Content");
            return;
        }
        ensure(e, "Content").setTextContent(m.group(2).trim());
        ensure(e, "SubjectCode").setTextContent(m.group(1));
        use(note);
    }

    private void agreement(Element ubl, Element agreement, Element settlement) {
        copy(ubl, "BuyerReference", agreement, "BuyerReference");
        Element from = find(ubl, "AccountingSupplierParty", "Party");
        Element seller = ensure(agreement, "SellerTradeParty");
        party(from, seller, settlement);
        copy(from, "PartyLegalEntity/CompanyLegalForm", seller, "Description");
        taxRegistrations(from, seller, true);
        from = find(ubl, "AccountingCustomerParty", "Party");
        Element buyer = ensure(agreement, "BuyerTradeParty");
        party(from, buyer, settlement);
        taxRegistrations(from, buyer, false);
        from = find(ubl, "TaxRepresentativeParty");
        if (from != null) {
            Element representative = ensure(agreement, "SellerTaxRepresentativeTradeParty");
            groups.put(from, representative);
            copy(from, "PartyName/Name", representative, "Name");
            address(find(from, "PostalAddress"), representative);
            taxRegistrations(from, representative, false);
        }

        copy(ubl, "OrderReference/SalesOrderID", agreement, "SellerOrderReferencedDocument/IssuerAssignedID");
        copy(ubl, "OrderReference/ID", agreement, "BuyerOrderReferencedDocument/IssuerAssignedID");
        copy(ubl, "ContractDocumentReference/ID", agreement, "ContractReferencedDocument/IssuerAssignedID");
        for (Element tender : children(ubl, "OriginatorDocumentReference"))
            document(tender, TENDER, agreement);
        project(find(ubl, "ProjectReference", "ID"), agreement);
        for (Element d : children(ubl, "AdditionalDocumentReference")) {
            // A credit note has no element of its own for the project.
            if (ubl.getLocalName().equals("CreditNote") && TENDER.equals(text(d, "DocumentTypeCode"))
                    && find(agreement, "SpecifiedProcuringProject") == null) {
                project(find(d, "ID"), agreement);
                use(find(d, "DocumentTypeCode"));
            } else {
                document(d, SUPPORTING_DOCUMENT, agreement);
            }
        }
    }

    private void project(Element id, Element agreement) {
        if (copy(id, agreement, "SpecifiedProcuringProject/ID") != null)
            add(agreement, "SpecifiedProcuringProject/Name", "Project reference");
    }

    /**
     * A document the invoice or an item refers to.
     *
     * @param type The type code, if the document has none.
     */
    private void document(Element from, String type, Element to) {
        Element d = insert(to, create(cii, "AdditionalReferencedDocument"));
        groups.put(from, d);
        Element id = copy(from, "ID", d, "IssuerAssignedID");
        copy(from, "Attachment/ExternalReference/URI", d, "URIID");
        Element typeCode = copy(from, "DocumentTypeCode", d, "TypeCode");
        if (typeCode == null)
            add(d, "TypeCode", type);
        copy(from, "DocumentDescription", d, "Name");
        takeAttributes(copy(from, "Attachment/EmbeddedDocumentBinaryObject", d, "AttachmentBinaryObject"), "mimeCode",
                "filename");
        // What kind of number the invoiced object has, e.g. that of a meter.
        String scheme = id == null ? null : attributes.get(id).get("schemeID");
        if (scheme != null && INVOICED_OBJECT.equals(text(d, "TypeCode")))
            add(d, "ReferenceTypeCode", scheme);
    }

    /**
     * What seller and buyer have in common.
     */
    private void party(Element from, Element to, Element settlement) {
        if (from == null)
            return;
        groups.put(from, to);
        identifiers(from, to, settlement);
        // The legal name. Without one the trading name is all there is.
        if (copy(from, "PartyLegalEntity/RegistrationName", to, "Name") == null)
            copy(from, "PartyName/Name", to, "Name");
        else
            copy(from, "PartyName/Name", to, "SpecifiedLegalOrganization/TradingBusinessName");
        takeAttributes(copy(from, "PartyLegalEntity/CompanyID", to, "SpecifiedLegalOrganization/ID"), "schemeID");
        Element contact = find(from, "Contact");
        copy(contact, "Name", to, "DefinedTradeContact/PersonName");
        copy(contact, "Telephone", to, "DefinedTradeContact/TelephoneUniversalCommunication/CompleteNumber");
        copy(contact, "ElectronicMail", to, "DefinedTradeContact/EmailURIUniversalCommunication/URIID");
        group(contact, find(to, "DefinedTradeContact"));
        address(find(from, "PostalAddress"), to);
        takeAttributes(copy(from, "EndpointID", to, "URIUniversalCommunication/URIID"), "schemeID");
    }

    private void identifiers(Element from, Element to, Element settlement) {
        for (Element i : children(from, "PartyIdentification")) {
            Element id = find(i, "ID");
            // The identifier of the creditor for a direct debit (BT-90).
            if (id != null && id.getAttribute("schemeID").equals("SEPA")
                    && find(settlement, "CreditorReferenceID") == null)
                copy(id, settlement, "CreditorReferenceID");
            else
                identifier(id, to);
        }
    }

    /**
     * An identifier: with a scheme it is a global one.
     */
    private void identifier(Element id, Element to) {
        boolean global = id != null && !id.getAttribute("schemeID").isBlank();
        takeAttributes(copy(id, to, global ? "GlobalID" : "ID"), "schemeID");
    }

    /**
     * @param taxNumber True if the party can have a tax number too, not only a VAT identifier.
     */
    private void taxRegistrations(Element from, Element to, boolean taxNumber) {
        for (Element t : from == null ? List.<Element>of() : children(from, "PartyTaxScheme")) {
            Element scheme = find(t, "TaxScheme", "ID");
            boolean vat = "VAT".equalsIgnoreCase(text(scheme));
            Element id = find(t, "CompanyID");
            if (text(id) == null || !vat && !taxNumber)
                continue;
            Element e = copy(id, insert(to, create(cii, "SpecifiedTaxRegistration")), "ID");
            e.setAttribute("schemeID", vat ? "VA" : "FC");
            // Another name says what the number is.
            if (!vat && text(scheme) != null && !"FC".equals(text(scheme)))
                attributes.get(e).put("TaxScheme", text(scheme));
            use(scheme);
        }
    }

    private void address(Element from, Element party) {
        copy(from, "PostalZone", party, "PostalTradeAddress/PostcodeCode");
        copy(from, "StreetName", party, "PostalTradeAddress/LineOne");
        copy(from, "AdditionalStreetName", party, "PostalTradeAddress/LineTwo");
        copy(from, "AddressLine/Line", party, "PostalTradeAddress/LineThree");
        copy(from, "CityName", party, "PostalTradeAddress/CityName");
        copy(from, "Country/IdentificationCode", party, "PostalTradeAddress/CountryID");
        copy(from, "CountrySubentity", party, "PostalTradeAddress/CountrySubDivisionName");
        group(from, find(party, "PostalTradeAddress"));
    }

    private void delivery(Element ubl, Element delivery) {
        Element from = find(ubl, "Delivery");
        if (from != null) {
            Element to = create(cii, "ShipToTradeParty");
            identifier(find(from, "DeliveryLocation", "ID"), to);
            copy(from, "DeliveryParty/PartyName/Name", to, "Name");
            address(find(from, "DeliveryLocation", "Address"), to);
            if (!children(to).isEmpty())
                insert(delivery, to);
            date(from, "ActualDeliveryDate", delivery,
                    "ActualDeliverySupplyChainEvent/OccurrenceDateTime/DateTimeString");
        }
        copy(ubl, "DespatchDocumentReference/ID", delivery, "DespatchAdviceReferencedDocument/IssuerAssignedID");
        copy(ubl, "ReceiptDocumentReference/ID", delivery, "ReceivingAdviceReferencedDocument/IssuerAssignedID");
    }

    private void settlement(Element ubl, Element settlement) {
        copy(ubl, "TaxCurrencyCode", settlement, "TaxCurrencyCode");
        copy(ubl, "DocumentCurrencyCode", settlement, "InvoiceCurrencyCode");
        Element payee = find(ubl, "PayeeParty");
        if (payee != null) {
            Element to = create(cii, "PayeeTradeParty");
            identifiers(payee, to, settlement);
            copy(payee, "PartyName/Name", to, "Name");
            takeAttributes(copy(payee, "PartyLegalEntity/CompanyID", to, "SpecifiedLegalOrganization/ID"), "schemeID");
            // It may only have the identifier for the direct debit.
            if (!children(to).isEmpty())
                group(payee, insert(settlement, to));
        }

        Element terms = create(cii, "SpecifiedTradePaymentTerms");
        copy(ubl, "PaymentTerms/Note", terms, "Description");
        date(ubl, "DueDate", terms, "DueDateDateTime/DateTimeString");
        for (Element means : children(ubl, "PaymentMeans"))
            paymentMeans(means, settlement, terms);
        if (!children(terms).isEmpty())
            insert(settlement, terms);

        taxes(ubl, settlement);
        period(find(ubl, "InvoicePeriod"), settlement);
        for (Element a : children(ubl, "AllowanceCharge")) {
            Element to = allowance(a, settlement);
            if (find(a, "TaxCategory") != null)
                category(find(a, "TaxCategory"), ensure(to, "CategoryTradeTax"));
        }

        Element total = find(ubl, "LegalMonetaryTotal");
        Element sums = ensure(settlement, "SpecifiedTradeSettlementHeaderMonetarySummation");
        group(total, sums);
        copy(total, "LineExtensionAmount", sums, "LineTotalAmount");
        copy(total, "ChargeTotalAmount", sums, "ChargeTotalAmount");
        copy(total, "AllowanceTotalAmount", sums, "AllowanceTotalAmount");
        copy(total, "TaxExclusiveAmount", sums, "TaxBasisTotalAmount");
        for (Element t : children(ubl, "TaxTotal"))
            takeAttributes(copy(t, "TaxAmount", sums, "TaxTotalAmount"), "currencyID");
        copy(total, "PayableRoundingAmount", sums, "RoundingAmount");
        copy(total, "TaxInclusiveAmount", sums, "GrandTotalAmount");
        copy(total, "PrepaidAmount", sums, "TotalPrepaidAmount");
        copy(total, "PayableAmount", sums, "DuePayableAmount");

        for (Element b : children(ubl, "BillingReference")) {
            Element preceding = find(b, "InvoiceDocumentReference");
            if (text(preceding, "ID") == null)
                continue;
            Element to = insert(settlement, create(cii, "InvoiceReferencedDocument"));
            groups.put(preceding, to);
            copy(preceding, "ID", to, "IssuerAssignedID");
            date(preceding, "IssueDate", to, "FormattedIssueDateTime/DateTimeString");
        }
        copy(ubl, "AccountingCost", settlement, "ReceivableSpecifiedTradeAccountingAccount/ID");
    }

    private void paymentMeans(Element from, Element settlement, Element terms) {
        Element to = insert(settlement, create(cii, "SpecifiedTradeSettlementPaymentMeans"));
        groups.put(from, to);
        Element code = copy(from, "PaymentMeansCode", to, "TypeCode");
        String name = code == null ? null : attributes.get(code).remove("name");
        if (name != null)
            ensure(to, "Information").setTextContent(name);
        copy(from, "CardAccount/PrimaryAccountNumberID", to, "ApplicableTradeSettlementFinancialCard/ID");
        copy(from, "CardAccount/HolderName", to, "ApplicableTradeSettlementFinancialCard/CardholderName");
        copy(from, "PaymentMandate/PayerFinancialAccount/ID", to, "PayerPartyDebtorFinancialAccount/IBANID");
        Element account = find(from, "PayeeFinancialAccount");
        String number = text(account, "ID");
        boolean iban = number != null && number.replace(" ", "").matches("(?i)[A-Z]{2}\\d{2}[A-Z0-9]{11,30}");
        copy(account, "ID", to, "PayeePartyCreditorFinancialAccount/" + (iban ? "IBANID" : "ProprietaryID"));
        copy(account, "Name", to, "PayeePartyCreditorFinancialAccount/AccountName");
        copy(account, "FinancialInstitutionBranch/ID", to, "PayeeSpecifiedCreditorFinancialInstitution/BICID");

        // What CII has only once, not for each way to pay.
        once(find(from, "PaymentID"), settlement, "PaymentReference");
        once(find(from, "PaymentMandate", "ID"), terms, "DirectDebitMandateID");
        // A credit note has its due date here.
        if (find(terms, "DueDateDateTime") == null)
            date(from, "PaymentDueDate", terms, "DueDateDateTime/DateTimeString");
    }

    private void taxes(Element ubl, Element settlement) {
        String currency = text(ubl, "DocumentCurrencyCode");
        for (Element total : children(ubl, "TaxTotal")) {
            Element amount = find(total, "TaxAmount");
            // The second total is in the currency of the tax office (BT-111). EN 16931 has no breakdown for it.
            if (amount != null && currency != null && !amount.getAttribute("currencyID").isBlank()
                    && !currency.equals(amount.getAttribute("currencyID").trim()))
                continue;
            for (Element t : children(total, "TaxSubtotal")) {
                Element tax = insert(settlement, create(cii, "ApplicableTradeTax"));
                groups.put(t, tax);
                copy(t, "TaxAmount", tax, "CalculatedAmount");
                copy(t, "TaxableAmount", tax, "BasisAmount");
                category(find(t, "TaxCategory"), tax);
            }
        }
        // CII has them in the breakdown.
        Element first = find(settlement, "ApplicableTradeTax");
        if (first == null)
            return;
        date(ubl, "TaxPointDate", first, "TaxPointDate/DateString");
        Element code = copy(ubl, "InvoicePeriod/DescriptionCode", first, "DueDateTypeCode");
        if (code != null && TAX_POINT_CODES.containsKey(text(code)))
            replace(code, TAX_POINT_CODES.get(text(code)));
    }

    private void category(Element from, Element tax) {
        copy(from, "TaxScheme/ID", tax, "TypeCode");
        copy(from, "TaxExemptionReason", tax, "ExemptionReason");
        copy(from, "ID", tax, "CategoryCode");
        copy(from, "TaxExemptionReasonCode", tax, "ExemptionReasonCode");
        copy(from, "Percent", tax, "RateApplicablePercent");
    }

    private void period(Element from, Element to) {
        date(from, "StartDate", to, "BillingSpecifiedPeriod/StartDateTime/DateTimeString");
        date(from, "EndDate", to, "BillingSpecifiedPeriod/EndDateTime/DateTimeString");
        group(from, find(to, "BillingSpecifiedPeriod"));
    }

    private Element allowance(Element from, Element to) {
        Element a = insert(to, create(cii, "SpecifiedTradeAllowanceCharge"));
        groups.put(from, a);
        indicator(from, a);
        copy(from, "MultiplierFactorNumeric", a, "CalculationPercent");
        copy(from, "BaseAmount", a, "BasisAmount");
        copy(from, "Amount", a, "ActualAmount");
        copy(from, "AllowanceChargeReasonCode", a, "ReasonCode");
        copy(from, "AllowanceChargeReason", a, "Reason");
        return a;
    }

    private void indicator(Element from, Element to) {
        Element e = copy(from, "ChargeIndicator", to, "ChargeIndicator/Indicator");
        // XML also allows 1 and 0.
        String value = text(e);
        if ("1".equals(value) || "0".equals(value))
            replace(e, String.valueOf("1".equals(value)));
    }

    private void line(Element from, String quantity, Element to) {
        groups.put(from, to);
        copy(from, "ID", to, "AssociatedDocumentLineDocument/LineID");
        copy(from, "Note", to, "AssociatedDocumentLineDocument/IncludedNote/Content");

        Element item = find(from, "Item");
        Element product = ensure(to, "SpecifiedTradeProduct");
        group(item, product);
        takeAttributes(copy(item, "StandardItemIdentification/ID", product, "GlobalID"), "schemeID");
        copy(item, "SellersItemIdentification/ID", product, "SellerAssignedID");
        copy(item, "BuyersItemIdentification/ID", product, "BuyerAssignedID");
        copy(item, "Name", product, "Name");
        copy(item, "Description", product, "Description");
        for (Element p : children(item, "AdditionalItemProperty")) {
            Element property = insert(product, create(cii, "ApplicableProductCharacteristic"));
            groups.put(p, property);
            copy(p, "Name", property, "Description");
            copy(p, "Value", property, "Value");
        }
        for (Element c : children(item, "CommodityClassification"))
            if (text(c, "ItemClassificationCode") != null)
                takeAttributes(copy(c, "ItemClassificationCode",
                        insert(product, create(cii, "DesignatedProductClassification")), "ClassCode"), "listID", "listVersionID");
        copy(item, "OriginCountry/IdentificationCode", product, "OriginTradeCountry/ID");

        Element agreement = ensure(to, "SpecifiedLineTradeAgreement");
        copy(from, "OrderLineReference/LineID", agreement, "BuyerOrderReferencedDocument/LineID");
        Element price = find(from, "Price");
        group(price, agreement);
        // The price before the discount (BT-148) and the discount (BT-147).
        Element discount = find(price, "AllowanceCharge");
        if (text(discount, "BaseAmount") != null) {
            Element gross = ensure(agreement, "GrossPriceProductTradePrice");
            copy(discount, "BaseAmount", gross, "ChargeAmount");
            if (text(discount, "Amount") != null) {
                Element applied = ensure(gross, "AppliedTradeAllowanceCharge");
                indicator(discount, applied);
                copy(discount, "Amount", applied, "ActualAmount");
            }
        }
        copy(price, "PriceAmount", agreement, "NetPriceProductTradePrice/ChargeAmount");
        takeAttributes(copy(price, "BaseQuantity", agreement, "NetPriceProductTradePrice/BasisQuantity"), "unitCode");
        takeAttributes(copy(from, quantity, to, "SpecifiedLineTradeDelivery/BilledQuantity"), "unitCode");

        Element settlement = ensure(to, "SpecifiedLineTradeSettlement");
        category(find(item, "ClassifiedTaxCategory"), ensure(settlement, "ApplicableTradeTax"));
        period(find(from, "InvoicePeriod"), settlement);
        for (Element a : children(from, "AllowanceCharge"))
            allowance(a, settlement);
        copy(from, "LineExtensionAmount", settlement, "SpecifiedTradeSettlementLineMonetarySummation/LineTotalAmount");
        for (Element d : children(from, "DocumentReference"))
            document(d, INVOICED_OBJECT, settlement);
        copy(from, "AccountingCost", settlement, "ReceivableSpecifiedTradeAccountingAccount/ID");
        for (Element sub : children(from, quantity.equals("CreditedQuantity") ? "SubCreditNoteLine" : "SubInvoiceLine"))
            line(sub, quantity, insert(to, create(cii, SUB_LINE)));
    }

    // ---------------------------------------------------------------- ZUGFeRD 1

    /**
     * ZUGFeRD 1 is CII too, an earlier version: nearly the same elements, in another order and some with other names.
     */
    private void zugferd1(Element from, Element to) {
        groups.put(from, to);
        for (Element child : children(from)) {
            if (isZugferd1Only(child))
                continue;
            String name = zugferd1Name(child);
            // The value of these dates is in the element itself.
            if (name.equals("IssueDateTime") && children(child).isEmpty()) {
                date(child, to, "FormattedIssueDateTime/DateTimeString");
                continue;
            }
            if (children(child).isEmpty()) {
                Element e = copy(child, to, name);
                if (e == null)
                    continue;
                takeAttributes(e, "schemeID", "unitCode", "format", "listID");
                if (name.equals("TaxTotalAmount"))
                    takeAttributes(e, "currencyID");
                if (from.getLocalName().equals("GuidelineSpecifiedDocumentContextParameter")
                        && ZUGFERD_1_PROFILES.containsKey(text(e)))
                    replace(e, ZUGFERD_1_PROFILES.get(text(e)));
                continue;
            }
            // The parts every invoice has are there already.
            if (InvoiceData.STRUCTURE.contains(name)) {
                zugferd1(child, ensure(to, name));
                continue;
            }
            Element e = insert(to, create(cii, name));
            zugferd1(child, e);
            if (children(e).isEmpty()) {
                to.removeChild(e);
                groups.remove(child);
            }
        }
    }

    private static boolean isZugferd1Only(Element e) {
        String parent = e.getParentNode().getLocalName();
        String path = parent + "/" + e.getLocalName();
        return ZUGFERD_1_ONLY.contains(path)
                || ZUGFERD_1_ONLY.contains(e.getParentNode().getParentNode().getLocalName() + "/" + path);
    }

    private static String zugferd1Name(Element e) {
        String name = e.getLocalName();
        String parent = e.getParentNode().getLocalName();
        if (name.equals("SpecifiedTradeSettlementMonetarySummation"))
            return parent.equals("ApplicableSupplyChainTradeSettlement")
                    ? "SpecifiedTradeSettlementHeaderMonetarySummation" : "SpecifiedTradeSettlementLineMonetarySummation";
        if (name.equals("ID") && parent.endsWith("ReferencedDocument"))
            return "IssuerAssignedID";
        if (name.equals("TypeCode") && parent.equals("ContractReferencedDocument"))
            return "ReferenceTypeCode";
        return ZUGFERD_1_NAMES.getOrDefault(name, name);
    }

    // ---------------------------------------------------------------- values

    /**
     * Takes a value over.
     *
     * @param path   Where it is below the element of the file, e.g. "PartyName/Name".
     * @param toPath Where it belongs below the element of the CII.
     * @return The element of the CII, null if the file doesn't have the value.
     */
    private Element copy(Element from, String path, Element to, String toPath) {
        return copy(find(from, path.split("/")), to, toPath);
    }

    private Element copy(Element value, Element to, String toPath) {
        if (value != null && text(value) == null) {
            StringBuilder path = new StringBuilder(toPath);
            for (Node n = to; n instanceof Element e && e != cii.getDocumentElement(); n = n.getParentNode())
                path.insert(0, e.getLocalName() + "/");
            empty.put(value, path.toString());
        }
        if (text(value) == null)
            return null;
        Element e = newElement(to, toPath);
        // As it is: the line break at the end of a cash discount line of an XRechnung belongs to it (BR-DE-18).
        e.setTextContent(value.getTextContent());
        targets.put(value, e);
        use(value);
        attributes.put(e, CiiXml.attributes(value));
        return e;
    }

    /**
     * Takes a value over that CII has only once. The same value again needs no second place.
     */
    private void once(Element value, Element to, String name) {
        String there = text(to, name);
        if (there == null)
            copy(value, to, name);
        else if (there.equals(text(value)))
            use(value);
    }

    private void date(Element from, String path, Element to, String toPath) {
        date(find(from, path.split("/")), to, toPath);
    }

    /**
     * Takes a date over, in the format of CII. One that can't be read stays as it is.
     */
    private void date(Element value, Element to, String toPath) {
        Element e = copy(value, to, toPath);
        if (e == null)
            return;
        LocalDate date = InvoiceData.parseDate(text(e), null);
        if (date == null)
            return;
        e.setTextContent(date.format(DateTimeFormatter.BASIC_ISO_DATE));
        e.setAttribute("format", "102");
    }

    /**
     * Another value for the CII than in the file.
     */
    private void replace(Element e, String value) {
        values.put(e, e.getTextContent());
        e.setTextContent(value);
    }

    /**
     * Adds a value that isn't in the file.
     */
    private void add(Element to, String toPath, String value) {
        Element e = newElement(to, toPath);
        e.setTextContent(value);
        added.add(e);
    }

    /**
     * Makes a new element at the end of the path, and those before it if they are missing.
     */
    private Element newElement(Element to, String path) {
        int end = path.lastIndexOf('/');
        Element parent = end < 0 ? to : ensure(to, path.substring(0, end).split("/"));
        Element e = insert(parent, create(cii, path.substring(end + 1)));
        // Only here the date is of another type.
        return parent.getLocalName().equals("FormattedIssueDateTime")
                ? (Element) cii.renameNode(e, CiiXml.QDT, "qdt:" + e.getLocalName()) : e;
    }

    /**
     * Takes attributes of the value over that CII has too.
     *
     * @param e The element of the CII, null if the file doesn't have the value.
     */
    private void takeAttributes(Element e, String... names) {
        if (e == null)
            return;
        for (String name : names) {
            String value = attributes.get(e).remove(name);
            if (value != null && !value.isBlank())
                e.setAttribute(name, value.trim());
        }
    }

    /**
     * Notes that a value of the file was taken over, null if there is none.
     */
    private void use(Element value) {
        for (Node n = value; n instanceof Element e && used.add(e); )
            n = n.getParentNode();
    }

    private void group(Element from, Element to) {
        if (from != null && to != null)
            groups.put(from, to);
    }

    // ---------------------------------------------------------------- what is left

    /**
     * Adds the values that weren't taken over to {@link #fields}, and their names to {@link #lost}.
     */
    private void collectRest(Element e, boolean ubl) {
        List<Element> children = children(e);
        for (Element c : children)
            collectRest(c, ubl);
        if (!children.isEmpty() || used.contains(e) || text(e) == null && CiiXml.attributes(e).isEmpty())
            return;
        fields.add(new InvoiceData.XmlField(e, restPath(e)));
        // The largest part that is missing as a whole.
        Element part = e;
        while (part.getParentNode() instanceof Element p && !used.contains(p))
            part = p;
        if (ubl && !NOT_NEEDED.contains(part.getLocalName()))
            lost.add(part.getLocalName());
    }

    /**
     * The path of a value that has no place in CII: the group it belongs to as in {@link InvoiceData.XmlField#path()},
     * followed by the names of the file.
     */
    private String restPath(Element e) {
        StringBuilder path = new StringBuilder(CiiXml.step(e));
        Node parent = e.getParentNode();
        while (parent instanceof Element p && !groups.containsKey(p)) {
            path.insert(0, CiiXml.step(p) + "/");
            parent = parent.getParentNode();
        }
        for (Node g = groups.get(parent); g instanceof Element group && group != cii.getDocumentElement();
             g = g.getParentNode())
            path.insert(0, CiiXml.step(group) + "/");
        return path.toString();
    }
}
