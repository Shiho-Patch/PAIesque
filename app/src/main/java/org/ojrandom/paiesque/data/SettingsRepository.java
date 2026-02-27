package org.ojrandom.paiesque.data;

import org.ojrandom.paiesque.logging.AppLogger;

import java.time.LocalDate;
import java.util.TreeMap;

public class SettingsRepository {
    private static final String TAG = "SettingsRepository";
    private final SettingsManager settingsManager;

    public SettingsRepository(SettingsManager settingsManager) {
        this.settingsManager = settingsManager;
    }

    // PAI Settings - Now uses manual values directly
    public PaiSettings getPaiSettings() {
        int restingHR = settingsManager.getManualRHR();  // Always manual value
        int maxHR = settingsManager.getManualHrmax();    // Always manual value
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

    // Sleep Settings (unchanged)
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

    // ========== CHART SETTINGS (unchanged) ==========

    public ChartSettings getChartSettings() {
        int trimpMethod = settingsManager.getTrimpMethod();
        int startDate = settingsManager.getDateRangeStart();
        int endDate = settingsManager.getDateRangeEnd();

        boolean layerTrimp = settingsManager.getLayerTrimp();
        boolean layerAcwrPol = settingsManager.getLayerAcwrPol();
        boolean layer7day = settingsManager.getLayer7day();
        boolean layerRhr = settingsManager.getLayerRhr();
        boolean layerHrv = settingsManager.getLayerHrv();
        boolean showPaiTimeLine = settingsManager.getShowPaiTimeLine();

        AppLogger.d(TAG, "getChartSettings: raw from DB - method=" + trimpMethod +
                ", startDate=" + startDate + ", endDate=" + endDate);

        if (startDate == 0 || endDate == 0) {
            AppLogger.d(TAG, "No dates set, returning defaults with endDate=0 (today)");
            return new ChartSettings(trimpMethod, 0, 0,
                    layerTrimp, layerAcwrPol, layer7day, layerRhr, layerHrv,
                    showPaiTimeLine);
        }

        int duration = calculateDuration(startDate, endDate);

        return new ChartSettings(trimpMethod, endDate, duration,
                layerTrimp, layerAcwrPol, layer7day, layerRhr, layerHrv,
                showPaiTimeLine);
    }

    public void saveChartSettings(ChartSettings settings) {
        settingsManager.setTrimpMethod(settings.getTrimpMethod());
        settingsManager.setLayerTrimp(settings.isLayerTrimp());
        settingsManager.setLayerAcwrPol(settings.isLayerAcwrPol());
        settingsManager.setLayer7day(settings.isLayer7day());
        settingsManager.setLayerRhr(settings.isLayerRhr());
        settingsManager.setLayerHrv(settings.isLayerHrv());
        settingsManager.setShowPaiTimeLine(settings.isShowPaiTimeLine());

        if (settings.getEndDate() != 0 && settings.getDuration() != 0) {
            int startDate = calculateStartDate(settings.getEndDate(), settings.getDuration());

            settingsManager.setDateRangeStart(startDate);
            settingsManager.setDateRangeEnd(settings.getEndDate());

            AppLogger.d(TAG, "Saved chart settings: method=" + settings.getTrimpMethod() +
                    ", range=" + startDate + " to " + settings.getEndDate() +
                    (settings.getEndDate() == 0 ? " (TODAY)" : "") +
                    " (duration=" + settings.getDuration() + " days)" +
                    ", layers: TRIMP=" + settings.isLayerTrimp() +
                    ", ACWR/POL=" + settings.isLayerAcwrPol() +
                    ", 7DAY=" + settings.isLayer7day() +
                    ", RHR=" + settings.isLayerRhr() +
                    ", HRV=" + settings.isLayerHrv() +
                    ", showPaiTimeLine=" + settings.isShowPaiTimeLine());
        } else {
            settingsManager.setDateRangeStart(0);
            settingsManager.setDateRangeEnd(0);

            AppLogger.d(TAG, "Saved chart settings with endDate=0 (today)");
        }
    }

    private int calculateStartDate(int endDate, int duration) {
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

            LocalDate start = end.minusDays(duration - 1);
            return start.getYear() * 10000 + start.getMonthValue() * 100 + start.getDayOfMonth();
        } catch (Exception e) {
            AppLogger.e(TAG, "Error calculating start date", e);
            return endDate == 0 ? localDateToInt(LocalDate.now()) : endDate;
        }
    }

    private int calculateDuration(int startDate, int endDate) {
        try {
            int startYear = startDate / 10000;
            int startMonth = (startDate % 10000) / 100;
            int startDay = startDate % 100;

            int endYear = endDate / 10000;
            int endMonth = (endDate % 10000) / 100;
            int endDay = endDate % 100;

            LocalDate start = LocalDate.of(startYear, startMonth, startDay);
            LocalDate end = LocalDate.of(endYear, endMonth, endDay);

            return (int) java.time.temporal.ChronoUnit.DAYS.between(start, end) + 1;
        } catch (Exception e) {
            AppLogger.e(TAG, "Error calculating duration", e);
            return 30;
        }
    }

    // Calculated Health Data (unchanged)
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
        private final boolean layerRhr;
        private final boolean layerHrv;
        private final boolean showPaiTimeLine;

        public ChartSettings(int trimpMethod, int endDate, int duration) {
            this(trimpMethod, endDate, duration,
                    AppConstants.ChartPreferences.DEFAULT_LAYER_TRIMP,
                    AppConstants.ChartPreferences.DEFAULT_LAYER_ACWR_POL,
                    AppConstants.ChartPreferences.DEFAULT_LAYER_7DAY,
                    AppConstants.ChartPreferences.DEFAULT_LAYER_RHR,
                    AppConstants.ChartPreferences.DEFAULT_LAYER_HRV,
                    AppConstants.ChartPreferences.DEFAULT_SHOW_PAI_TIME_LINE);
        }

        public ChartSettings(int trimpMethod, int endDate, int duration,
                             boolean layerTrimp, boolean layerAcwrPol, boolean layer7day,
                             boolean layerRhr, boolean layerHrv) {
            this(trimpMethod, endDate, duration, layerTrimp, layerAcwrPol, layer7day,
                    layerRhr, layerHrv, AppConstants.ChartPreferences.DEFAULT_SHOW_PAI_TIME_LINE);
        }

        public ChartSettings(int trimpMethod, int endDate, int duration,
                             boolean layerTrimp, boolean layerAcwrPol, boolean layer7day,
                             boolean layerRhr, boolean layerHrv,
                             boolean showPaiTimeLine) {
            this.trimpMethod = trimpMethod;
            this.endDate = endDate;
            this.duration = duration;
            this.layerTrimp = layerTrimp;
            this.layerAcwrPol = layerAcwrPol;
            this.layer7day = layer7day;
            this.layerRhr = layerRhr;
            this.layerHrv = layerHrv;
            this.showPaiTimeLine = showPaiTimeLine;
        }

        public int getTrimpMethod() { return trimpMethod; }
        public int getEndDate() { return endDate; }
        public int getDuration() { return duration; }
        public boolean isLayerTrimp() { return layerTrimp; }
        public boolean isLayerAcwrPol() { return layerAcwrPol; }
        public boolean isLayer7day() { return layer7day; }
        public boolean isLayerRhr() { return layerRhr; }
        public boolean isLayerHrv() { return layerHrv; }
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

    private LocalDate intToLocalDate(int dateInt) {
        try {
            int year = dateInt / 10000;
            int month = (dateInt % 10000) / 100;
            int day = dateInt % 100;
            return LocalDate.of(year, month, day);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error parsing date: " + dateInt, e);
            return LocalDate.now();
        }
    }

    public void debugPrintLayerStates() {
        AppLogger.d(TAG, "=== CURRENT LAYER STATES FROM DATABASE ===");
        AppLogger.d(TAG, "TRIMP: " + settingsManager.getLayerTrimp());
        AppLogger.d(TAG, "ACWR/POL: " + settingsManager.getLayerAcwrPol());
        AppLogger.d(TAG, "7DAY: " + settingsManager.getLayer7day());
        AppLogger.d(TAG, "RHR: " + settingsManager.getLayerRhr());
        AppLogger.d(TAG, "HRV: " + settingsManager.getLayerHrv());
        AppLogger.d(TAG, "Show PAI Time Line: " + settingsManager.getShowPaiTimeLine());
        AppLogger.d(TAG, "==========================================");
    }
}