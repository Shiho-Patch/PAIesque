package org.ojrandom.paiesque.training;

import org.ojrandom.paiesque.data.repositories.TrimpRepository;
import org.ojrandom.paiesque.logging.AppLogger;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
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

        return new EwmaResult(acuteEWMA, chronicEWMA, acwr);
    }

    /**
     * Calculate 7-day EWMA for a single date (reusable method)
     * Uses the same logic as calculateEWMA_ACWR's acute component
     *
     * @param dailyValues Map of date to daily value (TRIMP score, zone score, etc.)
     * @param targetDate The date to calculate EWMA for
     * @param window The EWMA window size (e.g., 7 for 7-day EWMA)
     * @return The EWMA value for the target date, or null if no data available
     */
    public static Double calculateEWMA(TreeMap<LocalDate, Double> dailyValues,
                                       LocalDate targetDate,
                                       int window) {
        if (dailyValues == null || dailyValues.isEmpty()) {
            return null;
        }

        double lambda = 2.0 / (window + 1.0);
        LocalDate firstDate = dailyValues.firstKey();

        if (targetDate.isBefore(firstDate)) {
            return null;
        }

        Double ewma = null;
        LocalDate currentDate = firstDate;

        // Process each day from firstDate to targetDate
        while (!currentDate.isAfter(targetDate)) {
            Double value = dailyValues.get(currentDate);

            if (value != null) {
                // Day with data - normal EWMA update
                if (ewma == null) {
                    ewma = value;
                } else {
                    ewma = (value * lambda) + (ewma * (1 - lambda));
                }
            } else {
                // Day with no data - decay the EWMA
                if (ewma != null) {
                    ewma = ewma * (1 - lambda);
                }
            }

            currentDate = currentDate.plusDays(1);
        }

        return ewma;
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
                return new double[]{lowEWMA, modEWMA, highEWMA};
            } else {
                // No previous and no today - nothing to return
                return null;
            }
        }

        if (previousEWMA == null) {
            // First day ever with data - initialize with today's scores
            return todayScores.clone();
        }

        // Normal case: update EWMA with today's data
        double lowEWMA = (todayScores[0] * lambda) + (previousEWMA[0] * (1 - lambda));
        double modEWMA = (todayScores[1] * lambda) + (previousEWMA[1] * (1 - lambda));
        double highEWMA = (todayScores[2] * lambda) + (previousEWMA[2] * (1 - lambda));

        return new double[]{lowEWMA, modEWMA, highEWMA};
    }

    /**
     * Calculate Polarized Training Score (0-100) - UPDATED to only penalize under target
     * Only subtracts points when actual percentage is BELOW target
     * Exceeding target does not reduce the score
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

        // Only penalize if actual is BELOW target - exceeding target is fine
        double lowDeviation = Math.max(0, targetLow - lowPct);
        double modDeviation = Math.max(0, targetModerate - modPct);
        double highDeviation = Math.max(0, targetHigh - highPct);

        double totalDeviation = lowDeviation + modDeviation + highDeviation;
        double rawScore = 100 - totalDeviation;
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
     * Convenience method specifically for PAI scores
     * Uses 7-day EWMA calculation with lambda = 2/(7+1) = 0.25
     * Returns map with same format as original calculate7DayRollingTrimp
     */
    public static List<Map<String, String>> calculatePai7DayEWMA(Map<LocalDate, Double> dailyPaiScores) {
        AppLogger.d(TAG, "=== PAI 7-day EWMA calculation ===");

        if (dailyPaiScores == null || dailyPaiScores.isEmpty()) {
            AppLogger.w(TAG, "No PAI scores provided for EWMA calculation");
            return new ArrayList<>();
        }

        AppLogger.d(TAG, String.format("Input: %d days of PAI scores, range: %s to %s",
                dailyPaiScores.size(),
                dailyPaiScores.keySet().stream().min(LocalDate::compareTo).orElse(null),
                dailyPaiScores.keySet().stream().max(LocalDate::compareTo).orElse(null)));

        // Log a few sample input values
        dailyPaiScores.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .limit(3)
                .forEach(entry ->
                        AppLogger.v(TAG, String.format("Input sample - %s: PAI=%.1f",
                                entry.getKey(), entry.getValue())));

        // Convert to TreeMap for ordered processing
        TreeMap<LocalDate, Double> sortedValues = new TreeMap<>(dailyPaiScores);

        LocalDate startDate = sortedValues.firstKey();
        LocalDate endDate = LocalDate.now();

        double lambda = 2.0 / (7 + 1.0); // = 0.25 for 7-day EWMA
        AppLogger.d(TAG, String.format("Using fixed 7-day EWMA with λ=%.3f (window=7)", lambda));

        Double previousEwma = null;
        LocalDate previousDate = null;
        int daysWithData = 0;
        int daysWithDecay = 0;

        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd");
        List<Map<String, String>> result = new ArrayList<>();

        for (LocalDate currentDate = startDate;
             !currentDate.isAfter(endDate);
             currentDate = currentDate.plusDays(1)) {

            double todaysValue = sortedValues.getOrDefault(currentDate, 0.0);
            double ewmaValue;

            // Handle gaps in data
            if (previousDate != null) {
                long daysBetween = java.time.temporal.ChronoUnit.DAYS.between(previousDate, currentDate);
                if (daysBetween > 1) {
                    AppLogger.v(TAG, String.format("Gap detected: %d days between %s and %s",
                            daysBetween - 1, previousDate, currentDate));
                    // Apply decay for each missing day
                    for (long i = 1; i < daysBetween; i++) {
                        if (previousEwma != null) {
                            previousEwma = previousEwma * (1 - lambda);
                            daysWithDecay++;
                        }
                    }
                }
            }

            boolean hasData = sortedValues.containsKey(currentDate);
            if (hasData) {
                daysWithData++;
            }

            if (previousEwma == null) {
                ewmaValue = todaysValue;
                if (hasData) {
                    AppLogger.v(TAG, String.format("%s: first data point, EWMA = %.1f",
                            currentDate, ewmaValue));
                }
            } else {
                ewmaValue = (todaysValue * lambda) + (previousEwma * (1 - lambda));
                if (hasData) {
                    AppLogger.v(TAG, String.format("%s: data=%.1f, previous=%.1f → EWMA=%.1f",
                            currentDate, todaysValue, previousEwma, ewmaValue));
                } else {
                    AppLogger.v(TAG, String.format("%s: no data, decayed from %.1f to %.1f",
                            currentDate, previousEwma, ewmaValue));
                }
            }

            Map<String, String> row = new HashMap<>();
            row.put("date", currentDate.format(formatter));
            row.put("trimp_day", String.valueOf((int) Math.round(todaysValue)));
            row.put("trimp_7_day", String.valueOf((int) Math.round(ewmaValue)));
            result.add(row);

            previousEwma = ewmaValue;
            previousDate = currentDate;
        }

        AppLogger.i(TAG, String.format("PAI EWMA complete: %d total days, %d days with data, %d decay steps applied",
                result.size(), daysWithData, daysWithDecay));

        // Log final EWMA value
        if (!result.isEmpty()) {
            Map<String, String> last = result.get(result.size() - 1);
            AppLogger.d(TAG, String.format("Final PAI EWMA: %s", last.get("trimp_7_day")));
        }

        return result;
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
     * Calculate 7-day rolling average of zone percentages
     */
    public static double[] calculateRollingZonePercentages(
            TreeMap<LocalDate, double[]> zonePercentMap,
            LocalDate targetDate) {

        if (zonePercentMap == null || zonePercentMap.isEmpty()) {
            return null;
        }

        double lowSum = 0;
        double modSum = 0;
        double highSum = 0;
        int count = 0;

        // Sum the last 7 days of percentages (or fewer if not enough data)
        for (int i = 0; i < 7; i++) {
            LocalDate date = targetDate.minusDays(i);
            double[] pcts = zonePercentMap.get(date);
            if (pcts != null && pcts.length == 3) {
                lowSum += pcts[0];
                modSum += pcts[1];
                highSum += pcts[2];
                count++;
            }
        }

        if (count == 0) return null;

        return new double[]{
                lowSum / count,
                modSum / count,
                highSum / count
        };
    }

    /**
     * Calculate daily zone target achievement percentages (capped at 100%)
     * Returns null if totalSeconds == 0 (no data for the day) OR if all time is in a single zone
     * indicating no meaningful activity distribution
     */
    public static double[] calculateZoneTargetAchievement(
            double totalSeconds,
            double lowSeconds,
            double moderateSeconds,
            double highSeconds,
            double targetLow,
            double targetModerate,
            double targetHigh) {

        AppLogger.d(TAG, String.format("calculateZoneTargetAchievement: totalSeconds=%.1f, low=%.1f, mod=%.1f, high=%.1f",
                totalSeconds, lowSeconds, moderateSeconds, highSeconds));

        // Case 1: No data at all
        if (totalSeconds == 0) {
            AppLogger.d(TAG, "calculateZoneTargetAchievement: totalSeconds=0, returning NULL");
            return null;
        }

        // Case 2: Suspicious data - all time in a single zone with no distribution
        // This typically indicates placeholder/default data on days with no real activity
        if (moderateSeconds == 0 && highSeconds == 0) {
            AppLogger.d(TAG, "calculateZoneTargetAchievement: all time in low zone only, returning NULL");
            return null;
        }

        // Also check for other single-zone scenarios (though less common)
        if (lowSeconds == 0 && highSeconds == 0) {
            AppLogger.d(TAG, "calculateZoneTargetAchievement: all time in moderate zone only, returning NULL");
            return null;
        }

        if (lowSeconds == 0 && moderateSeconds == 0) {
            AppLogger.d(TAG, "calculateZoneTargetAchievement: all time in high zone only, returning NULL");
            return null;
        }

        // Convert seconds to minutes for easier interpretation
        double totalMinutes = totalSeconds / 60.0;
        double lowMinutes = lowSeconds / 60.0;
        double moderateMinutes = moderateSeconds / 60.0;
        double highMinutes = highSeconds / 60.0;

        // Calculate target minutes for each zone based on total time
        double targetLowMinutes = totalMinutes * (targetLow / 100.0);
        double targetModerateMinutes = totalMinutes * (targetModerate / 100.0);
        double targetHighMinutes = totalMinutes * (targetHigh / 100.0);

        // Calculate achievement percentages (capped at 100%)
        double lowAchievement = targetLowMinutes > 0 ?
                Math.min(100, (lowMinutes / targetLowMinutes) * 100) : 100;
        double moderateAchievement = targetModerateMinutes > 0 ?
                Math.min(100, (moderateMinutes / targetModerateMinutes) * 100) : 100;
        double highAchievement = targetHighMinutes > 0 ?
                Math.min(100, (highMinutes / targetHighMinutes) * 100) : 100;

        AppLogger.d(TAG, String.format("calculateZoneTargetAchievement: returning [%.1f, %.1f, %.1f]",
                lowAchievement, moderateAchievement, highAchievement));

        return new double[]{lowAchievement, moderateAchievement, highAchievement};
    }

    /**
     * Calculate 7-day rolling average of zone target achievement
     * Returns null if no data available in the 7-day window or if target date has no data
     */
    public static double[] calculateRollingZoneTargetAchievement(
            TreeMap<LocalDate, double[]> zoneAchievementMap,
            LocalDate targetDate) {

        AppLogger.d(TAG, String.format("calculateRollingZoneTargetAchievement for %s", targetDate));

        if (zoneAchievementMap == null || zoneAchievementMap.isEmpty()) {
            AppLogger.d(TAG, "zoneAchievementMap is null or empty, returning null");
            return null;
        }

        // Check if target date has data
        double[] targetAchievement = zoneAchievementMap.get(targetDate);
        if (targetAchievement == null) {
            AppLogger.d(TAG, String.format("Target date %s has no data, returning null", targetDate));
            return null;
        }

        double lowSum = 0;
        double modSum = 0;
        double highSum = 0;
        int count = 0;

        // Average the last 7 days of achievement percentages
        for (int i = 0; i < 7; i++) {
            LocalDate date = targetDate.minusDays(i);
            double[] achievements = zoneAchievementMap.get(date);

            if (achievements != null && achievements.length == 3) {
                AppLogger.v(TAG, String.format("  Date %s has achievements: [%.1f, %.1f, %.1f]",
                        date, achievements[0], achievements[1], achievements[2]));
                lowSum += achievements[0];
                modSum += achievements[1];
                highSum += achievements[2];
                count++;
            } else {
                AppLogger.v(TAG, String.format("  Date %s has no achievements", date));
            }
        }

        if (count == 0) {
            AppLogger.d(TAG, "No achievements found in 7-day window, returning null");
            return null;
        }

        double[] result = new double[]{
                lowSum / count,
                modSum / count,
                highSum / count
        };

        AppLogger.d(TAG, String.format("Rolling achievement for %s: [%.1f, %.1f, %.1f] from %d days",
                targetDate, result[0], result[1], result[2], count));

        return result;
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