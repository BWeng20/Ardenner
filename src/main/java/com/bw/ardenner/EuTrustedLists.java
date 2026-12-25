package com.bw.ardenner;

import eu.europa.esig.dss.enumerations.Indication;
import eu.europa.esig.dss.model.tsl.LOTLInfo;
import eu.europa.esig.dss.model.tsl.TLInfo;
import eu.europa.esig.dss.model.tsl.TLValidationJobSummary;
import eu.europa.esig.dss.service.http.commons.CommonsDataLoader;
import eu.europa.esig.dss.service.http.commons.FileCacheDataLoader;
import eu.europa.esig.dss.spi.client.http.IgnoreDataLoader;
import eu.europa.esig.dss.spi.tsl.TrustedListsCertificateSource;
import eu.europa.esig.dss.spi.x509.KeyStoreCertificateSource;
import eu.europa.esig.dss.tsl.alerts.LOTLAlert;
import eu.europa.esig.dss.tsl.alerts.detections.LOTLLocationChangeDetection;
import eu.europa.esig.dss.tsl.alerts.detections.OJUrlChangeDetection;
import eu.europa.esig.dss.tsl.function.OfficialJournalSchemeInformationURI;
import eu.europa.esig.dss.tsl.job.TLValidationJob;
import eu.europa.esig.dss.tsl.source.LOTLSource;
import org.bouncycastle.util.Properties;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The EU Trusted Lists (eIDAS): the list of the trusted lists of the European Commission (LOTL) and the trusted lists
 * of the member states, with the certificates of the trust services. The signature of each list is checked; the
 * certificates that sign the LOTL are those announced in the Official Journal of the EU, from there the LOTL leads to
 * newer ones ("pivots").
 * <p>
 * The lists are downloaded only when the user asks for it ({@link #update()}), into a cache in the settings directory,
 * shared by all businesses. Checks read them from that cache, once per program run, when a check needs them first,
 * for all windows: that takes some seconds and about 100 MB of memory.
 */
public final class EuTrustedLists {

    public static final String LOTL_URL = "https://ec.europa.eu/tools/lotl/eu-lotl.xml";

    /**
     * The Official Journal that announces the certificates that sign the LOTL. When the Commission announces new ones,
     * the key store and this address are updated with the program (see the DSS demonstrations). They can't be taken
     * from the downloaded LOTL: they are what its signature is checked against. If the LOTL names another one,
     * {@link Status#outdated()} tells it.
     */
    private static final String OJ_URL = "https://eur-lex.europa.eu/eli/C/2026/1944/oj";

    /**
     * The certificates of the Official Journal, from the DSS demonstrations, password "dss-password".
     */
    private static final String OJ_KEYSTORE = "/dss/eu-lotl-keystore.p12";

    /**
     * The error of a {@link Status} when the lists were never downloaded.
     */
    public static final String NOT_DOWNLOADED = "not downloaded";

    /**
     * The loaded lists.
     *
     * @param source       The certificates of the trust services, empty if nothing could be loaded.
     * @param lists        The trusted lists of the member states.
     * @param listsOk      Those whose signature is valid.
     * @param updated      When the lists were downloaded last, null if never.
     * @param error        Why the lists couldn't be loaded, null if they could.
     * @param outdated     True if the LOTL names another Official Journal ({@link #OJ_URL}) or another address of its
     *                     own ({@link #LOTL_URL}) than the program: the Commission has announced new certificates or a
     *                     new place, a newer version of the program is needed.
     */
    public record Status(TrustedListsCertificateSource source, int lists, int listsOk, Date updated, String error,
                         boolean outdated) {
        /**
         * @return The number of certificates of the trust services.
         */
        public int certificates() {
            return source.getNumberOfCertificates();
        }

        /**
         * @return True if there are lists, false if they were never downloaded or can't be read.
         */
        public boolean available() {
            return lists > 0;
        }
    }

    /**
     * Bouncy Castle checks each RSA public key it reads, among others with a primality test of the modulus: for the
     * about 5000 certificates of the lists that is half of the time to read them. The threads that read the lists
     * skip it. A broken key can't make anything trusted: the certificates come from lists whose signature is checked.
     */
    private static final String RSA_UNCHECKED = "org.bouncycastle.rsa.allow_unsafe_mod";

    private static final Object LOCK = new Object();
    private static volatile Status status;

    private EuTrustedLists() {
    }

    /**
     * @return The lists if they were loaded in this program run, else null. Doesn't wait while they are loaded.
     */
    public static Status loaded() {
        return status;
    }

    /**
     * The lists from the cache, read when they are needed first: call it in the background. Nothing is downloaded.
     */
    public static Status get() {
        Status s = status;
        if (s != null)
            return s;
        synchronized (LOCK) {
            if (status == null)
                status = load(false);
            return status;
        }
    }

    /**
     * Downloads the lists, on the command of the user: call it in the background. If that fails, the lists read
     * before stay in use.
     *
     * @return The downloaded lists, or the error and the lists still used.
     */
    public static Status update() {
        synchronized (LOCK) {
            Status s = load(true);
            if (s.available() && s.error() == null || status == null || !status.available()) {
                status = s;
                return s;
            }
            Status old = status;
            return new Status(old.source(), old.lists(), old.listsOk(), old.updated(), s.error(),
                    s.outdated() || old.outdated());
        }
    }

    static Path cacheFolder() {
        return Preferences.settingsDirectory().resolve("eu-trusted-lists");
    }

    /**
     * Reads the lists from the cache, or downloads all of them into it.
     */
    private static Status load(boolean download) {
        long start = System.currentTimeMillis();
        ExecutorService threads = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(() -> {
                Properties.setThreadOverride(RSA_UNCHECKED, true);
                r.run();
            }, "EU Trusted Lists");
            t.setDaemon(true);
            return t;
        });
        try {
            Path cache = cacheFolder();
            if (!download && !hasFiles(cache))
                return new Status(new TrustedListsCertificateSource(), 0, 0, null, NOT_DOWNLOADED, false);
            SafeFile.createFolder(cache);
            TrustedListsCertificateSource source = new TrustedListsCertificateSource();
            AtomicBoolean outdated = new AtomicBoolean();
            TLValidationJob job = job(source, outdated);
            job.setExecutorService(threads);
            if (download) {
                CommonsDataLoader http = new CommonsDataLoader();
                http.setTimeoutConnection(15_000);
                http.setTimeoutResponse(30_000);
                FileCacheDataLoader online = new FileCacheDataLoader(http);
                online.setFileCacheDirectory(cache.toFile());
                online.setCacheExpirationTime(0);
                job.setOnlineDataLoader(online);
                job.onlineRefresh();
            } else {
                FileCacheDataLoader offline = new FileCacheDataLoader(new IgnoreDataLoader());
                offline.setFileCacheDirectory(cache.toFile());
                offline.setCacheExpirationTime(-1);
                job.setOfflineDataLoader(offline);
                job.offlineRefresh();
            }
            Status s = status(source, cache, outdated.get());
            Log.info("EU Trusted Lists %s: %d lists (%d valid), %d certificates, %d ms, %s%s",
                    download ? "downloaded" : "read", s.lists(), s.listsOk(), s.certificates(),
                    System.currentTimeMillis() - start, s.error(), s.outdated() ? ", program outdated" : "");
            return s;
        } catch (Exception e) {
            Log.exception(e);
            return new Status(new TrustedListsCertificateSource(), 0, 0, null,
                    Errors.reason(e), false);
        } finally {
            threads.shutdown();
        }
    }

    private static boolean hasFiles(Path folder) {
        try (var files = Files.list(folder)) {
            return files.findAny().isPresent();
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * When the lists were downloaded: the newest file of the cache.
     */
    private static Date downloaded(Path cache) {
        try (var files = Files.list(cache)) {
            return files.map(f -> f.toFile().lastModified()).max(Long::compare).map(Date::new).orElse(null);
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * @param outdated Set to true if the LOTL names another Official Journal or another address of its own. DSS tells
     *                 it while the job runs, not afterwards.
     */
    private static TLValidationJob job(TrustedListsCertificateSource source, AtomicBoolean outdated)
            throws Exception {
        LOTLSource lotl = new LOTLSource();
        lotl.setUrl(LOTL_URL);
        try (InputStream in = EuTrustedLists.class.getResourceAsStream(OJ_KEYSTORE)) {
            if (in == null)
                throw new IllegalStateException("Missing " + OJ_KEYSTORE);
            lotl.setCertificateSource(new KeyStoreCertificateSource(in, "PKCS12", "dss-password".toCharArray()));
        }
        lotl.setSigningCertificatesAnnouncementPredicate(new OfficialJournalSchemeInformationURI(OJ_URL));
        lotl.setPivotSupport(true);
        TLValidationJob job = new TLValidationJob();
        job.setListOfTrustedListSources(lotl);
        job.setTrustedListCertificateSource(source);
        job.setLOTLAlerts(List.of(
                new LOTLAlert(new OJUrlChangeDetection(lotl), info -> {
                    Log.error("The LOTL names another Official Journal: %s",
                            info.getParsingCacheInfo().getSigningCertificateAnnouncementUrl());
                    outdated.set(true);
                }),
                new LOTLAlert(new LOTLLocationChangeDetection(lotl), info -> {
                    Log.error("The LOTL names another address of its own: %s",
                            info.getPivotInfos().get(info.getPivotInfos().size() - 1).getLOTLLocation());
                    outdated.set(true);
                })));
        return job;
    }

    /**
     * What was loaded. An error if the LOTL couldn't be read or its signature is not valid: then nothing is trusted.
     */
    private static Status status(TrustedListsCertificateSource source, Path cache, boolean outdated) {
        TLValidationJobSummary summary = source.getSummary();
        if (summary == null || summary.getLOTLInfos().isEmpty())
            return new Status(source, 0, 0, null, "no LOTL", outdated);
        LOTLInfo lotl = summary.getLOTLInfos().get(0);
        Date updated = downloaded(cache);
        String error = null;
        if (lotl.getDownloadCacheInfo().isError())
            error = lotl.getDownloadCacheInfo().getExceptionMessage();
        else if (lotl.getValidationCacheInfo().getIndication() != Indication.TOTAL_PASSED)
            error = "LOTL signature: " + lotl.getValidationCacheInfo().getIndication();
        int ok = 0;
        boolean downloadFailed = false;
        for (TLInfo tl : lotl.getTLInfos()) {
            if (tl.getValidationCacheInfo().getIndication() == Indication.TOTAL_PASSED)
                ok++;
            downloadFailed |= tl.getDownloadCacheInfo().isError();
        }
        if (error == null && downloadFailed)
            error = "download of a trusted list failed";
        return new Status(source, lotl.getTLInfos().size(), ok, updated, error, outdated);
    }
}
