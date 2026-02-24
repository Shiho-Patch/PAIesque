package org.ojrandom.paiesque.training;

import org.ojrandom.paiesque.logging.AppLogger;

import java.time.LocalDate;
import java.util.*;

/**
 * Calculates advanced training metrics based on sports science research:
 *
 * - EWMA ACWR (Murray et al., 2017) - METRIC_ID=1
 *   Uses Exponentially Weighted Moving Average, works from day 1
 *   Formula: λ = 2/(N+1), acute λ=0.25, chronic λ=0.069
 *   More sensitive for injury risk detection than rolling averages
 *
 * - Polarized Training Score 0-100 (Seiler, 2010; Stöggl & Sperlich, 2014) - METRIC_ID=2
 *   Score = 100 - (|low-targetLow| + |mod-targetMod| + |high-targetHigh|), clamped 0-100
 *   Based on configurable intensity distribution
 *
 * - 7-day rolling sum (acute load) - METRIC_ID=3
 *   Simple sum of last 7 days, used as input for ACWR
 *
 * All metrics store RAW values only. UI handles interpretation and confidence.
 */
public class TrainingMetricsCalculator {
    private static final String TAG = "TrainingMetricsCalculator";

    // EWMA constants (Murray et al., 2017): λ = 2/(N+1)
    private static final double EWMA_LAMBDA_ACUTE = 2.0 / (7.0 + 1.0);    // 0.25
    private static final double EWMA_LAMBDA_CHRONIC = 2.0 / (28.0 + 1.0); // ≈ 0.069

    /**
     * Result container for all metrics for one day and one method
     */
    public static class DailyMetrics {
        public final LocalDate date;
        public final int methodId;
        public final Double acwrEwma;            // EWMA ACWR (METRIC_ID=1) - works from day 1
        public final Double polarizedScore;      // Score 0-100 (METRIC_ID=2)
        public final Double polarizedLowPct;     // % time in low zone
        public final Double polarizedModeratePct; // % time in moderate zone
        public final Double polarizedHighPct;    // % time in high zone
        public final Double rolling7DaySum;      // 7-day rolling sum (METRIC_ID=3)

        public DailyMetrics(LocalDate date, int methodId,
                            Double acwrEwma,
                            Double polarizedScore, Double lowPct, Double modPct, Double highPct,
                            Double rolling7DaySum) {
            this.date = date;
            this.methodId = methodId;
            this.acwrEwma = acwrEwma;
            this.polarizedScore = polarizedScore;
            this.polarizedLowPct = lowPct;
            this.polarizedModeratePct = modPct;
            this.polarizedHighPct = highPct;
            this.rolling7DaySum = rolling7DaySum;
        }
    }

    /**
     * Calculate EWMA ACWR with configurable windows and coupling
     *
     * @param dailyTrimp Map of date -> TRIMP value for one method
     * @param targetDate The date to calculate ACWR for
     * @param acuteWindow Days for acute EWMA (typically 7)
     * @param chronicWindow Days for chronic EWMA (typically 28)
     * @param uncoupled If true, exclude acute window from chronic calculation
     * @return EWMA ACWR value
     */
    public static Double calculateEWMA_ACWR(TreeMap<LocalDate, Double> dailyTrimp,
                                            LocalDate targetDate,
                                            int acuteWindow,
                                            int chronicWindow,
                                            boolean uncoupled) {
        if (dailyTrimp == null || dailyTrimp.isEmpty()) {
            return null;
        }

        // Calculate lambdas from window sizes
        double lambdaAcute = 2.0 / (acuteWindow + 1.0);
        double lambdaChronic = 2.0 / (chronicWindow + 1.0);

        // Get all available data up to target date
        List<Double> availableData = new ArrayList<>();
        for (Map.Entry<LocalDate, Double> entry : dailyTrimp.entrySet()) {
            if (!entry.getKey().isAfter(targetDate)) {
                availableData.add(entry.getValue());
            }
        }

        if (availableData.isEmpty()) {
            return null;
        }

        // For uncoupled mode, we need to know where the acute window ends
        int acuteEndIdx = availableData.size() - 1;
        int acuteStartIdx = Math.max(0, availableData.size() - acuteWindow);

        // Calculate chronic EWMA
        Double chronicEWMA = null;
        int chronicEndIdx = uncoupled ? acuteStartIdx - 1 : availableData.size() - 1;
        int chronicStartIdx = Math.max(0, chronicEndIdx - chronicWindow + 1);

        for (int i = chronicStartIdx; i <= chronicEndIdx; i++) {
            Double load = availableData.get(i);
            if (chronicEWMA == null) {
                chronicEWMA = load;
            } else {
                chronicEWMA = (load * lambdaChronic) + (chronicEWMA * (1 - lambdaChronic));
            }
        }

        // Calculate acute EWMA
        Double acuteEWMA = null;
        for (int i = acuteStartIdx; i <= acuteEndIdx; i++) {
            Double load = availableData.get(i);
            if (acuteEWMA == null) {
                acuteEWMA = load;
            } else {
                acuteEWMA = (load * lambdaAcute) + (acuteEWMA * (1 - lambdaAcute));
            }
        }

        if (acuteEWMA == null || chronicEWMA == null) {
            return null;
        }

        return acuteEWMA / chronicEWMA;
    }

    /**
     * Calculate Polarized Training Score (0-100)
     * Based on configurable intensity distribution
     *
     * Score = max(0, min(100, 100 - (|low-targetLow| + |mod-targetMod| + |high-targetHigh|)))
     *
     * @param totalSeconds Total active seconds in the day
     * @param lowSeconds Seconds in low zone
     * @param moderateSeconds Seconds in moderate zone
     * @param highSeconds Seconds in high zone
     * @param targetLow Target percentage for low zone (e.g., 70.0)
     * @param targetModerate Target percentage for moderate zone (e.g., 10.0)
     * @param targetHigh Target percentage for high zone (e.g., 20.0)
     * @return Polarized score (0-100) and zone percentages
     */
    public static PolarizedResult calculatePolarizedScore(
            double totalSeconds,
            double lowSeconds,
            double moderateSeconds,
            double highSeconds,
            double targetLow,
            double targetModerate,
            double targetHigh) {

        if (totalSeconds == 0) {
            return new PolarizedResult(null, null, null, null);
        }

        double lowPct = (lowSeconds / totalSeconds) * 100;
        double modPct = (moderateSeconds / totalSeconds) * 100;
        double highPct = (highSeconds / totalSeconds) * 100;

        double deviation = Math.abs(lowPct - targetLow) +
                Math.abs(modPct - targetModerate) +
                Math.abs(highPct - targetHigh);

        // Calculate score (0-100) with bounds
        double rawScore = 100 - deviation;
        double score = Math.max(0, Math.min(100, rawScore));

        return new PolarizedResult(score, lowPct, modPct, highPct);
    }

    /**
     * Helper class for Polarized calculation results
     */
    public static class PolarizedResult {
        public final Double score;      // 0-100
        public final Double lowPct;
        public final Double moderatePct;
        public final Double highPct;

        public PolarizedResult(Double score, Double lowPct, Double moderatePct, Double highPct) {
            this.score = score;
            this.lowPct = lowPct;
            this.moderatePct = moderatePct;
            this.highPct = highPct;
        }
    }

    /**
     * Calculate 7-day rolling SUM (acute load)
     * Simple sum of last 7 days (null if no data)
     */
    public static Double calculateRolling7DaySum(TreeMap<LocalDate, Double> dailyTrimp, LocalDate targetDate) {
        if (dailyTrimp == null || dailyTrimp.isEmpty()) {
            return null;
        }

        double sum = 0;
        int count = 0;

        for (int i = 0; i < 7; i++) {
            LocalDate date = targetDate.minusDays(i);
            Double value = dailyTrimp.get(date);
            if (value != null) {
                sum += value;
                count++;
            }
        }

        return count > 0 ? sum : null;
    }
}