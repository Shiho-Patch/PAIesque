package org.ojrandom.paiesque.rhr;

import android.content.Context;
import android.content.SharedPreferences;

public class DefaultSleepSettingsProvider implements SleepSettingsProvider {
    private static final String SLEEP_PREFS = "sleep_settings";
    private static final String KEY_SLEEP_START_HOUR = "sleep_start_hour";
    private static final String KEY_SLEEP_START_MINUTE = "sleep_start_minute";
    private static final String KEY_SLEEP_END_HOUR = "sleep_end_hour";
    private static final String KEY_SLEEP_END_MINUTE = "sleep_end_minute";

    private final Context context;

    public DefaultSleepSettingsProvider(Context context) {
        this.context = context;
    }

    @Override
    public int getSleepStartHour() {
        SharedPreferences prefs = context.getSharedPreferences(SLEEP_PREFS, Context.MODE_PRIVATE);
        return prefs.getInt(KEY_SLEEP_START_HOUR, 22); // Default: 10 PM
    }

    @Override
    public int getSleepStartMinute() {
        SharedPreferences prefs = context.getSharedPreferences(SLEEP_PREFS, Context.MODE_PRIVATE);
        return prefs.getInt(KEY_SLEEP_START_MINUTE, 0);
    }

    @Override
    public int getSleepEndHour() {
        SharedPreferences prefs = context.getSharedPreferences(SLEEP_PREFS, Context.MODE_PRIVATE);
        return prefs.getInt(KEY_SLEEP_END_HOUR, 6); // Default: 6 AM
    }

    @Override
    public int getSleepEndMinute() {
        SharedPreferences prefs = context.getSharedPreferences(SLEEP_PREFS, Context.MODE_PRIVATE);
        return prefs.getInt(KEY_SLEEP_END_MINUTE, 0);
    }
}