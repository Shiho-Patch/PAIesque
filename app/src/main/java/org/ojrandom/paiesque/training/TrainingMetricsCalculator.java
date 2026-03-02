package org.ojrandom.paiesque.training;

import org.ojrandom.paiesque.logging.AppLogger;

import java.time.LocalDate;
import java.util.*;

/**
 * Calculates advanced training metrics based on sports science research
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

        // Existing metrics
        public final Double acwrEwma;                    // METRIC_ID=1
        public final Double polarizedScore;              // METRIC_ID=2
        public final Double polarizedLowPct;             // stored with METRIC_ID=2
        public final Double polarizedModeratePct;        // stored with METRIC_ID=2
        public final Double polarizedHighPct;            // stored with METRIC_ID=2
        public final Double rolling7DaySum;              // METRIC_ID=3

        // NEW: 7-day rolling sums of scores by zone (METRIC_ID=7)
        public final Double rollingScoreLow;
        public final Double rollingScoreModerate;
        public final Double rollingScoreHigh;

        // 7-day rolling sums of time (METRIC_ID=5)
        public final Double rollingTimeLowSeconds;
        public final Double rollingTimeModerateSeconds;
        public final Double rollingTimeHighSeconds;

        // Daily zone percentages (METRIC_ID=6)
        public final Double zoneLowPct;
        public final Double zoneModeratePct;
        public final Double zoneHighPct;
        public final Double zoneLowModPct;                // low + moderate for chart lines

        // Rolling polarized score (METRIC_ID=4)
        public final Double rollingPolarizedScore;

        /**
         * Result container for EWMA calculations
         */
        public static class EwmaResult {
            public final Double ewma7d;
            public final Double ewma30d;
            public final Double acwr;

            public EwmaResult(Double ewma7d, Double ewma30d, Double acwr) {
                this.ewma7d = ewma7d;
                this.ewma30d = ewma30d;
                this.acwr = acwr;
            }
        }

        public DailyMetrics(LocalDate date, int methodId,
                            Double acwrEwma,
                            Double polarizedScore, Double lowPct, Double modPct, Double highPct,
                            Double rolling7DaySum,
                            Double rollingScoreLow, Double rollingScoreModerate, Double rollingScoreHigh,
                            Double rollingTimeLowSeconds, Double rollingTimeModerateSeconds, Double rollingTimeHighSeconds,
                            Double zoneLowPct, Double zoneModeratePct, Double zoneHighPct, Double zoneLowModPct,
                            Double rollingPolarizedScore) {
            this.date = date;
            this.methodId = methodId;
            this.acwrEwma = acwrEwma;
            this.polarizedScore = polarizedScore;
            this.polarizedLowPct = lowPct;
            this.polarizedModeratePct = modPct;
            this.polarizedHighPct = highPct;
            this.rolling7DaySum = rolling7DaySum;

            // NEW assignments
            this.rollingScoreLow = rollingScoreLow;
            this.rollingScoreModerate = rollingScoreModerate;
            this.rollingScoreHigh = rollingScoreHigh;

            this.rollingTimeLowSeconds = rollingTimeLowSeconds;
            this.rollingTimeModerateSeconds = rollingTimeModerateSeconds;
            this.rollingTimeHighSeconds = rollingTimeHighSeconds;
            this.zoneLowPct = zoneLowPct;
            this.zoneModeratePct = zoneModeratePct;
            this.zoneHighPct = zoneHighPct;
            this.zoneLowModPct = zoneLowModPct;
            this.rollingPolarizedScore = rollingPolarizedScore;
        }
    }

    // Add this inner class at the top of TrainingMetricsCalculator.java
    /**
     * Result container for EWMA calculations
     */
    public static class EwmaResult {
        public final Double ewma7d;
        public final Double ewma30d;
        public final Double acwr;

        public EwmaResult(Double ewma7d, Double ewma30d, Double acwr) {
            this.ewma7d = ewma7d;
            this.ewma30d = ewma30d;
            this.acwr = acwr;
        }
    }

// Replace the existing calculateEWMA_ACWR method with this new version
    /**
     * Calculate EWMA ACWR with configurable windows and coupling
     * Returns 7-day EWMA, 30-day EWMA, and ACWR ratio
     */
    public static EwmaResult calculateEWMA_ACWR(TreeMap<LocalDate, Double> dailyTrimp,
                                                LocalDate targetDate,
                                                int acuteWindow,
                                                int chronicWindow,
                                                boolean uncoupled) {
        if (dailyTrimp == null || dailyTrimp.isEmpty()) {
            return null;
        }

        double lambdaAcute = 2.0 / (acuteWindow + 1.0);
        double lambdaChronic = 2.0 / (chronicWindow + 1.0);

        List<Double> availableData = new ArrayList<>();
        for (Map.Entry<LocalDate, Double> entry : dailyTrimp.entrySet()) {
            if (!entry.getKey().isAfter(targetDate)) {
                availableData.add(entry.getValue());
            }
        }

        if (availableData.isEmpty()) {
            return null;
        }

        int acuteEndIdx = availableData.size() - 1;
        int acuteStartIdx = Math.max(0, availableData.size() - acuteWindow);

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

        double acwr = acuteEWMA / chronicEWMA;
        return new EwmaResult(acuteEWMA, chronicEWMA, acwr);
    }

    /**
     * Calculate Polarized Training Score (0-100) and zone percentages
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
            return new PolarizedResult(null, null, null, null, null);
        }

        double lowPct = (lowSeconds / totalSeconds) * 100;
        double modPct = (moderateSeconds / totalSeconds) * 100;
        double highPct = (highSeconds / totalSeconds) * 100;

        double deviation = Math.abs(lowPct - targetLow) +
                Math.abs(modPct - targetModerate) +
                Math.abs(highPct - targetHigh);

        double rawScore = 100 - deviation;
        double score = Math.max(0, Math.min(100, rawScore));

        return new PolarizedResult(score, lowPct, modPct, highPct, lowPct + modPct);
    }

    /**
     * Helper class for Polarized calculation results
     */
    public static class PolarizedResult {
        public final Double score;
        public final Double lowPct;
        public final Double moderatePct;
        public final Double highPct;
        public final Double lowModPct;

        public PolarizedResult(Double score, Double lowPct, Double moderatePct, Double highPct, Double lowModPct) {
            this.score = score;
            this.lowPct = lowPct;
            this.moderatePct = moderatePct;
            this.highPct = highPct;
            this.lowModPct = lowModPct;
        }
    }

    /**
     * Calculate 7-day rolling SUM (acute load)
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

    /**
     * NEW: Calculate 7-day rolling time sums from daily zone seconds
     */
    public static double[] calculateRollingTimeSums(TreeMap<LocalDate, double[]> zoneSecondsMap,
                                                    LocalDate targetDate) {
        if (zoneSecondsMap == null || zoneSecondsMap.isEmpty()) {
            return null;
        }

        double lowSum = 0;
        double modSum = 0;
        double highSum = 0;
        int count = 0;

        for (int i = 0; i < 7; i++) {
            LocalDate date = targetDate.minusDays(i);
            double[] zones = zoneSecondsMap.get(date);
            if (zones != null && zones.length == 3) {
                lowSum += zones[0];
                modSum += zones[1];
                highSum += zones[2];
                count++;
            }
        }

        return count > 0 ? new double[]{lowSum, modSum, highSum} : null;
    }

    /**
     * Calculates a polarized training score (0-100) based on how actual intensity zone
     * distribution compares to target percentages.
     *
     * Scoring logic:
     * - Only UNDER-performance in a zone reduces the score
     * - Meeting or EXCEEDING a zone target results in no penalty for that zone
     * - The final score = 100 - (sum of all zone penalties)
     *
     * Examples with targets: Low=70%, Moderate=10%, High=20%:
     *
     * Case 1: Actual = 60% Low, 15% Moderate, 25% High
     *   Low:  target 70% - actual 60% = 10 point penalty
     *   Mod:  target 10% - actual 15% = 0 penalty (exceeded)
     *   High: target 20% - actual 25% = 0 penalty (exceeded)
     *   Total penalty = 10 → Score = 90
     *
     * Case 2: Actual = 80% Low, 5% Moderate, 15% High
     *   Low:  target 70% - actual 80% = 0 penalty (exceeded)
     *   Mod:  target 10% - actual 5%  = 5 point penalty
     *   High: target 20% - actual 15% = 5 point penalty
     *   Total penalty = 10 → Score = 90
     *
     * Case 3: Actual = 90% Low, 5% Moderate, 5% High
     *   Low:  target 70% - actual 90% = 0 penalty (exceeded)
     *   Mod:  target 10% - actual 5%  = 5 point penalty
     *   High: target 20% - actual 5%  = 15 point penalty
     *   Total penalty = 20 → Score = 80
     *
     * Case 4: Perfect match = 70% Low, 10% Moderate, 20% High
     *   All zones meet targets → Total penalty = 0 → Score = 100
     *
     * The score is capped between 0-100.
     */
    public static Double calculateRollingPolarizedScore(double[] rollingTimeSeconds,
                                                        double targetLow,
                                                        double targetModerate,
                                                        double targetHigh) {
        if (rollingTimeSeconds == null || rollingTimeSeconds.length != 3) {
            return null;
        }

        double totalSeconds = rollingTimeSeconds[0] + rollingTimeSeconds[1] + rollingTimeSeconds[2];
        if (totalSeconds == 0) {
            return null;
        }

        double lowPct = (rollingTimeSeconds[0] / totalSeconds) * 100;
        double modPct = (rollingTimeSeconds[1] / totalSeconds) * 100;
        double highPct = (rollingTimeSeconds[2] / totalSeconds) * 100;

        // Only penalize if actual is BELOW target
        // Exceeding target is fine (no penalty)
        double lowDeviation = Math.max(0, targetLow - lowPct);
        double modDeviation = Math.max(0, targetModerate - modPct);
        double highDeviation = Math.max(0, targetHigh - highPct);

        double totalDeviation = lowDeviation + modDeviation + highDeviation;
        double rawScore = 100 - totalDeviation;

        return Math.max(0, Math.min(100, rawScore));
    }
}