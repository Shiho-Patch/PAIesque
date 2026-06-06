package org.ojrandom.paiesque.recording;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.os.Handler;
import android.os.Looper;

import org.ojrandom.paiesque.analysis.RecordSample;
import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.logging.AppLogger;

import java.io.File;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public class RecordingRepository {

    private static final String TAG = "RecordingRepository";
    private static final String PERMANENT_DB_NAME = "recordings.db";
    private static final String CACHE_DB_NAME = "recording_cache.db";
    private static final int DATABASE_VERSION = 9;

    private final Context context;
    private RecordingDbHelper permanentDbHelper;
    private CacheDbHelper cacheDbHelper;
    private File cacheDbFile;

    private ExecutorService writeExecutor = Executors.newSingleThreadExecutor();
    private final List<RecordSample> batchBuffer = new ArrayList<>();
    private static final int BATCH_SIZE = 50;
    private static final long BATCH_TIMEOUT_MS = 5000;
    private Handler batchHandler;
    private Runnable batchFlushRunnable;

    private String currentSessionId = null;
    private long currentUserId = -1;
    private long currentDeviceId = -1;
    private long currentGroupId = 0;

    private String currentUserUuid = null;
    private long cachedUserId = -1;

    public RecordingRepository(Context context) {
        this.context = context.getApplicationContext();
        openPermanentDb();
    }

    private synchronized void openPermanentDb() {
        if (permanentDbHelper == null) {
            permanentDbHelper = new RecordingDbHelper(context, PERMANENT_DB_NAME);
            AppLogger.d(TAG, "Permanent database opened");
        }
    }

    public SQLiteDatabase getPermanentDb() {
        openPermanentDb();
        return permanentDbHelper.getWritableDatabase();
    }

    public long getOrCreateUserId(String userUuid) {
        if (userUuid == null || userUuid.isEmpty()) return -1;
        if (userUuid.equals(currentUserUuid) && cachedUserId != -1) return cachedUserId;

        SQLiteDatabase db = getPermanentDb();
        try (Cursor cursor = db.query(AppConstants.UsersTable.TABLE_NAME,
                new String[]{AppConstants.UsersTable.USER_ID},
                AppConstants.UsersTable.USER_UUID + " = ?",
                new String[]{userUuid}, null, null, null)) {
            if (cursor.moveToFirst()) {
                long id = cursor.getLong(0);
                currentUserUuid = userUuid;
                cachedUserId = id;
                return id;
            }
        }
        ContentValues cv = new ContentValues();
        cv.put(AppConstants.UsersTable.USER_UUID, userUuid);
        long id = db.insert(AppConstants.UsersTable.TABLE_NAME, null, cv);
        currentUserUuid = userUuid;
        cachedUserId = id;
        AppLogger.d(TAG, "Created new user: " + userUuid + " id=" + id);
        return id;
    }

    public long getOrCreateDeviceId(long userId, String advertisingName, String bleAddress,
                                    String manufacturer, String model, String serialNumber, byte[] systemId) {
        if (advertisingName == null || advertisingName.isEmpty()) return -1;

        AppLogger.d(TAG, String.format("getOrCreateDeviceId: userId=%d, name=%s, address=%s, mfr=%s, model=%s",
                userId, advertisingName, bleAddress, manufacturer, model));

        SQLiteDatabase db = getPermanentDb();
        String sql = "SELECT device_id FROM devices WHERE user_id = ? AND advertising_name = ?";
        try (Cursor cursor = db.rawQuery(sql, new String[]{String.valueOf(userId), advertisingName})) {
            if (cursor.moveToNext()) {
                long id = cursor.getLong(0);
                ContentValues update = new ContentValues();
                update.put("last_ble_address", bleAddress);
                update.put("last_seen", System.currentTimeMillis() / 1000);
                if (manufacturer != null) update.put("manufacturer", manufacturer);
                if (model != null) update.put("model", model);
                if (serialNumber != null) update.put("serial_number", serialNumber);
                if (systemId != null) update.put("system_id", systemId);
                db.update("devices", update, "device_id = ?", new String[]{String.valueOf(id)});
                AppLogger.d(TAG, "Updated device " + advertisingName + " (id=" + id + ") with manufacturer=" + manufacturer + ", model=" + model);
                return id;
            }
        }

        ContentValues cv = new ContentValues();
        cv.put("user_id", userId);
        cv.put("advertising_name", advertisingName);
        cv.put("last_ble_address", bleAddress);
        cv.put("last_seen", System.currentTimeMillis() / 1000);
        if (manufacturer != null) cv.put("manufacturer", manufacturer);
        if (model != null) cv.put("model", model);
        if (serialNumber != null) cv.put("serial_number", serialNumber);
        if (systemId != null) cv.put("system_id", systemId);

        long id = db.insert("devices", null, cv);
        AppLogger.i(TAG, "Created new device id=" + id + " with manufacturer=" + manufacturer + ", model=" + model);
        return id;
    }

    public List<DeviceInfo> getDevicesForUser(long userId) {
        List<DeviceInfo> devices = new ArrayList<>();
        SQLiteDatabase db = getPermanentDb();
        String sql = "SELECT device_id, advertising_name, manufacturer, model, last_ble_address FROM devices WHERE user_id = ? ORDER BY advertising_name";
        try (Cursor cursor = db.rawQuery(sql, new String[]{String.valueOf(userId)})) {
            while (cursor.moveToNext()) {
                DeviceInfo info = new DeviceInfo();
                info.deviceId = cursor.getLong(0);
                info.advertisingName = cursor.getString(1);
                info.manufacturer = cursor.getString(2);
                info.model = cursor.getString(3);
                info.lastBleAddress = cursor.getString(4);
                devices.add(info);
            }
        }
        return devices;
    }

    public static class DeviceInfo {
        public long deviceId;
        public String advertisingName;
        public String manufacturer;
        public String model;
        public String lastBleAddress;
    }

    public void startRecording(long userId, long deviceId, long groupId) {
        if (cacheDbHelper != null) discardRecording();
        this.currentUserId = userId;
        this.currentDeviceId = deviceId;
        this.currentGroupId = groupId;
        this.currentSessionId = UUID.randomUUID().toString();

        ensureWriteExecutor();

        cacheDbFile = new File(context.getCacheDir(), CACHE_DB_NAME);
        if (cacheDbFile.exists()) cacheDbFile.delete();
        cacheDbHelper = new CacheDbHelper(context, cacheDbFile.getAbsolutePath());

        cacheDbHelper.getWritableDatabase().execSQL(
                "CREATE TABLE IF NOT EXISTS cache_samples (" +
                        AppConstants.RecordingColumns.ID + " INTEGER PRIMARY KEY AUTOINCREMENT," +
                        AppConstants.RecordingColumns.SESSION_ID + " TEXT," +
                        AppConstants.RecordingColumns.TIMESTAMP + " INTEGER," +
                        AppConstants.RecordingColumns.HEART_RATE + " INTEGER," +
                        AppConstants.RecordingColumns.RMSSD + " INTEGER," +
                        AppConstants.RecordingColumns.RR_INTERVAL + " INTEGER," +
                        AppConstants.RecordingColumns.LATITUDE + " REAL," +
                        AppConstants.RecordingColumns.LONGITUDE + " REAL," +
                        AppConstants.RecordingColumns.ALTITUDE + " REAL," +
                        AppConstants.RecordingColumns.SPEED_KMH + " REAL," +
                        AppConstants.RecordingColumns.DISTANCE_KM + " REAL," +
                        AppConstants.RecordingColumns.ALTITUDE_SOURCE + " INTEGER," +
                        AppConstants.RecordingColumns.USER_ID + " INTEGER," +
                        AppConstants.RecordingColumns.DEVICE_ID + " INTEGER," +
                        AppConstants.RecordingColumns.GROUP_ID + " INTEGER" +
                        ")"
        );

        batchHandler = new Handler(Looper.getMainLooper());
        batchFlushRunnable = () -> flushBatch();
        batchHandler.postDelayed(batchFlushRunnable, BATCH_TIMEOUT_MS);
        AppLogger.i(TAG, "Recording started with session " + currentSessionId);
    }

    public void addSample(RecordSample sample) {
        if (cacheDbHelper == null) return;
        if (writeExecutor == null || writeExecutor.isTerminated()) return;
        writeExecutor.execute(() -> {
            synchronized (batchBuffer) {
                batchBuffer.add(sample);
                if (batchBuffer.size() >= BATCH_SIZE) flushBatchInternal();
            }
        });
    }

    private void flushBatch() {
        if (writeExecutor == null || writeExecutor.isTerminated()) return;
        writeExecutor.execute(this::flushBatchInternal);
        if (batchHandler != null) {
            batchHandler.removeCallbacks(batchFlushRunnable);
            batchHandler.postDelayed(batchFlushRunnable, BATCH_TIMEOUT_MS);
        }
    }
    private void flushBatchInternal() {
        if (cacheDbHelper == null) return;
        List<RecordSample> toInsert;
        synchronized (batchBuffer) {
            if (batchBuffer.isEmpty()) return;
            toInsert = new ArrayList<>(batchBuffer);
            batchBuffer.clear();
        }

        SQLiteDatabase db = cacheDbHelper.getWritableDatabase();
        db.beginTransaction();
        try {
            ContentValues cv = new ContentValues();
            for (RecordSample s : toInsert) {
                cv.clear();
                cv.put(AppConstants.RecordingColumns.SESSION_ID, currentSessionId);
                cv.put(AppConstants.RecordingColumns.TIMESTAMP, s.timestampUtcMillis);
                cv.put(AppConstants.RecordingColumns.HEART_RATE, s.heartRate);
                cv.put(AppConstants.RecordingColumns.RMSSD, s.rmssd);
                cv.put(AppConstants.RecordingColumns.RR_INTERVAL, s.rrInterval);
                cv.put(AppConstants.RecordingColumns.LATITUDE, s.latitude);
                cv.put(AppConstants.RecordingColumns.LONGITUDE, s.longitude);
                cv.put(AppConstants.RecordingColumns.ALTITUDE, Double.isNaN(s.altitude) ? 0.0 : s.altitude);
                cv.put(AppConstants.RecordingColumns.SPEED_KMH, s.speedKmh);
                cv.put(AppConstants.RecordingColumns.DISTANCE_KM, s.distanceKm);
                cv.put(AppConstants.RecordingColumns.ALTITUDE_SOURCE, s.altitudeSource);
                cv.put(AppConstants.RecordingColumns.USER_ID, s.userId);
                cv.put(AppConstants.RecordingColumns.DEVICE_ID, s.deviceId);
                cv.put(AppConstants.RecordingColumns.GROUP_ID, s.groupId);
                db.insert("cache_samples", null, cv);
            }
            db.setTransactionSuccessful();
        } catch (Exception e) {
            AppLogger.e(TAG, "Error flushing batch", e);
        } finally {
            db.endTransaction();
        }
    }

    /**
     * Save recording and run onComplete on main thread after completion.
     */
    public void saveRecording(Runnable onComplete) {
        if (cacheDbHelper == null) {
            if (onComplete != null) {
                new Handler(Looper.getMainLooper()).post(onComplete);
            }
            return;
        }
        writeExecutor.execute(() -> {
            flushBatchInternal();
            SQLiteDatabase cacheDb = cacheDbHelper.getReadableDatabase();
            SQLiteDatabase permDb = getPermanentDb();

            int cacheCount = 0;
            try (Cursor c = cacheDb.query("cache_samples", new String[]{"COUNT(*)"},
                    AppConstants.RecordingColumns.SESSION_ID + " = ?",
                    new String[]{currentSessionId}, null, null, null)) {
                if (c.moveToFirst()) cacheCount = c.getInt(0);
            }
            if (cacheCount == 0) {
                discardRecordingInternal();
                if (onComplete != null) {
                    new Handler(Looper.getMainLooper()).post(onComplete);
                }
                return;
            }

            permDb.beginTransaction();
            try (Cursor cursor = cacheDb.query("cache_samples", null,
                    AppConstants.RecordingColumns.SESSION_ID + " = ?",
                    new String[]{currentSessionId}, null, null,
                    AppConstants.RecordingColumns.TIMESTAMP + " ASC")) {
                if (cursor != null) {
                    ContentValues cv = new ContentValues();
                    while (cursor.moveToNext()) {
                        cv.clear();
                        cv.put(AppConstants.RecordingColumns.USER_ID, cursor.getLong(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.USER_ID)));
                        cv.put(AppConstants.RecordingColumns.DEVICE_ID, cursor.getLong(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.DEVICE_ID)));
                        cv.put(AppConstants.RecordingColumns.GROUP_ID, cursor.getLong(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.GROUP_ID)));
                        cv.put(AppConstants.RecordingColumns.TIMESTAMP, cursor.getLong(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.TIMESTAMP)));
                        cv.put(AppConstants.RecordingColumns.HEART_RATE, cursor.getInt(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.HEART_RATE)));
                        cv.put(AppConstants.RecordingColumns.RMSSD, cursor.getInt(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.RMSSD)));
                        cv.put(AppConstants.RecordingColumns.RR_INTERVAL, cursor.getInt(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.RR_INTERVAL)));
                        cv.put(AppConstants.RecordingColumns.LATITUDE, cursor.getDouble(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.LATITUDE)));
                        cv.put(AppConstants.RecordingColumns.LONGITUDE, cursor.getDouble(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.LONGITUDE)));
                        cv.put(AppConstants.RecordingColumns.ALTITUDE, cursor.getDouble(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.ALTITUDE)));
                        cv.put(AppConstants.RecordingColumns.SPEED_KMH, cursor.getDouble(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.SPEED_KMH)));
                        cv.put(AppConstants.RecordingColumns.DISTANCE_KM, cursor.getDouble(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.DISTANCE_KM)));
                        cv.put(AppConstants.RecordingColumns.ALTITUDE_SOURCE, cursor.getInt(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.ALTITUDE_SOURCE)));
                        permDb.insert("recording_samples", null, cv);
                    }
                }
                permDb.setTransactionSuccessful();
            } catch (Exception e) {
                AppLogger.e(TAG, "Error saving recording", e);
            } finally {
                permDb.endTransaction();
            }
            discardRecordingInternal();

            if (onComplete != null) {
                new Handler(Looper.getMainLooper()).post(onComplete);
            }
        });
    }

    public void discardRecording() {
        writeExecutor.execute(this::discardRecordingInternal);
    }

    private void discardRecordingInternal() {
        if (cacheDbHelper != null) {
            try {
                cacheDbHelper.close();
            } catch (Exception e) {
                AppLogger.e(TAG, "Error closing cacheDbHelper", e);
            }
            cacheDbHelper = null;
        }
        File cacheFile = new File(context.getCacheDir(), CACHE_DB_NAME);
        if (cacheFile.exists()) {
            SQLiteDatabase.deleteDatabase(cacheFile);
        }
        synchronized (batchBuffer) {
            batchBuffer.clear();
        }
        if (batchHandler != null) {
            batchHandler.removeCallbacks(batchFlushRunnable);
        }
        currentSessionId = null;
        currentUserId = -1;
        currentDeviceId = -1;
        currentGroupId = 0;
        cacheDbFile = null;
    }

    public boolean hasUnfinishedRecording() {
        File f = new File(context.getCacheDir(), CACHE_DB_NAME);
        if (!f.exists()) return false;
        CacheDbHelper checkHelper = null;
        SQLiteDatabase db = null;
        boolean hasData = false;
        try {
            checkHelper = new CacheDbHelper(context, f.getAbsolutePath());
            db = checkHelper.getReadableDatabase();
            try (Cursor c = db.query("cache_samples", new String[]{"COUNT(*)"}, null, null, null, null, null)) {
                if (c.moveToFirst() && c.getInt(0) > 0) {
                    hasData = true;
                } else {
                    db.close();
                    checkHelper.close();
                    SQLiteDatabase.deleteDatabase(f);
                }
            }
        } catch (Exception e) {
            SQLiteDatabase.deleteDatabase(f);
        } finally {
            if (db != null && db.isOpen()) db.close();
            if (checkHelper != null) checkHelper.close();
        }
        return hasData;
    }

    public List<RecordSample> getSamples(long userId, long deviceId, long startTimeMs, long endTimeMs) {
        List<RecordSample> result = new ArrayList<>();
        SQLiteDatabase db = getPermanentDb();
        try (Cursor cursor = db.query("recording_samples", null,
                AppConstants.RecordingColumns.USER_ID + " = ? AND " +
                        AppConstants.RecordingColumns.DEVICE_ID + " = ? AND " +
                        AppConstants.RecordingColumns.TIMESTAMP + " BETWEEN ? AND ?",
                new String[]{String.valueOf(userId), String.valueOf(deviceId),
                        String.valueOf(startTimeMs), String.valueOf(endTimeMs)},
                null, null, AppConstants.RecordingColumns.TIMESTAMP + " ASC")) {
            if (cursor != null) {
                int colTs = cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.TIMESTAMP);
                int colLat = cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.LATITUDE);
                int colLon = cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.LONGITUDE);
                int colAlt = cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.ALTITUDE);
                int colSpd = cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.SPEED_KMH);
                int colHr = cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.HEART_RATE);
                int colHrv = cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.RMSSD);
                int colRr = cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.RR_INTERVAL);
                int colDevId = cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.DEVICE_ID);
                int colUserId = cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.USER_ID);
                int colGroupId = cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.GROUP_ID);
                int colDist = cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.DISTANCE_KM);
                int colAltSrc = cursor.getColumnIndex(AppConstants.RecordingColumns.ALTITUDE_SOURCE);

                while (cursor.moveToNext()) {
                    long ts = cursor.getLong(colTs);
                    double lat = cursor.getDouble(colLat);
                    double lon = cursor.getDouble(colLon);
                    double alt = cursor.getDouble(colAlt);
                    float speed = (float) cursor.getDouble(colSpd);
                    int hr = cursor.getInt(colHr);
                    int hrv = cursor.getInt(colHrv);
                    int rr = cursor.getInt(colRr);
                    long devId = cursor.getLong(colDevId);
                    long usrId = cursor.getLong(colUserId);
                    long grpId = cursor.getLong(colGroupId);
                    float dist = (float) cursor.getDouble(colDist);
                    String deviceName = getDeviceName(devId);
                    RecordSample sample = new RecordSample(ts, lat, lon, alt, speed, hr, hrv, rr, deviceName, usrId, devId, grpId);
                    sample.distanceKm = dist;
                    if (colAltSrc != -1) {
                        sample.altitudeSource = cursor.getInt(colAltSrc);
                    }
                    result.add(sample);
                }
            }
        }
        return result;
    }

    public List<RecordSample> getLiveSamples(long sinceTimestampMs) {
        if (cacheDbHelper == null) return new ArrayList<>();
        List<RecordSample> result = new ArrayList<>();
        SQLiteDatabase db = cacheDbHelper.getReadableDatabase();
        String selection = AppConstants.RecordingColumns.SESSION_ID + " = ? AND " +
                AppConstants.RecordingColumns.TIMESTAMP + " > ?";
        String[] args = {currentSessionId, String.valueOf(sinceTimestampMs)};
        try (Cursor cursor = db.query("cache_samples", null, selection, args, null, null,
                AppConstants.RecordingColumns.TIMESTAMP + " ASC")) {
            if (cursor != null) {
                while (cursor.moveToNext()) {
                    long ts = cursor.getLong(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.TIMESTAMP));
                    double lat = cursor.getDouble(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.LATITUDE));
                    double lon = cursor.getDouble(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.LONGITUDE));
                    double alt = cursor.getDouble(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.ALTITUDE));
                    float speed = (float) cursor.getDouble(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.SPEED_KMH));
                    int hr = cursor.getInt(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.HEART_RATE));
                    int hrv = cursor.getInt(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.RMSSD));
                    int rr = cursor.getInt(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.RR_INTERVAL));
                    long devId = cursor.getLong(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.DEVICE_ID));
                    long usrId = cursor.getLong(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.USER_ID));
                    long grpId = cursor.getLong(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.GROUP_ID));
                    float dist = (float) cursor.getDouble(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.DISTANCE_KM));
                    String deviceName = getDeviceName(devId);
                    RecordSample sample = new RecordSample(ts, lat, lon, alt, speed, hr, hrv, rr, deviceName, usrId, devId, grpId);
                    sample.distanceKm = dist;
                    int colAltSrc = cursor.getColumnIndex(AppConstants.RecordingColumns.ALTITUDE_SOURCE);
                    if (colAltSrc != -1) {
                        sample.altitudeSource = cursor.getInt(colAltSrc);
                    }
                    result.add(sample);
                }
            }
        }
        return result;
    }

    private String getDeviceName(long deviceId) {
        SQLiteDatabase db = getPermanentDb();
        try (Cursor cursor = db.query("devices", new String[]{"advertising_name"},
                "device_id = ?", new String[]{String.valueOf(deviceId)}, null, null, null)) {
            if (cursor.moveToFirst()) {
                return cursor.getString(0);
            }
        }
        return "Unknown";
    }

    public List<LocalDate> getDistinctDatesForUserAndDevice(long userId, long deviceId) {
        List<LocalDate> result = new ArrayList<>();
        SQLiteDatabase db = getPermanentDb();
        String sql = "SELECT DISTINCT date(" + AppConstants.RecordingColumns.TIMESTAMP + "/1000, 'unixepoch') as date_val " +
                "FROM recording_samples WHERE " +
                AppConstants.RecordingColumns.USER_ID + " = ? AND " +
                AppConstants.RecordingColumns.DEVICE_ID + " = ? " +
                "ORDER BY date_val";
        try (Cursor cursor = db.rawQuery(sql, new String[]{String.valueOf(userId), String.valueOf(deviceId)})) {
            while (cursor.moveToNext()) {
                String dateStr = cursor.getString(0);
                if (dateStr != null) {
                    try {
                        LocalDate date = LocalDate.parse(dateStr);
                        result.add(date);
                    } catch (Exception e) {
                        AppLogger.e(TAG, "Failed to parse date: " + dateStr, e);
                    }
                }
            }
        }
        return result;
    }

    public long getLatestTimestampForDevice(long deviceId) {
        SQLiteDatabase db = getPermanentDb();
        String sql = "SELECT MAX(" + AppConstants.RecordingColumns.TIMESTAMP + ") FROM recording_samples" +
                " WHERE " + AppConstants.RecordingColumns.DEVICE_ID + " = ?";
        try (Cursor cursor = db.rawQuery(sql, new String[]{String.valueOf(deviceId)})) {
            if (cursor.moveToFirst() && !cursor.isNull(0)) {
                return cursor.getLong(0);
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error getting latest timestamp for device " + deviceId, e);
        }
        return 0;
    }

    public void shutdown() {
        writeExecutor.shutdown();
        try {
            writeExecutor.awaitTermination(2, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            writeExecutor.shutdownNow();
        }
        if (permanentDbHelper != null) permanentDbHelper.close();
        if (cacheDbHelper != null) cacheDbHelper.close();
    }

    private static class RecordingDbHelper extends SQLiteOpenHelper {
        RecordingDbHelper(Context context, String name) {
            super(context, name, null, DATABASE_VERSION);
        }

        @Override
        public void onCreate(SQLiteDatabase db) {
            db.execSQL("CREATE TABLE users (" +
                    "user_id INTEGER PRIMARY KEY AUTOINCREMENT," +
                    "user_uuid TEXT UNIQUE NOT NULL)");

            db.execSQL("CREATE TABLE devices (" +
                    "device_id INTEGER PRIMARY KEY AUTOINCREMENT," +
                    "user_id INTEGER NOT NULL," +
                    "advertising_name TEXT NOT NULL," +
                    "manufacturer TEXT," +
                    "model TEXT," +
                    "serial_number TEXT," +
                    "system_id BLOB," +
                    "last_ble_address TEXT," +
                    "last_seen INTEGER," +
                    "FOREIGN KEY(user_id) REFERENCES users(user_id)," +
                    "UNIQUE(user_id, advertising_name))");

            db.execSQL("CREATE TABLE groups (" +
                    "group_id INTEGER PRIMARY KEY AUTOINCREMENT," +
                    "group_uuid TEXT UNIQUE NOT NULL," +
                    "group_name TEXT NOT NULL)");

            db.execSQL("CREATE TABLE recording_samples (" +
                    AppConstants.RecordingColumns.ID + " INTEGER PRIMARY KEY AUTOINCREMENT," +
                    AppConstants.RecordingColumns.USER_ID + " INTEGER NOT NULL," +
                    AppConstants.RecordingColumns.DEVICE_ID + " INTEGER NOT NULL," +
                    AppConstants.RecordingColumns.GROUP_ID + " INTEGER," +
                    AppConstants.RecordingColumns.TIMESTAMP + " INTEGER NOT NULL," +
                    AppConstants.RecordingColumns.HEART_RATE + " INTEGER," +
                    AppConstants.RecordingColumns.RMSSD + " INTEGER," +
                    AppConstants.RecordingColumns.RR_INTERVAL + " INTEGER," +
                    AppConstants.RecordingColumns.LATITUDE + " REAL," +
                    AppConstants.RecordingColumns.LONGITUDE + " REAL," +
                    AppConstants.RecordingColumns.ALTITUDE + " REAL," +
                    AppConstants.RecordingColumns.SPEED_KMH + " REAL," +
                    AppConstants.RecordingColumns.DISTANCE_KM + " REAL," +
                    AppConstants.RecordingColumns.ALTITUDE_SOURCE + " INTEGER)");

            db.execSQL("CREATE INDEX idx_samples_user_time ON recording_samples(user_id, timestamp)");
            db.execSQL("CREATE INDEX idx_samples_device_time ON recording_samples(device_id, timestamp)");
            db.execSQL("CREATE INDEX idx_samples_group ON recording_samples(group_id)");
            db.execSQL("CREATE INDEX idx_samples_user_device_time ON recording_samples(user_id, device_id, timestamp)");
        }

        @Override
        public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
            if (oldVersion < 8) {
                // previous upgrade (if any)
            }
            if (oldVersion < 9) {
                // Create new table with unified altitude
                db.execSQL("CREATE TABLE recording_samples_new (" +
                        AppConstants.RecordingColumns.ID + " INTEGER PRIMARY KEY AUTOINCREMENT," +
                        AppConstants.RecordingColumns.USER_ID + " INTEGER NOT NULL," +
                        AppConstants.RecordingColumns.DEVICE_ID + " INTEGER NOT NULL," +
                        AppConstants.RecordingColumns.GROUP_ID + " INTEGER," +
                        AppConstants.RecordingColumns.TIMESTAMP + " INTEGER NOT NULL," +
                        AppConstants.RecordingColumns.HEART_RATE + " INTEGER," +
                        AppConstants.RecordingColumns.RMSSD + " INTEGER," +
                        AppConstants.RecordingColumns.RR_INTERVAL + " INTEGER," +
                        AppConstants.RecordingColumns.LATITUDE + " REAL," +
                        AppConstants.RecordingColumns.LONGITUDE + " REAL," +
                        AppConstants.RecordingColumns.ALTITUDE + " REAL," +
                        AppConstants.RecordingColumns.SPEED_KMH + " REAL," +
                        AppConstants.RecordingColumns.DISTANCE_KM + " REAL," +
                        AppConstants.RecordingColumns.ALTITUDE_SOURCE + " INTEGER)");

                // Copy data, picking the best altitude; all column names use constants to match
                db.execSQL("INSERT INTO recording_samples_new (" +
                        AppConstants.RecordingColumns.ID + ", " +
                        AppConstants.RecordingColumns.USER_ID + ", " +
                        AppConstants.RecordingColumns.DEVICE_ID + ", " +
                        AppConstants.RecordingColumns.GROUP_ID + ", " +
                        AppConstants.RecordingColumns.TIMESTAMP + ", " +
                        AppConstants.RecordingColumns.HEART_RATE + ", " +
                        AppConstants.RecordingColumns.RMSSD + ", " +
                        AppConstants.RecordingColumns.RR_INTERVAL + ", " +
                        AppConstants.RecordingColumns.LATITUDE + ", " +
                        AppConstants.RecordingColumns.LONGITUDE + ", " +
                        AppConstants.RecordingColumns.ALTITUDE + ", " +
                        AppConstants.RecordingColumns.SPEED_KMH + ", " +
                        AppConstants.RecordingColumns.DISTANCE_KM + ", " +
                        AppConstants.RecordingColumns.ALTITUDE_SOURCE + ") " +
                        "SELECT " +
                        AppConstants.RecordingColumns.ID + ", " +
                        AppConstants.RecordingColumns.USER_ID + ", " +
                        AppConstants.RecordingColumns.DEVICE_ID + ", " +
                        AppConstants.RecordingColumns.GROUP_ID + ", " +
                        AppConstants.RecordingColumns.TIMESTAMP + ", " +
                        AppConstants.RecordingColumns.HEART_RATE + ", " +
                        AppConstants.RecordingColumns.RMSSD + ", " +
                        AppConstants.RecordingColumns.RR_INTERVAL + ", " +
                        AppConstants.RecordingColumns.LATITUDE + ", " +
                        AppConstants.RecordingColumns.LONGITUDE + ", " +
                        "CASE WHEN calibrated_altitude IS NOT NULL AND calibrated_altitude != 0 THEN calibrated_altitude ELSE " + AppConstants.RecordingColumns.ALTITUDE + " END, " +
                        AppConstants.RecordingColumns.SPEED_KMH + ", " +
                        AppConstants.RecordingColumns.DISTANCE_KM + ", " +
                        AppConstants.RecordingColumns.ALTITUDE_SOURCE + " " +
                        "FROM recording_samples");

                db.execSQL("DROP TABLE recording_samples");
                db.execSQL("ALTER TABLE recording_samples_new RENAME TO recording_samples");

                // Recreate indices
                db.execSQL("CREATE INDEX idx_samples_user_time ON recording_samples(user_id, timestamp)");
                db.execSQL("CREATE INDEX idx_samples_device_time ON recording_samples(device_id, timestamp)");
                db.execSQL("CREATE INDEX idx_samples_group ON recording_samples(group_id)");
                db.execSQL("CREATE INDEX idx_samples_user_device_time ON recording_samples(user_id, device_id, timestamp)");
            }
        }
    }

    /**
     * Returns the current recording session ID, or null if no recording is active.
     */
    public String getCurrentSessionId() {
        return currentSessionId;
    }

    public synchronized void resetCachedUser() {
        currentUserUuid = null;
        cachedUserId = -1;
    }

    private static class CacheDbHelper extends SQLiteOpenHelper {
        private final String dbPath;
        CacheDbHelper(Context context, String dbPath) {
            super(context, dbPath, null, 1);
            this.dbPath = dbPath;
        }
        @Override public void onCreate(SQLiteDatabase db) {}
        @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {}
    }

    /**
     * Makes sure the write executor is alive. If it has been terminated (e.g. after
     * a database deletion), a new one is created.
     */
    private synchronized void ensureWriteExecutor() {
        if (writeExecutor == null || writeExecutor.isTerminated()) {
            writeExecutor = Executors.newSingleThreadExecutor();
        }
    }
}