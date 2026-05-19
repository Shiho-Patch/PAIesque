package org.ojrandom.paiesque.recording;

import android.database.Cursor;
import org.ojrandom.paiesque.logging.AppLogger;

import java.io.*;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

public class GpxWriter {
    private static final String TAG = "GpxWriter";

    public void writeGpx(RecordingDatabaseHelper db, OutputStream outputStream, String deviceName, String deviceUuid) throws IOException {
        BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(outputStream, "UTF-8"));
        writeGpxContent(db, writer, deviceName, deviceUuid);
        writer.flush();
        AppLogger.i(TAG, String.format("GPX export successful: device=%s, uuid=%s",
                deviceName, deviceUuid != null ? deviceUuid : "none"));
    }

    public void writeGpx(RecordingDatabaseHelper db, OutputStream outputStream) throws IOException {
        BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(outputStream, "UTF-8"));
        writeGpxContent(db, writer, null, null);
        writer.flush();
        AppLogger.i(TAG, "GPX export successful (all devices)");
    }

    public void writeGpx(RecordingDatabaseHelper db, File outputFile) throws IOException {
        BufferedWriter writer = new BufferedWriter(new FileWriter(outputFile));
        writeGpxContent(db, writer, null, null);
        writer.close();
        AppLogger.i(TAG, "GPX file export successful: " + outputFile.getAbsolutePath());
    }

    private void writeGpxContent(RecordingDatabaseHelper db, BufferedWriter writer,
                                 String deviceNameFilter, String deviceUuid) throws IOException {
        Cursor cursor = db.getAllSamples();
        if (cursor == null) {
            AppLogger.w(TAG, "GPX export: no samples cursor");
            return;
        }

        SimpleDateFormat isoFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        isoFormat.setTimeZone(TimeZone.getTimeZone("UTC"));

        try {
            writer.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
            writer.write("<gpx version=\"1.1\" creator=\"Paiesque\" " +
                    "xmlns=\"http://www.topografix.com/GPX/1/1\" " +
                    "xmlns:gpxtpx=\"http://www.garmin.com/xmlschemas/TrackPointExtension/v1\">\n");
            writer.write("  <trk>\n");

            if (deviceNameFilter != null && !deviceNameFilter.isEmpty()) {
                String nameLine = deviceUuid != null ?
                        "    <name>" + escapeXml(deviceNameFilter) + " - " + deviceUuid + "</name>\n" :
                        "    <name>" + escapeXml(deviceNameFilter) + "</name>\n";
                writer.write(nameLine);
            }

            writer.write("    <trkseg>\n");

            int pointCount = 0;
            while (cursor.moveToNext()) {
                String sampleDevice = cursor.getString(1);
                if (deviceNameFilter != null && !sampleDevice.equals(deviceNameFilter)) continue;

                long ts = cursor.getLong(0);
                int hr = cursor.getInt(2);
                double lat = cursor.getDouble(3);
                double lng = cursor.getDouble(4);
                double alt = cursor.getDouble(5);
                float speedKmh = cursor.getFloat(6);

                String time = isoFormat.format(new Date(ts));
                writer.write("      <trkpt lat=\"" + lat + "\" lon=\"" + lng + "\">\n");
                writer.write("        <ele>" + alt + "</ele>\n");
                writer.write("        <time>" + time + "</time>\n");
                writer.write("        <speed>" + (speedKmh / 3.6f) + "</speed>\n");
                writer.write("        <cmt>" + escapeXml(sampleDevice) + "</cmt>\n");
                writer.write("        <extensions>\n");
                writer.write("          <gpxtpx:TrackPointExtension>\n");
                writer.write("            <gpxtpx:hr>" + hr + "</gpxtpx:hr>\n");
                writer.write("          </gpxtpx:TrackPointExtension>\n");
                writer.write("        </extensions>\n");
                writer.write("      </trkpt>\n");
                pointCount++;
            }

            writer.write("    </trkseg>\n  </trk>\n</gpx>");
            AppLogger.d(TAG, String.format("GPX content written: %d points for device %s",
                    pointCount, deviceNameFilter != null ? deviceNameFilter : "all"));
        } catch (IOException e) {
            AppLogger.e(TAG, "GPX write failed for device " + deviceNameFilter, e);
            throw e;
        } finally {
            cursor.close();
        }
    }

    private String escapeXml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }
}