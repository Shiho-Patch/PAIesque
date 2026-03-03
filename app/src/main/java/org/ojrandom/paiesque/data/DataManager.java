package org.ojrandom.paiesque.data;

import android.content.ContentValues;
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
import org.ojrandom.paiesque.data.repositories.TrimpRepository;
import org.ojrandom.paiesque.hrv.HrvResult;
import org.ojrandom.paiesque.hrv.HrvService;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.pai.PAIesqueCalculator;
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

    // Repositories
    private DeviceRepository deviceRepository;
    private HeartRateRepository heartRateRepository;
    private HrvRepository hrvRepository;
    private DailyHrvRepository dailyHrvRepository;

    private RhrRepository rhrRepository;

    // Health Connect data source
    private HealthConnectDataSource healthConnectDataSource;

    // Private constructor for singleton
    private DataManager(Context context) {
        this.appContext = context.getApplicationContext();
        this.paiesqueDBManager = new PaiesqueDBManager(appContext);
        this.settingsManager = new SettingsManager(appContext, paiesqueDBManager);
        this.healthConnectDataSource = new HealthConnectDataSource(appContext);
        this.backgroundExecutor = Executors.newSingleThreadExecutor();

        // Initialize repositories
        if (paiesqueDBManager.getWritableDatabase() != null) {
            this.deviceRepository = new DeviceRepository(paiesqueDBManager.getWritableDatabase());
            this.heartRateRepository = new HeartRateRepository(paiesqueDBManager.getWritableDatabase());
            this.hrvRepository = new HrvRepository(paiesqueDBManager.getWritableDatabase());
            this.dailyHrvRepository = new DailyHrvRepository(paiesqueDBManager.getWritableDatabase());
            this.rhrRepository = new RhrRepository(paiesqueDBManager.getWritableDatabase());
        }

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
            // Use local variables inside lambda
            boolean hasError = false;
            String errorMessage = null;

            try {
                // Progress updates must be on UI thread
                runOnUiThread(() -> {
                    if (finalListener != null) finalListener.onProgress("Checking Health Connect...");
                });
                AppLogger.d(TAG, "Step 1: Checking Health Connect availability");

                // Check if Health Connect is available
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

                // Check when we last synced
                String lastSyncStr = settingsManager.getStringSetting("health_connect_last_sync", "0");
                long lastSync = Long.parseLong(lastSyncStr);
                boolean isFirstImport = (lastSync == 0);

                AppLogger.i(TAG, "Last sync timestamp: " + lastSync +
                        (isFirstImport ? " (FIRST IMPORT - getting all data)" : " (getting data since last sync)"));

                // Read heart rate records - ALL data for first import, data since last sync for refresh
                List<HeartRateRecord> heartRateRecords;
                if (isFirstImport) {
                    heartRateRecords = healthConnectDataSource.readAllHeartRateRecords(); // 0 = all data
                } else {
                    heartRateRecords = healthConnectDataSource.readHeartRateRecordsSince(lastSync); // data since last sync + 1h overlap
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
                        if (deviceRepository == null) {
                            deviceRepository = new DeviceRepository(paiesqueDBManager.getWritableDatabase());
                            AppLogger.d(TAG, "Created new DeviceRepository");
                        }
                        Map<String, Long> deviceIdMap = deviceRepository.getDeviceIdMapping(healthConnectDevices);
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
                                // Convert to device ID mapping for database insertion
                                Map<Long, List<Object[]>> deviceBatches = new HashMap<>();
                                Map<Long, String> deviceNames = new HashMap<>();

                                // Log total samples before processing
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

                                        // Convert HeartRateSample list to Object[] list for repository
                                        List<Object[]> batchData = new ArrayList<>();
                                        for (HealthConnectHelper.HeartRateSample sample : samples) {
                                            long timestamp = sample.getTimestamp();
                                            int heartRate = sample.getHeartRate();

                                            // Calculate LOCAL_DATE and MINUTE_OF_DAY from timestamp
                                            Instant instant = Instant.ofEpochMilli(timestamp);
                                            ZonedDateTime zdt = instant.atZone(ZoneId.systemDefault());
                                            int localDate = zdt.getYear() * 10000 + zdt.getMonthValue() * 100 + zdt.getDayOfMonth();
                                            int minuteOfDay = zdt.getHour() * 60 + zdt.getMinute();

                                            // Array with ALL 5 fields in the EXACT order HeartRateRepository expects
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
                                        if (heartRateRepository == null) {
                                            heartRateRepository = new HeartRateRepository(paiesqueDBManager.getWritableDatabase());
                                            AppLogger.d(TAG, "Created new HeartRateRepository");
                                        }
                                        AppLogger.d(TAG, "=== STEP 13: Calling processHeartRateBatches with " + deviceBatches.size() + " device batches");
                                        int heartRateInserted = heartRateRepository.processHeartRateBatches(deviceBatches, deviceNames);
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

                // Read HRV records - ALL data for first import, data since last sync for refresh
                List<HeartRateVariabilityRmssdRecord> hrvRecords;
                if (isFirstImport) {
                    hrvRecords = healthConnectDataSource.readAllHrvRecords(); // 0 = all data
                } else {
                    hrvRecords = healthConnectDataSource.readHrvRecordsSince(lastSync); // data since last sync + 1h overlap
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
                        // Initialize any new devices not already in database
                        initializeDevicesFromHealthConnect(hrvDevices);
                        AppLogger.d(TAG, "=== STEP 17: HRV devices initialized");

                        // Get device mapping for HRV devices
                        if (deviceRepository == null) {
                            deviceRepository = new DeviceRepository(paiesqueDBManager.getWritableDatabase());
                        }
                        Map<String, Long> hrvDeviceIdMap = deviceRepository.getDeviceIdMapping(hrvDevices);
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
                                // Convert to device ID mapping for database insertion
                                Map<Long, List<Object[]>> hrvDeviceBatches = new HashMap<>();
                                Map<Long, String> hrvDeviceNames = new HashMap<>();

                                // Log total samples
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

                                        // Convert HrvSample list to Object[] list for repository
                                        List<Object[]> batchData = new ArrayList<>();
                                        for (HealthConnectHelper.HrvSample sample : samples) {
                                            long timestamp = sample.getTimestamp();
                                            int hrvValue = sample.getHrvValue();

                                            // Calculate LOCAL_DATE and MINUTE_OF_DAY from timestamp
                                            Instant instant = Instant.ofEpochMilli(timestamp);
                                            ZonedDateTime zdt = instant.atZone(ZoneId.systemDefault());
                                            int localDate = zdt.getYear() * 10000 + zdt.getMonthValue() * 100 + zdt.getDayOfMonth();
                                            int minuteOfDay = zdt.getHour() * 60 + zdt.getMinute();

                                            // Array with ALL 5 fields in the EXACT order HrvRepository expects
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
                                        if (hrvRepository == null) {
                                            hrvRepository = new HrvRepository(paiesqueDBManager.getWritableDatabase());
                                            AppLogger.d(TAG, "Created new HrvRepository");
                                        }
                                        AppLogger.d(TAG, "=== STEP 23: Calling processHrvBatches with " + hrvDeviceBatches.size() + " device batches");
                                        int hrvInserted = hrvRepository.processHrvBatches(hrvDeviceBatches, hrvDeviceNames);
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

            // ============ FINAL COMPLETION ============
            // Need final copies for the lambda
            final boolean finalHasError = hasError;
            final String finalErrorMessage = errorMessage;
            final boolean finalIsReady = paiesqueDBManager.isPaiesqueDbAvailable();

            // Signal completion on UI thread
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

        return true; // Method returns immediately, work is done on background thread
    }

    // Helper method to run code on UI thread
    private void runOnUiThread(Runnable action) {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            action.run();
        } else {
            android.os.Handler mainHandler = new android.os.Handler(android.os.Looper.getMainLooper());
            mainHandler.post(action);
        }
    }

    /**
     * Initialize devices in Paiesque.db from Health Connect devices
     */
    private void initializeDevicesFromHealthConnect(Map<String, HealthConnectHelper.HealthConnectDevice> healthConnectDevices) {
        AppLogger.d(TAG, "Initializing " + healthConnectDevices.size() + " devices from Health Connect");

        if (deviceRepository == null) {
            deviceRepository = new DeviceRepository(paiesqueDBManager.getWritableDatabase());
        }

        paiesqueDBManager.getWritableDatabase().beginTransaction();
        try {
            for (HealthConnectHelper.HealthConnectDevice device : healthConnectDevices.values()) {
                // Check if device already exists
                Long existingId = deviceRepository.findDeviceByIdentifier(device.getIdentifier());

                if (existingId == null) {
                    // Insert new device
                    existingId = deviceRepository.insertDevice(device);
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

    /**
     * Update sync checkpoint for future incremental updates
     */
    private void updateHealthConnectSyncCheckpoint() {
        long currentTime = System.currentTimeMillis();
        settingsManager.setStringSetting("health_connect_last_sync",
                String.valueOf(currentTime),
                "general");  // Use string literal instead of constant
        AppLogger.d(TAG, "Updated Health Connect sync checkpoint: " + currentTime);
    }

    /**
     * Check if Health Connect is available
     */
    public boolean isHealthConnectAvailable() {
        return healthConnectDataSource.isHealthConnectAvailable();
    }

    /**
     * DEPRECATED: Old Gadgetbridge import method - keep for compatibility but always return false
     */
    @Deprecated
    public synchronized boolean initializeDatabase(Uri databaseUri, DatabaseProgressListener listener) {
        AppLogger.w(TAG, "initializeDatabase() called - Gadgetbridge import is no longer supported");

        if (listener != null) {
            listener.onError("Gadgetbridge import is no longer supported. Please use Health Connect or restore a backup.");
            listener.onComplete(false);
        }
        return false;
    }

    // ========== EXISTING METHODS (all unchanged) ==========

    public Map<LocalDate, DailyHeartRates> loadDailyHeartRatesForPAI(int deviceId) {
        int lastProcessedDate = 0;
        if (!hasSettingsChanged()) {
            lastProcessedDate = paiesqueDBManager.getLastProcessedDateForPAI(deviceId);
        }

        // Calculate minimum HR for database filtering
        int restingHR = settingsManager.getRHR();
        int maxHR = settingsManager.getMaxHR();
        int minHRForPAI = PAIesqueCalculator.getDatabaseFilterHR(restingHR, maxHR);

        AppLogger.d(TAG, "Using minimum HR filter for PAI: " + minHRForPAI +
                " bpm (restingHR=" + restingHR + ", maxHR=" + maxHR + ")");

        return paiesqueDBManager.getDailyHeartRates(deviceId, lastProcessedDate, minHRForPAI);
    }

    public Map<LocalDate, DailyHeartRates> loadDailyHeartRatesForRHR(int deviceId) {
        int lastProcessedDate = 0;
        if (!hasSleepSettingsChanged()) {
            lastProcessedDate = paiesqueDBManager.getLastProcessedDateForRHR(deviceId);
        }
        return paiesqueDBManager.getDailyHeartRates(deviceId, lastProcessedDate);
    }

    /**
     * UPDATED: Now calculates all 4 TRIMP methods using settings from SettingsManager
     */
    public List<Map<String, String>> calculatePAI(Map<LocalDate, DailyHeartRates> dailyData, int deviceId) {
        int restingHR = settingsManager.getRHR(); // Uses getEffectiveRHR() now
        int maxHR = settingsManager.getMaxHR();   // Uses getEffectiveHrmax() now

        AppLogger.d(TAG, "Starting TRIMP calculations for " + dailyData.size() + " days");

        // Create calculator with current settings
        TrimpCalculator trimpCalculator = new TrimpCalculator(restingHR, maxHR, settingsManager);

        // Store results for all methods by day
        Map<LocalDate, Map<Integer, TrimpCalculator.DailyTrimpResult>> allDailyResults = new HashMap<>();

        // Also keep original PAI results for backward compatibility
        Map<LocalDate, Double> paiLikeScores = new HashMap<>();

        if (!dailyData.isEmpty()) {
            for (Map.Entry<LocalDate, DailyHeartRates> entry : dailyData.entrySet()) {
                LocalDate date = entry.getKey();
                DailyHeartRates dailyRates = entry.getValue();

                if (dailyRates.getCount() < 10) {
                    AppLogger.d(TAG, "Skipping " + date + " - insufficient data: " + dailyRates.getCount());
                    continue;
                }

                // Convert to HRPoint format - using org.ojrandom.paiesque.pai.HRPoint
                List<HRPoint> hrPoints = dailyRates.getRecords().stream()
                        .map(record -> new HRPoint(
                                record.getTimestamp(),
                                record.getHeartRate(),
                                record.getMinutesOfDay()
                        ))
                        .collect(Collectors.toList());

                // Calculate ALL 4 methods for this day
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

                // Keep PAI-like score for backward compatibility
                paiLikeScores.put(date, paiResult.totalTrimp);

                AppLogger.d(TAG, date + ": Cheng=" + String.format("%.2f", dayResults.get(AppConstants.TrimpMethods.CHENG).totalTrimp) +
                        ", Banister=" + String.format("%.2f", dayResults.get(AppConstants.TrimpMethods.BANISTER).totalTrimp) +
                        ", iTRIMP=" + String.format("%.2f", dayResults.get(AppConstants.TrimpMethods.ITRIMP).totalTrimp) +
                        ", PAI=" + String.format("%.2f", paiResult.totalTrimp));
            }

            // Store in TRIMP_SCORES table
            if (!allDailyResults.isEmpty()) {
                paiesqueDBManager.storeDailyTrimpScores(allDailyResults, deviceId);

                // Calculate and store advanced training metrics
                calculateAndStoreTrainingMetrics(deviceId, allDailyResults.keySet());

                // Update timestamp
                LocalDate latestDate = allDailyResults.keySet().stream()
                        .max(LocalDate::compareTo).orElse(null);
                if (latestDate != null) {
                    int latestDateInt = localDateToInt(latestDate);
                    paiesqueDBManager.updateLastProcessedDateForPAI(deviceId, latestDateInt);
                }
            }
        }

        // Calculate rolling PAI using the ORIGINAL PAIesqueCalculator for compatibility
        PAIesqueCalculator originalCalculator = new PAIesqueCalculator(restingHR, maxHR, false);
        List<Map<String, String>> rollingPAI = originalCalculator.calculate7DayRollingPAI(paiLikeScores);

        if (!rollingPAI.isEmpty()) {
            paiesqueDBManager.storeHistoricalRollingPAI(rollingPAI, deviceId);
            AppLogger.d(TAG, "Stored " + rollingPAI.size() + " historical rolling PAI records");
        }

        markSettingsAsProcessed();

        AppLogger.d(TAG, "TRIMP calculations complete: " + rollingPAI.size() + " rolling PAI records");
        return rollingPAI;
    }

    // Inside DataManager.java, replace the calculateAndStoreTrainingMetrics method:

    private void calculateAndStoreTrainingMetrics(int deviceId, Set<LocalDate> newDates) {
        AppLogger.d(TAG, "=== calculateAndStoreTrainingMetrics START ===");
        AppLogger.d(TAG, "Calculating training metrics for all methods, device=" + deviceId);

        TrimpRepository trimpRepo = new TrimpRepository(paiesqueDBManager.getWritableDatabase());

        Map<LocalDate, Map<Integer, TrimpRepository.TrainingMetrics>> allMetrics = new HashMap<>();

        int[] methods = {
                AppConstants.TrimpMethods.CHENG,
                AppConstants.TrimpMethods.BANISTER,
                AppConstants.TrimpMethods.ITRIMP,
                AppConstants.TrimpMethods.PAI
        };

        // Get ACWR settings once for all calculations
        int acuteWindow = settingsManager.getAcwrAcuteWindow();
        int chronicWindow = settingsManager.getAcwrChronicWindow();
        boolean uncoupled = settingsManager.isAcwrUncoupled();

        // Get polarized targets
        double targetLow = settingsManager.getPolarizedTargetLow();
        double targetModerate = settingsManager.getPolarizedTargetModerate();
        double targetHigh = settingsManager.getPolarizedTargetHigh();

        for (int methodId : methods) {
            AppLogger.d(TAG, "=== Processing method " + methodId + " ===");

            // STEP 1: Load ALL historical TRIMP scores for this method (already stored)
            TreeMap<LocalDate, Double> historicalTrimp = trimpRepo.loadTrimpScores(deviceId, methodId);
            if (historicalTrimp.isEmpty()) {
                AppLogger.d(TAG, "No TRIMP data for method " + methodId + ", skipping");
                continue;
            }
            AppLogger.d(TAG, "Method " + methodId + ": loaded " + historicalTrimp.size() + " TRIMP days from database");

            // STEP 2: Load daily zone score data (SCORE_* columns) from database
            // These were stored in the initial TRIMP_SCORES insert
            Map<LocalDate, double[]> rawScoreZones = trimpRepo.loadZoneScoreData(deviceId, methodId);
            TreeMap<LocalDate, double[]> scoreZoneMap = new TreeMap<>(rawScoreZones);
            AppLogger.d(TAG, String.format("scoreZoneMap for method %d has %d entries",
                    methodId, scoreZoneMap.size()));

            // STEP 3: Load daily zone time data (TIME_*_SECONDS columns) from database
            Map<LocalDate, double[]> rawTimeZones = trimpRepo.loadZoneTimeData(deviceId, methodId);
            TreeMap<LocalDate, double[]> timeZoneMap = new TreeMap<>(rawTimeZones);
            AppLogger.d(TAG, String.format("timeZoneMap for method %d has %d entries",
                    methodId, timeZoneMap.size()));

            int calculatedDays = 0;

            // STEP 4: Calculate metrics for each date using the LOADED data
            for (Map.Entry<LocalDate, Double> entry : historicalTrimp.entrySet()) {
                LocalDate date = entry.getKey();

                // Get daily zone data for this specific date from the loaded maps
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

                // STEP 5: Calculate EWMA ACWR using historical TRIMP scores
                TrainingMetricsCalculator.EwmaResult ewmaResult = TrainingMetricsCalculator.calculateEWMA_ACWR(
                        historicalTrimp, date, acuteWindow, chronicWindow, uncoupled);

                Double acwrEwma = (ewmaResult != null) ? ewmaResult.acwr : null;
                Double ewma7d = (ewmaResult != null) ? ewmaResult.ewma7d : null;
                Double ewma30d = (ewmaResult != null) ? ewmaResult.ewma30d : null;

                // STEP 6: Update EWMA values in TRIMP_SCORES immediately
                if (ewma7d != null || ewma30d != null || acwrEwma != null) {
                    trimpRepo.updateTrimpEwmaValues(deviceId, methodId, date,
                            ewma7d, ewma30d, acwrEwma);
                    AppLogger.d(TAG, String.format("Updated EWMA for %s method %d: 7d=%.2f, 30d=%.2f, acwr=%.2f",
                            date, methodId,
                            ewma7d != null ? ewma7d : 0,
                            ewma30d != null ? ewma30d : 0,
                            acwrEwma != null ? acwrEwma : 0));
                }

                // STEP 7: Calculate zone percentages from daily time
                double[] zonePcts = TrainingMetricsCalculator.calculateZonePercentages(
                        lowSeconds, modSeconds, highSeconds);
                Double zoneLowPct = zonePcts[0];
                Double zoneModPct = zonePcts[1];
                Double zoneHighPct = zonePcts[2];

                // STEP 8: Calculate daily polarized score from daily time
                double totalSeconds = lowSeconds + modSeconds + highSeconds;
                Double polarizedScore = null;
                if (totalSeconds > 0) {
                    TrainingMetricsCalculator.PolarizedResult polarized =
                            TrainingMetricsCalculator.calculatePolarizedScore(
                                    totalSeconds, lowSeconds, modSeconds, highSeconds,
                                    targetLow, targetModerate, targetHigh);
                    polarizedScore = polarized.score;
                }

                // STEP 9: Calculate 7-day rolling sums of scores by zone
                Double rollingScoreLow = null, rollingScoreMod = null, rollingScoreHigh = null;
                if (!scoreZoneMap.isEmpty()) {
                    double[] rollingScores = TrainingMetricsCalculator.calculateRollingScoreSums(
                            scoreZoneMap, date);
                    if (rollingScores != null) {
                        rollingScoreLow = rollingScores[0];
                        rollingScoreMod = rollingScores[1];
                        rollingScoreHigh = rollingScores[2];

                        AppLogger.d(TAG, String.format("CALCULATED rolling scores for %s method %d: low=%.2f, mod=%.2f, high=%.2f",
                                date, methodId, rollingScoreLow, rollingScoreMod, rollingScoreHigh));
                    } else {
                        AppLogger.d(TAG, String.format("NO rolling scores for %s method %d - need 7 days of data",
                                date, methodId));
                    }
                }

                // STEP 10: Calculate 7-day rolling sums of time by zone
                Double rollingTimeLow = null, rollingTimeMod = null, rollingTimeHigh = null;
                if (!timeZoneMap.isEmpty()) {
                    double[] rollingTimes = TrainingMetricsCalculator.calculateRollingTimeSums(
                            timeZoneMap, date);
                    if (rollingTimes != null) {
                        rollingTimeLow = rollingTimes[0];
                        rollingTimeMod = rollingTimes[1];
                        rollingTimeHigh = rollingTimes[2];

                        AppLogger.d(TAG, String.format("CALCULATED rolling time for %s method %d: low=%.2f, mod=%.2f, high=%.2f",
                                date, methodId, rollingTimeLow, rollingTimeMod, rollingTimeHigh));
                    }
                }

                // STEP 11: Calculate rolling polarized score from rolling time
                Double rollingPolarizedScore = null;
                if (rollingTimeLow != null && rollingTimeMod != null && rollingTimeHigh != null) {
                    rollingPolarizedScore = TrainingMetricsCalculator.calculateRollingPolarizedScore(
                            new double[]{rollingTimeLow, rollingTimeMod, rollingTimeHigh},
                            targetLow, targetModerate, targetHigh);
                }

                // STEP 12: Store all metrics for batch update
                allMetrics.computeIfAbsent(date, k -> new HashMap<>())
                        .put(methodId, new TrimpRepository.TrainingMetrics(
                                acwrEwma, ewma7d, ewma30d,
                                polarizedScore, zoneLowPct, zoneModPct, zoneHighPct,
                                rollingScoreLow, rollingScoreMod, rollingScoreHigh,
                                rollingTimeLow, rollingTimeMod, rollingTimeHigh,
                                zoneLowPct, zoneModPct, zoneHighPct,
                                rollingPolarizedScore));

                calculatedDays++;
            }

            AppLogger.d(TAG, "Method " + methodId + ": calculated metrics for " + calculatedDays + " days");
        }
// STEP 13: Batch update all metrics in TRIMP_SCORES using repository
        if (!allMetrics.isEmpty()) {
            AppLogger.d(TAG, "Storing metrics for " + allMetrics.size() + " days in TRIMP_SCORES");

            // For each date and method, update the corresponding record using repository
            for (Map.Entry<LocalDate, Map<Integer, TrimpRepository.TrainingMetrics>> dateEntry : allMetrics.entrySet()) {
                LocalDate date = dateEntry.getKey();

                for (Map.Entry<Integer, TrimpRepository.TrainingMetrics> methodEntry : dateEntry.getValue().entrySet()) {
                    int methodId = methodEntry.getKey();
                    TrimpRepository.TrainingMetrics metrics = methodEntry.getValue();

                    // Use repository method instead of direct database access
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
        AppLogger.d(TAG, "Starting enhanced RHR calculation for " + dailyData.size() + " days");

        long startTime = System.currentTimeMillis();

        // Load historical RHR ONCE
        TreeMap<LocalDate, Integer> historicalRHR = paiesqueDBManager.loadHistoricalRHR(deviceId);
        AppLogger.d(TAG, "Loaded " + historicalRHR.size() + " historical RHR records");

        // Calculate enhanced daily RHR with repository
        RHRService rhrService = new RHRService(historicalRHR, settingsManager, rhrRepository, deviceId);
        Map<LocalDate, RhrResult> dailyEnhancedRhr = rhrService.calculateEnhancedDailyRHR(dailyData);

        // REMOVED: paiesqueDBManager.storeEnhancedDailyRHRValues(dailyEnhancedRhr, deviceId);
        // The service already stored the data with NULL trends and updated with trend values

        // Update timestamp for last RHR calculation
        if (!dailyEnhancedRhr.isEmpty()) {
            LocalDate latestDate = dailyEnhancedRhr.keySet().stream().max(LocalDate::compareTo).orElse(null);
            if (latestDate != null) {
                int latestDateInt = localDateToInt(latestDate);
                paiesqueDBManager.updateLastProcessedDateForRHR(deviceId, latestDateInt);
                AppLogger.d(TAG, "Updated RHR last processed date to: " + latestDate);
            }

            // Update the local historicalRHR map with new calculations
            dailyEnhancedRhr.forEach((date, result) -> {
                historicalRHR.put(date, result.getRhrValue());
            });
            AppLogger.d(TAG, "Updated historical RHR map with " + dailyEnhancedRhr.size() + " new values");
        }

        // Use the UPDATED historicalRHR map
        RHRSummaryCalculator summaryCalculator = new RHRSummaryCalculator();
        RHRSummary rhrSummary = summaryCalculator.getSummary(historicalRHR, deviceId);

        int restingHeartRate = rhrSummary.currentBaselineRHR;

        // Extract sample size from the most recent result
        int sampleSize = historicalRHR.size();
        if (!dailyEnhancedRhr.isEmpty()) {
            RhrResult latestResult = dailyEnhancedRhr.values().stream()
                    .reduce((first, second) -> second) // Get last element
                    .orElse(null);
            if (latestResult != null) {
                sampleSize = latestResult.getSampleSize();
            }
        }

        AppLogger.d(TAG, "Enhanced RHR calculation complete: " + restingHeartRate + " bpm" +
                ". Total historical records: " + historicalRHR.size());

        markSleepSettingsAsProcessed();

        long endTime = System.currentTimeMillis();
        AppLogger.d(TAG, "RHR calculation completed in " + (endTime - startTime) + "ms");

        // Return simplified RhrResult with today's RHR value
        RhrResult latestDailyResult = dailyEnhancedRhr.isEmpty() ? null :
                dailyEnhancedRhr.values().stream()
                        .reduce((first, second) -> second)
                        .orElse(null);

        if (latestDailyResult != null) {
            return latestDailyResult;
        } else {
            // Fallback: create a basic result with the baseline RHR
            return new RhrResult(restingHeartRate, sampleSize);
        }
    }

    public boolean hasSleepSettingsChanged() {
        return settingsManager.hasSleepSettingsChanged();
    }

    public void markSleepSettingsAsProcessed() {
        settingsManager.markSleepSettingsAsProcessed();
    }

    public boolean hasSettingsChanged() {
        return settingsManager.hasSettingsChanged();
    }

    public void markSettingsAsProcessed() {
        settingsManager.markSettingsAsProcessed();
    }

    public int getRestingHR() {
        return settingsManager.getRHR();
    }

    // Database operations go through PaiesqueDBManager
    public PaiesqueDBManager getPaiesqueDBManager() {
        return paiesqueDBManager;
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
        // Reset the paiesque database completely
        if (this.paiesqueDBManager != null) {
            this.paiesqueDBManager.resetDatabase();
        }

        // Re-initialize repositories
        if (paiesqueDBManager.getWritableDatabase() != null) {
            this.deviceRepository = new DeviceRepository(paiesqueDBManager.getWritableDatabase());
            this.heartRateRepository = new HeartRateRepository(paiesqueDBManager.getWritableDatabase());
            this.hrvRepository = new HrvRepository(paiesqueDBManager.getWritableDatabase());
            this.dailyHrvRepository = new DailyHrvRepository(paiesqueDBManager.getWritableDatabase());
        }

        AppLogger.d(TAG, "DataManager cleanup completed");
    }

    /**
     * Enhanced RHR calculation using simple calculator
     */
    private Map<LocalDate, RhrResult> calculateEnhancedDailyRHR(
            Map<LocalDate, DailyHeartRates> dailyData,
            Map<LocalDate, Integer> historicalRHR,
            int deviceId) {

        // FIX: Pass rhrRepository to constructor
        RHRService rhrService = new RHRService(historicalRHR, settingsManager, rhrRepository, deviceId);
        return rhrService.calculateEnhancedDailyRHR(dailyData);
    }

    public SettingsManager getSettingsManager() {
        return settingsManager;
    }

    // ==================== NEW HRV METHODS ====================

    /**
     * Load daily HRV readings for HRV calculation
     */
    public Map<LocalDate, List<HrvReading>> loadDailyHRVReadingsForHRV(int deviceId) {
        int lastProcessedDate = 0;
        if (!hasSleepSettingsChanged()) {
            lastProcessedDate = paiesqueDBManager.getLastProcessedDateForHRV(deviceId);
        }
        return paiesqueDBManager.getDailyHRVReadings(deviceId, lastProcessedDate);
    }

    public HrvResult calculateHRV(Map<LocalDate, List<HrvReading>> dailyData, int deviceId) {
        AppLogger.d(TAG, "Starting HRV calculation for " + dailyData.size() + " days");

        // Load historical HRV
        TreeMap<LocalDate, Double> historicalHRV = paiesqueDBManager.loadHistoricalHRV(deviceId);
        AppLogger.d(TAG, "Loaded " + historicalHRV.size() + " historical HRV records");

        // Calculate daily HRV with repository
        HrvService hrvService = new HrvService(historicalHRV, settingsManager, dailyHrvRepository, deviceId);
        Map<LocalDate, HrvResult> dailyHRV = hrvService.calculateDailyHRV(dailyData);

        // REMOVED: paiesqueDBManager.storeDailyHRVValues(dailyHRV, deviceId);
        // The service already stored the data with NULL trends and updated with trend values

        // Update timestamp for last HRV calculation
        if (!dailyHRV.isEmpty()) {
            LocalDate latestDate = dailyHRV.keySet().stream().max(LocalDate::compareTo).orElse(null);
            if (latestDate != null) {
                int latestDateInt = localDateToInt(latestDate);
                paiesqueDBManager.updateLastProcessedDateForHRV(deviceId, latestDateInt);
                AppLogger.d(TAG, "Updated HRV last processed date to: " + latestDate);
            }
        }

        // Return most recent result
        HrvResult latestResult = dailyHRV.isEmpty() ? null :
                dailyHRV.values().stream().reduce((first, second) -> second).orElse(null);

        if (latestResult != null) {
            AppLogger.d(TAG, "HRV calculation complete: " + String.format("%.1f", latestResult.getHrvAvg()) + " ms");
        } else {
            AppLogger.d(TAG, "HRV calculation complete: no valid results");
        }

        return latestResult;
    }
}