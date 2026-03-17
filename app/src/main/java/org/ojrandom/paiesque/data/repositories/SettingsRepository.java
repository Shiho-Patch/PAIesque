package org.ojrandom.paiesque.data.repositories;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.managers.DataManager;
import org.ojrandom.paiesque.managers.SettingsManager;
import org.ojrandom.paiesque.logging.AppLogger;

import java.time.LocalDate;
import java.util.TreeMap;

public class SettingsRepository {
    private static final String TAG = "SettingsRepository";
    private final SettingsManager settingsManager;

    public SettingsRepository(SettingsManager settingsManager) {
        this.settingsManager = settingsManager;
    }

    // ========== RECOVERY DATA SOURCE ==========

    /**
     * Get the recovery data source setting
     * @return "same_as_training" or "always_all"
     */
    public String getRecoveryDataSource() {
        return settingsManager.getRecoveryDataSource();
    }

    /**
     * Set the recovery data source
     * @param source "same_as_training" or "always_all"
     */
    public void setRecoveryDataSource(String source) {
        settingsManager.setRecoveryDataSource(source);
    }

    // PAI Settings
    public PaiSettings getPaiSettings() {
        int restingHR = settingsManager.getManualRHR();
        int maxHR = settingsManager.getManualHrmax();
        boolean manualRHR = settingsManager.isManualRHR();
        String maxHrMode = settingsManager.getHrmaxMode();
        int age = settingsManager.getAge();
        String gender = settingsManager.getGender();
        String maxHRFormula = maxHrMode;

        return new PaiSettings(restingHR, maxHR, maxHrMode, manualRHR, age, gender, maxHRFormula);
    }

    public void savePaiSettings(PaiSettings settings) {
        settingsManager.setManualRHR(settings.getRestingHR());
        settingsManager.setManualHrmax(settings.getMaxHR());
        settingsManager.setManualRHR(settings.isManualRHR());
        settingsManager.setHrmaxMode(settings.getMaxHrMode());
        settingsManager.setAge(settings.getAge());
        settingsManager.setGender(settings.getGender());

        AppLogger.d(TAG, "Saved PAI settings: RHR=" + settings.getRestingHR() +
                ", MaxHR=" + settings.getMaxHR() +
                ", MaxHR Mode=" + settings.getMaxHrMode() +
                ", ManualRHR=" + settings.isManualRHR());
    }

    // Sleep Settings
    public SleepSettings getSleepSettings() {
        int startHour = settingsManager.getSleepStartHour();
        int startMinute = settingsManager.getSleepStartMinute();
        int endHour = settingsManager.getSleepEndHour();
        int endMinute = settingsManager.getSleepEndMinute();

        return new SleepSettings(startHour, startMinute, endHour, endMinute);
    }

    public void saveSleepSettings(SleepSettings settings) {
        settingsManager.setSleepTimes(
                settings.getStartHour(), settings.getStartMinute(),
                settings.getEndHour(), settings.getEndMinute()
        );

        AppLogger.d(TAG, "Saved sleep settings: " +
                settings.getStartHour() + ":" + settings.getStartMinute() +
                " - " + settings.getEndHour() + ":" + settings.getEndMinute());
    }

    // ========== CHART SETTINGS ==========

    /**
     * Get chart settings (TRIMP method, end date, duration, layer states)
     * Special value: endDate = 0 means "today"
     */
    public ChartSettings getChartSettings() {
        int trimpMethod = settingsManager.getTrimpMethod();
        int endDate = settingsManager.getDateRangeEnd();
        int duration = settingsManager.getChartDuration();

        boolean layerTrimp = settingsManager.getLayerTrimp();
        boolean layerAcwrPol = settingsManager.getLayerAcwrPol();
        boolean layer7day = settingsManager.getLayer7day();
        boolean layerRhrDaily = settingsManager.getLayerRhrDaily();
        boolean layerRhrTrends = settingsManager.getLayerRhrTrends();
        boolean layerHrvDaily = settingsManager.getLayerHrvDaily();
        boolean layerHrvTrends = settingsManager.getLayerHrvTrends();
        boolean showPaiTimeLine = settingsManager.getShowPaiTimeLine();

        return new ChartSettings(trimpMethod, endDate, duration,
                layerTrimp, layerAcwrPol, layer7day,
                layerRhrDaily, layerRhrTrends,
                layerHrvDaily, layerHrvTrends,
                showPaiTimeLine);
    }

    /**
     * Save chart settings
     * Special value: endDate = 0 means "today" (will be resolved at display time)
     */
    public void saveChartSettings(ChartSettings settings) {
        settingsManager.setTrimpMethod(settings.getTrimpMethod());
        settingsManager.setDateRangeEnd(settings.getEndDate());
        settingsManager.setChartDuration(settings.getDuration());

        settingsManager.setLayerTrimp(settings.isLayerTrimp());
        settingsManager.setLayerAcwrPol(settings.isLayerAcwrPol());
        settingsManager.setLayer7day(settings.isLayer7day());
        settingsManager.setLayerRhrDaily(settings.isLayerRhrDaily());
        settingsManager.setLayerRhrTrends(settings.isLayerRhrTrends());
        settingsManager.setLayerHrvDaily(settings.isLayerHrvDaily());
        settingsManager.setLayerHrvTrends(settings.isLayerHrvTrends());
        settingsManager.setShowPaiTimeLine(settings.isShowPaiTimeLine());
    }

    /**
     * Calculate start date from end date and duration
     * Fail-safe: returns null if calculation fails
     */
    public LocalDate calculateStartDate(int endDate, int duration) {
        try {
            LocalDate end;
            if (endDate == 0) {
                end = LocalDate.now();
            } else {
                int year = endDate / 10000;
                int month = (endDate % 10000) / 100;
                int day = endDate % 100;
                end = LocalDate.of(year, month, day);
            }
            return end.minusDays(duration - 1);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error calculating start date", e);
            return null;
        }
    }

    /**
     * Calculate start date as integer from end date and duration
     * Fail-safe: returns endDate if calculation fails
     */
    public int calculateStartDateInt(int endDate, int duration) {
        LocalDate start = calculateStartDate(endDate, duration);
        if (start != null) {
            return localDateToInt(start);
        }
        return endDate; // fallback
    }

    /**
     * Calculate query start date for rolling calculations (extends back 6 days)
     * Fail-safe: returns null if calculation fails
     */
    public LocalDate calculateQueryStartDate(int endDate, int duration) {
        LocalDate start = calculateStartDate(endDate, duration);
        if (start != null) {
            return start.minusDays(6); // Go back 6 days for 7-day rolling sums
        }
        return null;
    }

    /**
     * Calculate query start date as integer
     * Fail-safe: returns startDate if calculation fails
     */
    public int calculateQueryStartDateInt(int endDate, int duration) {
        LocalDate queryStart = calculateQueryStartDate(endDate, duration);
        if (queryStart != null) {
            return localDateToInt(queryStart);
        }
        return calculateStartDateInt(endDate, duration); // fallback
    }

    // Calculated Health Data
    public HealthData getCalculatedHealthData(int deviceId) {
        boolean hasRHRData = false;
        boolean hasMaxHRData = false;
        int restingHR = 0;
        int maxHR = 0;

        try {
            TreeMap<LocalDate, Integer> historicalRHR = DataManager.getInstance(settingsManager.getContext())
                    .getPaiesqueDBManager()
                    .loadHistoricalRHR(deviceId);

            if (historicalRHR != null && !historicalRHR.isEmpty()) {
                restingHR = historicalRHR.lastEntry().getValue();
                hasRHRData = true;
                AppLogger.d(TAG, "Found calculated RHR: " + restingHR + " bpm");
            }

            maxHR = DataManager.getInstance(settingsManager.getContext())
                    .getPaiesqueDBManager()
                    .getMeasuredMaxHR();

            if (maxHR > 0) {
                hasMaxHRData = true;
                AppLogger.d(TAG, "Found measured max HR: " + maxHR + " bpm");
            }

        } catch (Exception e) {
            AppLogger.e(TAG, "Error getting calculated health data", e);
        }

        return new HealthData(hasRHRData, restingHR, hasMaxHRData, maxHR);
    }

    // ========== DATA CLASSES ==========

    public static class PaiSettings {
        private final int restingHR;
        private final int maxHR;
        private final String maxHrMode;
        private final boolean manualRHR;
        private final int age;
        private final String gender;
        private final String maxHRFormula;

        public PaiSettings(int restingHR, int maxHR, String maxHrMode, boolean manualRHR,
                           int age, String gender, String maxHRFormula) {
            this.restingHR = restingHR;
            this.maxHR = maxHR;
            this.maxHrMode = maxHrMode;
            this.manualRHR = manualRHR;
            this.age = age;
            this.gender = gender;
            this.maxHRFormula = maxHRFormula;
        }

        public int getRestingHR() { return restingHR; }
        public int getMaxHR() { return maxHR; }
        public String getMaxHrMode() { return maxHrMode; }
        public boolean isManualRHR() { return manualRHR; }
        public int getAge() { return age; }
        public String getGender() { return gender; }
        public String getMaxHRFormula() { return maxHRFormula; }
    }

    public static class SleepSettings {
        private final int startHour;
        private final int startMinute;
        private final int endHour;
        private final int endMinute;

        public SleepSettings(int startHour, int startMinute, int endHour, int endMinute) {
            this.startHour = startHour;
            this.startMinute = startMinute;
            this.endHour = endHour;
            this.endMinute = endMinute;
        }

        public int getStartHour() { return startHour; }
        public int getStartMinute() { return startMinute; }
        public int getEndHour() { return endHour; }
        public int getEndMinute() { return endMinute; }
    }

    public static class ChartSettings {
        private final int trimpMethod;
        private final int endDate;
        private final int duration;
        private final boolean layerTrimp;
        private final boolean layerAcwrPol;
        private final boolean layer7day;
        private final boolean layerRhrDaily;
        private final boolean layerRhrTrends;
        private final boolean layerHrvDaily;
        private final boolean layerHrvTrends;
        private final boolean showPaiTimeLine;

        public ChartSettings(int trimpMethod, int endDate, int duration) {
            this(trimpMethod, endDate, duration,
                    AppConstants.ChartPreferences.DEFAULT_LAYER_TRIMP,
                    AppConstants.ChartPreferences.DEFAULT_LAYER_ACWR_POL,
                    AppConstants.ChartPreferences.DEFAULT_LAYER_7DAY,
                    AppConstants.ChartPreferences.DEFAULT_LAYER_RHR_DAILY,
                    AppConstants.ChartPreferences.DEFAULT_LAYER_RHR_TRENDS,
                    AppConstants.ChartPreferences.DEFAULT_LAYER_HRV_DAILY,
                    AppConstants.ChartPreferences.DEFAULT_LAYER_HRV_TRENDS,
                    AppConstants.ChartPreferences.DEFAULT_SHOW_PAI_TIME_LINE);
        }

        public ChartSettings(int trimpMethod, int endDate, int duration,
                             boolean layerTrimp, boolean layerAcwrPol, boolean layer7day,
                             boolean layerRhrDaily, boolean layerRhrTrends,
                             boolean layerHrvDaily, boolean layerHrvTrends) {
            this(trimpMethod, endDate, duration, layerTrimp, layerAcwrPol, layer7day,
                    layerRhrDaily, layerRhrTrends, layerHrvDaily, layerHrvTrends,
                    AppConstants.ChartPreferences.DEFAULT_SHOW_PAI_TIME_LINE);
        }

        public ChartSettings(int trimpMethod, int endDate, int duration,
                             boolean layerTrimp, boolean layerAcwrPol, boolean layer7day,
                             boolean layerRhrDaily, boolean layerRhrTrends,
                             boolean layerHrvDaily, boolean layerHrvTrends,
                             boolean showPaiTimeLine) {
            this.trimpMethod = trimpMethod;
            this.endDate = endDate;
            this.duration = duration;
            this.layerTrimp = layerTrimp;
            this.layerAcwrPol = layerAcwrPol;
            this.layer7day = layer7day;
            this.layerRhrDaily = layerRhrDaily;
            this.layerRhrTrends = layerRhrTrends;
            this.layerHrvDaily = layerHrvDaily;
            this.layerHrvTrends = layerHrvTrends;
            this.showPaiTimeLine = showPaiTimeLine;
        }

        // Getters
        public int getTrimpMethod() { return trimpMethod; }
        public int getEndDate() { return endDate; }
        public int getDuration() { return duration; }
        public boolean isLayerTrimp() { return layerTrimp; }
        public boolean isLayerAcwrPol() { return layerAcwrPol; }
        public boolean isLayer7day() { return layer7day; }
        public boolean isLayerRhrDaily() { return layerRhrDaily; }
        public boolean isLayerRhrTrends() { return layerRhrTrends; }
        public boolean isLayerHrvDaily() { return layerHrvDaily; }
        public boolean isLayerHrvTrends() { return layerHrvTrends; }
        public boolean isShowPaiTimeLine() { return showPaiTimeLine; }
    }

    public static class HealthData {
        public final boolean hasRHRData;
        public final int restingHR;
        public final boolean hasMaxHRData;
        public final int maxHR;

        public HealthData(boolean hasRHRData, int restingHR, boolean hasMaxHRData, int maxHR) {
            this.hasRHRData = hasRHRData;
            this.restingHR = restingHR;
            this.hasMaxHRData = hasMaxHRData;
            this.maxHR = maxHR;
        }
    }

    public float getChartZoomFactor() {
        return settingsManager.getChartZoomFactor();
    }

    public void saveChartZoomFactor(float zoomFactor) {
        settingsManager.setChartZoomFactor(zoomFactor);
        AppLogger.d(TAG, "Saved chart zoom factor: " + zoomFactor);
    }

    public double getPolarizedTargetLow() {
        return settingsManager.getPolarizedTargetLow();
    }

    public double getPolarizedTargetModerate() {
        return settingsManager.getPolarizedTargetModerate();
    }

    public double getPolarizedTargetHigh() {
        return settingsManager.getPolarizedTargetHigh();
    }

    private int localDateToInt(LocalDate date) {
        return date.getYear() * 10000 + date.getMonthValue() * 100 + date.getDayOfMonth();
    }
}