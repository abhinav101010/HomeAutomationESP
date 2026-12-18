package com.freeutils.homeautomation.ota;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FirmwareSignerTest {

    @Test
    void signsFirmwareWithRsaPkcs1V15() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keyPair = generator.generateKeyPair();

        String pem = "-----BEGIN PRIVATE KEY-----\n"
                + Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(keyPair.getPrivate().getEncoded())
                + "\n-----END PRIVATE KEY-----";
        FirmwareSigner signer = new FirmwareSigner(pem);
        assertTrue(signer.isConfigured());

        byte[] firmware = "firmware image bytes".getBytes(StandardCharsets.UTF_8);
        String encoded = signer.signFirmware(firmware);
        byte[] signature = Base64.getDecoder().decode(encoded);

        // 2048-bit RSA signatures are 256 bytes, matching SigningVerifier::length().
        org.junit.jupiter.api.Assertions.assertEquals(256, signature.length);

        Signature verifier = Signature.getInstance("SHA256withRSA");
        verifier.initVerify(keyPair.getPublic());
        verifier.update(firmware);
        assertTrue(verifier.verify(signature));
    }

    @Test
    void missingKeyDisablesSigning() {
        FirmwareSigner signer = new FirmwareSigner("");
        assertFalse(signer.isConfigured());
    }
}
