package org.ojrandom.paiesque.rhr;

import android.util.Log;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

public class FallbackRHRStrategy implements RHRStrategy {
    private static final int MAX_HR_DIFF_FOR_STABLE = 10;
    private static final int REQUIRED_STABLE_PERIOD_LENGTH = 5;

    private final RHRCalculator calculator;
    private String actualStrategyUsed;

    public FallbackRHRStrategy(RHRCalculator calculator) {
        this.calculator = calculator;
    }

    @Override
    public int calculateRHR(List<Map<String, String>> data, LocalDate date, HistoricalBaseline baseline) {
        // Reset tracking
        actualStrategyUsed = "FallbackAnalysis"; // Default

        // First try stable periods approach (more reliable)
        int stableRHR = calculateStablePeriodsRHR(data, baseline);
        if (stableRHR != -1) {
            Log.d("RHRCalculator", "Using stable periods RHR: " + stableRHR + " bpm");
            actualStrategyUsed = "StablePeriods";
            return stableRHR;
        }

        // Fall back to percentile approach (statistical fallback)
        int percentileRHR = calculatePercentileRHR(data, baseline);
        if (percentileRHR != -1) {
            Log.d("RHRCalculator", "Using percentile RHR: " + percentileRHR + " bpm");
            actualStrategyUsed = "Percentile";
            return percentileRHR;
        }

        return -1; // Return -1 if both strategies fail
    }

    @Override
    public String getStrategyName() {
        return actualStrategyUsed;
    }

    /**
     * Original StablePeriods implementation: Find periods of stable low heart rates
     */
    private int calculateStablePeriodsRHR(List<Map<String, String>> data, HistoricalBaseline baseline) {
        List<Integer> candidateRHRs = new ArrayList<>();
        List<Integer> currentPeriod = new ArrayList<>();
        long lastTimestamp = -1;

        // Sort data by timestamp for period analysis
        List<Map<String, String>> sortedData = new ArrayList<>(data);
        sortedData.sort(Comparator.comparing(entry -> Long.parseLong(entry.get("TIMESTAMP"))));

        int periodsFound = 0;

        for (Map<String, String> entry : sortedData) {
            try {
                long timestamp = Long.parseLong(entry.get("TIMESTAMP"));
                int hr = Integer.parseInt(entry.get("HEART_RATE"));

                if (!calculator.isRHRCandidate(hr, baseline)) {
                    continue;
                }

                boolean isContinuous = (lastTimestamp != -1 && timestamp - lastTimestamp <= 300); // 5 minutes
                boolean isStable = currentPeriod.isEmpty() ||
                        Math.abs(hr - calculator.getMedian(currentPeriod)) <= MAX_HR_DIFF_FOR_STABLE;

                if (isContinuous && isStable) {
                    currentPeriod.add(hr);
                } else {
                    if (currentPeriod.size() >= REQUIRED_STABLE_PERIOD_LENGTH) {
                        int periodMedian = calculator.getMedian(currentPeriod);
                        if (calculator.isPlausibleRHR(periodMedian, baseline)) {
                            candidateRHRs.add(periodMedian);
                            periodsFound++;
                        }
                    }
                    currentPeriod.clear();
                    currentPeriod.add(hr);
                }
                lastTimestamp = timestamp;

            } catch (Exception e) {
                continue;
            }
        }

        // Check final period
        if (currentPeriod.size() >= REQUIRED_STABLE_PERIOD_LENGTH) {
            int periodMedian = calculator.getMedian(currentPeriod);
            if (calculator.isPlausibleRHR(periodMedian, baseline)) {
                candidateRHRs.add(periodMedian);
                periodsFound++;
            }
        }

        if (candidateRHRs.isEmpty()) {
            Log.d("RHRCalculator", "No stable periods found");
            return -1;
        }

        int result = calculator.calculateRobustMinimum(candidateRHRs, "StablePeriods", false);
        Log.d("RHRCalculator", "Stable periods RHR=" + result + " bpm from " + periodsFound + " periods");
        return result;
    }

    /**
     * Original Percentile implementation: Statistical analysis of all plausible heart rates
     */
    private int calculatePercentileRHR(List<Map<String, String>> data, HistoricalBaseline baseline) {
        List<Integer> plausibleHRs = new ArrayList<>();

        for (Map<String, String> entry : data) {
            try {
                int hr = Integer.parseInt(entry.get("HEART_RATE"));

                // Include all heart rates below personalized max (no lower bound filtering)
                if (hr <= baseline.personalizedMax) {
                    plausibleHRs.add(hr);
                }
            } catch (Exception e) {
                continue;
            }
        }

        if (plausibleHRs.size() < 30) {
            Log.d("RHRCalculator", "Insufficient data for percentile: " + plausibleHRs.size() + " values");
            return -1;
        }

        int result = calculator.calculateRobustMinimum(plausibleHRs, "Percentile", false);
        Log.d("RHRCalculator", "Percentile RHR=" + result + " bpm from " + plausibleHRs.size() + " values");
        return result;
    }

    @Override
    public boolean isEnabled(RHRCalculator calculator) {
        return true;
    }
}