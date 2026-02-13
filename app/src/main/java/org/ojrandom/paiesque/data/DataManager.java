package org.ojrandom.paiesque.data;

import android.content.Context;
import android.net.Uri;

import org.ojrandom.paiesque.data.healthconnect.HealthConnectDataSource;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.pai.PAIesqueCalculator;
import org.ojrandom.paiesque.rhr.RHRService;
import org.ojrandom.paiesque.rhr.RHRSummary;
import org.ojrandom.paiesque.rhr.RHRSummaryCalculator;
import org.ojrandom.paiesque.rhr.RhrResult;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.stream.Collectors;

import org.ojrandom.paiesque.data.healthconnect.HealthConnectHelper;
import androidx.health.connect.client.records.HeartRateRecord;

import org.ojrandom.paiesque.data.healthconnect.HealthConnectHelper.HealthConnectDevice;
import org.ojrandom.paiesque.data.repositories.DeviceRepository;
import org.ojrandom.paiesque.data.repositories.HeartRateRepository;

public class DataManager {
    private static final String TAG = "DataManager";
    private static volatile DataManager instance;

    private final Context appContext;
    private final PaiesqueDBManager paiesqueDBManager;
    private final SettingsManager settingsManager;
    private ExecutorService backgroundExecutor;

    // Repositories
    private DeviceRepository deviceRepository;
    private HeartRateRepository heartRateRepository;

    // Health Connect data source
    private HealthConnectDataSource healthConnectDataSource;

    // Private constructor for singleton
    private DataManager(Context context) {
        this.appContext = context.getApplicationContext();
        this.paiesqueDBManager = new PaiesqueDBManager(appContext);
        this.settingsManager = new SettingsManager(appContext, paiesqueDBManager);
        this.healthConnectDataSource = new HealthConnectDataSource(appContext);

        // Initialize repositories
        if (paiesqueDBManager.getWritableDatabase() != null) {
            this.deviceRepository = new DeviceRepository(paiesqueDBManager.getWritableDatabase());
            this.heartRateRepository = new HeartRateRepository(paiesqueDBManager.getWritableDatabase());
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
     * Initialize from Health Connect (replaces Gadgetbridge import)
     */
    public synchronized boolean initializeFromHealthConnect(DatabaseProgressListener listener) {

        AppLogger.d(TAG, "=== initializeFromHealthConnect START ===");
        try {
            if (listener != null) listener.onProgress("Checking Health Connect...");
            AppLogger.d(TAG, "Step 1: Checking Health Connect availability");

            // Check if Health Connect is available
            if (!healthConnectDataSource.isHealthConnectAvailable()) {
                String error = "Health Connect is not available on this device";
                AppLogger.e(TAG, error);
                if (listener != null) {
                    listener.onError(error);
                    listener.onComplete(false);
                }
                return false;
            }

            AppLogger.d(TAG, "Step 2: Health Connect is available");

            if (listener != null) listener.onProgress("Reading heart rate data...");

            // Read ALL heart rate records from Health Connect (last 30 days, auto-recorded only)
            List<HeartRateRecord> heartRateRecords = healthConnectDataSource.readAllHeartRateRecords();
            AppLogger.d(TAG, "=== STEP 3: Read " + (heartRateRecords != null ? heartRateRecords.size() : 0) + " records from Health Connect");

            if (heartRateRecords == null || heartRateRecords.isEmpty()) {
                String error = "No heart rate data found in Health Connect";
                AppLogger.w(TAG, error);
                if (listener != null) {
                    listener.onError(error);
                    listener.onComplete(false);
                }
                return false;
            }

            AppLogger.i(TAG, "Read " + heartRateRecords.size() + " heart rate records from Health Connect");

            // Extract device information from records
            if (listener != null) listener.onProgress("Processing devices...");
            Map<String, HealthConnectHelper.HealthConnectDevice> healthConnectDevices =
                    healthConnectDataSource.extractDevicesFromRecords(heartRateRecords);
            AppLogger.d(TAG, "=== STEP 4: Extracted " + (healthConnectDevices != null ? healthConnectDevices.size() : 0) + " devices from records");

            if (healthConnectDevices == null || healthConnectDevices.isEmpty()) {
                String error = "No devices found in heart rate data";
                AppLogger.e(TAG, error);
                if (listener != null) {
                    listener.onError(error);
                    listener.onComplete(false);
                }
                return false;
            }

            // Initialize devices in Paiesque.db
            AppLogger.d(TAG, "=== STEP 5: About to initialize devices in database");
            initializeDevicesFromHealthConnect(healthConnectDevices);
            AppLogger.d(TAG, "=== STEP 6: Devices initialized successfully");

            // Get device mapping (Health Connect identifier -> Paiesque.db ID)
            AppLogger.d(TAG, "=== STEP 7: About to get device ID mapping");
            if (deviceRepository == null) {
                deviceRepository = new DeviceRepository(paiesqueDBManager.getWritableDatabase());
                AppLogger.d(TAG, "Created new DeviceRepository");
            }
            Map<String, Long> deviceIdMap = deviceRepository.getDeviceIdMapping(healthConnectDevices);
            AppLogger.d(TAG, "=== STEP 8: Got device ID mapping, size=" + (deviceIdMap != null ? deviceIdMap.size() : 0));

            if (deviceIdMap == null || deviceIdMap.isEmpty()) {
                String error = "Failed to map devices to database IDs";
                AppLogger.e(TAG, error);
                if (listener != null) {
                    listener.onError(error);
                    listener.onComplete(false);
                }
                return false;
            }

            if (listener != null) listener.onProgress("Processing " + heartRateRecords.size() + " records...");

            AppLogger.d(TAG, "=== STEP 9: About to prepare heart rate batches");
            Map<String, List<HealthConnectHelper.HeartRateSample>> heartRateBatches =
                    healthConnectDataSource.prepareHeartRateBatches(heartRateRecords, healthConnectDevices);
            AppLogger.d(TAG, "=== STEP 10: Prepared " + (heartRateBatches != null ? heartRateBatches.size() : 0) + " device batches");

            if (heartRateBatches == null || heartRateBatches.isEmpty()) {
                String error = "No heart rate samples to process";
                AppLogger.e(TAG, error);
                if (listener != null) {
                    listener.onError(error);
                    listener.onComplete(false);
                }
                return false;
            }

            // Convert to device ID mapping for database insertion
            Map<Long, List<Object[]>> deviceBatches = new HashMap<>();
            Map<Long, String> deviceNames = new HashMap<>();

            // Log total samples before processing
            int totalSamples = 0;
            for (List<HealthConnectHelper.HeartRateSample> samples : heartRateBatches.values()) {
                totalSamples += samples.size();
            }
            AppLogger.i(TAG, "Total unique samples across all devices: " + totalSamples);

            AppLogger.d(TAG, "=== STEP 11: Converting samples to database format");
            for (Map.Entry<String, List<HealthConnectHelper.HeartRateSample>> entry : heartRateBatches.entrySet()) {
                String deviceIdentifier = entry.getKey();
                Long deviceId = deviceIdMap.get(deviceIdentifier);

                if (deviceId != null) {
                    List<HealthConnectHelper.HeartRateSample> samples = entry.getValue();
                    AppLogger.d(TAG, "Device " + deviceIdentifier + " has " + samples.size() + " unique samples");

                    // Convert HeartRateSample list to Object[] list for existing repository
                    List<Object[]> batchData = new ArrayList<>();
                    for (HealthConnectHelper.HeartRateSample sample : samples) {
                        long timestamp = sample.getTimestamp();
                        int heartRate = sample.getHeartRate();

                        // Calculate LOCAL_DATE and MINUTE_OF_DAY from timestamp (Health Connect uses milliseconds)
                        java.time.Instant instant = java.time.Instant.ofEpochMilli(timestamp);
                        java.time.ZonedDateTime zdt = instant.atZone(java.time.ZoneId.systemDefault());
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

                    if (deviceInfo != null) {
                        AppLogger.d(TAG, "Device " + deviceInfo.getIdentifier() +
                                " (ID: " + deviceId +
                                ") receiving data from package: " + deviceInfo.getPackageName());
                    }

                    AppLogger.d(TAG, "Created " + batchData.size() + " database rows for device " + (deviceInfo != null ? deviceInfo.getModel() : "Unknown"));
                }
            }

            if (deviceBatches.isEmpty()) {
                String error = "No valid heart rate data to process";
                AppLogger.e(TAG, error);
                if (listener != null) {
                    listener.onError(error);
                    listener.onComplete(false);
                }
                return false;
            }

            AppLogger.d(TAG, "=== STEP 12: About to store data in database");

            // Store heart rate data using existing repository
            if (listener != null) listener.onProgress("Storing data...");

            paiesqueDBManager.getWritableDatabase().beginTransaction();
            int totalInserted = 0;
            try {
                // Use HeartRateRepository directly
                if (heartRateRepository == null) {
                    heartRateRepository = new HeartRateRepository(paiesqueDBManager.getWritableDatabase());
                    AppLogger.d(TAG, "Created new HeartRateRepository");
                }
                AppLogger.d(TAG, "=== STEP 13: Calling processHeartRateBatches with " + deviceBatches.size() + " device batches");
                totalInserted = heartRateRepository.processHeartRateBatches(deviceBatches, deviceNames);
                paiesqueDBManager.getWritableDatabase().setTransactionSuccessful();

                AppLogger.i(TAG, "Successfully stored " + totalInserted + " heart rate records");

            } finally {
                // Always end the transaction, even if an exception occurs
                try {
                    if (paiesqueDBManager.getWritableDatabase().inTransaction()) {
                        paiesqueDBManager.getWritableDatabase().endTransaction();
                    }
                } catch (Exception e) {
                    AppLogger.e(TAG, "Error ending transaction", e);
                }
            }

            AppLogger.d(TAG, "=== STEP 14: Data storage complete");

            // Update sync checkpoint (optional - for future incremental sync)
            updateHealthConnectSyncCheckpoint();

            boolean isReady = paiesqueDBManager.isPaiesqueDbAvailable();
            if (listener != null) listener.onComplete(isReady);

            AppLogger.d(TAG, "Health Connect initialization " + (isReady ? "successful" : "failed"));
            return isReady;

        } catch (Exception e) {
            AppLogger.e(TAG, "Error initializing from Health Connect", e);
            if (listener != null) {
                listener.onError("Health Connect error: " + e.getMessage());
                listener.onComplete(false);
            }
            return false;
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
        settingsManager.setStringSetting("health_connect_last_sync", String.valueOf(currentTime));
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

    // ========== ALL EXISTING METHODS BELOW REMAIN UNCHANGED ==========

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

    public List<Map<String, String>> calculatePAI(Map<LocalDate, DailyHeartRates> dailyData, int deviceId) {
        int restingHR = settingsManager.getRHR();
        int maxHR = settingsManager.getMaxHR();

        AppLogger.d(TAG, "Starting optimized PAI calculation for " + dailyData.size() + " days");

        // Load ALL historical PAI scores
        Map<LocalDate, Double> allDailyPAI = paiesqueDBManager.loadAllDailyPAIScores(deviceId);
        AppLogger.d(TAG, "Loaded " + allDailyPAI.size() + " historical PAI scores");

        if (!dailyData.isEmpty()) {
            // Calculate PAI for new days with zone breakdown
            Map<LocalDate, Double> newDailyPAI = calculatePAIFromDailyDataWithZones(dailyData, restingHR, maxHR, deviceId);

            AppLogger.d(TAG, "Calculated PAI for " + newDailyPAI.size() + " new days");

            // Update historical PAI with new calculations
            allDailyPAI.putAll(newDailyPAI);

            // Update timestamp
            if (!newDailyPAI.isEmpty()) {
                LocalDate latestDate = newDailyPAI.keySet().stream().max(LocalDate::compareTo).orElse(null);
                if (latestDate != null) {
                    int latestDateInt = localDateToInt(latestDate);
                    paiesqueDBManager.updateLastProcessedDateForPAI(deviceId, latestDateInt);
                    AppLogger.d(TAG, "Updated PAI last processed date to: " + latestDate);
                }
            }
        }

        // Calculate rolling PAI using complete dataset
        PAIesqueCalculator rollingCalculator = new PAIesqueCalculator(restingHR, maxHR, false);
        List<Map<String, String>> rollingPAI = rollingCalculator.calculate7DayRollingPAI(allDailyPAI);

        if (!rollingPAI.isEmpty()) {
            paiesqueDBManager.storeHistoricalRollingPAI(rollingPAI, deviceId);
            AppLogger.d(TAG, "Stored " + rollingPAI.size() + " historical rolling PAI records");
        }

        markSettingsAsProcessed();

        AppLogger.d(TAG, "PAI calculation complete: " + rollingPAI.size() + " rolling PAI records");
        return rollingPAI;
    }

    private int localDateToInt(LocalDate date) {
        return date.getYear() * 10000 + date.getMonthValue() * 100 + date.getDayOfMonth();
    }

    /**
     * Enhanced PAI calculation with zone tracking stored in PAI_SCORES table
     */
    private Map<LocalDate, Double> calculatePAIFromDailyDataWithZones(
            Map<LocalDate, DailyHeartRates> dailyData,
            int restingHR, int maxHR, int deviceId) {

        Map<LocalDate, Double> dailyPAI = new TreeMap<>();
        Map<LocalDate, PAIesqueCalculator.DailyPAIResult> dailyPAIResults = new TreeMap<>();
        PAIesqueCalculator PAIesqueCalculator = new PAIesqueCalculator(restingHR, maxHR, false);

        for (Map.Entry<LocalDate, DailyHeartRates> entry : dailyData.entrySet()) {
            LocalDate date = entry.getKey();
            DailyHeartRates dailyRates = entry.getValue();

            if (dailyRates.getCount() < 10) { // Minimum readings per day
                AppLogger.d(TAG, "Skipping " + date + " - insufficient data: " + dailyRates.getCount());
                continue;
            }

            // Convert to HeartRatePoint format using pre-calculated minutes from database
            List<HRPoint> hrPoints = dailyRates.getRecords().stream()
                    .map(record -> new HRPoint(
                            record.getTimestamp(),
                            record.getHeartRate(),
                            record.getMinutesOfDay()  // Use pre-calculated minutes from database
                    ))
                    .collect(Collectors.toList());

            // Use the new zone-based calculation
            PAIesqueCalculator.DailyPAIResult result = PAIesqueCalculator.calculateDailyPAIWithZones(hrPoints);
            dailyPAI.put(date, result.getTotalPAI());
            dailyPAIResults.put(date, result);

            AppLogger.d(TAG, date + ": " + result.getTotalPAI() + " PAI from " + dailyRates.getCount() + " readings");
            AppLogger.d(TAG, date + " zone breakdown: " + result.getPaiByZone());
        }

        // Store zone breakdown in PAI_SCORES table
        if (!dailyPAIResults.isEmpty()) {
            paiesqueDBManager.storeDailyPAIScoresWithZones(dailyPAIResults, deviceId);
            AppLogger.d(TAG, "Stored zone breakdown for " + dailyPAIResults.size() + " days in PAI_SCORES table");
        }

        return dailyPAI;
    }

    public RhrResult calculateRHR(Map<LocalDate, DailyHeartRates> dailyData, int deviceId) {
        AppLogger.d(TAG, "Starting enhanced RHR calculation for " + dailyData.size() + " days");

        long startTime = System.currentTimeMillis();

        // Load historical RHR ONCE
        TreeMap<LocalDate, Integer> historicalRHR = paiesqueDBManager.loadHistoricalRHR(deviceId);
        AppLogger.d(TAG, "Loaded " + historicalRHR.size() + " historical RHR records");

        // Calculate enhanced daily RHR
        Map<LocalDate, RhrResult> dailyEnhancedRhr = calculateEnhancedDailyRHR(dailyData, historicalRHR);

        // Store enhanced results AND update local historicalRHR map
        if (!dailyEnhancedRhr.isEmpty()) {
            paiesqueDBManager.storeEnhancedDailyRHRValues(dailyEnhancedRhr, deviceId);
            AppLogger.d(TAG, "Stored " + dailyEnhancedRhr.size() + " enhanced RHR values with metadata");

            // Update timestamp for last RHR calculation
            LocalDate latestDate = dailyEnhancedRhr.keySet().stream().max(LocalDate::compareTo).orElse(null);
            if (latestDate != null) {
                int latestDateInt = localDateToInt(latestDate);
                paiesqueDBManager.updateLastProcessedDateForRHR(deviceId, latestDateInt);
                AppLogger.d(TAG, "Updated RHR last processed date to: " + latestDate);
            }

            // Update the local historicalRHR map with new calculations instead of reloading from database
            dailyEnhancedRhr.forEach((date, result) -> {
                historicalRHR.put(date, result.getRhrValue());
            });
            AppLogger.d(TAG, "Updated historical RHR map with " + dailyEnhancedRhr.size() + " new values");
        }

        // Use the UPDATED historicalRHR map instead of reloading from database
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
            return latestDailyResult; // Return the most recent daily result
        } else {
            // Fallback: create a basic result with the baseline RHR - UPDATED CONSTRUCTOR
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
        }

        AppLogger.d(TAG, "DataManager cleanup completed");
    }

    /**
     * Enhanced RHR calculation using simple calculator
     * This replaces the old strategy-based approach
     */
    private Map<LocalDate, RhrResult> calculateEnhancedDailyRHR(
            Map<LocalDate, DailyHeartRates> dailyData,
            Map<LocalDate, Integer> historicalRHR) {

        // Pass settingsManager to RHRService constructor
        RHRService rhrService = new RHRService(historicalRHR, settingsManager);
        return rhrService.calculateEnhancedDailyRHR(dailyData);
    }

    public SettingsManager getSettingsManager() {
        return settingsManager;
    }
}