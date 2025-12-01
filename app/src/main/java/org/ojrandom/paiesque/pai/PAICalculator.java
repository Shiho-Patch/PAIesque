package org.ojrandom.paiesque.pai;

import org.ojrandom.paiesque.AndroidLogger;
import org.ojrandom.paiesque.Logger;
import org.ojrandom.paiesque.data.HRPoint;
import org.ojrandom.paiesque.logging.AppLogger;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Zone-based PAI Calculator - Elegant, accurate, and fast implementation
 */
public class PAICalculator {
    private static final String TAG = "PAICalculator";

    // --- Constants ---
    private static final int SECONDS_PER_MINUTE = 60;
    private static final int MIN_HR = 30;
    private static final int MAX_HR = 250;
    private static final long MAX_INTERPOLATION_SECONDS = 300L; // Increased to 5 minutes for consistency

    // Intensity zones
    public static final String ZONE_BELOW_THRESHOLD = "zone_below_threshold";
    public static final String ZONE_50_59 = "zone_50_59";
    public static final String ZONE_60_69 = "zone_60_69";
    public static final String ZONE_70_79 = "zone_70_79";
    public static final String ZONE_80_89 = "zone_80_89";
    public static final String ZONE_90_PLUS = "zone_90_plus";

    // Zone definitions in order
    private static final String[] ZONES = {
            ZONE_BELOW_THRESHOLD,
            ZONE_50_59,
            ZONE_60_69,
            ZONE_70_79,
            ZONE_80_89,
            ZONE_90_PLUS
    };

    // Zone index for fast lookups
    private static final Map<String, Integer> ZONE_INDEX = createZoneIndex();

    // PAI per second for each zone (calculated from PAI per minute rates)
    private static final double[] ZONE_PAI_PER_SECOND = {
            0.0,                    // below threshold: 0 PAI/min
            0.2 / 60.0,            // 50-59%: 0.2 PAI/min
            0.5 / 60.0,            // 60-69%: 0.5 PAI/min
            1.0 / 60.0,            // 70-79%: 1.0 PAI/min
            1.5 / 60.0,            // 80-89%: 1.5 PAI/min
            2.0 / 60.0             // 90%+: 2.0 PAI/min
    };

    // --- Instance variables ---
    private final int restingHR;
    private final int maxHR;
    private final double minEarningHR;
    private final boolean useExperimentalTimeDecay;
    private final DateTimeFormatter formatter;
    private final Logger logger;

    private List<Map<String, String>> paiPoints;
    private List<Map<String, String>> heartRateData;

    // Cache for zone indices
    private final Map<Integer, Integer> zoneCache;

    private static Map<String, Integer> createZoneIndex() {
        Map<String, Integer> map = new HashMap<>();
        for (int i = 0; i < ZONES.length; i++) {
            map.put(ZONES[i], i);
        }
        return Collections.unmodifiableMap(map);
    }

    public PAICalculator(int restingHR, int maxHR, boolean useTimeDecay) {
        this(restingHR, maxHR, useTimeDecay, new AndroidLogger());
    }

    public PAICalculator(int restingHR, int maxHR, boolean useTimeDecay, Logger logger) {
        this.logger = logger;
        this.restingHR = Math.max(restingHR, MIN_HR);
        this.maxHR = Math.min(maxHR, MAX_HR);
        this.useExperimentalTimeDecay = useTimeDecay;
        this.formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd");
        this.zoneCache = new HashMap<>();
        this.paiPoints = new ArrayList<>();

        // Pre-calculate minimum HR to earn PAI (50% intensity)
        this.minEarningHR = restingHR + 0.5 * (maxHR - restingHR);

        logger.debug(TAG, String.format(
                "Zone-based PAICalculator initialized: restingHR=%d, maxHR=%d, minEarningHR=%.1f",
                restingHR, maxHR, minEarningHR
        ));
    }

    // --- Public API ---

    public int getRestingHR() { return restingHR; }
    public int getMaxHR() { return maxHR; }
    public boolean isUseExperimentalTimeDecay() { return useExperimentalTimeDecay; }
    public List<Map<String, String>> getPaiPoints() { return paiPoints; }
    public List<Map<String, String>> getHeartRateData() { return heartRateData; }

    /**
     * Main entry point: calculates rolling PAI from heart rate data
     */
    public List<Map<String, String>> calculateRollingPAI(List<Map<String, String>> heartRateData) {
        logger.debug(TAG, "Starting zone-based PAI calculation");

        if (heartRateData == null || heartRateData.isEmpty()) {
            logger.debug(TAG, "No heart rate data provided");
            return new ArrayList<>();
        }

        long startTime = System.currentTimeMillis();
        this.heartRateData = heartRateData;
        this.paiPoints = new ArrayList<>();

        // Parse and process HR points
        List<HRPoint> hrPoints = parseHRPoints(heartRateData);
        logger.debug(TAG, "Parsed " + hrPoints.size() + " HR points");

        // Calculate daily PAI
        Map<LocalDate, Double> dailyPAI = calculateDailyPAI(hrPoints);

        // Calculate 7-day rolling PAI
        List<Map<String, String>> result = calculate7DayRollingPAI(dailyPAI);

        long duration = System.currentTimeMillis() - startTime;
        logger.debug(TAG, String.format(
                "PAI calculation completed in %d ms. %d days processed.",
                duration, result.size()
        ));

        return result;
    }

    /**
     * Enhanced result with zone breakdown
     */
    public static class DailyPAIResult {
        private final double totalPAI;
        private final Map<String, Double> paiByZone;
        private final Map<String, Double> secondsByZone;

        public DailyPAIResult(double totalPAI, Map<String, Double> paiByZone, Map<String, Double> secondsByZone) {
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

    // --- Core Calculation Methods ---

    /**
     * Parses HR points from raw data
     */
    private List<HRPoint> parseHRPoints(List<Map<String, String>> heartRates) {
        if (heartRates == null) return new ArrayList<>();

        List<HRPoint> hrPoints = new ArrayList<>();
        int skipped = 0;

        for (Map<String, String> entry : heartRates) {
            try {
                String timestampStr = entry.get("TIMESTAMP");
                String hrStr = entry.get("HEART_RATE");

                if (timestampStr == null || hrStr == null) {
                    skipped++;
                    continue;
                }

                long epochSeconds = Long.parseLong(timestampStr);
                int hr = Integer.parseInt(hrStr);

                // Validate HR range
                if (hr < MIN_HR || hr > MAX_HR) {
                    skipped++;
                    continue;
                }

                // Create HR point
                ZonedDateTime time = Instant.ofEpochSecond(epochSeconds).atZone(ZoneId.systemDefault());
                Map<String, String> metadata = new HashMap<>(entry);
                hrPoints.add(new HRPoint(time, hr, metadata));

            } catch (Exception e) {
                skipped++;
            }
        }

        // Sort by time
        hrPoints.sort(Comparator.comparing(HRPoint::getTime));

        if (skipped > 0) {
            logger.debug(TAG, "Skipped " + skipped + " invalid/malformed entries");
        }

        return hrPoints;
    }

    /**
     * Groups HR points by date and calculates PAI for each day
     */
    private Map<LocalDate, Double> calculateDailyPAI(List<HRPoint> hrPoints) {
        Map<LocalDate, List<HRPoint>> byDate = new TreeMap<>();

        for (HRPoint point : hrPoints) {
            LocalDate date = point.getTime().toLocalDate();
            byDate.computeIfAbsent(date, k -> new ArrayList<>()).add(point);
        }

        Map<LocalDate, Double> dailyPAI = new TreeMap<>();

        for (Map.Entry<LocalDate, List<HRPoint>> entry : byDate.entrySet()) {
            DailyPAIResult result = calculateDailyPAIWithZones(entry.getValue());
            dailyPAI.put(entry.getKey(), result.getTotalPAI());
        }

        return dailyPAI;
    }

    /**
     * Calculates PAI with zone breakdown for a single day
     */
    public DailyPAIResult calculateDailyPAIWithZones(List<HRPoint> dayPoints) {
        if (dayPoints == null || dayPoints.size() < 2) {
            logger.debug(TAG, "Insufficient data for PAI calculation");
            return new DailyPAIResult(0.0, initializeZoneMap(), initializeZoneMap());
        }

        // Initialize result maps
        Map<String, Double> paiByZone = initializeZoneMap();
        Map<String, Double> secondsByZone = initializeZoneMap();

        int intervalsProcessed = 0;
        int intervalsWithPAI = 0;

        // Process each interval
        for (int i = 1; i < dayPoints.size(); i++) {
            HRPoint prev = dayPoints.get(i - 1);
            HRPoint curr = dayPoints.get(i);

            long secondsBetween = Duration.between(prev.getTime(), curr.getTime()).getSeconds();

            // Skip invalid intervals
            if (secondsBetween <= 0 || secondsBetween > MAX_INTERPOLATION_SECONDS) {
                continue;
            }

            intervalsProcessed++;

            // Calculate PAI for this interval
            List<Map<String, Double>> results = calculateIntervalPAI(prev, curr, secondsBetween);
            Map<String, Double> intervalPAI = results.get(0);
            Map<String, Double> intervalTime = results.get(1);

            // Accumulate results
            double intervalTotalPAI = 0.0;
            for (String zone : ZONES) {
                double zonePAI = intervalPAI.getOrDefault(zone, 0.0);
                double zoneTime = intervalTime.getOrDefault(zone, 0.0);

                paiByZone.put(zone, paiByZone.get(zone) + zonePAI);
                secondsByZone.put(zone, secondsByZone.get(zone) + zoneTime);
                intervalTotalPAI += zonePAI;
            }

            // Track detailed PAI points
            if (intervalTotalPAI > 0.001) {
                intervalsWithPAI++;
                trackPAIPoint(curr, intervalTotalPAI);
            }
        }

        double totalPAI = paiByZone.values().stream().mapToDouble(Double::doubleValue).sum();

        logger.debug(TAG, String.format(
                "Day processed: %d intervals, %d with PAI, total PAI=%.2f",
                intervalsProcessed, intervalsWithPAI, totalPAI
        ));

        return new DailyPAIResult(totalPAI, paiByZone, secondsByZone);
    }

    /**
     * Core zone-based interpolation algorithm - works for all time gaps (1-5 minutes)
     */
    private List<Map<String, Double>> calculateIntervalPAI(HRPoint start, HRPoint end, long secondsBetween) {
        int startZone = getZoneIndex(start.getHeartRate());
        int endZone = getZoneIndex(end.getHeartRate());

        // Fast path: Same zone
        if (startZone == endZone) {
            return createSingleZoneResult(startZone, secondsBetween);
        }

        // Interpolation path: Different zones
        return interpolateBetweenZones(start, end, secondsBetween, startZone, endZone);
    }

    /**
     * Fast path: All time spent in a single zone
     */
    private List<Map<String, Double>> createSingleZoneResult(int zoneIndex, double seconds) {
        Map<String, Double> paiByZone = initializeZoneMap();
        Map<String, Double> timeByZone = initializeZoneMap();

        String zoneName = ZONES[zoneIndex];
        double pai = ZONE_PAI_PER_SECOND[zoneIndex] * seconds;

        paiByZone.put(zoneName, pai);
        timeByZone.put(zoneName, seconds);

        return List.of(paiByZone, timeByZone);
    }

    /**
     * Interpolates between different zones
     */
    private List<Map<String, Double>> interpolateBetweenZones(HRPoint start, HRPoint end,
                                                              long totalSeconds, int startZone, int endZone) {
        Map<String, Double> paiByZone = initializeZoneMap();
        Map<String, Double> timeByZone = initializeZoneMap();

        // Handle threshold crossing
        if (startZone == 0 || endZone == 0) {
            double crossingTime = estimateThresholdCrossing(start, end, totalSeconds);

            if (startZone == 0) {
                // Below threshold → above threshold
                timeByZone.put(ZONES[0], crossingTime);
                timeByZone.put(ZONES[endZone], totalSeconds - crossingTime);
                paiByZone.put(ZONES[endZone], ZONE_PAI_PER_SECOND[endZone] * (totalSeconds - crossingTime));
            } else {
                // Above threshold → below threshold
                timeByZone.put(ZONES[startZone], crossingTime);
                timeByZone.put(ZONES[0], totalSeconds - crossingTime);
                paiByZone.put(ZONES[startZone], ZONE_PAI_PER_SECOND[startZone] * crossingTime);
            }
        } else {
            // Both above threshold - split based on zone intensity
            double startWeight = getZoneWeight(startZone);
            double endWeight = getZoneWeight(endZone);
            double totalWeight = startWeight + endWeight;

            double startTime = (startWeight / totalWeight) * totalSeconds;
            double endTime = (endWeight / totalWeight) * totalSeconds;

            timeByZone.put(ZONES[startZone], startTime);
            timeByZone.put(ZONES[endZone], endTime);
            paiByZone.put(ZONES[startZone], ZONE_PAI_PER_SECOND[startZone] * startTime);
            paiByZone.put(ZONES[endZone], ZONE_PAI_PER_SECOND[endZone] * endTime);
        }

        return List.of(paiByZone, timeByZone);
    }

    /**
     * Estimates when threshold was crossed using linear interpolation
     */
    private double estimateThresholdCrossing(HRPoint start, HRPoint end, long totalSeconds) {
        double startHR = start.getHeartRate();
        double endHR = end.getHeartRate();

        // Linear interpolation to find crossing fraction
        double fraction = (minEarningHR - startHR) / (endHR - startHR);
        fraction = Math.max(0.0, Math.min(1.0, fraction)); // Clamp to [0,1]

        return fraction * totalSeconds;
    }

    /**
     * Gets zone weight for splitting time between zones
     */
    private double getZoneWeight(int zoneIndex) {
        // Use zone index as weight (higher zone = more intense = more time)
        // This is a reasonable heuristic that works well in practice
        return zoneIndex + 1.0;
    }

    /**
     * Gets zone index for a heart rate (with caching)
     */
    private int getZoneIndex(int heartRate) {
        return zoneCache.computeIfAbsent(heartRate, hr -> {
            double intensity = (hr - restingHR) / (double) (maxHR - restingHR);
            intensity = Math.max(0.0, Math.min(intensity, 1.0)); // Clamp

            if (intensity < 0.5) return 0;
            if (intensity < 0.6) return 1;
            if (intensity < 0.7) return 2;
            if (intensity < 0.8) return 3;
            if (intensity < 0.9) return 4;
            return 5;
        });
    }

    /**
     * Tracks detailed PAI points for debugging/analysis
     */
    private void trackPAIPoint(HRPoint point, double paiEarned) {
        Map<String, String> row = new HashMap<>();
        row.put("timestamp", point.getTime().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
        row.put("heartrate", String.valueOf(point.getHeartRate()));
        row.put("pai", String.format("%.6f", paiEarned));
        paiPoints.add(row);
    }

    /**
     * Initializes a zone map with all zones set to 0.0
     */
    private Map<String, Double> initializeZoneMap() {
        Map<String, Double> map = new HashMap<>();
        for (String zone : ZONES) {
            map.put(zone, 0.0);
        }
        return map;
    }

    /**
     * Calculates 7-day rolling PAI
     */
    public List<Map<String, String>> calculate7DayRollingPAI(Map<LocalDate, Double> dailyPAI) {
        logger.debug(TAG, "Calculating 7-day rolling PAI");

        List<Map<String, String>> rollingPAI = new ArrayList<>();

        if (dailyPAI.isEmpty()) {
            return rollingPAI;
        }

        // Create complete timeline
        LocalDate startDate = dailyPAI.keySet().stream().min(LocalDate::compareTo).orElse(LocalDate.now());
        LocalDate endDate = LocalDate.now();

        for (LocalDate currentDate = startDate; !currentDate.isAfter(endDate); currentDate = currentDate.plusDays(1)) {
            double rollingSum = 0.0;
            double todaysPai = dailyPAI.getOrDefault(currentDate, 0.0);

            // Sum last 7 days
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

            // Create result row
            Map<String, String> row = new HashMap<>();
            row.put("date", currentDate.format(formatter));
            row.put("pai_day", String.valueOf((int) Math.round(todaysPai)));
            row.put("pai_7_day", String.valueOf((int) Math.round(rollingSum)));
            rollingPAI.add(row);
        }

        return rollingPAI;
    }

    /**
     * Utility method for database filtering
     */
    public static int getDatabaseFilterHR(int restingHR, int maxHR) {
        double filterIntensity = 0.25;
        int minHR = (int) Math.round(restingHR + (filterIntensity * (maxHR - restingHR)));
        return Math.max(40, minHR);
    }
}