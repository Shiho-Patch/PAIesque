package org.ojrandom.paiesque.data.backup;

import android.content.Context;
import android.net.Uri;

import org.ojrandom.paiesque.calculation.CalculationProgressListener;
import org.ojrandom.paiesque.data.DataManager;
import org.ojrandom.paiesque.logging.AppLogger;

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
            progressListener.onBatchProgress(0, 2, "Starting backup import");
        }

        try {
            // Get DataManager instance
            DataManager dataManager = DataManager.getInstance(context);

            if (progressListener != null) {
                progressListener.onBatchProgress(1, 2, "Importing data...");
            }

            // Use the new BackupImporter
            BackupImporter importer = new BackupImporter(context, dataManager.getPaiesqueDBManager());
            String error = importer.importFromBackup(backupUri);

            if (error == null) {
                AppLogger.i(TAG, "Backup import completed successfully");

                if (progressListener != null) {
                    progressListener.onBatchProgress(2, 2, "Import completed");
                    progressListener.onStorageComplete();
                }

                // NO automatic recalculation - user must swipe to refresh
                return true;
            } else {
                AppLogger.e(TAG, "Import failed: " + error);
                if (progressListener != null) {
                    progressListener.onError(error);
                }
                return false;
            }

        } catch (Exception e) {
            AppLogger.e(TAG, "Error importing backup", e);
            if (progressListener != null) {
                progressListener.onError("Import failed: " + e.getMessage());
            }
            return false;
        }
    }
}