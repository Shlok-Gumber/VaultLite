package com.shlok.vaultlite;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKey;
import java.io.File;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.HashSet;
import java.util.Set;

public class MasterPasswordSettingsActivity extends AppCompatActivity {

    private SharedPreferences encryptedPrefs;
    private LinearLayout listLayout;
    private Button turnOffButton;
    private TextView statusText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_master_password_settings);

        statusText = findViewById(R.id.statusText);
        turnOffButton = findViewById(R.id.turnOffButton);
        listLayout = findViewById(R.id.listLayout);

        try {
            MasterKey masterKey = new MasterKey.Builder(this)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build();

            encryptedPrefs = EncryptedSharedPreferences.create(
                    this,
                    "vault_prefs",
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            );
        } catch (GeneralSecurityException | IOException e) {
            Toast.makeText(this, "Secure prefs error", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        boolean masterEnabled = MasterPasswordManager.getMasterPassword(this) != null;

        if (!masterEnabled) {
            statusText.setText("Master Password Mode is currently OFF.");
            turnOffButton.setEnabled(false);
        } else {
            statusText.setText("Master Password Mode is currently ON.");
            turnOffButton.setEnabled(true);
        }

        turnOffButton.setOnClickListener(v -> showConfirmationDialog());
        loadEncryptedFiles();
    }

    private void showConfirmationDialog() {
        new AlertDialog.Builder(this)
                .setTitle("Turn Off Master Password")
                .setMessage("Are you sure you want to disable the master password? All future file additions will require manual password entry.")
                .setPositiveButton("Yes", (dialog, which) -> disableMasterPassword())
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void disableMasterPassword() {
        // Remove master password from both pref files
        encryptedPrefs.edit().remove("master_password").apply();
        MasterPasswordManager.disableMasterPassword(this); // <- This is critical

        // Remove list of files encrypted with master password
        try {
            MasterKey masterKey = new MasterKey.Builder(this)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build();

            SharedPreferences mpPrefs = EncryptedSharedPreferences.create(
                    this,
                    "vaultlite_master_pref",
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            );
        } catch (Exception e) {
            e.printStackTrace();
            Toast.makeText(this, "Error clearing MP list", Toast.LENGTH_SHORT).show();
        }

        Toast.makeText(this, "Master Password Mode disabled", Toast.LENGTH_SHORT).show();
        statusText.setText("Master Password Mode is now OFF.");
        turnOffButton.setEnabled(false);
        listLayout.removeAllViews();
        loadEncryptedFiles();
    }

    private void loadEncryptedFiles() {
        listLayout.removeAllViews();

        try {
            MasterKey masterKey = new MasterKey.Builder(this)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build();

            SharedPreferences mpPrefs = EncryptedSharedPreferences.create(
                    this,
                    "vaultlite_master_pref",
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            );

            Set<String> masterFiles = mpPrefs.getStringSet("master_encrypted_files", new HashSet<>());

            if (masterFiles.isEmpty()) {
                TextView emptyText = new TextView(this);
                emptyText.setText("No files encrypted with the Master Password.");
                listLayout.addView(emptyText);
                return;
            }

            for (String fileName : masterFiles) {
                File file = new File(getFilesDir(), fileName);
                if (file.exists()) {
                    TextView fileView = new TextView(this);
                    fileView.setText("• " + fileName + " (Master Password Encrypted)");
                    fileView.setTextSize(16);
                    listLayout.addView(fileView);
                }
            }

        } catch (Exception e) {
            e.printStackTrace();
            Toast.makeText(this, "Error loading encrypted files", Toast.LENGTH_SHORT).show();
        }
    }
}
