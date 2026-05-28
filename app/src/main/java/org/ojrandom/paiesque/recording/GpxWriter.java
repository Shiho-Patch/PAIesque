package org.ojrandom.paiesque.recording;

import org.ojrandom.paiesque.analysis.RecordSample;
import org.ojrandom.paiesque.logging.AppLogger;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.UUID;

public class GpxWriter {
    private static final String TAG = "GpxWriter";

    /**
     * Write GPX data to an output stream.
     * @param samples List of samples
     * @param outputStream Output stream to write to
     * @param deviceName Display name of the device
     * @param deviceUuid Stable global device UUID (as string)
     * @param userUuid User UUID (as string) – may be empty if unknown
     */
    public void writeGpx(List<RecordSample> samples, OutputStream outputStream,
                         String deviceName, String deviceUuid, String userUuid) throws IOException {
        BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(outputStream, "UTF-8"));
        writeGpxContent(samples, writer, deviceName, deviceUuid, userUuid);
        writer.flush();
        AppLogger.i(TAG, String.format("GPX export successful: device=%s, uuid=%s, user=%s, points=%d",
                deviceName, deviceUuid != null ? deviceUuid : "none", userUuid != null ? userUuid : "none", samples.size()));
    }

    /**
     * Write GPX data to a file (alternative for direct file export).
     */
    public void writeGpx(List<RecordSample> samples, File outputFile,
                         String deviceName, String deviceUuid, String userUuid) throws IOException {
        BufferedWriter writer = new BufferedWriter(new FileWriter(outputFile));
        writeGpxContent(samples, writer, deviceName, deviceUuid, userUuid);
        writer.close();
        AppLogger.i(TAG, "GPX file export successful: " + outputFile.getAbsolutePath());
    }

    private void writeGpxContent(List<RecordSample> samples, BufferedWriter writer,
                                 String deviceName, String deviceUuid, String userUuid) throws IOException {
        if (samples == null || samples.isEmpty()) {
            AppLogger.w(TAG, "GPX export: no samples");
            writer.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<gpx/>\n");
            return;
        }

        SimpleDateFormat isoFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        isoFormat.setTimeZone(TimeZone.getTimeZone("UTC"));

        writer.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        writer.write("<gpx version=\"1.1\" creator=\"Paiesque\" " +
                "xmlns=\"http://www.topografix.com/GPX/1/1\" " +
                "xmlns:gpxtpx=\"http://www.garmin.com/xmlschemas/TrackPointExtension/v1\" " +
                "xmlns:paiesque=\"https://paiesque.org/ns/1.0\">\n");
        writer.write("  <trk>\n");

        // Track name includes device UUID for identification
        String nameLine = deviceUuid != null ?
                "    <name>" + escapeXml(deviceName) + " - " + deviceUuid + "</name>\n" :
                "    <name>" + escapeXml(deviceName) + "</name>\n";
        writer.write(nameLine);

        // Custom extension for user UUID (optional, not standard)
        if (userUuid != null && !userUuid.isEmpty()) {
            writer.write("    <extensions>\n");
            writer.write("      <paiesque:userUuid>" + escapeXml(userUuid) + "</paiesque:userUuid>\n");
            writer.write("    </extensions>\n");
        }

        writer.write("    <trkseg>\n");

        for (RecordSample s : samples) {
            if (s.latitude == 0.0 && s.longitude == 0.0) continue;

            String time = isoFormat.format(new Date(s.timestampUtcMillis));
            // Use calibrated altitude if available and positive, otherwise fall back to raw GPS altitude
            double ele = s.calibratedAltitude > 0 ? s.calibratedAltitude : s.altitude;

            writer.write("      <trkpt lat=\"" + s.latitude + "\" lon=\"" + s.longitude + "\">\n");
            writer.write("        <ele>" + ele + "</ele>\n");
            writer.write("        <time>" + time + "</time>\n");
            writer.write("        <speed>" + (s.speedKmh / 3.6f) + "</speed>\n");
            writer.write("        <extensions>\n");
            writer.write("          <gpxtpx:TrackPointExtension>\n");
            writer.write("            <gpxtpx:hr>" + s.heartRate + "</gpxtpx:hr>\n");
            writer.write("          </gpxtpx:TrackPointExtension>\n");
            writer.write("        </extensions>\n");
            writer.write("      </trkpt>\n");
        }

        writer.write("    </trkseg>\n  </trk>\n</gpx>");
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