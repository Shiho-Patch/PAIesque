// SettingsRepository.java - NEW CLASS
package org.ojrandom.paiesque.data;

import android.util.Log;

public class SettingsRepository {
    private static final String TAG = "SettingsRepository";
    private final SettingsManager settingsManager;

    public SettingsRepository(SettingsManager settingsManager) {
        this.settingsManager = settingsManager;
    }

    public PaiSettings getPaiSettings() {
        return new PaiSettings(
                settingsManager.getRHR(),
                settingsManager.getMaxHR(),
                settingsManager.isManualMaxHR(),
                settingsManager.getAge(),
                settingsManager.getGender(),
                settingsManager.getMaxHRFormula()
        );
    }

    public SleepSettings getSleepSettings() {
        return new SleepSettings(
                settingsManager.getSleepStartHour(),
                settingsManager.getSleepStartMinute(),
                settingsManager.getSleepEndHour(),
                settingsManager.getSleepEndMinute()
        );
    }

    public void savePaiSettings(PaiSettings settings) {
        settingsManager.setRHR(settings.getRestingHR());
        settingsManager.setMaxHR(settings.getMaxHR());
        settingsManager.setManualMaxHR(settings.isManualMaxHR());
        settingsManager.setAge(settings.getAge());
        settingsManager.setGender(settings.getGender());
        settingsManager.setMaxHRFormula(settings.getMaxHRFormula());
        settingsManager.markSettingsAsChanged();
        Log.d(TAG, "PAI settings saved");
    }

    public void saveSleepSettings(SleepSettings settings) {
        settingsManager.setSleepTimes(
                settings.getStartHour(),
                settings.getStartMinute(),
                settings.getEndHour(),
                settings.getEndMinute()
        );
        Log.d(TAG, "Sleep settings saved");
    }

    public static class PaiSettings {
        private final int restingHR;
        private final int maxHR;
        private final boolean manualMaxHR;
        private final int age;
        private final String gender;
        private final String maxHRFormula;

        public PaiSettings(int restingHR, int maxHR, boolean manualMaxHR, int age, String gender, String maxHRFormula) {
            this.restingHR = restingHR;
            this.maxHR = maxHR;
            this.manualMaxHR = manualMaxHR;
            this.age = age;
            this.gender = gender;
            this.maxHRFormula = maxHRFormula;
        }

        // Getters
        public int getRestingHR() { return restingHR; }
        public int getMaxHR() { return maxHR; }
        public boolean isManualMaxHR() { return manualMaxHR; }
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

        public String getStartTimeString() {
            return String.format("%02d:%02d", startHour, startMinute);
        }

        public String getEndTimeString() {
            return String.format("%02d:%02d", endHour, endMinute);
        }
    }
}