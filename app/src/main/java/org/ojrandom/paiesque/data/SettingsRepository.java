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

    // PAI Settings - UPDATED to use new SettingsManager methods
    public PaiSettings getPaiSettings() {
        int restingHR = settingsManager.getRHR();
        int maxHR = settingsManager.getMaxHR();
        boolean manualRHR = settingsManager.isManualRHR();
        String maxHrMode = settingsManager.getHrmaxMode();  // Changed from getMaxHrMode()
        int age = settingsManager.getAge();
        String gender = settingsManager.getGender();
        // maxHRFormula is no longer used - we use maxHrMode instead
        // For backward compatibility, we can pass the mode as the formula
        String maxHRFormula = maxHrMode;  // Use mode as formula

        return new PaiSettings(restingHR, maxHR, maxHrMode, manualRHR, age, gender, maxHRFormula);
    }

    public void savePaiSettings(PaiSettings settings) {
        settingsManager.setRHR(settings.getRestingHR());
        settingsManager.setMaxHR(settings.getMaxHR());
        settingsManager.setManualRHR(settings.isManualRHR());
        settingsManager.setHrmaxMode(settings.getMaxHrMode());  // Changed from setMaxHrMode()
        settingsManager.setAge(settings.getAge());
        settingsManager.setGender(settings.getGender());
        // maxHRFormula is no longer used - we ignore it
        // settingsManager.setMaxHRFormula(settings.getMaxHRFormula()); // REMOVED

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
     * Get chart settings (TRIMP method, date range, layer states, and PAI time line flag)
     * Converts stored start/end dates to end date + duration model
     * Special value: endDate = 0 means "today"
     */
    public ChartSettings getChartSettings() {
        int trimpMethod = settingsManager.getTrimpMethod();
        int startDate = settingsManager.getDateRangeStart();
        int endDate = settingsManager.getDateRangeEnd();

        // Get layer states
        boolean layerTrimp = settingsManager.getLayerTrimp();
        boolean layerAcwrPol = settingsManager.getLayerAcwrPol();
        boolean layer7day = settingsManager.getLayer7day();
        boolean layerRhr = settingsManager.getLayerRhr();
        boolean layerHrv = settingsManager.getLayerHrv();

        // Get PAI time line preference
        boolean showPaiTimeLine = settingsManager.getShowPaiTimeLine();

        AppLogger.d(TAG, "getChartSettings: raw from DB - method=" + trimpMethod +
                ", startDate=" + startDate + ", endDate=" + endDate);

        // If no dates set, return defaults with endDate=0 (today)
        if (startDate == 0 || endDate == 0) {
            AppLogger.d(TAG, "No dates set, returning defaults with endDate=0 (today)");
            return new ChartSettings(trimpMethod, 0, 0,
                    layerTrimp, layerAcwrPol, layer7day, layerRhr, layerHrv,
                    showPaiTimeLine);
        }

        // Calculate duration from start and end dates
        int duration = calculateDuration(startDate, endDate);

        AppLogger.d(TAG, "getChartSettings: converted - method=" + trimpMethod +
                ", endDate=" + endDate + ", duration=" + duration +
                ", layers: TRIMP=" + layerTrimp +
                ", ACWR/POL=" + layerAcwrPol +
                ", 7DAY=" + layer7day +
                ", RHR=" + layerRhr +
                ", HRV=" + layerHrv +
                ", showPaiTimeLine=" + showPaiTimeLine);

        return new ChartSettings(trimpMethod, endDate, duration,
                layerTrimp, layerAcwrPol, layer7day, layerRhr, layerHrv,
                showPaiTimeLine);
    }

    /**
     * Save chart settings
     * Converts end date + duration model to start/end dates for storage
     * Special value: endDate = 0 means "today" (will be resolved at display time)
     */
    public void saveChartSettings(ChartSettings settings) {
        settingsManager.setTrimpMethod(settings.getTrimpMethod());

        // Save layer states
        settingsManager.setLayerTrimp(settings.isLayerTrimp());
        settingsManager.setLayerAcwrPol(settings.isLayerAcwrPol());
        settingsManager.setLayer7day(settings.isLayer7day());
        settingsManager.setLayerRhr(settings.isLayerRhr());
        settingsManager.setLayerHrv(settings.isLayerHrv());

        // Save PAI time line preference
        settingsManager.setShowPaiTimeLine(settings.isShowPaiTimeLine());

        if (settings.getEndDate() != 0 && settings.getDuration() != 0) {
            // Calculate start date from end date and duration
            int startDate = calculateStartDate(settings.getEndDate(), settings.getDuration());

            AppLogger.d(TAG, "saveChartSettings: About to set startDate=" + startDate +
                    ", endDate=" + settings.getEndDate() +
                    (settings.getEndDate() == 0 ? " (TODAY)" : ""));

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
            // Clear settings (endDate=0 means use today dynamically)
            AppLogger.d(TAG, "saveChartSettings: Clearing settings - setting startDate=0, endDate=0 (TODAY)");

            settingsManager.setDateRangeStart(0);
            settingsManager.setDateRangeEnd(0);

            AppLogger.d(TAG, "Saved chart settings with endDate=0 (today)" +
                    ", layers: TRIMP=" + settings.isLayerTrimp() +
                    ", ACWR/POL=" + settings.isLayerAcwrPol() +
                    ", 7DAY=" + settings.isLayer7day() +
                    ", RHR=" + settings.isLayerRhr() +
                    ", HRV=" + settings.isLayerHrv() +
                    ", showPaiTimeLine=" + settings.isShowPaiTimeLine());
        }
    }

    /**
     * Calculate start date from end date and duration
     * If endDate is 0 (today), use current date
     */
    private int calculateStartDate(int endDate, int duration) {
        try {
            LocalDate end;
            if (endDate == 0) {
                // Today
                end = LocalDate.now();
                AppLogger.d(TAG, "calculateStartDate: endDate=0, using today: " + end);
            } else {
                int year = endDate / 10000;
                int month = (endDate % 10000) / 100;
                int day = endDate % 100;
                end = LocalDate.of(year, month, day);
            }

            LocalDate start = end.minusDays(duration - 1);
            int result = start.getYear() * 10000 + start.getMonthValue() * 100 + start.getDayOfMonth();

            AppLogger.d(TAG, "calculateStartDate: end=" + end + ", duration=" + duration +
                    ", start=" + start + " -> " + result);

            return result;
        } catch (Exception e) {
            AppLogger.e(TAG, "Error calculating start date", e);
            return endDate == 0 ? localDateToInt(LocalDate.now()) : endDate;
        }
    }

    /**
     * Calculate duration from start and end dates
     */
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

            int duration = (int) java.time.temporal.ChronoUnit.DAYS.between(start, end) + 1;

            AppLogger.d(TAG, "calculateDuration: start=" + start + ", end=" + end + " -> " + duration);

            return duration;
        } catch (Exception e) {
            AppLogger.e(TAG, "Error calculating duration", e);
            return 30; // default fallback
        }
    }

    // Calculated Health Data
    public HealthData getCalculatedHealthData(int deviceId) {
        boolean hasRHRData = false;
        boolean hasMaxHRData = false;
        int restingHR = 0;
        int maxHR = 0;

        try {
            // Try to get calculated RHR from database
            TreeMap<LocalDate, Integer> historicalRHR = DataManager.getInstance(settingsManager.getContext())
                    .getPaiesqueDBManager()
                    .loadHistoricalRHR(deviceId);

            if (historicalRHR != null && !historicalRHR.isEmpty()) {
                // Get the most recent RHR value
                restingHR = historicalRHR.lastEntry().getValue();
                hasRHRData = true;
                AppLogger.d(TAG, "Found calculated RHR: " + restingHR + " bpm");
            }

            // Try to get measured max HR from database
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
        private final String maxHRFormula; // Kept for backward compatibility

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

        // Getters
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

        // Getters
        public int getStartHour() { return startHour; }
        public int getStartMinute() { return startMinute; }
        public int getEndHour() { return endHour; }
        public int getEndMinute() { return endMinute; }
    }

    public static class ChartSettings {
        private final int trimpMethod;
        private final int endDate;   // YYYYMMDD (0 = today)
        private final int duration;   // number of days
        private final boolean layerTrimp;
        private final boolean layerAcwrPol;
        private final boolean layer7day;
        private final boolean layerRhr;
        private final boolean layerHrv;
        private final boolean showPaiTimeLine;  // NEW: Flag for PAI time correlation line

        // Original constructor (for backward compatibility)
        public ChartSettings(int trimpMethod, int endDate, int duration) {
            this(trimpMethod, endDate, duration,
                    AppConstants.ChartPreferences.DEFAULT_LAYER_TRIMP,
                    AppConstants.ChartPreferences.DEFAULT_LAYER_ACWR_POL,
                    AppConstants.ChartPreferences.DEFAULT_LAYER_7DAY,
                    AppConstants.ChartPreferences.DEFAULT_LAYER_RHR,
                    AppConstants.ChartPreferences.DEFAULT_LAYER_HRV,
                    AppConstants.ChartPreferences.DEFAULT_SHOW_PAI_TIME_LINE);
        }

        // Constructor with layers only (backward compatibility)
        public ChartSettings(int trimpMethod, int endDate, int duration,
                             boolean layerTrimp, boolean layerAcwrPol, boolean layer7day,
                             boolean layerRhr, boolean layerHrv) {
            this(trimpMethod, endDate, duration, layerTrimp, layerAcwrPol, layer7day,
                    layerRhr, layerHrv, AppConstants.ChartPreferences.DEFAULT_SHOW_PAI_TIME_LINE);
        }

        // New full constructor with layers and PAI time line flag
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
        public boolean isShowPaiTimeLine() { return showPaiTimeLine; }  // NEW getter

        @Override
        public String toString() {
            return "ChartSettings{method=" + trimpMethod +
                    ", endDate=" + (endDate == 0 ? "TODAY" : String.valueOf(endDate)) +
                    ", duration=" + duration +
                    ", TRIMP=" + layerTrimp +
                    ", ACWR/POL=" + layerAcwrPol +
                    ", 7DAY=" + layer7day +
                    ", RHR=" + layerRhr +
                    ", HRV=" + layerHrv +
                    ", showPaiTimeLine=" + showPaiTimeLine + "}";
        }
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

    /**
     * Get chart zoom factor
     */
    public float getChartZoomFactor() {
        return settingsManager.getChartZoomFactor();
    }

    /**
     * Save chart zoom factor
     */
    public void saveChartZoomFactor(float zoomFactor) {
        settingsManager.setChartZoomFactor(zoomFactor);
        AppLogger.d(TAG, "Saved chart zoom factor: " + zoomFactor);
    }

    /**
     * Get polarized training targets
     */
    public double getPolarizedTargetLow() {
        return settingsManager.getPolarizedTargetLow();
    }

    public double getPolarizedTargetModerate() {
        return settingsManager.getPolarizedTargetModerate();
    }

    public double getPolarizedTargetHigh() {
        return settingsManager.getPolarizedTargetHigh();
    }

    /**
     * Convert LocalDate to YYYYMMDD integer format
     */
    private int localDateToInt(LocalDate date) {
        return date.getYear() * 10000 + date.getMonthValue() * 100 + date.getDayOfMonth();
    }

    /**
     * Convert YYYYMMDD integer to LocalDate
     */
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

    /**
     * Debug method to verify layer states are persisted
     */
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