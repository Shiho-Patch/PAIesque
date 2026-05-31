package org.ojrandom.paiesque.analysis;

import org.ojrandom.paiesque.logging.AppLogger;

import java.util.List;
import java.util.Locale;

/**
 * Utility class for calculating net ascent and distance from recorded samples.
 * Uses symmetric deadband filters to ignore small oscillations and stationary drift.
 */
public class AscentDistanceCalculator {

    private static final String TAG = "AscentDistanceCalculator";

    private static final long GAP_THRESHOLD_MS = 120_000;
    private static final double MAX_ASCENT_M = 50.0;
    private static final double DISTANCE_THRESHOLD_M = 20.0;
    private static final double MIN_SPEED_KMH = 1.0;

    public static class Result {
        public final float totalAscentM;
        public final float totalDistanceKm;

        public Result(float totalAscentM, float totalDistanceKm) {
            this.totalAscentM = totalAscentM;
            this.totalDistanceKm = totalDistanceKm;
        }
    }

    public static Result calculate(List<RecordSample> samples, boolean hasBarometer) {
        if (samples == null || samples.size() < 2) {
            return new Result(0f, 0f);
        }

        final double ASCENT_THRESHOLD_M = hasBarometer ? 3.0 : 10.0;

        float totalAscentM = 0f;
        float totalDistanceKm = 0f;
        double runningDistanceM = 0.0;
        double baseAltitude = Double.NaN;

        for (int i = 1; i < samples.size(); i++) {
            RecordSample prev = samples.get(i - 1);
            RecordSample curr = samples.get(i);

            boolean prevValid = prev.latitude != 0.0 || prev.longitude != 0.0;
            boolean currValid = curr.latitude != 0.0 || curr.longitude != 0.0;
            long timeDiff = curr.timestampUtcMillis - prev.timestampUtcMillis;

            // Distance accumulation with speed guard
            if (prevValid && currValid && timeDiff <= GAP_THRESHOLD_MS) {
                double distKm = haversineDistance(prev.latitude, prev.longitude, curr.latitude, curr.longitude);
                double distM = distKm * 1000.0;
                if (distM > 0) {
                    if (curr.speedKmh < MIN_SPEED_KMH) {
                        runningDistanceM = 0.0;
                    } else {
                        runningDistanceM += distM;
                        if (runningDistanceM >= DISTANCE_THRESHOLD_M) {
                            int steps = (int)(runningDistanceM / DISTANCE_THRESHOLD_M);
                            totalDistanceKm += steps * DISTANCE_THRESHOLD_M / 1000.0f;
                            runningDistanceM = runningDistanceM % DISTANCE_THRESHOLD_M;
                        }
                    }
                }
            }

            // Ascent accumulation with symmetric deadband
            boolean currAltValid = curr.calibratedAltitude > 0;
            if (!currAltValid) continue;

            double currAlt = curr.calibratedAltitude;
            long timeDiffAlt = curr.timestampUtcMillis - prev.timestampUtcMillis;

            if (Double.isNaN(baseAltitude)) {
                baseAltitude = currAlt;
                continue;
            }

            if (timeDiffAlt > GAP_THRESHOLD_MS) continue;

            double diff = currAlt - baseAltitude;

            if (Math.abs(diff) > MAX_ASCENT_M) {
                baseAltitude = currAlt;
                continue;
            }

            if (diff >= ASCENT_THRESHOLD_M) {
                int steps = (int)(diff / ASCENT_THRESHOLD_M);
                double added = steps * ASCENT_THRESHOLD_M;
                totalAscentM += added;
                baseAltitude += added;
            } else if (diff <= -ASCENT_THRESHOLD_M) {
                int steps = (int)(-diff / ASCENT_THRESHOLD_M);
                double lowered = steps * ASCENT_THRESHOLD_M;
                baseAltitude -= lowered;
            }
        }

        AppLogger.d(TAG, String.format(Locale.US,
                "AscentDistance: ascent=%.1fm, distance=%.2fkm, threshold=%.1fm, hasBarometer=%b",
                totalAscentM, totalDistanceKm, ASCENT_THRESHOLD_M, hasBarometer));

        return new Result(totalAscentM, totalDistanceKm);
    }

    private static double haversineDistance(double lat1, double lon1, double lat2, double lon2) {
        final double R = 6371.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
                Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) *
                        Math.sin(dLon / 2) * Math.sin(dLon / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return R * c;
    }
}