package org.ojrandom.paiesque.analysis;

import org.ojrandom.paiesque.logging.AppLogger;

import java.util.List;
import java.util.Locale;

/**
 * Utility class for calculating net ascent and distance from recorded samples.
 * Uses a per‑sample symmetric deadband to ignore small oscillations,
 * with different thresholds for barometric (3 m) and GPS (10 m) altitudes.
 */
public class AscentDistanceCalculator {

    private static final String TAG = "AscentDistanceCalculator";

    private static final long GAP_THRESHOLD_MS = 120_000;      // 2 minutes gap resets reference
    private static final double MAX_ASCENT_STEP_M = 50.0;       // sanity limit for a single jump
    private static final double DISTANCE_THRESHOLD_M = 20.0;

    private static final double BARO_THRESHOLD_M = 3.0;
    private static final double GPS_THRESHOLD_M = 10.0;

    public static class Result {
        public final float totalAscentM;
        public final float totalDistanceKm;

        public Result(float totalAscentM, float totalDistanceKm) {
            this.totalAscentM = totalAscentM;
            this.totalDistanceKm = totalDistanceKm;
        }
    }

    /**
     * Calculate ascent and distance for a list of samples.
     * The sample list must be sorted by timestamp ascending.
     *
     * @param samples list of RecordSample (chronological order)
     * @return Result containing total ascent in metres and total distance in km
     */
    public static Result calculate(List<RecordSample> samples) {
        if (samples == null || samples.size() < 2) {
            return new Result(0f, 0f);
        }

        float totalAscentM = 0f;
        float totalDistanceKm = 0f;
        double runningDistanceM = 0.0;
        double baseAltitude = Double.NaN;

        for (int i = 1; i < samples.size(); i++) {
            RecordSample prev = samples.get(i - 1);
            RecordSample curr = samples.get(i);

            // --- Distance accumulation (unchanged) ---
            boolean prevValid = prev.latitude != 0.0 || prev.longitude != 0.0;
            boolean currValid = curr.latitude != 0.0 || curr.longitude != 0.0;
            long timeDiff = curr.timestampUtcMillis - prev.timestampUtcMillis;

            if (prevValid && currValid && timeDiff <= GAP_THRESHOLD_MS) {
                double distKm = haversineDistance(prev.latitude, prev.longitude, curr.latitude, curr.longitude);
                double distM = distKm * 1000.0;
                if (distM > 0) {
                    runningDistanceM += distM;
                    if (runningDistanceM >= DISTANCE_THRESHOLD_M) {
                        int steps = (int) (runningDistanceM / DISTANCE_THRESHOLD_M);
                        totalDistanceKm += steps * DISTANCE_THRESHOLD_M / 1000.0f;
                        runningDistanceM = runningDistanceM % DISTANCE_THRESHOLD_M;
                    }
                }
            }

            // --- Altitude selection and deadband ---
            // Determine which altitude value to use and its noise threshold
            double currAlt;
            double threshold;
            if (curr.altitudeSource == 2) {   // barometric / hybrid
                currAlt = curr.calibratedAltitude;
                threshold = BARO_THRESHOLD_M;
            } else {
                currAlt = curr.altitude;
                threshold = GPS_THRESHOLD_M;
            }

            // Skip if altitude is not available (0 usually means invalid)
            if (currAlt == 0.0) continue;

            // Initialise reference altitude with the first valid sample
            if (Double.isNaN(baseAltitude)) {
                baseAltitude = currAlt;
                continue;
            }

            // Time gap check – reset reference if too long
            long timeDiffAlt = curr.timestampUtcMillis - prev.timestampUtcMillis;
            if (timeDiffAlt > GAP_THRESHOLD_MS) {
                baseAltitude = currAlt;
                continue;
            }

            double diff = currAlt - baseAltitude;

            // Sanity check for unrealistic jumps
            if (Math.abs(diff) > MAX_ASCENT_STEP_M) {
                baseAltitude = currAlt;
                continue;
            }

            // Symmetric deadband logic
            if (diff >= threshold) {
                // Real ascent – add full difference and update reference
                totalAscentM += diff;
                baseAltitude = currAlt;
            } else if (diff <= -threshold) {
                // Real descent – just update reference, no ascent added
                baseAltitude = currAlt;
            }
            // else: |diff| < threshold → noise, ignore (reference unchanged)
        }

        AppLogger.d(TAG, String.format(Locale.US,
                "AscentDistance: ascent=%.1fm, distance=%.2fkm, thresholds baro=%.1fm gps=%.1fm",
                totalAscentM, totalDistanceKm, BARO_THRESHOLD_M, GPS_THRESHOLD_M));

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