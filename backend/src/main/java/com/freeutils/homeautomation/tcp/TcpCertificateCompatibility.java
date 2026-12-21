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
 * Checks a PEM certificate chain for problems that would make it unusable for the ESP8266
 * or that would make Netty serve the wrong certificate.
 *
 * <p>ESP8266/core 3.30102.0 bundles BearSSL whose default EC implementation
 * ({@code br_ec_all_m15/m31}) only supports NIST P-256 (and Curve25519). ECDSA P-384/P-521
 * parameters exist in the tree but their arithmetic is not linked in, so a P-384 chain
 * stalls/fails on the ESP even though OpenSSL (macOS/Ubuntu) can process it. RSA and P-256
 * are supported. The ESP8266 also cannot fetch missing intermediates via AIA, so the served
 * PEM must be a complete, leaf-first chain.</p>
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
        List<X509Certificate> certs;
        try (InputStream in = new FileInputStream(certFile)) {
            Collection<? extends Certificate> parsed =
                    CertificateFactory.getInstance("X.509").generateCertificates(in);
            certs = new ArrayList<>();
            for (Certificate cert : parsed) {
                if (cert instanceof X509Certificate x509) {
                    certs.add(x509);
                }
            }
        } catch (Exception e) {
            issues.add("Could not parse certificate chain for ESP compatibility check: "
                    + e.getClass().getSimpleName());
            return issues;
        }

        if (certs.isEmpty()) {
            issues.add("No certificates found in TCP certificate file.");
            return issues;
        }

        for (X509Certificate cert : certs) {
            if (cert.getPublicKey() instanceof RSAPublicKey) {
                continue; // RSA is supported by BearSSL
            }
            if (cert.getPublicKey() instanceof ECPublicKey ec) {
                // Identify the curve by field size: P-256=256, P-384=384, P-521=521 bits.
                int bits = ec.getParams().getCurve().getField() instanceof java.security.spec.ECFieldFp fp
                        ? fp.getP().bitLength() : -1;
                if (bits == 256) {
                    continue; // P-256 supported by ESP8266 BearSSL
                }
                String curveName = bits == 384 ? "P-384" : bits == 521 ? "P-521" : bits + "-bit EC";
                issues.add("ECDSA certificate uses " + curveName + " (subject="
                        + cert.getSubjectX500Principal() + "), which ESP8266 BearSSL does not support; "
                        + "use P-256 (secp256r1/prime256v1) or RSA.");
                continue;
            }
            issues.add("Unsupported public key type '" + cert.getPublicKey().getAlgorithm()
                    + "' in certificate subject=" + cert.getSubjectX500Principal());
        }

        if (certs.size() == 1) {
            X509Certificate only = certs.get(0);
            if (!only.getSubjectX500Principal().equals(only.getIssuerX500Principal())) {
                issues.add("Certificate file contains only the leaf certificate; include the full "
                        + "intermediate chain (fullchain PEM). The ESP8266 cannot fetch missing "
                        + "intermediates via AIA.");
            }
            return issues;
        }

        if (!isLeafFirst(certs)) {
            issues.add("Certificate chain is not a valid leaf-first chain (issuer of certificate[i] "
                    + "does not match subject of certificate[i+1]). Netty serves the first certificate "
                    + "as the leaf; provide a fullchain PEM ordered leaf-first.");
        }
        return issues;
    }

    private static boolean isLeafFirst(List<X509Certificate> certs) {
        for (int i = 0; i < certs.size() - 1; i++) {
            if (!certs.get(i).getIssuerX500Principal().equals(certs.get(i + 1).getSubjectX500Principal())) {
                return false;
            }
        }
        return true;
    }
}
