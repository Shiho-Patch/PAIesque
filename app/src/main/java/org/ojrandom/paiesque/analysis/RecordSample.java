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
    }
}