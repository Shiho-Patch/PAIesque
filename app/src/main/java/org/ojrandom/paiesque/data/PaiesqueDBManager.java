package org.ojrandom.paiesque.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.ojrandom.paiesque.data.database.DatabaseInitializer;
import org.ojrandom.paiesque.data.repositories.DailyHrvRepository;
import org.ojrandom.paiesque.data.repositories.DatabaseStatsRepository;
import org.ojrandom.paiesque.data.repositories.DeviceRepository;
import org.ojrandom.paiesque.data.repositories.HeartRateRepository;
import org.ojrandom.paiesque.data.repositories.HrvRepository;
import org.ojrandom.paiesque.data.repositories.RhrRepository;
import org.ojrandom.paiesque.data.repositories.TimestampRepository;
import org.ojrandom.paiesque.data.repositories.TrimpRepository;
import org.ojrandom.paiesque.hrv.HrvResult;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.pai.TrimpCalculator;
import org.ojrandom.paiesque.rhr.RhrResult;

import java.io.File;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public class PaiesqueDBManager {
    private static final String TAG = "PaiesqueDBManager";
    private SQLiteDatabase targetDb;
    private final String targetDbPath;
    private ExecutorService executorService;

    // Repository instances
    private final DatabaseInitializer databaseInitializer;
    private DeviceRepository deviceRepository;
    private HeartRateRepository heartRateRepository;
    private RhrRepository rhrRepository;
    private TimestampRepository timestampRepository;
    private DatabaseStatsRepository databaseStatsRepository;
    private DailyHrvRepository dailyHrvRepository;
    private TrimpRepository trimpRepository;
    private HrvRepository hrvRepository;

    public PaiesqueDBManager(Context context) {
        AppLogger.d(TAG, "PaiesqueDBManager constructor called - instance: " + this.hashCode());
        this.targetDbPath = context.getDatabasePath(AppConstants.KEY_PAIESQUE_DB_NAME).getAbsolutePath();
        this.executorService = Executors.newFixedThreadPool(3);
        this.databaseInitializer = new DatabaseInitializer();
    }

    public void close() {
        if (targetDb != null && targetDb.isOpen()) {
            targetDb.close();
        }
        if (executorService != null && !executorService.isShutdown()) {
            executorService.shutdown();
        }
    }

    private void initializeRepositories() {
        if (targetDb == null || !targetDb.isOpen()) {
            AppLogger.e(TAG, "Cannot initialize repositories - target database is not open");
            return;
        }

        if (deviceRepository == null) {
            deviceRepository = new DeviceRepository(targetDb);
        }
        if (heartRateRepository == null) {
            heartRateRepository = new HeartRateRepository(targetDb);
        }
        if (rhrRepository == null) {
            rhrRepository = new RhrRepository(targetDb);
        }
        if (timestampRepository == null) {
            timestampRepository = new TimestampRepository(targetDb);
        }
        if (databaseStatsRepository == null) {
            databaseStatsRepository = new DatabaseStatsRepository(targetDb);
        }
        if (dailyHrvRepository == null) {
            dailyHrvRepository = new DailyHrvRepository(targetDb);
        }
        if (trimpRepository == null) {
            trimpRepository = new TrimpRepository(targetDb);
        }
        if (hrvRepository == null) {
            hrvRepository = new HrvRepository(targetDb);
        }

        AppLogger.d(TAG, "All repositories initialized successfully");
    }

    private synchronized void createOrOpenTargetDatabase() {
        try {
            targetDb = SQLiteDatabase.openOrCreateDatabase(targetDbPath, null);
            if (targetDb != null && targetDb.isOpen()) {
                databaseInitializer.createTablesIfNotExist(targetDb);
                databaseInitializer.createIndexes(targetDb);
                initializeRepositories();
                AppLogger.d(TAG, "Target database opened/created successfully: " + targetDbPath);
            } else {
                AppLogger.e(TAG, "Failed to open/create target database");
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error opening/creating target database", e);
            targetDb = null;
        }
    }

    private boolean isDatabaseReady() {
        if (targetDb == null || !targetDb.isOpen()) {
            createOrOpenTargetDatabase();
        }
        return targetDb != null && targetDb.isOpen() &&
                deviceRepository != null && heartRateRepository != null;
    }

    private boolean ensureDatabaseForSettings() {
        if (targetDb == null || !targetDb.isOpen()) {
            createOrOpenTargetDatabase();
        }
        return targetDb != null && targetDb.isOpen();
    }

    // ========== REPOSITORY GETTERS ==========

    public DeviceRepository getDeviceRepository() {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for DeviceRepository");
            return null;
        }
        return deviceRepository;
    }

    public HeartRateRepository getHeartRateRepository() {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for HeartRateRepository");
            return null;
        }
        return heartRateRepository;
    }

    public RhrRepository getRhrRepository() {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for RhrRepository");
            return null;
        }
        return rhrRepository;
    }

    public TimestampRepository getTimestampRepository() {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for TimestampRepository");
            return null;
        }
        return timestampRepository;
    }

    public DatabaseStatsRepository getDatabaseStatsRepository() {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for DatabaseStatsRepository");
            return null;
        }
        return databaseStatsRepository;
    }

    public DailyHrvRepository getDailyHrvRepository() {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for DailyHrvRepository");
            return null;
        }
        return dailyHrvRepository;
    }

    public TrimpRepository getTrimpRepository() {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for TrimpRepository");
            return null;
        }
        return trimpRepository;
    }

    public HrvRepository getHrvRepository() {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for HrvRepository");
            return null;
        }
        return hrvRepository;
    }

    // ========== TRIMP METHODS ==========

    public void storeDailyTrimpScores(Map<LocalDate, Map<Integer, TrimpCalculator.DailyTrimpResult>> dailyResults,
                                      Map<LocalDate, Map<Integer, TrimpRepository.TrainingMetrics>> trainingMetrics,
                                      int deviceId) {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for storing TRIMP scores");
            return;
        }
        if (trimpRepository != null) {
            trimpRepository.storeDailyTrimpScores(dailyResults, trainingMetrics, deviceId);
        } else {
            AppLogger.e(TAG, "TrimpRepository not initialized");
        }
    }

    public void storeDailyTrimpScores(Map<LocalDate, Map<Integer, TrimpCalculator.DailyTrimpResult>> dailyResults, int deviceId) {
        storeDailyTrimpScores(dailyResults, null, deviceId);
    }

    public TreeMap<LocalDate, Double> loadTrimpScores(int deviceId, int methodId) {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for loading TRIMP scores");
            return new TreeMap<>();
        }
        if (trimpRepository != null) {
            return trimpRepository.loadTrimpScores(deviceId, methodId);
        } else {
            AppLogger.e(TAG, "TrimpRepository not initialized");
            return new TreeMap<>();
        }
    }

    public Map<LocalDate, double[]> loadTrimpEwmaValues(int deviceId, int methodId) {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for loading TRIMP EWMA values");
            return new HashMap<>();
        }
        if (trimpRepository != null) {
            return trimpRepository.loadTrimpEwmaValues(deviceId, methodId);
        } else {
            AppLogger.e(TAG, "TrimpRepository not initialized");
            return new HashMap<>();
        }
    }

    public Map<LocalDate, double[]> loadZonePercentages(int deviceId, int methodId) {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for loading zone percentages");
            return new HashMap<>();
        }
        if (trimpRepository != null) {
            return trimpRepository.loadZonePercentages(deviceId, methodId);
        } else {
            AppLogger.e(TAG, "TrimpRepository not initialized");
            return new HashMap<>();
        }
    }

    public Map<LocalDate, double[]> loadRollingScoreZones(int deviceId, int methodId) {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for loading rolling score zones");
            return new HashMap<>();
        }
        if (trimpRepository != null) {
            // Use the appropriate method based on method type
            if (methodId == AppConstants.TrimpMethods.PAI) {
                return trimpRepository.loadRollingScorePai(deviceId, methodId);
            } else {
                return trimpRepository.loadRollingScoreEWMA(deviceId, methodId);
            }
        } else {
            AppLogger.e(TAG, "TrimpRepository not initialized");
            return new HashMap<>();
        }
    }

    public Map<LocalDate, double[]> loadRollingTimeSums(int deviceId, int methodId) {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for loading rolling time sums");
            return new HashMap<>();
        }
        if (trimpRepository != null) {
            return trimpRepository.loadRollingTimeSums(deviceId, methodId);
        } else {
            AppLogger.e(TAG, "TrimpRepository not initialized");
            return new HashMap<>();
        }
    }

    public Map<LocalDate, double[]> loadPolarizedScores(int deviceId, int methodId) {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for loading polarized scores");
            return new HashMap<>();
        }
        if (trimpRepository != null) {
            return trimpRepository.loadPolarizedScores(deviceId, methodId);
        } else {
            AppLogger.e(TAG, "TrimpRepository not initialized");
            return new HashMap<>();
        }
    }

    public double getMaxTrimpScore(int deviceId, int methodId, int startDate, int endDate) {
        if (!isDatabaseReady() || trimpRepository == null) {
            return 0;
        }
        return trimpRepository.getMaxTrimpScore(deviceId, methodId, startDate, endDate);
    }

    public double getMaxRollingScore(int deviceId, int methodId, int startDate, int endDate) {
        if (!isDatabaseReady() || trimpRepository == null) {
            return 0;
        }
        if (methodId == AppConstants.TrimpMethods.PAI) {
            return trimpRepository.getMaxRollingScorePai(deviceId, methodId, startDate, endDate);
        } else {
            return trimpRepository.getMaxRollingScoreEWMA(deviceId, methodId, startDate, endDate);
        }
    }

    public double getMaxRollingHours(int deviceId, int methodId, int startDate, int endDate) {
        if (!isDatabaseReady() || trimpRepository == null) {
            return 0;
        }
        return trimpRepository.getMaxRollingHours(deviceId, methodId, startDate, endDate);
    }

    public double getMaxAcwrValue(int deviceId, int methodId, int startDate, int endDate) {
        if (!isDatabaseReady() || trimpRepository == null) {
            return 0;
        }
        return trimpRepository.getMaxAcwrValue(deviceId, methodId, startDate, endDate);
    }

    // ========== RHR METHODS ==========

    public TreeMap<LocalDate, Integer> loadHistoricalRHR(int deviceId) {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for loading historical RHR");
            return new TreeMap<>();
        }
        if (rhrRepository != null) {
            return rhrRepository.loadHistoricalRHR(deviceId);
        } else {
            AppLogger.e(TAG, "RHR Repository not initialized");
            return new TreeMap<>();
        }
    }

    public void storeEnhancedDailyRHRValues(Map<LocalDate, RhrResult> dailyEnhancedRHR, int deviceId) {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for storing enhanced RHR values");
            return;
        }
        if (rhrRepository != null) {
            rhrRepository.storeEnhancedDailyRHRValues(dailyEnhancedRHR, deviceId);
        } else {
            AppLogger.e(TAG, "RHR Repository not initialized");
        }
    }

    // ========== HRV METHODS ==========

    public TreeMap<LocalDate, Double> loadHistoricalHRV(int deviceId) {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for loading historical HRV");
            return new TreeMap<>();
        }
        if (dailyHrvRepository != null) {
            return dailyHrvRepository.loadHistoricalHRV(deviceId);
        } else {
            AppLogger.e(TAG, "DailyHrvRepository not initialized");
            return new TreeMap<>();
        }
    }

    public void storeDailyHRVValues(Map<LocalDate, HrvResult> dailyHRV, int deviceId) {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for storing daily HRV");
            return;
        }
        if (dailyHrvRepository != null) {
            dailyHrvRepository.storeDailyHRVValues(dailyHRV, deviceId);
        } else {
            AppLogger.e(TAG, "DailyHrvRepository not initialized");
        }
    }

    public synchronized Map<LocalDate, List<HrvReading>> getDailyHRVReadings(int deviceId, int sinceLocalDate) {
        Map<LocalDate, List<HrvReading>> result = new TreeMap<>();

        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for getting daily HRV readings");
            return result;
        }

        String sql;
        String[] selectionArgs;

        if (deviceId == -1) {
            sql = "SELECT LOCAL_DATE, TIMESTAMP, HRV_VALUE, MINUTE_OF_DAY " +
                    "FROM " + AppConstants.PaiesqueTables.HRV_VALUES + " " +
                    "WHERE LOCAL_DATE >= ? " +
                    "ORDER BY LOCAL_DATE, TIMESTAMP";
            selectionArgs = new String[]{String.valueOf(sinceLocalDate)};
        } else {
            sql = "SELECT LOCAL_DATE, TIMESTAMP, HRV_VALUE, MINUTE_OF_DAY " +
                    "FROM " + AppConstants.PaiesqueTables.HRV_VALUES + " " +
                    "WHERE DEVICE_ID = ? AND LOCAL_DATE >= ? " +
                    "ORDER BY LOCAL_DATE, TIMESTAMP";
            selectionArgs = new String[]{
                    String.valueOf(deviceId),
                    String.valueOf(sinceLocalDate)
            };
        }

        try (Cursor cursor = targetDb.rawQuery(sql, selectionArgs)) {
            if (cursor == null) return result;

            LocalDate currentDate = null;
            List<HrvReading> currentReadings = null;

            while (cursor.moveToNext()) {
                int localDateInt = cursor.getInt(0);
                LocalDate date = intToLocalDate(localDateInt);
                if (date == null) continue;

                long timestamp = cursor.getLong(1);
                int hrvValue = cursor.getInt(2);
                int minuteOfDay = cursor.getInt(3);

                if (!date.equals(currentDate)) {
                    if (currentDate != null && currentReadings != null) {
                        result.put(currentDate, new ArrayList<>(currentReadings));
                    }
                    currentDate = date;
                    currentReadings = new ArrayList<>();
                }

                currentReadings.add(new HrvReading(timestamp, hrvValue, minuteOfDay));
            }

            if (currentDate != null && currentReadings != null && !currentReadings.isEmpty()) {
                result.put(currentDate, new ArrayList<>(currentReadings));
            }

            AppLogger.d(TAG, "Loaded " + result.size() + " days of HRV readings for device: " + deviceId);

        } catch (Exception e) {
            AppLogger.e(TAG, "Error reading daily HRV readings", e);
        }

        return result;
    }

    // ========== HEART RATE METHODS ==========

    public synchronized int processHeartRateBatches(Map<Long, List<Object[]>> deviceBatches, Map<Long, String> deviceNames) {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for heart rate batch processing");
            return 0;
        }

        if (heartRateRepository != null) {
            return heartRateRepository.processHeartRateBatches(deviceBatches, deviceNames);
        } else {
            AppLogger.e(TAG, "HeartRate Repository not initialized");
            return 0;
        }
    }

    public synchronized Map<LocalDate, DailyHeartRates> getDailyHeartRates(int deviceId, int sinceLocalDate, int minHeartRate) {
        Map<LocalDate, DailyHeartRates> result = new TreeMap<>();

        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for getting daily heart rates");
            return result;
        }

        AppLogger.d(TAG, "Querying heart rates for device: " + deviceId +
                ", since local date: " + sinceLocalDate +
                ", min HR: " + minHeartRate);

        // DEBUG: First check what dates exist in the database with counts
        try {
            String countSql = "SELECT LOCAL_DATE, COUNT(*) as reading_count, MIN(HEART_RATE) as min_hr, MAX(HEART_RATE) as max_hr " +
                    "FROM " + AppConstants.PaiesqueTables.HEART_RATES + " " +
                    "WHERE DEVICE_ID = ? AND HEART_RATE >= ? AND LOCAL_DATE >= ? " +
                    "GROUP BY LOCAL_DATE " +
                    "ORDER BY LOCAL_DATE";
            Cursor debugCursor = targetDb.rawQuery(countSql,
                    new String[]{String.valueOf(deviceId), String.valueOf(minHeartRate), String.valueOf(sinceLocalDate)});
            AppLogger.d(TAG, "DEBUG - Dates with heart rate data:");
            while (debugCursor.moveToNext()) {
                int date = debugCursor.getInt(0);
                int count = debugCursor.getInt(1);
                int minHr = debugCursor.getInt(2);
                int maxHr = debugCursor.getInt(3);
                AppLogger.d(TAG, String.format("DEBUG - Date %d (%s): %d readings (HR range: %d-%d)",
                        date, intToLocalDate(date), count, minHr, maxHr));
            }
            debugCursor.close();
        } catch (Exception e) {
            AppLogger.e(TAG, "DEBUG query failed", e);
        }

        String sql;
        String[] selectionArgs;

        if (deviceId == -1) {
            sql = "SELECT MAX(LOCAL_DATE) as LOCAL_DATE, TIMESTAMP, " +
                    "    MAX(HEART_RATE) as HEART_RATE, " +
                    "    MAX(MINUTE_OF_DAY) as MINUTE_OF_DAY " +
                    "FROM " + AppConstants.PaiesqueTables.HEART_RATES + " " +
                    "WHERE LOCAL_DATE >= ? " +
                    "AND HEART_RATE >= ? " +
                    "GROUP BY TIMESTAMP " +
                    "ORDER BY TIMESTAMP";
            selectionArgs = new String[]{
                    String.valueOf(sinceLocalDate),
                    String.valueOf(minHeartRate)
            };
        } else {
            sql = "SELECT LOCAL_DATE, TIMESTAMP, HEART_RATE, MINUTE_OF_DAY " +
                    "FROM " + AppConstants.PaiesqueTables.HEART_RATES + " " +
                    "WHERE DEVICE_ID = ? AND LOCAL_DATE >= ? " +
                    "AND HEART_RATE >= ? " +
                    "ORDER BY LOCAL_DATE, TIMESTAMP";
            selectionArgs = new String[]{
                    String.valueOf(deviceId),
                    String.valueOf(sinceLocalDate),
                    String.valueOf(minHeartRate)
            };
        }

        try (Cursor cursor = targetDb.rawQuery(sql, selectionArgs)) {
            if (cursor == null) {
                AppLogger.e(TAG, "Cursor is null for heart rates query");
                return result;
            }

            AppLogger.d(TAG, "Cursor count with HR filter: " + cursor.getCount());

            int rowCount = 0;
            LocalDate currentDate = null;
            List<DailyHeartRates.HeartRateRecord> currentRecords = null;
            Map<LocalDate, Integer> dateReadingCounts = new HashMap<>();

            while (cursor.moveToNext()) {
                rowCount++;
                try {
                    int localDateInt = cursor.getInt(0);
                    LocalDate date = intToLocalDate(localDateInt);
                    if (date == null) {
                        AppLogger.w(TAG, "Skipping row with invalid date: " + localDateInt);
                        continue;
                    }

                    long timestamp = cursor.getLong(1);
                    int heartRate = cursor.getInt(2);
                    int minuteOfDay = cursor.getInt(3);

                    // Track reading count per date
                    dateReadingCounts.put(date, dateReadingCounts.getOrDefault(date, 0) + 1);

                    if (rowCount <= 5) {
                        AppLogger.d(TAG, "Row " + rowCount + ": date=" + localDateInt + "(" + date + "), " +
                                "timestamp=" + timestamp + ", HR=" + heartRate + ", minute=" + minuteOfDay);
                    }

                    if (!date.equals(currentDate)) {
                        if (currentDate != null && currentRecords != null) {
                            result.put(currentDate, new DailyHeartRates(currentRecords));
                            AppLogger.d(TAG, String.format("Added date %s with %d records",
                                    currentDate, currentRecords.size()));
                        }
                        currentDate = date;
                        currentRecords = new ArrayList<>();
                    }

                    currentRecords.add(new DailyHeartRates.HeartRateRecord(timestamp, heartRate, minuteOfDay));
                } catch (Exception e) {
                    AppLogger.w(TAG, "Error parsing heart rate record", e);
                }
            }

            if (currentDate != null && currentRecords != null && !currentRecords.isEmpty()) {
                result.put(currentDate, new DailyHeartRates(currentRecords));
                AppLogger.d(TAG, String.format("Added date %s with %d records", currentDate, currentRecords.size()));
            }

            AppLogger.d(TAG, "Total rows processed with HR filter: " + rowCount);

            // DEBUG: Final summary of dates found
            AppLogger.d(TAG, "DEBUG - Final dates with heart rate data:");
            for (Map.Entry<LocalDate, Integer> entry : dateReadingCounts.entrySet()) {
                AppLogger.d(TAG, String.format("DEBUG - %s: %d readings", entry.getKey(), entry.getValue()));
            }

        } catch (Exception e) {
            AppLogger.e(TAG, "Error reading daily heart rates", e);
        }

        AppLogger.d(TAG, "Retrieved " + result.size() + " days of heart rate data (min HR: " + minHeartRate + ")");
        return result;
    }

    public Map<LocalDate, DailyHeartRates> getDailyHeartRates(int deviceId, int sinceLocalDate) {
        return getDailyHeartRates(deviceId, sinceLocalDate, 40);
    }

    // ========== DEVICE METHODS ==========

    public List<DeviceInfo> getDevicesFromPaiesqueDb() {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for reading devices");
            return new ArrayList<>();
        }

        List<DeviceInfo> devices = new ArrayList<>();
        String sql = "SELECT " +
                AppConstants.Columns.ID + ", " +
                AppConstants.Columns.NAME + ", " +
                AppConstants.Columns.MANUFACTURER + ", " +
                AppConstants.Columns.MODEL + ", " +
                AppConstants.Columns.TYPE + ", " +
                AppConstants.Columns.PACKAGE_NAME + ", " +
                AppConstants.Columns.IDENTIFIER +
                " FROM " + AppConstants.Database.TABLE_DEVICE +
                " ORDER BY " + AppConstants.Columns.MANUFACTURER + ", " + AppConstants.Columns.MODEL;

        try (android.database.Cursor cursor = targetDb.rawQuery(sql, null)) {
            if (cursor == null) {
                AppLogger.e(TAG, "Cursor is null for devices query");
                return devices;
            }

            while (cursor.moveToNext()) {
                try {
                    long id = cursor.getLong(cursor.getColumnIndexOrThrow(AppConstants.Columns.ID));
                    String name = cursor.getString(cursor.getColumnIndexOrThrow(AppConstants.Columns.NAME));
                    String manufacturer = cursor.getString(cursor.getColumnIndexOrThrow(AppConstants.Columns.MANUFACTURER));
                    String model = cursor.getString(cursor.getColumnIndexOrThrow(AppConstants.Columns.MODEL));
                    int type = cursor.getInt(cursor.getColumnIndexOrThrow(AppConstants.Columns.TYPE));
                    String packageName = cursor.getString(cursor.getColumnIndexOrThrow(AppConstants.Columns.PACKAGE_NAME));
                    String identifier = cursor.getString(cursor.getColumnIndexOrThrow(AppConstants.Columns.IDENTIFIER));

                    devices.add(new DeviceInfo(
                            id, name, manufacturer, model, type, packageName, identifier
                    ));
                } catch (Exception e) {
                    AppLogger.w(TAG, "Error parsing device from database", e);
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error reading devices from paiesque database", e);
        }

        AppLogger.d(TAG, "Retrieved " + devices.size() + " devices from paiesque.db");
        return devices;
    }

    // ========== SETTINGS METHODS ==========

    public String getSetting(String key) {
        if (!ensureDatabaseForSettings()) {
            AppLogger.e(TAG, "Database not ready for reading setting: " + key);
            return null;
        }

        Cursor cursor = null;
        try {
            cursor = targetDb.query(AppConstants.SettingsTables.APP_SETTINGS,
                    new String[]{AppConstants.SettingsColumns.SETTING_VALUE},
                    AppConstants.SettingsColumns.SETTING_KEY + " = ?",
                    new String[]{key}, null, null, null);

            if (cursor != null && cursor.moveToFirst()) {
                return cursor.getString(0);
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error reading setting: " + key, e);
        } finally {
            if (cursor != null) cursor.close();
        }
        return null;
    }

    public void setSetting(String key, String value, String type, String category) {
        if (!ensureDatabaseForSettings()) {
            AppLogger.e(TAG, "Database not ready for writing setting: " + key);
            return;
        }

        try {
            ContentValues values = new ContentValues();
            values.put(AppConstants.SettingsColumns.SETTING_KEY, key);
            values.put(AppConstants.SettingsColumns.SETTING_VALUE, value);
            values.put(AppConstants.SettingsColumns.SETTING_TYPE, type);
            values.put(AppConstants.SettingsColumns.CATEGORY, category);
            values.put(AppConstants.SettingsColumns.LAST_MODIFIED, System.currentTimeMillis() / 1000);

            targetDb.insertWithOnConflict(AppConstants.SettingsTables.APP_SETTINGS, null, values,
                    SQLiteDatabase.CONFLICT_REPLACE);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error writing setting: " + key, e);
        }
    }

    public void clearAllSettings() {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for clearing settings");
            return;
        }

        try {
            if (targetDb != null && targetDb.isOpen() && !targetDb.isReadOnly()) {
                targetDb.delete(AppConstants.SettingsTables.APP_SETTINGS, null, null);
                AppLogger.i(TAG, "All settings cleared from database");
            } else {
                AppLogger.w(TAG, "Database is not writable, cannot clear settings");
                resetDatabase();
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error clearing settings", e);
            if (e instanceof android.database.sqlite.SQLiteReadOnlyDatabaseException) {
                AppLogger.w(TAG, "Database is readonly, resetting database connection");
                resetDatabase();
            }
        }
    }

    // ========== UTILITY METHODS ==========

    public boolean isPaiesqueDbAvailable() {
        if (!isDatabaseReady()) {
            return false;
        }
        if (databaseStatsRepository != null) {
            return databaseStatsRepository.isPaiesqueDbAvailable();
        } else {
            AppLogger.e(TAG, "DatabaseStats Repository not initialized");
            return false;
        }
    }

    public SQLiteDatabase getWritableDatabase() {
        if (!isDatabaseReady()) {
            createOrOpenTargetDatabase();
        }
        return targetDb;
    }

    public int getMeasuredMaxHR() {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for max HR calculation");
            return 0;
        }

        try {
            String sql = "SELECT HEART_RATE FROM " + AppConstants.PaiesqueTables.HEART_RATES +
                    " WHERE HEART_RATE > 100 ORDER BY HEART_RATE DESC LIMIT 100";

            List<Integer> topHRs = new ArrayList<>();
            try (Cursor cursor = targetDb.rawQuery(sql, null)) {
                if (cursor != null) {
                    while (cursor.moveToNext()) {
                        topHRs.add(cursor.getInt(0));
                    }
                }
            }

            if (!topHRs.isEmpty()) {
                int index = (int) (topHRs.size() * 0.05);
                int measuredMaxHR = topHRs.get(Math.max(0, index));
                AppLogger.d(TAG, "Measured max HR (95th percentile): " + measuredMaxHR);
                return measuredMaxHR;
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error calculating measured max HR", e);
        }

        return 0;
    }

    public int[] getMinMaxDatesForDevice(int deviceId) {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for date range query");
            return null;
        }

        int[] result = new int[2];
        LocalDate today = LocalDate.now();
        int todayInt = localDateToInt(today);

        String sql;
        if (deviceId == -1) {
            sql = "SELECT MIN(LOCAL_DATE), MAX(LOCAL_DATE) FROM " +
                    AppConstants.PaiesqueTables.HEART_RATES;
        } else {
            sql = "SELECT MIN(LOCAL_DATE), MAX(LOCAL_DATE) FROM " +
                    AppConstants.PaiesqueTables.HEART_RATES +
                    " WHERE DEVICE_ID = ?";
        }

        try (Cursor cursor = deviceId == -1 ?
                targetDb.rawQuery(sql, null) :
                targetDb.rawQuery(sql, new String[]{String.valueOf(deviceId)})) {

            if (cursor != null && cursor.moveToFirst()) {
                result[0] = cursor.getInt(0);
                result[1] = cursor.getInt(1);

                if (result[0] > 0 && result[1] > 0) {
                    AppLogger.d(TAG, String.format("Date range for device %d: min=%d (%s), max=%d (%s), today=%d (%s)",
                            deviceId,
                            result[0], intToLocalDate(result[0]),
                            result[1], intToLocalDate(result[1]),
                            todayInt, today));
                    return result;
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error getting min/max dates", e);
        }

        return null;
    }

    public void resetDatabase() {
        AppLogger.d(TAG, "Resetting paiesque database");

        close();

        File dbFile = new File(targetDbPath);
        if (dbFile.exists()) {
            boolean deleted = dbFile.delete();
            AppLogger.d(TAG, "Database file deletion: " + (deleted ? "successful" : "failed"));

            String[] suffixes = {"-journal", "-wal", "-shm"};
            for (String suffix : suffixes) {
                File relatedFile = new File(targetDbPath + suffix);
                if (relatedFile.exists()) {
                    boolean relatedDeleted = relatedFile.delete();
                    AppLogger.d(TAG, "Related file " + relatedFile.getName() + " deletion: " +
                            (relatedDeleted ? "successful" : "failed"));
                }
            }
        } else {
            AppLogger.d(TAG, "Database file does not exist, nothing to delete");
        }

        this.targetDb = null;
        this.deviceRepository = null;
        this.heartRateRepository = null;
        this.rhrRepository = null;
        this.timestampRepository = null;
        this.databaseStatsRepository = null;
        this.dailyHrvRepository = null;
        this.trimpRepository = null;
        this.hrvRepository = null;

        if (executorService != null && !executorService.isShutdown()) {
            executorService.shutdown();
            try {
                if (!executorService.awaitTermination(5, TimeUnit.SECONDS)) {
                    executorService.shutdownNow();
                }
            } catch (InterruptedException e) {
                executorService.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
        this.executorService = Executors.newFixedThreadPool(3);

        AppLogger.d(TAG, "Paiesque database reset completed");
    }

    public void storeHistoricalRollingPAI(List<Map<String, String>> rollingPAI, int deviceId) {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for storing historical rolling PAI");
            return;
        }
        // This method can be implemented if needed
    }

    public void logDatabaseState(String location) {
        if (targetDb != null) {
            AppLogger.d(TAG, "DB STATE [" + location + "]:" +
                    " db=" + targetDb.hashCode() +
                    " thread=" + Thread.currentThread().getName() +
                    " isOpen=" + targetDb.isOpen() +
                    " inTransaction=" + targetDb.inTransaction());
        } else {
            AppLogger.d(TAG, "DB STATE [" + location + "]: targetDb is NULL");
        }
    }

    // ========== HELPER METHODS ==========

    private LocalDate intToLocalDate(int dateInt) {
        try {
            int year = dateInt / 10000;
            int month = (dateInt % 10000) / 100;
            int day = dateInt % 100;
            return LocalDate.of(year, month, day);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error parsing date: " + dateInt, e);
            return null;
        }
    }

    private int localDateToInt(LocalDate date) {
        return date.getYear() * 10000 + date.getMonthValue() * 100 + date.getDayOfMonth();
    }
}