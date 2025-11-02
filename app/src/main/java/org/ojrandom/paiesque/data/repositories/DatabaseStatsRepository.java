// DatabaseStatsRepository.java
package org.ojrandom.paiesque.data.repositories;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.util.Log;

import org.ojrandom.paiesque.data.AppConstants;

import java.util.HashMap;
import java.util.Map;

public class DatabaseStatsRepository {
    private static final String TAG = "DatabaseStatsRepository";
    private final SQLiteDatabase database;

    public DatabaseStatsRepository(SQLiteDatabase database) {
        this.database = database;
    }

    public Map<String, Integer> getDatabaseStats() {
        Map<String, Integer> stats = new HashMap<>();

        try {
            // Count devices
            String devicesSql = "SELECT COUNT(*) FROM " + AppConstants.Database.TABLE_DEVICE;
            try (Cursor cursor = database.rawQuery(devicesSql, null)) {
                if (cursor.moveToFirst()) {
                    stats.put("devices", cursor.getInt(0));
                }
            }

            // Count heart rate records
            String heartRatesSql = "SELECT COUNT(*) FROM " + AppConstants.PaiesqueTables.HEART_RATES;
            try (Cursor cursor = database.rawQuery(heartRatesSql, null)) {
                if (cursor.moveToFirst()) {
                    stats.put("heart_rate_records", cursor.getInt(0));
                }
            }

            // Get date range
            String rangeSql = "SELECT MIN(" + AppConstants.Columns.TIMESTAMP + "), " +
                    "MAX(" + AppConstants.Columns.TIMESTAMP + ") FROM " +
                    AppConstants.PaiesqueTables.HEART_RATES;

            try (Cursor cursor = database.rawQuery(rangeSql, null)) {
                if (cursor.moveToFirst()) {
                    long minTimestamp = cursor.getLong(0);
                    long maxTimestamp = cursor.getLong(1);
                    stats.put("oldest_timestamp", (int) minTimestamp);
                    stats.put("newest_timestamp", (int) maxTimestamp);
                }
            }

        } catch (Exception e) {
            Log.e(TAG, "Error getting database statistics", e);
        }

        return stats;
    }

    public boolean isPaiesqueDbAvailable() {
        String sql = "SELECT name FROM sqlite_master WHERE type='table' AND name=?";
        try (Cursor cursor = database.rawQuery(sql,
                new String[]{AppConstants.PaiesqueTables.HEART_RATES})) {
            return cursor.moveToFirst();
        } catch (Exception e) {
            Log.e(TAG, "Error checking paiesque.db availability", e);
            return false;
        }
    }
}