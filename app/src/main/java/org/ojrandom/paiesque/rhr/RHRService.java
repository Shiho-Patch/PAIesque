package org.ojrandom.paiesque.rhr;

import org.ojrandom.paiesque.data.DailyHeartRates;
import org.ojrandom.paiesque.data.SettingsManager;
import org.ojrandom.paiesque.data.repositories.RhrRepository;
import org.ojrandom.paiesque.logging.AppLogger;

import java.time.LocalDate;
import java.util.*;

public class RHRService {
    private static final String TAG = "RHRService";
    private final Map<LocalDate, Integer> historicalRHR;
    private final SimpleRHRCalculator calculator;
    private final SettingsManager settingsManager;
    private final RhrRepository rhrRepository;
    private final int deviceId;  // ADD THIS FIELD

    // EWMA state tracking
    private Double previousEwma7d = null;
    private Double previousEwma30d = null;
    private LocalDate lastProcessedDate = null;

    // UPDATE CONSTRUCTOR
    public RHRService(Map<LocalDate, Integer> historicalRHR,
                      SettingsManager settingsManager,
                      RhrRepository rhrRepository,
                      int deviceId) {  // ADD PARAMETER
        this.historicalRHR = historicalRHR != null ? new TreeMap<>(historicalRHR) : new TreeMap<>();
        this.calculator = new SimpleRHRCalculator();
        this.settingsManager = settingsManager;
        this.rhrRepository = rhrRepository;
        this.deviceId = deviceId;  // STORE IT
    }

    public Map<LocalDate, RhrResult> calculateEnhancedDailyRHR(
            Map<LocalDate, DailyHeartRates> dailyData) {

        Map<LocalDate, RhrResult> results = new TreeMap<>();

        // Get user's RHR window from SettingsManager
        int startHour = settingsManager.getSleepStartHour();
        int startMinute = settingsManager.getSleepStartMinute();
        int endHour = settingsManager.getSleepEndHour();
        int endMinute = settingsManager.getSleepEndMinute();

        int startMinutes = startHour * 60 + startMinute;
        int endMinutes = endHour * 60 + endMinute;

        // Get window sizes for EWMA
        int acuteWindow = settingsManager.getRhrHrvAcuteWindow();
        int chronicWindow = settingsManager.getRhrHrvChronicWindow();

        AppLogger.d(TAG, "Calculating RHR with window: " +
                formatTime(startMinutes) + " - " + formatTime(endMinutes));
        AppLogger.d(TAG, "EWMA windows: acute=" + acuteWindow + " days, chronic=" + chronicWindow + " days");

        // Calculate baseline from historical data
        HistoricalBaseline baseline = calculateHistoricalBaseline();
        AppLogger.d(TAG, "Using baseline: " + baseline);

        // Calculate EWMA lambdas
        double lambdaAcute = 2.0 / (acuteWindow + 1.0);
        double lambdaChronic = 2.0 / (chronicWindow + 1.0);

        AppLogger.d(TAG, "EWMA lambdas: acute λ=" + String.format("%.3f", lambdaAcute) +
                ", chronic λ=" + String.format("%.3f", lambdaChronic));

        // ========== STEP 1: Build EWMA state using ALL historical data ==========
        List<LocalDate> allHistoricalDates = new ArrayList<>(historicalRHR.keySet());
        Collections.sort(allHistoricalDates);

        AppLogger.d(TAG, "Building EWMA state from " + allHistoricalDates.size() + " historical days");

        // Reset EWMA state before building
        previousEwma7d = null;
        previousEwma30d = null;
        lastProcessedDate = null;

        // Process all historical dates in order - no gap checks, just continuous EWMA
        for (LocalDate date : allHistoricalDates) {
            Integer rhrValue = historicalRHR.get(date);
            if (rhrValue == null) continue;

            // 7-day EWMA
            if (previousEwma7d == null) {
                previousEwma7d = (double) rhrValue;
            } else {
                previousEwma7d = (rhrValue * lambdaAcute) + (previousEwma7d * (1 - lambdaAcute));
            }

            // 30-day EWMA
            if (previousEwma30d == null) {
                previousEwma30d = (double) rhrValue;
            } else {
                previousEwma30d = (rhrValue * lambdaChronic) + (previousEwma30d * (1 - lambdaChronic));
            }

            lastProcessedDate = date;
        }

        AppLogger.d(TAG, String.format("EWMA state built. Final values: 7d=%.1f, 30d=%.1f",
                previousEwma7d, previousEwma30d));

        // Sort new dates to ensure correct processing order
        List<LocalDate> sortedDates = new ArrayList<>(dailyData.keySet());
        Collections.sort(sortedDates);

        // ========== STEP 2: Calculate and store daily RHR values (with NULL trends) ==========
        Map<LocalDate, RhrResult> dailyResults = new HashMap<>();

        for (LocalDate date : sortedDates) {
            DailyHeartRates dayData = dailyData.get(date);
            List<Map<String, String>> convertedData = convertToMapFormat(dayData);

            RhrResult result = calculator.calculateDailyRHR(
                    convertedData, date, startMinutes, endMinutes, baseline);

            if (result != null) {
                dailyResults.put(date, result);
                // Store in historical map for EWMA calculation
                historicalRHR.put(date, result.getRhrValue());
                AppLogger.d(TAG, "Calculated RHR for " + date + ": " + result.getRhrValue() +
                        " bpm from " + result.getSampleSize() + " readings");
            } else {
                AppLogger.d(TAG, "No RHR result for " + date);
            }
        }

        // Store all daily values first (with NULL trends)
        if (!dailyResults.isEmpty() && rhrRepository != null) {
            rhrRepository.storeEnhancedDailyRHRValues(dailyResults, deviceId);
            AppLogger.d(TAG, "Stored " + dailyResults.size() + " daily RHR values (with NULL trends)");
        }

        // ========== STEP 3: Calculate and update trend data for each new day ==========
        // Continue from the historical EWMA state we built
        int daysWithTrend = 0;

        for (LocalDate date : sortedDates) {
            RhrResult result = dailyResults.get(date);
            if (result == null) continue;

            int rhrValue = result.getRhrValue();

            // 7-day EWMA - always use the formula, no gap checks needed
            double ewma7d;
            if (previousEwma7d == null) {
                ewma7d = rhrValue;
            } else {
                ewma7d = (rhrValue * lambdaAcute) + (previousEwma7d * (1 - lambdaAcute));
            }

            // 30-day EWMA
            double ewma30d;
            if (previousEwma30d == null) {
                ewma30d = rhrValue;
            } else {
                ewma30d = (rhrValue * lambdaChronic) + (previousEwma30d * (1 - lambdaChronic));
            }

            // Calculate ACWR
            double acwr = 0.0;
            if (previousEwma30d != null && previousEwma30d > 0) {
                acwr = ewma7d / ewma30d;
                daysWithTrend++;
            }

            // Update EWMA state for next day
            previousEwma7d = ewma7d;
            previousEwma30d = ewma30d;
            lastProcessedDate = date;

            // Update trend data in repository
            if (rhrRepository != null) {
                rhrRepository.updateRhrTrendData(deviceId, date, ewma7d, ewma30d, acwr);
                AppLogger.d(TAG, String.format("Updated RHR trend for %s: 7d=%.1f, 30d=%.1f, acwr=%.2f",
                        date, ewma7d, ewma30d, acwr));
            }

            results.put(date, result);
        }

        AppLogger.d(TAG, "RHR calculation complete: processed " + dailyResults.size() +
                " days, trend data for " + daysWithTrend + " days");
        return results;
    }

    private HistoricalBaseline calculateHistoricalBaseline() {
        if (historicalRHR.isEmpty()) {
            return getDefaultBaseline();
        }

        List<Integer> recentRHR = getRecentRHR(30); // 30 days
        if (recentRHR.isEmpty()) {
            recentRHR = new ArrayList<>(historicalRHR.values());
        }

        Collections.sort(recentRHR);
        int median = recentRHR.get(recentRHR.size() / 2);
        int lowerQuartile = recentRHR.get(recentRHR.size() / 4);

        // Conservative personalized range
        int personalizedMin = Math.max(30, median - 15);
        int personalizedMax = Math.min(100, median + 20);

        return new HistoricalBaseline(median, 0, 30, 120, personalizedMin, personalizedMax);
    }

    private List<Integer> getRecentRHR(int days) {
        LocalDate cutoff = LocalDate.now().minusDays(days);
        List<Integer> recent = new ArrayList<>();
        for (Map.Entry<LocalDate, Integer> entry : historicalRHR.entrySet()) {
            if (!entry.getKey().isBefore(cutoff)) {
                recent.add(entry.getValue());
            }
        }
        return recent;
    }

    private HistoricalBaseline getDefaultBaseline() {
        return new HistoricalBaseline(65, 15, 30, 100, 30, 90);
    }

    private List<Map<String, String>> convertToMapFormat(DailyHeartRates dailyRates) {
        List<Map<String, String>> result = new ArrayList<>();
        for (DailyHeartRates.HeartRateRecord record : dailyRates.getRecords()) {
            Map<String, String> entry = new HashMap<>();
            entry.put("HEART_RATE", String.valueOf(record.getHeartRate()));
            entry.put("MINUTES_OF_DAY", String.valueOf(record.getMinutesOfDay()));
            entry.put("TIMESTAMP", String.valueOf(record.getTimestamp()));
            result.add(entry);
        }
        return result;
    }

    private String formatTime(int totalMinutes) {
        int hours = totalMinutes / 60;
        int minutes = totalMinutes % 60;
        return String.format("%02d:%02d", hours, minutes);
    }
}