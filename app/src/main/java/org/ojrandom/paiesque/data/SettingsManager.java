package org.ojrandom.paiesque.data;

import android.content.Context;
import android.content.SharedPreferences;

public class SettingsManager {
    private final SharedPreferences prefs;

    public SettingsManager(Context context) {
        this.prefs = context.getSharedPreferences(AppConstants.Settings.PREFS_PAI, Context.MODE_PRIVATE);
    }

    public int getRHR() {
        return prefs.getInt(AppConstants.Settings.KEY_RHR, 0);
    }

    public void setRHR(int rhr) {
        prefs.edit().putInt(AppConstants.Settings.KEY_RHR, rhr).apply();
    }

    public int getMaxHR() {
        return prefs.getInt(AppConstants.Settings.KEY_MAX_HR, 0);
    }

    public void setMaxHR(int maxHR) {
        prefs.edit().putInt(AppConstants.Settings.KEY_MAX_HR, maxHR).apply();
    }

    public boolean hasSettingsChanged() {
        return prefs.getBoolean(AppConstants.Settings.KEY_SETTINGS_CHANGED, false);
    }

    public void markSettingsAsChanged() {
        prefs.edit().putBoolean(AppConstants.Settings.KEY_SETTINGS_CHANGED, true).apply();
    }

    public void markSettingsAsProcessed() {
        prefs.edit().putBoolean(AppConstants.Settings.KEY_SETTINGS_CHANGED, false).apply();
    }

    public boolean isManualMaxHR() {
        return prefs.getBoolean("manual_max_hr", false);
    }

    public void setManualMaxHR(boolean manualMaxHR) {
        prefs.edit().putBoolean("manual_max_hr", manualMaxHR).apply();
    }

    public int getAge() {
        return prefs.getInt("age", 0);
    }

    public void setAge(int age) {
        prefs.edit().putInt("age", age).apply();
    }

    public String getGender() {
        return prefs.getString("gender", "male");
    }

    public void setGender(String gender) {
        prefs.edit().putString("gender", gender).apply();
    }

    public String getMaxHRFormula() {
        return prefs.getString("max_hr_formula", "standard");
    }

    public void setMaxHRFormula(String formula) {
        prefs.edit().putString("max_hr_formula", formula).apply();
    }
}