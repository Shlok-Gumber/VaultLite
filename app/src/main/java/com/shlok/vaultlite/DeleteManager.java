package com.shlok.vaultlite;

import android.content.Context;
import android.util.Log;

import java.io.File;

public class DeleteManager {

    public static void deleteAllFiles(Context context) {
        File encryptedDir = context.getFilesDir(); // Correct directory

        if (encryptedDir.exists() && encryptedDir.isDirectory()) {
            File[] files = encryptedDir.listFiles();
            if (files != null && files.length > 0) {
                for (File file : files) {
                    boolean deleted = file.delete();
                    Log.d("VaultLite", "Deleting " + file.getName() + ": " + deleted);
                }
            } else {
                Log.d("VaultLite", "No files found to delete in: " + encryptedDir.getAbsolutePath());
            }
        } else {
            Log.d("VaultLite", "Encrypted directory not found: " + encryptedDir.getAbsolutePath());
        }
    }
}
