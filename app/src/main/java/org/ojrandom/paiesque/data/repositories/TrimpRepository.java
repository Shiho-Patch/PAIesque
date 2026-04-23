package org.ojrandom.paiesque.data.repositories;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.calculation.trimp.TrimpCalculator;
import org.ojrandom.paiesque.logging.QueryLogger;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * Repository for DAILY_TRAINING_METRICS table
 * Now handles all training-related metrics
 */
public class TrimpRepository {
    private static final String TAG = "TrimpRepository";
    private final SQLiteDatabase database;

    public TrimpRepository(SQLiteDatabase database) {
        this.database = database;
    }

    public void storeDailyTrimpScores(Map<LocalDate, Map<Integer, TrimpCalculator.DailyTrimpResult>> dailyResults,
                                      Map<LocalDate, Map<Integer, TrainingMetrics>> trainingMetrics,
                                      int deviceId) {
        if (dailyResults == null || dailyResults.isEmpty()) {
            AppLogger.w(TAG, "storeDailyTrimpScores: No results to store");
            return;
        }

        AppLogger.i(TAG, String.format("storeDailyTrimpScores: Storing %d days for device %d",
                dailyResults.size(), deviceId));

        database.beginTransaction();
        try {
            for (Map.Entry<LocalDate, Map<Integer, TrimpCalculator.DailyTrimpResult>> dayEntry : dailyResults.entrySet()) {
                LocalDate date = dayEntry.getKey();
                int dateInt = date.getYear() * 10000 + date.getMonthValue() * 100 + date.getDayOfMonth();

                // Get training metrics for this day if available
                Map<Integer, TrainingMetrics> metricsForDay = trainingMetrics != null ?
                        trainingMetrics.get(date) : new HashMap<>();

                for (Map.Entry<Integer, TrimpCalculator.DailyTrimpResult> methodEntry : dayEntry.getValue().entrySet()) {
                    int methodId = methodEntry.getKey();
                    TrimpCalculator.DailyTrimpResult result = methodEntry.getValue();

                    // Get metrics for this method
                    TrainingMetrics metrics = metricsForDay.get(methodId);

                    ContentValues values = new ContentValues();
                    values.put("LOCAL_DATE", dateInt);
                    values.put("DEVICE_ID", deviceId);
                    values.put("METHOD_ID", methodId);

                    // Daily TRIMP score
                    values.put("TRIMP_SCORE", result.totalTrimp);

                    // Time in zones (seconds) - daily values from calculator
                    values.put("TIME_LOW_SECONDS", result.secondsLow);
                    values.put("TIME_MODERATE_SECONDS", result.secondsModerate);
                    values.put("TIME_HIGH_SECONDS", result.secondsHigh);

                    // TRIMP accumulated in zones - daily values from calculator
                    values.put("SCORE_LOW", result.scoreLow);
                    values.put("SCORE_MODERATE", result.scoreModerate);
                    values.put("SCORE_HIGH", result.scoreHigh);

                    // Zone percentages - DAILY
                    if (metrics != null && metrics.zoneLowPct != null) {
                        values.put(AppConstants.Columns.ZONE_LOW_PERCENT, metrics.zoneLowPct);
                        values.put(AppConstants.Columns.ZONE_MODERATE_PERCENT, metrics.zoneModeratePct);
                        values.put(AppConstants.Columns.ZONE_HIGH_PERCENT, metrics.zoneHighPct);
                    }

                    // Rolling zone percentages (actual percentages)
                    if (metrics != null && metrics.rollingZoneLowPct != null) {
                        values.put(AppConstants.Columns.ROLLING_ZONE_LOW_PERCENT, metrics.rollingZoneLowPct);
                        values.put(AppConstants.Columns.ROLLING_ZONE_MODERATE_PERCENT, metrics.rollingZoneModeratePct);
                        values.put(AppConstants.Columns.ROLLING_ZONE_HIGH_PERCENT, metrics.rollingZoneHighPct);
                    }

                    // Rolling zone target achievements (7-day avg)
                    if (metrics != null && metrics.rollingZoneAchievementLow != null) {
                        values.put(AppConstants.Columns.ROLLING_ZONE_ACHIEVEMENT_LOW, metrics.rollingZoneAchievementLow);
                        values.put(AppConstants.Columns.ROLLING_ZONE_ACHIEVEMENT_MODERATE, metrics.rollingZoneAchievementModerate);
                        values.put(AppConstants.Columns.ROLLING_ZONE_ACHIEVEMENT_HIGH, metrics.rollingZoneAchievementHigh);
                    }

                    // Daily zone target achievements
                    if (metrics != null && metrics.dailyZoneAchievementLow != null) {
                        values.put(AppConstants.Columns.DAILY_ZONE_ACHIEVEMENT_LOW, metrics.dailyZoneAchievementLow);
                        values.put(AppConstants.Columns.DAILY_ZONE_ACHIEVEMENT_MODERATE, metrics.dailyZoneAchievementModerate);
                        values.put(AppConstants.Columns.DAILY_ZONE_ACHIEVEMENT_HIGH, metrics.dailyZoneAchievementHigh);
                    }

                    // Rolling score columns - PAI specific (7-day EWMA)
                    if (metrics != null && metrics.rollingScorePaiLow != null) {
                        values.put(AppConstants.Columns.ROLLING_SCORE_LOW_PAI, metrics.rollingScorePaiLow);
                        values.put(AppConstants.Columns.ROLLING_SCORE_MODERATE_PAI, metrics.rollingScorePaiModerate);
                        values.put(AppConstants.Columns.ROLLING_SCORE_HIGH_PAI, metrics.rollingScorePaiHigh);
                    }

                    // Rolling score columns - EWMA (for other methods, configurable window)
                    if (metrics != null && metrics.rollingScoreLowEwma != null) {
                        values.put(AppConstants.Columns.ROLLING_SCORE_LOW_EWMA, metrics.rollingScoreLowEwma);
                        values.put(AppConstants.Columns.ROLLING_SCORE_MODERATE_EWMA, metrics.rollingScoreModerateEwma);
                        values.put(AppConstants.Columns.ROLLING_SCORE_HIGH_EWMA, metrics.rollingScoreHighEwma);
                    }

                    // Legacy rolling score columns (simple sum) - kept for CSV export compatibility
                    values.put(AppConstants.Columns.ROLLING_SCORE_LOW, 0.0);
                    values.put(AppConstants.Columns.ROLLING_SCORE_MODERATE, 0.0);
                    values.put(AppConstants.Columns.ROLLING_SCORE_HIGH, 0.0);

                    // Rolling time sums
                    if (metrics != null && metrics.rollingTimeLowSeconds != null) {
                        values.put(AppConstants.Columns.ROLLING_TIME_LOW_SECONDS, metrics.rollingTimeLowSeconds);
                        values.put(AppConstants.Columns.ROLLING_TIME_MODERATE_SECONDS, metrics.rollingTimeModerateSeconds);
                        values.put(AppConstants.Columns.ROLLING_TIME_HIGH_SECONDS, metrics.rollingTimeHighSeconds);
                    }

                    // Polarized score
                    if (metrics != null && metrics.polarizedScore != null) {
                        values.put(AppConstants.Columns.POLARIZED_SCORE, metrics.polarizedScore);
                    }

                    // Rolling polarized score
                    if (metrics != null && metrics.rollingPolarizedScore != null) {
                        values.put(AppConstants.Columns.ROLLING_POLARIZED_SCORE, metrics.rollingPolarizedScore);
                    }

                    // EWMA values
                    if (metrics != null && metrics.acwrEwma != null) {
                        values.put(AppConstants.Columns.TRIMP_EWMA_7D, metrics.ewma7d);
                        values.put(AppConstants.Columns.TRIMP_EWMA_30D, metrics.ewma30d);
                        values.put(AppConstants.Columns.TRIMP_ACWR, metrics.acwrEwma);
                    }

                    values.put("LAST_UPDATED", System.currentTimeMillis() / 1000);

                    database.insertWithOnConflict(
                            AppConstants.Tables.DAILY_TRAINING_METRICS,
                            null,
                            values,
                            SQLiteDatabase.CONFLICT_REPLACE
                    );
                }
            }
            database.setTransactionSuccessful();
            AppLogger.i(TAG, "Stored " + dailyResults.size() + " days of TRIMP scores with all metrics");

        } catch (Exception e) {
            AppLogger.e(TAG, "Error storing TRIMP scores", e);
        } finally {
            database.endTransaction();
        }
    }

    /**
     * Update EWMA values for an existing TRIMP record
     */
    public void updateTrimpEwmaValues(int deviceId, int methodId, LocalDate date,
                                      Double ewma7d, Double ewma30d, Double acwr) {
        int dateInt = date.getYear() * 10000 + date.getMonthValue() * 100 + date.getDayOfMonth();

        ContentValues values = new ContentValues();
        if (ewma7d != null) values.put(AppConstants.Columns.TRIMP_EWMA_7D, ewma7d);
        if (ewma30d != null) values.put(AppConstants.Columns.TRIMP_EWMA_30D, ewma30d);
        if (acwr != null) values.put(AppConstants.Columns.TRIMP_ACWR, acwr);
        values.put("LAST_UPDATED", System.currentTimeMillis() / 1000);

        String whereClause = "DEVICE_ID = ? AND METHOD_ID = ? AND LOCAL_DATE = ?";
        String[] whereArgs = new String[]{
                String.valueOf(deviceId),
                String.valueOf(methodId),
                String.valueOf(dateInt)
        };

        try {
            database.update(
                    AppConstants.Tables.DAILY_TRAINING_METRICS,
                    values,
                    whereClause,
                    whereArgs
            );
        } catch (Exception e) {
            AppLogger.e(TAG, "Error updating TRIMP EWMA values", e);
        }
    }

    /**
     * Load historical TRIMP scores for a specific method
     */
    public TreeMap<LocalDate, Double> loadTrimpScores(int deviceId, int methodId) {
        TreeMap<LocalDate, Double> results = new TreeMap<>();

        String sql = "SELECT LOCAL_DATE, TRIMP_SCORE FROM " +
                AppConstants.Tables.DAILY_TRAINING_METRICS +
                " WHERE DEVICE_ID = ? AND METHOD_ID = ? ORDER BY LOCAL_DATE";

        String[] args = new String[]{String.valueOf(deviceId), String.valueOf(methodId)};

        long startTime = System.currentTimeMillis();

        try (Cursor cursor = database.rawQuery(sql, args)) {
            QueryLogger.logQuery(TAG, sql, args, startTime, cursor);

            while (cursor.moveToNext()) {
                int dateInt = cursor.getInt(0);
                double score = cursor.getDouble(1);

                LocalDate date = intToLocalDate(dateInt);
                if (date != null) {
                    results.put(date, score);
                }
            }

            if (!results.isEmpty()) {
                AppLogger.d(TAG, String.format("Loaded %d TRIMP scores for device=%d, method=%d (range: %s to %s)",
                        results.size(), deviceId, methodId, results.firstKey(), results.lastKey()));
            }

        } catch (Exception e) {
            AppLogger.e(TAG, "Error loading TRIMP scores", e);
        }

        return results;
    }

    /**
     * Load TRIMP EWMA values for a specific method
     */
    public Map<LocalDate, double[]> loadTrimpEwmaValues(int deviceId, int methodId) {
        Map<LocalDate, double[]> results = new HashMap<>();

        String sql = "SELECT LOCAL_DATE, TRIMP_EWMA_7D, TRIMP_EWMA_30D, TRIMP_ACWR " +
                "FROM " + AppConstants.Tables.DAILY_TRAINING_METRICS + " " +
                "WHERE DEVICE_ID = ? AND METHOD_ID = ? " +
                "AND TRIMP_EWMA_7D IS NOT NULL " +
                "ORDER BY LOCAL_DATE";

        try (Cursor cursor = database.rawQuery(sql, new String[]{
                String.valueOf(deviceId),
                String.valueOf(methodId)
        })) {
            while (cursor.moveToNext()) {
                int dateInt = cursor.getInt(0);
                double ewma7d = cursor.getDouble(1);
                double ewma30d = cursor.getDouble(2);
                double acwr = cursor.getDouble(3);

                LocalDate date = intToLocalDate(dateInt);
                if (date != null) {
                    results.put(date, new double[]{ewma7d, ewma30d, acwr});
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error loading TRIMP EWMA values for method " + methodId, e);
        }

        return results;
    }

    /**
     * Load SCORE zone data for a specific method from DAILY_TRAINING_METRICS table
     * Returns map of date -> [scoreLow, scoreModerate, scoreHigh]
     */
    public Map<LocalDate, double[]> loadZoneScoreData(int deviceId, int methodId) {
        Map<LocalDate, double[]> results = new HashMap<>();

        String sql = "SELECT LOCAL_DATE, SCORE_LOW, SCORE_MODERATE, SCORE_HIGH " +
                "FROM " + AppConstants.Tables.DAILY_TRAINING_METRICS + " " +
                "WHERE DEVICE_ID = ? AND METHOD_ID = ? " +
                "ORDER BY LOCAL_DATE";

        try (Cursor cursor = database.rawQuery(sql, new String[]{
                String.valueOf(deviceId),
                String.valueOf(methodId)
        })) {
            while (cursor.moveToNext()) {
                int dateInt = cursor.getInt(0);
                double scoreLow = cursor.getDouble(1);
                double scoreMod = cursor.getDouble(2);
                double scoreHigh = cursor.getDouble(3);

                LocalDate date = intToLocalDate(dateInt);
                if (date != null) {
                    results.put(date, new double[]{scoreLow, scoreMod, scoreHigh});
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error loading score zone data for method " + methodId, e);
        }

        AppLogger.d(TAG, "loadZoneScoreData: loaded " + results.size() + " days for method " + methodId);
        return results;
    }

    /**
     * Load TIME zone data for a specific method from DAILY_TRAINING_METRICS table
     * Returns map of date -> [timeLowSeconds, timeModerateSeconds, timeHighSeconds]
     */
    public Map<LocalDate, double[]> loadZoneTimeData(int deviceId, int methodId) {
        Map<LocalDate, double[]> results = new HashMap<>();

        String sql = "SELECT LOCAL_DATE, TIME_LOW_SECONDS, TIME_MODERATE_SECONDS, TIME_HIGH_SECONDS " +
                "FROM " + AppConstants.Tables.DAILY_TRAINING_METRICS + " " +
                "WHERE DEVICE_ID = ? AND METHOD_ID = ? " +
                "ORDER BY LOCAL_DATE";

        try (Cursor cursor = database.rawQuery(sql, new String[]{
                String.valueOf(deviceId),
                String.valueOf(methodId)
        })) {
            while (cursor.moveToNext()) {
                int dateInt = cursor.getInt(0);
                double timeLow = cursor.getDouble(1);
                double timeMod = cursor.getDouble(2);
                double timeHigh = cursor.getDouble(3);

                LocalDate date = intToLocalDate(dateInt);
                if (date != null) {
                    results.put(date, new double[]{timeLow, timeMod, timeHigh});
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error loading time zone data for method " + methodId, e);
        }

        return results;
    }

    /**
     * Load zone percentage data for a specific method - DAILY
     * Returns map of date -> [lowPct, moderatePct, highPct]
     */
    public Map<LocalDate, double[]> loadZonePercentages(int deviceId, int methodId) {
        Map<LocalDate, double[]> results = new HashMap<>();

        String sql = "SELECT LOCAL_DATE, " +
                AppConstants.Columns.ZONE_LOW_PERCENT + ", " +
                AppConstants.Columns.ZONE_MODERATE_PERCENT + ", " +
                AppConstants.Columns.ZONE_HIGH_PERCENT +
                " FROM " + AppConstants.Tables.DAILY_TRAINING_METRICS + " " +
                "WHERE DEVICE_ID = ? AND METHOD_ID = ? " +
                "AND " + AppConstants.Columns.ZONE_LOW_PERCENT + " IS NOT NULL " +
                "ORDER BY LOCAL_DATE";

        try (Cursor cursor = database.rawQuery(sql, new String[]{
                String.valueOf(deviceId),
                String.valueOf(methodId)
        })) {
            while (cursor.moveToNext()) {
                int dateInt = cursor.getInt(0);
                double lowPct = cursor.getDouble(1);
                double modPct = cursor.getDouble(2);
                double highPct = cursor.getDouble(3);

                LocalDate date = intToLocalDate(dateInt);
                if (date != null) {
                    results.put(date, new double[]{lowPct, modPct, highPct});
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error loading zone percentages for method " + methodId, e);
        }

        return results;
    }

    /**
     * Load rolling zone percentages for a specific method - ROLLING (7-day averages)
     * Returns map of date -> [lowPct, moderatePct, highPct]
     */
    public Map<LocalDate, double[]> loadRollingZonePercentages(int deviceId, int methodId) {
        Map<LocalDate, double[]> results = new HashMap<>();

        String sql = "SELECT LOCAL_DATE, " +
                AppConstants.Columns.ROLLING_ZONE_LOW_PERCENT + ", " +
                AppConstants.Columns.ROLLING_ZONE_MODERATE_PERCENT + ", " +
                AppConstants.Columns.ROLLING_ZONE_HIGH_PERCENT +
                " FROM " + AppConstants.Tables.DAILY_TRAINING_METRICS + " " +
                "WHERE DEVICE_ID = ? AND METHOD_ID = ? " +
                "AND " + AppConstants.Columns.ROLLING_ZONE_LOW_PERCENT + " IS NOT NULL " +
                "ORDER BY LOCAL_DATE";

        try (Cursor cursor = database.rawQuery(sql, new String[]{
                String.valueOf(deviceId),
                String.valueOf(methodId)
        })) {
            while (cursor.moveToNext()) {
                int dateInt = cursor.getInt(0);
                double lowPct = cursor.getDouble(1);
                double modPct = cursor.getDouble(2);
                double highPct = cursor.getDouble(3);

                LocalDate date = intToLocalDate(dateInt);
                if (date != null) {
                    results.put(date, new double[]{lowPct, modPct, highPct});
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error loading rolling zone percentages for method " + methodId, e);
        }

        return results;
    }

    /**
     * Load rolling zone target achievements (7-day avg)
     * Returns map of date -> [lowAchievement, moderateAchievement, highAchievement]
     */
    public Map<LocalDate, double[]> loadRollingZoneAchievements(int deviceId, int methodId) {
        Map<LocalDate, double[]> results = new HashMap<>();

        String sql = "SELECT LOCAL_DATE, " +
                AppConstants.Columns.ROLLING_ZONE_ACHIEVEMENT_LOW + ", " +
                AppConstants.Columns.ROLLING_ZONE_ACHIEVEMENT_MODERATE + ", " +
                AppConstants.Columns.ROLLING_ZONE_ACHIEVEMENT_HIGH +
                " FROM " + AppConstants.Tables.DAILY_TRAINING_METRICS + " " +
                "WHERE DEVICE_ID = ? AND METHOD_ID = ? " +
                "AND " + AppConstants.Columns.ROLLING_ZONE_ACHIEVEMENT_LOW + " IS NOT NULL " +
                "ORDER BY LOCAL_DATE";

        try (Cursor cursor = database.rawQuery(sql, new String[]{
                String.valueOf(deviceId),
                String.valueOf(methodId)
        })) {
            while (cursor.moveToNext()) {
                int dateInt = cursor.getInt(0);
                double lowAchievement = cursor.getDouble(1);
                double modAchievement = cursor.getDouble(2);
                double highAchievement = cursor.getDouble(3);

                LocalDate date = intToLocalDate(dateInt);
                if (date != null) {
                    results.put(date, new double[]{lowAchievement, modAchievement, highAchievement});
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error loading rolling zone achievements for method " + methodId, e);
        }

        return results;
    }

    /**
     * Load daily zone target achievements
     * Returns map of date -> [lowAchievement, moderateAchievement, highAchievement]
     */
    public Map<LocalDate, double[]> loadDailyZoneAchievements(int deviceId, int methodId) {
        Map<LocalDate, double[]> results = new HashMap<>();

        String sql = "SELECT LOCAL_DATE, " +
                AppConstants.Columns.DAILY_ZONE_ACHIEVEMENT_LOW + ", " +
                AppConstants.Columns.DAILY_ZONE_ACHIEVEMENT_MODERATE + ", " +
                AppConstants.Columns.DAILY_ZONE_ACHIEVEMENT_HIGH +
                " FROM " + AppConstants.Tables.DAILY_TRAINING_METRICS + " " +
                "WHERE DEVICE_ID = ? AND METHOD_ID = ? " +
                "AND " + AppConstants.Columns.DAILY_ZONE_ACHIEVEMENT_LOW + " IS NOT NULL " +
                "ORDER BY LOCAL_DATE";

        try (Cursor cursor = database.rawQuery(sql, new String[]{
                String.valueOf(deviceId),
                String.valueOf(methodId)
        })) {
            while (cursor.moveToNext()) {
                int dateInt = cursor.getInt(0);
                double lowAchievement = cursor.getDouble(1);
                double modAchievement = cursor.getDouble(2);
                double highAchievement = cursor.getDouble(3);

                LocalDate date = intToLocalDate(dateInt);
                if (date != null) {
                    results.put(date, new double[]{lowAchievement, modAchievement, highAchievement});
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error loading daily zone achievements for method " + methodId, e);
        }

        AppLogger.d(TAG, "loadDailyZoneAchievements: returning " + results.size() + " days");
        return results;
    }

    /**
     * Load rolling score PAI values (7-day EWMA)
     * Returns map of date -> [lowEWMA, moderateEWMA, highEWMA]
     */
    public Map<LocalDate, double[]> loadRollingScorePai(int deviceId, int methodId) {
        Map<LocalDate, double[]> results = new HashMap<>();

        String sql = "SELECT LOCAL_DATE, " +
                AppConstants.Columns.ROLLING_SCORE_LOW_PAI + ", " +
                AppConstants.Columns.ROLLING_SCORE_MODERATE_PAI + ", " +
                AppConstants.Columns.ROLLING_SCORE_HIGH_PAI +
                " FROM " + AppConstants.Tables.DAILY_TRAINING_METRICS + " " +
                "WHERE DEVICE_ID = ? AND METHOD_ID = ? " +
                "AND " + AppConstants.Columns.ROLLING_SCORE_LOW_PAI + " IS NOT NULL " +
                "ORDER BY LOCAL_DATE";

        try (Cursor cursor = database.rawQuery(sql, new String[]{
                String.valueOf(deviceId),
                String.valueOf(methodId)
        })) {
            while (cursor.moveToNext()) {
                int dateInt = cursor.getInt(0);
                double low = cursor.getDouble(1);
                double mod = cursor.getDouble(2);
                double high = cursor.getDouble(3);

                LocalDate date = intToLocalDate(dateInt);
                if (date != null) {
                    results.put(date, new double[]{low, mod, high});
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error loading rolling score PAI for method " + methodId, e);
        }

        return results;
    }

    /**
     * Load rolling score EWMA for a specific method (non-PAI)
     * Returns map of date -> [lowEWMA, moderateEWMA, highEWMA]
     */
    public Map<LocalDate, double[]> loadRollingScoreEWMA(int deviceId, int methodId) {
        Map<LocalDate, double[]> results = new HashMap<>();

        String sql = "SELECT LOCAL_DATE, " +
                AppConstants.Columns.ROLLING_SCORE_LOW_EWMA + ", " +
                AppConstants.Columns.ROLLING_SCORE_MODERATE_EWMA + ", " +
                AppConstants.Columns.ROLLING_SCORE_HIGH_EWMA +
                " FROM " + AppConstants.Tables.DAILY_TRAINING_METRICS + " " +
                "WHERE DEVICE_ID = ? AND METHOD_ID = ? " +
                "AND " + AppConstants.Columns.ROLLING_SCORE_LOW_EWMA + " IS NOT NULL " +
                "ORDER BY LOCAL_DATE";

        try (Cursor cursor = database.rawQuery(sql, new String[]{
                String.valueOf(deviceId),
                String.valueOf(methodId)
        })) {
            while (cursor.moveToNext()) {
                int dateInt = cursor.getInt(0);
                double low = cursor.getDouble(1);
                double mod = cursor.getDouble(2);
                double high = cursor.getDouble(3);

                LocalDate date = intToLocalDate(dateInt);
                if (date != null) {
                    results.put(date, new double[]{low, mod, high});
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error loading rolling score EWMA for method " + methodId, e);
        }

        return results;
    }

    /**
     * Load rolling time sums for a specific method
     * Returns map of date -> [lowSeconds, moderateSeconds, highSeconds]
     */
    public Map<LocalDate, double[]> loadRollingTimeSums(int deviceId, int methodId) {
        Map<LocalDate, double[]> results = new HashMap<>();

        String sql = "SELECT LOCAL_DATE, " +
                AppConstants.Columns.ROLLING_TIME_LOW_SECONDS + ", " +
                AppConstants.Columns.ROLLING_TIME_MODERATE_SECONDS + ", " +
                AppConstants.Columns.ROLLING_TIME_HIGH_SECONDS +
                " FROM " + AppConstants.Tables.DAILY_TRAINING_METRICS + " " +
                "WHERE DEVICE_ID = ? AND METHOD_ID = ? " +
                "AND " + AppConstants.Columns.ROLLING_TIME_LOW_SECONDS + " IS NOT NULL " +
                "ORDER BY LOCAL_DATE";

        try (Cursor cursor = database.rawQuery(sql, new String[]{
                String.valueOf(deviceId),
                String.valueOf(methodId)
        })) {
            while (cursor.moveToNext()) {
                int dateInt = cursor.getInt(0);
                double low = cursor.getDouble(1);
                double mod = cursor.getDouble(2);
                double high = cursor.getDouble(3);

                LocalDate date = intToLocalDate(dateInt);
                if (date != null) {
                    results.put(date, new double[]{low, mod, high});
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error loading rolling time sums for method " + methodId, e);
        }

        return results;
    }

    /**
     * Load polarized scores for a specific method
     * Returns map of date -> [polarizedScore, rollingPolarizedScore]
     */
    public Map<LocalDate, double[]> loadPolarizedScores(int deviceId, int methodId) {
        Map<LocalDate, double[]> results = new HashMap<>();

        String sql = "SELECT LOCAL_DATE, " +
                AppConstants.Columns.POLARIZED_SCORE + ", " +
                AppConstants.Columns.ROLLING_POLARIZED_SCORE +
                " FROM " + AppConstants.Tables.DAILY_TRAINING_METRICS + " " +
                "WHERE DEVICE_ID = ? AND METHOD_ID = ? " +
                "AND " + AppConstants.Columns.POLARIZED_SCORE + " IS NOT NULL " +
                "ORDER BY LOCAL_DATE";

        try (Cursor cursor = database.rawQuery(sql, new String[]{
                String.valueOf(deviceId),
                String.valueOf(methodId)
        })) {
            while (cursor.moveToNext()) {
                int dateInt = cursor.getInt(0);
                double polScore = cursor.getDouble(1);
                double rollingPolScore = cursor.getDouble(2);

                LocalDate date = intToLocalDate(dateInt);
                if (date != null) {
                    results.put(date, new double[]{polScore, rollingPolScore});
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error loading polarized scores for method " + methodId, e);
        }

        return results;
    }

    /**
     * Get max TRIMP score for scaling
     */
    public double getMaxTrimpScore(int deviceId, int methodId, int startDate, int endDate) {
        String sql = "SELECT MAX(TRIMP_SCORE) FROM " + AppConstants.Tables.DAILY_TRAINING_METRICS +
                " WHERE DEVICE_ID = ? AND METHOD_ID = ? AND LOCAL_DATE BETWEEN ? AND ?";

        try (Cursor cursor = database.rawQuery(sql, new String[]{
                String.valueOf(deviceId),
                String.valueOf(methodId),
                String.valueOf(startDate),
                String.valueOf(endDate)
        })) {
            if (cursor.moveToFirst()) {
                return cursor.getDouble(0);
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error getting max TRIMP score", e);
        }
        return 0;
    }

    /**
     * Get max rolling score PAI for scaling
     */
    public double getMaxRollingScorePai(int deviceId, int methodId, int startDate, int endDate) {
        String sql = "SELECT MAX(" + AppConstants.Columns.ROLLING_SCORE_LOW_PAI + " + " +
                AppConstants.Columns.ROLLING_SCORE_MODERATE_PAI + " + " +
                AppConstants.Columns.ROLLING_SCORE_HIGH_PAI + ") FROM " +
                AppConstants.Tables.DAILY_TRAINING_METRICS +
                " WHERE DEVICE_ID = ? AND METHOD_ID = ? AND LOCAL_DATE BETWEEN ? AND ?";

        try (Cursor cursor = database.rawQuery(sql, new String[]{
                String.valueOf(deviceId),
                String.valueOf(methodId),
                String.valueOf(startDate),
                String.valueOf(endDate)
        })) {
            if (cursor.moveToFirst()) {
                return cursor.getDouble(0);
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error getting max rolling score PAI", e);
        }
        return 0;
    }

    /**
     * Get max rolling score EWMA for scaling
     */
    public double getMaxRollingScoreEWMA(int deviceId, int methodId, int startDate, int endDate) {
        String sql = "SELECT MAX(" + AppConstants.Columns.ROLLING_SCORE_LOW_EWMA + " + " +
                AppConstants.Columns.ROLLING_SCORE_MODERATE_EWMA + " + " +
                AppConstants.Columns.ROLLING_SCORE_HIGH_EWMA + ") FROM " +
                AppConstants.Tables.DAILY_TRAINING_METRICS +
                " WHERE DEVICE_ID = ? AND METHOD_ID = ? AND LOCAL_DATE BETWEEN ? AND ?";

        try (Cursor cursor = database.rawQuery(sql, new String[]{
                String.valueOf(deviceId),
                String.valueOf(methodId),
                String.valueOf(startDate),
                String.valueOf(endDate)
        })) {
            if (cursor.moveToFirst()) {
                return cursor.getDouble(0);
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error getting max rolling score EWMA", e);
        }
        return 0;
    }

    /**
     * Get max rolling time (in hours) for scaling
     */
    public double getMaxRollingHours(int deviceId, int methodId, int startDate, int endDate) {
        String sql = "SELECT MAX((" + AppConstants.Columns.ROLLING_TIME_LOW_SECONDS + " + " +
                AppConstants.Columns.ROLLING_TIME_MODERATE_SECONDS + " + " +
                AppConstants.Columns.ROLLING_TIME_HIGH_SECONDS + ") / 3600.0) FROM " +
                AppConstants.Tables.DAILY_TRAINING_METRICS +
                " WHERE DEVICE_ID = ? AND METHOD_ID = ? AND LOCAL_DATE BETWEEN ? AND ?";

        try (Cursor cursor = database.rawQuery(sql, new String[]{
                String.valueOf(deviceId),
                String.valueOf(methodId),
                String.valueOf(startDate),
                String.valueOf(endDate)
        })) {
            if (cursor.moveToFirst()) {
                return cursor.getDouble(0);
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error getting max rolling hours", e);
        }
        return 0;
    }

    /**
     * Get max ACWR value for scaling
     */
    public double getMaxAcwrValue(int deviceId, int methodId, int startDate, int endDate) {
        String sql = "SELECT MAX(TRIMP_ACWR) FROM " + AppConstants.Tables.DAILY_TRAINING_METRICS +
                " WHERE DEVICE_ID = ? AND METHOD_ID = ? AND LOCAL_DATE BETWEEN ? AND ? " +
                "AND TRIMP_ACWR IS NOT NULL";

        try (Cursor cursor = database.rawQuery(sql, new String[]{
                String.valueOf(deviceId),
                String.valueOf(methodId),
                String.valueOf(startDate),
                String.valueOf(endDate)
        })) {
            if (cursor.moveToFirst()) {
                return cursor.getDouble(0);
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error getting max ACWR value", e);
        }
        return 0;
    }

    /**
     * Batch update all training metrics for a specific date and method
     * Full version with all parameters - WITH PROPER NULL HANDLING
     */
    public void updateTrainingMetrics(int deviceId, int methodId, LocalDate date,
                                      Double zoneLowPct, Double zoneModPct, Double zoneHighPct,
                                      Double rollingZoneLowPct, Double rollingZoneModPct, Double rollingZoneHighPct,
                                      Double rollingScorePaiLow, Double rollingScorePaiMod, Double rollingScorePaiHigh,
                                      Double rollingScoreLowEwma, Double rollingScoreModEwma, Double rollingScoreHighEwma,
                                      Double rollingTimeLow, Double rollingTimeMod, Double rollingTimeHigh,
                                      Double polarizedScore, Double rollingPolarizedScore,
                                      Double rollingZoneAchievementLow,
                                      Double rollingZoneAchievementModerate,
                                      Double rollingZoneAchievementHigh,
                                      Double dailyZoneAchievementLow,
                                      Double dailyZoneAchievementModerate,
                                      Double dailyZoneAchievementHigh) {
        int dateInt = date.getYear() * 10000 + date.getMonthValue() * 100 + date.getDayOfMonth();

        ContentValues values = new ContentValues();
        boolean hasUpdates = false;

        // Daily zone percentages
        if (zoneLowPct != null) {
            values.put(AppConstants.Columns.ZONE_LOW_PERCENT, zoneLowPct);
            values.put(AppConstants.Columns.ZONE_MODERATE_PERCENT, zoneModPct);
            values.put(AppConstants.Columns.ZONE_HIGH_PERCENT, zoneHighPct);
            hasUpdates = true;
        } else {
            values.putNull(AppConstants.Columns.ZONE_LOW_PERCENT);
            values.putNull(AppConstants.Columns.ZONE_MODERATE_PERCENT);
            values.putNull(AppConstants.Columns.ZONE_HIGH_PERCENT);
            hasUpdates = true;
        }

        // Rolling zone percentages
        if (rollingZoneLowPct != null) {
            values.put(AppConstants.Columns.ROLLING_ZONE_LOW_PERCENT, rollingZoneLowPct);
            values.put(AppConstants.Columns.ROLLING_ZONE_MODERATE_PERCENT, rollingZoneModPct);
            values.put(AppConstants.Columns.ROLLING_ZONE_HIGH_PERCENT, rollingZoneHighPct);
            hasUpdates = true;
        } else {
            values.putNull(AppConstants.Columns.ROLLING_ZONE_LOW_PERCENT);
            values.putNull(AppConstants.Columns.ROLLING_ZONE_MODERATE_PERCENT);
            values.putNull(AppConstants.Columns.ROLLING_ZONE_HIGH_PERCENT);
            hasUpdates = true;
        }

        // Rolling zone achievements
        if (rollingZoneAchievementLow != null) {
            values.put(AppConstants.Columns.ROLLING_ZONE_ACHIEVEMENT_LOW, rollingZoneAchievementLow);
            values.put(AppConstants.Columns.ROLLING_ZONE_ACHIEVEMENT_MODERATE, rollingZoneAchievementModerate);
            values.put(AppConstants.Columns.ROLLING_ZONE_ACHIEVEMENT_HIGH, rollingZoneAchievementHigh);
            hasUpdates = true;
        } else {
            values.putNull(AppConstants.Columns.ROLLING_ZONE_ACHIEVEMENT_LOW);
            values.putNull(AppConstants.Columns.ROLLING_ZONE_ACHIEVEMENT_MODERATE);
            values.putNull(AppConstants.Columns.ROLLING_ZONE_ACHIEVEMENT_HIGH);
            hasUpdates = true;
        }

        // Daily zone achievements
        if (dailyZoneAchievementLow != null) {
            values.put(AppConstants.Columns.DAILY_ZONE_ACHIEVEMENT_LOW, dailyZoneAchievementLow);
            values.put(AppConstants.Columns.DAILY_ZONE_ACHIEVEMENT_MODERATE, dailyZoneAchievementModerate);
            values.put(AppConstants.Columns.DAILY_ZONE_ACHIEVEMENT_HIGH, dailyZoneAchievementHigh);
            hasUpdates = true;
        } else {
            values.putNull(AppConstants.Columns.DAILY_ZONE_ACHIEVEMENT_LOW);
            values.putNull(AppConstants.Columns.DAILY_ZONE_ACHIEVEMENT_MODERATE);
            values.putNull(AppConstants.Columns.DAILY_ZONE_ACHIEVEMENT_HIGH);
            hasUpdates = true;
        }

        // Rolling score columns - PAI specific
        if (rollingScorePaiLow != null) {
            values.put(AppConstants.Columns.ROLLING_SCORE_LOW_PAI, rollingScorePaiLow);
            values.put(AppConstants.Columns.ROLLING_SCORE_MODERATE_PAI, rollingScorePaiMod);
            values.put(AppConstants.Columns.ROLLING_SCORE_HIGH_PAI, rollingScorePaiHigh);
            hasUpdates = true;
        } else {
            values.putNull(AppConstants.Columns.ROLLING_SCORE_LOW_PAI);
            values.putNull(AppConstants.Columns.ROLLING_SCORE_MODERATE_PAI);
            values.putNull(AppConstants.Columns.ROLLING_SCORE_HIGH_PAI);
            hasUpdates = true;
        }

        // Rolling score EWMA
        if (rollingScoreLowEwma != null) {
            values.put(AppConstants.Columns.ROLLING_SCORE_LOW_EWMA, rollingScoreLowEwma);
            values.put(AppConstants.Columns.ROLLING_SCORE_MODERATE_EWMA, rollingScoreModEwma);
            values.put(AppConstants.Columns.ROLLING_SCORE_HIGH_EWMA, rollingScoreHighEwma);
            hasUpdates = true;
        } else {
            values.putNull(AppConstants.Columns.ROLLING_SCORE_LOW_EWMA);
            values.putNull(AppConstants.Columns.ROLLING_SCORE_MODERATE_EWMA);
            values.putNull(AppConstants.Columns.ROLLING_SCORE_HIGH_EWMA);
            hasUpdates = true;
        }

        // Rolling time sums
        if (rollingTimeLow != null) {
            values.put(AppConstants.Columns.ROLLING_TIME_LOW_SECONDS, rollingTimeLow);
            values.put(AppConstants.Columns.ROLLING_TIME_MODERATE_SECONDS, rollingTimeMod);
            values.put(AppConstants.Columns.ROLLING_TIME_HIGH_SECONDS, rollingTimeHigh);
            hasUpdates = true;
        } else {
            values.putNull(AppConstants.Columns.ROLLING_TIME_LOW_SECONDS);
            values.putNull(AppConstants.Columns.ROLLING_TIME_MODERATE_SECONDS);
            values.putNull(AppConstants.Columns.ROLLING_TIME_HIGH_SECONDS);
            hasUpdates = true;
        }

        // Polarized scores
        if (polarizedScore != null) {
            values.put(AppConstants.Columns.POLARIZED_SCORE, polarizedScore);
            hasUpdates = true;
        } else {
            values.putNull(AppConstants.Columns.POLARIZED_SCORE);
            hasUpdates = true;
        }

        if (rollingPolarizedScore != null) {
            values.put(AppConstants.Columns.ROLLING_POLARIZED_SCORE, rollingPolarizedScore);
            hasUpdates = true;
        } else {
            values.putNull(AppConstants.Columns.ROLLING_POLARIZED_SCORE);
            hasUpdates = true;
        }

        // Legacy rolling score columns - explicitly set to null
        values.putNull(AppConstants.Columns.ROLLING_SCORE_LOW);
        values.putNull(AppConstants.Columns.ROLLING_SCORE_MODERATE);
        values.putNull(AppConstants.Columns.ROLLING_SCORE_HIGH);

        if (hasUpdates) {
            values.put("LAST_UPDATED", System.currentTimeMillis() / 1000);

            String whereClause = "DEVICE_ID = ? AND METHOD_ID = ? AND LOCAL_DATE = ?";
            String[] whereArgs = new String[]{
                    String.valueOf(deviceId),
                    String.valueOf(methodId),
                    String.valueOf(dateInt)
            };

            int rowsUpdated = database.update(
                    AppConstants.Tables.DAILY_TRAINING_METRICS,
                    values,
                    whereClause,
                    whereArgs
            );

            if (rowsUpdated < 1) {
                AppLogger.w(TAG, String.format("No record found to update for %s method %d", date, methodId));
            }
        }
    }

    /**
     * Simplified version of updateTrainingMetrics for backward compatibility
     */
    public void updateTrainingMetrics(int deviceId, int methodId, LocalDate date,
                                      Double zoneLowPct, Double zoneModPct, Double zoneHighPct,
                                      Double rollingScoreLow, Double rollingScoreMod, Double rollingScoreHigh,
                                      Double rollingTimeLow, Double rollingTimeMod, Double rollingTimeHigh,
                                      Double polarizedScore, Double rollingPolarizedScore) {
        updateTrainingMetrics(deviceId, methodId, date,
                zoneLowPct, zoneModPct, zoneHighPct,
                null, null, null,
                null, null, null,
                rollingScoreLow, rollingScoreMod, rollingScoreHigh,
                rollingTimeLow, rollingTimeMod, rollingTimeHigh,
                polarizedScore, rollingPolarizedScore,
                null, null, null,
                null, null, null);
    }

    /**
     * Update training metrics with INSERT capability for dates without existing rows
     * This method is used for storing EWMA values on rest days
     */
    public void updateTrainingMetricsWithInsert(
            int deviceId,
            int methodId,
            LocalDate date,
            Double trimpScore,
            Double scoreLow,
            Double scoreModerate,
            Double scoreHigh,
            Double timeLowSeconds,
            Double timeModerateSeconds,
            Double timeHighSeconds,
            Double zoneLowPct,
            Double zoneModPct,
            Double zoneHighPct,
            Double rollingZoneLowPct,
            Double rollingZoneModPct,
            Double rollingZoneHighPct,
            Double rollingScorePaiLow,
            Double rollingScorePaiMod,
            Double rollingScorePaiHigh,
            Double rollingScoreLowEwma,
            Double rollingScoreModEwma,
            Double rollingScoreHighEwma,
            Double rollingTimeLow,
            Double rollingTimeMod,
            Double rollingTimeHigh,
            Double polarizedScore,
            Double rollingPolarizedScore,
            Double rollingZoneAchievementLow,
            Double rollingZoneAchievementModerate,
            Double rollingZoneAchievementHigh,
            Double dailyZoneAchievementLow,
            Double dailyZoneAchievementModerate,
            Double dailyZoneAchievementHigh,
            Double ewma7d,
            Double ewma30d,
            Double acwr) {

        int dateInt = date.getYear() * 10000 + date.getMonthValue() * 100 + date.getDayOfMonth();

        // Check if row exists
        String checkSql = "SELECT 1 FROM " + AppConstants.Tables.DAILY_TRAINING_METRICS +
                " WHERE DEVICE_ID = ? AND METHOD_ID = ? AND LOCAL_DATE = ?";
        boolean exists = false;
        try (Cursor cursor = database.rawQuery(checkSql, new String[]{
                String.valueOf(deviceId),
                String.valueOf(methodId),
                String.valueOf(dateInt)
        })) {
            exists = cursor != null && cursor.moveToFirst();
        } catch (Exception e) {
            AppLogger.e(TAG, "Error checking row existence", e);
        }

        if (exists) {
            // Update existing row using the simplified version (13 params)
            updateTrainingMetrics(
                    deviceId,
                    methodId,
                    date,
                    zoneLowPct,
                    zoneModPct,
                    zoneHighPct,
                    rollingScoreLowEwma,
                    rollingScoreModEwma,
                    rollingScoreHighEwma,
                    rollingTimeLow,
                    rollingTimeMod,
                    rollingTimeHigh,
                    polarizedScore,
                    rollingPolarizedScore
            );

            // Update EWMA values separately
            if (ewma7d != null || ewma30d != null || acwr != null) {
                updateTrimpEwmaValues(deviceId, methodId, date, ewma7d, ewma30d, acwr);
            }

            // Update daily zone achievements separately if needed
            if (dailyZoneAchievementLow != null || dailyZoneAchievementModerate != null || dailyZoneAchievementHigh != null) {
                updateDailyZoneAchievements(deviceId, methodId, date,
                        dailyZoneAchievementLow, dailyZoneAchievementModerate, dailyZoneAchievementHigh);
            }

            // Update rolling zone achievements separately if needed
            if (rollingZoneAchievementLow != null || rollingZoneAchievementModerate != null || rollingZoneAchievementHigh != null) {
                updateRollingZoneAchievements(deviceId, methodId, date,
                        rollingZoneAchievementLow, rollingZoneAchievementModerate, rollingZoneAchievementHigh);
            }

            // Update rolling zone percentages separately if needed
            if (rollingZoneLowPct != null || rollingZoneModPct != null || rollingZoneHighPct != null) {
                updateRollingZonePercentages(deviceId, methodId, date,
                        rollingZoneLowPct, rollingZoneModPct, rollingZoneHighPct);
            }

            // Update PAI rolling scores separately if needed
            if (rollingScorePaiLow != null || rollingScorePaiMod != null || rollingScorePaiHigh != null) {
                updateRollingScorePai(deviceId, methodId, date,
                        rollingScorePaiLow, rollingScorePaiMod, rollingScorePaiHigh);
            }

        } else {
            // Insert new row - build ContentValues with all values
            ContentValues values = new ContentValues();
            values.put("LOCAL_DATE", dateInt);
            values.put("DEVICE_ID", deviceId);
            values.put("METHOD_ID", methodId);

            // Daily TRIMP score and time: NOT NULL columns, use 0.0 if null to avoid constraint violation
            values.put("TRIMP_SCORE", trimpScore != null ? trimpScore : 0.0);
            values.put("SCORE_LOW", scoreLow != null ? scoreLow : 0.0);
            values.put("SCORE_MODERATE", scoreModerate != null ? scoreModerate : 0.0);
            values.put("SCORE_HIGH", scoreHigh != null ? scoreHigh : 0.0);
            values.put("TIME_LOW_SECONDS", timeLowSeconds != null ? timeLowSeconds : 0.0);
            values.put("TIME_MODERATE_SECONDS", timeModerateSeconds != null ? timeModerateSeconds : 0.0);
            values.put("TIME_HIGH_SECONDS", timeHighSeconds != null ? timeHighSeconds : 0.0);

            // Zone percentages (nullable)
            putNullableDouble(values, AppConstants.Columns.ZONE_LOW_PERCENT, zoneLowPct);
            putNullableDouble(values, AppConstants.Columns.ZONE_MODERATE_PERCENT, zoneModPct);
            putNullableDouble(values, AppConstants.Columns.ZONE_HIGH_PERCENT, zoneHighPct);

            // Rolling zone percentages (nullable)
            putNullableDouble(values, AppConstants.Columns.ROLLING_ZONE_LOW_PERCENT, rollingZoneLowPct);
            putNullableDouble(values, AppConstants.Columns.ROLLING_ZONE_MODERATE_PERCENT, rollingZoneModPct);
            putNullableDouble(values, AppConstants.Columns.ROLLING_ZONE_HIGH_PERCENT, rollingZoneHighPct);

            // Rolling zone achievements (nullable)
            putNullableDouble(values, AppConstants.Columns.ROLLING_ZONE_ACHIEVEMENT_LOW, rollingZoneAchievementLow);
            putNullableDouble(values, AppConstants.Columns.ROLLING_ZONE_ACHIEVEMENT_MODERATE, rollingZoneAchievementModerate);
            putNullableDouble(values, AppConstants.Columns.ROLLING_ZONE_ACHIEVEMENT_HIGH, rollingZoneAchievementHigh);

            // Daily zone achievements (nullable)
            putNullableDouble(values, AppConstants.Columns.DAILY_ZONE_ACHIEVEMENT_LOW, dailyZoneAchievementLow);
            putNullableDouble(values, AppConstants.Columns.DAILY_ZONE_ACHIEVEMENT_MODERATE, dailyZoneAchievementModerate);
            putNullableDouble(values, AppConstants.Columns.DAILY_ZONE_ACHIEVEMENT_HIGH, dailyZoneAchievementHigh);

            // Rolling score PAI (nullable)
            putNullableDouble(values, AppConstants.Columns.ROLLING_SCORE_LOW_PAI, rollingScorePaiLow);
            putNullableDouble(values, AppConstants.Columns.ROLLING_SCORE_MODERATE_PAI, rollingScorePaiMod);
            putNullableDouble(values, AppConstants.Columns.ROLLING_SCORE_HIGH_PAI, rollingScorePaiHigh);

            // Rolling score EWMA (nullable)
            putNullableDouble(values, AppConstants.Columns.ROLLING_SCORE_LOW_EWMA, rollingScoreLowEwma);
            putNullableDouble(values, AppConstants.Columns.ROLLING_SCORE_MODERATE_EWMA, rollingScoreModEwma);
            putNullableDouble(values, AppConstants.Columns.ROLLING_SCORE_HIGH_EWMA, rollingScoreHighEwma);

            // Rolling time sums (nullable)
            putNullableDouble(values, AppConstants.Columns.ROLLING_TIME_LOW_SECONDS, rollingTimeLow);
            putNullableDouble(values, AppConstants.Columns.ROLLING_TIME_MODERATE_SECONDS, rollingTimeMod);
            putNullableDouble(values, AppConstants.Columns.ROLLING_TIME_HIGH_SECONDS, rollingTimeHigh);

            // Polarized scores (nullable)
            putNullableDouble(values, AppConstants.Columns.POLARIZED_SCORE, polarizedScore);
            putNullableDouble(values, AppConstants.Columns.ROLLING_POLARIZED_SCORE, rollingPolarizedScore);

            // EWMA values (nullable)
            putNullableDouble(values, AppConstants.Columns.TRIMP_EWMA_7D, ewma7d);
            putNullableDouble(values, AppConstants.Columns.TRIMP_EWMA_30D, ewma30d);
            putNullableDouble(values, AppConstants.Columns.TRIMP_ACWR, acwr);

            // Legacy rolling score columns - set to NULL
            values.putNull(AppConstants.Columns.ROLLING_SCORE_LOW);
            values.putNull(AppConstants.Columns.ROLLING_SCORE_MODERATE);
            values.putNull(AppConstants.Columns.ROLLING_SCORE_HIGH);

            values.put("LAST_UPDATED", System.currentTimeMillis() / 1000);

            try {
                database.insertOrThrow(AppConstants.Tables.DAILY_TRAINING_METRICS, null, values);
            } catch (Exception e) {
                AppLogger.e(TAG, "Error inserting training metrics for " + date, e);
            }
        }
    }

    /**
     * Helper to put nullable double into ContentValues
     */
    private void putNullableDouble(ContentValues values, String key, Double value) {
        if (value != null) {
            values.put(key, value);
        } else {
            values.putNull(key);
        }
    }

    /**
     * Update daily zone achievements for a specific date and method
     */
    public void updateDailyZoneAchievements(int deviceId, int methodId, LocalDate date,
                                            Double low, Double moderate, Double high) {
        int dateInt = date.getYear() * 10000 + date.getMonthValue() * 100 + date.getDayOfMonth();

        ContentValues values = new ContentValues();
        putNullableDouble(values, AppConstants.Columns.DAILY_ZONE_ACHIEVEMENT_LOW, low);
        putNullableDouble(values, AppConstants.Columns.DAILY_ZONE_ACHIEVEMENT_MODERATE, moderate);
        putNullableDouble(values, AppConstants.Columns.DAILY_ZONE_ACHIEVEMENT_HIGH, high);

        String whereClause = "DEVICE_ID = ? AND METHOD_ID = ? AND LOCAL_DATE = ?";
        String[] whereArgs = new String[]{
                String.valueOf(deviceId),
                String.valueOf(methodId),
                String.valueOf(dateInt)
        };

        database.update(AppConstants.Tables.DAILY_TRAINING_METRICS, values, whereClause, whereArgs);
    }

    /**
     * Update rolling zone achievements for a specific date and method
     */
    public void updateRollingZoneAchievements(int deviceId, int methodId, LocalDate date,
                                              Double low, Double moderate, Double high) {
        int dateInt = date.getYear() * 10000 + date.getMonthValue() * 100 + date.getDayOfMonth();

        ContentValues values = new ContentValues();
        putNullableDouble(values, AppConstants.Columns.ROLLING_ZONE_ACHIEVEMENT_LOW, low);
        putNullableDouble(values, AppConstants.Columns.ROLLING_ZONE_ACHIEVEMENT_MODERATE, moderate);
        putNullableDouble(values, AppConstants.Columns.ROLLING_ZONE_ACHIEVEMENT_HIGH, high);

        String whereClause = "DEVICE_ID = ? AND METHOD_ID = ? AND LOCAL_DATE = ?";
        String[] whereArgs = new String[]{
                String.valueOf(deviceId),
                String.valueOf(methodId),
                String.valueOf(dateInt)
        };

        database.update(AppConstants.Tables.DAILY_TRAINING_METRICS, values, whereClause, whereArgs);
    }

    /**
     * Update rolling zone percentages for a specific date and method
     */
    public void updateRollingZonePercentages(int deviceId, int methodId, LocalDate date,
                                             Double low, Double moderate, Double high) {
        int dateInt = date.getYear() * 10000 + date.getMonthValue() * 100 + date.getDayOfMonth();

        ContentValues values = new ContentValues();
        putNullableDouble(values, AppConstants.Columns.ROLLING_ZONE_LOW_PERCENT, low);
        putNullableDouble(values, AppConstants.Columns.ROLLING_ZONE_MODERATE_PERCENT, moderate);
        putNullableDouble(values, AppConstants.Columns.ROLLING_ZONE_HIGH_PERCENT, high);

        String whereClause = "DEVICE_ID = ? AND METHOD_ID = ? AND LOCAL_DATE = ?";
        String[] whereArgs = new String[]{
                String.valueOf(deviceId),
                String.valueOf(methodId),
                String.valueOf(dateInt)
        };

        database.update(AppConstants.Tables.DAILY_TRAINING_METRICS, values, whereClause, whereArgs);
    }

    /**
     * Update PAI rolling scores for a specific date and method
     */
    public void updateRollingScorePai(int deviceId, int methodId, LocalDate date,
                                      Double low, Double moderate, Double high) {
        int dateInt = date.getYear() * 10000 + date.getMonthValue() * 100 + date.getDayOfMonth();

        ContentValues values = new ContentValues();
        putNullableDouble(values, AppConstants.Columns.ROLLING_SCORE_LOW_PAI, low);
        putNullableDouble(values, AppConstants.Columns.ROLLING_SCORE_MODERATE_PAI, moderate);
        putNullableDouble(values, AppConstants.Columns.ROLLING_SCORE_HIGH_PAI, high);

        String whereClause = "DEVICE_ID = ? AND METHOD_ID = ? AND LOCAL_DATE = ?";
        String[] whereArgs = new String[]{
                String.valueOf(deviceId),
                String.valueOf(methodId),
                String.valueOf(dateInt)
        };

        database.update(AppConstants.Tables.DAILY_TRAINING_METRICS, values, whereClause, whereArgs);
    }

    // Helper class for training metrics
    public static class TrainingMetrics {
        public final Double acwrEwma;
        public final Double ewma7d;
        public final Double ewma30d;
        public final Double polarizedScore;
        public final Double polarizedLowPct;
        public final Double polarizedModeratePct;
        public final Double polarizedHighPct;

        // PAI specific rolling scores (7-day EWMA)
        public final Double rollingScorePaiLow;
        public final Double rollingScorePaiModerate;
        public final Double rollingScorePaiHigh;

        // Non-PAI rolling scores (EWMA with configurable window)
        public final Double rollingScoreLowEwma;
        public final Double rollingScoreModerateEwma;
        public final Double rollingScoreHighEwma;

        public final Double rollingTimeLowSeconds;
        public final Double rollingTimeModerateSeconds;
        public final Double rollingTimeHighSeconds;
        public final Double zoneLowPct;
        public final Double zoneModeratePct;
        public final Double zoneHighPct;
        public final Double rollingPolarizedScore;

        // Rolling zone percentages (actual percentages) - 7-day avg
        public final Double rollingZoneLowPct;
        public final Double rollingZoneModeratePct;
        public final Double rollingZoneHighPct;

        // Rolling zone target achievements (7-day avg)
        public final Double rollingZoneAchievementLow;
        public final Double rollingZoneAchievementModerate;
        public final Double rollingZoneAchievementHigh;

        // Daily zone target achievements
        public final Double dailyZoneAchievementLow;
        public final Double dailyZoneAchievementModerate;
        public final Double dailyZoneAchievementHigh;

        public TrainingMetrics(
                Double acwrEwma, Double ewma7d, Double ewma30d,
                Double polarizedScore, Double polarizedLowPct, Double polarizedModeratePct, Double polarizedHighPct,
                Double rollingScorePaiLow, Double rollingScorePaiModerate, Double rollingScorePaiHigh,
                Double rollingScoreLowEwma, Double rollingScoreModerateEwma, Double rollingScoreHighEwma,
                Double rollingTimeLowSeconds, Double rollingTimeModerateSeconds, Double rollingTimeHighSeconds,
                Double zoneLowPct, Double zoneModeratePct, Double zoneHighPct,
                Double rollingPolarizedScore,
                Double rollingZoneLowPct, Double rollingZoneModeratePct, Double rollingZoneHighPct,
                Double rollingZoneAchievementLow, Double rollingZoneAchievementModerate, Double rollingZoneAchievementHigh,
                Double dailyZoneAchievementLow, Double dailyZoneAchievementModerate, Double dailyZoneAchievementHigh) {
            this.acwrEwma = acwrEwma;
            this.ewma7d = ewma7d;
            this.ewma30d = ewma30d;
            this.polarizedScore = polarizedScore;
            this.polarizedLowPct = polarizedLowPct;
            this.polarizedModeratePct = polarizedModeratePct;
            this.polarizedHighPct = polarizedHighPct;
            this.rollingScorePaiLow = rollingScorePaiLow;
            this.rollingScorePaiModerate = rollingScorePaiModerate;
            this.rollingScorePaiHigh = rollingScorePaiHigh;
            this.rollingScoreLowEwma = rollingScoreLowEwma;
            this.rollingScoreModerateEwma = rollingScoreModerateEwma;
            this.rollingScoreHighEwma = rollingScoreHighEwma;
            this.rollingTimeLowSeconds = rollingTimeLowSeconds;
            this.rollingTimeModerateSeconds = rollingTimeModerateSeconds;
            this.rollingTimeHighSeconds = rollingTimeHighSeconds;
            this.zoneLowPct = zoneLowPct;
            this.zoneModeratePct = zoneModeratePct;
            this.zoneHighPct = zoneHighPct;
            this.rollingPolarizedScore = rollingPolarizedScore;
            this.rollingZoneLowPct = rollingZoneLowPct;
            this.rollingZoneModeratePct = rollingZoneModeratePct;
            this.rollingZoneHighPct = rollingZoneHighPct;
            this.rollingZoneAchievementLow = rollingZoneAchievementLow;
            this.rollingZoneAchievementModerate = rollingZoneAchievementModerate;
            this.rollingZoneAchievementHigh = rollingZoneAchievementHigh;
            this.dailyZoneAchievementLow = dailyZoneAchievementLow;
            this.dailyZoneAchievementModerate = dailyZoneAchievementModerate;
            this.dailyZoneAchievementHigh = dailyZoneAchievementHigh;
        }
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
     * Load TRIMP scores from a specific start date onward
     * @param deviceId Device ID
     * @param methodId Method ID
     * @param startDate First date to load (inclusive)
     * @return TreeMap of date to TRIMP score
     */
    public TreeMap<LocalDate, Double> loadTrimpScoresFrom(int deviceId, int methodId, LocalDate startDate) {
        TreeMap<LocalDate, Double> results = new TreeMap<>();

        int startDateInt = startDate.getYear() * 10000 + startDate.getMonthValue() * 100 + startDate.getDayOfMonth();

        String sql = "SELECT LOCAL_DATE, TRIMP_SCORE FROM " +
                AppConstants.Tables.DAILY_TRAINING_METRICS +
                " WHERE DEVICE_ID = ? AND METHOD_ID = ? AND LOCAL_DATE >= ? ORDER BY LOCAL_DATE";

        String[] args = new String[]{String.valueOf(deviceId), String.valueOf(methodId), String.valueOf(startDateInt)};

        try (Cursor cursor = database.rawQuery(sql, args)) {
            while (cursor.moveToNext()) {
                int dateInt = cursor.getInt(0);
                double score = cursor.getDouble(1);
                LocalDate date = intToLocalDate(dateInt);
                if (date != null) {
                    results.put(date, score);
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error loading TRIMP scores from date", e);
        }

        return results;
    }

    /**
     * Clear ALL calculated training metrics for a specific device
     * @param deviceId Device ID (use -1 for merged data)
     * @return Number of rows deleted
     */
    public int clearAllDataForDevice(int deviceId) {
        int deletedCount = 0;
        try {
            String whereClause = "DEVICE_ID = ?";
            String[] whereArgs = new String[]{String.valueOf(deviceId)};
            deletedCount = database.delete(AppConstants.Tables.DAILY_TRAINING_METRICS, whereClause, whereArgs);
            AppLogger.i(TAG, "Deleted " + deletedCount + " training metric records for device=" + deviceId);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error clearing training metrics for device=" + deviceId, e);
        }
        return deletedCount;
    }
}