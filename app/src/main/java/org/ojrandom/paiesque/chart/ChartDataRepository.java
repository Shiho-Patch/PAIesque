package org.ojrandom.paiesque.chart;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.data.PaiesqueDBManager;
import org.ojrandom.paiesque.logging.AppLogger;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Simple data repository for chart data
 * Minimal, just what we need for TRIMP charts
 */
public class ChartDataRepository {
    private static final String TAG = "ChartDataRepository";
    private final PaiesqueDBManager dbManager;

    // Formatter for display dates: "Thu 20.02.26" (automatically uses device locale)
    private static final DateTimeFormatter DISPLAY_DATE_FORMATTER =
            DateTimeFormatter.ofPattern("E dd.MM.yy");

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
            this.displayDate = date.format(DISPLAY_DATE_FORMATTER);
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
     * Data class for ACWR/Polarized metrics
     */
    public static class MetricsDayData {
        public final LocalDate date;
        public final String displayDate;
        public final double value;

        public MetricsDayData(LocalDate date, double value) {
            this.date = date;
            this.displayDate = date.format(DISPLAY_DATE_FORMATTER);
            this.value = value;
        }
    }

    /**
     * Data class for RHR values
     */
    public static class RhrDayData {
        public final LocalDate date;
        public final String displayDate;
        public final int rhrValue;

        public RhrDayData(LocalDate date, int rhrValue) {
            this.date = date;
            this.displayDate = date.format(DISPLAY_DATE_FORMATTER);
            this.rhrValue = rhrValue;
        }
    }

    /**
     * Data class for HRV values
     */
    public static class HrvDayData {
        public final LocalDate date;
        public final String displayDate;
        public final double hrvValue;

        public HrvDayData(LocalDate date, double hrvValue) {
            this.date = date;
            this.displayDate = date.format(DISPLAY_DATE_FORMATTER);
            this.hrvValue = hrvValue;
        }
    }

    /**
     * Data class for ROLLING_7DAY_SUM values
     */
    public static class RollingDayData {
        public final LocalDate date;
        public final String displayDate;
        public final double value;

        public RollingDayData(LocalDate date, double value) {
            this.date = date;
            this.displayDate = date.format(DISPLAY_DATE_FORMATTER);
            this.value = value;
        }
    }

    /**
     * Get TRIMP data for device, method, and date range
     * deviceId can be -1 (merged) or specific device ID
     */
    public List<TrimpDayData> getTrimpData(int deviceId, int methodId,
                                           int startDate, int endDate) {
        List<TrimpDayData> result = new ArrayList<>();
        SQLiteDatabase db = dbManager.getWritableDatabase();

        if (db == null) {
            AppLogger.e(TAG, "Database not available");
            return result;
        }

        if (startDate > endDate) {
            AppLogger.e(TAG, "Invalid date range: start=" + startDate + " > end=" + endDate);
            return result;
        }

        // Single query for ALL device IDs, including -1
        String sql = "SELECT LOCAL_DATE, TRIMP_SCORE, " +
                "SCORE_LOW, SCORE_MODERATE, SCORE_HIGH, " +
                "TIME_LOW_SECONDS, TIME_MODERATE_SECONDS, TIME_HIGH_SECONDS " +
                "FROM " + AppConstants.PaiesqueTables.TRIMP_SCORES + " " +
                "WHERE DEVICE_ID = ? AND METHOD_ID = ? AND LOCAL_DATE BETWEEN ? AND ? " +
                "ORDER BY LOCAL_DATE";

        String[] args = new String[]{
                String.valueOf(deviceId),
                String.valueOf(methodId),
                String.valueOf(startDate),
                String.valueOf(endDate)
        };

        AppLogger.d(TAG, "getTrimpData SQL: " + sql);
        AppLogger.d(TAG, "getTrimpData args: " + Arrays.toString(args));

        java.util.HashSet<Integer> seenDates = new java.util.HashSet<>();

        try (Cursor cursor = db.rawQuery(sql, args)) {
            while (cursor.moveToNext()) {
                int dateInt = cursor.getInt(0);

                if (seenDates.contains(dateInt)) {
                    AppLogger.w(TAG, "Duplicate date found: " + dateInt);
                    continue;
                }
                seenDates.add(dateInt);

                LocalDate date = intToLocalDate(dateInt);
                if (date == null) continue;

                TrimpDayData dayData = new TrimpDayData(
                        date,
                        cursor.getDouble(1),
                        cursor.getDouble(2),
                        cursor.getDouble(3),
                        cursor.getDouble(4),
                        cursor.getDouble(5),
                        cursor.getDouble(6),
                        cursor.getDouble(7)
                );
                result.add(dayData);
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error querying TRIMP data", e);
        }

        AppLogger.d(TAG, "getTrimpData: loaded " + result.size() + " days for range " +
                startDate + " to " + endDate);
        return result;
    }

    /**
     * Get metrics data (ACWR, Polarized)
     * deviceId can be -1 (merged) or specific device ID
     */
    public List<MetricsDayData> getMetricsData(int deviceId, int metricId, int sourceMethodId,
                                               int startDate, int endDate) {
        List<MetricsDayData> result = new ArrayList<>();
        SQLiteDatabase db = dbManager.getWritableDatabase();

        if (db == null) {
            AppLogger.e(TAG, "Database not available");
            return result;
        }

        if (startDate > endDate) {
            AppLogger.e(TAG, "Invalid date range: start=" + startDate + " > end=" + endDate);
            return result;
        }

        // Single query for ALL device IDs, including -1
        String sql = "SELECT LOCAL_DATE, METRIC_VALUE " +
                "FROM " + AppConstants.PaiesqueTables.TRAINING_METRICS + " " +
                "WHERE DEVICE_ID = ? AND METRIC_ID = ? AND SOURCE_METHOD_ID = ? " +
                "AND LOCAL_DATE BETWEEN ? AND ? " +
                "ORDER BY LOCAL_DATE";

        String[] args = new String[]{
                String.valueOf(deviceId),
                String.valueOf(metricId),
                String.valueOf(sourceMethodId),
                String.valueOf(startDate),
                String.valueOf(endDate)
        };

        AppLogger.d(TAG, "getMetricsData SQL: " + sql);
        AppLogger.d(TAG, "getMetricsData args: " + Arrays.toString(args));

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

        AppLogger.d(TAG, "getMetricsData: loaded " + result.size() + " days for range " +
                startDate + " to " + endDate);
        return result;
    }

    /**
     * Get RHR data for device and date range
     * deviceId can be -1 (merged) or specific device ID
     */
    public List<RhrDayData> getRhrData(int deviceId, int startDate, int endDate) {
        List<RhrDayData> result = new ArrayList<>();
        SQLiteDatabase db = dbManager.getWritableDatabase();

        if (db == null) {
            AppLogger.e(TAG, "Database not available");
            return result;
        }

        if (startDate > endDate) {
            AppLogger.e(TAG, "Invalid date range: start=" + startDate + " > end=" + endDate);
            return result;
        }

        // Single query for ALL device IDs, including -1
        String sql = "SELECT LOCAL_DATE, RHR_VALUE " +
                "FROM " + AppConstants.PaiesqueTables.RHR_VALUES + " " +
                "WHERE DEVICE_ID = ? AND LOCAL_DATE BETWEEN ? AND ? " +
                "ORDER BY LOCAL_DATE";

        String[] args = new String[]{
                String.valueOf(deviceId),
                String.valueOf(startDate),
                String.valueOf(endDate)
        };

        AppLogger.d(TAG, "getRhrData SQL: " + sql);
        AppLogger.d(TAG, "getRhrData args: " + Arrays.toString(args));

        try (Cursor cursor = db.rawQuery(sql, args)) {
            while (cursor.moveToNext()) {
                int dateInt = cursor.getInt(0);
                int rhrValue = cursor.getInt(1);

                LocalDate date = intToLocalDate(dateInt);
                if (date == null) continue;

                AppLogger.d(TAG, "getRhrData retrieved: dateInt=" + dateInt +
                        ", date=" + date + ", value=" + rhrValue);

                result.add(new RhrDayData(date, rhrValue));
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error querying RHR data", e);
        }

        AppLogger.d(TAG, "getRhrData: loaded " + result.size() + " days for range " +
                startDate + " to " + endDate);
        return result;
    }

    /**
     * Get HRV data for device and date range
     * deviceId can be -1 (merged) or specific device ID
     */
    public List<HrvDayData> getHrvData(int deviceId, int startDate, int endDate) {
        List<HrvDayData> result = new ArrayList<>();
        SQLiteDatabase db = dbManager.getWritableDatabase();

        if (db == null) {
            AppLogger.e(TAG, "Database not available");
            return result;
        }

        if (startDate > endDate) {
            AppLogger.e(TAG, "Invalid date range: start=" + startDate + " > end=" + endDate);
            return result;
        }

        // Single query for ALL device IDs, including -1
        String sql = "SELECT LOCAL_DATE, HRV_AVG " +
                "FROM " + AppConstants.PaiesqueTables.DAILY_HRV_VALUES + " " +
                "WHERE DEVICE_ID = ? AND LOCAL_DATE BETWEEN ? AND ? " +
                "ORDER BY LOCAL_DATE";

        String[] args = new String[]{
                String.valueOf(deviceId),
                String.valueOf(startDate),
                String.valueOf(endDate)
        };

        AppLogger.d(TAG, "getHrvData SQL: " + sql);
        AppLogger.d(TAG, "getHrvData args: " + Arrays.toString(args));

        try (Cursor cursor = db.rawQuery(sql, args)) {
            while (cursor.moveToNext()) {
                int dateInt = cursor.getInt(0);
                double hrvValue = cursor.getDouble(1);

                LocalDate date = intToLocalDate(dateInt);
                if (date == null) continue;

                result.add(new HrvDayData(date, hrvValue));
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error querying HRV data", e);
        }

        AppLogger.d(TAG, "getHrvData: loaded " + result.size() + " days for range " +
                startDate + " to " + endDate);
        return result;
    }

    /**
     * Get ROLLING_7DAY_SUM data for device and date range
     * deviceId can be -1 (merged) or specific device ID
     */
    public List<RollingDayData> getRollingData(int deviceId, int sourceMethodId,
                                               int startDate, int endDate) {
        List<RollingDayData> result = new ArrayList<>();
        SQLiteDatabase db = dbManager.getWritableDatabase();

        if (db == null) {
            AppLogger.e(TAG, "Database not available");
            return result;
        }

        if (startDate > endDate) {
            AppLogger.e(TAG, "Invalid date range: start=" + startDate + " > end=" + endDate);
            return result;
        }

        // Single query for ALL device IDs, including -1
        String sql = "SELECT LOCAL_DATE, METRIC_VALUE " +
                "FROM " + AppConstants.PaiesqueTables.TRAINING_METRICS + " " +
                "WHERE DEVICE_ID = ? AND METRIC_ID = ? AND SOURCE_METHOD_ID = ? " +
                "AND LOCAL_DATE BETWEEN ? AND ? " +
                "ORDER BY LOCAL_DATE";

        String[] args = new String[]{
                String.valueOf(deviceId),
                String.valueOf(AppConstants.TrainingMetrics.ROLLING_7DAY_SUM),
                String.valueOf(sourceMethodId),
                String.valueOf(startDate),
                String.valueOf(endDate)
        };

        AppLogger.d(TAG, "getRollingData SQL: " + sql);
        AppLogger.d(TAG, "getRollingData args: " + Arrays.toString(args));

        try (Cursor cursor = db.rawQuery(sql, args)) {
            while (cursor.moveToNext()) {
                int dateInt = cursor.getInt(0);
                double value = cursor.getDouble(1);

                LocalDate date = intToLocalDate(dateInt);
                if (date == null) continue;

                result.add(new RollingDayData(date, value));
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error querying ROLLING_7DAY_SUM data", e);
        }

        AppLogger.d(TAG, "getRollingData: loaded " + result.size() + " days for range " +
                startDate + " to " + endDate);
        return result;
    }

    /**
     * Get maximum TRIMP score in a dataset
     */
    public double getMaxTrimpScore(List<TrimpDayData> data) {
        double max = 0;
        for (TrimpDayData day : data) {
            if (day.totalTrimp > max) max = day.totalTrimp;
        }
        return max;
    }

    /**
     * Get maximum ACWR value (capped at 2.5)
     */
    public double getMaxAcwrValue(List<MetricsDayData> data) {
        double max = 0;
        for (MetricsDayData day : data) {
            if (day.value > max) max = day.value;
        }
        return Math.min(2.5, max);
    }

    /**
     * Get maximum ROLLING_7DAY_SUM value for scaling
     */
    public double getMaxRollingValue(List<RollingDayData> data) {
        double max = 0;
        for (RollingDayData day : data) {
            if (day.value > max) max = day.value;
        }
        return max;
    }

    /**
     * Get min and max RHR values for scaling
     */
    public double[] getRhrRange(List<RhrDayData> data) {
        if (data == null || data.isEmpty()) return new double[]{0, 100};
        int min = Integer.MAX_VALUE;
        int max = 0;
        for (RhrDayData day : data) {
            if (day.rhrValue < min) min = day.rhrValue;
            if (day.rhrValue > max) max = day.rhrValue;
        }
        return new double[]{min, max};
    }

    /**
     * Get average RHR value
     */
    public double getAverageRhr(List<RhrDayData> data) {
        if (data == null || data.isEmpty()) return 0;
        double sum = 0;
        for (RhrDayData day : data) {
            sum += day.rhrValue;
        }
        return sum / data.size();
    }

    /**
     * Get min and max HRV values for scaling
     */
    public double[] getHrvRange(List<HrvDayData> data) {
        if (data == null || data.isEmpty()) return new double[]{0, 100};
        double min = Double.MAX_VALUE;
        double max = 0;
        for (HrvDayData day : data) {
            if (day.hrvValue < min) min = day.hrvValue;
            if (day.hrvValue > max) max = day.hrvValue;
        }
        return new double[]{min, max};
    }

    /**
     * Get average HRV value
     */
    public double getAverageHrv(List<HrvDayData> data) {
        if (data == null || data.isEmpty()) return 0;
        double sum = 0;
        for (HrvDayData day : data) {
            sum += day.hrvValue;
        }
        return sum / data.size();
    }

    /**
     * Group TRIMP data if too many days
     */
    public List<TrimpDayData> groupDataIfNeeded(List<TrimpDayData> data, int maxBars) {
        if (data.size() <= maxBars) return data;

        int groupSize = (int) Math.ceil((double) data.size() / maxBars);
        List<TrimpDayData> grouped = new ArrayList<>();

        for (int i = 0; i < data.size(); i += groupSize) {
            int end = Math.min(i + groupSize, data.size());
            List<TrimpDayData> chunk = data.subList(i, end);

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
}