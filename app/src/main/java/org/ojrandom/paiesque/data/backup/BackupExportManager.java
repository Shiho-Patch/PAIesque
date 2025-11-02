package org.ojrandom.paiesque.data.backup;

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.util.JsonWriter;
import android.util.Log;

import org.ojrandom.paiesque.calculation.CalculationProgressListener;
import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.data.PaiesqueDBManager;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class BackupExportManager {
    private static final String TAG = "BackupExportManager";
    private static final int BATCH_SIZE = 1000; // Process in batches to avoid memory issues
    private final Context context;
    private final PaiesqueDBManager dbManager;
    private CalculationProgressListener progressListener;

    public BackupExportManager(Context context) {
        this.context = context;
        this.dbManager = new PaiesqueDBManager(context);
    }

    public void setProgressListener(CalculationProgressListener listener) {
        this.progressListener = listener;
    }

    public boolean exportBackup(Uri destinationUri) {
        File tempDir = context.getCacheDir();
        File jsonFile = new File(tempDir, "paiesque_backup.json");

        try {
            ContentResolver resolver = context.getContentResolver();

            // Create JSON with streaming
            if (!createBackupJsonStreaming(jsonFile)) {
                Log.e(TAG, "Failed to create backup JSON");
                return false;
            }

            // Get database file
            File dbFile = new File(context.getDatabasePath(AppConstants.KEY_PAIESQUE_DB_NAME).getAbsolutePath());
            if (!dbFile.exists()) {
                Log.e(TAG, "Database file not found: " + dbFile.getAbsolutePath());
                return false;
            }

            // Create ZIP with streaming
            OutputStream outputStream = resolver.openOutputStream(destinationUri);
            if (outputStream == null) {
                Log.e(TAG, "Failed to open output stream for URI: " + destinationUri);
                return false;
            }

            try (ZipOutputStream zipOut = new ZipOutputStream(outputStream)) {
                // Add JSON file to ZIP
                zipOut.putNextEntry(new ZipEntry("paiesque_backup.json"));
                try (FileInputStream jsonIn = new FileInputStream(jsonFile)) {
                    byte[] buffer = new byte[8192];
                    int length;
                    while ((length = jsonIn.read(buffer)) > 0) {
                        zipOut.write(buffer, 0, length);
                    }
                }
                zipOut.closeEntry();

                // Add database file to ZIP
                zipOut.putNextEntry(new ZipEntry("paiesque.db"));
                try (FileInputStream dbIn = new FileInputStream(dbFile)) {
                    byte[] buffer = new byte[8192];
                    int length;
                    while ((length = dbIn.read(buffer)) > 0) {
                        zipOut.write(buffer, 0, length);
                    }
                }
                zipOut.closeEntry();
            }

            // Clean up
            jsonFile.delete();

            Log.i(TAG, "Backup exported successfully");
            return true;

        } catch (Exception e) {
            Log.e(TAG, "Error exporting backup", e);
            // Clean up on error
            if (jsonFile.exists()) {
                jsonFile.delete();
            }
            return false;
        }
    }

    private boolean createBackupJsonStreaming(File outputFile) {
        try (FileOutputStream fos = new FileOutputStream(outputFile);
             OutputStreamWriter writer = new OutputStreamWriter(fos);
             JsonWriter jsonWriter = new JsonWriter(writer)) {

            jsonWriter.setIndent("  ");
            jsonWriter.beginObject();

            // Write metadata
            jsonWriter.name("metadata");
            jsonWriter.beginObject();
            jsonWriter.name("export_version").value("1.0");
            jsonWriter.name("export_timestamp").value(System.currentTimeMillis());
            jsonWriter.name("app_version").value(getAppVersion());
            jsonWriter.name("source_device_model").value(android.os.Build.MODEL);

            jsonWriter.name("contents");
            jsonWriter.beginArray();
            jsonWriter.value("DEVICES");
            jsonWriter.value("HEART_RATES");
            jsonWriter.endArray();
            jsonWriter.endObject(); // metadata

            // Write data
            jsonWriter.name("data");
            jsonWriter.beginObject();

            // Write devices array
            jsonWriter.name("devices");
            writeDevicesStreaming(jsonWriter);

            // Write heart rates array
            jsonWriter.name("heart_rates");
            writeHeartRatesStreaming(jsonWriter);

            jsonWriter.endObject(); // data
            jsonWriter.endObject(); // root

            return true;

        } catch (Exception e) {
            Log.e(TAG, "Error creating backup JSON with streaming", e);
            return false;
        }
    }

    private void writeDevicesStreaming(JsonWriter jsonWriter) throws IOException {
        jsonWriter.beginArray();

        int offset = 0;
        boolean hasMoreDevices = true;
        int batchNumber = 0;

        // Get total count for progress tracking
        int totalDevices = dbManager.getDeviceCount();
        int totalBatches = (int) Math.ceil((double) totalDevices / BATCH_SIZE);

        Log.d(TAG, "Exporting " + totalDevices + " devices in " + totalBatches + " batches");

        while (hasMoreDevices) {
            batchNumber++;

            // Update progress for each batch
            if (progressListener != null) {
                String progress = String.format("Exporting devices - %d devices", offset);
                progressListener.onBatchProgress(batchNumber, totalBatches, progress);
            }

            java.util.List<BackupData.Device> devices = dbManager.getDevicesForBackupBatch(offset, BATCH_SIZE);
            if (devices.isEmpty()) {
                hasMoreDevices = false;
            } else {
                for (BackupData.Device device : devices) {
                    jsonWriter.beginObject();
                    jsonWriter.name("id").value(device.id);
                    jsonWriter.name("name").value(device.name);
                    jsonWriter.name("manufacturer").value(device.manufacturer);
                    jsonWriter.name("identifier").value(device.identifier);
                    jsonWriter.name("source_device_id").value(device.sourceDeviceId);
                    jsonWriter.name("created_at").value(device.createdAt);
                    jsonWriter.endObject();
                }
                offset += devices.size();
                Log.d(TAG, "Exported " + offset + " of " + totalDevices + " devices...");
            }
        }

        jsonWriter.endArray();
        Log.d(TAG, "Device export completed: " + offset + " devices");
    }

    private void writeHeartRatesStreaming(JsonWriter jsonWriter) throws IOException {
        jsonWriter.beginArray();

        int offset = 0;
        boolean hasMoreHeartRates = true;
        int batchNumber = 0;

        // Get total count for progress tracking
        int totalHeartRates = dbManager.getHeartRateCount();
        int totalBatches = (int) Math.ceil((double) totalHeartRates / BATCH_SIZE);

        Log.d(TAG, "Exporting " + totalHeartRates + " heart rates in " + totalBatches + " batches");

        while (hasMoreHeartRates) {
            batchNumber++;

            // Update progress for each batch
            if (progressListener != null) {
                String progress = String.format("Exporting heart rates - %d records", offset);
                progressListener.onBatchProgress(batchNumber, totalBatches, progress);
            }

            java.util.List<BackupData.HeartRate> heartRates = dbManager.getHeartRatesForBackupBatch(offset, BATCH_SIZE);
            if (heartRates.isEmpty()) {
                hasMoreHeartRates = false;
            } else {
                for (BackupData.HeartRate hr : heartRates) {
                    jsonWriter.beginObject();
                    jsonWriter.name("timestamp").value(hr.timestamp);
                    jsonWriter.name("device_id").value(hr.deviceId);
                    jsonWriter.name("heart_rate").value(hr.heartRate);
                    jsonWriter.name("local_date").value(hr.localDate);
                    jsonWriter.name("minute_of_day").value(hr.minuteOfDay);
                    jsonWriter.name("synced_at").value(hr.syncedAt);
                    jsonWriter.endObject();
                }
                offset += heartRates.size();
                Log.d(TAG, "Exported " + offset + " of " + totalHeartRates + " heart rates...");
            }
        }

        jsonWriter.endArray();
        Log.d(TAG, "Heart rate export completed: " + offset + " records");
    }

    private String getAppVersion() {
        try {
            return context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0)
                    .versionName;
        } catch (Exception e) {
            return "unknown";
        }
    }
}