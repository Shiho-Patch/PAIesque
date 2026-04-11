package org.ojrandom.paiesque.data;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.content.ContentValues;

import org.ojrandom.paiesque.logging.AppLogger;

import java.util.HashMap;
import java.util.Map;

public class DatabaseInitializer {
    private static final String TAG = "DatabaseInitializer";
    private static final String MIGRATION_PREF_KEY = "database_migrated_to_v2";

    public void createTablesIfNotExist(SQLiteDatabase db) {
        try {
            // Check if migration from v1 to v2 is needed
            if (needsMigrationToV2(db)) {
                AppLogger.i(TAG, "Starting migration from schema v1 to v2 (removing IDENTIFIER column)");
                migrateToV2(db);
                AppLogger.i(TAG, "Migration to v2 completed successfully");
            }

            // Devices table (v2 schema - without IDENTIFIER)
            String createDeviceTable = "CREATE TABLE IF NOT EXISTS " + AppConstants.Tables.DEVICES + " (" +
                    AppConstants.Columns.ID + " INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    AppConstants.Columns.NAME + " TEXT NOT NULL, " +
                    AppConstants.Columns.MANUFACTURER + " TEXT NOT NULL, " +
                    AppConstants.Columns.MODEL + " TEXT, " +
                    AppConstants.Columns.TYPE + " INTEGER DEFAULT 0, " +
                    AppConstants.Columns.PACKAGE_NAME + " TEXT NOT NULL, " +
                    "CREATED_AT INTEGER DEFAULT (strftime('%s','now')), " +
                    "UNIQUE(" + AppConstants.Columns.MANUFACTURER + ", " + AppConstants.Columns.MODEL + ")" +
                    ")";

            // Heart rate samples table
            String createHeartRatesTable = "CREATE TABLE IF NOT EXISTS " + AppConstants.Tables.HEART_RATE_SAMPLES + " (" +
                    AppConstants.Columns.TIMESTAMP + " INTEGER NOT NULL, " +
                    AppConstants.Columns.DEVICE_ID + " INTEGER NOT NULL, " +
                    AppConstants.Columns.HEART_RATE + " INTEGER NOT NULL, " +
                    "LOCAL_DATE INTEGER NOT NULL, " +
                    "MINUTE_OF_DAY INTEGER NOT NULL, " +
                    "SYNCED_AT INTEGER DEFAULT (strftime('%s','now')), " +
                    "PRIMARY KEY (" + AppConstants.Columns.TIMESTAMP + ", " + AppConstants.Columns.DEVICE_ID + ")" +
                    ") WITHOUT ROWID";

            // Daily training metrics table
            String createTrainingMetricsTable = "CREATE TABLE IF NOT EXISTS " +
                    AppConstants.Tables.DAILY_TRAINING_METRICS + " (" +
                    "LOCAL_DATE INTEGER NOT NULL, " +
                    AppConstants.Columns.DEVICE_ID + " INTEGER NOT NULL, " +
                    "METHOD_ID INTEGER NOT NULL, " +
                    "TRIMP_SCORE REAL, " +
                    "TIME_LOW_SECONDS REAL DEFAULT 0, " +
                    "TIME_MODERATE_SECONDS REAL DEFAULT 0, " +
                    "TIME_HIGH_SECONDS REAL DEFAULT 0, " +
                    "SCORE_LOW REAL DEFAULT 0, " +
                    "SCORE_MODERATE REAL DEFAULT 0, " +
                    "SCORE_HIGH REAL DEFAULT 0, " +
                    AppConstants.Columns.ZONE_LOW_PERCENT + " REAL, " +
                    AppConstants.Columns.ZONE_MODERATE_PERCENT + " REAL, " +
                    AppConstants.Columns.ZONE_HIGH_PERCENT + " REAL, " +
                    AppConstants.Columns.ROLLING_ZONE_LOW_PERCENT + " REAL, " +
                    AppConstants.Columns.ROLLING_ZONE_MODERATE_PERCENT + " REAL, " +
                    AppConstants.Columns.ROLLING_ZONE_HIGH_PERCENT + " REAL, " +
                    AppConstants.Columns.ROLLING_ZONE_ACHIEVEMENT_LOW + " REAL, " +
                    AppConstants.Columns.ROLLING_ZONE_ACHIEVEMENT_MODERATE + " REAL, " +
                    AppConstants.Columns.ROLLING_ZONE_ACHIEVEMENT_HIGH + " REAL, " +
                    AppConstants.Columns.DAILY_ZONE_ACHIEVEMENT_LOW + " REAL, " +
                    AppConstants.Columns.DAILY_ZONE_ACHIEVEMENT_MODERATE + " REAL, " +
                    AppConstants.Columns.DAILY_ZONE_ACHIEVEMENT_HIGH + " REAL, " +
                    AppConstants.Columns.ROLLING_SCORE_LOW_PAI + " REAL, " +
                    AppConstants.Columns.ROLLING_SCORE_MODERATE_PAI + " REAL, " +
                    AppConstants.Columns.ROLLING_SCORE_HIGH_PAI + " REAL, " +
                    AppConstants.Columns.ROLLING_SCORE_LOW_EWMA + " REAL, " +
                    AppConstants.Columns.ROLLING_SCORE_MODERATE_EWMA + " REAL, " +
                    AppConstants.Columns.ROLLING_SCORE_HIGH_EWMA + " REAL, " +
                    AppConstants.Columns.ROLLING_SCORE_LOW + " REAL, " +
                    AppConstants.Columns.ROLLING_SCORE_MODERATE + " REAL, " +
                    AppConstants.Columns.ROLLING_SCORE_HIGH + " REAL, " +
                    AppConstants.Columns.ROLLING_TIME_LOW_SECONDS + " REAL, " +
                    AppConstants.Columns.ROLLING_TIME_MODERATE_SECONDS + " REAL, " +
                    AppConstants.Columns.ROLLING_TIME_HIGH_SECONDS + " REAL, " +
                    AppConstants.Columns.POLARIZED_SCORE + " REAL, " +
                    AppConstants.Columns.ROLLING_POLARIZED_SCORE + " REAL, " +
                    AppConstants.Columns.TRIMP_EWMA_7D + " REAL, " +
                    AppConstants.Columns.TRIMP_EWMA_30D + " REAL, " +
                    AppConstants.Columns.TRIMP_ACWR + " REAL, " +
                    "LAST_UPDATED INTEGER DEFAULT (strftime('%s','now')), " +
                    "PRIMARY KEY (LOCAL_DATE, " + AppConstants.Columns.DEVICE_ID + ", METHOD_ID)" +
                    ")";

            // Daily RHR table
            String createRhrTable = "CREATE TABLE IF NOT EXISTS " + AppConstants.Tables.DAILY_RHR + " (" +
                    "LOCAL_DATE INTEGER NOT NULL, " +
                    AppConstants.Columns.DEVICE_ID + " INTEGER NOT NULL, " +
                    "RHR_VALUE INTEGER NOT NULL, " +
                    "STRATEGY_USED TEXT, " +
                    "SAMPLE_SIZE INTEGER DEFAULT 0, " +
                    AppConstants.Columns.RHR_7D_EWMA + " REAL, " +
                    AppConstants.Columns.RHR_30D_EWMA + " REAL, " +
                    AppConstants.Columns.RHR_ACWR + " REAL, " +
                    "CALCULATED_AT INTEGER DEFAULT (strftime('%s','now')), " +
                    "LAST_UPDATED INTEGER DEFAULT (strftime('%s','now')), " +
                    "PRIMARY KEY (LOCAL_DATE, " + AppConstants.Columns.DEVICE_ID + ")" +
                    ")";

            // HRV samples table (raw data)
            String createHrvSamplesTable = "CREATE TABLE IF NOT EXISTS " + AppConstants.Tables.HRV_SAMPLES + " (" +
                    AppConstants.Columns.TIMESTAMP + " INTEGER NOT NULL, " +
                    AppConstants.Columns.DEVICE_ID + " INTEGER NOT NULL, " +
                    AppConstants.Columns.HRV_VALUE + " INTEGER NOT NULL, " +
                    "LOCAL_DATE INTEGER NOT NULL, " +
                    "MINUTE_OF_DAY INTEGER NOT NULL, " +
                    "SYNCED_AT INTEGER DEFAULT (strftime('%s','now')), " +
                    "PRIMARY KEY (" + AppConstants.Columns.TIMESTAMP + ", " + AppConstants.Columns.DEVICE_ID + ")" +
                    ") WITHOUT ROWID";

            // Daily HRV table
            String createDailyHrvTable = "CREATE TABLE IF NOT EXISTS " + AppConstants.Tables.DAILY_HRV + " (" +
                    AppConstants.Columns.DEVICE_ID + " INTEGER NOT NULL, " +
                    "LOCAL_DATE INTEGER NOT NULL, " +
                    "HRV_AVG REAL NOT NULL, " +
                    "SAMPLE_SIZE INTEGER DEFAULT 0, " +
                    AppConstants.Columns.HRV_7D_EWMA + " REAL, " +
                    AppConstants.Columns.HRV_30D_EWMA + " REAL, " +
                    AppConstants.Columns.HRV_ACWR + " REAL, " +
                    "CALCULATED_AT INTEGER DEFAULT (strftime('%s','now')), " +
                    "PRIMARY KEY (" + AppConstants.Columns.DEVICE_ID + ", LOCAL_DATE)" +
                    ")";

            // Calculation tracker table
            String createTrackerTable = "CREATE TABLE IF NOT EXISTS " +
                    AppConstants.Tables.CALCULATION_TRACKER + " (" +
                    "device_id INTEGER NOT NULL, " +
                    "calculation_type TEXT NOT NULL, " +
                    "last_processed_timestamp INTEGER DEFAULT 0, " +
                    "last_updated INTEGER DEFAULT (strftime('%s','now')), " +
                    "PRIMARY KEY (device_id, calculation_type)" +
                    ")";

            // App preferences table
            String createPreferencesTable = "CREATE TABLE IF NOT EXISTS " +
                    AppConstants.Tables.APP_PREFERENCES + " (" +
                    AppConstants.SettingsColumns.ID + " INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    AppConstants.SettingsColumns.SETTING_KEY + " TEXT UNIQUE NOT NULL, " +
                    AppConstants.SettingsColumns.SETTING_VALUE + " TEXT, " +
                    AppConstants.SettingsColumns.SETTING_TYPE + " TEXT NOT NULL, " +
                    AppConstants.SettingsColumns.CATEGORY + " TEXT NOT NULL, " +
                    AppConstants.SettingsColumns.LAST_MODIFIED + " INTEGER DEFAULT (strftime('%s','now'))" +
                    ")";

            // Execute all table creations
            db.execSQL(createDeviceTable);
            db.execSQL(createHeartRatesTable);
            db.execSQL(createTrainingMetricsTable);
            db.execSQL(createRhrTable);
            db.execSQL(createHrvSamplesTable);
            db.execSQL(createDailyHrvTable);
            db.execSQL(createTrackerTable);
            db.execSQL(createPreferencesTable);

            // Migrate calculation_tracker from date to timestamp if needed
            migrateCalculationTracker(db);

            AppLogger.d(TAG, "All tables created/verified successfully");
        } catch (Exception e) {
            AppLogger.e(TAG, "Error creating tables", e);
        }
    }

    /**
     * Check if database needs migration from v1 (with IDENTIFIER) to v2 (without IDENTIFIER)
     */
    private boolean needsMigrationToV2(SQLiteDatabase db) {
        // Check if IDENTIFIER column exists in devices table
        Cursor cursor = null;
        try {
            cursor = db.rawQuery("PRAGMA table_info(" + AppConstants.Tables.DEVICES + ")", null);
            while (cursor.moveToNext()) {
                String columnName = cursor.getString(1);
                if ("IDENTIFIER".equals(columnName)) {
                    AppLogger.d(TAG, "Found IDENTIFIER column - migration to v2 needed");
                    return true;
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error checking for IDENTIFIER column", e);
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return false;
    }

    /**
     * Migrate database from v1 (with IDENTIFIER) to v2 (without IDENTIFIER)
     */
    private void migrateToV2(SQLiteDatabase db) {
        AppLogger.i(TAG, "=== Starting migration to schema v2 ===");

        // Get counts before migration for logging
        int oldDeviceCount = getCount(db, AppConstants.Tables.DEVICES);
        int oldHeartRateCount = getCount(db, AppConstants.Tables.HEART_RATE_SAMPLES);
        int oldHrvCount = getCount(db, AppConstants.Tables.HRV_SAMPLES);

        AppLogger.i(TAG, String.format("Before migration: %d devices, %d HR records, %d HRV records",
                oldDeviceCount, oldHeartRateCount, oldHrvCount));

        db.beginTransaction();
        try {
            // Step 1: Build deduplication mapping (old_id -> canonical_id)
            Map<Long, Long> idMapping = buildDeduplicationMapping(db);
            AppLogger.i(TAG, "Built mapping for " + idMapping.size() + " devices");

            // Step 2: Create new devices table without IDENTIFIER
            String createNewTable = "CREATE TABLE devices_new (" +
                    AppConstants.Columns.ID + " INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    AppConstants.Columns.NAME + " TEXT NOT NULL, " +
                    AppConstants.Columns.MANUFACTURER + " TEXT NOT NULL, " +
                    AppConstants.Columns.MODEL + " TEXT, " +
                    AppConstants.Columns.TYPE + " INTEGER DEFAULT 0, " +
                    AppConstants.Columns.PACKAGE_NAME + " TEXT NOT NULL, " +
                    "CREATED_AT INTEGER DEFAULT (strftime('%s','now')), " +
                    "UNIQUE(" + AppConstants.Columns.MANUFACTURER + ", " + AppConstants.Columns.MODEL + ")" +
                    ")";
            db.execSQL(createNewTable);

            // Step 3: Copy unique devices (canonical IDs only)
            int copiedCount = copyUniqueDevices(db, idMapping);
            AppLogger.i(TAG, "Copied " + copiedCount + " unique devices to new table");

            // Step 4: Update foreign keys in all referencing tables
            updateForeignKeys(db, "heart_rate_samples", idMapping);
            updateForeignKeys(db, "hrv_samples", idMapping);
            updateForeignKeys(db, "daily_training_metrics", idMapping);
            updateForeignKeys(db, "daily_rhr", idMapping);
            updateForeignKeys(db, "daily_hrv", idMapping);
            updateForeignKeys(db, "calculation_tracker", idMapping);

            // Step 5: Drop old table and rename new
            db.execSQL("DROP TABLE " + AppConstants.Tables.DEVICES);
            db.execSQL("ALTER TABLE devices_new RENAME TO " + AppConstants.Tables.DEVICES);

            // Step 6: Verify migration
            int newDeviceCount = getCount(db, AppConstants.Tables.DEVICES);
            int newHeartRateCount = getCount(db, AppConstants.Tables.HEART_RATE_SAMPLES);
            int newHrvCount = getCount(db, AppConstants.Tables.HRV_SAMPLES);

            AppLogger.i(TAG, String.format("After migration: %d devices (was %d), %d HR records (was %d), %d HRV records (was %d)",
                    newDeviceCount, oldDeviceCount, newHeartRateCount, oldHeartRateCount, newHrvCount, oldHrvCount));

            db.setTransactionSuccessful();
            AppLogger.i(TAG, "=== Migration to v2 completed successfully ===");

        } catch (Exception e) {
            AppLogger.e(TAG, "Error during migration to v2", e);
            throw new RuntimeException("Migration failed", e);
        } finally {
            db.endTransaction();
        }
    }

    /**
     * Build mapping from old device IDs to canonical device IDs
     * For each (manufacturer, model) group, the lowest _id becomes canonical
     */
    private Map<Long, Long> buildDeduplicationMapping(SQLiteDatabase db) {
        Map<Long, Long> mapping = new HashMap<>();

        String sql = "SELECT _id, MANUFACTURER, MODEL FROM " + AppConstants.Tables.DEVICES +
                " ORDER BY MANUFACTURER, MODEL, _id";

        Cursor cursor = null;
        try {
            cursor = db.rawQuery(sql, null);
            String currentManufacturer = null;
            String currentModel = null;
            Long canonicalId = null;

            while (cursor.moveToNext()) {
                long id = cursor.getLong(0);
                String manufacturer = cursor.getString(1);
                String model = cursor.getString(2);

                if (manufacturer == null) manufacturer = "Unknown";
                if (model == null) model = "Unknown";

                // Normalize strings
                manufacturer = normalizeDeviceString(manufacturer);
                model = normalizeDeviceString(model);

                if (!manufacturer.equals(currentManufacturer) || !model.equals(currentModel)) {
                    // New device group
                    currentManufacturer = manufacturer;
                    currentModel = model;
                    canonicalId = id;
                }

                mapping.put(id, canonicalId);
            }

            AppLogger.d(TAG, "Built mapping: " + mapping.size() + " devices mapped");

        } catch (Exception e) {
            AppLogger.e(TAG, "Error building deduplication mapping", e);
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }

        return mapping;
    }

    /**
     * Copy unique devices to new table (only canonical IDs)
     */
    private int copyUniqueDevices(SQLiteDatabase db, Map<Long, Long> idMapping) {
        // Get set of canonical IDs (the unique devices to keep)
        java.util.Set<Long> canonicalIds = new java.util.HashSet<>(idMapping.values());

        String insertSql = "INSERT INTO devices_new (" +
                AppConstants.Columns.ID + ", " +
                AppConstants.Columns.NAME + ", " +
                AppConstants.Columns.MANUFACTURER + ", " +
                AppConstants.Columns.MODEL + ", " +
                AppConstants.Columns.TYPE + ", " +
                AppConstants.Columns.PACKAGE_NAME + ", " +
                "CREATED_AT) " +
                "SELECT " +
                AppConstants.Columns.ID + ", " +
                AppConstants.Columns.NAME + ", " +
                AppConstants.Columns.MANUFACTURER + ", " +
                AppConstants.Columns.MODEL + ", " +
                AppConstants.Columns.TYPE + ", " +
                AppConstants.Columns.PACKAGE_NAME + ", " +
                "CREATED_AT " +
                "FROM " + AppConstants.Tables.DEVICES +
                " WHERE " + AppConstants.Columns.ID + " = ?";

        android.database.sqlite.SQLiteStatement stmt = null;
        int count = 0;

        try {
            stmt = db.compileStatement(insertSql);
            for (Long canonicalId : canonicalIds) {
                stmt.bindLong(1, canonicalId);
                stmt.execute();
                stmt.clearBindings();
                count++;
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error copying unique devices", e);
        } finally {
            if (stmt != null) {
                stmt.close();
            }
        }

        return count;
    }

    /**
     * Update foreign keys in a table to point to canonical device IDs
     */
    private void updateForeignKeys(SQLiteDatabase db, String tableName, Map<Long, Long> idMapping) {
        // Check if table exists
        Cursor cursor = null;
        try {
            cursor = db.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name=?",
                    new String[]{tableName});
            if (!cursor.moveToFirst()) {
                AppLogger.d(TAG, "Table " + tableName + " does not exist, skipping");
                return;
            }
        } finally {
            if (cursor != null) cursor.close();
        }

        int updatedCount = 0;
        for (Map.Entry<Long, Long> entry : idMapping.entrySet()) {
            long oldId = entry.getKey();
            long newId = entry.getValue();

            if (oldId == newId) continue; // No change needed

            ContentValues values = new ContentValues();
            values.put(AppConstants.Columns.DEVICE_ID, newId);

            int updated = db.update(tableName, values,
                    AppConstants.Columns.DEVICE_ID + " = ?",
                    new String[]{String.valueOf(oldId)});
            updatedCount += updated;
        }

        if (updatedCount > 0) {
            AppLogger.i(TAG, "Updated " + updatedCount + " foreign keys in " + tableName);
        }
    }

    /**
     * Normalize device string: trim and collapse multiple spaces
     */
    private String normalizeDeviceString(String s) {
        if (s == null) return "Unknown";
        return s.trim().replaceAll("\\s+", " ");
    }

    /**
     * Get count of records in a table
     */
    private int getCount(SQLiteDatabase db, String table) {
        Cursor cursor = null;
        try {
            cursor = db.rawQuery("SELECT COUNT(*) FROM " + table, null);
            if (cursor.moveToFirst()) {
                return cursor.getInt(0);
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error getting count from " + table, e);
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return 0;
    }

    /**
     * Migrate calculation_tracker from old last_processed_date to new last_processed_timestamp
     */
    private void migrateCalculationTracker(SQLiteDatabase db) {
        try {
            Cursor cursor = db.rawQuery("PRAGMA table_info(" + AppConstants.Tables.CALCULATION_TRACKER + ")", null);
            boolean hasDateColumn = false;
            boolean hasTimestampColumn = false;

            while (cursor.moveToNext()) {
                String columnName = cursor.getString(1);
                if ("last_processed_date".equals(columnName)) {
                    hasDateColumn = true;
                }
                if ("last_processed_timestamp".equals(columnName)) {
                    hasTimestampColumn = true;
                }
            }
            cursor.close();

            if (hasTimestampColumn) {
                AppLogger.d(TAG, "calculation_tracker already has timestamp column, skipping migration");
                return;
            }

            if (!hasDateColumn) {
                AppLogger.d(TAG, "calculation_tracker has neither date nor timestamp column, assuming new table");
                return;
            }

            AppLogger.i(TAG, "Migrating calculation_tracker from date to timestamp...");

            db.beginTransaction();
            try {
                db.execSQL("ALTER TABLE " + AppConstants.Tables.CALCULATION_TRACKER +
                        " ADD COLUMN last_processed_timestamp INTEGER DEFAULT 0");

                db.execSQL("UPDATE " + AppConstants.Tables.CALCULATION_TRACKER +
                        " SET last_processed_timestamp = CASE " +
                        "WHEN last_processed_date = 0 THEN 0 " +
                        "ELSE (CAST(last_processed_date AS INTEGER) * 24 * 3600 * 1000) + (24 * 3600 * 1000 - 1) " +
                        "END");

                int recordCount = getCount(db, AppConstants.Tables.CALCULATION_TRACKER);
                AppLogger.i(TAG, "Successfully migrated " + recordCount + " records");

                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error checking calculation_tracker structure", e);
        }
    }

    public void createIndexes(SQLiteDatabase db) {
        try {
            // Devices table indexes (updated for v2 schema)
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_device_manufacturer ON " +
                    AppConstants.Tables.DEVICES + " (" + AppConstants.Columns.MANUFACTURER + ")");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_device_model ON " +
                    AppConstants.Tables.DEVICES + " (" + AppConstants.Columns.MODEL + ")");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_device_manufacturer_model ON " +
                    AppConstants.Tables.DEVICES + " (" + AppConstants.Columns.MANUFACTURER + ", " + AppConstants.Columns.MODEL + ")");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_device_name ON " +
                    AppConstants.Tables.DEVICES + " (" + AppConstants.Columns.NAME + ")");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_device_package ON " +
                    AppConstants.Tables.DEVICES + " (" + AppConstants.Columns.PACKAGE_NAME + ")");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_device_type ON " +
                    AppConstants.Tables.DEVICES + " (" + AppConstants.Columns.TYPE + ")");

            // Heart rate samples table indexes
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_heartrates_timestamp_device ON " +
                    AppConstants.Tables.HEART_RATE_SAMPLES + " (" +
                    AppConstants.Columns.TIMESTAMP + ", " + AppConstants.Columns.DEVICE_ID + ")");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_heartrates_local_date ON " +
                    AppConstants.Tables.HEART_RATE_SAMPLES + " (LOCAL_DATE)");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_heartrates_minute_of_day ON " +
                    AppConstants.Tables.HEART_RATE_SAMPLES + " (MINUTE_OF_DAY)");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_heartrates_device_date ON " +
                    AppConstants.Tables.HEART_RATE_SAMPLES + " (" +
                    AppConstants.Columns.DEVICE_ID + ", LOCAL_DATE)");

            // HRV samples table indexes
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_hrv_timestamp_device ON " +
                    AppConstants.Tables.HRV_SAMPLES + " (" +
                    AppConstants.Columns.TIMESTAMP + ", " + AppConstants.Columns.DEVICE_ID + ")");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_hrv_local_date ON " +
                    AppConstants.Tables.HRV_SAMPLES + " (LOCAL_DATE)");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_hrv_minute_of_day ON " +
                    AppConstants.Tables.HRV_SAMPLES + " (MINUTE_OF_DAY)");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_hrv_device_date ON " +
                    AppConstants.Tables.HRV_SAMPLES + " (" +
                    AppConstants.Columns.DEVICE_ID + ", LOCAL_DATE)");

            // Daily HRV table indexes
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_daily_hrv_date ON " +
                    AppConstants.Tables.DAILY_HRV + " (LOCAL_DATE)");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_daily_hrv_device ON " +
                    AppConstants.Tables.DAILY_HRV + " (" + AppConstants.Columns.DEVICE_ID + ")");

            // Daily training metrics table indexes
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_training_metrics_date ON " +
                    AppConstants.Tables.DAILY_TRAINING_METRICS + " (LOCAL_DATE)");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_training_metrics_method ON " +
                    AppConstants.Tables.DAILY_TRAINING_METRICS + " (METHOD_ID)");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_training_metrics_device_method ON " +
                    AppConstants.Tables.DAILY_TRAINING_METRICS + " (" + AppConstants.Columns.DEVICE_ID + ", METHOD_ID)");

            // Daily RHR table indexes
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_daily_rhr_date ON " +
                    AppConstants.Tables.DAILY_RHR + " (LOCAL_DATE)");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_daily_rhr_device ON " +
                    AppConstants.Tables.DAILY_RHR + " (" + AppConstants.Columns.DEVICE_ID + ")");

            // Calculation tracker indexes
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_tracker_device ON " +
                    AppConstants.Tables.CALCULATION_TRACKER + " (device_id)");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_tracker_type ON " +
                    AppConstants.Tables.CALCULATION_TRACKER + " (calculation_type)");

            // App preferences indexes
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_preferences_key ON " +
                    AppConstants.Tables.APP_PREFERENCES + " (" +
                    AppConstants.SettingsColumns.SETTING_KEY + ")");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_preferences_category ON " +
                    AppConstants.Tables.APP_PREFERENCES + " (" +
                    AppConstants.SettingsColumns.CATEGORY + ")");

            AppLogger.d(TAG, "All indexes created successfully");
        } catch (Exception e) {
            AppLogger.e(TAG, "Error creating indexes", e);
        }
    }
}