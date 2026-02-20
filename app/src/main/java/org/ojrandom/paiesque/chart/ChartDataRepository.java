package org.ojrandom.paiesque.data.chart;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.data.PaiesqueDBManager;
import org.ojrandom.paiesque.logging.AppLogger;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Simple data repository for chart data
 * Minimal, just what we need for TRIMP charts
 */
public class ChartDataRepository {
    private static final String TAG = "ChartDataRepository";
    private final PaiesqueDBManager dbManager;

    public ChartDataRepository(PaiesqueDBManager dbManager) {
        this.dbManager = dbManager;
    }

    /**
     * Simple data class for one day's TRIMP data
     */
    public static class TrimpDayData {
        public final LocalDate date;
        public final String displayDate;
        public final double totalTrimp;
        public final double scoreLow;
        public final double scoreModerate;
        public final double scoreHigh;
        public final double timeLowSeconds;
        public final double timeModerateSeconds;
        public final double timeHighSeconds;

        public TrimpDayData(LocalDate date, double totalTrimp,
                            double scoreLow, double scoreModerate, double scoreHigh,
                            double timeLowSeconds, double timeModerateSeconds, double timeHighSeconds) {
            this.date = date;
            this.displayDate = date.format(DateTimeFormatter.ofPattern("dd-MM-yyyy"));
            this.totalTrimp = totalTrimp;
            this.scoreLow = scoreLow;
            this.scoreModerate = scoreModerate;
            this.scoreHigh = scoreHigh;
            this.timeLowSeconds = timeLowSeconds;
            this.timeModerateSeconds = timeModerateSeconds;
            this.timeHighSeconds = timeHighSeconds;
        }
    }

    /**
     * Simple data class for metrics data (ACWR, Polarized, etc.)
     */
    public static class MetricsDayData {
        public final LocalDate date;
        public final String displayDate;
        public final double value;  // ACWR value (0-4) or Polarized percentage (0-100)

        public MetricsDayData(LocalDate date, double value) {
            this.date = date;
            this.displayDate = date.format(DateTimeFormatter.ofPattern("dd-MM-yyyy"));
            this.value = value;
        }
    }

    /**
     * Get TRIMP data for device, method, and date range
     * Returns empty list if no data
     */
    public List<TrimpDayData> getTrimpData(int deviceId, int methodId,
                                           int startDate, int endDate) {
        List<TrimpDayData> result = new ArrayList<>();
        SQLiteDatabase db = dbManager.getWritableDatabase();

        if (db == null) {
            AppLogger.e(TAG, "Database not available");
            return result;
        }

        // Ensure startDate <= endDate
        if (startDate > endDate) {
            AppLogger.e(TAG, "Invalid date range: start=" + startDate + " > end=" + endDate);
            return result;
        }

        String sql;
        String[] args;

        AppLogger.d(TAG, "getTrimpData: device=" + deviceId +
                ", method=" + methodId +
                ", start=" + startDate +
                ", end=" + endDate);

        if (deviceId == -1) {
            // All devices merged
            sql = "SELECT LOCAL_DATE, TRIMP_SCORE, " +
                    "SCORE_LOW, SCORE_MODERATE, SCORE_HIGH, " +
                    "TIME_LOW_SECONDS, TIME_MODERATE_SECONDS, TIME_HIGH_SECONDS " +
                    "FROM " + AppConstants.PaiesqueTables.TRIMP_SCORES + " " +
                    "WHERE METHOD_ID = ? AND LOCAL_DATE BETWEEN ? AND ? " +
                    "ORDER BY LOCAL_DATE";
            args = new String[]{
                    String.valueOf(methodId),
                    String.valueOf(startDate),
                    String.valueOf(endDate)
            };
        } else {
            // Specific device
            sql = "SELECT LOCAL_DATE, TRIMP_SCORE, " +
                    "SCORE_LOW, SCORE_MODERATE, SCORE_HIGH, " +
                    "TIME_LOW_SECONDS, TIME_MODERATE_SECONDS, TIME_HIGH_SECONDS " +
                    "FROM " + AppConstants.PaiesqueTables.TRIMP_SCORES + " " +
                    "WHERE DEVICE_ID = ? AND METHOD_ID = ? AND LOCAL_DATE BETWEEN ? AND ? " +
                    "ORDER BY LOCAL_DATE";
            args = new String[]{
                    String.valueOf(deviceId),
                    String.valueOf(methodId),
                    String.valueOf(startDate),
                    String.valueOf(endDate)
            };
        }

        // Use a Set to track unique dates (in case of duplicates)
        java.util.HashSet<Integer> seenDates = new java.util.HashSet<>();

        try (Cursor cursor = db.rawQuery(sql, args)) {
            while (cursor.moveToNext()) {
                int dateInt = cursor.getInt(0);

                // Skip duplicates
                if (seenDates.contains(dateInt)) {
                    AppLogger.w(TAG, "Duplicate date found: " + dateInt);
                    continue;
                }
                seenDates.add(dateInt);

                LocalDate date = intToLocalDate(dateInt);
                if (date == null) continue;

                TrimpDayData dayData = new TrimpDayData(
                        date,
                        cursor.getDouble(1), // total TRIMP
                        cursor.getDouble(2), // score_low
                        cursor.getDouble(3), // score_moderate
                        cursor.getDouble(4), // score_high
                        cursor.getDouble(5), // time_low_seconds
                        cursor.getDouble(6), // time_moderate_seconds
                        cursor.getDouble(7)  // time_high_seconds
                );
                result.add(dayData);
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error querying TRIMP data", e);
        }

        AppLogger.d(TAG, "Loaded " + result.size() + " unique days of TRIMP data for range " +
                startDate + " to " + endDate);
        return result;
    }

    /**
     * Get metrics data (ACWR, Polarized, etc.) for device, metric ID, and date range
     * @param deviceId Device ID (-1 for merged)
     * @param metricId METRIC_ID (1=ACWR_EWMA, 2=POLARIZED, 3=ROLLING_7DAY_SUM)
     * @param sourceMethodId SOURCE_METHOD_ID (1=Cheng, 2=Banister, 3=iTRIMP, 4=PAI)
     * @param startDate Start date in YYYYMMDD format
     * @param endDate End date in YYYYMMDD format
     */
    public List<MetricsDayData> getMetricsData(int deviceId, int metricId, int sourceMethodId,
                                               int startDate, int endDate) {
        List<MetricsDayData> result = new ArrayList<>();
        SQLiteDatabase db = dbManager.getWritableDatabase();

        if (db == null) {
            AppLogger.e(TAG, "Database not available");
            return result;
        }

        // Ensure startDate <= endDate
        if (startDate > endDate) {
            AppLogger.e(TAG, "Invalid date range: start=" + startDate + " > end=" + endDate);
            return result;
        }

        String sql;
        String[] args;

        AppLogger.d(TAG, "getMetricsData: device=" + deviceId +
                ", metricId=" + metricId +
                ", start=" + startDate +
                ", end=" + endDate);

        if (deviceId == -1) {
            // All devices merged - average across devices for each date
            sql = "SELECT LOCAL_DATE, AVG(METRIC_VALUE) as METRIC_VALUE " +
                    "FROM " + AppConstants.PaiesqueTables.TRAINING_METRICS + " " +
                    "WHERE METRIC_ID = ? AND SOURCE_METHOD_ID = ? " +
                    "AND LOCAL_DATE BETWEEN ? AND ? " +
                    "GROUP BY LOCAL_DATE " +
                    "ORDER BY LOCAL_DATE";
            // For merged view, we need to average across all devices for the selected TRIMP method
            // We'll pass the current TRIMP method as SOURCE_METHOD_ID
            args = new String[]{
                    String.valueOf(metricId),
                    String.valueOf(getCurrentTrimpMethod()), // Need to pass this from somewhere
                    String.valueOf(startDate),
                    String.valueOf(endDate)
            };
        } else {
            // Specific device
            sql = "SELECT LOCAL_DATE, METRIC_VALUE " +
                    "FROM " + AppConstants.PaiesqueTables.TRAINING_METRICS + " " +
                    "WHERE DEVICE_ID = ? AND METRIC_ID = ? AND SOURCE_METHOD_ID = ? " +
                    "AND LOCAL_DATE BETWEEN ? AND ? " +
                    "ORDER BY LOCAL_DATE";
            args = new String[]{
                    String.valueOf(deviceId),
                    String.valueOf(metricId),
                    String.valueOf(getCurrentTrimpMethod()), // Need to pass this
                    String.valueOf(startDate),
                    String.valueOf(endDate)
            };
        }

        try (Cursor cursor = db.rawQuery(sql, args)) {
            while (cursor.moveToNext()) {
                int dateInt = cursor.getInt(0);
                double value = cursor.getDouble(1);

                LocalDate date = intToLocalDate(dateInt);
                if (date == null) continue;

                result.add(new MetricsDayData(date, value));
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error querying metrics data", e);
        }

        AppLogger.d(TAG, "Loaded " + result.size() + " days of metrics data for range " +
                startDate + " to " + endDate + ", metricId=" + metricId);
        return result;
    }

    /**
     * Get maximum TRIMP score in a dataset (for scaling)
     */
    public double getMaxTrimpScore(List<TrimpDayData> data) {
        double max = 0;
        for (TrimpDayData day : data) {
            if (day.totalTrimp > max) max = day.totalTrimp;
        }
        return max;
    }

    /**
     * Get maximum ACWR value in a dataset (for scaling, max 4.0)
     */
    public double getMaxAcwrValue(List<MetricsDayData> data) {
        double max = 0;
        for (MetricsDayData day : data) {
            if (day.value > max) max = day.value;
        }
        // Cap at 4.0 as agreed
        return Math.min(4.0, max);
    }

    /**
     * Group data by week if too many days for display
     * Simple averaging
     */
    public List<TrimpDayData> groupDataIfNeeded(List<TrimpDayData> data, int maxBars) {
        if (data.size() <= maxBars) return data;

        int groupSize = (int) Math.ceil((double) data.size() / maxBars);
        List<TrimpDayData> grouped = new ArrayList<>();

        for (int i = 0; i < data.size(); i += groupSize) {
            int end = Math.min(i + groupSize, data.size());
            List<TrimpDayData> chunk = data.subList(i, end);

            // Calculate averages
            double totalTrimp = 0;
            double scoreLow = 0;
            double scoreModerate = 0;
            double scoreHigh = 0;
            double timeLow = 0;
            double timeModerate = 0;
            double timeHigh = 0;

            for (TrimpDayData day : chunk) {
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
            TrimpDayData avgDay = new TrimpDayData(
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

    private LocalDate intToLocalDate(int dateInt) {
        try {
            int year = dateInt / 10000;
            int month = (dateInt % 10000) / 100;
            int day = dateInt % 100;
            return LocalDate.of(year, month, day);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error parsing date: " + dateInt, e);
            return null;
        }
    }

    // Temporary - this should be passed from ChartViewController
    private int getCurrentTrimpMethod() {
        // This is a placeholder - we need to modify the method signature to accept trimpMethod
        return 1; // Default to Cheng
    }
}