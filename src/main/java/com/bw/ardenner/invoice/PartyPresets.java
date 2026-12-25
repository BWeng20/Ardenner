package com.bw.ardenner.invoice;

import java.util.List;

/**
 * Operations on the list of party presets that don't need a user interface.
 */
public final class PartyPresets {

    private PartyPresets() {
    }

    /**
     * Finds the preset a party belongs to: the one with the same name and label, else the best match.
     *
     * @return The preset or null.
     */
    public static Party find(List<Party> presets, Party party, Role role) {
        for (Party p : presets)
            if (p.sameIdentity(party))
                return p;
        return Party.findBestMatch(presets, party, role);
    }

    /**
     * Adds a copy of the entry with its current values (also unsaved edits) and resets the entry to the original values.
     * The copy gets the label of the entry plus " (copy)", so it is not a duplicate.
     *
     * @param original Values the entry had before editing, null if it is new (then it isn't reset).
     * @return The copy.
     */
    public static Party createCopy(List<Party> entries, Party entry, Party original) {
        Party copy = entry.copy();
        String label = entry.label == null || entry.label.isBlank() ? "" : entry.label.trim() + " ";
        copy.label = label + "(copy)";
        if (original != null)
            entry.copyFrom(original);
        entries.add(entries.indexOf(entry) + 1, copy);
        return copy;
    }

    /**
     * Finds two entries with the same name and label.
     *
     * @return Display name of the first duplicate, null if all are unique.
     */
    public static String findDuplicate(List<Party> entries) {
        for (int i = 0; i < entries.size(); i++) {
            Party a = entries.get(i);
            if (a.fullName() == null)
                continue;
            for (int j = i + 1; j < entries.size(); j++)
                if (a.sameIdentity(entries.get(j)))
                    return a.displayName();
        }
        return null;
    }
}
