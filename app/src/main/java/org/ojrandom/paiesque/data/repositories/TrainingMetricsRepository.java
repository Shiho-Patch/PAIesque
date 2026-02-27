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
     * Stores: EWMA ACWR, Polarized, 7-day sum, Rolling Time Polarized, Rolling Time Sums, and Zone Percentages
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

                    // Store EWMA ACWR (Metric ID 1)
                    if (metrics.acwrEwma != null) {
                        storeMetric(dateInt, deviceId, AppConstants.TrainingMetrics.ACWR_EWMA,
                                metrics.methodId, metrics.acwrEwma, null, null, null);
                    }

                    // Store Polarized (Metric ID 2) with zone percentages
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

                    // Store rolling time polarized score (Metric ID 4) with time zone data
                    if (metrics.rollingPolarizedScore != null) {
                        storeMetric(dateInt, deviceId, AppConstants.TrainingMetrics.ROLLING_TIME_POLARIZED,
                                metrics.methodId, metrics.rollingPolarizedScore,
                                metrics.rollingTimeLowSeconds, metrics.rollingTimeModerateSeconds, metrics.rollingTimeHighSeconds);
                    }

                    // Store 7-day rolling time sums (Metric ID 5)
                    if (metrics.rollingTimeLowSeconds != null) {
                        storeMetric(dateInt, deviceId, AppConstants.TrainingMetrics.ROLLING_TIME_SUMS,
                                metrics.methodId, metrics.rollingTimeLowSeconds,  // Store low seconds as METRIC_VALUE
                                metrics.rollingTimeLowSeconds, metrics.rollingTimeModerateSeconds, metrics.rollingTimeHighSeconds);
                    }

                    // FIX: Store zone percentages as separate metric (Metric ID 6)
                    if (metrics.zoneLowPct != null) {
                        storeMetric(dateInt, deviceId, AppConstants.TrainingMetrics.ZONE_PERCENTAGES,
                                metrics.methodId, metrics.zoneLowModPct,  // Store low+mod as METRIC_VALUE for the line
                                metrics.zoneLowPct, metrics.zoneModeratePct, metrics.zoneHighPct);
                    }
                }
            }
            database.setTransactionSuccessful();
            AppLogger.d(TAG, "Stored training metrics for " + dailyMetrics.size() + " days");

        } catch (Exception e) {
            AppLogger.e(TAG, "Error storing training metrics", e);
        } finally {
            database.endTransaction();
        }
    }

    /**
     * Helper to store a single metric row
     */
    private void storeMetric(int dateInt, int deviceId, int metricId, int methodId,
                             double value, Double lowPct, Double modPct, Double highPct) {
        ContentValues values = new ContentValues();
        values.put("LOCAL_DATE", dateInt);
        values.put("DEVICE_ID", deviceId);
        values.put("METRIC_ID", metricId);
        values.put("SOURCE_METHOD_ID", methodId);
        values.put("METRIC_VALUE", value);

        if (lowPct != null) values.put("ZONE_LOW_PERCENT", lowPct);
        if (modPct != null) values.put("ZONE_MODERATE_PERCENT", modPct);
        if (highPct != null) values.put("ZONE_HIGH_PERCENT", highPct);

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
     * Load zone data for a specific method from TRIMP_SCORES table
     * Returns map of date -> [lowSeconds, moderateSeconds, highSeconds]
     */
    public Map<LocalDate, double[]> loadZoneData(int deviceId, int methodId) {
        Map<LocalDate, double[]> results = new HashMap<>();

        String sql = "SELECT LOCAL_DATE, TIME_LOW_SECONDS, TIME_MODERATE_SECONDS, TIME_HIGH_SECONDS " +
                "FROM " + AppConstants.PaiesqueTables.TRIMP_SCORES +
                " WHERE DEVICE_ID = ? AND METHOD_ID = ? ORDER BY LOCAL_DATE";

        try (Cursor cursor = database.rawQuery(sql, new String[]{
                String.valueOf(deviceId),
                String.valueOf(methodId)
        })) {
            while (cursor.moveToNext()) {
                int dateInt = cursor.getInt(0);
                double lowSec = cursor.getDouble(1);
                double modSec = cursor.getDouble(2);
                double highSec = cursor.getDouble(3);

                LocalDate date = intToLocalDate(dateInt);
                if (date != null) {
                    results.put(date, new double[]{lowSec, modSec, highSec});
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error loading zone data for method " + methodId, e);
        }

        return results;
    }

    /**
     * NEW: Load rolling time polarized scores for a specific method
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