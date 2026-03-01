package org.ojrandom.paiesque.hrv;

import org.ojrandom.paiesque.data.HrvReading;
import org.ojrandom.paiesque.data.SettingsManager;
import org.ojrandom.paiesque.data.repositories.DailyHrvRepository;
import org.ojrandom.paiesque.logging.AppLogger;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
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
    private final int deviceId;

    // EWMA state tracking
    private Double previousEwma7d = null;
    private Double previousEwma30d = null;
    private LocalDate lastProcessedDate = null;

    public HrvService(Map<LocalDate, Double> historicalHRV,
                      SettingsManager settingsManager,
                      DailyHrvRepository hrvRepository,
                      int deviceId) {
        this.historicalHRV = historicalHRV != null ? new TreeMap<>(historicalHRV) : new TreeMap<>();
        this.calculator = new SimpleHrvCalculator();
        this.settingsManager = settingsManager;
        this.hrvRepository = hrvRepository;
        this.deviceId = deviceId;

        // Log historical data summary
        AppLogger.d(TAG, "=== HrvService Initialized ===");
        AppLogger.d(TAG, "Device ID: " + deviceId);
        AppLogger.d(TAG, "Historical HRV records: " + this.historicalHRV.size());

        if (!this.historicalHRV.isEmpty()) {
            LocalDate first = ((TreeMap<LocalDate, Double>) this.historicalHRV).firstKey();
            LocalDate last = ((TreeMap<LocalDate, Double>) this.historicalHRV).lastKey();
            AppLogger.d(TAG, String.format("Historical range: %s to %s", first, last));
            AppLogger.d(TAG, String.format("First value: %.1f, Last value: %.1f",
                    this.historicalHRV.get(first), this.historicalHRV.get(last)));
        }
    }

    public Map<LocalDate, HrvResult> calculateDailyHRV(Map<LocalDate, List<HrvReading>> dailyData) {
        Map<LocalDate, HrvResult> results = new TreeMap<>();

        // Get user's sleep window from SettingsManager
        int startHour = settingsManager.getSleepStartHour();
        int startMinute = settingsManager.getSleepStartMinute();
        int endHour = settingsManager.getSleepEndHour();
        int endMinute = settingsManager.getSleepEndMinute();

        int startMinutes = startHour * 60 + startMinute;
        int endMinutes = endHour * 60 + endMinute;

        // Get window sizes for EWMA
        int acuteWindow = settingsManager.getRhrHrvAcuteWindow();
        int chronicWindow = settingsManager.getRhrHrvChronicWindow();

        AppLogger.d(TAG, "=== Starting HRV Calculation ===");
        AppLogger.d(TAG, "Sleep window: " + formatTime(startMinutes) + " - " + formatTime(endMinutes));
        AppLogger.d(TAG, "EWMA windows: acute=" + acuteWindow + " days, chronic=" + chronicWindow + " days");

        // Calculate EWMA lambdas
        double lambdaAcute = 2.0 / (acuteWindow + 1.0);
        double lambdaChronic = 2.0 / (chronicWindow + 1.0);

        AppLogger.d(TAG, String.format("EWMA lambdas: acute λ=%.4f (2/%d), chronic λ=%.4f (2/%d)",
                lambdaAcute, acuteWindow + 1, lambdaChronic, chronicWindow + 1));

        // ========== STEP 1: Calculate daily HRV averages ==========
        Map<LocalDate, HrvResult> dailyResults = new HashMap<>();
        List<LocalDate> sortedDates = new ArrayList<>(dailyData.keySet());
        Collections.sort(sortedDates);

        AppLogger.d(TAG, "Calculating daily averages for " + sortedDates.size() + " days");

        for (LocalDate date : sortedDates) {
            List<HrvReading> readings = dailyData.get(date);
            HrvResult result = calculator.calculateDailyHRV(readings, startMinutes, endMinutes);

            if (result != null) {
                dailyResults.put(date, result);
                AppLogger.d(TAG, String.format("Calculated HRV for %s: %.1f ms from %d readings",
                        date, result.getHrvAvg(), result.getSampleSize()));
            } else {
                AppLogger.d(TAG, date + ": No valid HRV data in sleep window");
            }
        }

        // ========== STEP 2: Store daily averages FIRST (with NULL trends) ==========
        if (!dailyResults.isEmpty() && hrvRepository != null) {
            hrvRepository.storeDailyHRVValues(dailyResults, deviceId);
            AppLogger.d(TAG, "Stored " + dailyResults.size() + " daily HRV averages");
        }

        // ========== STEP 3: Load COMPLETE historical data from database ==========
        // This now includes both old data AND the newly stored daily averages
        TreeMap<LocalDate, Double> completeHistoricalHRV = hrvRepository.loadHistoricalHRV(deviceId);
        AppLogger.d(TAG, "Loaded " + completeHistoricalHRV.size() + " historical records from database for EWMA calculation");

        // DEBUG: Log sample of loaded values
        AppLogger.d(TAG, "=== SAMPLE OF HISTORICAL HRV VALUES FROM DATABASE ===");
        int sampleCount = 0;
        for (Map.Entry<LocalDate, Double> entry : completeHistoricalHRV.entrySet()) {
            if (sampleCount < 10) {
                AppLogger.d(TAG, String.format("  %s: %.2f", entry.getKey(), entry.getValue()));
                sampleCount++;
            } else {
                break;
            }
        }

        // Calculate min, max, avg of loaded values
        if (!completeHistoricalHRV.isEmpty()) {
            double min = Double.MAX_VALUE;
            double max = 0;
            double sum = 0;
            LocalDate minDate = null;
            LocalDate maxDate = null;

            for (Map.Entry<LocalDate, Double> entry : completeHistoricalHRV.entrySet()) {
                double val = entry.getValue();
                LocalDate date = entry.getKey();
                sum += val;

                if (val < min) {
                    min = val;
                    minDate = date;
                }
                if (val > max) {
                    max = val;
                    maxDate = date;
                }
            }
            double avg = sum / completeHistoricalHRV.size();
            AppLogger.d(TAG, String.format("Historical HRV stats - min: %.2f on %s, max: %.2f on %s, avg: %.2f, count: %d",
                    min, minDate, max, maxDate, avg, completeHistoricalHRV.size()));
        }

        if (completeHistoricalHRV.isEmpty()) {
            AppLogger.d(TAG, "No historical data available, returning empty results");
            return results;
        }

        // ========== STEP 4: Build EWMA state from ALL historical data with gap handling ==========
        List<LocalDate> allHistoricalDates = new ArrayList<>(completeHistoricalHRV.keySet());
        Collections.sort(allHistoricalDates);

        // Reset EWMA state
        previousEwma7d = null;
        previousEwma30d = null;
        LocalDate lastDateWithData = null;

        AppLogger.d(TAG, "Building EWMA state from " + allHistoricalDates.size() + " database records");

        int historicalCount = 0;
        int gapDays = 0;

        for (LocalDate date : allHistoricalDates) {
            Double hrvValue = completeHistoricalHRV.get(date);

            // Check for gaps since last data point
            if (lastDateWithData != null) {
                long daysBetween = ChronoUnit.DAYS.between(lastDateWithData, date);
                if (daysBetween > 1) {
                    gapDays += daysBetween - 1;
                    AppLogger.d(TAG, String.format("Gap detected: %d days between %s and %s",
                            daysBetween - 1, lastDateWithData, date));
                    // For EWMA, we simply don't update during gaps
                    // The next update will automatically account for the time gap
                }
            }

            if (historicalCount < 10) { // Increased from 3 to see more values
                AppLogger.d(TAG, String.format("EWMA input[%d]: %s = %.1f",
                        historicalCount, date, hrvValue));
            }

            // 7-day EWMA - only update when we have data
            if (previousEwma7d == null) {
                previousEwma7d = hrvValue;
                AppLogger.d(TAG, String.format("Init 7d at %s: %.1f", date, previousEwma7d));
            } else {
                double oldEwma7d = previousEwma7d;
                previousEwma7d = (hrvValue * lambdaAcute) + (previousEwma7d * (1 - lambdaAcute));
                AppLogger.d(TAG, String.format("Update 7d at %s: old=%.1f, new=%.1f, daily=%.1f",
                        date, oldEwma7d, previousEwma7d, hrvValue));
            }

            // 30-day EWMA - only update when we have data
            if (previousEwma30d == null) {
                previousEwma30d = hrvValue;
                AppLogger.d(TAG, String.format("Init 30d at %s: %.1f", date, previousEwma30d));
            } else {
                double oldEwma30d = previousEwma30d;
                previousEwma30d = (hrvValue * lambdaChronic) + (previousEwma30d * (1 - lambdaChronic));
                AppLogger.d(TAG, String.format("Update 30d at %s: old=%.1f, new=%.1f, daily=%.1f",
                        date, oldEwma30d, previousEwma30d, hrvValue));
            }

            lastDateWithData = date;
            lastProcessedDate = date;
            historicalCount++;
        }

        AppLogger.d(TAG, String.format("EWMA state built. Processed %d days with data, %d gap days",
                historicalCount, gapDays));
        AppLogger.d(TAG, String.format("Final values after history: 7d=%.1f, 30d=%.1f",
                previousEwma7d, previousEwma30d));

        // ========== STEP 5: Update trend data for each day in the database ==========
        // This includes both days with data and days without (keeping EWMA values)
        LocalDate startDate = allHistoricalDates.get(0);
        LocalDate endDate = allHistoricalDates.get(allHistoricalDates.size() - 1);

        // Create a continuous date range from start to end
        List<LocalDate> continuousDateRange = new ArrayList<>();
        LocalDate current = startDate;
        while (!current.isAfter(endDate)) {
            continuousDateRange.add(current);
            current = current.plusDays(1);
        }

        AppLogger.d(TAG, "Updating trend data for " + continuousDateRange.size() + " days (including gaps)");

        // Reset EWMA state for recalculation
        previousEwma7d = null;
        previousEwma30d = null;
        int daysWithTrend = 0;

        for (LocalDate date : continuousDateRange) {
            Double hrvValue = completeHistoricalHRV.get(date);

            // Calculate EWMA for this date
            double ewma7d;
            double ewma30d;

            if (hrvValue != null) {
                // Day WITH data - update EWMA
                if (previousEwma7d == null) {
                    ewma7d = hrvValue;
                } else {
                    ewma7d = (hrvValue * lambdaAcute) + (previousEwma7d * (1 - lambdaAcute));
                }

                if (previousEwma30d == null) {
                    ewma30d = hrvValue;
                } else {
                    ewma30d = (hrvValue * lambdaChronic) + (previousEwma30d * (1 - lambdaChronic));
                }

                // Update state for next day
                previousEwma7d = ewma7d;
                previousEwma30d = ewma30d;
            } else {
                // Day WITHOUT data - keep previous EWMA values (no update)
                ewma7d = previousEwma7d != null ? previousEwma7d : 0;
                ewma30d = previousEwma30d != null ? previousEwma30d : 0;
                // State remains unchanged
            }

            // Calculate ACWR
            double acwr = 0.0;
            if (previousEwma30d != null && previousEwma30d > 0 && previousEwma7d != null) {
                acwr = ewma7d / ewma30d;
                daysWithTrend++;
            }

            // Update trend data in repository
            if (hrvRepository != null) {
                hrvRepository.updateHrvTrendData(deviceId, date, ewma7d, ewma30d, acwr);

                // Log only for dates that were in the original request or for debugging
                if (dailyResults.containsKey(date) || date.equals(endDate)) {
                    AppLogger.d(TAG, String.format("Updated HRV trend for %s: 7d=%.1f, 30d=%.1f, acwr=%.2f%s",
                            date, ewma7d, ewma30d, acwr,
                            hrvValue == null ? " (no data, EWMA unchanged)" : ""));
                }
            }

            if (dailyResults.containsKey(date)) {
                results.put(date, dailyResults.get(date));
            }
        }

        AppLogger.d(TAG, "=== HRV Calculation Complete ===");
        AppLogger.d(TAG, String.format("Processed %d days with new data, updated trend data for %d days in range",
                dailyResults.size(), continuousDateRange.size()));
        AppLogger.d(TAG, String.format("Final EWMA values: 7d=%.1f, 30d=%.1f",
                previousEwma7d, previousEwma30d));

        return results;
    }

    private String formatTime(int totalMinutes) {
        int hours = totalMinutes / 60;
        int minutes = totalMinutes % 60;
        return String.format("%02d:%02d", hours, minutes);
    }
}