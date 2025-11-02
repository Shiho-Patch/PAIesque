package org.ojrandom.paiesque.repositories;

import android.content.Context;
import android.content.SharedPreferences;

public class SharedPreferencesRepository implements PreferencesRepository {
    private final SharedPreferences prefs;

    public SharedPreferencesRepository(Context context) {
        this.prefs = context.getSharedPreferences("db_prefs", Context.MODE_PRIVATE);
    }

    @Override
    public long getLastModifiedTime() {
        return prefs.getLong("last_modified", 0);
    }

    @Override
    public void setLastModifiedTime(long time) {
        prefs.edit().putLong("last_modified", time).apply();
    }
}