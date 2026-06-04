package org.ojrandom.paiesque.managers;

import android.content.Context;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.data.repositories.TimestampRepository;
import org.ojrandom.paiesque.logging.AppLogger;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class SettingsManager {
    private static final String TAG = "SettingsManager";
    private final Context context;
    private final PaiesqueDBManager dbManager;

    public SettingsManager(Context context, PaiesqueDBManager dbManager) {
        this.context = context;
        this.dbManager = dbManager;
    }

    // ========== HELPER METHODS FOR TIMESTAMP RESETS ==========

    private void resetTrimpTimestamps() {
        TimestampRepository timestampRepo = dbManager.getTimestampRepository();
        if (timestampRepo == null) {
            AppLogger.e(TAG, "Cannot reset TRIMP timestamps - repository not available");
            return;
        }
        timestampRepo.resetAllByType(AppConstants.TimestampTable.Types.TRIMP);
        AppLogger.d(TAG, "Reset all TRIMP timestamps due to settings change");
    }

    private void resetRhrHrvTimestamps() {
        TimestampRepository timestampRepo = dbManager.getTimestampRepository();
        if (timestampRepo == null) {
            AppLogger.e(TAG, "Cannot reset RHR/HRV timestamps - repository not available");
            return;
        }
        timestampRepo.resetAllByType(AppConstants.TimestampTable.Types.RHR);
        timestampRepo.resetAllByType(AppConstants.TimestampTable.Types.HRV);
        AppLogger.d(TAG, "Reset all RHR/HRV timestamps due to sleep settings change");
    }

    // ========== GLOBAL PROFILE SETTINGS ==========

    public synchronized int getAge() {
        return getIntSetting(AppConstants.Settings.KEY_GLOBAL_AGE, 40);
    }

    public synchronized void setAge(int age) {
        setIntSetting(AppConstants.Settings.KEY_GLOBAL_AGE, age,
                AppConstants.SettingsCategories.GLOBAL);
        resetTrimpTimestamps(); // Age affects TRIMP calculations
    }

    public synchronized String getGender() {
        return getStringSetting(AppConstants.Settings.KEY_GLOBAL_GENDER, "male",
                AppConstants.SettingsCategories.GLOBAL);
    }

    public synchronized void setGender(String gender) {
        setStringSetting(AppConstants.Settings.KEY_GLOBAL_GENDER, gender,
                AppConstants.SettingsCategories.GLOBAL);
        resetTrimpTimestamps(); // Gender affects TRIMP calculations
    }

    public synchronized int getFitnessLevel() {
        return getIntSetting(AppConstants.Settings.KEY_GLOBAL_FITNESS, 33);
    }

    public synchronized void setFitnessLevel(int fitness) {
        setIntSetting(AppConstants.Settings.KEY_GLOBAL_FITNESS, fitness,
                AppConstants.SettingsCategories.GLOBAL);
        resetTrimpTimestamps(); // Fitness affects TRIMP calculations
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
        resetTrimpTimestamps(); // RHR mode affects TRIMP calculations
    }

    public synchronized int getManualRHR() {
        int value = getIntSetting(AppConstants.Settings.KEY_RHR, 60);
        return Math.max(35, Math.min(85, value));
    }

    public synchronized void setManualRHR(int rhr) {
        setIntSetting(AppConstants.Settings.KEY_RHR, rhr,
                AppConstants.SettingsCategories.GLOBAL);
        resetTrimpTimestamps(); // Manual RHR affects TRIMP calculations
    }

    // ========== HRMAX SETTINGS ==========

    public synchronized String getHrmaxMode() {
        return getStringSetting(AppConstants.Settings.KEY_GLOBAL_HRMAX_MODE, "shargal",
                AppConstants.SettingsCategories.GLOBAL);
    }

    public synchronized void setHrmaxMode(String mode) {
        setStringSetting(AppConstants.Settings.KEY_GLOBAL_HRMAX_MODE, mode,
                AppConstants.SettingsCategories.GLOBAL);
        resetTrimpTimestamps(); // HRmax mode affects TRIMP calculations
    }

    public synchronized int getManualHrmax() {
        int value = getIntSetting(AppConstants.Settings.KEY_GLOBAL_HRMAX_MANUAL_VALUE,
                calculateDefaultHrmax());
        return Math.max(120, Math.min(210, value));
    }

    public synchronized void setManualHrmax(int hrmax) {
        setIntSetting(AppConstants.Settings.KEY_GLOBAL_HRMAX_MANUAL_VALUE, hrmax,
                AppConstants.SettingsCategories.GLOBAL);
        resetTrimpTimestamps(); // Manual HRmax affects TRIMP calculations
    }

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
        return Math.max(AppConstants.ScientificRanges.CHENG_BETA_MIN,
                Math.min(AppConstants.ScientificRanges.CHENG_BETA_MAX, value));
    }

    public synchronized void setChengBeta(double beta) {
        setDoubleSetting(AppConstants.Settings.KEY_CHENG_BETA, beta,
                AppConstants.SettingsCategories.CHENG);
        resetTrimpTimestamps(); // Cheng beta affects TRIMP calculations
    }

    public synchronized double getBanisterB() {
        double value = getDoubleSetting(AppConstants.Settings.KEY_BANISTER_B,
                getGenderBasedBanisterB(), AppConstants.SettingsCategories.BANISTER);
        return Math.max(AppConstants.ScientificRanges.BANISTER_B_MIN,
                Math.min(AppConstants.ScientificRanges.BANISTER_B_MAX, value));
    }

    public synchronized void setBanisterB(double b) {
        setDoubleSetting(AppConstants.Settings.KEY_BANISTER_B, b,
                AppConstants.SettingsCategories.BANISTER);
        resetTrimpTimestamps(); // Banister b affects TRIMP calculations
    }

    public synchronized double getItrimpB() {
        double value = getDoubleSetting(AppConstants.Settings.KEY_ITRIMP_B,
                getFitnessBasedItrimpB(), AppConstants.SettingsCategories.ITRIMP);
        return Math.max(AppConstants.ScientificRanges.ITRIMP_B_MIN,
                Math.min(AppConstants.ScientificRanges.ITRIMP_B_MAX, value));
    }

    public synchronized void setItrimpB(double b) {
        setDoubleSetting(AppConstants.Settings.KEY_ITRIMP_B, b,
                AppConstants.SettingsCategories.ITRIMP);
        resetTrimpTimestamps(); // iTRIMP b affects TRIMP calculations
    }

    // ========== PAI SETTINGS ==========

    public synchronized double getPaiCalibration() {
        double value = getDoubleSetting(AppConstants.Settings.KEY_PAI_CALIBRATION,
                0.3, AppConstants.SettingsCategories.PAI);
        double clamped = Math.max(AppConstants.ScientificRanges.PAI_CALIBRATION_MIN,
                Math.min(AppConstants.ScientificRanges.PAI_CALIBRATION_MAX, value));
        if (Math.abs(clamped - value) > 0.001) {
            setPaiCalibration(clamped);
        }
        return clamped;
    }

    public synchronized void setPaiCalibration(double calibration) {
        setDoubleSetting(AppConstants.Settings.KEY_PAI_CALIBRATION, calibration,
                AppConstants.SettingsCategories.PAI);
        resetTrimpTimestamps(); // PAI calibration affects TRIMP calculations
    }

    /**
     * Get the PAI base method setting
     * @return "banister", "itrimp", or "lttrimp" - defaults to "banister" if not set
     */
    public synchronized String getPaiMethod() {
        String method = getStringSetting("pai_method", null, AppConstants.SettingsCategories.PAI);

        // If no saved method, default to Banister
        if (method == null) {
            // AppLogger.d(TAG, "No saved PAI method, defaulting to Banister");
            return AppConstants.PaiMethods.BANISTER;
        }

        // Validate that the saved method is one of the expected values
        if (!AppConstants.PaiMethods.BANISTER.equals(method) &&
                !AppConstants.PaiMethods.ITRIMP.equals(method) &&
                !AppConstants.PaiMethods.LT_TRIMP.equals(method)) {
            AppLogger.w(TAG, "Invalid saved PAI method: " + method + ", defaulting to Banister");
            return AppConstants.PaiMethods.BANISTER;
        }

        return method;
    }

    /**
     * Set the PAI base method
     * @param method "banister", "itrimp", or "lttrimp"
     */
    public synchronized void setPaiMethod(String method) {
        // Validate input
        if (!AppConstants.PaiMethods.BANISTER.equals(method) &&
                !AppConstants.PaiMethods.ITRIMP.equals(method) &&
                !AppConstants.PaiMethods.LT_TRIMP.equals(method)) {
            AppLogger.w(TAG, "Invalid PAI method: " + method + ", using Banister");
            method = AppConstants.PaiMethods.BANISTER;
        }

        setStringSetting("pai_method", method, AppConstants.SettingsCategories.PAI);
        resetTrimpTimestamps(); // Method change affects TRIMP calculations
        AppLogger.d(TAG, "PAI method set to: " + method);
    }

    public synchronized double getPaiCalibrationLtTrimp() {
        double value = getDoubleSetting(AppConstants.Settings.KEY_PAI_CALIBRATION_LTTRIMP,
                AppConstants.ScientificRanges.PAI_CALIBRATION_LTTRIMP_DEFAULT,
                AppConstants.SettingsCategories.PAI);
        return Math.max(AppConstants.ScientificRanges.PAI_CALIBRATION_MIN,
                Math.min(AppConstants.ScientificRanges.PAI_CALIBRATION_MAX, value));
    }

    public synchronized void setPaiCalibrationLtTrimp(double calibration) {
        setDoubleSetting(AppConstants.Settings.KEY_PAI_CALIBRATION_LTTRIMP, calibration,
                AppConstants.SettingsCategories.PAI);
        resetTrimpTimestamps();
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
        resetTrimpTimestamps();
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
        resetTrimpTimestamps();
    }

    // ========== POLARIZED TARGETS ==========

    public synchronized double getPolarizedTargetLow() {
        return getDoubleSetting(AppConstants.Settings.KEY_POLARIZED_TARGET_LOW,
                AppConstants.ScientificRanges.POLARIZED_TARGET_LOW_DEFAULT,
                AppConstants.SettingsCategories.GLOBAL);
    }

    public synchronized void setPolarizedTargetLow(double target) {
        setDoubleSetting(AppConstants.Settings.KEY_POLARIZED_TARGET_LOW, target,
                AppConstants.SettingsCategories.GLOBAL);
        resetTrimpTimestamps(); // Polarized targets affect TRIMP calculations
    }

    public synchronized double getPolarizedTargetModerate() {
        return getDoubleSetting(AppConstants.Settings.KEY_POLARIZED_TARGET_MODERATE,
                AppConstants.ScientificRanges.POLARIZED_TARGET_MODERATE_DEFAULT,
                AppConstants.SettingsCategories.GLOBAL);
    }

    public synchronized void setPolarizedTargetModerate(double target) {
        setDoubleSetting(AppConstants.Settings.KEY_POLARIZED_TARGET_MODERATE, target,
                AppConstants.SettingsCategories.GLOBAL);
        resetTrimpTimestamps();
    }

    public synchronized double getPolarizedTargetHigh() {
        return getDoubleSetting(AppConstants.Settings.KEY_POLARIZED_TARGET_HIGH,
                AppConstants.ScientificRanges.POLARIZED_TARGET_HIGH_DEFAULT,
                AppConstants.SettingsCategories.GLOBAL);
    }

    public synchronized void setPolarizedTargetHigh(double target) {
        setDoubleSetting(AppConstants.Settings.KEY_POLARIZED_TARGET_HIGH, target,
                AppConstants.SettingsCategories.GLOBAL);
        resetTrimpTimestamps();
    }

    // ========== EWMA ACWR PARAMETERS ==========

    public synchronized int getAcwrAcuteWindow() {
        return getIntSetting(AppConstants.Settings.KEY_ACWR_ACUTE_WINDOW,
                AppConstants.ScientificRanges.ACWR_ACUTE_WINDOW_DEFAULT);
    }

    public synchronized void setAcwrAcuteWindow(int days) {
        setIntSetting(AppConstants.Settings.KEY_ACWR_ACUTE_WINDOW, days,
                AppConstants.SettingsCategories.ACWR);
        resetTrimpTimestamps(); // ACWR windows affect TRIMP calculations
    }

    public synchronized int getAcwrChronicWindow() {
        return getIntSetting(AppConstants.Settings.KEY_ACWR_CHRONIC_WINDOW,
                AppConstants.ScientificRanges.ACWR_CHRONIC_WINDOW_DEFAULT);
    }

    public synchronized void setAcwrChronicWindow(int days) {
        setIntSetting(AppConstants.Settings.KEY_ACWR_CHRONIC_WINDOW, days,
                AppConstants.SettingsCategories.ACWR);
        resetTrimpTimestamps();
    }

    public synchronized String getAcwrCouplingMode() {
        return getStringSetting(AppConstants.Settings.KEY_ACWR_COUPLING_MODE,
                AppConstants.ScientificRanges.ACWR_COUPLING_MODE_DEFAULT,
                AppConstants.SettingsCategories.ACWR);
    }

    public synchronized void setAcwrCouplingMode(String mode) {
        setStringSetting(AppConstants.Settings.KEY_ACWR_COUPLING_MODE, mode,
                AppConstants.SettingsCategories.ACWR);
        resetTrimpTimestamps(); // Coupling mode affects TRIMP calculations
    }

    public synchronized boolean isAcwrUncoupled() {
        return "uncoupled".equals(getAcwrCouplingMode());
    }

    // ========== FITNESS-BASED DEFAULTS ==========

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
        return Math.max(AppConstants.ScientificRanges.ITRIMP_B_MIN,
                Math.min(AppConstants.ScientificRanges.ITRIMP_B_MAX, value));
    }

    public synchronized void resetToFitnessDefaults() {
        setChengBeta(getFitnessBasedChengBeta());
        setBanisterB(getGenderBasedBanisterB());
        setItrimpB(getFitnessBasedItrimpB());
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
        return getIntSetting(AppConstants.SleepSettings.KEY_SLEEP_START + "_hour", 0);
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

        // Reset RHR and HRV timestamps when sleep times change
        resetRhrHrvTimestamps();
    }

    // ========== RHR/HRV TREND WINDOWS ==========

    public synchronized int getRhrHrvAcuteWindow() {
        return getIntSetting(AppConstants.Settings.KEY_RHR_HRV_ACUTE_WINDOW,
                AppConstants.Settings.DEFAULT_RHR_HRV_ACUTE_WINDOW);
    }

    public synchronized void setRhrHrvAcuteWindow(int days) {
        if (days < AppConstants.Settings.MIN_RHR_HRV_ACUTE_WINDOW) {
            days = AppConstants.Settings.MIN_RHR_HRV_ACUTE_WINDOW;
        }
        if (days > AppConstants.Settings.MAX_RHR_HRV_ACUTE_WINDOW) {
            days = AppConstants.Settings.MAX_RHR_HRV_ACUTE_WINDOW;
        }
        setIntSetting(AppConstants.Settings.KEY_RHR_HRV_ACUTE_WINDOW, days,
                AppConstants.SettingsCategories.GLOBAL);
        resetRhrHrvTimestamps(); // Window changes affect RHR/HRV calculations
    }

    public synchronized int getRhrHrvChronicWindow() {
        return getIntSetting(AppConstants.Settings.KEY_RHR_HRV_CHRONIC_WINDOW,
                AppConstants.Settings.DEFAULT_RHR_HRV_CHRONIC_WINDOW);
    }

    public synchronized void setRhrHrvChronicWindow(int days) {
        if (days < AppConstants.Settings.MIN_RHR_HRV_CHRONIC_WINDOW) {
            days = AppConstants.Settings.MIN_RHR_HRV_CHRONIC_WINDOW;
        }
        if (days > AppConstants.Settings.MAX_RHR_HRV_CHRONIC_WINDOW) {
            days = AppConstants.Settings.MAX_RHR_HRV_CHRONIC_WINDOW;
        }
        setIntSetting(AppConstants.Settings.KEY_RHR_HRV_CHRONIC_WINDOW, days,
                AppConstants.SettingsCategories.GLOBAL);
        resetRhrHrvTimestamps(); // Window changes affect RHR/HRV calculations
    }

    // ========== NEW: RECOVERY DATA SOURCE SETTING ==========

    /**
     * Get the recovery data source setting
     * @return "same_as_training" or "always_all"
     */
    public synchronized String getRecoveryDataSource() {
        return getStringSetting(
                AppConstants.Settings.KEY_RECOVERY_DATA_SOURCE,
                AppConstants.RecoveryDataSource.DEFAULT,
                AppConstants.SettingsCategories.SLEEP
        );
    }

    /**
     * Set the recovery data source and trigger recalculation
     * @param source "same_as_training" or "always_all"
     */
    public synchronized void setRecoveryDataSource(String source) {
        // Validate input
        if (!AppConstants.RecoveryDataSource.SAME_AS_TRAINING.equals(source) &&
                !AppConstants.RecoveryDataSource.ALWAYS_ALL.equals(source)) {
            AppLogger.w(TAG, "Invalid recovery data source: " + source + ", using default");
            source = AppConstants.RecoveryDataSource.DEFAULT;
        }

        setStringSetting(AppConstants.Settings.KEY_RECOVERY_DATA_SOURCE, source,
                AppConstants.SettingsCategories.SLEEP);

        // Reset RHR and HRV timestamps to force recalculation with new data source
        resetRhrHrvTimestamps();

        AppLogger.d(TAG, "Recovery data source set to: " + source);
    }

    // ========== CHART PREFERENCES ==========

    public synchronized int getTrimpMethod() {
        return getIntSetting(AppConstants.ChartPreferences.KEY_TRIMP_METHOD,
                AppConstants.ChartPreferences.DEFAULT_TRIMP_METHOD);
    }

    public synchronized void setTrimpMethod(int methodId) {
        setIntSetting(AppConstants.ChartPreferences.KEY_TRIMP_METHOD, methodId,
                AppConstants.SettingsCategories.GENERAL);
        // No timestamp reset needed - chart preferences don't affect calculations
    }

    public synchronized int getDateRangeEnd() {
        return getIntSetting(AppConstants.ChartPreferences.KEY_DATE_RANGE_END, 0);
    }

    public synchronized void setDateRangeEnd(int date) {
        setIntSetting(AppConstants.ChartPreferences.KEY_DATE_RANGE_END, date,
                AppConstants.SettingsCategories.GENERAL);
    }

    public synchronized int getChartDuration() {
        return getIntSetting(AppConstants.ChartPreferences.KEY_CHART_DURATION,
                AppConstants.ChartPreferences.DEFAULT_DURATION);
    }

    public synchronized void setChartDuration(int duration) {
        if (duration < 1) duration = 1;
        setIntSetting(AppConstants.ChartPreferences.KEY_CHART_DURATION, duration,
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

    public synchronized boolean getLayerRhrDaily() {
        return getBooleanSetting(AppConstants.ChartPreferences.KEY_LAYER_RHR_DAILY,
                AppConstants.ChartPreferences.DEFAULT_LAYER_RHR_DAILY,
                AppConstants.SettingsCategories.GENERAL);
    }

    public synchronized void setLayerRhrDaily(boolean enabled) {
        setBooleanSetting(AppConstants.ChartPreferences.KEY_LAYER_RHR_DAILY, enabled,
                AppConstants.SettingsCategories.GENERAL);
    }

    public synchronized boolean getLayerRhrTrends() {
        return getBooleanSetting(AppConstants.ChartPreferences.KEY_LAYER_RHR_TRENDS,
                AppConstants.ChartPreferences.DEFAULT_LAYER_RHR_TRENDS,
                AppConstants.SettingsCategories.GENERAL);
    }

    public synchronized void setLayerRhrTrends(boolean enabled) {
        setBooleanSetting(AppConstants.ChartPreferences.KEY_LAYER_RHR_TRENDS, enabled,
                AppConstants.SettingsCategories.GENERAL);
    }

    public synchronized boolean getLayerHrvDaily() {
        return getBooleanSetting(AppConstants.ChartPreferences.KEY_LAYER_HRV_DAILY,
                AppConstants.ChartPreferences.DEFAULT_LAYER_HRV_DAILY,
                AppConstants.SettingsCategories.GENERAL);
    }

    public synchronized void setLayerHrvDaily(boolean enabled) {
        setBooleanSetting(AppConstants.ChartPreferences.KEY_LAYER_HRV_DAILY, enabled,
                AppConstants.SettingsCategories.GENERAL);
    }

    public synchronized boolean getLayerHrvTrends() {
        return getBooleanSetting(AppConstants.ChartPreferences.KEY_LAYER_HRV_TRENDS,
                AppConstants.ChartPreferences.DEFAULT_LAYER_HRV_TRENDS,
                AppConstants.SettingsCategories.GENERAL);
    }

    public synchronized void setLayerHrvTrends(boolean enabled) {
        setBooleanSetting(AppConstants.ChartPreferences.KEY_LAYER_HRV_TRENDS, enabled,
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

    @Deprecated
    public synchronized int getRHR() {
        return getManualRHR();
    }

    @Deprecated
    public synchronized void setRHR(int rhr) {
        setManualRHR(rhr);
    }

    @Deprecated
    public synchronized int getMaxHR() {
        return getManualHrmax();
    }

    @Deprecated
    public synchronized void setMaxHR(int maxHR) {
        setManualHrmax(maxHR);
    }

    @Deprecated
    public synchronized boolean isManualRHR() {
        return "manual".equals(getRhrMode());
    }

    @Deprecated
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
        return Math.round(value);
    }

    public synchronized void setHrLt(double hrLt) {
        setDoubleSetting("hr_lt", hrLt, AppConstants.SettingsCategories.LT_TRIMP);
        resetTrimpTimestamps(); // LT affects TRIMP calculations
    }

    private double calculateFitnessBasedHrLt() {
        int fitness = getFitnessLevel();
        int hrMax = getManualHrmax();

        double ltPercent;
        if (fitness < 25) ltPercent = 0.70;
        else if (fitness < 50) ltPercent = 0.78;
        else if (fitness < 75) ltPercent = 0.85;
        else ltPercent = 0.91;

        return hrMax * ltPercent;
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

    // ========== TRIMP THRESHOLD SETTINGS ==========

    // Banister (Method 1)
    public synchronized String getTrimpThresholdMethod1() {
        return getStringSetting(
                AppConstants.Settings.KEY_TRIMP_THRESHOLD_METHOD_1,
                AppConstants.TrimpThresholdTypes.HRMAX_50,
                AppConstants.SettingsCategories.BANISTER
        );
    }

    public synchronized void setTrimpThresholdMethod1(String threshold) {
        setStringSetting(
                AppConstants.Settings.KEY_TRIMP_THRESHOLD_METHOD_1,
                threshold,
                AppConstants.SettingsCategories.BANISTER
        );
        resetTrimpTimestamps();
    }

    // iTRIMP (Method 2)
    public synchronized String getTrimpThresholdMethod2() {
        return getStringSetting(
                AppConstants.Settings.KEY_TRIMP_THRESHOLD_METHOD_2,
                AppConstants.TrimpThresholdTypes.HRMAX_50,
                AppConstants.SettingsCategories.ITRIMP
        );
    }

    public synchronized void setTrimpThresholdMethod2(String threshold) {
        setStringSetting(
                AppConstants.Settings.KEY_TRIMP_THRESHOLD_METHOD_2,
                threshold,
                AppConstants.SettingsCategories.ITRIMP
        );
        resetTrimpTimestamps();
    }

    // LT-TRIMP (Method 3)
    public synchronized String getTrimpThresholdMethod3() {
        return getStringSetting(
                AppConstants.Settings.KEY_TRIMP_THRESHOLD_METHOD_3,
                AppConstants.TrimpThresholdTypes.HRMAX_50,
                AppConstants.SettingsCategories.LT_TRIMP
        );
    }

    public synchronized void setTrimpThresholdMethod3(String threshold) {
        setStringSetting(
                AppConstants.Settings.KEY_TRIMP_THRESHOLD_METHOD_3,
                threshold,
                AppConstants.SettingsCategories.LT_TRIMP
        );
        resetTrimpTimestamps();
    }

    // PAI (Method 4)
    public synchronized String getTrimpThresholdMethod4() {
        return getStringSetting(
                AppConstants.Settings.KEY_TRIMP_THRESHOLD_METHOD_4,
                AppConstants.TrimpThresholdTypes.HRMAX_50,
                AppConstants.SettingsCategories.PAI
        );
    }

    public synchronized void setTrimpThresholdMethod4(String threshold) {
        setStringSetting(
                AppConstants.Settings.KEY_TRIMP_THRESHOLD_METHOD_4,
                threshold,
                AppConstants.SettingsCategories.PAI
        );
        resetTrimpTimestamps();
    }


    /**
     * Recording sample interval in seconds (1..60).
     */
    public int getRecordingSampleIntervalSeconds() {
        return getIntSetting(AppConstants.Settings.KEY_RECORDING_SAMPLE_INTERVAL, 1);
    }

    public void setRecordingSampleIntervalSeconds(int seconds) {
        if (seconds < 1) seconds = 1;
        if (seconds > 60) seconds = 60;
        setIntSetting(AppConstants.Settings.KEY_RECORDING_SAMPLE_INTERVAL, seconds,
                AppConstants.SettingsCategories.GENERAL);
    }

    public int getRecordingGpsAccuracyThreshold() {
        return getIntSetting(AppConstants.Settings.KEY_RECORDING_GPS_ACCURACY_THRESHOLD, 50); // metres
    }

    public void setRecordingGpsAccuracyThreshold(int meters) {
        if (meters < 0) meters = 0;
        setIntSetting(AppConstants.Settings.KEY_RECORDING_GPS_ACCURACY_THRESHOLD, meters,
                AppConstants.SettingsCategories.GENERAL);
    }

    public Set<String> getLastSelectedDeviceAddresses() {
        String joined = getStringSetting("last_selected_device_addresses", "", AppConstants.SettingsCategories.GENERAL);
        if (joined.isEmpty()) return new HashSet<>();
        return new HashSet<>(Arrays.asList(joined.split(",")));
    }

    public void setLastSelectedDeviceAddresses(Set<String> addresses) {
        String joined = android.text.TextUtils.join(",", addresses);
        setStringSetting("last_selected_device_addresses", joined, AppConstants.SettingsCategories.GENERAL);
    }

    public void setLastSelectedDeviceNames(Map<String, String> addressNames) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> entry : addressNames.entrySet()) {
            if (sb.length() > 0) sb.append(",");
            sb.append(entry.getKey()).append("|").append(entry.getValue());
        }
        setStringSetting("last_selected_device_names", sb.toString(), AppConstants.SettingsCategories.GENERAL);
    }

    public Map<String, String> getLastSelectedDeviceNames() {
        String raw = getStringSetting("last_selected_device_names", "", AppConstants.SettingsCategories.GENERAL);
        Map<String, String> map = new HashMap<>();
        if (!raw.isEmpty()) {
            for (String pair : raw.split(",")) {
                String[] parts = pair.split("\\|");
                if (parts.length == 2) map.put(parts[0], parts[1]);
            }
        }
        return map;
    }

    public void putDeviceInfo(String address, String manufacturer, String model) {
        setStringSetting("dev_mfr_" + address, manufacturer, AppConstants.SettingsCategories.GENERAL);
        setStringSetting("dev_mod_" + address, model, AppConstants.SettingsCategories.GENERAL);
    }

    public String getDeviceManufacturerForAddress(String address) {
        return getStringSetting("dev_mfr_" + address, null, AppConstants.SettingsCategories.GENERAL);
    }

    public String getDeviceModelForAddress(String address) {
        return getStringSetting("dev_mod_" + address, null, AppConstants.SettingsCategories.GENERAL);
    }

    /**
     * Returns the scoring threshold BPM for a given TRIMP method id,
     * exactly matching the logic used internally by TrimpCalculator.
     *
     * @param methodId 1 = Cheng (LT-TRIMP), 2 = Banister, 3 = iTRIMP, 4 = PAI
     * @return threshold BPM (HRrest, 50% HRmax, or 50% HRR)
     */
    public synchronized int getTrimpThresholdBpm(int methodId) {
        int hrRest = getManualRHR();
        int hrMax  = getManualHrmax();
        String thresholdType;

        switch (methodId) {
            case 1: thresholdType = getTrimpThresholdMethod3(); break; // Cheng
            case 2: thresholdType = getTrimpThresholdMethod1(); break; // Banister
            case 3: thresholdType = getTrimpThresholdMethod2(); break; // iTRIMP
            case 4: thresholdType = getTrimpThresholdMethod4(); break; // PAI
            default: return hrMax / 2;
        }

        switch (thresholdType) {
            case AppConstants.TrimpThresholdTypes.HRREST:   return hrRest;
            case AppConstants.TrimpThresholdTypes.HRMAX_50: return (int)Math.round(hrMax * 0.5);
            case AppConstants.TrimpThresholdTypes.HRR_50:   return hrRest + (int)Math.round((hrMax - hrRest) * 0.5);
            default: return hrMax / 2;
        }
    }

    public float getRecordingSpeedSmoothingMultiplier() {
        String val = getStringSetting(AppConstants.Settings.KEY_RECORDING_SPEED_SMOOTHING, "1.0",
                AppConstants.SettingsCategories.GENERAL);
        try {
            float f = Float.parseFloat(val);
            if (f <= 0f) f = 1.0f;
            return f;
        } catch (NumberFormatException e) {
            return 1.0f;
        }
    }

    public void setRecordingSpeedSmoothingMultiplier(float multiplier) {
        setStringSetting(AppConstants.Settings.KEY_RECORDING_SPEED_SMOOTHING, String.valueOf(multiplier),
                AppConstants.SettingsCategories.GENERAL);
    }

    public String getRecordingSpeedSource() {
        return getStringSetting(
                AppConstants.Settings.KEY_RECORDING_SPEED_SOURCE,
                AppConstants.Settings.SPEED_SOURCE_GPS_CHIP,
                AppConstants.SettingsCategories.GENERAL
        );
    }

    public void setRecordingSpeedSource(String source) {
        setStringSetting(AppConstants.Settings.KEY_RECORDING_SPEED_SOURCE, source,
                AppConstants.SettingsCategories.GENERAL);
    }

    // ========== ANALYSIS CHART METRIC PERSISTENCE ==========

    /**
     * Returns the first metric selected for the analysis chart (e.g. "HR", "SPEED").
     * Default is "HR".
     */
    public String getAnalysisMetric1() {
        return getStringSetting(
                AppConstants.Settings.KEY_ANALYSIS_METRIC_1,
                AppConstants.Settings.ANALYSIS_METRIC_DEFAULT1,
                AppConstants.SettingsCategories.GENERAL
        );
    }

    public void setAnalysisMetric1(String metric) {
        setStringSetting(
                AppConstants.Settings.KEY_ANALYSIS_METRIC_1,
                metric,
                AppConstants.SettingsCategories.GENERAL
        );
    }

    /**
     * Returns the second metric selected for the analysis chart (empty string if none).
     * Default is "SPEED".
     */
    public String getAnalysisMetric2() {
        return getStringSetting(
                AppConstants.Settings.KEY_ANALYSIS_METRIC_2,
                AppConstants.Settings.ANALYSIS_METRIC_DEFAULT2,
                AppConstants.SettingsCategories.GENERAL
        );
    }

    public void setAnalysisMetric2(String metric) {
        setStringSetting(
                AppConstants.Settings.KEY_ANALYSIS_METRIC_2,
                metric,
                AppConstants.SettingsCategories.GENERAL
        );
    }

    // ========== ANALYSIS SCREEN PERSISTENCE ==========

    public String getAnalysisLastDevice() {
        return getStringSetting(AppConstants.Settings.KEY_ANALYSIS_LAST_DEVICE, "", AppConstants.SettingsCategories.GENERAL);
    }
    public void setAnalysisLastDevice(String device) {
        setStringSetting(AppConstants.Settings.KEY_ANALYSIS_LAST_DEVICE, device, AppConstants.SettingsCategories.GENERAL);
    }

    public long getAnalysisStartMillis() {
        try {
            String v = getStringSetting(AppConstants.Settings.KEY_ANALYSIS_START_MILLIS, "0", AppConstants.SettingsCategories.GENERAL);
            return Long.parseLong(v);
        } catch (NumberFormatException e) { return 0; }
    }
    public void setAnalysisStartMillis(long millis) {
        setStringSetting(AppConstants.Settings.KEY_ANALYSIS_START_MILLIS, String.valueOf(millis), AppConstants.SettingsCategories.GENERAL);
    }

    public long getAnalysisEndMillis() {
        try {
            String v = getStringSetting(AppConstants.Settings.KEY_ANALYSIS_END_MILLIS, "0", AppConstants.SettingsCategories.GENERAL);
            return Long.parseLong(v);
        } catch (NumberFormatException e) { return 0; }
    }
    public void setAnalysisEndMillis(long millis) {
        setStringSetting(AppConstants.Settings.KEY_ANALYSIS_END_MILLIS, String.valueOf(millis), AppConstants.SettingsCategories.GENERAL);
    }

    /**
     * Get whether the TRIMP card is currently set to be shown in the analysis view.
     * Default is true.
     */
    public boolean getAnalysisShowTrimp() {
        String v = getStringSetting(
                AppConstants.Settings.KEY_ANALYSIS_SHOW_TRIMP,
                "true",
                AppConstants.SettingsCategories.GENERAL
        );
        return "true".equals(v);
    }

    /**
     * Set whether the TRIMP card should be shown in the analysis view.
     */
    public void setAnalysisShowTrimp(boolean show) {
        setStringSetting(
                AppConstants.Settings.KEY_ANALYSIS_SHOW_TRIMP,
                String.valueOf(show),
                AppConstants.SettingsCategories.GENERAL
        );
    }

    /**
     * Store the full display name (manufacturer + model) for a BLE device address.
     */
    public void putDeviceDisplayName(String address, String displayName) {
        setStringSetting("dev_display_" + address, displayName,
                AppConstants.SettingsCategories.GENERAL);
    }

    /**
     * Retrieve the stored display name for a BLE device address, or null.
     */
    public String getDeviceDisplayName(String address) {
        return getStringSetting("dev_display_" + address, null,
                AppConstants.SettingsCategories.GENERAL);
    }

    public boolean getBooleanSetting(String key, boolean defaultValue) {
        return getBooleanSetting(key, defaultValue, AppConstants.SettingsCategories.GENERAL);
    }

    public void setBooleanSetting(String key, boolean value) {
        setBooleanSetting(key, value, AppConstants.SettingsCategories.GENERAL);
    }

    public double getLastMapLat() {
        return getDoubleSetting(AppConstants.ChartPreferences.KEY_LAST_MAP_LAT, 0.0, AppConstants.SettingsCategories.GENERAL);
    }
    public void setLastMapLat(double lat) {
        setDoubleSetting(AppConstants.ChartPreferences.KEY_LAST_MAP_LAT, lat, AppConstants.SettingsCategories.GENERAL);
    }
    public double getLastMapLon() {
        return getDoubleSetting(AppConstants.ChartPreferences.KEY_LAST_MAP_LON, 0.0, AppConstants.SettingsCategories.GENERAL);
    }
    public void setLastMapLon(double lon) {
        setDoubleSetting(AppConstants.ChartPreferences.KEY_LAST_MAP_LON, lon, AppConstants.SettingsCategories.GENERAL);
    }
    public double getLastMapZoom() {
        return getDoubleSetting(AppConstants.ChartPreferences.KEY_LAST_MAP_ZOOM, 14.0, AppConstants.SettingsCategories.GENERAL);
    }
    public void setLastMapZoom(double zoom) {
        setDoubleSetting(AppConstants.ChartPreferences.KEY_LAST_MAP_ZOOM, zoom, AppConstants.SettingsCategories.GENERAL);
    }

    /**
     * Ascent dead‑band for barometric altitude (metres). Default 3 m, range 1‑10 m.
     */
    public synchronized double getAscentBaroThreshold() {
        double value = getDoubleSetting(AppConstants.Settings.KEY_ASCENT_BARO_THRESHOLD,
                3.0, AppConstants.SettingsCategories.GENERAL);
        return Math.max(1.0, Math.min(10.0, value));
    }

    public synchronized void setAscentBaroThreshold(double metres) {
        metres = Math.max(1.0, Math.min(10.0, metres));
        setDoubleSetting(AppConstants.Settings.KEY_ASCENT_BARO_THRESHOLD, metres,
                AppConstants.SettingsCategories.GENERAL);
    }

    /**
     * Ascent dead‑band for GPS altitude (metres). Default 10 m, range 1‑30 m.
     */
    public synchronized double getAscentGpsThreshold() {
        double value = getDoubleSetting(AppConstants.Settings.KEY_ASCENT_GPS_THRESHOLD,
                10.0, AppConstants.SettingsCategories.GENERAL);
        return Math.max(1.0, Math.min(30.0, value));
    }

    public synchronized void setAscentGpsThreshold(double metres) {
        metres = Math.max(1.0, Math.min(30.0, metres));
        setDoubleSetting(AppConstants.Settings.KEY_ASCENT_GPS_THRESHOLD, metres,
                AppConstants.SettingsCategories.GENERAL);
    }
}