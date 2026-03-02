package org.ojrandom.paiesque.data.repositories;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.training.TrainingMetricsCalculator;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

public class TrainingMetricsRepository {
    private static final String TAG = "TrainingMetricsRepository";
    private final SQLiteDatabase database;

    public TrainingMetricsRepository(SQLiteDatabase database) {
        this.database = database;
    }

    /**
     * Store daily training metrics for all methods
     * REMOVED: ACWR_EWMA (METRIC_ID=1) storage - now stored in TRIMP_SCORES
     */
    public void storeDailyMetrics(Map<LocalDate, Map<Integer, TrainingMetricsCalculator.DailyMetrics>> dailyMetrics, int deviceId) {
        if (dailyMetrics == null || dailyMetrics.isEmpty()) {
            return;
        }

        database.beginTransaction();
        try {
            for (Map.Entry<LocalDate, Map<Integer, TrainingMetricsCalculator.DailyMetrics>> dayEntry : dailyMetrics.entrySet()) {
                LocalDate date = dayEntry.getKey();
                int dateInt = date.getYear() * 10000 + date.getMonthValue() * 100 + date.getDayOfMonth();

                for (Map.Entry<Integer, TrainingMetricsCalculator.DailyMetrics> methodEntry : dayEntry.getValue().entrySet()) {
                    TrainingMetricsCalculator.DailyMetrics metrics = methodEntry.getValue();

                    // REMOVED: Store EWMA ACWR (Metric ID 1) - now in TRIMP_SCORES

                    // Store Polarized (Metric ID 2) with zone values
                    if (metrics.polarizedScore != null) {
                        storeMetric(dateInt, deviceId, AppConstants.TrainingMetrics.POLARIZED,
                                metrics.methodId, metrics.polarizedScore,
                                metrics.polarizedLowPct, metrics.polarizedModeratePct, metrics.polarizedHighPct);
                    }

                    // Store 7-day rolling sum of scores (Metric ID 3)
                    if (metrics.rolling7DaySum != null) {
                        storeMetric(dateInt, deviceId, AppConstants.TrainingMetrics.ROLLING_7DAY_SUM,
                                metrics.methodId, metrics.rolling7DaySum, null, null, null);
                    }

                    // Store rolling score zones (Metric ID 7)
                    if (metrics.rollingScoreLow != null) {
                        storeMetric(dateInt, deviceId, AppConstants.TrainingMetrics.ROLLING_SCORE_ZONES,
                                metrics.methodId, metrics.rollingScoreLow,
                                metrics.rollingScoreLow, metrics.rollingScoreModerate, metrics.rollingScoreHigh);
                    }

                    // Store rolling time polarized score (Metric ID 4) with time zone data
                    if (metrics.rollingPolarizedScore != null) {
                        storeMetric(dateInt, deviceId, AppConstants.TrainingMetrics.ROLLING_TIME_POLARIZED,
                                metrics.methodId, metrics.rollingPolarizedScore,
                                metrics.rollingTimeLowSeconds, metrics.rollingTimeModerateSeconds, metrics.rollingTimeHighSeconds);
                    }

                    // Store 7-day rolling time sums (Metric ID 5)
                    if (metrics.rollingTimeLowSeconds != null) {
                        storeMetric(dateInt, deviceId, AppConstants.TrainingMetrics.ROLLING_TIME_SUMS,
                                metrics.methodId, metrics.rollingTimeLowSeconds,
                                metrics.rollingTimeLowSeconds, metrics.rollingTimeModerateSeconds, metrics.rollingTimeHighSeconds);
                    }

                    // Store zone percentages (Metric ID 6)
                    if (metrics.zoneLowPct != null) {
                        storeMetric(dateInt, deviceId, AppConstants.TrainingMetrics.ZONE_PERCENTAGES,
                                metrics.methodId, metrics.zoneLowModPct,
                                metrics.zoneLowPct, metrics.zoneModeratePct, metrics.zoneHighPct);
                    }
                }
            }
            database.setTransactionSuccessful();
            AppLogger.d(TAG, "Stored training metrics for " + dailyMetrics.size() + " days (ACWR moved to TRIMP_SCORES)");

        } catch (Exception e) {
            AppLogger.e(TAG, "Error storing training metrics", e);
        } finally {
            database.endTransaction();
        }
    }

    /**
     * NEW: Load TRIMP EWMA values for a specific method
     * Returns map of date -> [ewma7d, ewma30d, acwr]
     */
    public Map<LocalDate, double[]> loadTrimpEwmaValues(int deviceId, int methodId) {
        Map<LocalDate, double[]> results = new HashMap<>();

        String sql = "SELECT LOCAL_DATE, TRIMP_EWMA_7D, TRIMP_EWMA_30D, TRIMP_ACWR " +
                "FROM " + AppConstants.PaiesqueTables.TRIMP_SCORES + " " +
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

        AppLogger.d(TAG, "Loaded " + results.size() + " TRIMP EWMA records for method " + methodId);
        return results;
    }

    /**
     * Helper to store a single metric row
     */
    private void storeMetric(int dateInt, int deviceId, int metricId, int methodId,
                             double value, Double lowValue, Double modValue, Double highValue) {
        ContentValues values = new ContentValues();
        values.put("LOCAL_DATE", dateInt);
        values.put("DEVICE_ID", deviceId);
        values.put("METRIC_ID", metricId);
        values.put("SOURCE_METHOD_ID", methodId);
        values.put("METRIC_VALUE", value);

        if (lowValue != null) values.put("ZONE_LOW_VALUE", lowValue);
        if (modValue != null) values.put("ZONE_MODERATE_VALUE", modValue);
        if (highValue != null) values.put("ZONE_HIGH_VALUE", highValue);

        values.put("LAST_UPDATED", System.currentTimeMillis() / 1000);

        database.insertWithOnConflict(
                AppConstants.PaiesqueTables.TRAINING_METRICS,
                null,
                values,
                SQLiteDatabase.CONFLICT_REPLACE
        );
    }

    /**
     * Load historical TRIMP scores for a specific method from TRIMP_SCORES table
     */
    public TreeMap<LocalDate, Double> loadTrimpScores(int deviceId, int methodId) {
        TreeMap<LocalDate, Double> results = new TreeMap<>();

        String sql = "SELECT LOCAL_DATE, TRIMP_SCORE FROM " +
                AppConstants.PaiesqueTables.TRIMP_SCORES +
                " WHERE DEVICE_ID = ? AND METHOD_ID = ? ORDER BY LOCAL_DATE";

        try (Cursor cursor = database.rawQuery(sql, new String[]{
                String.valueOf(deviceId),
                String.valueOf(methodId)
        })) {
            while (cursor.moveToNext()) {
                int dateInt = cursor.getInt(0);
                double score = cursor.getDouble(1);

                LocalDate date = intToLocalDate(dateInt);
                if (date != null) {
                    results.put(date, score);
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error loading TRIMP scores for method " + methodId, e);
        }

        return results;
    }

    /**
     * Load SCORE zone data for a specific method from TRIMP_SCORES table
     * Returns map of date -> [scoreLow, scoreModerate, scoreHigh]
     * Used for upper chart (rolling score zones)
     */
    public Map<LocalDate, double[]> loadZoneScoreData(int deviceId, int methodId) {
        Map<LocalDate, double[]> results = new HashMap<>();

        String sql = "SELECT LOCAL_DATE, SCORE_LOW, SCORE_MODERATE, SCORE_HIGH " +
                "FROM " + AppConstants.PaiesqueTables.TRIMP_SCORES + " " +
                "WHERE DEVICE_ID = ? AND METHOD_ID = ? ORDER BY LOCAL_DATE";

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

        return results;
    }

    /**
     * Load TIME zone data for a specific method from TRIMP_SCORES table
     * Returns map of date -> [timeLowSeconds, timeModerateSeconds, timeHighSeconds]
     * Used for bottom chart (rolling time sums)
     */
    public Map<LocalDate, double[]> loadZoneTimeData(int deviceId, int methodId) {
        Map<LocalDate, double[]> results = new HashMap<>();

        String sql = "SELECT LOCAL_DATE, TIME_LOW_SECONDS, TIME_MODERATE_SECONDS, TIME_HIGH_SECONDS " +
                "FROM " + AppConstants.PaiesqueTables.TRIMP_SCORES + " " +
                "WHERE DEVICE_ID = ? AND METHOD_ID = ? ORDER BY LOCAL_DATE";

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
     * Load rolling time polarized scores for a specific method
     */
    public TreeMap<LocalDate, Double> loadRollingPolarizedScores(int deviceId, int methodId) {
        TreeMap<LocalDate, Double> results = new TreeMap<>();

        String sql = "SELECT LOCAL_DATE, METRIC_VALUE FROM " +
                AppConstants.PaiesqueTables.TRAINING_METRICS +
                " WHERE DEVICE_ID = ? AND METRIC_ID = ? AND SOURCE_METHOD_ID = ? " +
                "ORDER BY LOCAL_DATE";

        try (Cursor cursor = database.rawQuery(sql, new String[]{
                String.valueOf(deviceId),
                String.valueOf(AppConstants.TrainingMetrics.ROLLING_TIME_POLARIZED),
                String.valueOf(methodId)
        })) {
            while (cursor.moveToNext()) {
                int dateInt = cursor.getInt(0);
                double score = cursor.getDouble(1);

                LocalDate date = intToLocalDate(dateInt);
                if (date != null) {
                    results.put(date, score);
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error loading rolling polarized scores for method " + methodId, e);
        }

        return results;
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
     * Load metrics data for chart display
     */
    public TreeMap<LocalDate, Double> loadMetrics(int deviceId, int metricId, int methodId) {
        TreeMap<LocalDate, Double> results = new TreeMap<>();

        AppLogger.d(TAG, String.format("loadMetrics: loading metric %d for method %d, device %d",
                metricId, methodId, deviceId));

        String sql = "SELECT LOCAL_DATE, METRIC_VALUE FROM " +
                AppConstants.PaiesqueTables.TRAINING_METRICS +
                " WHERE DEVICE_ID = ? AND METRIC_ID = ? AND SOURCE_METHOD_ID = ? " +
                "ORDER BY LOCAL_DATE";

        try (Cursor cursor = database.rawQuery(sql, new String[]{
                String.valueOf(deviceId),
                String.valueOf(metricId),
                String.valueOf(methodId)
        })) {
            while (cursor.moveToNext()) {
                int dateInt = cursor.getInt(0);
                double value = cursor.getDouble(1);

                LocalDate date = intToLocalDate(dateInt);
                if (date != null) {
                    results.put(date, value);
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error loading metrics for metric " + metricId, e);
        }

        AppLogger.d(TAG, "loadMetrics: found " + results.size() + " rows for metric " + metricId);

        if (!results.isEmpty()) {
            AppLogger.d(TAG, "loadMetrics: first date=" + results.firstKey() +
                    ", value=" + results.firstEntry().getValue());
            AppLogger.d(TAG, "loadMetrics: last date=" + results.lastKey() +
                    ", value=" + results.lastEntry().getValue());
        }

        return results;
    }
}