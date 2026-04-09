package org.ojrandom.paiesque.calculation.recovery;

import org.ojrandom.paiesque.data.models.DailyHeartRates;
import org.ojrandom.paiesque.managers.SettingsManager;
import org.ojrandom.paiesque.data.repositories.RhrRepository;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.calculation.recovery.rhr.HistoricalBaseline;
import org.ojrandom.paiesque.calculation.recovery.models.RhrResult;

import java.time.LocalDate;
import java.util.*;

public class RHRService {
    private static final String TAG = "RHRService";
    private final Map<LocalDate, Integer> historicalRHR;
    private final SimpleRHRCalculator calculator;
    private final SettingsManager settingsManager;
    private final RhrRepository rhrRepository;
    private final int deviceId;
    private final boolean isFullRecalculation;

    // EWMA state tracking
    private Double previousEwma7d = null;
    private Double previousEwma30d = null;
    private LocalDate lastProcessedDate = null;

    public RHRService(Map<LocalDate, Integer> historicalRHR,
                      SettingsManager settingsManager,
                      RhrRepository rhrRepository,
                      int deviceId,
                      boolean isFullRecalculation) {
        this.historicalRHR = historicalRHR != null ? new TreeMap<>(historicalRHR) : new TreeMap<>();
        this.calculator = new SimpleRHRCalculator();
        this.settingsManager = settingsManager;
        this.rhrRepository = rhrRepository;
        this.deviceId = deviceId;
        this.isFullRecalculation = isFullRecalculation;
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

        // Calculate baseline from historical data
        HistoricalBaseline baseline = calculateHistoricalBaseline();

        // Calculate EWMA lambdas
        double lambdaAcute = 2.0 / (acuteWindow + 1.0);
        double lambdaChronic = 2.0 / (chronicWindow + 1.0);

        // ========== STEP 1: Build EWMA state using ALL historical data ==========
        List<LocalDate> allHistoricalDates = new ArrayList<>(historicalRHR.keySet());
        Collections.sort(allHistoricalDates);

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

        // Sort new dates to ensure correct processing order
        List<LocalDate> sortedDates = new ArrayList<>(dailyData.keySet());
        Collections.sort(sortedDates);

        // ========== STEP 2: Calculate and store daily RHR values ==========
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
            }
        }

        // Store all daily values first (with NULL trends)
        if (!dailyResults.isEmpty() && rhrRepository != null) {
            rhrRepository.storeEnhancedDailyRHRValues(dailyResults, deviceId);
        }

        // ========== STEP 3: Calculate and update trend data for each new day ==========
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
            }

            results.put(date, result);
        }

        // Log summary of trend updates instead of individual lines
        if (daysWithTrend > 0) {
            AppLogger.d(TAG, "Updated " + daysWithTrend + " RHR trend records for device=" + deviceId);
        }

        return results;
    }

    private HistoricalBaseline calculateHistoricalBaseline() {
        // For full recalculation, use permissive default baseline
        if (isFullRecalculation) {
            AppLogger.i(TAG, String.format("deviceId=%d: Full recalculation - using default baseline (median=65, range=30-90)",
                    deviceId));
            return getDefaultBaseline();
        }

        // For incremental calculation, derive from historical data
        if (historicalRHR.isEmpty()) {
            AppLogger.i(TAG, String.format("deviceId=%d: No historical data - using default baseline",
                    deviceId));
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

        AppLogger.i(TAG, String.format("deviceId=%d: Incremental calculation - using personalized baseline from %d historical values (median=%d, range=[%d-%d])",
                deviceId, recentRHR.size(), median, personalizedMin, personalizedMax));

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