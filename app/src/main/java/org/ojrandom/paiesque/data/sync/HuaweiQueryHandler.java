package org.ojrandom.paiesque.data.sync;

import android.database.Cursor;
import android.util.Log;

import org.ojrandom.paiesque.data.GadgetbridgeSyncSource;
import org.ojrandom.paiesque.logging.AppLogger;

import java.util.Map;

/**
 * Specialized query handler for Huawei devices.
 * Handles both standard activity samples and workout data with different schemas.
 */
public class HuaweiQueryHandler extends BaseQueryHandler {
    private static final String TABLE_HUAWEI_WORKOUT_DATA = "HUAWEI_WORKOUT_DATA_SAMPLE";

    @Override
    public String buildQuery(String tableName, long lastSyncTimestamp) {
        if (TABLE_HUAWEI_WORKOUT_DATA.equals(tableName)) {
            return "SELECT TIMESTAMP, WORKOUT_ID, HEART_RATE " +
                    "FROM " + tableName + " " +
                    "WHERE TIMESTAMP > ? " +
                    "ORDER BY TIMESTAMP";
        }

        // Standard Huawei activity sample table
        return "SELECT TIMESTAMP, DEVICE_ID, HEART_RATE " +
                "FROM " + tableName + " " +
                "WHERE TIMESTAMP > ? " +
                "ORDER BY TIMESTAMP";
    }

    @Override
    public HeartRateRecord extractRecord(Cursor cursor, String tableName,
                                         Map<String, Long> deviceMap, GadgetbridgeSyncSource sourceDbHelper) {
        if (TABLE_HUAWEI_WORKOUT_DATA.equals(tableName)) {
            return extractWorkoutRecord(cursor, deviceMap, sourceDbHelper);
        }

        // Standard Huawei activity sample
        return processStandardRecord(cursor, 0, 1, 2, tableName, deviceMap);
    }

    private HeartRateRecord extractWorkoutRecord(Cursor cursor, Map<String, Long> deviceMap,
                                                 GadgetbridgeSyncSource sourceDbHelper) {
        try {
            long timestamp = cursor.getLong(0);
            long workoutId = cursor.getLong(1);
            int heartRate = cursor.getInt(2);

            Long targetDeviceId = mapWorkoutToDevice(workoutId, deviceMap, sourceDbHelper);
            if (targetDeviceId == null) {
                AppLogger.d(TAG, "No device mapping found for workout ID: " + workoutId);
                return HeartRateRecord.invalid();
            }

            int correctedHr = correctHeartRate(heartRate);
            if (!isValidHeartRate(correctedHr)) {
                AppLogger.d(TAG, "Invalid heart rate: " + correctedHr + " for workout: " + workoutId);
                return HeartRateRecord.invalid();
            }

            return HeartRateRecord.valid(timestamp, targetDeviceId, correctedHr);

        } catch (Exception e) {
            AppLogger.e(TAG, "Error extracting workout record", e);
            return HeartRateRecord.invalid();
        }
    }

    private Long mapWorkoutToDevice(long workoutId, Map<String, Long> deviceMap, GadgetbridgeSyncSource sourceDbHelper) {
        try {
            String query = "SELECT DEVICE_ID FROM HUAWEI_WORKOUT_SUMMARY_SAMPLE WHERE WORKOUT_ID = ?";
            try (Cursor cursor = sourceDbHelper.getDatabase().rawQuery(query, new String[]{String.valueOf(workoutId)})) {
                if (cursor.moveToFirst()) {
                    String sourceDeviceId = String.valueOf(cursor.getLong(0));
                    Long targetDeviceId = findTargetDeviceId(sourceDeviceId, deviceMap, "workout_" + workoutId);
                    if (targetDeviceId == null) {
                        AppLogger.w(TAG, "No target device mapping for workout device ID: " + sourceDeviceId);
                    }
                    return targetDeviceId;
                } else {
                    AppLogger.w(TAG, "No workout summary found for workout ID: " + workoutId);
                    return null;
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error mapping workout to device: " + workoutId, e);
            return null;
        }
    }
}