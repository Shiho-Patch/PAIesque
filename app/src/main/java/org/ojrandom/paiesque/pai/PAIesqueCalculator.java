package org.ojrandom.paiesque.pai;

import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.data.HRPoint;

import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Enhanced PAIesque calculator with continuous exponential scoring
 * using zone segment method for consistency and performance.
 */
public class PAIesqueCalculator {
    private static final String TAG = "PAICalculator";

    // --- Constants ---
    private static final int MIN_HR = 30;
    private static final int MAX_HR = 250;
    private static final long MAX_INTERPOLATION_SECONDS = 300L;
    private static final double EPSILON = 0.001;

    // Default TRIMP exponent (average of male 1.92 and female 1.67, rounded to 1.8)
    private static final double DEFAULT_TRIMP_EXPONENT = 1.8;

    private static final double DEFAULT_PAI_SCALING_FACTOR = 0.3;

    // Zone definitions (for visualization)
    public static final String ZONE_BELOW_THRESHOLD = "zone_below_threshold";
    public static final String ZONE_50_59 = "zone_50_59";
    public static final String ZONE_60_69 = "zone_60_69";
    public static final String ZONE_70_79 = "zone_70_79";
    public static final String ZONE_80_89 = "zone_80_89";
    public static final String ZONE_90_PLUS = "zone_90_plus";

    private static final String[] ZONES = {
            ZONE_BELOW_THRESHOLD,  // Zone 0: < 50% HRmax (0 PAI/min)
            ZONE_50_59,            // Zone 1: 50-59% HRmax
            ZONE_60_69,            // Zone 2: 60-69% HRmax
            ZONE_70_79,            // Zone 3: 70-79% HRmax
            ZONE_80_89,            // Zone 4: 80-89% HRmax
            ZONE_90_PLUS           // Zone 5: 90%+ HRmax
    };

    // --- Instance variables ---
    private final int restingHR;
    private final int maxHR;
    private final double minEarningHR;    // 50% of HRmax
    private final boolean useExperimentalTimeDecay;
    private final double trimpExponent;   // TRIMP exponent (1.92 for men, 1.67 for women, 1.8 default)
    private final double paiScalingFactor;
    private final DateTimeFormatter formatter;

    // Zone boundaries in HR values (based on HRmax percentages)
    private final double[] zoneBoundariesHR;

    // Pre-calculated continuous PAI score for every possible HR (30-250 bpm)
    private final double[] continuousPAICache;

    // Zone cache for visualization
    private final int[] zoneCache;

    // Existing constructor for backward compatibility
    public PAIesqueCalculator(int restingHR, int maxHR, boolean useTimeDecay) {
        this(restingHR, maxHR, useTimeDecay, DEFAULT_TRIMP_EXPONENT, DEFAULT_PAI_SCALING_FACTOR);
    }

    // New constructor with configurable TRIMP exponent
    public PAIesqueCalculator(int restingHR, int maxHR, boolean useTimeDecay, double trimpExponent, double paiScalingFactor) {
        if (restingHR >= maxHR) {
            throw new IllegalArgumentException(
                    String.format("restingHR (%d) must be less than maxHR (%d)", restingHR, maxHR)
            );
        }


        this.restingHR = Math.max(restingHR, MIN_HR);
        this.maxHR = Math.min(Math.max(maxHR, this.restingHR + 1), MAX_HR);
        this.useExperimentalTimeDecay = useTimeDecay;
        this.trimpExponent = trimpExponent;
        this.paiScalingFactor = paiScalingFactor;
        this.formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd");

        // 50% of HRmax threshold
        this.minEarningHR = 0.5 * this.maxHR;

        // Zone boundaries based on HRmax percentages
        this.zoneBoundariesHR = calculateZoneBoundariesHR();

        // Initialize caches
        this.continuousPAICache = new double[MAX_HR - MIN_HR + 1];
        this.zoneCache = new int[MAX_HR - MIN_HR + 1];
        initializeCaches();

        AppLogger.d(TAG, String.format(
                "PAI Calculator: restingHR=%d, maxHR=%d, minEarningHR=%.1f (50%% HRmax), exponent=%.2f",
                this.restingHR, this.maxHR, this.minEarningHR, this.trimpExponent
        ));
    }

    /**
     * Zone boundaries based on HRmax percentages
     */
    private double[] calculateZoneBoundariesHR() {
        return new double[] {
                0.5 * maxHR,   // 50%
                0.6 * maxHR,   // 60%
                0.7 * maxHR,   // 70%
                0.8 * maxHR,   // 80%
                0.9 * maxHR,   // 90%
                MAX_HR         // 100% (capped at 250)
        };
    }

    /**
     * Initialize caches for fast lookup
     */
    private void initializeCaches() {
        for (int hr = MIN_HR; hr <= MAX_HR; hr++) {
            int index = hr - MIN_HR;

            // 1. Zone for visualization (based on HRmax %)
            zoneCache[index] = calculateZoneIndex(hr);

            // 2. Continuous PAI score
            if (hr < minEarningHR) {
                continuousPAICache[index] = 0.0;
            } else {
                // Exponential scoring with configurable TRIMP exponent
                double intensity = calculateIntensity(hr);
                double paiPerMinute = intensity * Math.exp(trimpExponent * intensity) * paiScalingFactor;;
                // Convert to PAI per second for cache
                continuousPAICache[index] = paiPerMinute / 60.0;
            }
        }
    }

    /**
     * Calculate intensity (0.0 to 1.0) for given HR
     * Uses Karvonen formula for points above 50% HRmax threshold
     */
    private double calculateIntensity(int heartRate) {
        // Use 50% HRmax as threshold
        if (heartRate <= this.minEarningHR) return 0.0;
        if (heartRate >= maxHR) return 1.0;

        // Use Karvonen formula (HRR) for intensity scaling
        // (HR - restingHR) / (maxHR - restingHR)
        double intensity = (heartRate - this.restingHR) / (double)(maxHR - this.restingHR);
        return Math.max(0.0, Math.min(intensity, 1.0));
    }

    /**
     * Zone calculation for HRmax percentages
     */
    private int calculateZoneIndex(int heartRate) {
        if (heartRate < MIN_HR) return 0;
        if (heartRate > MAX_HR) return 5;

        double hrPercent = (heartRate / (double)maxHR) * 100.0;

        if (hrPercent < 50.0) return 0;
        if (hrPercent < 60.0) return 1;
        if (hrPercent < 70.0) return 2;
        if (hrPercent < 80.0) return 3;
        if (hrPercent < 90.0) return 4;
        return 5;
    }

    /**
     * Fast O(1) continuous PAI lookup
     */
    private double getContinuousPAIForHR(int heartRate) {
        if (heartRate < MIN_HR) return 0.0;
        if (heartRate > MAX_HR) return continuousPAICache[MAX_HR - MIN_HR];

        return continuousPAICache[heartRate - MIN_HR];
    }

    /**
     * Fast O(1) zone lookup
     */
    private int getZoneIndex(int heartRate) {
        if (heartRate < MIN_HR) return 0;
        if (heartRate > MAX_HR) return 5;

        return zoneCache[heartRate - MIN_HR];
    }

    // --- Result class ---
    public static class DailyPAIResult {
        private final double totalPAI;
        private final Map<String, Double> paiByZone;
        private final Map<String, Double> secondsByZone;

        public DailyPAIResult(double totalPAI, Map<String, Double> paiByZone,
                              Map<String, Double> secondsByZone) {
            this.totalPAI = totalPAI;
            this.paiByZone = Collections.unmodifiableMap(new HashMap<>(paiByZone));
            this.secondsByZone = Collections.unmodifiableMap(new HashMap<>(secondsByZone));
        }

        public double getTotalPAI() { return totalPAI; }
        public Map<String, Double> getPaiByZone() { return paiByZone; }
        public Map<String, Double> getSecondsByZone() { return secondsByZone; }

        @Override
        public String toString() {
            return String.format("DailyPAIResult{total=%.2f, zones=%s}", totalPAI, paiByZone);
        }
    }

    /**
     * Core calculation using zone segment method
     * Ensures: sum(zone PAIs) == total PAI
     */
    public DailyPAIResult calculateDailyPAIWithZones(List<HRPoint> dayPoints) {
        if (dayPoints == null || dayPoints.isEmpty() || dayPoints.size() < 2) {
            AppLogger.d(TAG, "Insufficient data for PAI calculation");
            return new DailyPAIResult(0.0, createEmptyZoneMap(), createEmptyZoneMap());
        }

        double[] zoneTimeSeconds = new double[ZONES.length];
        double[] zonePAI = new double[ZONES.length];
        double totalPAI = 0.0;
        int intervalsProcessed = 0;

        for (int i = 1; i < dayPoints.size(); i++) {
            HRPoint prev = dayPoints.get(i - 1);
            HRPoint curr = dayPoints.get(i);

            long secondsBetween = Duration.between(prev.getTime(), curr.getTime()).getSeconds();

            if (secondsBetween <= 0 || secondsBetween > MAX_INTERPOLATION_SECONDS) {
                continue;
            }

            intervalsProcessed++;
            processInterval(prev.getHeartRate(), curr.getHeartRate(), secondsBetween,
                    zoneTimeSeconds, zonePAI);
        }

        // Sum zone PAIs to get total (already done in processInterval, but double-check)
        double calculatedTotalPAI = 0.0;
        for (int zone = 0; zone < ZONES.length; zone++) {
            calculatedTotalPAI += zonePAI[zone];
        }

        // Build result maps
        Map<String, Double> paiByZone = new HashMap<>();
        Map<String, Double> secondsByZone = new HashMap<>();

        for (int zone = 0; zone < ZONES.length; zone++) {
            paiByZone.put(ZONES[zone], zonePAI[zone]);
            secondsByZone.put(ZONES[zone], zoneTimeSeconds[zone]);
        }

        AppLogger.d(TAG, String.format(
                "Processed %d intervals, total PAI=%.2f",
                intervalsProcessed, calculatedTotalPAI
        ));

        return new DailyPAIResult(calculatedTotalPAI, paiByZone, secondsByZone);
    }

    /**
     * Process a single interval - handles all cases
     */
    private void processInterval(double startHR, double endHR, long totalSeconds,
                                 double[] zoneTimeSeconds, double[] zonePAI) {
        // Fast path: Constant HR OR very short interval
        if (Math.abs(endHR - startHR) < EPSILON || totalSeconds <= 5) {
            // Can't cross zones in 5 seconds with normal HR changes
            double avgHR = (startHR + endHR) / 2.0;
            int zone = getZoneIndex((int)Math.round(avgHR));
            double pai = getContinuousPAIForHR((int)Math.round(avgHR)) * totalSeconds;

            zoneTimeSeconds[zone] += totalSeconds;
            zonePAI[zone] += pai;
            return;
        }

        // For longer intervals: Use zone boundary logic
        double hrChangePerSecond = (endHR - startHR) / totalSeconds;
        double currentTime = 0.0;
        double currentHR = startHR;
        int currentZone = getZoneIndex((int)Math.round(currentHR));

        while (currentTime < totalSeconds - EPSILON) {
            // Find next zone boundary
            Double nextBoundaryHR = null;
            int nextZone = currentZone;

            if (hrChangePerSecond > 0) {
                // HR increasing
                for (int i = currentZone; i < zoneBoundariesHR.length; i++) {
                    if (zoneBoundariesHR[i] > currentHR + EPSILON &&
                            zoneBoundariesHR[i] <= endHR + EPSILON) {
                        nextBoundaryHR = zoneBoundariesHR[i];
                        nextZone = Math.min(5, i + 1);
                        break;
                    }
                }
            } else {
                // HR decreasing
                for (int i = currentZone; i >= 0; i--) {
                    double boundary = (i == 0) ? minEarningHR : zoneBoundariesHR[i - 1];
                    if (boundary < currentHR - EPSILON &&
                            boundary >= endHR - EPSILON) {
                        nextBoundaryHR = boundary;
                        nextZone = Math.max(0, i - 1);
                        break;
                    }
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
                // Calculate PAI for this zone segment
                double segmentEndHR = currentHR + (hrChangePerSecond * segmentDuration);
                double avgHR = (currentHR + segmentEndHR) / 2.0;
                double segmentPAI = getContinuousPAIForHR((int)Math.round(avgHR)) * segmentDuration;

                zoneTimeSeconds[currentZone] += segmentDuration;
                zonePAI[currentZone] += segmentPAI;
            }

            currentTime = segmentEndTime;

            if (nextBoundaryHR != null) {
                currentZone = nextZone;
                currentHR = nextBoundaryHR;
            } else {
                currentHR = startHR + (hrChangePerSecond * currentTime);
                currentZone = getZoneIndex((int)Math.round(currentHR));
            }
        }
    }

    /**
     * Create empty zone map
     */
    private Map<String, Double> createEmptyZoneMap() {
        Map<String, Double> map = new HashMap<>();
        for (String zone : ZONES) {
            map.put(zone, 0.0);
        }
        return map;
    }

    // --- Other public methods ---

    public List<Map<String, String>> calculate7DayRollingPAI(Map<LocalDate, Double> dailyPAI) {
        AppLogger.d(TAG, "Calculating 7-day rolling PAI");
        List<Map<String, String>> rollingPAI = new ArrayList<>();

        if (dailyPAI.isEmpty()) {
            return rollingPAI;
        }

        LocalDate startDate = dailyPAI.keySet().stream()
                .min(LocalDate::compareTo)
                .orElse(LocalDate.now());
        LocalDate endDate = LocalDate.now();

        for (LocalDate currentDate = startDate;
             !currentDate.isAfter(endDate);
             currentDate = currentDate.plusDays(1)) {

            double rollingSum = 0.0;
            double todaysPai = dailyPAI.getOrDefault(currentDate, 0.0);

            for (int j = 0; j < 7; j++) {
                LocalDate pastDate = currentDate.minusDays(j);
                double dailyPai = dailyPAI.getOrDefault(pastDate, 0.0);

                if (useExperimentalTimeDecay) {
                    double weight = Math.max(1.0 - (j * 0.1), 0.4);
                    rollingSum += dailyPai * weight;
                } else {
                    rollingSum += dailyPai;
                }
            }

            Map<String, String> row = new HashMap<>();
            row.put("date", currentDate.format(formatter));
            row.put("pai_day", String.valueOf((int) Math.round(todaysPai)));
            row.put("pai_7_day", String.valueOf((int) Math.round(rollingSum)));
            rollingPAI.add(row);
        }

        return rollingPAI;
    }

    public static int getDatabaseFilterHR(int restingHR, int maxHR) {
        double filterIntensity = 0.25;
        int minHR = (int) Math.round(restingHR + (filterIntensity * (maxHR - restingHR)));
        return Math.max(40, minHR);
    }

    /**
     * Getter for TRIMP exponent (optional, for debugging/display)
     */
    public double getTrimpExponent() {
        return trimpExponent;
    }

    /**
     * Returns the default TRIMP exponent value (1.8)
     */
    public static double getDefaultTrimpExponent() {
        return DEFAULT_TRIMP_EXPONENT;
    }
}