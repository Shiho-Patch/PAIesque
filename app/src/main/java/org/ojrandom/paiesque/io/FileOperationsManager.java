package org.ojrandom.paiesque.io;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.ojrandom.paiesque.data.AppCache;
import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.data.DataManager;

import java.io.File;

public class FileOperationsManager {
    private final Context context;
    private final AppCache cache;
    private static final String TAG = "FileOperationsManager";

    public FileOperationsManager(Context context) {
        this.context = context;
        this.cache = new AppCache(context);
    }

    public void deleteAllData() {
        // Delete both databases
        deletePaiesqueDatabase();
        deleteGadgetbridgeDatabase();

        // Clear cache (CSV files)
        cache.cleanupInternalFiles();

        // Clear database settings only (no SharedPreferences)
        clearAllPreferences();

        Log.d(TAG, "All data deleted successfully");
    }

    private void clearAllPreferences() {
        try {
            // NO MORE SharedPreferences clearing!
            // Only clear database settings
            DataManager dataManager = new DataManager(context);
            dataManager.getPaiesqueDBManager().clearAllSettings();

            Log.d(TAG, "All database settings cleared successfully");
        } catch (Exception e) {
            Log.e(TAG, "Error clearing database settings", e);
        }
    }

    private void deletePaiesqueDatabase() {
        try {
            boolean deleted = context.deleteDatabase(AppConstants.KEY_PAIESQUE_DB_NAME);
            Log.d(TAG, "Paiesque database deletion: " + (deleted ? "successful" : "failed or didn't exist"));
        } catch (Exception e) {
            Log.e(TAG, "Error deleting paiesque database", e);
        }
    }

    private void deleteGadgetbridgeDatabase() {
        try {
            File gadgetbridgeFile = new File(context.getFilesDir(), AppConstants.KEY_DB_NAME);
            if (gadgetbridgeFile.exists()) {
                boolean deleted = gadgetbridgeFile.delete();
                Log.d(TAG, "Gadgetbridge database deletion: " + (deleted ? "successful" : "failed"));
            } else {
                Log.d(TAG, "Gadgetbridge database file not found, nothing to delete");
            }
        } catch (Exception e) {
            Log.e(TAG, "Error deleting gadgetbridge database", e);
        }
    }

    private void clearDatabasePreferences() {
        try {
            // Clear database path preference
            android.content.SharedPreferences prefs = context.getSharedPreferences(AppConstants.PREFS_NAME, Context.MODE_PRIVATE);
            android.content.SharedPreferences.Editor editor = prefs.edit();
            editor.remove(AppConstants.KEY_DB_PATH);
            editor.remove(AppConstants.KEY_DEVICE);
            editor.apply();

            // Clear last modified time
            // This would depend on your PreferencesRepository implementation
            // If you have direct access, you might want to reset it too
        } catch (Exception e) {
            Log.e(TAG, "Error clearing database preferences", e);
        }
    }
}