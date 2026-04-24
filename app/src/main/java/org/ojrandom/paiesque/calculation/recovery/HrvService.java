package org.ojrandom.paiesque.calculation.recovery;

import org.ojrandom.paiesque.data.models.HrvReading;
import org.ojrandom.paiesque.managers.SettingsManager;
import org.ojrandom.paiesque.calculation.recovery.models.HrvResult;
import org.ojrandom.paiesque.logging.AppLogger;

import java.time.LocalDate;
import java.util.List;

public class HrvService {
    private static final String TAG = "HrvService";
    private final SimpleHrvCalculator calculator;
    private final SettingsManager settingsManager;
    private final int deviceId;

    public HrvService(SettingsManager settingsManager, int deviceId) {
        this.settingsManager = settingsManager;
        this.deviceId = deviceId;
        this.calculator = new SimpleHrvCalculator();
    }

    /**
     * Compute the daily HRV average for a single day.
     * Returns null if the data is insufficient.
     */
    public HrvResult processDay(LocalDate date,
                                List<HrvReading> readings,
                                int startMinutes,
                                int endMinutes) {
        return calculator.calculateDailyHRV(readings, startMinutes, endMinutes);
    }
}