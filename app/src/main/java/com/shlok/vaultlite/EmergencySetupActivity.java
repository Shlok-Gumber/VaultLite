package com.shlok.vaultlite;

import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.Log;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKey;
import com.google.android.gms.auth.api.signin.*;
import com.google.android.gms.common.api.ApiException;
import com.google.android.gms.common.api.Scope;
import com.google.api.services.drive.DriveScopes;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;

public class EmergencySetupActivity extends AppCompatActivity {

    private static final int RC_SIGN_IN = 1001;
    private String driveFolderId = null;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_emergency_setup);

        EditText etPwd  = findViewById(R.id.et_password);
        EditText etConf = findViewById(R.id.et_confirm);
        TextView tvFold = findViewById(R.id.tv_folder);
        Button pick     = findViewById(R.id.btn_pick_drive);
        Button save     = findViewById(R.id.btn_save);

        /* 1️⃣  Google Sign‑In for Drive scope */
        pick.setOnClickListener(v -> {
            GoogleSignInOptions gso = new GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                    .requestEmail()
                    .requestScopes(new Scope(DriveScopes.DRIVE_FILE)) // minimal
                    .build();
            startActivityForResult(GoogleSignIn.getClient(this, gso).getSignInIntent(), RC_SIGN_IN);
        });

        /* 2️⃣  Save password + Drive folder securely */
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
                // hash password with SHA‑256 (salt optional)
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                String hash = Base64.getEncoder().encodeToString(md.digest(p.getBytes(StandardCharsets.UTF_8)));

                MasterKey key = new MasterKey.Builder(this)
                        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                        .build();
                var prefs = EncryptedSharedPreferences.create(
                        this, "vault_prefs", key,
                        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM);

                prefs.edit()
                        .putString("emergency_pwd_hash", hash)
                        .putString("drive_folder_id", driveFolderId)
                        .apply();

                Toast.makeText(this, "Emergency upload configured!", Toast.LENGTH_LONG).show();
                finish();
            } catch (Exception e) {
                Toast.makeText(this, "Error saving: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
    }

    /* 3️⃣  receive Drive folder ID (super‑simple example picks root) */
    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        Log.d("VAULT_DEBUG", "req=" + req + "  res=" + res);
        Toast.makeText(this, "onActivityResult reached", Toast.LENGTH_SHORT).show();

        if (req == RC_SIGN_IN) {               //  ← remove res check for now
            try {
                GoogleSignInAccount acct =
                        GoogleSignIn.getSignedInAccountFromIntent(data)
                                .getResult(ApiException.class);

                if (acct != null) {
                    driveFolderId = "root";
                    TextView tv = findViewById(R.id.tv_folder);
                    tv.setText("Google Drive ➜ root");
                    Toast.makeText(this, "Drive linked to " + acct.getEmail(),
                            Toast.LENGTH_SHORT).show();
                }
            } catch (ApiException e) {
                e.printStackTrace();
                Toast.makeText(this,
                        "Sign‑in failed: " + e.getStatusCode(), Toast.LENGTH_LONG).show();
            }
        }
    }
}
