package com.shlok.vaultlite;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKey;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public class UploadManager {

    public static void performUpload(Context context) {
        try {
            MasterKey key = new MasterKey.Builder(context)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build();

            SharedPreferences securePrefs = EncryptedSharedPreferences.create(
                    context, "vault_prefs", key,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            );

            Map<String, ?> allPrefs = securePrefs.getAll();
            for (Map.Entry<String, ?> entry : allPrefs.entrySet()) {
                String keyName = entry.getKey();
                if (!keyName.startsWith("vault_session_")) continue;

                Log.d("VaultLite", "Uploading for session: " + keyName);

                String value = (String) entry.getValue();
                if (value == null || value.trim().isEmpty()) continue;

                String[] fileSessionPairs = value.split("###");

                for (String pair : fileSessionPairs) {
                    String[] parts = pair.split("\\|");
                    if (parts.length != 2) continue;

                    File file = new File(parts[0]);
                    String sessionUrl = parts[1];

                    if (!file.exists()) {
                        Log.w("VaultLite", "File not found: " + parts[0]);
                        continue;
                    }

                    uploadFileInChunks(file, sessionUrl);
                }
            }

        } catch (Exception e) {
            Log.e("VaultLite", "Upload error", e);
        }
    }

    private static void uploadFileInChunks(File file, String sessionUrl) {
        try {
            HttpURLConnection conn = (HttpURLConnection) new URL(sessionUrl).openConnection();
            conn.setDoOutput(true);
            conn.setRequestMethod("PUT");
            conn.setRequestProperty("Content-Type", "application/octet-stream");
            conn.setRequestProperty("Content-Range", "bytes 0-" + (file.length() - 1) + "/" + file.length());
            conn.setFixedLengthStreamingMode(file.length());

            try (BufferedOutputStream out = new BufferedOutputStream(conn.getOutputStream());
                 FileInputStream in = new FileInputStream(file)) {

                byte[] buffer = new byte[1024 * 256]; // 256 KB
                int bytesRead;
                while ((bytesRead = in.read(buffer)) != -1) {
                    out.write(buffer, 0, bytesRead);
                }
                out.flush();
            }

            int code = conn.getResponseCode();
            Log.d("VaultLite", "Upload response: " + code);

            if (code == 200 || code == 201) {
                Log.d("VaultLite", "Upload successful: " + file.getName());
            } else {
                Log.w("VaultLite", "Upload failed with HTTP code: " + code);
            }

        } catch (Exception e) {
            Log.e("VaultLite", "Chunked upload failed", e);
        }
    }
}
