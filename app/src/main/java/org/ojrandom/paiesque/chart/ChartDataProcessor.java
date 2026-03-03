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