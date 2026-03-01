package org.ojrandom.paiesque.data.repositories;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.rhr.RhrResult;

import java.time.LocalDate;
import java.util.Map;
import java.util.TreeMap;

public class RhrRepository {
    private static final String TAG = "RhrRepository";
    private final SQLiteDatabase database;

    public RhrRepository(SQLiteDatabase database) {
        this.database = database;
    }

    /**
     * Load historical RHR values for a device
     * @param deviceId Device ID (use -1 for merged data that was pre-calculated and stored with device_id = -1)
     * @return TreeMap of LocalDate to RHR value
     */
    public synchronized TreeMap<LocalDate, Integer> loadHistoricalRHR(int deviceId) {
        TreeMap<LocalDate, Integer> historicalRHR = new TreeMap<>();

        String sql = "SELECT LOCAL_DATE, RHR_VALUE FROM " +
                AppConstants.PaiesqueTables.RHR_VALUES +
                " WHERE DEVICE_ID = ? " +
                " ORDER BY LOCAL_DATE";

        String[] args = new String[]{String.valueOf(deviceId)};

        AppLogger.d(TAG, "loadHistoricalRHR: deviceId=" + deviceId);

        Cursor cursor = null;
        try {
            cursor = database.rawQuery(sql, args);
            while (cursor.moveToNext()) {
                int dateInt = cursor.getInt(0);
                int rhrValue = cursor.getInt(1);
                LocalDate date = convertIntToLocalDate(dateInt);
                historicalRHR.put(date, rhrValue);
            }
            AppLogger.d(TAG, "Loaded " + historicalRHR.size() + " RHR values for device: " + deviceId);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error loading historical RHR for device: " + deviceId, e);
        } finally {
            if (cursor != null) {
                try {
                    cursor.close();
                } catch (Exception e) {
                    AppLogger.e(TAG, "Error closing cursor", e);
                }
            }
        }
        return historicalRHR;
    }

    /**
     * Load RHR trend data including EWMA values and ACWR
     * Returns map of date -> [rhrValue, rhr7dEwma, rhr30dEwma, rhrAcwr]
     */
    public synchronized TreeMap<LocalDate, double[]> loadRhrTrendData(int deviceId) {
        TreeMap<LocalDate, double[]> trendData = new TreeMap<>();

        String deviceFilter = deviceId != -1 ? " AND " + AppConstants.Columns.DEVICE_ID + " = " + deviceId : "";

        String sql = "SELECT LOCAL_DATE, RHR_VALUE, " +
                AppConstants.Columns.RHR_7D_EWMA + ", " +
                AppConstants.Columns.RHR_30D_EWMA + ", " +
                AppConstants.Columns.RHR_ACWR +
                " FROM " + AppConstants.PaiesqueTables.RHR_VALUES +
                " WHERE 1=1" + deviceFilter +
                " ORDER BY LOCAL_DATE";

        Cursor cursor = null;
        try {
            cursor = database.rawQuery(sql, null);
            while (cursor.moveToNext()) {
                int dateInt = cursor.getInt(0);
                int rhrValue = cursor.getInt(1);
                double rhr7dEwma = cursor.getDouble(2);
                double rhr30dEwma = cursor.getDouble(3);
                double rhrAcwr = cursor.getDouble(4);

                LocalDate date = convertIntToLocalDate(dateInt);
                trendData.put(date, new double[]{rhrValue, rhr7dEwma, rhr30dEwma, rhrAcwr});
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error loading RHR trend data for device: " + deviceId, e);
        } finally {
            if (cursor != null) {
                try {
                    cursor.close();
                } catch (Exception e) {
                    AppLogger.e(TAG, "Error closing cursor", e);
                }
            }
        }
        return trendData;
    }

    /**
     * Store enhanced daily RHR values with metadata
     * UPDATED: Added transaction logging
     */
    public synchronized void storeEnhancedDailyRHRValues(Map<LocalDate, RhrResult> dailyEnhancedRHR, int deviceId) {
        if (database == null) {
            AppLogger.e(TAG, "Database not initialized");
            return;
        }

        if (dailyEnhancedRHR.isEmpty()) {
            AppLogger.d(TAG, "No RHR values to store for device: " + deviceId);
            return;
        }

        // Log database state BEFORE transaction
        AppLogger.d(TAG, "=== BEFORE STORE TRANSACTION ===");
        AppLogger.d(TAG, "Thread: " + Thread.currentThread().getName());
        AppLogger.d(TAG, "Database in transaction: " + database.inTransaction());
        AppLogger.d(TAG, "Database isDbLockedByCurrentThread: " + database.isDbLockedByCurrentThread());

        database.beginTransaction();
        AppLogger.d(TAG, "=== TRANSACTION STARTED ===");

        SQLiteStatement statement = null;
        try {
            String insertSql = "INSERT OR REPLACE INTO " + AppConstants.PaiesqueTables.RHR_VALUES + " (" +
                    "DEVICE_ID, LOCAL_DATE, RHR_VALUE, SAMPLE_SIZE, STRATEGY_USED, " +
                    AppConstants.Columns.RHR_7D_EWMA + ", " +
                    AppConstants.Columns.RHR_30D_EWMA + ", " +
                    AppConstants.Columns.RHR_ACWR +
                    ") VALUES (?, ?, ?, ?, ?, ?, ?, ?)";

            statement = database.compileStatement(insertSql);

            for (Map.Entry<LocalDate, RhrResult> entry : dailyEnhancedRHR.entrySet()) {
                LocalDate date = entry.getKey();
                RhrResult result = entry.getValue();

                int dateInt = convertLocalDateToInt(date);

                statement.bindLong(1, deviceId);
                statement.bindLong(2, dateInt);
                statement.bindLong(3, result.getRhrValue());
                statement.bindLong(4, result.getSampleSize());
                statement.bindString(5, "enhanced_p5");
                statement.bindNull(6);  // RHR_7D_EWMA
                statement.bindNull(7);  // RHR_30D_EWMA
                statement.bindNull(8);  // RHR_ACWR

                statement.execute();
                statement.clearBindings();

                AppLogger.d(TAG, "Inserted RHR record for device=" + deviceId +
                        ", date=" + date + " (" + dateInt + ")" +
                        ", value=" + result.getRhrValue() +
                        ", sampleSize=" + result.getSampleSize());
            }

            database.setTransactionSuccessful();
            AppLogger.d(TAG, "=== TRANSACTION SUCCESSFUL ===");
            AppLogger.i(TAG, "Stored " + dailyEnhancedRHR.size() + " enhanced RHR values for device: " + deviceId);

        } catch (Exception e) {
            AppLogger.e(TAG, "Error storing enhanced RHR values", e);
            throw e;
        } finally {
            if (statement != null) {
                try {
                    statement.close();
                } catch (Exception e) {
                    AppLogger.e(TAG, "Error closing statement", e);
                }
            }
            database.endTransaction();
            AppLogger.d(TAG, "=== TRANSACTION ENDED ===");
            AppLogger.d(TAG, "Database in transaction after end: " + database.inTransaction());
        }
    }

    /**
     * Update RHR trend data (EWMA values and ACWR) for existing records
     * UPDATED: Added verification query and transaction logging
     */
    public synchronized void updateRhrTrendData(int deviceId, LocalDate date,
                                                double rhr7dEwma, double rhr30dEwma, double rhrAcwr) {
        if (database == null) {
            AppLogger.e(TAG, "updateRhrTrendData: Database not initialized");
            return;
        }

        int dateInt = convertLocalDateToInt(date);

        // Log database state BEFORE update
        AppLogger.d(TAG, "=== BEFORE RHR TREND UPDATE ===");
        AppLogger.d(TAG, "Thread: " + Thread.currentThread().getName());
        AppLogger.d(TAG, "Database in transaction: " + database.inTransaction());
        AppLogger.d(TAG, "Database isDbLockedByCurrentThread: " + database.isDbLockedByCurrentThread());

        // DEBUG: Log what we're trying to update
        AppLogger.d(TAG, String.format("updateRhrTrendData: Attempting to update device=%d, date=%s (%d), values=[7d=%.1f, 30d=%.1f, acwr=%.2f]",
                deviceId, date, dateInt, rhr7dEwma, rhr30dEwma, rhrAcwr));

        // First, check if the record exists
        String checkSql = "SELECT COUNT(*) FROM " + AppConstants.PaiesqueTables.RHR_VALUES +
                " WHERE DEVICE_ID = ? AND LOCAL_DATE = ?";

        try (Cursor cursor = database.rawQuery(checkSql, new String[]{
                String.valueOf(deviceId), String.valueOf(dateInt)})) {
            if (cursor != null && cursor.moveToFirst()) {
                int count = cursor.getInt(0);
                AppLogger.d(TAG, "updateRhrTrendData: Found " + count + " records matching device=" + deviceId + ", date=" + dateInt);
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "updateRhrTrendData: Error checking for existing record", e);
        }

        // Now attempt the update
        String sql = "UPDATE " + AppConstants.PaiesqueTables.RHR_VALUES +
                " SET " +
                AppConstants.Columns.RHR_7D_EWMA + " = ?, " +
                AppConstants.Columns.RHR_30D_EWMA + " = ?, " +
                AppConstants.Columns.RHR_ACWR + " = ? " +
                "WHERE DEVICE_ID = ? AND LOCAL_DATE = ?";

        AppLogger.d(TAG, "updateRhrTrendData: SQL=" + sql);

        SQLiteStatement statement = null;
        try {
            statement = database.compileStatement(sql);
            statement.bindDouble(1, rhr7dEwma);
            statement.bindDouble(2, rhr30dEwma);
            statement.bindDouble(3, rhrAcwr);
            statement.bindLong(4, deviceId);
            statement.bindLong(5, dateInt);

            int rowsAffected = statement.executeUpdateDelete();

            AppLogger.d(TAG, "updateRhrTrendData: executeUpdateDelete returned " + rowsAffected + " rows affected");

            if (rowsAffected > 0) {
                AppLogger.i(TAG, String.format("updateRhrTrendData: SUCCESS - Updated device=%d, date=%s", deviceId, date));

                // VERIFICATION: Immediately query to confirm the update stuck
                String verifySql = "SELECT " +
                        AppConstants.Columns.RHR_7D_EWMA + ", " +
                        AppConstants.Columns.RHR_30D_EWMA + ", " +
                        AppConstants.Columns.RHR_ACWR +
                        " FROM " + AppConstants.PaiesqueTables.RHR_VALUES +
                        " WHERE DEVICE_ID = ? AND LOCAL_DATE = ?";

                try (Cursor verifyCursor = database.rawQuery(verifySql,
                        new String[]{String.valueOf(deviceId), String.valueOf(dateInt)})) {
                    if (verifyCursor != null && verifyCursor.moveToFirst()) {
                        double verified7d = verifyCursor.getDouble(0);
                        double verified30d = verifyCursor.getDouble(1);
                        double verifiedAcwr = verifyCursor.getDouble(2);

                        AppLogger.d(TAG, String.format("VERIFICATION after update: device=%d, date=%s -> " +
                                        "7d=%.1f, 30d=%.1f, acwr=%.2f",
                                deviceId, date, verified7d, verified30d, verifiedAcwr));

                        // Check if values match what we tried to set
                        if (Math.abs(verified7d - rhr7dEwma) > 0.01) {
                            AppLogger.e(TAG, "!!! VERIFICATION FAILED - 7d EWMA mismatch: expected=" +
                                    rhr7dEwma + ", actual=" + verified7d);
                        }
                        if (Math.abs(verified30d - rhr30dEwma) > 0.01) {
                            AppLogger.e(TAG, "!!! VERIFICATION FAILED - 30d EWMA mismatch: expected=" +
                                    rhr30dEwma + ", actual=" + verified30d);
                        }
                        if (Math.abs(verifiedAcwr - rhrAcwr) > 0.01) {
                            AppLogger.e(TAG, "!!! VERIFICATION FAILED - ACWR mismatch: expected=" +
                                    rhrAcwr + ", actual=" + verifiedAcwr);
                        }
                    } else {
                        AppLogger.e(TAG, "!!! VERIFICATION FAILED - Could not find record after update");
                    }
                }
            } else {
                AppLogger.w(TAG, String.format("updateRhrTrendData: FAILED - No rows updated for device=%d, date=%s", deviceId, date));
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "updateRhrTrendData: SQL ERROR", e);
        } finally {
            if (statement != null) {
                try {
                    statement.close();
                } catch (Exception e) {
                    AppLogger.e(TAG, "updateRhrTrendData: Error closing statement", e);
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