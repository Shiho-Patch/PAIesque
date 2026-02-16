package org.ojrandom.paiesque.data.database;

import android.database.sqlite.SQLiteDatabase;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.logging.AppLogger;

public class DatabaseInitializer {
    private static final String TAG = "DatabaseInitializer";

    public void createTablesIfNotExist(SQLiteDatabase db) {
        try {
            // Device table - CLEAN, CORRECT schema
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

            // Heart rates table with composite primary key
            String createHeartRatesTable = "CREATE TABLE IF NOT EXISTS " + AppConstants.PaiesqueTables.HEART_RATES + " (" +
                    AppConstants.Columns.TIMESTAMP + " INTEGER NOT NULL, " +
                    AppConstants.Columns.DEVICE_ID + " INTEGER NOT NULL, " +
                    AppConstants.Columns.HEART_RATE + " INTEGER NOT NULL, " +
                    "LOCAL_DATE INTEGER NOT NULL, " +
                    "MINUTE_OF_DAY INTEGER NOT NULL, " +
                    "SYNCED_AT INTEGER DEFAULT (strftime('%s','now')), " +
                    "PRIMARY KEY (" + AppConstants.Columns.TIMESTAMP + ", " + AppConstants.Columns.DEVICE_ID + ")" +
                    ") WITHOUT ROWID";

            // PAI scores table (kept for backward compatibility)
            String createPaiScoresTable = "CREATE TABLE IF NOT EXISTS " + AppConstants.PaiesqueTables.PAI_SCORES + " (" +
                    "LOCAL_DATE INTEGER NOT NULL, " +
                    "DEVICE_ID INTEGER NOT NULL, " +
                    "PAI_SCORE REAL NOT NULL, " +
                    "HEART_RATE_COUNT INTEGER, " +
                    "CALCULATION_TIME INTEGER, " +
                    "PAI_ZONE_BELOW_THRESHOLD REAL DEFAULT 0, " +
                    "PAI_ZONE_50_59 REAL DEFAULT 0, " +
                    "PAI_ZONE_60_69 REAL DEFAULT 0, " +
                    "PAI_ZONE_70_79 REAL DEFAULT 0, " +
                    "PAI_ZONE_80_89 REAL DEFAULT 0, " +
                    "PAI_ZONE_90_PLUS REAL DEFAULT 0, " +
                    "TIME_ZONE_BELOW_THRESHOLD REAL DEFAULT 0, " +
                    "TIME_ZONE_50_59 REAL DEFAULT 0, " +
                    "TIME_ZONE_60_69 REAL DEFAULT 0, " +
                    "TIME_ZONE_70_79 REAL DEFAULT 0, " +
                    "TIME_ZONE_80_89 REAL DEFAULT 0, " +
                    "TIME_ZONE_90_PLUS REAL DEFAULT 0, " +
                    "LAST_UPDATED INTEGER DEFAULT (strftime('%s','now')), " +
                    "PRIMARY KEY (LOCAL_DATE, DEVICE_ID)" +
                    ")";

            // TRIMP SCORES table (COMPLETE with both time and score per zone)
            String createTrimpScoresTable = "CREATE TABLE IF NOT EXISTS " +
                    AppConstants.PaiesqueTables.TRIMP_SCORES + " (" +
                    "LOCAL_DATE INTEGER NOT NULL, " +
                    "DEVICE_ID INTEGER NOT NULL, " +
                    "METHOD_ID INTEGER NOT NULL, " +  // 1=Cheng, 2=Banister, 3=iTRIMP, 4=PAI
                    "TRIMP_SCORE REAL NOT NULL, " +   // Total TRIMP for the day
                    "TIME_LOW_SECONDS REAL DEFAULT 0, " +      // Seconds in low zone
                    "TIME_MODERATE_SECONDS REAL DEFAULT 0, " + // Seconds in moderate zone
                    "TIME_HIGH_SECONDS REAL DEFAULT 0, " +     // Seconds in high zone
                    "SCORE_LOW REAL DEFAULT 0, " +      // TRIMP accumulated in low zone
                    "SCORE_MODERATE REAL DEFAULT 0, " +  // TRIMP accumulated in moderate zone
                    "SCORE_HIGH REAL DEFAULT 0, " +      // TRIMP accumulated in high zone
                    "LAST_UPDATED INTEGER DEFAULT (strftime('%s','now')), " +
                    "PRIMARY KEY (LOCAL_DATE, DEVICE_ID, METHOD_ID)" +
                    ")";

            // RHR values table
            String createRhrTable = "CREATE TABLE IF NOT EXISTS " + AppConstants.PaiesqueTables.RHR_VALUES + " (" +
                    "LOCAL_DATE INTEGER NOT NULL, " +
                    "DEVICE_ID INTEGER NOT NULL, " +
                    "RHR_VALUE INTEGER NOT NULL, " +
                    "STRATEGY_USED TEXT, " +
                    "SAMPLE_SIZE INTEGER DEFAULT 0, " +
                    "CALCULATED_AT INTEGER DEFAULT (strftime('%s','now')), " +
                    "LAST_UPDATED INTEGER DEFAULT (strftime('%s','now')), " +
                    "PRIMARY KEY (LOCAL_DATE, DEVICE_ID)" +
                    ")";

            // HRV values table (raw readings)
            String createHrvTable = "CREATE TABLE IF NOT EXISTS " + AppConstants.PaiesqueTables.HRV_VALUES + " (" +
                    AppConstants.Columns.TIMESTAMP + " INTEGER NOT NULL, " +
                    AppConstants.Columns.DEVICE_ID + " INTEGER NOT NULL, " +
                    AppConstants.Columns.HRV_VALUE + " INTEGER NOT NULL, " +
                    "LOCAL_DATE INTEGER NOT NULL, " +
                    "MINUTE_OF_DAY INTEGER NOT NULL, " +
                    "SYNCED_AT INTEGER DEFAULT (strftime('%s','now')), " +
                    "PRIMARY KEY (" + AppConstants.Columns.TIMESTAMP + ", " + AppConstants.Columns.DEVICE_ID + ")" +
                    ") WITHOUT ROWID";

            // DAILY HRV values table (calculated averages)
            String createDailyHrvTable = "CREATE TABLE IF NOT EXISTS " + AppConstants.PaiesqueTables.DAILY_HRV_VALUES + " (" +
                    "DEVICE_ID INTEGER NOT NULL, " +
                    "LOCAL_DATE INTEGER NOT NULL, " +
                    "HRV_AVG REAL NOT NULL, " +
                    "SAMPLE_SIZE INTEGER DEFAULT 0, " +
                    "CALCULATED_AT INTEGER DEFAULT (strftime('%s','now')), " +
                    "PRIMARY KEY (DEVICE_ID, LOCAL_DATE)" +
                    ")";

            // PAI timestamps table
            String createPaiTimestampsTable = "CREATE TABLE IF NOT EXISTS " + AppConstants.PaiesqueTables.PAI_TIMESTAMPS + " (" +
                    AppConstants.Columns.DEVICE_ID + " INTEGER PRIMARY KEY, " +
                    "LAST_PROCESSED_DATE INTEGER DEFAULT 0, " +
                    "LAST_UPDATED INTEGER DEFAULT (strftime('%s','now'))" +
                    ")";

            // RHR timestamps table
            String createRhrTimestampsTable = "CREATE TABLE IF NOT EXISTS " + AppConstants.PaiesqueTables.RHR_TIMESTAMPS + " (" +
                    AppConstants.Columns.DEVICE_ID + " INTEGER PRIMARY KEY, " +
                    "LAST_PROCESSED_DATE INTEGER DEFAULT 0, " +
                    "LAST_UPDATED INTEGER DEFAULT (strftime('%s','now'))" +
                    ")";

            // HRV timestamps table
            String createHrvTimestampsTable = "CREATE TABLE IF NOT EXISTS " + AppConstants.PaiesqueTables.HRV_TIMESTAMPS + " (" +
                    "DEVICE_ID INTEGER PRIMARY KEY, " +
                    "LAST_PROCESSED_DATE INTEGER DEFAULT 0, " +
                    "LAST_UPDATED INTEGER DEFAULT (strftime('%s','now'))" +
                    ")";

            // Rolling PAI history table
            String createRollingPaiHistoryTable = "CREATE TABLE IF NOT EXISTS " +
                    AppConstants.PaiesqueTables.ROLLING_PAI_HISTORY + " (" +
                    AppConstants.Columns.ID + " INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    AppConstants.Columns.DEVICE_ID + " INTEGER NOT NULL, " +
                    AppConstants.Columns.LOCAL_DATE + " INTEGER NOT NULL, " +
                    AppConstants.Columns.ROLLING_PAI_SCORE + " REAL NOT NULL, " +
                    "FOREIGN KEY(" + AppConstants.Columns.DEVICE_ID + ") REFERENCES " +
                    AppConstants.Database.TABLE_DEVICE + "(" + AppConstants.Columns.ID + "), " +
                    "UNIQUE(" + AppConstants.Columns.DEVICE_ID + ", " + AppConstants.Columns.LOCAL_DATE + ")" +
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
            db.execSQL(createPaiScoresTable);
            db.execSQL(createTrimpScoresTable);  // NEW with both time and score
            db.execSQL(createRhrTable);
            db.execSQL(createHrvTable);
            db.execSQL(createDailyHrvTable);
            db.execSQL(createPaiTimestampsTable);
            db.execSQL(createRhrTimestampsTable);
            db.execSQL(createHrvTimestampsTable);
            db.execSQL(createRollingPaiHistoryTable);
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
                    AppConstants.PaiesqueTables.DAILY_HRV_VALUES + " (DEVICE_ID)");

            // PAI scores table indexes
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_pai_scores_date ON " +
                    AppConstants.PaiesqueTables.PAI_SCORES + " (LOCAL_DATE)");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_pai_scores_score ON " +
                    AppConstants.PaiesqueTables.PAI_SCORES + " (PAI_SCORE)");

            // TRIMP scores table indexes (NEW)
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_trimp_scores_date ON " +
                    AppConstants.PaiesqueTables.TRIMP_SCORES + " (LOCAL_DATE)");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_trimp_scores_method ON " +
                    AppConstants.PaiesqueTables.TRIMP_SCORES + " (METHOD_ID)");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_trimp_scores_device_method ON " +
                    AppConstants.PaiesqueTables.TRIMP_SCORES + " (DEVICE_ID, METHOD_ID)");

            // RHR values table indexes
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_rhr_values_date ON " +
                    AppConstants.PaiesqueTables.RHR_VALUES + " (LOCAL_DATE)");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_rhr_values_device ON " +
                    AppConstants.PaiesqueTables.RHR_VALUES + " (DEVICE_ID)");

            // Timestamp tables indexes
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_pai_timestamps_device ON " +
                    AppConstants.PaiesqueTables.PAI_TIMESTAMPS + " (" + AppConstants.Columns.DEVICE_ID + ")");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_rhr_timestamps_device ON " +
                    AppConstants.PaiesqueTables.RHR_TIMESTAMPS + " (" + AppConstants.Columns.DEVICE_ID + ")");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_hrv_timestamps_device ON " +
                    AppConstants.PaiesqueTables.HRV_TIMESTAMPS + " (DEVICE_ID)");

            // Historical PAI indexes
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_rolling_pai_history_device_date " +
                    "ON " + AppConstants.PaiesqueTables.ROLLING_PAI_HISTORY + " (" +
                    AppConstants.Columns.DEVICE_ID + ", " +
                    AppConstants.Columns.LOCAL_DATE + ")");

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