package com.shlok.vaultlite;

import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.Log;
import android.util.SparseBooleanArray;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKey;

import com.google.android.gms.auth.api.signin.*;
import com.google.android.gms.common.api.Scope;
import com.google.api.client.extensions.android.http.AndroidHttp;
import com.google.api.client.googleapis.extensions.android.gms.auth.GoogleAccountCredential;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.services.drive.Drive;
import com.google.api.services.drive.DriveScopes;
import com.google.api.services.drive.model.File;

import java.io.FileFilter;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.Executors;

public class EmergencySetupActivity extends AppCompatActivity {

    private static final int RC_SIGN_IN = 1001;

    private String driveFolderId = null;
    private ListView listView;
    private ArrayList<String> fileNames = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_emergency_setup);

        EditText etPwd  = findViewById(R.id.et_password);
        EditText etConf = findViewById(R.id.et_confirm);
        TextView tvFold = findViewById(R.id.tv_folder);
        Button pick     = findViewById(R.id.btn_pick_drive);
        Button save     = findViewById(R.id.btn_save);
        listView        = findViewById(R.id.list_encrypted_files);
        listView.setChoiceMode(ListView.CHOICE_MODE_MULTIPLE);

        pick.setOnClickListener(v -> {
            GoogleSignInOptions gso = new GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                    .requestEmail()
                    .requestScopes(new Scope(DriveScopes.DRIVE_FILE))
                    .build();
            startActivityForResult(GoogleSignIn.getClient(this, gso).getSignInIntent(), RC_SIGN_IN);
        });

        save.setOnClickListener(v -> {
            String p = etPwd.getText().toString().trim();
            String c = etConf.getText().toString().trim();

            if (TextUtils.isEmpty(p) || !p.equals(c)) {
                Toast.makeText(this, "Passwords don't match!", Toast.LENGTH_SHORT).show();
                return;
            }
            if (driveFolderId == null) {
                Toast.makeText(this, "Select a Drive folder first.", Toast.LENGTH_SHORT).show();
                return;
            }

            try {
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                String hash = Base64.getEncoder().encodeToString(md.digest(p.getBytes(StandardCharsets.UTF_8)));

                MasterKey key = new MasterKey.Builder(this)
                        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                        .build();
                var prefs = EncryptedSharedPreferences.create(
                        this, "vault_prefs", key,
                        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM);

                // Get selected files
                SparseBooleanArray checked = listView.getCheckedItemPositions();
                ArrayList<String> selected = new ArrayList<>();
                for (int i = 0; i < checked.size(); i++) {
                    if (checked.valueAt(i)) {
                        selected.add(fileNames.get(checked.keyAt(i)));
                    }
                }

                prefs.edit()
                        .putString("emergency_pwd_hash", hash)
                        .putString("drive_folder_id", driveFolderId)
                        .putStringSet("emergency_selected_files", new HashSet<>(selected))
                        .apply();

                Toast.makeText(this, "Emergency upload configured!", Toast.LENGTH_LONG).show();
                finish();
            } catch (Exception e) {
                Toast.makeText(this, "Error saving: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == RC_SIGN_IN && res == RESULT_OK) {
            Toast.makeText(this, "Signed in successfully", Toast.LENGTH_SHORT).show();
            try {
                GoogleSignInAccount acct = GoogleSignIn.getSignedInAccountFromIntent(data).getResult();
                if (acct != null) {
                    GoogleAccountCredential credential = GoogleAccountCredential.usingOAuth2(
                            this, Collections.singleton(DriveScopes.DRIVE_FILE));
                    credential.setSelectedAccount(acct.getAccount());

                    Drive driveService = new Drive.Builder(
                            AndroidHttp.newCompatibleTransport(),
                            new GsonFactory(),
                            credential)
                            .setApplicationName("VaultLite")
                            .build();

                    Executors.newSingleThreadExecutor().execute(() -> {
                        try {
                            File folderMeta = new File();
                            folderMeta.setName("VaultLite Emergency");
                            folderMeta.setMimeType("application/vnd.google-apps.folder");

                            File folder = driveService.files()
                                    .create(folderMeta)
                                    .setFields("id")
                                    .execute();

                            driveFolderId = folder.getId();
                            runOnUiThread(() -> {
                                ((TextView) findViewById(R.id.tv_folder))
                                        .setText("Google Drive ➜ VaultLite Emergency");
                                loadEncryptedFilesUI();
                            });
                        } catch (Exception e) {
                            e.printStackTrace();
                            runOnUiThread(() -> Toast.makeText(this, "Drive folder error: " + e.getMessage(), Toast.LENGTH_LONG).show());
                        }
                    });
                }
            } catch (Exception e) {
                e.printStackTrace();
                Toast.makeText(this, "Sign-in failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        }
    }

    private void loadEncryptedFilesUI() {
        java.io.File encryptedDir = getFilesDir();
        java.io.File[] files = encryptedDir.listFiles((dir, name) -> name.endsWith(".enc"));

        fileNames.clear();
        if (files != null) {
            for (java.io.File file : files) {
                fileNames.add(file.getName().replaceFirst("\\.enc$", ""));
            }
        }

        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_list_item_multiple_choice, fileNames);
        listView.setAdapter(adapter);
    }
}
