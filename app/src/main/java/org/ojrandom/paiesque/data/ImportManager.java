package org.ojrandom.paiesque.data;

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.util.Log;

import androidx.documentfile.provider.DocumentFile;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

public class ImportManager {
    private static final String TAG = "ImportManager";
    private final Context context;
    private final ContentResolver contentResolver;

    public ImportManager(Context context) {
        this.context = context;
        this.contentResolver = context.getContentResolver();
    }

    /**
     * Import CSV files from external storage to internal app directory
     */
    public ImportResult importCsvFiles(Uri[] sourceFileUris) {
        ImportResult result = new ImportResult();

        if (sourceFileUris == null || sourceFileUris.length == 0) {
            result.setSuccess(false);
            result.setMessage("No files selected for import");
            return result;
        }

        try {
            List<String> importedFiles = new ArrayList<>();
            List<String> failedFiles = new ArrayList<>();

            for (Uri sourceUri : sourceFileUris) {
                if (copyFileToInternalStorage(sourceUri)) {
                    String fileName = getFileName(sourceUri);
                    importedFiles.add(fileName);
                    Log.d(TAG, "Successfully imported: " + fileName);
                } else {
                    String fileName = getFileName(sourceUri);
                    failedFiles.add(fileName);
                    Log.e(TAG, "Failed to import: " + fileName);
                }
            }

            result.setImportedFiles(importedFiles);
            result.setFailedFiles(failedFiles);
            result.setSuccess(!importedFiles.isEmpty());
            result.setMessage("Imported " + importedFiles.size() + " of " + sourceFileUris.length + " files");

        } catch (Exception e) {
            Log.e(TAG, "Import failed", e);
            result.setSuccess(false);
            result.setMessage("Import error: " + e.getMessage());
        }

        return result;
    }

    /**
     * Copy a single file from external storage to internal app directory
     */
    private boolean copyFileToInternalStorage(Uri sourceUri) {
        try {
            String fileName = getFileName(sourceUri);
            if (fileName == null) {
                Log.e(TAG, "Could not determine file name for URI: " + sourceUri);
                return false;
            }

            // Create destination file in internal storage
            File internalDir = context.getFilesDir();
            File destinationFile = new File(internalDir, fileName);

            // Copy content
            try (InputStream inputStream = contentResolver.openInputStream(sourceUri);
                 FileOutputStream outputStream = new FileOutputStream(destinationFile)) {

                if (inputStream == null) {
                    Log.e(TAG, "Failed to open input stream for: " + sourceUri);
                    return false;
                }

                byte[] buffer = new byte[8192];
                int length;
                while ((length = inputStream.read(buffer)) > 0) {
                    outputStream.write(buffer, 0, length);
                }
                outputStream.flush();

                Log.d(TAG, "Successfully imported to: " + destinationFile.getAbsolutePath());
                return true;
            }

        } catch (Exception e) {
            Log.e(TAG, "Error importing file: " + sourceUri, e);
            return false;
        }
    }

    /**
     * Extract file name from URI
     */
    private String getFileName(Uri uri) {
        try {
            DocumentFile documentFile = DocumentFile.fromSingleUri(context, uri);
            if (documentFile != null && documentFile.getName() != null) {
                return documentFile.getName();
            }

            // Fallback: extract from path
            String path = uri.getPath();
            if (path != null) {
                int lastSlash = path.lastIndexOf('/');
                if (lastSlash != -1 && lastSlash + 1 < path.length()) {
                    return path.substring(lastSlash + 1);
                }
            }

            return "unknown_file.csv";
        } catch (Exception e) {
            Log.e(TAG, "Error getting file name for URI: " + uri, e);
            return "unknown_file.csv";
        }
    }

    /**
     * Result class to handle import outcomes
     */
    public static class ImportResult {
        private boolean success;
        private String message;
        private List<String> importedFiles;
        private List<String> failedFiles;

        public ImportResult() {
            importedFiles = new ArrayList<>();
            failedFiles = new ArrayList<>();
        }

        // Getters and setters
        public boolean isSuccess() { return success; }
        public void setSuccess(boolean success) { this.success = success; }

        public String getMessage() { return message; }
        public void setMessage(String message) { this.message = message; }

        public List<String> getImportedFiles() { return importedFiles; }
        public void setImportedFiles(List<String> importedFiles) { this.importedFiles = importedFiles; }

        public List<String> getFailedFiles() { return failedFiles; }
        public void setFailedFiles(List<String> failedFiles) { this.failedFiles = failedFiles; }

        public int getImportedCount() { return importedFiles.size(); }
        public int getFailedCount() { return failedFiles.size(); }
    }
}