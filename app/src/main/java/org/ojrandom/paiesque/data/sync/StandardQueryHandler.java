package org.ojrandom.paiesque.data.sync;

import android.database.Cursor;

import org.ojrandom.paiesque.data.GadgetbridgeSyncSource;

import java.util.Map;

/**
 * Standard query handler for manufacturers with typical table schemas.
 * Used by most devices that follow the TIMESTAMP, DEVICE_ID, HEART_RATE pattern.
 */
public class StandardQueryHandler extends BaseQueryHandler {

    @Override
    public String buildQuery(String tableName, long lastSyncTimestamp) {
        return "SELECT TIMESTAMP, DEVICE_ID, HEART_RATE " +
                "FROM " + tableName + " " +
                "WHERE TIMESTAMP > ? " +
                "ORDER BY TIMESTAMP";
    }

    @Override
    public HeartRateRecord extractRecord(Cursor cursor, String tableName,
                                         Map<String, Long> deviceMap, GadgetbridgeSyncSource sourceDbHelper) {
        // Standard schema: TIMESTAMP(0), DEVICE_ID(1), HEART_RATE(2)
        return processStandardRecord(cursor, 0, 1, 2, tableName, deviceMap);
    }
}