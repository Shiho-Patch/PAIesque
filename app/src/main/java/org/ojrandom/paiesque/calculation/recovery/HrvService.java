package org.ojrandom.paiesque.calculation.recovery;

import org.ojrandom.paiesque.data.models.HrvReading;
import org.ojrandom.paiesque.managers.SettingsManager;
import org.ojrandom.paiesque.data.repositories.DailyHrvRepository;
import org.ojrandom.paiesque.calculation.recovery.models.HrvResult;
import org.ojrandom.paiesque.logging.AppLogger;

import java.time.LocalDate;
import java.util.*;

public class HrvService {
    private static final String TAG = "HrvService";
    private final Map<LocalDate, Double> historicalHRV;
    private final SimpleHrvCalculator calculator;
    private final SettingsManager settingsManager;
    private final DailyHrvRepository hrvRepository;
    private final int deviceId;
    private final boolean isFullRecalculation;

    // EWMA state tracking
    private Double previousEwma7d = null;
    private Double previousEwma30d = null;
    private LocalDate lastProcessedDate = null;

    public HrvService(Map<LocalDate, Double> historicalHRV,
                      SettingsManager settingsManager,
                      DailyHrvRepository hrvRepository,
                      int deviceId,
                      boolean isFullRecalculation) {
        this.historicalHRV = historicalHRV != null ? new TreeMap<>(historicalHRV) : new TreeMap<>();
        this.calculator = new SimpleHrvCalculator();
        this.settingsManager = settingsManager;
        this.hrvRepository = hrvRepository;
        this.deviceId = deviceId;
        this.isFullRecalculation = isFullRecalculation;
    }

    public Map<LocalDate, HrvResult> calculateDailyHRV(Map<LocalDate, List<HrvReading>> dailyData) {

        AppLogger.i(TAG, String.format("deviceId=%d: Calculation mode: %s",
                deviceId, isFullRecalculation ? "FULL RECALCULATION" : "INCREMENTAL"));

        Map<LocalDate, HrvResult> results = new TreeMap<>();

        int startHour = settingsManager.getSleepStartHour();
        int startMinute = settingsManager.getSleepStartMinute();
        int endHour = settingsManager.getSleepEndHour();
        int endMinute = settingsManager.getSleepEndMinute();

        int startMinutes = startHour * 60 + startMinute;
        int endMinutes = endHour * 60 + endMinute;

        int acuteWindow = settingsManager.getRhrHrvAcuteWindow();
        int chronicWindow = settingsManager.getRhrHrvChronicWindow();

        double lambdaAcute = 2.0 / (acuteWindow + 1.0);
        double lambdaChronic = 2.0 / (chronicWindow + 1.0);

        // ========== STEP 1: Calculate daily HRV averages ==========
        Map<LocalDate, HrvResult> dailyResults = new HashMap<>();
        List<LocalDate> sortedDates = new ArrayList<>(dailyData.keySet());
        Collections.sort(sortedDates);

        for (LocalDate date : sortedDates) {
            List<HrvReading> readings = dailyData.get(date);
            HrvResult result = calculator.calculateDailyHRV(readings, startMinutes, endMinutes);

            if (result != null) {
                dailyResults.put(date, result);
            }
        }

        // ========== STEP 2: Store daily averages FIRST ==========
        if (!dailyResults.isEmpty() && hrvRepository != null) {
            hrvRepository.storeDailyHRVValues(dailyResults, deviceId);
        }

        // ========== STEP 3: Load COMPLETE historical data from database ==========
        TreeMap<LocalDate, Double> completeHistoricalHRV = hrvRepository.loadHistoricalHRV(deviceId);

        if (completeHistoricalHRV.isEmpty()) {
            AppLogger.d(TAG, "No historical HRV data available");
            return results;
        }

        // ========== STEP 4: Build EWMA state from ALL historical data ==========
        List<LocalDate> allHistoricalDates = new ArrayList<>(completeHistoricalHRV.keySet());
        Collections.sort(allHistoricalDates);

        // Reset EWMA state
        previousEwma7d = null;
        previousEwma30d = null;
        LocalDate lastDateWithData = null;

        int historicalCount = 0;

        for (LocalDate date : allHistoricalDates) {
            Double hrvValue = completeHistoricalHRV.get(date);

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

            lastDateWithData = date;
            lastProcessedDate = date;
            historicalCount++;
        }

        // ========== STEP 5: Update trend data for each day in the database ==========
        LocalDate startDate = allHistoricalDates.get(0);
        LocalDate endDate = allHistoricalDates.get(allHistoricalDates.size() - 1);

        List<LocalDate> continuousDateRange = new ArrayList<>();
        LocalDate current = startDate;
        while (!current.isAfter(endDate)) {
            continuousDateRange.add(current);
            current = current.plusDays(1);
        }

        // Reset EWMA state for recalculation
        previousEwma7d = null;
        previousEwma30d = null;
        int daysWithTrend = 0;

        for (LocalDate date : continuousDateRange) {
            Double hrvValue = completeHistoricalHRV.get(date);

            double ewma7d;
            double ewma30d;

            if (hrvValue != null) {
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

                previousEwma7d = ewma7d;
                previousEwma30d = ewma30d;
            } else {
                ewma7d = previousEwma7d != null ? previousEwma7d : 0;
                ewma30d = previousEwma30d != null ? previousEwma30d : 0;
            }

            double acwr = 0.0;
            if (previousEwma30d != null && previousEwma30d > 0 && previousEwma7d != null) {
                acwr = ewma7d / ewma30d;
                daysWithTrend++;
            }

            if (hrvRepository != null) {
                hrvRepository.updateHrvTrendData(deviceId, date, ewma7d, ewma30d, acwr);
            }

            if (dailyResults.containsKey(date)) {
                results.put(date, dailyResults.get(date));
            }
        }

        AppLogger.d(TAG, "HRV calculation complete: processed " + dailyResults.size() +
                " new days, updated trend for " + continuousDateRange.size() + " days");
        return results;
    }

    private String formatTime(int totalMinutes) {
        int hours = totalMinutes / 60;
        int minutes = totalMinutes % 60;
        return String.format("%02d:%02d", hours, minutes);
    }
}