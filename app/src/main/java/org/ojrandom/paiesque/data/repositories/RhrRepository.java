package org.ojrandom.paiesque.data.repositories;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.calculation.recovery.models.RhrResult;

import java.time.LocalDate;
import java.util.Map;
import java.util.TreeMap;

public class RhrRepository {
    private static final String TAG = "RhrRepository";
    private final SQLiteDatabase database;

    public RhrRepository(SQLiteDatabase database) {
        this.database = database;
    }

    public synchronized TreeMap<LocalDate, Integer> loadHistoricalRHR(int deviceId) {
        TreeMap<LocalDate, Integer> historicalRHR = new TreeMap<>();

        String sql = "SELECT LOCAL_DATE, RHR_VALUE FROM " +
                AppConstants.Tables.DAILY_RHR +
                " WHERE DEVICE_ID = ? " +
                " ORDER BY LOCAL_DATE";

        String[] args = new String[]{String.valueOf(deviceId)};

        Cursor cursor = null;
        try {
            cursor = database.rawQuery(sql, args);
            while (cursor.moveToNext()) {
                int dateInt = cursor.getInt(0);
                int rhrValue = cursor.getInt(1);
                LocalDate date = convertIntToLocalDate(dateInt);
                historicalRHR.put(date, rhrValue);
            }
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

    public synchronized void storeEnhancedDailyRHRValues(Map<LocalDate, RhrResult> dailyEnhancedRHR, int deviceId) {
        if (database == null) {
            AppLogger.e(TAG, "Database not initialized");
            return;
        }

        if (dailyEnhancedRHR.isEmpty()) {
            return;
        }

        database.beginTransaction();
        SQLiteStatement statement = null;
        try {
            String insertSql = "INSERT OR REPLACE INTO " + AppConstants.Tables.DAILY_RHR + " (" +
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
                statement.bindNull(6);
                statement.bindNull(7);
                statement.bindNull(8);

                statement.execute();
                statement.clearBindings();
            }

            database.setTransactionSuccessful();
            AppLogger.i(TAG, "Stored " + dailyEnhancedRHR.size() + " RHR values for device: " + deviceId);

        } catch (Exception e) {
            AppLogger.e(TAG, "Error storing RHR values", e);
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
        }
    }

    public synchronized void updateRhrTrendData(int deviceId, LocalDate date,
                                                double rhr7dEwma, double rhr30dEwma, double rhrAcwr) {
        if (database == null) {
            AppLogger.e(TAG, "Database not initialized");
            return;
        }

        int dateInt = convertLocalDateToInt(date);

        String sql = "UPDATE " + AppConstants.Tables.DAILY_RHR +
                " SET " +
                AppConstants.Columns.RHR_7D_EWMA + " = ?, " +
                AppConstants.Columns.RHR_30D_EWMA + " = ?, " +
                AppConstants.Columns.RHR_ACWR + " = ? " +
                "WHERE DEVICE_ID = ? AND LOCAL_DATE = ?";

        SQLiteStatement statement = null;
        try {
            statement = database.compileStatement(sql);
            statement.bindDouble(1, rhr7dEwma);
            statement.bindDouble(2, rhr30dEwma);
            statement.bindDouble(3, rhrAcwr);
            statement.bindLong(4, deviceId);
            statement.bindLong(5, dateInt);

            int rowsAffected = statement.executeUpdateDelete();

        } catch (Exception e) {
            AppLogger.e(TAG, "Error updating RHR trend", e);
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
     * Clear ALL daily RHR values for a specific device
     * @param deviceId Device ID (use -1 for merged data)
     * @return Number of rows deleted
     */
    public int clearAllDataForDevice(int deviceId) {
        int deletedCount = 0;
        try {
            String whereClause = "DEVICE_ID = ?";
            String[] whereArgs = new String[]{String.valueOf(deviceId)};
            deletedCount = database.delete(AppConstants.Tables.DAILY_RHR, whereClause, whereArgs);
            AppLogger.i(TAG, "Deleted " + deletedCount + " RHR records for device=" + deviceId);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error clearing RHR data for device=" + deviceId, e);
        }
        return deletedCount;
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