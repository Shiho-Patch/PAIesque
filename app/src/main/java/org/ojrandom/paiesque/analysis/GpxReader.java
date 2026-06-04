package org.ojrandom.paiesque.analysis;

import android.util.Xml;

import org.ojrandom.paiesque.data.AppConstants;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.IOException;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

public class GpxReader {

    public static class Result {
        public String deviceName;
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
                            deviceName = nameText;
                        }
                        inName = false;
                    }
                    break;
                case XmlPullParser.END_TAG:
                    if ("trkpt".equals(tag) && inTrkpt && time > 0) {
                        String devName = (deviceName != null) ? deviceName : "Unknown";
                        RecordSample sample = new RecordSample(time, lat, lon, ele, speed, hr, 0, 0, devName, 0L, 0L, 0L);
                        sample.altitudeSource = AppConstants.AltitudeSource.GPS;
                        result.samples.add(sample);
                        inTrkpt = false;
                    }
                    break;
            }
            event = parser.next();
        }

        if (deviceName == null) deviceName = "Unknown";
        result.deviceName = deviceName;

        if (!result.samples.isEmpty()) {
            result.startTime = result.samples.get(0).timestampUtcMillis;
            result.endTime = result.samples.get(result.samples.size()-1).timestampUtcMillis;
        }
        return result;
    }
}