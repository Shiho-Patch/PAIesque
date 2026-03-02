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
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Simple data repository for chart data
 * Minimal, just what we need for TRIMP charts
 */
public class ChartDataRepository {
    private static final String TAG = "ChartDataRepository";
    private final PaiesqueDBManager dbManager;

    // Formatter for display dates: "Thu 20.02.26"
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
     * NEW: Data class for rolling score sums (upper chart)
     */
    public static class RollingScoreData {
        public final LocalDate date;
        public final String displayDate;
        public final double low;
        public final double moderate;
        public final double high;
        public final double total;

        public RollingScoreData(LocalDate date, double low, double moderate, double high) {
            this.date = date;
            this.displayDate = date.format(DISPLAY_DATE_FORMATTER);
            this.low = low;
            this.moderate = moderate;
            this.high = high;
            this.total = low + moderate + high;
        }
    }

    /**
     * NEW: Data class for rolling time sums (bottom chart)
     */
    public static class RollingTimeData {
        public final LocalDate date;
        public final String displayDate;
        public final double lowSeconds;
        public final double moderateSeconds;
        public final double highSeconds;
        public final double totalHours;

        public RollingTimeData(LocalDate date, double lowSeconds, double moderateSeconds, double highSeconds) {
            this.date = date;
            this.displayDate = date.format(DISPLAY_DATE_FORMATTER);
            this.lowSeconds = lowSeconds;
            this.moderateSeconds = moderateSeconds;
            this.highSeconds = highSeconds;
            this.totalHours = (lowSeconds + moderateSeconds + highSeconds) / 3600.0;
        }
    }

    /**
     * Data class for Polarized metrics with zone percentages
     */
    public static class PolarizedMetricsData {
        public final LocalDate date;
        public final String displayDate;
        public final double score;      // Polarized score (0-100)
        public final double lowPct;      // % time in low zone
        public final double modPct;      // % time in moderate zone
        public final double highPct;     // % time in high zone
        public final double lowModPct;   // lowPct + modPct

        public PolarizedMetricsData(LocalDate date, double score,
                                    double lowPct, double modPct, double highPct) {
            this.date = date;
            this.displayDate = date.format(DISPLAY_DATE_FORMATTER);
            this.score = score;
            this.lowPct = lowPct;
            this.modPct = modPct;
            this.highPct = highPct;
            this.lowModPct = lowPct + modPct;
        }
    }

    /**
     * Get TRIMP data for device, method, and date range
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

        LocalDate startLocal = intToLocalDate(startDate);
        LocalDate endLocal = intToLocalDate(endDate);
        LocalDate today = LocalDate.now();

        AppLogger.d(TAG, String.format("getTrimpData query: device=%d, method=%d, range=%d (%s) to %d (%s), today=%d (%s)",
                deviceId, methodId,
                startDate, (startLocal != null ? startLocal.toString() : "null"),
                endDate, (endLocal != null ? endLocal.toString() : "null"),
                localDateToInt(today), today));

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

                double trimpScore = cursor.getDouble(1);

                TrimpDayData dayData = new TrimpDayData(
                        date,
                        trimpScore,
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

        // Check if today's data was returned
        boolean hasToday = false;
        int todayInt = localDateToInt(LocalDate.now());

        // Log sample of the actual values (first few days)
        StringBuilder sample = new StringBuilder();
        sample.append("TRIMP values for method ").append(methodId).append(": ");
        int sampleCount = 0;

        for (TrimpDayData day : result) {
            if (localDateToInt(day.date) == todayInt) {
                hasToday = true;
            }
            if (sampleCount < 2) {
                if (sampleCount > 0) sample.append(", ");
                sample.append(day.date).append("=").append(String.format("%.2f", day.totalTrimp));
                sampleCount++;
            }
        }

        AppLogger.d(TAG, sample.toString());
        AppLogger.d(TAG, "getTrimpData: loaded " + result.size() + " days for range " +
                startDate + " to " + endDate + (hasToday ? " (includes today)" : " (does NOT include today)"));

        return result;
    }

    /**
     * Get metrics data (ACWR, Polarized, Rolling sums)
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

        LocalDate startLocal = intToLocalDate(startDate);
        LocalDate endLocal = intToLocalDate(endDate);
        LocalDate today = LocalDate.now();

        AppLogger.d(TAG, String.format("getMetricsData query: device=%d, metric=%d, sourceMethod=%d, range=%d (%s) to %d (%s), today=%d (%s)",
                deviceId, metricId, sourceMethodId,
                startDate, (startLocal != null ? startLocal.toString() : "null"),
                endDate, (endLocal != null ? endLocal.toString() : "null"),
                localDateToInt(today), today));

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

        // DEBUG: Log query results
        AppLogger.d(TAG, "getMetricsData: query returned " + result.size() +
                " rows for metric " + metricId + ", method " + sourceMethodId);

        if (!result.isEmpty()) {
            AppLogger.d(TAG, "getMetricsData: first date=" + result.get(0).date +
                    ", last date=" + result.get(result.size()-1).date);
            AppLogger.d(TAG, "getMetricsData: sample value=" + result.get(0).value);

            // REMOVED: int expectedDays = daysBetween(startLocal, endLocal) + 1;
            // REMOVED: AppLogger.d(TAG, "getMetricsData: expected " + expectedDays + " days, got " + result.size() + " days");
        }

        // Check if today's data was returned
        boolean hasToday = false;
        int todayInt = localDateToInt(LocalDate.now());
        for (MetricsDayData day : result) {
            if (localDateToInt(day.date) == todayInt) {
                hasToday = true;
                break;
            }
        }

        AppLogger.d(TAG, "getMetricsData: loaded " + result.size() + " days for range " +
                startDate + " to " + endDate + (hasToday ? " (includes today)" : " (does NOT include today)"));

        return result;
    }

    /**
     * Get RHR data for device and date range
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
     */
    /**
     * Get HRV data for device and date range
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

        // Track min, max for debugging
        double maxHrv = 0;
        LocalDate maxDate = null;
        int count = 0;

        try (Cursor cursor = db.rawQuery(sql, args)) {
            while (cursor.moveToNext()) {
                int dateInt = cursor.getInt(0);
                double hrvValue = cursor.getDouble(1);

                // Track max
                if (hrvValue > maxHrv) {
                    maxHrv = hrvValue;
                    maxDate = intToLocalDate(dateInt);
                }
                count++;

                LocalDate date = intToLocalDate(dateInt);
                if (date == null) continue;

                result.add(new HrvDayData(date, hrvValue));
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error querying HRV data", e);
        }

        AppLogger.d(TAG, "getHrvData: loaded " + result.size() + " days for range " +
                startDate + " to " + endDate);
        AppLogger.d(TAG, String.format("getHrvData: MAX value = %.1f on %s (out of %d days)",
                maxHrv, maxDate, count));

        // Log first few values to see sample
        if (!result.isEmpty()) {
            StringBuilder sample = new StringBuilder("Sample HRV values: ");
            for (int i = 0; i < Math.min(5, result.size()); i++) {
                if (i > 0) sample.append(", ");
                sample.append(result.get(i).date).append("=").append(result.get(i).hrvValue);
            }
            AppLogger.d(TAG, sample.toString());
        }

        return result;
    }

    /**
     * Get maximum score total in rolling score dataset
     */
    public double getMaxRollingScore(List<RollingScoreData> data) {
        double max = 0;
        for (RollingScoreData day : data) {
            if (day.total > max) max = day.total;
        }
        return max;
    }

    /**
     * Get maximum time total in rolling time dataset (in hours)
     */
    public double getMaxRollingHours(List<RollingTimeData> data) {
        double max = 0;
        for (RollingTimeData day : data) {
            if (day.totalHours > max) max = day.totalHours;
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

    /**
     * Convert LocalDate to YYYYMMDD integer format
     */
    private int localDateToInt(LocalDate date) {
        return date.getYear() * 10000 + date.getMonthValue() * 100 + date.getDayOfMonth();
    }

    /**
     * Get maximum value from MetricsDayData list
     */
    public double getMaxMetricValue(List<MetricsDayData> data) {
        double max = 0;
        for (MetricsDayData day : data) {
            if (day.value > max) max = day.value;
        }
        return max;
    }

    /**
     * Get zone percentages for a device, method, and date range
     * Returns map of date -> [lowPct, modPct, highPct, lowModPct]
     */
    public Map<LocalDate, double[]> getZonePercentages(int deviceId, int methodId,
                                                       int startDate, int endDate) {
        Map<LocalDate, double[]> result = new HashMap<>();
        SQLiteDatabase db = dbManager.getWritableDatabase();

        if (db == null) {
            AppLogger.e(TAG, "Database not available");
            return result;
        }

        AppLogger.d(TAG, String.format("getZonePercentages query: device=%d, method=%d, range=%d to %d",
                deviceId, methodId, startDate, endDate));

        String sql = "SELECT LOCAL_DATE, ZONE_LOW_VALUE, ZONE_MODERATE_VALUE, ZONE_HIGH_VALUE, METRIC_VALUE " +
                "FROM " + AppConstants.PaiesqueTables.TRAINING_METRICS + " " +
                "WHERE DEVICE_ID = ? AND METRIC_ID = ? AND SOURCE_METHOD_ID = ? " +
                "AND LOCAL_DATE BETWEEN ? AND ? " +
                "ORDER BY LOCAL_DATE";

        String[] args = new String[]{
                String.valueOf(deviceId),
                String.valueOf(AppConstants.TrainingMetrics.ZONE_PERCENTAGES),
                String.valueOf(methodId),
                String.valueOf(startDate),
                String.valueOf(endDate)
        };

        AppLogger.d(TAG, "getZonePercentages SQL: " + sql);
        AppLogger.d(TAG, "getZonePercentages args: " + Arrays.toString(args));

        try (Cursor cursor = db.rawQuery(sql, args)) {
            while (cursor.moveToNext()) {
                int dateInt = cursor.getInt(0);
                double lowPct = cursor.getDouble(1);
                double modPct = cursor.getDouble(2);
                double highPct = cursor.getDouble(3);
                double lowModPct = cursor.getDouble(4);

                LocalDate date = intToLocalDate(dateInt);
                if (date != null) {
                    result.put(date, new double[]{lowPct, modPct, highPct, lowModPct});
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error querying zone percentages", e);
        }

        AppLogger.d(TAG, "getZonePercentages: query returned " + result.size() + " days");

        if (!result.isEmpty()) {
            Map.Entry<LocalDate, double[]> first = result.entrySet().iterator().next();
            double[] vals = first.getValue();
            AppLogger.d(TAG, "getZonePercentages: sample - date=" + first.getKey() +
                    ", low=" + vals[0] + ", mod=" + vals[1] + ", high=" + vals[2] + ", lowMod=" + vals[3]);
        }

        return result;
    }

    /**
     * Get rolling time sums data for a device, method, and date range
     * Returns list of RollingTimeData with low, moderate, and high seconds
     */
    public List<RollingTimeData> getRollingTimeSums(int deviceId, int methodId,
                                                    int startDate, int endDate) {
        List<RollingTimeData> result = new ArrayList<>();
        SQLiteDatabase db = dbManager.getWritableDatabase();

        if (db == null) {
            AppLogger.e(TAG, "Database not available");
            return result;
        }

        if (startDate > endDate) {
            AppLogger.e(TAG, "Invalid date range: start=" + startDate + " > end=" + endDate);
            return result;
        }

        AppLogger.d(TAG, String.format("getRollingTimeSums query: device=%d, method=%d, range=%d to %d",
                deviceId, methodId, startDate, endDate));

        String sql = "SELECT LOCAL_DATE, ZONE_LOW_VALUE, ZONE_MODERATE_VALUE, ZONE_HIGH_VALUE " +
                "FROM " + AppConstants.PaiesqueTables.TRAINING_METRICS + " " +
                "WHERE DEVICE_ID = ? AND METRIC_ID = ? AND SOURCE_METHOD_ID = ? " +
                "AND LOCAL_DATE BETWEEN ? AND ? " +
                "ORDER BY LOCAL_DATE";

        String[] args = new String[]{
                String.valueOf(deviceId),
                String.valueOf(AppConstants.TrainingMetrics.ROLLING_TIME_SUMS),
                String.valueOf(methodId),
                String.valueOf(startDate),
                String.valueOf(endDate)
        };

        AppLogger.d(TAG, "getRollingTimeSums SQL: " + sql);
        AppLogger.d(TAG, "getRollingTimeSums args: " + Arrays.toString(args));

        try (Cursor cursor = db.rawQuery(sql, args)) {
            while (cursor.moveToNext()) {
                int dateInt = cursor.getInt(0);
                double lowSeconds = cursor.getDouble(1);
                double modSeconds = cursor.getDouble(2);
                double highSeconds = cursor.getDouble(3);

                LocalDate date = intToLocalDate(dateInt);
                if (date != null) {
                    result.add(new RollingTimeData(date, lowSeconds, modSeconds, highSeconds));
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error querying rolling time sums", e);
        }

        AppLogger.d(TAG, "getRollingTimeSums: query returned " + result.size() + " rows");

        if (!result.isEmpty()) {
            RollingTimeData first = result.get(0);
            AppLogger.d(TAG, "getRollingTimeSums: sample - date=" + first.date +
                    ", low=" + first.lowSeconds + ", mod=" + first.moderateSeconds +
                    ", high=" + first.highSeconds + ", hours=" + first.totalHours);
        }

        return result;
    }

    /**
     * Get RHR trend data for device and date range
     * Returns map of date -> [rhrValue, rhr7dEwma, rhr30dEwma, rhrAcwr]
     */
    public Map<LocalDate, double[]> getRhrTrendData(int deviceId, int startDate, int endDate) {
        Map<LocalDate, double[]> result = new HashMap<>();
        SQLiteDatabase db = dbManager.getWritableDatabase();

        if (db == null) {
            AppLogger.e(TAG, "Database not available for RHR trend query");
            return result;
        }

        AppLogger.d(TAG, String.format("getRhrTrendData: device=%d, range=%d to %d",
                deviceId, startDate, endDate));

        String sql = "SELECT LOCAL_DATE, RHR_VALUE, " +
                AppConstants.Columns.RHR_7D_EWMA + ", " +
                AppConstants.Columns.RHR_30D_EWMA + ", " +
                AppConstants.Columns.RHR_ACWR +
                " FROM " + AppConstants.PaiesqueTables.RHR_VALUES +
                " WHERE DEVICE_ID = ? AND LOCAL_DATE BETWEEN ? AND ? " +
                "ORDER BY LOCAL_DATE";

        String[] args = new String[]{
                String.valueOf(deviceId),
                String.valueOf(startDate),
                String.valueOf(endDate)
        };

        AppLogger.d(TAG, "getRhrTrendData SQL: " + sql);

        int rowCount = 0;
        int nonNullCount = 0;

        try (Cursor cursor = db.rawQuery(sql, args)) {
            while (cursor.moveToNext()) {
                rowCount++;
                int dateInt = cursor.getInt(0);
                int rhrValue = cursor.getInt(1);

                // Check if EWMA values are null
                if (cursor.isNull(2) || cursor.isNull(3) || cursor.isNull(4)) {
                    AppLogger.d(TAG, "Skipping date " + dateInt + " - NULL trend values");
                    continue;
                }

                double rhr7dEwma = cursor.getDouble(2);
                double rhr30dEwma = cursor.getDouble(3);
                double rhrAcwr = cursor.getDouble(4);

                nonNullCount++;

                LocalDate date = intToLocalDate(dateInt);
                if (date != null) {
                    result.put(date, new double[]{rhrValue, rhr7dEwma, rhr30dEwma, rhrAcwr});

                    if (nonNullCount <= 3) { // Log first 3 entries
                        AppLogger.d(TAG, String.format("RHR trend loaded: date=%s, daily=%d, 7d=%.1f, 30d=%.1f, acwr=%.2f",
                                date, rhrValue, rhr7dEwma, rhr30dEwma, rhrAcwr));
                    }
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error querying RHR trend data", e);
        }

        AppLogger.d(TAG, "getRhrTrendData: " + rowCount + " rows read, " +
                nonNullCount + " with trend data, " + result.size() + " returned");
        return result;
    }

    /**
     * Get HRV trend data for device and date range
     * Returns map of date -> [hrvAvg, hrv7dEwma, hrv30dEwma, hrvAcwr]
     */
    public Map<LocalDate, double[]> getHrvTrendData(int deviceId, int startDate, int endDate) {
        Map<LocalDate, double[]> result = new HashMap<>();
        SQLiteDatabase db = dbManager.getWritableDatabase();

        if (db == null) {
            AppLogger.e(TAG, "Database not available");
            return result;
        }

        String sql = "SELECT LOCAL_DATE, HRV_AVG, " +
                AppConstants.Columns.HRV_7D_EWMA + ", " +
                AppConstants.Columns.HRV_30D_EWMA + ", " +
                AppConstants.Columns.HRV_ACWR +
                " FROM " + AppConstants.PaiesqueTables.DAILY_HRV_VALUES +
                " WHERE DEVICE_ID = ? AND LOCAL_DATE BETWEEN ? AND ? " +
                "ORDER BY LOCAL_DATE";

        String[] args = new String[]{
                String.valueOf(deviceId),
                String.valueOf(startDate),
                String.valueOf(endDate)
        };

        try (Cursor cursor = db.rawQuery(sql, args)) {
            while (cursor.moveToNext()) {
                int dateInt = cursor.getInt(0);
                double hrvAvg = cursor.getDouble(1);
                double hrv7dEwma = cursor.getDouble(2);
                double hrv30dEwma = cursor.getDouble(3);
                double hrvAcwr = cursor.getDouble(4);

                LocalDate date = intToLocalDate(dateInt);
                if (date != null) {
                    result.put(date, new double[]{hrvAvg, hrv7dEwma, hrv30dEwma, hrvAcwr});
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error querying HRV trend data", e);
        }

        return result;
    }

    /**
     * Get rolling score zones (low, moderate, high scores) for a device, method, and date range
     * Returns list of RollingScoreData objects with score zone breakdown (not time)
     */
    public List<RollingScoreData> getRollingScoreZones(int deviceId, int methodId,
                                                       int startDate, int endDate) {
        List<RollingScoreData> result = new ArrayList<>();
        SQLiteDatabase db = dbManager.getWritableDatabase();

        if (db == null) {
            AppLogger.e(TAG, "Database not available");
            return result;
        }

        if (startDate > endDate) {
            AppLogger.e(TAG, "Invalid date range: start=" + startDate + " > end=" + endDate);
            return result;
        }

        AppLogger.d(TAG, String.format("getRollingScoreZones query: device=%d, method=%d, range=%d to %d",
                deviceId, methodId, startDate, endDate));

        String sql = "SELECT LOCAL_DATE, ZONE_LOW_VALUE, ZONE_MODERATE_VALUE, ZONE_HIGH_VALUE " +
                "FROM " + AppConstants.PaiesqueTables.TRAINING_METRICS + " " +
                "WHERE DEVICE_ID = ? AND METRIC_ID = ? AND SOURCE_METHOD_ID = ? " +
                "AND LOCAL_DATE BETWEEN ? AND ? " +
                "ORDER BY LOCAL_DATE";

        String[] args = new String[]{
                String.valueOf(deviceId),
                String.valueOf(AppConstants.TrainingMetrics.ROLLING_SCORE_ZONES),
                String.valueOf(methodId),
                String.valueOf(startDate),
                String.valueOf(endDate)
        };

        AppLogger.d(TAG, "getRollingScoreZones SQL: " + sql);
        AppLogger.d(TAG, "getRollingScoreZones args: " + Arrays.toString(args));

        try (Cursor cursor = db.rawQuery(sql, args)) {
            while (cursor.moveToNext()) {
                int dateInt = cursor.getInt(0);
                double low = cursor.getDouble(1);
                double mod = cursor.getDouble(2);
                double high = cursor.getDouble(3);

                LocalDate date = intToLocalDate(dateInt);
                if (date != null) {
                    result.add(new RollingScoreData(date, low, mod, high));
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error querying rolling score zones", e);
        }

        AppLogger.d(TAG, "getRollingScoreZones: query returned " + result.size() + " rows");

        if (!result.isEmpty()) {
            RollingScoreData first = result.get(0);
            AppLogger.d(TAG, "getRollingScoreZones: sample - date=" + first.date +
                    ", low=" + first.low + ", mod=" + first.moderate + ", high=" + first.high +
                    ", total=" + first.total);
        }

        return result;
    }
    /**
     * NEW: Get TRIMP EWMA values (7d, 30d, ACWR) for a device, method, and date range
     * Returns map of date -> [ewma7d, ewma30d, acwr]
     */
    public Map<LocalDate, double[]> getTrimpEwmaValues(int deviceId, int methodId,
                                                       int startDate, int endDate) {
        Map<LocalDate, double[]> result = new HashMap<>();
        SQLiteDatabase db = dbManager.getWritableDatabase();

        if (db == null) {
            AppLogger.e(TAG, "Database not available for TRIMP EWMA query");
            return result;
        }

        String sql = "SELECT LOCAL_DATE, TRIMP_EWMA_7D, TRIMP_EWMA_30D, TRIMP_ACWR " +
                "FROM " + AppConstants.PaiesqueTables.TRIMP_SCORES + " " +
                "WHERE DEVICE_ID = ? AND METHOD_ID = ? " +
                "AND LOCAL_DATE BETWEEN ? AND ? " +
                "AND TRIMP_EWMA_7D IS NOT NULL " +
                "ORDER BY LOCAL_DATE";

        String[] args = new String[]{
                String.valueOf(deviceId),
                String.valueOf(methodId),
                String.valueOf(startDate),
                String.valueOf(endDate)
        };

        try (Cursor cursor = db.rawQuery(sql, args)) {
            while (cursor.moveToNext()) {
                int dateInt = cursor.getInt(0);
                double ewma7d = cursor.getDouble(1);
                double ewma30d = cursor.getDouble(2);
                double acwr = cursor.getDouble(3);

                LocalDate date = intToLocalDate(dateInt);
                if (date != null) {
                    result.put(date, new double[]{ewma7d, ewma30d, acwr});
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error querying TRIMP EWMA values", e);
        }

        AppLogger.d(TAG, "getTrimpEwmaValues: loaded " + result.size() + " days for method " + methodId);
        return result;
    }

}