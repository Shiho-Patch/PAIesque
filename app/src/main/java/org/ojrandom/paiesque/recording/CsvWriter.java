package org.ojrandom.paiesque.recording;

import android.database.Cursor;
import org.ojrandom.paiesque.logging.AppLogger;

import java.io.*;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

public class CsvWriter {
    private static final String TAG = "CsvWriter";

    public void writeCsv(RecordingDatabaseHelper db, OutputStream outputStream, String deviceName, String shortId) throws IOException {
        BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(outputStream, "UTF-8"));
        SimpleDateFormat isoFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        isoFormat.setTimeZone(TimeZone.getTimeZone("UTC"));

        writer.write("timestamp,heart_rate,latitude,longitude,altitude_m,speed_kmh,distance_km,rmssd_1min_ms,rr_interval_ms,short_id\n");

        Cursor cursor = db.getAllSamples();
        if (cursor == null) {
            AppLogger.w(TAG, "CSV export for " + deviceName + ": no samples cursor");
            writer.close();
            return;
        }

        int rowCount = 0;
        try {
            while (cursor.moveToNext()) {
                String sampleDevice = cursor.getString(1);
                if (!sampleDevice.equals(deviceName)) continue;

                long ts = cursor.getLong(0);
                int hr = cursor.getInt(2);
                double lat = cursor.getDouble(3);
                double lng = cursor.getDouble(4);
                double alt = cursor.getDouble(5);
                float speed = cursor.getFloat(6);
                float dist = cursor.getFloat(7);
                int rmssd = cursor.getInt(8);
                int rrInterval = cursor.getInt(9);

                writer.write(String.format(Locale.US, "%s,%d,%.6f,%.6f,%.1f,%.1f,%.3f,%d,%d,%s\n",
                        isoFormat.format(new Date(ts)), hr, lat, lng, alt, speed, dist, rmssd, rrInterval,
                        shortId != null ? shortId : ""));
                rowCount++;
            }
            writer.flush();
            AppLogger.i(TAG, String.format("CSV export successful: device=%s, rows=%d, shortId=%s",
                    deviceName, rowCount, shortId != null ? shortId : "none"));
        } catch (IOException e) {
            AppLogger.e(TAG, "CSV export failed for device " + deviceName, e);
            throw e;
        } finally {
            cursor.close();
            writer.close();
        }
    }

    // Legacy method for backward compatibility
    public void writeCsv(RecordingDatabaseHelper db, OutputStream outputStream, String deviceName) throws IOException {
        writeCsv(db, outputStream, deviceName, null);
    }
}