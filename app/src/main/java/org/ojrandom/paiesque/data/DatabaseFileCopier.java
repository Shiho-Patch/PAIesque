package org.ojrandom.paiesque.data;

import android.content.Context;
import android.net.Uri;
import android.util.Log;

import androidx.documentfile.provider.DocumentFile;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

public class DatabaseFileCopier {
    private static final String TAG = "DatabaseFileCopier";

    private final Context context;
    private final Uri uri;
    public DatabaseFileCopier(Context context, Uri uri) {
        this.context = context;
        this.uri = uri;
    }

    private long getLastModifiedFromContentUri() {
        try {
            DocumentFile docFile = DocumentFile.fromSingleUri(context, uri);
            if (docFile != null && docFile.exists()) {
                long lastModified = docFile.lastModified();
                return lastModified;
            }
        } catch (SecurityException e) {
            Log.e(TAG, "SecurityException when accessing DocumentFile: " + uri, e);
            // Fallback: return current time to force copy
            return System.currentTimeMillis();
        } catch (Exception e) {
            Log.e(TAG, "Error getting last modified time: " + e.getMessage());
        }
        return 0;
    }

    private long getLastModifiedFromFile() {
        try {
            File finalFile = new File(context.getFilesDir(), AppConstants.KEY_DB_NAME);
            if (finalFile.exists()) {
                return finalFile.lastModified();
            }
        } catch (Exception e) {
            Log.e(TAG, "Error reading last modified time from file", e);
        }
        return 0;
    }

    // -------- copy database into internal storage --------
    public String copyDbToInternal() {
        long lastKnownModified = getLastModifiedFromFile(); // Use file-based tracking
        long currentModified = getLastModifiedFromContentUri();

        try {
            File tempFile = new File(context.getFilesDir(), AppConstants.KEY_DB_NAME + ".tmp");
            File finalFile = new File(context.getFilesDir(), AppConstants.KEY_DB_NAME);
            String dbPath = finalFile.getAbsolutePath();

            boolean found = finalFile.exists();
            if (currentModified > lastKnownModified || !found) {

                // Copy to temporary file first
                try (InputStream input = context.getContentResolver().openInputStream(uri);
                     FileOutputStream output = new FileOutputStream(tempFile)) {

                    byte[] buffer = new byte[1024];
                    int length;
                    while ((length = input.read(buffer)) > 0) {
                        output.write(buffer, 0, length);
                    }
                }

                // Verify temporary file was created successfully
                if (!tempFile.exists() || tempFile.length() == 0) {
                    Log.e(TAG, "Temporary file copy failed");
                    if (tempFile.exists()) {
                        tempFile.delete(); // Clean up failed copy
                    }
                    return null;
                }

                // Delete old final file if it exists
                if (finalFile.exists()) {
                    if (!finalFile.delete()) {
                        Log.w(TAG, "Could not delete old database file");
                    }
                }

                // Rename temporary file to final file
                if (tempFile.renameTo(finalFile)) {
                    Log.d(TAG, "Database successfully copied and renamed");
                    // No need to store in database - file system tracks modification time
                    return dbPath;
                } else {
                    Log.e(TAG, "Failed to rename temporary file to final file");
                    // Clean up temporary file
                    if (tempFile.exists()) {
                        tempFile.delete();
                    }
                    // Try to restore from existing file if available
                    if (finalFile.exists()) {
                        Log.w(TAG, "Using existing database file after rename failure");
                        return dbPath;
                    }
                    return null;
                }

            } else {
                // Database is up to date, no need to copy
                Log.d(TAG, "Database is up to date, using existing file");
                return dbPath;
            }
        } catch (Exception e) {
            Log.e(TAG, "Error copying database", e);

            // Clean up any temporary files that might be left
            File tempFile = new File(context.getFilesDir(), AppConstants.KEY_DB_NAME + ".tmp");
            if (tempFile.exists()) {
                tempFile.delete();
            }

            // Try to return existing file if available
            File finalFile = new File(context.getFilesDir(), AppConstants.KEY_DB_NAME);
            if (finalFile.exists()) {
                Log.w(TAG, "Using existing database after copy error");
                return finalFile.getAbsolutePath();
            }

            return null;
        }
    }
}