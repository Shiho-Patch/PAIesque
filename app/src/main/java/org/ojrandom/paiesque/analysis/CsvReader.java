package org.ojrandom.paiesque.analysis;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.logging.AppLogger;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.UUID;

public class CsvReader {

    private final SimpleDateFormat isoFormat;

    public CsvReader() {
        isoFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        isoFormat.setTimeZone(TimeZone.getTimeZone("UTC"));
    }

    public ParsedResult parseWithUuid(InputStream input) throws IOException {
        List<RecordSample> samples = new ArrayList<>();
        BufferedReader reader = new BufferedReader(new InputStreamReader(input));
        String headerLine = reader.readLine();
        if (headerLine == null) {
            AppLogger.w(TAG, "Empty CSV file");
            return new ParsedResult(samples, null);
        }

        if (headerLine.startsWith("\uFEFF")) {
            headerLine = headerLine.substring(1);
        }

        String[] headers = headerLine.split(",", -1);
        Map<String, Integer> columnIndex = new HashMap<>();
        for (int i = 0; i < headers.length; i++) {
            columnIndex.put(headers[i].trim().toLowerCase(), i);
        }

        // Expected columns
        int idxShortId = columnIndex.getOrDefault("short_id", -1);
        int idxUserUuid = columnIndex.getOrDefault("user_uuid", -1);
        int idxRawPressure = columnIndex.getOrDefault("raw_pressure", -1);
        int idxFilteredPressure = columnIndex.getOrDefault("filtered_pressure", -1);
        int idxCalibratedAltitude = columnIndex.getOrDefault("calibrated_altitude", -1);
        int idxAltitudeSource = columnIndex.getOrDefault("altitude_source", -1);

        String line;
        int lineNum = 0;
        String firstShortId = null;
        while ((line = reader.readLine()) != null) {
            lineNum++;
            if (line.trim().isEmpty()) continue;
            String[] parts = line.split(",", -1);
            if (parts.length < 7) {
                AppLogger.w(TAG, "Line " + lineNum + " has fewer columns: " + parts.length);
                continue;
            }
            try {
                long ts = isoFormat.parse(parts[0].trim()).getTime();
                int hr = Integer.parseInt(parts[1].trim().replace(',', '.'));
                double lat = Double.parseDouble(parts[2].trim().replace(',', '.'));
                double lon = Double.parseDouble(parts[3].trim().replace(',', '.'));
                double alt = parts.length > 4 && !parts[4].trim().isEmpty() ? Double.parseDouble(parts[4].trim().replace(',', '.')) : 0.0;
                float speed = parts.length > 5 && !parts[5].trim().isEmpty() ? Float.parseFloat(parts[5].trim().replace(',', '.')) : 0f;
                float distance = parts.length > 6 && !parts[6].trim().isEmpty() ? Float.parseFloat(parts[6].trim().replace(',', '.')) : 0f;
                int rmssd = 0;
                if (parts.length > 7 && !parts[7].trim().isEmpty()) {
                    rmssd = Integer.parseInt(parts[7].trim().replace(',', '.'));
                    if (rmssd < 0 || rmssd > 200) rmssd = 0;
                }

                // Barometer data (optional)
                float rawPressure = 0f;
                float filteredPressure = 0f;
                double calibratedAltitude = alt;
                int altitudeSource = AppConstants.AltitudeSource.GPS;

                if (idxRawPressure != -1 && parts.length > idxRawPressure && !parts[idxRawPressure].trim().isEmpty()) {
                    rawPressure = Float.parseFloat(parts[idxRawPressure].trim().replace(',', '.'));
                }
                if (idxFilteredPressure != -1 && parts.length > idxFilteredPressure && !parts[idxFilteredPressure].trim().isEmpty()) {
                    filteredPressure = Float.parseFloat(parts[idxFilteredPressure].trim().replace(',', '.'));
                }
                if (idxCalibratedAltitude != -1 && parts.length > idxCalibratedAltitude && !parts[idxCalibratedAltitude].trim().isEmpty()) {
                    calibratedAltitude = Double.parseDouble(parts[idxCalibratedAltitude].trim().replace(',', '.'));
                }
                if (idxAltitudeSource != -1 && parts.length > idxAltitudeSource && !parts[idxAltitudeSource].trim().isEmpty()) {
                    altitudeSource = Integer.parseInt(parts[idxAltitudeSource].trim().replace(',', '.'));
                }

                String shortId = null;
                if (idxShortId != -1 && parts.length > idxShortId) {
                    shortId = parts[idxShortId].trim();
                    if (shortId.isEmpty()) shortId = null;
                }
                if (firstShortId == null && shortId != null) {
                    firstShortId = shortId;
                }

                long deviceId = 0;
                String deviceName = "Unknown";
                if (shortId != null) {
                    deviceName = shortId;
                    try {
                        UUID uuid = UUID.fromString(shortId);
                        deviceId = uuid.getMostSignificantBits() & Long.MAX_VALUE;
                    } catch (IllegalArgumentException e) {
                        UUID uuid = UUID.nameUUIDFromBytes(shortId.getBytes());
                        deviceId = uuid.getMostSignificantBits() & Long.MAX_VALUE;
                    }
                }

                RecordSample sample = new RecordSample(ts, lat, lon, alt, speed, hr, rmssd, 0, deviceName, 0L, deviceId, 0L);
                sample.distanceKm = distance;
                sample.rawPressure = rawPressure;
                sample.filteredPressure = filteredPressure;
                sample.calibratedAltitude = calibratedAltitude;
                sample.altitudeSource = altitudeSource;
                samples.add(sample);
            } catch (Exception e) {
                AppLogger.w(TAG, "Skipping malformed CSV line " + lineNum + ": " + line, e);
            }
        }
        if (samples.isEmpty()) {
            AppLogger.w(TAG, "No valid samples parsed from CSV");
        }
        return new ParsedResult(samples, firstShortId);
    }

    public static class ParsedResult {
        public final List<RecordSample> samples;
        public final String deviceUuid;
        public ParsedResult(List<RecordSample> samples, String deviceUuid) {
            this.samples = samples;
            this.deviceUuid = deviceUuid;
        }
    }

    private static final String TAG = "CsvReader";
}