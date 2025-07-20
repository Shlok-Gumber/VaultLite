package com.shlok.vaultlite;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKey;

import java.io.File;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.HashSet;
import java.util.Set;

public class MasterPasswordSettingsActivity extends AppCompatActivity {

    private TextView statusText;
    private Button toggleButton;
    private LinearLayout listLayout;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_master_password_settings);

        statusText = findViewById(R.id.statusText);
        toggleButton = findViewById(R.id.turnOffButton); // Rename in XML if needed
        listLayout = findViewById(R.id.listLayout);

        updateUI();

        toggleButton.setOnClickListener(v -> {
            if (MasterPasswordManager.getMasterPassword(this) != null) {
                showDisableConfirmationDialog();
            } else {
                showEnableDialog();
            }
        });

        loadEncryptedFiles();
    }

    private void updateUI() {
        boolean masterEnabled = MasterPasswordManager.getMasterPassword(this) != null;

        if (!masterEnabled) {
            statusText.setText("Master Password Mode is currently OFF.");
            toggleButton.setText("Turn ON");
        } else {
            statusText.setText("Master Password Mode is currently ON.");
            toggleButton.setText("Turn OFF");
        }

        loadEncryptedFiles();
    }

    private void showEnableDialog() {
        View view = getLayoutInflater().inflate(R.layout.dialog_set_password, null);
        EditText pwdInput = view.findViewById(R.id.passwordInput);
        ProgressBar bar = view.findViewById(R.id.strengthBar);
        TextView label = view.findViewById(R.id.strengthLabel);

        PasswordStrengthMeter.attach(pwdInput, bar, label); // attach meter

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Set Master Password")
                .setView(view)
                .setCancelable(false)
                .setNegativeButton("Cancel", (d, w) -> d.cancel())
                .create();

        dialog.setButton(AlertDialog.BUTTON_POSITIVE, "Enable", (d, w) -> {
            // Overridden below to prevent auto-dismiss
        });

        dialog.setOnShowListener(dlg -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String password = pwdInput.getText().toString().trim();
                PasswordStrengthMeter.Strength strength = PasswordStrengthMeter.evaluate(password);

                if (password.isEmpty()) {
                    Toast.makeText(this, "Password cannot be empty.", Toast.LENGTH_SHORT).show();
                    return;
                }

                if (strength == PasswordStrengthMeter.Strength.TOO_SHORT ||
                        strength == PasswordStrengthMeter.Strength.WEAK ||
                        strength == PasswordStrengthMeter.Strength.MEDIUM) {

                    Toast.makeText(this, "Please choose a strong password.", Toast.LENGTH_LONG).show();
                    return;
                }

                MasterPasswordManager.saveMasterPassword(this, password);
                MasterPasswordManager.clearDeclined(this);
                Toast.makeText(this, "Master Password Enabled.", Toast.LENGTH_SHORT).show();
                updateUI();
                dialog.dismiss();
            });
        });

        dialog.show();
    }


    private void showDisableConfirmationDialog() {
        new AlertDialog.Builder(this)
                .setTitle("Disable Master Password?")
                .setMessage("Are you sure you want to disable Master Password Mode? This will affect all associated files.")
                .setPositiveButton("Disable", (dialog, which) -> {
                    MasterPasswordManager.disableMasterPassword(this);
                    Toast.makeText(this, "Master Password Disabled.", Toast.LENGTH_SHORT).show();
                    updateUI();
                })
                .setNegativeButton("Cancel", null)
                .show();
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
