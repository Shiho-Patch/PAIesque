package org.ojrandom.paiesque.calculation.trimp;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.data.repositories.TrimpRepository;
import org.ojrandom.paiesque.logging.AppLogger;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

/**
 * Recalculates all training metrics (EWMA, ACWR, rolling scores, polarized scores,
 * zone achievements) from scratch for a single device and method.
 * No stored state – just a function of the daily raw data and settings.
 */
public class TrainingMetricsRecalculator {
    private static final String TAG = "TrainingMetricsRecalculator";

    /**
     * @return an array of two ints: [totalDaysProcessed, daysWithActivity]
     */
    public int[] recalculate(int deviceId,
                             int methodId,
                             TreeMap<LocalDate, Double> historicalTrimp,
                             TreeMap<LocalDate, double[]> scoreZoneMap,
                             TreeMap<LocalDate, double[]> timeZoneMap,
                             TreeMap<LocalDate, double[]> zonePercentMap,
                             LocalDate minDate,
                             LocalDate maxDate,
                             int acuteWindow,
                             int chronicWindow,
                             boolean uncoupled,
                             double lambda,
                             double targetLow,
                             double targetModerate,
                             double targetHigh,
                             TrimpRepository trimpRepo) {

        // Build the complete list of calendar dates from scratch
        List<LocalDate> datesToProcess = new ArrayList<>();
        LocalDate current = minDate;
        while (!current.isAfter(maxDate)) {
            datesToProcess.add(current);
            current = current.plusDays(1);
        }

        TreeMap<LocalDate, double[]> dailyAchievementMap = new TreeMap<>();
        double[] previousRollingEWMA = null;
        LocalDate previousRollingDate = null;
        int totalDaysProcessed = 0;
        int daysWithActivity = 0;

        for (LocalDate date : datesToProcess) {
            Double trimpValue = historicalTrimp.get(date);

            double[] timeZones = timeZoneMap.get(date);
            double lowSeconds = 0, modSeconds = 0, highSeconds = 0;
            if (timeZones != null && timeZones.length == 3) {
                lowSeconds = timeZones[0];
                modSeconds = timeZones[1];
                highSeconds = timeZones[2];
            }

            double[] scoreZones = scoreZoneMap.get(date);
            double lowScore = 0, modScore = 0, highScore = 0;
            if (scoreZones != null && scoreZones.length == 3) {
                lowScore = scoreZones[0];
                modScore = scoreZones[1];
                highScore = scoreZones[2];
            }

            double totalSeconds = lowSeconds + modSeconds + highSeconds;
            double[] zoneAchievement = null;
            if (totalSeconds > 0) {
                zoneAchievement = TrainingMetricsCalculator.calculateZoneTargetAchievement(
                        totalSeconds, lowSeconds, modSeconds, highSeconds,
                        targetLow, targetModerate, targetHigh);
                dailyAchievementMap.put(date, zoneAchievement);
            } else {
                dailyAchievementMap.put(date, null);
            }

            // EWMA/ACWR – always start from scratch
            TrainingMetricsCalculator.EwmaResult ewmaResult =
                    TrainingMetricsCalculator.calculateEWMA_ACWR(
                            historicalTrimp, date,
                            acuteWindow, chronicWindow, uncoupled,
                            null, null, null);

            Double acwrEwma = (ewmaResult != null) ? ewmaResult.acwr : null;
            Double ewma7d = (ewmaResult != null) ? ewmaResult.ewma7d : null;
            Double ewma30d = (ewmaResult != null) ? ewmaResult.ewma30d : null;

            boolean hasTrimp = trimpValue != null && trimpValue > 0;
            boolean hasEwma = (ewma7d != null && ewma7d > 0)
                    || (ewma30d != null && ewma30d > 0)
                    || (acwrEwma != null && acwrEwma > 0);

            if (hasTrimp || hasEwma) {
                Double zoneLowPct = null, zoneModPct = null, zoneHighPct = null;
                if (totalSeconds > 0) {
                    double[] pcts = TrainingMetricsCalculator.calculateZonePercentages(
                            lowSeconds, modSeconds, highSeconds);
                    zoneLowPct = pcts[0];
                    zoneModPct = pcts[1];
                    zoneHighPct = pcts[2];
                    totalDaysProcessed++;
                    daysWithActivity++;
                }

                double[] dailyAchievement = dailyAchievementMap.get(date);
                Double dailyAchievementLow = dailyAchievement != null ? dailyAchievement[0] : null;
                Double dailyAchievementMod = dailyAchievement != null ? dailyAchievement[1] : null;
                Double dailyAchievementHigh = dailyAchievement != null ? dailyAchievement[2] : null;

                Double rollingAchievementLow = null, rollingAchievementMod = null, rollingAchievementHigh = null;
                if (!dailyAchievementMap.isEmpty()) {
                    double[] rolling = TrainingMetricsCalculator.calculateRollingZoneTargetAchievement(
                            dailyAchievementMap, date);
                    if (rolling != null) {
                        rollingAchievementLow = rolling[0];
                        rollingAchievementMod = rolling[1];
                        rollingAchievementHigh = rolling[2];
                    }
                }

                if (ewma30d != null && ewma30d <= 0.001 && acwrEwma != null) {
                    acwrEwma = null;
                }

                // Rolling score EWMA (per zone)
                Double rollingScorePaiLow = null, rollingScorePaiMod = null, rollingScorePaiHigh = null;
                Double rollingScoreLowEwma = null, rollingScoreModEwma = null, rollingScoreHighEwma = null;

                if (methodId == AppConstants.TrimpMethods.PAI) {
                    if (!scoreZoneMap.isEmpty()) {
                        if (previousRollingDate != null) {
                            long daysBetween = java.time.temporal.ChronoUnit.DAYS.between(previousRollingDate, date);
                            if (daysBetween > 1) {
                                for (long i = 1; i < daysBetween; i++) {
                                    double[] decayed = TrainingMetricsCalculator.calculateRollingScoreEWMA(
                                            scoreZoneMap, previousRollingDate.plusDays(i), 0.25, previousRollingEWMA);
                                    if (decayed != null) {
                                        previousRollingEWMA = decayed;
                                    }
                                }
                            }
                        }
                        double[] paiEwmaScores = TrainingMetricsCalculator.calculateRollingScoreEWMA(
                                scoreZoneMap, date, 0.25, previousRollingEWMA);
                        if (paiEwmaScores != null) {
                            rollingScorePaiLow = paiEwmaScores[0];
                            rollingScorePaiMod = paiEwmaScores[1];
                            rollingScorePaiHigh = paiEwmaScores[2];
                            previousRollingEWMA = paiEwmaScores;
                            previousRollingDate = date;
                        }
                    }
                } else {
                    if (!scoreZoneMap.isEmpty()) {
                        if (previousRollingDate != null) {
                            long daysBetween = java.time.temporal.ChronoUnit.DAYS.between(previousRollingDate, date);
                            if (daysBetween > 1) {
                                for (long i = 1; i < daysBetween; i++) {
                                    double[] decayed = TrainingMetricsCalculator.calculateRollingScoreEWMA(
                                            scoreZoneMap, previousRollingDate.plusDays(i), lambda, previousRollingEWMA);
                                    if (decayed != null) {
                                        previousRollingEWMA = decayed;
                                    }
                                }
                            }
                        }
                        double[] ewmaScores = TrainingMetricsCalculator.calculateRollingScoreEWMA(
                                scoreZoneMap, date, lambda, previousRollingEWMA);
                        if (ewmaScores != null) {
                            rollingScoreLowEwma = ewmaScores[0];
                            rollingScoreModEwma = ewmaScores[1];
                            rollingScoreHighEwma = ewmaScores[2];
                            previousRollingEWMA = ewmaScores;
                            previousRollingDate = date;
                        }
                    }
                }

                // Rolling time sums
                Double rollingTimeLow = null, rollingTimeMod = null, rollingTimeHigh = null;
                if (!timeZoneMap.isEmpty()) {
                    double[] rollingTimes = TrainingMetricsCalculator.calculateRollingTimeSums(
                            timeZoneMap, date);
                    if (rollingTimes != null) {
                        rollingTimeLow = rollingTimes[0];
                        rollingTimeMod = rollingTimes[1];
                        rollingTimeHigh = rollingTimes[2];
                    }
                }

                // Rolling polarized score
                Double rollingPolarizedScore = null;
                if (rollingTimeLow != null && rollingTimeMod != null && rollingTimeHigh != null) {
                    rollingPolarizedScore = TrainingMetricsCalculator.calculateRollingPolarizedScore(
                            new double[]{rollingTimeLow, rollingTimeMod, rollingTimeHigh},
                            targetLow, targetModerate, targetHigh);
                }

                // Rolling zone percentages
                Double rollingZoneLowPct = null, rollingZoneModPct = null, rollingZoneHighPct = null;
                if (!zonePercentMap.isEmpty()) {
                    double[] rollingPcts = TrainingMetricsCalculator.calculateRollingZonePercentages(
                            zonePercentMap, date);
                    if (rollingPcts != null) {
                        rollingZoneLowPct = rollingPcts[0];
                        rollingZoneModPct = rollingPcts[1];
                        rollingZoneHighPct = rollingPcts[2];
                    }
                }

                // Polarized score (daily)
                Double polarizedScore = null;
                if (totalSeconds > 0) {
                    TrainingMetricsCalculator.PolarizedResult polarized =
                            TrainingMetricsCalculator.calculatePolarizedScore(
                                    totalSeconds, lowSeconds, modSeconds, highSeconds,
                                    targetLow, targetModerate, targetHigh);
                    polarizedScore = polarized.score;
                }

                // Write everything to the repository
                trimpRepo.updateTrainingMetricsWithInsert(
                        deviceId,
                        methodId,
                        date,
                        hasTrimp ? trimpValue : null,      // effectiveTrimpScore
                        hasTrimp ? lowScore : null,         // effectiveScoreLow
                        hasTrimp ? modScore : null,         // effectiveScoreMod
                        hasTrimp ? highScore : null,        // effectiveScoreHigh
                        hasTrimp ? lowSeconds : null,       // effectiveTimeLow
                        hasTrimp ? modSeconds : null,       // effectiveTimeMod
                        hasTrimp ? highSeconds : null,      // effectiveTimeHigh
                        zoneLowPct,
                        zoneModPct,
                        zoneHighPct,
                        rollingZoneLowPct,
                        rollingZoneModPct,
                        rollingZoneHighPct,
                        rollingScorePaiLow,
                        rollingScorePaiMod,
                        rollingScorePaiHigh,
                        rollingScoreLowEwma,
                        rollingScoreModEwma,
                        rollingScoreHighEwma,
                        rollingTimeLow,
                        rollingTimeMod,
                        rollingTimeHigh,
                        polarizedScore,
                        rollingPolarizedScore,
                        rollingAchievementLow,
                        rollingAchievementMod,
                        rollingAchievementHigh,
                        dailyAchievementLow,
                        dailyAchievementMod,
                        dailyAchievementHigh,
                        ewma7d,
                        ewma30d,
                        acwrEwma
                );
            }
        }

        AppLogger.d(TAG, String.format("Recalculated metrics for method %d: %d days total, %d with activity",
                methodId, totalDaysProcessed, daysWithActivity));
        return new int[]{totalDaysProcessed, daysWithActivity};
    }
}