package org.ojrandom.paiesque.calculation.recovery;

import org.ojrandom.paiesque.data.models.HrvReading;
import org.ojrandom.paiesque.calculation.recovery.models.HrvResult;
import org.ojrandom.paiesque.logging.AppLogger;

import java.util.ArrayList;
import java.util.List;

/**
 * Simple calculator for daily HRV (average RMSSD during sleep window)
 * Follows same pattern as SimpleRHRCalculator
 */
public class SimpleHrvCalculator {
    private static final String TAG = "SimpleHrvCalculator";
    private static final int MIN_READINGS = 5;  // Minimum readings for valid HRV

    /**
     * Calculate daily HRV average from readings in sleep window
     * @param readings List of HRV readings for the day
     * @param windowStartMinutes Start of sleep window in minutes of day
     * @param windowEndMinutes End of sleep window in minutes of day
     * @return HrvResult with average and sample size, or null if insufficient data
     */
    public HrvResult calculateDailyHRV(List<HrvReading> readings,
                                       int windowStartMinutes, int windowEndMinutes) {

        List<Integer> validHRVs = new ArrayList<>();

        for (HrvReading reading : readings) {
            int minutesOfDay = reading.getMinutesOfDay();
            if (isInTimeWindow(minutesOfDay, windowStartMinutes, windowEndMinutes)) {
                validHRVs.add(reading.getHrvValue());
            }
        }

        if (validHRVs.size() < MIN_READINGS) {
            return null;
        }

        // Calculate average
        double sum = 0;
        for (int hrv : validHRVs) {
            sum += hrv;
        }
        double average = sum / validHRVs.size();

        // shows daily result
        // AppLogger.d(TAG, String.format("HRV: %.1f ms from %d readings", average, validHRVs.size()));

        return new HrvResult(average, validHRVs.size());
    }

    private boolean isInTimeWindow(int minutesOfDay, int windowStart, int windowEnd) {
        if (windowStart <= windowEnd) {
            return minutesOfDay >= windowStart && minutesOfDay <= windowEnd;
        } else {
            return minutesOfDay >= windowStart || minutesOfDay <= windowEnd;
        }
    }

    private String formatTime(int totalMinutes) {
        int hours = totalMinutes / 60;
        int minutes = totalMinutes % 60;
        return String.format("%02d:%02d", hours, minutes);
    }
}