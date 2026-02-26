package org.ojrandom.paiesque.data;

import android.content.Context;

import org.ojrandom.paiesque.logging.AppLogger;

import java.time.LocalDate;
import java.time.LocalTime;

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

    // ========== GLOBAL PROFILE SETTINGS ==========

    public synchronized int getAge() {
        return getIntSetting(AppConstants.Settings.KEY_GLOBAL_AGE, 40);
    }

    public synchronized void setAge(int age) {
        setIntSetting(AppConstants.Settings.KEY_GLOBAL_AGE, age,
                AppConstants.SettingsCategories.GLOBAL);
        markSettingsAsChanged();
    }

    public synchronized String getGender() {
        return getStringSetting(AppConstants.Settings.KEY_GLOBAL_GENDER, "male",
                AppConstants.SettingsCategories.GLOBAL);
    }

    public synchronized void setGender(String gender) {
        setStringSetting(AppConstants.Settings.KEY_GLOBAL_GENDER, gender,
                AppConstants.SettingsCategories.GLOBAL);
        markSettingsAsChanged();
    }

    public synchronized int getFitnessLevel() {
        return getIntSetting(AppConstants.Settings.KEY_GLOBAL_FITNESS, 33); // Default Recreational
    }

    public synchronized void setFitnessLevel(int fitness) {
        setIntSetting(AppConstants.Settings.KEY_GLOBAL_FITNESS, fitness,
                AppConstants.SettingsCategories.GLOBAL);
        markSettingsAsChanged();
    }

    public synchronized String getFitnessLevelName() {
        int fitness = getFitnessLevel();
        if (fitness < 25) return "Untrained";
        if (fitness < 50) return "Recreational";
        if (fitness < 75) return "Trained";
        return "Elite";
    }

    // ========== RHR SETTINGS ==========

    public synchronized String getRhrMode() {
        return getStringSetting(AppConstants.Settings.KEY_GLOBAL_RHR_MODE, "manual",
                AppConstants.SettingsCategories.GLOBAL);
    }

    public synchronized void setRhrMode(String mode) {
        setStringSetting(AppConstants.Settings.KEY_GLOBAL_RHR_MODE, mode,
                AppConstants.SettingsCategories.GLOBAL);
        markSettingsAsChanged();
    }

    /**
     * Get the effective RHR value (either manual or app-calculated)
     */
    public synchronized int getEffectiveRHR() {
        String mode = getRhrMode();
        if ("app_calculated".equals(mode)) {
            // Get app-calculated average from sleep hours
            int calculated = getAppCalculatedRHR();
            if (calculated > 0) {
                return calculated;
            }
            // Fall back to manual if no data
        }
        return getManualRHR();
    }

    /**
     * Get manually set RHR value
     */
    public synchronized int getManualRHR() {
        int value = getIntSetting(AppConstants.Settings.KEY_RHR, 60);
        // Clamp to valid range (35-85)
        return Math.max(35, Math.min(85, value));
    }

    public synchronized void setManualRHR(int rhr) {
        setIntSetting(AppConstants.Settings.KEY_RHR, rhr,
                AppConstants.SettingsCategories.GLOBAL);
        markSettingsAsChanged();
    }

    /**
     * Calculate average RHR from sleep hours (last 7 days)
     */
    private int getAppCalculatedRHR() {
        try {
            // Get sleep times
            LocalTime sleepStart = LocalTime.of(getSleepStartHour(), getSleepStartMinute());
            LocalTime sleepEnd = LocalTime.of(getSleepEndHour(), getSleepEndMinute());

            // This would call a method in RHRService or DataManager
            // For now, return 0 to indicate no data
            return 0;
        } catch (Exception e) {
            AppLogger.e(TAG, "Error calculating app RHR", e);
            return 0;
        }
    }

    // ========== HRMAX SETTINGS ==========

    public synchronized String getHrmaxMode() {
        return getStringSetting(AppConstants.Settings.KEY_GLOBAL_HRMAX_MODE, "shargal",
                AppConstants.SettingsCategories.GLOBAL);
    }

    public synchronized void setHrmaxMode(String mode) {
        setStringSetting(AppConstants.Settings.KEY_GLOBAL_HRMAX_MODE, mode,
                AppConstants.SettingsCategories.GLOBAL);
        markSettingsAsChanged();
    }

    public synchronized int getManualHrmax() {
        int value = getIntSetting(AppConstants.Settings.KEY_GLOBAL_HRMAX_MANUAL_VALUE,
                calculateDefaultHrmax());
        // Clamp to valid range (120-210)
        return Math.max(120, Math.min(210, value));
    }

    public synchronized void setManualHrmax(int hrmax) {
        setIntSetting(AppConstants.Settings.KEY_GLOBAL_HRMAX_MANUAL_VALUE, hrmax,
                AppConstants.SettingsCategories.GLOBAL);
        markSettingsAsChanged();
    }

    /**
     * Get the effective HRmax based on selected mode
     */
    public synchronized int getEffectiveHrmax() {
        String mode = getHrmaxMode();
        int age = getAge();
        String gender = getGender();

        int value;
        switch (mode) {
            case "manual":
                value = getManualHrmax();
                break;
            case "tanaka":
                value = (int) Math.round(AppConstants.ScientificRanges.TANAKA_INTERCEPT -
                        AppConstants.ScientificRanges.TANAKA_SLOPE * age);
                break;
            case "hunt":
                value = (int) Math.round(AppConstants.ScientificRanges.HUNT_INTERCEPT -
                        AppConstants.ScientificRanges.HUNT_SLOPE * age);
                break;
            case "fox":
                value = 220 - age;
                break;
            case "shargal":
            default:
                if ("female".equals(gender)) {
                    value = (int) Math.round(AppConstants.ScientificRanges.SHARGAL_FEMALE_INTERCEPT -
                            AppConstants.ScientificRanges.SHARGAL_FEMALE_SLOPE * age);
                } else {
                    value = (int) Math.round(AppConstants.ScientificRanges.SHARGAL_MALE_INTERCEPT -
                            AppConstants.ScientificRanges.SHARGAL_MALE_SLOPE * age);
                }
                break;
        }
        // Clamp to valid range (120-210)
        return Math.max(120, Math.min(210, value));
    }

    /**
     * Calculate default HRmax based on age, gender, and fitness
     */
    private int calculateDefaultHrmax() {
        int age = getAge();
        String gender = getGender();

        int value;
        if ("female".equals(gender)) {
            value = (int) Math.round(AppConstants.ScientificRanges.SHARGAL_FEMALE_INTERCEPT -
                    AppConstants.ScientificRanges.SHARGAL_FEMALE_SLOPE * age);
        } else {
            value = (int) Math.round(AppConstants.ScientificRanges.SHARGAL_MALE_INTERCEPT -
                    AppConstants.ScientificRanges.SHARGAL_MALE_SLOPE * age);
        }
        return Math.max(120, Math.min(210, value));
    }

    // ========== METHOD-SPECIFIC PARAMETERS ==========

    public synchronized double getChengBeta() {
        double value = getDoubleSetting(AppConstants.Settings.KEY_CHENG_BETA,
                getFitnessBasedChengBeta(), AppConstants.SettingsCategories.CHENG);
        // Clamp to valid range (0.04 - 0.11)
        return Math.max(AppConstants.ScientificRanges.CHENG_BETA_MIN,
                Math.min(AppConstants.ScientificRanges.CHENG_BETA_MAX, value));
    }

    public synchronized void setChengBeta(double beta) {
        setDoubleSetting(AppConstants.Settings.KEY_CHENG_BETA, beta,
                AppConstants.SettingsCategories.CHENG);
        markSettingsAsChanged();
    }

    public synchronized double getBanisterB() {
        double value = getDoubleSetting(AppConstants.Settings.KEY_BANISTER_B,
                getGenderBasedBanisterB(), AppConstants.SettingsCategories.BANISTER);
        // Clamp to valid range (1.5 - 2.5)
        return Math.max(AppConstants.ScientificRanges.BANISTER_B_MIN,
                Math.min(AppConstants.ScientificRanges.BANISTER_B_MAX, value));
    }

    public synchronized void setBanisterB(double b) {
        setDoubleSetting(AppConstants.Settings.KEY_BANISTER_B, b,
                AppConstants.SettingsCategories.BANISTER);
        markSettingsAsChanged();
    }

    public synchronized double getItrimpB() {
        double value = getDoubleSetting(AppConstants.Settings.KEY_ITRIMP_B,
                getFitnessBasedItrimpB(), AppConstants.SettingsCategories.ITRIMP);
        // Clamp to valid range (1.5 - 4.0)
        return Math.max(AppConstants.ScientificRanges.ITRIMP_B_MIN,
                Math.min(AppConstants.ScientificRanges.ITRIMP_B_MAX, value));
    }

    public synchronized void setItrimpB(double b) {
        setDoubleSetting(AppConstants.Settings.KEY_ITRIMP_B, b,
                AppConstants.SettingsCategories.ITRIMP);
        markSettingsAsChanged();
    }

    public synchronized double getPaiCalibration() {
        double value = getDoubleSetting(AppConstants.Settings.KEY_PAI_CALIBRATION,
                0.3, // Fixed default
                AppConstants.SettingsCategories.PAI);
        // Clamp to valid range (0.1 - 0.5)
        double clamped = Math.max(AppConstants.ScientificRanges.PAI_CALIBRATION_MIN,
                Math.min(AppConstants.ScientificRanges.PAI_CALIBRATION_MAX, value));

        // If value was clamped, save it back to database
        if (Math.abs(clamped - value) > 0.001) {
            setPaiCalibration(clamped);
        }
        return clamped;
    }

    public synchronized void setPaiCalibration(double calibration) {
        setDoubleSetting(AppConstants.Settings.KEY_PAI_CALIBRATION, calibration,
                AppConstants.SettingsCategories.PAI);
        markSettingsAsChanged();
    }

    // ========== NEW: POLARIZED TARGETS ==========

    public synchronized double getPolarizedTargetLow() {
        return getDoubleSetting(AppConstants.Settings.KEY_POLARIZED_TARGET_LOW,
                AppConstants.ScientificRanges.POLARIZED_TARGET_LOW_DEFAULT,
                AppConstants.SettingsCategories.GLOBAL);
    }

    public synchronized void setPolarizedTargetLow(double target) {
        setDoubleSetting(AppConstants.Settings.KEY_POLARIZED_TARGET_LOW, target,
                AppConstants.SettingsCategories.GLOBAL);
        markSettingsAsChanged();
    }

    public synchronized double getPolarizedTargetModerate() {
        return getDoubleSetting(AppConstants.Settings.KEY_POLARIZED_TARGET_MODERATE,
                AppConstants.ScientificRanges.POLARIZED_TARGET_MODERATE_DEFAULT,
                AppConstants.SettingsCategories.GLOBAL);
    }

    public synchronized void setPolarizedTargetModerate(double target) {
        setDoubleSetting(AppConstants.Settings.KEY_POLARIZED_TARGET_MODERATE, target,
                AppConstants.SettingsCategories.GLOBAL);
        markSettingsAsChanged();
    }

    public synchronized double getPolarizedTargetHigh() {
        return getDoubleSetting(AppConstants.Settings.KEY_POLARIZED_TARGET_HIGH,
                AppConstants.ScientificRanges.POLARIZED_TARGET_HIGH_DEFAULT,
                AppConstants.SettingsCategories.GLOBAL);
    }

    public synchronized void setPolarizedTargetHigh(double target) {
        setDoubleSetting(AppConstants.Settings.KEY_POLARIZED_TARGET_HIGH, target,
                AppConstants.SettingsCategories.GLOBAL);
        markSettingsAsChanged();
    }



    // ========== EWMA ACWR PARAMETERS ==========

    public synchronized int getAcwrAcuteWindow() {
        return getIntSetting(AppConstants.Settings.KEY_ACWR_ACUTE_WINDOW,
                AppConstants.ScientificRanges.ACWR_ACUTE_WINDOW_DEFAULT);
    }

    public synchronized void setAcwrAcuteWindow(int days) {
        setIntSetting(AppConstants.Settings.KEY_ACWR_ACUTE_WINDOW, days,
                AppConstants.SettingsCategories.ACWR);
        markSettingsAsChanged();
    }

    public synchronized int getAcwrChronicWindow() {
        return getIntSetting(AppConstants.Settings.KEY_ACWR_CHRONIC_WINDOW,
                AppConstants.ScientificRanges.ACWR_CHRONIC_WINDOW_DEFAULT);
    }

    public synchronized void setAcwrChronicWindow(int days) {
        setIntSetting(AppConstants.Settings.KEY_ACWR_CHRONIC_WINDOW, days,
                AppConstants.SettingsCategories.ACWR);
        markSettingsAsChanged();
    }

    public synchronized String getAcwrCouplingMode() {
        return getStringSetting(AppConstants.Settings.KEY_ACWR_COUPLING_MODE,
                AppConstants.ScientificRanges.ACWR_COUPLING_MODE_DEFAULT,
                AppConstants.SettingsCategories.ACWR);
    }

    public synchronized void setAcwrCouplingMode(String mode) {
        setStringSetting(AppConstants.Settings.KEY_ACWR_COUPLING_MODE, mode,
                AppConstants.SettingsCategories.ACWR);
        markSettingsAsChanged();
    }

    // Helper to check if using uncoupled mode
    public synchronized boolean isAcwrUncoupled() {
        return "uncoupled".equals(getAcwrCouplingMode());
    }

    // ========== FITNESS-BASED DEFAULTS (now public) ==========

    public synchronized double getFitnessBasedChengBeta() {
        int fitness = getFitnessLevel();
        if (fitness < 25) return AppConstants.ScientificRanges.CHENG_BETA_UNTRAINED;
        if (fitness < 50) return AppConstants.ScientificRanges.CHENG_BETA_RECREATIONAL;
        if (fitness < 75) return AppConstants.ScientificRanges.CHENG_BETA_TRAINED;
        return AppConstants.ScientificRanges.CHENG_BETA_ELITE;
    }

    public synchronized double getGenderBasedBanisterB() {
        return "female".equals(getGender()) ?
                AppConstants.ScientificRanges.BANISTER_B_FEMALE :
                AppConstants.ScientificRanges.BANISTER_B_MALE;
    }

    public synchronized double getFitnessBasedItrimpB() {
        int fitness = getFitnessLevel();
        double value = 1.5 + (fitness / 100.0) * 1.7;
        // Clamp to valid range
        return Math.max(AppConstants.ScientificRanges.ITRIMP_B_MIN,
                Math.min(AppConstants.ScientificRanges.ITRIMP_B_MAX, value));
    }

    /**
     * Reset all method parameters to fitness-based defaults
     */
    public synchronized void resetToFitnessDefaults() {
        setChengBeta(getFitnessBasedChengBeta());
        setBanisterB(getGenderBasedBanisterB());
        setItrimpB(getFitnessBasedItrimpB());
        // PAI calibration is NOT reset - it stays as user-set value
        AppLogger.d(TAG, "Reset method parameters to fitness-based defaults (PAI unchanged)");
    }

    // ========== DEVICE SELECTION ==========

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

    // ========== SLEEP SETTINGS ==========

    public synchronized int getSleepStartHour() {
        return getIntSetting(AppConstants.SleepSettings.KEY_SLEEP_START + "_hour", 22);
    }

    public synchronized int getSleepStartMinute() {
        return getIntSetting(AppConstants.SleepSettings.KEY_SLEEP_START + "_minute", 0);
    }

    public synchronized int getSleepEndHour() {
        return getIntSetting(AppConstants.SleepSettings.KEY_SLEEP_END + "_hour", 6);
    }

    public synchronized int getSleepEndMinute() {
        return getIntSetting(AppConstants.SleepSettings.KEY_SLEEP_END + "_minute", 0);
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

    // ========== SETTINGS CHANGED FLAGS ==========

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

    // ========== CHART PREFERENCES ==========

    public synchronized int getTrimpMethod() {
        return getIntSetting(AppConstants.ChartPreferences.KEY_TRIMP_METHOD,
                AppConstants.ChartPreferences.DEFAULT_TRIMP_METHOD);
    }

    public synchronized void setTrimpMethod(int methodId) {
        setIntSetting(AppConstants.ChartPreferences.KEY_TRIMP_METHOD, methodId,
                AppConstants.SettingsCategories.GENERAL);
    }

    public synchronized int getDateRangeStart() {
        return getIntSetting(AppConstants.ChartPreferences.KEY_DATE_RANGE_START, 0);
    }

    public synchronized void setDateRangeStart(int date) {
        setIntSetting(AppConstants.ChartPreferences.KEY_DATE_RANGE_START, date,
                AppConstants.SettingsCategories.GENERAL);
    }

    public synchronized int getDateRangeEnd() {
        int value = getIntSetting(AppConstants.ChartPreferences.KEY_DATE_RANGE_END, 0);
        AppLogger.d(TAG, "getDateRangeEnd() called - returning: " + value +
                (value == 0 ? " (TODAY)" : " (" + value + ")"));
        return value;
    }

    public synchronized void setDateRangeEnd(int date) {
        // Get stack trace to see who's calling this
        StackTraceElement[] stackTrace = Thread.currentThread().getStackTrace();
        StringBuilder sb = new StringBuilder();
        sb.append("setDateRangeEnd() called with: ").append(date);
        if (date == 0) {
            sb.append(" (TODAY)");
        }
        sb.append("\nCall stack:");

        // Log the call stack (skip first 3 elements which are Thread.getStackTrace, this method, and the caller's caller)
        for (int i = 3; i < Math.min(stackTrace.length, 10); i++) {
            sb.append("\n  at ").append(stackTrace[i].getClassName())
                    .append(".").append(stackTrace[i].getMethodName())
                    .append("(").append(stackTrace[i].getFileName())
                    .append(":").append(stackTrace[i].getLineNumber()).append(")");
        }

        AppLogger.d(TAG, sb.toString());

        setIntSetting(AppConstants.ChartPreferences.KEY_DATE_RANGE_END, date,
                AppConstants.SettingsCategories.GENERAL);
    }

    public synchronized boolean getLayerTrimp() {
        return getBooleanSetting(AppConstants.ChartPreferences.KEY_LAYER_TRIMP,
                AppConstants.ChartPreferences.DEFAULT_LAYER_TRIMP,
                AppConstants.SettingsCategories.GENERAL);
    }

    public synchronized void setLayerTrimp(boolean enabled) {
        setBooleanSetting(AppConstants.ChartPreferences.KEY_LAYER_TRIMP, enabled,
                AppConstants.SettingsCategories.GENERAL);
    }

    public synchronized boolean getLayerAcwrPol() {
        return getBooleanSetting(AppConstants.ChartPreferences.KEY_LAYER_ACWR_POL,
                AppConstants.ChartPreferences.DEFAULT_LAYER_ACWR_POL,
                AppConstants.SettingsCategories.GENERAL);
    }

    public synchronized void setLayerAcwrPol(boolean enabled) {
        setBooleanSetting(AppConstants.ChartPreferences.KEY_LAYER_ACWR_POL, enabled,
                AppConstants.SettingsCategories.GENERAL);
    }

    public synchronized boolean getLayer7day() {
        return getBooleanSetting(AppConstants.ChartPreferences.KEY_LAYER_7DAY,
                AppConstants.ChartPreferences.DEFAULT_LAYER_7DAY,
                AppConstants.SettingsCategories.GENERAL);
    }

    public synchronized void setLayer7day(boolean enabled) {
        setBooleanSetting(AppConstants.ChartPreferences.KEY_LAYER_7DAY, enabled,
                AppConstants.SettingsCategories.GENERAL);
    }

    public synchronized boolean getLayerRhr() {
        return getBooleanSetting(AppConstants.ChartPreferences.KEY_LAYER_RHR,
                AppConstants.ChartPreferences.DEFAULT_LAYER_RHR,
                AppConstants.SettingsCategories.GENERAL);
    }

    public synchronized void setLayerRhr(boolean enabled) {
        setBooleanSetting(AppConstants.ChartPreferences.KEY_LAYER_RHR, enabled,
                AppConstants.SettingsCategories.GENERAL);
    }

    public synchronized boolean getLayerHrv() {
        return getBooleanSetting(AppConstants.ChartPreferences.KEY_LAYER_HRV,
                AppConstants.ChartPreferences.DEFAULT_LAYER_HRV,
                AppConstants.SettingsCategories.GENERAL);
    }

    public synchronized void setLayerHrv(boolean enabled) {
        setBooleanSetting(AppConstants.ChartPreferences.KEY_LAYER_HRV, enabled,
                AppConstants.SettingsCategories.GENERAL);
    }

    public synchronized boolean getShowPaiTimeLine() {
        return getBooleanSetting(AppConstants.ChartPreferences.KEY_SHOW_PAI_TIME_LINE,
                AppConstants.ChartPreferences.DEFAULT_SHOW_PAI_TIME_LINE,
                AppConstants.SettingsCategories.GENERAL);
    }

    public synchronized void setShowPaiTimeLine(boolean show) {
        setBooleanSetting(AppConstants.ChartPreferences.KEY_SHOW_PAI_TIME_LINE, show,
                AppConstants.SettingsCategories.GENERAL);
    }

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

    public synchronized void setChartZoomFactor(float zoomFactor) {
        if (zoomFactor < AppConstants.ChartPreferences.MIN_ZOOM_FACTOR) {
            zoomFactor = AppConstants.ChartPreferences.MIN_ZOOM_FACTOR;
        }
        if (zoomFactor > AppConstants.ChartPreferences.MAX_ZOOM_FACTOR) {
            zoomFactor = AppConstants.ChartPreferences.MAX_ZOOM_FACTOR;
        }
        setStringSetting(AppConstants.ChartPreferences.KEY_CHART_ZOOM_FACTOR,
                String.valueOf(zoomFactor),
                AppConstants.SettingsCategories.GENERAL);
    }

    // ========== GENERIC DATABASE METHODS ==========

    private int getIntSetting(String key, int defaultValue) {
        try {
            String value = dbManager.getSetting(key);
            if (value != null) {
                value = value.trim();
                if (!value.isEmpty()) {
                    try {
                        return Integer.parseInt(value);
                    } catch (NumberFormatException e) {
                        AppLogger.w(TAG, "Invalid integer format for setting " + key + ": " + value);
                    }
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error reading int setting: " + key, e);
        }
        return defaultValue;
    }

    private double getDoubleSetting(String key, double defaultValue, String category) {
        try {
            String value = dbManager.getSetting(key);
            if (value != null) {
                value = value.trim();
                if (!value.isEmpty()) {
                    try {
                        return Double.parseDouble(value);
                    } catch (NumberFormatException e) {
                        AppLogger.w(TAG, "Invalid double format for setting " + key + ": " + value);
                    }
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error reading double setting: " + key, e);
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

    // PUBLIC CONVENIENCE METHODS (2 parameters)
    public synchronized void setIntSetting(String key, int value) {
        setIntSetting(key, value, AppConstants.SettingsCategories.GENERAL);
    }

    public synchronized void setStringSetting(String key, String value) {
        setStringSetting(key, value, AppConstants.SettingsCategories.GENERAL);
    }

    public synchronized String getStringSetting(String key, String defaultValue) {
        return getStringSetting(key, defaultValue, AppConstants.SettingsCategories.GENERAL);
    }

    // PRIVATE IMPLEMENTATION METHODS (3 parameters)
    private void setIntSetting(String key, int value, String category) {
        dbManager.setSetting(key, String.valueOf(value),
                AppConstants.SettingTypes.INT, category);
    }

    private void setDoubleSetting(String key, double value, String category) {
        dbManager.setSetting(key, String.valueOf(value),
                AppConstants.SettingTypes.FLOAT, category);
    }

    public synchronized void setStringSetting(String key, String value, String category) {
        dbManager.setSetting(key, value, AppConstants.SettingTypes.STRING, category);
    }

    private void setBooleanSetting(String key, boolean value, String category) {
        dbManager.setSetting(key, String.valueOf(value),
                AppConstants.SettingTypes.BOOLEAN, category);
    }

    // ========== LEGACY METHODS (kept for backward compatibility) ==========

    public synchronized int getRHR() {
        return getEffectiveRHR();
    }

    public synchronized void setRHR(int rhr) {
        setManualRHR(rhr);
    }

    public synchronized int getMaxHR() {
        return getEffectiveHrmax();
    }

    public synchronized void setMaxHR(int maxHR) {
        setManualHrmax(maxHR);
    }

    public synchronized boolean isManualRHR() {
        return "manual".equals(getRhrMode());
    }

    public synchronized void setManualRHR(boolean manual) {
        setRhrMode(manual ? "manual" : "app_calculated");
    }

    public synchronized String getMaxHrMode() {
        return getHrmaxMode();
    }

    public synchronized void setMaxHrMode(String mode) {
        setHrmaxMode(mode);
    }

    // ========== LT-TRIMP SPECIFIC ==========

    public synchronized double getHrLt() {
        double value = getDoubleSetting("hr_lt",
                calculateFitnessBasedHrLt(),
                AppConstants.SettingsCategories.LT_TRIMP);
        return Math.round(value); // Round to nearest integer
    }

    public synchronized void setHrLt(double hrLt) {
        setDoubleSetting("hr_lt", hrLt, AppConstants.SettingsCategories.LT_TRIMP);
        markSettingsAsChanged();
    }

    // ========== PAI SETTINGS ==========

    public synchronized String getPaiMethod() {
        return getStringSetting("pai_method", "lttrimp", AppConstants.SettingsCategories.PAI);
    }

    public synchronized void setPaiMethod(String method) {
        setStringSetting("pai_method", method, AppConstants.SettingsCategories.PAI);
        markSettingsAsChanged();
    }

    private double calculateFitnessBasedHrLt() {
        int fitness = getFitnessLevel();
        int hrMax = getEffectiveHrmax();

        double ltPercent;
        if (fitness < 25) ltPercent = 0.70;      // Untrained
        else if (fitness < 50) ltPercent = 0.78; // Recreational
        else if (fitness < 75) ltPercent = 0.85; // Trained
        else ltPercent = 0.91;                    // Elite

        return hrMax * ltPercent;
    }

    // ========== PAI CALIBRATION (METHOD-SPECIFIC) ==========

    public synchronized double getPaiCalibrationLtTrimp() {
        double value = getDoubleSetting(AppConstants.Settings.KEY_PAI_CALIBRATION_LTTRIMP,
                AppConstants.ScientificRanges.PAI_CALIBRATION_LTTRIMP_DEFAULT,
                AppConstants.SettingsCategories.PAI);
        // Clamp to valid range (0.1 - 0.75)
        return Math.max(AppConstants.ScientificRanges.PAI_CALIBRATION_MIN,
                Math.min(AppConstants.ScientificRanges.PAI_CALIBRATION_MAX, value));
    }

    public synchronized void setPaiCalibrationLtTrimp(double calibration) {
        setDoubleSetting(AppConstants.Settings.KEY_PAI_CALIBRATION_LTTRIMP, calibration,
                AppConstants.SettingsCategories.PAI);
        markSettingsAsChanged();
    }

    public synchronized double getPaiCalibrationBanister() {
        double value = getDoubleSetting(AppConstants.Settings.KEY_PAI_CALIBRATION_BANISTER,
                AppConstants.ScientificRanges.PAI_CALIBRATION_BANISTER_DEFAULT,
                AppConstants.SettingsCategories.PAI);
        return Math.max(AppConstants.ScientificRanges.PAI_CALIBRATION_MIN,
                Math.min(AppConstants.ScientificRanges.PAI_CALIBRATION_MAX, value));
    }

    public synchronized void setPaiCalibrationBanister(double calibration) {
        setDoubleSetting(AppConstants.Settings.KEY_PAI_CALIBRATION_BANISTER, calibration,
                AppConstants.SettingsCategories.PAI);
        markSettingsAsChanged();
    }

    public synchronized double getPaiCalibrationItrimp() {
        double value = getDoubleSetting(AppConstants.Settings.KEY_PAI_CALIBRATION_ITRIMP,
                AppConstants.ScientificRanges.PAI_CALIBRATION_ITRIMP_DEFAULT,
                AppConstants.SettingsCategories.PAI);
        return Math.max(AppConstants.ScientificRanges.PAI_CALIBRATION_MIN,
                Math.min(AppConstants.ScientificRanges.PAI_CALIBRATION_MAX, value));
    }

    public synchronized void setPaiCalibrationItrimp(double calibration) {
        setDoubleSetting(AppConstants.Settings.KEY_PAI_CALIBRATION_ITRIMP, calibration,
                AppConstants.SettingsCategories.PAI);
        markSettingsAsChanged();
    }
}