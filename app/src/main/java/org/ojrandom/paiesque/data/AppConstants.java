package org.ojrandom.paiesque.data;

public class AppConstants {
    // Database constants
    public static final String KEY_PAIESQUE_DB_NAME = "paiesque.db";

    // Preference keys
    public static final String PREFS_NAME = "paiesque_prefs";
    public static final String KEY_DB_PATH = "db_path";
    public static final String KEY_DEVICE = "device";

    /** Maximum recording interval in seconds – used for gap detection in charts. */
    public static final int MAX_RECORDING_INTERVAL_SEC = 60;

    public static class Database {
        public static final String TABLE_DEVICE = "devices";
        public static final int SCHEMA_VERSION = 2;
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

        // RHR/HRV trend columns
        public static final String RHR_7D_EWMA = "RHR_7D_EWMA";
        public static final String RHR_30D_EWMA = "RHR_30D_EWMA";
        public static final String RHR_ACWR = "RHR_ACWR";

        public static final String HRV_7D_EWMA = "HRV_7D_EWMA";
        public static final String HRV_30D_EWMA = "HRV_30D_EWMA";
        public static final String HRV_ACWR = "HRV_ACWR";

        // TRIMP EWMA columns
        public static final String TRIMP_EWMA_7D = "TRIMP_EWMA_7D";
        public static final String TRIMP_EWMA_30D = "TRIMP_EWMA_30D";
        public static final String TRIMP_ACWR = "TRIMP_ACWR";

        // Zone percentage columns - DAILY
        public static final String ZONE_LOW_PERCENT = "ZONE_LOW_PERCENT";
        public static final String ZONE_MODERATE_PERCENT = "ZONE_MODERATE_PERCENT";
        public static final String ZONE_HIGH_PERCENT = "ZONE_HIGH_PERCENT";

        // Zone percentage columns - ROLLING (7-day averages)
        public static final String ROLLING_ZONE_LOW_PERCENT = "ROLLING_ZONE_LOW_PERCENT";
        public static final String ROLLING_ZONE_MODERATE_PERCENT = "ROLLING_ZONE_MODERATE_PERCENT";
        public static final String ROLLING_ZONE_HIGH_PERCENT = "ROLLING_ZONE_HIGH_PERCENT";

        // Rolling score columns - PAI specific (7-day EWMA)
        public static final String ROLLING_SCORE_LOW_PAI = "ROLLING_SCORE_LOW_PAI";
        public static final String ROLLING_SCORE_MODERATE_PAI = "ROLLING_SCORE_MODERATE_PAI";
        public static final String ROLLING_SCORE_HIGH_PAI = "ROLLING_SCORE_HIGH_PAI";

        // Rolling score columns - EWMA (for other methods, configurable window)
        public static final String ROLLING_SCORE_LOW_EWMA = "ROLLING_SCORE_LOW_EWMA";
        public static final String ROLLING_SCORE_MODERATE_EWMA = "ROLLING_SCORE_MODERATE_EWMA";
        public static final String ROLLING_SCORE_HIGH_EWMA = "ROLLING_SCORE_HIGH_EWMA";

        // Legacy rolling score columns (simple sum) - kept for CSV export compatibility
        public static final String ROLLING_SCORE_LOW = "ROLLING_SCORE_LOW";
        public static final String ROLLING_SCORE_MODERATE = "ROLLING_SCORE_MODERATE";
        public static final String ROLLING_SCORE_HIGH = "ROLLING_SCORE_HIGH";

        // Rolling time columns (always simple sum)
        public static final String ROLLING_TIME_LOW_SECONDS = "ROLLING_TIME_LOW_SECONDS";
        public static final String ROLLING_TIME_MODERATE_SECONDS = "ROLLING_TIME_MODERATE_SECONDS";
        public static final String ROLLING_TIME_HIGH_SECONDS = "ROLLING_TIME_HIGH_SECONDS";

        // Polarized score columns
        public static final String POLARIZED_SCORE = "POLARIZED_SCORE";
        public static final String ROLLING_POLARIZED_SCORE = "ROLLING_POLARIZED_SCORE";

        // Daily zone target achievements
        public static final String DAILY_ZONE_ACHIEVEMENT_LOW = "DAILY_ZONE_ACHIEVEMENT_LOW";
        public static final String DAILY_ZONE_ACHIEVEMENT_MODERATE = "DAILY_ZONE_ACHIEVEMENT_MODERATE";
        public static final String DAILY_ZONE_ACHIEVEMENT_HIGH = "DAILY_ZONE_ACHIEVEMENT_HIGH";

        // Rolling zone target achievements (7-day avg)
        public static final String ROLLING_ZONE_ACHIEVEMENT_LOW = "ROLLING_ZONE_ACHIEVEMENT_LOW";
        public static final String ROLLING_ZONE_ACHIEVEMENT_MODERATE = "ROLLING_ZONE_ACHIEVEMENT_MODERATE";
        public static final String ROLLING_ZONE_ACHIEVEMENT_HIGH = "ROLLING_ZONE_ACHIEVEMENT_HIGH";
    }

    public static class UsersTable {
        public static final String TABLE_NAME = "users";
        public static final String USER_ID = "user_id";
        public static final String USER_UUID = "user_uuid";
    }

    public static class DevicesTable {
        public static final String TABLE_NAME = "devices";
        public static final String DEVICE_ID = "device_id";
        public static final String DEVICE_UUID = "device_uuid";
        public static final String MANUFACTURER = "manufacturer";
        public static final String MODEL = "model";
        public static final String ADVERTISING_NAME = "advertising_name";
        public static final String SERIAL_NUMBER = "serial_number";
        public static final String SYSTEM_ID = "system_id";
    }

    public static class GroupsTable {
        public static final String TABLE_NAME = "groups";
        public static final String GROUP_ID = "group_id";
        public static final String GROUP_UUID = "group_uuid";
        public static final String GROUP_NAME = "group_name";
    }

    public static class Directories {
        public static final String RECORDINGS = "paiesque/recordings/";
        public static final String MAPS = "paiesque/maps/";
    }

    public static class RecordingColumns {
        public static final String ID = "_id";
        public static final String SESSION_ID = "session_id";
        public static final String TIMESTAMP = "timestamp";
        public static final String HEART_RATE = "heart_rate";
        public static final String RMSSD = "rmssd";
        public static final String RR_INTERVAL = "rr_interval";
        public static final String LATITUDE = "latitude";
        public static final String LONGITUDE = "longitude";
        public static final String ALTITUDE = "altitude";
        public static final String SPEED_KMH = "speed_kmh";
        public static final String DISTANCE_KM = "distance_km";
        public static final String USER_ID = "user_id";
        public static final String DEVICE_ID = "device_id";
        public static final String GROUP_ID = "group_id";
        public static final String RAW_PRESSURE = "raw_pressure";
        public static final String FILTERED_PRESSURE = "filtered_pressure";
        public static final String CALIBRATED_ALTITUDE = "calibrated_altitude";
        public static final String ALTITUDE_SOURCE = "altitude_source";
    }

    public static class AltitudeSource {
        public static final int GPS = 0;
        public static final int BAROMETER = 1;
        public static final int HYBRID = 2;   // Barometer calibrated by GPS
    }

    // Settings preference keys
    public static class Settings {
        public static final String KEY_FIRST_RUN_COMPLETE = "first_run_complete";
        public static final String KEY_DEVICE_SELECTION = "device_selection";
        public static final String KEY_RHR = "resting_heart_rate";
        public static final String KEY_MAX_HR = "max_heart_rate";

        // Global profile settings
        public static final String KEY_GLOBAL_AGE = "global_age";
        public static final String KEY_GLOBAL_GENDER = "global_gender";
        public static final String KEY_GLOBAL_FITNESS = "global_fitness";

        // RHR mode
        public static final String KEY_GLOBAL_RHR_MODE = "global_rhr_mode";

        // HRmax mode and value
        public static final String KEY_GLOBAL_HRMAX_MODE = "global_hrmax_mode";
        public static final String KEY_GLOBAL_HRMAX_MANUAL_VALUE = "global_hrmax_manual_value";

        // Method-specific parameters
        public static final String KEY_CHENG_BETA = "cheng_beta";
        public static final String KEY_BANISTER_B = "banister_b";
        public static final String KEY_ITRIMP_B = "itrimp_b";
        public static final String KEY_PAI_CALIBRATION = "pai_calibration";

        // PAI calibration (method-specific)
        public static final String KEY_PAI_CALIBRATION_LTTRIMP = "pai_calibration_lttrimp";
        public static final String KEY_PAI_CALIBRATION_BANISTER = "pai_calibration_banister";
        public static final String KEY_PAI_CALIBRATION_ITRIMP = "pai_calibration_itrimp";

        // Polarized targets
        public static final String KEY_POLARIZED_TARGET_LOW = "polarized_target_low";
        public static final String KEY_POLARIZED_TARGET_MODERATE = "polarized_target_moderate";
        public static final String KEY_POLARIZED_TARGET_HIGH = "polarized_target_high";

        // EWMA ACWR parameters
        public static final String KEY_ACWR_ACUTE_WINDOW = "acwr_acute_window";
        public static final String KEY_ACWR_CHRONIC_WINDOW = "acwr_chronic_window";
        public static final String KEY_ACWR_COUPLING_MODE = "acwr_coupling_mode";

        // RHR/HRV trend windows
        public static final String KEY_RHR_HRV_ACUTE_WINDOW = "rhr_hrv_acute_window";
        public static final String KEY_RHR_HRV_CHRONIC_WINDOW = "rhr_hrv_chronic_window";

        // TRIMP THRESHOLD SETTINGS
        public static final String KEY_TRIMP_THRESHOLD_METHOD_1 = "trimp_threshold_method_1"; // Banister
        public static final String KEY_TRIMP_THRESHOLD_METHOD_2 = "trimp_threshold_method_2"; // iTRIMP
        public static final String KEY_TRIMP_THRESHOLD_METHOD_3 = "trimp_threshold_method_3"; // LT-TRIMP
        public static final String KEY_TRIMP_THRESHOLD_METHOD_4 = "trimp_threshold_method_4"; // PAI

        // Default values
        public static final int DEFAULT_RHR_HRV_ACUTE_WINDOW = 7;
        public static final int DEFAULT_RHR_HRV_CHRONIC_WINDOW = 30;

        // Range limits
        public static final int MIN_RHR_HRV_ACUTE_WINDOW = 4;
        public static final int MAX_RHR_HRV_ACUTE_WINDOW = 14;
        public static final int MIN_RHR_HRV_CHRONIC_WINDOW = 21;
        public static final int MAX_RHR_HRV_CHRONIC_WINDOW = 60;

        public static final String KEY_RECOVERY_DATA_SOURCE = "recovery_data_source";

        public static final String KEY_RECORDING_SAMPLE_INTERVAL = "recording_sample_interval_seconds";
        public static final String KEY_RECORDING_GPS_ACCURACY_THRESHOLD = "recording_gps_accuracy_threshold_meters";
        public static final String KEY_RECORDING_SPEED_SMOOTHING = "recording_speed_smoothing_multiplier";
        public static final String KEY_RECORDING_SPEED_SOURCE = "recording_speed_source"; // "gps_chip" or "location"

        public static final String SPEED_SOURCE_LOCATION = "location";
        public static final String SPEED_SOURCE_GPS_CHIP = "gps_chip";

        public static final String KEY_ANALYSIS_METRIC_1 = "analysis_metric1";
        public static final String KEY_ANALYSIS_METRIC_2 = "analysis_metric2";
        public static final String ANALYSIS_METRIC_DEFAULT1 = "HR";
        public static final String ANALYSIS_METRIC_DEFAULT2 = "SPEED";

        public static final String KEY_ANALYSIS_LAST_DEVICE = "analysis_last_device";
        public static final String KEY_ANALYSIS_START_MILLIS = "analysis_start_millis";
        public static final String KEY_ANALYSIS_END_MILLIS = "analysis_end_millis";

        public static final String KEY_ANALYSIS_SHOW_TRIMP = "analysis_show_trimp";

        public static final String KEY_ANALYSIS_TILE_SERVER = "analysis_tile_server";
        public static final String KEY_OFFLINE_MAP_FOLDER_URI = "offline_map_folder_uri";

        public static final String KEY_OFFLINE_MODE = "offline_mode";
        public static final String KEY_ASCENT_BARO_THRESHOLD = "ascent_baro_threshold_metres";
        public static final String KEY_ASCENT_GPS_THRESHOLD  = "ascent_gps_threshold_metres";
        public static final String KEY_SHARING_USER_NAME   = "sharing_user_name";
        public static final String KEY_SHARING_GROUP_NAME  = "sharing_group_name";
        public static final String KEY_SHARING_SERVER_URL  = "sharing_server_url";
        public static final String KEY_SHARING_API_KEY     = "sharing_api_key";
        public static final String KEY_SHARING_INTERVAL    = "sharing_interval_sec";
        public static final String KEY_SHARING_ENABLED = "sharing_enabled";
    }

    public static class RecoveryDataSource {
        public static final String SAME_AS_TRAINING = "same_as_training";
        public static final String ALWAYS_ALL = "always_all";
        public static final String DEFAULT = ALWAYS_ALL;
    }

    // Threshold types
    public static class TrimpThresholdTypes {
        public static final String HRREST = "hrrest";
        public static final String HRMAX_50 = "50_hrmax";
        public static final String HRR_50 = "50_hrr";
    }

    public static class Defaults {
        public static final String TRIMP_THRESHOLD_DEFAULT = TrimpThresholdTypes.HRMAX_50;
    }

    // Sleep settings preference keys
    public static class SleepSettings {
        public static final String KEY_SLEEP_START = "sleep_start_time";
        public static final String KEY_SLEEP_END = "sleep_end_time";
    }

    // Paiesque database tables
    public static class Tables {
        public static final String DEVICES = "devices";
        public static final String HEART_RATE_SAMPLES = "heart_rate_samples";
        public static final String HRV_SAMPLES = "hrv_samples";
        public static final String DAILY_TRAINING_METRICS = "daily_training_metrics";
        public static final String DAILY_RHR = "daily_rhr";
        public static final String DAILY_HRV = "daily_hrv";
        public static final String CALCULATION_TRACKER = "calculation_tracker";
        public static final String APP_PREFERENCES = "app_preferences";
    }

    // Method IDs for TRIMP calculations
    public static class TrimpMethods {
        public static final int CHENG = 1;
        public static final int BANISTER = 2;
        public static final int ITRIMP = 3;
        public static final int PAI = 4;
    }

    // Backup constants
    public static class Backup {
        public static final int BATCH_SIZE = 5000;
        public static final int BUFFER_SIZE = 65536;
    }

    // Settings constants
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
        public static final String GLOBAL = "global";
        public static final String CHENG = "cheng";
        public static final String BANISTER = "banister";
        public static final String ITRIMP = "itrimp";
        public static final String LT_TRIMP = "lt_trimp";
        public static final String POLARIZED = "polarized";
        public static final String ACWR = "acwr";
    }

    public static class SettingTypes {
        public static final String INT = "int";
        public static final String STRING = "string";
        public static final String BOOLEAN = "boolean";
        public static final String FLOAT = "float";
    }

    // Zone constants (kept for compatibility)
    public static final String ZONE_50_59 = "zone_50_59";
    public static final String ZONE_60_69 = "zone_60_69";
    public static final String ZONE_70_79 = "zone_70_79";
    public static final String ZONE_80_89 = "zone_80_89";
    public static final String ZONE_90_PLUS = "zone_90_plus";

    public static class ChartPreferences {
        public static final String KEY_TRIMP_METHOD = "chart_trimp_method";
        public static final String KEY_DATE_RANGE_END = "chart_date_range_end";
        public static final String KEY_CHART_DURATION = "chart_duration";
        public static final String KEY_CHART_ZOOM_FACTOR = "chart_zoom_factor";

        public static final String KEY_LAYER_TRIMP = "layer_trimp";
        public static final String KEY_LAYER_ACWR_POL = "layer_acwr_pol";
        public static final String KEY_LAYER_7DAY = "layer_7day";
        public static final String KEY_LAYER_RHR = "layer_rhr";
        public static final String KEY_LAYER_HRV = "layer_hrv";

        public static final boolean DEFAULT_LAYER_TRIMP = true;
        public static final boolean DEFAULT_LAYER_ACWR_POL = false;
        public static final boolean DEFAULT_LAYER_7DAY = false;
        public static final boolean DEFAULT_LAYER_RHR = false;
        public static final boolean DEFAULT_LAYER_HRV = false;

        public static final int DEFAULT_TRIMP_METHOD = TrimpMethods.BANISTER;
        public static final int DEFAULT_DURATION = 30;
        public static final float DEFAULT_ZOOM_FACTOR = 1.0f;
        public static final float MIN_ZOOM_FACTOR = 0.6f;
        public static final float MAX_ZOOM_FACTOR = 1.8f;
        public static final float ZOOM_STEP = 0.2f;
        public static final String KEY_SHOW_PAI_TIME_LINE = "show_pai_time_line";
        public static final boolean DEFAULT_SHOW_PAI_TIME_LINE = true;

        public static final String KEY_LAYER_RHR_DAILY = "layer_rhr_daily";
        public static final String KEY_LAYER_RHR_TRENDS = "layer_rhr_trends";
        public static final String KEY_LAYER_HRV_DAILY = "layer_hrv_daily";
        public static final String KEY_LAYER_HRV_TRENDS = "layer_hrv_trends";

        public static final boolean DEFAULT_LAYER_RHR_DAILY = false;
        public static final boolean DEFAULT_LAYER_RHR_TRENDS = false;
        public static final boolean DEFAULT_LAYER_HRV_DAILY = false;
        public static final boolean DEFAULT_LAYER_HRV_TRENDS = false;


        public static final String KEY_LAST_MAP_LAT = "last_map_lat";
        public static final String KEY_LAST_MAP_LON = "last_map_lon";
        public static final String KEY_LAST_MAP_ZOOM = "last_map_zoom";
    }

    public static final class PaiMethods {
        public static final String BANISTER = "banister";
        public static final String ITRIMP = "itrimp";
        public static final String LT_TRIMP = "lttrimp";
    }

    // Scientific reference values
    public static class ScientificRanges {
        // HRmax formulas
        public static final double TANAKA_INTERCEPT = 208.0;
        public static final double TANAKA_SLOPE = 0.7;
        public static final double HUNT_INTERCEPT = 211.0;
        public static final double HUNT_SLOPE = 0.64;
        public static final double SHARGAL_MALE_INTERCEPT = 208.609;
        public static final double SHARGAL_MALE_SLOPE = 0.716;
        public static final double SHARGAL_FEMALE_INTERCEPT = 209.273;
        public static final double SHARGAL_FEMALE_SLOPE = 0.804;

        // Parameter ranges
        public static final double CHENG_BETA_MIN = 0.04;
        public static final double CHENG_BETA_MAX = 0.11;
        public static final double CHENG_BETA_UNTRAINED = 0.04;
        public static final double CHENG_BETA_RECREATIONAL = 0.06;
        public static final double CHENG_BETA_TRAINED = 0.085;
        public static final double CHENG_BETA_ELITE = 0.11;

        public static final double BANISTER_B_MIN = 1.5;
        public static final double BANISTER_B_MAX = 2.5;
        public static final double BANISTER_B_MALE = 1.92;
        public static final double BANISTER_B_FEMALE = 1.67;

        public static final double ITRIMP_B_MIN = 1.5;
        public static final double ITRIMP_B_MAX = 4.0;

        public static final double PAI_CALIBRATION_MIN = 0.2;
        public static final double PAI_CALIBRATION_MAX = 5.0;

        public static final double PAI_CALIBRATION_LTTRIMP_DEFAULT = 3.2;
        public static final double PAI_CALIBRATION_BANISTER_DEFAULT = 1.0;
        public static final double PAI_CALIBRATION_ITRIMP_DEFAULT = 0.48;

        public static final float PAI_ZOOM_LEVEL1_MAX = 2.0f;
        public static final float PAI_ZOOM_LEVEL2_MAX = 1.0f;
        public static final float PAI_ZOOM_LEVEL1_STEP = 0.005f;
        public static final float PAI_ZOOM_LEVEL2_STEP = 0.002f;

        // RHR ranges by fitness
        public static final int RHR_UNTRAINED_MIN = 70;
        public static final int RHR_UNTRAINED_MAX = 75;
        public static final int RHR_RECREATIONAL_MIN = 60;
        public static final int RHR_RECREATIONAL_MAX = 70;
        public static final int RHR_TRAINED_MIN = 50;
        public static final int RHR_TRAINED_MAX = 60;
        public static final int RHR_ELITE_MIN = 40;
        public static final int RHR_ELITE_MAX = 50;

        // Polarized target defaults and ranges
        public static final double POLARIZED_TARGET_LOW_DEFAULT = 70.0;
        public static final double POLARIZED_TARGET_MODERATE_DEFAULT = 10.0;
        public static final double POLARIZED_TARGET_HIGH_DEFAULT = 20.0;

        public static final double POLARIZED_TARGET_LOW_MIN = 50.0;
        public static final double POLARIZED_TARGET_LOW_MAX = 90.0;
        public static final double POLARIZED_TARGET_MODERATE_MIN = 0.0;
        public static final double POLARIZED_TARGET_MODERATE_MAX = 30.0;
        public static final double POLARIZED_TARGET_HIGH_MIN = 5.0;
        public static final double POLARIZED_TARGET_HIGH_MAX = 40.0;

        // EWMA ACWR parameters
        public static final int ACWR_ACUTE_WINDOW_MIN = 3;
        public static final int ACWR_ACUTE_WINDOW_MAX = 9;
        public static final int ACWR_ACUTE_WINDOW_DEFAULT = 7;

        public static final int ACWR_CHRONIC_WINDOW_MIN = 14;
        public static final int ACWR_CHRONIC_WINDOW_MAX = 35;
        public static final int ACWR_CHRONIC_WINDOW_DEFAULT = 28;

        public static final String ACWR_COUPLING_MODE_DEFAULT = "coupled";
    }

    // Timestamp table types
    public static class TimestampTable {
        public static final String NAME = Tables.CALCULATION_TRACKER;

        public static class Columns {
            public static final String DEVICE_ID = "device_id";
            public static final String CALCULATION_TYPE = "calculation_type";
            public static final String LAST_PROCESSED_TIMESTAMP = "last_processed_timestamp";
            public static final String LAST_UPDATED = "last_updated";
        }

        public static class Types {
            public static final String TRIMP = "trimp";
            public static final String RHR = "rhr";
            public static final String HRV = "hrv";
        }
    }
    // ----- Shared recordings table names and columns -----
    public static class SharedTables {
        public static final String TABLE_USERS   = "shared_users";
        public static final String TABLE_DEVICES = "shared_devices";
        public static final String TABLE_SAMPLES = "shared_samples";
    }

    public static class SharedCols {
        public static final String LOCAL_ID        = "local_id";
        public static final String USER_UUID       = "user_uuid";
        public static final String USER_NAME       = "user_name";
        public static final String LAST_STATUS_JSON = "last_status_json";
        public static final String LAST_STATUS_TIME = "last_status_time";
        public static final String LAST_LAT        = "last_lat";
        public static final String LAST_LON        = "last_lon";
        public static final String LAST_LOCATION_TIME = "last_location_time";
        public static final String DEVICE_NAME     = "device_name";
        public static final String ID              = "id";
        public static final String TIMESTAMP       = "timestamp";
        public static final String HEART_RATE      = "heart_rate";
        public static final String RMSSD           = "rmssd";
        public static final String LATITUDE        = "latitude";
        public static final String LONGITUDE       = "longitude";
        public static final String ALTITUDE        = "altitude";
        public static final String SPEED_KMH       = "speed_kmh";
        public static final String DISTANCE_KM     = "distance_km";
    }
}