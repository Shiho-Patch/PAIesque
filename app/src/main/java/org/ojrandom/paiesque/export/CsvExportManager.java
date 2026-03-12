package org.ojrandom.paiesque.export;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.data.PaiesqueDBManager;
import org.ojrandom.paiesque.logging.AppLogger;

import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Exports database tables to CSV files in Downloads/Paiesque folder
 * Uses MediaStore API for Android 10+ compatibility
 */
public class CsvExportManager {
    private static final String TAG = "CsvExportManager";
    private static final String FOLDER_NAME = "Paiesque";
    private static final String DATE_FORMAT = "yyyyMMdd_HHmmss";

    private final android.content.Context context;
    private final PaiesqueDBManager dbManager;

    // List of tables to export in order - using renamed constants
    private static final List<String> TABLES_TO_EXPORT = Arrays.asList(
            AppConstants.Tables.DEVICES,
            AppConstants.Tables.HEART_RATE_SAMPLES,
            AppConstants.Tables.HRV_SAMPLES,
            AppConstants.Tables.DAILY_TRAINING_METRICS,
            AppConstants.Tables.DAILY_RHR,
            AppConstants.Tables.DAILY_HRV,
            AppConstants.Tables.CALCULATION_TRACKER,
            AppConstants.Tables.APP_PREFERENCES
    );

    public interface ExportListener {
        void onComplete(String folderPath);
        void onError(String errorMessage);
    }

    public CsvExportManager(android.content.Context context, PaiesqueDBManager dbManager) {
        this.context = context.getApplicationContext();
        this.dbManager = dbManager;
    }

    /**
     * Export all tables to CSV files
     */
    public boolean exportAllTables(ExportListener listener) {
        AppLogger.d(TAG, "=== Starting CSV export ===");

        SQLiteDatabase db = dbManager.getWritableDatabase();
        if (db == null) {
            String error = "Database not available";
            AppLogger.e(TAG, error);
            if (listener != null) listener.onError(error);
            return false;
        }

        String timestamp = new SimpleDateFormat(DATE_FORMAT, Locale.US).format(new Date());
        int successCount = 0;
        int totalTables = TABLES_TO_EXPORT.size();

        for (String tableName : TABLES_TO_EXPORT) {
            if (exportTableToCsv(db, tableName, timestamp)) {
                successCount++;
                AppLogger.d(TAG, "Exported table: " + tableName);
            } else {
                AppLogger.e(TAG, "Failed to export table: " + tableName);
            }
        }

        boolean allSuccess = successCount == totalTables;
        String folderPath = "Downloads/" + FOLDER_NAME;

        if (listener != null) {
            if (allSuccess) {
                listener.onComplete(folderPath);
            } else {
                listener.onError("Exported " + successCount + " of " + totalTables + " tables to " + folderPath);
            }
        }

        AppLogger.d(TAG, "=== CSV export completed: " + successCount + "/" + totalTables + " tables ===");
        return allSuccess;
    }

    /**
     * Export a single table to CSV
     */
    private boolean exportTableToCsv(SQLiteDatabase db, String tableName, String timestamp) {
        Cursor cursor = null;
        OutputStream outputStream = null;
        OutputStreamWriter writer = null;

        try {
            // Query the table
            cursor = db.rawQuery("SELECT * FROM " + tableName, null);
            if (cursor == null || cursor.getCount() == 0) {
                AppLogger.d(TAG, "Table " + tableName + " is empty, skipping");
                return true; // Empty table is not a failure
            }

            // Get column names
            String[] columnNames = cursor.getColumnNames();

            // Create file in Downloads/Paiesque/
            String fileName = FOLDER_NAME + "_" + tableName + "_" + timestamp + ".csv";
            Uri fileUri = createFileInDownloads(fileName);

            if (fileUri == null) {
                AppLogger.e(TAG, "Failed to create file: " + fileName);
                return false;
            }

            // Open output stream
            ContentResolver resolver = context.getContentResolver();
            outputStream = resolver.openOutputStream(fileUri);
            if (outputStream == null) {
                AppLogger.e(TAG, "Failed to open output stream for: " + fileName);
                return false;
            }

            writer = new OutputStreamWriter(outputStream, "UTF-8");

            // Write CSV header
            writeCsvRow(writer, columnNames);

            // Write data rows
            while (cursor.moveToNext()) {
                String[] row = new String[columnNames.length];
                for (int i = 0; i < columnNames.length; i++) {
                    switch (cursor.getType(i)) {
                        case Cursor.FIELD_TYPE_NULL:
                            row[i] = "";
                            break;
                        case Cursor.FIELD_TYPE_INTEGER:
                            row[i] = String.valueOf(cursor.getLong(i));
                            break;
                        case Cursor.FIELD_TYPE_FLOAT:
                            row[i] = String.valueOf(cursor.getDouble(i));
                            break;
                        case Cursor.FIELD_TYPE_STRING:
                            row[i] = cursor.getString(i);
                            break;
                        case Cursor.FIELD_TYPE_BLOB:
                            row[i] = "[BLOB]";
                            break;
                        default:
                            row[i] = "";
                    }
                }
                writeCsvRow(writer, row);
            }

            writer.flush();
            AppLogger.d(TAG, "Successfully exported " + tableName + " with " + cursor.getCount() + " rows");
            return true;

        } catch (Exception e) {
            AppLogger.e(TAG, "Error exporting table " + tableName, e);
            return false;
        } finally {
            if (cursor != null) {
                try {
                    cursor.close();
                } catch (Exception e) {
                    AppLogger.e(TAG, "Error closing cursor", e);
                }
            }
            if (writer != null) {
                try {
                    writer.close();
                } catch (Exception e) {
                    AppLogger.e(TAG, "Error closing writer", e);
                }
            }
        }
    }

    /**
     * Create a file in Downloads/Paiesque/ using MediaStore API
     */
    private Uri createFileInDownloads(String fileName) {
        ContentValues values = new ContentValues();
        values.put(MediaStore.Downloads.DISPLAY_NAME, fileName);
        values.put(MediaStore.Downloads.MIME_TYPE, "text/csv");
        values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + FOLDER_NAME);

        ContentResolver resolver = context.getContentResolver();
        return resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
    }

    /**
     * Write a CSV row with proper escaping
     */
    private void writeCsvRow(OutputStreamWriter writer, String[] values) throws java.io.IOException {
        StringBuilder line = new StringBuilder();

        for (int i = 0; i < values.length; i++) {
            if (i > 0) {
                line.append(',');
            }

            String value = values[i];
            if (value == null) {
                continue;
            }

            // Escape quotes and wrap in quotes if needed
            boolean needsQuotes = value.contains(",") || value.contains("\"") || value.contains("\n");
            if (needsQuotes) {
                line.append('"');
                line.append(value.replace("\"", "\"\""));
                line.append('"');
            } else {
                line.append(value);
            }
        }

        line.append('\n');
        writer.write(line.toString());
    }
}