package com.shlok.vaultlite;

import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKeys;

import java.io.IOException;
import java.security.GeneralSecurityException;

public class AccountActivity extends AppCompatActivity {

    private TextView tvUsername, tvEmail, tvVersion;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_account);

        // ✅ Correctly reference views
        tvUsername = findViewById(R.id.tv_username);
        tvEmail = findViewById(R.id.tv_email);
        tvVersion = findViewById(R.id.tv_version);

        // 👤 Load saved username
        try {
            SharedPreferences securePrefs = EncryptedSharedPreferences.create(
                    "vault_prefs",
                    MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
                    this,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            );

            String savedUsername = securePrefs.getString("fcm_username", null);
            if (savedUsername != null) {
                tvUsername.setText("Username: " + savedUsername); // You’ll see it for sure
            } else {
                tvUsername.setText("Username: Not Set");
                Toast.makeText(this, "Username not set yet", Toast.LENGTH_SHORT).show();
            }

        } catch (GeneralSecurityException | IOException e) {
            e.printStackTrace();
            tvUsername.setText("Error loading username");
        }

        // 📩 Email Intent
        tvEmail.setOnClickListener(v -> {
            Intent emailIntent = new Intent(Intent.ACTION_SENDTO);
            emailIntent.setData(Uri.parse("mailto:shlok.gumber@gmail.com"));
            emailIntent.putExtra(Intent.EXTRA_SUBJECT, "VaultLite - Suggestion / Problem");
            startActivity(Intent.createChooser(emailIntent, "Send Email"));
        });

        // 🔢 App Version
        try {
            String versionName = getPackageManager()
                    .getPackageInfo(getPackageName(), 0).versionName;
            tvVersion.setText("Version: " + versionName);
        } catch (PackageManager.NameNotFoundException e) {
            tvVersion.setText("Version: Unknown");
        }
    }
}
