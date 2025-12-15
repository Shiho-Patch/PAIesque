package org.ojrandom.paiesque.data.sync;

import android.database.Cursor;
import org.ojrandom.paiesque.data.GadgetbridgeSyncSource;
import org.ojrandom.paiesque.logging.AppLogger;

import java.util.Map;

/**
 * Query handler for manufacturers with separate activity and heart rate tables.
 * Used by CMF and COLMI devices that store heart rate data in a separate table.
 */
public class TwoTableQueryHandler extends StandardQueryHandler {

    @Override
    public String buildQuery(String tableName, long lastSyncTimestamp) {
        // For backward compatibility - default to single table behavior
        AppLogger.w(TAG, "TwoTableQueryHandler called with single table name: " + tableName +
                " - This handler is designed for two-table JOIN queries");
        return super.buildQuery(tableName, lastSyncTimestamp);
    }

    /**
     * Builds a JOIN query for two tables (activity and heart rate tables).
     * This method is called by HeartRateSyncService when it detects multiple tables.
     *
     * @param tableNames Array containing exactly 2 table names: [activityTable, heartRateTable]
     * @param lastSyncTimestamp The timestamp filter for incremental sync
     * @return SQL JOIN query string
     */
    public String buildJoinQuery(String[] tableNames, long lastSyncTimestamp) {
        if (tableNames.length != 2) {
            AppLogger.e(TAG, "TwoTableQueryHandler requires exactly 2 tables, got: " + tableNames.length);
            throw new IllegalArgumentException("TwoTableQueryHandler requires exactly 2 tables");
        }

        String activityTable = tableNames[0];
        String heartRateTable = tableNames[1];

        // Build JOIN query - assumes both tables have TIMESTAMP and DEVICE_ID columns
        // Note: Using direct timestamp value instead of ? placeholder
        String query = "SELECT a.TIMESTAMP, a.DEVICE_ID, h.HEART_RATE " +
                "FROM " + activityTable + " a " +
                "INNER JOIN " + heartRateTable + " h " +
                "ON a.TIMESTAMP = h.TIMESTAMP AND a.DEVICE_ID = h.DEVICE_ID " +
                "WHERE a.TIMESTAMP > " + lastSyncTimestamp + " " +
                "ORDER BY a.TIMESTAMP";

        AppLogger.d(TAG, "Built JOIN query for tables: " + activityTable + " + " + heartRateTable);
        AppLogger.v(TAG, "JOIN query: " + query);
        return query;
    }

    @Override
    public HeartRateRecord extractRecord(Cursor cursor, String tableName,
                                         Map<String, Long> deviceMap, GadgetbridgeSyncSource sourceDbHelper) {
        // Use the same extraction logic as StandardQueryHandler
        // Column indices: 0=TIMESTAMP, 1=DEVICE_ID, 2=HEART_RATE
        try {
            long timestamp = cursor.getLong(0);
            String sourceDeviceId = String.valueOf(cursor.getLong(1));
            int heartRate = cursor.getInt(2);

            return createHeartRateRecord(timestamp, sourceDeviceId, heartRate, deviceMap, tableName);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error extracting record in TwoTableQueryHandler", e);
            return HeartRateRecord.invalid();
        }
    }
}