package com.shlok.vaultlite;

import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.util.Log;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.cardview.widget.CardView;
import androidx.core.content.FileProvider;

import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.google.android.material.snackbar.Snackbar;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.net.URLConnection;
import java.util.ArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import android.os.Handler;

public class MainActivity extends AppCompatActivity {

    private static final int PICK_FILE_REQUEST_CODE = 1001;

    private ArrayList<String> fileNames = new ArrayList<>();
    private ArrayAdapter<String> adapter;
    private TextView emptyText;
    private ListView listView;
    ProgressBar progressBar;
    TextView progressText;
    View progressOverlay;


    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        emptyText = findViewById(R.id.text_empty);
        listView = findViewById(R.id.file_list_view);
        progressBar = findViewById(R.id.progressBar);
        progressText = findViewById(R.id.progressText);
        progressOverlay = findViewById(R.id.progress_container);

        cleanViewCache();


        adapter = new FileListAdapter(this, fileNames, new FileListAdapter.FileActionListener() {
            @Override
            public void onDecryptClick(String fileName) {
                showPasswordPromptForDecryption(fileName);
            }

            @Override
            public void onDeleteClick(String fileName) {
                showPasswordPromptForDeletion(fileName);
            }
//            @Override
//            public void onModifyClick(String encryptedFileName) {
//                showPasswordPromptForModifyDecrypt(encryptedFileName);
//            }

            @Override
            public void onShareClick(String encryptedFileName) {
                showPasswordPromptForSharing(encryptedFileName);
            }

            @Override
            public void onViewClick(String f) {
                showPasswordPromptForViewing(f);
            }
        });
        listView.setAdapter(adapter);

        loadEncryptedFiles();

        File decryptedDir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "VaultLiteDecrypted");
        if (!decryptedDir.exists()) {
            decryptedDir.mkdirs();
        }

//        findViewById(R.id.button_finish).setOnClickListener(v -> {
//            if (currentModifyDecryptedFile != null && currentModifyEncryptedFileName != null && currentModifyPassword != null) {
//                reencryptModifiedFile(currentModifyEncryptedFileName, currentModifyDecryptedFile, currentModifyPassword);
//            }
//        });

        FloatingActionButton fab = findViewById(R.id.fab_add_file);
        fab.setOnClickListener(v -> openFilePicker());

        updateEmptyState();
    }

    private void cleanViewCache() {
        File dir = new File(getCacheDir(), "view");
        if (dir.exists()) for (File f : dir.listFiles()) f.delete();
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

        // ╔═ Prep source / target files
        String baseName = encryptedDisplayName
                .replace(" (Encrypted)", "")
                .replace(".enc", "");
        File encFile  = new File(getFilesDir(), baseName + ".enc");

        File tempDir  = new File(getCacheDir(), "view");
        if (!tempDir.exists()) tempDir.mkdirs();

        File tempFile = new File(tempDir, baseName);   // same extension as original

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
                // ╔═ ⭐ REAL WORK — 4-arg decrypt with progress callback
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

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == PICK_FILE_REQUEST_CODE && resultCode == RESULT_OK && data != null) {
            Uri uri = data.getData();
            if (uri != null) {
                getContentResolver().takePersistableUriPermission(uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);

                String fileName = getFileNameFromUri(uri);

                if (fileName != null && !fileName.trim().isEmpty()) {
                    showPasswordPrompt(uri, fileName);
                }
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
                    addFileToList(encryptedFile);
                    Toast.makeText(MainActivity.this, "Encryption complete", Toast.LENGTH_SHORT).show();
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

    private void showPasswordPrompt(Uri fileUri, String fileName) {
        androidx.appcompat.app.AlertDialog.Builder builder = new androidx.appcompat.app.AlertDialog.Builder(this);
        builder.setTitle("Enter Password");

        final android.widget.EditText input = new android.widget.EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        builder.setView(input);

        builder.setPositiveButton("Encrypt", (dialog, which) -> {
            String password = input.getText().toString();
            encryptSelectedFile(fileUri, fileName, password);
        });

        builder.setNegativeButton("Cancel", (dialog, which) -> dialog.cancel());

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



//    private void showPasswordPromptForModifyDecrypt(String encryptedFileName) {
//        AlertDialog.Builder builder = new AlertDialog.Builder(this);
//        builder.setTitle("Enter Password to Decrypt for Modification");
//
//        final EditText input = new EditText(this);
//        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
//        builder.setView(input);
//
//        builder.setPositiveButton("Decrypt", (dialog, which) -> {
//            String password = input.getText().toString();
//            decryptFileForModification(encryptedFileName, password);
//        });
//
//        builder.setNegativeButton("Cancel", (dialog, which) -> dialog.cancel());
//
//        builder.show();
//    }
//
//    private void decryptFileForModification(String encryptedFileName, String password) {
//        String baseName = encryptedFileName.replace(" (Encrypted)", "").replace(".enc", "");
//        File encryptedFile = new File(getFilesDir(), baseName + ".enc");
//        File decryptedFile = new File(
//                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS + "/VaultLiteModify"),
//                baseName
//        );
//
//        if (!decryptedFile.getParentFile().exists()) {
//            decryptedFile.getParentFile().mkdirs();
//        }
//
//        progressOverlay.setVisibility(View.VISIBLE);
//        progressBar.setProgress(0);
//        progressText.setText("Decrypting: 0%");
//        progressOverlay.setVisibility(View.VISIBLE);
//        progressBar.setVisibility(View.VISIBLE);
//        progressText.setVisibility(View.VISIBLE);
//
//        Executor executor = Executors.newSingleThreadExecutor();
//        Handler handler = new Handler(Looper.getMainLooper());
//
//        executor.execute(() -> {
//            try {
//                CryptoUtils.decryptFile(encryptedFile, decryptedFile, password, progress -> {
//                    handler.post(() -> {
//                        progressBar.setProgress(progress);
//                        progressText.setText("Decrypting: " + progress + "%");
//                    });
//                });
//
//                handler.post(() -> {
//                    progressOverlay.setVisibility(View.GONE);
//                    Toast.makeText(this, "File decrypted to Downloads/VaultLiteModify folder.\nPlease modify using any app.", Toast.LENGTH_LONG).show();
//
//                    // Store current state for finish operation
//                    currentModifyDecryptedFile = decryptedFile;
//                    currentModifyEncryptedFileName = encryptedFileName;
//                    currentModifyPassword = password;
//
//                    // Show Finish button
//                    findViewById(R.id.button_finish).setVisibility(View.VISIBLE);
//                });
//            } catch (Exception e) {
//                handler.post(() -> {
//                    progressOverlay.setVisibility(View.GONE);
//                    Toast.makeText(this, "Decryption failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
//                });
//                e.printStackTrace();
//            }
//        });
//    }
//
//    private void reencryptModifiedFile(String encryptedFileName, File decryptedFile, String password) {
//        String baseName = encryptedFileName.replace(" (Encrypted)", "").replace(".enc", "");
//        File encryptedFile = new File(getFilesDir(), baseName + ".enc");
//
//        progressOverlay.setVisibility(View.VISIBLE);
//        progressBar.setProgress(0);
//        progressText.setText("Encrypting modified file: 0%");
//
//        Executor executor = Executors.newSingleThreadExecutor();
//        Handler handler = new Handler(Looper.getMainLooper());
//
//        executor.execute(() -> {
//            try {
//                CryptoUtils.encryptFile(decryptedFile, encryptedFile, password, progress -> {
//                    handler.post(() -> {
//                        progressBar.setProgress(progress);
//                        progressText.setText("Encrypting modified file: " + progress + "%");
//                    });
//                });
//
//                handler.post(() -> {
//                    progressOverlay.setVisibility(View.GONE);
//                    Toast.makeText(this, "File re-encrypted successfully.", Toast.LENGTH_SHORT).show();
//
//                    // Clean up decrypted file after re-encryption
//                    boolean deleted = decryptedFile.delete();
//                    if (!deleted) {
//                        Toast.makeText(this, "Warning: Couldn't delete modified decrypted file", Toast.LENGTH_SHORT).show();
//                    }
//
//                    // Hide Finish button and clear current modify state
//                    findViewById(R.id.button_finish).setVisibility(View.GONE);
//                    currentModifyDecryptedFile = null;
//                    currentModifyEncryptedFileName = null;
//                    currentModifyPassword = null;
//
//                    // Refresh list and UI if needed
//                    if (!fileNames.contains(encryptedFileName)) {
//                        fileNames.add(encryptedFileName);
//                        adapter.notifyDataSetChanged();
//                        updateEmptyState();
//                    }
//                });
//            } catch (Exception e) {
//                handler.post(() -> {
//                    progressOverlay.setVisibility(View.GONE);
//                    Toast.makeText(this, "Encryption failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
//                });
//                e.printStackTrace();
//            }
//        });
//    }

}
