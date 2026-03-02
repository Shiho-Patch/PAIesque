package org.ojrandom.paiesque.data.repositories;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.pai.TrimpCalculator;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

public class TrimpRepository {
    private static final String TAG = "TrimpRepository";
    private final SQLiteDatabase database;

    public TrimpRepository(SQLiteDatabase database) {
        this.database = database;
    }

    /**
     * Store daily TRIMP scores for all methods
     * NOW STORES BOTH TIME AND SCORE PER ZONE
     */
    public void storeDailyTrimpScores(Map<LocalDate, Map<Integer, TrimpCalculator.DailyTrimpResult>> dailyResults, int deviceId) {
        if (dailyResults == null || dailyResults.isEmpty()) {
            return;
        }

        database.beginTransaction();
        try {
            for (Map.Entry<LocalDate, Map<Integer, TrimpCalculator.DailyTrimpResult>> dayEntry : dailyResults.entrySet()) {
                LocalDate date = dayEntry.getKey();
                int dateInt = date.getYear() * 10000 + date.getMonthValue() * 100 + date.getDayOfMonth();

                for (Map.Entry<Integer, TrimpCalculator.DailyTrimpResult> methodEntry : dayEntry.getValue().entrySet()) {
                    int methodId = methodEntry.getKey();
                    TrimpCalculator.DailyTrimpResult result = methodEntry.getValue();

                    ContentValues values = new ContentValues();
                    values.put("LOCAL_DATE", dateInt);
                    values.put("DEVICE_ID", deviceId);
                    values.put("METHOD_ID", methodId);
                    values.put("TRIMP_SCORE", result.totalTrimp);

                    // Time in zones (seconds)
                    values.put("TIME_LOW_SECONDS", result.secondsLow);
                    values.put("TIME_MODERATE_SECONDS", result.secondsModerate);
                    values.put("TIME_HIGH_SECONDS", result.secondsHigh);

                    // TRIMP accumulated in zones
                    values.put("SCORE_LOW", result.scoreLow);
                    values.put("SCORE_MODERATE", result.scoreModerate);
                    values.put("SCORE_HIGH", result.scoreHigh);

                    // New EWMA fields - start as NULL, will be updated separately
                    // values.put("TRIMP_EWMA_7D", null); // not needed - default NULL
                    // values.put("TRIMP_EWMA_30D", null);
                    // values.put("TRIMP_ACWR", null);

                    values.put("LAST_UPDATED", System.currentTimeMillis() / 1000);

                    database.insertWithOnConflict(
                            AppConstants.PaiesqueTables.TRIMP_SCORES,
                            null,
                            values,
                            SQLiteDatabase.CONFLICT_REPLACE
                    );
                }
            }
            database.setTransactionSuccessful();
            AppLogger.d(TAG, "Stored " + dailyResults.size() + " days of TRIMP scores with zone breakdown");

        } catch (Exception e) {
            AppLogger.e(TAG, "Error storing TRIMP scores", e);
        } finally {
            database.endTransaction();
        }
    }

    /**
     * NEW: Update EWMA values for an existing TRIMP record
     */
    public void updateTrimpEwmaValues(int deviceId, int methodId, LocalDate date,
                                      Double ewma7d, Double ewma30d, Double acwr) {
        int dateInt = date.getYear() * 10000 + date.getMonthValue() * 100 + date.getDayOfMonth();

        ContentValues values = new ContentValues();
        if (ewma7d != null) values.put("TRIMP_EWMA_7D", ewma7d);
        if (ewma30d != null) values.put("TRIMP_EWMA_30D", ewma30d);
        if (acwr != null) values.put("TRIMP_ACWR", acwr);
        values.put("LAST_UPDATED", System.currentTimeMillis() / 1000);

        String whereClause = "DEVICE_ID = ? AND METHOD_ID = ? AND LOCAL_DATE = ?";
        String[] whereArgs = new String[]{
                String.valueOf(deviceId),
                String.valueOf(methodId),
                String.valueOf(dateInt)
        };

        try {
            int rowsUpdated = database.update(
                    AppConstants.PaiesqueTables.TRIMP_SCORES,
                    values,
                    whereClause,
                    whereArgs
            );

            if (rowsUpdated > 0) {
                AppLogger.d(TAG, String.format("Updated EWMA values for device=%d, method=%d, date=%s: 7d=%.2f, 30d=%.2f, acwr=%.2f",
                        deviceId, methodId, date, ewma7d, ewma30d, acwr));
            } else {
                AppLogger.w(TAG, String.format("No record found to update EWMA values for device=%d, method=%d, date=%s",
                        deviceId, methodId, date));
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error updating TRIMP EWMA values", e);
        }
    }

    /**
     * NEW: Batch update EWMA values for multiple dates (more efficient)
     */
    public void batchUpdateTrimpEwmaValues(int deviceId, int methodId,
                                           Map<LocalDate, double[]> ewmaValues) {
        if (ewmaValues == null || ewmaValues.isEmpty()) return;

        database.beginTransaction();
        try {
            for (Map.Entry<LocalDate, double[]> entry : ewmaValues.entrySet()) {
                LocalDate date = entry.getKey();
                double[] values = entry.getValue(); // [ewma7d, ewma30d, acwr]

                if (values.length >= 3) {
                    updateTrimpEwmaValues(deviceId, methodId, date,
                            values[0], values[1], values[2]);
                }
            }
            database.setTransactionSuccessful();
            AppLogger.d(TAG, "Batch updated " + ewmaValues.size() + " EWMA records for method " + methodId);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error in batch EWMA update", e);
        } finally {
            database.endTransaction();
        }
    }

    /**
     * Load historical TRIMP scores for a specific method
     */
    public Map<LocalDate, Double> loadTrimpScores(int deviceId, int methodId) {
        Map<LocalDate, Double> results = new HashMap<>();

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
            AppLogger.e(TAG, "Error loading TRIMP scores", e);
        }

        return results;
    }

    /**
     * NEW: Load TRIMP EWMA values for a specific method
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
     * Load SCORE zone data for a specific method from TRIMP_SCORES table
     * Returns map of date -> [scoreLow, scoreModerate, scoreHigh]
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