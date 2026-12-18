package com.freeutils.homeautomation.ota;

import org.springframework.stereotype.Component;

import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.interfaces.RSAPrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;

/**
 * Signs firmware images with a server-protected RSA-2048 (or stronger) private key.
 *
 * The signature is a standard SHA256withRSA PKCS#1 v1.5 signature over the
 * firmware bytes. This is exactly the format verified by BearSSL's
 * SigningVerifier when the matching public key is embedded in ESP8266 firmware.
 */
@Component
public class FirmwareSigner {

    private static final String SIGNATURE_ALGORITHM = "SHA256withRSA";
    private static final String KEY_ALGORITHM = "RSA";
    private static final int MIN_KEY_BITS = 2048;

    private final PrivateKey privateKey;

    public FirmwareSigner(@org.springframework.beans.factory.annotation.Value("${app.ota.signing-private-key:}") String privateKeyPem) {
        this.privateKey = loadPrivateKey(privateKeyPem);
    }

    public boolean isConfigured() {
        return privateKey != null;
    }

    /**
     * Signs the raw firmware image and returns a Base64-encoded PKCS#1 v1.5
     * signature suitable for ESP8266 Updater signature verification.
     */
    public String signFirmware(byte[] firmware) {
        if (privateKey == null) {
            throw new IllegalStateException("OTA signing key is not configured");
        }
        if (firmware == null || firmware.length == 0) {
            throw new IllegalArgumentException("Firmware image is required");
        }
        try {
            Signature signer = Signature.getInstance(SIGNATURE_ALGORITHM);
            signer.initSign(privateKey);
            signer.update(firmware);
            return Base64.getEncoder().encodeToString(signer.sign());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Firmware signing failed", e);
        }
    }

    private static PrivateKey loadPrivateKey(String pemOrBase64) {
        if (pemOrBase64 == null || pemOrBase64.isBlank()) return null;
        String normalized = pemOrBase64
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replace("-----BEGIN RSA PRIVATE KEY-----", "")
                .replace("-----END RSA PRIVATE KEY-----", "")
                .replaceAll("\\s", "");
        try {
            byte[] der = Base64.getDecoder().decode(normalized);
            PrivateKey key = KeyFactory.getInstance(KEY_ALGORITHM).generatePrivate(new PKCS8EncodedKeySpec(der));
            if (!(key instanceof RSAPrivateKey) || ((RSAPrivateKey) key).getModulus().bitLength() < MIN_KEY_BITS) {
                throw new IllegalArgumentException("OTA signing key must be RSA-2048 or stronger");
            }
            return key;
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("Invalid app.ota.signing-private-key (expected PKCS#8 RSA private key, 2048+ bits)", e);
        }
    }
}
