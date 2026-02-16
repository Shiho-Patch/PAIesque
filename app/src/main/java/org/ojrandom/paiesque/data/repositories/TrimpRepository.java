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