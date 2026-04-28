package org.ojrandom.paiesque.recording;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.content.Context;

public class RecordingDatabaseHelper extends SQLiteOpenHelper {
    private static final String DB_NAME = "recording_temp.db";
    private static final int VERSION = 1;

    public RecordingDatabaseHelper(Context context) {
        super(context, DB_NAME, null, VERSION);
        setWriteAheadLoggingEnabled(true);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE samples (" +
                "timestamp INTEGER, device_name TEXT, heart_rate INTEGER, " +
                "latitude REAL, longitude REAL, altitude REAL, speed REAL, distance REAL)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVer, int newVer) {}

    public void insertSample(long timestamp, String device, int hr, double lat, double lng,
                             double alt, float speed, float distance) {
        ContentValues cv = new ContentValues();
        cv.put("timestamp", timestamp);
        cv.put("device_name", device);
        cv.put("heart_rate", hr);
        cv.put("latitude", lat);
        cv.put("longitude", lng);
        cv.put("altitude", alt);
        cv.put("speed", speed);
        cv.put("distance", distance);
        getWritableDatabase().insert("samples", null, cv);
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