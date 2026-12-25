package com.bw.ardenner.invoice;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Bringing the changes of the user into contacts that were changed elsewhere meanwhile. All data is made up.
 */
class PartyMergeTest {

    /**
     * The contacts as the user got them.
     */
    private final Map<Party, Party> originals = new LinkedHashMap<>();
    /**
     * What the user made of them.
     */
    private final List<Party> mine = new ArrayList<>();
    /**
     * What was made of them elsewhere.
     */
    private final List<Party> now = new ArrayList<>();

    private static Party party(String name, String customerId, String phone) {
        Party p = new Party();
        p.name = name;
        p.customerId = customerId;
        p.phone = phone;
        return p;
    }

    private void contact(String name, String customerId) {
        Party p = party(name, customerId, null);
        originals.put(p, p.copy());
        mine.add(p);
        now.add(p.copy());
    }

    /**
     * @param useMine The answer of the user to all questions.
     * @return Name, customer number and phone of the merged contacts, with "?" if the user was asked.
     */
    private List<String> merged(boolean useMine) {
        List<String> result = new ArrayList<>();
        for (PartyMerge.Entry e : PartyMerge.merge(originals, mine, now)) {
            if (e.conflict())
                e.useMine = useMine;
            Party p = e.result();
            if (p != null)
                result.add(p.name + " " + p.customerId + " " + p.phone + (e.conflict() ? "?" : ""));
        }
        return result;
    }

    @Test
    void changesOfBothSidesAreKept() {
        contact("Rako", "K-1");
        contact("Nura", "K-2");
        contact("Lumi", "K-3");
        contact("Veda", "K-4");
        contact("Taro", null);
        Party taro = mine.get(4);
        // Here: two changed, one added, one removed.
        mine.get(0).phone = "1";
        mine.get(4).phone = "2";
        mine.add(3, party("New here", null, null));
        mine.remove(1);
        // Elsewhere: one renamed, one with a customer number now, one removed, one added.
        now.get(2).name = "Lumi GmbH";
        now.get(4).customerId = "K-5";
        now.remove(3);
        now.add(party("New there", null, null));
        Assertions.assertEquals(List.of("Rako K-1 1", "Lumi GmbH K-3 null", "New here null null", "Taro K-5 2",
                "New there null null"), merged(true));
        Assertions.assertEquals(List.of("K-5"), PartyMerge.merge(originals, mine, now).stream()
                .filter(e -> e.isFor(taro)).map(e -> e.result().customerId).toList());
    }

    @Test
    void userDecidesAboutTheSameContact() {
        contact("Rako", "K-1");
        contact("Nura", "K-2");
        contact("Lumi", "K-3");
        contact("Veda", "K-4");
        contact("Taro", "K-5");
        contact("Vita", null);
        // Changed in both places, differently and in the same way.
        mine.get(0).phone = "1";
        now.get(0).phone = "2";
        mine.get(1).phone = "3";
        now.get(1).phone = "3";
        // Only here: the number doesn't come back.
        mine.get(4).customerId = null;
        // Changed in one place, removed in the other.
        mine.get(2).phone = "4";
        now.get(3).phone = "5";
        mine.remove(3);
        now.remove(2);
        // Removed here, but it got a customer number: there may be an invoice.
        mine.remove(4);
        now.get(4).customerId = "K-6";
        // Added in both places.
        mine.add(party("New", null, "6"));
        now.add(party("New", null, "7"));
        Assertions.assertEquals(List.of("Rako K-1 1?", "Nura K-2 3", "Taro null null", "New null 6?", "Lumi K-3 4?"),
                merged(true));
        Assertions.assertEquals(List.of("Rako K-1 2?", "Nura K-2 3", "Veda K-4 5?", "Taro null null", "Vita K-6 null?",
                        "New null 7?"),
                merged(false));
    }
}
