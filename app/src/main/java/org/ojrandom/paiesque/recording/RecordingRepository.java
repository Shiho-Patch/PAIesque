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

    public void startRecording(long userId, long deviceId, String deviceUuid) {
        AppLogger.d(TAG, "startRecording: userId=" + userId + ", deviceId=" + deviceId);
        if (cacheDbHelper != null) {
            AppLogger.w(TAG, "Recording already active, discarding previous");
            discardRecording();
        }

        this.currentUserId = userId;
        this.currentDeviceId = deviceId;
        this.currentSessionId = UUID.randomUUID().toString();

        cacheDbFile = new File(context.getCacheDir(), CACHE_DB_NAME);
        if (cacheDbFile.exists()) {
            cacheDbFile.delete();
        }
        cacheDbHelper = new CacheDbHelper(context, cacheDbFile.getAbsolutePath());

        // Create the cache table with all required columns
        String createTableSql = "CREATE TABLE IF NOT EXISTS cache_samples (" +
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
                AppConstants.RecordingColumns.DEVICE_ID + " INTEGER" +
                ")";
        cacheDbHelper.getWritableDatabase().execSQL(createTableSql);
        AppLogger.i(TAG, "Cache table created with columns: " + createTableSql);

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
                AppLogger.v(TAG, "Sample added to batch buffer, buffer size=" + batchBuffer.size());
                if (batchBuffer.size() >= BATCH_SIZE) {
                    AppLogger.d(TAG, "Batch size threshold reached, flushing");
                    flushBatchInternal();
                }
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
        if (cacheDbHelper == null) {
            AppLogger.w(TAG, "flushBatchInternal: cacheDbHelper is null");
            return;
        }
        List<RecordSample> toInsert;
        synchronized (batchBuffer) {
            if (batchBuffer.isEmpty()) {
                AppLogger.v(TAG, "flushBatchInternal: batch buffer empty, nothing to flush");
                return;
            }
            toInsert = new ArrayList<>(batchBuffer);
            batchBuffer.clear();
        }

        AppLogger.d(TAG, "flushBatchInternal: flushing " + toInsert.size() + " samples to cache DB");

        SQLiteDatabase db = cacheDbHelper.getWritableDatabase();
        db.beginTransaction();
        try {
            ContentValues cv = new ContentValues();
            int inserted = 0;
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
                cv.put(AppConstants.RecordingColumns.DEVICE_ID, s.deviceId);
                long rowId = db.insert("cache_samples", null, cv);
                if (rowId != -1) {
                    inserted++;
                } else {
                    AppLogger.e(TAG, "Failed to insert cache sample at timestamp " + s.timestampUtcMillis);
                }
            }
            db.setTransactionSuccessful();
            AppLogger.d(TAG, "Flushed " + inserted + " of " + toInsert.size() + " samples to cache DB");
        } catch (Exception e) {
            AppLogger.e(TAG, "Error flushing batch", e);
        } finally {
            db.endTransaction();
        }
    }

    public void saveRecording() {
        AppLogger.i(TAG, "saveRecording() called");
        if (cacheDbHelper == null) {
            AppLogger.w(TAG, "No active recording to save");
            return;
        }
        writeExecutor.execute(() -> {
            // Flush any remaining samples
            flushBatchInternal();

            SQLiteDatabase cacheDb = cacheDbHelper.getReadableDatabase();
            SQLiteDatabase permDb = getPermanentDb();

            // Count rows in cache for this session
            Cursor countCursor = cacheDb.query("cache_samples",
                    new String[]{"COUNT(*)"},
                    AppConstants.RecordingColumns.SESSION_ID + " = ?",
                    new String[]{currentSessionId},
                    null, null, null);
            int cacheCount = 0;
            if (countCursor != null) {
                if (countCursor.moveToFirst()) {
                    cacheCount = countCursor.getInt(0);
                }
                countCursor.close();
            }
            AppLogger.i(TAG, "saveRecording: found " + cacheCount + " rows in cache for session " + currentSessionId);

            if (cacheCount == 0) {
                AppLogger.w(TAG, "No data to save, recording may be empty");
                discardRecordingInternal();
                return;
            }

            permDb.beginTransaction();
            try {
                Cursor cursor = cacheDb.query("cache_samples",
                        null,
                        AppConstants.RecordingColumns.SESSION_ID + " = ?",
                        new String[]{currentSessionId},
                        null, null,
                        AppConstants.RecordingColumns.TIMESTAMP + " ASC");
                if (cursor != null) {
                    int insertedCount = 0;
                    ContentValues cv = new ContentValues();
                    while (cursor.moveToNext()) {
                        cv.clear();
                        cv.put(AppConstants.RecordingColumns.USER_ID, currentUserId);
                        cv.put(AppConstants.RecordingColumns.DEVICE_ID,
                                cursor.getLong(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.DEVICE_ID)));
                        cv.put(AppConstants.RecordingColumns.TIMESTAMP,
                                cursor.getLong(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.TIMESTAMP)));
                        cv.put(AppConstants.RecordingColumns.HEART_RATE,
                                cursor.getInt(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.HEART_RATE)));
                        cv.put(AppConstants.RecordingColumns.RMSSD,
                                cursor.getInt(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.RMSSD)));
                        cv.put(AppConstants.RecordingColumns.RR_INTERVAL,
                                cursor.getInt(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.RR_INTERVAL)));
                        cv.put(AppConstants.RecordingColumns.LATITUDE,
                                cursor.getDouble(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.LATITUDE)));
                        cv.put(AppConstants.RecordingColumns.LONGITUDE,
                                cursor.getDouble(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.LONGITUDE)));
                        cv.put(AppConstants.RecordingColumns.ALTITUDE,
                                cursor.getDouble(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.ALTITUDE)));
                        cv.put(AppConstants.RecordingColumns.SPEED_KMH,
                                cursor.getDouble(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.SPEED_KMH)));
                        cv.put(AppConstants.RecordingColumns.DISTANCE_KM,
                                cursor.getDouble(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.DISTANCE_KM)));
                        long rowId = permDb.insert("recording_samples", null, cv);
                        if (rowId != -1) {
                            insertedCount++;
                        } else {
                            AppLogger.e(TAG, "Failed to insert row at timestamp " +
                                    cursor.getLong(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.TIMESTAMP)));
                        }
                    }
                    cursor.close();
                    AppLogger.i(TAG, "Saved recording: inserted " + insertedCount + " of " + cacheCount + " samples into recording_samples");
                } else {
                    AppLogger.e(TAG, "Cursor is null, cannot read cache samples");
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
        if (cacheDbHelper != null) {
            cacheDbHelper.close();
            cacheDbHelper = null;
        }
        if (cacheDbFile != null && cacheDbFile.exists()) {
            cacheDbFile.delete();
        }
        batchBuffer.clear();
        if (batchHandler != null) {
            batchHandler.removeCallbacks(batchFlushRunnable);
        }
        currentSessionId = null;
        currentUserId = -1;
        currentDeviceId = -1;
        AppLogger.d(TAG, "Recording discarded");
    }

    public boolean hasUnfinishedRecording() {
        File f = new File(context.getCacheDir(), CACHE_DB_NAME);
        if (!f.exists()) return false;
        CacheDbHelper checkHelper = new CacheDbHelper(context, f.getAbsolutePath());
        SQLiteDatabase db = checkHelper.getReadableDatabase();
        Cursor c = db.query("cache_samples", new String[]{"COUNT(*)"}, null, null, null, null, null);
        boolean hasData = c != null && c.moveToFirst() && c.getInt(0) > 0;
        if (c != null) c.close();
        checkHelper.close();
        AppLogger.d(TAG, "hasUnfinishedRecording: " + hasData);
        return hasData;
    }

    public List<RecordSample> getSamples(long userId, long deviceId, long startTimeMs, long endTimeMs) {
        List<RecordSample> result = new ArrayList<>();
        SQLiteDatabase db = getPermanentDb();
        Cursor cursor = db.query("recording_samples",
                null,
                AppConstants.RecordingColumns.USER_ID + " = ? AND " +
                        AppConstants.RecordingColumns.DEVICE_ID + " = ? AND " +
                        AppConstants.RecordingColumns.TIMESTAMP + " BETWEEN ? AND ?",
                new String[]{String.valueOf(userId), String.valueOf(deviceId),
                        String.valueOf(startTimeMs), String.valueOf(endTimeMs)},
                null, null, AppConstants.RecordingColumns.TIMESTAMP + " ASC");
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
                String deviceName = "device_" + devId;
                RecordSample sample = new RecordSample(ts, lat, lon, alt, speed, hr, hrv, rr, deviceName, devId);
                sample.distanceKm = (float) cursor.getDouble(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.DISTANCE_KM));
                result.add(sample);
            }
            cursor.close();
        }
        AppLogger.d(TAG, "getSamples: returned " + result.size() + " samples");
        return result;
    }

    public List<RecordSample> getLiveSamples(long sinceTimestampMs) {
        if (cacheDbHelper == null) return new ArrayList<>();
        List<RecordSample> result = new ArrayList<>();
        SQLiteDatabase db = cacheDbHelper.getReadableDatabase();
        String selection = AppConstants.RecordingColumns.SESSION_ID + " = ? AND " +
                AppConstants.RecordingColumns.TIMESTAMP + " > ?";
        String[] args = {currentSessionId, String.valueOf(sinceTimestampMs)};
        Cursor cursor = db.query("cache_samples", null, selection, args, null, null,
                AppConstants.RecordingColumns.TIMESTAMP + " ASC");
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
                long deviceId = cursor.getLong(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.DEVICE_ID));
                String deviceName = "device_" + deviceId;
                RecordSample sample = new RecordSample(ts, lat, lon, alt, speed, hr, hrv, rr, deviceName, deviceId);
                sample.distanceKm = (float) cursor.getDouble(cursor.getColumnIndexOrThrow(AppConstants.RecordingColumns.DISTANCE_KM));
                result.add(sample);
            }
            cursor.close();
        }
        AppLogger.v(TAG, "getLiveSamples: returned " + result.size() + " samples since " + sinceTimestampMs);
        return result;
    }

    public void shutdown() {
        writeExecutor.shutdown();
        try {
            writeExecutor.awaitTermination(2, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            writeExecutor.shutdownNow();
        }
        if (permanentDbHelper != null) {
            permanentDbHelper.close();
        }
        if (cacheDbHelper != null) {
            cacheDbHelper.close();
        }
    }

    private static class RecordingDbHelper extends SQLiteOpenHelper {
        RecordingDbHelper(Context context, String name) {
            super(context, name, null, 1);
        }
        @Override
        public void onCreate(SQLiteDatabase db) {
            db.execSQL("CREATE TABLE recording_samples (" +
                    "_id INTEGER PRIMARY KEY AUTOINCREMENT," +
                    "user_id INTEGER NOT NULL," +
                    "device_id INTEGER NOT NULL," +
                    "timestamp INTEGER NOT NULL," +
                    "heart_rate INTEGER," +
                    "rmssd INTEGER," +
                    "rr_interval INTEGER," +
                    "latitude REAL," +
                    "longitude REAL," +
                    "altitude REAL," +
                    "speed_kmh REAL," +
                    "distance_km REAL" +
                    ")");
            db.execSQL("CREATE INDEX idx_samples_user_time ON recording_samples(user_id, timestamp)");
            db.execSQL("CREATE INDEX idx_samples_device_time ON recording_samples(device_id, timestamp)");
            AppLogger.i(TAG, "Permanent recording_samples table created");
        }
        @Override
        public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {}
    }

    private static class CacheDbHelper extends SQLiteOpenHelper {
        private final String dbPath;
        CacheDbHelper(Context context, String dbPath) {
            super(context, dbPath, null, 1);
            this.dbPath = dbPath;
        }
        @Override
        public void onCreate(SQLiteDatabase db) {}
        @Override
        public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {}
    }
}