package org.ojrandom.paiesque.training;

import org.ojrandom.paiesque.data.repositories.TrimpRepository;
import org.ojrandom.paiesque.logging.AppLogger;

import java.time.LocalDate;
import java.util.*;

/**
 * Calculates advanced training metrics based on sports science research
 * Now returns structured data for storage in TRIMP_SCORES table
 */
public class TrainingMetricsCalculator {
    private static final String TAG = "TrainingMetricsCalculator";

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
     * Calculate 7-day rolling time sums from daily zone seconds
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
     * Calculate 7-day rolling score sums from daily zone scores
     */
    public static double[] calculateRollingScoreSums(TreeMap<LocalDate, double[]> zoneScoreMap,
                                                     LocalDate targetDate) {
        if (zoneScoreMap == null || zoneScoreMap.isEmpty()) {
            return null;
        }

        double lowSum = 0;
        double modSum = 0;
        double highSum = 0;
        int count = 0;

        for (int i = 0; i < 7; i++) {
            LocalDate date = targetDate.minusDays(i);
            double[] zones = zoneScoreMap.get(date);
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
     * Calculate rolling polarized score from time data
     * Only penalizes if actual is BELOW target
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
        double lowDeviation = Math.max(0, targetLow - lowPct);
        double modDeviation = Math.max(0, targetModerate - modPct);
        double highDeviation = Math.max(0, targetHigh - highPct);

        double totalDeviation = lowDeviation + modDeviation + highDeviation;
        double rawScore = 100 - totalDeviation;

        return Math.max(0, Math.min(100, rawScore));
    }

    /**
     * Calculate zone percentages from daily time data
     */
    public static double[] calculateZonePercentages(double lowSeconds, double moderateSeconds, double highSeconds) {
        double totalSeconds = lowSeconds + moderateSeconds + highSeconds;
        if (totalSeconds == 0) {
            return new double[]{0, 0, 0};
        }

        double lowPct = (lowSeconds / totalSeconds) * 100;
        double modPct = (moderateSeconds / totalSeconds) * 100;
        double highPct = (highSeconds / totalSeconds) * 100;

        return new double[]{lowPct, modPct, highPct};
    }
}