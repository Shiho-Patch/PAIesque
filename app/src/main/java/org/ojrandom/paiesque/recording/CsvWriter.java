package org.ojrandom.paiesque.recording;

import android.database.Cursor;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

public class CsvWriter {
    public static void writeCsv(RecordingDatabaseHelper db, OutputStream outputStream, String deviceName, String deviceUuid) throws IOException {
        BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(outputStream, "UTF-8"));
        SimpleDateFormat isoFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        isoFormat.setTimeZone(TimeZone.getTimeZone("UTC"));

        // Updated header: added device_uuid column
        writer.write("timestamp,heart_rate,latitude,longitude,altitude_m,speed_kmh,distance_km,rmssd_1min_ms,rr_interval_ms,device_uuid\n");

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
            int rmssd = cursor.getInt(8);
            int rrInterval = cursor.getInt(9);
            String uuid = cursor.getString(10); // device_uuid column

            writer.write(String.format(Locale.US, "%s,%d,%.6f,%.6f,%.1f,%.1f,%.3f,%d,%d,%s\n",
                    isoFormat.format(new Date(ts)), hr, lat, lng, alt, speed, dist, rmssd, rrInterval,
                    uuid != null ? uuid : ""));
        }
        cursor.close();
        writer.flush();
    }

    // Legacy method for backward compatibility
    public static void writeCsv(RecordingDatabaseHelper db, OutputStream outputStream, String deviceName) throws IOException {
        writeCsv(db, outputStream, deviceName, null);
    }
}