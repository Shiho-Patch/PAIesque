package org.ojrandom.paiesque.data.repositories;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.hrv.HrvResult;
import org.ojrandom.paiesque.logging.AppLogger;

import java.time.LocalDate;
import java.util.Map;
import java.util.TreeMap;

/**
 * Repository for daily HRV values (calculated averages)
 * Follows same pattern as RhrRepository
 */
public class DailyHrvRepository {
    private static final String TAG = "DailyHrvRepository";
    private final SQLiteDatabase database;

    public DailyHrvRepository(SQLiteDatabase database) {
        this.database = database;
    }

    /**
     * Load historical daily HRV averages for a device
     * @param deviceId Device ID (-1 for merged)
     * @return TreeMap of LocalDate to HRV average
     */
    public synchronized TreeMap<LocalDate, Double> loadHistoricalHRV(int deviceId) {
        TreeMap<LocalDate, Double> historicalHRV = new TreeMap<>();

        String deviceFilter = deviceId != -1 ? " AND " + AppConstants.Columns.DEVICE_ID + " = " + deviceId : "";

        String sql = "SELECT LOCAL_DATE, HRV_AVG FROM " +
                AppConstants.PaiesqueTables.DAILY_HRV_VALUES +
                " WHERE 1=1" + deviceFilter +
                " ORDER BY LOCAL_DATE";

        Cursor cursor = null;
        try {
            cursor = database.rawQuery(sql, null);
            while (cursor.moveToNext()) {
                int dateInt = cursor.getInt(0);
                double hrvAvg = cursor.getDouble(1);
                LocalDate date = convertIntToLocalDate(dateInt);
                historicalHRV.put(date, hrvAvg);
            }
            AppLogger.d(TAG, "Loaded " + historicalHRV.size() + " historical HRV values for device: " + deviceId);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error loading historical HRV for device: " + deviceId, e);
        } finally {
            if (cursor != null) {
                try {
                    cursor.close();
                } catch (Exception e) {
                    AppLogger.e(TAG, "Error closing cursor", e);
                }
            }
        }
        return historicalHRV;
    }

    /**
     * Store daily HRV averages
     * @param dailyHRV Map of date to HrvResult
     * @param deviceId Device ID
     */
    public synchronized void storeDailyHRVValues(Map<LocalDate, HrvResult> dailyHRV, int deviceId) {
        if (database == null) {
            AppLogger.e(TAG, "Database not initialized");
            return;
        }

        if (dailyHRV.isEmpty()) {
            AppLogger.d(TAG, "No HRV values to store for device: " + deviceId);
            return;
        }

        database.beginTransaction();
        SQLiteStatement statement = null;
        try {
            String insertSql = "INSERT OR REPLACE INTO " + AppConstants.PaiesqueTables.DAILY_HRV_VALUES + " (" +
                    "DEVICE_ID, LOCAL_DATE, HRV_AVG, SAMPLE_SIZE" +
                    ") VALUES (?, ?, ?, ?)";

            statement = database.compileStatement(insertSql);

            for (Map.Entry<LocalDate, HrvResult> entry : dailyHRV.entrySet()) {
                LocalDate date = entry.getKey();
                HrvResult result = entry.getValue();

                int dateInt = convertLocalDateToInt(date);

                statement.bindLong(1, deviceId);
                statement.bindLong(2, dateInt);
                statement.bindDouble(3, result.getHrvAvg());
                statement.bindLong(4, result.getSampleSize());

                statement.execute();
                statement.clearBindings();
            }

            database.setTransactionSuccessful();
            AppLogger.i(TAG, "Stored " + dailyHRV.size() + " daily HRV values for device: " + deviceId);

        } catch (Exception e) {
            AppLogger.e(TAG, "Error storing daily HRV values", e);
        } finally {
            if (statement != null) {
                try {
                    statement.close();
                } catch (Exception e) {
                    AppLogger.e(TAG, "Error closing statement", e);
                }
            }
            database.endTransaction();
        }
    }

    /**
     * Get last processed date for HRV calculations
     * @param deviceId Device ID
     * @return Last processed date as YYYYMMDD integer, or 0 if none
     */
    public int getLastProcessedDateForHRV(int deviceId) {
        String sql = "SELECT LAST_PROCESSED_DATE FROM " +
                AppConstants.PaiesqueTables.HRV_TIMESTAMPS +
                " WHERE DEVICE_ID = ?";

        Cursor cursor = null;
        try {
            cursor = database.rawQuery(sql, new String[]{String.valueOf(deviceId)});
            if (cursor != null && cursor.moveToFirst()) {
                return cursor.getInt(0);
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error getting last processed HRV date for device: " + deviceId, e);
        } finally {
            if (cursor != null) {
                try {
                    cursor.close();
                } catch (Exception e) {
                    AppLogger.e(TAG, "Error closing cursor", e);
                }
            }
        }
        return 0;
    }

    /**
     * Update last processed date for HRV calculations
     * @param deviceId Device ID
     * @param localDate Last processed date as YYYYMMDD integer
     */
    public void updateLastProcessedDateForHRV(int deviceId, int localDate) {
        String sql = "INSERT OR REPLACE INTO " + AppConstants.PaiesqueTables.HRV_TIMESTAMPS + " (" +
                "DEVICE_ID, LAST_PROCESSED_DATE" +
                ") VALUES (?, ?)";

        SQLiteStatement statement = null;
        try {
            statement = database.compileStatement(sql);
            statement.bindLong(1, deviceId);
            statement.bindLong(2, localDate);
            statement.execute();
            AppLogger.d(TAG, "Updated last processed HRV date for device " + deviceId + " to " + localDate);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error updating last processed HRV date for device: " + deviceId, e);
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

    private int convertLocalDateToInt(LocalDate date) {
        return date.getYear() * 10000 + date.getMonthValue() * 100 + date.getDayOfMonth();
    }

    private LocalDate convertIntToLocalDate(int dateInt) {
        int year = dateInt / 10000;
        int month = (dateInt % 10000) / 100;
        int day = dateInt % 100;
        return LocalDate.of(year, month, day);
    }
}