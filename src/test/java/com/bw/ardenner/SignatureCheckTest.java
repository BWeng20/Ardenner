package com.bw.ardenner;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.util.Date;
import java.util.List;

/**
 * Signs a PDF as the app does, with a key file that also has the certificate of its authority (as bought ones have),
 * and checks it with the EU DSS: trusted with the authority as own certificate, not trusted without it, invalid when
 * a signed byte is changed.
 */
class SignatureCheckTest {

    @Test
    void test_signAndCheck() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair caKeys = generator.generateKeyPair();
        KeyPair signerKeys = generator.generateKeyPair();
        long now = System.currentTimeMillis();
        Date from = new Date(now - 86_400_000L);
        Date to = new Date(now + 365L * 86_400_000L);
        X500Name caName = new X500Name("CN=Test Internal CA,O=Test");
        JcaX509v3CertificateBuilder ca = new JcaX509v3CertificateBuilder(caName, BigInteger.ONE, from, to, caName,
                caKeys.getPublic());
        ca.addExtension(Extension.basicConstraints, true, new BasicConstraints(true));
        ca.addExtension(Extension.keyUsage, true, new KeyUsage(KeyUsage.keyCertSign | KeyUsage.cRLSign));
        X509Certificate caCert = new JcaX509CertificateConverter().getCertificate(
                ca.build(new JcaContentSignerBuilder("SHA256withRSA").build(caKeys.getPrivate())));
        JcaX509v3CertificateBuilder signer = new JcaX509v3CertificateBuilder(caName, BigInteger.TWO, from, to,
                new X500Name("CN=Erika Muster,O=Test,C=DE"), signerKeys.getPublic());
        signer.addExtension(Extension.keyUsage, true,
                new KeyUsage(KeyUsage.digitalSignature | KeyUsage.nonRepudiation));
        X509Certificate signerCert = new JcaX509CertificateConverter().getCertificate(
                signer.build(new JcaContentSignerBuilder("SHA256withRSA").build(caKeys.getPrivate())));

        char[] password = "pw".toCharArray();
        KeyStore keys = KeyStore.getInstance("PKCS12");
        keys.load(null, null);
        keys.setKeyEntry("signer", signerKeys.getPrivate(), password,
                new java.security.cert.Certificate[]{signerCert, caCert});
        ByteArrayOutputStream p12 = new ByteArrayOutputStream();
        keys.store(p12, password);

        ByteArrayOutputStream plain = new ByteArrayOutputStream();
        try (PDDocument document = new PDDocument()) {
            document.addPage(new PDPage());
            document.save(plain);
        }
        SignatureTool tool = new SignatureTool();
        // The alias of the key, not of the certificate of the authority.
        String alias = tool.addKey(new ByteArrayInputStream(p12.toByteArray()), password);
        ByteArrayOutputStream signed = new ByteArrayOutputStream();
        try (PDDocument document = Loader.loadPDF(plain.toByteArray())) {
            tool.addSignature(document, alias, password);
            document.saveIncremental(signed);
        }
        byte[] bytes = signed.toByteArray();

        SignatureCheck.RootStore store = SignatureCheck.javaStore();
        SignatureCheck.Result trusted = SignatureCheck.check(bytes, null, store,
                new SignatureCheck.OwnCertificates(List.of(caCert), null, List.of()), null, false);
        Assertions.assertEquals(SignatureCheck.State.TRUSTED, trusted.state(), trusted.toString());
        SignatureCheck.Signature signature = trusted.signatures().get(0);
        Assertions.assertEquals("Erika Muster", signature.signer());
        Assertions.assertEquals(List.of(SignatureCheck.Source.OWN, SignatureCheck.Source.SIGNATURE),
                signature.chain().stream().map(SignatureCheck.Link::source).toList());

        SignatureCheck.Result untrusted = SignatureCheck.check(bytes, null, store,
                new SignatureCheck.OwnCertificates(List.of(), null, List.of()), null, false);
        Assertions.assertEquals(SignatureCheck.State.UNTRUSTED, untrusted.state(), untrusted.toString());

        // A changed byte of the content (the page dictionary near the start).
        byte[] changed = bytes.clone();
        int i = new String(changed, java.nio.charset.StandardCharsets.ISO_8859_1).indexOf("/MediaBox");
        changed[i + 1] = 'X';
        SignatureCheck.Result invalid = SignatureCheck.check(changed, null, store,
                new SignatureCheck.OwnCertificates(List.of(caCert), null, List.of()), null, false);
        Assertions.assertEquals(SignatureCheck.State.INVALID, invalid.state(), invalid.toString());
    }
}
