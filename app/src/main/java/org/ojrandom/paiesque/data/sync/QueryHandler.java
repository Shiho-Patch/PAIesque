package org.ojrandom.paiesque.data.sync;

import android.database.Cursor;

import org.ojrandom.paiesque.data.GadgetbridgeSyncSource;

import java.util.Map;

/**
 * Core interface for manufacturer-specific query handling.
 * Enables elegant polymorphism while maintaining clear contracts.
 */
public interface QueryHandler {

    /**
     * Builds the appropriate SQL query for the manufacturer's table.
     *
     * @param tableName The source table name
     * @param lastSyncTimestamp The timestamp after which to fetch records
     * @return SQL query string with proper ordering
     */
    String buildQuery(String tableName, long lastSyncTimestamp);

    /**
     * Extracts and validates a heart rate record from the cursor.
     *
     * @param cursor Database cursor positioned at the current record
     * @param tableName Source table name for context
     * @param deviceMap Mapping from source to target device IDs
     * @param sourceDbHelper Helper for additional database operations
     * @return Validated heart rate record or invalid record if processing fails
     */
    HeartRateRecord extractRecord(Cursor cursor, String tableName,
                                  Map<String, Long> deviceMap, GadgetbridgeSyncSource sourceDbHelper);

    /**
     * Immutable value object representing a processed heart rate record.
     * Elegant alternative to multiple return values or null checks.
     */
    final class HeartRateRecord {
        public final long timestamp;
        public final Long deviceId;
        public final int heartRate;
        public final boolean isValid;

        private HeartRateRecord(long timestamp, Long deviceId, int heartRate, boolean isValid) {
            this.timestamp = timestamp;
            this.deviceId = deviceId;
            this.heartRate = heartRate;
            this.isValid = isValid;
        }

        public static HeartRateRecord invalid() {
            return new HeartRateRecord(0, null, 0, false);
        }

        public static HeartRateRecord valid(long timestamp, Long deviceId, int heartRate) {
            return new HeartRateRecord(timestamp, deviceId, heartRate, true);
        }

        @Override
        public String toString() {
            return String.format("HeartRateRecord{timestamp=%d, deviceId=%s, heartRate=%d, valid=%s}",
                    timestamp, deviceId, heartRate, isValid);
        }
    }
}