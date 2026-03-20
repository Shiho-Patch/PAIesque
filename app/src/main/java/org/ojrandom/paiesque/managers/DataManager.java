package org.ojrandom.paiesque.managers;

import android.content.Context;
import android.net.Uri;

import androidx.health.connect.client.records.HeartRateRecord;
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.data.healthconnect.HealthConnectDataSource;
import org.ojrandom.paiesque.data.healthconnect.HealthConnectHelper;
import org.ojrandom.paiesque.data.models.DailyHeartRates;
import org.ojrandom.paiesque.data.models.HRPoint;
import org.ojrandom.paiesque.data.models.HrvReading;
import org.ojrandom.paiesque.data.repositories.DeviceRepository;
import org.ojrandom.paiesque.data.repositories.HeartRateRepository;
import org.ojrandom.paiesque.data.repositories.HrvRepository;
import org.ojrandom.paiesque.data.repositories.DailyHrvRepository;
import org.ojrandom.paiesque.data.repositories.RhrRepository;
import org.ojrandom.paiesque.data.repositories.TimestampRepository;
import org.ojrandom.paiesque.data.repositories.TrimpRepository;
import org.ojrandom.paiesque.calculation.recovery.models.HrvResult;
import org.ojrandom.paiesque.calculation.recovery.HrvService;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.calculation.trimp.TrimpCalculator;
import org.ojrandom.paiesque.calculation.recovery.RHRService;
import org.ojrandom.paiesque.calculation.recovery.rhr.RHRSummary;
import org.ojrandom.paiesque.calculation.recovery.rhr.RHRSummaryCalculator;
import org.ojrandom.paiesque.calculation.recovery.models.RhrResult;
import org.ojrandom.paiesque.calculation.trimp.TrainingMetricsCalculator;
import org.ojrandom.paiesque.logging.PerformanceTracker;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;

public class DataManager {
    private static final String TAG = "DataManager";
    private static volatile DataManager instance;

    private final Context appContext;
    private final PaiesqueDBManager paiesqueDBManager;
    private final SettingsManager settingsManager;
    private final ExecutorService backgroundExecutor;

    // Health Connect data source
    private HealthConnectDataSource healthConnectDataSource;

    // Private constructor for singleton
    private DataManager(Context context) {
        this.appContext = context.getApplicationContext();
        this.paiesqueDBManager = new PaiesqueDBManager(appContext);
        this.settingsManager = new SettingsManager(appContext, paiesqueDBManager);
        this.healthConnectDataSource = new HealthConnectDataSource(appContext);
        this.backgroundExecutor = Executors.newSingleThreadExecutor();

        AppLogger.d(TAG, "DataManager initialized");
    }

    public static DataManager getInstance(Context context) {
        if (instance == null) {
            synchronized (DataManager.class) {
                if (instance == null) {
                    instance = new DataManager(context);
                }
            }
        }
        return instance;
    }

    public interface DatabaseProgressListener {
        void onProgress(String status);

        void onComplete(boolean success);

        void onError(String errorMessage);
    }

    /**
     * Initialize from Health Connect - ALL database work on background thread
     */
    public synchronized boolean initializeFromHealthConnect(DatabaseProgressListener listener) {
        PerformanceTracker perf = new PerformanceTracker(TAG, "HealthConnect sync");
        AppLogger.i(TAG, "=== Health Connect import started ===");

        final DatabaseProgressListener finalListener = listener;

        backgroundExecutor.execute(() -> {
            boolean hasError = false;
            String errorMessage = null;
            int deviceCount = 0;
            int heartRateCount = 0;
            int hrvCount = 0;

            try {
                runOnUiThread(() -> {
                    if (finalListener != null)
                        finalListener.onProgress("Checking Health Connect...");
                });

                if (!healthConnectDataSource.isHealthConnectAvailable()) {
                    String error = "Health Connect is not available on this device";
                    AppLogger.i(TAG, error);
                    runOnUiThread(() -> {
                        if (finalListener != null) {
                            finalListener.onError(error);
                            finalListener.onComplete(false);
                        }
                    });
                    return;
                }

                // Check if we have heart rate permission before proceeding
                HealthConnectHelper.PermissionStatus status = healthConnectDataSource.getPermissionStatus();
                if (status == HealthConnectHelper.PermissionStatus.NOT_GRANTED) {
                    AppLogger.i(TAG, "No heart rate permission granted, skipping Health Connect sync");
                    runOnUiThread(() -> {
                        if (finalListener != null) {
                            finalListener.onComplete(paiesqueDBManager.isPaiesqueDbAvailable());
                        }
                    });
                    return;
                }

                runOnUiThread(() -> {
                    if (finalListener != null)
                        finalListener.onProgress("Reading heart rate data...");
                });

                String lastSyncStr = settingsManager.getStringSetting("health_connect_last_sync", "0");
                long lastSync = Long.parseLong(lastSyncStr);
                boolean isFirstImport = (lastSync == 0);

                AppLogger.i(TAG, "Last sync: " + (isFirstImport ? "FIRST IMPORT" : "since " + lastSync));

                List<HeartRateRecord> heartRateRecords;
                if (isFirstImport) {
                    heartRateRecords = healthConnectDataSource.readAllHeartRateRecords();
                } else {
                    heartRateRecords = healthConnectDataSource.readHeartRateRecordsSince(lastSync);
                }

                // ========== HEART RATE PROCESSING ==========
                if (heartRateRecords != null && !heartRateRecords.isEmpty()) {
                    int finalHeartRateCount = heartRateRecords.size();
                    heartRateCount = finalHeartRateCount;
                    AppLogger.i(TAG, "Read " + heartRateCount + " heart rate records from Health Connect");

                    runOnUiThread(() -> {
                        if (finalListener != null)
                            finalListener.onProgress("Processing devices from heart rate data...");
                    });

                    Map<String, HealthConnectHelper.HealthConnectDevice> healthConnectDevices =
                            healthConnectDataSource.extractDevicesFromRecords(heartRateRecords);

                    if (healthConnectDevices != null && !healthConnectDevices.isEmpty()) {
                        deviceCount = healthConnectDevices.size();
                        initializeDevicesFromHealthConnect(healthConnectDevices);

                        DeviceRepository deviceRepo = paiesqueDBManager.getDeviceRepository();
                        if (deviceRepo == null) {
                            AppLogger.e(TAG, "DeviceRepository not available");
                            return;
                        }
                        Map<String, Long> deviceIdMap = deviceRepo.getDeviceIdMapping(healthConnectDevices);

                        if (deviceIdMap != null && !deviceIdMap.isEmpty()) {
                            runOnUiThread(() -> {
                                if (finalListener != null)
                                    finalListener.onProgress("Processing " + finalHeartRateCount + " heart rate records...");
                            });

                            Map<String, List<HealthConnectHelper.HeartRateSample>> heartRateBatches =
                                    healthConnectDataSource.prepareHeartRateBatches(heartRateRecords, healthConnectDevices);

                            if (heartRateBatches != null && !heartRateBatches.isEmpty()) {
                                Map<Long, List<Object[]>> deviceBatches = new HashMap<>();
                                Map<Long, String> deviceNames = new HashMap<>();

                                for (Map.Entry<String, List<HealthConnectHelper.HeartRateSample>> entry : heartRateBatches.entrySet()) {
                                    String deviceIdentifier = entry.getKey();
                                    Long deviceId = deviceIdMap.get(deviceIdentifier);

                                    if (deviceId != null) {
                                        List<HealthConnectHelper.HeartRateSample> samples = entry.getValue();

                                        List<Object[]> batchData = new ArrayList<>();
                                        for (HealthConnectHelper.HeartRateSample sample : samples) {
                                            long timestamp = sample.getTimestamp();
                                            int heartRate = sample.getHeartRate();

                                            Instant instant = Instant.ofEpochMilli(timestamp);
                                            ZonedDateTime zdt = instant.atZone(ZoneId.systemDefault());
                                            int localDate = zdt.getYear() * 10000 + zdt.getMonthValue() * 100 + zdt.getDayOfMonth();
                                            int minuteOfDay = zdt.getHour() * 60 + zdt.getMinute();

                                            batchData.add(new Object[]{
                                                    timestamp,
                                                    deviceId,
                                                    heartRate,
                                                    localDate,
                                                    minuteOfDay
                                            });
                                        }
                                        deviceBatches.put(deviceId, batchData);

                                        HealthConnectHelper.HealthConnectDevice deviceInfo = healthConnectDevices.get(deviceIdentifier);
                                        deviceNames.put(deviceId, deviceInfo != null ? deviceInfo.getModel() : "Unknown Device");
                                    }
                                }

                                if (!deviceBatches.isEmpty()) {
                                    runOnUiThread(() -> {
                                        if (finalListener != null)
                                            finalListener.onProgress("Storing heart rate data...");
                                    });

                                    paiesqueDBManager.getWritableDatabase().beginTransaction();
                                    try {
                                        HeartRateRepository heartRateRepo = paiesqueDBManager.getHeartRateRepository();
                                        if (heartRateRepo == null) {
                                            AppLogger.e(TAG, "HeartRateRepository not available");
                                            return;
                                        }
                                        int heartRateInserted = heartRateRepo.processHeartRateBatches(deviceBatches, deviceNames);
                                        paiesqueDBManager.getWritableDatabase().setTransactionSuccessful();

                                        AppLogger.i(TAG, "Stored " + heartRateInserted + " heart rate records");

                                    } finally {
                                        try {
                                            if (paiesqueDBManager.getWritableDatabase().inTransaction()) {
                                                paiesqueDBManager.getWritableDatabase().endTransaction();
                                            }
                                        } catch (Exception e) {
                                            AppLogger.e(TAG, "Error ending heart rate transaction", e);
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    AppLogger.i(TAG, "No heart rate records found");
                }

                // ========== HRV PROCESSING ==========
                runOnUiThread(() -> {
                    if (finalListener != null) finalListener.onProgress("Reading HRV data...");
                });

                List<HeartRateVariabilityRmssdRecord> hrvRecords;
                if (isFirstImport) {
                    hrvRecords = healthConnectDataSource.readAllHrvRecords();
                } else {
                    hrvRecords = healthConnectDataSource.readHrvRecordsSince(lastSync);
                }

                if (hrvRecords != null && !hrvRecords.isEmpty()) {
                    int finalHrvCount = hrvRecords.size();
                    hrvCount = finalHrvCount;
                    AppLogger.i(TAG, "Read " + hrvCount + " HRV records from Health Connect");

                    runOnUiThread(() -> {
                        if (finalListener != null)
                            finalListener.onProgress("Processing devices from HRV data...");
                    });

                    Map<String, HealthConnectHelper.HealthConnectDevice> hrvDevices =
                            healthConnectDataSource.extractDevicesFromHrvRecords(hrvRecords);

                    if (hrvDevices != null && !hrvDevices.isEmpty()) {
                        initializeDevicesFromHealthConnect(hrvDevices);

                        DeviceRepository deviceRepo = paiesqueDBManager.getDeviceRepository();
                        if (deviceRepo == null) {
                            AppLogger.e(TAG, "DeviceRepository not available");
                            return;
                        }
                        Map<String, Long> hrvDeviceIdMap = deviceRepo.getDeviceIdMapping(hrvDevices);

                        if (hrvDeviceIdMap != null && !hrvDeviceIdMap.isEmpty()) {
                            runOnUiThread(() -> {
                                if (finalListener != null)
                                    finalListener.onProgress("Processing " + finalHrvCount + " HRV records...");
                            });

                            Map<String, List<HealthConnectHelper.HrvSample>> hrvBatches =
                                    healthConnectDataSource.prepareHrvBatches(hrvRecords, hrvDevices);

                            if (hrvBatches != null && !hrvBatches.isEmpty()) {
                                Map<Long, List<Object[]>> hrvDeviceBatches = new HashMap<>();
                                Map<Long, String> hrvDeviceNames = new HashMap<>();

                                for (Map.Entry<String, List<HealthConnectHelper.HrvSample>> entry : hrvBatches.entrySet()) {
                                    String deviceIdentifier = entry.getKey();
                                    Long deviceId = hrvDeviceIdMap.get(deviceIdentifier);

                                    if (deviceId != null) {
                                        List<HealthConnectHelper.HrvSample> samples = entry.getValue();

                                        List<Object[]> batchData = new ArrayList<>();
                                        for (HealthConnectHelper.HrvSample sample : samples) {
                                            long timestamp = sample.getTimestamp();
                                            int hrvValue = sample.getHrvValue();

                                            Instant instant = Instant.ofEpochMilli(timestamp);
                                            ZonedDateTime zdt = instant.atZone(ZoneId.systemDefault());
                                            int localDate = zdt.getYear() * 10000 + zdt.getMonthValue() * 100 + zdt.getDayOfMonth();
                                            int minuteOfDay = zdt.getHour() * 60 + zdt.getMinute();

                                            batchData.add(new Object[]{
                                                    timestamp,
                                                    deviceId,
                                                    hrvValue,
                                                    localDate,
                                                    minuteOfDay
                                            });
                                        }
                                        hrvDeviceBatches.put(deviceId, batchData);

                                        HealthConnectHelper.HealthConnectDevice deviceInfo = hrvDevices.get(deviceIdentifier);
                                        hrvDeviceNames.put(deviceId, deviceInfo != null ? deviceInfo.getModel() : "Unknown Device");
                                    }
                                }

                                if (!hrvDeviceBatches.isEmpty()) {
                                    runOnUiThread(() -> {
                                        if (finalListener != null)
                                            finalListener.onProgress("Storing HRV data...");
                                    });

                                    paiesqueDBManager.getWritableDatabase().beginTransaction();
                                    try {
                                        HrvRepository hrvRepo = paiesqueDBManager.getHrvRepository();
                                        if (hrvRepo == null) {
                                            AppLogger.e(TAG, "HrvRepository not available");
                                            return;
                                        }
                                        int hrvInserted = hrvRepo.processHrvBatches(hrvDeviceBatches, hrvDeviceNames);
                                        paiesqueDBManager.getWritableDatabase().setTransactionSuccessful();

                                        AppLogger.i(TAG, "Stored " + hrvInserted + " HRV records");

                                    } finally {
                                        try {
                                            if (paiesqueDBManager.getWritableDatabase().inTransaction()) {
                                                paiesqueDBManager.getWritableDatabase().endTransaction();
                                            }
                                        } catch (Exception e) {
                                            AppLogger.e(TAG, "Error ending HRV transaction", e);
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    AppLogger.i(TAG, "No HRV records found");
                }

                // Update sync checkpoint
                updateHealthConnectSyncCheckpoint();

            } catch (Exception e) {
                AppLogger.e(TAG, "Error initializing from Health Connect", e);
                hasError = true;
                errorMessage = "Health Connect error: " + e.getMessage();
            }

            perf.addMetric("devices", deviceCount);
            perf.addMetric("heartRate", heartRateCount);
            perf.addMetric("hrv", hrvCount);
            perf.stop();

            final boolean finalHasError = hasError;
            final String finalErrorMessage = errorMessage;
            final boolean finalIsReady = paiesqueDBManager.isPaiesqueDbAvailable();

            runOnUiThread(() -> {
                if (finalListener != null) {
                    if (finalHasError) {
                        finalListener.onError(finalErrorMessage);
                        finalListener.onComplete(false);
                    } else {
                        finalListener.onComplete(finalIsReady);
                    }
                }
            });

            AppLogger.i(TAG, "Health Connect import " + (finalIsReady ? "successful" : "failed"));
        });

        return true;
    }

    private void runOnUiThread(Runnable action) {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            action.run();
        } else {
            android.os.Handler mainHandler = new android.os.Handler(android.os.Looper.getMainLooper());
            mainHandler.post(action);
        }
    }

    private void initializeDevicesFromHealthConnect(Map<String, HealthConnectHelper.HealthConnectDevice> healthConnectDevices) {
        AppLogger.d(TAG, "Initializing " + healthConnectDevices.size() + " devices from Health Connect");

        DeviceRepository deviceRepo = paiesqueDBManager.getDeviceRepository();
        if (deviceRepo == null) {
            AppLogger.e(TAG, "DeviceRepository not available");
            return;
        }

        paiesqueDBManager.getWritableDatabase().beginTransaction();
        try {
            for (HealthConnectHelper.HealthConnectDevice device : healthConnectDevices.values()) {
                Long existingId = deviceRepo.findDeviceByIdentifier(device.getIdentifier());

                if (existingId == null) {
                    existingId = deviceRepo.insertDevice(device);
                    AppLogger.i(TAG, "Created device: " + device.getModel() + " (ID: " + existingId + ")");
                } else {
                    AppLogger.d(TAG, "Device already exists: " + device.getModel() + " (ID: " + existingId + ")");
                }
            }

            paiesqueDBManager.getWritableDatabase().setTransactionSuccessful();

        } finally {
            paiesqueDBManager.getWritableDatabase().endTransaction();
        }
    }

    private void updateHealthConnectSyncCheckpoint() {
        long currentTime = System.currentTimeMillis();
        settingsManager.setStringSetting("health_connect_last_sync",
                String.valueOf(currentTime),
                "general");
        AppLogger.d(TAG, "Updated Health Connect sync checkpoint");
    }

    public boolean isHealthConnectAvailable() {
        return healthConnectDataSource.isHealthConnectAvailable();
    }

    @Deprecated
    public synchronized boolean initializeDatabase(Uri databaseUri, DatabaseProgressListener listener) {
        AppLogger.w(TAG, "Gadgetbridge import is no longer supported");
        if (listener != null) {
            listener.onError("Gadgetbridge import is no longer supported. Please use Health Connect or restore a backup.");
            listener.onComplete(false);
        }
        return false;
    }

    // ========== LOADING METHODS WITH TIMESTAMP SUPPORT ==========

    /**
     * Load heart rate data for TRIMP calculations using the minimum threshold
     * across all four methods with 80% buffer
     */
    public Map<LocalDate, DailyHeartRates> loadDailyHeartRatesForTRIMP(int deviceId) {
        TimestampRepository timestampRepo = paiesqueDBManager.getTimestampRepository();
        int lastProcessedDate = 0;
        if (timestampRepo != null) {
            lastProcessedDate = timestampRepo.getLastProcessedDate(deviceId,
                    AppConstants.TimestampTable.Types.TRIMP);
        }

        int filterHR = calculateDatabaseFilterHR();

        AppLogger.d(TAG, "Loading TRIMP data for device=" + deviceId +
                ", lastProcessed=" + lastProcessedDate + ", filter=" + filterHR + "bpm");

        return paiesqueDBManager.getDailyHeartRates(deviceId, lastProcessedDate, filterHR);
    }

    /**
     * Calculate database filter HR based on minimum threshold across all methods
     */
    private int calculateDatabaseFilterHR() {
        int hrRest = settingsManager.getManualRHR();
        int hrMax = settingsManager.getManualHrmax();

        String[] thresholdTypes = {
                settingsManager.getTrimpThresholdMethod1(),
                settingsManager.getTrimpThresholdMethod2(),
                settingsManager.getTrimpThresholdMethod3(),
                settingsManager.getTrimpThresholdMethod4()
        };

        int minThreshold = Integer.MAX_VALUE;
        for (String type : thresholdTypes) {
            int thresholdBpm = convertThresholdToBpm(type, hrRest, hrMax);
            if (thresholdBpm < minThreshold) {
                minThreshold = thresholdBpm;
            }
        }

        int filterHR = (int) (minThreshold * 0.8);
        filterHR = Math.max(filterHR, hrRest);

        return filterHR;
    }

    private int convertThresholdToBpm(String thresholdType, int hrRest, int hrMax) {
        switch (thresholdType) {
            case AppConstants.TrimpThresholdTypes.HRREST:
                return hrRest;
            case AppConstants.TrimpThresholdTypes.HRMAX_50:
                return (int) Math.round(hrMax * 0.5);
            case AppConstants.TrimpThresholdTypes.HRR_50:
                return hrRest + (int) Math.round((hrMax - hrRest) * 0.5);
            default:
                return hrRest;
        }
    }

    /**
     * Load heart rate data for RHR calculations
     */
    public Map<LocalDate, DailyHeartRates> loadDailyHeartRatesForRHR(int deviceId) {
        String recoverySource = settingsManager.getRecoveryDataSource();
        int actualDeviceId;

        if (AppConstants.RecoveryDataSource.ALWAYS_ALL.equals(recoverySource)) {
            actualDeviceId = -1;
            AppLogger.d(TAG, "RHR source: ALWAYS_ALL, using deviceId=-1 (original=" + deviceId + ")");
        } else {
            actualDeviceId = deviceId;
            AppLogger.d(TAG, "RHR source: SAME_AS_TRAINING, using deviceId=" + deviceId);
        }

        TimestampRepository timestampRepo = paiesqueDBManager.getTimestampRepository();
        int lastProcessedDate = 0;
        if (timestampRepo != null) {
            lastProcessedDate = timestampRepo.getLastProcessedDate(actualDeviceId,
                    AppConstants.TimestampTable.Types.RHR);
        }

        return paiesqueDBManager.getDailyHeartRates(actualDeviceId, lastProcessedDate);
    }

    /**
     * Load HRV readings for HRV calculations
     */
    public Map<LocalDate, List<HrvReading>> loadDailyHRVReadingsForHRV(int deviceId) {
        String recoverySource = settingsManager.getRecoveryDataSource();
        int actualDeviceId;

        if (AppConstants.RecoveryDataSource.ALWAYS_ALL.equals(recoverySource)) {
            actualDeviceId = -1;
            AppLogger.d(TAG, "HRV source: ALWAYS_ALL, using deviceId=-1 (original=" + deviceId + ")");
        } else {
            actualDeviceId = deviceId;
            AppLogger.d(TAG, "HRV source: SAME_AS_TRAINING, using deviceId=" + deviceId);
        }

        TimestampRepository timestampRepo = paiesqueDBManager.getTimestampRepository();
        int lastProcessedDate = 0;
        if (timestampRepo != null) {
            lastProcessedDate = timestampRepo.getLastProcessedDate(actualDeviceId,
                    AppConstants.TimestampTable.Types.HRV);
        }

        return paiesqueDBManager.getDailyHRVReadings(actualDeviceId, lastProcessedDate);
    }

    // ========== CALCULATION METHODS ==========

    /**
     * Calculate daily TRIMP scores only
     */
    public Map<LocalDate, Map<Integer, TrimpCalculator.DailyTrimpResult>> calculateDailyTrimpOnly(
            Map<LocalDate, DailyHeartRates> dailyData, int deviceId) {
        PerformanceTracker perf = new PerformanceTracker(TAG, "Daily TRIMP calculation");

        AppLogger.i(TAG, "=== DAILY TRIMP CALCULATION ===");
        AppLogger.i(TAG, String.format("Processing %d new days for device %d", dailyData.size(), deviceId));

        int restingHR = settingsManager.getRHR();
        int maxHR = settingsManager.getMaxHR();

        AppLogger.i(TAG, String.format("Global settings: RHR=%d bpm, HRmax=%d bpm", restingHR, maxHR));

        // Threshold settings overview
        AppLogger.d(TAG, String.format("Threshold settings - Cheng: %s, Banister: %s, iTRIMP: %s, PAI: %s",
                settingsManager.getTrimpThresholdMethod3(),
                settingsManager.getTrimpThresholdMethod1(),
                settingsManager.getTrimpThresholdMethod2(),
                settingsManager.getTrimpThresholdMethod4()));

        TrimpCalculator trimpCalculator = new TrimpCalculator(restingHR, maxHR, settingsManager);

        Map<LocalDate, Map<Integer, TrimpCalculator.DailyTrimpResult>> allDailyResults = new HashMap<>();

        double minTrimp = Double.MAX_VALUE;
        double maxTrimp = 0;
        LocalDate minDate = null;
        LocalDate maxDate = null;

        long chengTotal = 0;
        long banisterTotal = 0;
        long itrimpTotal = 0;
        long paiTotal = 0;
        int totalRecords = 0;

        if (!dailyData.isEmpty()) {
            int daysProcessed = 0;
            int daysSkipped = 0;

            for (Map.Entry<LocalDate, DailyHeartRates> entry : dailyData.entrySet()) {
                LocalDate date = entry.getKey();
                DailyHeartRates dailyRates = entry.getValue();
                int readingCount = dailyRates.getCount();
                totalRecords += readingCount;

                if (readingCount < 10) {
                    AppLogger.d(TAG, String.format("Skipping %s: insufficient readings (%d)", date, readingCount));
                    daysSkipped++;
                    continue;
                }

                daysProcessed++;

                List<HRPoint> hrPoints = dailyRates.getRecords().stream()
                        .map(record -> new HRPoint(
                                record.getTimestamp(),
                                record.getHeartRate(),
                                record.getMinutesOfDay()
                        ))
                        .collect(Collectors.toList());

                Map<Integer, TrimpCalculator.DailyTrimpResult> dayResults = new HashMap<>();

                long start = System.currentTimeMillis();
                dayResults.put(AppConstants.TrimpMethods.CHENG,
                        trimpCalculator.calculateDailyTrimp(hrPoints, AppConstants.TrimpMethods.CHENG));
                chengTotal += System.currentTimeMillis() - start;

                start = System.currentTimeMillis();
                dayResults.put(AppConstants.TrimpMethods.BANISTER,
                        trimpCalculator.calculateDailyTrimp(hrPoints, AppConstants.TrimpMethods.BANISTER));
                banisterTotal += System.currentTimeMillis() - start;

                start = System.currentTimeMillis();
                dayResults.put(AppConstants.TrimpMethods.ITRIMP,
                        trimpCalculator.calculateDailyTrimp(hrPoints, AppConstants.TrimpMethods.ITRIMP));
                itrimpTotal += System.currentTimeMillis() - start;

                start = System.currentTimeMillis();
                TrimpCalculator.DailyTrimpResult paiResult =
                        trimpCalculator.calculateDailyTrimp(hrPoints, AppConstants.TrimpMethods.PAI);
                paiTotal += System.currentTimeMillis() - start;
                dayResults.put(AppConstants.TrimpMethods.PAI, paiResult);

                allDailyResults.put(date, dayResults);

                // Track min/max for summary
                if (paiResult.totalTrimp > maxTrimp) {
                    maxTrimp = paiResult.totalTrimp;
                    maxDate = date;
                }
                if (paiResult.totalTrimp < minTrimp) {
                    minTrimp = paiResult.totalTrimp;
                    minDate = date;
                }

                // Progress indicator every 7 days
                if (daysProcessed % 7 == 0) {
                    AppLogger.d(TAG, String.format("Progress: processed %d/%d days",
                            daysProcessed, dailyData.size()));
                }
            }

            AppLogger.d(TAG, String.format("Processing summary: %d days processed, %d skipped",
                    daysProcessed, daysSkipped));

            if (!allDailyResults.isEmpty()) {
                AppLogger.i(TAG, String.format("Storing daily TRIMP scores for %d days", allDailyResults.size()));
                paiesqueDBManager.storeDailyTrimpScores(allDailyResults, deviceId);

                // Sample results (first 3 days with data)
                List<LocalDate> sampleDates = allDailyResults.keySet().stream()
                        .sorted().limit(3).collect(Collectors.toList());
                for (LocalDate sampleDate : sampleDates) {
                    Map<Integer, TrimpCalculator.DailyTrimpResult> results = allDailyResults.get(sampleDate);
                    AppLogger.d(TAG, String.format("Sample TRIMP - %s: Cheng=%.1f, Banister=%.1f, iTRIMP=%.1f, PAI=%.1f",
                            sampleDate,
                            results.get(AppConstants.TrimpMethods.CHENG).totalTrimp,
                            results.get(AppConstants.TrimpMethods.BANISTER).totalTrimp,
                            results.get(AppConstants.TrimpMethods.ITRIMP).totalTrimp,
                            results.get(AppConstants.TrimpMethods.PAI).totalTrimp));
                }

                // Update timestamp
                LocalDate latestDate = allDailyResults.keySet().stream()
                        .max(LocalDate::compareTo).orElse(null);
                if (latestDate != null) {
                    int latestDateInt = localDateToInt(latestDate);
                    TimestampRepository timestampRepo = paiesqueDBManager.getTimestampRepository();
                    if (timestampRepo != null) {
                        timestampRepo.updateLastProcessedDate(deviceId,
                                AppConstants.TimestampTable.Types.TRIMP, latestDateInt);
                    }
                }
            }
        }

        perf.addMetric("deviceId", deviceId);
        perf.addMetric("newDays", allDailyResults.size());
        perf.addMetric("chengMs", chengTotal);
        perf.addMetric("banisterMs", banisterTotal);
        perf.addMetric("itrimpMs", itrimpTotal);
        perf.addMetric("paiMs", paiTotal);
        perf.addMetric("totalRecords", totalRecords);
        perf.stop();

        AppLogger.i(TAG, String.format("=== DAILY TRIMP CALCULATION COMPLETE ==="));
        AppLogger.i(TAG, String.format("Processed %d new days for device %d, TRIMP range: %.1f-%.1f",
                allDailyResults.size(), deviceId, minTrimp, maxTrimp));

        return allDailyResults;
    }

    /**
     * Calculate training metrics from existing daily TRIMP results
     */
    public void calculateTrainingMetrics(
            Map<LocalDate, Map<Integer, TrimpCalculator.DailyTrimpResult>> dailyResults,
            int deviceId) {

        PerformanceTracker perf = new PerformanceTracker(TAG, "Training metrics calculation");

        // Get repository
        TrimpRepository trimpRepo = paiesqueDBManager.getTrimpRepository();
        if (trimpRepo == null) {
            AppLogger.e(TAG, "TrimpRepository not available - cannot calculate training metrics");
            return;
        }

        AppLogger.i(TAG, "=== Training metrics calculation ===");
        AppLogger.i(TAG, String.format("Device ID: %d, Dates to process: %s to %s",
                deviceId,
                dailyResults.keySet().stream().min(LocalDate::compareTo).orElse(null),
                dailyResults.keySet().stream().max(LocalDate::compareTo).orElse(null)));

        int acuteWindow = settingsManager.getAcwrAcuteWindow();
        int chronicWindow = settingsManager.getAcwrChronicWindow();
        boolean uncoupled = settingsManager.isAcwrUncoupled();

        AppLogger.i(TAG, String.format("EWMA ACWR settings: acute=%d days (λ=%.3f), chronic=%d days, mode=%s",
                acuteWindow, 2.0 / (acuteWindow + 1), chronicWindow,
                uncoupled ? "uncoupled" : "coupled"));

        double targetLow = settingsManager.getPolarizedTargetLow();
        double targetModerate = settingsManager.getPolarizedTargetModerate();
        double targetHigh = settingsManager.getPolarizedTargetHigh();

        AppLogger.i(TAG, String.format("Polarized targets: Low=%.1f%%, Moderate=%.1f%%, High=%.1f%%",
                targetLow, targetModerate, targetHigh));

        // Maps to hold daily results for each method
        TreeMap<LocalDate, Double>[] dailyTrimp = new TreeMap[5];
        TreeMap<LocalDate, double[]>[] dailyZoneScores = new TreeMap[5];
        TreeMap<LocalDate, double[]>[] dailyZoneTimes = new TreeMap[5];

        // Initialize maps for all 4 methods (indices 1-4)
        for (int methodId = 1; methodId <= 4; methodId++) {
            dailyTrimp[methodId] = new TreeMap<>();
            dailyZoneScores[methodId] = new TreeMap<>();
            dailyZoneTimes[methodId] = new TreeMap<>();
        }

        // First, populate with existing historical data from database
        for (int methodId = 1; methodId <= 4; methodId++) {
            AppLogger.d(TAG, "Loading historical data for method " + methodId + " (" + getMethodName(methodId) + ")");

            TreeMap<LocalDate, Double> historicalTrimp = paiesqueDBManager.loadTrimpScores(deviceId, methodId);
            dailyTrimp[methodId].putAll(historicalTrimp);

            Map<LocalDate, double[]> historicalZoneScores = trimpRepo.loadZoneScoreData(deviceId, methodId);
            if (historicalZoneScores != null) {
                for (Map.Entry<LocalDate, double[]> entry : historicalZoneScores.entrySet()) {
                    dailyZoneScores[methodId].put(entry.getKey(), entry.getValue());
                }
            }

            Map<LocalDate, double[]> historicalZoneTimes = trimpRepo.loadZoneTimeData(deviceId, methodId);
            if (historicalZoneTimes != null) {
                for (Map.Entry<LocalDate, double[]> entry : historicalZoneTimes.entrySet()) {
                    dailyZoneTimes[methodId].put(entry.getKey(), entry.getValue());
                }
            }
        }

        // Now add the new daily results
        for (Map.Entry<LocalDate, Map<Integer, TrimpCalculator.DailyTrimpResult>> dayEntry : dailyResults.entrySet()) {
            LocalDate date = dayEntry.getKey();
            Map<Integer, TrimpCalculator.DailyTrimpResult> methodResults = dayEntry.getValue();

            for (int methodId = 1; methodId <= 4; methodId++) {
                TrimpCalculator.DailyTrimpResult result = methodResults.get(methodId);
                if (result != null) {
                    dailyTrimp[methodId].put(date, result.totalTrimp);
                    dailyZoneScores[methodId].put(date, new double[]{
                            result.scoreLow, result.scoreModerate, result.scoreHigh
                    });
                    dailyZoneTimes[methodId].put(date, new double[]{
                            result.secondsLow, result.secondsModerate, result.secondsHigh
                    });
                }
            }
        }

        // Calculate metrics for each method
        int totalUpdates = 0;
        int totalDaysWithActivity = 0;
        int totalDaysWithSingleZone = 0;
        Map<Integer, Integer> methodDayCounts = new HashMap<>();

        for (int methodId = 1; methodId <= 4; methodId++) {
            if (dailyTrimp[methodId].isEmpty()) continue;

            methodDayCounts.put(methodId, dailyTrimp[methodId].size());

            // Get date range for this method
            LocalDate startDate = dailyTrimp[methodId].firstKey();
            LocalDate endDate = dailyTrimp[methodId].lastKey();

            // Process each date in the range
            LocalDate currentDate = startDate;
            while (!currentDate.isAfter(endDate)) {
                Double trimpValue = dailyTrimp[methodId].get(currentDate);
                double[] zoneScores = dailyZoneScores[methodId].get(currentDate);
                double[] zoneTimes = dailyZoneTimes[methodId].get(currentDate);

                if (trimpValue == null || zoneScores == null || zoneTimes == null) {
                    currentDate = currentDate.plusDays(1);
                    continue;
                }

                // Calculate daily zone percentages
                double[] zonePcts = TrainingMetricsCalculator.calculateZonePercentages(
                        zoneTimes[0], zoneTimes[1], zoneTimes[2]);

                // Calculate rolling zone percentages (7-day average)
                double[] rollingZonePcts = TrainingMetricsCalculator.calculateRollingZonePercentages(
                        dailyZoneScores[methodId], currentDate);

                // Calculate rolling time sums
                double[] rollingTime = TrainingMetricsCalculator.calculateRollingTimeSums(
                        dailyZoneTimes[methodId], currentDate);

                // Calculate rolling score EWMA for this method
                double[] rollingScoreEwma = null;
                if (methodId == AppConstants.TrimpMethods.PAI) {
                    // For PAI, use 7-day EWMA
                    rollingScoreEwma = TrainingMetricsCalculator.calculateRollingScoreEWMA(
                            dailyZoneScores[methodId], currentDate, 0.25, null);
                } else {
                    // For other methods, use acute window for EWMA
                    double lambda = 2.0 / (acuteWindow + 1.0);
                    rollingScoreEwma = TrainingMetricsCalculator.calculateRollingScoreEWMA(
                            dailyZoneScores[methodId], currentDate, lambda, null);
                }

                // Calculate daily zone achievement
                double[] dailyAchievement = TrainingMetricsCalculator.calculateZoneTargetAchievement(
                        zoneTimes[0] + zoneTimes[1] + zoneTimes[2],
                        zoneTimes[0], zoneTimes[1], zoneTimes[2],
                        targetLow, targetModerate, targetHigh);

                // Calculate rolling zone achievement
                double[] rollingAchievement = TrainingMetricsCalculator.calculateRollingZoneTargetAchievement(
                        dailyZoneScores[methodId], currentDate);

                // Calculate polarized score
                Double polarizedScore = null;
                if (dailyAchievement != null) {
                    polarizedScore = 100.0 - (
                            Math.max(0, targetLow - zonePcts[0]) +
                                    Math.max(0, targetModerate - zonePcts[1]) +
                                    Math.max(0, targetHigh - zonePcts[2]));
                    polarizedScore = Math.max(0, Math.min(100, polarizedScore));
                }

                // Calculate rolling polarized score
                Double rollingPolarizedScore = null;
                if (rollingTime != null) {
                    double totalSeconds = rollingTime[0] + rollingTime[1] + rollingTime[2];
                    if (totalSeconds > 0) {
                        double lowPct = (rollingTime[0] / totalSeconds) * 100;
                        double modPct = (rollingTime[1] / totalSeconds) * 100;
                        double highPct = (rollingTime[2] / totalSeconds) * 100;

                        rollingPolarizedScore = 100.0 - (
                                Math.max(0, targetLow - lowPct) +
                                        Math.max(0, targetModerate - modPct) +
                                        Math.max(0, targetHigh - highPct));
                        rollingPolarizedScore = Math.max(0, Math.min(100, rollingPolarizedScore));
                    }
                }

                // Calculate EWMA ACWR
                TrainingMetricsCalculator.EwmaResult ewmaResult =
                        TrainingMetricsCalculator.calculateEWMA_ACWR(
                                dailyTrimp[methodId], currentDate, acuteWindow, chronicWindow, uncoupled);

                // Update EWMA values in database
                Double acwrEwma = (ewmaResult != null) ? ewmaResult.acwr : null;
                Double ewma7d = (ewmaResult != null) ? ewmaResult.ewma7d : null;
                Double ewma30d = (ewmaResult != null) ? ewmaResult.ewma30d : null;

                if (ewma7d != null || ewma30d != null || acwrEwma != null) {
                    trimpRepo.updateTrimpEwmaValues(deviceId, methodId, currentDate,
                            ewma7d, ewma30d, acwrEwma);
                }

                // Update database with all metrics
                trimpRepo.updateTrainingMetrics(deviceId, methodId, currentDate,
                        zonePcts[0], zonePcts[1], zonePcts[2],
                        rollingZonePcts != null ? rollingZonePcts[0] : null,
                        rollingZonePcts != null ? rollingZonePcts[1] : null,
                        rollingZonePcts != null ? rollingZonePcts[2] : null,
                        null, null, null, // rollingScorePai (not used here)
                        rollingScoreEwma != null ? rollingScoreEwma[0] : null,
                        rollingScoreEwma != null ? rollingScoreEwma[1] : null,
                        rollingScoreEwma != null ? rollingScoreEwma[2] : null,
                        rollingTime != null ? rollingTime[0] : null,
                        rollingTime != null ? rollingTime[1] : null,
                        rollingTime != null ? rollingTime[2] : null,
                        polarizedScore,
                        rollingPolarizedScore,
                        rollingAchievement != null ? rollingAchievement[0] : null,
                        rollingAchievement != null ? rollingAchievement[1] : null,
                        rollingAchievement != null ? rollingAchievement[2] : null,
                        dailyAchievement != null ? dailyAchievement[0] : null,
                        dailyAchievement != null ? dailyAchievement[1] : null,
                        dailyAchievement != null ? dailyAchievement[2] : null);

                totalUpdates++;
                if (trimpValue > 0) totalDaysWithActivity++;
                if (zoneTimes[1] == 0 && zoneTimes[2] == 0) totalDaysWithSingleZone++;

                currentDate = currentDate.plusDays(1);
            }
        }

        AppLogger.i(TAG, "=== TRAINING METRICS SUMMARY ===");
        AppLogger.i(TAG, String.format("Total days processed: %d", totalUpdates));
        AppLogger.i(TAG, String.format("Days with activity: %d (%.1f%%)",
                totalDaysWithActivity, (totalDaysWithActivity * 100.0 / totalUpdates)));
        AppLogger.i(TAG, String.format("Days with single-zone data: %d (%.1f%%)",
                totalDaysWithSingleZone, (totalDaysWithSingleZone * 100.0 / totalUpdates)));

        for (int methodId = 1; methodId <= 4; methodId++) {
            if (methodDayCounts.containsKey(methodId)) {
                AppLogger.i(TAG, String.format("Method %d: %d days of data",
                        methodId, methodDayCounts.get(methodId)));
            }
        }

        // Log most recent days with data
        AppLogger.i(TAG, "Most recent days with data:");
        dailyTrimp[1].descendingMap().entrySet().stream()
                .limit(3)
                .forEach(entry -> {
                    int methodsWithData = 0;
                    for (int m = 1; m <= 4; m++) {
                        if (dailyTrimp[m].containsKey(entry.getKey())) methodsWithData++;
                    }
                    AppLogger.i(TAG, String.format("  %s: %d methods", entry.getKey(), methodsWithData));
                });

        AppLogger.i(TAG, String.format("Training metrics stored: %d days, %d total updates",
                dailyTrimp[1].size(), totalUpdates));

        perf.addMetric("deviceId", deviceId);
        perf.addMetric("dates", dailyTrimp[1].size());
        perf.addMetric("updates", totalUpdates);
        perf.addMetric("methods", methodDayCounts.size());
        perf.addMetric("daysWithActivity", totalDaysWithActivity);
        perf.stop();
    }

    /**
     * Original calculateTRIMP method now calls both
     */
    public void calculateTRIMP(Map<LocalDate, DailyHeartRates> dailyData, int deviceId) {
        PerformanceTracker totalPerf = new PerformanceTracker(TAG, "TRIMP total");

        // Step 1: Calculate daily scores
        Map<LocalDate, Map<Integer, TrimpCalculator.DailyTrimpResult>> dailyResults =
                calculateDailyTrimpOnly(dailyData, deviceId);

        // Step 2: Calculate training metrics from those results
        if (!dailyResults.isEmpty()) {
            calculateTrainingMetrics(dailyResults, deviceId);
        }

        // Step 3: Calculate 7-day EWMA for PAI scores
        Map<LocalDate, Double> paiScores = new TreeMap<>();
        for (Map.Entry<LocalDate, Map<Integer, TrimpCalculator.DailyTrimpResult>> entry : dailyResults.entrySet()) {
            TrimpCalculator.DailyTrimpResult paiResult = entry.getValue().get(AppConstants.TrimpMethods.PAI);
            if (paiResult != null) {
                paiScores.put(entry.getKey(), paiResult.totalTrimp);
            }
        }

        if (!paiScores.isEmpty()) {
            AppLogger.i(TAG, "Calculating 7-day EWMA for PAI scores");
            List<Map<String, String>> rollingPAI = TrainingMetricsCalculator.calculatePai7DayEWMA(paiScores);
            if (!rollingPAI.isEmpty()) {
                paiesqueDBManager.storeHistoricalRollingPAI(rollingPAI, deviceId);
            }
        }

        totalPerf.stop();
    }


    private void calculateAndStoreTrainingMetrics(int deviceId, Set<LocalDate> newDates) {
        PerformanceTracker perf = new PerformanceTracker(TAG, "Training metrics");
        perf.addMetric("deviceId", deviceId);
        perf.addMetric("dates", newDates.size());

        AppLogger.i(TAG, "=== Training metrics calculation ===");
        AppLogger.i(TAG, String.format("Device ID: %d, Dates to process: %s to %s",
                deviceId,
                newDates.stream().min(LocalDate::compareTo).orElse(null),
                newDates.stream().max(LocalDate::compareTo).orElse(null)));

        TrimpRepository trimpRepo = paiesqueDBManager.getTrimpRepository();
        if (trimpRepo == null) {
            AppLogger.e(TAG, "TrimpRepository not available - cannot calculate training metrics");
            return;
        }

        Map<LocalDate, Map<Integer, TrimpRepository.TrainingMetrics>> allMetrics = new HashMap<>();

        int[] methods = {
                AppConstants.TrimpMethods.CHENG,
                AppConstants.TrimpMethods.BANISTER,
                AppConstants.TrimpMethods.ITRIMP,
                AppConstants.TrimpMethods.PAI
        };

        int acuteWindow = settingsManager.getAcwrAcuteWindow();
        int chronicWindow = settingsManager.getAcwrChronicWindow();
        boolean uncoupled = settingsManager.isAcwrUncoupled();
        double lambda = 2.0 / (acuteWindow + 1.0);
        String couplingMode = uncoupled ? "uncoupled" : "coupled";

        double targetLow = settingsManager.getPolarizedTargetLow();
        double targetModerate = settingsManager.getPolarizedTargetModerate();
        double targetHigh = settingsManager.getPolarizedTargetHigh();

        AppLogger.i(TAG, String.format("EWMA ACWR settings: acute=%d days (λ=%.3f), chronic=%d days, mode=%s",
                acuteWindow, lambda, chronicWindow, couplingMode));
        AppLogger.i(TAG, String.format("Polarized targets: Low=%.1f%%, Moderate=%.1f%%, High=%.1f%%",
                targetLow, targetModerate, targetHigh));

        // Track statistics for summary
        int totalDaysProcessed = 0;
        int daysWithActivity = 0;
        int daysSingleZone = 0;
        Map<Integer, Integer> methodDataCounts = new HashMap<>();
        int updateCount = 0;

        for (int methodId : methods) {
            String methodName = getMethodName(methodId);
            AppLogger.d(TAG, String.format("Processing method %d (%s)", methodId, methodName));

            TreeMap<LocalDate, Double> historicalTrimp = trimpRepo.loadTrimpScores(deviceId, methodId);
            if (historicalTrimp.isEmpty()) {
                AppLogger.d(TAG, String.format("No historical TRIMP data for method %d, skipping", methodId));
                continue;
            }

            methodDataCounts.put(methodId, historicalTrimp.size());

            Map<LocalDate, double[]> rawScoreZones = trimpRepo.loadZoneScoreData(deviceId, methodId);
            TreeMap<LocalDate, double[]> scoreZoneMap = new TreeMap<>(rawScoreZones);

            Map<LocalDate, double[]> rawTimeZones = trimpRepo.loadZoneTimeData(deviceId, methodId);
            TreeMap<LocalDate, double[]> timeZoneMap = new TreeMap<>(rawTimeZones);

            // Load zone percentages for rolling calculation
            Map<LocalDate, double[]> rawZonePercentages = trimpRepo.loadZonePercentages(deviceId, methodId);
            TreeMap<LocalDate, double[]> zonePercentMap = new TreeMap<>(rawZonePercentages);

            // Map to store daily zone target achievements for rolling calculation
            TreeMap<LocalDate, double[]> dailyAchievementMap = new TreeMap<>();

            double[] previousEWMA = null;
            LocalDate previousDate = null;

            // First pass: Calculate daily achievements and store them
            for (Map.Entry<LocalDate, Double> entry : historicalTrimp.entrySet()) {
                LocalDate date = entry.getKey();

                double[] timeZones = timeZoneMap.get(date);
                double lowSeconds = 0, modSeconds = 0, highSeconds = 0;
                if (timeZones != null && timeZones.length == 3) {
                    lowSeconds = timeZones[0];
                    modSeconds = timeZones[1];
                    highSeconds = timeZones[2];
                }

                // Calculate daily zone target achievement
                double totalSeconds = lowSeconds + modSeconds + highSeconds;
                if (totalSeconds > 0) {
                    totalDaysProcessed++;
                }

                double[] zoneAchievement = TrainingMetricsCalculator.calculateZoneTargetAchievement(
                        totalSeconds, lowSeconds, modSeconds, highSeconds,
                        targetLow, targetModerate, targetHigh);

                dailyAchievementMap.put(date, zoneAchievement);
            }

            // Calculate rolling zone target achievements from daily achievements
            Map<LocalDate, double[]> rollingAchievements = new HashMap<>();
            if (!dailyAchievementMap.isEmpty()) {
                for (LocalDate date : historicalTrimp.keySet()) {
                    double[] rolling = TrainingMetricsCalculator.calculateRollingZoneTargetAchievement(
                            dailyAchievementMap, date);
                    if (rolling != null) {
                        rollingAchievements.put(date, rolling);
                    }
                }
            }

            // Second pass: Create TrainingMetrics objects with all data
            int metricsCount = 0;
            for (Map.Entry<LocalDate, Double> entry : historicalTrimp.entrySet()) {
                LocalDate date = entry.getKey();

                double[] scoreZones = scoreZoneMap.get(date);
                double lowScore = 0, modScore = 0, highScore = 0;
                if (scoreZones != null && scoreZones.length == 3) {
                    lowScore = scoreZones[0];
                    modScore = scoreZones[1];
                    highScore = scoreZones[2];
                }

                double[] timeZones = timeZoneMap.get(date);
                double lowSeconds = 0, modSeconds = 0, highSeconds = 0;
                if (timeZones != null && timeZones.length == 3) {
                    lowSeconds = timeZones[0];
                    modSeconds = timeZones[1];
                    highSeconds = timeZones[2];
                }

                // Get daily zone percentages
                double[] zonePcts = TrainingMetricsCalculator.calculateZonePercentages(
                        lowSeconds, modSeconds, highSeconds);
                Double zoneLowPct = zonePcts[0];
                Double zoneModPct = zonePcts[1];
                Double zoneHighPct = zonePcts[2];

                // Get daily achievement for this date (may be null)
                double[] dailyAchievement = dailyAchievementMap.get(date);
                Double dailyAchievementLow = dailyAchievement != null ? dailyAchievement[0] : null;
                Double dailyAchievementMod = dailyAchievement != null ? dailyAchievement[1] : null;
                Double dailyAchievementHigh = dailyAchievement != null ? dailyAchievement[2] : null;

                // Track single-zone days for summary
                if (dailyAchievement != null) {
                    if ((dailyAchievementLow > 0 && dailyAchievementMod == 0 && dailyAchievementHigh == 0) ||
                            (dailyAchievementLow == 0 && dailyAchievementMod > 0 && dailyAchievementHigh == 0) ||
                            (dailyAchievementLow == 0 && dailyAchievementMod == 0 && dailyAchievementHigh > 0)) {
                        daysSingleZone++;
                    }
                }

                // Get rolling achievements for this date (may be null)
                Double rollingAchievementLow = rollingAchievements.containsKey(date) ?
                        rollingAchievements.get(date)[0] : null;
                Double rollingAchievementMod = rollingAchievements.containsKey(date) ?
                        rollingAchievements.get(date)[1] : null;
                Double rollingAchievementHigh = rollingAchievements.containsKey(date) ?
                        rollingAchievements.get(date)[2] : null;

                double totalSeconds = lowSeconds + modSeconds + highSeconds;
                if (totalSeconds > 0) {
                    daysWithActivity++;
                }

                TrainingMetricsCalculator.EwmaResult ewmaResult = TrainingMetricsCalculator.calculateEWMA_ACWR(
                        historicalTrimp, date, acuteWindow, chronicWindow, uncoupled);

                Double acwrEwma = (ewmaResult != null) ? ewmaResult.acwr : null;
                Double ewma7d = (ewmaResult != null) ? ewmaResult.ewma7d : null;
                Double ewma30d = (ewmaResult != null) ? ewmaResult.ewma30d : null;

                if (ewma7d != null || ewma30d != null || acwrEwma != null) {
                    trimpRepo.updateTrimpEwmaValues(deviceId, methodId, date,
                            ewma7d, ewma30d, acwrEwma);
                }

                Double polarizedScore = null;
                if (totalSeconds > 0) {
                    TrainingMetricsCalculator.PolarizedResult polarized =
                            TrainingMetricsCalculator.calculatePolarizedScore(
                                    totalSeconds, lowSeconds, modSeconds, highSeconds,
                                    targetLow, targetModerate, targetHigh);
                    polarizedScore = polarized.score;
                }

                // Rolling score variables
                Double rollingScorePaiLow = null, rollingScorePaiMod = null, rollingScorePaiHigh = null;
                Double rollingScoreLowEwma = null, rollingScoreModEwma = null, rollingScoreHighEwma = null;

                if (methodId == AppConstants.TrimpMethods.PAI) {
                    // PAI uses fixed 7-day EWMA
                    if (!scoreZoneMap.isEmpty()) {
                        // Handle gaps in data
                        if (previousDate != null) {
                            long daysBetween = java.time.temporal.ChronoUnit.DAYS.between(previousDate, date);
                            if (daysBetween > 1) {
                                for (long i = 1; i < daysBetween; i++) {
                                    double[] decayed = TrainingMetricsCalculator.calculateRollingScoreEWMA(
                                            scoreZoneMap, previousDate.plusDays(i), 0.25, previousEWMA);
                                    if (decayed != null) {
                                        previousEWMA = decayed;
                                    }
                                }
                            }
                        }

                        double[] paiEwmaScores = TrainingMetricsCalculator.calculateRollingScoreEWMA(
                                scoreZoneMap, date, 0.25, previousEWMA);
                        if (paiEwmaScores != null) {
                            rollingScorePaiLow = paiEwmaScores[0];
                            rollingScorePaiMod = paiEwmaScores[1];
                            rollingScorePaiHigh = paiEwmaScores[2];
                            previousEWMA = paiEwmaScores;
                            previousDate = date;
                        }
                    }
                } else {
                    // Non-PAI methods use configurable EWMA window
                    if (!scoreZoneMap.isEmpty()) {
                        if (previousDate != null) {
                            long daysBetween = java.time.temporal.ChronoUnit.DAYS.between(previousDate, date);
                            if (daysBetween > 1) {
                                for (long i = 1; i < daysBetween; i++) {
                                    double[] decayed = TrainingMetricsCalculator.calculateRollingScoreEWMA(
                                            scoreZoneMap, previousDate.plusDays(i), lambda, previousEWMA);
                                    if (decayed != null) {
                                        previousEWMA = decayed;
                                    }
                                }
                            }
                        }

                        double[] ewmaScores = TrainingMetricsCalculator.calculateRollingScoreEWMA(
                                scoreZoneMap, date, lambda, previousEWMA);
                        if (ewmaScores != null) {
                            rollingScoreLowEwma = ewmaScores[0];
                            rollingScoreModEwma = ewmaScores[1];
                            rollingScoreHighEwma = ewmaScores[2];
                            previousEWMA = ewmaScores;
                            previousDate = date;
                        }
                    }
                }

                Double rollingTimeLow = null, rollingTimeMod = null, rollingTimeHigh = null;
                if (!timeZoneMap.isEmpty()) {
                    double[] rollingTimes = TrainingMetricsCalculator.calculateRollingTimeSums(
                            timeZoneMap, date);
                    if (rollingTimes != null) {
                        rollingTimeLow = rollingTimes[0];
                        rollingTimeMod = rollingTimes[1];
                        rollingTimeHigh = rollingTimes[2];
                    }
                }

                Double rollingPolarizedScore = null;
                if (rollingTimeLow != null && rollingTimeMod != null && rollingTimeHigh != null) {
                    rollingPolarizedScore = TrainingMetricsCalculator.calculateRollingPolarizedScore(
                            new double[]{rollingTimeLow, rollingTimeMod, rollingTimeHigh},
                            targetLow, targetModerate, targetHigh);
                }

                // Calculate rolling zone percentages (actual percentages) for compatibility
                Double rollingZoneLowPct = null, rollingZoneModPct = null, rollingZoneHighPct = null;
                if (!zonePercentMap.isEmpty()) {
                    double[] rollingPcts = TrainingMetricsCalculator.calculateRollingZonePercentages(
                            zonePercentMap, date);
                    if (rollingPcts != null) {
                        rollingZoneLowPct = rollingPcts[0];
                        rollingZoneModPct = rollingPcts[1];
                        rollingZoneHighPct = rollingPcts[2];
                    }
                }

                // Store all metrics including daily and rolling achievements
                allMetrics.computeIfAbsent(date, k -> new HashMap<>())
                        .put(methodId, new TrimpRepository.TrainingMetrics(
                                acwrEwma, ewma7d, ewma30d,
                                polarizedScore, zoneLowPct, zoneModPct, zoneHighPct,
                                rollingScorePaiLow, rollingScorePaiMod, rollingScorePaiHigh,
                                rollingScoreLowEwma, rollingScoreModEwma, rollingScoreHighEwma,
                                rollingTimeLow, rollingTimeMod, rollingTimeHigh,
                                zoneLowPct, zoneModPct, zoneHighPct,
                                rollingPolarizedScore,
                                rollingZoneLowPct, rollingZoneModPct, rollingZoneHighPct,
                                rollingAchievementLow, rollingAchievementMod, rollingAchievementHigh,
                                dailyAchievementLow, dailyAchievementMod, dailyAchievementHigh));
                metricsCount++;
            }
            AppLogger.d(TAG, String.format("Method %d: created %d TrainingMetrics objects",
                    methodId, metricsCount));
        }

        if (!allMetrics.isEmpty()) {
            AppLogger.i(TAG, String.format("Updating database with training metrics for %d days",
                    allMetrics.size()));

            for (Map.Entry<LocalDate, Map<Integer, TrimpRepository.TrainingMetrics>> dateEntry : allMetrics.entrySet()) {
                LocalDate date = dateEntry.getKey();

                for (Map.Entry<Integer, TrimpRepository.TrainingMetrics> methodEntry : dateEntry.getValue().entrySet()) {
                    int methodId = methodEntry.getKey();
                    TrimpRepository.TrainingMetrics metrics = methodEntry.getValue();

                    trimpRepo.updateTrainingMetrics(
                            deviceId,
                            methodId,
                            date,
                            metrics.zoneLowPct,
                            metrics.zoneModeratePct,
                            metrics.zoneHighPct,
                            metrics.rollingZoneLowPct,
                            metrics.rollingZoneModeratePct,
                            metrics.rollingZoneHighPct,
                            metrics.rollingScorePaiLow,
                            metrics.rollingScorePaiModerate,
                            metrics.rollingScorePaiHigh,
                            metrics.rollingScoreLowEwma,
                            metrics.rollingScoreModerateEwma,
                            metrics.rollingScoreHighEwma,
                            metrics.rollingTimeLowSeconds,
                            metrics.rollingTimeModerateSeconds,
                            metrics.rollingTimeHighSeconds,
                            metrics.polarizedScore,
                            metrics.rollingPolarizedScore,
                            metrics.rollingZoneAchievementLow,
                            metrics.rollingZoneAchievementModerate,
                            metrics.rollingZoneAchievementHigh,
                            metrics.dailyZoneAchievementLow,
                            metrics.dailyZoneAchievementModerate,
                            metrics.dailyZoneAchievementHigh
                    );
                    updateCount++;
                }
            }

            // Add summary statistics at the end
            AppLogger.i(TAG, "=== TRAINING METRICS SUMMARY ===");
            AppLogger.i(TAG, String.format("Total days processed: %d", totalDaysProcessed));
            AppLogger.i(TAG, String.format("Days with activity: %d (%.1f%%)",
                    daysWithActivity,
                    totalDaysProcessed > 0 ? (daysWithActivity * 100.0 / totalDaysProcessed) : 0));
            AppLogger.i(TAG, String.format("Days with single-zone data: %d (%.1f%%)",
                    daysSingleZone,
                    daysWithActivity > 0 ? (daysSingleZone * 100.0 / daysWithActivity) : 0));

            // Log data counts per method
            for (Map.Entry<Integer, Integer> entry : methodDataCounts.entrySet()) {
                AppLogger.i(TAG, String.format("Method %d: %d days of data",
                        entry.getKey(), entry.getValue()));
            }

            // Log the most recent 3 days with data
            List<LocalDate> sortedDates = new ArrayList<>(allMetrics.keySet());
            Collections.sort(sortedDates);
            int start = Math.max(0, sortedDates.size() - 3);
            if (start < sortedDates.size()) {
                AppLogger.i(TAG, "Most recent days with data:");
                for (int i = start; i < sortedDates.size(); i++) {
                    LocalDate date = sortedDates.get(i);
                    Map<Integer, TrimpRepository.TrainingMetrics> dayMetrics = allMetrics.get(date);
                    AppLogger.i(TAG, String.format("  %s: %d methods", date, dayMetrics.size()));
                }
            }

            perf.addMetric("updates", updateCount);
            perf.addMetric("methods", methodDataCounts.size());
            perf.addMetric("daysWithActivity", daysWithActivity);

            AppLogger.i(TAG, String.format("Training metrics stored: %d days, %d total updates",
                    allMetrics.size(), updateCount));
        } else {
            AppLogger.w(TAG, "No training metrics were generated");
        }

        perf.stop();
    }

    private String getMethodName(int methodId) {
        switch (methodId) {
            case AppConstants.TrimpMethods.CHENG: return "CHENG";
            case AppConstants.TrimpMethods.BANISTER: return "BANISTER";
            case AppConstants.TrimpMethods.ITRIMP: return "ITRIMP";
            case AppConstants.TrimpMethods.PAI: return "PAI";
            default: return "UNKNOWN";
        }
    }

    private int localDateToInt(LocalDate date) {
        return date.getYear() * 10000 + date.getMonthValue() * 100 + date.getDayOfMonth();
    }

    public RhrResult calculateRHR(Map<LocalDate, DailyHeartRates> dailyData, int deviceId) {
        PerformanceTracker perf = new PerformanceTracker(TAG, "RHR calculation");
        perf.addMetric("deviceId", deviceId);
        perf.addMetric("inputDays", dailyData.size());

        // Determine effective deviceId based on recovery source
        String recoverySource = settingsManager.getRecoveryDataSource();
        int effectiveDeviceId;
        if (AppConstants.RecoveryDataSource.ALWAYS_ALL.equals(recoverySource)) {
            effectiveDeviceId = -1;
        } else {
            effectiveDeviceId = deviceId;
        }

        AppLogger.i(TAG, "=== RHR calculation ===");
        AppLogger.i(TAG, String.format("Requested device ID: %d, Effective device ID: %d, Recovery source: %s",
                deviceId, effectiveDeviceId, recoverySource));
        AppLogger.i(TAG, String.format("Sleep window: %02d:%02d - %02d:%02d (%d minutes total)",
                settingsManager.getSleepStartHour(),
                settingsManager.getSleepStartMinute(),
                settingsManager.getSleepEndHour(),
                settingsManager.getSleepEndMinute(),
                calculateSleepWindowMinutes()));
        AppLogger.i(TAG, String.format("EWMA windows: acute=%d days, chronic=%d days",
                settingsManager.getRhrHrvAcuteWindow(),
                settingsManager.getRhrHrvChronicWindow()));

        long startTime = System.currentTimeMillis();

        TreeMap<LocalDate, Integer> historicalRHR = paiesqueDBManager.loadHistoricalRHR(effectiveDeviceId);
        perf.addMetric("historicalSize", historicalRHR.size());

        AppLogger.i(TAG, String.format("Loaded %d historical RHR records for device=%d",
                historicalRHR.size(), effectiveDeviceId));

        if (!historicalRHR.isEmpty()) {
            AppLogger.d(TAG, String.format("Historical RHR range: %s to %s (values: %d-%d bpm)",
                    historicalRHR.firstKey(), historicalRHR.lastKey(),
                    historicalRHR.firstEntry().getValue(), historicalRHR.lastEntry().getValue()));
        }

        RhrRepository rhrRepo = paiesqueDBManager.getRhrRepository();
        if (rhrRepo == null) {
            AppLogger.e(TAG, "RhrRepository not available - cannot calculate RHR");
            return null;
        }

        AppLogger.i(TAG, String.format("Processing %d days of heart rate data for RHR calculation",
                dailyData.size()));

        RHRService rhrService = new RHRService(historicalRHR, settingsManager, rhrRepo, effectiveDeviceId);
        Map<LocalDate, RhrResult> dailyEnhancedRhr = rhrService.calculateEnhancedDailyRHR(dailyData);
        perf.addMetric("newValues", dailyEnhancedRhr.size());

        AppLogger.i(TAG, String.format("Generated %d new daily RHR values", dailyEnhancedRhr.size()));

        // Update timestamp with latest processed date - use effectiveDeviceId
        if (!dailyEnhancedRhr.isEmpty()) {
            LocalDate latestDate = dailyEnhancedRhr.keySet().stream()
                    .max(LocalDate::compareTo).orElse(null);
            if (latestDate != null) {
                int latestDateInt = localDateToInt(latestDate);
                TimestampRepository timestampRepo = paiesqueDBManager.getTimestampRepository();
                if (timestampRepo != null) {
                    timestampRepo.updateLastProcessedDate(effectiveDeviceId,
                            AppConstants.TimestampTable.Types.RHR, latestDateInt);
                    AppLogger.d(TAG, String.format("Updated RHR timestamp for device %d to %s",
                            effectiveDeviceId, latestDate));
                }
            }

            dailyEnhancedRhr.forEach((date, result) -> {
                historicalRHR.put(date, result.getRhrValue());
            });
        }

        RHRSummaryCalculator summaryCalculator = new RHRSummaryCalculator();
        RHRSummary rhrSummary = summaryCalculator.getSummary(historicalRHR, effectiveDeviceId);

        int restingHeartRate = rhrSummary.currentBaselineRHR;

        // Log sample results (first 3 days)
        List<LocalDate> sampleDates = dailyEnhancedRhr.keySet().stream()
                .sorted().limit(3).collect(Collectors.toList());
        for (LocalDate sampleDate : sampleDates) {
            RhrResult result = dailyEnhancedRhr.get(sampleDate);
            AppLogger.d(TAG, String.format("Sample RHR - %s: %d bpm from %d readings (P%d)",
                    sampleDate, result.getRhrValue(), result.getSampleSize(),
                    result.getSampleSize() >= 300 ? 5 : (result.getSampleSize() >= 150 ? 8 : 15)));
        }

        // Calculate range
        if (!dailyEnhancedRhr.isEmpty()) {
            int min = Integer.MAX_VALUE;
            int max = 0;
            LocalDate minDate = null;
            LocalDate maxDate = null;

            for (Map.Entry<LocalDate, RhrResult> entry : dailyEnhancedRhr.entrySet()) {
                int val = entry.getValue().getRhrValue();
                if (val < min) {
                    min = val;
                    minDate = entry.getKey();
                }
                if (val > max) {
                    max = val;
                    maxDate = entry.getKey();
                }
            }
            AppLogger.d(TAG, String.format("New RHR range: %d-%d bpm (min %s, max %s)",
                    min, max, minDate, maxDate));
        }

        long duration = System.currentTimeMillis() - startTime;
        perf.addMetric("totalTimeMs", duration);

        AppLogger.i(TAG, String.format("RHR calculation complete: baseline=%d bpm, total records=%d, time=%dms",
                restingHeartRate, historicalRHR.size(), duration));

        RhrResult latestDailyResult = dailyEnhancedRhr.isEmpty() ? null :
                dailyEnhancedRhr.values().stream()
                        .reduce((first, second) -> second)
                        .orElse(null);

        if (latestDailyResult != null) {
            AppLogger.i(TAG, String.format("Latest daily RHR: %d bpm", latestDailyResult.getRhrValue()));
        } else {
            AppLogger.i(TAG, String.format("No new daily RHR, returning baseline: %d bpm", restingHeartRate));
        }

        perf.stop();

        return latestDailyResult != null ? latestDailyResult : new RhrResult(restingHeartRate, historicalRHR.size());
    }

    private int calculateSleepWindowMinutes() {
        int startHour = settingsManager.getSleepStartHour();
        int startMinute = settingsManager.getSleepStartMinute();
        int endHour = settingsManager.getSleepEndHour();
        int endMinute = settingsManager.getSleepEndMinute();

        int startTotal = startHour * 60 + startMinute;
        int endTotal = endHour * 60 + endMinute;

        return endTotal - startTotal;
    }

    public HrvResult calculateHRV(Map<LocalDate, List<HrvReading>> dailyData, int deviceId) {
        PerformanceTracker perf = new PerformanceTracker(TAG, "HRV calculation");
        perf.addMetric("deviceId", deviceId);
        perf.addMetric("inputDays", dailyData.size());

        // Determine effective deviceId based on recovery source
        String recoverySource = settingsManager.getRecoveryDataSource();
        int effectiveDeviceId;
        if (AppConstants.RecoveryDataSource.ALWAYS_ALL.equals(recoverySource)) {
            effectiveDeviceId = -1;
        } else {
            effectiveDeviceId = deviceId;
        }

        AppLogger.i(TAG, "=== HRV calculation ===");
        AppLogger.i(TAG, String.format("Requested device ID: %d, Effective device ID: %d, Recovery source: %s",
                deviceId, effectiveDeviceId, recoverySource));
        AppLogger.i(TAG, String.format("Sleep window: %02d:%02d - %02d:%02d (%d minutes total)",
                settingsManager.getSleepStartHour(),
                settingsManager.getSleepStartMinute(),
                settingsManager.getSleepEndHour(),
                settingsManager.getSleepEndMinute(),
                calculateSleepWindowMinutes()));
        AppLogger.i(TAG, String.format("EWMA windows: acute=%d days, chronic=%d days",
                settingsManager.getRhrHrvAcuteWindow(),
                settingsManager.getRhrHrvChronicWindow()));

        long startTime = System.currentTimeMillis();

        TreeMap<LocalDate, Double> historicalHRV = paiesqueDBManager.loadHistoricalHRV(effectiveDeviceId);
        perf.addMetric("historicalSize", historicalHRV.size());

        AppLogger.i(TAG, String.format("Loaded %d historical HRV records for device=%d",
                historicalHRV.size(), effectiveDeviceId));

        if (!historicalHRV.isEmpty()) {
            AppLogger.d(TAG, String.format("Historical HRV range: %s to %s (values: %.1f-%.1f ms)",
                    historicalHRV.firstKey(), historicalHRV.lastKey(),
                    historicalHRV.firstEntry().getValue(), historicalHRV.lastEntry().getValue()));
        }

        DailyHrvRepository dailyHrvRepo = paiesqueDBManager.getDailyHrvRepository();
        if (dailyHrvRepo == null) {
            AppLogger.e(TAG, "DailyHrvRepository not available - cannot calculate HRV");
            return null;
        }

        // Count total readings across all days
        int totalReadings = dailyData.values().stream().mapToInt(List::size).sum();
        perf.addMetric("totalReadings", totalReadings);

        AppLogger.i(TAG, String.format("Processing %d days of HRV data with %d total readings",
                dailyData.size(), totalReadings));

        HrvService hrvService = new HrvService(historicalHRV, settingsManager, dailyHrvRepo, effectiveDeviceId);
        Map<LocalDate, HrvResult> dailyHRV = hrvService.calculateDailyHRV(dailyData);
        perf.addMetric("newValues", dailyHRV.size());

        AppLogger.i(TAG, String.format("Generated %d daily HRV averages", dailyHRV.size()));

        if (!dailyHRV.isEmpty()) {
            LocalDate latestDate = dailyHRV.keySet().stream()
                    .max(LocalDate::compareTo).orElse(null);
            if (latestDate != null) {
                int latestDateInt = localDateToInt(latestDate);
                TimestampRepository timestampRepo = paiesqueDBManager.getTimestampRepository();
                if (timestampRepo != null) {
                    timestampRepo.updateLastProcessedDate(effectiveDeviceId,
                            AppConstants.TimestampTable.Types.HRV, latestDateInt);
                    AppLogger.d(TAG, String.format("Updated HRV timestamp for device %d to %s",
                            effectiveDeviceId, latestDate));
                }
            }

            // Log sample results (first 3 days)
            List<LocalDate> sampleDates = dailyHRV.keySet().stream()
                    .sorted().limit(3).collect(Collectors.toList());
            for (LocalDate sampleDate : sampleDates) {
                HrvResult result = dailyHRV.get(sampleDate);
                AppLogger.d(TAG, String.format("Sample HRV - %s: %.1f ms from %d readings",
                        sampleDate, result.getHrvAvg(), result.getSampleSize()));
            }

            // Calculate range
            double min = Double.MAX_VALUE;
            double max = 0;
            LocalDate minDate = null;
            LocalDate maxDate = null;

            for (Map.Entry<LocalDate, HrvResult> entry : dailyHRV.entrySet()) {
                double val = entry.getValue().getHrvAvg();
                if (val < min) {
                    min = val;
                    minDate = entry.getKey();
                }
                if (val > max) {
                    max = val;
                    maxDate = entry.getKey();
                }
            }
            AppLogger.d(TAG, String.format("New HRV range: %.1f-%.1f ms (min %s, max %s)",
                    min, max, minDate, maxDate));

            // Log quality metrics
            long validDays = dailyHRV.values().stream()
                    .filter(r -> r.getSampleSize() >= 5)
                    .count();
            AppLogger.d(TAG, String.format("HRV quality: %d/%d days with sufficient readings (>=5)",
                    validDays, dailyHRV.size()));
        }

        HrvResult latestResult = dailyHRV.isEmpty() ? null :
                dailyHRV.values().stream().reduce((first, second) -> second).orElse(null);

        long duration = System.currentTimeMillis() - startTime;
        perf.addMetric("totalTimeMs", duration);

        if (latestResult != null) {
            AppLogger.i(TAG, String.format("HRV calculation complete: latest=%.1f ms, avg=%.1f ms, days=%d, time=%dms",
                    latestResult.getHrvAvg(),
                    dailyHRV.values().stream().mapToDouble(HrvResult::getHrvAvg).average().orElse(0),
                    dailyHRV.size(), duration));
        } else {
            AppLogger.i(TAG, String.format("HRV calculation complete: no valid results, time=%dms", duration));
        }

        perf.stop();

        return latestResult;
    }

    // ========== GETTERS AND UTILITY METHODS ==========

    public int getRestingHR() {
        return settingsManager.getRHR();
    }

    public PaiesqueDBManager getPaiesqueDBManager() {
        return paiesqueDBManager;
    }

    public SettingsManager getSettingsManager() {
        return settingsManager;
    }

    public void closeDatabase() {
        if (paiesqueDBManager != null) {
            paiesqueDBManager.close();
        }
        if (healthConnectDataSource != null) {
            healthConnectDataSource.shutdown();
        }
    }

    public void cleanup() {
        AppLogger.d(TAG, "Cleaning up DataManager");
        closeDatabase();
        if (backgroundExecutor != null && !backgroundExecutor.isShutdown()) {
            backgroundExecutor.shutdown();
        }
    }

    public void cleanupAfterDelete() {
        if (this.paiesqueDBManager != null) {
            this.paiesqueDBManager.resetDatabase();
        }
        AppLogger.d(TAG, "DataManager cleanup after delete completed");
    }
}