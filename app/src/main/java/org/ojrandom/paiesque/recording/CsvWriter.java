package org.ojrandom.paiesque.recording;

import org.ojrandom.paiesque.analysis.RecordSample;
import org.ojrandom.paiesque.logging.AppLogger;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

public class CsvWriter {
    private static final String TAG = "CsvWriter";

    /**
     * Write CSV data to an output stream.
     */
    public void writeCsv(List<RecordSample> samples, OutputStream outputStream, String deviceName, String shortId) throws IOException {
        BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(outputStream, "UTF-8"));
        SimpleDateFormat isoFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        isoFormat.setTimeZone(TimeZone.getTimeZone("UTC"));

        writer.write("timestamp,heart_rate,latitude,longitude,altitude_m,speed_kmh,distance_km,rmssd_1min_ms,rr_interval_ms,short_id\n");

        if (samples == null || samples.isEmpty()) {
            AppLogger.w(TAG, "CSV export: no samples");
            writer.close();
            return;
        }

        int rowCount = 0;
        try {
            for (RecordSample s : samples) {
                writer.write(String.format(Locale.US, "%s,%d,%.6f,%.6f,%.1f,%.1f,%.3f,%d,%d,%s\n",
                        isoFormat.format(new Date(s.timestampUtcMillis)),
                        s.heartRate,
                        s.latitude,
                        s.longitude,
                        s.altitude,
                        s.speedKmh,
                        s.distanceKm,
                        s.rmssd,
                        0, // rr_interval not stored in RecordSample; use 0 as placeholder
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
            writer.close();
        }
    }
}