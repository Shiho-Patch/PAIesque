package org.ojrandom.paiesque.io;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Log;

import org.ojrandom.paiesque.data.AppCache;
import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.data.ExportManager;
import org.ojrandom.paiesque.data.ImportManager;

import java.io.File;

public class FileOperationsManager {
    private final Context context;
    private final ExportManager exportManager;
    private final ImportManager importManager;
    private final AppCache cache;
    private static final String TAG = "FileOperationsManager";

    public FileOperationsManager(Context context) {
        this.context = context;
        this.exportManager = new ExportManager(context);
        this.importManager = new ImportManager(context);
        this.cache = new AppCache(context);
    }

    public ExportManager.ExportResult exportAllCsvFiles(Uri directoryUri) {
        File[] csvFiles = cache.getInternalCsvFiles();
        if (csvFiles == null || csvFiles.length == 0) {
            ExportManager.ExportResult result = new ExportManager.ExportResult();
            result.setSuccess(false);
            result.setMessage("No CSV files to export");
            return result;
        }
        return exportManager.exportAllCsvFiles(directoryUri, csvFiles);
    }

    public void deleteAllData() {
        // Delete both databases
        deletePaiesqueDatabase();
        deleteGadgetbridgeDatabase();

        // Clear cache (CSV files)
        cache.cleanupInternalFiles();

        // Clear any related preferences
        clearDatabasePreferences();

        clearAllPreferences();
    }

    private void clearAllPreferences() {
        try {
            // Clear main preferences
            SharedPreferences mainPrefs = context.getSharedPreferences(AppConstants.PREFS_NAME, Context.MODE_PRIVATE);
            mainPrefs.edit().clear().apply();

            // Clear PAI settings preferences
            SharedPreferences paiPrefs = context.getSharedPreferences(AppConstants.Settings.PREFS_PAI, Context.MODE_PRIVATE);
            paiPrefs.edit().clear().apply();

            // Clear sleep settings preferences
            SharedPreferences sleepPrefs = context.getSharedPreferences(AppConstants.SleepSettings.PREFS_SLEEP, Context.MODE_PRIVATE);
            sleepPrefs.edit().clear().apply();

            // Clear database preferences
            SharedPreferences dbPrefs = context.getSharedPreferences(AppConstants.PREFS_DB_NAME, Context.MODE_PRIVATE);
            dbPrefs.edit().clear().apply();

            Log.d(TAG, "All preferences cleared successfully");
        } catch (Exception e) {
            Log.e(TAG, "Error clearing preferences", e);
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

    public ImportManager getImportManager() {
        return importManager;
    }
}