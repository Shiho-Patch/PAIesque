package org.ojrandom.paiesque.data.repositories;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.logging.AppLogger;

import java.util.ArrayList;
import java.util.List;

/**
 * Unified repository for calculation timestamps
 * Tracks last processed date for TRIMP, RHR, and HRV calculations per device
 */
public class TimestampRepository {
    private static final String TAG = "TimestampRepository";
    private final SQLiteDatabase database;

    public TimestampRepository(SQLiteDatabase database) {
        this.database = database;
    }

    /**
     * Get last processed date for a specific device and calculation type
     * @param deviceId Device ID (use -1 for merged device)
     * @param calculationType One of AppConstants.TimestampTable.Types
     * @return Last processed date as YYYYMMDD integer, or 0 if none
     */
    public int getLastProcessedDate(int deviceId, String calculationType) {
        String sql = "SELECT " + AppConstants.TimestampTable.Columns.LAST_PROCESSED_DATE +
                " FROM " + AppConstants.TimestampTable.NAME +
                " WHERE " + AppConstants.TimestampTable.Columns.DEVICE_ID + " = ? AND " +
                AppConstants.TimestampTable.Columns.CALCULATION_TYPE + " = ?";

        try (Cursor cursor = database.rawQuery(sql, new String[]{
                String.valueOf(deviceId),
                calculationType
        })) {
            if (cursor != null && cursor.moveToFirst()) {
                return cursor.getInt(0);
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error getting last processed date for device=" + deviceId +
                    ", type=" + calculationType, e);
        }
        return 0; // Default to 0 if no record exists
    }

    /**
     * Update last processed date for a specific device and calculation type
     * @param deviceId Device ID (use -1 for merged device)
     * @param calculationType One of AppConstants.TimestampTable.Types
     * @param date Last processed date as YYYYMMDD integer
     */
    public void updateLastProcessedDate(int deviceId, String calculationType, int date) {
        String sql = "INSERT OR REPLACE INTO " + AppConstants.TimestampTable.NAME + " (" +
                AppConstants.TimestampTable.Columns.DEVICE_ID + ", " +
                AppConstants.TimestampTable.Columns.CALCULATION_TYPE + ", " +
                AppConstants.TimestampTable.Columns.LAST_PROCESSED_DATE +
                ") VALUES (?, ?, ?)";

        SQLiteStatement statement = null;
        try {
            statement = database.compileStatement(sql);
            statement.bindLong(1, deviceId);
            statement.bindString(2, calculationType);
            statement.bindLong(3, date);
            statement.execute();
            AppLogger.d(TAG, "Updated last processed date for device=" + deviceId +
                    ", type=" + calculationType + " to " + date);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error updating last processed date for device=" + deviceId +
                    ", type=" + calculationType, e);
        } finally {
            if (statement != null) {
                try {
                    statement.close();
                } catch (Exception e) {
                    AppLogger.e(TAG, "Error closing statement", e);
                }
            }
        }
    }

    /**
     * Reset timestamp to 0 for a specific device and calculation type
     * This forces a full recalculation next time
     */
    public void resetTimestamp(int deviceId, String calculationType) {
        updateLastProcessedDate(deviceId, calculationType, 0);
    }

    /**
     * Reset all timestamps for a specific device (all calculation types)
     * Used when a new device is added (for merged device -1)
     */
    public void resetAllForDevice(int deviceId) {
        String sql = "UPDATE " + AppConstants.TimestampTable.NAME +
                " SET " + AppConstants.TimestampTable.Columns.LAST_PROCESSED_DATE + " = 0" +
                " WHERE " + AppConstants.TimestampTable.Columns.DEVICE_ID + " = ?";

        try {
            database.execSQL(sql, new Object[]{deviceId});
            AppLogger.d(TAG, "Reset all timestamps for device=" + deviceId);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error resetting timestamps for device=" + deviceId, e);
        }
    }

    /**
     * Reset timestamps for all devices of a specific calculation type
     * Used when global settings change
     */
    public void resetAllByType(String calculationType) {
        String sql = "UPDATE " + AppConstants.TimestampTable.NAME +
                " SET " + AppConstants.TimestampTable.Columns.LAST_PROCESSED_DATE + " = 0" +
                " WHERE " + AppConstants.TimestampTable.Columns.CALCULATION_TYPE + " = ?";

        try {
            database.execSQL(sql, new Object[]{calculationType});
            AppLogger.d(TAG, "Reset all timestamps for type=" + calculationType);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error resetting timestamps for type=" + calculationType, e);
        }
    }

    /**
     * Get all device IDs that have timestamps
     * Used when resetting timestamps for all devices
     */
    public List<Integer> getAllDeviceIds() {
        List<Integer> deviceIds = new ArrayList<>();
        String sql = "SELECT DISTINCT " + AppConstants.TimestampTable.Columns.DEVICE_ID +
                " FROM " + AppConstants.TimestampTable.NAME;

        try (Cursor cursor = database.rawQuery(sql, null)) {
            while (cursor.moveToNext()) {
                deviceIds.add(cursor.getInt(0));
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error getting all device IDs", e);
        }
        return deviceIds;
    }
}