package org.ojrandom.paiesque.data;

import android.content.Context;
import android.net.Uri;
import android.util.Log;

import org.ojrandom.paiesque.pai.PAICalculator;
import org.ojrandom.paiesque.rhr.RHRService;
import org.ojrandom.paiesque.rhr.RHRSummary;
import org.ojrandom.paiesque.rhr.RHRSummaryCalculator;
import org.ojrandom.paiesque.rhr.RhrResult;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

public class DataManager {
    private static final String TAG = "DataManager";

    private final Context context;
    private GadgetbridgeDB gadgetbridgeDB;
    private final PaiesqueDBManager paiesqueDBManager; // For paiesque.db (read/write + settings)
    private final SettingsManager settingsManager;
    private final DatabaseHelper databaseHelper; // For gadgetbridge.db (reading)

    public DataManager(Context context) {
        this.context = context;
        this.databaseHelper = new DatabaseHelper(); // Only reads gadgetbridge.db
        this.paiesqueDBManager = new PaiesqueDBManager(context); // Manages paiesque.db
        this.settingsManager = new SettingsManager(context, paiesqueDBManager); // Uses paiesque.db for settings
    }

    public interface DatabaseProgressListener {
        void onProgress(String status);
        void onComplete(boolean success);
    }

    public boolean initializeDatabase(Uri databaseUri, DatabaseProgressListener listener) {
        try {
            if (listener != null) listener.onProgress("Copying database...");
            this.gadgetbridgeDB = new GadgetbridgeDB(context, databaseUri);

            // Copy gadgetbridge.db to internal storage
            String dbPath = gadgetbridgeDB.copyDbToInternal();
            if (dbPath == null) {
                if (listener != null) listener.onComplete(false);
                return false;
            }

            if (listener != null) listener.onProgress("Initializing source database...");

            // Use databaseHelper to initialize source database, not paiesqueDBManager
            boolean sourceInitialized = databaseHelper.initDatabase(dbPath);
            if (!sourceInitialized) {
                if (listener != null) listener.onComplete(false);
                return false;
            }

            if (listener != null) listener.onProgress("Setting up devices...");
            paiesqueDBManager.initializeDevicesFromSource(dbPath);

            if (listener != null) listener.onProgress("Synchronizing data...");
            paiesqueDBManager.syncDatabases();

            // Close the source database using databaseHelper
            databaseHelper.closeDatabase();

            boolean isReady = paiesqueDBManager.isPaiesqueDbAvailable();
            if (listener != null) listener.onComplete(isReady);

            Log.d(TAG, "Database initialization " + (isReady ? "successful" : "failed"));
            return isReady;

        } catch (Exception e) {
            Log.e(TAG, "Error initializing database", e);
            if (listener != null) listener.onComplete(false);
            return false;
        }
    }

    public Map<LocalDate, DailyHeartRates> loadDailyHeartRatesForPAI(int deviceId) {
        int lastProcessedDate = 0;
        if (!hasSettingsChanged()) {
            lastProcessedDate = paiesqueDBManager.getLastProcessedDateForPAI(deviceId);
        }

        // Calculate minimum HR for database filtering
        int restingHR = settingsManager.getRHR();
        int maxHR = settingsManager.getMaxHR();
        int minHRForPAI = PAICalculator.getDatabaseFilterHR(restingHR, maxHR);

        Log.d(TAG, "Using minimum HR filter for PAI: " + minHRForPAI +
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

    // Replace calculatePAI method
    public List<Map<String, String>> calculatePAI(Map<LocalDate, DailyHeartRates> dailyData, int deviceId) {
        int restingHR = settingsManager.getRHR();
        int maxHR = settingsManager.getMaxHR();

        Log.d(TAG, "Starting optimized PAI calculation for " + dailyData.size() + " days");

        // Load ALL historical PAI scores
        Map<LocalDate, Double> allDailyPAI = paiesqueDBManager.loadAllDailyPAIScores(deviceId);
        Log.d(TAG, "Loaded " + allDailyPAI.size() + " historical PAI scores");

        if (!dailyData.isEmpty()) {
            // Calculate PAI for new days with zone breakdown
            Map<LocalDate, Double> newDailyPAI = calculatePAIFromDailyDataWithZones(dailyData, restingHR, maxHR, deviceId);

            Log.d(TAG, "Calculated PAI for " + newDailyPAI.size() + " new days");

            // Update historical PAI with new calculations
            allDailyPAI.putAll(newDailyPAI);

            // Update timestamp
            if (!newDailyPAI.isEmpty()) {
                LocalDate latestDate = newDailyPAI.keySet().stream().max(LocalDate::compareTo).orElse(null);
                if (latestDate != null) {
                    int latestDateInt = localDateToInt(latestDate);
                    paiesqueDBManager.updateLastProcessedDateForPAI(deviceId, latestDateInt);
                    Log.d(TAG, "Updated PAI last processed date to: " + latestDate);
                }
            }
        }

        // Calculate rolling PAI using complete dataset
        PAICalculator rollingCalculator = new PAICalculator(restingHR, maxHR, false);
        List<Map<String, String>> rollingPAI = rollingCalculator.calculate7DayRollingPAI(allDailyPAI);

        if (!rollingPAI.isEmpty()) {
            paiesqueDBManager.storeHistoricalRollingPAI(rollingPAI, deviceId);
            Log.d(TAG, "Stored " + rollingPAI.size() + " historical rolling PAI records");
        }

        markSettingsAsProcessed();

        Log.d(TAG, "PAI calculation complete: " + rollingPAI.size() + " rolling PAI records");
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
        Map<LocalDate, PAICalculator.DailyPAIResult> dailyPAIResults = new TreeMap<>();
        PAICalculator paiCalculator = new PAICalculator(restingHR, maxHR, false);

        for (Map.Entry<LocalDate, DailyHeartRates> entry : dailyData.entrySet()) {
            LocalDate date = entry.getKey();
            DailyHeartRates dailyRates = entry.getValue();

            if (dailyRates.getCount() < 10) { // Minimum readings per day
                Log.d(TAG, "Skipping " + date + " - insufficient data: " + dailyRates.getCount());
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
            PAICalculator.DailyPAIResult result = paiCalculator.calculateDailyPAIWithZones(hrPoints);
            dailyPAI.put(date, result.getTotalPAI());
            dailyPAIResults.put(date, result);

            Log.d(TAG, date + ": " + result.getTotalPAI() + " PAI from " + dailyRates.getCount() + " readings");
            Log.d(TAG, date + " zone breakdown: " + result.getPaiByZone());
        }

        // Store zone breakdown in PAI_SCORES table
        if (!dailyPAIResults.isEmpty()) {
            paiesqueDBManager.storeDailyPAIScoresWithZones(dailyPAIResults, deviceId);
            Log.d(TAG, "Stored zone breakdown for " + dailyPAIResults.size() + " days in PAI_SCORES table");
        }

        return dailyPAI;
    }

    public RhrResult calculateRHR(Map<LocalDate, DailyHeartRates> dailyData, int deviceId) {
        Log.d(TAG, "Starting enhanced RHR calculation for " + dailyData.size() + " days");

        long startTime = System.currentTimeMillis();

        // Load historical RHR ONCE
        TreeMap<LocalDate, Integer> historicalRHR = paiesqueDBManager.loadHistoricalRHR(deviceId);
        Log.d(TAG, "Loaded " + historicalRHR.size() + " historical RHR records");

        // Calculate enhanced daily RHR
        Map<LocalDate, RhrResult> dailyEnhancedRhr = calculateEnhancedDailyRHR(dailyData, historicalRHR);

        // Store enhanced results AND update local historicalRHR map
        if (!dailyEnhancedRhr.isEmpty()) {
            paiesqueDBManager.storeEnhancedDailyRHRValues(dailyEnhancedRhr, deviceId);
            Log.d(TAG, "Stored " + dailyEnhancedRhr.size() + " enhanced RHR values with metadata");

            // Update timestamp for last RHR calculation
            LocalDate latestDate = dailyEnhancedRhr.keySet().stream().max(LocalDate::compareTo).orElse(null);
            if (latestDate != null) {
                int latestDateInt = localDateToInt(latestDate);
                paiesqueDBManager.updateLastProcessedDateForRHR(deviceId, latestDateInt);
                Log.d(TAG, "Updated RHR last processed date to: " + latestDate);
            }

            // Update the local historicalRHR map with new calculations instead of reloading from database
            dailyEnhancedRhr.forEach((date, result) -> {
                historicalRHR.put(date, result.getRhrValue());
            });
            Log.d(TAG, "Updated historical RHR map with " + dailyEnhancedRhr.size() + " new values");
        }

        // Use the UPDATED historicalRHR map instead of reloading from database
        RHRSummaryCalculator summaryCalculator = new RHRSummaryCalculator();
        RHRSummary rhrSummary = summaryCalculator.getSummary(historicalRHR, deviceId);

        int restingHeartRate = rhrSummary.currentBaselineRHR;

        // Extract primary strategy from the most recent result
        String primaryStrategy = "HYBRID";
        if (!dailyEnhancedRhr.isEmpty()) {
            RhrResult latestResult = dailyEnhancedRhr.values().stream()
                    .reduce((first, second) -> second) // Get last element
                    .orElse(null);
            if (latestResult != null) {
                primaryStrategy = latestResult.getStrategyUsed();
            }
        }

        Log.d(TAG, "Enhanced RHR calculation complete: " + restingHeartRate + " bpm using " + primaryStrategy +
                ". Total historical records: " + historicalRHR.size());

        markSleepSettingsAsProcessed();

        long endTime = System.currentTimeMillis();
        Log.d(TAG, "RHR calculation completed in " + (endTime - startTime) + "ms");

        // Return simplified RhrResult with today's RHR value
        RhrResult latestDailyResult = dailyEnhancedRhr.isEmpty() ? null :
                dailyEnhancedRhr.values().stream()
                        .reduce((first, second) -> second)
                        .orElse(null);

        if (latestDailyResult != null) {
            return latestDailyResult; // Return the most recent daily result
        } else {
            // Fallback: create a basic result with the baseline RHR
            return new RhrResult(restingHeartRate, primaryStrategy, historicalRHR.size());
        }
    }

    public void completeStorageOperations(List<Map<String, String>> rollingPAI, int deviceId) {
        // Store device preference in database - use the public method without category parameter
        settingsManager.setIntSetting(AppConstants.Columns.DEVICE_ID, deviceId);
        Log.d(TAG, "Storage operations completed for device: " + deviceId);
    }

    public boolean hasDatabasePath() {
        // Store database path in settings table instead of SharedPreferences
        String dbPath = settingsManager.getStringSetting(AppConstants.PREFS_NAME + "_db_path", null);
        return dbPath != null;
    }

    public Uri getDatabaseUri() {
        String dbPath = settingsManager.getStringSetting(AppConstants.PREFS_NAME + "_db_path", null);
        return dbPath != null ? Uri.parse(dbPath) : null;
    }

    public void saveDatabasePath(Uri uri) {
        settingsManager.setStringSetting(AppConstants.PREFS_NAME + "_db_path", uri.toString());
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

    public int getMaxHR() {
        return settingsManager.getMaxHR();
    }

    public int getSleepStartHour() {
        return settingsManager.getSleepStartHour();
    }

    public int getSleepStartMinute() {
        return settingsManager.getSleepStartMinute();
    }

    public int getSleepEndHour() {
        return settingsManager.getSleepEndHour();
    }

    public int getSleepEndMinute() {
        return settingsManager.getSleepEndMinute();
    }

    // Database operations go through PaiesqueDBManager
    public PaiesqueDBManager getPaiesqueDBManager() {
        return paiesqueDBManager;
    }

    public DatabaseHelper getDatabaseHelper() {
        return databaseHelper;
    }

    public void closeDatabase() {
        if (gadgetbridgeDB != null) {
            gadgetbridgeDB.close();
        }
        if (paiesqueDBManager != null) {
            paiesqueDBManager.close();
        }
        if (databaseHelper != null) {
            databaseHelper.closeDatabase();
        }
    }

    public void cleanupAfterDelete() {
        // Reset the paiesque database completely
        if (this.paiesqueDBManager != null) {
            this.paiesqueDBManager.resetDatabase();
        }

        // Close gadgetbridgeDB
        if (this.gadgetbridgeDB != null) {
            this.gadgetbridgeDB.close();
            this.gadgetbridgeDB = null;
        }

        // Close database helper
        if (this.databaseHelper != null) {
            this.databaseHelper.closeDatabase();
        }

        Log.d(TAG, "DataManager cleanup completed");
    }

    /**
     * Enhanced RHR calculation using simple calculator
     * This replaces the old strategy-based approach
     */
    private Map<LocalDate, RhrResult> calculateEnhancedDailyRHR(
            Map<LocalDate, DailyHeartRates> dailyData,
            Map<LocalDate, Integer> historicalRHR) {

        // Pass settingsManager to RHRService constructor
        RHRService rhrService = new RHRService(context, historicalRHR, settingsManager);
        return rhrService.calculateEnhancedDailyRHR(dailyData);
    }

    public SettingsManager getSettingsManager() {
        return settingsManager;
    }
}