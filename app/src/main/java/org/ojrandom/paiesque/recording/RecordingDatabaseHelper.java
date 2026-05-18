package org.ojrandom.paiesque.recording;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.content.Context;

public class RecordingDatabaseHelper extends SQLiteOpenHelper {
    private static final String DB_NAME = "recording_temp.db";
    private static final int VERSION = 4;

    public RecordingDatabaseHelper(Context context) {
        super(context, DB_NAME, null, VERSION);
        setWriteAheadLoggingEnabled(true);
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        super.onConfigure(db);
        // Every INSERT is immediately flushed to flash – crash‑safe, no lost data
        db.execSQL("PRAGMA synchronous = FULL");
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE samples (" +
                "timestamp INTEGER, device_name TEXT, heart_rate INTEGER, " +
                "latitude REAL, longitude REAL, altitude REAL, speed REAL, distance REAL, " +
                "rmssd INTEGER, rr_interval INTEGER, device_uuid TEXT)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVer, int newVer) {
        if (oldVer < 2) {
            db.execSQL("ALTER TABLE samples ADD COLUMN rmssd INTEGER DEFAULT 0");
        }
        if (oldVer < 3) {
            db.execSQL("ALTER TABLE samples ADD COLUMN rr_interval INTEGER DEFAULT 0");
        }
        if (oldVer < 4) {
            db.execSQL("ALTER TABLE samples ADD COLUMN device_uuid TEXT");
        }
    }

    // New method with deviceUuid
    public void insertSample(long timestamp, String device, int hr, double lat, double lng,
                             double alt, float speed, float distance, int rmssd, int rrInterval,
                             String deviceUuid) {
        ContentValues cv = new ContentValues();
        cv.put("timestamp", timestamp);
        cv.put("device_name", device);
        cv.put("heart_rate", hr);
        cv.put("latitude", lat);
        cv.put("longitude", lng);
        cv.put("altitude", alt);
        cv.put("speed", speed);
        cv.put("distance", distance);
        cv.put("rmssd", rmssd);
        cv.put("rr_interval", rrInterval);
        cv.put("device_uuid", deviceUuid);
        getWritableDatabase().insert("samples", null, cv);
    }

    // Legacy method for backward compatibility – calls new method with null UUID
    public void insertSample(long timestamp, String device, int hr, double lat, double lng,
                             double alt, float speed, float distance, int rmssd, int rrInterval) {
        insertSample(timestamp, device, hr, lat, lng, alt, speed, distance, rmssd, rrInterval, null);
    }

    public Cursor getAllSamples() {
        return getReadableDatabase().rawQuery("SELECT * FROM samples ORDER BY timestamp", null);
    }

    public boolean hasData() {
        Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM samples", null);
        boolean exists = c.moveToFirst() && c.getInt(0) > 0;
        c.close();
        return exists;
    }

    public void clear() {
        getWritableDatabase().delete("samples", null, null);
    }
}