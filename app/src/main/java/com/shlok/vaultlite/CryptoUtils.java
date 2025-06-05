package com.shlok.vaultlite;

import android.util.Base64;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.security.MessageDigest;
import javax.crypto.Cipher;
import javax.crypto.CipherInputStream;
import javax.crypto.CipherOutputStream;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

public class CryptoUtils {

    private static SecretKey getSecretKey(String password) throws Exception {
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        byte[] keyBytes = sha.digest(password.getBytes("UTF-8"));
        return new SecretKeySpec(keyBytes, "AES");
    }

    public static void decryptFile(File inputFile, File outputFile, String password) throws Exception {
        SecretKey secretKey = getSecretKey(password);

        Cipher cipher = Cipher.getInstance("AES");
        cipher.init(Cipher.DECRYPT_MODE, secretKey);

        try (FileInputStream fis = new FileInputStream(inputFile);
             CipherInputStream cis = new CipherInputStream(fis, cipher);
             FileOutputStream fos = new FileOutputStream(outputFile)) {

            byte[] buffer = new byte[1024];
            int bytesRead;
            while ((bytesRead = cis.read(buffer)) != -1) {
                fos.write(buffer, 0, bytesRead);
            }
        }
    }

    public static void encryptFile(File inputFile, File outputFile, String password, ProgressCallback callback) throws Exception {
        SecretKey key = getSecretKey(password);
        Cipher cipher = Cipher.getInstance("AES");
        cipher.init(Cipher.ENCRYPT_MODE, key);

        try (FileInputStream fis = new FileInputStream(inputFile);
             FileOutputStream fos = new FileOutputStream(outputFile);
             CipherOutputStream cos = new CipherOutputStream(fos, cipher)) {

            byte[] buffer = new byte[4096];
            int total = 0;
            int read;
            long fileSize = inputFile.length();

            while ((read = fis.read(buffer)) != -1) {
                cos.write(buffer, 0, read);
                total += read;

                int percent = (int) ((total * 100L) / fileSize);
                callback.onProgress(percent);
            }
        }
    }

    public static void decryptFileProgress(File inputFile, File outputFile, String password, ProgressCallback callback) throws Exception {
        SecretKey key = getSecretKey(password);
        Cipher cipher = Cipher.getInstance("AES");
        cipher.init(Cipher.DECRYPT_MODE, key);

        try (FileInputStream fis = new FileInputStream(inputFile);
             CipherInputStream cis = new CipherInputStream(fis, cipher);
             FileOutputStream fos = new FileOutputStream(outputFile)) {

            byte[] buffer = new byte[4096];
            int total = 0;
            int read;
            long fileSize = inputFile.length(); // use encrypted file size

            while ((read = cis.read(buffer)) != -1) {
                fos.write(buffer, 0, read);
                total += read;

                int percent = (int) ((total * 100L) / fileSize);
                callback.onProgress(percent);
            }
        }
    }


    public interface ProgressCallback {
        void onProgress(int percent);
    }

}
