package com.bw.ardenner;

import eu.europa.esig.dss.diagnostic.CertificateWrapper;
import eu.europa.esig.dss.diagnostic.DiagnosticData;
import eu.europa.esig.dss.diagnostic.PDFRevisionWrapper;
import eu.europa.esig.dss.diagnostic.SignatureWrapper;
import eu.europa.esig.dss.diagnostic.TimestampWrapper;
import eu.europa.esig.dss.enumerations.Indication;
import eu.europa.esig.dss.enumerations.SignatureQualification;
import eu.europa.esig.dss.enumerations.SubIndication;
import eu.europa.esig.dss.enumerations.TokenExtractionStrategy;
import eu.europa.esig.dss.jaxb.object.Message;
import eu.europa.esig.dss.model.InMemoryDocument;
import eu.europa.esig.dss.model.policy.ValidationPolicy;
import eu.europa.esig.dss.model.x509.CertificateToken;
import eu.europa.esig.dss.pades.validation.PDFDocumentValidator;
import eu.europa.esig.dss.policy.ValidationPolicyFacade;
import eu.europa.esig.dss.service.crl.OnlineCRLSource;
import eu.europa.esig.dss.service.http.commons.CommonsDataLoader;
import eu.europa.esig.dss.service.http.commons.OCSPDataLoader;
import eu.europa.esig.dss.service.ocsp.OnlineOCSPSource;
import eu.europa.esig.dss.simplereport.SimpleReport;
import eu.europa.esig.dss.spi.validation.CommonCertificateVerifier;
import eu.europa.esig.dss.spi.x509.CommonTrustedCertificateSource;
import eu.europa.esig.dss.spi.x509.aia.DefaultAIASource;
import eu.europa.esig.dss.validation.SignedDocumentValidator;
import eu.europa.esig.dss.validation.reports.Reports;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.PDSignature;

import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.TrustAnchor;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks the digital signatures of a PDF file with the EU DSS library (ETSI EN 319 102-1): if the signed bytes are
 * unchanged, if the PDF was changed after signing in a way that is not allowed, if the file was extended after the
 * last signature, and if the certificate of the signer leads to a trusted certificate at the time of signing.
 * <p>
 * Trusted are the root certificates of the operating system ({@link #systemStore()}) or those of Java
 * ({@link #javaStore()}), as the user chose, the own certificates of a business ({@link OwnCertificates}), and, if the
 * business wants it, the EU Trusted Lists ({@link EuTrustedLists}); with them DSS also tells the qualification
 * (eIDAS), e.g. a qualified electronic signature. Revocation is checked online only if the business wants it; without
 * revocation data a signature is not rejected (see {@link #policy()}).
 */
public final class SignatureCheck {

    /**
     * The state of the signatures, from the best to the worst.
     */
    public enum State {
        /**
         * The file has no signature.
         */
        NONE,
        /**
         * All signatures passed: intact, the last one covers the whole file, all signers are trusted.
         */
        TRUSTED,
        /**
         * The signatures are intact, but a signer is not trusted or the check is not conclusive, e.g. no trusted
         * certificate was reached or an algorithm is no longer secure.
         */
        UNTRUSTED,
        /**
         * The signatures are intact, but the file was extended after the last one: the additions are not signed.
         */
        CHANGED,
        /**
         * A signature can't be checked, e.g. it has a format that isn't supported.
         */
        UNKNOWN,
        /**
         * A signature failed: the signed content was changed, the signature is broken, or the PDF was changed after
         * signing in a way that is not allowed.
         */
        INVALID
    }

    /**
     * Where the trusted root certificates come from.
     */
    public enum StoreKind {
        /**
         * The root store of Windows ("Windows-ROOT").
         */
        WINDOWS,
        /**
         * The system root keychain of macOS, with the certificates the user trusts in the login keychain.
         */
        MACOS,
        /**
         * Another operating system, e.g. Linux: Java can't read a root store of it. The certificate bundles of Linux are
         * for web servers (TLS), not for signatures; the user imports the certificates to trust as own ones.
         */
        OTHER,
        /**
         * The root certificates of the Java runtime of the program.
         */
        JAVA
    }

    /**
     * The trusted root certificates.
     *
     * @param kind    Where they come from.
     * @param source  The key store type they were read from, null for those of Java or another system.
     * @param anchors The certificates, empty if they couldn't be read.
     * @param error   Why they couldn't be read, null if they could or nothing was found.
     */
    public record RootStore(StoreKind kind, String source, Set<TrustAnchor> anchors, String error) {
        /**
         * @return True if there are root certificates.
         */
        public boolean available() {
            return !anchors.isEmpty();
        }
    }

    /**
     * The certificates trusted in addition to the root store: those of the program and those of a business, see
     * {@link Trust}.
     *
     * @param program    The own certificates of the program, empty if there are none.
     * @param business   The name of the business, null if the check is not for a business.
     * @param ofBusiness The own certificates of the business, empty if there are none.
     */
    public record OwnCertificates(List<X509Certificate> program, String business, List<X509Certificate> ofBusiness) {

        /**
         * @return All own certificates, those of the program first.
         */
        public List<X509Certificate> certificates() {
            List<X509Certificate> all = new ArrayList<>(program);
            for (X509Certificate c : ofBusiness)
                if (!all.contains(c))
                    all.add(c);
            return all;
        }

        /**
         * @return The name of the business if the certificate is one of its own, else the name of the program.
         */
        public String owner(X509Certificate c) {
            return business != null && ofBusiness.contains(c) ? business : AboutInfo.NAME;
        }
    }

    /**
     * Where a certificate of a chain comes from.
     */
    public enum Source {
        /**
         * It is in the signature (or in the file).
         */
        SIGNATURE,
        /**
         * It is a root certificate of the {@link RootStore}.
         */
        STORE,
        /**
         * It is an {@link OwnCertificates own certificate} of the business.
         */
        OWN,
        /**
         * It is a certificate of a trust service in the {@link EuTrustedLists EU Trusted Lists}.
         */
        EU
    }

    /**
     * One certificate of the chain of a signature.
     *
     * @param certificate The certificate.
     * @param source      Where it comes from. A trusted one is from the store, an own one or from the EU lists, even if
     *                    it is also in the signature.
     */
    public record Link(X509Certificate certificate, Source source) {
    }

    /**
     * One signature of the file.
     *
     * @param signer        The common name of the signing certificate, else the name in the signature, else null.
     * @param time          When it was signed, as the signature claims; null if unknown.
     * @param state         The state of this signature alone (never {@link State#CHANGED} or {@link State#NONE}).
     * @param intact        True if the signed bytes are unchanged and the signature value fits them.
     * @param subIndication Why it didn't pass, as DSS names it (e.g. "NO_CERTIFICATE_CHAIN_FOUND"), null if it passed.
     * @param reason        The first error DSS reports that says more than that a step of the check failed (English),
     *                      null if none.
     * @param chain         The certificates from the top to the signer, as far as they were found; empty if none.
     * @param covered       The bytes the signature covers, from the start of the file.
     * @param format        The format DSS recognized, e.g. "PAdES-BASELINE-T", null if unknown.
     * @param qualification The qualification by the EU Trusted Lists (a {@link SignatureQualification} name, e.g.
     *                      "QESIG"), null if not determined.
     * @param timestamp     The earliest intact timestamp of the signature, null if it has none.
     * @param messages      The errors and warnings of DSS (English), errors first.
     */
    public record Signature(String signer, Calendar time, State state, boolean intact, String subIndication,
                            String reason, List<Link> chain, long covered, String format, String qualification,
                            Date timestamp, List<String> messages) {
    }

    /**
     * @param state      The worst state of the signatures.
     * @param signatures The signatures in the order of the file, empty if there is none.
     * @param extended   True if the file was extended after the last signature.
     * @param store      The root certificates the signers were checked against.
     * @param own        The own certificates of the business they were also checked against.
     * @param eu         The EU Trusted Lists they were also checked against, null if not.
     * @param online     True if revocation was checked online.
     */
    public record Result(State state, List<Signature> signatures, boolean extended, RootStore store,
                         OwnCertificates own, EuTrustedLists.Status eu, boolean online) {
        /**
         * @return True if the certificate is trusted itself: a root certificate of the store or an own certificate.
         */
        public boolean trusts(X509Certificate c) {
            if (own.certificates().contains(c))
                return true;
            for (TrustAnchor a : store.anchors())
                if (c.equals(a.getTrustedCert()))
                    return true;
            return false;
        }

        /**
         * @return True if a trusted certificate has the name of the issuer of the certificate.
         */
        public boolean trustsIssuerOf(X509Certificate c) {
            for (X509Certificate o : own.certificates())
                if (o.getSubjectX500Principal().equals(c.getIssuerX500Principal()))
                    return true;
            for (TrustAnchor a : store.anchors())
                if (a.getTrustedCert() != null
                        && a.getTrustedCert().getSubjectX500Principal().equals(c.getIssuerX500Principal()))
                    return true;
            return false;
        }
    }

    private SignatureCheck() {
    }

    /**
     * Checks the signatures of a file. It may take a while (the first check of a program run about a second, with
     * revocation checked online longer): call it in the background.
     *
     * @param file     The bytes of the file as they are on disk: the signatures are checked against them.
     * @param password The password the file was opened with, null for none.
     * @param store    The trusted root certificates, see {@link #store(boolean)}.
     * @param own      The certificates the business trusts in addition.
     * @param eu       The EU Trusted Lists to trust in addition, null for none. Not used if they are not
     *                 {@link EuTrustedLists.Status#available() available}.
     * @param online   True to check revocation online (OCSP, CRL) and to download missing certificates of the chain.
     */
    public static Result check(byte[] file, String password, RootStore store, OwnCertificates own,
                               EuTrustedLists.Status eu, boolean online) {
        List<Field> fields = new ArrayList<>();
        try (PDDocument document = com.bw.ardenner.model.PdfLoader.load(file, password)) {
            for (PDSignature d : document.getSignatureDictionaries())
                fields.add(new Field(d.getName(), d.getSignDate(), covered(d.getByteRange())));
        } catch (Exception e) {
            Log.exception(e);
            return new Result(State.UNKNOWN, List.of(unknown(null, null, 0, e)), false, store, own, eu, online);
        }
        if (fields.isEmpty())
            return new Result(State.NONE, List.of(), false, store, own, eu, online);

        // Signatures and document timestamps: what they cover, to see if the file was extended later.
        long coveredUpTo = 0;
        for (Field f : fields)
            coveredUpTo = Math.max(coveredUpTo, f.covered());
        boolean extended = coveredUpTo < endOfData(file);

        Reports reports;
        try {
            SignedDocumentValidator validator = SignedDocumentValidator.fromDocument(
                    new InMemoryDocument(file, "document.pdf"));
            if (password != null && validator instanceof PDFDocumentValidator pdf)
                pdf.setPasswordProtection(password.toCharArray());
            validator.setCertificateVerifier(verifier(store, own, eu, online));
            // The certificates themselves in the report, for the chain.
            validator.setTokenExtractionStrategy(TokenExtractionStrategy.EXTRACT_CERTIFICATES_ONLY);
            reports = validator.validateDocument(policy());
        } catch (Exception e) {
            Log.exception(e);
            Field f = fields.get(0);
            return new Result(State.UNKNOWN, List.of(unknown(f.name(), f.time(), f.covered(), e)), extended, store,
                    own, eu, online);
        }

        DiagnosticData diagnostic = reports.getDiagnosticData();
        SimpleReport simple = reports.getSimpleReport();
        List<Signature> signatures = new ArrayList<>();
        // The signature that covers the most: what was added after it?
        SignatureWrapper last = null;
        long lastCovered = -1;
        for (SignatureWrapper s : diagnostic.getSignatures()) {
            Signature signature = signature(s, simple, fields, store, own, eu != null && eu.available());
            if (signature.covered() > lastCovered) {
                last = s;
                lastCovered = signature.covered();
            }
            signatures.add(signature);
        }
        signatures.sort(Comparator.comparingLong(Signature::covered));
        if (signatures.isEmpty())
            return new Result(State.NONE, List.of(), extended, store, own, eu, online);
        // Validation data (PAdES LT) and document timestamps (LTA) are added after the signature, that is wanted.
        if (extended && last != null && onlyExtensions(last.getPDFRevision()))
            extended = false;
        State worst = State.TRUSTED;
        for (Signature s : signatures)
            worst = worse(worst, s.state());
        if (extended)
            worst = worse(worst, State.CHANGED);
        return new Result(worst, List.copyOf(signatures), extended, store, own, eu, online);
    }

    /**
     * True if the PDF was only extended after the signature by validation data (certificates, revocation data) or
     * document timestamps, as DSS finds it: no annotations, form fields, signatures or other changes.
     */
    private static boolean onlyExtensions(PDFRevisionWrapper revision) {
        return revision != null && !revision.arePdfModificationsDetected()
                && revision.getPdfAnnotationChanges().isEmpty() && revision.getPdfSignatureOrFormFillChanges().isEmpty()
                && revision.getPdfUndefinedChanges().isEmpty();
    }

    /**
     * A signature field of the file (also a document timestamp), as PDFBox reads it.
     *
     * @param name    The name of the signer in the field, null if none.
     * @param time    The time of signing in the field, null if none.
     * @param covered The bytes the signature covers, from the start of the file.
     */
    private record Field(String name, Calendar time, long covered) {
    }

    private static Signature unknown(String name, Calendar time, long covered, Exception e) {
        String reason = Errors.reason(e);
        return new Signature(name, time, State.UNKNOWN, false, null, reason, List.of(), covered, null, null, null,
                List.of(reason));
    }

    private static long covered(int[] range) {
        return range != null && range.length == 4 ? (long) range[2] + range[3] : 0;
    }

    private static State worse(State a, State b) {
        return a.ordinal() >= b.ordinal() ? a : b;
    }

    /**
     * The length of the file without white space at its end: it may follow the last "%%EOF" outside the signed bytes.
     */
    private static int endOfData(byte[] file) {
        int end = file.length;
        while (end > 0 && (file[end - 1] == '\n' || file[end - 1] == '\r' || file[end - 1] == ' '
                || file[end - 1] == '\t' || file[end - 1] == 0))
            --end;
        return end;
    }

    /**
     * What DSS needs to check: the trusted certificates, and where to get revocation data and missing certificates
     * (online only if wanted).
     */
    private static CommonCertificateVerifier verifier(RootStore store, OwnCertificates own, EuTrustedLists.Status eu,
                                                      boolean online) {
        CommonTrustedCertificateSource trusted = new CommonTrustedCertificateSource();
        for (TrustAnchor a : store.anchors())
            if (a.getTrustedCert() != null)
                trusted.addCertificate(new CertificateToken(a.getTrustedCert()));
        for (X509Certificate c : own.certificates())
            trusted.addCertificate(new CertificateToken(c));
        CommonCertificateVerifier verifier = new CommonCertificateVerifier();
        if (eu != null && eu.available())
            verifier.setTrustedCertSources(trusted, eu.source());
        else
            verifier.setTrustedCertSources(trusted);
        if (online) {
            CommonsDataLoader http = new CommonsDataLoader();
            http.setTimeoutConnection(10_000);
            http.setTimeoutResponse(20_000);
            OCSPDataLoader ocsp = new OCSPDataLoader();
            ocsp.setTimeoutConnection(10_000);
            ocsp.setTimeoutResponse(20_000);
            verifier.setAIASource(new DefaultAIASource(http));
            verifier.setOcspSource(new OnlineOCSPSource(ocsp));
            verifier.setCrlSource(new OnlineCRLSource(http));
        } else {
            verifier.setAIASource(null);
            verifier.setOcspSource(null);
            verifier.setCrlSource(null);
        }
        return verifier;
    }

    private static ValidationPolicy policy;

    /**
     * The validation policy: the default one of DSS, but missing revocation data is only a warning. Revocation is
     * checked online only if the user wants it; otherwise nearly every signature without embedded revocation data
     * would be "indeterminate". A certificate that is known to be revoked still fails.
     */
    static synchronized ValidationPolicy policy() throws Exception {
        if (policy == null) {
            String xml;
            try (InputStream in = ValidationPolicyFacade.class.getResourceAsStream("/policy/constraint.xml")) {
                if (in == null)
                    throw new IOException("No DSS policy");
                xml = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
            String relaxed = xml
                    .replace("<RevocationDataAvailable Level=\"FAIL\" />", "<RevocationDataAvailable Level=\"WARN\" />")
                    .replace("<AcceptableRevocationDataFound Level=\"FAIL\" />",
                            "<AcceptableRevocationDataFound Level=\"WARN\" />");
            if (relaxed.equals(xml))
                Log.info("DSS policy: the revocation constraints were not found, the default policy is used");
            policy = ValidationPolicyFacade.newFacade().getValidationPolicy(
                    new ByteArrayInputStream(relaxed.getBytes(StandardCharsets.UTF_8)));
        }
        return policy;
    }

    private static final Set<SubIndication> NOT_CHECKABLE = Set.of(SubIndication.SIGNED_DATA_NOT_FOUND,
            SubIndication.NO_SIGNING_CERTIFICATE_FOUND);

    private static Signature signature(SignatureWrapper s, SimpleReport simple, List<Field> fields,
                                       RootStore store, OwnCertificates own, boolean eu) {
        String id = s.getId();
        Indication indication = simple.getIndication(id);
        SubIndication sub = simple.getSubIndication(id);
        boolean intact = s.isSignatureIntact() && s.isSignatureValid();
        State state;
        if (indication == Indication.TOTAL_PASSED || indication == Indication.PASSED)
            state = State.TRUSTED;
        else if (indication == Indication.TOTAL_FAILED || indication == Indication.FAILED)
            state = State.INVALID;
        else if (sub != null && NOT_CHECKABLE.contains(sub))
            state = State.UNKNOWN;
        else
            state = State.UNTRUSTED;

        long covered = 0;
        List<BigInteger> range = s.getSignatureByteRange();
        if (range != null && range.size() == 4)
            covered = range.get(2).longValue() + range.get(3).longValue();
        Field field = null;
        for (Field f : fields)
            if (f.covered() == covered)
                field = f;

        CertificateWrapper signing = s.getSigningCertificate();
        String signer = signing == null ? null : signing.getCommonName();
        if (signer == null && field != null)
            signer = field.name();
        Calendar time = null;
        if (s.getClaimedSigningTime() != null) {
            time = Calendar.getInstance();
            time.setTime(s.getClaimedSigningTime());
        } else if (field != null) {
            time = field.time();
        }

        List<String> messages = new ArrayList<>();
        for (Message m : simple.getAdESValidationErrors(id))
            messages.add(m.getValue());
        if (eu)
            for (Message m : simple.getQualificationErrors(id))
                messages.add(m.getValue());
        String reason = messages.isEmpty() ? null : messages.get(0);
        for (String m : messages)
            // E.g. "The certificate validation is not conclusive!": the reason is one of the next messages.
            if (!m.endsWith("is not conclusive!") && !m.endsWith("is not acceptable to continue the process!")) {
                reason = m;
                break;
            }
        for (Message m : simple.getAdESValidationWarnings(id))
            messages.add(m.getValue());

        Date timestamp = null;
        for (TimestampWrapper t : s.getTimestampList())
            if (t.isMessageImprintDataIntact() && (timestamp == null || t.getProductionTime().before(timestamp)))
                timestamp = t.getProductionTime();

        SignatureQualification q = simple.getSignatureQualification(id);
        return new Signature(signer, time, state, intact, sub == null ? null : sub.name(), reason,
                chain(s, store, own), covered, s.getSignatureFormat() == null ? null : s.getSignatureFormat().toString(),
                !eu || q == null || q == SignatureQualification.NA ? null : q.name(), timestamp, List.copyOf(messages));
    }

    /**
     * The chain of the signing certificate from the top to the signer, with where each one comes from.
     */
    private static List<Link> chain(SignatureWrapper s, RootStore store, OwnCertificates own) {
        List<Link> chain = new ArrayList<>();
        try {
            CertificateFactory factory = CertificateFactory.getInstance("X.509");
            for (CertificateWrapper c : s.getCertificateChain()) {
                X509Certificate x = (X509Certificate) factory.generateCertificate(
                        new ByteArrayInputStream(c.getBinaries()));
                Source source = Source.SIGNATURE;
                if (own.certificates().contains(x))
                    source = Source.OWN;
                else if (c.isTrusted())
                    source = inStore(store, x) ? Source.STORE : Source.EU;
                chain.add(0, new Link(x, source));
            }
        } catch (Exception e) {
            Log.exception(e);
        }
        return chain;
    }

    private static boolean inStore(RootStore store, X509Certificate c) {
        for (TrustAnchor a : store.anchors())
            if (c.equals(a.getTrustedCert()))
                return true;
        return false;
    }

    /**
     * The root certificates to check against.
     *
     * @param java True if the user chose those of Java.
     * @return Those of Java if the user chose them or those of the system are not available, else those of the system.
     */
    public static RootStore store(boolean java) {
        if (!java) {
            RootStore system = systemStore();
            if (system.available())
                return system;
        }
        return javaStore();
    }

    /**
     * The root certificates the operating system trusts: on Windows the store of Windows, on macOS the keychains. Other
     * systems have none for Java ({@link StoreKind#OTHER}). They are read each time, so certificates the user adds are
     * used at once.
     */
    public static RootStore systemStore() {
        Set<TrustAnchor> anchors = new HashSet<>();
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.startsWith("windows")) {
            String error = addKeyStore(anchors, "Windows-ROOT");
            return new RootStore(StoreKind.WINDOWS, "Windows-ROOT", anchors, error);
        }
        if (os.startsWith("mac")) {
            // The system roots (Java 23 and later), and the certificates the user marked as trusted in the login
            // keychain. Without the system roots, the few of the user alone are not used.
            String error = addKeyStore(anchors, "KeychainStore-ROOT");
            if (!anchors.isEmpty())
                addKeyStore(anchors, "KeychainStore");
            return new RootStore(StoreKind.MACOS, "KeychainStore-ROOT", anchors, error);
        }
        return new RootStore(StoreKind.OTHER, null, anchors, null);
    }

    /**
     * The root certificates of the Java runtime of the program.
     */
    public static RootStore javaStore() {
        Set<TrustAnchor> anchors = new HashSet<>();
        String error = null;
        try {
            TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tmf.init((KeyStore) null);
            for (TrustManager tm : tmf.getTrustManagers())
                if (tm instanceof X509TrustManager x)
                    for (X509Certificate c : x.getAcceptedIssuers())
                        anchors.add(new TrustAnchor(c, null));
        } catch (Exception e) {
            Log.exception(e);
            error = Errors.reason(e);
        }
        return new RootStore(StoreKind.JAVA, null, anchors, error);
    }

    /**
     * Adds the certificates of a key store of the system, e.g. "Windows-ROOT".
     *
     * @return Null if it could be read, else why not (e.g. the type doesn't exist).
     */
    private static String addKeyStore(Set<TrustAnchor> anchors, String type) {
        try {
            KeyStore ks = KeyStore.getInstance(type);
            ks.load(null, null);
            for (String alias : Collections.list(ks.aliases()))
                if (ks.isCertificateEntry(alias) && ks.getCertificate(alias) instanceof X509Certificate c)
                    anchors.add(new TrustAnchor(c, null));
            return null;
        } catch (Exception e) {
            Log.debug("Key store %s can't be read: %s", type, e);
            return Errors.reason(e);
        }
    }

    private static final Pattern PEM = Pattern.compile(
            "-----BEGIN CERTIFICATE-----([A-Za-z0-9+/=\\s]+)-----END CERTIFICATE-----");

    /**
     * Reads the certificates of a file: PEM with one or more certificates (text between them, e.g. comments, is
     * skipped), else DER, a single certificate or PKCS#7 (.p7b).
     *
     * @throws IOException If it can't be read or has no certificate.
     */
    public static List<X509Certificate> readCertificates(Path file) throws IOException {
        byte[] bytes = Files.readAllBytes(file);
        List<X509Certificate> list = new ArrayList<>();
        try {
            CertificateFactory factory = CertificateFactory.getInstance("X.509");
            Matcher m = PEM.matcher(new String(bytes, StandardCharsets.ISO_8859_1));
            boolean pem = false;
            while (m.find()) {
                pem = true;
                byte[] der = Base64.getMimeDecoder().decode(m.group(1));
                list.add((X509Certificate) factory.generateCertificate(new ByteArrayInputStream(der)));
            }
            if (!pem)
                for (Certificate c : factory.generateCertificates(new ByteArrayInputStream(bytes)))
                    if (c instanceof X509Certificate x)
                        list.add(x);
        } catch (Exception e) {
            throw new IOException(Errors.reason(e), e);
        }
        if (list.isEmpty())
            throw new IOException("no certificate");
        return list;
    }

    /**
     * Writes certificates as PEM, each with its subject as comment before it, so the file can be read by people and
     * by other programs.
     */
    public static void writeCertificates(Path file, List<X509Certificate> certificates) throws IOException {
        StringBuilder text = new StringBuilder();
        Base64.Encoder encoder = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII));
        try {
            for (X509Certificate c : certificates) {
                text.append("# ").append(c.getSubjectX500Principal().getName()).append('\n');
                text.append("-----BEGIN CERTIFICATE-----\n").append(encoder.encodeToString(c.getEncoded()))
                        .append("\n-----END CERTIFICATE-----\n");
            }
        } catch (Exception e) {
            throw new IOException(Errors.reason(e), e);
        }
        byte[] bytes = text.toString().getBytes(StandardCharsets.UTF_8);
        SafeFile.write(file, os -> os.write(bytes));
    }
}
