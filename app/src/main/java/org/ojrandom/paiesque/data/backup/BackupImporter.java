package org.ojrandom.paiesque.data.backup;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.data.PaiesqueDBManager;
import org.ojrandom.paiesque.data.healthconnect.HealthConnectHelper;
import org.ojrandom.paiesque.data.repositories.DeviceRepository;
import org.ojrandom.paiesque.data.repositories.HeartRateRepository;
import org.ojrandom.paiesque.logging.AppLogger;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * SIMPLE backup importer - only imports DEVICE and HEART_RATES tables
 * No schema migration, no result tables, all-or-nothing transaction
 */
public class BackupImporter {
    private static final String TAG = "BackupImporter";
    private final Context context;
    private final PaiesqueDBManager dbManager;
    private DeviceRepository deviceRepository;
    private HeartRateRepository heartRateRepository;

    public BackupImporter(Context context, PaiesqueDBManager dbManager) {
        this.context = context.getApplicationContext();
        this.dbManager = dbManager;
    }

    /**
     * Import devices and heart rates from backup file
     * @return String - null if success, error message if failed
     */
    public String importFromBackup(Uri backupUri) {
        AppLogger.d(TAG, "=== Starting backup import from: " + backupUri + " ===");

        SQLiteDatabase backupDb = null;
        try {
            // 1. Open backup database (read-only)
            backupDb = openBackupDatabase(backupUri);
            if (backupDb == null) {
                return "Cannot open backup file - invalid format";
            }

            // 2. SIMPLE schema validation - check tables exist
            if (!validateSchema(backupDb)) {
                return "Backup file is not compatible with this app version";
            }

            // 3. Initialize repositories for target database
            SQLiteDatabase targetDb = dbManager.getWritableDatabase();
            this.deviceRepository = new DeviceRepository(targetDb);
            this.heartRateRepository = new HeartRateRepository(targetDb);

            // 4. ALL-OR-NOTHING transaction
            targetDb.beginTransaction();
            try {
                // 5. Import devices (insert missing, keep existing)
                Map<Long, Long> deviceIdMapping = importDevices(backupDb);

                // 6. Import heart rates with mapped device IDs
                int importedCount = importHeartRates(backupDb, deviceIdMapping);

                targetDb.setTransactionSuccessful();

                AppLogger.i(TAG, "Import completed: " + deviceIdMapping.size() + " devices, " +
                        importedCount + " heart rate records");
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
     * SIMPLE schema validation - just check required tables exist
     */
    private boolean validateSchema(SQLiteDatabase db) {
        String deviceTable = AppConstants.Database.TABLE_DEVICE;
        String heartRatesTable = AppConstants.PaiesqueTables.HEART_RATES;

        try (Cursor cursor = db.rawQuery(
                "SELECT name FROM sqlite_master WHERE type='table' AND name IN (?, ?)",
                new String[]{deviceTable, heartRatesTable})) {

            int foundTables = 0;
            while (cursor.moveToNext()) {
                foundTables++;
            }

            boolean valid = foundTables == 2;
            AppLogger.d(TAG, "Schema validation: " + (valid ? "PASSED" : "FAILED"));
            return valid;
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
                    // Reuse HeartRateRepository's validation and normalization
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
}