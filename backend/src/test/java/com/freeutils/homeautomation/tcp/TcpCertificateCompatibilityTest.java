package com.freeutils.homeautomation.tcp;

import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.math.BigInteger;
import java.nio.file.Files;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.cert.X509Certificate;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TcpCertificateCompatibilityTest {

    @Test
    void p256ChainIsCompatible() throws Exception {
        File cert = writeSelfSigned("p256", generateEcKeyPair("secp256r1"));
        assertTrue(TcpCertificateCompatibility.findIssues(cert).isEmpty());
    }

    @Test
    void rsaChainIsCompatible() throws Exception {
        File cert = writeSelfSigned("rsa", generateRsaKeyPair());
        assertTrue(TcpCertificateCompatibility.findIssues(cert).isEmpty());
    }

    @Test
    void p384ChainIsFlaggedIncompatible() throws Exception {
        File cert = writeSelfSigned("p384", generateEcKeyPair("secp384r1"));
        List<String> issues = TcpCertificateCompatibility.findIssues(cert);
        assertFalse(issues.isEmpty(), issues::toString);
        assertTrue(issues.stream().anyMatch(s -> s.toLowerCase().contains("bearssl") && s.toLowerCase().contains("384")),
                () -> "expected P-384 incompatibility, got: " + issues);
    }

    private static KeyPair generateEcKeyPair(String curve) throws Exception {
        KeyPairGenerator kp = KeyPairGenerator.getInstance("EC");
        kp.initialize(new ECGenParameterSpec(curve));
        return kp.generateKeyPair();
    }

    private static KeyPair generateRsaKeyPair() throws Exception {
        KeyPairGenerator kp = KeyPairGenerator.getInstance("RSA");
        kp.initialize(2048);
        return kp.generateKeyPair();
    }

    private static File writeSelfSigned(String label, KeyPair kp) throws Exception {
        X500Name subject = new X500Name("CN=" + label);
        Date notBefore = new Date(System.currentTimeMillis() - 60_000L);
        Date notAfter = new Date(System.currentTimeMillis() + 86_400_000L);
        JcaX509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(
                subject, BigInteger.valueOf(System.currentTimeMillis()), notBefore, notAfter, subject, kp.getPublic());
        String signer = kp.getPublic() instanceof java.security.interfaces.ECPublicKey
                ? "SHA256withECDSA" : "SHA256withRSA";
        X509Certificate cert = new JcaX509CertificateConverter().getCertificate(
                builder.build(new JcaContentSignerBuilder(signer).build(kp.getPrivate())));
        File f = Files.createTempFile("tcp-cert-" + label, ".pem").toFile();
        f.deleteOnExit();
        Files.writeString(f.toPath(), pem("CERTIFICATE", cert.getEncoded()));
        return f;
    }

    private static String pem(String label, byte[] der) {
        String b64 = Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(der);
        return "-----BEGIN " + label + "-----\n" + b64 + "\n-----END " + label + "-----\n";
    }
}
