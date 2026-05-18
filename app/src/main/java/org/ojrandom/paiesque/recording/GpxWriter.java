package org.ojrandom.paiesque.recording;

import android.database.Cursor;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

public class GpxWriter {

    // Original file-based writer (kept for potential reuse)
    public static void writeGpx(RecordingDatabaseHelper db, File outputFile) throws IOException {
        BufferedWriter writer = new BufferedWriter(new FileWriter(outputFile));
        writeGpxContent(db, writer, null, null);
        writer.close();
    }

    // New OutputStream-based writer for MediaStore
    public static void writeGpx(RecordingDatabaseHelper db, OutputStream outputStream) throws IOException {
        BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(outputStream, "UTF-8"));
        writeGpxContent(db, writer, null, null);
        writer.flush();
    }

    // Common logic extracted to avoid duplication
    private static void writeGpxContent(RecordingDatabaseHelper db, BufferedWriter writer,
                                        String deviceNameFilter, String deviceUuid) throws IOException {
        Cursor cursor = db.getAllSamples();
        if (cursor == null) return;

        SimpleDateFormat isoFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        isoFormat.setTimeZone(TimeZone.getTimeZone("UTC"));

        writer.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        writer.write("<gpx version=\"1.1\" creator=\"Paiesque\" " +
                "xmlns=\"http://www.topografix.com/GPX/1/1\" " +
                "xmlns:gpxtpx=\"http://www.garmin.com/xmlschemas/TrackPointExtension/v1\">\n");
        writer.write("  <trk>\n");

        // If device name is provided, write it with UUID
        if (deviceNameFilter != null && !deviceNameFilter.isEmpty()) {
            String nameLine = deviceUuid != null ?
                    "    <name>" + escapeXml(deviceNameFilter) + " - " + deviceUuid + "</name>\n" :
                    "    <name>" + escapeXml(deviceNameFilter) + "</name>\n";
            writer.write(nameLine);
        }

        writer.write("    <trkseg>\n");

        while (cursor.moveToNext()) {
            String sampleDevice = cursor.getString(1);
            if (deviceNameFilter != null && !sampleDevice.equals(deviceNameFilter)) continue;

            long ts = cursor.getLong(0);
            int hr = cursor.getInt(2);
            double lat = cursor.getDouble(3);
            double lng = cursor.getDouble(4);
            double alt = cursor.getDouble(5);
            float speedKmh = cursor.getFloat(6);
            String uuid = cursor.getString(10); // device_uuid column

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
        }
        cursor.close();

        writer.write("    </trkseg>\n  </trk>\n</gpx>");
    }

    // Updated method for single-device export with UUID
    public static void writeGpx(RecordingDatabaseHelper db, OutputStream outputStream, String deviceName, String deviceUuid) throws IOException {
        BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(outputStream, "UTF-8"));
        writeGpxContent(db, writer, deviceName, deviceUuid);
        writer.flush();
    }

    // Legacy method for single-device export (without explicit UUID)
    public static void writeGpx(RecordingDatabaseHelper db, OutputStream outputStream, String deviceName) throws IOException {
        writeGpx(db, outputStream, deviceName, null);
    }

    // Simple XML escape
    private static String escapeXml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }
}