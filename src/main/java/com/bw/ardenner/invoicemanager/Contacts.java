package com.bw.ardenner.invoicemanager;

import com.bw.ardenner.invoice.InvoiceEntry;
import com.bw.ardenner.invoice.InvoiceFiles;
import com.bw.ardenner.invoice.Party;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Operations on address books (lists of parties, see {@link com.bw.ardenner.invoice.InvoiceData#loadParties}) that
 * don't need a user interface.
 */
public final class Contacts {

    private Contacts() {
    }

    /**
     * Copies parties from another business into the address book of a business. An entry with the same name and label
     * is updated, the others are added. Nothing is copied automatically, the user chooses.<br>
     * Customer numbers are those of the business: an updated entry keeps its number, an added one gets none (it gets the
     * next one of the business).
     *
     * @param selected The parties to copy.
     * @param target   The address book, changed.
     * @return The number of added entries.
     */
    public static int copy(List<Party> selected, List<Party> target) {
        int added = 0;
        for (Party p : selected) {
            Party existing = null;
            for (Party t : target)
                if (t.sameIdentity(p)) {
                    existing = t;
                    break;
                }
            if (existing != null) {
                String customerId = existing.customerId;
                existing.copyFrom(p);
                existing.customerId = customerId;
            } else {
                Party c = p.copy();
                c.customerId = null;
                target.add(c);
                ++added;
            }
        }
        return added;
    }

    /**
     * Takes contacts into the address book, e.g. read from vCards or the seller and buyer of an invoice. A contact with
     * the same name and label is updated, but only with the values the read one has: a card of another program must not
     * clear the VAT ID or the payment terms. The customer number stays the one of the business. A new contact is added
     * without customer number (it gets the next one of the business) and is offered as buyer.
     *
     * @return The number of added contacts.
     */
    public static int merge(List<Party> read, List<Party> contacts) {
        int added = 0;
        for (Party p : read) {
            Party existing = null;
            for (Party c : contacts)
                if (c.sameIdentity(p)) {
                    existing = c;
                    break;
                }
            if (existing == null) {
                existing = new Party();
                existing.asSeller = false;
                existing.asBuyer = true;
                contacts.add(existing);
                ++added;
            }
            String customerId = existing.customerId;
            fill(existing, p);
            existing.customerId = customerId;
        }
        return added;
    }

    /**
     * Copies the values the read contact has (not null) into the contact.
     */
    private static void fill(Party to, Party from) {
        to.name = keep(to.name, from.name);
        to.label = keep(to.label, from.label);
        to.firstName = keep(to.firstName, from.firstName);
        to.lastName = keep(to.lastName, from.lastName);
        to.title = keep(to.title, from.title);
        if (from.formOfAddress != null)
            to.formOfAddress = from.formOfAddress;
        to.greeting = keep(to.greeting, from.greeting);
        to.language = keep(to.language, from.language);
        to.street = keep(to.street, from.street);
        to.zip = keep(to.zip, from.zip);
        to.city = keep(to.city, from.city);
        to.state = keep(to.state, from.state);
        to.country = keep(to.country, from.country);
        to.vatId = keep(to.vatId, from.vatId);
        to.taxId = keep(to.taxId, from.taxId);
        to.email = keep(to.email, from.email);
        to.phone = keep(to.phone, from.phone);
        to.iban = keep(to.iban, from.iban);
        to.bic = keep(to.bic, from.bic);
        to.accountHolder = keep(to.accountHolder, from.accountHolder);
        to.paymentTerms = keep(to.paymentTerms, from.paymentTerms);
        if (from.paymentDays != null)
            to.paymentDays = from.paymentDays;
        to.referenceTemplate = keep(to.referenceTemplate, from.referenceTemplate);
        to.termsTemplate = keep(to.termsTemplate, from.termsTemplate);
        to.noteTemplate = keep(to.noteTemplate, from.noteTemplate);
        to.customerId = keep(to.customerId, from.customerId);
    }

    private static String keep(String old, String read) {
        return read == null ? old : read;
    }

    /**
     * The invoices to a contact. If both have a customer number (the contact's one and the buyer identifier of the
     * invoice, BT-46) they must be the same, else the names must be the same (ignoring case).
     */
    public static List<InvoiceFiles> invoicesOf(Party contact, List<InvoiceFiles> invoices) {
        List<InvoiceFiles> result = new ArrayList<>();
        for (InvoiceFiles i : invoices)
            if (i.data().isReadable() && belongsTo(contact, i.data()))
                result.add(i);
        return result;
    }

    static boolean belongsTo(Party contact, InvoiceEntry e) {
        String id = norm(contact.customerId);
        String buyerId = norm(e.buyerId());
        if (!id.isEmpty() && !buyerId.isEmpty())
            return id.equals(buyerId);
        return Party.sameName(contact.fullName(), e.buyer());
    }

    private static String norm(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
    }
}
