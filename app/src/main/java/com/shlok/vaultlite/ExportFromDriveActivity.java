package com.shlok.vaultlite;

import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.gms.auth.GoogleAuthUtil;
import com.google.android.gms.auth.api.signin.*;
import com.google.android.gms.common.api.Scope;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.*;

public class ExportFromDriveActivity extends AppCompatActivity {

    private static final int RC_SIGN_IN = 9001;
    private GoogleSignInAccount account;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        GoogleSignInOptions gso = new GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                .requestEmail()
                .requestScopes(new Scope("https://www.googleapis.com/auth/drive.readonly"))
                .build();  // ✅ no .setAccountName()

        // 🔁 Force re-pick by signing out first
        GoogleSignIn.getClient(this, gso).signOut().addOnCompleteListener(task -> {
            Intent signInIntent = GoogleSignIn.getClient(this, gso).getSignInIntent();
            startActivityForResult(signInIntent, RC_SIGN_IN);
        });
    }

    @Override
    protected void onActivityResult(int reqCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(reqCode, resultCode, data);
        if (reqCode == RC_SIGN_IN) {
            try {
                account = GoogleSignIn.getSignedInAccountFromIntent(data).getResult();
                if (account != null) {
                    new Thread(() -> {
                        try {
                            String token = GoogleAuthUtil.getToken(
                                    this,
                                    account.getAccount(),
                                    "oauth2:https://www.googleapis.com/auth/drive.readonly"
                            );

                            String folderId = findFolderId(token);
                            if (folderId == null) {
                                runOnUiThread(() -> Toast.makeText(this, "Folder not found", Toast.LENGTH_LONG).show());
                                finish();
                                return;
                            }

                            Map<String, String> fileIdMap = listEncFiles(folderId, token);
                            if (fileIdMap.isEmpty()) {
                                runOnUiThread(() -> Toast.makeText(this, "No .enc files found", Toast.LENGTH_LONG).show());
                                finish();
                                return;
                            }

                            for (Map.Entry<String, String> entry : fileIdMap.entrySet()) {
                                downloadFile(entry.getKey(), entry.getValue(), token);
                            }

                            runOnUiThread(() -> {
                                Toast.makeText(this, "Files imported successfully", Toast.LENGTH_LONG).show();
                                finish();
                            });

                        } catch (Exception e) {
                            e.printStackTrace();
                            runOnUiThread(() -> Toast.makeText(this, "Error: " + e.getMessage(), Toast.LENGTH_LONG).show());
                            finish();
                        }
                    }).start();
                }
            } catch (Exception e) {
                Toast.makeText(this, "Sign-in failed", Toast.LENGTH_SHORT).show();
                finish();
            }
        }
    }

    private String findFolderId(String token) {
        try {
            URL url = new URL("https://www.googleapis.com/drive/v3/files?q=" +
                    "mimeType='application/vnd.google-apps.folder' and name='VaultLite_Emergency' and trashed=false" +
                    "&fields=files(id)");
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setRequestProperty("Authorization", "Bearer " + token);
            conn.setRequestProperty("Accept", "application/json");

            Scanner sc = new Scanner(conn.getInputStream());
            String response = sc.useDelimiter("\\A").next();
            sc.close();

            if (response.contains("\"id\":")) {
                return response.split("\"id\":")[1].split("\"")[1];
            }

        } catch (Exception e) {
            Log.e("VaultLite", "Folder search failed", e);
        }
        return null;
    }

    private Map<String, String> listEncFiles(String folderId, String token) {
        Map<String, String> result = new HashMap<>();
        try {
            String query = String.format(
                    "'%s' in parents and trashed=false and name contains '.enc'",
                    folderId
            );

            URL url = new URL("https://www.googleapis.com/drive/v3/files?q=" +
                    java.net.URLEncoder.encode(query, "UTF-8") +
                    "&fields=files(id,name)");

            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setRequestProperty("Authorization", "Bearer " + token);
            conn.setRequestProperty("Accept", "application/json");

            Scanner sc = new Scanner(conn.getInputStream());
            String response = sc.useDelimiter("\\A").next();
            sc.close();

            String[] parts = response.split("\\{");
            for (String part : parts) {
                if (part.contains("\"id\":") && part.contains("\"name\":")) {
                    String id = part.split("\"id\":")[1].split("\"")[1];
                    String name = part.split("\"name\":")[1].split("\"")[1];
                    result.put(name, id);
                }
            }

        } catch (Exception e) {
            Log.e("VaultLite", "File list failed", e);
        }
        return result;
    }

    private void downloadFile(String fileName, String fileId, String token) {
        try {
            URL url = new URL("https://www.googleapis.com/drive/v3/files/" + fileId + "?alt=media");
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setRequestProperty("Authorization", "Bearer " + token);

            File outFile = new File(getFilesDir(), fileName);
            if (outFile.exists()) return;  // Skip existing file

            try (InputStream in = conn.getInputStream(); FileOutputStream out = new FileOutputStream(outFile)) {
                byte[] buffer = new byte[4096];
                int len;
                while ((len = in.read(buffer)) != -1) {
                    out.write(buffer, 0, len);
                }
            }

        } catch (Exception e) {
            Log.e("VaultLite", "Download failed for " + fileName, e);
        }
    }
}
