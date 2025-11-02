package org.ojrandom.paiesque.data.repositories;

import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;
import android.util.Log;

import org.ojrandom.paiesque.data.AppConstants;

import java.util.List;
import java.util.Map;

public class HeartRateRepository {
    private static final String TAG = "HeartRateRepository";
    private final SQLiteDatabase database;

    public HeartRateRepository(SQLiteDatabase database) {
        this.database = database;
    }

    public int processHeartRateBatches(Map<Long, List<Object[]>> deviceBatches) {
        int totalInserted = 0;
        database.beginTransaction();
        try {
            String sql = "INSERT OR REPLACE INTO " + AppConstants.PaiesqueTables.HEART_RATES + " (" +
                    AppConstants.Columns.TIMESTAMP + ", " +
                    AppConstants.Columns.DEVICE_ID + ", " +
                    AppConstants.Columns.HEART_RATE + ", " +
                    "LOCAL_DATE, " +
                    "MINUTE_OF_DAY" +
                    ") VALUES (?, ?, ?, ?, ?)";

            SQLiteStatement statement = database.compileStatement(sql);

            for (Map.Entry<Long, List<Object[]>> entry : deviceBatches.entrySet()) {
                for (Object[] record : entry.getValue()) {
                    long timestamp = (Long) record[0];
                    long deviceId = (Long) record[1];
                    int heartRate = (Integer) record[2];

                    int localDate = convertTimestampToLocalDate(timestamp);
                    int minuteOfDay = convertTimestampToMinuteOfDay(timestamp);

                    statement.bindLong(1, timestamp);
                    statement.bindLong(2, deviceId);
                    statement.bindLong(3, heartRate);
                    statement.bindLong(4, localDate);
                    statement.bindLong(5, minuteOfDay);

                    statement.execute();
                    statement.clearBindings();
                    totalInserted++;
                }
            }
            database.setTransactionSuccessful();
        } catch (Exception e) {
            Log.e(TAG, "Error in batch processing", e);
        } finally {
            database.endTransaction();
        }
        return totalInserted;
    }

    private int convertTimestampToLocalDate(long timestamp) {
        long timestampMs = timestamp < 10000000000L ? timestamp * 1000 : timestamp;
        java.time.Instant instant = java.time.Instant.ofEpochMilli(timestampMs);
        java.time.LocalDate localDate = instant.atZone(java.time.ZoneId.systemDefault()).toLocalDate();
        return localDate.getYear() * 10000 + localDate.getMonthValue() * 100 + localDate.getDayOfMonth();
    }

    private int convertTimestampToMinuteOfDay(long timestamp) {
        long timestampMs = timestamp < 10000000000L ? timestamp * 1000 : timestamp;
        java.time.Instant instant = java.time.Instant.ofEpochMilli(timestampMs);
        java.time.LocalTime localTime = instant.atZone(java.time.ZoneId.systemDefault()).toLocalTime();
        return localTime.getHour() * 60 + localTime.getMinute();
    }
}