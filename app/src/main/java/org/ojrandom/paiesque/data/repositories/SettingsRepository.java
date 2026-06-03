package org.ojrandom.paiesque.data.repositories;

import org.ojrandom.paiesque.managers.SettingsManager;
import org.ojrandom.paiesque.logging.AppLogger;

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
}