package com.shlok.vaultlite;

import android.app.AlertDialog;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.text.InputType;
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


        adapter = new FileListAdapter(this, fileNames, new FileListAdapter.FileActionListener() {
            @Override
            public void onDecryptClick(String fileName) {
                showPasswordPromptForDecryption(fileName);
            }

            @Override
            public void onDeleteClick(String fileName) {
                showPasswordPromptForDeletion(fileName);
            }
        });
        listView.setAdapter(adapter);

        loadEncryptedFiles();

        File decryptedDir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "VaultLiteDecrypted");
        if (!decryptedDir.exists()) {
            decryptedDir.mkdirs();
        }

        FloatingActionButton fab = findViewById(R.id.fab_add_file);
        fab.setOnClickListener(v -> openFilePicker());

        updateEmptyState();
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
                        progressText.setText("Progress: " + progress + "%");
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
        try {
            String baseName = encryptedFileName.replace(" (Encrypted)", "").replace(".enc", "");
            File encryptedFile = new File(getFilesDir(), baseName + ".enc");
            File decryptedFile = new File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS + "/VaultLiteDecrypted"),
                    baseName
            );

            // Create folder if it doesn't exist
            if (!decryptedFile.getParentFile().exists()) {
                decryptedFile.getParentFile().mkdirs();
            }

            CryptoUtils.decryptFile(encryptedFile, decryptedFile, password);

            // ✅ Delete encrypted file
            if (encryptedFile.exists()) {
                boolean deleted = encryptedFile.delete();
                if (!deleted) {
                    Toast.makeText(this, "Warning: Couldn't delete encrypted file", Toast.LENGTH_SHORT).show();
                }
            }

            // ✅ Remove from list
            // ✅ Remove from list and refresh
            fileNames.remove(encryptedFileName);
            adapter.notifyDataSetChanged();
            updateEmptyState();

            // ✅ Snackbar with "View" button
            Snackbar.make(findViewById(android.R.id.content),
                            "File decrypted to Downloads/VaultLiteDecrypted",
                            Snackbar.LENGTH_LONG)
                    .setAction("View", v -> {

                        Uri fileUri = FileProvider.getUriForFile(
                                this,
                                getPackageName() + ".provider",
                                decryptedFile
                        );

                        // Get MIME type dynamically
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

        } catch (Exception e) {
            e.printStackTrace();
            Toast.makeText(this, "Decryption failed", Toast.LENGTH_SHORT).show();
        }
    }


    private String getMimeType(File file) {
        String extension = android.webkit.MimeTypeMap.getFileExtensionFromUrl(file.getAbsolutePath());
        if (extension != null) {
            return android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension.toLowerCase());
        }
        return "*/*";  // Fallback
    }

    private void showPasswordPromptForDeletion(String fileName) {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Enter Password to Delete (Once Deleted File Cannot Be Recovered");

        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        builder.setView(input);

        builder.setPositiveButton("Delete", (dialog, which) -> {
            String password = input.getText().toString();
            try {
                File encryptedFile = new File(getFilesDir(), fileName.replace(" (Encrypted)", "") + ".enc");

                // Try decrypting to temp file to verify password
                File tempOutput = new File(getCacheDir(), "temp_verify");
                CryptoUtils.decryptFile(encryptedFile, tempOutput, password);

                // If no exception, delete encrypted file and update UI
                boolean deleted = encryptedFile.delete();
                if (deleted) {
                    fileNames.remove(fileName);
                    adapter.notifyDataSetChanged();
                    updateEmptyState();
                    Toast.makeText(this, "File deleted", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, "Couldn't delete file", Toast.LENGTH_SHORT).show();
                }

                tempOutput.delete(); // cleanup temp file

            } catch (Exception e) {
                Toast.makeText(this, "Incorrect password", Toast.LENGTH_SHORT).show();
            }
        });

        builder.setNegativeButton("Cancel", (dialog, which) -> dialog.cancel());

        builder.show();
    }

    private void encryptLargeFile(File inputFile, File outputFile, String password) {
        // Show the progress container
        CardView progressContainer = findViewById(R.id.progress_container);
        ProgressBar progressBar = findViewById(R.id.progressBar);
        TextView progressText = findViewById(R.id.progressText);

        progressContainer.setVisibility(View.VISIBLE);
        progressBar.setProgress(0);
        progressText.setText("Progress: 0%");

        // Background thread for encryption
        Executor executor = Executors.newSingleThreadExecutor();
        Handler handler = new Handler(Looper.getMainLooper());

        executor.execute(() -> {
            try {
                // Run encryption with progress callback
                CryptoUtils.encryptFile(inputFile, outputFile, password, progress -> {
                    handler.post(() -> {
                        progressBar.setProgress(progress);
                        progressText.setText("Progress: " + progress + "%");
                    });
                });

                // Encryption finished – update UI
                handler.post(() -> {
                    progressContainer.setVisibility(View.GONE);
                    addFileToList(outputFile); // ✅ Only add file to list now
                    Toast.makeText(MainActivity.this, "Encryption complete", Toast.LENGTH_SHORT).show();
                });

            } catch (Exception e) {
                handler.post(() -> {
                    progressContainer.setVisibility(View.GONE);
                    Toast.makeText(MainActivity.this, "Encryption failed", Toast.LENGTH_SHORT).show();
                });
                e.printStackTrace();
            }
        });
    }

    private void addFileToList(File file) {
        String displayName = file.getName().replace(".enc", "") + " (Encrypted)";
        if (!fileNames.contains(displayName)) {
            fileNames.add(displayName);
            adapter.notifyDataSetChanged();
            updateEmptyState();
        }
    }

}
