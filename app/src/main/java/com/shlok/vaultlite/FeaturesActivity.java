package com.shlok.vaultlite;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;

import java.io.File;

public class FeaturesActivity extends AppCompatActivity {

    private static final int EXPORT_FOLDER_REQUEST_CODE = 1234;
    private File[] encryptedFilesToExport;


    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_features);

        getWindow().setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE);

        hideSystemBars();

        Button decoyBtn = findViewById(R.id.btn_decoy_mode);
        decoyBtn.setOnClickListener(v ->
                startActivity(new Intent(this, DecoySetupActivity.class)));

        ImageView infoIcon = findViewById(R.id.info_decoy_mode);
        infoIcon.setOnClickListener(v -> {
            new AlertDialog.Builder(this)
                    .setTitle("About Decoy Mode")
                    .setMessage("Decoy Mode lets you assign a fake password to an encrypted file. "
                            + "When this password is entered, a dummy file is shown instead of the real one. "
                            + "Useful for privacy in sensitive situations.")
                    .setPositiveButton("OK", null)
                    .show();
        });

        // inside onCreate(), right after decoyBtn:
        Button emergencyBtn = findViewById(R.id.btn_emergency_upload);
        emergencyBtn.setOnClickListener(v ->
                startActivity(new Intent(this, EmergencySetupActivity.class)));

        ImageView emergencyInfo = findViewById(R.id.info_emergency_upload);
        emergencyInfo.setOnClickListener(v ->
                new AlertDialog.Builder(this)
                        .setTitle("Emergency Upload")
                        .setMessage("Define a secret password and link a Google Drive " +
                                "folder. Entering the password at vaultlite.cloud " +
                                "later will instantly push your encrypted files to that folder.")
                        .setPositiveButton("OK", null)
                        .show());

        Button exportBtn = findViewById(R.id.btn_export_files);
        exportBtn.setOnClickListener(v ->
                startActivity(new Intent(this, ExportFromDriveActivity.class)));

        ImageView exportInfo = findViewById(R.id.info_export_files);
        exportInfo.setOnClickListener(v ->
                new AlertDialog.Builder(this)
                        .setTitle("Export From Google Drive")
                        .setMessage("This feature allows you to import all your previously uploaded encrypted files from the VaultLite_Emergency folder in your Google Drive.")
                        .setPositiveButton("OK", null)
                        .show());

        Button masterPasswordBtn = findViewById(R.id.btn_master_password);
        masterPasswordBtn.setOnClickListener(v ->
                startActivity(new Intent(this, MasterPasswordSettingsActivity.class)));

        ImageView infoMasterPassword = findViewById(R.id.info_master_password);
        infoMasterPassword.setOnClickListener(v ->
                new AlertDialog.Builder(this)
                        .setTitle("Master Password Mode")
                        .setMessage("Use one strong password for all new files. You can manage or turn it off here.")
                        .setPositiveButton("OK", null)
                        .show());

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
