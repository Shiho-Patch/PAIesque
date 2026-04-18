package org.ojrandom.paiesque.data.repositories;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.calculation.recovery.models.HrvResult;
import org.ojrandom.paiesque.logging.AppLogger;

import java.time.LocalDate;
import java.util.Map;
import java.util.TreeMap;

/**
 * Repository for daily HRV values (calculated averages)
 * Now uses unified timestamp table for tracking last processed timestamps
 */
public class DailyHrvRepository {
    private static final String TAG = "DailyHrvRepository";
    private final SQLiteDatabase database;

    public DailyHrvRepository(SQLiteDatabase database) {
        this.database = database;
    }

    /**
     * Load historical daily HRV averages for a device
     *
     * @param deviceId Device ID (use -1 for merged data)
     * @return TreeMap of LocalDate to HRV average
     */
    public synchronized TreeMap<LocalDate, Double> loadHistoricalHRV(int deviceId) {
        TreeMap<LocalDate, Double> historicalHRV = new TreeMap<>();

        String sql = "SELECT LOCAL_DATE, HRV_AVG FROM " +
                AppConstants.Tables.DAILY_HRV +
                " WHERE DEVICE_ID = ? " +
                " ORDER BY LOCAL_DATE";

        String[] args = new String[]{String.valueOf(deviceId)};

        AppLogger.d(TAG, "loadHistoricalHRV: deviceId=" + deviceId);

        Cursor cursor = null;
        try {
            cursor = database.rawQuery(sql, args);
            while (cursor.moveToNext()) {
                int dateInt = cursor.getInt(0);
                double hrvAvg = cursor.getDouble(1);
                LocalDate date = convertIntToLocalDate(dateInt);
                historicalHRV.put(date, hrvAvg);
            }
            AppLogger.d(TAG, "Loaded " + historicalHRV.size() + " HRV values for device: " + deviceId);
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
     *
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
            String insertSql = "INSERT OR REPLACE INTO " + AppConstants.Tables.DAILY_HRV + " (" +
                    "DEVICE_ID, LOCAL_DATE, HRV_AVG, SAMPLE_SIZE, " +
                    AppConstants.Columns.HRV_7D_EWMA + ", " +
                    AppConstants.Columns.HRV_30D_EWMA + ", " +
                    AppConstants.Columns.HRV_ACWR +
                    ") VALUES (?, ?, ?, ?, ?, ?, ?)";

            statement = database.compileStatement(insertSql);

            for (Map.Entry<LocalDate, HrvResult> entry : dailyHRV.entrySet()) {
                LocalDate date = entry.getKey();
                HrvResult result = entry.getValue();

                int dateInt = convertLocalDateToInt(date);

                statement.bindLong(1, deviceId);
                statement.bindLong(2, dateInt);
                statement.bindDouble(3, result.getHrvAvg());
                statement.bindLong(4, result.getSampleSize());

                // Set EWMA and ACWR to NULL initially - they will be updated by HrvService
                statement.bindNull(5);
                statement.bindNull(6);
                statement.bindNull(7);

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
     * Update HRV trend data (EWMA values and ACWR) for existing records
     */
    public synchronized void updateHrvTrendData(int deviceId, LocalDate date,
                                                double hrv7dEwma, double hrv30dEwma, double hrvAcwr) {
        if (database == null) {
            AppLogger.e(TAG, "updateHrvTrendData: Database not initialized");
            return;
        }

        int dateInt = convertLocalDateToInt(date);

        String sql = "UPDATE " + AppConstants.Tables.DAILY_HRV +
                " SET " +
                AppConstants.Columns.HRV_7D_EWMA + " = ?, " +
                AppConstants.Columns.HRV_30D_EWMA + " = ?, " +
                AppConstants.Columns.HRV_ACWR + " = ? " +
                "WHERE DEVICE_ID = ? AND LOCAL_DATE = ?";

        SQLiteStatement statement = null;
        try {
            statement = database.compileStatement(sql);
            statement.bindDouble(1, hrv7dEwma);
            statement.bindDouble(2, hrv30dEwma);
            statement.bindDouble(3, hrvAcwr);
            statement.bindLong(4, deviceId);
            statement.bindLong(5, dateInt);

            int rowsAffected = statement.executeUpdateDelete();

        } catch (Exception e) {
            AppLogger.e(TAG, String.format("Error updating HRV trend for device=%d, date=%s", deviceId, date), e);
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
     * Get last processed timestamp for HRV calculations from unified timestamp table
     *
     * @param deviceId Device ID
     * @return Last processed timestamp in milliseconds, or 0 if none
     */
    public long getLastProcessedTimestampForHRV(int deviceId) {
        String sql = "SELECT " + AppConstants.TimestampTable.Columns.LAST_PROCESSED_TIMESTAMP +
                " FROM " + AppConstants.TimestampTable.NAME +
                " WHERE " + AppConstants.TimestampTable.Columns.DEVICE_ID + " = ? AND " +
                AppConstants.TimestampTable.Columns.CALCULATION_TYPE + " = ?";

        Cursor cursor = null;
        try {
            cursor = database.rawQuery(sql, new String[]{
                    String.valueOf(deviceId),
                    AppConstants.TimestampTable.Types.HRV
            });
            if (cursor != null && cursor.moveToFirst()) {
                return cursor.getLong(0);
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error getting last processed HRV timestamp for device: " + deviceId, e);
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
     * Clear ALL daily HRV values for a specific device
     * @param deviceId Device ID (use -1 for merged data)
     * @return Number of rows deleted
     */
    public int clearAllDataForDevice(int deviceId) {
        int deletedCount = 0;
        try {
            String whereClause = "DEVICE_ID = ?";
            String[] whereArgs = new String[]{String.valueOf(deviceId)};
            deletedCount = database.delete(AppConstants.Tables.DAILY_HRV, whereClause, whereArgs);
            AppLogger.i(TAG, "Deleted " + deletedCount + " HRV records for device=" + deviceId);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error clearing HRV data for device=" + deviceId, e);
        }
        return deletedCount;
    }

    /**
     * Update last processed timestamp for HRV calculations in unified timestamp table
     *
     * @param deviceId  Device ID
     * @param timestamp Last processed timestamp in milliseconds
     */
    public void updateLastProcessedTimestampForHRV(int deviceId, long timestamp) {
        String sql = "INSERT OR REPLACE INTO " + AppConstants.TimestampTable.NAME + " (" +
                AppConstants.TimestampTable.Columns.DEVICE_ID + ", " +
                AppConstants.TimestampTable.Columns.CALCULATION_TYPE + ", " +
                AppConstants.TimestampTable.Columns.LAST_PROCESSED_TIMESTAMP +
                ") VALUES (?, ?, ?)";

        SQLiteStatement statement = null;
        try {
            statement = database.compileStatement(sql);
            statement.bindLong(1, deviceId);
            statement.bindString(2, AppConstants.TimestampTable.Types.HRV);
            statement.bindLong(3, timestamp);
            statement.execute();
            AppLogger.d(TAG, "Updated last processed HRV timestamp for device " + deviceId + " to " + timestamp);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error updating last processed HRV timestamp for device: " + deviceId, e);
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

    // ========== HELPER METHODS ==========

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