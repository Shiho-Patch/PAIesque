package org.ojrandom.paiesque.io;

import android.content.Context;
import android.util.Log;

import org.ojrandom.paiesque.data.DataManager;
import org.ojrandom.paiesque.logging.AppLogger;

import java.io.File;

public class FileOperationsManager {
    private static final String TAG = "FileOperationsManager";
    private final Context context;

    public FileOperationsManager(Context context) {
        this.context = context.getApplicationContext();
    }

    /**
     * Delete all app data including database and settings
     * This is called when user selects "Delete All Data" from menu
     */
    public void deleteAllData() {
        AppLogger.d(TAG, "=== Starting deleteAllData ===");

        try {
            // Get DataManager instance
            DataManager dataManager = DataManager.getInstance(context);

            // Clear all settings from database
            dataManager.getPaiesqueDBManager().clearAllSettings();
            AppLogger.d(TAG, "Cleared all settings from database");

            // Reset the entire paiesque database
            dataManager.getPaiesqueDBManager().resetDatabase();
            AppLogger.d(TAG, "Reset paiesque database");

            // Clear any cached file paths
            dataManager.saveDatabasePath(null);
            AppLogger.d(TAG, "Cleared database path");

            // Clean up DataManager state
            dataManager.cleanupAfterDelete();
            AppLogger.d(TAG, "Cleaned up DataManager state");

            AppLogger.i(TAG, "All data deleted successfully");

        } catch (Exception e) {
            AppLogger.e(TAG, "Error during deleteAllData", e);
            throw new RuntimeException("Failed to delete all data", e);
        }
    }

    /**
     * Check if app has any data stored
     */
    public boolean hasAnyData() {
        DataManager dataManager = DataManager.getInstance(context);

        // Check if we have a database path
        boolean hasDbPath = dataManager.hasDatabasePath();

        // Check if paiesque.db exists
        File dbFile = context.getDatabasePath("paiesque.db");
        boolean dbFileExists = dbFile.exists();

        AppLogger.d(TAG, "hasAnyData check - hasDbPath: " + hasDbPath +
                ", dbFileExists: " + dbFileExists);

        return hasDbPath || dbFileExists;
    }
}