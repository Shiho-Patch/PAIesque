package org.ojrandom.paiesque.exportimport;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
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
 */
public class BackupImporter {
    private static final String TAG = "BackupImporter";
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

            // 4. ALL-OR-NOTHING transaction
            targetDb.beginTransaction();
            try {
                // 5. Import devices (insert missing, keep existing)
                Map<Long, Long> deviceIdMapping = importDevices(backupDb);

                // 6. Import heart rates with mapped device IDs
                int heartRateCount = importHeartRates(backupDb, deviceIdMapping);

                // 7. Import HRV values if the table exists in backup
                int hrvCount = 0;
                if (validation.hasHrvTable) {
                    hrvCount = importHrvValues(backupDb, deviceIdMapping);
                } else {
                    AppLogger.d(TAG, "Backup has no HRV table - skipping HRV import");
                }

                targetDb.setTransactionSuccessful();

                AppLogger.i(TAG, "Import completed: " + deviceIdMapping.size() + " devices, " +
                        heartRateCount + " heart rate records, " + hrvCount + " HRV records");

                // ========== RESET TIMESTAMP TABLES TO FORCE RECALCULATION ==========
                resetTimestampTables(targetDb);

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
        String heartRatesTable = AppConstants.PaiesqueTables.HEART_RATES;
        String hrvTable = AppConstants.PaiesqueTables.HRV_VALUES;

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
        Map<String, Long> existingDevices = deviceRepository.getAllDeviceIdentifiers();

        String sql = "SELECT " +
                AppConstants.Columns.ID + ", " +
                AppConstants.Columns.NAME + ", " +
                AppConstants.Columns.MANUFACTURER + ", " +
                AppConstants.Columns.MODEL + ", " +
                AppConstants.Columns.TYPE + ", " +
                AppConstants.Columns.PACKAGE_NAME + ", " +
                AppConstants.Columns.IDENTIFIER +
                " FROM " + AppConstants.Database.TABLE_DEVICE;

        try (Cursor cursor = backupDb.rawQuery(sql, null)) {
            while (cursor.moveToNext()) {
                long backupId = cursor.getLong(0);
                String identifier = cursor.getString(6);
                String name = cursor.getString(1);

                Long targetId = existingDevices.get(identifier);
                if (targetId == null) {
                    // Insert new device
                    String manufacturer = cursor.getString(2);
                    String model = cursor.getString(3);
                    int type = cursor.getInt(4);
                    String packageName = cursor.getString(5);

                    HealthConnectHelper.HealthConnectDevice device =
                            new HealthConnectHelper.HealthConnectDevice(
                                    packageName, manufacturer, model, type, identifier
                            );

                    targetId = deviceRepository.insertDevice(device);
                    existingDevices.put(identifier, targetId);
                }

                idMapping.put(backupId, targetId);
            }
        }

        AppLogger.d(TAG, "Imported " + idMapping.size() + " device mappings");
        return idMapping;
    }

    /**
     * Import heart rates with device ID mapping
     */
    private int importHeartRates(SQLiteDatabase backupDb, Map<Long, Long> deviceIdMapping) {
        List<Object[]> heartRateBatch = new ArrayList<>();

        String sql = "SELECT " +
                AppConstants.Columns.TIMESTAMP + ", " +
                AppConstants.Columns.DEVICE_ID + ", " +
                AppConstants.Columns.HEART_RATE + ", " +
                "LOCAL_DATE, MINUTE_OF_DAY " +
                "FROM " + AppConstants.PaiesqueTables.HEART_RATES;

        try (Cursor cursor = backupDb.rawQuery(sql, null)) {
            while (cursor.moveToNext()) {
                long timestamp = cursor.getLong(0);
                long backupDeviceId = cursor.getLong(1);
                int heartRate = cursor.getInt(2);
                int localDate = cursor.getInt(3);
                int minuteOfDay = cursor.getInt(4);

                // Map to target device ID
                Long targetDeviceId = deviceIdMapping.get(backupDeviceId);
                if (targetDeviceId != null) {
                    heartRateBatch.add(new Object[]{
                            timestamp,      // raw timestamp - repository will normalize
                            targetDeviceId,
                            heartRate,
                            localDate,      // keep pre-calculated values
                            minuteOfDay
                    });
                }
            }
        }

        if (heartRateBatch.isEmpty()) {
            return 0;
        }

        // Group by device ID for batch processing
        Map<Long, List<Object[]>> deviceBatches = new HashMap<>();
        Map<Long, String> deviceNames = new HashMap<>(); // Not needed for import

        for (Object[] record : heartRateBatch) {
            Long deviceId = (Long) record[1];
            deviceBatches.computeIfAbsent(deviceId, k -> new ArrayList<>()).add(record);
        }

        // Use existing HeartRateRepository batch processing
        return heartRateRepository.processHeartRateBatches(deviceBatches, deviceNames);
    }

    /**
     * Import HRV values with device ID mapping
     */
    private int importHrvValues(SQLiteDatabase backupDb, Map<Long, Long> deviceIdMapping) {
        List<Object[]> hrvBatch = new ArrayList<>();

        String sql = "SELECT " +
                AppConstants.Columns.TIMESTAMP + ", " +
                AppConstants.Columns.DEVICE_ID + ", " +
                AppConstants.Columns.HRV_VALUE + ", " +
                "LOCAL_DATE, MINUTE_OF_DAY " +
                "FROM " + AppConstants.PaiesqueTables.HRV_VALUES;

        try (Cursor cursor = backupDb.rawQuery(sql, null)) {
            while (cursor.moveToNext()) {
                long timestamp = cursor.getLong(0);
                long backupDeviceId = cursor.getLong(1);
                int hrvValue = cursor.getInt(2);
                int localDate = cursor.getInt(3);
                int minuteOfDay = cursor.getInt(4);

                // Map to target device ID
                Long targetDeviceId = deviceIdMapping.get(backupDeviceId);
                if (targetDeviceId != null) {
                    hrvBatch.add(new Object[]{
                            timestamp,      // raw timestamp - repository will normalize
                            targetDeviceId,
                            hrvValue,
                            localDate,      // keep pre-calculated values
                            minuteOfDay
                    });
                }
            }
        }

        if (hrvBatch.isEmpty()) {
            AppLogger.d(TAG, "No HRV records found in backup");
            return 0;
        }

        // Group by device ID for batch processing
        Map<Long, List<Object[]>> deviceBatches = new HashMap<>();
        Map<Long, String> deviceNames = new HashMap<>(); // Not needed for import

        for (Object[] record : hrvBatch) {
            Long deviceId = (Long) record[1];
            deviceBatches.computeIfAbsent(deviceId, k -> new ArrayList<>()).add(record);
        }

        // Use existing HrvRepository batch processing
        int imported = hrvRepository.processHrvBatches(deviceBatches, deviceNames);
        AppLogger.d(TAG, "Imported " + imported + " HRV records");
        return imported;
    }

    /**
     * Reset all timestamp tables to 0 to force complete recalculation
     * Now uses the unified timestamp table
     */
    private void resetTimestampTables(SQLiteDatabase db) {
        // Instead of deleting from multiple tables, we update the unified timestamp table
        // Set all calculation types to 0 for all devices
        String sql = "UPDATE " + AppConstants.TimestampTable.NAME +
                " SET " + AppConstants.TimestampTable.Columns.LAST_PROCESSED_DATE + " = 0";

        try {
            db.execSQL(sql);
            AppLogger.d(TAG, "Reset all timestamps in unified table to 0");
        } catch (Exception e) {
            AppLogger.e(TAG, "Error resetting timestamps", e);

            // Fallback: if table doesn't exist or is empty, try inserting default rows
            try {
                // Get all device IDs from device table
                String deviceSql = "SELECT " + AppConstants.Columns.ID +
                        " FROM " + AppConstants.Database.TABLE_DEVICE;
                List<Integer> deviceIds = new ArrayList<>();
                try (Cursor cursor = db.rawQuery(deviceSql, null)) {
                    while (cursor.moveToNext()) {
                        deviceIds.add(cursor.getInt(0));
                    }
                }

                // Add merged device
                deviceIds.add(-1);

                // Insert or replace with 0 for each device and each calculation type
                String[] types = {
                        AppConstants.TimestampTable.Types.TRIMP,
                        AppConstants.TimestampTable.Types.RHR,
                        AppConstants.TimestampTable.Types.HRV
                };

                for (int deviceId : deviceIds) {
                    for (String type : types) {
                        String insertSql = "INSERT OR REPLACE INTO " + AppConstants.TimestampTable.NAME + " (" +
                                AppConstants.TimestampTable.Columns.DEVICE_ID + ", " +
                                AppConstants.TimestampTable.Columns.CALCULATION_TYPE + ", " +
                                AppConstants.TimestampTable.Columns.LAST_PROCESSED_DATE +
                                ") VALUES (?, ?, 0)";
                        db.execSQL(insertSql, new Object[]{deviceId, type});
                    }
                }
                AppLogger.d(TAG, "Inserted default timestamps for " + deviceIds.size() + " devices");
            } catch (Exception e2) {
                AppLogger.e(TAG, "Error inserting default timestamps", e2);
            }
        }
    }
}