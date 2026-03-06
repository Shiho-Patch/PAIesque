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
     * Now uses decaying EWMA for missing days (days with no data)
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

        // Get the first and last dates in the dataset
        LocalDate firstDate = dailyTrimp.firstKey();
        LocalDate lastDate = dailyTrimp.lastKey();

        if (targetDate.isBefore(firstDate)) {
            return null;
        }

        // ===== Calculate 7-day EWMA with decay for missing days =====
        Double acuteEWMA = null;
        LocalDate currentDate = firstDate;
        Double currentValue = dailyTrimp.get(firstDate);

        // Initialize with first available value
        if (currentValue != null) {
            acuteEWMA = currentValue;
        }

        // Process each day from firstDate to targetDate
        while (!currentDate.isAfter(targetDate)) {
            currentDate = currentDate.plusDays(1);
            if (currentDate.isAfter(targetDate)) break;

            Double value = dailyTrimp.get(currentDate);

            if (value != null) {
                // Day with data - normal EWMA update
                if (acuteEWMA == null) {
                    acuteEWMA = value;
                } else {
                    acuteEWMA = (value * lambdaAcute) + (acuteEWMA * (1 - lambdaAcute));
                }
            } else {
                // Day with no data - decay the EWMA
                if (acuteEWMA != null) {
                    acuteEWMA = acuteEWMA * (1 - lambdaAcute);
                }
            }
        }

        // ===== Calculate 30-day EWMA with decay for missing days =====
        Double chronicEWMA = null;
        currentDate = firstDate;
        currentValue = dailyTrimp.get(firstDate);

        // Initialize with first available value
        if (currentValue != null) {
            chronicEWMA = currentValue;
        }

        // Determine end date for chronic calculation (depends on coupling mode)
        LocalDate chronicEndDate;
        if (uncoupled) {
            // For uncoupled, chronic window ends before acute window starts
            // We need to find the date that is (acuteWindow) days before targetDate
            int daysBack = 0;
            LocalDate searchDate = targetDate;
            while (daysBack < acuteWindow && !searchDate.isBefore(firstDate)) {
                if (dailyTrimp.containsKey(searchDate)) {
                    daysBack++;
                }
                searchDate = searchDate.minusDays(1);
            }
            chronicEndDate = searchDate;
        } else {
            chronicEndDate = targetDate;
        }

        // Process each day from firstDate to chronicEndDate
        currentDate = firstDate;
        while (!currentDate.isAfter(chronicEndDate)) {
            if (!currentDate.isAfter(firstDate)) {
                currentDate = currentDate.plusDays(1);
                continue;
            }

            Double value = dailyTrimp.get(currentDate);

            if (value != null) {
                // Day with data - normal EWMA update
                if (chronicEWMA == null) {
                    chronicEWMA = value;
                } else {
                    chronicEWMA = (value * lambdaChronic) + (chronicEWMA * (1 - lambdaChronic));
                }
            } else {
                // Day with no data - decay the EWMA
                if (chronicEWMA != null) {
                    chronicEWMA = chronicEWMA * (1 - lambdaChronic);
                }
            }

            currentDate = currentDate.plusDays(1);
        }

        if (acuteEWMA == null || chronicEWMA == null) {
            return null;
        }

        double acwr = acuteEWMA / chronicEWMA;

        // Debug logging
//        AppLogger.d(TAG, String.format(Locale.US,
//                "EWMA ACWR - date=%s, acute=%.2f, chronic=%.2f, acwr=%.2f, λ7=%.3f, λ30=%.3f",
//                targetDate, acuteEWMA, chronicEWMA, acwr, lambdaAcute, lambdaChronic));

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
     * Calculate EWMA of daily zone scores with decaying during gaps
     * @param zoneScoreMap Map of date -> [lowScore, moderateScore, highScore]
     * @param targetDate The date to calculate for
     * @param lambda The EWMA smoothing factor (2/(window+1))
     * @param previousEWMA The EWMA value from the previous day (can be null)
     * @return double[] {lowEWMA, modEWMA, highEWMA} or null if no data and no previous
     */
    public static double[] calculateRollingScoreEWMA(
            TreeMap<LocalDate, double[]> zoneScoreMap,
            LocalDate targetDate,
            double lambda,
            double[] previousEWMA) {

        if (zoneScoreMap == null) {
            return null;
        }

        // Get today's scores (may be null if no data)
        double[] todayScores = zoneScoreMap.get(targetDate);

        if (todayScores == null) {
            // No data today - decay previous EWMA if it exists
            if (previousEWMA != null) {
                double lowEWMA = previousEWMA[0] * (1 - lambda);
                double modEWMA = previousEWMA[1] * (1 - lambda);
                double highEWMA = previousEWMA[2] * (1 - lambda);

                // DEBUG: Check sum consistency during decay
                double sumPrevious = previousEWMA[0] + previousEWMA[1] + previousEWMA[2];
                double sumResult = lowEWMA + modEWMA + highEWMA;
//                AppLogger.d(TAG, String.format("EWMA decay - prev sum=%.2f, result sum=%.2f, lambda=%.3f, reduction=%.2f%%",
//                        sumPrevious, sumResult, lambda, (1 - (sumResult/sumPrevious)) * 100));

                return new double[]{lowEWMA, modEWMA, highEWMA};
            } else {
                // No previous and no today - nothing to return
                return null;
            }
        }

        if (previousEWMA == null) {
            // First day ever with data - initialize with today's scores
            double sumToday = todayScores[0] + todayScores[1] + todayScores[2];
            AppLogger.d(TAG, String.format("EWMA init - today sum=%.2f, low=%.2f, mod=%.2f, high=%.2f",
                    sumToday, todayScores[0], todayScores[1], todayScores[2]));
            return todayScores.clone();
        }

        // Normal case: update EWMA with today's data
        double lowEWMA = (todayScores[0] * lambda) + (previousEWMA[0] * (1 - lambda));
        double modEWMA = (todayScores[1] * lambda) + (previousEWMA[1] * (1 - lambda));
        double highEWMA = (todayScores[2] * lambda) + (previousEWMA[2] * (1 - lambda));

        // DEBUG: Verify sum consistency
        double sumToday = todayScores[0] + todayScores[1] + todayScores[2];
        double sumPrevious = previousEWMA[0] + previousEWMA[1] + previousEWMA[2];
        double sumResult = lowEWMA + modEWMA + highEWMA;
        double expectedSum = (sumToday * lambda) + (sumPrevious * (1 - lambda));

//        AppLogger.d(TAG, String.format(Locale.US,
//                "EWMA update - date=%s, today sum=%.2f, prev sum=%.2f, result sum=%.2f, expected=%.2f, diff=%.2f",
//                targetDate, sumToday, sumPrevious, sumResult, expectedSum, sumResult - expectedSum));

        // Individual values for debugging
//        AppLogger.d(TAG, String.format(Locale.US,
//                "EWMA details - low: %.2f = (%.2f*%.3f + %.2f*%.3f), mod: %.2f, high: %.2f",
//                lowEWMA, todayScores[0], lambda, previousEWMA[0], (1-lambda),
//                modEWMA, highEWMA));

        return new double[]{lowEWMA, modEWMA, highEWMA};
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