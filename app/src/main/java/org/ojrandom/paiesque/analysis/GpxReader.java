package org.ojrandom.paiesque.analysis;

import android.util.Xml;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;
import org.ojrandom.paiesque.recording.DeviceRegistry;
import org.ojrandom.paiesque.recording.PaiesqueDevice;

import java.io.IOException;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.UUID;

public class GpxReader {

    public static class Result {
        public String deviceName;
        public String deviceUuid;      // NEW: UUID from GPX <name> tag
        public List<RecordSample> samples = new ArrayList<>();
        public long startTime;
        public long endTime;
    }

    public static Result parse(InputStream input) throws IOException, XmlPullParserException {
        Result result = new Result();
        XmlPullParser parser = Xml.newPullParser();
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
        parser.setInput(input, null);

        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        iso.setTimeZone(TimeZone.getTimeZone("UTC"));

        String deviceName = null;
        String deviceUuid = null;
        double lat = 0, lon = 0, ele = 0;
        long time = 0;
        int hr = 0;
        float speed = 0;
        boolean inTrk = false;
        boolean inTrkpt = false;
        boolean inName = false;

        int event = parser.getEventType();
        while (event != XmlPullParser.END_DOCUMENT) {
            String tag = parser.getName();
            switch (event) {
                case XmlPullParser.START_TAG:
                    if ("trk".equals(tag)) {
                        inTrk = true;
                    } else if (inTrk && "name".equals(tag)) {
                        inName = true;
                    } else if ("trkpt".equals(tag)) {
                        lat = Double.parseDouble(parser.getAttributeValue(null, "lat"));
                        lon = Double.parseDouble(parser.getAttributeValue(null, "lon"));
                        inTrkpt = true;
                    } else if (inTrkpt && "ele".equals(tag)) {
                        parser.next();
                        if (parser.getEventType() == XmlPullParser.TEXT)
                            ele = Double.parseDouble(parser.getText());
                    } else if (inTrkpt && "time".equals(tag)) {
                        parser.next();
                        if (parser.getEventType() == XmlPullParser.TEXT) {
                            try { time = iso.parse(parser.getText()).getTime(); }
                            catch (Exception e) { time = 0; }
                        }
                    } else if (inTrkpt && "gpxtpx:hr".equals(tag)) {
                        parser.next();
                        if (parser.getEventType() == XmlPullParser.TEXT)
                            hr = Integer.parseInt(parser.getText());
                    } else if (inTrkpt && "speed".equals(tag)) {
                        parser.next();
                        if (parser.getEventType() == XmlPullParser.TEXT)
                            speed = Float.parseFloat(parser.getText()) * 3.6f;
                    }
                    break;
                case XmlPullParser.TEXT:
                    if (inName) {
                        String nameText = parser.getText();
                        if (nameText != null) {
                            // Try to extract UUID from name like "Polar H10 - 550e8400-..."
                            int dashIndex = nameText.lastIndexOf(" - ");
                            if (dashIndex > 0 && dashIndex + 3 < nameText.length()) {
                                String possibleUuid = nameText.substring(dashIndex + 3).trim();
                                try {
                                    deviceUuid = UUID.fromString(possibleUuid).toString();
                                    deviceName = nameText.substring(0, dashIndex).trim();
                                } catch (IllegalArgumentException e) {
                                    deviceName = nameText;
                                }
                            } else {
                                deviceName = nameText;
                            }
                        }
                        inName = false;
                    }
                    break;
                case XmlPullParser.END_TAG:
                    if ("trkpt".equals(tag) && inTrkpt && time > 0) {
                        // FIXED: 10‑argument constructor
                        long deviceId = 0;
                        if (deviceUuid != null) {
                            try {
                                UUID uuid = UUID.fromString(deviceUuid);
                                deviceId = uuid.getMostSignificantBits() & Long.MAX_VALUE;
                            } catch (IllegalArgumentException e) {
                                UUID uuid = UUID.nameUUIDFromBytes(deviceUuid.getBytes());
                                deviceId = uuid.getMostSignificantBits() & Long.MAX_VALUE;
                            }
                        } else if (deviceName != null) {
                            UUID uuid = UUID.nameUUIDFromBytes(deviceName.getBytes());
                            deviceId = uuid.getMostSignificantBits() & Long.MAX_VALUE;
                        }
                        String devName = (deviceName != null) ? deviceName : "Unknown";
                        RecordSample sample = new RecordSample(time, lat, lon, ele, speed, hr, 0, 0, devName, deviceId);
                        result.samples.add(sample);
                        inTrkpt = false;
                    }
                    break;
            }
            event = parser.next();
        }

        // If no device name was found, use fallback
        if (deviceName == null) deviceName = "Unknown";
        result.deviceName = deviceName;

        // If UUID was not found, generate stable UUID from device name
        if (deviceUuid == null) {
            deviceUuid = DeviceRegistry.uuidFromName(deviceName).toString();
        }
        result.deviceUuid = deviceUuid;

        if (!result.samples.isEmpty()) {
            result.startTime = result.samples.get(0).timestampUtcMillis;
            result.endTime = result.samples.get(result.samples.size()-1).timestampUtcMillis;
        }
        return result;
    }
}