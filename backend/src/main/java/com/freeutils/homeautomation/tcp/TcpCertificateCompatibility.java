package com.freeutils.homeautomation.tcp;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.ECPublicKey;
import java.security.interfaces.RSAPublicKey;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Checks a PEM certificate chain for algorithms the ESP8266 BearSSL client cannot process.
 *
 * <p>The ESP8266 core 3.30102.0 bundles a BearSSL whose default EC implementation
 * ({@code br_ec_all_m15/m31}) only supports NIST P-256 (and Curve25519). ECDSA P-384/P-521
 * parameters exist in the tree but their arithmetic is not linked in, so a P-384 certificate
 * chain stalls/fails on the ESP even though OpenSSL (macOS/Ubuntu) can process it. RSA and
 * P-256 are supported.</p>
 *
 * <p>This helper is diagnostic only: it never changes TLS behavior and returns issues so the
 * caller can log a clear warning at startup.</p>
 */
final class TcpCertificateCompatibility {
    private TcpCertificateCompatibility() {}

    static List<String> findIssues(File certFile) {
        List<String> issues = new ArrayList<>();
        if (certFile == null || !certFile.isFile()) {
            return issues;
        }
        try (InputStream in = new FileInputStream(certFile)) {
            Collection<? extends Certificate> certs =
                    CertificateFactory.getInstance("X.509").generateCertificates(in);
            for (Certificate cert : certs) {
                if (!(cert instanceof X509Certificate x509)) {
                    continue;
                }
                if (x509.getPublicKey() instanceof RSAPublicKey) {
                    continue; // RSA is supported by BearSSL
                }
                if (x509.getPublicKey() instanceof ECPublicKey ec) {
                    // Identify the curve by field size: P-256=256, P-384=384, P-521=521 bits.
                    int bits = ec.getParams().getCurve().getField() instanceof java.security.spec.ECFieldFp fp
                            ? fp.getP().bitLength() : -1;
                    if (bits == 256) {
                        continue; // P-256 supported by ESP8266 BearSSL
                    }
                    String curveName = bits == 384 ? "P-384" : bits == 521 ? "P-521" : bits + "-bit EC";
                    issues.add("ECDSA certificate uses " + curveName + " (subject="
                            + x509.getSubjectX500Principal() + "), which ESP8266 BearSSL does not support; "
                            + "use P-256 (secp256r1/prime256v1) or RSA.");
                    continue;
                }
                issues.add("Unsupported public key type '" + x509.getPublicKey().getAlgorithm()
                        + "' in certificate subject=" + x509.getSubjectX500Principal());
            }
        } catch (Exception e) {
            issues.add("Could not parse certificate chain for ESP compatibility check: "
                    + e.getClass().getSimpleName());
        }
        return issues;
    }
}
