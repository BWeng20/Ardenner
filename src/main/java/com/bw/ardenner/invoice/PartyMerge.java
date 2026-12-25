package com.bw.ardenner.invoice;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Brings the changes of the user into a list of parties that may have been changed elsewhere since the user got it, e.g.
 * the contacts of a business on another computer. The user has to decide only about entries changed in both places.
 */
public final class PartyMerge {

    private PartyMerge() {
    }

    /**
     * An entry with its three versions; those that don't exist are null.
     */
    public static final class Entry {
        /**
         * The entry as the user got it, null if it is new.
         */
        public final Party before;
        /**
         * The entry as the user left it, null if the user removed it or doesn't know it.
         */
        public final Party mine;
        /**
         * The entry as it is in the list now, null if it isn't there.
         */
        public final Party theirs;
        /**
         * Which version is taken. The user decides it after a {@link #conflict()}.
         */
        public boolean useMine;
        private final Party source;

        private Entry(Party before, Party mine, Party theirs) {
            source = mine;
            // A customer number that was given elsewhere is nothing to decide. It stays: invoices may have it already.
            boolean numbered = mine != null && hasNumber(theirs) && !hasNumber(before) && !hasNumber(mine);
            this.before = numbered ? withNumber(before, theirs.customerId) : before;
            this.mine = numbered ? withNumber(mine, theirs.customerId) : mine;
            this.theirs = theirs;
            useMine = !same(this.before, this.mine);
        }

        /**
         * True if this is the entry of a party in the list of the user. {@link #mine} may be a copy of it.
         */
        public boolean isFor(Party party) {
            return party != null && party == source;
        }

        /**
         * True if the entry was changed in both places, and not in the same way.
         */
        public boolean conflict() {
            return !same(before, mine) && !same(before, theirs) && !same(mine, theirs);
        }

        /**
         * The version that is taken, null if the entry is removed.
         */
        public Party result() {
            return useMine ? mine : theirs;
        }

        private static boolean same(Party a, Party b) {
            return a == null ? b == null : a.sameData(b);
        }

        private static Party withNumber(Party p, String number) {
            if (p == null)
                return null;
            Party c = p.copy();
            c.customerId = number;
            return c;
        }
    }

    /**
     * @param originals The entries the user got, each with a copy of its values at that time.
     * @param mine      The entries as the user left them.
     * @param now       The entries as they are now.
     * @return All entries in the order they have now. One that the user added comes after the one before it, e.g. a copy
     * after its original.
     */
    public static List<Entry> merge(Map<Party, Party> originals, List<Party> mine, List<Party> now) {
        // Which entry of the user each one is. The surest sign is tried first, for all of them.
        Map<Party, Party> known = new IdentityHashMap<>();
        List<Party> missing = new ArrayList<>(originals.keySet());
        for (int sign = 0; sign < 4; ++sign)
            for (Party t : now) {
                if (known.containsKey(t))
                    continue;
                for (Party p : missing)
                    if (matches(sign, originals.get(p), t)) {
                        known.put(t, p);
                        missing.remove(p);
                        break;
                    }
            }
        List<Party> added = new ArrayList<>(mine);
        added.removeAll(originals.keySet());

        List<Entry> entries = new ArrayList<>();
        // The entry of the user for each of them, to find the places of the added ones.
        List<Party> places = new ArrayList<>();
        for (Party t : now) {
            Party p = known.get(t);
            if (p == null)
                // Added elsewhere. The user may have added the same one.
                for (Party a : added)
                    if (a.sameIdentity(t)) {
                        p = a;
                        added.remove(a);
                        break;
                    }
            entries.add(new Entry(originals.get(p), mine.contains(p) ? p : null, t));
            places.add(p);
        }
        for (Party p : missing) {
            entries.add(new Entry(originals.get(p), mine.contains(p) ? p : null, null));
            places.add(p);
        }
        for (Party a : added) {
            int i = mine.indexOf(a);
            int place = i == 0 ? entries.size() : places.indexOf(mine.get(i - 1)) + 1;
            entries.add(place, new Entry(null, a, null));
            places.add(place, a);
        }
        return entries;
    }

    /**
     * True if an entry is this one of the user. The signs from the surest one on: the same values, the same customer
     * number and name, the same number, the same name. Copies of an entry may share its number.
     */
    private static boolean matches(int sign, Party original, Party now) {
        boolean number = hasNumber(original) && original.customerId.equals(now.customerId);
        return switch (sign) {
            case 0 -> original.sameData(now);
            case 1 -> number && original.sameIdentity(now);
            case 2 -> number;
            default -> original.sameIdentity(now);
        };
    }

    private static boolean hasNumber(Party p) {
        return p != null && p.customerId != null && !p.customerId.isBlank();
    }
}
