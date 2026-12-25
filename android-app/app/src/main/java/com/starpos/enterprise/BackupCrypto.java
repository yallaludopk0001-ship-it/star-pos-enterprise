package com.starpos.enterprise;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

import javax.crypto.Cipher;
import javax.crypto.CipherInputStream;
import javax.crypto.CipherOutputStream;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Authenticated encryption (AES-256-GCM) for Google Drive backup files.
 *
 * The encryption key is derived with PBKDF2 from the activated Business or
 * Employee license key, which is known both on the original device and on a
 * licensed replacement device.  This lets a replacement device restore its
 * encrypted Drive backup after authenticating the same license, without
 * shipping any key or plaintext credential to Google Drive.  Legacy plain
 * backups remain readable for backward compatibility.
 */
public final class BackupCrypto {

    private static final byte[] MAGIC =
            "STARPOSENC1\n".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] PBKDF_SALT =
            "STAR_POS_BACKUP_V1".getBytes(StandardCharsets.UTF_8);
    private static final int ITERATIONS = 120000;
    private static final int KEY_BITS = 256;
    private static final int IV_BYTES = 12;
    private static final int BUFFER = 64 * 1024;
    private static final String FALLBACK_SECRET =
            "STAR_POS_ENTERPRISE_BACKUP_FALLBACK_V1";

    private BackupCrypto() {
    }

    private static String licenseSecret(Context context) {
        if (context == null) {
            return FALLBACK_SECRET;
        }
        Context app = context.getApplicationContext();
        try {
            String appType = app.getString(R.string.app_type);
            if ("business".equals(appType)) {
                String key = LocalServerConfig.getBusinessLicenseKey(app);
                if (key == null || key.trim().isEmpty()) {
                    SharedPreferences license = app.getSharedPreferences(
                            "STAR_POS_LICENSE", Context.MODE_PRIVATE
                    );
                    key = license.getString("license_key", "");
                }
                if (key != null && !key.trim().isEmpty()) {
                    return "BUSINESS:" + key.trim().toUpperCase(
                            java.util.Locale.US
                    );
                }
            } else if ("employee".equals(appType)) {
                String key = EmployeeActivationStore.getLicenseKey(app);
                if (key != null && !key.trim().isEmpty()) {
                    return "EMPLOYEE:" + key.trim().toUpperCase(
                            java.util.Locale.US
                    );
                }
            }
        } catch (Exception ignored) {
        }
        String username = SyncManager.getServerUsername(app);
        if (username != null && !username.trim().isEmpty()) {
            return "OWNER:" + username.trim();
        }
        return FALLBACK_SECRET;
    }

    public static byte[] deriveKey(Context context) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(
                licenseSecret(context).toCharArray(),
                PBKDF_SALT,
                ITERATIONS,
                KEY_BITS
        );
        try {
            SecretKeyFactory factory = SecretKeyFactory.getInstance(
                    "PBKDF2WithHmacSHA256"
            );
            return factory.generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
        }
    }

    public static boolean isEncrypted(File file) {
        if (file == null || !file.exists() || !file.isFile()) {
            return false;
        }
        try (InputStream in = new FileInputStream(file)) {
            byte[] head = new byte[MAGIC.length];
            int read = 0;
            while (read < head.length) {
                int n = in.read(head, read, head.length - read);
                if (n < 0) {
                    return false;
                }
                read += n;
            }
            for (int i = 0; i < MAGIC.length; i++) {
                if (head[i] != MAGIC[i]) {
                    return false;
                }
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static void copy(InputStream input, OutputStream output)
            throws IOException {
        byte[] buffer = new byte[BUFFER];
        int read;
        while ((read = input.read(buffer)) != -1) {
            output.write(buffer, 0, read);
        }
    }

    public static void encryptFile(
            Context context,
            File input,
            File output
    ) throws Exception {
        if (input == null || !input.exists() || input.length() <= 0) {
            throw new IOException("Backup file missing or empty.");
        }
        if (output == null) {
            throw new IOException("Encrypted output path missing.");
        }
        File parent = output.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Cannot create encrypted backup folder.");
        }
        byte[] key = deriveKey(context);
        byte[] iv = LocalCrypto.randomBytes(IV_BYTES);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(
                Cipher.ENCRYPT_MODE,
                new SecretKeySpec(key, "AES"),
                new GCMParameterSpec(128, iv)
        );
        cipher.updateAAD(MAGIC);

        try (FileOutputStream raw = new FileOutputStream(output)) {
            raw.write(MAGIC);
            raw.write(iv);
            raw.flush();
            try (OutputStream encrypted =
                         new CipherOutputStream(
                                 new BufferedOutputStream(raw), cipher);
                 InputStream in =
                         new BufferedInputStream(new FileInputStream(input))) {
                copy(in, encrypted);
                encrypted.flush();
            }
            raw.getFD().sync();
        }
        if (!output.exists() || output.length() <= MAGIC.length + IV_BYTES) {
            throw new IOException("Encrypted backup was not written.");
        }
    }

    public static void decryptFile(
            Context context,
            File encrypted,
            File output
    ) throws Exception {
        if (encrypted == null || !encrypted.exists()
                || encrypted.length() <= MAGIC.length + IV_BYTES) {
            throw new IOException("Encrypted backup is missing or empty.");
        }
        if (!isEncrypted(encrypted)) {
            throw new IOException("Not a STAR POS encrypted backup.");
        }
        if (output == null) {
            throw new IOException("Decrypted output path missing.");
        }
        File parent = output.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Cannot create restore folder.");
        }
        byte[] key = deriveKey(context);
        try (InputStream raw =
                     new BufferedInputStream(new FileInputStream(encrypted))) {
            byte[] magic = new byte[MAGIC.length];
            byte[] iv = new byte[IV_BYTES];
            readFully(raw, magic);
            readFully(raw, iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(
                    Cipher.DECRYPT_MODE,
                    new SecretKeySpec(key, "AES"),
                    new GCMParameterSpec(128, iv)
            );
            cipher.updateAAD(MAGIC);
            try (CipherInputStream decrypted =
                         new CipherInputStream(
                                 new BufferedInputStream(raw), cipher);
                 OutputStream out =
                         new BufferedOutputStream(
                                 new FileOutputStream(output))) {
                copy(decrypted, out);
                out.flush();
            }
        } catch (Exception e) {
            if (output.exists()) {
                output.delete();
            }
            throw new IOException(
                    "Encrypted backup authentication failed: "
                            + (e.getMessage() == null
                            ? e.getClass().getSimpleName() : e.getMessage()),
                    e
            );
        }
        if (!output.exists() || output.length() <= 0) {
            if (output.exists()) {
                output.delete();
            }
            throw new IOException("Decrypted backup is empty.");
        }
    }

    private static void readFully(InputStream in, byte[] target)
            throws IOException {
        int offset = 0;
        while (offset < target.length) {
            int n = in.read(target, offset, target.length - offset);
            if (n < 0) {
                throw new IOException("Truncated encrypted backup header.");
            }
            offset += n;
        }
    }

    /**
     * Creates a temporary encrypted copy for Google Drive upload.  Caller
     * deletes the returned file after upload.
     */
    public static File createEncryptedUploadCopy(
            Context context,
            File backupFile
    ) throws Exception {
        if (context == null) {
            throw new IOException("Context unavailable.");
        }
        File folder = new File(
                context.getApplicationContext().getCacheDir(),
                "STAR_POS_UPLOAD_ENCRYPTED"
        );
        if (!folder.exists() && !folder.mkdirs()) {
            throw new IOException("Upload cache folder unavailable.");
        }
        File encrypted = new File(folder, backupFile.getName() + ".enc");
        if (encrypted.exists()) {
            encrypted.delete();
        }
        encryptFile(context, backupFile, encrypted);
        return encrypted;
    }

    /**
     * Decrypts a downloaded Drive backup when encrypted, or copies a legacy
     * plain .db backup unchanged so older backups remain restorable.
     */
    public static File decryptDownloaded(
            Context context,
            File downloaded,
            File output
    ) throws Exception {
        if (output.exists()) {
            output.delete();
        }
        if (isEncrypted(downloaded)) {
            decryptFile(context, downloaded, output);
        } else {
            try (InputStream in =
                         new BufferedInputStream(new FileInputStream(downloaded));
                 OutputStream out =
                         new BufferedOutputStream(new FileOutputStream(output))) {
                copy(in, out);
                out.flush();
            }
        }
        return output;
    }
}
