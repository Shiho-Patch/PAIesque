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

    // PAI Settings
    public PaiSettings getPaiSettings() {
        int restingHR = settingsManager.getRHR();
        int maxHR = settingsManager.getMaxHR();
        boolean manualRHR = settingsManager.isManualRHR();
        String maxHrMode = settingsManager.getMaxHrMode();
        int age = settingsManager.getAge();
        String gender = settingsManager.getGender();
        String maxHRFormula = settingsManager.getMaxHRFormula();

        return new PaiSettings(restingHR, maxHR, maxHrMode, manualRHR, age, gender, maxHRFormula);
    }

    public void savePaiSettings(PaiSettings settings) {
        settingsManager.setRHR(settings.getRestingHR());
        settingsManager.setMaxHR(settings.getMaxHR());
        settingsManager.setManualRHR(settings.isManualRHR());
        settingsManager.setMaxHrMode(settings.getMaxHrMode());
        settingsManager.setAge(settings.getAge());
        settingsManager.setGender(settings.getGender());
        settingsManager.setMaxHRFormula(settings.getMaxHRFormula());

        AppLogger.d(TAG, "Saved PAI settings: RHR=" + settings.getRestingHR() +
                ", MaxHR=" + settings.getMaxHR() +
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

    // Data classes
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
}