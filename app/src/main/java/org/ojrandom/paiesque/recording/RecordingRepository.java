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
import org.ojrandom.paiesque.managers.SettingsManager;

import java.io.File;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public class RecordingRepository {

    private static final String TAG = "RecordingRepository";
    private static final String PERMANENT_DB_NAME = "recordings.db";
    private static final String CACHE_DB_NAME = "recording_cache.db";
    private static final int DATABASE_VERSION = 7;

    private final Context context;
    private final SettingsManager settingsManager;

    private RecordingDbHelper permanentDbHelper;
    private CacheDbHelper cacheDbHelper;
    private File cacheDbFile;

    private final ExecutorService writeExecutor = Executors.newSingleThreadExecutor();
    private final List<RecordSample> batchBuffer = new ArrayList<>();
    private static final int BATCH_SIZE = 50;
    private static final long BATCH_TIMEOUT_MS = 5000;
    private Handler batchHandler;
    private Runnable batchFlushRunnable;

    private String currentSessionId = null;
    private long currentUserId = -1;
    private long currentDeviceId = -1;
    private long currentGroupId = 0;   // 0 = no group

    // Caches
    private final Map<String, Long> userUuidToId = new HashMap<>();
    private final Map<String, Long> deviceUuidToId = new HashMap<>();
    private final Map<Long, String> deviceIdToUuid = new HashMap<>();
    private final Map<String, Long> groupNameToId = new HashMap<>();

    public RecordingRepository(Context context, SettingsManager settingsManager) {
        this.context = context.getApplicationContext();
        this.settingsManager = settingsManager;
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

    // ==================== USERS ====================
    public long getOrCreateUserId(String userUuid) {
        if (userUuid == null || userUuid.isEmpty()) return -1;
        Long cached = userUuidToId.get(userUuid);
        if (cached != null) return cached;

        SQLiteDatabase db = getPermanentDb();
        try (Cursor cursor = db.query(AppConstants.UsersTable.TABLE_NAME,
                new String[]{AppConstants.UsersTable.USER_ID},
                AppConstants.UsersTable.USER_UUID + " = ?",
                new String[]{userUuid}, null, null, null)) {
            if (cursor.moveToFirst()) {
                long id = cursor.getLong(0);
                userUuidToId.put(userUuid, id);
                return id;
            }
        }
        ContentValues cv = new ContentValues();
        cv.put(AppConstants.UsersTable.USER_UUID, userUuid);
        long id = db.insert(AppConstants.UsersTable.TABLE_NAME, null, cv);
        userUuidToId.put(userUuid, id);
        AppLogger.d(TAG, "Created new user: " + userUuid + " id=" + id);
        return id;
    }

    // ==================== DEVICES ====================
    public long getOrCreateDeviceId(String deviceUuid, String manufacturer, String model,
                                    String advertisingName, String serialNumber) {
        if (deviceUuid == null || deviceUuid.isEmpty()) return -1;

        // Reject devices with insufficient identification.
        // 1. Both manufacturer and model are "Unknown" and no serial number.
        // 2. Manufacturer is "Unknown" and no serial number (even if model is known).
        boolean isIncomplete = (manufacturer == null || manufacturer.isEmpty() || manufacturer.equals("Unknown")) &&
                (model == null || model.isEmpty() || model.equals("Unknown")) &&
                (serialNumber == null || serialNumber.isEmpty());
        if (isIncomplete || (manufacturer != null && manufacturer.equals("Unknown") && (serialNumber == null || serialNumber.isEmpty()))) {
            AppLogger.w(TAG, "Refusing to create device with insufficient identification: " +
                    "manufacturer=" + manufacturer + ", model=" + model + ", serial=" + serialNumber +
                    ", advName=" + advertisingName + ", deviceUuid=" + deviceUuid);
            return -1;
        }

        Long cached = deviceUuidToId.get(deviceUuid);
        if (cached != null) return cached;

        SQLiteDatabase db = getPermanentDb();
        try (Cursor cursor = db.query(AppConstants.DevicesTable.TABLE_NAME,
                new String[]{AppConstants.DevicesTable.DEVICE_ID},
                AppConstants.DevicesTable.DEVICE_UUID + " = ?",
                new String[]{deviceUuid}, null, null, null)) {
            if (cursor.moveToFirst()) {
                long id = cursor.getLong(0);
                deviceUuidToId.put(deviceUuid, id);
                deviceIdToUuid.put(id, deviceUuid);
                return id;
            }
        }

        ContentValues cv = new ContentValues();
        cv.put(AppConstants.DevicesTable.DEVICE_UUID, deviceUuid);
        cv.put(AppConstants.DevicesTable.MANUFACTURER, manufacturer != null ? manufacturer : "");
        cv.put(AppConstants.DevicesTable.MODEL, model != null ? model : "");
        cv.put(AppConstants.DevicesTable.ADVERTISING_NAME, advertisingName != null ? advertisingName : "");
        cv.put(AppConstants.DevicesTable.SERIAL_NUMBER, serialNumber != null ? serialNumber : "");
        long id = db.insert(AppConstants.DevicesTable.TABLE_NAME, null, cv);
        if (id != -1) {
            deviceUuidToId.put(deviceUuid, id);
            deviceIdToUuid.put(id, deviceUuid);
            AppLogger.d(TAG, "Created new device: " + deviceUuid + " id=" + id +
                    " (" + manufacturer + "/" + model + ")");
        }
        return id;
    }

    public String getDeviceUuid(long deviceId) {
        String cached = deviceIdToUuid.get(deviceId);
        if (cached != null) return cached;
        SQLiteDatabase db = getPermanentDb();
        try (Cursor cursor = db.query(AppConstants.DevicesTable.TABLE_NAME,
                new String[]{AppConstants.DevicesTable.DEVICE_UUID},
                AppConstants.DevicesTable.DEVICE_ID + " = ?",
                new String[]{String.valueOf(deviceId)}, null, null, null)) {
            if (cursor.moveToFirst()) {
                String uuid = cursor.getString(0);
                deviceIdToUuid.put(deviceId, uuid);
                return uuid;
            }
        }
        return "";
    }

    // ==================== GROUPS ====================
    /**
     * Returns group_id for the given group name. If the group does not exist, creates it
     * with a deterministic UUID based solely on the group name.
     */
    public long getOrCreateGroupId(String groupName) {
        if (groupName == null || groupName.isEmpty()) return 0; // 0 = no group
        Long cached = groupNameToId.get(groupName);
        if (cached != null) return cached;

        String groupUuid = UUID.nameUUIDFromBytes(groupName.getBytes()).toString();
        SQLiteDatabase db = getPermanentDb();
        try (Cursor cursor = db.query(AppConstants.GroupsTable.TABLE_NAME,
                new String[]{AppConstants.GroupsTable.GROUP_ID},
                AppConstants.GroupsTable.GROUP_UUID + " = ?",
                new String[]{groupUuid}, null, null, null)) {
            if (cursor.moveToFirst()) {
                long id = cursor.getLong(0);
                groupNameToId.put(groupName, id);
                return id;
            }
        }
        ContentValues cv = new ContentValues();
        cv.put(AppConstants.GroupsTable.GROUP_UUID, groupUuid);
        cv.put(AppConstants.GroupsTable.GROUP_NAME, groupName);
        long id = db.insert(AppConstants.GroupsTable.TABLE_NAME, null, cv);
        groupNameToId.put(groupName, id);
        AppLogger.d(TAG, "Created new group: " + groupName + " uuid=" + groupUuid + " id=" + id);
        return id;
    }

    public String getGroupUuid(long groupId) {
        if (groupId <= 0) return "";
        SQLiteDatabase db = getPermanentDb();
        try (Cursor cursor = db.query(AppConstants.GroupsTable.TABLE_NAME,
                new String[]{AppConstants.GroupsTable.GROUP_UUID},
                AppConstants.GroupsTable.GROUP_ID + " = ?",
                new String[]{String.valueOf(groupId)}, null, null, null)) {
            if (cursor.moveToFirst()) {
                return cursor.getString(0);
            }
        }
        return "";
    }

    // ==================== RECORDING SESSION ====================
    public void startRecording(long userId, long deviceId, long groupId, String deviceUuid) {
        AppLogger.d(TAG, "startRecording: userId=" + userId + ", deviceId=" + deviceId + ", groupId=" + groupId);
        if (cacheDbHelper != null) {
            AppLogger.w(TAG, "Recording already active, discarding previous");
            discardRecording();
        }

        this.currentUserId = userId;
        this.currentDeviceId = deviceId;
        this.currentGroupId = groupId;
        this.currentSessionId = UUID.randomUUID().toString();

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
                        AppConstants.RecordingColumns.RAW_PRESSURE + " REAL DEFAULT 0.0," +
                        AppConstants.RecordingColumns.FILTERED_PRESSURE + " REAL DEFAULT 0.0," +
                        AppConstants.RecordingColumns.CALIBRATED_ALTITUDE + " REAL DEFAULT 0.0," +
                        AppConstants.RecordingColumns.ALTITUDE_SOURCE + " INTEGER DEFAULT " + AppConstants.AltitudeSource.GPS + "," +
                        AppConstants.RecordingColumns.USER_ID + " INTEGER," +
                        AppConstants.RecordingColumns.DEVICE_ID + " INTEGER," +
                        AppConstants.RecordingColumns.GROUP_ID + " INTEGER" +
                        ")"
        );

        batchHandler = new Handler(Looper.getMainLooper());
        batchFlushRunnable = () -> flushBatch();
        batchHandler.postDelayed(batchFlushRunnable, BATCH_TIMEOUT_MS);
        AppLogger.d(TAG, "Recording started with session " + currentSessionId);
    }

    public void addSample(RecordSample sample) {
        if (cacheDbHelper == null) {
            AppLogger.w(TAG, "No active recording, ignoring sample");
            return;
        }
        writeExecutor.execute(() -> {
            synchronized (batchBuffer) {
                batchBuffer.add(sample);
                if (batchBuffer.size() >= BATCH_SIZE) flushBatchInternal();
            }
        });
    }

    private void flushBatch() {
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
                cv.put(AppConstants.RecordingColumns.ALTITUDE, s.altitude);
                cv.put(AppConstants.RecordingColumns.SPEED_KMH, s.speedKmh);
                cv.put(AppConstants.RecordingColumns.DISTANCE_KM, s.distanceKm);
                cv.put(AppConstants.RecordingColumns.RAW_PRESSURE, s.rawPressure);
                cv.put(AppConstants.RecordingColumns.FILTERED_PRESSURE, s.filteredPressure);
                cv.put(AppConstants.RecordingColumns.CALIBRATED_ALTITUDE, s.calibratedAltitude);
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

    public void saveRecording() {
        if (cacheDbHelper == null) {
            AppLogger.w(TAG, "No active recording to save");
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
            AppLogger.i(TAG, "saveRecording: found " + cacheCount + " rows in cache");

            if (cacheCount == 0) {
                discardRecordingInternal();
                return;
            }

            permDb.beginTransaction();
            try (Cursor cursor = cacheDb.query("cache_samples", null,
                    AppConstants.RecordingColumns.SESSION_ID + " = ?",
                    new String[]{currentSessionId}, null, null,
                    AppConstants.RecordingColumns.TIMESTAMP + " ASC")) {
                if (cursor != null) {
                    int inserted = 0;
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
                        cv.put(AppConstants.RecordingColumns.RAW_PRESSURE, cursor.getFloat(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.RAW_PRESSURE)));
                        cv.put(AppConstants.RecordingColumns.FILTERED_PRESSURE, cursor.getFloat(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.FILTERED_PRESSURE)));
                        cv.put(AppConstants.RecordingColumns.CALIBRATED_ALTITUDE, cursor.getDouble(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.CALIBRATED_ALTITUDE)));
                        cv.put(AppConstants.RecordingColumns.ALTITUDE_SOURCE, cursor.getInt(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.ALTITUDE_SOURCE)));

                        long id = permDb.insert("recording_samples", null, cv);
                        if (id != -1) inserted++;
                    }
                    AppLogger.i(TAG, "Saved recording: inserted " + inserted + " of " + cacheCount + " samples");
                }
                permDb.setTransactionSuccessful();
            } catch (Exception e) {
                AppLogger.e(TAG, "Error saving recording", e);
            } finally {
                permDb.endTransaction();
            }
            discardRecordingInternal();
        });
    }

    public void discardRecording() {
        AppLogger.d(TAG, "discardRecording() called");
        writeExecutor.execute(this::discardRecordingInternal);
    }

    private void discardRecordingInternal() {
        AppLogger.d(TAG, "discardRecordingInternal() started");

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
            boolean deleted = SQLiteDatabase.deleteDatabase(cacheFile);
            AppLogger.d(TAG, "deleteDatabase result: " + deleted);
            String[] suffixes = {"-journal", "-wal", "-shm"};
            for (String suffix : suffixes) {
                File file = new File(cacheFile.getAbsolutePath() + suffix);
                if (file.exists()) {
                    boolean fDeleted = file.delete();
                    AppLogger.d(TAG, "Deleted " + file.getName() + ": " + fDeleted);
                }
            }
        } else {
            AppLogger.d(TAG, "Cache file does not exist: " + cacheFile.getAbsolutePath());
        }

        // Clear memory buffers and state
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
        // Reset the cached file reference
        cacheDbFile = null;

        AppLogger.d(TAG, "discardRecordingInternal() finished");
    }

    public boolean hasUnfinishedRecording() {
        File f = new File(context.getCacheDir(), CACHE_DB_NAME);
        if (!f.exists()) {
            AppLogger.d(TAG, "hasUnfinishedRecording: no cache file");
            return false;
        }

        // Try to open the database and check if it has any samples
        CacheDbHelper checkHelper = null;
        SQLiteDatabase db = null;
        boolean hasData = false;
        try {
            checkHelper = new CacheDbHelper(context, f.getAbsolutePath());
            db = checkHelper.getReadableDatabase();
            try (Cursor c = db.query("cache_samples", new String[]{"COUNT(*)"}, null, null, null, null, null)) {
                if (c.moveToFirst() && c.getInt(0) > 0) {
                    hasData = true;
                    AppLogger.d(TAG, "hasUnfinishedRecording: cache db has " + c.getInt(0) + " rows");
                } else {
                    AppLogger.d(TAG, "hasUnfinishedRecording: cache db is empty – deleting file");
                    // Empty database – delete it
                    db.close();
                    checkHelper.close();
                    SQLiteDatabase.deleteDatabase(f);
                    return false;
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error checking unfinished recording", e);
            // If we can't read the database, assume it's corrupt and delete it
            SQLiteDatabase.deleteDatabase(f);
            return false;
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
                    String deviceName = "device_" + devId;
                    RecordSample sample = new RecordSample(ts, lat, lon, alt, speed, hr, hrv, rr, deviceName, usrId, devId, grpId);
                    sample.distanceKm = dist;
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
                    String deviceName = "device_" + devId;
                    RecordSample sample = new RecordSample(ts, lat, lon, alt, speed, hr, hrv, rr, deviceName, usrId, devId, grpId);
                    sample.distanceKm = dist;
                    result.add(sample);
                }
            }
        }
        return result;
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

    // ==================== DATABASE HELPERS ====================
    private static class RecordingDbHelper extends SQLiteOpenHelper {
        RecordingDbHelper(Context context, String name) {
            super(context, name, null, DATABASE_VERSION);
        }

        @Override
        public void onCreate(SQLiteDatabase db) {
            db.execSQL("CREATE TABLE " + AppConstants.UsersTable.TABLE_NAME + " (" +
                    AppConstants.UsersTable.USER_ID + " INTEGER PRIMARY KEY AUTOINCREMENT," +
                    AppConstants.UsersTable.USER_UUID + " TEXT UNIQUE NOT NULL)");

            db.execSQL("CREATE TABLE " + AppConstants.DevicesTable.TABLE_NAME + " (" +
                    AppConstants.DevicesTable.DEVICE_ID + " INTEGER PRIMARY KEY AUTOINCREMENT," +
                    AppConstants.DevicesTable.DEVICE_UUID + " TEXT UNIQUE NOT NULL," +
                    AppConstants.DevicesTable.MANUFACTURER + " TEXT," +
                    AppConstants.DevicesTable.MODEL + " TEXT," +
                    AppConstants.DevicesTable.ADVERTISING_NAME + " TEXT," +
                    AppConstants.DevicesTable.SERIAL_NUMBER + " TEXT" +
                    ")");

            db.execSQL("CREATE TABLE " + AppConstants.GroupsTable.TABLE_NAME + " (" +
                    AppConstants.GroupsTable.GROUP_ID + " INTEGER PRIMARY KEY AUTOINCREMENT," +
                    AppConstants.GroupsTable.GROUP_UUID + " TEXT UNIQUE NOT NULL," +
                    AppConstants.GroupsTable.GROUP_NAME + " TEXT NOT NULL)");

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
                    AppConstants.RecordingColumns.RAW_PRESSURE + " REAL," +
                    AppConstants.RecordingColumns.FILTERED_PRESSURE + " REAL," +
                    AppConstants.RecordingColumns.CALIBRATED_ALTITUDE + " REAL," +
                    AppConstants.RecordingColumns.ALTITUDE_SOURCE + " INTEGER" +
                    ")");

            db.execSQL("CREATE INDEX idx_samples_user_time ON recording_samples(" +
                    AppConstants.RecordingColumns.USER_ID + ", " + AppConstants.RecordingColumns.TIMESTAMP + ")");
            db.execSQL("CREATE INDEX idx_samples_device_time ON recording_samples(" +
                    AppConstants.RecordingColumns.DEVICE_ID + ", " + AppConstants.RecordingColumns.TIMESTAMP + ")");
            db.execSQL("CREATE INDEX idx_samples_group ON recording_samples(" +
                    AppConstants.RecordingColumns.GROUP_ID + ")");
            // New composite index for user+device+timestamp (helps distinct date queries)
            db.execSQL("CREATE INDEX idx_samples_user_device_time ON recording_samples(" +
                    AppConstants.RecordingColumns.USER_ID + ", " +
                    AppConstants.RecordingColumns.DEVICE_ID + ", " +
                    AppConstants.RecordingColumns.TIMESTAMP + ")");
        }

        @Override
        public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
            AppLogger.i(TAG, "Upgrading recording database from version " + oldVersion + " to " + newVersion);
            if (oldVersion < 5 && newVersion >= 5) {
                try {
                    db.execSQL("ALTER TABLE recording_samples ADD COLUMN " + AppConstants.RecordingColumns.RAW_PRESSURE + " REAL DEFAULT 0.0");
                    db.execSQL("ALTER TABLE recording_samples ADD COLUMN " + AppConstants.RecordingColumns.FILTERED_PRESSURE + " REAL DEFAULT 0.0");
                    db.execSQL("ALTER TABLE recording_samples ADD COLUMN " + AppConstants.RecordingColumns.CALIBRATED_ALTITUDE + " REAL DEFAULT 0.0");
                    db.execSQL("ALTER TABLE recording_samples ADD COLUMN " + AppConstants.RecordingColumns.ALTITUDE_SOURCE + " INTEGER DEFAULT " + AppConstants.AltitudeSource.GPS);
                    AppLogger.i(TAG, "Successfully added barometer columns to recording_samples");
                } catch (Exception e) {
                    AppLogger.e(TAG, "Error adding barometer columns", e);
                    dropAndRecreateTables(db);
                }
            }
            if (oldVersion < 6 && newVersion >= 6) {
                try {
                    db.execSQL("CREATE INDEX IF NOT EXISTS idx_samples_user_device_time ON recording_samples(" +
                            AppConstants.RecordingColumns.USER_ID + ", " +
                            AppConstants.RecordingColumns.DEVICE_ID + ", " +
                            AppConstants.RecordingColumns.TIMESTAMP + ")");
                    AppLogger.i(TAG, "Added index idx_samples_user_device_time");
                } catch (Exception e) {
                    AppLogger.e(TAG, "Error adding composite index", e);
                }
            }
            if (oldVersion < 7 && newVersion >= 7) {
                try {
                    db.execSQL("ALTER TABLE " + AppConstants.DevicesTable.TABLE_NAME +
                            " ADD COLUMN " + AppConstants.DevicesTable.SYSTEM_ID + " BLOB");
                    AppLogger.i(TAG, "Added system_id column to devices table");
                } catch (Exception e) {
                    AppLogger.e(TAG, "Error adding system_id column", e);
                }
            }
            if (oldVersion < 5 || oldVersion < 6) {
                // If we already handled upgrades, we're done; otherwise fallback to drop/recreate
                // No further action needed
            } else {
                dropAndRecreateTables(db);
            }
        }

        private void dropAndRecreateTables(SQLiteDatabase db) {
            AppLogger.w(TAG, "Dropping and recreating all recording tables");
            db.execSQL("DROP TABLE IF EXISTS recording_samples");
            db.execSQL("DROP TABLE IF EXISTS " + AppConstants.UsersTable.TABLE_NAME);
            db.execSQL("DROP TABLE IF EXISTS " + AppConstants.DevicesTable.TABLE_NAME);
            db.execSQL("DROP TABLE IF EXISTS " + AppConstants.GroupsTable.TABLE_NAME);
            onCreate(db);
        }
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
}