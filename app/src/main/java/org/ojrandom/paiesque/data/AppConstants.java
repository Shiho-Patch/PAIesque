package org.ojrandom.paiesque.data;

import java.util.HashMap;
import java.util.Map;

public class AppConstants {
    // Database constants
    public static final String KEY_DB_NAME = "gadgetbridge.db";
    public static final String KEY_PAIESQUE_DB_NAME = "paiesque.db";

    // File prefix constants
    public static final String KEY_PREFIX_CSV_RAW = "hr_";
    public static final String KEY_PREFIX_CSV_PAI = "pai_seconds_";
    public static final String KEY_PREFIX_CSV_ROLLING_PAI = "pai_days_";
    public static final String KEY_PREFIX_CSV_RHR = "rhr_";

    // Preference keys
    public static final String PREFS_NAME = "paiesque_prefs";
    public static final String PREFS_DB_NAME = "db_prefs";
    public static final String KEY_DB_PATH = "db_path";
    public static final String KEY_DEVICE = "device";

    public static class Database {
        public static final String TABLE_DEVICE = "DEVICE";
        public static final String TABLE_HUAMI_EXTENDED_ACTIVITY_SAMPLE = "HUAMI_EXTENDED_ACTIVITY_SAMPLE";
        public static final String TABLE_HUAWEI_WORKOUT_DATA_SAMPLE = "HUAWEI_WORKOUT_DATA_SAMPLE";
        public static final String TABLE_HUAWEI_ACTIVITY_SAMPLE = "HUAWEI_ACTIVITY_SAMPLE";
    }

    // Database column names
    public static class Columns {
        // Common columns
        public static final String TIMESTAMP = "TIMESTAMP";
        public static final String HEART_RATE = "HEART_RATE";
        public static final String DEVICE_ID = "DEVICE_ID";
        public static final String NAME = "NAME";
        public static final String MANUFACTURER = "MANUFACTURER";
        public static final String ID = "_id";
        public static final String TYPE_NAME = "TYPE_NAME";
        public static final String IDENTIFIER = "IDENTIFIER";

        public static final String LOCAL_DATE = "calculation_date";
        public static final String ROLLING_PAI_SCORE = "rolling_pai_score";
    }

    // Settings preference keys
    public static class Settings {
        public static final String PREFS_PAI = "pai_prefs";
        public static final String KEY_RHR = "resting_heart_rate";
        public static final String KEY_MAX_HR = "max_heart_rate";
        public static final String KEY_RHR_CALCULATED = "rhr_calculated_";
        public static final String KEY_SETTINGS_CHANGED = "settings_changed";
    }

    // Sleep settings preference keys
    public static class SleepSettings {
        public static final String PREFS_SLEEP = "sleep_prefs";
        public static final String KEY_SLEEP_START = "sleep_start_time";
        public static final String KEY_SLEEP_END = "sleep_end_time";
        public static final String KEY_SLEEP_SETTINGS_CHANGED = "sleep_settings_changed";
    }

    public static class Manufacturers {
        public static final String HUAWEI = "Huawei";
        public static final String AMAZFIT = "Amazfit";

        // Map manufacturers to their heart rate tables
        public static Map<String, String[]> getHeartRateTables() {
            Map<String, String[]> tables = new HashMap<>();
            tables.put(HUAWEI, new String[]{
                    Database.TABLE_HUAWEI_ACTIVITY_SAMPLE,
                    Database.TABLE_HUAWEI_WORKOUT_DATA_SAMPLE
            });
            tables.put(AMAZFIT, new String[]{
                    Database.TABLE_HUAMI_EXTENDED_ACTIVITY_SAMPLE
            });
            // Add more manufacturers as needed
            return tables;
        }
    }

    public static class PaiesqueTables {
        public static final String HEART_RATES = "HEART_RATES";
        public static final String PAI_SCORES = "PAI_SCORES";
        public static final String PAI_TIMESTAMPS = "PAI_TIMESTAMPS";
        public static final String RHR_VALUES = "RHR_VALUES";
        public static final String RHR_TIMESTAMPS = "RHR_TIMESTAMPS";
        public static final String ROLLING_PAI_HISTORY = "rolling_pai_history";
    }

    // Backup constants
    public static class Backup {
        public static final int BATCH_SIZE = 5000;
        public static final int BUFFER_SIZE = 65536; // 64KB for fast I/O
    }


    // Zone constants
    public static final String ZONE_50_59 = "zone_50_59";
    public static final String ZONE_60_69 = "zone_60_69";
    public static final String ZONE_70_79 = "zone_70_79";
    public static final String ZONE_80_89 = "zone_80_89";
    public static final String ZONE_90_PLUS = "zone_90_plus";
}