package com.starpos.enterprise;

import java.security.MessageDigest;
import java.security.SecureRandom;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * PBKDF2-HMAC-SHA256 password hashing with per-account random salt.
 * Plain passwords are never stored anywhere.
 */
public final class PasswordHasher {

    private static final String ALGORITHM = "PBKDF2WithHmacSHA256";
    private static final int ITERATIONS = 120000;
    private static final int KEY_LENGTH_BITS = 256;
    private static final int SALT_BYTES = 16;

    private PasswordHasher() {
    }

    public static String newSalt() {
        byte[] salt = new byte[SALT_BYTES];
        new SecureRandom().nextBytes(salt);
        return toHex(salt);
    }

    public static String hash(String password, String saltHex) {
        if (password == null || saltHex == null) {
            throw new IllegalArgumentException("Password and salt required");
        }

        try {
            PBEKeySpec spec = new PBEKeySpec(
                password.toCharArray(),
                fromHex(saltHex),
                ITERATIONS,
                KEY_LENGTH_BITS
            );

            SecretKeyFactory factory = SecretKeyFactory
                .getInstance(ALGORITHM);

            byte[] hash = factory.generateSecret(spec).getEncoded();
            spec.clearPassword();

            return toHex(hash);

        } catch (Exception e) {
            throw new IllegalStateException("Password hashing failed", e);
        }
    }

    public static boolean verify(
        String password,
        String saltHex,
        String expectedHash
    ) {
        if (password == null || saltHex == null || expectedHash == null) {
            return false;
        }

        String actual = hash(password, saltHex);

        return MessageDigest.isEqual(
            actual.getBytes(java.nio.charset.StandardCharsets.UTF_8),
            expectedHash.getBytes(java.nio.charset.StandardCharsets.UTF_8)
        );
    }

    public static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] out = digest.digest(
                value.getBytes(java.nio.charset.StandardCharsets.UTF_8)
            );
            return toHex(out);
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    public static String randomToken() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return toHex(bytes);
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format(java.util.Locale.US, "%02x", b));
        }
        return sb.toString();
    }

    private static byte[] fromHex(String hex) {
        int length = hex.length();
        byte[] out = new byte[length / 2];
        for (int i = 0; i < length; i += 2) {
            out[i / 2] = (byte) (
                (Character.digit(hex.charAt(i), 16) << 4) +
                Character.digit(hex.charAt(i + 1), 16)
            );
        }
        return out;
    }
}
