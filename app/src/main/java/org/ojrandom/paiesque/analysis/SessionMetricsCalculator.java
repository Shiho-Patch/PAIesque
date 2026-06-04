package org.ojrandom.paiesque.analysis;

import org.ojrandom.paiesque.calculation.trimp.TrimpCalculator;
import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.data.models.HRPoint;
import org.ojrandom.paiesque.managers.SettingsManager;
import org.ojrandom.paiesque.logging.AppLogger;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Calculates all training metrics for a session (TRIMP, heart rates, ascent, distance,
 * zone achievements) from a list of RecordSample objects.
 */
public class SessionMetricsCalculator {

    private static final String TAG = "SessionMetricsCalculator";

    /**
     * Result container for all computed metrics.
     */
    public static class Result {
        public final double totalTrimp;
        public final double lowSeconds;
        public final double moderateSeconds;
        public final double highSeconds;
        public final double avgHeartRate;
        public final int maxHeartRate;
        public final float totalDistanceKm;
        public final float totalAscentM;
        public final float avgSpeedKmh;
        public final double lowAchievementPercent;
        public final double moderateAchievementPercent;
        public final double highAchievementPercent;

        public Result(double totalTrimp,
                      double lowSeconds, double moderateSeconds, double highSeconds,
                      double avgHeartRate, int maxHeartRate,
                      float totalDistanceKm, float totalAscentM, float avgSpeedKmh,
                      double lowAchievementPercent, double moderateAchievementPercent,
                      double highAchievementPercent) {
            this.totalTrimp = totalTrimp;
            this.lowSeconds = lowSeconds;
            this.moderateSeconds = moderateSeconds;
            this.highSeconds = highSeconds;
            this.avgHeartRate = avgHeartRate;
            this.maxHeartRate = maxHeartRate;
            this.totalDistanceKm = totalDistanceKm;
            this.totalAscentM = totalAscentM;
            this.avgSpeedKmh = avgSpeedKmh;
            this.lowAchievementPercent = lowAchievementPercent;
            this.moderateAchievementPercent = moderateAchievementPercent;
            this.highAchievementPercent = highAchievementPercent;
        }
    }

    /**
     * Compute all metrics for a list of samples.
     *
     * @param samples          List of RecordSample (chronological)
     * @param settingsManager  SettingsManager for TRIMP parameters and polarized targets
     * @param activeTrimpMethod One of AppConstants.TrimpMethods
     * @param startMs          Start timestamp of the visible range (milliseconds)
     * @param endMs            End timestamp of the visible range (milliseconds)
     * @return Result containing all metrics
     */
    public static Result calculate(List<RecordSample> samples,
                                   SettingsManager settingsManager,
                                   int activeTrimpMethod,
                                   long startMs,
                                   long endMs) {
        if (samples == null || samples.isEmpty()) {
            return new Result(0, 0, 0, 0, 0, 0, 0f, 0f, 0f, 0, 0, 0);
        }

        // Detect barometer presence
        boolean hasBarometer = false;
        for (RecordSample s : samples) {
            if (s.altitudeSource == AppConstants.AltitudeSource.HYBRID) {
                hasBarometer = true;
                break;
            }
        }

        // Ascent and distance – use user‑configurable thresholds
        double baroThreshold = settingsManager.getAscentBaroThreshold();
        double gpsThreshold  = settingsManager.getAscentGpsThreshold();
        AscentDistanceCalculator.Result ascentDistance =
                AscentDistanceCalculator.calculate(samples, baroThreshold, gpsThreshold);
        float totalAscentM = ascentDistance.totalAscentM;
        float totalDistanceKm = ascentDistance.totalDistanceKm;
        float totalSeconds = (endMs - startMs) / 1000f;
        float avgSpeedKmh = totalSeconds > 0 ? totalDistanceKm / (totalSeconds / 3600f) : 0f;

        // Heart rate averages
        double sumHr = 0;
        int maxHr = 0;
        int validHrCount = 0;
        for (RecordSample s : samples) {
            int hr = s.heartRate;
            if (hr > 0) {
                sumHr += hr;
                validHrCount++;
                if (hr > maxHr) maxHr = hr;
            }
        }
        double avgHr = validHrCount > 0 ? sumHr / validHrCount : 0;

        // TRIMP calculation
        ZoneId zone = ZoneId.systemDefault();
        List<HRPoint> points = new ArrayList<>();
        for (RecordSample s : samples) {
            ZonedDateTime zdt = Instant.ofEpochMilli(s.timestampUtcMillis).atZone(zone);
            points.add(new HRPoint(zdt, s.heartRate, null));
        }

        TrimpCalculator calculator = new TrimpCalculator(
                settingsManager.getManualRHR(),
                settingsManager.getManualHrmax(),
                settingsManager);

        TrimpCalculator.DailyTrimpResult trimpResult = calculator.calculateDailyTrimp(points, activeTrimpMethod);

        double lowSec = trimpResult.secondsLow;
        double modSec = trimpResult.secondsModerate;
        double highSec = trimpResult.secondsHigh;
        double totalMinutes = (lowSec + modSec + highSec) / 60.0;

        // Zone achievements
        double targetLow = settingsManager.getPolarizedTargetLow();
        double targetModerate = settingsManager.getPolarizedTargetModerate();
        double targetHigh = settingsManager.getPolarizedTargetHigh();

        double targetLowMinutes = totalMinutes * (targetLow / 100.0);
        double targetModerateMinutes = totalMinutes * (targetModerate / 100.0);
        double targetHighMinutes = totalMinutes * (targetHigh / 100.0);

        double lowAchievement = targetLowMinutes > 0 ? Math.min(100, ((lowSec / 60.0) / targetLowMinutes) * 100) : 0;
        double modAchievement = targetModerateMinutes > 0 ? Math.min(100, ((modSec / 60.0) / targetModerateMinutes) * 100) : 0;
        double highAchievement = targetHighMinutes > 0 ? Math.min(100, ((highSec / 60.0) / targetHighMinutes) * 100) : 0;

        AppLogger.d(TAG, String.format(Locale.US,
                "Session metrics: TRIMP=%.1f, ascent=%.1fm, distance=%.2fkm, avgHR=%.1f, maxHR=%d",
                trimpResult.totalTrimp, totalAscentM, totalDistanceKm, avgHr, maxHr));

        return new Result(trimpResult.totalTrimp,
                lowSec, modSec, highSec,
                avgHr, maxHr,
                totalDistanceKm, totalAscentM, avgSpeedKmh,
                lowAchievement, modAchievement, highAchievement);
    }
}