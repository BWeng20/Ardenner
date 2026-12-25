package com.bw.ardenner;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.util.List;

/**
 * The own certificates of a business may be changed on another computer while this one shows them.
 */
class TrustTest {

    @TempDir
    Path folder;

    @Test
    void changesStartFromTheFile() throws Exception {
        TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        factory.init((KeyStore) null);
        X509Certificate[] c = ((X509TrustManager) factory.getTrustManagers()[0]).getAcceptedIssuers();
        Path file = folder.resolve(Trust.CERTIFICATES_FILE);
        Trust.add(file, List.of(c[0], c[1]));
        // The other computer removes the first one and adds the third one.
        SignatureCheck.writeCertificates(file, List.of(c[1], c[2]));
        Assertions.assertEquals(List.of(c[1], c[2], c[3]), Trust.add(file, List.of(c[2], c[3])));
        Assertions.assertEquals(List.of(c[2], c[3]), Trust.remove(file, c[1]));
        Assertions.assertEquals(List.of(c[2], c[3]), Trust.read(file));

        // A file that can't be read isn't replaced.
        Files.writeString(file, "damaged");
        Assertions.assertThrows(IOException.class, () -> Trust.add(file, List.of(c[0])));
        Assertions.assertThrows(IOException.class, () -> Trust.remove(file, c[2]));
        Assertions.assertEquals("damaged", Files.readString(file));

        // The folder of a business that was moved isn't made again.
        Path moved = folder.resolve("moved");
        Assertions.assertThrows(IOException.class,
                () -> Trust.add(moved.resolve(Trust.CERTIFICATES_FILE), List.of(c[0])));
        Assertions.assertFalse(Files.exists(moved));
    }
}
