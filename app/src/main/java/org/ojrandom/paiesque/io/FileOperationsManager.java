package org.ojrandom.paiesque.io;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.ojrandom.paiesque.PaiesqueApplication;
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
        Log.d(TAG, "Starting delete all data operation");

        try {
            // 1. Get DataManager from Application and close database connections first
            PaiesqueApplication app = (PaiesqueApplication) context.getApplicationContext();
            DataManager dataManager = app.getDataManager();

            if (dataManager != null) {
                dataManager.closeDatabase();
            }

            // 2. Delete Gadgetbridge database file
            File gadgetbridgeFile = new File(context.getFilesDir(), AppConstants.KEY_DB_NAME);
            boolean gadgetbridgeDeleted = gadgetbridgeFile.delete();
            Log.d(TAG, "Gadgetbridge database deletion: " + (gadgetbridgeDeleted ? "successful" : "failed"));

            // Also delete related Gadgetbridge files
            String[] suffixes = {"-journal", "-wal", "-shm"};
            for (String suffix : suffixes) {
                File relatedFile = new File(context.getFilesDir(), AppConstants.KEY_DB_NAME + suffix);
                if (relatedFile.exists()) {
                    boolean relatedDeleted = relatedFile.delete();
                    Log.d(TAG, "Related file " + relatedFile.getName() + " deletion: " +
                            (relatedDeleted ? "successful" : "failed"));
                }
            }

            // 3. Clear settings - this will now handle readonly state properly
            clearAllPreferences();

            // 4. Reset the DataManager state
            if (dataManager != null) {
                dataManager.cleanupAfterDelete();
            }

            Log.d(TAG, "All data deleted successfully");

        } catch (Exception e) {
            Log.e(TAG, "Error during delete all data operation", e);
        }
    }

    private void clearAllPreferences() {
        try {
            PaiesqueApplication app = (PaiesqueApplication) context.getApplicationContext();
            DataManager dataManager = app.getDataManager();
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