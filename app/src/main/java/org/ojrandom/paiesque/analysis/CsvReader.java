package org.ojrandom.paiesque.analysis;

import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.recording.DeviceRegistry;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.UUID;

public class CsvReader {
    static final String TAG = "CsvReader";

    public static List<RecordSample> parse(InputStream input) throws IOException {
        List<RecordSample> samples = new ArrayList<>();
        BufferedReader reader = new BufferedReader(new InputStreamReader(input));
        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        iso.setTimeZone(TimeZone.getTimeZone("UTC"));

        // Read header line
        String headerLine = reader.readLine();
        if (headerLine == null) return samples;

        String[] headers = headerLine.split(",", -1);
        // Determine if device_uuid column exists
        boolean hasDeviceUuidColumn = false;
        int deviceUuidIndex = -1;
        for (int i = 0; i < headers.length; i++) {
            if ("device_uuid".equalsIgnoreCase(headers[i].trim())) {
                hasDeviceUuidColumn = true;
                deviceUuidIndex = i;
                break;
            }
        }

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
                float distance = 0f;
                if (parts.length > 6 && !parts[6].trim().isEmpty()) {
                    try {
                        distance = Float.parseFloat(parts[6].trim());
                    } catch (NumberFormatException ignored) {}
                }
                int rmssd = 0;
                if (parts.length > 7 && !parts[7].trim().isEmpty()) {
                    try {
                        rmssd = Integer.parseInt(parts[7].trim());
                        if (rmssd < 0 || rmssd > 200) rmssd = 0;
                    } catch (NumberFormatException e) {
                        rmssd = 0;
                    }
                }
                // UUID column may be present
                String deviceUuid = null;
                if (hasDeviceUuidColumn && parts.length > deviceUuidIndex) {
                    deviceUuid = parts[deviceUuidIndex].trim();
                    if (deviceUuid.isEmpty()) deviceUuid = null;
                }
                RecordSample sample = new RecordSample(ts, lat, lon, alt, speed, hr, rmssd);
                sample.distanceKm = distance;
                // Store UUID in sample? Not needed here – will be handled by higher-level code
                samples.add(sample);
            } catch (Exception e) {
                AppLogger.w(TAG, "Skipping malformed CSV line: " + line);
            }
        }
        return samples;
    }

    // New method that also returns the device UUID from the first row (if consistent)
    public static ParsedResult parseWithUuid(InputStream input) throws IOException {
        List<RecordSample> samples = new ArrayList<>();
        BufferedReader reader = new BufferedReader(new InputStreamReader(input));
        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        iso.setTimeZone(TimeZone.getTimeZone("UTC"));

        String headerLine = reader.readLine();
        if (headerLine == null) return new ParsedResult(samples, null);

        String[] headers = headerLine.split(",", -1);
        boolean hasDeviceUuidColumn = false;
        int deviceUuidIndex = -1;
        for (int i = 0; i < headers.length; i++) {
            if ("device_uuid".equalsIgnoreCase(headers[i].trim())) {
                hasDeviceUuidColumn = true;
                deviceUuidIndex = i;
                break;
            }
        }

        String line;
        String firstUuid = null;
        while ((line = reader.readLine()) != null) {
            if (line.trim().isEmpty()) continue;
            String[] parts = line.split(",", -1);
            if (parts.length < 7) continue;

            try {
                long ts = iso.parse(parts[0].trim()).getTime();
                int hr = Integer.parseInt(parts[1].trim());
                double lat = Double.parseDouble(parts[2].trim());
                double lon = Double.parseDouble(parts[3].trim());
                double alt = parts[4].trim().isEmpty() ? 0 : Double.parseDouble(parts[4].trim());
                float speed = parts[5].trim().isEmpty() ? 0 : Float.parseFloat(parts[5].trim());
                float distance = 0f;
                if (parts.length > 6 && !parts[6].trim().isEmpty()) {
                    try {
                        distance = Float.parseFloat(parts[6].trim());
                    } catch (NumberFormatException ignored) {}
                }
                int rmssd = 0;
                if (parts.length > 7 && !parts[7].trim().isEmpty()) {
                    try {
                        rmssd = Integer.parseInt(parts[7].trim());
                        if (rmssd < 0 || rmssd > 200) rmssd = 0;
                    } catch (NumberFormatException e) {
                        rmssd = 0;
                    }
                }
                String deviceUuid = null;
                if (hasDeviceUuidColumn && parts.length > deviceUuidIndex) {
                    deviceUuid = parts[deviceUuidIndex].trim();
                    if (deviceUuid.isEmpty()) deviceUuid = null;
                }
                if (firstUuid == null && deviceUuid != null) firstUuid = deviceUuid;

                RecordSample sample = new RecordSample(ts, lat, lon, alt, speed, hr, rmssd);
                sample.distanceKm = distance;
                samples.add(sample);
            } catch (Exception e) {
                AppLogger.w(TAG, "Skipping malformed CSV line: " + line);
            }
        }
        return new ParsedResult(samples, firstUuid);
    }

    public static class ParsedResult {
        public final List<RecordSample> samples;
        public final String deviceUuid;
        public ParsedResult(List<RecordSample> samples, String deviceUuid) {
            this.samples = samples;
            this.deviceUuid = deviceUuid;
        }
    }
}