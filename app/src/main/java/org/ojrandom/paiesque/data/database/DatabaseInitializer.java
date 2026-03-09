package org.ojrandom.paiesque.data.database;

import android.database.sqlite.SQLiteDatabase;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.logging.AppLogger;

public class DatabaseInitializer {
    private static final String TAG = "DatabaseInitializer";

    public void createTablesIfNotExist(SQLiteDatabase db) {
        try {
            // Device table
            String createDeviceTable = "CREATE TABLE IF NOT EXISTS " + AppConstants.Database.TABLE_DEVICE + " (" +
                    AppConstants.Columns.ID + " INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    AppConstants.Columns.NAME + " TEXT NOT NULL, " +
                    AppConstants.Columns.MANUFACTURER + " TEXT NOT NULL, " +
                    AppConstants.Columns.MODEL + " TEXT, " +
                    AppConstants.Columns.TYPE + " INTEGER DEFAULT 0, " +
                    AppConstants.Columns.PACKAGE_NAME + " TEXT NOT NULL, " +
                    AppConstants.Columns.IDENTIFIER + " TEXT NOT NULL UNIQUE, " +
                    "CREATED_AT INTEGER DEFAULT (strftime('%s','now')) " +
                    ")";

            // Heart rates table
            String createHeartRatesTable = "CREATE TABLE IF NOT EXISTS " + AppConstants.PaiesqueTables.HEART_RATES + " (" +
                    AppConstants.Columns.TIMESTAMP + " INTEGER NOT NULL, " +
                    AppConstants.Columns.DEVICE_ID + " INTEGER NOT NULL, " +
                    AppConstants.Columns.HEART_RATE + " INTEGER NOT NULL, " +
                    "LOCAL_DATE INTEGER NOT NULL, " +
                    "MINUTE_OF_DAY INTEGER NOT NULL, " +
                    "SYNCED_AT INTEGER DEFAULT (strftime('%s','now')), " +
                    "PRIMARY KEY (" + AppConstants.Columns.TIMESTAMP + ", " + AppConstants.Columns.DEVICE_ID + ")" +
                    ") WITHOUT ROWID";

            // TRIMP SCORES table - with all constants
            // TRIMP SCORES table - with all constants
            String createTrimpScoresTable = "CREATE TABLE IF NOT EXISTS " +
                    AppConstants.PaiesqueTables.TRIMP_SCORES + " (" +
                    "LOCAL_DATE INTEGER NOT NULL, " +
                    AppConstants.Columns.DEVICE_ID + " INTEGER NOT NULL, " +
                    "METHOD_ID INTEGER NOT NULL, " +
                    "TRIMP_SCORE REAL NOT NULL, " +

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

            String createRhrTable = "CREATE TABLE IF NOT EXISTS " + AppConstants.PaiesqueTables.RHR_VALUES + " (" +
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

            // HRV values table (raw data)
            String createHrvTable = "CREATE TABLE IF NOT EXISTS " + AppConstants.PaiesqueTables.HRV_VALUES + " (" +
                    AppConstants.Columns.TIMESTAMP + " INTEGER NOT NULL, " +
                    AppConstants.Columns.DEVICE_ID + " INTEGER NOT NULL, " +
                    AppConstants.Columns.HRV_VALUE + " INTEGER NOT NULL, " +
                    "LOCAL_DATE INTEGER NOT NULL, " +
                    "MINUTE_OF_DAY INTEGER NOT NULL, " +
                    "SYNCED_AT INTEGER DEFAULT (strftime('%s','now')), " +
                    "PRIMARY KEY (" + AppConstants.Columns.TIMESTAMP + ", " + AppConstants.Columns.DEVICE_ID + ")" +
                    ") WITHOUT ROWID";

            // DAILY HRV values table
            String createDailyHrvTable = "CREATE TABLE IF NOT EXISTS " + AppConstants.PaiesqueTables.DAILY_HRV_VALUES + " (" +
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

            // Unified timestamp table
            String createTimestampTable = "CREATE TABLE IF NOT EXISTS " +
                    AppConstants.TimestampTable.NAME + " (" +
                    AppConstants.TimestampTable.Columns.DEVICE_ID + " INTEGER NOT NULL, " +
                    AppConstants.TimestampTable.Columns.CALCULATION_TYPE + " TEXT NOT NULL, " +
                    AppConstants.TimestampTable.Columns.LAST_PROCESSED_DATE + " INTEGER DEFAULT 0, " +
                    AppConstants.TimestampTable.Columns.LAST_UPDATED + " INTEGER DEFAULT (strftime('%s','now')), " +
                    "PRIMARY KEY (" +
                    AppConstants.TimestampTable.Columns.DEVICE_ID + ", " +
                    AppConstants.TimestampTable.Columns.CALCULATION_TYPE +
                    ")" +
                    ")";

            // Settings table
            String createSettingsTable = "CREATE TABLE IF NOT EXISTS " +
                    AppConstants.SettingsTables.APP_SETTINGS + " (" +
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
            db.execSQL(createTrimpScoresTable);
            db.execSQL(createRhrTable);
            db.execSQL(createHrvTable);
            db.execSQL(createDailyHrvTable);
            db.execSQL(createTimestampTable);
            db.execSQL(createSettingsTable);

            AppLogger.d(TAG, "All tables created/verified successfully");
        } catch (Exception e) {
            AppLogger.e(TAG, "Error creating tables", e);
        }
    }

    public void createIndexes(SQLiteDatabase db) {
        try {
            // Device table indexes
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_device_identifier ON " +
                    AppConstants.Database.TABLE_DEVICE + " (" + AppConstants.Columns.IDENTIFIER + ")");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_device_name ON " +
                    AppConstants.Database.TABLE_DEVICE + " (" + AppConstants.Columns.NAME + ")");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_device_manufacturer ON " +
                    AppConstants.Database.TABLE_DEVICE + " (" + AppConstants.Columns.MANUFACTURER + ")");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_device_package ON " +
                    AppConstants.Database.TABLE_DEVICE + " (" + AppConstants.Columns.PACKAGE_NAME + ")");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_device_type ON " +
                    AppConstants.Database.TABLE_DEVICE + " (" + AppConstants.Columns.TYPE + ")");

            // Heart rates table indexes
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_heartrates_timestamp_device ON " +
                    AppConstants.PaiesqueTables.HEART_RATES + " (" +
                    AppConstants.Columns.TIMESTAMP + ", " + AppConstants.Columns.DEVICE_ID + ")");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_heartrates_local_date ON " +
                    AppConstants.PaiesqueTables.HEART_RATES + " (LOCAL_DATE)");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_heartrates_minute_of_day ON " +
                    AppConstants.PaiesqueTables.HEART_RATES + " (MINUTE_OF_DAY)");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_heartrates_device_date ON " +
                    AppConstants.PaiesqueTables.HEART_RATES + " (" +
                    AppConstants.Columns.DEVICE_ID + ", LOCAL_DATE)");

            // HRV raw values table indexes
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_hrv_timestamp_device ON " +
                    AppConstants.PaiesqueTables.HRV_VALUES + " (" +
                    AppConstants.Columns.TIMESTAMP + ", " + AppConstants.Columns.DEVICE_ID + ")");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_hrv_local_date ON " +
                    AppConstants.PaiesqueTables.HRV_VALUES + " (LOCAL_DATE)");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_hrv_minute_of_day ON " +
                    AppConstants.PaiesqueTables.HRV_VALUES + " (MINUTE_OF_DAY)");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_hrv_device_date ON " +
                    AppConstants.PaiesqueTables.HRV_VALUES + " (" +
                    AppConstants.Columns.DEVICE_ID + ", LOCAL_DATE)");

            // Daily HRV values table indexes
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_daily_hrv_date ON " +
                    AppConstants.PaiesqueTables.DAILY_HRV_VALUES + " (LOCAL_DATE)");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_daily_hrv_device ON " +
                    AppConstants.PaiesqueTables.DAILY_HRV_VALUES + " (" + AppConstants.Columns.DEVICE_ID + ")");

            // TRIMP scores table indexes
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_trimp_scores_date ON " +
                    AppConstants.PaiesqueTables.TRIMP_SCORES + " (LOCAL_DATE)");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_trimp_scores_method ON " +
                    AppConstants.PaiesqueTables.TRIMP_SCORES + " (METHOD_ID)");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_trimp_scores_device_method ON " +
                    AppConstants.PaiesqueTables.TRIMP_SCORES + " (" + AppConstants.Columns.DEVICE_ID + ", METHOD_ID)");

            // RHR values table indexes
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_rhr_values_date ON " +
                    AppConstants.PaiesqueTables.RHR_VALUES + " (LOCAL_DATE)");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_rhr_values_device ON " +
                    AppConstants.PaiesqueTables.RHR_VALUES + " (" + AppConstants.Columns.DEVICE_ID + ")");

            // Timestamp table indexes
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_timestamp_device ON " +
                    AppConstants.TimestampTable.NAME + " (" + AppConstants.TimestampTable.Columns.DEVICE_ID + ")");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_timestamp_type ON " +
                    AppConstants.TimestampTable.NAME + " (" + AppConstants.TimestampTable.Columns.CALCULATION_TYPE + ")");

            // Settings table indexes
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_settings_key ON " +
                    AppConstants.SettingsTables.APP_SETTINGS + " (" +
                    AppConstants.SettingsColumns.SETTING_KEY + ")");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_settings_category ON " +
                    AppConstants.SettingsTables.APP_SETTINGS + " (" +
                    AppConstants.SettingsColumns.CATEGORY + ")");

            AppLogger.d(TAG, "All indexes created successfully");
        } catch (Exception e) {
            AppLogger.e(TAG, "Error creating indexes", e);
        }
    }
}