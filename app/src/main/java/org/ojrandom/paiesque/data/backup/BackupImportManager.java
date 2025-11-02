package org.ojrandom.paiesque.data.backup;

import android.content.ContentResolver;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;
import android.net.Uri;
import android.util.JsonReader;
import android.util.Log;

import org.ojrandom.paiesque.calculation.CalculationProgressListener;
import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.data.PaiesqueDBManager;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class BackupImportManager {
    private static final String TAG = "BackupImportManager";
    private static final int BATCH_SIZE = 1000; // Process in batches to avoid transaction timeouts
    private final Context context;
    private final PaiesqueDBManager dbManager;
    private CalculationProgressListener progressListener;

    public BackupImportManager(Context context) {
        this.context = context;
        this.dbManager = new PaiesqueDBManager(context);
    }

    public void setProgressListener(CalculationProgressListener listener) {
        this.progressListener = listener;
    }

    public boolean importBackup(Uri backupUri) {
        File tempDir = context.getCacheDir();
        File jsonFile = new File(tempDir, "paiesque_backup_import.json");

        try {
            ContentResolver resolver = context.getContentResolver();

            // Extract JSON from ZIP
            if (!extractJsonFromZip(backupUri, jsonFile, resolver)) {
                Log.e(TAG, "Failed to extract JSON from backup ZIP");
                return false;
            }

            // Parse and import with streaming
            return parseAndImportStreaming(jsonFile);

        } catch (Exception e) {
            Log.e(TAG, "Error importing backup", e);
            return false;
        } finally {
            // Clean up temporary file
            if (jsonFile.exists()) {
                jsonFile.delete();
            }
        }
    }

    private boolean extractJsonFromZip(Uri zipUri, File outputJsonFile, ContentResolver resolver) {
        try (InputStream inputStream = resolver.openInputStream(zipUri);
             ZipInputStream zipIn = new ZipInputStream(inputStream)) {

            ZipEntry entry;
            boolean jsonFound = false;

            while ((entry = zipIn.getNextEntry()) != null) {
                if ("paiesque_backup.json".equals(entry.getName())) {
                    // Extract the JSON file with streaming
                    try (FileOutputStream out = new FileOutputStream(outputJsonFile)) {
                        byte[] buffer = new byte[8192];
                        int length;
                        while ((length = zipIn.read(buffer)) > 0) {
                            out.write(buffer, 0, length);
                        }
                    }
                    jsonFound = true;
                    break;
                }
                zipIn.closeEntry();
            }

            return jsonFound;

        } catch (Exception e) {
            Log.e(TAG, "Error extracting JSON from ZIP", e);
            return false;
        }
    }

    private boolean parseAndImportStreaming(File jsonFile) {
        try (FileInputStream fis = new FileInputStream(jsonFile);
             InputStreamReader reader = new InputStreamReader(fis);
             JsonReader jsonReader = new JsonReader(reader)) {

            jsonReader.beginObject();

            // Read metadata first
            String metadataName = jsonReader.nextName();
            if (!"metadata".equals(metadataName)) {
                throw new IOException("Expected metadata, found: " + metadataName);
            }

            // Skip metadata for now (we could validate version here)
            jsonReader.skipValue();

            // Read data section
            String dataName = jsonReader.nextName();
            if (!"data".equals(dataName)) {
                throw new IOException("Expected data, found: " + dataName);
            }

            jsonReader.beginObject();

            // Process devices
            String devicesName = jsonReader.nextName();
            if (!"devices".equals(devicesName)) {
                throw new IOException("Expected devices, found: " + devicesName);
            }
            int devicesImported = importDevicesStreaming(jsonReader);

            // Process heart rates
            String heartRatesName = jsonReader.nextName();
            if (!"heart_rates".equals(heartRatesName)) {
                throw new IOException("Expected heart_rates, found: " + heartRatesName);
            }
            int heartRatesImported = importHeartRatesStreaming(jsonReader);

            jsonReader.endObject(); // data
            jsonReader.endObject(); // root

            Log.i(TAG, "Import completed: " + devicesImported + " devices, " +
                    heartRatesImported + " heart rates imported");
            return true;

        } catch (Exception e) {
            Log.e(TAG, "Error parsing and importing backup", e);
            return false;
        }
    }

    private int importDevicesStreaming(JsonReader jsonReader) throws IOException {
        jsonReader.beginArray();
        int importedCount = 0;
        List<BackupData.Device> batch = new ArrayList<>(BATCH_SIZE);

        while (jsonReader.hasNext()) {
            BackupData.Device device = readDevice(jsonReader);
            batch.add(device);

            // Process in batches to avoid large transactions
            if (batch.size() >= BATCH_SIZE) {
                importedCount += importDevicesBatch(batch);
                batch.clear();
                Log.d(TAG, "Imported " + importedCount + " devices so far...");
            }
        }

        // Process final batch
        if (!batch.isEmpty()) {
            importedCount += importDevicesBatch(batch);
        }

        jsonReader.endArray();
        return importedCount;
    }

    private int importHeartRatesStreaming(JsonReader jsonReader) throws IOException {
        jsonReader.beginArray();
        int importedCount = 0;
        List<BackupData.HeartRate> batch = new ArrayList<>(BATCH_SIZE);

        while (jsonReader.hasNext()) {
            BackupData.HeartRate hr = readHeartRate(jsonReader);
            batch.add(hr);

            // Process in batches to avoid large transactions
            if (batch.size() >= BATCH_SIZE) {
                importedCount += importHeartRatesBatch(batch);
                batch.clear();
                Log.d(TAG, "Imported " + importedCount + " heart rates so far...");
            }
        }

        // Process final batch
        if (!batch.isEmpty()) {
            importedCount += importHeartRatesBatch(batch);
        }

        jsonReader.endArray();
        return importedCount;
    }

    private BackupData.Device readDevice(JsonReader jsonReader) throws IOException {
        BackupData.Device device = new BackupData.Device();
        jsonReader.beginObject();

        while (jsonReader.hasNext()) {
            String name = jsonReader.nextName();
            switch (name) {
                case "id":
                    device.id = jsonReader.nextInt();
                    break;
                case "name":
                    device.name = jsonReader.nextString();
                    break;
                case "manufacturer":
                    device.manufacturer = jsonReader.nextString();
                    break;
                case "identifier":
                    device.identifier = jsonReader.nextString();
                    break;
                case "source_device_id":
                    device.sourceDeviceId = jsonReader.nextString();
                    break;
                case "created_at":
                    device.createdAt = jsonReader.nextLong();
                    break;
                default:
                    jsonReader.skipValue();
                    break;
            }
        }

        jsonReader.endObject();
        return device;
    }

    private BackupData.HeartRate readHeartRate(JsonReader jsonReader) throws IOException {
        BackupData.HeartRate hr = new BackupData.HeartRate();
        jsonReader.beginObject();

        while (jsonReader.hasNext()) {
            String name = jsonReader.nextName();
            switch (name) {
                case "timestamp":
                    hr.timestamp = jsonReader.nextLong();
                    break;
                case "device_id":
                    hr.deviceId = jsonReader.nextInt();
                    break;
                case "heart_rate":
                    hr.heartRate = jsonReader.nextInt();
                    break;
                case "local_date":
                    hr.localDate = jsonReader.nextInt();
                    break;
                case "minute_of_day":
                    hr.minuteOfDay = jsonReader.nextInt();
                    break;
                case "synced_at":
                    hr.syncedAt = jsonReader.nextLong();
                    break;
                default:
                    jsonReader.skipValue();
                    break;
            }
        }

        jsonReader.endObject();
        return hr;
    }

    private int importDevicesBatch(List<BackupData.Device> devices) {
        int importedCount = 0;
        SQLiteDatabase db = dbManager.getWritableDatabase();

        if (db == null) {
            Log.e(TAG, "Cannot import devices - database is null");
            return 0;
        }

        // Prepare the SQL statement once for better performance
        String sql = "INSERT OR IGNORE INTO " + AppConstants.Database.TABLE_DEVICE + " (" +
                AppConstants.Columns.ID + ", " +
                AppConstants.Columns.NAME + ", " +
                AppConstants.Columns.MANUFACTURER + ", " +
                AppConstants.Columns.IDENTIFIER + ", " +
                "SOURCE_DEVICE_ID, CREATED_AT) VALUES (?, ?, ?, ?, ?, ?)";

        SQLiteStatement statement = null;

        try {
            db.beginTransaction();
            statement = db.compileStatement(sql);

            for (BackupData.Device device : devices) {
                try {
                    statement.bindLong(1, device.id);
                    statement.bindString(2, device.name);
                    statement.bindString(3, device.manufacturer);
                    statement.bindString(4, device.identifier);
                    statement.bindString(5, device.sourceDeviceId);
                    statement.bindLong(6, device.createdAt);

                    long rowId = statement.executeInsert();
                    if (rowId != -1) {
                        importedCount++;
                    }

                    statement.clearBindings();

                } catch (Exception e) {
                    Log.w(TAG, "Failed to import device: " + device.identifier, e);
                }
            }

            db.setTransactionSuccessful();

        } catch (Exception e) {
            Log.e(TAG, "Error during devices batch import", e);
        } finally {
            if (db.inTransaction()) {
                db.endTransaction();
            }
            if (statement != null) {
                statement.close();
            }
        }

        return importedCount;
    }

    private int importHeartRatesBatch(List<BackupData.HeartRate> heartRates) {
        int importedCount = 0;
        SQLiteDatabase db = dbManager.getWritableDatabase();

        if (db == null) {
            Log.e(TAG, "Cannot import heart rates - database is null");
            return 0;
        }

        // Prepare the SQL statement once for better performance
        String sql = "INSERT OR IGNORE INTO " + AppConstants.PaiesqueTables.HEART_RATES + " (" +
                AppConstants.Columns.TIMESTAMP + ", " +
                AppConstants.Columns.DEVICE_ID + ", " +
                AppConstants.Columns.HEART_RATE + ", " +
                "LOCAL_DATE, MINUTE_OF_DAY, SYNCED_AT) VALUES (?, ?, ?, ?, ?, ?)";

        SQLiteStatement statement = null;

        try {
            db.beginTransaction();
            statement = db.compileStatement(sql);

            for (BackupData.HeartRate hr : heartRates) {
                try {
                    statement.bindLong(1, hr.timestamp);
                    statement.bindLong(2, hr.deviceId);
                    statement.bindLong(3, hr.heartRate);
                    statement.bindLong(4, hr.localDate);
                    statement.bindLong(5, hr.minuteOfDay);
                    statement.bindLong(6, hr.syncedAt);

                    long rowId = statement.executeInsert();
                    if (rowId != -1) {
                        importedCount++;
                    }

                    statement.clearBindings();

                } catch (Exception e) {
                    Log.w(TAG, "Failed to import heart rate: " + hr.timestamp + " for device " + hr.deviceId, e);
                }
            }

            db.setTransactionSuccessful();

        } catch (Exception e) {
            Log.e(TAG, "Error during heart rates batch import", e);
        } finally {
            if (db.inTransaction()) {
                db.endTransaction();
            }
            if (statement != null) {
                statement.close();
            }
        }

        return importedCount;
    }
}