package org.ojrandom.paiesque.data;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.ojrandom.paiesque.logging.AppLogger;

public class DatabaseInitializer {
    private static final String TAG = "DatabaseInitializer";

    public void createTablesIfNotExist(SQLiteDatabase db) {
        try {
            // Devices table
            String createDeviceTable = "CREATE TABLE IF NOT EXISTS " + AppConstants.Tables.DEVICES + " (" +
                    AppConstants.Columns.ID + " INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    AppConstants.Columns.NAME + " TEXT NOT NULL, " +
                    AppConstants.Columns.MANUFACTURER + " TEXT NOT NULL, " +
                    AppConstants.Columns.MODEL + " TEXT, " +
                    AppConstants.Columns.TYPE + " INTEGER DEFAULT 0, " +
                    AppConstants.Columns.PACKAGE_NAME + " TEXT NOT NULL, " +
                    AppConstants.Columns.IDENTIFIER + " TEXT NOT NULL UNIQUE, " +
                    "CREATED_AT INTEGER DEFAULT (strftime('%s','now')) " +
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

            // Daily training metrics table (was TRIMP_SCORES)
            String createTrainingMetricsTable = "CREATE TABLE IF NOT EXISTS " +
                    AppConstants.Tables.DAILY_TRAINING_METRICS + " (" +
                    "LOCAL_DATE INTEGER NOT NULL, " +
                    AppConstants.Columns.DEVICE_ID + " INTEGER NOT NULL, " +
                    "METHOD_ID INTEGER NOT NULL, " +
                    "TRIMP_SCORE REAL, " +

                    // Daily time in zones (seconds)
                    "TIME_LOW_SECONDS REAL DEFAULT 0, " +
                    "TIME_MODERATE_SECONDS REAL DEFAULT 0, " +
                    "TIME_HIGH_SECONDS REAL DEFAULT 0, " +

                    // Daily score in zones
                    "SCORE_LOW REAL DEFAULT 0, " +
                    "SCORE_MODERATE REAL DEFAULT 0, " +
                    "SCORE_HIGH REAL DEFAULT 0, " +

                    // Zone percentages - DAILY
                    AppConstants.Columns.ZONE_LOW_PERCENT + " REAL, " +
                    AppConstants.Columns.ZONE_MODERATE_PERCENT + " REAL, " +
                    AppConstants.Columns.ZONE_HIGH_PERCENT + " REAL, " +

                    // Rolling zone percentages (actual percentages)
                    AppConstants.Columns.ROLLING_ZONE_LOW_PERCENT + " REAL, " +
                    AppConstants.Columns.ROLLING_ZONE_MODERATE_PERCENT + " REAL, " +
                    AppConstants.Columns.ROLLING_ZONE_HIGH_PERCENT + " REAL, " +

                    // Rolling zone target achievements (7-day avg)
                    AppConstants.Columns.ROLLING_ZONE_ACHIEVEMENT_LOW + " REAL, " +
                    AppConstants.Columns.ROLLING_ZONE_ACHIEVEMENT_MODERATE + " REAL, " +
                    AppConstants.Columns.ROLLING_ZONE_ACHIEVEMENT_HIGH + " REAL, " +

                    // Daily zone target achievements
                    AppConstants.Columns.DAILY_ZONE_ACHIEVEMENT_LOW + " REAL, " +
                    AppConstants.Columns.DAILY_ZONE_ACHIEVEMENT_MODERATE + " REAL, " +
                    AppConstants.Columns.DAILY_ZONE_ACHIEVEMENT_HIGH + " REAL, " +

                    // Rolling score columns - PAI specific (7-day EWMA)
                    AppConstants.Columns.ROLLING_SCORE_LOW_PAI + " REAL, " +
                    AppConstants.Columns.ROLLING_SCORE_MODERATE_PAI + " REAL, " +
                    AppConstants.Columns.ROLLING_SCORE_HIGH_PAI + " REAL, " +

                    // Rolling score columns - EWMA (for other methods, configurable window)
                    AppConstants.Columns.ROLLING_SCORE_LOW_EWMA + " REAL, " +
                    AppConstants.Columns.ROLLING_SCORE_MODERATE_EWMA + " REAL, " +
                    AppConstants.Columns.ROLLING_SCORE_HIGH_EWMA + " REAL, " +

                    // Legacy rolling score columns (simple sum) - kept for CSV export compatibility
                    AppConstants.Columns.ROLLING_SCORE_LOW + " REAL, " +
                    AppConstants.Columns.ROLLING_SCORE_MODERATE + " REAL, " +
                    AppConstants.Columns.ROLLING_SCORE_HIGH + " REAL, " +

                    // Rolling time sums (always simple sum)
                    AppConstants.Columns.ROLLING_TIME_LOW_SECONDS + " REAL, " +
                    AppConstants.Columns.ROLLING_TIME_MODERATE_SECONDS + " REAL, " +
                    AppConstants.Columns.ROLLING_TIME_HIGH_SECONDS + " REAL, " +

                    // Polarized score
                    AppConstants.Columns.POLARIZED_SCORE + " REAL, " +

                    // Rolling polarized score
                    AppConstants.Columns.ROLLING_POLARIZED_SCORE + " REAL, " +

                    // TRIMP EWMA values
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

            // Calculation tracker table (was calculation_timestamps)
            String createTrackerTable = "CREATE TABLE IF NOT EXISTS " +
                    AppConstants.Tables.CALCULATION_TRACKER + " (" +
                    "device_id INTEGER NOT NULL, " +
                    "calculation_type TEXT NOT NULL, " +
                    "last_processed_timestamp INTEGER DEFAULT 0, " +
                    "last_updated INTEGER DEFAULT (strftime('%s','now')), " +
                    "PRIMARY KEY (device_id, calculation_type)" +
                    ")";

            // App preferences table (was app_settings)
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
     * Migrate calculation_tracker from old last_processed_date to new last_processed_timestamp
     * This handles existing databases from previous versions
     */
    private void migrateCalculationTracker(SQLiteDatabase db) {
        try {
            // Check current table structure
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

            // If already has timestamp column, nothing to migrate
            if (hasTimestampColumn) {
                AppLogger.d(TAG, "calculation_tracker already has timestamp column, skipping migration");
                return;
            }

            // If no date column and no timestamp column, table is empty or new
            if (!hasDateColumn) {
                AppLogger.d(TAG, "calculation_tracker has neither date nor timestamp column, assuming new table");
                return;
            }

            // Migration needed
            AppLogger.i(TAG, "Migrating calculation_tracker from date to timestamp...");

            // Begin transaction for migration
            db.beginTransaction();

            try {
                // 1. Add new timestamp column
                db.execSQL("ALTER TABLE " + AppConstants.Tables.CALCULATION_TRACKER +
                        " ADD COLUMN last_processed_timestamp INTEGER DEFAULT 0");

                // 2. Convert existing date values to timestamps
                // Convert YYYYMMDD to end-of-day timestamp in milliseconds
                // For date=0, keep as 0 (means never processed)
                db.execSQL("UPDATE " + AppConstants.Tables.CALCULATION_TRACKER +
                        " SET last_processed_timestamp = CASE " +
                        "WHEN last_processed_date = 0 THEN 0 " +
                        "ELSE (CAST(last_processed_date AS INTEGER) * 24 * 3600 * 1000) + (24 * 3600 * 1000 - 1) " +
                        "END");

                int recordCount = getCount(db, AppConstants.Tables.CALCULATION_TRACKER);
                AppLogger.i(TAG, "Successfully migrated " + recordCount + " records");

                db.setTransactionSuccessful();

            } catch (Exception e) {
                AppLogger.e(TAG, "Error during migration", e);
            } finally {
                db.endTransaction();
            }

        } catch (Exception e) {
            AppLogger.e(TAG, "Error checking calculation_tracker structure", e);
        }
    }

    private int getCount(SQLiteDatabase db, String table) {
        try (Cursor cursor = db.rawQuery("SELECT COUNT(*) FROM " + table, null)) {
            if (cursor.moveToFirst()) {
                return cursor.getInt(0);
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error getting count from " + table, e);
        }
        return 0;
    }

    public void createIndexes(SQLiteDatabase db) {
        try {
            // Devices table indexes
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_device_identifier ON " +
                    AppConstants.Tables.DEVICES + " (" + AppConstants.Columns.IDENTIFIER + ")");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_device_name ON " +
                    AppConstants.Tables.DEVICES + " (" + AppConstants.Columns.NAME + ")");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_device_manufacturer ON " +
                    AppConstants.Tables.DEVICES + " (" + AppConstants.Columns.MANUFACTURER + ")");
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