package org.ojrandom.paiesque.managers;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.data.DatabaseInitializer;
import org.ojrandom.paiesque.data.models.DailyHeartRates;
import org.ojrandom.paiesque.data.models.DeviceInfo;
import org.ojrandom.paiesque.data.models.HrvReading;
import org.ojrandom.paiesque.data.repositories.DailyHrvRepository;
import org.ojrandom.paiesque.data.repositories.DatabaseStatsRepository;
import org.ojrandom.paiesque.data.repositories.DeviceRepository;
import org.ojrandom.paiesque.data.repositories.HeartRateRepository;
import org.ojrandom.paiesque.data.repositories.HrvRepository;
import org.ojrandom.paiesque.data.repositories.RhrRepository;
import org.ojrandom.paiesque.data.repositories.TimestampRepository;
import org.ojrandom.paiesque.data.repositories.TrimpRepository;
import org.ojrandom.paiesque.calculation.recovery.models.HrvResult;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.calculation.trimp.TrimpCalculator;
import org.ojrandom.paiesque.calculation.recovery.models.RhrResult;
import org.ojrandom.paiesque.logging.QueryLogger;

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
            timestampRepository = new TimestampRepository(targetDb, this);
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
                    "FROM " + AppConstants.Tables.HRV_SAMPLES + " " +
                    "WHERE LOCAL_DATE >= ? " +
                    "ORDER BY LOCAL_DATE, TIMESTAMP";
            selectionArgs = new String[]{String.valueOf(sinceLocalDate)};
        } else {
            sql = "SELECT LOCAL_DATE, TIMESTAMP, HRV_VALUE, MINUTE_OF_DAY " +
                    "FROM " + AppConstants.Tables.HRV_SAMPLES + " " +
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

    public synchronized Map<LocalDate, DailyHeartRates> getDailyHeartRatesForRHR(int deviceId, int sinceLocalDate, int upperBound) {
        Map<LocalDate, DailyHeartRates> result = new TreeMap<>();
        int totalRows = 0;

        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for getting daily heart rates");
            return result;
        }

        // Summary query with timing
        long summaryStart = System.currentTimeMillis();
        String summarySql = "SELECT MIN(LOCAL_DATE), MAX(LOCAL_DATE), COUNT(DISTINCT LOCAL_DATE), COUNT(*) " +
                "FROM " + AppConstants.Tables.HEART_RATE_SAMPLES + " " +
                "WHERE DEVICE_ID = ? AND HEART_RATE < ? AND LOCAL_DATE >= ?";

        try (Cursor summaryCursor = targetDb.rawQuery(summarySql,
                new String[]{String.valueOf(deviceId), String.valueOf(upperBound), String.valueOf(sinceLocalDate)})) {

            if (summaryCursor.moveToFirst()) {
                int minDate = summaryCursor.getInt(0);
                int maxDate = summaryCursor.getInt(1);
                int dayCount = summaryCursor.getInt(2);
                int totalReadings = summaryCursor.getInt(3);

                QueryLogger.logSummary(TAG, String.format("Heart rate data for RHR (device %d)", deviceId),
                        String.format("%d days from %s to %s, %d readings (max HR: %d)",
                                dayCount, intToLocalDate(minDate), intToLocalDate(maxDate), totalReadings, upperBound));
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Summary query failed", e);
        }

        // Main data query
        String sql;
        String[] selectionArgs;

        if (deviceId == -1) {
            sql = "SELECT LOCAL_DATE, TIMESTAMP, HEART_RATE, MINUTE_OF_DAY " +
                    "FROM " + AppConstants.Tables.HEART_RATE_SAMPLES + " " +
                    "WHERE LOCAL_DATE >= ? AND HEART_RATE < ? " +
                    "ORDER BY LOCAL_DATE, TIMESTAMP";
            selectionArgs = new String[]{String.valueOf(sinceLocalDate), String.valueOf(upperBound)};
        } else {
            sql = "SELECT LOCAL_DATE, TIMESTAMP, HEART_RATE, MINUTE_OF_DAY " +
                    "FROM " + AppConstants.Tables.HEART_RATE_SAMPLES + " " +
                    "WHERE DEVICE_ID = ? AND LOCAL_DATE >= ? AND HEART_RATE < ? " +
                    "ORDER BY LOCAL_DATE, TIMESTAMP";
            selectionArgs = new String[]{String.valueOf(deviceId), String.valueOf(sinceLocalDate), String.valueOf(upperBound)};
        }

        long queryStart = System.currentTimeMillis();

        try (Cursor cursor = targetDb.rawQuery(sql, selectionArgs)) {
            QueryLogger.logQuery(TAG, sql, selectionArgs, queryStart, cursor);

            if (cursor == null) {
                AppLogger.e(TAG, "Cursor is null for heart rates query");
                return result;
            }

            LocalDate currentDate = null;
            List<DailyHeartRates.HeartRateRecord> currentRecords = null;

            while (cursor.moveToNext()) {
                totalRows++;
                try {
                    int localDateInt = cursor.getInt(0);
                    LocalDate date = intToLocalDate(localDateInt);
                    if (date == null) continue;

                    long timestamp = cursor.getLong(1);
                    int heartRate = cursor.getInt(2);
                    int minuteOfDay = cursor.getInt(3);

                    if (!date.equals(currentDate)) {
                        if (currentDate != null && currentRecords != null) {
                            result.put(currentDate, new DailyHeartRates(currentRecords));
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
            }

        } catch (Exception e) {
            AppLogger.e(TAG, "Error reading daily heart rates", e);
        }

        return result;
    }

    public synchronized Map<LocalDate, DailyHeartRates> getDailyHeartRates(int deviceId, int sinceLocalDate, int minHeartRate) {
        Map<LocalDate, DailyHeartRates> result = new TreeMap<>();
        int totalRows = 0;

        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for getting daily heart rates");
            return result;
        }

        // Summary query with timing
        long summaryStart = System.currentTimeMillis();
        String summarySql = "SELECT MIN(LOCAL_DATE), MAX(LOCAL_DATE), COUNT(DISTINCT LOCAL_DATE), COUNT(*) " +
                "FROM " + AppConstants.Tables.HEART_RATE_SAMPLES + " " +
                "WHERE DEVICE_ID = ? AND HEART_RATE >= ? AND LOCAL_DATE >= ?";

        try (Cursor summaryCursor = targetDb.rawQuery(summarySql,
                new String[]{String.valueOf(deviceId), String.valueOf(minHeartRate), String.valueOf(sinceLocalDate)})) {

            if (summaryCursor.moveToFirst()) {
                int minDate = summaryCursor.getInt(0);
                int maxDate = summaryCursor.getInt(1);
                int dayCount = summaryCursor.getInt(2);
                int totalReadings = summaryCursor.getInt(3);

                QueryLogger.logSummary(TAG, String.format("Heart rate data for device %d", deviceId),
                        String.format("%d days from %s to %s, %d readings (min HR: %d)",
                                dayCount, intToLocalDate(minDate), intToLocalDate(maxDate), totalReadings, minHeartRate));
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Summary query failed", e);
        }

        // Main data query with timing
        String sql;
        String[] selectionArgs;

        if (deviceId == -1) {
            sql = "SELECT LOCAL_DATE, TIMESTAMP, HEART_RATE, MINUTE_OF_DAY " +
                    "FROM " + AppConstants.Tables.HEART_RATE_SAMPLES + " " +
                    "WHERE LOCAL_DATE >= ? AND HEART_RATE >= ? " +
                    "ORDER BY LOCAL_DATE, TIMESTAMP";
            selectionArgs = new String[]{String.valueOf(sinceLocalDate), String.valueOf(minHeartRate)};
        } else {
            sql = "SELECT LOCAL_DATE, TIMESTAMP, HEART_RATE, MINUTE_OF_DAY " +
                    "FROM " + AppConstants.Tables.HEART_RATE_SAMPLES + " " +
                    "WHERE DEVICE_ID = ? AND LOCAL_DATE >= ? AND HEART_RATE >= ? " +
                    "ORDER BY LOCAL_DATE, TIMESTAMP";
            selectionArgs = new String[]{String.valueOf(deviceId), String.valueOf(sinceLocalDate), String.valueOf(minHeartRate)};
        }

        long queryStart = System.currentTimeMillis();

        try (Cursor cursor = targetDb.rawQuery(sql, selectionArgs)) {
            QueryLogger.logQuery(TAG, sql, selectionArgs, queryStart, cursor);

            if (cursor == null) {
                AppLogger.e(TAG, "Cursor is null for heart rates query");
                return result;
            }

            LocalDate currentDate = null;
            List<DailyHeartRates.HeartRateRecord> currentRecords = null;
            Map<LocalDate, Integer> dateReadingCounts = new HashMap<>();

            while (cursor.moveToNext()) {
                totalRows++;
                try {
                    int localDateInt = cursor.getInt(0);
                    LocalDate date = intToLocalDate(localDateInt);
                    if (date == null) continue;

                    long timestamp = cursor.getLong(1);
                    int heartRate = cursor.getInt(2);
                    int minuteOfDay = cursor.getInt(3);

                    dateReadingCounts.put(date, dateReadingCounts.getOrDefault(date, 0) + 1);

                    if (!date.equals(currentDate)) {
                        if (currentDate != null && currentRecords != null) {
                            result.put(currentDate, new DailyHeartRates(currentRecords));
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
            }

            for (Map.Entry<LocalDate, Integer> entry : dateReadingCounts.entrySet()) {
                if (entry.getValue() < 10) {
                    AppLogger.d(TAG, String.format("Low reading count: %s has only %d readings (may affect calculation accuracy)",
                            entry.getKey(), entry.getValue()));
                }
            }

        } catch (Exception e) {
            AppLogger.e(TAG, "Error reading daily heart rates", e);
        }

        return result;
    }

    @Deprecated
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
                AppConstants.Columns.PACKAGE_NAME +
                " FROM " + AppConstants.Tables.DEVICES +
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

                    devices.add(new DeviceInfo(
                            id, name, manufacturer, model, type, packageName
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
            cursor = targetDb.query(AppConstants.Tables.APP_PREFERENCES,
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

            targetDb.insertWithOnConflict(AppConstants.Tables.APP_PREFERENCES, null, values,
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
                targetDb.delete(AppConstants.Tables.APP_PREFERENCES, null, null);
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
            String sql = "SELECT HEART_RATE FROM " + AppConstants.Tables.HEART_RATE_SAMPLES +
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
        String[] args;
        if (deviceId == -1) {
            sql = "SELECT MIN(LOCAL_DATE), MAX(LOCAL_DATE) FROM " +
                    AppConstants.Tables.HEART_RATE_SAMPLES;
            args = new String[0];
        } else {
            sql = "SELECT MIN(LOCAL_DATE), MAX(LOCAL_DATE) FROM " +
                    AppConstants.Tables.HEART_RATE_SAMPLES +
                    " WHERE DEVICE_ID = ?";
            args = new String[]{String.valueOf(deviceId)};
        }

        long startTime = System.currentTimeMillis();

        try (Cursor cursor = deviceId == -1 ?
                targetDb.rawQuery(sql, null) :
                targetDb.rawQuery(sql, new String[]{String.valueOf(deviceId)})) {

            QueryLogger.logQuery(TAG, sql, args, startTime, cursor);

            if (cursor != null && cursor.moveToFirst()) {
                result[0] = cursor.getInt(0);
                result[1] = cursor.getInt(1);

                if (result[0] > 0 && result[1] > 0) {
                    QueryLogger.logSummary(TAG, String.format("Date range for device %d", deviceId),
                            String.format("min=%s, max=%s", intToLocalDate(result[0]), intToLocalDate(result[1])));
                    return result;
                } else {
                    AppLogger.d(TAG, "No date range found for device " + deviceId);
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

    /**
     * Count heart rate samples in a time range for a device
     */
    public int countHeartRateSamples(int deviceId, long startTimestampSeconds, long endTimestampSeconds) {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for counting heart rate samples");
            return 0;
        }

        String sql = "SELECT COUNT(*) FROM " + AppConstants.Tables.HEART_RATE_SAMPLES +
                " WHERE DEVICE_ID = ? AND TIMESTAMP BETWEEN ? AND ?";

        try (Cursor cursor = targetDb.rawQuery(sql, new String[]{
                String.valueOf(deviceId),
                String.valueOf(startTimestampSeconds),
                String.valueOf(endTimestampSeconds)
        })) {
            if (cursor != null && cursor.moveToFirst()) {
                return cursor.getInt(0);
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error counting heart rate samples", e);
        }
        return 0;
    }

    /**
     * Delete heart rate samples in a time range for a device
     * @return Number of deleted samples
     */
    public int deleteHeartRateSamples(int deviceId, long startTimestampSeconds, long endTimestampSeconds) {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for deleting heart rate samples");
            return 0;
        }

        try {
            String sql = "DELETE FROM " + AppConstants.Tables.HEART_RATE_SAMPLES +
                    " WHERE DEVICE_ID = ? AND TIMESTAMP BETWEEN ? AND ?";

            android.database.sqlite.SQLiteStatement stmt = targetDb.compileStatement(sql);
            stmt.bindLong(1, deviceId);
            stmt.bindLong(2, startTimestampSeconds);
            stmt.bindLong(3, endTimestampSeconds);

            int deleted = stmt.executeUpdateDelete();
            stmt.close();

            AppLogger.i(TAG, "Deleted " + deleted + " heart rate samples for device " + deviceId +
                    " between " + startTimestampSeconds + " and " + endTimestampSeconds);

            return deleted;
        } catch (Exception e) {
            AppLogger.e(TAG, "Error deleting heart rate samples", e);
            return 0;
        }
    }

    public void storeHistoricalRollingPAI(List<Map<String, String>> rollingPAI, int deviceId) {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for storing historical rolling PAI");
            return;
        }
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
        if (dateInt <= 0) {
            AppLogger.w(TAG, "Attempted to parse invalid date: " + dateInt);
            return null;
        }
        try {
            int year = dateInt / 10000;
            int month = (dateInt % 10000) / 100;
            int day = dateInt % 100;

            if (month < 1 || month > 12 || day < 1 || day > 31) {
                AppLogger.w(TAG, "Invalid date components: " + year + "-" + month + "-" + day);
                return null;
            }

            return LocalDate.of(year, month, day);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error parsing date: " + dateInt, e);
            return null;
        }
    }

    private int localDateToInt(LocalDate date) {
        return date.getYear() * 10000 + date.getMonthValue() * 100 + date.getDayOfMonth();
    }

    // ========== CALLBACK INTERFACES ==========

    /**
     * Callback for streaming daily heart rate data one day at a time.
     */
    public interface DailyHeartRateCallback {
        /**
         * Called for each day that has heart rate data.
         * @param date The date
         * @param dayData The heart rate records for this day
         */
        void onDay(LocalDate date, DailyHeartRates dayData);
    }

    /**
     * Callback for streaming daily HRV readings one day at a time.
     */
    public interface DailyHrvCallback {
        /**
         * Called for each day that has HRV data.
         * @param date The date
         * @param readings The HRV readings for this day
         */
        void onDay(LocalDate date, List<HrvReading> readings);
    }

// ========== STREAMING METHODS ==========

    /**
     * Stream daily heart rate records for TRIMP calculation.
     * Processes one day at a time to minimize memory usage.
     *
     * @param deviceId Device ID (-1 for all devices)
     * @param sinceLocalDate Only include dates >= this value (0 for all data)
     * @param minHeartRate Minimum heart rate to include
     * @param callback Called for each day with data
     * @return Total number of days streamed
     */
    public synchronized int streamDailyHeartRates(int deviceId, int sinceLocalDate,
                                                  int minHeartRate,
                                                  DailyHeartRateCallback callback) {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for streaming daily heart rates");
            return 0;
        }

        int daysStreamed = 0;
        int totalReadings = 0;

        String sql;
        String[] selectionArgs;

        if (deviceId == -1) {
            sql = "SELECT LOCAL_DATE, TIMESTAMP, HEART_RATE, MINUTE_OF_DAY " +
                    "FROM " + AppConstants.Tables.HEART_RATE_SAMPLES + " " +
                    "WHERE LOCAL_DATE >= ? AND HEART_RATE >= ? " +
                    "ORDER BY LOCAL_DATE, TIMESTAMP";
            selectionArgs = new String[]{String.valueOf(sinceLocalDate), String.valueOf(minHeartRate)};
        } else {
            sql = "SELECT LOCAL_DATE, TIMESTAMP, HEART_RATE, MINUTE_OF_DAY " +
                    "FROM " + AppConstants.Tables.HEART_RATE_SAMPLES + " " +
                    "WHERE DEVICE_ID = ? AND LOCAL_DATE >= ? AND HEART_RATE >= ? " +
                    "ORDER BY LOCAL_DATE, TIMESTAMP";
            selectionArgs = new String[]{String.valueOf(deviceId), String.valueOf(sinceLocalDate), String.valueOf(minHeartRate)};
        }

        AppLogger.d(TAG, String.format("streamDailyHeartRates: device=%d, sinceDate=%d, minHR=%d",
                deviceId, sinceLocalDate, minHeartRate));

        try (Cursor cursor = targetDb.rawQuery(sql, selectionArgs)) {
            if (cursor == null) {
                AppLogger.e(TAG, "Cursor is null for heart rates query");
                return 0;
            }

            LocalDate currentDate = null;
            List<DailyHeartRates.HeartRateRecord> currentRecords = new ArrayList<>();

            while (cursor.moveToNext()) {
                try {
                    int localDateInt = cursor.getInt(0);
                    LocalDate date = intToLocalDate(localDateInt);
                    if (date == null) continue;

                    long timestamp = cursor.getLong(1);
                    int heartRate = cursor.getInt(2);
                    int minuteOfDay = cursor.getInt(3);

                    if (!date.equals(currentDate)) {
                        // Process the completed day
                        if (currentDate != null && !currentRecords.isEmpty()) {
                            callback.onDay(currentDate, new DailyHeartRates(new ArrayList<>(currentRecords)));
                            daysStreamed++;
                            totalReadings += currentRecords.size();
                            currentRecords.clear();
                        }
                        currentDate = date;
                    }

                    currentRecords.add(new DailyHeartRates.HeartRateRecord(timestamp, heartRate, minuteOfDay));

                } catch (Exception e) {
                    AppLogger.w(TAG, "Error parsing heart rate record", e);
                }
            }

            // Process the final day
            if (currentDate != null && !currentRecords.isEmpty()) {
                callback.onDay(currentDate, new DailyHeartRates(new ArrayList<>(currentRecords)));
                daysStreamed++;
                totalReadings += currentRecords.size();
            }

            AppLogger.d(TAG, String.format("Streamed %d days with %d total readings for device %d",
                    daysStreamed, totalReadings, deviceId));

        } catch (Exception e) {
            AppLogger.e(TAG, "Error streaming daily heart rates", e);
        }

        return daysStreamed;
    }

    /**
     * Stream daily heart rate records for RHR calculation.
     * Uses upper bound filter (only HR <= upperBound) to reduce data volume.
     *
     * @param deviceId Device ID (-1 for all devices)
     * @param sinceLocalDate Only include dates >= this value (0 for all data)
     * @param upperBound Maximum heart rate to include (RHR upper bound)
     * @param callback Called for each day with data
     * @return Total number of days streamed
     */
    public synchronized int streamDailyHeartRatesForRHR(int deviceId, int sinceLocalDate,
                                                        int upperBound,
                                                        DailyHeartRateCallback callback) {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for streaming RHR heart rates");
            return 0;
        }

        int daysStreamed = 0;
        int totalReadings = 0;

        String sql;
        String[] selectionArgs;

        if (deviceId == -1) {
            sql = "SELECT LOCAL_DATE, TIMESTAMP, HEART_RATE, MINUTE_OF_DAY " +
                    "FROM " + AppConstants.Tables.HEART_RATE_SAMPLES + " " +
                    "WHERE LOCAL_DATE >= ? AND HEART_RATE <= ? " +
                    "ORDER BY LOCAL_DATE, TIMESTAMP";
            selectionArgs = new String[]{String.valueOf(sinceLocalDate), String.valueOf(upperBound)};
        } else {
            sql = "SELECT LOCAL_DATE, TIMESTAMP, HEART_RATE, MINUTE_OF_DAY " +
                    "FROM " + AppConstants.Tables.HEART_RATE_SAMPLES + " " +
                    "WHERE DEVICE_ID = ? AND LOCAL_DATE >= ? AND HEART_RATE <= ? " +
                    "ORDER BY LOCAL_DATE, TIMESTAMP";
            selectionArgs = new String[]{String.valueOf(deviceId), String.valueOf(sinceLocalDate), String.valueOf(upperBound)};
        }

        AppLogger.d(TAG, String.format("streamDailyHeartRatesForRHR: device=%d, sinceDate=%d, upperBound=%d",
                deviceId, sinceLocalDate, upperBound));

        try (Cursor cursor = targetDb.rawQuery(sql, selectionArgs)) {
            if (cursor == null) {
                AppLogger.e(TAG, "Cursor is null for RHR heart rates query");
                return 0;
            }

            LocalDate currentDate = null;
            List<DailyHeartRates.HeartRateRecord> currentRecords = new ArrayList<>();

            while (cursor.moveToNext()) {
                try {
                    int localDateInt = cursor.getInt(0);
                    LocalDate date = intToLocalDate(localDateInt);
                    if (date == null) continue;

                    long timestamp = cursor.getLong(1);
                    int heartRate = cursor.getInt(2);
                    int minuteOfDay = cursor.getInt(3);

                    if (!date.equals(currentDate)) {
                        // Process the completed day
                        if (currentDate != null && !currentRecords.isEmpty()) {
                            callback.onDay(currentDate, new DailyHeartRates(new ArrayList<>(currentRecords)));
                            daysStreamed++;
                            totalReadings += currentRecords.size();
                            currentRecords.clear();
                        }
                        currentDate = date;
                    }

                    currentRecords.add(new DailyHeartRates.HeartRateRecord(timestamp, heartRate, minuteOfDay));

                } catch (Exception e) {
                    AppLogger.w(TAG, "Error parsing RHR heart rate record", e);
                }
            }

            // Process the final day
            if (currentDate != null && !currentRecords.isEmpty()) {
                callback.onDay(currentDate, new DailyHeartRates(new ArrayList<>(currentRecords)));
                daysStreamed++;
                totalReadings += currentRecords.size();
            }

            AppLogger.d(TAG, String.format("Streamed %d RHR days with %d total readings for device %d",
                    daysStreamed, totalReadings, deviceId));

        } catch (Exception e) {
            AppLogger.e(TAG, "Error streaming RHR daily heart rates", e);
        }

        return daysStreamed;
    }

    /**
     * Stream daily HRV readings for HRV calculation.
     *
     * @param deviceId Device ID (-1 for all devices)
     * @param sinceLocalDate Only include dates >= this value (0 for all data)
     * @param callback Called for each day with data
     * @return Total number of days streamed
     */
    public synchronized int streamDailyHRVReadings(int deviceId, int sinceLocalDate,
                                                   DailyHrvCallback callback) {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for streaming HRV readings");
            return 0;
        }

        int daysStreamed = 0;
        int totalReadings = 0;

        String sql;
        String[] selectionArgs;

        if (deviceId == -1) {
            sql = "SELECT LOCAL_DATE, TIMESTAMP, HRV_VALUE, MINUTE_OF_DAY " +
                    "FROM " + AppConstants.Tables.HRV_SAMPLES + " " +
                    "WHERE LOCAL_DATE >= ? " +
                    "ORDER BY LOCAL_DATE, TIMESTAMP";
            selectionArgs = new String[]{String.valueOf(sinceLocalDate)};
        } else {
            sql = "SELECT LOCAL_DATE, TIMESTAMP, HRV_VALUE, MINUTE_OF_DAY " +
                    "FROM " + AppConstants.Tables.HRV_SAMPLES + " " +
                    "WHERE DEVICE_ID = ? AND LOCAL_DATE >= ? " +
                    "ORDER BY LOCAL_DATE, TIMESTAMP";
            selectionArgs = new String[]{String.valueOf(deviceId), String.valueOf(sinceLocalDate)};
        }

        AppLogger.d(TAG, String.format("streamDailyHRVReadings: device=%d, sinceDate=%d",
                deviceId, sinceLocalDate));

        try (Cursor cursor = targetDb.rawQuery(sql, selectionArgs)) {
            if (cursor == null) {
                AppLogger.e(TAG, "Cursor is null for HRV readings query");
                return 0;
            }

            LocalDate currentDate = null;
            List<HrvReading> currentReadings = new ArrayList<>();

            while (cursor.moveToNext()) {
                try {
                    int localDateInt = cursor.getInt(0);
                    LocalDate date = intToLocalDate(localDateInt);
                    if (date == null) continue;

                    long timestamp = cursor.getLong(1);
                    int hrvValue = cursor.getInt(2);
                    int minuteOfDay = cursor.getInt(3);

                    if (!date.equals(currentDate)) {
                        // Process the completed day
                        if (currentDate != null && !currentReadings.isEmpty()) {
                            callback.onDay(currentDate, new ArrayList<>(currentReadings));
                            daysStreamed++;
                            totalReadings += currentReadings.size();
                            currentReadings.clear();
                        }
                        currentDate = date;
                    }

                    currentReadings.add(new HrvReading(timestamp, hrvValue, minuteOfDay));

                } catch (Exception e) {
                    AppLogger.w(TAG, "Error parsing HRV reading", e);
                }
            }

            // Process the final day
            if (currentDate != null && !currentReadings.isEmpty()) {
                callback.onDay(currentDate, new ArrayList<>(currentReadings));
                daysStreamed++;
                totalReadings += currentReadings.size();
            }

            AppLogger.d(TAG, String.format("Streamed %d HRV days with %d total readings for device %d",
                    daysStreamed, totalReadings, deviceId));

        } catch (Exception e) {
            AppLogger.e(TAG, "Error streaming HRV readings", e);
        }

        return daysStreamed;
    }
}