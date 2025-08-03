package com.shlok.vaultlite;

import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.text.InputType;
import android.util.Log;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.MimeTypeMap;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.cardview.widget.CardView;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.documentfile.provider.DocumentFile;
import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKey;

import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.google.android.material.snackbar.Snackbar;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.SetOptions;
import com.google.firebase.messaging.FirebaseMessaging;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.net.URLConnection;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import android.Manifest;
import android.os.Build;

import android.os.Handler;

public class MainActivity extends AppCompatActivity {

    private static final int PICK_FILE_REQUEST_CODE = 1001;
    private static final String MODIFY_DIR = Environment.getExternalStoragePublicDirectory(
                            Environment.DIRECTORY_DOWNLOADS + "/VaultLiteModify").getAbsolutePath();
    private volatile boolean deleteOriginalRequested = false;
    private static final int FEATURE_PICK_FILE_CODE   = 42;
    private static final int CAPTURE_PHOTO_REQUEST    = 43;
    private File tempCameraFile;



    private ArrayList<String> fileNames = new ArrayList<>();
    private ArrayAdapter<String> adapter;
    private TextView emptyText;
    private ListView listView;
    ProgressBar progressBar;
    TextView progressText;
    View progressOverlay;
    private File   currentModifyDecryptedFile;
    private String currentModifyEncryptedFileName;
    private String currentModifyPassword;
    private static final int REQ_CAMERA_PERM = 99;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        getWindow().setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE
        );

        try {
            Intent intent = getIntent();
            if (intent != null) {
                String action = intent.getAction();
                String type = intent.getType();

                if (Intent.ACTION_SEND.equals(action) && type != null && type.startsWith("image/")) {
                    handleSendImage(intent);
                } else if (Intent.ACTION_SEND_MULTIPLE.equals(action) && type != null && type.startsWith("image/")) {
                    handleSendMultipleImages(intent);
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
            Toast.makeText(this, "Failed to handle shared image", Toast.LENGTH_SHORT).show();
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
                    ActivityCompat.requestPermissions(this,
                            new String[]{Manifest.permission.POST_NOTIFICATIONS}, 100);
                }
            } catch (Exception e) {
                e.printStackTrace();
            }
        }

        // ===== FCM username setup
        FirebaseFirestore db = FirebaseFirestore.getInstance();

        try {
            MasterKey key = new MasterKey.Builder(this)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build();

            SharedPreferences securePrefs = EncryptedSharedPreferences.create(
                    this,
                    "vault_prefs",
                    key,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            );

            String savedUsername = securePrefs.getString("fcm_username", null);

            if (savedUsername == null) {
                EditText input = new EditText(this);
                input.setHint("Enter a unique username");
                input.setInputType(InputType.TYPE_CLASS_TEXT);

                AlertDialog dialog = new AlertDialog.Builder(this)
                        .setTitle("Set Identifier")
                        .setMessage("Enter a username to register your device for remote upload.")
                        .setView(input)
                        .setCancelable(false)
                        .setPositiveButton("Save", null)
                        .create();

                dialog.setOnShowListener(dialogInterface -> {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                        String username = input.getText().toString().trim();
                        if (username.isEmpty()) {
                            Toast.makeText(this, "Username cannot be empty", Toast.LENGTH_SHORT).show();
                            return;
                        }

                        db.collection("fcm_tokens").document(username).get()
                                .addOnSuccessListener(docSnapshot -> {
                                    if (docSnapshot.exists()) {
                                        Toast.makeText(this, "Username already taken. Try another.", Toast.LENGTH_SHORT).show();
                                    } else {
                                        securePrefs.edit().putString("fcm_username", username).apply();
                                        saveFcmTokenToFirestore(username);  // <- this method updated below
                                        dialog.dismiss();
                                    }
                                })
                                .addOnFailureListener(e -> {
                                    e.printStackTrace();
                                    Toast.makeText(this, "Error checking username: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                                });
                    });
                });

                dialog.show();

            } else {
                saveFcmTokenToFirestore(savedUsername);  // <- also here
            }

        } catch (Exception e) {
            e.printStackTrace();
            Toast.makeText(this, "Critical error: Secure storage unavailable", Toast.LENGTH_LONG).show();
        }


        // ===== UI Init
        initFab();

        emptyText       = findViewById(R.id.text_empty);
        listView        = findViewById(R.id.file_list_view);
        progressBar     = findViewById(R.id.progressBar);
        progressText    = findViewById(R.id.progressText);
        progressOverlay = findViewById(R.id.progress_overlay);

        FloatingActionButton fab     = findViewById(R.id.fab_add_file);
        LinearLayout featuresButton  = findViewById(R.id.features_button); // ⬅ Replaced Button with LinearLayout
        LinearLayout accountButton   = findViewById(R.id.account_button);  // ⬅ Replaced Button with LinearLayout
        Button finishButton          = findViewById(R.id.button_finish);


        adapter = new FileListAdapter(this, fileNames, new FileListAdapter.FileActionListener() {
            @Override public void onDecryptClick(String f)        { showPasswordPromptForDecryption(f); }
            @Override public void onDeleteClick(String f)         { showPasswordPromptForDeletion(f); }
            @Override public void onModifyClick(String f)         { showPasswordPromptForModifyDecrypt(f); }
            @Override public void onShareClick(String f)          { showPasswordPromptForSharing(f); }
            @Override public void onViewClick(String f)           { showPasswordPromptForViewing(f); }
            @Override public void onRenameClick(String f)         { showRenameDialog(f); }
            @Override public void onRePasswordClick(String f)     { handleRePassword(f); }
        });
        listView.setAdapter(adapter);
        loadEncryptedFiles();

        // ===== Scoped Storage Access Check
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (!Environment.isExternalStorageManager()) {
                showStorageAccessDialog();  // Prompt if full access needed
            }
        }

        // ===== Storage Permissions (based on API level)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestPermissions(new String[]{
                    Manifest.permission.READ_MEDIA_IMAGES,
                    Manifest.permission.READ_MEDIA_VIDEO,
                    Manifest.permission.READ_MEDIA_AUDIO
            }, 42);
        } else {
            requestPermissions(new String[]{
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
            }, 42);
        }

        // ===== Button Listeners
        featuresButton.setOnClickListener(v ->
                startActivity(new Intent(MainActivity.this, FeaturesActivity.class)));

        accountButton.setOnClickListener(v ->
                startActivity(new Intent(MainActivity.this, AccountActivity.class)));

        finishButton.setOnClickListener(v -> {
            if (currentModifyEncryptedFileName == null) return;

            String baseName = currentModifyEncryptedFileName
                    .replace(" (Encrypted)", "")
                    .replace(".enc", "");

            File newest = findNewestEditedCopy();
            if (newest == null) {
                Toast.makeText(this,
                        "No modified copy found—nothing to encrypt.",
                        Toast.LENGTH_LONG).show();
                return;
            }

            reencryptModifiedFile(currentModifyEncryptedFileName, newest, currentModifyPassword);
        });

        updateEmptyState();
    }


    private void handleSendImage(Intent intent) {
        Uri imageUri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
        if (imageUri != null) {
            try {
                getContentResolver().takePersistableUriPermission(
                        imageUri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (SecurityException ignored) {}

            String fileName = getFileNameFromUri(imageUri);
            if (fileName != null && !fileName.trim().isEmpty()) {
                checkForMasterPassword(imageUri, fileName, false);
            } else {
                Toast.makeText(this, "Invalid file name", Toast.LENGTH_SHORT).show();
            }
        } else {
            Toast.makeText(this, "No image received", Toast.LENGTH_SHORT).show();
        }
    }

    private void handleSendMultipleImages(Intent intent) {
        ArrayList<Uri> imageUris = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
        if (imageUris != null && !imageUris.isEmpty()) {
            for (Uri uri : imageUris) {
                try {
                    getContentResolver().takePersistableUriPermission(
                            uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } catch (SecurityException ignored) {}

                String fileName = getFileNameFromUri(uri);
                if (fileName != null && !fileName.trim().isEmpty()) {
                    checkForMasterPassword(uri, fileName, false);
                }
            }
        } else {
            Toast.makeText(this, "No images received", Toast.LENGTH_SHORT).show();
        }
    }

    private void showStorageAccessDialog() {
        new AlertDialog.Builder(this)
                .setTitle("Storage Permission Needed")
                .setMessage("VaultLite needs access to manage your files. Please grant permission from settings.")
                .setPositiveButton("Open Settings", (dialog, which) -> {
                    Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
                    intent.setData(Uri.parse("package:" + getPackageName()));
                    startActivity(intent);
                })
                .setNegativeButton("Cancel", null)
                .setCancelable(false)
                .show();
    }


    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        Log.d("VAULT_DBG", "req=" + requestCode + " res=" + resultCode);
        super.onActivityResult(requestCode, resultCode, data);

        if ((requestCode == PICK_FILE_REQUEST_CODE || requestCode == FEATURE_PICK_FILE_CODE)
                && resultCode == RESULT_OK && data != null) {

            Uri uri = data.getData();
            if (uri != null) {
                getContentResolver().takePersistableUriPermission(
                        uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);

                String fileName = getFileNameFromUri(uri);
                if (fileName != null && !fileName.trim().isEmpty()) {
                    checkForMasterPassword(uri, fileName, false);
                }
            }
        }

        else if (requestCode == CAPTURE_PHOTO_REQUEST && resultCode == RESULT_OK) {
            if (tempCameraFile != null && tempCameraFile.exists()) {
                Uri photoUri = FileProvider.getUriForFile(
                        this, getPackageName() + ".provider", tempCameraFile);
                checkForMasterPassword(photoUri, tempCameraFile.getName(), true);
            } else {
                Toast.makeText(this, "Failed to capture photo", Toast.LENGTH_SHORT).show();
            }
        }
    }



    private String getFileNameFromUri(Uri uri) {
        String result = null;
        Cursor cursor = null;
        try {
            cursor = getContentResolver().query(uri, null, null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                int nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (nameIndex != -1) {
                    result = cursor.getString(nameIndex);
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }

        if (result == null || result.trim().isEmpty()) {
            String path = uri.getPath();
            if (path != null) {
                int cut = path.lastIndexOf('/');
                if (cut != -1) {
                    result = path.substring(cut + 1);
                }
            }
            if (result == null || result.trim().isEmpty()) {
                result = "Unknown";
            }
        }

        return result;
    }

    private void updateEmptyState() {
        if (fileNames.isEmpty()) {
            emptyText.setVisibility(View.VISIBLE);
            listView.setVisibility(View.GONE);
        } else {
            emptyText.setVisibility(View.GONE);
            listView.setVisibility(View.VISIBLE);
            listView.post(() -> {
                adapter.notifyDataSetChanged();
                listView.invalidateViews();
            });
        }
    }

    private void encryptSelectedFile(Uri uri, String fileName, String password) {
        // Show progress bar immediately (moved up)
        CardView progressContainer = findViewById(R.id.progress_container);
        ProgressBar progressBar = findViewById(R.id.progressBar);
        TextView progressText = findViewById(R.id.progressText);
        View progressOverlay = findViewById(R.id.progress_overlay);

        progressOverlay.setVisibility(View.VISIBLE);
        progressContainer.setVisibility(View.VISIBLE);
        progressBar.setProgress(0);
        progressText.setText("Progress: 0%");

        Executor executor = Executors.newSingleThreadExecutor();
        Handler handler = new Handler(Looper.getMainLooper());

        executor.execute(() -> {
            try {
                // ✅ Step 1: Copy file from Uri to internal cache
                File inputFile = new File(getCacheDir(), "temp_input");
                try (FileInputStream is = (FileInputStream) getContentResolver().openInputStream(uri);
                     FileOutputStream os = new FileOutputStream(inputFile)) {
                    byte[] buffer = new byte[4096];
                    int read;
                    while ((read = is.read(buffer)) != -1) {
                        os.write(buffer, 0, read);
                    }
                }

                // ✅ Step 2: Create output file
                File encryptedFile = new File(getFilesDir(), fileName + ".enc");

                // ✅ Step 3: Encrypt and update progress bar from background thread
                CryptoUtils.encryptFile(inputFile, encryptedFile, password, progress -> {
                    handler.post(() -> {
                        progressBar.setProgress(progress);
                        progressText.setText("Encrypting: " + progress + "%");
                    });
                });

                // ✅ Step 4: After encryption
                handler.post(() -> {
                    progressOverlay.setVisibility(View.GONE);
                    progressContainer.setVisibility(View.GONE);
                    Log.d("VaultLite", "Encrypted file created: " + encryptedFile.getAbsolutePath() + ", exists=" + encryptedFile.exists());
                    addFileToList(encryptedFile);
                    Toast.makeText(MainActivity.this, "Encryption complete", Toast.LENGTH_SHORT).show();

                    // ✅ ✅ ✅ ADD THIS BLOCK ↓↓↓
                    String masterPassword = MasterPasswordManager.getMasterPassword(this);
                    if (masterPassword != null && masterPassword.equals(password)) {
                        try {
                            MasterKey masterKey = new MasterKey.Builder(this)
                                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                                    .build();

                            SharedPreferences prefs = EncryptedSharedPreferences.create(
                                    this,
                                    "vaultlite_master_pref",
                                    masterKey,
                                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
                            );

                            Set<String> existing = prefs.getStringSet("master_encrypted_files", new HashSet<>());
                            Set<String> updated = new HashSet<>(existing);
                            updated.add(fileName + ".enc");  // store full filename
                            prefs.edit().putStringSet("master_encrypted_files", updated).apply();

                        } catch (Exception e) {
                            e.printStackTrace();
                        }
                    }
                    // ✅ ✅ ✅ END BLOCK

                    if (deleteOriginalRequested) {
                        deleteOriginalFile(uri);
                        deleteOriginalRequested = false;
                    }

                });

            } catch (Exception e) {
                handler.post(() -> {
                    progressContainer.setVisibility(View.GONE);
                    Toast.makeText(MainActivity.this, "Encryption failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
                });
                e.printStackTrace();
            }
        });
    }

    private void showPasswordPrompt(Uri fileUri, String fileName, boolean isCameraCapture) {
        // 0. First, show warning dialog before password input
        new AlertDialog.Builder(this)
                .setTitle("Important Notice")
                .setMessage("Once you encrypt this file with a password:\n\n" +
                        "• The password will NOT be saved anywhere.\n" +
                        "• If you forget it, the file CANNOT be recovered.\n" +
                        "• Choose a strong password you’ll remember.\n\n" +
                        "Proceed only if you understand this.")
                .setPositiveButton("I Understand", (infoDialog, which) -> {

                    if(!isCameraCapture)
                        showActualPasswordPrompt(fileUri, fileName, false);
                    else
                        showActualPasswordPrompt(fileUri, fileName, true);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showActualPasswordPrompt(Uri fileUri, String fileName, boolean isCameraCapture) {
        // 1. Inflate the custom password dialog view
        View view = getLayoutInflater().inflate(R.layout.dialog_set_password, null);

        EditText    pwdInput = view.findViewById(R.id.passwordInput);
        ProgressBar bar      = view.findViewById(R.id.strengthBar);
        TextView    label    = view.findViewById(R.id.strengthLabel);

        // 2. Hook up password strength meter
        PasswordStrengthMeter.attach(pwdInput, bar, label);

        // 3. Create the dialog
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle("Enter Password")
                .setView(view);

        builder.setPositiveButton("Next", (dialog, which) -> {
            String password = pwdInput.getText().toString().trim();

            if (password.isEmpty()) {
                Toast.makeText(this, "Password cannot be empty.", Toast.LENGTH_SHORT).show();
                return;
            }

            if (isCameraCapture) {

                deleteOriginalRequested = false;
                encryptSelectedFile(fileUri, fileName, password);
            } else {

                new AlertDialog.Builder(this)
                        .setTitle("Delete original file?")
                        .setMessage("Do you want to delete the original file after encryption?")
                        .setPositiveButton("Yes, delete", (d2, w2) -> {
                            deleteOriginalRequested = true;
                            encryptSelectedFile(fileUri, fileName, password);
                        })
                        .setNegativeButton("No, keep it", (d2, w2) -> {
                            deleteOriginalRequested = false;
                            encryptSelectedFile(fileUri, fileName, password);
                        })
                        .setCancelable(false)
                        .show();
            }
        });

        builder.setNegativeButton("Cancel", (d, w) -> d.cancel());
        builder.show();
    }


    private void loadEncryptedFiles() {
        File dir = getFilesDir();
        File[] files = dir.listFiles((d, name) -> name.endsWith(".enc"));
        if (files != null) {
            for (File file : files) {
                String displayName = file.getName().replace(".enc", "") + " (Encrypted)";
                if (!fileNames.contains(displayName)) {
                    fileNames.add(displayName);
                }
            }
            updateEmptyState();
        }
    }

    private void showPasswordPromptForDecryption(String encryptedFileName) {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Enter Password to Decrypt");

        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        builder.setView(input);

        builder.setPositiveButton("Decrypt", (dialog, which) -> {
            String password = input.getText().toString();
            decryptFile(encryptedFileName, password);
        });

        builder.setNegativeButton("Cancel", (dialog, which) -> dialog.cancel());

        builder.show();
    }

    private void decryptFile(String encryptedFileName, String password) {
        String baseName = encryptedFileName.replace(" (Encrypted)", "").replace(".enc", "");
        File encryptedFile = new File(getFilesDir(), baseName + ".enc");
        File decryptedFile = new File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS + "/VaultLiteDecrypted"),
                baseName
        );

        if (!decryptedFile.getParentFile().exists()) {
            decryptedFile.getParentFile().mkdirs();
        }

        CardView progressContainer = findViewById(R.id.progress_container);
        ProgressBar progressBar = findViewById(R.id.progressBar);
        TextView progressText = findViewById(R.id.progressText);
        View progressOverlay = findViewById(R.id.progress_overlay);

        progressOverlay.setVisibility(View.VISIBLE);
        progressContainer.setVisibility(View.VISIBLE);
        progressBar.setProgress(0);
        progressText.setText("Decrypting: 0%");

        Executor executor = Executors.newSingleThreadExecutor();
        Handler handler = new Handler(Looper.getMainLooper());

        executor.execute(() -> {
            try {
                CryptoUtils.decryptFile(encryptedFile, decryptedFile, password, progress -> {
                    handler.post(() -> {
                        progressBar.setProgress(progress);
                        progressText.setText("Decrypting: " + progress + "%");
                    });
                });

                // On successful decryption
                handler.post(() -> {
                    progressOverlay.setVisibility(View.GONE);
                    progressContainer.setVisibility(View.GONE);

                    boolean deleted = encryptedFile.delete();
                    if (!deleted) {
                        Toast.makeText(this, "Warning: Couldn't delete encrypted file", Toast.LENGTH_SHORT).show();
                    }

                    fileNames.remove(encryptedFileName);
                    adapter.notifyDataSetChanged();
                    updateEmptyState();

                    Snackbar.make(findViewById(android.R.id.content),
                                    "File decrypted to Downloads/VaultLiteDecrypted",
                                    Snackbar.LENGTH_LONG)
                            .setAction("View", v -> {
                                Uri fileUri = FileProvider.getUriForFile(
                                        this,
                                        getPackageName() + ".provider",
                                        decryptedFile
                                );
                                String mimeType = getMimeType(decryptedFile);
                                Intent openIntent = new Intent(Intent.ACTION_VIEW);
                                openIntent.setDataAndType(fileUri, mimeType);
                                openIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                                try {
                                    startActivity(Intent.createChooser(openIntent, "Open decrypted file"));
                                } catch (Exception e) {
                                    Toast.makeText(this, "No app to open this file", Toast.LENGTH_SHORT).show();
                                }
                            }).show();
                });

            } catch (Exception e) {
                handler.post(() -> {
                    progressOverlay.setVisibility(View.GONE);
                    progressContainer.setVisibility(View.GONE);
                    Toast.makeText(this, "Decryption failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
                });
                e.printStackTrace();
            }
        });
    }


    private String getMimeType(File file) {
        String extension = android.webkit.MimeTypeMap.getFileExtensionFromUrl(file.getAbsolutePath());
        if (extension != null) {
            return android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension.toLowerCase());
        }
        return "*/*";  // Fallback
    }

    private void showPasswordPromptForDeletion(String encryptedFileName) {
        // Build file object from name (remove " (Encrypted)" suffix and add ".enc")
        String baseName = encryptedFileName.replace(" (Encrypted)", "").replace(".enc", "");
        File encryptedFile = new File(getFilesDir(), baseName + ".enc");

        // Prompt for password
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Enter Password to Delete (Once Deleted File Cannot Be Recovered)");

        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        builder.setView(input);

        builder.setPositiveButton("Delete", (dialog, which) -> {
            String password = input.getText().toString();
            if (password.isEmpty()) {
                Toast.makeText(this, "Password cannot be empty", Toast.LENGTH_SHORT).show();
                return;
            }

            // Show progress UI
            CardView progressContainer = findViewById(R.id.progress_container);
            ProgressBar progressBar = findViewById(R.id.progressBar);
            TextView progressText = findViewById(R.id.progressText);
            View progressOverlay = findViewById(R.id.progress_overlay);

            progressOverlay.setVisibility(View.VISIBLE);
            progressContainer.setVisibility(View.VISIBLE);
            progressBar.setProgress(0);
            progressText.setText("Deleting: 0%");

            Executor executor = Executors.newSingleThreadExecutor();
            Handler handler = new Handler(Looper.getMainLooper());

            executor.execute(() -> {
                try {
                    // Temp file to verify password by decrypting
                    File tempOutput = new File(getCacheDir(), "temp_verify");

                    CryptoUtils.decryptFile(encryptedFile, tempOutput, password, progress -> {
                        handler.post(() -> {
                            progressBar.setProgress(progress);
                            progressText.setText("Deleting: " + progress + "%");
                        });
                    });

                    // Delete encrypted file after successful decrypt
                    boolean deleted = encryptedFile.delete();

                    // Clean up temp file
                    if (tempOutput.exists()) {
                        tempOutput.delete();
                    }

                    handler.post(() -> {
                        progressOverlay.setVisibility(View.GONE);
                        progressContainer.setVisibility(View.GONE);

                        if (deleted) {
                            // Remove from fileNames list and update adapter
                            fileNames.remove(encryptedFileName);
                            adapter.notifyDataSetChanged();
                            updateEmptyState();

                            Toast.makeText(this, "File deleted successfully", Toast.LENGTH_SHORT).show();
                        } else {
                            Toast.makeText(this, "Failed to delete file", Toast.LENGTH_SHORT).show();
                        }
                    });
                } catch (Exception e) {
                    e.printStackTrace();
                    handler.post(() -> {
                        progressOverlay.setVisibility(View.GONE);
                        progressContainer.setVisibility(View.GONE);
                        Toast.makeText(this, "Incorrect password or deletion failed", Toast.LENGTH_SHORT).show();
                    });
                }
            });
        });

        builder.setNegativeButton("Cancel", (dialog, which) -> dialog.cancel());

        builder.show();
    }

    private void addFileToList(File file) {
        String displayName = file.getName().replace(".enc", "") + " (Encrypted)";
        if (!fileNames.contains(displayName)) {
            fileNames.add(displayName);
            adapter.notifyDataSetChanged();
            updateEmptyState();
        }
    }

    private void showPasswordPromptForSharing(String encryptedFileName) {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Enter Password to Send Decrypted File");

        final EditText passwordInput = new EditText(this);
        passwordInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        builder.setView(passwordInput);

        builder.setPositiveButton("Send", (dialog, which) -> {
            String password = passwordInput.getText().toString().trim();

            // Clean file name (remove UI label and .enc extension)
            String originalName = encryptedFileName.replace(" (Encrypted)", "").replace(".enc", "");
            File encryptedFile = new File(getFilesDir(), originalName + ".enc");

            // Save temporarily in Downloads directly
            File decryptedFile = new File(getCacheDir(), originalName); // originalName has extension


            // Show progress UI
            CardView progressContainer = findViewById(R.id.progress_container);
            ProgressBar progressBar = findViewById(R.id.progressBar);
            TextView progressText = findViewById(R.id.progressText);
            View progressOverlay = findViewById(R.id.progress_overlay);

            progressOverlay.setVisibility(View.VISIBLE);
            progressContainer.setVisibility(View.VISIBLE);
            progressBar.setProgress(0);
            progressText.setText("Decrypting: 0%");

            Executor executor = Executors.newSingleThreadExecutor();
            Handler handler = new Handler(Looper.getMainLooper());

            executor.execute(() -> {
                try {
                    CryptoUtils.decryptFile(encryptedFile, decryptedFile, password, progress -> {
                        handler.post(() -> {
                            progressBar.setProgress(progress);
                            progressText.setText("Decrypting: " + progress + "%");
                        });
                    });

                    handler.post(() -> {
                        progressOverlay.setVisibility(View.GONE);
                        progressContainer.setVisibility(View.GONE);
                        Toast.makeText(this, "File decrypted successfully", Toast.LENGTH_SHORT).show();
                        shareDecryptedFileAndDelete(decryptedFile); // Share and delete after
                    });

                } catch (Exception e) {
                    e.printStackTrace();
                    handler.post(() -> {
                        progressOverlay.setVisibility(View.GONE);
                        progressContainer.setVisibility(View.GONE);
                        Toast.makeText(this, "Incorrect password or decryption failed.", Toast.LENGTH_SHORT).show();
                    });
                }
            });
        });

        builder.setNegativeButton("Cancel", (dialog, which) -> dialog.cancel());
        builder.show();
    }

    private void shareDecryptedFileAndDelete(File fileToShare) {
        Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".provider", fileToShare);

        // Detect MIME type
        String mimeType = getContentResolver().getType(uri);
        if (mimeType == null) mimeType = "*/*";

        // Share intent
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType(mimeType);
        intent.putExtra(Intent.EXTRA_STREAM, uri);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

        startActivity(Intent.createChooser(intent, "Send Decrypted File"));

        // 🔒 Delete AFTER ~20 seconds (plenty of time for WhatsApp to access)
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (fileToShare.exists()) {
                boolean deleted = fileToShare.delete();
                Log.d("VaultLite", deleted ? "Temp file deleted." : "Failed to delete file.");
            }
        }, 20000); // 20 seconds delay
    }


    private void showPasswordPromptForModifyDecrypt(String encryptedFileName) {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Enter Password to Decrypt for Modification");

        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        builder.setView(input);

        builder.setPositiveButton("Decrypt", (dialog, which) -> {
            String password = input.getText().toString();
            decryptFileForModification(encryptedFileName, password);
        });

        builder.setNegativeButton("Cancel", (dialog, which) -> dialog.cancel());

        builder.show();
    }

    private void decryptFileForModification(String encryptedFileName,
                                            String password) {

        String baseName = encryptedFileName
                .replace(" (Encrypted)","")
                .replace(".enc","");
        File encryptedFile = new File(getFilesDir(), baseName + ".enc");

        // ➊ create/clean target dir
        File dir = new File(MODIFY_DIR);
        if (!dir.exists()) dir.mkdirs();

        // ➋ put the first decrypted copy
        File decryptedFile = new File(dir, baseName);

        // ➌ UI…
        progressOverlay.setVisibility(View.VISIBLE);
        progressBar.setProgress(0);
        progressText.setText("Decrypting: 0%");
        progressBar.setVisibility(View.VISIBLE);
        progressText.setVisibility(View.VISIBLE);

        Executor executor = Executors.newSingleThreadExecutor();
        Handler handler = new Handler(Looper.getMainLooper());

        executor.execute(() -> {
            try {
                CryptoUtils.decryptFile(encryptedFile, decryptedFile, password,
                        p -> handler.post(() -> {
                            progressBar.setProgress(p);
                            progressText.setText("Decrypting: " + p + "%");
                        }));

                handler.post(() -> {
                    progressOverlay.setVisibility(View.GONE);
                    Toast.makeText(this,
                            "Decrypted to Downloads/VaultLiteModify. Open, edit & Save As a copy.",
                            Toast.LENGTH_LONG).show();

                    // Force MediaStore to index the decrypted file so it's visible in Gallery
                    MediaScannerConnection.scanFile(
                            this,
                            new String[]{decryptedFile.getAbsolutePath()},
                            null,
                            null
                    );

                    // ➍ remember state for the Finish button
                    currentModifyDecryptedFile   = decryptedFile;
                    currentModifyEncryptedFileName = encryptedFileName;
                    currentModifyPassword        = password;

                    // ➏ reveal Finish button
                    findViewById(R.id.button_finish).setVisibility(View.VISIBLE);
                });
            } catch (Exception e) {
                handler.post(() -> {
                    progressOverlay.setVisibility(View.GONE);
                    Toast.makeText(this,
                            "Decryption failed: " + e.getMessage(),
                            Toast.LENGTH_LONG).show();
                });
                e.printStackTrace();
            }
        });
    }

    private String getMimeType(String fileName) {
        String ext = MimeTypeMap.getFileExtensionFromUrl(fileName);
        String mime = ext != null ? MimeTypeMap.getSingleton()
                .getMimeTypeFromExtension(ext) : null;
        return mime != null ? mime : "*/*";
    }

    private void reencryptModifiedFile(String encryptedFileName, File decryptedFile, String password) {

        if (progressOverlay == null) {
            progressOverlay = findViewById(R.id.progress_container);
            progressBar     = findViewById(R.id.progressBar);
            progressText    = findViewById(R.id.progressText);
        }

        String baseName = encryptedFileName.replace(" (Encrypted)", "").replace(".enc", "");
        File encryptedFile = new File(getFilesDir(), baseName + ".enc");

        progressOverlay.setVisibility(View.VISIBLE);
        progressBar.setProgress(0);
        progressText.setText("Encrypting modified file: 0%");

        Executor executor = Executors.newSingleThreadExecutor();
        Handler handler = new Handler(Looper.getMainLooper());

        executor.execute(() -> {
            try {
                CryptoUtils.encryptFile(decryptedFile, encryptedFile, password, progress -> {
                    handler.post(() -> {
                        progressBar.setProgress(progress);
                        progressText.setText("Encrypting modified file: " + progress + "%");
                    });
                });

                handler.post(() -> {
                    progressOverlay.setVisibility(View.GONE);
                    Toast.makeText(this, "File re-encrypted successfully.", Toast.LENGTH_SHORT).show();

                    // Clean up decrypted file after re-encryption
                    boolean deleted = decryptedFile.delete();
                    if (!deleted) {
                        Toast.makeText(this, "Warning: Couldn't delete modified decrypted file", Toast.LENGTH_SHORT).show();
                    }

                    // Hide Finish button and clear current modify state
                    findViewById(R.id.button_finish).setVisibility(View.GONE);
                    currentModifyDecryptedFile = null;
                    currentModifyEncryptedFileName = null;
                    currentModifyPassword = null;

                    // Refresh list and UI if needed
                    if (!fileNames.contains(encryptedFileName)) {
                        fileNames.add(encryptedFileName);
                        adapter.notifyDataSetChanged();
                        updateEmptyState();
                    }
                });
            } catch (Exception e) {
                handler.post(() -> {
                    progressOverlay.setVisibility(View.GONE);
                    Toast.makeText(this, "File re-encrypted successfully.", Toast.LENGTH_SHORT).show();

                    // Hide Finish button and clear state
                    findViewById(R.id.button_finish).setVisibility(View.GONE);
                    currentModifyDecryptedFile = null;
                    currentModifyEncryptedFileName = null;
                    currentModifyPassword = null;

                    // Delay deletion by 1 second to avoid MediaProvider error
                    new Handler(Looper.getMainLooper()).postDelayed(() -> {
                        deleteLeftovers(baseName); // delete edited + temp files
                    }, 1000); // wait 1 second
                });
                e.printStackTrace();
            }
        });

        deleteLeftovers(baseName);

        findViewById(R.id.button_finish).setVisibility(View.GONE);
        currentModifyDecryptedFile     = null;
        currentModifyEncryptedFileName = null;
        currentModifyPassword          = null;

    }

    private void deleteLeftovers(String baseName) {
        File dir = new File(MODIFY_DIR);
        File[] leftovers = dir.listFiles((d,f) -> f.startsWith(baseName));
        if (leftovers != null) {
            for (File f : leftovers) f.delete();
        }
    }

    private void deleteOriginalFile(Uri uri) {
        try {
            DocumentFile doc = DocumentFile.fromSingleUri(this, uri);
            if (doc != null && doc.canWrite() && doc.delete()) {
                Toast.makeText(this, "Original file deleted", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, "Couldn't delete original file", Toast.LENGTH_SHORT).show();
            }
        } catch (Exception e) {
            Log.e("VaultLite", "Deletion failed", e);
        }
    }

    private void showRenameDialog(String displayName) {

        final String suffix = " (Encrypted)";
        if (!displayName.endsWith(suffix)) {
            Toast.makeText(this, "Unrecognised item: " + displayName, Toast.LENGTH_SHORT).show();
            return;
        }

        final String baseName      = displayName.substring(0, displayName.length() - suffix.length());
        final String actualOldName = baseName + ".enc";

        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Rename file");

        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setText(baseName);
        builder.setView(input);

        builder.setPositiveButton("OK", (d, which) -> {
            String newBase = input.getText().toString().trim();

            if (newBase.isEmpty()) {
                Toast.makeText(this, "Name cannot be empty", Toast.LENGTH_SHORT).show();
                return;
            }
            if (!newBase.matches("^[\\w\\-. ]+$")) {   // simple safe‑char check
                Toast.makeText(this, "Illegal characters in name", Toast.LENGTH_SHORT).show();
                return;
            }

            String oldExt = "";                                   // e.g. "jpg"
            int dotPos = baseName.lastIndexOf('.');
            if (dotPos != -1) oldExt = baseName.substring(dotPos + 1);   // keep "jpg" in "secret.jpg"

            String typed = input.getText().toString().trim();     // what user typed

            String newBaseWithExt;
            if (typed.contains(".")) {
                // user already included an extension like "holiday.png"
                newBaseWithExt = typed;
            } else if (!oldExt.isEmpty()) {
                // user omitted extension → restore the old one
                newBaseWithExt = typed + "." + oldExt;            // "secret" → "secret.jpg"
            } else {
                // no old extension at all
                newBaseWithExt = typed;
            }

            File dir        = getFilesDir();                   // /data/data/…/files
            File oldFile    = new File(dir, actualOldName);    // "mysecretfile.enc"
            File newFile = new File(dir, newBaseWithExt + ".enc");

            if (!oldFile.exists()) {
                Toast.makeText(this,
                        "Original file not found:\n" + oldFile.getAbsolutePath(),
                        Toast.LENGTH_LONG).show();
                return;
            }
            if (newFile.exists()) {
                Toast.makeText(this,
                        "File with that name already exists", Toast.LENGTH_SHORT).show();
                return;
            }

            if (oldFile.renameTo(newFile)) {

                String newDisplay = newBaseWithExt + suffix;
                int idx = fileNames.indexOf(displayName);
                if (idx != -1) {
                    fileNames.set(idx, newDisplay);
                    adapter.notifyDataSetChanged();
                }
                Toast.makeText(this, "Renamed successfully", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, "Rename failed", Toast.LENGTH_SHORT).show();
            }
        });

        builder.setNegativeButton("Cancel", (d, w) -> d.dismiss());
        builder.show();
    }

    private void initFab() {
        FloatingActionButton fab = findViewById(R.id.fab_add_file);
        fab.setOnClickListener(v -> {
            String[] opts = {"Import from device", "Take photo"};
            new AlertDialog.Builder(this)
                    .setTitle("Add file")
                    .setItems(opts, (d, which) -> {
                        if (which == 0) openFilePicker();     // existing method
                        else if (which == 1) openCamera();
                    }).show();
        });
    }

    private void openCamera() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {

            // Ask permission (only when needed)
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.CAMERA}, REQ_CAMERA_PERM);
            return;
        }

        // Permission granted — proceed to launch camera
        File dir = new File(getExternalFilesDir(Environment.DIRECTORY_PICTURES), "camera");
        if (!dir.exists()) dir.mkdirs();

        tempCameraFile = new File(dir, "IMG_" + System.currentTimeMillis() + ".jpg");

        Uri uri = FileProvider.getUriForFile(
                this, getPackageName() + ".provider", tempCameraFile);

        Intent cam = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
        cam.putExtra(MediaStore.EXTRA_OUTPUT, uri);
        cam.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);

        // Grant URI to all camera packages
        for (ResolveInfo ri : getPackageManager()
                .queryIntentActivities(cam, PackageManager.MATCH_DEFAULT_ONLY)) {
            grantUriPermission(ri.activityInfo.packageName, uri,
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        }

        if (cam.resolveActivity(getPackageManager()) != null) {
            startActivityForResult(cam, CAPTURE_PHOTO_REQUEST);
        } else {
            Toast.makeText(this, "No camera app found", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);

        if (requestCode == REQ_CAMERA_PERM) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                openCamera(); // retry now that permission is granted
            } else {
                Toast.makeText(this, "Camera permission denied", Toast.LENGTH_SHORT).show();
            }
        }

    }


    private void saveFcmTokenToFirestore(String username) {
        FirebaseMessaging.getInstance().getToken()
                .addOnCompleteListener(task -> {
                    if (!task.isSuccessful()) {
                        Log.w("VaultLite", "Fetching FCM token failed", task.getException());
                        return;
                    }

                    String token = task.getResult();
                    Log.d("VaultLite", "FCM Token: " + token);

                    Map<String, Object> data = new HashMap<>();
                    data.put("token", token);
                    data.put("name", username);
                    data.put("last_updated", FieldValue.serverTimestamp());  // 🔥 Adds timestamp

                    FirebaseFirestore.getInstance()
                            .collection("fcm_tokens")
                            .document(username)
                            .set(data, SetOptions.merge())
                            .addOnSuccessListener(unused ->
                                    Log.d("VaultLite", "Token saved under username: " + username))
                            .addOnFailureListener(e ->
                                    Log.e("VaultLite", "Error saving token", e));
                });
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemBars();
    }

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

    protected void onStop() {
        super.onStop();
        wipeCache();
    }

    private File findNewestEditedCopy() {
        File dir = new File(MODIFY_DIR);
        File[] all = dir.listFiles();
        if (all == null || all.length == 0) return null;

        // name of the stub we created during decrypt
        String baseName = currentModifyEncryptedFileName
                .replace(" (Encrypted)", "")
                .replace(".enc", "");
        File stub = new File(dir, baseName + getExtension(all));  // keep extension if present

        // separate “stub” from “everything else”
        List<File> others = new ArrayList<>();
        for (File f : all) {
            if (!f.getName().equals(stub.getName())) others.add(f);
        }

        File newest;
        if (!others.isEmpty()) {     // we have a user‑saved copy → use it
            newest = Collections.max(others, Comparator.comparingLong(File::lastModified));
        } else {                     // user overwrote the stub → use stub
            newest = stub;
        }

        Log.d("VaultLite", "Final file selected for encryption: " + newest.getAbsolutePath());
        return newest;
    }

    private String getExtension(File[] files) {
        // grabs .mp4 / .txt / .pdf from the first entry – good enough for our case
        for (File f : files) {
            String name = f.getName();
            int dot = name.lastIndexOf('.');
            if (dot > 0) return name.substring(dot);
        }
        return "";   // fallback
    }

    private void wipeCache() {
        File cacheDir = getCacheDir();          // /data/data/your.pkg/cache
        if (cacheDir != null && cacheDir.isDirectory()) {
            for (File f : cacheDir.listFiles()) {
                deleteRecursive(f);             // handles files *and* folders
            }
        }
    }

    private void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;

        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) {
                for (File child : kids) deleteRecursive(child);
            }
        }
        f.delete();                             // last step: remove file OR empty dir
    }

    private void showPasswordPromptForViewing(String encryptedFileName) {
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);

        new AlertDialog.Builder(this)
                .setTitle("Enter password to view")
                .setView(input)
                .setPositiveButton("OK", (d, w) ->
                        viewEncryptedFile(encryptedFileName, input.getText().toString()))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void viewEncryptedFile(String encryptedDisplayName, String password) {

        String baseName = encryptedDisplayName
                .replace(" (Encrypted)", "")
                .replace(".enc", "");
        File encFile  = new File(getFilesDir(), baseName + ".enc");

        File tempDir  = new File(getCacheDir(), "view");
        if (!tempDir.exists()) tempDir.mkdirs();

        File tempFile = new File(tempDir, baseName);   // same extension as original

        String decoyKey = baseName + ".enc";

        Uri decoy = DecoyManager.getDecoyFileIfMatch(
                this,
                decoyKey,
                password);

        if (decoy != null) {
            openFileUri(decoy);
            return;
        }

        CardView  progressContainer = findViewById(R.id.progress_container);
        ProgressBar progressBar     = findViewById(R.id.progressBar);
        TextView  progressText      = findViewById(R.id.progressText);
        View      progressOverlay   = findViewById(R.id.progress_overlay);

        progressOverlay.setVisibility(View.VISIBLE);
        progressContainer.setVisibility(View.VISIBLE);
        progressBar.setProgress(0);
        progressText.setText("Decrypting: 0%");


        Executor executor = Executors.newSingleThreadExecutor();
        Handler  handler  = new Handler(Looper.getMainLooper());

        executor.execute(() -> {
            try {

                CryptoUtils.decryptFile(encFile, tempFile, password, prog -> {
                    handler.post(() -> {
                        progressBar.setProgress(prog);
                        progressText.setText("Decrypting: " + prog + "%");
                    });
                });

                // ╔═ Done → hide overlay & open viewer on UI thread
                handler.post(() -> {
                    progressOverlay.setVisibility(View.GONE);
                    progressContainer.setVisibility(View.GONE);

                    Uri uri = FileProvider.getUriForFile(
                            this, getPackageName() + ".provider", tempFile);

                    String mime = URLConnection
                            .guessContentTypeFromName(tempFile.getName());
                    if (mime == null) mime = "*/*";

                    Intent view = new Intent(Intent.ACTION_VIEW)
                            .setDataAndType(uri, mime)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

                    try {
                        startActivity(Intent.createChooser(view, "Open with"));
                    } catch (ActivityNotFoundException e) {
                        Toast.makeText(this,
                                "No app found to open this file",
                                Toast.LENGTH_LONG).show();
                    }

                    // Auto-purge after 2 min
                    new Handler(Looper.getMainLooper()).postDelayed(() -> {
                        if (tempFile.exists()) tempFile.delete();
                    }, 120_000);
                });

            } catch (Exception ex) {
                ex.printStackTrace();
                handler.post(() -> {
                    progressOverlay.setVisibility(View.GONE);
                    progressContainer.setVisibility(View.GONE);
                    Toast.makeText(this,
                            "Unable to view file: " + ex.getMessage(),
                            Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void openFilePicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_LOCAL_ONLY, true);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(intent, PICK_FILE_REQUEST_CODE);
    }

    private void openFileUri(Uri uri) {
        Intent intent = new Intent(Intent.ACTION_VIEW)
                .setData(uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

        try {
            startActivity(Intent.createChooser(intent, "Open with"));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "No app can open this file", Toast.LENGTH_SHORT).show();
        }
    }

    private void checkForMasterPassword(Uri uri, String fileName, boolean isCameraCapture) {
        File existingEncryptedFile = new File(getFilesDir(), fileName + ".enc");

        if (existingEncryptedFile.exists()) {
            new AlertDialog.Builder(this)
                    .setTitle("Duplicate File Detected")
                    .setMessage("A file with the same name already exists in encrypted form. Please rename the file or choose a different one.")
                    .setPositiveButton("OK", null)
                    .show();
            return;
        }

        String savedPassword = MasterPasswordManager.getMasterPassword(this);

        if (savedPassword != null) {
            if (isCameraCapture) {
                deleteOriginalRequested = false;
                encryptSelectedFile(uri, fileName, savedPassword);
            } else {
                new AlertDialog.Builder(this)
                        .setTitle("Delete original file?")
                        .setMessage("Do you want to delete the original file after encryption?")
                        .setPositiveButton("Yes, delete", (dialog, which) -> {
                            deleteOriginalRequested = true;
                            encryptSelectedFile(uri, fileName, savedPassword);
                        })
                        .setNegativeButton("No, keep it", (dialog, which) -> {
                            deleteOriginalRequested = false;
                            encryptSelectedFile(uri, fileName, savedPassword);
                        })
                        .setCancelable(false)
                        .show();
            }

        } else if (MasterPasswordManager.isMasterPasswordDeclined(this)) {
            showPasswordPrompt(uri, fileName, isCameraCapture);

        } else {
            new AlertDialog.Builder(this)
                    .setTitle("Use One Password for All Files?")
                    .setMessage("Would you like to set a single strong password to use for encrypting all files from now on? You’ll only need to enter it once.")
                    .setPositiveButton("Yes", (dialog, which) -> {
                        showSetMasterPasswordPrompt(uri, fileName, isCameraCapture);
                    })
                    .setNegativeButton("No", (dialog, which) -> {
                        MasterPasswordManager.setDeclined(MainActivity.this);
                        showPasswordPrompt(uri, fileName, isCameraCapture);
                    })
                    .setCancelable(false)
                    .show();
        }
    }

    private void showSetMasterPasswordPrompt(Uri fileUri, String fileName, boolean isCameraCapture) {
        View view = getLayoutInflater().inflate(R.layout.dialog_set_password, null);
        EditText pwdInput = view.findViewById(R.id.passwordInput);
        ProgressBar bar = view.findViewById(R.id.strengthBar);
        TextView label = view.findViewById(R.id.strengthLabel);

        PasswordStrengthMeter.attach(pwdInput, bar, label);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Set Strong Password")
                .setView(view)
                .setCancelable(false)
                .setNegativeButton("Cancel", (d, w) -> d.cancel())
                .create();

        dialog.setButton(AlertDialog.BUTTON_POSITIVE, "Set Password", (d, w) -> {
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

                if (strength == PasswordStrengthMeter.Strength.WEAK ||
                        strength == PasswordStrengthMeter.Strength.TOO_SHORT ||
                        strength == PasswordStrengthMeter.Strength.MEDIUM) {

                    Toast.makeText(this, "Please choose a strong password.", Toast.LENGTH_LONG).show();
                    return;
                }

                // ✅ Password is strong, save it
                MasterPasswordManager.saveMasterPassword(this, password);

                // ✅ Ask whether to delete the original file (like in regular prompt)
                if (isCameraCapture) {
                    deleteOriginalRequested = false;
                    encryptSelectedFile(fileUri, fileName, password);
                    dialog.dismiss();
                } else {
                    new AlertDialog.Builder(this)
                            .setTitle("Delete original file?")
                            .setMessage("Do you want to delete the original file after encryption?")
                            .setPositiveButton("Yes, delete", (d2, w2) -> {
                                deleteOriginalRequested = true;
                                encryptSelectedFile(fileUri, fileName, password);
                            })
                            .setNegativeButton("No, keep it", (d2, w2) -> {
                                deleteOriginalRequested = false;
                                encryptSelectedFile(fileUri, fileName, password);
                            })
                            .setOnDismissListener(d2 -> dialog.dismiss())
                            .show();
                }
            });
        });

        dialog.show();
    }

    private void handleRePassword(String fileName) {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Enter Master Password");

        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        builder.setView(input);

        builder.setPositiveButton("Next", (dialog, which) -> {
            String masterPassword = input.getText().toString();

            if (!MasterPasswordManager.verifyMasterPassword(this, masterPassword)) {
                Toast.makeText(this, "Incorrect master password", Toast.LENGTH_SHORT).show();
                return;
            }

            // Ask for new password
            AlertDialog.Builder newPassDialog = new AlertDialog.Builder(this);
            newPassDialog.setTitle("Set New Password for File");

            final EditText newPassInput = new EditText(this);
            newPassInput.setHint("New Password");
            newPassInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            newPassDialog.setView(newPassInput);

            newPassDialog.setPositiveButton("Encrypt", (d, w) -> {
                String newPassword = newPassInput.getText().toString().trim();

                if (newPassword.isEmpty()) {
                    Toast.makeText(this, "Password cannot be empty", Toast.LENGTH_SHORT).show();
                    return;
                }

                try {
                    // ✅ Remove suffix and ensure .enc is preserved
                    String actualFileName = fileName.replace(" (Encrypted)", "").trim();
                    if (!actualFileName.endsWith(".enc")) {
                        actualFileName += ".enc";
                    }

                    File encryptedFile = new File(getFilesDir(), actualFileName);
                    Log.d("DEBUG", "originalFile: " + encryptedFile.getAbsolutePath() + ", exists=" + encryptedFile.exists());

                    if (!encryptedFile.exists()) {
                        Toast.makeText(this, "Original file not found", Toast.LENGTH_SHORT).show();
                        return;
                    }

                    File decryptedTemp = File.createTempFile("decrypted_", null, getCacheDir());

                    // ✅ Decrypt with master password
                    CryptoUtils.decryptFile(encryptedFile, decryptedTemp, masterPassword, null);

                    // ✅ Re-encrypt with new password
                    CryptoUtils.encryptFile(decryptedTemp, encryptedFile, newPassword, null);
                    decryptedTemp.delete();

                    // ✅ Remove from master list
                    MasterPasswordManager.removeFileFromMasterList(this, actualFileName);

                    Toast.makeText(this, "Re-passworded successfully", Toast.LENGTH_SHORT).show();

                } catch (Exception e) {
                    e.printStackTrace();
                    Toast.makeText(this, "Error: " + e.getMessage(), Toast.LENGTH_LONG).show();
                }
            });

            newPassDialog.setNegativeButton("Cancel", null);
            newPassDialog.show();
        });

        builder.setNegativeButton("Cancel", null);
        builder.show();
    }

}
