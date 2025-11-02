package org.ojrandom.paiesque.data;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class DailyHeartRates {
    private final List<HeartRateRecord> records;

    public static class HeartRateRecord {
        private final long timestamp;
        private final int heartRate;
        private final int minutesOfDay;

        public HeartRateRecord(long timestamp, int heartRate, int minutesOfDay) {
            this.timestamp = timestamp;
            this.heartRate = heartRate;
            this.minutesOfDay = minutesOfDay;
        }

        public long getTimestamp() { return timestamp; }
        public int getHeartRate() { return heartRate; }
        public int getMinutesOfDay() { return minutesOfDay; }
    }

    public DailyHeartRates(List<HeartRateRecord> records) {
        this.records = records;
    }

    // Method for RHR calculations (preserves minutes of day)
    public List<Map<String, String>> toLegacyFormat() {
        List<Map<String, String>> legacy = new ArrayList<>();
        for (HeartRateRecord record : records) {
            Map<String, String> entry = new HashMap<>();
            entry.put("TIMESTAMP", String.valueOf(record.getTimestamp()));
            entry.put("HEART_RATE", String.valueOf(record.getHeartRate()));
            entry.put("MINUTES_OF_DAY", String.valueOf(record.getMinutesOfDay()));
            legacy.add(entry);
        }
        return legacy;
    }

    // Method for other uses (like DataManager)
    public List<HeartRateRecord> getRecords() {
        return new ArrayList<>(records); // Return a copy for safety
    }

    // Count method for MainActivity
    public int getCount() {
        return records.size();
    }

    // Alternative count method
    public int size() {
        return records.size();
    }
}