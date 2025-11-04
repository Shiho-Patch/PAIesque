package org.ojrandom.paiesque.data;

import android.content.Context;
import android.content.SharedPreferences;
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
    private final PaiesqueDBManager paiesqueDBManager;
    private final AppCache cache; // Will be phased out
    private final SettingsManager settingsManager;
    private final SleepSettingsManager sleepSettingsManager;

    public DataManager(Context context) {
        this.context = context;
        this.cache = new AppCache(context);
        this.settingsManager = new SettingsManager(context);
        this.sleepSettingsManager = new SleepSettingsManager(context);
        this.paiesqueDBManager = new PaiesqueDBManager(context);
    }

    public interface DatabaseProgressListener {
        void onProgress(String status);
        void onComplete(boolean success);
    }

    // In DataManager.java - modify initializeDatabase method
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
            boolean sourceInitialized = paiesqueDBManager.initializeSourceDatabase(dbPath);
            if (!sourceInitialized) {
                if (listener != null) listener.onComplete(false);
                return false;
            }

            // Ensure devices are initialized before sync
            if (listener != null) listener.onProgress("Setting up devices...");
            paiesqueDBManager.initializeDevicesFromSource(dbPath);

            if (listener != null) listener.onProgress("Synchronizing data...");
            paiesqueDBManager.syncDatabases();

            paiesqueDBManager.closeSourceDatabase();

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
        // Store device preference
        SharedPreferences prefs = context.getSharedPreferences(AppConstants.Settings.PREFS_PAI, Context.MODE_PRIVATE);
        SharedPreferences.Editor editor = prefs.edit();
        editor.putInt(AppConstants.Columns.DEVICE_ID, deviceId);
        editor.apply();

        Log.d(TAG, "Storage operations completed for device: " + deviceId);
    }

    public boolean hasDatabasePath() {
        SharedPreferences prefs = context.getSharedPreferences(AppConstants.PREFS_NAME, Context.MODE_PRIVATE);
        String dbPath = prefs.getString(AppConstants.KEY_DB_PATH, null);
        return dbPath != null;
    }

    public Uri getDatabaseUri() {
        SharedPreferences prefs = context.getSharedPreferences(AppConstants.PREFS_NAME, Context.MODE_PRIVATE);
        String dbPath = prefs.getString(AppConstants.KEY_DB_PATH, null);
        return dbPath != null ? Uri.parse(dbPath) : null;
    }

    public void saveDatabasePath(Uri uri) {
        SharedPreferences prefs = context.getSharedPreferences(AppConstants.PREFS_NAME, Context.MODE_PRIVATE);
        SharedPreferences.Editor editor = prefs.edit();
        editor.putString(AppConstants.KEY_DB_PATH, uri.toString());
        editor.apply();
    }

    public boolean hasSettingsChanged() {
        return settingsManager.hasSettingsChanged();
    }

    public void markSettingsAsProcessed() {
        settingsManager.markSettingsAsProcessed();
    }

    public boolean hasSleepSettingsChanged() {
        return sleepSettingsManager.hasSleepSettingsChanged();
    }

    public void markSleepSettingsAsProcessed() {
        sleepSettingsManager.markSleepSettingsAsProcessed();
    }

    public void closeDatabase() {
        if (gadgetbridgeDB != null) {
            gadgetbridgeDB.close();
        }
        if (paiesqueDBManager != null) {
            paiesqueDBManager.close();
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

        Log.d(TAG, "DataManager cleanup completed");
    }

    /**
     * Helper method to calculate enhanced daily RHR
     */
    private Map<LocalDate, RhrResult> calculateEnhancedDailyRHR(
            Map<LocalDate, DailyHeartRates> dailyData,
            Map<LocalDate, Integer> historicalRHR) {

        RHRService rhrService = new RHRService(context, historicalRHR);
        return rhrService.calculateEnhancedDailyRHR(dailyData);
    }

    public PaiesqueDBManager getPaiesqueDBManager() {
        return paiesqueDBManager;
    }
}