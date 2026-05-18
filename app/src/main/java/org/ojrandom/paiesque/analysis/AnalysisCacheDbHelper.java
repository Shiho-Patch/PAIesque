package org.ojrandom.paiesque.analysis;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import org.ojrandom.paiesque.logging.AppLogger;

import java.util.ArrayList;
import java.util.List;

/**
 * Lightweight SQLite cache for GPX track points.
 *
 * Stores every point of every parsed GPX file so that repeated loads
 * are instant.  Oldest files are automatically pruned when the total
 * number of cached points exceeds MAX_CACHED_POINTS.
 */
public class AnalysisCacheDbHelper extends SQLiteOpenHelper {

    private static final String TAG = "AnalysisCacheDbHelper";
    private static final String DB_NAME = "analysis_cache.db";
    private static final int DB_VERSION = 2;

    /** Maximum number of track points to keep (~85 k ≈ 50 MB). */
    private static final long MAX_CACHED_POINTS = 85_000;

    // Table names
    private static final String TABLE_TRACKS = "cached_tracks";
    private static final String TABLE_META   = "file_metadata";

    // Columns – tracks
    private static final String COL_FILENAME   = "filename";
    private static final String COL_TIMESTAMP  = "timestamp";
    private static final String COL_LAT        = "latitude";
    private static final String COL_LON        = "longitude";
    private static final String COL_ALT        = "altitude";
    private static final String COL_SPEED      = "speed_kmh";
    private static final String COL_HR         = "heart_rate";
    private static final String COL_HRV        = "rmssd";
    private static final String COL_DIST       = "distance_km";
    private static final String COL_DEVICE_UUID = "device_uuid";

    // Columns – metadata
    private static final String COL_LAST_MOD = "last_modified";

    public AnalysisCacheDbHelper(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
        setWriteAheadLoggingEnabled(true);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE " + TABLE_TRACKS + " (" +
                COL_FILENAME  + " TEXT NOT NULL, " +
                COL_TIMESTAMP + " INTEGER NOT NULL, " +
                COL_LAT       + " REAL, " +
                COL_LON       + " REAL, " +
                COL_ALT       + " REAL, " +
                COL_SPEED     + " REAL, " +
                COL_HR        + " INTEGER, " +
                COL_HRV       + " INTEGER, " +
                COL_DIST      + " REAL, " +
                COL_DEVICE_UUID + " TEXT, " +
                "PRIMARY KEY (" + COL_FILENAME + "," + COL_TIMESTAMP + ")" +
                ") WITHOUT ROWID");

        db.execSQL("CREATE TABLE " + TABLE_META + " (" +
                COL_FILENAME   + " TEXT PRIMARY KEY, " +
                COL_LAST_MOD   + " INTEGER NOT NULL)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE " + TABLE_TRACKS + " ADD COLUMN " + COL_DEVICE_UUID + " TEXT");
        }
    }

    /**
     * Returns true if the file is already cached and its last‑modified time matches.
     */
    public boolean isFileCached(String filename, long lastModified) {
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.query(TABLE_META,
                new String[]{COL_LAST_MOD},
                COL_FILENAME + "=?",
                new String[]{filename},
                null, null, null)) {
            if (c.moveToFirst()) {
                long storedMod = c.getLong(0);
                AppLogger.d(TAG, "Cache check: " + filename + " storedMod=" + storedMod + " requested=" + lastModified);
                return storedMod == lastModified;
            } else {
                AppLogger.d(TAG, "Cache check: " + filename + " not found in metadata");
            }
        }
        return false;
    }

    /**
     * Loads all cached points for the given filename and time range.
     */
    public List<RecordSample> getPoints(String filename, long startTimeMs, long endTimeMs) {
        List<RecordSample> samples = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.query(TABLE_TRACKS, null,
                COL_FILENAME + "=? AND " + COL_TIMESTAMP + " BETWEEN ? AND ?",
                new String[]{filename, String.valueOf(startTimeMs), String.valueOf(endTimeMs)},
                null, null, COL_TIMESTAMP + " ASC")) {
            while (c.moveToNext()) {
                RecordSample s = new RecordSample(
                        c.getLong(c.getColumnIndexOrThrow(COL_TIMESTAMP)),
                        c.getDouble(c.getColumnIndexOrThrow(COL_LAT)),
                        c.getDouble(c.getColumnIndexOrThrow(COL_LON)),
                        c.getDouble(c.getColumnIndexOrThrow(COL_ALT)),
                        c.getFloat(c.getColumnIndexOrThrow(COL_SPEED)),
                        c.getInt(c.getColumnIndexOrThrow(COL_HR)),
                        c.getInt(c.getColumnIndexOrThrow(COL_HRV)));
                s.distanceKm = c.getFloat(c.getColumnIndexOrThrow(COL_DIST));
                samples.add(s);
            }
        }
        return samples;
    }

    /**
     * Inserts all track points of one file into the cache and records the modification time.
     * Automatically trims the oldest files if the total exceeds {@link #MAX_CACHED_POINTS}.
     */
    public void insertFile(String filename, long lastModified, List<RecordSample> points, String deviceUuid) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            // Delete old data for this file (in case of re‑parse)
            db.delete(TABLE_TRACKS, COL_FILENAME + "=?", new String[]{filename});

            // Insert all points
            ContentValues cv = new ContentValues();
            for (RecordSample s : points) {
                cv.clear();
                cv.put(COL_FILENAME,  filename);
                cv.put(COL_TIMESTAMP, s.timestampUtcMillis);
                cv.put(COL_LAT,       s.latitude);
                cv.put(COL_LON,       s.longitude);
                cv.put(COL_ALT,       s.altitude);
                cv.put(COL_SPEED,     (double) s.speedKmh);
                cv.put(COL_HR,        s.heartRate);
                cv.put(COL_HRV,       s.rmssd);
                cv.put(COL_DIST,      (double) s.distanceKm);
                cv.put(COL_DEVICE_UUID, deviceUuid);
                db.insertWithOnConflict(TABLE_TRACKS, null, cv, SQLiteDatabase.CONFLICT_REPLACE);
            }

            // Upsert metadata
            ContentValues meta = new ContentValues();
            meta.put(COL_FILENAME,  filename);
            meta.put(COL_LAST_MOD,  lastModified);
            db.insertWithOnConflict(TABLE_META, null, meta, SQLiteDatabase.CONFLICT_REPLACE);

            db.setTransactionSuccessful();
            AppLogger.d(TAG, "Cached " + points.size() + " points for " + filename + " (mod=" + lastModified + ")");
        } finally {
            db.endTransaction();
        }

        // Trim if necessary
        trimOldestEntries(db);
    }

    // Legacy method for backward compatibility (calls new one with null UUID)
    public void insertFile(String filename, long lastModified, List<RecordSample> points) {
        insertFile(filename, lastModified, points, null);
    }

    /**
     * Returns the device UUID associated with a cached filename.
     */
    public String getDeviceUuidForFilename(String filename) {
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.query(TABLE_TRACKS, new String[]{COL_DEVICE_UUID},
                COL_FILENAME + "=?", new String[]{filename},
                null, null, null, "1")) {
            if (c.moveToNext()) {
                return c.getString(0);
            }
        }
        return null;
    }

    /**
     * Deletes all cached points for the given file.
     */
    public void deleteFile(String filename) {
        SQLiteDatabase db = getWritableDatabase();
        db.delete(TABLE_TRACKS, COL_FILENAME + "=?", new String[]{filename});
        db.delete(TABLE_META,   COL_FILENAME + "=?", new String[]{filename});
    }

    /**
     * Removes cache entries for any file that is no longer present in the given list.
     */
    public void deleteOrphanedFiles(List<String> existingFilenames) {
        SQLiteDatabase db = getReadableDatabase();
        List<String> toDelete = new ArrayList<>();
        try (Cursor c = db.query(TABLE_META, new String[]{COL_FILENAME},
                null, null, null, null, null)) {
            while (c.moveToNext()) {
                String name = c.getString(0);
                if (!existingFilenames.contains(name)) {
                    toDelete.add(name);
                }
            }
        }
        for (String name : toDelete) {
            deleteFile(name);
        }
        if (!toDelete.isEmpty()) {
            AppLogger.d(TAG, "Removed " + toDelete.size() + " orphaned cache entries");
        }
    }

    /**
     * Returns the total number of cached track points.
     */
    public long getTotalCachedPointCount() {
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.rawQuery("SELECT COUNT(*) FROM " + TABLE_TRACKS, null)) {
            if (c.moveToFirst()) return c.getLong(0);
        }
        return 0;
    }

    // ─────────────────────────── private helpers ─────────────────────────

    /**
     * Deletes the oldest files until the total number of cached points is ≤ MAX_CACHED_POINTS.
     * Call this after inserting new data.
     */
    private void trimOldestEntries(SQLiteDatabase db) {
        long total = 0;
        try (Cursor c = db.rawQuery("SELECT COUNT(*) FROM " + TABLE_TRACKS, null)) {
            if (c.moveToFirst()) total = c.getLong(0);
        }
        if (total <= MAX_CACHED_POINTS) return;

        // Find the oldest filenames (by timestamp of their first point)
        List<String> oldestFiles = new ArrayList<>();
        try (Cursor c = db.rawQuery(
                "SELECT " + COL_FILENAME + " FROM " + TABLE_TRACKS +
                        " GROUP BY " + COL_FILENAME +
                        " ORDER BY MIN(" + COL_TIMESTAMP + ") ASC", null)) {
            while (c.moveToNext()) {
                oldestFiles.add(c.getString(0));
            }
        }

        long toRemove = total - MAX_CACHED_POINTS;
        for (String file : oldestFiles) {
            if (toRemove <= 0) break;
            long count = 0;
            try (Cursor c = db.rawQuery(
                    "SELECT COUNT(*) FROM " + TABLE_TRACKS +
                            " WHERE " + COL_FILENAME + "=?", new String[]{file})) {
                if (c.moveToFirst()) count = c.getLong(0);
            }
            deleteFile(file);
            toRemove -= count;
            AppLogger.d(TAG, "Auto‑trimmed " + file + " (" + count + " points)");
        }
    }
}