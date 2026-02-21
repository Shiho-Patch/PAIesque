package org.ojrandom.paiesque.chart;

import android.content.Context;
import android.util.DisplayMetrics;

import org.ojrandom.paiesque.chart.ChartDataRepository;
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

    private static final int MIN_BAR_WIDTH = 15; // pixels - minimum readable bar width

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
     * Determine grouping factor based on total days and screen width
     * @param totalDays Number of days in selected range
     * @param maxBars Maximum bars that can fit on screen
     * @param chartAreaWidth Available width for chart area
     * @return Number of days to group together
     */
    public int determineGroupSize(int totalDays, int maxBars, int chartAreaWidth) {
        if (totalDays <= maxBars) return 1;

        int groupSize = 1;
        while (true) {
            int numGroups = (int) Math.ceil((double) totalDays / groupSize);
            float barWidth = (float) chartAreaWidth / numGroups;
            float barSpacing = Math.max(2, barWidth * 0.1f);
            float actualBarWidth = barWidth - barSpacing;

            if (actualBarWidth >= MIN_BAR_WIDTH) {
                AppLogger.d(TAG, "determineGroupSize: totalDays=" + totalDays +
                        ", groupSize=" + groupSize + ", numGroups=" + numGroups +
                        ", barWidth=" + actualBarWidth);
                break;
            }
            groupSize++;
        }
        return groupSize;
    }

    /**
     * Group TRIMP data by specified group size
     */
    public List<ChartDataRepository.TrimpDayData> groupTrimpData(
            List<ChartDataRepository.TrimpDayData> data, int groupSize) {

        if (data == null || data.isEmpty() || groupSize <= 1) return data;

        List<ChartDataRepository.TrimpDayData> grouped = new ArrayList<>();

        for (int i = 0; i < data.size(); i += groupSize) {
            int end = Math.min(i + groupSize, data.size());
            List<ChartDataRepository.TrimpDayData> chunk = data.subList(i, end);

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

        AppLogger.d(TAG, "groupTrimpData: " + data.size() + " days -> " + grouped.size() + " groups");
        return grouped;
    }

    /**
     * Group RHR data by specified group size
     */
    public List<ChartDataRepository.RhrDayData> groupRhrData(
            List<ChartDataRepository.RhrDayData> data, int groupSize, List<LocalDate> allDates) {

        if (data == null || data.isEmpty() || groupSize <= 1) return data;

        List<ChartDataRepository.RhrDayData> grouped = new ArrayList<>();

        for (int i = 0; i < data.size(); i += groupSize) {
            int end = Math.min(i + groupSize, data.size());
            List<ChartDataRepository.RhrDayData> chunk = data.subList(i, end);

            double sum = 0;
            for (ChartDataRepository.RhrDayData day : chunk) {
                sum += day.rhrValue;
            }

            int count = chunk.size();
            int avgValue = (int) Math.round(sum / count);

            grouped.add(new ChartDataRepository.RhrDayData(
                    chunk.get(0).date, avgValue));
        }

        AppLogger.d(TAG, "groupRhrData: " + data.size() + " days -> " + grouped.size() + " groups");
        return grouped;
    }

    /**
     * Group HRV data by specified group size
     */
    public List<ChartDataRepository.HrvDayData> groupHrvData(
            List<ChartDataRepository.HrvDayData> data, int groupSize, List<LocalDate> allDates) {

        if (data == null || data.isEmpty() || groupSize <= 1) return data;

        List<ChartDataRepository.HrvDayData> grouped = new ArrayList<>();

        for (int i = 0; i < data.size(); i += groupSize) {
            int end = Math.min(i + groupSize, data.size());
            List<ChartDataRepository.HrvDayData> chunk = data.subList(i, end);

            double sum = 0;
            for (ChartDataRepository.HrvDayData day : chunk) {
                sum += day.hrvValue;
            }

            int count = chunk.size();
            double avgValue = sum / count;

            grouped.add(new ChartDataRepository.HrvDayData(
                    chunk.get(0).date, avgValue));
        }

        AppLogger.d(TAG, "groupHrvData: " + data.size() + " days -> " + grouped.size() + " groups");
        return grouped;
    }

    /**
     * Group metrics data (ACWR, Polarized, Rolling) by specified group size
     */
    public List<ChartDataRepository.MetricsDayData> groupMetricsData(
            List<ChartDataRepository.MetricsDayData> data, int groupSize, List<LocalDate> allDates) {

        if (data == null || data.isEmpty() || groupSize <= 1) return data;

        List<ChartDataRepository.MetricsDayData> grouped = new ArrayList<>();

        for (int i = 0; i < data.size(); i += groupSize) {
            int end = Math.min(i + groupSize, data.size());
            List<ChartDataRepository.MetricsDayData> chunk = data.subList(i, end);

            double sum = 0;
            for (ChartDataRepository.MetricsDayData day : chunk) {
                sum += day.value;
            }

            int count = chunk.size();
            double avgValue = sum / count;

            grouped.add(new ChartDataRepository.MetricsDayData(
                    chunk.get(0).date, avgValue));
        }

        AppLogger.d(TAG, "groupMetricsData: " + data.size() + " days -> " + grouped.size() + " groups");
        return grouped;
    }

    // ========== HELPER METHODS ==========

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

    /**
     * Group RollingScoreData by specified group size
     */
    public List<ChartDataRepository.RollingScoreData> groupRollingScoreData(
            List<ChartDataRepository.RollingScoreData> data, int groupSize) {

        if (data == null || data.isEmpty() || groupSize <= 1) return data;

        List<ChartDataRepository.RollingScoreData> grouped = new ArrayList<>();

        for (int i = 0; i < data.size(); i += groupSize) {
            int end = Math.min(i + groupSize, data.size());
            List<ChartDataRepository.RollingScoreData> chunk = data.subList(i, end);

            double lowSum = 0;
            double modSum = 0;
            double highSum = 0;

            for (ChartDataRepository.RollingScoreData day : chunk) {
                lowSum += day.low;
                modSum += day.moderate;
                highSum += day.high;
            }

            int count = chunk.size();
            grouped.add(new ChartDataRepository.RollingScoreData(
                    chunk.get(0).date,
                    lowSum / count,
                    modSum / count,
                    highSum / count
            ));
        }

        AppLogger.d(TAG, "groupRollingScoreData: " + data.size() + " days -> " + grouped.size() + " groups");
        return grouped;
    }

    /**
     * Group RollingTimeData by specified group size
     */
    public List<ChartDataRepository.RollingTimeData> groupRollingTimeData(
            List<ChartDataRepository.RollingTimeData> data, int groupSize) {

        if (data == null || data.isEmpty() || groupSize <= 1) return data;

        List<ChartDataRepository.RollingTimeData> grouped = new ArrayList<>();

        for (int i = 0; i < data.size(); i += groupSize) {
            int end = Math.min(i + groupSize, data.size());
            List<ChartDataRepository.RollingTimeData> chunk = data.subList(i, end);

            double lowSum = 0;
            double modSum = 0;
            double highSum = 0;

            for (ChartDataRepository.RollingTimeData day : chunk) {
                lowSum += day.lowSeconds;
                modSum += day.moderateSeconds;
                highSum += day.highSeconds;
            }

            int count = chunk.size();
            grouped.add(new ChartDataRepository.RollingTimeData(
                    chunk.get(0).date,
                    lowSum / count,
                    modSum / count,
                    highSum / count
            ));
        }

        AppLogger.d(TAG, "groupRollingTimeData: " + data.size() + " days -> " + grouped.size() + " groups");
        return grouped;
    }
}