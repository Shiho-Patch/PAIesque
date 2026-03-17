package org.ojrandom.paiesque.data.repositories;

import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.logging.AppLogger;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

/**
 * Repository for raw HRV data from Health Connect (HRV_VALUES table)
 */
public class HrvRepository {
    private static final String TAG = "HrvRepository";
    private final SQLiteDatabase database;

    // Timestamp threshold: if greater than this, it's likely milliseconds
    private static final long MILLIS_THRESHOLD = 10000000000L; // 10 billion

    // HRV validation
    private static final int MIN_VALID_HRV = 0;
    private static final int MAX_VALID_HRV = 200;

    public HrvRepository(SQLiteDatabase database) {
        this.database = database;
    }

    /**
     * Process HRV batches from Health Connect import
     */
    public synchronized int processHrvBatches(Map<Long, List<Object[]>> deviceBatches,
                                              Map<Long, String> deviceNames) {
        int totalInserted = 0;
        int invalidHrvCount = 0;

        database.beginTransaction();
        SQLiteStatement statement = null;
        try {
            String sql = "INSERT OR REPLACE INTO " + AppConstants.PaiesqueTables.HRV_VALUES + " (" +
                    AppConstants.Columns.TIMESTAMP + ", " +
                    AppConstants.Columns.DEVICE_ID + ", " +
                    AppConstants.Columns.HRV_VALUE + ", " +
                    "LOCAL_DATE, " +
                    "MINUTE_OF_DAY" +
                    ") VALUES (?, ?, ?, ?, ?)";

            statement = database.compileStatement(sql);

            for (Map.Entry<Long, List<Object[]>> entry : deviceBatches.entrySet()) {
                Long deviceId = entry.getKey();
                String deviceName = deviceNames.getOrDefault(deviceId, "Device-" + deviceId);
                List<Object[]> records = entry.getValue();
                int deviceRecordCount = 0;
                int deviceInvalidCount = 0;

                for (Object[] record : records) {
                    long timestamp = (Long) record[0];
                    int hrvValue = (Integer) record[2];

                    // Skip invalid HRV values
                    if (hrvValue < MIN_VALID_HRV || hrvValue > MAX_VALID_HRV) {
                        invalidHrvCount++;
                        deviceInvalidCount++;
                        continue;
                    }

                    long normalizedTimestamp = normalizeToSeconds(timestamp);
                    int localDate = convertSecondsToLocalDate(normalizedTimestamp);
                    int minuteOfDay = convertSecondsToMinuteOfDay(normalizedTimestamp);

                    statement.bindLong(1, normalizedTimestamp);
                    statement.bindLong(2, deviceId);
                    statement.bindLong(3, hrvValue);
                    statement.bindLong(4, localDate);
                    statement.bindLong(5, minuteOfDay);

                    statement.execute();
                    statement.clearBindings();
                    totalInserted++;
                    deviceRecordCount++;
                }

                if (deviceInvalidCount > 0) {
                    AppLogger.d(TAG, String.format("Device %s (%d): %d HRV inserted, %d invalid skipped",
                            deviceName, deviceId, deviceRecordCount, deviceInvalidCount));
                } else {
                    AppLogger.i(TAG, String.format("Device %s (%d): %d HRV inserted",
                            deviceName, deviceId, deviceRecordCount));
                }
            }
            database.setTransactionSuccessful();

            AppLogger.i(TAG, String.format("HRV import completed: %d total records inserted, %d invalid skipped",
                    totalInserted, invalidHrvCount));

        } catch (Exception e) {
            AppLogger.e(TAG, "Error in HRV batch processing", e);
            throw e;
        } finally {
            if (statement != null) {
                try {
                    statement.close();
                } catch (Exception e) {
                    AppLogger.e(TAG, "Error closing statement", e);
                }
            }
            if (database.inTransaction()) {
                database.endTransaction();
            }
        }
        return totalInserted;
    }

    private long normalizeToSeconds(long timestamp) {
        return timestamp > MILLIS_THRESHOLD ? timestamp / 1000 : timestamp;
    }

    private int convertSecondsToLocalDate(long timestampSeconds) {
        Instant instant = Instant.ofEpochSecond(timestampSeconds);
        LocalDate localDate = instant.atZone(ZoneId.systemDefault()).toLocalDate();
        return localDate.getYear() * 10000 + localDate.getMonthValue() * 100 + localDate.getDayOfMonth();
    }

    private int convertSecondsToMinuteOfDay(long timestampSeconds) {
        Instant instant = Instant.ofEpochSecond(timestampSeconds);
        LocalTime localTime = instant.atZone(ZoneId.systemDefault()).toLocalTime();
        return localTime.getHour() * 60 + localTime.getMinute();
    }
}