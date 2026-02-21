package org.ojrandom.paiesque.data;

public class AppConstants {
    // Database constants - SIMPLIFIED: Only paiesque.db
    public static final String KEY_PAIESQUE_DB_NAME = "paiesque.db";

    // Preference keys
    public static final String PREFS_NAME = "paiesque_prefs";
    public static final String KEY_DB_PATH = "db_path";
    public static final String KEY_DEVICE = "device";

    public static class Database {
        // Only essential tables remain
        public static final String TABLE_DEVICE = "DEVICE";
    }

    // Database column names
    public static class Columns {
        // Common columns
        public static final String TIMESTAMP = "TIMESTAMP";
        public static final String HEART_RATE = "HEART_RATE";
        public static final String HRV_VALUE = "HRV_VALUE";
        public static final String DEVICE_ID = "DEVICE_ID";
        public static final String NAME = "NAME";
        public static final String MANUFACTURER = "MANUFACTURER";
        public static final String MODEL = "MODEL";
        public static final String TYPE = "TYPE";
        public static final String PACKAGE_NAME = "PACKAGE_NAME";
        public static final String ID = "_id";
        public static final String IDENTIFIER = "IDENTIFIER";

        public static final String LOCAL_DATE = "calculation_date";
        public static final String ROLLING_PAI_SCORE = "rolling_pai_score";
    }

    // Settings preference keys
    public static class Settings {
        public static final String KEY_DEVICE_SELECTION = "device_selection";
        public static final String KEY_RHR = "resting_heart_rate";
        public static final String KEY_MAX_HR = "max_heart_rate";
        public static final String KEY_SETTINGS_CHANGED = "settings_changed";

        // NEW: First-run complete flag
        public static final String KEY_FIRST_RUN_COMPLETE = "first_run_complete";
    }

    // Sleep settings preference keys
    public static class SleepSettings {
        public static final String KEY_SLEEP_START = "sleep_start_time";
        public static final String KEY_SLEEP_END = "sleep_end_time";
        public static final String KEY_SLEEP_SETTINGS_CHANGED = "sleep_settings_changed";
    }

    // Paiesque database tables
    public static class PaiesqueTables {
        public static final String HEART_RATES = "HEART_RATES";
        public static final String PAI_SCORES = "PAI_SCORES";
        public static final String TRIMP_SCORES = "TRIMP_SCORES";
        public static final String TRAINING_METRICS = "TRAINING_METRICS";
        public static final String PAI_TIMESTAMPS = "PAI_TIMESTAMPS";
        public static final String RHR_VALUES = "RHR_VALUES";
        public static final String RHR_TIMESTAMPS = "RHR_TIMESTAMPS";
        public static final String ROLLING_PAI_HISTORY = "rolling_pai_history";
        public static final String HRV_VALUES = "HRV_VALUES";
        public static final String DAILY_HRV_VALUES = "DAILY_HRV_VALUES";
        public static final String HRV_TIMESTAMPS = "HRV_TIMESTAMPS";
    }

    // Method IDs for TRIMP calculations
    public static class TrimpMethods {
        public static final int CHENG = 1;
        public static final int BANISTER = 2;
        public static final int ITRIMP = 3;
        public static final int PAI = 4;
    }

    // Metric IDs for TRAINING_METRICS table
    public static class TrainingMetrics {
        public static final int ACWR_EWMA = 1;
        public static final int POLARIZED = 2;
        public static final int ROLLING_7DAY_SUM = 3;
    }

    // Backup constants
    public static class Backup {
        public static final int BATCH_SIZE = 5000;
        public static final int BUFFER_SIZE = 65536; // 64KB for fast I/O
    }

    // Settings constants
    public static class SettingsTables {
        public static final String APP_SETTINGS = "app_settings";
    }

    public static class SettingsColumns {
        public static final String ID = "id";
        public static final String SETTING_KEY = "setting_key";
        public static final String SETTING_VALUE = "setting_value";
        public static final String SETTING_TYPE = "setting_type";
        public static final String CATEGORY = "category";
        public static final String LAST_MODIFIED = "last_modified";
    }

    public static class SettingsCategories {
        public static final String SLEEP = "sleep";
        public static final String PAI = "pai";
        public static final String GENERAL = "general";
    }

    public static class SettingTypes {
        public static final String INT = "int";
        public static final String STRING = "string";
        public static final String BOOLEAN = "boolean";
    }

    // Zone constants (kept for backward compatibility)
    public static final String ZONE_50_59 = "zone_50_59";
    public static final String ZONE_60_69 = "zone_60_69";
    public static final String ZONE_70_79 = "zone_70_79";
    public static final String ZONE_80_89 = "zone_80_89";
    public static final String ZONE_90_PLUS = "zone_90_plus";

    public static class ChartPreferences {
        public static final String KEY_TRIMP_METHOD = "chart_trimp_method";
        public static final String KEY_DATE_RANGE_START = "chart_date_range_start";
        public static final String KEY_DATE_RANGE_END = "chart_date_range_end";
        public static final String KEY_CHART_ZOOM_FACTOR = "chart_zoom_factor";

        // Layer toggle preference keys (NEW)
        public static final String KEY_LAYER_TRIMP = "layer_trimp";
        public static final String KEY_LAYER_ACWR_POL = "layer_acwr_pol";
        public static final String KEY_LAYER_7DAY = "layer_7day";
        public static final String KEY_LAYER_RHR = "layer_rhr";
        public static final String KEY_LAYER_HRV = "layer_hrv";

        // Default states (NEW)
        public static final boolean DEFAULT_LAYER_TRIMP = true;
        public static final boolean DEFAULT_LAYER_ACWR_POL = false;
        public static final boolean DEFAULT_LAYER_7DAY = false;
        public static final boolean DEFAULT_LAYER_RHR = false;
        public static final boolean DEFAULT_LAYER_HRV = false;

        public static final int DEFAULT_TRIMP_METHOD = TrimpMethods.CHENG;
        public static final float DEFAULT_ZOOM_FACTOR = 1.0f;
        public static final float MIN_ZOOM_FACTOR = 0.6f;
        public static final float MAX_ZOOM_FACTOR = 1.8f;
        public static final float ZOOM_STEP = 0.2f;
        public static final String KEY_SHOW_PAI_TIME_LINE = "show_pai_time_line";
        public static final boolean DEFAULT_SHOW_PAI_TIME_LINE = true; // Default to on
    }
}