package org.ojrandom.paiesque.data;

import android.content.Context;

import org.ojrandom.paiesque.logging.AppLogger;

public class SettingsManager {
    private static final String TAG = "SettingsManager";
    private final Context context;
    private final PaiesqueDBManager dbManager;

    public SettingsManager(Context context, PaiesqueDBManager dbManager) {
        this.context = context;
        this.dbManager = dbManager;
    }

    // ========== FIRST-RUN FLAG ==========

    public synchronized boolean isFirstRunComplete() {
        return getBooleanSetting(AppConstants.Settings.KEY_FIRST_RUN_COMPLETE, false,
                AppConstants.SettingsCategories.GENERAL);
    }

    public synchronized void setFirstRunComplete() {
        setBooleanSetting(AppConstants.Settings.KEY_FIRST_RUN_COMPLETE, true,
                AppConstants.SettingsCategories.GENERAL);
        AppLogger.d(TAG, "First-run marked as complete");
    }

    public synchronized void resetFirstRun() {
        setBooleanSetting(AppConstants.Settings.KEY_FIRST_RUN_COMPLETE, false,
                AppConstants.SettingsCategories.GENERAL);
        AppLogger.d(TAG, "First-run flag reset");
    }

    // Device Selection Methods
    public synchronized String getDeviceSelection() {
        return getStringSetting(AppConstants.Settings.KEY_DEVICE_SELECTION, null,
                AppConstants.SettingsCategories.GENERAL);
    }

    public Context getContext() {
        return context;
    }

    public synchronized void setDeviceSelection(String deviceId) {
        setStringSetting(AppConstants.Settings.KEY_DEVICE_SELECTION, deviceId,
                AppConstants.SettingsCategories.GENERAL);
    }

    public synchronized int getSelectedDeviceId() {
        return getIntSetting(AppConstants.Columns.DEVICE_ID, -1
        );
    }

    public synchronized void setSelectedDeviceId(int deviceId) {
        setIntSetting(AppConstants.Columns.DEVICE_ID, deviceId,
                AppConstants.SettingsCategories.GENERAL);
    }

    // Sleep Settings Methods
    public synchronized int getSleepStartHour() {
        return getIntSetting(AppConstants.SleepSettings.KEY_SLEEP_START + "_hour", 0
        );
    }

    public synchronized int getSleepStartMinute() {
        return getIntSetting(AppConstants.SleepSettings.KEY_SLEEP_START + "_minute", 0
        );
    }

    public synchronized int getSleepEndHour() {
        return getIntSetting(AppConstants.SleepSettings.KEY_SLEEP_END + "_hour", 6
        );
    }

    public synchronized int getSleepEndMinute() {
        return getIntSetting(AppConstants.SleepSettings.KEY_SLEEP_END + "_minute", 0
        );
    }

    public synchronized void setSleepTimes(int startHour, int startMinute, int endHour, int endMinute) {
        setIntSetting(AppConstants.SleepSettings.KEY_SLEEP_START + "_hour", startHour,
                AppConstants.SettingsCategories.SLEEP);
        setIntSetting(AppConstants.SleepSettings.KEY_SLEEP_START + "_minute", startMinute,
                AppConstants.SettingsCategories.SLEEP);
        setIntSetting(AppConstants.SleepSettings.KEY_SLEEP_END + "_hour", endHour,
                AppConstants.SettingsCategories.SLEEP);
        setIntSetting(AppConstants.SleepSettings.KEY_SLEEP_END + "_minute", endMinute,
                AppConstants.SettingsCategories.SLEEP);
        markSleepSettingsAsChanged();
    }

    // Overloaded method for string format compatibility
    public synchronized void setSleepTimes(String sleepStart, String sleepEnd) {
        int startHour = parseHourFromTimeString(sleepStart);
        int startMinute = parseMinuteFromTimeString(sleepStart);
        int endHour = parseHourFromTimeString(sleepEnd);
        int endMinute = parseMinuteFromTimeString(sleepEnd);

        setSleepTimes(startHour, startMinute, endHour, endMinute);
    }

    // PAI Settings Methods
    public synchronized int getRHR() {
        return getIntSetting(AppConstants.Settings.KEY_RHR, 0
        );
    }

    public synchronized void setRHR(int rhr) {
        setIntSetting(AppConstants.Settings.KEY_RHR, rhr,
                AppConstants.SettingsCategories.PAI);
        markSettingsAsChanged();
    }

    public synchronized int getMaxHR() {
        return getIntSetting(AppConstants.Settings.KEY_MAX_HR, 0
        );
    }

    public synchronized void setMaxHR(int maxHR) {
        setIntSetting(AppConstants.Settings.KEY_MAX_HR, maxHR,
                AppConstants.SettingsCategories.PAI);
        markSettingsAsChanged();
    }

    public synchronized boolean isManualMaxHR() {
        return getBooleanSetting("manual_max_hr", false,
                AppConstants.SettingsCategories.PAI);
    }

    public synchronized void setManualMaxHR(boolean manualMaxHR) {
        setBooleanSetting("manual_max_hr", manualMaxHR,
                AppConstants.SettingsCategories.PAI);
    }

    public synchronized int getAge() {
        return getIntSetting("age", 0);
    }

    public synchronized void setAge(int age) {
        setIntSetting("age", age, AppConstants.SettingsCategories.PAI);
    }

    public synchronized String getGender() {
        return getStringSetting("gender", "male", AppConstants.SettingsCategories.PAI);
    }

    public synchronized void setGender(String gender) {
        setStringSetting("gender", gender, AppConstants.SettingsCategories.PAI);
    }

    public synchronized String getMaxHRFormula() {
        return getStringSetting("max_hr_formula", "standard", AppConstants.SettingsCategories.PAI);
    }

    public synchronized void setMaxHRFormula(String formula) {
        setStringSetting("max_hr_formula", formula, AppConstants.SettingsCategories.PAI);
    }

    // Settings Changed Flags
    public synchronized boolean hasSettingsChanged() {
        return getBooleanSetting(AppConstants.Settings.KEY_SETTINGS_CHANGED, false,
                AppConstants.SettingsCategories.GENERAL);
    }

    public synchronized void markSettingsAsChanged() {
        setBooleanSetting(AppConstants.Settings.KEY_SETTINGS_CHANGED, true,
                AppConstants.SettingsCategories.GENERAL);
    }

    public synchronized void markSettingsAsProcessed() {
        setBooleanSetting(AppConstants.Settings.KEY_SETTINGS_CHANGED, false,
                AppConstants.SettingsCategories.GENERAL);
    }

    public synchronized boolean hasSleepSettingsChanged() {
        return getBooleanSetting(AppConstants.SleepSettings.KEY_SLEEP_SETTINGS_CHANGED, false,
                AppConstants.SettingsCategories.GENERAL);
    }

    public synchronized void markSleepSettingsAsChanged() {
        setBooleanSetting(AppConstants.SleepSettings.KEY_SLEEP_SETTINGS_CHANGED, true,
                AppConstants.SettingsCategories.GENERAL);
    }

    public synchronized void markSleepSettingsAsProcessed() {
        setBooleanSetting(AppConstants.SleepSettings.KEY_SLEEP_SETTINGS_CHANGED, false,
                AppConstants.SettingsCategories.GENERAL);
    }

    // ========== NEW CHART PREFERENCES ==========

    /**
     * Get the currently selected TRIMP method for charts
     * @return method ID (1=Cheng, 2=Banister, 3=iTRIMP, 4=PAI)
     */
    public synchronized int getTrimpMethod() {
        return getIntSetting(AppConstants.ChartPreferences.KEY_TRIMP_METHOD,
                AppConstants.ChartPreferences.DEFAULT_TRIMP_METHOD);
    }

    /**
     * Set the TRIMP method for charts
     * @param methodId method ID (1=Cheng, 2=Banister, 3=iTRIMP, 4=PAI)
     */
    public synchronized void setTrimpMethod(int methodId) {
        setIntSetting(AppConstants.ChartPreferences.KEY_TRIMP_METHOD, methodId,
                AppConstants.SettingsCategories.GENERAL);
        AppLogger.d(TAG, "Saved TRIMP method preference: " + methodId);
    }

    /**
     * Get the start date for chart range (YYYYMMDD format)
     * @return date as integer (YYYYMMDD) or 0 if not set
     */
    public synchronized int getDateRangeStart() {
        return getIntSetting(AppConstants.ChartPreferences.KEY_DATE_RANGE_START, 0);
    }

    /**
     * Set the start date for chart range
     * @param date YYYYMMDD format
     */
    public synchronized void setDateRangeStart(int date) {
        setIntSetting(AppConstants.ChartPreferences.KEY_DATE_RANGE_START, date,
                AppConstants.SettingsCategories.GENERAL);
        AppLogger.d(TAG, "Saved date range start: " + date);
    }

    /**
     * Get the end date for chart range (YYYYMMDD format)
     * @return date as integer (YYYYMMDD) or 0 if not set
     */
    public synchronized int getDateRangeEnd() {
        return getIntSetting(AppConstants.ChartPreferences.KEY_DATE_RANGE_END, 0);
    }

    /**
     * Set the end date for chart range
     * @param date YYYYMMDD format
     */
    public synchronized void setDateRangeEnd(int date) {
        setIntSetting(AppConstants.ChartPreferences.KEY_DATE_RANGE_END, date,
                AppConstants.SettingsCategories.GENERAL);
        AppLogger.d(TAG, "Saved date range end: " + date);
    }

    /**
     * Clear all chart preferences (reset to defaults)
     */
    public synchronized void clearChartPreferences() {
        setTrimpMethod(AppConstants.ChartPreferences.DEFAULT_TRIMP_METHOD);
        setDateRangeStart(0);
        setDateRangeEnd(0);
    }

    // ========== END NEW CHART PREFERENCES ==========

    // Generic database methods
    private int getIntSetting(String key, int defaultValue) {
        try {
            String value = dbManager.getSetting(key);
            if (value != null) {
                // validation:
                value = value.trim();
                if (!value.isEmpty()) {
                    try {
                        return Integer.parseInt(value);
                    } catch (NumberFormatException e) {
                        AppLogger.w(TAG, "Invalid integer format for setting " + key + ": " + value);
                        // FALLBACK: Try to extract number from string
                        String numeric = value.replaceAll("[^0-9-]", "");
                        if (!numeric.isEmpty()) {
                            try {
                                return Integer.parseInt(numeric);
                            } catch (NumberFormatException ignored) {}
                        }
                    }
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error reading int setting: " + key, e);
        }
        return defaultValue;
    }

    private String getStringSetting(String key, String defaultValue, String category) {
        try {
            String value = dbManager.getSetting(key);
            return value != null ? value : defaultValue;
        } catch (Exception e) {
            AppLogger.e(TAG, "Error reading string setting: " + key, e);
            return defaultValue;
        }
    }

    private boolean getBooleanSetting(String key, boolean defaultValue, String category) {
        try {
            String value = dbManager.getSetting(key);
            if (value != null) {
                return Boolean.parseBoolean(value);
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error reading boolean setting: " + key, e);
        }
        return defaultValue;
    }

    // Public methods without category parameter
    public synchronized void setIntSetting(String key, int value) {
        setIntSetting(key, value, AppConstants.SettingsCategories.GENERAL);
    }

    public synchronized void setStringSetting(String key, String value) {
        setStringSetting(key, value, AppConstants.SettingsCategories.GENERAL);
    }

    public synchronized String getStringSetting(String key, String defaultValue) {
        return getStringSetting(key, defaultValue, AppConstants.SettingsCategories.GENERAL);
    }

    private void setIntSetting(String key, int value, String category) {
        dbManager.setSetting(key, String.valueOf(value),
                AppConstants.SettingTypes.INT, category);
    }

    private void setStringSetting(String key, String value, String category) {
        dbManager.setSetting(key, value, AppConstants.SettingTypes.STRING, category);
    }

    private void setBooleanSetting(String key, boolean value, String category) {
        dbManager.setSetting(key, String.valueOf(value),
                AppConstants.SettingTypes.BOOLEAN, category);
    }

    // Utility methods for time parsing
    private int parseHourFromTimeString(String timeString) {
        try {
            if (timeString != null && timeString.contains(":")) {
                String[] parts = timeString.split(":");
                return Integer.parseInt(parts[0]);
            }
        } catch (NumberFormatException e) {
            AppLogger.e(TAG, "Error parsing hour from: " + timeString, e);
        }
        return 22; // Default 10 PM
    }

    private int parseMinuteFromTimeString(String timeString) {
        try {
            if (timeString != null && timeString.contains(":")) {
                String[] parts = timeString.split(":");
                return Integer.parseInt(parts[1]);
            }
        } catch (NumberFormatException e) {
            AppLogger.e(TAG, "Error parsing minute from: " + timeString, e);
        }
        return 0;
    }

    public synchronized boolean isManualRHR() {
        return getBooleanSetting("manual_rhr", true, AppConstants.SettingsCategories.PAI);
    }

    public synchronized void setManualRHR(boolean manualRHR) {
        setBooleanSetting("manual_rhr", manualRHR, AppConstants.SettingsCategories.PAI);
    }

    public synchronized String getMaxHrMode() {
        return getStringSetting("max_hr_mode", "formula", AppConstants.SettingsCategories.PAI);
    }

    public synchronized void setMaxHrMode(String maxHrMode) {
        setStringSetting("max_hr_mode", maxHrMode, AppConstants.SettingsCategories.PAI);
    }

    /**
     * Get TRIMP layer state
     */
    public synchronized boolean getLayerTrimp() {
        return getBooleanSetting(AppConstants.ChartPreferences.KEY_LAYER_TRIMP,
                AppConstants.ChartPreferences.DEFAULT_LAYER_TRIMP,
                AppConstants.SettingsCategories.GENERAL);
    }

    /**
     * Set TRIMP layer state
     */
    public synchronized void setLayerTrimp(boolean enabled) {
        setBooleanSetting(AppConstants.ChartPreferences.KEY_LAYER_TRIMP, enabled,
                AppConstants.SettingsCategories.GENERAL);
        AppLogger.d(TAG, "Saved TRIMP layer state: " + enabled);
    }

    /**
     * Get ACWR/POLARIZED layer state
     */
    public synchronized boolean getLayerAcwrPol() {
        return getBooleanSetting(AppConstants.ChartPreferences.KEY_LAYER_ACWR_POL,
                AppConstants.ChartPreferences.DEFAULT_LAYER_ACWR_POL,
                AppConstants.SettingsCategories.GENERAL);
    }

    /**
     * Set ACWR/POLARIZED layer state
     */
    public synchronized void setLayerAcwrPol(boolean enabled) {
        setBooleanSetting(AppConstants.ChartPreferences.KEY_LAYER_ACWR_POL, enabled,
                AppConstants.SettingsCategories.GENERAL);
        AppLogger.d(TAG, "Saved ACWR/POL layer state: " + enabled);
    }

    /**
     * Get 7-day sum layer state
     */
    public synchronized boolean getLayer7day() {
        return getBooleanSetting(AppConstants.ChartPreferences.KEY_LAYER_7DAY,
                AppConstants.ChartPreferences.DEFAULT_LAYER_7DAY,
                AppConstants.SettingsCategories.GENERAL);
    }

    /**
     * Set 7-day sum layer state
     */
    public synchronized void setLayer7day(boolean enabled) {
        setBooleanSetting(AppConstants.ChartPreferences.KEY_LAYER_7DAY, enabled,
                AppConstants.SettingsCategories.GENERAL);
        AppLogger.d(TAG, "Saved 7-day sum layer state: " + enabled);
    }

    /**
     * Get RHR layer state
     */
    public synchronized boolean getLayerRhr() {
        return getBooleanSetting(AppConstants.ChartPreferences.KEY_LAYER_RHR,
                AppConstants.ChartPreferences.DEFAULT_LAYER_RHR,
                AppConstants.SettingsCategories.GENERAL);
    }

    /**
     * Set RHR layer state
     */
    public synchronized void setLayerRhr(boolean enabled) {
        setBooleanSetting(AppConstants.ChartPreferences.KEY_LAYER_RHR, enabled,
                AppConstants.SettingsCategories.GENERAL);
        AppLogger.d(TAG, "Saved RHR layer state: " + enabled);
    }

    /**
     * Get HRV layer state
     */
    public synchronized boolean getLayerHrv() {
        return getBooleanSetting(AppConstants.ChartPreferences.KEY_LAYER_HRV,
                AppConstants.ChartPreferences.DEFAULT_LAYER_HRV,
                AppConstants.SettingsCategories.GENERAL);
    }

    /**
     * Set HRV layer state
     */
    public synchronized void setLayerHrv(boolean enabled) {
        setBooleanSetting(AppConstants.ChartPreferences.KEY_LAYER_HRV, enabled,
                AppConstants.SettingsCategories.GENERAL);
        AppLogger.d(TAG, "Saved HRV layer state: " + enabled);
    }

    /**
     * Clear all layer preferences (reset to defaults)
     */
    public synchronized void clearLayerPreferences() {
        setLayerTrimp(AppConstants.ChartPreferences.DEFAULT_LAYER_TRIMP);
        setLayerAcwrPol(AppConstants.ChartPreferences.DEFAULT_LAYER_ACWR_POL);
        setLayer7day(AppConstants.ChartPreferences.DEFAULT_LAYER_7DAY);
        setLayerRhr(AppConstants.ChartPreferences.DEFAULT_LAYER_RHR);
        setLayerHrv(AppConstants.ChartPreferences.DEFAULT_LAYER_HRV);
        AppLogger.d(TAG, "Cleared all layer preferences");
    }

    /**
     * Get the chart zoom factor
     * @return zoom factor (0.6 to 1.8, default 1.0)
     */
    public synchronized float getChartZoomFactor() {
        String value = dbManager.getSetting(AppConstants.ChartPreferences.KEY_CHART_ZOOM_FACTOR);
        if (value != null) {
            try {
                return Float.parseFloat(value);
            } catch (NumberFormatException e) {
                AppLogger.e(TAG, "Error parsing zoom factor", e);
            }
        }
        return AppConstants.ChartPreferences.DEFAULT_ZOOM_FACTOR;
    }

    /**
     * Set the chart zoom factor
     * @param zoomFactor zoom factor (clamped to min/max)
     */
    public synchronized void setChartZoomFactor(float zoomFactor) {
        // Clamp to valid range
        if (zoomFactor < AppConstants.ChartPreferences.MIN_ZOOM_FACTOR) {
            zoomFactor = AppConstants.ChartPreferences.MIN_ZOOM_FACTOR;
        }
        if (zoomFactor > AppConstants.ChartPreferences.MAX_ZOOM_FACTOR) {
            zoomFactor = AppConstants.ChartPreferences.MAX_ZOOM_FACTOR;
        }

        setStringSetting(AppConstants.ChartPreferences.KEY_CHART_ZOOM_FACTOR,
                String.valueOf(zoomFactor),
                AppConstants.SettingsCategories.GENERAL);
        AppLogger.d(TAG, "Saved chart zoom factor: " + zoomFactor);
    }

    /**
     * Get whether to show PAI time correlation line
     */
    public synchronized boolean getShowPaiTimeLine() {
        return getBooleanSetting(AppConstants.ChartPreferences.KEY_SHOW_PAI_TIME_LINE,
                AppConstants.ChartPreferences.DEFAULT_SHOW_PAI_TIME_LINE,
                AppConstants.SettingsCategories.GENERAL);
    }

    /**
     * Set whether to show PAI time correlation line
     */
    public synchronized void setShowPaiTimeLine(boolean show) {
        setBooleanSetting(AppConstants.ChartPreferences.KEY_SHOW_PAI_TIME_LINE, show,
                AppConstants.SettingsCategories.GENERAL);
        AppLogger.d(TAG, "Saved PAI time line preference: " + show);
    }
}