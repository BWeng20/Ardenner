package com.bw.ardenner.invoicemanager;

import com.bw.ardenner.invoice.Party;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * Copying contacts between address books, and the invoices of a contact. All data is made up.
 */
class ContactsTest {

    private static Party party(String name, String label, String customerId, String city) {
        Party p = new Party();
        p.name = name;
        p.label = label;
        p.customerId = customerId;
        p.city = city;
        return p;
    }

    @Test
    void copyUpdatesAndAdds() {
        List<Party> target = new ArrayList<>(List.of(party("Rako Bau", null, "K-0001", "Alt")));
        int added = Contacts.copy(List.of(party("rako bau", null, "G-77", "Neu"), party("Nura Laden", "Nord", "G-78", "X")),
                target);
        Assertions.assertEquals(1, added);
        Assertions.assertEquals(2, target.size());
        Assertions.assertEquals("Neu", target.get(0).city, "updated");
        Assertions.assertEquals("K-0001", target.get(0).customerId, "the business keeps its number");
        Assertions.assertEquals("Nord", target.get(1).label);
        Assertions.assertNull(target.get(1).customerId, "gets the next number of the business");
    }
}
