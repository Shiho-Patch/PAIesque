package org.ojrandom.paiesque.data;

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.util.Log;

import androidx.documentfile.provider.DocumentFile;

import java.io.File;
import java.io.FileInputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

public class ExportManager {
    private static final String TAG = "ExportManager";
    private final Context context;
    private final ContentResolver contentResolver;

    public ExportManager(Context context) {
        this.context = context;
        this.contentResolver = context.getContentResolver();
    }

    /**
     * Export all CSV files from internal storage to a selected directory
     */
    public ExportResult exportAllCsvFiles(Uri destinationDirUri, File[] csvFiles) {
        ExportResult result = new ExportResult();

        if (csvFiles == null || csvFiles.length == 0) {
            result.setSuccess(false);
            result.setMessage("No CSV files to export");
            return result;
        }

        try {
            DocumentFile directory = DocumentFile.fromTreeUri(context, destinationDirUri);
            if (directory == null || !directory.exists()) {
                result.setSuccess(false);
                result.setMessage("Cannot access destination directory");
                return result;
            }

            List<String> exportedFiles = new ArrayList<>();
            List<String> failedFiles = new ArrayList<>();

            for (File csvFile : csvFiles) {
                if (csvFile.exists() && csvFile.length() > 0) {
                    if (copyFileToDirectory(csvFile, directory)) {
                        exportedFiles.add(csvFile.getName());
                        Log.d(TAG, "Successfully exported: " + csvFile.getName());
                    } else {
                        failedFiles.add(csvFile.getName());
                        Log.e(TAG, "Failed to export: " + csvFile.getName());
                    }
                }
            }

            result.setExportedFiles(exportedFiles);
            result.setFailedFiles(failedFiles);
            result.setSuccess(!exportedFiles.isEmpty());
            result.setMessage("Exported " + exportedFiles.size() + " of " + csvFiles.length + " files");

        } catch (Exception e) {
            Log.e(TAG, "Export failed", e);
            result.setSuccess(false);
            result.setMessage("Export error: " + e.getMessage());
        }

        return result;
    }

    /**
     * Copy a single file to the destination directory using DocumentFile API
     */
    private boolean copyFileToDirectory(File sourceFile, DocumentFile destinationDir) {
        try {
            // Check if file already exists and delete it
            DocumentFile existingFile = destinationDir.findFile(sourceFile.getName());
            if (existingFile != null) {
                if (!existingFile.delete()) {
                    Log.w(TAG, "Could not delete existing file: " + sourceFile.getName());
                }
            }

            // Create new file
            DocumentFile newFile = destinationDir.createFile("text/csv", sourceFile.getName());
            if (newFile == null) {
                Log.e(TAG, "Failed to create file: " + sourceFile.getName());
                return false;
            }

            // Copy content
            try (FileInputStream inputStream = new FileInputStream(sourceFile);
                 OutputStream outputStream = contentResolver.openOutputStream(newFile.getUri())) {

                if (outputStream == null) {
                    Log.e(TAG, "Failed to open output stream for: " + sourceFile.getName());
                    return false;
                }

                byte[] buffer = new byte[8192];
                int length;
                while ((length = inputStream.read(buffer)) > 0) {
                    outputStream.write(buffer, 0, length);
                }
                outputStream.flush();

                Log.d(TAG, "Successfully exported: " + sourceFile.getName());
                return true;
            }

        } catch (Exception e) {
            Log.e(TAG, "Error exporting file: " + sourceFile.getName(), e);
            return false;
        }
    }

    /**
     * Result class to handle export outcomes
     */
    public static class ExportResult {
        private boolean success;
        private String message;
        private List<String> exportedFiles;
        private List<String> failedFiles;

        public ExportResult() {
            exportedFiles = new ArrayList<>();
            failedFiles = new ArrayList<>();
        }

        // Getters and setters
        public boolean isSuccess() { return success; }
        public void setSuccess(boolean success) { this.success = success; }

        public String getMessage() { return message; }
        public void setMessage(String message) { this.message = message; }

        public List<String> getExportedFiles() { return exportedFiles; }
        public void setExportedFiles(List<String> exportedFiles) { this.exportedFiles = exportedFiles; }

        public List<String> getFailedFiles() { return failedFiles; }
        public void setFailedFiles(List<String> failedFiles) { this.failedFiles = failedFiles; }

        public int getExportedCount() { return exportedFiles.size(); }
        public int getFailedCount() { return failedFiles.size(); }
    }
}