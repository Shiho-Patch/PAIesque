package org.ojrandom.paiesque.chart;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.data.PaiesqueDBManager;
import org.ojrandom.paiesque.data.repositories.TrimpRepository;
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
 * Now reads all metrics from TRIMP_SCORES, RHR_VALUES, and DAILY_HRV_VALUES
 */
public class ChartDataRepository {
    private static final String TAG = "ChartDataRepository";
    private final PaiesqueDBManager dbManager;
    private TrimpRepository trimpRepository;

    // Formatter for display dates: "Thu 20.02.26"
    private static final DateTimeFormatter DISPLAY_DATE_FORMATTER =
            DateTimeFormatter.ofPattern("E dd.MM.yy");

    public ChartDataRepository(PaiesqueDBManager dbManager) {
        this.dbManager = dbManager;
        if (dbManager.getWritableDatabase() != null) {
            this.trimpRepository = new TrimpRepository(dbManager.getWritableDatabase());
        }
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
     * Data class for rolling score sums (upper chart)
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
     * Data class for rolling time sums (bottom chart)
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
     * Get TRIMP data for device, method, and date range
     */
    public List<TrimpDayData> getTrimpData(int deviceId, int methodId,
                                           int startDate, int endDate) {
        // DEBUG: Log for comparison with achievements query
        AppLogger.d(TAG, String.format(">>> getTrimpData called with: deviceId=%d, methodId=%d, startDate=%d, endDate=%d",
                deviceId, methodId, startDate, endDate));
        List<TrimpDayData> result = new ArrayList<>();
        SQLiteDatabase db = dbManager.getWritableDatabase();

        if (db == null) {
            AppLogger.e(TAG, "Database not available");
            return result;
        }

        AppLogger.d(TAG, String.format("getTrimpData: device=%d, method=%d, range=%d to %d",
                deviceId, methodId, startDate, endDate));

        if (startDate > endDate) {
            AppLogger.e(TAG, "Invalid date range: start=" + startDate + " > end=" + endDate);
            return result;
        }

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

        try (Cursor cursor = db.rawQuery(sql, args)) {
            while (cursor.moveToNext()) {
                int dateInt = cursor.getInt(0);
                LocalDate date = intToLocalDate(dateInt);
                if (date == null) continue;

                TrimpDayData dayData = new TrimpDayData(
                        date,
                        cursor.getDouble(1),  // TRIMP_SCORE
                        cursor.getDouble(2),  // SCORE_LOW
                        cursor.getDouble(3),  // SCORE_MODERATE
                        cursor.getDouble(4),  // SCORE_HIGH
                        cursor.getDouble(5),  // TIME_LOW_SECONDS
                        cursor.getDouble(6),  // TIME_MODERATE_SECONDS
                        cursor.getDouble(7)   // TIME_HIGH_SECONDS
                );
                result.add(dayData);
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error querying TRIMP data", e);
        }

        AppLogger.d(TAG, "getTrimpData: loaded " + result.size() + " days for method " + methodId);
        return result;
    }

    /**
     * Get rolling score zones for PAI method (7-day EWMA)
     */
    public List<RollingScoreData> getRollingScoreZones(int deviceId, int methodId,
                                                       int startDate, int endDate) {
        List<RollingScoreData> result = new ArrayList<>();
        SQLiteDatabase db = dbManager.getWritableDatabase();

        if (db == null) {
            AppLogger.e(TAG, "Database not available");
            return result;
        }

        AppLogger.d(TAG, String.format("getRollingScoreZones: device=%d, method=%d, range=%d to %d",
                deviceId, methodId, startDate, endDate));

        String lowColumn, modColumn, highColumn;

        if (methodId == AppConstants.TrimpMethods.PAI) {
            lowColumn = AppConstants.Columns.ROLLING_SCORE_LOW_PAI;
            modColumn = AppConstants.Columns.ROLLING_SCORE_MODERATE_PAI;
            highColumn = AppConstants.Columns.ROLLING_SCORE_HIGH_PAI;
        } else {
            lowColumn = AppConstants.Columns.ROLLING_SCORE_LOW_EWMA;
            modColumn = AppConstants.Columns.ROLLING_SCORE_MODERATE_EWMA;
            highColumn = AppConstants.Columns.ROLLING_SCORE_HIGH_EWMA;
        }

        String sql = "SELECT LOCAL_DATE, " +
                lowColumn + ", " +
                modColumn + ", " +
                highColumn +
                " FROM " + AppConstants.PaiesqueTables.TRIMP_SCORES + " " +
                "WHERE DEVICE_ID = ? AND METHOD_ID = ? AND LOCAL_DATE BETWEEN ? AND ? " +
                "AND " + lowColumn + " IS NOT NULL " +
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

        AppLogger.d(TAG, "getRollingScoreZones: returning " + result.size() + " items");
        return result;
    }

    /**
     * Get rolling score EWMA for non-PAI methods
     */
    public List<RollingScoreData> getRollingScoreEWMA(int deviceId, int methodId,
                                                      int startDate, int endDate) {
        List<RollingScoreData> result = new ArrayList<>();
        SQLiteDatabase db = dbManager.getWritableDatabase();

        if (db == null) {
            AppLogger.e(TAG, "Database not available");
            return result;
        }

        AppLogger.d(TAG, String.format("getRollingScoreEWMA: device=%d, method=%d, range=%d to %d",
                deviceId, methodId, startDate, endDate));

        String sql = "SELECT LOCAL_DATE, " +
                AppConstants.Columns.ROLLING_SCORE_LOW_EWMA + ", " +
                AppConstants.Columns.ROLLING_SCORE_MODERATE_EWMA + ", " +
                AppConstants.Columns.ROLLING_SCORE_HIGH_EWMA +
                " FROM " + AppConstants.PaiesqueTables.TRIMP_SCORES + " " +
                "WHERE DEVICE_ID = ? AND METHOD_ID = ? AND LOCAL_DATE BETWEEN ? AND ? " +
                "AND " + AppConstants.Columns.ROLLING_SCORE_LOW_EWMA + " IS NOT NULL " +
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
                double low = cursor.getDouble(1);
                double mod = cursor.getDouble(2);
                double high = cursor.getDouble(3);

                LocalDate date = intToLocalDate(dateInt);
                if (date != null) {
                    result.add(new RollingScoreData(date, low, mod, high));
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error querying rolling score EWMA", e);
        }

        AppLogger.d(TAG, "getRollingScoreEWMA: returning " + result.size() + " items");
        return result;
    }

    /**
     * Get rolling time sums from TRIMP_SCORES
     */
    public List<RollingTimeData> getRollingTimeSums(int deviceId, int methodId,
                                                    int startDate, int endDate) {
        List<RollingTimeData> result = new ArrayList<>();
        SQLiteDatabase db = dbManager.getWritableDatabase();

        if (db == null) {
            AppLogger.e(TAG, "Database not available");
            return result;
        }

        String sql = "SELECT LOCAL_DATE, " +
                AppConstants.Columns.ROLLING_TIME_LOW_SECONDS + ", " +
                AppConstants.Columns.ROLLING_TIME_MODERATE_SECONDS + ", " +
                AppConstants.Columns.ROLLING_TIME_HIGH_SECONDS +
                " FROM " + AppConstants.PaiesqueTables.TRIMP_SCORES + " " +
                "WHERE DEVICE_ID = ? AND METHOD_ID = ? AND LOCAL_DATE BETWEEN ? AND ? " +
                "AND " + AppConstants.Columns.ROLLING_TIME_LOW_SECONDS + " IS NOT NULL " +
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
                double low = cursor.getDouble(1);
                double mod = cursor.getDouble(2);
                double high = cursor.getDouble(3);

                LocalDate date = intToLocalDate(dateInt);
                if (date != null) {
                    result.add(new RollingTimeData(date, low, mod, high));
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error querying rolling time sums", e);
        }

        return result;
    }

    /**
     * Get daily zone target achievements from TRIMP_SCORES
     * Returns map of date -> [lowAchievement%, modAchievement%, highAchievement%] (0-100)
     */
    public Map<LocalDate, double[]> getDailyZoneAchievements(int deviceId, int methodId,
                                                             int startDate, int endDate) {
        Map<LocalDate, double[]> result = new HashMap<>();
        SQLiteDatabase db = dbManager.getWritableDatabase();

        if (db == null) {
            AppLogger.e(TAG, "Database not available");
            return result;
        }

        String sql = "SELECT LOCAL_DATE, " +
                AppConstants.Columns.DAILY_ZONE_ACHIEVEMENT_LOW + ", " +
                AppConstants.Columns.DAILY_ZONE_ACHIEVEMENT_MODERATE + ", " +
                AppConstants.Columns.DAILY_ZONE_ACHIEVEMENT_HIGH +
                " FROM " + AppConstants.PaiesqueTables.TRIMP_SCORES + " " +
                "WHERE DEVICE_ID = ? AND METHOD_ID = ? AND LOCAL_DATE BETWEEN ? AND ? " +
                "AND " + AppConstants.Columns.DAILY_ZONE_ACHIEVEMENT_LOW + " IS NOT NULL " +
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
                double lowAchievement = cursor.getDouble(1);
                double modAchievement = cursor.getDouble(2);
                double highAchievement = cursor.getDouble(3);

                LocalDate date = intToLocalDate(dateInt);
                if (date != null) {
                    result.put(date, new double[]{lowAchievement, modAchievement, highAchievement});
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error querying daily zone achievements", e);
        }

        AppLogger.d(TAG, "getDailyZoneAchievements: returning " + result.size() + " days");
        return result;
    }

    /**
     * Get rolling zone percentages from TRIMP_SCORES
     */
    public Map<LocalDate, double[]> getRollingZonePercentages(int deviceId, int methodId,
                                                              int startDate, int endDate) {
        Map<LocalDate, double[]> result = new HashMap<>();
        SQLiteDatabase db = dbManager.getWritableDatabase();

        if (db == null) {
            AppLogger.e(TAG, "Database not available");
            return result;
        }

        String sql = "SELECT LOCAL_DATE, " +
                AppConstants.Columns.ROLLING_ZONE_LOW_PERCENT + ", " +
                AppConstants.Columns.ROLLING_ZONE_MODERATE_PERCENT + ", " +
                AppConstants.Columns.ROLLING_ZONE_HIGH_PERCENT +
                " FROM " + AppConstants.PaiesqueTables.TRIMP_SCORES + " " +
                "WHERE DEVICE_ID = ? AND METHOD_ID = ? AND LOCAL_DATE BETWEEN ? AND ? " +
                "AND " + AppConstants.Columns.ROLLING_ZONE_LOW_PERCENT + " IS NOT NULL " +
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
                double lowPct = cursor.getDouble(1);
                double modPct = cursor.getDouble(2);
                double highPct = cursor.getDouble(3);

                LocalDate date = intToLocalDate(dateInt);
                if (date != null) {
                    result.put(date, new double[]{lowPct, modPct, highPct});
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error querying rolling zone percentages", e);
        }

        AppLogger.d(TAG, "getRollingZonePercentages: returning " + result.size() + " days");
        return result;
    }

    /**
     * Get zone percentages from TRIMP_SCORES (daily)
     */
    public Map<LocalDate, double[]> getZonePercentages(int deviceId, int methodId,
                                                       int startDate, int endDate) {
        Map<LocalDate, double[]> result = new HashMap<>();
        SQLiteDatabase db = dbManager.getWritableDatabase();

        if (db == null) {
            AppLogger.e(TAG, "Database not available");
            return result;
        }

        String sql = "SELECT LOCAL_DATE, " +
                AppConstants.Columns.ZONE_LOW_PERCENT + ", " +
                AppConstants.Columns.ZONE_MODERATE_PERCENT + ", " +
                AppConstants.Columns.ZONE_HIGH_PERCENT +
                " FROM " + AppConstants.PaiesqueTables.TRIMP_SCORES + " " +
                "WHERE DEVICE_ID = ? AND METHOD_ID = ? AND LOCAL_DATE BETWEEN ? AND ? " +
                "AND " + AppConstants.Columns.ZONE_LOW_PERCENT + " IS NOT NULL " +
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
                double lowPct = cursor.getDouble(1);
                double modPct = cursor.getDouble(2);
                double highPct = cursor.getDouble(3);

                LocalDate date = intToLocalDate(dateInt);
                if (date != null) {
                    result.put(date, new double[]{lowPct, modPct, highPct, lowPct + modPct});
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error querying zone percentages", e);
        }

        return result;
    }

    /**
     * Get TRIMP EWMA values from TRIMP_SCORES
     */
    public Map<LocalDate, double[]> getTrimpEwmaValues(int deviceId, int methodId,
                                                       int startDate, int endDate) {
        Map<LocalDate, double[]> result = new HashMap<>();
        SQLiteDatabase db = dbManager.getWritableDatabase();

        if (db == null) {
            AppLogger.e(TAG, "Database not available");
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

        return result;
    }

    /**
     * Get polarized scores from TRIMP_SCORES
     */
    public Map<LocalDate, double[]> getPolarizedScores(int deviceId, int methodId,
                                                       int startDate, int endDate) {
        Map<LocalDate, double[]> result = new HashMap<>();
        SQLiteDatabase db = dbManager.getWritableDatabase();

        if (db == null) {
            AppLogger.e(TAG, "Database not available");
            return result;
        }

        String sql = "SELECT LOCAL_DATE, " +
                AppConstants.Columns.POLARIZED_SCORE + ", " +
                AppConstants.Columns.ROLLING_POLARIZED_SCORE +
                " FROM " + AppConstants.PaiesqueTables.TRIMP_SCORES + " " +
                "WHERE DEVICE_ID = ? AND METHOD_ID = ? AND LOCAL_DATE BETWEEN ? AND ? " +
                "AND " + AppConstants.Columns.POLARIZED_SCORE + " IS NOT NULL " +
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
                double polScore = cursor.getDouble(1);
                double rollingPolScore = cursor.getDouble(2);

                LocalDate date = intToLocalDate(dateInt);
                if (date != null) {
                    result.put(date, new double[]{polScore, rollingPolScore});
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error querying polarized scores", e);
        }

        return result;
    }

    /**
     * Get rolling zone target achievements from TRIMP_SCORES
     * Returns map of date -> [lowAchievement%, modAchievement%, highAchievement%] (0-100)
     */
    public Map<LocalDate, double[]> getRollingZoneAchievements(int deviceId, int methodId,
                                                               int startDate, int endDate) {
        // Keep: essential parameters for debugging
        AppLogger.d(TAG, String.format("getRollingZoneAchievements: device=%d, method=%d, range=%d-%d",
                deviceId, methodId, startDate, endDate));

        Map<LocalDate, double[]> result = new HashMap<>();
        SQLiteDatabase db = dbManager.getWritableDatabase();

        if (db == null) {
            AppLogger.e(TAG, "Database not available for rolling zone achievements");
            return result;
        }

        String sql = "SELECT LOCAL_DATE, " +
                "ROLLING_ZONE_ACHIEVEMENT_LOW, " +
                "ROLLING_ZONE_ACHIEVEMENT_MODERATE, " +
                "ROLLING_ZONE_ACHIEVEMENT_HIGH " +
                "FROM " + AppConstants.PaiesqueTables.TRIMP_SCORES + " " +
                "WHERE DEVICE_ID = ? AND METHOD_ID = ? AND LOCAL_DATE BETWEEN ? AND ? " +
                "AND ROLLING_ZONE_ACHIEVEMENT_LOW IS NOT NULL " +
                "ORDER BY LOCAL_DATE";

        String[] args = new String[]{
                String.valueOf(deviceId),
                String.valueOf(methodId),
                String.valueOf(startDate),
                String.valueOf(endDate)
        };

        try (Cursor cursor = db.rawQuery(sql, args)) {
            if (cursor == null) {
                AppLogger.e(TAG, "Cursor is null for rolling zone achievements query");
                return result;
            }

            int rowCount = 0;
            while (cursor.moveToNext()) {
                rowCount++;
                try {
                    int dateInt = cursor.getInt(0);
                    double lowAchievement = cursor.getDouble(1);
                    double modAchievement = cursor.getDouble(2);
                    double highAchievement = cursor.getDouble(3);

                    LocalDate date = intToLocalDate(dateInt);
                    if (date != null) {
                        result.put(date, new double[]{lowAchievement, modAchievement, highAchievement});
                    }
                } catch (Exception e) {
                    AppLogger.e(TAG, "Error parsing row " + rowCount, e);
                }
            }

            // Keep: summary of what was loaded
            AppLogger.d(TAG, "Loaded " + result.size() + " rolling zone achievement records");

        } catch (Exception e) {
            AppLogger.e(TAG, "Error querying rolling zone achievements", e);
        }

        return result;
    }

    /**
     * Get RHR trend data for device and date range
     * Returns map of date -> [rhrValue, rhr7dEwma, rhr30dEwma, rhrAcwr]
     * Returns null for dates with no data
     */
    public Map<LocalDate, double[]> getRhrTrendData(int deviceId, int startDate, int endDate) {
        Map<LocalDate, double[]> result = new HashMap<>();
        SQLiteDatabase db = dbManager.getWritableDatabase();

        if (db == null) {
            AppLogger.e(TAG, "Database not available for RHR trend query");
            return result;
        }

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

        try (Cursor cursor = db.rawQuery(sql, args)) {
            while (cursor.moveToNext()) {
                int dateInt = cursor.getInt(0);
                int rhrValue = cursor.getInt(1);

                if (cursor.isNull(2) || cursor.isNull(3) || cursor.isNull(4)) {
                    continue;
                }

                double rhr7dEwma = cursor.getDouble(2);
                double rhr30dEwma = cursor.getDouble(3);
                double rhrAcwr = cursor.getDouble(4);

                LocalDate date = intToLocalDate(dateInt);
                if (date != null) {
                    result.put(date, new double[]{rhrValue, rhr7dEwma, rhr30dEwma, rhrAcwr});
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error querying RHR trend data", e);
        }

        AppLogger.d(TAG, "getRhrTrendData: loaded " + result.size() + " days with trend data");
        return result;
    }

    /**
     * Get HRV trend data for device and date range
     * Returns map of date -> [hrvAvg, hrv7dEwma, hrv30dEwma, hrvAcwr]
     * Returns null for dates with no data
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

                if (cursor.isNull(2) || cursor.isNull(3) || cursor.isNull(4)) {
                    continue;
                }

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

    // Helper methods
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

    private int localDateToInt(LocalDate date) {
        return date.getYear() * 10000 + date.getMonthValue() * 100 + date.getDayOfMonth();
    }
}