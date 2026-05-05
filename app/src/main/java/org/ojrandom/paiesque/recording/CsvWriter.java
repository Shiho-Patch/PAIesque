package org.ojrandom.paiesque.recording;

import android.database.Cursor;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

public class CsvWriter {
    public static void writeCsv(RecordingDatabaseHelper db, OutputStream outputStream, String deviceName) throws IOException {
        BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(outputStream, "UTF-8"));
        SimpleDateFormat isoFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        isoFormat.setTimeZone(TimeZone.getTimeZone("UTC"));

        // Updated header: rmssd_ms renamed to rmssd_1min_ms, added rr_interval_ms
        writer.write("timestamp,heart_rate,latitude,longitude,altitude_m,speed_kmh,distance_km,rmssd_1min_ms,rr_interval_ms\n");

        Cursor cursor = db.getAllSamples();
        if (cursor == null) return;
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
            int rmssd = cursor.getInt(8);        // index 8 = rmssd
            int rrInterval = cursor.getInt(9);   // index 9 = rr_interval (new)

            writer.write(String.format(Locale.US, "%s,%d,%.6f,%.6f,%.1f,%.1f,%.3f,%d,%d\n",
                    isoFormat.format(new Date(ts)), hr, lat, lng, alt, speed, dist, rmssd, rrInterval));
        }
        cursor.close();
        writer.flush();
    }
}