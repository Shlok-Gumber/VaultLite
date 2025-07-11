package com.shlok.vaultlite;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.util.Base64;
import android.view.View;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKey;

import com.google.android.gms.auth.api.signin.*;
import com.google.android.gms.common.api.Scope;
import com.google.api.client.extensions.android.http.AndroidHttp;
import com.google.api.client.googleapis.extensions.android.gms.auth.GoogleAccountCredential;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.services.drive.*;
import com.google.api.services.drive.Drive;
import com.google.api.services.drive.model.*;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

public class EmergencySetupActivity extends AppCompatActivity {

    private static final int RC_SIGN_IN = 1001;
    private Drive googleDriveService;
    private GoogleSignInAccount account;
    private String driveFolderId;

    private ListView fileListView;
    private ArrayAdapter<String> adapter;
    private final ArrayList<String> encryptedFiles = new ArrayList<>();
    private final HashSet<String> selectedFiles = new HashSet<>();

    private SharedPreferences securePrefs;

    private TextView tvFolder;
    private TextView tvGmail;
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

        try {
            MasterKey key = new MasterKey.Builder(this)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build();

            securePrefs = EncryptedSharedPreferences.create(
                    this, "vault_prefs", key,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            );

            // 🔐 Check if password is already set
            if (securePrefs.contains("emergency_pwd_hash")) {
                isFirstTime = false;

                // Hide password inputs for returning user
                etPwd.setVisibility(View.GONE);
                etConf.setVisibility(View.GONE);
                savePwd.setVisibility(View.GONE);
            } else {
                // First-time user — handle save password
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

                        // Hide inputs after saving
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

        // Load previously saved Drive info
        driveFolderId = securePrefs.getString("drive_folder_id", null);
        selectedFiles.addAll(securePrefs.getStringSet("selected_files", new HashSet<>()));

        // Show Drive info if already signed in
        GoogleSignInAccount lastSignedIn = GoogleSignIn.getLastSignedInAccount(this);
        if (driveFolderId != null && lastSignedIn != null) {
            account = lastSignedIn;
            tvGmail.setText("Signed in as: " + account.getEmail());
            tvFolder.setText("Google Drive ➜ VaultLite_Emergency");
            loadEncryptedFiles();
        }

        btnPick.setOnClickListener(v -> {
            GoogleSignInOptions gso = new GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                    .requestEmail()
                    .requestScopes(new Scope(DriveScopes.DRIVE_FILE))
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

            Toast.makeText(this, "Selections saved.", Toast.LENGTH_LONG).show();
        });
    }


    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == RC_SIGN_IN && res == RESULT_OK) {
            account = GoogleSignIn.getSignedInAccountFromIntent(data).getResult();
            if (account != null) {
                tvGmail.setText("Signed in as: " + account.getEmail());

                GoogleAccountCredential credential = GoogleAccountCredential.usingOAuth2(
                        this, Collections.singleton(DriveScopes.DRIVE_FILE));
                credential.setSelectedAccount(account.getAccount());

                googleDriveService = new Drive.Builder(
                        AndroidHttp.newCompatibleTransport(),
                        new GsonFactory(),
                        credential
                ).setApplicationName("VaultLite").build();

                new Thread(() -> {
                    try {
                        driveFolderId = getOrCreateFolder("VaultLite_Emergency");
                        runOnUiThread(() -> {
                            tvFolder.setText("Google Drive ➜ VaultLite_Emergency");
                            loadEncryptedFiles();
                        });
                    } catch (Exception e) {
                        e.printStackTrace();
                        runOnUiThread(() ->
                                Toast.makeText(this, "Drive folder error: " + e.getMessage(), Toast.LENGTH_LONG).show());
                    }
                }).start();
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

    private String getOrCreateFolder(String folderName) throws IOException {
        Drive.Files.List request = googleDriveService.files().list()
                .setQ("mimeType='application/vnd.google-apps.folder' and name='" + folderName + "' and trashed=false")
                .setSpaces("drive")
                .setFields("files(id, name)");

        FileList result = request.execute();
        if (!result.getFiles().isEmpty()) {
            return result.getFiles().get(0).getId();
        }

        com.google.api.services.drive.model.File fileMetadata = new com.google.api.services.drive.model.File();
        fileMetadata.setName(folderName);
        fileMetadata.setMimeType("application/vnd.google-apps.folder");

        com.google.api.services.drive.model.File folder = googleDriveService.files()
                .create(fileMetadata)
                .setFields("id")
                .execute();

        return folder.getId();
    }
}
