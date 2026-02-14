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
                    AppConstants.Columns.NAME + " TEXT NOT NULL, " +              // device.model or "Unknown"
                    AppConstants.Columns.MANUFACTURER + " TEXT NOT NULL, " +     // Real manufacturer
                    AppConstants.Columns.MODEL + " TEXT, " +                     // Raw model string
                    AppConstants.Columns.TYPE + " INTEGER DEFAULT 0, " +         // Device type constant
                    AppConstants.Columns.PACKAGE_NAME + " TEXT NOT NULL, " +     // Source app package (for reference)
                    AppConstants.Columns.IDENTIFIER + " TEXT NOT NULL UNIQUE, " + // manufacturer|model|type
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

            // PAI scores table
            String createPaiScoresTable = "CREATE TABLE IF NOT EXISTS " + AppConstants.PaiesqueTables.PAI_SCORES + " (" +
                    "LOCAL_DATE INTEGER NOT NULL, " +           // YYYYMMDD format
                    "DEVICE_ID INTEGER NOT NULL, " +            // -1 for "all devices", otherwise specific device ID
                    "PAI_SCORE REAL NOT NULL, " +               // Daily PAI points
                    "HEART_RATE_COUNT INTEGER, " +              // Number of HR readings used
                    "CALCULATION_TIME INTEGER, " +              // Time of last calculation
                    // Zone columns
                    "PAI_ZONE_BELOW_THRESHOLD REAL DEFAULT 0, " +
                    "PAI_ZONE_50_59 REAL DEFAULT 0, " +
                    "PAI_ZONE_60_69 REAL DEFAULT 0, " +
                    "PAI_ZONE_70_79 REAL DEFAULT 0, " +
                    "PAI_ZONE_80_89 REAL DEFAULT 0, " +
                    "PAI_ZONE_90_PLUS REAL DEFAULT 0, " +
                    "TIME_ZONE_BELOW_THRESHOLD REAL DEFAULT 0, " + // Time in seconds
                    "TIME_ZONE_50_59 REAL DEFAULT 0, " +
                    "TIME_ZONE_60_69 REAL DEFAULT 0, " +
                    "TIME_ZONE_70_79 REAL DEFAULT 0, " +
                    "TIME_ZONE_80_89 REAL DEFAULT 0, " +
                    "TIME_ZONE_90_PLUS REAL DEFAULT 0, " +
                    "LAST_UPDATED INTEGER DEFAULT (strftime('%s','now')), " +
                    "PRIMARY KEY (LOCAL_DATE, DEVICE_ID)" +     // Composite primary key
                    ")";

            // SIMPLIFIED RHR values table
            String createRhrTable = "CREATE TABLE IF NOT EXISTS " + AppConstants.PaiesqueTables.RHR_VALUES + " (" +
                    "LOCAL_DATE INTEGER NOT NULL, " +           // YYYYMMDD format
                    "DEVICE_ID INTEGER NOT NULL, " +            // -1 for "all devices", otherwise specific device ID
                    "RHR_VALUE INTEGER NOT NULL, " +            // Resting heart rate in BPM
                    "STRATEGY_USED TEXT, " +                    // Strategy used: "SleepAnalysis", "FallbackAnalysis"
                    "SAMPLE_SIZE INTEGER DEFAULT 0, " +         // Number of samples used in calculation
                    "CALCULATED_AT INTEGER DEFAULT (strftime('%s','now')), " +
                    "LAST_UPDATED INTEGER DEFAULT (strftime('%s','now')), " +
                    "PRIMARY KEY (LOCAL_DATE, DEVICE_ID)" +     // Composite primary key
                    ")";

            // HRV values table - ADDED (matches HEART_RATES pattern)
            String createHrvTable = "CREATE TABLE IF NOT EXISTS " + AppConstants.PaiesqueTables.HRV_VALUES + " (" +
                    AppConstants.Columns.TIMESTAMP + " INTEGER NOT NULL, " +
                    AppConstants.Columns.DEVICE_ID + " INTEGER NOT NULL, " +
                    AppConstants.Columns.HRV_VALUE + " INTEGER NOT NULL, " +  // RMSSD in milliseconds
                    "LOCAL_DATE INTEGER NOT NULL, " +
                    "MINUTE_OF_DAY INTEGER NOT NULL, " +
                    "SYNCED_AT INTEGER DEFAULT (strftime('%s','now')), " +
                    "PRIMARY KEY (" + AppConstants.Columns.TIMESTAMP + ", " + AppConstants.Columns.DEVICE_ID + ")" +
                    ") WITHOUT ROWID";

            String createPaiTimestampsTable = "CREATE TABLE IF NOT EXISTS " + AppConstants.PaiesqueTables.PAI_TIMESTAMPS + " (" +
                    AppConstants.Columns.DEVICE_ID + " INTEGER PRIMARY KEY, " +
                    "LAST_PROCESSED_DATE INTEGER DEFAULT 0, " +
                    "LAST_UPDATED INTEGER DEFAULT (strftime('%s','now'))" +
                    ")";

            String createRhrTimestampsTable = "CREATE TABLE IF NOT EXISTS " + AppConstants.PaiesqueTables.RHR_TIMESTAMPS + " (" +
                    AppConstants.Columns.DEVICE_ID + " INTEGER PRIMARY KEY, " +
                    "LAST_PROCESSED_DATE INTEGER DEFAULT 0, " +
                    "LAST_UPDATED INTEGER DEFAULT (strftime('%s','now'))" +
                    ")";

            String createRollingPaiHistoryTable = "CREATE TABLE IF NOT EXISTS " +
                    AppConstants.PaiesqueTables.ROLLING_PAI_HISTORY + " (" +
                    AppConstants.Columns.ID + " INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    AppConstants.Columns.DEVICE_ID + " INTEGER NOT NULL, " +
                    AppConstants.Columns.LOCAL_DATE + " INTEGER NOT NULL, " + // YYYYMMDD format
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

            db.execSQL(createDeviceTable);
            db.execSQL(createHeartRatesTable);
            db.execSQL(createPaiScoresTable);
            db.execSQL(createRhrTable);
            db.execSQL(createHrvTable);  // ADDED
            db.execSQL(createPaiTimestampsTable);
            db.execSQL(createRhrTimestampsTable);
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
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_heartrates_timestamp_hr ON " +
                    AppConstants.PaiesqueTables.HEART_RATES + " (" +
                    AppConstants.Columns.TIMESTAMP + ", " + AppConstants.Columns.HEART_RATE + ")");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_heartrates_date_hr ON " +
                    AppConstants.PaiesqueTables.HEART_RATES + " (LOCAL_DATE, " + AppConstants.Columns.HEART_RATE + ")");

            // HRV values table indexes - ADDED (matches heart rate pattern)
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
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_hrv_timestamp_value ON " +
                    AppConstants.PaiesqueTables.HRV_VALUES + " (" +
                    AppConstants.Columns.TIMESTAMP + ", " + AppConstants.Columns.HRV_VALUE + ")");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_hrv_date_value ON " +
                    AppConstants.PaiesqueTables.HRV_VALUES + " (LOCAL_DATE, " + AppConstants.Columns.HRV_VALUE + ")");

            // PAI scores table indexes
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_pai_scores_date ON " +
                    AppConstants.PaiesqueTables.PAI_SCORES + " (LOCAL_DATE)");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_pai_scores_score ON " +
                    AppConstants.PaiesqueTables.PAI_SCORES + " (PAI_SCORE)");

            // RHR values table indexes
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_rhr_values_date ON " +
                    AppConstants.PaiesqueTables.RHR_VALUES + " (LOCAL_DATE)");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_rhr_values_device ON " +
                    AppConstants.PaiesqueTables.RHR_VALUES + " (DEVICE_ID)");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_rhr_values_value ON " +
                    AppConstants.PaiesqueTables.RHR_VALUES + " (RHR_VALUE)");

            // Timestamp tables indexes
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_pai_timestamps_device ON " +
                    AppConstants.PaiesqueTables.PAI_TIMESTAMPS + " (" + AppConstants.Columns.DEVICE_ID + ")");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_rhr_timestamps_device ON " +
                    AppConstants.PaiesqueTables.RHR_TIMESTAMPS + " (" + AppConstants.Columns.DEVICE_ID + ")");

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

    // No migration methods needed - clean slate
}