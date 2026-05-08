package org.ojrandom.paiesque.analysis;

import org.ojrandom.paiesque.logging.AppLogger;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

public class CsvReader {
    static final String TAG = "CsvReader";

    public static List<RecordSample> parse(InputStream input) throws IOException {
        List<RecordSample> samples = new ArrayList<>();
        BufferedReader reader = new BufferedReader(new InputStreamReader(input));
        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        iso.setTimeZone(TimeZone.getTimeZone("UTC"));

        // Skip header line
        reader.readLine();

        String line;
        while ((line = reader.readLine()) != null) {
            if (line.trim().isEmpty()) continue;
            String[] parts = line.split(",", -1);
            if (parts.length < 7) continue;   // at least timestamp,hr,lat,lon,alt,speed,distance

            try {
                long ts = iso.parse(parts[0].trim()).getTime();
                int hr = Integer.parseInt(parts[1].trim());
                double lat = Double.parseDouble(parts[2].trim());
                double lon = Double.parseDouble(parts[3].trim());
                double alt = parts[4].trim().isEmpty() ? 0 : Double.parseDouble(parts[4].trim());
                float speed = parts[5].trim().isEmpty() ? 0 : Float.parseFloat(parts[5].trim());
                // column 6 is distance_km
                float distance = 0f;
                if (parts.length > 6 && !parts[6].trim().isEmpty()) {
                    try {
                        distance = Float.parseFloat(parts[6].trim());
                    } catch (NumberFormatException ignored) {}
                }
                // column 7 is rmssd_1min_ms
                int rmssd = 0;
                if (parts.length > 7 && !parts[7].trim().isEmpty()) {
                    try {
                        rmssd = Integer.parseInt(parts[7].trim());
                        if (rmssd < 0 || rmssd > 200) rmssd = 0;
                    } catch (NumberFormatException e) {
                        rmssd = 0;
                    }
                }
                RecordSample sample = new RecordSample(ts, lat, lon, alt, speed, hr, rmssd);
                sample.distanceKm = distance;
                samples.add(sample);
            } catch (Exception e) {
                AppLogger.w(TAG, "Skipping malformed CSV line: " + line);
            }
        }
        return samples;
    }
}