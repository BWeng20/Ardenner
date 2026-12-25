import java.util.*;
import java.util.prefs.*;

/**
 * Keeps the preferences in memory: the checks must not change those of the user.
 */
public class MemPrefs implements PreferencesFactory {
    static final Node ROOT = new Node(null, "");
    public Preferences userRoot() { return ROOT; }
    public Preferences systemRoot() { return ROOT; }
    static class Node extends AbstractPreferences {
        final Map<String, String> values = new HashMap<>();
        final Map<String, Node> nodes = new HashMap<>();
        Node(AbstractPreferences parent, String name) { super(parent, name); }
        protected void putSpi(String k, String v) { values.put(k, v); }
        protected String getSpi(String k) { return values.get(k); }
        protected void removeSpi(String k) { values.remove(k); }
        protected void removeNodeSpi() { }
        protected String[] keysSpi() { return values.keySet().toArray(new String[0]); }
        protected String[] childrenNamesSpi() { return nodes.keySet().toArray(new String[0]); }
        protected AbstractPreferences childSpi(String n) { return nodes.computeIfAbsent(n, x -> new Node(this, x)); }
        protected void syncSpi() { }
        protected void flushSpi() { }
    }
}
