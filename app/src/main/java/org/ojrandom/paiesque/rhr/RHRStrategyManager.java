package org.ojrandom.paiesque.rhr;

import android.util.Log;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public class RHRStrategyManager {
    private static final String TAG = "RHRStrategyManager";
    private final RHRCalculator calculator;

    public RHRStrategyManager(RHRCalculator calculator) {
        this.calculator = calculator;
    }

    public RhrResult calculateBestRHR(List<Map<String, String>> data, LocalDate date) {
        HistoricalBaseline baseline = calculator.calculateHistoricalBaseline();

        Log.d(TAG, "Calculating RHR for " + (date != null ? date : "period") +
                " with " + data.size() + " data points");

        // Priority 1: Sleep strategy (most reliable)
        RhrResult sleepResult = trySleepStrategy(data, date, baseline);
        if (sleepResult != null) {
            Log.d(TAG, "Using sleep strategy result: " + sleepResult.getRhrValue() + " bpm");
            return sleepResult;
        }

        // Priority 2: Fallback strategy
        RhrResult fallbackResult = tryFallbackStrategy(data, date, baseline);
        if (fallbackResult != null) {
            Log.d(TAG, "Using fallback strategy result: " + fallbackResult.getRhrValue() + " bpm");
            return fallbackResult;
        }

        Log.d(TAG, "No valid RHR result found");
        return null;
    }

    private RhrResult trySleepStrategy(List<Map<String, String>> data, LocalDate date, HistoricalBaseline baseline) {
        SleepRHRStrategy sleepStrategy = new SleepRHRStrategy(calculator);

        if (!sleepStrategy.isEnabled(calculator)) {
            Log.d(TAG, "Sleep strategy disabled");
            return null;
        }

        try {
            int rhr = sleepStrategy.calculateRHR(data, date, baseline);
            if (rhr != -1 && calculator.isPlausibleRHR(rhr, baseline)) {
                return new RhrResult(rhr, sleepStrategy.getStrategyName(), data.size());
            }
        } catch (Exception e) {
            Log.e(TAG, "Sleep strategy failed", e);
        }

        return null;
    }

    private RhrResult tryFallbackStrategy(List<Map<String, String>> data, LocalDate date, HistoricalBaseline baseline) {
        // Create new instance each time to reset the strategy tracking
        FallbackRHRStrategy fallbackStrategy = new FallbackRHRStrategy(calculator);

        try {
            int rhr = fallbackStrategy.calculateRHR(data, date, baseline);
            if (rhr != -1 && calculator.isPlausibleRHR(rhr, baseline)) {
                return new RhrResult(rhr, fallbackStrategy.getStrategyName(), data.size());
            }
        } catch (Exception e) {
            Log.e(TAG, "Fallback strategy failed", e);
        }

        return null;
    }
}