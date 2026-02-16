package org.ojrandom.paiesque.pai;

import org.ojrandom.paiesque.data.HRPoint;
import org.ojrandom.paiesque.logging.AppLogger;

import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * TRIMP Calculator implementing 4 methods:
 * - Cheng TRIMP (Cheng et al., 1992)
 * - Banister TRIMP (Banister, 1991)
 * - iTRIMP (Stagno et al., 2007)
 * - PAI-like (Cheng × factor)
 *
 * Uses pre-calculated caches for O(1) performance.
 * Zone boundaries based on Seiler & Tønnessen (2009) polarized model.
 */
public class TrimpCalculator {
    private static final String TAG = "TrimpCalculator";

    // ========== HARDCODED DEFAULTS FROM WEB APP ==========

    // HR Parameters
    private static final double LT_PERCENT = 75.0;  // %VO2max at lactate threshold

    // Cheng Constants (Cheng et al., 1992)
    private static final double K1 = 0.006;        // Fixed coefficient
    private static final double K2 = 0.012;        // Fixed coefficient
    private static final double BETA = 0.045;       // Fitness-dependent exponent

    // Banister Parameters (Banister, 1991 - male defaults)
    private static final double A_MALE = 0.64;      // Scaling factor
    private static final double B_MALE = 1.92;      // Exponential weight

    // iTRIMP Parameters (Stagno et al., 2007)
    private static final double ITRIMP_B = 1.9;     // Lactate-derived exponent

    // PAI Calibration (from web app)
    private static final double PAI_FACTOR = 1.8;   // Cheng × factor

    // Zone Boundaries (Seiler & Tønnessen, 2009)
    private static final double ZONE_LOW_UPPER = 0.85;      // 85% of LT
    private static final double ZONE_MODERATE_UPPER = 1.05; // 105% of LT

    // Constants from original PAIesqueCalculator (keep for compatibility)
    private static final int MIN_HR = 30;
    private static final int MAX_HR = 250;
    private static final long MAX_INTERPOLATION_SECONDS = 300L;
    private static final double EPSILON = 0.001;

    // ========== INSTANCE VARIABLES ==========

    private final int hrRest;
    private final int hrMax;
    private final double hrLT;  // Lactate threshold HR

    // Pre-calculated caches for O(1) lookup (ultra-fast approach)
    private final double[][] trimpCache;  // [method][hrIndex]
    private final int[] zoneCache;        // [hrIndex] 0=low, 1=moderate, 2=high

    private final DateTimeFormatter formatter;

    // ========== CONSTRUCTOR ==========

    public TrimpCalculator(int hrRest, int hrMax) {
        this.hrRest = hrRest;
        this.hrMax = hrMax;
        this.hrLT = hrRest + (LT_PERCENT / 100.0) * (hrMax - hrRest);
        this.formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd");

        // Initialize caches (30-250 inclusive = 221 values)
        this.trimpCache = new double[4][MAX_HR - MIN_HR + 1];
        this.zoneCache = new int[MAX_HR - MIN_HR + 1];

        initializeCaches();

        AppLogger.d(TAG, String.format(
                "TrimpCalculator initialized: rest=%d, max=%d, LT=%.1f bpm",
                hrRest, hrMax, hrLT));
    }

    private void initializeCaches() {
        for (int hr = MIN_HR; hr <= MAX_HR; hr++) {
            int index = hr - MIN_HR;

            // Pre-calculate per-second values for all 4 methods
            trimpCache[0][index] = chengPerSecond(hr);     // Method 1
            trimpCache[1][index] = banisterPerSecond(hr);  // Method 2
            trimpCache[2][index] = itrimpPerSecond(hr);    // Method 3
            trimpCache[3][index] = paiPerSecond(hr);       // Method 4

            // Pre-calculate zone (0=low, 1=moderate, 2=high)
            zoneCache[index] = getZoneForHR(hr);
        }
    }

    // ========== PER-SECOND CALCULATIONS ==========

    private double chengPerSecond(int hr) {
        double percentVO2 = ((hr - hrRest) / (double)(hrMax - hrRest)) * 100;

        if (percentVO2 <= LT_PERCENT) {
            return K1 * percentVO2 / 60.0;
        } else {
            double excess = percentVO2 - LT_PERCENT;
            double load = K1 * LT_PERCENT + K2 * excess * Math.exp(BETA * excess);
            return load / 60.0;
        }
    }

    private double banisterPerSecond(int hr) {
        double hrr = (hr - hrRest) / (double)(hrMax - hrRest);
        if (hrr <= 0) return 0;

        double trimp = hrr * A_MALE * Math.exp(B_MALE * hrr);
        return trimp / 60.0;
    }

    private double itrimpPerSecond(int hr) {
        double hrr = (hr - hrRest) / (double)(hrMax - hrRest);
        if (hrr <= 0) return 0;

        double itrimp = hrr * Math.exp(ITRIMP_B * hrr);
        return itrimp / 60.0;
    }

    private double paiPerSecond(int hr) {
        return chengPerSecond(hr) * PAI_FACTOR;
    }

    /**
     * Fast O(1) lookup from cache
     */
    private double getTrimpPerSecond(int hr, int methodIndex) {
        if (hr < MIN_HR) return 0.0;
        if (hr > MAX_HR) hr = MAX_HR;
        return trimpCache[methodIndex][hr - MIN_HR];
    }

    // ========== ZONE CALCULATION ==========

    private int getZoneForHR(int hr) {
        if (hr < hrLT * ZONE_LOW_UPPER) {
            return 0; // Low zone
        } else if (hr < hrLT * ZONE_MODERATE_UPPER) {
            return 1; // Moderate zone
        } else {
            return 2; // High zone
        }
    }

    /**
     * Fast O(1) zone lookup
     */
    private int getZoneIndex(int hr) {
        if (hr < MIN_HR) return 0;
        if (hr > MAX_HR) hr = MAX_HR;
        return zoneCache[hr - MIN_HR];
    }

    // ========== DAILY PROCESSING ==========

    /**
     * Result class for one day, one method
     * NOW INCLUDES both time AND score per zone
     */
    public static class DailyTrimpResult {
        public final double totalTrimp;
        public final double secondsLow;
        public final double secondsModerate;
        public final double secondsHigh;
        public final double scoreLow;
        public final double scoreModerate;
        public final double scoreHigh;

        public DailyTrimpResult(double totalTrimp,
                                double secondsLow, double secondsModerate, double secondsHigh,
                                double scoreLow, double scoreModerate, double scoreHigh) {
            this.totalTrimp = totalTrimp;
            this.secondsLow = secondsLow;
            this.secondsModerate = secondsModerate;
            this.secondsHigh = secondsHigh;
            this.scoreLow = scoreLow;
            this.scoreModerate = scoreModerate;
            this.scoreHigh = scoreHigh;
        }
    }

    /**
     * Calculate TRIMP for one day using specified method
     * Uses the exact same zone segment logic as original PAIesqueCalculator
     */
    public DailyTrimpResult calculateDailyTrimp(List<HRPoint> dayPoints, int methodId) {
        if (dayPoints == null || dayPoints.size() < 2) {
            return new DailyTrimpResult(0, 0, 0, 0, 0, 0, 0);
        }

        // Convert methodId to cache index (1-based to 0-based)
        int methodIndex = methodId - 1;

        double totalTrimp = 0;
        double[] zoneSeconds = new double[3]; // 0=low, 1=moderate, 2=high
        double[] zoneScores = new double[3];  // 0=low, 1=moderate, 2=high

        for (int i = 1; i < dayPoints.size(); i++) {
            HRPoint prev = dayPoints.get(i - 1);
            HRPoint curr = dayPoints.get(i);

            long seconds = Duration.between(prev.getTime(), curr.getTime()).getSeconds();
            if (seconds <= 0 || seconds > MAX_INTERPOLATION_SECONDS) {
                continue;
            }

            // Use the same zone segment method as original PAIesqueCalculator
            totalTrimp = processInterval(prev.getHeartRate(), curr.getHeartRate(), seconds,
                    methodIndex, zoneSeconds, zoneScores, totalTrimp);
        }

        return new DailyTrimpResult(totalTrimp,
                zoneSeconds[0], zoneSeconds[1], zoneSeconds[2],
                zoneScores[0], zoneScores[1], zoneScores[2]);
    }

    /**
     * Exact copy of original PAIesqueCalculator.processInterval()
     * but adapted for multiple methods and 3 zones instead of 6
     * NOW TRACKS BOTH TIME AND SCORE PER ZONE
     */
    private double processInterval(double startHR, double endHR, long totalSeconds,
                                   int methodIndex, double[] zoneSeconds, double[] zoneScores,
                                   double totalTrimp) {
        // Fast path: Constant HR or very short interval
        if (Math.abs(endHR - startHR) < EPSILON || totalSeconds <= 5) {
            double avgHR = (startHR + endHR) / 2.0;
            int roundedHR = (int) Math.round(avgHR);
            int zone = getZoneIndex(roundedHR);
            double trimpPerSecond = getTrimpPerSecond(roundedHR, methodIndex);
            double segmentTrimp = trimpPerSecond * totalSeconds;

            zoneSeconds[zone] += totalSeconds;
            zoneScores[zone] += segmentTrimp;
            totalTrimp += segmentTrimp;
            return totalTrimp;
        }

        // For longer intervals: Zone boundary logic
        double hrChangePerSecond = (endHR - startHR) / totalSeconds;
        double currentTime = 0.0;
        double currentHR = startHR;
        int currentZone = getZoneIndex((int) Math.round(currentHR));

        while (currentTime < totalSeconds - EPSILON) {
            // Find next zone boundary
            Double nextBoundaryHR = null;
            int nextZone = currentZone;

            // Zone boundaries in HR values
            double[] boundaries = {
                    hrLT * ZONE_LOW_UPPER,        // Low → Moderate
                    hrLT * ZONE_MODERATE_UPPER     // Moderate → High
            };

            if (hrChangePerSecond > 0) {
                // HR increasing
                if (currentZone == 0 && boundaries[0] > currentHR + EPSILON) {
                    nextBoundaryHR = boundaries[0];
                    nextZone = 1;
                } else if (currentZone == 1 && boundaries[1] > currentHR + EPSILON) {
                    nextBoundaryHR = boundaries[1];
                    nextZone = 2;
                }
            } else {
                // HR decreasing
                if (currentZone == 2 && boundaries[1] < currentHR - EPSILON) {
                    nextBoundaryHR = boundaries[1];
                    nextZone = 1;
                } else if (currentZone == 1 && boundaries[0] < currentHR - EPSILON) {
                    nextBoundaryHR = boundaries[0];
                    nextZone = 0;
                }
            }

            double segmentEndTime;
            if (nextBoundaryHR != null) {
                segmentEndTime = currentTime + (nextBoundaryHR - currentHR) / hrChangePerSecond;
                segmentEndTime = Math.min(segmentEndTime, totalSeconds);
            } else {
                segmentEndTime = totalSeconds;
            }

            double segmentDuration = segmentEndTime - currentTime;
            if (segmentDuration > EPSILON) {
                double segmentEndHR = currentHR + (hrChangePerSecond * segmentDuration);
                double avgHR = (currentHR + segmentEndHR) / 2.0;
                int roundedHR = (int) Math.round(avgHR);
                double trimpPerSecond = getTrimpPerSecond(roundedHR, methodIndex);
                double segmentTrimp = trimpPerSecond * segmentDuration;

                zoneSeconds[currentZone] += segmentDuration;
                zoneScores[currentZone] += segmentTrimp;
                totalTrimp += segmentTrimp;
            }

            currentTime = segmentEndTime;

            if (nextBoundaryHR != null) {
                currentZone = nextZone;
                currentHR = nextBoundaryHR;
            } else {
                currentHR = startHR + (hrChangePerSecond * currentTime);
                currentZone = getZoneIndex((int) Math.round(currentHR));
            }
        }
        return totalTrimp;
    }

    // ========== 7-DAY ROLLING CALCULATION (KEPT EXACTLY AS IN ORIGINAL) ==========

    /**
     * EXACT COPY from original PAIesqueCalculator - kept for compatibility
     * Calculates 7-day rolling values from daily TRIMP scores
     */
    public List<Map<String, String>> calculate7DayRollingTrimp(Map<LocalDate, Double> dailyTrimp) {
        AppLogger.d(TAG, "Calculating 7-day rolling TRIMP");
        List<Map<String, String>> rollingTrimp = new ArrayList<>();

        if (dailyTrimp.isEmpty()) {
            return rollingTrimp;
        }

        LocalDate startDate = dailyTrimp.keySet().stream()
                .min(LocalDate::compareTo)
                .orElse(LocalDate.now());
        LocalDate endDate = LocalDate.now();

        for (LocalDate currentDate = startDate;
             !currentDate.isAfter(endDate);
             currentDate = currentDate.plusDays(1)) {

            double rollingSum = 0.0;
            double todaysTrimp = dailyTrimp.getOrDefault(currentDate, 0.0);

            for (int j = 0; j < 7; j++) {
                LocalDate pastDate = currentDate.minusDays(j);
                double dailyValue = dailyTrimp.getOrDefault(pastDate, 0.0);

                // Using false for time decay (same as original default)
                rollingSum += dailyValue;
            }

            Map<String, String> row = new HashMap<>();
            row.put("date", currentDate.format(formatter));
            row.put("trimp_day", String.valueOf((int) Math.round(todaysTrimp)));
            row.put("trimp_7_day", String.valueOf((int) Math.round(rollingSum)));
            rollingTrimp.add(row);
        }

        return rollingTrimp;
    }
}