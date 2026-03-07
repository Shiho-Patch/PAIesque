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

        AppLogger.d(TAG, "DataManager singleton instance created");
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
        AppLogger.d(TAG, "=== initializeFromHealthConnect START (with HRV) ===");

        // Create final copies for lambda
        final DatabaseProgressListener finalListener = listener;

        // Run the entire sync on a background thread
        backgroundExecutor.execute(() -> {
            boolean hasError = false;
            String errorMessage = null;

            try {
                runOnUiThread(() -> {
                    if (finalListener != null) finalListener.onProgress("Checking Health Connect...");
                });
                AppLogger.d(TAG, "Step 1: Checking Health Connect availability");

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
                    if (finalListener != null) finalListener.onProgress("Step 2: Health Connect is available");
                });
                AppLogger.d(TAG, "Step 2: Health Connect is available");

                // ============ HEART RATE PROCESSING ============
                runOnUiThread(() -> {
                    if (finalListener != null) finalListener.onProgress("Reading heart rate data...");
                });

                String lastSyncStr = settingsManager.getStringSetting("health_connect_last_sync", "0");
                long lastSync = Long.parseLong(lastSyncStr);
                boolean isFirstImport = (lastSync == 0);

                AppLogger.i(TAG, "Last sync timestamp: " + lastSync +
                        (isFirstImport ? " (FIRST IMPORT - getting all data)" : " (getting data since last sync)"));

                List<HeartRateRecord> heartRateRecords;
                if (isFirstImport) {
                    heartRateRecords = healthConnectDataSource.readAllHeartRateRecords();
                } else {
                    heartRateRecords = healthConnectDataSource.readHeartRateRecordsSince(lastSync);
                }

                AppLogger.d(TAG, "=== STEP 3: Read " + (heartRateRecords != null ? heartRateRecords.size() : 0) +
                        " heart rate records" + (isFirstImport ? " (all time)" : " (since last sync)"));

                if (heartRateRecords != null && !heartRateRecords.isEmpty()) {
                    AppLogger.i(TAG, "Read " + heartRateRecords.size() + " heart rate records from Health Connect");

                    runOnUiThread(() -> {
                        if (finalListener != null) finalListener.onProgress("Processing devices from heart rate data...");
                    });

                    Map<String, HealthConnectHelper.HealthConnectDevice> healthConnectDevices =
                            healthConnectDataSource.extractDevicesFromRecords(heartRateRecords);
                    AppLogger.d(TAG, "=== STEP 4: Extracted " + (healthConnectDevices != null ? healthConnectDevices.size() : 0) + " devices from heart rate records");

                    if (healthConnectDevices != null && !healthConnectDevices.isEmpty()) {
                        AppLogger.d(TAG, "=== STEP 5: About to initialize devices in database");
                        initializeDevicesFromHealthConnect(healthConnectDevices);
                        AppLogger.d(TAG, "=== STEP 6: Devices initialized successfully");

                        AppLogger.d(TAG, "=== STEP 7: About to get device ID mapping");
                        DeviceRepository deviceRepo = paiesqueDBManager.getDeviceRepository();
                        if (deviceRepo == null) {
                            AppLogger.e(TAG, "DeviceRepository not available");
                            return;
                        }
                        Map<String, Long> deviceIdMap = deviceRepo.getDeviceIdMapping(healthConnectDevices);
                        AppLogger.d(TAG, "=== STEP 8: Got device ID mapping, size=" + (deviceIdMap != null ? deviceIdMap.size() : 0));

                        if (deviceIdMap != null && !deviceIdMap.isEmpty()) {
                            runOnUiThread(() -> {
                                if (finalListener != null) finalListener.onProgress("Processing " + heartRateRecords.size() + " heart rate records...");
                            });

                            AppLogger.d(TAG, "=== STEP 9: About to prepare heart rate batches");
                            Map<String, List<HealthConnectHelper.HeartRateSample>> heartRateBatches =
                                    healthConnectDataSource.prepareHeartRateBatches(heartRateRecords, healthConnectDevices);
                            AppLogger.d(TAG, "=== STEP 10: Prepared " + (heartRateBatches != null ? heartRateBatches.size() : 0) + " heart rate device batches");

                            if (heartRateBatches != null && !heartRateBatches.isEmpty()) {
                                Map<Long, List<Object[]>> deviceBatches = new HashMap<>();
                                Map<Long, String> deviceNames = new HashMap<>();

                                int totalSamples = 0;
                                for (List<HealthConnectHelper.HeartRateSample> samples : heartRateBatches.values()) {
                                    totalSamples += samples.size();
                                }
                                AppLogger.i(TAG, "Total unique heart rate samples across all devices: " + totalSamples);

                                AppLogger.d(TAG, "=== STEP 11: Converting heart rate samples to database format");
                                for (Map.Entry<String, List<HealthConnectHelper.HeartRateSample>> entry : heartRateBatches.entrySet()) {
                                    String deviceIdentifier = entry.getKey();
                                    Long deviceId = deviceIdMap.get(deviceIdentifier);

                                    if (deviceId != null) {
                                        List<HealthConnectHelper.HeartRateSample> samples = entry.getValue();
                                        AppLogger.d(TAG, "Device " + deviceIdentifier + " has " + samples.size() + " unique heart rate samples");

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

                                        AppLogger.d(TAG, "Created " + batchData.size() + " database rows for device " +
                                                (deviceInfo != null ? deviceInfo.getModel() : "Unknown"));
                                    }
                                }

                                if (!deviceBatches.isEmpty()) {
                                    AppLogger.d(TAG, "=== STEP 12: About to store heart rate data in database");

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
                                        AppLogger.d(TAG, "=== STEP 13: Calling processHeartRateBatches with " + deviceBatches.size() + " device batches");
                                        int heartRateInserted = heartRateRepo.processHeartRateBatches(deviceBatches, deviceNames);
                                        paiesqueDBManager.getWritableDatabase().setTransactionSuccessful();

                                        AppLogger.i(TAG, "Successfully stored " + heartRateInserted + " heart rate records");
                                        AppLogger.d(TAG, "=== STEP 14: Heart rate data storage complete");

                                    } finally {
                                        try {
                                            if (paiesqueDBManager.getWritableDatabase().inTransaction()) {
                                                paiesqueDBManager.getWritableDatabase().endTransaction();
                                                AppLogger.d(TAG, "Heart rate transaction ended on background thread");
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
                    AppLogger.w(TAG, "No heart rate records found, continuing with HRV only");
                }

                // ============ HRV PROCESSING ============
                runOnUiThread(() -> {
                    if (finalListener != null) finalListener.onProgress("Reading HRV data...");
                });

                List<HeartRateVariabilityRmssdRecord> hrvRecords;
                if (isFirstImport) {
                    hrvRecords = healthConnectDataSource.readAllHrvRecords();
                } else {
                    hrvRecords = healthConnectDataSource.readHrvRecordsSince(lastSync);
                }

                AppLogger.d(TAG, "=== STEP 15: Read " + (hrvRecords != null ? hrvRecords.size() : 0) +
                        " HRV records" + (isFirstImport ? " (all time)" : " (since last sync)"));

                if (hrvRecords != null && !hrvRecords.isEmpty()) {
                    AppLogger.i(TAG, "Read " + hrvRecords.size() + " HRV records from Health Connect");

                    runOnUiThread(() -> {
                        if (finalListener != null) finalListener.onProgress("Processing devices from HRV data...");
                    });

                    Map<String, HealthConnectHelper.HealthConnectDevice> hrvDevices =
                            healthConnectDataSource.extractDevicesFromHrvRecords(hrvRecords);
                    AppLogger.d(TAG, "=== STEP 16: Extracted " + (hrvDevices != null ? hrvDevices.size() : 0) + " devices from HRV records");

                    if (hrvDevices != null && !hrvDevices.isEmpty()) {
                        initializeDevicesFromHealthConnect(hrvDevices);
                        AppLogger.d(TAG, "=== STEP 17: HRV devices initialized");

                        DeviceRepository deviceRepo = paiesqueDBManager.getDeviceRepository();
                        if (deviceRepo == null) {
                            AppLogger.e(TAG, "DeviceRepository not available");
                            return;
                        }
                        Map<String, Long> hrvDeviceIdMap = deviceRepo.getDeviceIdMapping(hrvDevices);
                        AppLogger.d(TAG, "=== STEP 18: Got HRV device ID mapping, size=" + (hrvDeviceIdMap != null ? hrvDeviceIdMap.size() : 0));

                        if (hrvDeviceIdMap != null && !hrvDeviceIdMap.isEmpty()) {
                            runOnUiThread(() -> {
                                if (finalListener != null) finalListener.onProgress("Processing " + hrvRecords.size() + " HRV records...");
                            });

                            AppLogger.d(TAG, "=== STEP 19: About to prepare HRV batches");
                            Map<String, List<HealthConnectHelper.HrvSample>> hrvBatches =
                                    healthConnectDataSource.prepareHrvBatches(hrvRecords, hrvDevices);
                            AppLogger.d(TAG, "=== STEP 20: Prepared " + (hrvBatches != null ? hrvBatches.size() : 0) + " HRV device batches");

                            if (hrvBatches != null && !hrvBatches.isEmpty()) {
                                Map<Long, List<Object[]>> hrvDeviceBatches = new HashMap<>();
                                Map<Long, String> hrvDeviceNames = new HashMap<>();

                                int totalHrvSamples = 0;
                                for (List<HealthConnectHelper.HrvSample> samples : hrvBatches.values()) {
                                    totalHrvSamples += samples.size();
                                }
                                AppLogger.i(TAG, "Total unique HRV samples across all devices: " + totalHrvSamples);

                                AppLogger.d(TAG, "=== STEP 21: Converting HRV samples to database format");
                                for (Map.Entry<String, List<HealthConnectHelper.HrvSample>> entry : hrvBatches.entrySet()) {
                                    String deviceIdentifier = entry.getKey();
                                    Long deviceId = hrvDeviceIdMap.get(deviceIdentifier);

                                    if (deviceId != null) {
                                        List<HealthConnectHelper.HrvSample> samples = entry.getValue();
                                        AppLogger.d(TAG, "Device " + deviceIdentifier + " has " + samples.size() + " unique HRV samples");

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

                                        AppLogger.d(TAG, "Created " + batchData.size() + " HRV database rows for device " +
                                                (deviceInfo != null ? deviceInfo.getModel() : "Unknown"));
                                    }
                                }

                                if (!hrvDeviceBatches.isEmpty()) {
                                    AppLogger.d(TAG, "=== STEP 22: About to store HRV data in database");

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
                                        AppLogger.d(TAG, "=== STEP 23: Calling processHrvBatches with " + hrvDeviceBatches.size() + " device batches");
                                        int hrvInserted = hrvRepo.processHrvBatches(hrvDeviceBatches, hrvDeviceNames);
                                        paiesqueDBManager.getWritableDatabase().setTransactionSuccessful();

                                        AppLogger.i(TAG, "Successfully stored " + hrvInserted + " HRV records");
                                        AppLogger.d(TAG, "=== STEP 24: HRV data storage complete");

                                    } finally {
                                        try {
                                            if (paiesqueDBManager.getWritableDatabase().inTransaction()) {
                                                paiesqueDBManager.getWritableDatabase().endTransaction();
                                                AppLogger.d(TAG, "HRV transaction ended on background thread");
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
                    AppLogger.i(TAG, "No HRV records found in Health Connect");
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

            AppLogger.d(TAG, "Health Connect initialization " + (finalIsReady ? "successful" : "failed") + " (HRV included)");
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
                    AppLogger.d(TAG, "Created new device: " + device.getModel() +
                            " (ID: " + existingId +
                            ", manufacturer: " + device.getManufacturer() +
                            ", type: " + device.getType() +
                            ", package: " + device.getPackageName() + ")");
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
        AppLogger.d(TAG, "Updated Health Connect sync checkpoint: " + currentTime);
    }

    public boolean isHealthConnectAvailable() {
        return healthConnectDataSource.isHealthConnectAvailable();
    }

    @Deprecated
    public synchronized boolean initializeDatabase(Uri databaseUri, DatabaseProgressListener listener) {
        AppLogger.w(TAG, "initializeDatabase() called - Gadgetbridge import is no longer supported");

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
     *
     * @param deviceId The selected device ID from MainActivity (never overridden)
     */
    public Map<LocalDate, DailyHeartRates> loadDailyHeartRatesForTRIMP(int deviceId) {
        TimestampRepository timestampRepo = paiesqueDBManager.getTimestampRepository();
        int lastProcessedDate = 0;
        if (timestampRepo != null) {
            lastProcessedDate = timestampRepo.getLastProcessedDate(deviceId,
                    AppConstants.TimestampTable.Types.TRIMP);
        }

        int filterHR = calculateDatabaseFilterHR();

        AppLogger.d(TAG, "Loading heart rate data for TRIMP with filter: " + filterHR +
                " bpm, lastProcessed=" + lastProcessedDate + ", deviceId=" + deviceId);

        return paiesqueDBManager.getDailyHeartRates(deviceId, lastProcessedDate, filterHR);
    }

    /**
     * Calculate database filter HR based on minimum threshold across all methods
     */
    private int calculateDatabaseFilterHR() {
        int hrRest = settingsManager.getManualRHR();
        int hrMax = settingsManager.getManualHrmax();

        // Get threshold types for all four methods
        String[] thresholdTypes = {
                settingsManager.getTrimpThresholdMethod1(),
                settingsManager.getTrimpThresholdMethod2(),
                settingsManager.getTrimpThresholdMethod3(),
                settingsManager.getTrimpThresholdMethod4()
        };

        // Find minimum threshold in BPM
        int minThreshold = Integer.MAX_VALUE;
        for (String type : thresholdTypes) {
            int thresholdBpm = convertThresholdToBpm(type, hrRest, hrMax);
            if (thresholdBpm < minThreshold) {
                minThreshold = thresholdBpm;
            }
        }

        // Apply 80% factor and ensure not below resting HR
        int filterHR = (int)(minThreshold * 0.8);
        filterHR = Math.max(filterHR, hrRest);

        AppLogger.d(TAG, String.format("Database filter: minThreshold=%d, filterHR=%d, hrRest=%d",
                minThreshold, filterHR, hrRest));

        return filterHR;
    }

    /**
     * Convert threshold type to actual BPM value
     */
    private int convertThresholdToBpm(String thresholdType, int hrRest, int hrMax) {
        switch (thresholdType) {
            case AppConstants.TrimpThresholdTypes.HRREST:
                return hrRest;
            case AppConstants.TrimpThresholdTypes.HRMAX_50:
                return (int)Math.round(hrMax * 0.5);
            case AppConstants.TrimpThresholdTypes.HRR_50:
                return hrRest + (int)Math.round((hrMax - hrRest) * 0.5);
            default:
                AppLogger.w(TAG, "Unknown threshold type: " + thresholdType + ", using HRrest");
                return hrRest;
        }
    }

    /**
     * Load heart rate data for RHR calculations
     * NEW: Respects recovery data source setting
     *
     * @param deviceId The selected device ID from MainActivity (may be overridden to -1)
     */
    public Map<LocalDate, DailyHeartRates> loadDailyHeartRatesForRHR(int deviceId) {
        // Check recovery data source setting
        String recoverySource = settingsManager.getRecoveryDataSource();
        int actualDeviceId;

        if (AppConstants.RecoveryDataSource.ALWAYS_ALL.equals(recoverySource)) {
            // Always use merged device (-1) for RHR
            actualDeviceId = -1;
            AppLogger.d(TAG, "Recovery source = ALWAYS_ALL, using deviceId = -1 for RHR (original was " + deviceId + ")");
        } else {
            // Same as training device
            actualDeviceId = deviceId;
            AppLogger.d(TAG, "Recovery source = SAME_AS_TRAINING, using deviceId = " + deviceId + " for RHR");
        }

        TimestampRepository timestampRepo = paiesqueDBManager.getTimestampRepository();
        int lastProcessedDate = 0;
        if (timestampRepo != null) {
            lastProcessedDate = timestampRepo.getLastProcessedDate(actualDeviceId,
                    AppConstants.TimestampTable.Types.RHR);
        }

        AppLogger.d(TAG, "Loading RHR data for actualDeviceId=" + actualDeviceId +
                " (original deviceId=" + deviceId + "), lastProcessed=" + lastProcessedDate);

        return paiesqueDBManager.getDailyHeartRates(actualDeviceId, lastProcessedDate);
    }

    /**
     * Load HRV readings for HRV calculations
     * NEW: Respects recovery data source setting
     *
     * @param deviceId The selected device ID from MainActivity (may be overridden to -1)
     */
    public Map<LocalDate, List<HrvReading>> loadDailyHRVReadingsForHRV(int deviceId) {
        // Check recovery data source setting
        String recoverySource = settingsManager.getRecoveryDataSource();
        int actualDeviceId;

        if (AppConstants.RecoveryDataSource.ALWAYS_ALL.equals(recoverySource)) {
            // Always use merged device (-1) for HRV
            actualDeviceId = -1;
            AppLogger.d(TAG, "Recovery source = ALWAYS_ALL, using deviceId = -1 for HRV (original was " + deviceId + ")");
        } else {
            // Same as training device
            actualDeviceId = deviceId;
            AppLogger.d(TAG, "Recovery source = SAME_AS_TRAINING, using deviceId = " + deviceId + " for HRV");
        }

        TimestampRepository timestampRepo = paiesqueDBManager.getTimestampRepository();
        int lastProcessedDate = 0;
        if (timestampRepo != null) {
            lastProcessedDate = timestampRepo.getLastProcessedDate(actualDeviceId,
                    AppConstants.TimestampTable.Types.HRV);
        }

        AppLogger.d(TAG, "Loading HRV data for actualDeviceId=" + actualDeviceId +
                " (original deviceId=" + deviceId + "), lastProcessed=" + lastProcessedDate);

        return paiesqueDBManager.getDailyHRVReadings(actualDeviceId, lastProcessedDate);
    }

    // ========== CALCULATION METHODS ==========

    public List<Map<String, String>> calculateTRIMP(Map<LocalDate, DailyHeartRates> dailyData, int deviceId) {
        int restingHR = settingsManager.getRHR();
        int maxHR = settingsManager.getMaxHR();

        AppLogger.d(TAG, "Starting TRIMP calculations for " + dailyData.size() + " days, deviceId=" + deviceId);

        TrimpCalculator trimpCalculator = new TrimpCalculator(restingHR, maxHR, settingsManager);

        Map<LocalDate, Map<Integer, TrimpCalculator.DailyTrimpResult>> allDailyResults = new HashMap<>();
        Map<LocalDate, Double> paiLikeScores = new HashMap<>();

        if (!dailyData.isEmpty()) {
            for (Map.Entry<LocalDate, DailyHeartRates> entry : dailyData.entrySet()) {
                LocalDate date = entry.getKey();
                DailyHeartRates dailyRates = entry.getValue();

                if (dailyRates.getCount() < 10) {
                    AppLogger.d(TAG, "Skipping " + date + " - insufficient data: " + dailyRates.getCount());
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

                AppLogger.d(TAG, date + ": Cheng=" + String.format("%.2f", dayResults.get(AppConstants.TrimpMethods.CHENG).totalTrimp) +
                        ", Banister=" + String.format("%.2f", dayResults.get(AppConstants.TrimpMethods.BANISTER).totalTrimp) +
                        ", iTRIMP=" + String.format("%.2f", dayResults.get(AppConstants.TrimpMethods.ITRIMP).totalTrimp) +
                        ", PAI=" + String.format("%.2f", paiResult.totalTrimp));
            }

            if (!allDailyResults.isEmpty()) {
                paiesqueDBManager.storeDailyTrimpScores(allDailyResults, deviceId);
                calculateAndStoreTrainingMetrics(deviceId, allDailyResults.keySet());

                // Update timestamp with latest processed date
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

        // Calculate 7-day rolling for PAI method only (using simple sum)
        List<Map<String, String>> rollingPAI = trimpCalculator.calculate7DayRollingTrimp(paiLikeScores);

        if (!rollingPAI.isEmpty()) {
            // Note: This method might need to be updated or removed
            paiesqueDBManager.storeHistoricalRollingPAI(rollingPAI, deviceId);
            AppLogger.d(TAG, "Stored " + rollingPAI.size() + " historical rolling PAI records");
        }

        AppLogger.d(TAG, "TRIMP calculations complete");
        return rollingPAI;
    }

    private void calculateAndStoreTrainingMetrics(int deviceId, Set<LocalDate> newDates) {
        AppLogger.d(TAG, "=== calculateAndStoreTrainingMetrics START ===");
        AppLogger.d(TAG, "Calculating training metrics for all methods, device=" + deviceId);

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
            AppLogger.d(TAG, "=== Processing method " + methodId + " ===");

            TreeMap<LocalDate, Double> historicalTrimp = trimpRepo.loadTrimpScores(deviceId, methodId);
            if (historicalTrimp.isEmpty()) {
                AppLogger.d(TAG, "No TRIMP data for method " + methodId + ", skipping");
                continue;
            }
            AppLogger.d(TAG, "Method " + methodId + ": loaded " + historicalTrimp.size() + " TRIMP days from database");

            Map<LocalDate, double[]> rawScoreZones = trimpRepo.loadZoneScoreData(deviceId, methodId);
            TreeMap<LocalDate, double[]> scoreZoneMap = new TreeMap<>(rawScoreZones);
            AppLogger.d(TAG, String.format("scoreZoneMap for method %d has %d entries",
                    methodId, scoreZoneMap.size()));

            Map<LocalDate, double[]> rawTimeZones = trimpRepo.loadZoneTimeData(deviceId, methodId);
            TreeMap<LocalDate, double[]> timeZoneMap = new TreeMap<>(rawTimeZones);
            AppLogger.d(TAG, String.format("timeZoneMap for method %d has %d entries",
                    methodId, timeZoneMap.size()));

            // Track previous EWMA values for each zone
            double[] previousEWMA = null;
            LocalDate previousDate = null;
            int calculatedDays = 0;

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

                TrainingMetricsCalculator.EwmaResult ewmaResult = TrainingMetricsCalculator.calculateEWMA_ACWR(
                        historicalTrimp, date, acuteWindow, chronicWindow, uncoupled);

                Double acwrEwma = (ewmaResult != null) ? ewmaResult.acwr : null;
                Double ewma7d = (ewmaResult != null) ? ewmaResult.ewma7d : null;
                Double ewma30d = (ewmaResult != null) ? ewmaResult.ewma30d : null;

                if (ewma7d != null || ewma30d != null || acwrEwma != null) {
                    trimpRepo.updateTrimpEwmaValues(deviceId, methodId, date,
                            ewma7d, ewma30d, acwrEwma);
                }

                double[] zonePcts = TrainingMetricsCalculator.calculateZonePercentages(
                        lowSeconds, modSeconds, highSeconds);
                Double zoneLowPct = zonePcts[0];
                Double zoneModPct = zonePcts[1];
                Double zoneHighPct = zonePcts[2];

                double totalSeconds = lowSeconds + modSeconds + highSeconds;
                Double polarizedScore = null;
                if (totalSeconds > 0) {
                    TrainingMetricsCalculator.PolarizedResult polarized =
                            TrainingMetricsCalculator.calculatePolarizedScore(
                                    totalSeconds, lowSeconds, modSeconds, highSeconds,
                                    targetLow, targetModerate, targetHigh);
                    polarizedScore = polarized.score;
                }

                // Calculate simple sum rolling scores (for PAI)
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

                // Calculate EWMA rolling scores (for other methods)
                Double rollingScoreLowEwma = null, rollingScoreModEwma = null, rollingScoreHighEwma = null;
                if (!scoreZoneMap.isEmpty()) {
                    // Handle gaps between dates
                    if (previousDate != null) {
                        long daysBetween = java.time.temporal.ChronoUnit.DAYS.between(previousDate, date);
                        if (daysBetween > 1) {
                            // Apply decay for each missing day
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

                allMetrics.computeIfAbsent(date, k -> new HashMap<>())
                        .put(methodId, new TrimpRepository.TrainingMetrics(
                                acwrEwma, ewma7d, ewma30d,
                                polarizedScore, zoneLowPct, zoneModPct, zoneHighPct,
                                rollingScoreLow, rollingScoreMod, rollingScoreHigh,
                                rollingScoreLowEwma, rollingScoreModEwma, rollingScoreHighEwma,
                                rollingTimeLow, rollingTimeMod, rollingTimeHigh,
                                zoneLowPct, zoneModPct, zoneHighPct,
                                rollingPolarizedScore));

                calculatedDays++;
            }

            AppLogger.d(TAG, "Method " + methodId + ": calculated metrics for " + calculatedDays + " days");
        }

        if (!allMetrics.isEmpty()) {
            AppLogger.d(TAG, "Storing metrics for " + allMetrics.size() + " days in TRIMP_SCORES");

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
                            metrics.rollingPolarizedScore
                    );
                }
            }

            AppLogger.d(TAG, "Metrics batch update complete via repository");
        } else {
            AppLogger.w(TAG, "No metrics calculated for any method!");
        }

        AppLogger.d(TAG, "=== calculateAndStoreTrainingMetrics END ===");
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

        AppLogger.d(TAG, "Starting enhanced RHR calculation for " + dailyData.size() +
                " days, effectiveDeviceId=" + effectiveDeviceId + " (original deviceId=" + deviceId + ")");

        long startTime = System.currentTimeMillis();

        TreeMap<LocalDate, Integer> historicalRHR = paiesqueDBManager.loadHistoricalRHR(effectiveDeviceId);
        AppLogger.d(TAG, "Loaded " + historicalRHR.size() + " historical RHR records for effectiveDeviceId=" + effectiveDeviceId);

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
                AppLogger.d(TAG, "Updated RHR last processed date to: " + latestDate);
            }

            dailyEnhancedRhr.forEach((date, result) -> {
                historicalRHR.put(date, result.getRhrValue());
            });
            AppLogger.d(TAG, "Updated historical RHR map with " + dailyEnhancedRhr.size() + " new values");
        }

        RHRSummaryCalculator summaryCalculator = new RHRSummaryCalculator();
        RHRSummary rhrSummary = summaryCalculator.getSummary(historicalRHR, effectiveDeviceId);

        int restingHeartRate = rhrSummary.currentBaselineRHR;

        int sampleSize = historicalRHR.size();
        if (!dailyEnhancedRhr.isEmpty()) {
            RhrResult latestResult = dailyEnhancedRhr.values().stream()
                    .reduce((first, second) -> second)
                    .orElse(null);
            if (latestResult != null) {
                sampleSize = latestResult.getSampleSize();
            }
        }

        AppLogger.d(TAG, "Enhanced RHR calculation complete: " + restingHeartRate + " bpm" +
                ". Total historical records: " + historicalRHR.size());

        long endTime = System.currentTimeMillis();
        AppLogger.d(TAG, "RHR calculation completed in " + (endTime - startTime) + "ms");

        RhrResult latestDailyResult = dailyEnhancedRhr.isEmpty() ? null :
                dailyEnhancedRhr.values().stream()
                        .reduce((first, second) -> second)
                        .orElse(null);

        if (latestDailyResult != null) {
            return latestDailyResult;
        } else {
            return new RhrResult(restingHeartRate, sampleSize);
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

        AppLogger.d(TAG, "Starting HRV calculation for " + dailyData.size() +
                " days, effectiveDeviceId=" + effectiveDeviceId + " (original deviceId=" + deviceId + ")");

        TreeMap<LocalDate, Double> historicalHRV = paiesqueDBManager.loadHistoricalHRV(effectiveDeviceId);
        AppLogger.d(TAG, "Loaded " + historicalHRV.size() + " historical HRV records for effectiveDeviceId=" + effectiveDeviceId);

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
                AppLogger.d(TAG, "Updated HRV last processed date to: " + latestDate);
            }
        }

        HrvResult latestResult = dailyHRV.isEmpty() ? null :
                dailyHRV.values().stream().reduce((first, second) -> second).orElse(null);

        if (latestResult != null) {
            AppLogger.d(TAG, "HRV calculation complete: " + String.format("%.1f", latestResult.getHrvAvg()) + " ms");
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
        AppLogger.d(TAG, "Cleaning up DataManager resources");
        closeDatabase();
        if (backgroundExecutor != null && !backgroundExecutor.isShutdown()) {
            backgroundExecutor.shutdown();
        }
    }

    public void cleanupAfterDelete() {
        if (this.paiesqueDBManager != null) {
            this.paiesqueDBManager.resetDatabase();
        }
        AppLogger.d(TAG, "DataManager cleanup completed");
    }
}