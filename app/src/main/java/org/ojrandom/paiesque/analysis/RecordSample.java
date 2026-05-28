package org.ojrandom.paiesque.analysis;

public class RecordSample {
    public final long timestampUtcMillis;
    public final double latitude;
    public final double longitude;
    public final double altitude;
    public final float speedKmh;
    public final int heartRate;
    public int rmssd;
    public int rrInterval;
    public float distanceKm;
    public final String deviceName;
    public final long userId;
    public final long deviceId;
    public final long groupId;

    // New fields for barometer data
    public float rawPressure;
    public float filteredPressure;
    public double calibratedAltitude;
    public int altitudeSource;  // 0=GPS, 1=Barometer, 2=Hybrid

    public RecordSample(long ts, double lat, double lon, double alt, float spd,
                        int hr, int hrv, int rr, String deviceName,
                        long userId, long deviceId, long groupId) {
        this.timestampUtcMillis = ts;
        this.latitude = lat;
        this.longitude = lon;
        this.altitude = alt;
        this.speedKmh = spd;
        this.heartRate = hr;
        this.rmssd = hrv;
        this.rrInterval = rr;
        this.deviceName = deviceName;
        this.userId = userId;
        this.deviceId = deviceId;
        this.groupId = groupId;
        this.distanceKm = 0f;
        this.rawPressure = 0f;
        this.filteredPressure = 0f;
        this.calibratedAltitude = alt;
        this.altitudeSource = org.ojrandom.paiesque.data.AppConstants.AltitudeSource.GPS;
    }
}