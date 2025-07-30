package com.shlok.vaultlite;

import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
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
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.messaging.FirebaseMessaging;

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

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_emergency_setup);

        fileListView = findViewById(R.id.lv_file_list);
        tvFolder = findViewById(R.id.tv_folder);
        tvGmail = findViewById(R.id.tv_gmail);
        Button btnPick = findViewById(R.id.btn_pick_drive);
        Button btnSave = findViewById(R.id.btn_save);

        try {
            MasterKey key = new MasterKey.Builder(this)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build();

            securePrefs = EncryptedSharedPreferences.create(
                    this, "vault_prefs", key,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            );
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

            String savedUsername = securePrefs.getString("fcm_username", null);
            String localHash = securePrefs.getString("remote_password_hash", null);

            if (localHash != null && savedUsername != null) {
                FirebaseFirestore db = FirebaseFirestore.getInstance();
                db.collection("fcm_tokens").document(savedUsername).get()
                        .addOnSuccessListener(documentSnapshot -> {
                            if (documentSnapshot.contains("remotePasswordHash")) {
                                Toast.makeText(this, "Remote password already set.", Toast.LENGTH_SHORT).show();
                                proceedWithUpload(updated);
                            } else {
                                // If missing in Firestore, re-save
                                Map<String, Object> updateMap = new HashMap<>();
                                updateMap.put("remotePasswordHash", localHash);
                                db.collection("fcm_tokens").document(savedUsername)
                                        .update(updateMap)
                                        .addOnSuccessListener(aVoid -> Log.d("VaultLite", "Password re-synced to Firestore"))
                                        .addOnFailureListener(e -> Log.e("VaultLite", "Error syncing password", e));
                                proceedWithUpload(updated);
                            }
                        });
                return;
            }

            AlertDialog.Builder builder = new AlertDialog.Builder(this);
            builder.setTitle("Set Remote Access Password");

// Custom layout for dialog
            LinearLayout layout = new LinearLayout(this);
            layout.setOrientation(LinearLayout.VERTICAL);
            layout.setPadding(50, 20, 50, 10);

            final EditText input = new EditText(this);
            input.setHint("Enter a strong password");
            input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);

            final TextView warning = new TextView(this);
            warning.setText("⚠️ This password cannot be retrieved later. Make sure you remember it.");
            warning.setPadding(0, 15, 0, 15);

            final ProgressBar strengthBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            strengthBar.setMax(100);
            strengthBar.setProgress(0);

            final TextView strengthLabel = new TextView(this);
            strengthLabel.setText("Strength:");

            layout.addView(input);
            layout.addView(warning);
            layout.addView(strengthLabel);
            layout.addView(strengthBar);

            PasswordStrengthMeter.attach(input, strengthBar, strengthLabel);
            builder.setView(layout);

            AlertDialog dialog = builder.setCancelable(false)
                    .setPositiveButton("Save", null)
                    .setNegativeButton("Cancel", (d, w) -> d.dismiss())
                    .create();

            dialog.setOnShowListener(d -> {
                Button positiveButton = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
                positiveButton.setOnClickListener(v1 -> {
                    String password = input.getText().toString().trim();
                    PasswordStrengthMeter.Strength strength = PasswordStrengthMeter.evaluate(password);

                    if (strength.progress < PasswordStrengthMeter.Strength.STRONG.progress) {
                        Toast.makeText(this, "Please use a stronger password (at least 'Strong')", Toast.LENGTH_SHORT).show();
                        return;
                    }

                    String passwordHash = hashPassword(password);
                    if (passwordHash != null) {
                        securePrefs.edit().putString("remote_password_hash", passwordHash).apply();
                    }

                    if (savedUsername != null) {
                        FirebaseFirestore db = FirebaseFirestore.getInstance();
                        Map<String, Object> updateMap = new HashMap<>();
                        updateMap.put("remotePasswordHash", passwordHash);

                        db.collection("fcm_tokens").document(savedUsername)
                                .update(updateMap)
                                .addOnSuccessListener(aVoid -> Log.d("VaultLite", "Password hash saved"))
                                .addOnFailureListener(e -> Log.e("VaultLite", "Error saving password hash", e));
                    }

                    dialog.dismiss();
                    proceedWithUpload(updated); // same as before, moved to separate method
                });
            });
            dialog.show();
        }); // End of btnSave.setOnClickListener

// ✅ FIXED: This was incorrectly nested inside btnSave listener
        Button btnChangeGmail = findViewById(R.id.btn_change_gmail);
        btnChangeGmail.setOnClickListener(v -> {
            Set<String> currentSelection = new HashSet<>();
            for (int i = 0; i < fileListView.getCount(); i++) {
                if (fileListView.isItemChecked(i)) {
                    currentSelection.add(encryptedFiles.get(i));
                }
            }

            securePrefs.edit()
                    .putStringSet("temp_selected_files", currentSelection)
                    .remove("drive_folder_id")
                    .apply();

            GoogleSignIn.getClient(this, GoogleSignInOptions.DEFAULT_SIGN_IN)
                    .signOut()
                    .addOnCompleteListener(task -> {
                        account = null;
                        tvGmail.setText("Signed in as: (none)");
                        tvFolder.setText("No folder selected");
                        findViewById(R.id.btn_pick_drive).setVisibility(View.VISIBLE);
                        Toast.makeText(this, "Signed out. Now choose a new Gmail account.", Toast.LENGTH_LONG).show();
                    });
        });

        SharedPreferences prefs = getSharedPreferences("vaultlite_prefs", MODE_PRIVATE);
        boolean emergencySetupDone = prefs.getBoolean("emergency_setup_done", false);

        if (!emergencySetupDone) {
            checkCriticalPermissions();
            prefs.edit().putBoolean("emergency_setup_done", true).apply();
        }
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

                    // Restore temp-selected files if user backed out of sign-in earlier
                    Set<String> tempSelected = securePrefs.getStringSet("temp_selected_files", null);
                    if (tempSelected != null) {
                        securePrefs.edit().putStringSet("selected_files", tempSelected)
                                .remove("temp_selected_files").apply();
                        selectedFiles.clear();
                        selectedFiles.addAll(tempSelected);
                    }

                    loadEncryptedFiles();

                    // 🔐 UPDATE FIRESTORE WITH GMAIL ID
                    String savedUsername = securePrefs.getString("fcm_username", null);
                    if (savedUsername != null) {
                        FirebaseFirestore db = FirebaseFirestore.getInstance();
                        String gmailId = account.getEmail();

                        Map<String, Object> updateMap = new HashMap<>();
                        updateMap.put("gmailId", gmailId); // only update gmail ID

                        db.collection("fcm_tokens").document(savedUsername)
                                .update(updateMap)
                                .addOnSuccessListener(aVoid -> Log.d("VaultLite", "Gmail ID updated in Firestore"))
                                .addOnFailureListener(e -> Log.e("VaultLite", "Error updating Gmail ID", e));
                    }

                    // ✅ NEW: Retry any pending uploads using new Gmail token
                    new Thread(() -> {
                        try {
                            String scope = "oauth2:https://www.googleapis.com/auth/drive.file";
                            String token = GoogleAuthUtil.getToken(
                                    this,
                                    account.getAccount(),
                                    scope
                            );

                            processPendingUploads(token); // <-- your method to retry uploads

                        } catch (Exception e) {
                            Log.e("VaultLite", "Error getting token or retrying uploads", e);
                        }
                    }).start();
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
        try {
            Set<String> existingSessions = securePrefs.getStringSet("upload_sessions", new HashSet<>());
            Set<String> updatedSessions = new HashSet<>(existingSessions);

            boolean alreadyExists = false;
            for (String entry : existingSessions) {
                if (entry.startsWith(path + "|")) {
                    alreadyExists = true;
                    break;
                }
            }

            if (!alreadyExists) {
                updatedSessions.add(path + "|" + url);
                securePrefs.edit().putStringSet("upload_sessions", updatedSessions).apply();
                Log.d("VaultLite", "Saved new upload session: " + path);
            } else {
                Log.d("VaultLite", "Session already exists for: " + path);
            }

            // Always update pending list
            Set<String> pending = securePrefs.getStringSet("pending_uploads", new HashSet<>());
            pending.add(path);
            securePrefs.edit().putStringSet("pending_uploads", pending).apply();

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

    private boolean fileAlreadyExistsInDrive(String fileName, String token, String folderId) {
        try {
            String query = String.format(
                    "name='%s' and '%s' in parents and trashed=false",
                    fileName.replace("'", "\\'"), folderId
            );

            URL url = new URL("https://www.googleapis.com/drive/v3/files?q=" +
                    java.net.URLEncoder.encode(query, "UTF-8") +
                    "&fields=files(id)");

            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setRequestProperty("Authorization", "Bearer " + token);
            conn.setRequestProperty("Accept", "application/json");

            int code = conn.getResponseCode();
            if (code == 200) {
                Scanner scanner = new Scanner(conn.getInputStream());
                String response = scanner.useDelimiter("\\A").next();
                scanner.close();

                return response.contains("\"id\":");
            } else {
                Log.w("VaultLite", "Drive check failed for " + fileName + " → Code: " + code);
            }

        } catch (Exception e) {
            Log.e("VaultLite", "Error checking file existence", e);
        }
        return false;
    }

    private void checkCriticalPermissions() {
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            AlertDialog.Builder builder = new AlertDialog.Builder(this);
            builder.setTitle("Allow Unrestricted Battery Usage")
                    .setMessage("Please allow VaultLite to bypass battery optimizations for emergency features to work reliably.")
                    .setCancelable(false)
                    .setPositiveButton("Allow", (dialog, which) -> {
                        try {
                            Intent intent = new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS);
                            startActivity(intent);
                        } catch (Exception e) {
                            e.printStackTrace();
                        }
                        dialog.dismiss();
                        checkAutoStartPermission();
                    })
                    .show();
        }, 300);
    }

    private void checkAutoStartPermission() {
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            AlertDialog.Builder builder = new AlertDialog.Builder(this);
            builder.setTitle("Enable Auto Start")
                    .setMessage("Please allow VaultLite to auto-start after reboot. Enable this manually on the next screen.")
                    .setCancelable(false)
                    .setPositiveButton("Open Settings", (dialog, which) -> {
                        openAppSettings();
                        dialog.dismiss();
                        checkBackgroundData();
                    })
                    .show();
        }, 300);
    }

    private void checkBackgroundData() {
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            AlertDialog.Builder builder = new AlertDialog.Builder(this);
            builder.setTitle("Enable Background Data Usage")
                    .setMessage("VaultLite needs background data access. Please enable it manually in the next screen.")
                    .setCancelable(false)
                    .setPositiveButton("Open Settings", (dialog, which) -> {
                        openAppSettings();
                        dialog.dismiss();
                    })
                    .show();
        }, 300);
    }

    private void openAppSettings() {
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        intent.setData(Uri.fromParts("package", getPackageName(), null));
        startActivity(intent);
    }

    private String hashPassword(String password) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(password.getBytes(StandardCharsets.UTF_8));
            return Base64.encodeToString(hash, Base64.NO_WRAP); // encode to string for Firestore
        } catch (Exception e) {
            Log.e("VaultLite", "Error hashing password", e);
            return null;
        }
    }

    private void proceedWithUpload(Set<String> updated) {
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
                        if (fileAlreadyExistsInDrive(fileName, token, driveFolderId)) {
                            Log.d("VaultLite", "Skipping upload — already exists in Drive: " + fileName);
                            continue;
                        }
                        String uploadUrl = createResumableSession(file, token);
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
    }

    private void processPendingUploads(String token) {
        Set<String> sessions = securePrefs.getStringSet("upload_sessions", new HashSet<>());
        Set<String> pending = securePrefs.getStringSet("pending_uploads", new HashSet<>());

        if (sessions == null || pending == null) return;

        for (String entry : sessions) {
            String[] parts = entry.split("\\|");
            if (parts.length != 2) continue;

            String path = parts[0];
            String uploadUrl = parts[1];

            if (!pending.contains(path)) continue;

            File file = new File(path);
            if (!file.exists()) continue;

            try {
                HttpURLConnection conn = (HttpURLConnection) new URL(uploadUrl).openConnection();
                conn.setRequestMethod("PUT");
                conn.setRequestProperty("Authorization", "Bearer " + token);
                conn.setRequestProperty("Content-Type", "application/octet-stream");
                conn.setDoOutput(true);

                byte[] buffer = new byte[(int) file.length()];
                file.getAbsoluteFile().getCanonicalFile().toURI().toURL().openStream().read(buffer);
                conn.getOutputStream().write(buffer);

                int code = conn.getResponseCode();
                if (code == 200 || code == 201) {
                    Log.d("VaultLite", "Upload completed: " + path);
                    pending.remove(path);
                } else {
                    Log.w("VaultLite", "Upload failed for: " + path + " Code: " + code);
                }
            } catch (Exception e) {
                Log.e("VaultLite", "Retry upload failed for: " + path, e);
            }
        }

        securePrefs.edit().putStringSet("pending_uploads", pending).apply();
    }

}