package org.ojrandom.paiesque.hrv;

import org.ojrandom.paiesque.data.HrvReading;
import org.ojrandom.paiesque.data.SettingsManager;
import org.ojrandom.paiesque.data.repositories.DailyHrvRepository;
import org.ojrandom.paiesque.logging.AppLogger;

import java.time.LocalDate;
import java.util.*;

/**
 * Service for calculating daily HRV values
 * Follows same pattern as RHRService
 */
public class HrvService {
    private static final String TAG = "HrvService";
    private final Map<LocalDate, Double> historicalHRV;
    private final SimpleHrvCalculator calculator;
    private final SettingsManager settingsManager;
    private final DailyHrvRepository hrvRepository;
    private final int deviceId;  // ADD THIS FIELD

    // EWMA state tracking
    private Double previousEwma7d = null;
    private Double previousEwma30d = null;
    private LocalDate lastProcessedDate = null;

    // UPDATE CONSTRUCTOR to accept deviceId
    public HrvService(Map<LocalDate, Double> historicalHRV,
                      SettingsManager settingsManager,
                      DailyHrvRepository hrvRepository,
                      int deviceId) {  // ADD PARAMETER
        this.historicalHRV = historicalHRV != null ? new TreeMap<>(historicalHRV) : new TreeMap<>();
        this.calculator = new SimpleHrvCalculator();
        this.settingsManager = settingsManager;
        this.hrvRepository = hrvRepository;
        this.deviceId = deviceId;  // STORE IT
    }

    public Map<LocalDate, HrvResult> calculateDailyHRV(Map<LocalDate, List<HrvReading>> dailyData) {
        Map<LocalDate, HrvResult> results = new TreeMap<>();

        // Get user's sleep window from SettingsManager (same as RHR)
        int startHour = settingsManager.getSleepStartHour();
        int startMinute = settingsManager.getSleepStartMinute();
        int endHour = settingsManager.getSleepEndHour();
        int endMinute = settingsManager.getSleepEndMinute();

        int startMinutes = startHour * 60 + startMinute;
        int endMinutes = endHour * 60 + endMinute;

        // Get window sizes for EWMA
        int acuteWindow = settingsManager.getRhrHrvAcuteWindow();
        int chronicWindow = settingsManager.getRhrHrvChronicWindow();

        AppLogger.d(TAG, "Calculating HRV with sleep window: " +
                formatTime(startMinutes) + " - " + formatTime(endMinutes));
        AppLogger.d(TAG, "EWMA windows: acute=" + acuteWindow + " days, chronic=" + chronicWindow + " days");

        // Calculate EWMA lambdas
        double lambdaAcute = 2.0 / (acuteWindow + 1.0);
        double lambdaChronic = 2.0 / (chronicWindow + 1.0);

        AppLogger.d(TAG, "EWMA lambdas: acute λ=" + String.format("%.3f", lambdaAcute) +
                ", chronic λ=" + String.format("%.3f", lambdaChronic));

        // ========== STEP 1: Build EWMA state using ALL historical data ==========
        List<LocalDate> allHistoricalDates = new ArrayList<>(historicalHRV.keySet());
        Collections.sort(allHistoricalDates);

        AppLogger.d(TAG, "Building EWMA state from " + allHistoricalDates.size() + " historical days");

        // Reset EWMA state before building
        previousEwma7d = null;
        previousEwma30d = null;
        lastProcessedDate = null;

        // Process all historical dates in order - no gap checks, just continuous EWMA
        for (LocalDate date : allHistoricalDates) {
            Double hrvValue = historicalHRV.get(date);
            if (hrvValue == null) continue;

            // 7-day EWMA
            if (previousEwma7d == null) {
                previousEwma7d = hrvValue;
            } else {
                previousEwma7d = (hrvValue * lambdaAcute) + (previousEwma7d * (1 - lambdaAcute));
            }

            // 30-day EWMA
            if (previousEwma30d == null) {
                previousEwma30d = hrvValue;
            } else {
                previousEwma30d = (hrvValue * lambdaChronic) + (previousEwma30d * (1 - lambdaChronic));
            }

            lastProcessedDate = date;
        }

        AppLogger.d(TAG, String.format("EWMA state built. Final values: 7d=%.1f, 30d=%.1f",
                previousEwma7d, previousEwma30d));

        // Sort new dates to ensure correct processing order
        List<LocalDate> sortedDates = new ArrayList<>(dailyData.keySet());
        Collections.sort(sortedDates);

        // ========== STEP 2: Calculate and store daily HRV values (with NULL trends) ==========
        Map<LocalDate, HrvResult> dailyResults = new HashMap<>();

        for (LocalDate date : sortedDates) {
            List<HrvReading> readings = dailyData.get(date);

            HrvResult result = calculator.calculateDailyHRV(
                    readings, startMinutes, endMinutes);

            if (result != null) {
                dailyResults.put(date, result);
                // Store in historical map for EWMA calculation
                historicalHRV.put(date, result.getHrvAvg());
                AppLogger.d(TAG, "Calculated HRV for " + date + ": " +
                        String.format("%.1f", result.getHrvAvg()) + " ms from " +
                        result.getSampleSize() + " readings");
            } else {
                AppLogger.d(TAG, date + ": No valid HRV data in sleep window");
            }
        }

        // Store all daily values first (with NULL trends)
        if (!dailyResults.isEmpty() && hrvRepository != null) {
            hrvRepository.storeDailyHRVValues(dailyResults, deviceId);
            AppLogger.d(TAG, "Stored " + dailyResults.size() + " daily HRV values (with NULL trends)");
        }

        // ========== STEP 3: Calculate and update trend data for each new day ==========
        // Continue from the historical EWMA state we built
        int daysWithTrend = 0;

        for (LocalDate date : sortedDates) {
            HrvResult result = dailyResults.get(date);
            if (result == null) continue;

            double hrvValue = result.getHrvAvg();

            // 7-day EWMA - always use the formula, no gap checks needed
            double ewma7d;
            if (previousEwma7d == null) {
                ewma7d = hrvValue;
            } else {
                ewma7d = (hrvValue * lambdaAcute) + (previousEwma7d * (1 - lambdaAcute));
            }

            // 30-day EWMA
            double ewma30d;
            if (previousEwma30d == null) {
                ewma30d = hrvValue;
            } else {
                ewma30d = (hrvValue * lambdaChronic) + (previousEwma30d * (1 - lambdaChronic));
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
            if (hrvRepository != null) {
                hrvRepository.updateHrvTrendData(deviceId, date, ewma7d, ewma30d, acwr);
                AppLogger.d(TAG, String.format("Updated HRV trend for %s: 7d=%.1f, 30d=%.1f, acwr=%.2f",
                        date, ewma7d, ewma30d, acwr));
            }

            results.put(date, result);
        }

        AppLogger.d(TAG, "HRV calculation complete: processed " + dailyResults.size() +
                " days, trend data for " + daysWithTrend + " days");
        return results;
    }

    private String formatTime(int totalMinutes) {
        int hours = totalMinutes / 60;
        int minutes = totalMinutes % 60;
        return String.format("%02d:%02d", hours, minutes);
    }
}