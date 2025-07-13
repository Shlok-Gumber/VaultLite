package com.shlok.vaultlite;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.util.Base64;
import android.util.Log;
import android.view.View;
import android.widget.*;

import androidx.appcompat.app.AppCompatActivity;
import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKey;

import com.google.android.gms.auth.GoogleAuthUtil;
import com.google.android.gms.auth.api.signin.*;
import com.google.android.gms.common.api.Scope;

import java.io.File;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

public class EmergencySetupActivity extends AppCompatActivity {

    private static final int RC_SIGN_IN = 1001;
    private GoogleSignInAccount account;
    private String driveFolderId;

    private ListView fileListView;
    private ArrayAdapter<String> adapter;
    private final ArrayList<String> encryptedFiles = new ArrayList<>();
    private final HashSet<String> selectedFiles = new HashSet<>();

    private SharedPreferences securePrefs;
    private TextView tvFolder, tvGmail;
    private boolean isFirstTime = true;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_emergency_setup);

        fileListView = findViewById(R.id.lv_file_list);
        tvFolder = findViewById(R.id.tv_folder);
        tvGmail = findViewById(R.id.tv_gmail);
        Button btnPick = findViewById(R.id.btn_pick_drive);
        Button btnSave = findViewById(R.id.btn_save);
        EditText etPwd = findViewById(R.id.et_password);
        EditText etConf = findViewById(R.id.et_confirm);
        Button savePwd = findViewById(R.id.btn_save_password);
        Button btnTriggerUpload = findViewById(R.id.btn_trigger_upload);

        try {
            MasterKey key = new MasterKey.Builder(this)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build();

            securePrefs = EncryptedSharedPreferences.create(
                    this, "vault_prefs", key,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            );

            if (securePrefs.contains("emergency_pwd_hash")) {
                isFirstTime = false;
                etPwd.setVisibility(View.GONE);
                etConf.setVisibility(View.GONE);
                savePwd.setVisibility(View.GONE);
            } else {
                savePwd.setOnClickListener(v -> {
                    String p = etPwd.getText().toString().trim();
                    String c = etConf.getText().toString().trim();

                    if (p.isEmpty() || !p.equals(c)) {
                        Toast.makeText(this, "Passwords don't match", Toast.LENGTH_SHORT).show();
                        return;
                    }

                    try {
                        MessageDigest md = MessageDigest.getInstance("SHA-256");
                        String hash = Base64.encodeToString(md.digest(p.getBytes(StandardCharsets.UTF_8)), Base64.DEFAULT);
                        securePrefs.edit().putString("emergency_pwd_hash", hash).apply();
                        Toast.makeText(this, "Password saved", Toast.LENGTH_SHORT).show();
                        etPwd.setVisibility(View.GONE);
                        etConf.setVisibility(View.GONE);
                        savePwd.setVisibility(View.GONE);
                    } catch (Exception e) {
                        Toast.makeText(this, "Error saving password", Toast.LENGTH_SHORT).show();
                    }
                });
            }

        } catch (Exception e) {
            e.printStackTrace();
            return;
        }

        driveFolderId = securePrefs.getString("drive_folder_id", null);
        selectedFiles.addAll(securePrefs.getStringSet("selected_files", new HashSet<>()));

        GoogleSignInAccount lastSignedIn = GoogleSignIn.getLastSignedInAccount(this);
        if (driveFolderId != null && lastSignedIn != null) {
            account = lastSignedIn;

            tvGmail.setText("Signed in as: " + account.getEmail());
            tvFolder.setText("Google Drive ➜ VaultLite_Emergency");
            btnPick.setVisibility(View.GONE);
            loadEncryptedFiles();
        }

        btnPick.setOnClickListener(v -> {
            GoogleSignInOptions gso = new GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                    .requestEmail()
                    .requestScopes(new Scope("https://www.googleapis.com/auth/drive.file"))
                    .build();
            startActivityForResult(GoogleSignIn.getClient(this, gso).getSignInIntent(), RC_SIGN_IN);
        });

        btnSave.setOnClickListener(v -> {
            Set<String> updated = new HashSet<>();
            for (int i = 0; i < fileListView.getCount(); i++) {
                if (fileListView.isItemChecked(i)) {
                    updated.add(encryptedFiles.get(i));
                }
            }

            securePrefs.edit()
                    .putStringSet("selected_files", updated)
                    .putString("drive_folder_id", driveFolderId)
                    .apply();

            if (account != null) {
                new Thread(() -> {
                    try {
                        String token = GoogleAuthUtil.getToken(
                                this,
                                account.getAccount(),
                                "oauth2:https://www.googleapis.com/auth/drive.file"
                        );

                        driveFolderId = createFolderIfNotExists("VaultLite_Emergency", token);
                        if (driveFolderId != null) {
                            securePrefs.edit().putString("drive_folder_id", driveFolderId).apply();
                        }

                        for (String fileName : updated) {
                            File file = new File(getFilesDir(), fileName);
                            String uploadUrl = createResumableSession(file, token);

                            Log.d("VaultLite", "Upload URL for " + file.getName() + ": " + uploadUrl);

                            if (uploadUrl != null) {
                                saveUploadSessionInfo(file.getAbsolutePath(), uploadUrl);
                            }
                        }

                        runOnUiThread(() -> Toast.makeText(this, "Session URLs saved.", Toast.LENGTH_LONG).show());

                    } catch (Exception e) {
                        e.printStackTrace();
                        runOnUiThread(() -> Toast.makeText(this, "Error: " + e.getMessage(), Toast.LENGTH_LONG).show());
                    }
                }).start();
            }
        });

        btnTriggerUpload.setOnClickListener(v -> {
            new Thread(() -> {
                Set<String> sessions = securePrefs.getStringSet("upload_sessions", new HashSet<>());
                for (String entry : sessions) {
                    String[] parts = entry.split("\\|");
                    if (parts.length != 2) continue;

                    File file = new File(parts[0]);
                    String uploadUrl = parts[1];

                    if (file.exists()) {
                        boolean success = uploadFileToDrive(uploadUrl, file);
                        Log.d("VaultLite", "Upload " + file.getName() + ": " + (success ? "✅ Success" : "❌ Failed"));
                    }
                }

                runOnUiThread(() -> Toast.makeText(this, "Upload triggered", Toast.LENGTH_SHORT).show());
            }).start();
        });

    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == RC_SIGN_IN && res == RESULT_OK) {
            try {
                account = GoogleSignIn.getSignedInAccountFromIntent(data).getResult();
                if (account != null) {
                    tvGmail.setText("Signed in as: " + account.getEmail());
                    tvFolder.setText("Google Drive ➜ VaultLite_Emergency");
                    loadEncryptedFiles();
                }
            } catch (Exception e) {
                Log.e("VaultLite", "Error getting signed in account", e);
                Toast.makeText(this, "Sign in failed", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void loadEncryptedFiles() {
        encryptedFiles.clear();
        File[] files = getFilesDir().listFiles((d, name) -> name.endsWith(".enc") && !name.equals("profileInstalled.enc"));
        if (files != null) {
            for (File f : files) encryptedFiles.add(f.getName());
        }

        adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_multiple_choice, encryptedFiles);
        fileListView.setAdapter(adapter);

        for (int i = 0; i < encryptedFiles.size(); i++) {
            if (selectedFiles.contains(encryptedFiles.get(i))) {
                fileListView.setItemChecked(i, true);
            }
        }
    }

    private String createResumableSession(File file, String accessToken) {
        try {
            URL url = new URL("https://www.googleapis.com/upload/drive/v3/files?uploadType=resumable");
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Authorization", "Bearer " + accessToken);
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            conn.setRequestProperty("X-Upload-Content-Type", "application/octet-stream");
            conn.setRequestProperty("X-Upload-Content-Length", String.valueOf(file.length()));
            conn.setDoOutput(true);

            String metadata = "{ \"name\": \"" + file.getName() + "\", \"parents\": [\"" + driveFolderId + "\"] }";
            conn.getOutputStream().write(metadata.getBytes(StandardCharsets.UTF_8));

            int code = conn.getResponseCode();
            Log.d("VaultLite", "Drive Resumable Response Code: " + code);

            if (code == 200 || code == 201) {
                String loc = conn.getHeaderField("Location");
                Log.d("VaultLite", "Drive returned Location: " + loc);
                return loc;
            } else {
                Log.e("VaultLite", "Failed to create session. Code: " + code);
            }

        } catch (Exception e) {
            Log.e("VaultLite", "Exception: " + e.getMessage(), e);
        }
        return null;
    }

    private void saveUploadSessionInfo(String path, String url) {
        // Save session URL to SharedPreferences for later use
        try {
            Set<String> existingSessions = securePrefs.getStringSet("upload_sessions", new HashSet<>());
            Set<String> updatedSessions = new HashSet<>(existingSessions);
            updatedSessions.add(path + "|" + url);
            securePrefs.edit().putStringSet("upload_sessions", updatedSessions).apply();
            Log.d("VaultLite", "Saved upload session for: " + path);
        } catch (Exception e) {
            Log.e("VaultLite", "Error saving upload session", e);
        }
    }

    private String createFolderIfNotExists(String folderName, String token) {
        try {
            // 1. Check if folder already exists
            URL checkUrl = new URL("https://www.googleapis.com/drive/v3/files?q=" +
                    "mimeType='application/vnd.google-apps.folder' and name='" + folderName + "' and trashed=false&fields=files(id,name)");
            HttpURLConnection checkConn = (HttpURLConnection) checkUrl.openConnection();
            checkConn.setRequestMethod("GET");
            checkConn.setRequestProperty("Authorization", "Bearer " + token);
            checkConn.setRequestProperty("Accept", "application/json");

            if (checkConn.getResponseCode() == 200) {
                Scanner scanner = new Scanner(checkConn.getInputStream());
                String response = scanner.useDelimiter("\\A").next();
                scanner.close();

                if (response.contains("\"id\":")) {
                    String id = response.split("\"id\":")[1].split("\"")[1];
                    Log.d("VaultLite", "Found existing folder ID: " + id);
                    return id;
                }
            }

            // 2. If not found, create it
            URL createUrl = new URL("https://www.googleapis.com/drive/v3/files");
            HttpURLConnection conn = (HttpURLConnection) createUrl.openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Authorization", "Bearer " + token);
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            conn.setDoOutput(true);

            String metadata = "{ \"name\": \"" + folderName + "\", \"mimeType\": \"application/vnd.google-apps.folder\" }";
            conn.getOutputStream().write(metadata.getBytes(StandardCharsets.UTF_8));

            int responseCode = conn.getResponseCode();
            if (responseCode == 200 || responseCode == 201) {
                Scanner scanner = new Scanner(conn.getInputStream());
                String response = scanner.useDelimiter("\\A").next();
                scanner.close();

                String id = response.split("\"id\":")[1].split("\"")[1];
                Log.d("VaultLite", "Created folder ID: " + id);
                return id;
            } else {
                Log.e("VaultLite", "Failed to create folder. Response code: " + responseCode);
            }

        } catch (Exception e) {
            Log.e("VaultLite", "Error creating folder", e);
        }
        return null;
    }

    private boolean uploadFileToDrive(String uploadUrl, File file) {
        try {
            HttpURLConnection conn = (HttpURLConnection) new URL(uploadUrl).openConnection();
            conn.setRequestMethod("PUT");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/octet-stream");
            conn.setRequestProperty("Content-Length", String.valueOf(file.length()));

            try (var out = conn.getOutputStream(); var in = new java.io.FileInputStream(file)) {
                byte[] buffer = new byte[8192];
                int len;
                while ((len = in.read(buffer)) != -1) {
                    out.write(buffer, 0, len);
                }
            }

            int responseCode = conn.getResponseCode();
            Log.d("VaultLite", "Upload response code: " + responseCode);
            return (responseCode == 200 || responseCode == 201);
        } catch (Exception e) {
            Log.e("VaultLite", "Upload failed", e);
            return false;
        }
    }

}