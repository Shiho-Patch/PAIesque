package org.ojrandom.paiesque.data.sync;

import android.database.Cursor;
import android.util.Log;

import org.ojrandom.paiesque.logging.AppLogger;

import java.util.Map;

/**
 * Base class for all query handlers providing common heart rate processing logic.
 * Elegant solution that avoids code duplication while allowing manufacturer-specific customizations.
 */
public abstract class BaseQueryHandler implements QueryHandler {
    protected static final String TAG = "BaseQueryHandler";

    /**
     * Creates a heart rate record with proper validation and device mapping.
     * Reusable across different query handlers.
     */
    protected HeartRateRecord createHeartRateRecord(long timestamp, String sourceDeviceId,
                                                    int heartRate, Map<String, Long> deviceMap,
                                                    String context) {
        Long targetDeviceId = findTargetDeviceId(sourceDeviceId, deviceMap, context);
        if (targetDeviceId == null) {
            return HeartRateRecord.invalid();
        }

        int correctedHr = correctHeartRate(heartRate);
        if (!isValidHeartRate(correctedHr)) {
            return HeartRateRecord.invalid();
        }

        return HeartRateRecord.valid(timestamp, targetDeviceId, correctedHr);
    }

    /**
     * Corrects heart rate values from device-specific formats to standard range.
     * Handles common issues like negative values in certain device protocols.
     */
    protected int correctHeartRate(int heartRate) {
        // Handle negative values (common in some device protocols where values are stored as signed bytes)
        if (heartRate < 0) {
            int corrected = heartRate + 256;
            // Only return if it's a plausible heart rate after correction
            if (corrected >= 30 && corrected <= 220) {
                // AppLogger.d(TAG, "Corrected heart rate from " + heartRate + " to " + corrected);
                return corrected;
            }
        }
        return heartRate;
    }

    /**
     * Validates heart rate values against physiological limits.
     * Filters out implausible values that could skew calculations.
     */
    protected boolean isValidHeartRate(int heartRate) {
        // Reasonable heart rate range for humans (30-220 BPM)
        boolean valid = heartRate >= 30 && heartRate <= 220;
        if (!valid) {
            // AppLogger.d(TAG, "Filtered out invalid heart rate: " + heartRate);
        }
        return valid;
    }

    /**
     * Finds target device ID from source device ID using the device mapping.
     * Provides consistent logging for device mapping issues.
     */
    protected Long findTargetDeviceId(String sourceDeviceId, Map<String, Long> deviceMap, String context) {
        Long targetDeviceId = deviceMap.get(sourceDeviceId);
        if (targetDeviceId == null) {
            AppLogger.d(TAG, "No device mapping for source ID: " + sourceDeviceId + " in context: " + context);
        }
        return targetDeviceId;
    }

    /**
     * Processes a standard heart rate record with common validation and correction.
     * Used by most manufacturers with standard table schemas.
     */
    protected HeartRateRecord processStandardRecord(Cursor cursor, int timestampIndex,
                                                    int deviceIdIndex, int heartRateIndex,
                                                    String tableName, Map<String, Long> deviceMap) {
        try {
            long timestamp = cursor.getLong(timestampIndex);
            String sourceDeviceId = String.valueOf(cursor.getLong(deviceIdIndex));
            int heartRate = cursor.getInt(heartRateIndex);

            Long targetDeviceId = findTargetDeviceId(sourceDeviceId, deviceMap, tableName);
            if (targetDeviceId == null) {
                return HeartRateRecord.invalid();
            }

            int correctedHr = correctHeartRate(heartRate);
            if (!isValidHeartRate(correctedHr)) {
                return HeartRateRecord.invalid();
            }

            return HeartRateRecord.valid(timestamp, targetDeviceId, correctedHr);

        } catch (Exception e) {
            AppLogger.e(TAG, "Error processing standard record from " + tableName, e);
            return HeartRateRecord.invalid();
        }
    }
}