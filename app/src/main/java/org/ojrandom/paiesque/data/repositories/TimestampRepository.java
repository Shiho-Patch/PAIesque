package org.ojrandom.paiesque.data.repositories;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.logging.AppLogger;

import java.util.ArrayList;
import java.util.List;

public class TimestampRepository {
    private static final String TAG = "TimestampRepository";
    private final SQLiteDatabase database;

    public TimestampRepository(SQLiteDatabase database) {
        this.database = database;
    }

    public long getLastProcessedTimestamp(int deviceId, String calculationType) {
        String sql = "SELECT last_processed_timestamp" +
                " FROM " + AppConstants.Tables.CALCULATION_TRACKER +
                " WHERE device_id = ? AND calculation_type = ?";

        try (Cursor cursor = database.rawQuery(sql, new String[]{
                String.valueOf(deviceId),
                calculationType
        })) {
            if (cursor != null && cursor.moveToFirst()) {
                return cursor.getLong(0);
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error getting last processed timestamp", e);
        }
        return 0;
    }

    public void updateLastProcessedTimestamp(int deviceId, String calculationType, long timestamp) {
        String sql = "INSERT OR REPLACE INTO " + AppConstants.Tables.CALCULATION_TRACKER + " (" +
                "device_id, calculation_type, last_processed_timestamp" +
                ") VALUES (?, ?, ?)";

        SQLiteStatement statement = null;
        try {
            statement = database.compileStatement(sql);
            statement.bindLong(1, deviceId);
            statement.bindString(2, calculationType);
            statement.bindLong(3, timestamp);
            statement.execute();
            AppLogger.d(TAG, "Updated timestamp for device=" + deviceId + ", type=" + calculationType + " to " + timestamp);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error updating timestamp", e);
        } finally {
            if (statement != null) statement.close();
        }
    }

    public void resetTimestamp(int deviceId, String calculationType) {
        updateLastProcessedTimestamp(deviceId, calculationType, 0);
    }

    public void resetAllForDevice(int deviceId) {
        String sql = "UPDATE " + AppConstants.Tables.CALCULATION_TRACKER +
                " SET last_processed_timestamp = 0 WHERE device_id = ?";
        try {
            database.execSQL(sql, new Object[]{deviceId});
            AppLogger.d(TAG, "Reset all timestamps for device=" + deviceId);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error resetting timestamps", e);
        }
    }

    public void resetAllByType(String calculationType) {
        String sql = "UPDATE " + AppConstants.Tables.CALCULATION_TRACKER +
                " SET last_processed_timestamp = 0 WHERE calculation_type = ?";
        try {
            database.execSQL(sql, new Object[]{calculationType});
            AppLogger.d(TAG, "Reset all timestamps for type=" + calculationType);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error resetting timestamps", e);
        }
    }

    public long getMaxHeartRateTimestamp(int deviceId) {
        String sql;
        String[] args;

        if (deviceId == -1) {
            sql = "SELECT MAX(TIMESTAMP) FROM " + AppConstants.Tables.HEART_RATE_SAMPLES;
            args = new String[0];
        } else {
            sql = "SELECT MAX(TIMESTAMP) FROM " + AppConstants.Tables.HEART_RATE_SAMPLES +
                    " WHERE DEVICE_ID = ?";
            args = new String[]{String.valueOf(deviceId)};
        }

        try (Cursor cursor = database.rawQuery(sql, args)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) {
                long result = cursor.getLong(0);
                AppLogger.d(TAG, "getMaxHeartRateTimestamp: device=" + deviceId + ", result=" + result);
                return result;
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error getting max heart rate timestamp", e);
        }
        return 0;
    }

    public long getMaxHrvTimestamp(int deviceId) {
        String sql;
        String[] args;

        if (deviceId == -1) {
            sql = "SELECT MAX(TIMESTAMP) FROM " + AppConstants.Tables.HRV_SAMPLES;
            args = new String[0];
        } else {
            sql = "SELECT MAX(TIMESTAMP) FROM " + AppConstants.Tables.HRV_SAMPLES +
                    " WHERE DEVICE_ID = ?";
            args = new String[]{String.valueOf(deviceId)};
        }

        try (Cursor cursor = database.rawQuery(sql, args)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) {
                long result = cursor.getLong(0);
                AppLogger.d(TAG, "getMaxHrvTimestamp: device=" + deviceId + ", result=" + result);
                return result;
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error getting max HRV timestamp", e);
        }
        return 0;
    }

    /**
     * Get the first LOCAL_DATE that has new data after the last processed timestamp
     * @param deviceId Device ID
     * @param lastProcessedTimestamp Last processed timestamp in seconds
     * @param rawTable The raw data table to query (HEART_RATE_SAMPLES or HRV_SAMPLES)
     * @return The first LOCAL_DATE with new data, or 0 if no new data
     */
    public int getStartLocalDateForNewData(int deviceId, long lastProcessedTimestamp, String rawTable) {
        // If lastProcessedTimestamp is 0, start from beginning (return 0 means start from min date)
        if (lastProcessedTimestamp == 0) {
            AppLogger.d(TAG, "getStartLocalDateForNewData: lastProcessedTimestamp=0, starting from beginning");
            return 0;
        }

        // Query for the minimum LOCAL_DATE where TIMESTAMP > lastProcessedTimestamp
        String sql = "SELECT MIN(LOCAL_DATE) FROM " + rawTable +
                " WHERE DEVICE_ID = ? AND TIMESTAMP > ?";

        try (Cursor cursor = database.rawQuery(sql, new String[]{
                String.valueOf(deviceId),
                String.valueOf(lastProcessedTimestamp)
        })) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) {
                int result = cursor.getInt(0);
                AppLogger.d(TAG, "getStartLocalDateForNewData: device=" + deviceId +
                        ", lastTimestamp=" + lastProcessedTimestamp +
                        ", result=" + result);
                return result;
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error getting start local date", e);
        }

        AppLogger.d(TAG, "getStartLocalDateForNewData: no new data for device=" + deviceId +
                ", lastTimestamp=" + lastProcessedTimestamp);
        return 0;
    }

    public List<Integer> getAllDeviceIds() {
        List<Integer> deviceIds = new ArrayList<>();
        String sql = "SELECT DISTINCT device_id FROM " + AppConstants.Tables.CALCULATION_TRACKER;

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