package org.ojrandom.paiesque.data;

import android.content.Context;
import android.net.Uri;

import androidx.health.connect.client.records.HeartRateRecord;
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord;

import org.ojrandom.paiesque.data.healthconnect.HealthConnectDataSource;
import org.ojrandom.paiesque.data.healthconnect.HealthConnectHelper;
import org.ojrandom.paiesque.data.repositories.DeviceRepository;
import org.ojrandom.paiesque.data.repositories.HeartRateRepository;
import org.ojrandom.paiesque.data.repositories.HrvRepository;
import org.ojrandom.paiesque.data.repositories.DailyHrvRepository;
import org.ojrandom.paiesque.data.repositories.RhrRepository;
import org.ojrandom.paiesque.data.repositories.TimestampRepository;
import org.ojrandom.paiesque.data.repositories.TrimpRepository;
import org.ojrandom.paiesque.hrv.HrvResult;
import org.ojrandom.paiesque.hrv.HrvService;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.pai.TrimpCalculator;
import org.ojrandom.paiesque.rhr.RHRService;
import org.ojrandom.paiesque.rhr.RHRSummary;
import org.ojrandom.paiesque.rhr.RHRSummaryCalculator;
import org.ojrandom.paiesque.rhr.RhrResult;
import org.ojrandom.paiesque.training.TrainingMetricsCalculator;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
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
        AppLogger.i(TAG, "=== Health Connect import started ===");

        final DatabaseProgressListener finalListener = listener;

        backgroundExecutor.execute(() -> {
            boolean hasError = false;
            String errorMessage = null;

            try {
                runOnUiThread(() -> {
                    if (finalListener != null) finalListener.onProgress("Checking Health Connect...");
                });

                if (!healthConnectDataSource.isHealthConnectAvailable()) {
                    String error = "Health Connect is not available on this device";
                    AppLogger.e(TAG, error);
                    runOnUiThread(() -> {
                        if (finalListener != null) {
                            finalListener.onError(error);
                            finalListener.onComplete(false);
                        }
                    });
                    return;
                }

                runOnUiThread(() -> {
                    if (finalListener != null) finalListener.onProgress("Reading heart rate data...");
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

                if (heartRateRecords != null && !heartRateRecords.isEmpty()) {
                    AppLogger.i(TAG, "Read " + heartRateRecords.size() + " heart rate records from Health Connect");

                    runOnUiThread(() -> {
                        if (finalListener != null) finalListener.onProgress("Processing devices from heart rate data...");
                    });

                    Map<String, HealthConnectHelper.HealthConnectDevice> healthConnectDevices =
                            healthConnectDataSource.extractDevicesFromRecords(heartRateRecords);

                    if (healthConnectDevices != null && !healthConnectDevices.isEmpty()) {
                        initializeDevicesFromHealthConnect(healthConnectDevices);

                        DeviceRepository deviceRepo = paiesqueDBManager.getDeviceRepository();
                        if (deviceRepo == null) {
                            AppLogger.e(TAG, "DeviceRepository not available");
                            return;
                        }
                        Map<String, Long> deviceIdMap = deviceRepo.getDeviceIdMapping(healthConnectDevices);

                        if (deviceIdMap != null && !deviceIdMap.isEmpty()) {
                            runOnUiThread(() -> {
                                if (finalListener != null) finalListener.onProgress("Processing " + heartRateRecords.size() + " heart rate records...");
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
                                        if (finalListener != null) finalListener.onProgress("Storing heart rate data...");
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

                // HRV PROCESSING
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
                    AppLogger.i(TAG, "Read " + hrvRecords.size() + " HRV records from Health Connect");

                    runOnUiThread(() -> {
                        if (finalListener != null) finalListener.onProgress("Processing devices from HRV data...");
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
                                if (finalListener != null) finalListener.onProgress("Processing " + hrvRecords.size() + " HRV records...");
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
                                        if (finalListener != null) finalListener.onProgress("Storing HRV data...");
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

        int filterHR = (int)(minThreshold * 0.8);
        filterHR = Math.max(filterHR, hrRest);

        return filterHR;
    }

    private int convertThresholdToBpm(String thresholdType, int hrRest, int hrMax) {
        switch (thresholdType) {
            case AppConstants.TrimpThresholdTypes.HRREST:
                return hrRest;
            case AppConstants.TrimpThresholdTypes.HRMAX_50:
                return (int)Math.round(hrMax * 0.5);
            case AppConstants.TrimpThresholdTypes.HRR_50:
                return hrRest + (int)Math.round((hrMax - hrRest) * 0.5);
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

    public List<Map<String, String>> calculateTRIMP(Map<LocalDate, DailyHeartRates> dailyData, int deviceId) {
        int restingHR = settingsManager.getRHR();
        int maxHR = settingsManager.getMaxHR();

        AppLogger.i(TAG, "TRIMP calculation: " + dailyData.size() + " days for device " + deviceId);

        TrimpCalculator trimpCalculator = new TrimpCalculator(restingHR, maxHR, settingsManager);

        Map<LocalDate, Map<Integer, TrimpCalculator.DailyTrimpResult>> allDailyResults = new HashMap<>();
        Map<LocalDate, Double> paiLikeScores = new HashMap<>();

        double minTrimp = Double.MAX_VALUE;
        double maxTrimp = 0;
        LocalDate minDate = null;
        LocalDate maxDate = null;

        if (!dailyData.isEmpty()) {
            for (Map.Entry<LocalDate, DailyHeartRates> entry : dailyData.entrySet()) {
                LocalDate date = entry.getKey();
                DailyHeartRates dailyRates = entry.getValue();

                if (dailyRates.getCount() < 10) {
                    continue;
                }

                List<HRPoint> hrPoints = dailyRates.getRecords().stream()
                        .map(record -> new HRPoint(
                                record.getTimestamp(),
                                record.getHeartRate(),
                                record.getMinutesOfDay()
                        ))
                        .collect(Collectors.toList());

                Map<Integer, TrimpCalculator.DailyTrimpResult> dayResults = new HashMap<>();

                dayResults.put(AppConstants.TrimpMethods.CHENG,
                        trimpCalculator.calculateDailyTrimp(hrPoints, AppConstants.TrimpMethods.CHENG));
                dayResults.put(AppConstants.TrimpMethods.BANISTER,
                        trimpCalculator.calculateDailyTrimp(hrPoints, AppConstants.TrimpMethods.BANISTER));
                dayResults.put(AppConstants.TrimpMethods.ITRIMP,
                        trimpCalculator.calculateDailyTrimp(hrPoints, AppConstants.TrimpMethods.ITRIMP));

                TrimpCalculator.DailyTrimpResult paiResult =
                        trimpCalculator.calculateDailyTrimp(hrPoints, AppConstants.TrimpMethods.PAI);
                dayResults.put(AppConstants.TrimpMethods.PAI, paiResult);

                allDailyResults.put(date, dayResults);
                paiLikeScores.put(date, paiResult.totalTrimp);

                // Track min/max for summary
                if (paiResult.totalTrimp > maxTrimp) {
                    maxTrimp = paiResult.totalTrimp;
                    maxDate = date;
                }
                if (paiResult.totalTrimp < minTrimp) {
                    minTrimp = paiResult.totalTrimp;
                    minDate = date;
                }
            }

            if (!allDailyResults.isEmpty()) {
                paiesqueDBManager.storeDailyTrimpScores(allDailyResults, deviceId);
                calculateAndStoreTrainingMetrics(deviceId, allDailyResults.keySet());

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

        List<Map<String, String>> rollingPAI = trimpCalculator.calculate7DayRollingTrimp(paiLikeScores);

        if (!rollingPAI.isEmpty()) {
            paiesqueDBManager.storeHistoricalRollingPAI(rollingPAI, deviceId);
        }

        // Log sample of results (first 3 days with data)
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

        AppLogger.d(TAG, String.format("TRIMP range: %.1f-%.1f (max %s)", minTrimp, maxTrimp, maxDate));
        AppLogger.d(TAG, "TRIMP calculations complete: " + allDailyResults.size() + " days processed");
        return rollingPAI;
    }

    private void calculateAndStoreTrainingMetrics(int deviceId, Set<LocalDate> newDates) {
        AppLogger.d(TAG, "Calculating training metrics for device=" + deviceId);

        TrimpRepository trimpRepo = paiesqueDBManager.getTrimpRepository();
        if (trimpRepo == null) {
            AppLogger.e(TAG, "TrimpRepository not available");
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

        double targetLow = settingsManager.getPolarizedTargetLow();
        double targetModerate = settingsManager.getPolarizedTargetModerate();
        double targetHigh = settingsManager.getPolarizedTargetHigh();

        for (int methodId : methods) {
            TreeMap<LocalDate, Double> historicalTrimp = trimpRepo.loadTrimpScores(deviceId, methodId);
            if (historicalTrimp.isEmpty()) {
                continue;
            }

            Map<LocalDate, double[]> rawScoreZones = trimpRepo.loadZoneScoreData(deviceId, methodId);
            TreeMap<LocalDate, double[]> scoreZoneMap = new TreeMap<>(rawScoreZones);

            Map<LocalDate, double[]> rawTimeZones = trimpRepo.loadZoneTimeData(deviceId, methodId);
            TreeMap<LocalDate, double[]> timeZoneMap = new TreeMap<>(rawTimeZones);

            // Map to store daily zone target achievements for rolling calculation
            TreeMap<LocalDate, double[]> dailyAchievementMap = new TreeMap<>();

            double[] previousEWMA = null;
            LocalDate previousDate = null;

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

                // Calculate daily zone target achievement
                double totalSeconds = lowSeconds + modSeconds + highSeconds;
                double[] zoneAchievement = TrainingMetricsCalculator.calculateZoneTargetAchievement(
                        totalSeconds, lowSeconds, modSeconds, highSeconds,
                        targetLow, targetModerate, targetHigh);

                // Store daily achievement for rolling calculation
                dailyAchievementMap.put(date, new double[]{
                        zoneAchievement[0],
                        zoneAchievement[1],
                        zoneAchievement[2]
                });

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

                Double rollingScoreLow = null, rollingScoreMod = null, rollingScoreHigh = null;
                if (!scoreZoneMap.isEmpty()) {
                    double[] rollingScores = TrainingMetricsCalculator.calculateRollingScoreSums(
                            scoreZoneMap, date);
                    if (rollingScores != null) {
                        rollingScoreLow = rollingScores[0];
                        rollingScoreMod = rollingScores[1];
                        rollingScoreHigh = rollingScores[2];
                    }
                }

                Double rollingScoreLowEwma = null, rollingScoreModEwma = null, rollingScoreHighEwma = null;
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

            // Second pass: Store all metrics including rolling achievements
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

                // Get daily achievement for this date
                double[] dailyAchievement = dailyAchievementMap.get(date);

                // Get rolling achievements for this date
                Double rollingAchievementLow = rollingAchievements.containsKey(date) ?
                        rollingAchievements.get(date)[0] : null;
                Double rollingAchievementMod = rollingAchievements.containsKey(date) ?
                        rollingAchievements.get(date)[1] : null;
                Double rollingAchievementHigh = rollingAchievements.containsKey(date) ?
                        rollingAchievements.get(date)[2] : null;

                double totalSeconds = lowSeconds + modSeconds + highSeconds;

                TrainingMetricsCalculator.EwmaResult ewmaResult = TrainingMetricsCalculator.calculateEWMA_ACWR(
                        historicalTrimp, date, acuteWindow, chronicWindow, uncoupled);

                Double acwrEwma = (ewmaResult != null) ? ewmaResult.acwr : null;
                Double ewma7d = (ewmaResult != null) ? ewmaResult.ewma7d : null;
                Double ewma30d = (ewmaResult != null) ? ewmaResult.ewma30d : null;

                Double polarizedScore = null;
                if (totalSeconds > 0) {
                    TrainingMetricsCalculator.PolarizedResult polarized =
                            TrainingMetricsCalculator.calculatePolarizedScore(
                                    totalSeconds, lowSeconds, modSeconds, highSeconds,
                                    targetLow, targetModerate, targetHigh);
                    polarizedScore = polarized.score;
                }

                Double rollingScoreLow = null, rollingScoreMod = null, rollingScoreHigh = null;
                if (!scoreZoneMap.isEmpty()) {
                    double[] rollingScores = TrainingMetricsCalculator.calculateRollingScoreSums(
                            scoreZoneMap, date);
                    if (rollingScores != null) {
                        rollingScoreLow = rollingScores[0];
                        rollingScoreMod = rollingScores[1];
                        rollingScoreHigh = rollingScores[2];
                    }
                }

                Double rollingScoreLowEwma = null, rollingScoreModEwma = null, rollingScoreHighEwma = null;
                if (!scoreZoneMap.isEmpty() && previousEWMA != null) {
                    double[] ewmaScores = TrainingMetricsCalculator.calculateRollingScoreEWMA(
                            scoreZoneMap, date, lambda, previousEWMA);
                    if (ewmaScores != null) {
                        rollingScoreLowEwma = ewmaScores[0];
                        rollingScoreModEwma = ewmaScores[1];
                        rollingScoreHighEwma = ewmaScores[2];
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

                // Store all metrics including the new rolling zone target achievements
                allMetrics.computeIfAbsent(date, k -> new HashMap<>())
                        .put(methodId, new TrimpRepository.TrainingMetrics(
                                acwrEwma, ewma7d, ewma30d,
                                polarizedScore, zoneLowPct, zoneModPct, zoneHighPct,
                                rollingScoreLow, rollingScoreMod, rollingScoreHigh,
                                rollingScoreLowEwma, rollingScoreModEwma, rollingScoreHighEwma,
                                rollingTimeLow, rollingTimeMod, rollingTimeHigh,
                                zoneLowPct, zoneModPct, zoneHighPct,
                                rollingPolarizedScore,
                                rollingAchievementLow,    // NEW: rolling zone target achievement
                                rollingAchievementMod,    // NEW: rolling zone target achievement
                                rollingAchievementHigh)); // NEW: rolling zone target achievement
            }
        }

        if (!allMetrics.isEmpty()) {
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
                            null, null, null, // rolling zone percentages (not used)
                            metrics.rollingScoreLow,
                            metrics.rollingScoreModerate,
                            metrics.rollingScoreHigh,
                            metrics.rollingScoreLowEwma,
                            metrics.rollingScoreModerateEwma,
                            metrics.rollingScoreHighEwma,
                            metrics.rollingTimeLowSeconds,
                            metrics.rollingTimeModerateSeconds,
                            metrics.rollingTimeHighSeconds,
                            metrics.polarizedScore,
                            metrics.rollingPolarizedScore,
                            metrics.rollingZoneAchievementLow,    // NEW
                            metrics.rollingZoneAchievementModerate, // NEW
                            metrics.rollingZoneAchievementHigh     // NEW
                    );
                }
            }

            AppLogger.d(TAG, "Training metrics stored for " + allMetrics.size() + " days (including rolling zone achievements)");
        }
    }

    private int localDateToInt(LocalDate date) {
        return date.getYear() * 10000 + date.getMonthValue() * 100 + date.getDayOfMonth();
    }

    public RhrResult calculateRHR(Map<LocalDate, DailyHeartRates> dailyData, int deviceId) {
        // Determine effective deviceId based on recovery source
        String recoverySource = settingsManager.getRecoveryDataSource();
        int effectiveDeviceId;
        if (AppConstants.RecoveryDataSource.ALWAYS_ALL.equals(recoverySource)) {
            effectiveDeviceId = -1;
        } else {
            effectiveDeviceId = deviceId;
        }

        AppLogger.d(TAG, "=== RHR calculation ===");
        AppLogger.d(TAG, "RHR source: " + (effectiveDeviceId == -1 ? "ALWAYS_ALL" : "SAME_AS_TRAINING") +
                ", deviceId=" + effectiveDeviceId);

        long startTime = System.currentTimeMillis();

        TreeMap<LocalDate, Integer> historicalRHR = paiesqueDBManager.loadHistoricalRHR(effectiveDeviceId);
        AppLogger.d(TAG, "Loaded " + historicalRHR.size() + " historical RHR records for device=" + effectiveDeviceId);

        RhrRepository rhrRepo = paiesqueDBManager.getRhrRepository();
        if (rhrRepo == null) {
            AppLogger.e(TAG, "RhrRepository not available");
            return null;
        }

        RHRService rhrService = new RHRService(historicalRHR, settingsManager, rhrRepo, effectiveDeviceId);
        Map<LocalDate, RhrResult> dailyEnhancedRhr = rhrService.calculateEnhancedDailyRHR(dailyData);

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
            AppLogger.d(TAG, String.format("RHR range: %d-%d bpm (min %s, max %s)", min, max, minDate, maxDate));
        }

        AppLogger.d(TAG, "RHR calculation complete: baseline=" + restingHeartRate +
                " bpm, total records=" + historicalRHR.size() +
                " in " + (System.currentTimeMillis() - startTime) + "ms");

        RhrResult latestDailyResult = dailyEnhancedRhr.isEmpty() ? null :
                dailyEnhancedRhr.values().stream()
                        .reduce((first, second) -> second)
                        .orElse(null);

        if (latestDailyResult != null) {
            return latestDailyResult;
        } else {
            return new RhrResult(restingHeartRate, historicalRHR.size());
        }
    }

    public HrvResult calculateHRV(Map<LocalDate, List<HrvReading>> dailyData, int deviceId) {
        // Determine effective deviceId based on recovery source
        String recoverySource = settingsManager.getRecoveryDataSource();
        int effectiveDeviceId;
        if (AppConstants.RecoveryDataSource.ALWAYS_ALL.equals(recoverySource)) {
            effectiveDeviceId = -1;
        } else {
            effectiveDeviceId = deviceId;
        }

        AppLogger.d(TAG, "=== HRV calculation ===");
        AppLogger.d(TAG, "HRV source: " + (effectiveDeviceId == -1 ? "ALWAYS_ALL" : "SAME_AS_TRAINING") +
                ", deviceId=" + effectiveDeviceId);

        TreeMap<LocalDate, Double> historicalHRV = paiesqueDBManager.loadHistoricalHRV(effectiveDeviceId);
        AppLogger.d(TAG, "Loaded " + historicalHRV.size() + " historical HRV records for device=" + effectiveDeviceId);

        DailyHrvRepository dailyHrvRepo = paiesqueDBManager.getDailyHrvRepository();
        if (dailyHrvRepo == null) {
            AppLogger.e(TAG, "DailyHrvRepository not available");
            return null;
        }

        HrvService hrvService = new HrvService(historicalHRV, settingsManager, dailyHrvRepo, effectiveDeviceId);
        Map<LocalDate, HrvResult> dailyHRV = hrvService.calculateDailyHRV(dailyData);

        if (!dailyHRV.isEmpty()) {
            LocalDate latestDate = dailyHRV.keySet().stream()
                    .max(LocalDate::compareTo).orElse(null);
            if (latestDate != null) {
                int latestDateInt = localDateToInt(latestDate);
                TimestampRepository timestampRepo = paiesqueDBManager.getTimestampRepository();
                if (timestampRepo != null) {
                    timestampRepo.updateLastProcessedDate(effectiveDeviceId,
                            AppConstants.TimestampTable.Types.HRV, latestDateInt);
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
            AppLogger.d(TAG, String.format("HRV range: %.1f-%.1f ms (min %s, max %s)", min, max, minDate, maxDate));
        }

        HrvResult latestResult = dailyHRV.isEmpty() ? null :
                dailyHRV.values().stream().reduce((first, second) -> second).orElse(null);

        if (latestResult != null) {
            AppLogger.d(TAG, "HRV calculation complete: avg=" + String.format("%.1f", latestResult.getHrvAvg()) +
                    " ms, days=" + dailyHRV.size());
        } else {
            AppLogger.d(TAG, "HRV calculation complete: no valid results");
        }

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