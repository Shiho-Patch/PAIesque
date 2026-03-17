package org.ojrandom.paiesque.data.models;

/**
 * Represents a single HRV reading from the database
 * Follows pattern of DailyHeartRates.HeartRateRecord
 */
public class HrvReading {
    private final long timestamp;
    private final int hrvValue;  // RMSSD in milliseconds
    private final int minutesOfDay;

    public HrvReading(long timestamp, int hrvValue, int minutesOfDay) {
        this.timestamp = timestamp;
        this.hrvValue = hrvValue;
        this.minutesOfDay = minutesOfDay;
    }

    public long getTimestamp() {
        return timestamp;
    }

    public int getHrvValue() {
        return hrvValue;
    }

    public int getMinutesOfDay() {
        return minutesOfDay;
    }

    @Override
    public String toString() {
        return String.format("HrvReading{timestamp=%d, hrv=%d, minute=%d}",
                timestamp, hrvValue, minutesOfDay);
    }
}