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
import java.io.FileInputStream;
import java.io.OutputStream;
import java.nio.file.Files;

public class BackupExportManager {
    private static final String TAG = "BackupExportManager";
    private final Context context;
    private CalculationProgressListener progressListener;

    public BackupExportManager(Context context) {
        this.context = context.getApplicationContext();
    }

    public void setProgressListener(CalculationProgressListener listener) {
        this.progressListener = listener;
    }

    public boolean exportBackup(Uri exportUri) {
        AppLogger.d(TAG, "=== Starting backup export to: " + exportUri + " ===");

        if (progressListener != null) {
            progressListener.onBatchProgress(0, 3, "Preparing backup export");
        }

        try {
            // Get the source database file
            File sourceDbFile = context.getDatabasePath(AppConstants.KEY_PAIESQUE_DB_NAME);

            if (!sourceDbFile.exists()) {
                AppLogger.e(TAG, "Source database file does not exist: " + sourceDbFile.getAbsolutePath());
                if (progressListener != null) {
                    progressListener.onError("No data to export - database not found");
                }
                return false;
            }

            long fileSize = sourceDbFile.length();
            AppLogger.d(TAG, "Source database size: " + fileSize + " bytes");

            if (progressListener != null) {
                progressListener.onBatchProgress(1, 3, "Exporting database (" + (fileSize / 1024) + " KB)");
            }

            // Export the file using modern Android API
            ContentResolver contentResolver = context.getContentResolver();

            try (FileInputStream inputStream = new FileInputStream(sourceDbFile);
                 OutputStream outputStream = contentResolver.openOutputStream(exportUri, "wt")) {

                if (outputStream == null) {
                    AppLogger.e(TAG, "Failed to open output stream for URI: " + exportUri);
                    if (progressListener != null) {
                        progressListener.onError("Failed to create backup file");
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
                        int progress = (int) ((totalBytes * 100) / fileSize);
                        progressListener.onBatchProgress(2, 3,
                                "Exported " + (totalBytes / (1024 * 1024)) + " MB of " + (fileSize / (1024 * 1024)) + " MB");
                    }
                }

                outputStream.flush();
            }

            AppLogger.i(TAG, "Backup export completed successfully: " + fileSize + " bytes");

            if (progressListener != null) {
                progressListener.onBatchProgress(3, 3, "Backup completed successfully");
                progressListener.onStorageComplete();
            }

            return true;

        } catch (Exception e) {
            AppLogger.e(TAG, "Error exporting backup", e);
            if (progressListener != null) {
                progressListener.onError("Export failed: " + e.getMessage());
            }
            return false;
        }
    }
}