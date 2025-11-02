package org.ojrandom.paiesque.data.repositories;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;
import android.util.Log;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.rhr.RhrResult;

import java.time.LocalDate;
import java.util.Map;
import java.util.TreeMap;

public class RhrRepository {
    private static final String TAG = "RhrRepository";
    private final SQLiteDatabase database;

    public RhrRepository(SQLiteDatabase database) {
        this.database = database;
    }

    public void storeDailyRHRValues(Map<LocalDate, Integer> dailyRHR, int deviceId) {
        database.beginTransaction();
        try {
            String sql = "INSERT OR REPLACE INTO " + AppConstants.PaiesqueTables.RHR_VALUES + " (" +
                    "LOCAL_DATE, RHR_VALUE, " + AppConstants.Columns.DEVICE_ID + ", CALCULATED_AT" +
                    ") VALUES (?, ?, ?, ?)";

            SQLiteStatement statement = database.compileStatement(sql);
            long calculationTime = System.currentTimeMillis() / 1000;

            for (Map.Entry<LocalDate, Integer> entry : dailyRHR.entrySet()) {
                int localDate = convertLocalDateToInt(entry.getKey());
                int rhrValue = entry.getValue();

                statement.bindLong(1, localDate);
                statement.bindLong(2, rhrValue);
                statement.bindLong(3, deviceId);
                statement.bindLong(4, calculationTime);

                statement.execute();
                statement.clearBindings();
            }

            database.setTransactionSuccessful();
            Log.d(TAG, "Stored " + dailyRHR.size() + " daily RHR values for device: " + deviceId);
        } catch (Exception e) {
            Log.e(TAG, "Error storing RHR values for device: " + deviceId, e);
        } finally {
            database.endTransaction();
        }
    }

    public TreeMap<LocalDate, Integer> loadHistoricalRHR(int deviceId) {
        TreeMap<LocalDate, Integer> historicalRHR = new TreeMap<>();

        String deviceFilter = deviceId != -1 ? " AND " + AppConstants.Columns.DEVICE_ID + " = " + deviceId : "";

        String sql = "SELECT LOCAL_DATE, RHR_VALUE FROM " +
                AppConstants.PaiesqueTables.RHR_VALUES +
                " WHERE 1=1" + deviceFilter +
                " ORDER BY LOCAL_DATE";

        try (Cursor cursor = database.rawQuery(sql, null)) {
            while (cursor.moveToNext()) {
                int dateInt = cursor.getInt(0);
                int rhrValue = cursor.getInt(1);
                LocalDate date = convertIntToLocalDate(dateInt);
                historicalRHR.put(date, rhrValue);
            }
        } catch (Exception e) {
            Log.e(TAG, "Error loading historical RHR for device: " + deviceId, e);
        }

        return historicalRHR;
    }

    public TreeMap<LocalDate, Integer> loadHistoricalRHRForAllDevices() {
        return loadHistoricalRHR(-1); // -1 represents "all devices"
    }

    private int convertLocalDateToInt(LocalDate date) {
        return date.getYear() * 10000 + date.getMonthValue() * 100 + date.getDayOfMonth();
    }

    private LocalDate convertIntToLocalDate(int dateInt) {
        int year = dateInt / 10000;
        int month = (dateInt % 10000) / 100;
        int day = dateInt % 100;
        return LocalDate.of(year, month, day);
    }

    // In RhrRepository.java - add new method for enhanced data
    public void storeEnhancedDailyRHRValues(Map<LocalDate, RhrResult> dailyEnhancedRHR, int deviceId) {
        if (database == null) {
            Log.e(TAG, "Database not initialized");
            return;
        }

        database.beginTransaction();
        try {
            String insertSql = "INSERT OR REPLACE INTO " + AppConstants.PaiesqueTables.RHR_VALUES + " (" +
                    "DEVICE_ID, LOCAL_DATE, RHR_VALUE, STRATEGY_USED, SAMPLE_SIZE" +
                    ") VALUES (?, ?, ?, ?, ?)";

            SQLiteStatement statement = database.compileStatement(insertSql);

            for (Map.Entry<LocalDate, RhrResult> entry : dailyEnhancedRHR.entrySet()) {
                LocalDate date = entry.getKey();
                RhrResult result = entry.getValue();

                int dateInt = date.getYear() * 10000 + date.getMonthValue() * 100 + date.getDayOfMonth();

                statement.bindLong(1, deviceId);
                statement.bindLong(2, dateInt);
                statement.bindLong(3, result.getRhrValue());
                statement.bindString(4, result.getStrategyUsed());
                statement.bindLong(5, result.getSampleSize());

                statement.execute();
                statement.clearBindings();
            }

            database.setTransactionSuccessful();
            Log.d(TAG, "Stored " + dailyEnhancedRHR.size() + " enhanced RHR values for device: " + deviceId);
        } catch (Exception e) {
            Log.e(TAG, "Error storing enhanced RHR values", e);
        } finally {
            database.endTransaction();
        }
    }

    // Helper methods for safe binding
    private void bindStringOrNull(SQLiteStatement statement, int index, String value) {
        if (value != null && !value.trim().isEmpty()) {
            statement.bindString(index, value);
        } else {
            statement.bindNull(index);
        }
    }

    private void bindDoubleOrNull(SQLiteStatement statement, int index, Double value) {
        if (value != null) {
            statement.bindDouble(index, value);
        } else {
            statement.bindNull(index);
        }
    }

    private void bindIntOrNull(SQLiteStatement statement, int index, Integer value) {
        if (value != null) {
            statement.bindLong(index, value);
        } else {
            statement.bindNull(index);
        }
    }

    // Convert confidence score to data quality string
    private String convertToDataQuality(Double confidenceScore) {
        if (confidenceScore == null) return "MEDIUM";
        if (confidenceScore >= 0.8) return "HIGH";
        if (confidenceScore >= 0.5) return "MEDIUM";
        return "LOW";
    }

    private int localDateToInt(LocalDate date) {
        return date.getYear() * 10000 + date.getMonthValue() * 100 + date.getDayOfMonth();
    }

}