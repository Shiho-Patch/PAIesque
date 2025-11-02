package org.ojrandom.paiesque.rhr;

import android.util.Log;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class SleepRHRStrategy implements RHRStrategy {
    private static final int MIN_SLEEP_READINGS = 30;
    private final RHRCalculator calculator;
    private static final int MAX_SLEEP_HR = 100;

    public SleepRHRStrategy(RHRCalculator calculator) {
        this.calculator = calculator;
    }

    @Override
    public int calculateRHR(List<Map<String, String>> data, LocalDate date, HistoricalBaseline baseline) {
        if (!isEnabled(calculator)) {
            return -1;
        }

        List<Integer> sleepHRs = new ArrayList<>();
        int sleepStart = calculator.getSleepStartTotalMinutes();
        int sleepEnd = calculator.getSleepEndTotalMinutes();

        // Use baseline.personalizedMax instead of hardcoded MAX_SLEEP_HR
        int maxSleepHR = Math.min(100, baseline.personalizedMax); // Conservative upper bound

        for (Map<String, String> entry : data) {
            try {
                int hr = Integer.parseInt(entry.get("HEART_RATE"));
                String minutesStr = entry.get("MINUTES_OF_DAY");
                if (minutesStr != null) {
                    int minutesOfDay = Integer.parseInt(minutesStr);
                    // Use baseline-based filtering instead of hardcoded value
                    if (isDuringSleepTime(minutesOfDay, sleepStart, sleepEnd) && hr <= maxSleepHR) {
                        sleepHRs.add(hr);
                    }
                }
            } catch (Exception e) {
                continue;
            }
        }

        if (sleepHRs.size() < MIN_SLEEP_READINGS) {
            Log.d("RHRCalculator", (date != null ? date + ": " : "") +
                    "Insufficient sleep data: " + sleepHRs.size() + " readings");
            return -1;
        }

        int result = calculator.calculateRobustMinimum(sleepHRs,
                getStrategyName() + (date != null ? "-" + date : ""), true);

        Log.d("RHRCalculator", (date != null ? date + ": " : "") +
                "Sleep RHR: " + result + " bpm from " + sleepHRs.size() + " readings");

        return result;
    }

    private boolean isDuringSleepTime(int minutesOfDay, int sleepStart, int sleepEnd) {
        if (sleepStart <= sleepEnd) {
            return minutesOfDay >= sleepStart && minutesOfDay <= sleepEnd;
        } else {
            return minutesOfDay >= sleepStart || minutesOfDay <= sleepEnd;
        }
    }

    @Override
    public String getStrategyName() {
        return "SleepAnalysis";
    }

    @Override
    public boolean isEnabled(RHRCalculator calculator) {
        return calculator.isValidSleepTimeConfiguration();
    }
}