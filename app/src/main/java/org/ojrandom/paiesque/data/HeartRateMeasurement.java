package org.ojrandom.paiesque.data;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;

public class HeartRateMeasurement {
    private final long timestamp;
    private final int heartRate;
    private final LocalDate date;
    private final int minuteOfDay;

    public HeartRateMeasurement(long timestamp, int heartRate, LocalDate date, int minuteOfDay) {
        this.timestamp = timestamp;
        this.heartRate = heartRate;
        this.date = date;
        this.minuteOfDay = minuteOfDay;
    }

    // Getters
    public long getTimestamp() { return timestamp; }
    public int getHeartRate() { return heartRate; }
    public LocalDate getDate() { return date; }
    public int getMinuteOfDay() { return minuteOfDay; }

    // Convert to ZonedDateTime if needed
    public ZonedDateTime getDateTime() {
        return Instant.ofEpochSecond(timestamp).atZone(ZoneId.systemDefault());
    }
}