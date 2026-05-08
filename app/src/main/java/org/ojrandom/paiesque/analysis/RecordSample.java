package org.ojrandom.paiesque.analysis;

public class RecordSample {
    public final long timestampUtcMillis;
    public final double latitude;
    public final double longitude;
    public final double altitude;
    public final float speedKmh;
    public final int heartRate;
    public int rmssd;               // 0 if not available
    public float distanceKm;        // cumulative distance per file (0 if unknown)

    public RecordSample(long ts, double lat, double lon, double alt, float spd, int hr, int hrv) {
        this.timestampUtcMillis = ts;
        this.latitude = lat;
        this.longitude = lon;
        this.altitude = alt;
        this.speedKmh = spd;
        this.heartRate = hr;
        this.rmssd = hrv;
        this.distanceKm = 0f;
    }
}