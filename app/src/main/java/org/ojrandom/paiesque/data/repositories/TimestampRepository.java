package org.ojrandom.paiesque.data.repositories;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.managers.PaiesqueDBManager;
import org.ojrandom.paiesque.logging.AppLogger;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

public class TimestampRepository {
    private static final String TAG = "TimestampRepository";
    private final SQLiteDatabase database;
    private final PaiesqueDBManager dbManager;
    private TrimpRepository trimpRepository;
    private RhrRepository rhrRepository;
    private DailyHrvRepository dailyHrvRepository;

    public TimestampRepository(SQLiteDatabase database, PaiesqueDBManager dbManager) {
        this.database = database;
        this.dbManager = dbManager;
    }

    private TrimpRepository getTrimpRepository() {
        if (trimpRepository == null) {
            trimpRepository = dbManager.getTrimpRepository();
        }
        return trimpRepository;
    }

    private RhrRepository getRhrRepository() {
        if (rhrRepository == null) {
            rhrRepository = dbManager.getRhrRepository();
        }
        return rhrRepository;
    }

    private DailyHrvRepository getDailyHrvRepository() {
        if (dailyHrvRepository == null) {
            dailyHrvRepository = dbManager.getDailyHrvRepository();
        }
        return dailyHrvRepository;
    }

    private void clearCalculatedDataForType(int deviceId, String calculationType) {
        int deletedCount = 0;

        switch (calculationType) {
            case AppConstants.TimestampTable.Types.TRIMP:
                TrimpRepository trimpRepo = getTrimpRepository();
                if (trimpRepo != null) {
                    deletedCount = trimpRepo.clearAllDataForDevice(deviceId);
                    AppLogger.d(TAG, "Cleared " + deletedCount + " TRIMP records for device=" + deviceId);
                }
                break;

            case AppConstants.TimestampTable.Types.RHR:
                RhrRepository rhrRepo = getRhrRepository();
                if (rhrRepo != null) {
                    deletedCount = rhrRepo.clearAllDataForDevice(deviceId);
                    AppLogger.d(TAG, "Cleared " + deletedCount + " RHR records for device=" + deviceId);
                }
                break;

            case AppConstants.TimestampTable.Types.HRV:
                DailyHrvRepository hrvRepo = getDailyHrvRepository();
                if (hrvRepo != null) {
                    deletedCount = hrvRepo.clearAllDataForDevice(deviceId);
                    AppLogger.d(TAG, "Cleared " + deletedCount + " HRV records for device=" + deviceId);
                }
                break;
        }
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
            AppLogger.d(TAG, "Updated timestamp for device=" + deviceId + ", type=" + calculationType + " to " + timestamp + " (" + formatEpochSeconds(timestamp) + ")");
        } catch (Exception e) {
            AppLogger.e(TAG, "Error updating timestamp", e);
        } finally {
            if (statement != null) statement.close();
        }
    }

    public void resetTimestamp(int deviceId, String calculationType) {
        database.beginTransaction();
        try {
            clearCalculatedDataForType(deviceId, calculationType);

            String sql = "INSERT OR REPLACE INTO " + AppConstants.Tables.CALCULATION_TRACKER + " (" +
                    "device_id, calculation_type, last_processed_timestamp" +
                    ") VALUES (?, ?, ?)";

            SQLiteStatement statement = null;
            try {
                statement = database.compileStatement(sql);
                statement.bindLong(1, deviceId);
                statement.bindString(2, calculationType);
                statement.bindLong(3, 0);
                statement.execute();

                AppLogger.d(TAG, "Reset timestamp for device=" + deviceId + ", type=" + calculationType + " to 0");
            } finally {
                if (statement != null) statement.close();
            }

            database.setTransactionSuccessful();

        } catch (Exception e) {
            AppLogger.e(TAG, "Error resetting timestamp and clearing data for device=" + deviceId, e);
        } finally {
            if (database.inTransaction()) {
                database.endTransaction();
            }
        }
    }

    public void resetAllForDevice(int deviceId) {
        database.beginTransaction();
        try {
            TrimpRepository trimpRepo = getTrimpRepository();
            if (trimpRepo != null) {
                trimpRepo.clearAllDataForDevice(deviceId);
            }

            RhrRepository rhrRepo = getRhrRepository();
            if (rhrRepo != null) {
                rhrRepo.clearAllDataForDevice(deviceId);
            }

            DailyHrvRepository hrvRepo = getDailyHrvRepository();
            if (hrvRepo != null) {
                hrvRepo.clearAllDataForDevice(deviceId);
            }

            String sql = "UPDATE " + AppConstants.Tables.CALCULATION_TRACKER +
                    " SET last_processed_timestamp = 0 WHERE device_id = ?";
            database.execSQL(sql, new Object[]{deviceId});

            database.setTransactionSuccessful();
            AppLogger.d(TAG, "Reset all timestamps and cleared data for device=" + deviceId);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error resetting all for device=" + deviceId, e);
        } finally {
            if (database.inTransaction()) {
                database.endTransaction();
            }
        }
    }

    public void resetAllByType(String calculationType) {
        database.beginTransaction();
        try {
            List<Integer> deviceIds = new ArrayList<>();
            String querySql = "SELECT DISTINCT device_id FROM " + AppConstants.Tables.CALCULATION_TRACKER +
                    " WHERE calculation_type = ?";
            try (Cursor cursor = database.rawQuery(querySql, new String[]{calculationType})) {
                while (cursor.moveToNext()) {
                    deviceIds.add(cursor.getInt(0));
                }
            }

            for (int deviceId : deviceIds) {
                clearCalculatedDataForType(deviceId, calculationType);
            }

            String sql = "UPDATE " + AppConstants.Tables.CALCULATION_TRACKER +
                    " SET last_processed_timestamp = 0 WHERE calculation_type = ?";
            database.execSQL(sql, new Object[]{calculationType});

            database.setTransactionSuccessful();
            AppLogger.d(TAG, "Reset all timestamps and cleared data for type=" + calculationType);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error resetting all by type", e);
        } finally {
            if (database.inTransaction()) {
                database.endTransaction();
            }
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

    public int getStartLocalDateForNewData(int deviceId, long lastProcessedTimestamp, String rawTable) {
        if (lastProcessedTimestamp == 0) {
            AppLogger.d(TAG, "getStartLocalDateForNewData: lastProcessedTimestamp=0, starting from beginning");
            return 0;
        }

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

    private static String formatEpochSeconds(long seconds) {
        return Instant.ofEpochSecond(seconds).atZone(ZoneId.systemDefault())
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
    }
}