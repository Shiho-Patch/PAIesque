package org.ojrandom.paiesque.ui.chart;

import android.content.Context;
import android.util.DisplayMetrics;

import org.ojrandom.paiesque.data.chart.ChartDataRepository;
import org.ojrandom.paiesque.logging.AppLogger;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Handles chart data calculations and processing
 * Separates business logic from UI
 */
public class ChartDataProcessor {
    private static final String TAG = "ChartDataProcessor";

    private static final int MIN_BAR_WIDTH = 15; // pixels

    /**
     * Calculate start date from end date and duration
     */
    public int calculateStartDate(int endDate, int duration) {
        LocalDate endLocalDate = intToLocalDate(endDate);
        LocalDate startLocalDate = endLocalDate.minusDays(duration - 1);
        return localDateToInt(startLocalDate);
    }

    /**
     * Calculate maximum number of bars that can fit on screen
     */
    public int calculateMaxBars(Context context) {
        int screenWidth = context.getResources().getDisplayMetrics().widthPixels;
        return screenWidth / MIN_BAR_WIDTH;
    }

    /**
     * Group data if too many days for display
     */
    public List<ChartDataRepository.TrimpDayData> groupDataIfNeeded(
            List<ChartDataRepository.TrimpDayData> data, int maxBars) {

        if (data.size() <= maxBars) {
            return data;
        }

        int groupSize = (int) Math.ceil((double) data.size() / maxBars);
        List<ChartDataRepository.TrimpDayData> grouped = new ArrayList<>();

        AppLogger.d(TAG, "Grouping " + data.size() + " days into groups of " + groupSize +
                " (max bars: " + maxBars + ")");

        for (int i = 0; i < data.size(); i += groupSize) {
            int end = Math.min(i + groupSize, data.size());
            List<ChartDataRepository.TrimpDayData> chunk = data.subList(i, end);

            // Calculate averages
            double totalTrimp = 0;
            double scoreLow = 0;
            double scoreModerate = 0;
            double scoreHigh = 0;
            double timeLow = 0;
            double timeModerate = 0;
            double timeHigh = 0;

            for (ChartDataRepository.TrimpDayData day : chunk) {
                totalTrimp += day.totalTrimp;
                scoreLow += day.scoreLow;
                scoreModerate += day.scoreModerate;
                scoreHigh += day.scoreHigh;
                timeLow += day.timeLowSeconds;
                timeModerate += day.timeModerateSeconds;
                timeHigh += day.timeHighSeconds;
            }

            int count = chunk.size();
            // Use first date in group as label
            ChartDataRepository.TrimpDayData avgDay = new ChartDataRepository.TrimpDayData(
                    chunk.get(0).date,
                    totalTrimp / count,
                    scoreLow / count,
                    scoreModerate / count,
                    scoreHigh / count,
                    timeLow / count,
                    timeModerate / count,
                    timeHigh / count
            );
            grouped.add(avgDay);
        }

        AppLogger.d(TAG, "Grouped " + data.size() + " days into " + grouped.size() + " groups");
        return grouped;
    }

    /**
     * Validate date range against available data
     */
    public boolean isValidRange(int startDate, int endDate, int minDate, int maxDate) {
        return startDate >= minDate && startDate <= maxDate &&
                endDate >= minDate && endDate <= maxDate &&
                startDate <= endDate;
    }

    /**
     * Get default range (last 30 days or max available)
     */
    public int[] getDefaultRange(int minDate, int maxDate) {
        int[] range = new int[2];
        range[0] = maxDate; // end date = latest
        range[1] = 30; // default duration

        // Adjust if not enough data
        int availableDays = daysBetween(intToLocalDate(minDate), intToLocalDate(maxDate)) + 1;
        if (range[1] > availableDays) {
            range[1] = availableDays;
        }

        return range;
    }

    // ========== PUBLIC HELPER METHODS ==========

    /**
     * Convert YYYYMMDD integer to LocalDate
     */
    public LocalDate intToLocalDate(int dateInt) {
        try {
            int year = dateInt / 10000;
            int month = (dateInt % 10000) / 100;
            int day = dateInt % 100;
            return LocalDate.of(year, month, day);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error parsing date: " + dateInt, e);
            return LocalDate.now();
        }
    }

    /**
     * Convert LocalDate to YYYYMMDD integer
     */
    public int localDateToInt(LocalDate date) {
        return date.getYear() * 10000 + date.getMonthValue() * 100 + date.getDayOfMonth();
    }

    /**
     * Calculate days between two dates
     */
    public int daysBetween(LocalDate start, LocalDate end) {
        return (int) java.time.temporal.ChronoUnit.DAYS.between(start, end);
    }
}