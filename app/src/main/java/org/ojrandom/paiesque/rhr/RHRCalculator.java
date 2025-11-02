package org.ojrandom.paiesque.rhr;

import android.content.Context;
import android.util.Log;

import org.ojrandom.paiesque.AndroidLogger;
import org.ojrandom.paiesque.Logger;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * A calculator for estimating Resting Heart Rate (RHR) from raw, timestamped heart rate data.
 * Uses strategy pattern for different RHR calculation algorithms.
 */
public class RHRCalculator {
    // Configuration constants
    private static final int MIN_SLEEP_DURATION_SECONDS = 3 * 60 * 60; // 3 hours
    private static final int LARGE_DATASET_THRESHOLD = 20000;
    private static final int SAMPLE_SIZE = 5000;
    private static final int HISTORICAL_LOOKBACK_DAYS = 30;
    private static final int PERSONALIZED_RANGE_BUFFER = 15;
    private static final int ABSOLUTE_MIN_HR = 30;
    private static final int ABSOLUTE_MAX_HR = 120;

    // Cached sleep time values
    private final int sleepStartHour;
    private final int sleepStartMinute;
    private final int sleepEndHour;
    private final int sleepEndMinute;
    private final int sleepStartTotalMinutes;
    private final int sleepEndTotalMinutes;

    private final SleepSettingsProvider sleepSettingsProvider;
    private final Logger logger;
    private final Map<LocalDate, Integer> historicalRHR;

    /**
     * Primary constructor with historical RHR data
     */
    public RHRCalculator(SleepSettingsProvider sleepSettingsProvider, Logger logger, Map<LocalDate, Integer> historicalRHR) {
        this.sleepSettingsProvider = sleepSettingsProvider;
        this.logger = logger;
        this.historicalRHR = historicalRHR != null ? new TreeMap<>(historicalRHR) : new TreeMap<>();

        // Initialize sleep times
        this.sleepStartHour = sleepSettingsProvider.getSleepStartHour();
        this.sleepStartMinute = sleepSettingsProvider.getSleepStartMinute();
        this.sleepEndHour = sleepSettingsProvider.getSleepEndHour();
        this.sleepEndMinute = sleepSettingsProvider.getSleepEndMinute();

        // Pre-calculate total minutes for faster comparison
        this.sleepStartTotalMinutes = sleepStartHour * 60 + sleepStartMinute;
        this.sleepEndTotalMinutes = sleepEndHour * 60 + sleepEndMinute;

        logger.debug("RHRCalculator", "Initialized with " + this.historicalRHR.size() + " historical RHR readings");
    }

    // Updated constructor to properly pass Context to DefaultSleepSettingsProvider
    public RHRCalculator(Context context, Map<LocalDate, Integer> historicalRHR) {
        this(new DefaultSleepSettingsProvider(context), new AndroidLogger(), historicalRHR);
    }

    public boolean isRHRCandidate(int hr, HistoricalBaseline baseline) {
        // Use baseline.personalizedMax instead of hardcoded 100
        return hr <= baseline.personalizedMax; // Only upper bound check using personalized baseline
    }

    public boolean isPlausibleRHR(int rhr, HistoricalBaseline baseline) {
        if (rhr <= 0) return false;

        // Only check upper bounds - lower values are valid for RHR
        boolean reasonableUpperBound = rhr <= baseline.maxExpected;
        boolean reasonableDeviation = rhr <= (baseline.median + 20); // Allow lower values

        return reasonableUpperBound && reasonableDeviation;
    }

    /**
     * Calculate baseline from historical RHR data with smart defaults
     */
    public HistoricalBaseline calculateHistoricalBaseline() {
        if (historicalRHR.isEmpty()) {
            return calculateAdaptiveDefaultBaseline();
        }

        List<Integer> recentRHR = getRecentRHR(HISTORICAL_LOOKBACK_DAYS);
        if (recentRHR.isEmpty()) {
            recentRHR = new ArrayList<>(historicalRHR.values());
        }

        Collections.sort(recentRHR);

        int median = recentRHR.get(recentRHR.size() / 2);
        int lowerQuartile = recentRHR.get(recentRHR.size() / 4);
        int upperQuartile = recentRHR.get(recentRHR.size() * 3 / 4);

        // Calculate IQR-based ranges - only meaningful upper bounds
        int iqr = upperQuartile - lowerQuartile;
        int minExpected = 30; // Absolute minimum for any human
        int maxExpected = Math.min(120, upperQuartile + iqr); // Reasonable upper bound

        // Personalized range - only upper bound matters
        int personalizedMin = 30;
        int personalizedMax = Math.min(120, median + 20);

        return new HistoricalBaseline(median, iqr, minExpected, maxExpected, personalizedMin, personalizedMax);
    }

    private HistoricalBaseline calculateAdaptiveDefaultBaseline() {
        int defaultMedian = 65;
        int defaultIQR = 15;
        int defaultMinExpected = 30; // Very low minimum to include athletes
        int defaultMaxExpected = 100; // Reasonable upper bound
        int defaultPersonalizedMin = 30;
        int defaultPersonalizedMax = 90;

        logger.debug("RHRCalculator", "Using adaptive default baseline: " + defaultMinExpected + "-" + defaultMaxExpected + " bpm");

        return new HistoricalBaseline(defaultMedian, defaultIQR, defaultMinExpected, defaultMaxExpected,
                defaultPersonalizedMin, defaultPersonalizedMax);
    }

    private List<Integer> getRecentRHR(int days) {
        LocalDate cutoff = LocalDate.now().minusDays(days);
        return historicalRHR.entrySet().stream()
                .filter(entry -> !entry.getKey().isBefore(cutoff))
                .map(Map.Entry::getValue)
                .collect(java.util.stream.Collectors.toList());
    }

    // ========== UTILITY METHODS ==========

    public int getMedian(List<Integer> values) {
        if (values.isEmpty()) return -1;
        List<Integer> sorted = new ArrayList<>(values);
        Collections.sort(sorted);
        return sorted.get(sorted.size() / 2);
    }

    public boolean isValidSleepTimeConfiguration() {
        return isValidSleepTimeConfiguration(sleepStartHour, sleepStartMinute, sleepEndHour, sleepEndMinute);
    }

    public boolean isValidSleepTimeConfiguration(int startHour, int startMinute, int endHour, int endMinute) {
        if (startHour == endHour && startMinute == endMinute) {
            return false;
        }

        int startTotalMinutes = startHour * 60 + startMinute;
        int endTotalMinutes = endHour * 60 + endMinute;
        int durationMinutes;

        if (startTotalMinutes > endTotalMinutes) {
            durationMinutes = (24 * 60 - startTotalMinutes) + endTotalMinutes;
        } else {
            durationMinutes = endTotalMinutes - startTotalMinutes;
        }

        return durationMinutes >= 180; // 3 hours minimum
    }

    /**
     * Calculate robust minimum that represents sustainable RHR
     */
    public int calculateRobustMinimum(List<Integer> sortedHRs, String strategy, boolean isSleepData) {
        if (sortedHRs.isEmpty()) {
            Log.d("RHRCalculator", strategy + ": No data for RHR calculation");
            return -1;
        }

        Collections.sort(sortedHRs);
        int absoluteMin = sortedHRs.get(0);

        // Basic data sufficiency check
        if (sortedHRs.size() < 5) {
            Log.d("RHRCalculator", strategy + ": Insufficient data (" + sortedHRs.size() + " values), using min: " + absoluteMin);
            return absoluteMin;
        }

        // Calculate validation metrics
        RHRValidationMetrics metrics = calculateRHRValidationMetrics(sortedHRs, absoluteMin);

        Log.d("RHRCalculator", String.format(
                "%s Validation: Min=%d, 5thPctl=%d, Gap=%d, LowCluster=%d values (%.1f%%)",
                strategy, absoluteMin, metrics.fifthPercentile, metrics.gapToFifthPercentile,
                metrics.lowClusterSize, metrics.lowClusterRatio * 100
        ));

        // Apply medical-grade inspired validation rules
        if (isSleepData) {
            return validateSleepRHR(metrics, absoluteMin, strategy);
        } else {
            return validateAwakeRHR(metrics, absoluteMin, strategy);
        }
    }

    /**
     * Calculate enhanced RHR for pre-grouped data (without baseline parameter)
     */
    public Map<LocalDate, RhrResult> calculateEnhancedDailyRHRFromGroupedData(
            Map<LocalDate, List<Map<String, String>>> dailyData) {

        // Just call the existing method - baseline will be calculated internally by strategies
        return calculateEnhancedDailyRHRFromGroupedData(dailyData, null);
    }

    private RHRValidationMetrics calculateRHRValidationMetrics(List<Integer> sortedHRs, int candidateMin) {
        RHRValidationMetrics metrics = new RHRValidationMetrics();
        metrics.candidateMin = candidateMin;

        // Calculate 5th percentile
        int fifthPercentileIndex = Math.max(1, sortedHRs.size() * 5 / 100);
        metrics.fifthPercentile = sortedHRs.get(fifthPercentileIndex);
        metrics.gapToFifthPercentile = metrics.fifthPercentile - candidateMin;

        // Count values in low cluster (within 2 bpm of candidate)
        metrics.lowClusterSize = 0;
        metrics.lowClusterMax = candidateMin + 2;

        for (int hr : sortedHRs) {
            if (hr <= metrics.lowClusterMax) {
                metrics.lowClusterSize++;
            } else {
                break; // Sorted list, break early
            }
        }

        metrics.lowClusterRatio = (double) metrics.lowClusterSize / sortedHRs.size();
        return metrics;
    }

    private int validateSleepRHR(RHRValidationMetrics metrics, int absoluteMin, String strategy) {
        boolean isValidSleepRHR =
                metrics.lowClusterSize >= 2 &&
                        metrics.gapToFifthPercentile <= 6 &&
                        metrics.lowClusterRatio >= 0.03;

        if (isValidSleepRHR) {
            Log.d("RHRCalculator", "✅ " + strategy + ": Valid sleep RHR " + absoluteMin + " bpm (cluster: " +
                    metrics.lowClusterSize + " values)");
            return absoluteMin;
        } else {
            Log.d("RHRCalculator", "⚠️ " + strategy + ": Sleep RHR validation failed, using 5th percentile: " +
                    metrics.fifthPercentile + " bpm");
            return metrics.fifthPercentile;
        }
    }

    private int validateAwakeRHR(RHRValidationMetrics metrics, int absoluteMin, String strategy) {
        boolean isValidAwakeRHR =
                metrics.lowClusterSize >= 4 &&
                        metrics.gapToFifthPercentile <= 4 &&
                        metrics.lowClusterRatio >= 0.05;

        if (isValidAwakeRHR) {
            Log.d("RHRCalculator", "✅ " + strategy + ": Valid awake RHR " + absoluteMin + " bpm (cluster: " +
                    metrics.lowClusterSize + " values)");
            return absoluteMin;
        } else {
            Log.d("RHRCalculator", "⚠️ " + strategy + ": Awake RHR validation failed, using 5th percentile: " +
                    metrics.fifthPercentile + " bpm");
            return metrics.fifthPercentile;
        }
    }

    public int getSleepStartTotalMinutes() {
        return sleepStartTotalMinutes;
    }

    public int getSleepEndTotalMinutes() {
        return sleepEndTotalMinutes;
    }

    /**
     * Calculate enhanced RHR for pre-grouped data with pre-calculated baseline
     */
    public Map<LocalDate, RhrResult> calculateEnhancedDailyRHRFromGroupedData(
            Map<LocalDate, List<Map<String, String>>> dailyData,
            HistoricalBaseline baseline) {

        Map<LocalDate, RhrResult> dailyRHR = new TreeMap<>();
        RHRStrategyManager strategyManager = new RHRStrategyManager(this);

        Log.d("RHRCalculator", "Starting enhanced daily RHR calculation from pre-grouped data");

        Log.d("RHRCalculator", "Processing " + dailyData.size() + " pre-grouped days of data");

        for (Map.Entry<LocalDate, List<Map<String, String>>> entry : dailyData.entrySet()) {
            LocalDate date = entry.getKey();
            List<Map<String, String>> dayData = entry.getValue();

            if (dayData.size() < 50) {
                Log.d("RHRCalculator", "Skipping " + date + " - insufficient data: " + dayData.size() + " readings");
                continue;
            }

            // Use simplified strategy manager - baseline is now calculated internally
            RhrResult result = strategyManager.calculateBestRHR(dayData, date);

            if (result != null) {
                dailyRHR.put(date, result);
                Log.d("RHRCalculator", date + ": " + result.getStrategyUsed() +
                        " RHR = " + result.getRhrValue() + " bpm (samples: " + result.getSampleSize() + ")");
            } else {
                Log.d("RHRCalculator", date + ": No reliable RHR calculated");
            }
        }

        Log.d("RHRCalculator", "Enhanced daily RHR calculation completed: " +
                dailyRHR.size() + " valid days out of " + dailyData.size());
        return dailyRHR;
    }

    private static class RHRValidationMetrics {
        int candidateMin;
        int fifthPercentile;
        int gapToFifthPercentile;
        int lowClusterSize;
        int lowClusterMax;
        double lowClusterRatio;
    }
}