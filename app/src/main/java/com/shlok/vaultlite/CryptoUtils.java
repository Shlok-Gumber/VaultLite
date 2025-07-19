package com.shlok.vaultlite;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.security.spec.KeySpec;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.CipherInputStream;
import javax.crypto.CipherOutputStream;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

public class CryptoUtils {

    private static final int SALT_LENGTH = 16;                // bytes
    private static final int IV_LENGTH = 16;                  // bytes (AES block size)
    private static final int PBKDF2_ITERATIONS = 10_000;      // tune as needed
    private static final int KEY_LENGTH = 256;                // bits
    private static final String HEADER_STRING = "VaultLite";
    private static final byte[] HEADER_BYTES = HEADER_STRING.getBytes(StandardCharsets.UTF_8);

    private static SecretKey getSecretKey(String password, byte[] salt) throws Exception {
        SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
        KeySpec spec = new PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_LENGTH);
        byte[] keyBytes = factory.generateSecret(spec).getEncoded();
        return new SecretKeySpec(keyBytes, "AES");
    }

    public static void encryptFile(File inputFile, File outputFile, String password, ProgressCallback callback) throws Exception {
        // Generate salt & IV
        byte[] salt = new byte[SALT_LENGTH];
        byte[] iv = new byte[IV_LENGTH];
        SecureRandom random = new SecureRandom();
        random.nextBytes(salt);
        random.nextBytes(iv);

        SecretKey key = getSecretKey(password, salt);
        Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
        cipher.init(Cipher.ENCRYPT_MODE, key, new IvParameterSpec(iv));

        try (FileInputStream fis = new FileInputStream(inputFile);
             FileOutputStream fos = new FileOutputStream(outputFile)) {

            // 1️⃣  Write salt and IV in cleartext (not secret)
            fos.write(salt);
            fos.write(iv);

            // 2️⃣  Wrap stream with cipher and write header + file data
            try (CipherOutputStream cos = new CipherOutputStream(fos, cipher)) {
                // Header
                cos.write(HEADER_BYTES);

                byte[] buffer = new byte[4096];
                int total = 0;
                int read;
                long fileSize = inputFile.length();

                while ((read = fis.read(buffer)) != -1) {
                    cos.write(buffer, 0, read);
                    total += read;
                    if (callback != null && fileSize > 0) {
                        int percent = (int) ((total * 100L) / fileSize);
                        callback.onProgress(percent);
                    }
                }
            }
        }
    }

    public static void decryptFile(File inputFile, File outputFile, String password, ProgressCallback callback) throws Exception {
        // Open source file and read salt & IV
        try (FileInputStream fis = new FileInputStream(inputFile)) {
            byte[] salt = new byte[SALT_LENGTH];
            byte[] iv = new byte[IV_LENGTH];

            if (fis.read(salt) != SALT_LENGTH || fis.read(iv) != IV_LENGTH) {
                throw new SecurityException("Invalid encrypted file format");
            }

            SecretKey key = getSecretKey(password, salt);
            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            cipher.init(Cipher.DECRYPT_MODE, key, new IvParameterSpec(iv));

            try (CipherInputStream cis = new CipherInputStream(fis, cipher)) {
                // 1️⃣  Verify header
                byte[] headerCheck = new byte[HEADER_BYTES.length];
                int headerRead = cis.read(headerCheck);
                if (headerRead != HEADER_BYTES.length || !Arrays.equals(headerCheck, HEADER_BYTES)) {
                    throw new SecurityException("Wrong password or corrupted file");
                }

                // 2️⃣  If header OK, start writing plaintext to dst file
                try (FileOutputStream fos = new FileOutputStream(outputFile)) {
                    byte[] buffer = new byte[4096];
                    int total = 0;
                    int read;
                    // Estimate plaintext size (encrypted size minus salt+iv)
                    long encryptedSize = Math.max(1, inputFile.length() - SALT_LENGTH - IV_LENGTH);

                    while ((read = cis.read(buffer)) != -1) {
                        fos.write(buffer, 0, read);
                        total += read;
                        if (callback != null) {
                            int percent = (int) ((total * 100L) / encryptedSize);
                            callback.onProgress(Math.min(100, percent));
                        }
                    }
                }
            }
        }
    }

    public interface ProgressCallback {
        void onProgress(int percent);
    }

    public static File decryptToTempFile(File inputFile, String password, Context context) throws Exception {
        File tempFile = File.createTempFile("vaultlite_decrypted_", ".tmp", context.getCacheDir());
        decryptFile(inputFile, tempFile, password, null); // no progress callback needed here
        return tempFile;
    }


}
