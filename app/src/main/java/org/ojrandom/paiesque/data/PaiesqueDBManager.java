package org.ojrandom.paiesque.data;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.content.ContentValues;

import org.ojrandom.paiesque.data.database.DatabaseInitializer;
import org.ojrandom.paiesque.data.repositories.DatabaseStatsRepository;
import org.ojrandom.paiesque.data.repositories.DeviceRepository;
import org.ojrandom.paiesque.data.repositories.HeartRateRepository;
import org.ojrandom.paiesque.data.repositories.PaiRepository;
import org.ojrandom.paiesque.data.repositories.RhrRepository;
import org.ojrandom.paiesque.data.repositories.TimestampRepository;
import org.ojrandom.paiesque.data.repositories.DailyHrvRepository;
import org.ojrandom.paiesque.data.repositories.TrimpRepository; // Keep this
import org.ojrandom.paiesque.hrv.HrvResult;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.pai.PAIesqueCalculator;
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
    private PaiRepository paiRepository;
    private RhrRepository rhrRepository;
    private TimestampRepository timestampRepository;
    private DatabaseStatsRepository databaseStatsRepository;
    private DailyHrvRepository dailyHrvRepository;
    private TrimpRepository trimpRepository; // Keep this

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

        // Initialize ALL repositories
        if (deviceRepository == null) {
            deviceRepository = new DeviceRepository(targetDb);
        }
        if (heartRateRepository == null) {
            heartRateRepository = new HeartRateRepository(targetDb);
        }
        if (paiRepository == null) {
            paiRepository = new PaiRepository(targetDb);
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
        // REMOVED: TrainingMetricsRepository initialization

        AppLogger.d(TAG, "All repositories initialized successfully");
    }

    private synchronized void createOrOpenTargetDatabase() {
        try {
            targetDb = SQLiteDatabase.openOrCreateDatabase(targetDbPath, null);
            if (targetDb != null && targetDb.isOpen()) {
                databaseInitializer.createTablesIfNotExist(targetDb);
                databaseInitializer.createIndexes(targetDb);
                initializeRepositories(); // This MUST be called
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
        // SIMPLE CHECK: Just verify database is open and repositories exist
        return targetDb != null && targetDb.isOpen() &&
                deviceRepository != null && heartRateRepository != null;
    }

    private boolean ensureDatabaseForSettings() {
        if (targetDb == null || !targetDb.isOpen()) {
            createOrOpenTargetDatabase();
        }
        return targetDb != null && targetDb.isOpen();
    }

    /**
     * Store daily PAI scores with zone breakdown
     */
    public void storeDailyPAIScoresWithZones(Map<LocalDate, PAIesqueCalculator.DailyPAIResult> dailyPAIResults, int deviceId) {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for storing PAI scores with zones");
            return;
        }
        if (paiRepository != null) {
            paiRepository.storeDailyPAIScoresWithZones(dailyPAIResults, deviceId);
        } else {
            AppLogger.e(TAG, "PAI Repository not initialized");
        }
    }

    /**
     * Store daily TRIMP scores for all methods
     * UPDATED: Now accepts training metrics as well
     */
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

    /**
     * Overloaded method for backward compatibility
     * Store daily TRIMP scores without training metrics
     */
    public void storeDailyTrimpScores(Map<LocalDate, Map<Integer, TrimpCalculator.DailyTrimpResult>> dailyResults, int deviceId) {
        storeDailyTrimpScores(dailyResults, null, deviceId);
    }

    /**
     * Load historical TRIMP scores for a specific method
     */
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

    /**
     * Load TRIMP EWMA values for a specific method
     */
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

    /**
     * Load zone percentages for a specific method
     */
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

    /**
     * Load rolling score zones for a specific method
     */
    public Map<LocalDate, double[]> loadRollingScoreZones(int deviceId, int methodId) {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for loading rolling score zones");
            return new HashMap<>();
        }
        if (trimpRepository != null) {
            return trimpRepository.loadRollingScoreZones(deviceId, methodId);
        } else {
            AppLogger.e(TAG, "TrimpRepository not initialized");
            return new HashMap<>();
        }
    }

    /**
     * Load rolling time sums for a specific method
     */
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

    /**
     * Load polarized scores for a specific method
     */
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

    /**
     * Loads ALL historical PAI scores for a device
     */
    public Map<LocalDate, Double> loadAllDailyPAIScores(int deviceId) {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for loading PAI scores");
            return new HashMap<>();
        }

        Map<LocalDate, Double> dailyPAI = new HashMap<>();

        // Use correct table name and column names
        String sql = "SELECT LOCAL_DATE, PAI_SCORE FROM " + AppConstants.PaiesqueTables.PAI_SCORES + " WHERE DEVICE_ID = ? ORDER BY LOCAL_DATE";

        try (Cursor cursor = targetDb.rawQuery(sql, new String[]{String.valueOf(deviceId)})) {
            if (cursor == null) {
                AppLogger.e(TAG, "Cursor is null for PAI scores query");
                return dailyPAI;
            }

            while (cursor.moveToNext()) {
                try {
                    // Get the date as integer in YYYYMMDD format
                    int dateInt = cursor.getInt(cursor.getColumnIndexOrThrow("LOCAL_DATE"));
                    double paiScore = cursor.getDouble(cursor.getColumnIndexOrThrow("PAI_SCORE"));

                    // Parse integer date (YYYYMMDD) to LocalDate
                    LocalDate date = intToLocalDate(dateInt);
                    if (date != null) {
                        dailyPAI.put(date, paiScore);
                    }
                } catch (Exception e) {
                    AppLogger.w(TAG, "Error parsing PAI score from database for date integer: " +
                            cursor.getInt(cursor.getColumnIndexOrThrow("LOCAL_DATE")), e);
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error loading PAI scores from database", e);
        }

        return dailyPAI;
    }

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

    // ===== Heart Rate Batch Processing =====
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

    /**
     * Gets the last processed local date for PAI calculations
     */
    public int getLastProcessedDateForPAI(int deviceId) {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for getting last processed PAI date");
            return 0;
        }
        if (timestampRepository != null) {
            return timestampRepository.getLastProcessedDateForPAI(deviceId);
        } else {
            AppLogger.e(TAG, "Timestamp Repository not initialized");
            return 0;
        }
    }

    /**
     * Updates the last processed local date for PAI calculations
     */
    public void updateLastProcessedDateForPAI(int deviceId, int localDate) {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for updating last processed PAI date");
            return;
        }
        if (timestampRepository != null) {
            timestampRepository.updateLastProcessedDateForPAI(deviceId, localDate);
        } else {
            AppLogger.e(TAG, "Timestamp Repository not initialized");
        }
    }

    /**
     * Gets the last processed local date for RHR calculations
     */
    public int getLastProcessedDateForRHR(int deviceId) {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for getting last processed RHR date");
            return 0;
        }
        if (timestampRepository != null) {
            return timestampRepository.getLastProcessedDateForRHR(deviceId);
        } else {
            AppLogger.e(TAG, "Timestamp Repository not initialized");
            return 0;
        }
    }

    /**
     * Updates the last processed local date for RHR calculations
     */
    public void updateLastProcessedDateForRHR(int deviceId, int localDate) {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for updating last processed RHR date");
            return;
        }
        if (timestampRepository != null) {
            timestampRepository.updateLastProcessedDateForRHR(deviceId, localDate);
        } else {
            AppLogger.e(TAG, "Timestamp Repository not initialized");
        }
    }

    public void storeHistoricalRollingPAI(List<Map<String, String>> rollingPAI, int deviceId) {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for storing historical rolling PAI");
            return;
        }
        if (paiRepository != null) {
            paiRepository.storeHistoricalRollingPAI(rollingPAI, deviceId);
        } else {
            AppLogger.e(TAG, "PAI Repository not initialized");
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

        // Build query based on deviceId WITH MIN HR FILTER
        String sql;
        String[] selectionArgs;

        if (deviceId == -1) {
            // Use AVERAGE heart rate for duplicate timestamps
            sql = "SELECT MAX(LOCAL_DATE) as LOCAL_DATE, TIMESTAMP, " +
                    "    MAX(HEART_RATE) as HEART_RATE, " +
                    "    MAX(MINUTE_OF_DAY) as MINUTE_OF_DAY " +
                    "FROM " + AppConstants.PaiesqueTables.HEART_RATES + " " +
                    "WHERE LOCAL_DATE >= ? " +
                    "AND HEART_RATE >= ? " +
                    "GROUP BY TIMESTAMP " +  // Group duplicates
                    "ORDER BY TIMESTAMP";
            selectionArgs = new String[]{
                    String.valueOf(sinceLocalDate),
                    String.valueOf(minHeartRate)
            };
        } else {
            // Query for specific device (unchanged)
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

                    if (rowCount <= 5) {
                        AppLogger.d(TAG, "Row " + rowCount + ": date=" + localDateInt + "(" + date + "), " +
                                "timestamp=" + timestamp + ", HR=" + heartRate + ", minute=" + minuteOfDay);
                    }

                    if (!date.equals(currentDate)) {
                        if (currentDate != null && currentRecords != null) {
                            result.put(currentDate, new DailyHeartRates(currentRecords));
                            AppLogger.d(TAG, "Completed day: " + currentDate + " with " + currentRecords.size() + " measurements");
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
                AppLogger.d(TAG, "Completed last day: " + currentDate + " with " + currentRecords.size() + " measurements");
            }

            AppLogger.d(TAG, "Total rows processed with HR filter: " + rowCount);

        } catch (Exception e) {
            AppLogger.e(TAG, "Error reading daily heart rates", e);
        }

        AppLogger.d(TAG, "Retrieved " + result.size() + " days of heart rate data (min HR: " + minHeartRate + ")");
        return result;
    }

    /**
     * EXISTING METHOD: Keep for backward compatibility
     */
    public Map<LocalDate, DailyHeartRates> getDailyHeartRates(int deviceId, int sinceLocalDate) {
        return getDailyHeartRates(deviceId, sinceLocalDate, 40); // Default conservative filter
    }

    private LocalDate intToLocalDate(int dateInt) {
        try {
            int year = dateInt / 10000;
            int month = (dateInt % 10000) / 100;
            int day = dateInt % 100;
            return LocalDate.of(year, month, day);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error parsing date integer: " + dateInt, e);
            return null;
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

    public void resetDatabase() {
        AppLogger.d(TAG, "Resetting paiesque database");

        // Close current connections
        close();

        // Delete the database file
        File dbFile = new File(targetDbPath);
        if (dbFile.exists()) {
            boolean deleted = dbFile.delete();
            AppLogger.d(TAG, "Database file deletion: " + (deleted ? "successful" : "failed"));

            // Also delete related files (journal, wal, etc.)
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

        // Reset state
        this.targetDb = null;
        this.deviceRepository = null;
        this.heartRateRepository = null;
        this.paiRepository = null;
        this.rhrRepository = null;
        this.timestampRepository = null;
        this.databaseStatsRepository = null;
        this.dailyHrvRepository = null;
        this.trimpRepository = null;

        // Recreate executor service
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
     * Get all devices from paiesque.db ONLY
     */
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

    public SQLiteDatabase getWritableDatabase() {
        if (!isDatabaseReady()) {
            createOrOpenTargetDatabase();
        }
        return targetDb;
    }

    /**
     * Get zone data for a specific date
     */
    public Map<String, Double> getZoneDataForDate(int deviceId, LocalDate date) {
        Map<String, Double> zoneData = new HashMap<>();

        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for zone data query");
            return zoneData;
        }

        int dateInt = localDateToInt(date);
        String sql = "SELECT " +
                "PAI_ZONE_50_59, PAI_ZONE_60_69, PAI_ZONE_70_79, " +
                "PAI_ZONE_80_89, PAI_ZONE_90_PLUS " +
                "FROM " + AppConstants.PaiesqueTables.PAI_SCORES + " " +
                "WHERE LOCAL_DATE = ? AND DEVICE_ID = ?";

        try (Cursor cursor = targetDb.rawQuery(sql, new String[]{
                String.valueOf(dateInt), String.valueOf(deviceId)})) {

            if (cursor != null && cursor.moveToFirst()) {
                zoneData.put(PAIesqueCalculator.ZONE_50_59, cursor.getDouble(0));
                zoneData.put(PAIesqueCalculator.ZONE_60_69, cursor.getDouble(1));
                zoneData.put(PAIesqueCalculator.ZONE_70_79, cursor.getDouble(2));
                zoneData.put(PAIesqueCalculator.ZONE_80_89, cursor.getDouble(3));
                zoneData.put(PAIesqueCalculator.ZONE_90_PLUS, cursor.getDouble(4));
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error getting zone data for date: " + date, e);
        }

        return zoneData;
    }

    private int localDateToInt(LocalDate date) {
        return date.getYear() * 10000 + date.getMonthValue() * 100 + date.getDayOfMonth();
    }

    /**
     * Get measured max HR using 95th percentile to exclude outliers
     */
    public int getMeasuredMaxHR() {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for max HR calculation");
            return 0;
        }

        try {
            // Get top 100 heart rates to calculate 95th percentile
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
                // Use 95th percentile (5th element from top 100) to exclude outliers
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

    public String getSetting(String key) {
        // Use ensureDatabaseForSettings() instead of isDatabaseReady()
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
        // Use ensureDatabaseForSettings() instead of isDatabaseReady()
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

    /**
     * Clear all settings from the settings table
     */
    public void clearAllSettings() {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for clearing settings");
            return;
        }

        try {
            // Check if database is writable before attempting delete
            if (targetDb != null && targetDb.isOpen() && !targetDb.isReadOnly()) {
                targetDb.delete(AppConstants.SettingsTables.APP_SETTINGS, null, null);
                AppLogger.i(TAG, "All settings cleared from database");
            } else {
                AppLogger.w(TAG, "Database is not writable, cannot clear settings");
                // Reset the database connection
                resetDatabase();
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error clearing settings", e);
            // If we get a readonly error, reset the database
            if (e instanceof android.database.sqlite.SQLiteReadOnlyDatabaseException) {
                AppLogger.w(TAG, "Database is readonly, resetting database connection");
                resetDatabase();
            }
        }
    }

    // ==================== DAILY HRV METHODS ====================

    /**
     * Load historical daily HRV averages for a device
     */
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

    /**
     * Store daily HRV averages
     */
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

    /**
     * Get last processed date for HRV calculations
     */
    public int getLastProcessedDateForHRV(int deviceId) {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for getting last processed HRV date");
            return 0;
        }
        if (dailyHrvRepository != null) {
            return dailyHrvRepository.getLastProcessedDateForHRV(deviceId);
        } else {
            AppLogger.e(TAG, "DailyHrvRepository not initialized");
            return 0;
        }
    }

    /**
     * Update last processed date for HRV calculations
     */
    public void updateLastProcessedDateForHRV(int deviceId, int localDate) {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for updating last processed HRV date");
            return;
        }
        if (dailyHrvRepository != null) {
            dailyHrvRepository.updateLastProcessedDateForHRV(deviceId, localDate);
        } else {
            AppLogger.e(TAG, "DailyHrvRepository not initialized");
        }
    }

    /**
     * Get daily HRV readings for a device, grouped by day
     */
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

    /**
     * Get daily HRV readings for HRV calculation (respects last processed date)
     */
    public Map<LocalDate, List<HrvReading>> getDailyHRVReadingsForHRV(int deviceId) {
        int lastProcessedDate = getLastProcessedDateForHRV(deviceId);
        return getDailyHRVReadings(deviceId, lastProcessedDate);
    }

    // REMOVED: getTrainingMetricsRepository() method

    /**
     * Get minimum and maximum LOCAL_DATE timestamps for a device
     * Now queries HEART_RATES table to include all dates with heart rate data
     * Returns array [minTimestamp, maxTimestamp] or null if no data
     */
    public int[] getMinMaxDatesForDevice(int deviceId) {
        if (!isDatabaseReady()) {
            AppLogger.e(TAG, "Database not ready for date range query");
            return null;
        }

        int[] result = new int[2];
        String sql;
        LocalDate today = LocalDate.now();
        int todayInt = localDateToInt(today);

        if (deviceId == -1) {
            // For merged view, get min/max from all devices
            sql = "SELECT MIN(LOCAL_DATE), MAX(LOCAL_DATE) FROM " +
                    AppConstants.PaiesqueTables.HEART_RATES;
        } else {
            // For specific device
            sql = "SELECT MIN(LOCAL_DATE), MAX(LOCAL_DATE) FROM " +
                    AppConstants.PaiesqueTables.HEART_RATES +
                    " WHERE DEVICE_ID = ?";
        }

        try (Cursor cursor = deviceId == -1 ?
                targetDb.rawQuery(sql, null) :
                targetDb.rawQuery(sql, new String[]{String.valueOf(deviceId)})) {

            if (cursor != null && cursor.moveToFirst()) {
                result[0] = cursor.getInt(0); // min
                result[1] = cursor.getInt(1); // max

                if (result[0] > 0 && result[1] > 0) {
                    AppLogger.d(TAG, String.format("Date range for device %d (from HEART_RATES): min=%d (%s), max=%d (%s), today=%d (%s)",
                            deviceId,
                            result[0], intToLocalDate(result[0]),
                            result[1], intToLocalDate(result[1]),
                            todayInt, today));
                    return result;
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error getting min/max dates from HEART_RATES", e);
        }

        AppLogger.d(TAG, "No date range found for device " + deviceId);
        return null;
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

    /**
     * Get max TRIMP score for scaling
     */
    public double getMaxTrimpScore(int deviceId, int methodId, int startDate, int endDate) {
        if (!isDatabaseReady() || trimpRepository == null) {
            return 0;
        }
        return trimpRepository.getMaxTrimpScore(deviceId, methodId, startDate, endDate);
    }

    /**
     * Get max rolling score for scaling
     */
    public double getMaxRollingScore(int deviceId, int methodId, int startDate, int endDate) {
        if (!isDatabaseReady() || trimpRepository == null) {
            return 0;
        }
        return trimpRepository.getMaxRollingScore(deviceId, methodId, startDate, endDate);
    }

    /**
     * Get max rolling hours for scaling
     */
    public double getMaxRollingHours(int deviceId, int methodId, int startDate, int endDate) {
        if (!isDatabaseReady() || trimpRepository == null) {
            return 0;
        }
        return trimpRepository.getMaxRollingHours(deviceId, methodId, startDate, endDate);
    }

    /**
     * Get max ACWR value for scaling
     */
    public double getMaxAcwrValue(int deviceId, int methodId, int startDate, int endDate) {
        if (!isDatabaseReady() || trimpRepository == null) {
            return 0;
        }
        return trimpRepository.getMaxAcwrValue(deviceId, methodId, startDate, endDate);
    }
}