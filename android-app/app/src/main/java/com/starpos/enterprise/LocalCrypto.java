package com.starpos.enterprise;

import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.MGF1ParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;
import javax.crypto.spec.SecretKeySpec;

/**
 * Application-layer cryptography for the decentralized Business Admin local
 * server: RSA-OAEP (SHA-256) key wrapping plus AES-256-GCM authenticated
 * payload encryption. Every local request uses a fresh AES key + nonce and
 * an authenticated request id, so captures cannot be replayed or modified.
 */
public final class LocalCrypto {

    private static final String RSA_TRANSFORMATION =
        "RSA/ECB/OAEPWithSHA-256AndMGF1Padding";
    private static final String AES_TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_TAG_BITS = 128;

    private LocalCrypto() {
    }

    public static KeyPair generateRsaKeyPair() throws Exception {
        KeyPairGenerator generator =
            KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048, new SecureRandom());
        return generator.generateKeyPair();
    }

    public static String encodePublicKey(PublicKey key) {
        return Base64.encodeToString(key.getEncoded(), Base64.NO_WRAP);
    }

    public static String encodePrivateKey(PrivateKey key) {
        return Base64.encodeToString(key.getEncoded(), Base64.NO_WRAP);
    }

    public static PublicKey decodePublicKey(String encoded)
            throws Exception {
        byte[] bytes = Base64.decode(encoded, Base64.DEFAULT);
        return KeyFactory.getInstance("RSA").generatePublic(
            new X509EncodedKeySpec(bytes)
        );
    }

    public static PrivateKey decodePrivateKey(String encoded)
            throws Exception {
        byte[] bytes = Base64.decode(encoded, Base64.DEFAULT);
        return KeyFactory.getInstance("RSA").generatePrivate(
            new PKCS8EncodedKeySpec(bytes)
        );
    }

    private static OAEPParameterSpec oaepSpec() {
        return new OAEPParameterSpec(
            "SHA-256", "MGF1", MGF1ParameterSpec.SHA256,
            PSource.PSpecified.DEFAULT
        );
    }

    public static byte[] rsaEncrypt(PublicKey publicKey, byte[] data)
            throws Exception {
        Cipher cipher = Cipher.getInstance(RSA_TRANSFORMATION);
        cipher.init(Cipher.ENCRYPT_MODE, publicKey, oaepSpec());
        return cipher.doFinal(data);
    }

    public static byte[] rsaDecrypt(PrivateKey privateKey, byte[] data)
            throws Exception {
        Cipher cipher = Cipher.getInstance(RSA_TRANSFORMATION);
        cipher.init(Cipher.DECRYPT_MODE, privateKey, oaepSpec());
        return cipher.doFinal(data);
    }

    public static byte[] randomBytes(int length) {
        byte[] bytes = new byte[length];
        new SecureRandom().nextBytes(bytes);
        return bytes;
    }

    public static byte[] aesEncrypt(
        byte[] key,
        byte[] iv,
        byte[] plaintext,
        byte[] aad
    ) throws Exception {
        Cipher cipher = Cipher.getInstance(AES_TRANSFORMATION);
        cipher.init(
            Cipher.ENCRYPT_MODE,
            new SecretKeySpec(key, "AES"),
            new GCMParameterSpec(GCM_TAG_BITS, iv)
        );
        if (aad != null && aad.length > 0) {
            cipher.updateAAD(aad);
        }
        return cipher.doFinal(plaintext);
    }

    public static byte[] aesDecrypt(
        byte[] key,
        byte[] iv,
        byte[] ciphertext,
        byte[] aad
    ) throws Exception {
        Cipher cipher = Cipher.getInstance(AES_TRANSFORMATION);
        cipher.init(
            Cipher.DECRYPT_MODE,
            new SecretKeySpec(key, "AES"),
            new GCMParameterSpec(GCM_TAG_BITS, iv)
        );
        if (aad != null && aad.length > 0) {
            cipher.updateAAD(aad);
        }
        return cipher.doFinal(ciphertext);
    }

    public static String b64(byte[] bytes) {
        return Base64.encodeToString(bytes, Base64.NO_WRAP);
    }

    public static byte[] unb64(String value) {
        return Base64.decode(value == null ? "" : value, Base64.DEFAULT);
    }

    public static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] out = digest.digest(
                (value == null ? "" : value)
                    .getBytes(StandardCharsets.UTF_8)
            );
            StringBuilder sb = new StringBuilder(out.length * 2);
            for (byte b : out) {
                sb.append(String.format(java.util.Locale.US, "%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    public static String randomId() {
        return b64(randomBytes(24)).replace("+", "-")
            .replace("/", "_").replace("=", "");
    }
}
