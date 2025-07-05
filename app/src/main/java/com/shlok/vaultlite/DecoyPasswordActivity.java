package com.shlok.vaultlite;

import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.text.TextUtils;
import android.util.Base64;
import android.util.Log;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

public class DecoyPasswordActivity extends AppCompatActivity {

    private static final int PICK_DECOY_FILE = 101;
    private String origFileName;
    private Uri decoyFileUri;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_decoy_password);

        getWindow().setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE);

        hideSystemBars();

        origFileName = getIntent().getStringExtra("origFileName");
        origFileName = origFileName.replaceFirst("\\.enc$", "");
        ((TextView) findViewById(R.id.txt_orig_file)).setText("File: " + origFileName);

        EditText edtPassword  = findViewById(R.id.edt_decoy_password);
        TextView txtChosen    = findViewById(R.id.txt_chosen_file);
        Button btnPickFile    = findViewById(R.id.btn_pick_decoy_file);
        Button btnSave        = findViewById(R.id.btn_save_decoy);

        // pick dummy file
        btnPickFile.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");                 // allow any type
            startActivityForResult(i, PICK_DECOY_FILE);
        });

        // save mapping
        btnSave.setOnClickListener(v -> {
            String pwd = edtPassword.getText().toString();
            if (TextUtils.isEmpty(pwd)) {
                edtPassword.setError("Required");
                return;
            }
            if (decoyFileUri == null) {
                Toast.makeText(this, "Choose a decoy file first", Toast.LENGTH_SHORT).show();
                return;
            }
            storeMapping(pwd, decoyFileUri.toString());
            Toast.makeText(this, "Decoy mapping saved!", Toast.LENGTH_SHORT).show();
            finish();   // back to previous screen
        });

        // show path when already selected
        if (decoyFileUri != null) txtChosen.setText(decoyFileUri.getLastPathSegment());
    }

    @Override
    protected void onActivityResult(int req, int res, @Nullable Intent data) {
        super.onActivityResult(req, res, data);
        if (req == PICK_DECOY_FILE && res == RESULT_OK && data != null) {
            decoyFileUri = data.getData();
            // take persistent permission
            final int flags = Intent.FLAG_GRANT_READ_URI_PERMISSION;
            getContentResolver().takePersistableUriPermission(decoyFileUri, flags);

            TextView txtChosen = findViewById(R.id.txt_chosen_file);
            txtChosen.setText(DocumentsContract.getDocumentId(decoyFileUri));
        }
    }

    private void storeMapping(String pwd, String decoyUri) {
        SharedPreferences sp = getSharedPreferences("decoy_prefs", MODE_PRIVATE);

        String pwdHash = sha256(pwd);
        String json = "{\"hash\":\"" + pwdHash + "\", \"uri\":\"" + decoyUri + "\"}";

        sp.edit().putString(origFileName, json).apply();

        Log.d("DecoySetup", "Saved mapping for " + origFileName
                + " → " + decoyUri + " (hash=" + pwdHash + ")");
    }

    private String sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] bytes = md.digest(input.getBytes());
            return Base64.encodeToString(bytes, Base64.NO_WRAP);
        } catch (NoSuchAlgorithmException e) {
            return input;
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemBars();
    }

    /** Hides status + navigation bars in an "immersive sticky" way. */
    private void hideSystemBars() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            // API 30+
            final WindowInsetsController controller =
                    getWindow().getInsetsController();
            if (controller != null) {
                controller.hide(WindowInsets.Type.systemBars());
                controller.setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            // API 19–29
            final int flags =
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE;
            getWindow().getDecorView().setSystemUiVisibility(flags);
        }
    }

}
