package org.ojrandom.paiesque.hrv;

import org.ojrandom.paiesque.data.HrvReading;
import org.ojrandom.paiesque.data.SettingsManager;
import org.ojrandom.paiesque.logging.AppLogger;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Service for calculating daily HRV values
 * Follows same pattern as RHRService
 */
public class HrvService {
    private static final String TAG = "HrvService";
    private final Map<LocalDate, Double> historicalHRV;
    private final SimpleHrvCalculator calculator;
    private final SettingsManager settingsManager;

    public HrvService(Map<LocalDate, Double> historicalHRV, SettingsManager settingsManager) {
        this.historicalHRV = historicalHRV != null ? new TreeMap<>(historicalHRV) : new TreeMap<>();
        this.calculator = new SimpleHrvCalculator();
        this.settingsManager = settingsManager;
    }

    /**
     * Calculate daily HRV values for multiple days
     * @param dailyData Map of date to list of HRV readings for that day
     * @return Map of date to HrvResult
     */
    public Map<LocalDate, HrvResult> calculateDailyHRV(Map<LocalDate, List<HrvReading>> dailyData) {
        Map<LocalDate, HrvResult> results = new TreeMap<>();

        // Get user's sleep window from SettingsManager (same as RHR)
        int startHour = settingsManager.getSleepStartHour();
        int startMinute = settingsManager.getSleepStartMinute();
        int endHour = settingsManager.getSleepEndHour();
        int endMinute = settingsManager.getSleepEndMinute();

        int startMinutes = startHour * 60 + startMinute;
        int endMinutes = endHour * 60 + endMinute;

        AppLogger.d(TAG, "Calculating HRV with sleep window: " +
                formatTime(startMinutes) + " - " + formatTime(endMinutes));

        for (Map.Entry<LocalDate, List<HrvReading>> entry : dailyData.entrySet()) {
            LocalDate date = entry.getKey();
            List<HrvReading> readings = entry.getValue();

            HrvResult result = calculator.calculateDailyHRV(
                    readings, startMinutes, endMinutes);

            if (result != null) {
                results.put(date, result);
                historicalHRV.put(date, result.getHrvAvg());
                AppLogger.d(TAG, date + ": HRV = " + String.format("%.1f", result.getHrvAvg()) +
                        " ms (" + result.getSampleSize() + " readings)");
            } else {
                AppLogger.d(TAG, date + ": No valid HRV data in sleep window");
            }
        }

        return results;
    }

    private String formatTime(int totalMinutes) {
        int hours = totalMinutes / 60;
        int minutes = totalMinutes % 60;
        return String.format("%02d:%02d", hours, minutes);
    }
}