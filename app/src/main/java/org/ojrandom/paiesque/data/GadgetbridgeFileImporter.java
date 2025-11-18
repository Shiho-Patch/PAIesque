package org.ojrandom.paiesque.data;

import android.content.Context;
import android.net.Uri;
import android.util.Log;

/**
 * Handles importing database files exported from the Gadgetbridge app.
 * Pure file operations - no database connections.
 */
public class GadgetbridgeFileImporter {
    private static final String TAG = "GadgetbridgeFileImporter";

    private final Context context;
    private final Uri exportUri;
    private final DatabaseFileCopier fileCopier;

    public GadgetbridgeFileImporter(Context context, Uri exportUri, PaiesqueDBManager dbManager) {
        this.context = context;
        this.exportUri = exportUri;

        // Remove dbManager dependency - pure file operations only
        this.fileCopier = new DatabaseFileCopier(context, exportUri);
    }

    /**
     * Copies the exported Gadgetbridge database to internal storage
     * @return Path to the copied database file, or null if failed
     */
    public String importToInternalStorage() {
        return fileCopier.copyDbToInternal();
    }

    public void close() {
        // No database connections to close - pure file operations
    }
}