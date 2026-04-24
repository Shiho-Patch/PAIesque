package org.ojrandom.paiesque.calculation.recovery;

import org.ojrandom.paiesque.data.models.DailyHeartRates;
import org.ojrandom.paiesque.managers.SettingsManager;
import org.ojrandom.paiesque.calculation.recovery.models.RhrResult;
import org.ojrandom.paiesque.calculation.recovery.rhr.HistoricalBaseline;
import org.ojrandom.paiesque.logging.AppLogger;

import java.time.LocalDate;
import java.util.*;

public class RHRService {
    private static final String TAG = "RHRService";
    private final SimpleRHRCalculator calculator;
    private final SettingsManager settingsManager;
    private final int deviceId;

    public RHRService(SettingsManager settingsManager, int deviceId) {
        this.settingsManager = settingsManager;
        this.deviceId = deviceId;
        this.calculator = new SimpleRHRCalculator();
    }

    /**
     * Calculate the RHR baseline from historical data.
     * For full recalculations a safe default baseline is returned.
     */
    public HistoricalBaseline calculateBaseline(TreeMap<LocalDate, Integer> historicalRHR,
                                                boolean isFullRecalculation) {
        if (isFullRecalculation) {
            AppLogger.i(TAG, String.format("deviceId=%d: Full recalculation - using default baseline (median=65, max=90)", deviceId));
            return new HistoricalBaseline(65, 15, 0, 100, 90);
        }
        if (historicalRHR.isEmpty()) {
            AppLogger.i(TAG, String.format("deviceId=%d: No historical data - using default baseline", deviceId));
            return new HistoricalBaseline(65, 15, 0, 100, 90);
        }
        List<Integer> recent = new ArrayList<>();
        LocalDate cutoff = LocalDate.now().minusDays(30);
        for (Map.Entry<LocalDate, Integer> entry : historicalRHR.entrySet()) {
            if (!entry.getKey().isBefore(cutoff)) {
                recent.add(entry.getValue());
            }
        }
        if (recent.isEmpty()) {
            recent = new ArrayList<>(historicalRHR.values());
        }
        Collections.sort(recent);
        int median = recent.get(recent.size() / 2);
        int personalizedMax = Math.min(100, median + 20);
        AppLogger.i(TAG, String.format("deviceId=%d: Incremental calculation - using personalized baseline from %d historical values (median=%d, max=%d)",
                deviceId, recent.size(), median, personalizedMax));
        return new HistoricalBaseline(median, 0, 0, 120, personalizedMax);
    }

    /**
     * Compute the daily resting heart rate for a single day.
     * Returns null if the data is insufficient.
     */
    public RhrResult processDay(LocalDate date,
                                List<DailyHeartRates.HeartRateRecord> records,
                                int startMinutes,
                                int endMinutes,
                                HistoricalBaseline baseline) {
        List<Map<String, String>> converted = convertToMapFormat(records);
        return calculator.calculateDailyRHR(converted, date, startMinutes, endMinutes, baseline);
    }

    private List<Map<String, String>> convertToMapFormat(List<DailyHeartRates.HeartRateRecord> records) {
        List<Map<String, String>> result = new ArrayList<>();
        for (DailyHeartRates.HeartRateRecord record : records) {
            Map<String, String> entry = new HashMap<>();
            entry.put("HEART_RATE", String.valueOf(record.getHeartRate()));
            entry.put("MINUTES_OF_DAY", String.valueOf(record.getMinutesOfDay()));
            entry.put("TIMESTAMP", String.valueOf(record.getTimestamp()));
            result.add(entry);
        }
        return result;
    }
}