package org.ojrandom.paiesque.data;

import android.content.Context;
import android.content.SharedPreferences;

public class SleepSettingsManager {
    private final SharedPreferences prefs;

    // Use the same preference name and keys as the old version
    private static final String PREFS_NAME = "SleepSettings";
    private static final String KEY_SLEEP_START_HOUR = "sleep_start_hour";
    private static final String KEY_SLEEP_START_MINUTE = "sleep_start_minute";
    private static final String KEY_SLEEP_END_HOUR = "sleep_end_hour";
    private static final String KEY_SLEEP_END_MINUTE = "sleep_end_minute";
    private static final String KEY_SETTINGS_CHANGED = "sleep_settings_changed";

    public SleepSettingsManager(Context context) {
        this.prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public int getSleepStartHour() {
        return prefs.getInt(KEY_SLEEP_START_HOUR, 0);
    }

    public int getSleepStartMinute() {
        return prefs.getInt(KEY_SLEEP_START_MINUTE, 0);
    }

    public int getSleepEndHour() {
        return prefs.getInt(KEY_SLEEP_END_HOUR, 6); // Default 6 AM
    }

    public int getSleepEndMinute() {
        return prefs.getInt(KEY_SLEEP_END_MINUTE, 0);
    }

    public void setSleepTimes(int startHour, int startMinute, int endHour, int endMinute) {
        SharedPreferences.Editor editor = prefs.edit();
        editor.putInt(KEY_SLEEP_START_HOUR, startHour);
        editor.putInt(KEY_SLEEP_START_MINUTE, startMinute);
        editor.putInt(KEY_SLEEP_END_HOUR, endHour);
        editor.putInt(KEY_SLEEP_END_MINUTE, endMinute);
        editor.apply();
    }

    // Overloaded method for string format compatibility
    public void setSleepTimes(String sleepStart, String sleepEnd) {
        int startHour = parseHourFromTimeString(sleepStart);
        int startMinute = parseMinuteFromTimeString(sleepStart);
        int endHour = parseHourFromTimeString(sleepEnd);
        int endMinute = parseMinuteFromTimeString(sleepEnd);

        setSleepTimes(startHour, startMinute, endHour, endMinute);
    }

    public boolean hasSleepSettingsChanged() {
        return prefs.getBoolean(KEY_SETTINGS_CHANGED, false);
    }

    public void markSleepSettingsAsChanged() {
        prefs.edit().putBoolean(KEY_SETTINGS_CHANGED, true).apply();
    }

    public void markSleepSettingsAsProcessed() {
        prefs.edit().putBoolean(KEY_SETTINGS_CHANGED, false).apply();
    }

    private int parseHourFromTimeString(String timeString) {
        try {
            if (timeString != null && timeString.contains(":")) {
                String[] parts = timeString.split(":");
                return Integer.parseInt(parts[0]);
            }
        } catch (NumberFormatException e) {
            // Fallback to default
        }
        return 22;
    }

    private int parseMinuteFromTimeString(String timeString) {
        try {
            if (timeString != null && timeString.contains(":")) {
                String[] parts = timeString.split(":");
                return Integer.parseInt(parts[1]);
            }
        } catch (NumberFormatException e) {
            // Fallback to default
        }
        return 0;
    }
}