package org.ojrandom.paiesque.data.backup;

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.util.Log;

import org.ojrandom.paiesque.calculation.CalculationProgressListener;
import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.data.DataManager;
import org.ojrandom.paiesque.logging.AppLogger;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

public class BackupImportManager {
    private static final String TAG = "BackupImportManager";
    private final Context context;
    private CalculationProgressListener progressListener;

    public BackupImportManager(Context context) {
        this.context = context.getApplicationContext();
    }

    public void setProgressListener(CalculationProgressListener listener) {
        this.progressListener = listener;
    }

    public boolean importBackup(Uri backupUri) {
        AppLogger.d(TAG, "=== Starting backup import from: " + backupUri + " ===");

        if (progressListener != null) {
            progressListener.onBatchProgress(0, 4, "Starting backup import");
        }

        try {
            // Get DataManager instance
            DataManager dataManager = DataManager.getInstance(context);

            // Get the target database file path
            File targetDbFile = context.getDatabasePath(AppConstants.KEY_PAIESQUE_DB_NAME);
            File targetDir = targetDbFile.getParentFile();

            if (targetDir != null && !targetDir.exists()) {
                if (!targetDir.mkdirs()) {
                    AppLogger.e(TAG, "Failed to create database directory: " + targetDir.getAbsolutePath());
                    if (progressListener != null) {
                        progressListener.onError("Failed to create database directory");
                    }
                    return false;
                }
            }

            if (progressListener != null) {
                progressListener.onBatchProgress(1, 4, "Preparing database");
            }

            // Reset existing database first
            dataManager.getPaiesqueDBManager().resetDatabase();

            if (progressListener != null) {
                progressListener.onBatchProgress(2, 4, "Importing backup file");
            }

            // Import the backup file
            ContentResolver contentResolver = context.getContentResolver();

            try (InputStream inputStream = contentResolver.openInputStream(backupUri);
                 FileOutputStream outputStream = new FileOutputStream(targetDbFile)) {

                if (inputStream == null) {
                    AppLogger.e(TAG, "Failed to open input stream for URI: " + backupUri);
                    if (progressListener != null) {
                        progressListener.onError("Failed to read backup file");
                    }
                    return false;
                }

                // Use efficient buffer for copying
                byte[] buffer = new byte[AppConstants.Backup.BUFFER_SIZE];
                int bytesRead;
                long totalBytes = 0;

                while ((bytesRead = inputStream.read(buffer)) != -1) {
                    outputStream.write(buffer, 0, bytesRead);
                    totalBytes += bytesRead;

                    // Update progress every 1MB
                    if (totalBytes % (1024 * 1024) == 0 && progressListener != null) {
                        progressListener.onBatchProgress(3, 4,
                                "Imported " + (totalBytes / (1024 * 1024)) + " MB");
                    }
                }

                outputStream.flush();
            }

            // Save the backup URI as the current database path
            dataManager.saveDatabasePath(backupUri);

            AppLogger.i(TAG, "Backup import completed successfully: " + targetDbFile.length() + " bytes");

            if (progressListener != null) {
                progressListener.onBatchProgress(4, 4, "Backup import completed");
                progressListener.onStorageComplete();
            }

            return true;

        } catch (Exception e) {
            AppLogger.e(TAG, "Error importing backup", e);
            if (progressListener != null) {
                progressListener.onError("Import failed: " + e.getMessage());
            }
            return false;
        }
    }
}