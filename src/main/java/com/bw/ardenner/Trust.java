package com.bw.ardenner;

import java.beans.PropertyChangeListener;
import java.beans.PropertyChangeSupport;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.List;

/**
 * How signatures are checked: against the root certificates of the operating system or those of Java, also against
 * the EU Trusted Lists or not, with revocation checked online or not, and the own certificates trusted in addition.
 * <p>
 * The trust of the program ({@link #program()}) holds for every PDF: its switches are preferences, its own
 * certificates are kept in {@value #CERTIFICATES_FILE} in the settings directory. A business can override each switch
 * and keep own certificates in its folder, trusted in addition to those of the program (see
 * com.bw.ardenner.invoicemanager.Business#trust()). A PDF the business keeps is checked with its trust.
 *
 * @param javaRoots        True for the root certificates of Java, false for those of the operating system. Those of
 *                         Java are used anyway if the system has none.
 * @param euTrustedLists   True if signatures are also checked against the EU Trusted Lists (eIDAS), see
 *                         {@link EuTrustedLists}: then the qualification of a signature is shown.
 * @param onlineRevocation True if the revocation of the certificates is checked online (OCSP, CRL). The services of the
 *                         certificate authorities learn which certificates are checked.
 * @param own              The own certificates trusted in addition.
 */
public record Trust(boolean javaRoots, boolean euTrustedLists, boolean onlineRevocation,
                    SignatureCheck.OwnCertificates own) {

    /**
     * The file of the own certificates, in the settings directory and in the folder of a business.
     */
    public static final String CERTIFICATES_FILE = "trust.pem";

    /**
     * Preference keys of the switches of the program.
     */
    public static final String PREF_JAVA_ROOTS = "trust-java-roots";
    public static final String PREF_EU_TRUSTED_LISTS = "trust-eu-trusted-lists";
    public static final String PREF_ONLINE_REVOCATION = "trust-online-revocation";

    /**
     * Gets told when the trust changed (switches, own certificates, EU Trusted Lists), in all windows of the program.
     */
    private static final PropertyChangeSupport LISTENERS = new PropertyChangeSupport(Trust.class);

    /**
     * The trust of the program, for every PDF that no business keeps.
     *
     * @throws IOException If the own certificates can't be read: signatures made with them would not be trusted.
     */
    public static Trust program() throws IOException {
        Preferences p = Preferences.getInstance();
        return new Trust(p.getBoolean(PREF_JAVA_ROOTS, false), p.getBoolean(PREF_EU_TRUSTED_LISTS, false),
                p.getBoolean(PREF_ONLINE_REVOCATION, false),
                new SignatureCheck.OwnCertificates(read(programFile()), null, List.of()));
    }

    /**
     * The own certificates of the program.
     */
    public static Path programFile() {
        return Preferences.settingsDirectory().resolve(CERTIFICATES_FILE);
    }

    /**
     * Reads a file of own certificates.
     *
     * @return The certificates, empty if there is no file.
     * @throws IOException If the file can't be read, also if the folder of the business is gone. The message tells the
     *                     user why.
     */
    public static List<X509Certificate> read(Path file) throws IOException {
        // Only the settings directory of the program may not be there yet.
        if (!file.equals(programFile()) && !Files.isDirectory(file.getParent()))
            throw new IOException(I18n.t("file.noFolder", file.getParent()));
        if (!SafeFile.exists(file))
            return new ArrayList<>();
        try {
            return Files.size(file) == 0 ? new ArrayList<>() : SignatureCheck.readCertificates(file);
        } catch (IOException e) {
            throw new IOException(I18n.t("trust.readFailed", file, e.getMessage()), e);
        }
    }

    /**
     * Adds certificates to a file of own certificates, without those it has already.
     *
     * @return The certificates the file has now.
     */
    public static List<X509Certificate> add(Path file, List<X509Certificate> certificates) throws IOException {
        List<X509Certificate> now = read(file);
        for (X509Certificate c : certificates)
            if (!now.contains(c))
                now.add(c);
        save(file, now);
        return now;
    }

    /**
     * Removes a certificate from a file of own certificates.
     *
     * @return The certificates the file has now.
     */
    public static List<X509Certificate> remove(Path file, X509Certificate certificate) throws IOException {
        List<X509Certificate> now = read(file);
        now.removeIf(certificate::equals);
        save(file, now);
        return now;
    }

    /**
     * Stores own certificates (without any the file is deleted) and tells the windows, see {@link #addListener}. Only
     * {@link #add} and {@link #remove} do that, as they start from the file: another computer may have changed it since
     * it was shown.
     */
    private static void save(Path file, List<X509Certificate> certificates) throws IOException {
        if (certificates.isEmpty()) {
            SafeFile.delete(file);
        } else {
            SafeFile.createFolder(file.getParent());
            SignatureCheck.writeCertificates(file, certificates);
        }
        changed();
    }

    /**
     * Tells the windows that the trust changed, so they check their signatures again.
     */
    public static void changed() {
        LISTENERS.firePropertyChange("trust", null, null);
    }

    public static void addListener(PropertyChangeListener listener) {
        LISTENERS.addPropertyChangeListener(listener);
    }

    public static void removeListener(PropertyChangeListener listener) {
        LISTENERS.removePropertyChangeListener(listener);
    }
}
