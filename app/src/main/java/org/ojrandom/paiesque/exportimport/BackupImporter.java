package org.ojrandom.paiesque.exportimport;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;
import android.net.Uri;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.managers.PaiesqueDBManager;
import org.ojrandom.paiesque.data.healthconnect.HealthConnectHelper;
import org.ojrandom.paiesque.data.repositories.DeviceRepository;
import org.ojrandom.paiesque.data.repositories.HeartRateRepository;
import org.ojrandom.paiesque.data.repositories.HrvRepository;
import org.ojrandom.paiesque.logging.AppLogger;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * SIMPLE backup importer - imports DEVICE, HEART_RATES, and HRV_VALUES tables
 * No schema migration, no result tables, all-or-nothing transaction
 * Now streams inserts in batches to avoid OOM on large backups.
 */
public class BackupImporter {
    private static final String TAG = "BackupImporter";
    private static final int BATCH_SIZE = 5000;

    private final Context context;
    private final PaiesqueDBManager dbManager;
    private DeviceRepository deviceRepository;
    private HeartRateRepository heartRateRepository;
    private HrvRepository hrvRepository;

    public BackupImporter(Context context, PaiesqueDBManager dbManager) {
        this.context = context.getApplicationContext();
        this.dbManager = dbManager;
    }

    public String importFromBackup(Uri backupUri) {
        AppLogger.d(TAG, "=== Starting backup import from: " + backupUri + " ===");

        SQLiteDatabase backupDb = null;
        try {
            // 1. Open backup database (read-only)
            backupDb = openBackupDatabase(backupUri);
            if (backupDb == null) {
                return "Cannot open backup file - invalid format";
            }

            // 2. SIMPLE schema validation - check required tables exist, HRV is optional
            SchemaValidationResult validation = validateSchema(backupDb);
            if (!validation.hasRequiredTables) {
                return "Backup file is not compatible with this app version";
            }

            // 3. Initialize repositories for target database
            SQLiteDatabase targetDb = dbManager.getWritableDatabase();
            this.deviceRepository = new DeviceRepository(targetDb);
            this.heartRateRepository = new HeartRateRepository(targetDb);
            this.hrvRepository = new HrvRepository(targetDb);

            // 4. ALL-OR-NOTHING transaction - INCLUDING timestamp reset
            targetDb.beginTransaction();
            try {
                // 5. Import devices (insert missing, keep existing)
                Map<Long, Long> deviceIdMapping = importDevices(backupDb);

                // 6. Import heart rates with mapped device IDs (batch streaming)
                int heartRateCount = importHeartRates(backupDb, deviceIdMapping);

                // 7. Import HRV values if the table exists in backup (batch streaming)
                int hrvCount = 0;
                if (validation.hasHrvTable) {
                    hrvCount = importHrvValues(backupDb, deviceIdMapping);
                } else {
                    AppLogger.d(TAG, "Backup has no HRV table - skipping HRV import");
                }

                // 8. RESET ALL TIMESTAMPS INSIDE THE SAME TRANSACTION
                resetAllTimestamps(targetDb);

                targetDb.setTransactionSuccessful();

                AppLogger.i(TAG, "Import completed: " + deviceIdMapping.size() + " devices, " +
                        heartRateCount + " heart rate records, " + hrvCount + " HRV records");

                return null; // success

            } finally {
                targetDb.endTransaction();
            }

        } catch (Exception e) {
            AppLogger.e(TAG, "Import failed", e);
            return "Import failed: " + e.getMessage();
        } finally {
            if (backupDb != null && backupDb.isOpen()) {
                backupDb.close();
            }
        }
    }

    /**
     * Simple class to hold schema validation results
     */
    private static class SchemaValidationResult {
        final boolean hasRequiredTables;
        final boolean hasHrvTable;

        SchemaValidationResult(boolean hasRequiredTables, boolean hasHrvTable) {
            this.hasRequiredTables = hasRequiredTables;
            this.hasHrvTable = hasHrvTable;
        }
    }

    /**
     * SIMPLE schema validation - check required tables exist, HRV is optional
     */
    private SchemaValidationResult validateSchema(SQLiteDatabase db) {
        String deviceTable = AppConstants.Database.TABLE_DEVICE;
        String heartRatesTable = AppConstants.Tables.HEART_RATE_SAMPLES;
        String hrvTable = AppConstants.Tables.HRV_SAMPLES;

        boolean hasDevice = false;
        boolean hasHeartRates = false;
        boolean hasHrv = false;

        try (Cursor cursor = db.rawQuery(
                "SELECT name FROM sqlite_master WHERE type='table'", null)) {

            while (cursor.moveToNext()) {
                String tableName = cursor.getString(0);
                if (deviceTable.equals(tableName)) hasDevice = true;
                if (heartRatesTable.equals(tableName)) hasHeartRates = true;
                if (hrvTable.equals(tableName)) hasHrv = true;
            }
        }

        boolean hasRequiredTables = hasDevice && hasHeartRates;
        AppLogger.d(TAG, "Schema validation: required tables " + (hasRequiredTables ? "PASSED" : "FAILED") +
                ", HRV table " + (hasHrv ? "present" : "absent"));

        return new SchemaValidationResult(hasRequiredTables, hasHrv);
    }

    /**
     * Open backup database from URI
     */
    private SQLiteDatabase openBackupDatabase(Uri uri) {
        try {
            ContentResolver resolver = context.getContentResolver();
            File tempFile = File.createTempFile("backup_import", ".db", context.getCacheDir());
            tempFile.deleteOnExit();

            try (InputStream input = resolver.openInputStream(uri);
                 FileOutputStream output = new FileOutputStream(tempFile)) {
                byte[] buffer = new byte[65536];
                int bytesRead;
                while ((bytesRead = input.read(buffer)) != -1) {
                    output.write(buffer, 0, bytesRead);
                }
            }

            return SQLiteDatabase.openDatabase(tempFile.getAbsolutePath(), null,
                    SQLiteDatabase.OPEN_READONLY);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error opening backup database", e);
            return null;
        }
    }

    /**
     * Import devices - insert only new devices, map IDs
     * @return Map of backup device ID -> target device ID
     */
    private Map<Long, Long> importDevices(SQLiteDatabase backupDb) {
        Map<Long, Long> idMapping = new HashMap<>();

        String sql = "SELECT " +
                AppConstants.Columns.ID + ", " +
                AppConstants.Columns.NAME + ", " +
                AppConstants.Columns.MANUFACTURER + ", " +
                AppConstants.Columns.MODEL + ", " +
                AppConstants.Columns.TYPE + ", " +
                AppConstants.Columns.PACKAGE_NAME +
                " FROM " + AppConstants.Database.TABLE_DEVICE;

        try (Cursor cursor = backupDb.rawQuery(sql, null)) {
            while (cursor.moveToNext()) {
                long backupId = cursor.getLong(0);
                String name = cursor.getString(1);
                String manufacturer = cursor.getString(2);
                String model = cursor.getString(3);
                int type = cursor.getInt(4);
                String packageName = cursor.getString(5);

                // Normalize strings
                if (manufacturer == null) manufacturer = "Unknown";
                if (model == null) model = "Unknown";
                manufacturer = manufacturer.trim().replaceAll("\\s+", " ");
                model = model.trim().replaceAll("\\s+", " ");

                // Check if device exists by manufacturer+model
                Long targetId = deviceRepository.findDeviceByManufacturerAndModel(manufacturer, model);

                if (targetId == null) {
                    // Insert new device
                    HealthConnectHelper.HealthConnectDevice device =
                            new HealthConnectHelper.HealthConnectDevice(
                                    packageName, manufacturer, model, type
                            );
                    targetId = deviceRepository.insertDevice(device);
                }

                idMapping.put(backupId, targetId);
            }
        }

        AppLogger.d(TAG, "Imported " + idMapping.size() + " device mappings");
        return idMapping;
    }

    /**
     * Import heart rates with device ID mapping – streaming in batches
     */
    private int importHeartRates(SQLiteDatabase backupDb, Map<Long, Long> deviceIdMapping) {
        String sql = "SELECT " +
                AppConstants.Columns.TIMESTAMP + ", " +
                AppConstants.Columns.DEVICE_ID + ", " +
                AppConstants.Columns.HEART_RATE + ", " +
                "LOCAL_DATE, MINUTE_OF_DAY " +
                "FROM " + AppConstants.Tables.HEART_RATE_SAMPLES;

        // Temporary batch maps
        Map<Long, List<Object[]>> deviceBatches = new HashMap<>();
        Map<Long, String> deviceNames = new HashMap<>();
        int totalInserted = 0;
        int recordCount = 0;

        try (Cursor cursor = backupDb.rawQuery(sql, null)) {
            while (cursor.moveToNext()) {
                long timestamp = cursor.getLong(0);
                long backupDeviceId = cursor.getLong(1);
                int heartRate = cursor.getInt(2);
                int localDate = cursor.getInt(3);
                int minuteOfDay = cursor.getInt(4);

                Long targetDeviceId = deviceIdMapping.get(backupDeviceId);
                if (targetDeviceId != null) {
                    Object[] record = new Object[]{timestamp, targetDeviceId, heartRate, localDate, minuteOfDay};
                    deviceBatches.computeIfAbsent(targetDeviceId, k -> new ArrayList<>()).add(record);
                    recordCount++;

                    if (recordCount >= BATCH_SIZE) {
                        totalInserted += heartRateRepository.processHeartRateBatches(deviceBatches, deviceNames);
                        deviceBatches.clear();
                        deviceNames.clear();
                        recordCount = 0;
                    }
                }
            }
        }

        // Flush remaining
        if (recordCount > 0) {
            totalInserted += heartRateRepository.processHeartRateBatches(deviceBatches, deviceNames);
        }

        AppLogger.d(TAG, "Imported " + totalInserted + " heart rate records");
        return totalInserted;
    }

    /**
     * Import HRV values with device ID mapping – streaming in batches
     */
    private int importHrvValues(SQLiteDatabase backupDb, Map<Long, Long> deviceIdMapping) {
        String sql = "SELECT " +
                AppConstants.Columns.TIMESTAMP + ", " +
                AppConstants.Columns.DEVICE_ID + ", " +
                AppConstants.Columns.HRV_VALUE + ", " +
                "LOCAL_DATE, MINUTE_OF_DAY " +
                "FROM " + AppConstants.Tables.HRV_SAMPLES;

        Map<Long, List<Object[]>> deviceBatches = new HashMap<>();
        Map<Long, String> deviceNames = new HashMap<>();
        int totalInserted = 0;
        int recordCount = 0;

        try (Cursor cursor = backupDb.rawQuery(sql, null)) {
            while (cursor.moveToNext()) {
                long timestamp = cursor.getLong(0);
                long backupDeviceId = cursor.getLong(1);
                int hrvValue = cursor.getInt(2);
                int localDate = cursor.getInt(3);
                int minuteOfDay = cursor.getInt(4);

                Long targetDeviceId = deviceIdMapping.get(backupDeviceId);
                if (targetDeviceId != null) {
                    Object[] record = new Object[]{timestamp, targetDeviceId, hrvValue, localDate, minuteOfDay};
                    deviceBatches.computeIfAbsent(targetDeviceId, k -> new ArrayList<>()).add(record);
                    recordCount++;

                    if (recordCount >= BATCH_SIZE) {
                        totalInserted += hrvRepository.processHrvBatches(deviceBatches, deviceNames);
                        deviceBatches.clear();
                        deviceNames.clear();
                        recordCount = 0;
                    }
                }
            }
        }

        if (recordCount > 0) {
            totalInserted += hrvRepository.processHrvBatches(deviceBatches, deviceNames);
        }

        AppLogger.d(TAG, "Imported " + totalInserted + " HRV records");
        return totalInserted;
    }

    /**
     * Reset ALL timestamps to 0 for all devices and calculation types
     * Forces complete recalculation after import
     * @throws IllegalStateException if timestamps cannot be reset
     */
    private void resetAllTimestamps(SQLiteDatabase db) {
        // Get all device IDs from device table
        String deviceSql = "SELECT " + AppConstants.Columns.ID +
                " FROM " + AppConstants.Database.TABLE_DEVICE;
        List<Integer> deviceIds = new ArrayList<>();
        try (Cursor cursor = db.rawQuery(deviceSql, null)) {
            while (cursor.moveToNext()) {
                deviceIds.add(cursor.getInt(0));
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error getting device IDs", e);
            throw new IllegalStateException("Cannot read device IDs from database", e);
        }

        int resetCount = 0;

        // Reset timestamps for each real device by directly updating the calculation_tracker table
        String updateSql = "INSERT OR REPLACE INTO " + AppConstants.Tables.CALCULATION_TRACKER +
                " (device_id, calculation_type, last_processed_timestamp) VALUES (?, ?, 0)";

        try (SQLiteStatement stmt = db.compileStatement(updateSql)) {
            for (int deviceId : deviceIds) {
                // Reset TRIMP
                stmt.bindLong(1, deviceId);
                stmt.bindString(2, AppConstants.TimestampTable.Types.TRIMP);
                stmt.execute();
                stmt.clearBindings();

                // Reset RHR
                stmt.bindLong(1, deviceId);
                stmt.bindString(2, AppConstants.TimestampTable.Types.RHR);
                stmt.execute();
                stmt.clearBindings();

                // Reset HRV
                stmt.bindLong(1, deviceId);
                stmt.bindString(2, AppConstants.TimestampTable.Types.HRV);
                stmt.execute();
                stmt.clearBindings();
            }

            // Reset merged device (-1)
            stmt.bindLong(1, -1);
            stmt.bindString(2, AppConstants.TimestampTable.Types.TRIMP);
            stmt.execute();
            stmt.clearBindings();

            stmt.bindLong(1, -1);
            stmt.bindString(2, AppConstants.TimestampTable.Types.RHR);
            stmt.execute();
            stmt.clearBindings();

            stmt.bindLong(1, -1);
            stmt.bindString(2, AppConstants.TimestampTable.Types.HRV);
            stmt.execute();
            stmt.clearBindings();
        } catch (Exception e) {
            AppLogger.e(TAG, "Error resetting timestamps", e);
            throw new IllegalStateException("Failed to reset timestamps", e);
        }

        // Verify the reset worked
        String verifySql = "SELECT last_processed_timestamp FROM " + AppConstants.Tables.CALCULATION_TRACKER +
                " WHERE device_id = ? AND calculation_type = ?";
        for (int deviceId : deviceIds) {
            try (Cursor cursor = db.rawQuery(verifySql, new String[]{
                    String.valueOf(deviceId),
                    AppConstants.TimestampTable.Types.TRIMP
            })) {
                if (cursor.moveToFirst() && cursor.getLong(0) == 0) {
                    resetCount++;
                }
            } catch (Exception e) {
                AppLogger.w(TAG, "Error verifying reset for device " + deviceId, e);
            }
        }

        AppLogger.d(TAG, "Reset timestamps for " + resetCount + " of " + deviceIds.size() + " devices and merged device");

        // Only fail if no devices were reset AND there are devices
        if (resetCount == 0 && !deviceIds.isEmpty()) {
            throw new IllegalStateException("Failed to reset timestamps for " + deviceIds.size() + " devices");
        }
    }
}