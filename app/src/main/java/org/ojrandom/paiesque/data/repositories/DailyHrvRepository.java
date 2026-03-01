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
     *
     * @param deviceId Device ID (use -1 for merged data that was pre-calculated and stored with device_id = -1)
     * @return TreeMap of LocalDate to HRV average
     */
    public synchronized TreeMap<LocalDate, Double> loadHistoricalHRV(int deviceId) {
        TreeMap<LocalDate, Double> historicalHRV = new TreeMap<>();

        String sql = "SELECT LOCAL_DATE, HRV_AVG FROM " +
                AppConstants.PaiesqueTables.DAILY_HRV_VALUES +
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
            // UPDATED SQL - Added EWMA and ACWR columns
            String insertSql = "INSERT OR REPLACE INTO " + AppConstants.PaiesqueTables.DAILY_HRV_VALUES + " (" +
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

                // For now, set EWMA and ACWR to NULL - they will be updated by HrvService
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

        String sql = "UPDATE " + AppConstants.PaiesqueTables.DAILY_HRV_VALUES +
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
     * Get last processed date for HRV calculations
     *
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
     *
     * @param deviceId  Device ID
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