package org.ojrandom.paiesque.sharing;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import org.ojrandom.paiesque.analysis.CsvReader;
import org.ojrandom.paiesque.analysis.RecordSample;
import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.logging.AppLogger;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class SharedRecordingRepository {
    private static final String TAG = "SharedRecordingRepository";
    private static final String DB_NAME = "shared_recordings.db";
    private static final int DB_VERSION = 2;
    private static SharedRecordingRepository instance;

    private SharedDbHelper dbHelper;
    private final Context context;

    private SharedRecordingRepository(Context context) {
        this.context = context.getApplicationContext();
        dbHelper = new SharedDbHelper(this.context);
    }

    public static synchronized SharedRecordingRepository getInstance(Context context) {
        if (instance == null) {
            instance = new SharedRecordingRepository(context);
        }
        return instance;
    }

    public synchronized long getOrCreateSharedUser(String userUuid, String userName) {
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        try (Cursor c = db.query(AppConstants.SharedTables.TABLE_USERS,
                new String[]{AppConstants.SharedCols.LOCAL_ID},
                AppConstants.SharedCols.USER_UUID + "=?",
                new String[]{userUuid}, null, null, null)) {
            if (c.moveToFirst()) {
                long id = c.getLong(0);
                ContentValues cv = new ContentValues();
                cv.put(AppConstants.SharedCols.USER_NAME, userName);
                db.update(AppConstants.SharedTables.TABLE_USERS, cv,
                        AppConstants.SharedCols.LOCAL_ID + "=?", new String[]{String.valueOf(id)});
                return id;
            }
        }
        ContentValues cv = new ContentValues();
        cv.put(AppConstants.SharedCols.USER_UUID, userUuid);
        cv.put(AppConstants.SharedCols.USER_NAME, userName);
        return db.insert(AppConstants.SharedTables.TABLE_USERS, null, cv);
    }

    public synchronized long getOrCreateSharedDevice(String userUuid, String deviceName) {
        long userId = getOrCreateSharedUser(userUuid);   // no name overwrite
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        try (Cursor c = db.query(AppConstants.SharedTables.TABLE_DEVICES,
                new String[]{AppConstants.SharedCols.LOCAL_ID},
                AppConstants.SharedCols.USER_UUID + "=? AND " + AppConstants.SharedCols.DEVICE_NAME + "=?",
                new String[]{userUuid, deviceName}, null, null, null)) {
            if (c.moveToFirst()) {
                return c.getLong(0);
            }
        }
        ContentValues cv = new ContentValues();
        cv.put(AppConstants.SharedCols.USER_UUID, userUuid);
        cv.put(AppConstants.SharedCols.DEVICE_NAME, deviceName);
        return db.insert(AppConstants.SharedTables.TABLE_DEVICES, null, cv);
    }

    /** Update user status, parsing location if available */
    public synchronized void updateUserStatus(String userUuid, String userName, String statusJson) {
        AppLogger.d(TAG, "updateUserStatus: " + userUuid + " status=" + (statusJson != null ? statusJson.substring(0, Math.min(statusJson.length(), 150)) : "null"));
        getOrCreateSharedUser(userUuid, userName);
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put(AppConstants.SharedCols.LAST_STATUS_JSON, statusJson);
        cv.put(AppConstants.SharedCols.LAST_STATUS_TIME, System.currentTimeMillis());

        try {
            JSONObject obj = new JSONObject(statusJson);
            JSONObject loc = obj.optJSONObject("location");
            if (loc != null) {
                double lat = loc.optDouble("lat", Double.NaN);
                double lon = loc.optDouble("lon", Double.NaN);
                if (!Double.isNaN(lat) && !Double.isNaN(lon)) {
                    cv.put(AppConstants.SharedCols.LAST_LAT, lat);
                    cv.put(AppConstants.SharedCols.LAST_LON, lon);
                    cv.put(AppConstants.SharedCols.LAST_LOCATION_TIME, System.currentTimeMillis());
                    AppLogger.d(TAG, "Location updated for " + userUuid + ": " + lat + "," + lon);
                }
            }
        } catch (Exception e) {
            AppLogger.w(TAG, "Failed to parse location from status json for " + userUuid);
        }

        db.update(AppConstants.SharedTables.TABLE_USERS, cv,
                AppConstants.SharedCols.USER_UUID + "=?", new String[]{userUuid});
    }

    /** Returns the latest location of all shared users (those with location). */
    public synchronized Map<String, SharedLocation> getLatestLocations() {
        Map<String, SharedLocation> map = new HashMap<>();
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        try (Cursor c = db.query(AppConstants.SharedTables.TABLE_USERS,
                new String[]{AppConstants.SharedCols.USER_UUID, AppConstants.SharedCols.USER_NAME,
                        AppConstants.SharedCols.LAST_LAT, AppConstants.SharedCols.LAST_LON,
                        AppConstants.SharedCols.LAST_LOCATION_TIME},
                AppConstants.SharedCols.LAST_LAT + " IS NOT NULL AND " + AppConstants.SharedCols.LAST_LON + " IS NOT NULL",
                null, null, null, null)) {
            while (c.moveToNext()) {
                SharedLocation loc = new SharedLocation();
                loc.userUuid = c.getString(0);
                loc.userName = c.getString(1);
                loc.lat = c.getDouble(2);
                loc.lon = c.getDouble(3);
                loc.timestamp = c.getLong(4);
                map.put(loc.userUuid, loc);
            }
        }
        AppLogger.d(TAG, "getLatestLocations: found " + map.size() + " remote users with location");
        return map;
    }

    /** Return all shared devices (user_name, device_name, local_id) */
    public synchronized List<SharedDeviceEntry> getSharedDevices() {
        List<SharedDeviceEntry> list = new ArrayList<>();
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        String sql = "SELECT u." + AppConstants.SharedCols.USER_UUID + ", u." + AppConstants.SharedCols.USER_NAME +
                ", d." + AppConstants.SharedCols.DEVICE_NAME + ", d." + AppConstants.SharedCols.LOCAL_ID +
                " FROM " + AppConstants.SharedTables.TABLE_DEVICES + " d " +
                "INNER JOIN " + AppConstants.SharedTables.TABLE_USERS + " u " +
                "ON d." + AppConstants.SharedCols.USER_UUID + " = u." + AppConstants.SharedCols.USER_UUID;
        try (Cursor c = db.rawQuery(sql, null)) {
            while (c.moveToNext()) {
                SharedDeviceEntry entry = new SharedDeviceEntry();
                entry.userUuid = c.getString(0);
                entry.userName = c.getString(1);
                entry.deviceName = c.getString(2);
                entry.localId = c.getLong(3);
                list.add(entry);
            }
        }
        return list;
    }

    /** Get distinct dates for a given userUuid + deviceName (from shared_samples) */
    public synchronized List<String> getDistinctDates(String userUuid, String deviceName) {
        List<String> dates = new ArrayList<>();
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        String sql = "SELECT DISTINCT date(" + AppConstants.SharedCols.TIMESTAMP + "/1000, 'unixepoch') as d " +
                "FROM " + AppConstants.SharedTables.TABLE_SAMPLES +
                " WHERE " + AppConstants.SharedCols.USER_UUID + " = ? AND " + AppConstants.SharedCols.DEVICE_NAME + " = ? " +
                "ORDER BY d";
        try (Cursor c = db.rawQuery(sql, new String[]{userUuid, deviceName})) {
            while (c.moveToNext()) {
                dates.add(c.getString(0));
            }
        }
        return dates;
    }

    /** Import CSV data for a user/device, overwriting existing samples for those timestamps. */
    public synchronized void importCsv(String userUuid, String userName, String deviceName, String csvContent) {
        AppLogger.d(TAG, "importCsv: " + userUuid + "/" + deviceName + " length=" + csvContent.length());

        // Preprocess: if the entire content is a single line (missing newlines),
        // split it into rows of 10 columns. This makes the parser robust against
        // malformed files that lack proper line separators.
        if (!csvContent.contains("\n") && !csvContent.contains("\r")) {
            String[] fields = csvContent.split(",", -1);
            if (fields.length >= 10 && fields.length % 10 == 0) {
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < fields.length; i++) {
                    sb.append(fields[i]);
                    if ((i + 1) % 10 == 0) {
                        sb.append("\n");
                    } else {
                        sb.append(",");
                    }
                }
                csvContent = sb.toString();
                AppLogger.d(TAG, "importCsv: repaired missing newlines, new length=" + csvContent.length());
            } else {
                AppLogger.w(TAG, "importCsv: single-line CSV with unexpected field count, skipping repair");
            }
        }

        AppLogger.d(TAG, "importCsv: first 300 chars: " + csvContent.substring(0, Math.min(csvContent.length(), 300)));

        long userId = getOrCreateSharedUser(userUuid, userName);
        long deviceId = getOrCreateSharedDevice(userUuid, deviceName);

        InputStream is = new ByteArrayInputStream(csvContent.getBytes(StandardCharsets.UTF_8));
        CsvReader reader = new CsvReader();
        try {
            CsvReader.ParsedResult result = reader.parseWithUuid(is);
            if (result.samples == null || result.samples.isEmpty()) {
                AppLogger.d(TAG, "importCsv: no samples parsed");
                return;
            }
            AppLogger.d(TAG, "importCsv: parsed " + result.samples.size() + " samples");

            SQLiteDatabase db = dbHelper.getWritableDatabase();
            db.beginTransaction();
            try {
                ContentValues cv = new ContentValues();
                for (RecordSample s : result.samples) {
                    cv.clear();
                    cv.put(AppConstants.SharedCols.USER_UUID, userUuid);
                    cv.put(AppConstants.SharedCols.DEVICE_NAME, deviceName);
                    cv.put(AppConstants.SharedCols.TIMESTAMP, s.timestampUtcMillis);
                    cv.put(AppConstants.SharedCols.HEART_RATE, s.heartRate);
                    cv.put(AppConstants.SharedCols.RMSSD, s.rmssd);
                    cv.put(AppConstants.SharedCols.LATITUDE, s.latitude);
                    cv.put(AppConstants.SharedCols.LONGITUDE, s.longitude);
                    cv.put(AppConstants.SharedCols.ALTITUDE, Double.isNaN(s.altitude) ? 0.0 : s.altitude);
                    cv.put(AppConstants.SharedCols.SPEED_KMH, s.speedKmh);
                    cv.put(AppConstants.SharedCols.DISTANCE_KM, s.distanceKm);
                    db.insertWithOnConflict(AppConstants.SharedTables.TABLE_SAMPLES, null, cv,
                            SQLiteDatabase.CONFLICT_REPLACE);
                }
                db.setTransactionSuccessful();
                AppLogger.d(TAG, String.format("Imported %d samples for %s/%s", result.samples.size(), userUuid, deviceName));
            } finally {
                db.endTransaction();
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error importing CSV for " + userUuid + "/" + deviceName, e);
        }
    }

    /** Get samples for a given userUuid + deviceName between timestamps. */
    public synchronized List<RecordSample> getSamples(String userUuid, String deviceName, long startMs, long endMs) {
        List<RecordSample> result = new ArrayList<>();
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        try (Cursor c = db.query(AppConstants.SharedTables.TABLE_SAMPLES, null,
                AppConstants.SharedCols.USER_UUID + "=? AND " + AppConstants.SharedCols.DEVICE_NAME + "=? AND " +
                        AppConstants.SharedCols.TIMESTAMP + " BETWEEN ? AND ?",
                new String[]{userUuid, deviceName, String.valueOf(startMs), String.valueOf(endMs)},
                null, null, AppConstants.SharedCols.TIMESTAMP + " ASC")) {
            while (c.moveToNext()) {
                long ts = c.getLong(c.getColumnIndexOrThrow(AppConstants.SharedCols.TIMESTAMP));
                double lat = c.getDouble(c.getColumnIndexOrThrow(AppConstants.SharedCols.LATITUDE));
                double lon = c.getDouble(c.getColumnIndexOrThrow(AppConstants.SharedCols.LONGITUDE));
                double alt = c.getDouble(c.getColumnIndexOrThrow(AppConstants.SharedCols.ALTITUDE));
                float speed = (float) c.getDouble(c.getColumnIndexOrThrow(AppConstants.SharedCols.SPEED_KMH));
                int hr = c.getInt(c.getColumnIndexOrThrow(AppConstants.SharedCols.HEART_RATE));
                int hrv = c.getInt(c.getColumnIndexOrThrow(AppConstants.SharedCols.RMSSD));
                float dist = (float) c.getDouble(c.getColumnIndexOrThrow(AppConstants.SharedCols.DISTANCE_KM));
                RecordSample sample = new RecordSample(ts, lat, lon, alt, speed, hr, hrv, 0, deviceName, 0L, 0L, 0L);
                sample.distanceKm = dist;
                result.add(sample);
            }
        }
        return result;
    }

    public static class SharedDeviceEntry {
        public String userUuid;
        public String userName;
        public String deviceName;
        public long localId;   // negative when used in spinner
    }

    public static class SharedLocation {
        public String userUuid;
        public String userName;
        public double lat;
        public double lon;
        public long timestamp;
    }

    public synchronized void deleteAll() {
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        db.delete(AppConstants.SharedTables.TABLE_SAMPLES, null, null);
        db.delete(AppConstants.SharedTables.TABLE_DEVICES, null, null);
        db.delete(AppConstants.SharedTables.TABLE_USERS, null, null);
        AppLogger.d(TAG, "All shared data deleted");
    }

    private static class SharedDbHelper extends SQLiteOpenHelper {
        SharedDbHelper(Context context) { super(context, DB_NAME, null, DB_VERSION); }

        @Override
        public void onCreate(SQLiteDatabase db) {
            db.execSQL("CREATE TABLE " + AppConstants.SharedTables.TABLE_USERS + " (" +
                    AppConstants.SharedCols.LOCAL_ID + " INTEGER PRIMARY KEY AUTOINCREMENT," +
                    AppConstants.SharedCols.USER_UUID + " TEXT UNIQUE NOT NULL," +
                    AppConstants.SharedCols.USER_NAME + " TEXT," +
                    AppConstants.SharedCols.LAST_STATUS_JSON + " TEXT," +
                    AppConstants.SharedCols.LAST_STATUS_TIME + " INTEGER," +
                    AppConstants.SharedCols.LAST_LAT + " REAL," +
                    AppConstants.SharedCols.LAST_LON + " REAL," +
                    AppConstants.SharedCols.LAST_LOCATION_TIME + " INTEGER)");

            db.execSQL("CREATE TABLE " + AppConstants.SharedTables.TABLE_DEVICES + " (" +
                    AppConstants.SharedCols.LOCAL_ID + " INTEGER PRIMARY KEY AUTOINCREMENT," +
                    AppConstants.SharedCols.USER_UUID + " TEXT NOT NULL," +
                    AppConstants.SharedCols.DEVICE_NAME + " TEXT NOT NULL," +
                    "UNIQUE(" + AppConstants.SharedCols.USER_UUID + ", " + AppConstants.SharedCols.DEVICE_NAME + "))");

            db.execSQL("CREATE TABLE " + AppConstants.SharedTables.TABLE_SAMPLES + " (" +
                    AppConstants.SharedCols.ID + " INTEGER PRIMARY KEY AUTOINCREMENT," +
                    AppConstants.SharedCols.USER_UUID + " TEXT NOT NULL," +
                    AppConstants.SharedCols.DEVICE_NAME + " TEXT NOT NULL," +
                    AppConstants.SharedCols.TIMESTAMP + " INTEGER NOT NULL," +
                    AppConstants.SharedCols.HEART_RATE + " INTEGER," +
                    AppConstants.SharedCols.RMSSD + " INTEGER," +
                    AppConstants.SharedCols.LATITUDE + " REAL," +
                    AppConstants.SharedCols.LONGITUDE + " REAL," +
                    AppConstants.SharedCols.ALTITUDE + " REAL," +
                    AppConstants.SharedCols.SPEED_KMH + " REAL," +
                    AppConstants.SharedCols.DISTANCE_KM + " REAL," +
                    "UNIQUE(" + AppConstants.SharedCols.DEVICE_NAME + ", " + AppConstants.SharedCols.TIMESTAMP + "))");

            db.execSQL("CREATE INDEX idx_shared_samples_user_device_time ON " +
                    AppConstants.SharedTables.TABLE_SAMPLES + "(" +
                    AppConstants.SharedCols.USER_UUID + ", " + AppConstants.SharedCols.DEVICE_NAME + ", " + AppConstants.SharedCols.TIMESTAMP + ")");
        }

        @Override
        public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
            if (oldVersion < 2) {
                db.execSQL("ALTER TABLE " + AppConstants.SharedTables.TABLE_USERS + " ADD COLUMN " + AppConstants.SharedCols.LAST_LAT + " REAL");
                db.execSQL("ALTER TABLE " + AppConstants.SharedTables.TABLE_USERS + " ADD COLUMN " + AppConstants.SharedCols.LAST_LON + " REAL");
                db.execSQL("ALTER TABLE " + AppConstants.SharedTables.TABLE_USERS + " ADD COLUMN " + AppConstants.SharedCols.LAST_LOCATION_TIME + " INTEGER");
            }
        }
    }

    /**
     * Retrieves or creates a shared user without modifying the user_name.
     * Use this when you only need the local ID and already have the name stored elsewhere.
     */
    public synchronized long getOrCreateSharedUser(String userUuid) {
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        try (Cursor c = db.query(AppConstants.SharedTables.TABLE_USERS,
                new String[]{AppConstants.SharedCols.LOCAL_ID},
                AppConstants.SharedCols.USER_UUID + "=?",
                new String[]{userUuid}, null, null, null)) {
            if (c.moveToFirst()) {
                return c.getLong(0);
            }
        }
        ContentValues cv = new ContentValues();
        cv.put(AppConstants.SharedCols.USER_UUID, userUuid);
        return db.insert(AppConstants.SharedTables.TABLE_USERS, null, cv);
    }

    /**
     * Closes and deletes the shared recordings database file.
     * The next call to getInstance() will recreate it.
     */
    public synchronized void deleteDatabase() {
        if (dbHelper != null) {
            dbHelper.close();
            File dbFile = context.getDatabasePath(DB_NAME);
            if (dbFile.exists()) {
                SQLiteDatabase.deleteDatabase(dbFile);
            }
            dbHelper = null;
        }
        AppLogger.d(TAG, "Shared recordings database deleted");
    }

    /**
     * Resets the singleton instance. Called when the database is deleted.
     */
    public static synchronized void resetInstance() {
        instance = null;
    }
}