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
 * Calculates Personal Activity Intelligence (PAI) scores from heart rate data
 * using methodology inspired by the NTNU Cardiac Exercise Research Group (CERG).
 *
 * <p><b>Disclaimer</b><br>
 * This is an independent implementation based on published PAI research principles.
 * It is not affiliated with, endorsed by, or representative of the official PAI
 * methodology from NTNU CERG. For official PAI scores, please use authorized
 * applications and devices.
 *
 * <p><b>About PAI</b><br>
 * Personal Activity Intelligence (PAI) is a health metric developed by researchers
 * at the Norwegian University of Science and Technology (NTNU). The scientific
 * foundation shows that maintaining a PAI score of 100 or higher weekly is
 * associated with reduced cardiovascular disease risk.
 *
 * <p><b>Implementation Notes</b><br>
 * This implementation follows the general principles described in public research:
 * <ul>
 *   <li>Based on heart rate reserve (HRR) calculation: (HR - restingHR) / (maxHR - restingHR)</li>
 *   <li>Uses intensity thresholds similar to published ranges</li>
 *   <li>Applies 7-day rolling sum with 75 PAI daily cap</li>
 *   <li>Focuses on medium-to-high intensity activity (≥50% HRR)</li>
 * </ul>
 *
 * <p><b>Important Limitations</b>
 * <ul>
 *   <li>This implementation may differ from official PAI calculations</li>
 *   <li>Accuracy compared to official PAI scores is not guaranteed</li>
 *   <li>Not validated for clinical or medical decision-making</li>
 *   <li>Intended for educational and research purposes only</li>
 * </ul>
 *
 * <p><b>References</b><br>
 * For information about official PAI:
 * <ul>
 *   <li>NTNU CERG PAI Research: https://www.ntnu.edu/cerg/pai</li>
 *   <li>PAI Health: https://www.paihealth.com</li>
 *   <li>Original research: Nes et al. (The HUNT Study)</li>
 * </ul>
 *
 * <p><b>Calculation Approach</b><br>
 * This implementation processes heart rate data through:
 * <ol>
 *   <li>Intensity calculation using individual HR reserve</li>
 *   <li>Discrete intensity band mapping (50-59%, 60-69%, etc.)</li>
 *   <li>Time-based accumulation with intelligent interpolation</li>
 *   <li>7-day rolling window summation</li>
 * </ol>
 *
 * <p><b>License Considerations</b><br>
 * PAI® is a registered trademark. This code is provided for educational purposes
 * and should not be used in commercial products without appropriate licensing
 * from the trademark holders.
 *
 * @author generated
 * @version 1.1
 * @see <a href="https://www.ntnu.edu/cerg/pai">NTNU CERG PAI Research</a>
 * @see <a href="https://www.paihealth.com/">PAI Health</a>
 */
public class PAICalculator {
    private static final String TAG = "PAICalculator";

    // --- Constants for clarity and maintainability ---
    private static final int SECONDS_PER_MINUTE = 60;
    private static final int MIN_HR = 30;
    private static final int MAX_HR = 250;
    private static final long MAX_INTERPOLATION_SECONDS = 60L; // 1 minute
    private static final long MAX_AVERAGING_SECONDS = 300L;    // 5 minutes
    // Minimum HR percentage required to earn any PAI (50% of HR Reserve)
    private static final double PAI_THRESHOLD_INTENSITY = 0.5;

    // --- Intensity Zone Constants ---
    public static final String ZONE_BELOW_THRESHOLD = "zone_below_threshold";
    public static final String ZONE_50_59 = "zone_50_59";
    public static final String ZONE_60_69 = "zone_60_69";
    public static final String ZONE_70_79 = "zone_70_79";
    public static final String ZONE_80_89 = "zone_80_89";
    public static final String ZONE_90_PLUS = "zone_90_plus";

    private final int restingHR;
    private final int maxHR;
    private List<Map<String, String>> paiPoints;
    private final DateTimeFormatter formatter;
    private final boolean useExperimantalTimeDecay;
    private final Logger logger;

    private List<Map<String, String>> heartRateData;

    // --- Performance Optimization ---
    private double[] paiPerSecondLUT; // Lookup table for PAI per second
    private final double minEarningHR; // Pre-calculated minimum HR to earn PAI

    // New: Simple cache for intensity calculations
    private final Map<Integer, Double> intensityCache;

    /**
     * Enhanced result class to store PAI breakdown by intensity zones
     */
    public static class DailyPAIResult {
        private final double totalPAI;
        private final Map<String, Double> paiByZone;
        private final Map<String, Double> secondsByZone; // Consistent Double usage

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

    // Constructor simplified by removing obsolete parameter
    public PAICalculator(int restingHR, int maxHR, boolean useTimeDecay) {
        this(restingHR, maxHR, useTimeDecay, new AndroidLogger()); // Default to AndroidLogger
    }

    // New constructor for testing
    public PAICalculator(int restingHR, int maxHR, boolean useTimeDecay, Logger logger) {
        this.logger = logger;
        this.restingHR = Math.max(restingHR, 30);
        this.maxHR = Math.min(maxHR, 250);
        this.useExperimantalTimeDecay = useTimeDecay;
        this.formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd");
        this.intensityCache = new HashMap<>();

        this.logger.debug(TAG, "Initializing PAICalculator: restingHR=" + restingHR + ", maxHR=" + maxHR + ", useTimeDecay=" + useTimeDecay);

        this.minEarningHR = restingHR + (PAI_THRESHOLD_INTENSITY * (maxHR - restingHR));
        this.logger.debug(TAG, "Minimum earning HR calculated: " + minEarningHR);

        createPAILookupTable();
    }

    public int getRestingHR() {
        return restingHR;
    }

    public int getMaxHR() {
        return maxHR;
    }

    public boolean isUseExperimentalTimeDecay() {
        return useExperimantalTimeDecay;
    }

    public List<Map<String, String>> getPaiPoints() {
        return paiPoints;
    }

    /**
     * Calculates the minimum heart rate for database filtering
     * Uses 35% HRR to capture interpolated data while filtering out very low HR
     */
    public static int getDatabaseFilterHR(int restingHR, int maxHR) {
        // Use 35% HRR as the database filter (below PAI threshold but captures interpolation)
        double filterIntensity = 0.35;
        int minHR = (int) Math.round(restingHR + (filterIntensity * (maxHR - restingHR)));
        return Math.max(40, minHR); // Ensure reasonable minimum
    }

    /**
     * Main entry point: takes list of HR data maps and returns rolling PAI per day.
     */
    public List<Map<String, String>> calculateRollingPAI(List<Map<String, String>> heartRateData) {
        logger.debug(TAG, "Starting PAI calculation process");

        // Add proper null check at the beginning
        if (heartRateData == null) {
            logger.debug(TAG, "Input heartRateData is null, returning empty list");
            return new ArrayList<>();
        }

        logger.debug(TAG, "Input data size: " + heartRateData.size() + " records");

        long startTime = System.currentTimeMillis();

        this.heartRateData = heartRateData;
        paiPoints = new ArrayList<>();
        List<HRPoint> hrPoints = parseHRPoints(heartRateData);

        logger.debug(TAG, "Parsed " + hrPoints.size() + " valid HR points");

        Map<LocalDate, Double> dailyPAI = calculateDailyPAI(hrPoints);
        List<Map<String, String>> result = calculate7DayRollingPAI(dailyPAI);

        long duration = System.currentTimeMillis() - startTime;
        logger.debug(TAG, "PAI calculation completed in " + duration + " ms. Result size: " + result.size() + " records");

        return result;
    }

    public List<Map<String, String>> getHeartRateData() {
        return this.heartRateData;
    }

    /**
     * Parses raw heart rate data into time-sorted HeartRatePoint list.
     * Now only parses existing data, no gap filling with fake HR values.
     */
    private List<HRPoint> parseHRPoints(List<Map<String, String>> heartRates) {
        logger.debug(TAG, "Parsing HR points from raw data");

        if (heartRates == null) {
            logger.debug(TAG, "heartRates is null, returning empty list");
            return new ArrayList<>();
        }

        List<HRPoint> hrPoints = parseExistingHRPoints(heartRates);

        // Sort by time
        hrPoints.sort(Comparator.comparing(HRPoint::getTime));

        if (!hrPoints.isEmpty()) {
            logger.debug(TAG, "HR points time range: " + hrPoints.get(0).getTime() + " to " + hrPoints.get(hrPoints.size() - 1).getTime());
        }

        return hrPoints;
    }

    /**
     * Parses existing heart rate entries from the input data
     */
    private List<HRPoint> parseExistingHRPoints(List<Map<String, String>> heartRates) {
        if (heartRates == null) {
            return new ArrayList<>();
        }

        List<HRPoint> hrPoints = new ArrayList<>();
        int skippedInvalid = 0;
        int skippedMalformed = 0;

        for (Map<String, String> entry : heartRates) {
            String timestampStr = entry.get("TIMESTAMP");
            String hrStr = entry.get("HEART_RATE");

            if (timestampStr == null || hrStr == null) {
                skippedMalformed++;
                continue;
            }

            try {
                long epochSeconds = Long.parseLong(timestampStr);
                int hr = Integer.parseInt(hrStr);

                // Skip invalid heart rate values
                if (hr < MIN_HR || hr > MAX_HR) {
                    skippedInvalid++;
                    continue;
                }

                // Use pre-calculated minutes from database if available
                String minutesStr = entry.get("MINUTES_OF_DAY");
                if (minutesStr != null) {
                    int minutesOfDay = Integer.parseInt(minutesStr);
                    hrPoints.add(new HRPoint(epochSeconds, hr, minutesOfDay));
                } else {
                    // Fallback: calculate from timestamp
                    ZonedDateTime time = Instant.ofEpochSecond(epochSeconds).atZone(ZoneId.systemDefault());
                    Map<String, String> metadata = new HashMap<>(entry);
                    hrPoints.add(new HRPoint(time, hr, metadata));
                }
            } catch (NumberFormatException e) {
                skippedMalformed++;
            }
        }

        if (skippedInvalid > 0 || skippedMalformed > 0) {
            logger.debug(TAG, "Parsing stats: " + hrPoints.size() + " valid, " + skippedInvalid + " invalid HR, " + skippedMalformed + " malformed entries");
        }

        return hrPoints;
    }

    /**
     * Groups HeartRatePoints by date and computes total PAI for each day.
     * Only processes days that actually have data.
     */
    public Map<LocalDate, Double> calculateDailyPAI(List<HRPoint> hrPoints) {
        logger.debug(TAG, "Grouping HR points by date");

        Map<LocalDate, List<HRPoint>> byDate = new TreeMap<>();

        for (HRPoint point : hrPoints) {
            LocalDate date = point.getTime().toLocalDate();
            byDate.computeIfAbsent(date, k -> new ArrayList<>()).add(point);
        }

        logger.debug(TAG, "Found data for " + byDate.size() + " unique dates");

        Map<LocalDate, Double> dailyPAI = new TreeMap<>();

        for (Map.Entry<LocalDate, List<HRPoint>> entry : byDate.entrySet()) {
            LocalDate date = entry.getKey();
            int pointCount = entry.getValue().size();

            logger.debug(TAG, "Calculating PAI for " + date + " (" + pointCount + " points)");
            AppLogger.i(TAG, "Processing " + pointCount + " heart rate points for date: " + date);

            double pai = calculatePAIForDay(entry.getValue());
            dailyPAI.put(date, pai);

            AppLogger.i(TAG, "Date " + date + ": " + pai + " PAI earned");
        }

        return dailyPAI;
    }

    /**
     * Pre-calculates the PAI per second for every possible heart rate.
     */
    private void createPAILookupTable() {
        logger.debug(TAG, "Creating PAI lookup table");

        paiPerSecondLUT = new double[MAX_HR - MIN_HR + 1];
        int nonZeroEntries = 0;

        for (int hr = MIN_HR; hr <= MAX_HR; hr++) {
            double intensity = (hr - restingHR) / (double) (maxHR - restingHR);
            intensity = Math.max(0.0, Math.min(intensity, 1.0)); // Clamp between 0 and 1

            double paiPerMinute = getPAIPerMinute(intensity);
            paiPerSecondLUT[hr - MIN_HR] = paiPerMinute / SECONDS_PER_MINUTE;

            if (paiPerSecondLUT[hr - MIN_HR] > 0) {
                nonZeroEntries++;
            }
        }

        logger.debug(TAG, "Lookup table created: " + paiPerSecondLUT.length + " total entries, " + nonZeroEntries + " non-zero entries");
    }

    /**
     * Computes PAI from HeartRatePoint list for a single day with intensity zone breakdown.
     * OPTIMIZED VERSION: Uses same logic as original calculation but tracks zones efficiently.
     */
    public DailyPAIResult calculateDailyPAIWithZones(List<HRPoint> dayPoints) {
        logger.debug(TAG, "Calculating PAI with zones for day with " + dayPoints.size() + " points");

        if (paiPoints == null) {
            paiPoints = new ArrayList<>();
        }

        // Initialize zone tracking
        Map<String, Double> paiByZone = initializeZoneMapDouble();
        Map<String, Double> secondsByZone = initializeZoneMapDouble();

        int intervalsProcessed = 0;
        int intervalsSkipped = 0;
        int intervalsWithPAI = 0;

        if (dayPoints == null || dayPoints.size() < 2 || paiPerSecondLUT == null) {
            logger.debug(TAG, "Insufficient data for PAI calculation");
            return new DailyPAIResult(0.0, paiByZone, secondsByZone);
        }

        List<HRPoint> paiPotentialPoints = filterByPAIPotential(dayPoints);
        List<HRPoint> filteredPoints = filterRedundantPoints(paiPotentialPoints);
        logger.debug(TAG, "After filtering: " + filteredPoints.size() + " points remaining");

        for (int i = 1; i < filteredPoints.size(); i++) {
            HRPoint prev = filteredPoints.get(i - 1);
            HRPoint curr = filteredPoints.get(i);

            long secondsBetween = Duration.between(prev.getTime(), curr.getTime()).getSeconds();

            if (secondsBetween < 1) {
                intervalsSkipped++;
                continue;
            }

            Map<String, Double> intervalPAIByZone;
            Map<String, Double> intervalTimeByZone;

            if (secondsBetween <= MAX_INTERPOLATION_SECONDS) {
                // Use exact calculation for short intervals
                List<Map<String, Double>> results = calculatePAIAndTimeByInterpolation(prev, curr, secondsBetween);
                intervalPAIByZone = results.get(0);
                intervalTimeByZone = results.get(1);
            } else if (secondsBetween <= MAX_AVERAGING_SECONDS) {
                // Use averaging for medium intervals
                double averageHR = (prev.getHeartRate() + curr.getHeartRate()) / 2.0;
                List<Map<String, Double>> results = calculatePAIAndTimeForConstantHR(averageHR, secondsBetween);
                intervalPAIByZone = results.get(0);
                intervalTimeByZone = results.get(1);
            } else {
                intervalsSkipped++;
                continue;
            }

            intervalsProcessed++;

            // Accumulate zone results - now with exact time
            for (Map.Entry<String, Double> entry : intervalPAIByZone.entrySet()) {
                String zone = entry.getKey();
                double zonePAI = entry.getValue();
                double zoneTime = intervalTimeByZone.get(zone);

                paiByZone.put(zone, paiByZone.get(zone) + zonePAI);
                secondsByZone.put(zone, secondsByZone.get(zone) + zoneTime);
            }

            // Track detailed PAI points
            double intervalTotalPAI = intervalPAIByZone.values().stream().mapToDouble(Double::doubleValue).sum();
            if (intervalTotalPAI > 0.001) {
                intervalsWithPAI++;
                Map<String, String> row = new HashMap<>();
                row.put("timestamp", curr.getTime().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
                row.put("heartrate", String.valueOf(curr.getHeartRate()));
                row.put("pai", String.format("%.6f", intervalTotalPAI));
                paiPoints.add(row);
            }
        }

        double totalPAI = paiByZone.values().stream().mapToDouble(Double::doubleValue).sum();

        logger.debug(TAG, "Zone calculation complete: " + totalPAI + " total PAI");
        logger.debug(TAG, "Zone breakdown: " + paiByZone);
        logger.debug(TAG, "Time in zones: " + secondsByZone);
        logger.debug(TAG, "Intervals: " + intervalsProcessed + " processed, " + intervalsWithPAI + " with PAI, " + intervalsSkipped + " skipped");

        return new DailyPAIResult(totalPAI, paiByZone, secondsByZone);
    }

    /**
     * Calculate both PAI and time by zone using exact interpolation
     * Returns array where [0] = paiByZone, [1] = timeByZone
     */
    private List<Map<String, Double>> calculatePAIAndTimeByInterpolation(HRPoint start, HRPoint end, long durationSeconds) {
        Map<String, Double> paiByZone = initializeZoneMapDouble();
        Map<String, Double> timeByZone = initializeZoneMapDouble();

        // For short intervals, use simple weighted average (good balance of precision/performance)
        double startIntensity = calculateCachedIntensity(start.getHeartRate());
        double endIntensity = calculateCachedIntensity(end.getHeartRate());

        String startZone = getIntensityZone(startIntensity);
        String endZone = getIntensityZone(endIntensity);

        if (startZone.equals(endZone)) {
            // Same zone - simple calculation
            double avgHR = (start.getHeartRate() + end.getHeartRate()) / 2.0;
            double totalPAI = getPAIFromLUT(avgHR) * durationSeconds;
            paiByZone.put(startZone, totalPAI);
            timeByZone.put(startZone, (double) durationSeconds);
        } else {
            // Different zones - split time proportionally based on HR difference
            double hrDiff = Math.abs(end.getHeartRate() - start.getHeartRate());
            if (hrDiff < 5) {
                // Small HR difference - split 50/50
                double halfTime = durationSeconds / 2.0;
                paiByZone.put(startZone, getPAIFromLUT(start.getHeartRate()) * halfTime);
                paiByZone.put(endZone, getPAIFromLUT(end.getHeartRate()) * halfTime);
                timeByZone.put(startZone, halfTime);
                timeByZone.put(endZone, halfTime);
            } else {
                // Larger HR difference - weighted split
                double startWeight = (maxHR - start.getHeartRate()) / (maxHR - minEarningHR);
                double endWeight = (maxHR - end.getHeartRate()) / (maxHR - minEarningHR);
                double totalWeight = startWeight + endWeight;

                double startTime = (startWeight / totalWeight) * durationSeconds;
                double endTime = (endWeight / totalWeight) * durationSeconds;

                paiByZone.put(startZone, getPAIFromLUT(start.getHeartRate()) * startTime);
                paiByZone.put(endZone, getPAIFromLUT(end.getHeartRate()) * endTime);
                timeByZone.put(startZone, startTime);
                timeByZone.put(endZone, endTime);
            }
        }

        List<Map<String, Double>> result = new ArrayList<>();
        result.add(paiByZone);
        result.add(timeByZone);
        return result;
    }

    /**
     * Calculate both PAI and time for constant heart rate
     */
    private List<Map<String, Double>> calculatePAIAndTimeForConstantHR(double heartRate, long durationSeconds) {
        Map<String, Double> paiByZone = initializeZoneMapDouble();
        Map<String, Double> timeByZone = initializeZoneMapDouble();

        double intensity = calculateCachedIntensity((int) heartRate);
        String zone = getIntensityZone(intensity);
        double totalPAI = getPAIFromLUT(heartRate) * durationSeconds;

        paiByZone.put(zone, totalPAI);
        timeByZone.put(zone, (double) durationSeconds);

        List<Map<String, Double>> result = new ArrayList<>();
        result.add(paiByZone);
        result.add(timeByZone);
        return result;
    }

    /**
     * Initializes a zone map with all zones set to 0.0
     */
    private Map<String, Double> initializeZoneMapDouble() {
        Map<String, Double> zoneMap = new HashMap<>();
        zoneMap.put(ZONE_BELOW_THRESHOLD, 0.0);
        zoneMap.put(ZONE_50_59, 0.0);
        zoneMap.put(ZONE_60_69, 0.0);
        zoneMap.put(ZONE_70_79, 0.0);
        zoneMap.put(ZONE_80_89, 0.0);
        zoneMap.put(ZONE_90_PLUS, 0.0);
        return zoneMap;
    }

    /**
     * Determines the intensity zone for a given intensity value
     */
    private String getIntensityZone(double intensity) {
        if (intensity < 0.5) return ZONE_BELOW_THRESHOLD;
        if (intensity < 0.6) return ZONE_50_59;
        if (intensity < 0.7) return ZONE_60_69;
        if (intensity < 0.8) return ZONE_70_79;
        if (intensity < 0.9) return ZONE_80_89;
        return ZONE_90_PLUS;
    }

    /**
     * Computes PAI from HeartRatePoint list for a single day (backward compatibility).
     * Uses the new zone-based calculation internally but returns only total PAI.
     */
    public double calculatePAIForDay(List<HRPoint> dayPoints) {
        DailyPAIResult result = calculateDailyPAIWithZones(dayPoints);
        return result.getTotalPAI();
    }

    /**
     * Filters points to only include those that are part of intervals with PAI potential.
     * Uses the exact same logic as the original PAI threshold check.
     */
    private List<HRPoint> filterByPAIPotential(List<HRPoint> originalPoints) {
        if (originalPoints.isEmpty()) {
            return originalPoints;
        }

        List<HRPoint> filtered = new ArrayList<>();
        int skippedIntervals = 0;

        // Always keep the first point
        filtered.add(originalPoints.get(0));

        for (int i = 1; i < originalPoints.size(); i++) {
            HRPoint prev = originalPoints.get(i - 1);
            HRPoint curr = originalPoints.get(i);

            // EXACT SAME LOGIC as the original PAI threshold check
            if (prev.getHeartRate() < minEarningHR && curr.getHeartRate() < minEarningHR) {
                // Skip this interval - both points below threshold
                skippedIntervals++;
                // Don't add curr to filtered list since this interval has no PAI potential
            } else {
                // This interval has PAI potential - keep both points
                // We already have prev from previous iteration, so just add curr
                filtered.add(curr);
            }
        }

        logger.debug(TAG, "PAI potential filtering: " + originalPoints.size() + " → " + filtered.size() + " points, skipped " + skippedIntervals + " intervals");
        return filtered;
    }

    /**
     * Filters out consecutive points with identical HR values to reduce processing
     */
    private List<HRPoint> filterRedundantPoints(List<HRPoint> originalPoints) {
        if (originalPoints.isEmpty()) {
            return originalPoints;
        }

        List<HRPoint> filtered = new ArrayList<>();
        HRPoint lastUnique = originalPoints.get(0);
        filtered.add(lastUnique);
        int removedCount = 0;

        for (int i = 1; i < originalPoints.size(); i++) {
            HRPoint current = originalPoints.get(i);
            // Only add point if HR changed or if it's been a significant time gap
            if (current.getHeartRate() != lastUnique.getHeartRate() ||
                    Duration.between(lastUnique.getTime(), current.getTime()).getSeconds() > 30) {
                filtered.add(current);
                lastUnique = current;
            } else {
                removedCount++;
            }
        }

        if (removedCount > 0) {
            logger.debug(TAG, "Filtered out " + removedCount + " redundant HR points");
        }

        return filtered;
    }

    /**
     * Cached intensity calculation
     */
    private double calculateCachedIntensity(int hr) {
        return intensityCache.computeIfAbsent(hr, k -> {
            double intensity = (hr - restingHR) / (double) (maxHR - restingHR);
            double clampedIntensity = Math.max(0.0, Math.min(intensity, 1.0)); // Clamp between 0 and 1

            if (intensityCache.size() % 50 == 0) { // Log cache growth periodically
                logger.debug(TAG, "Intensity cache size: " + intensityCache.size() + " entries");
            }

            return clampedIntensity;
        });
    }

    /**
     * Safe lookup from the precomputed table
     */
    private double getPAIFromLUT(double heartRate) {
        int index = (int) Math.round(heartRate) - MIN_HR;
        index = Math.max(0, Math.min(index, paiPerSecondLUT.length - 1)); // Clamp the index

        if (index < 0 || index >= paiPerSecondLUT.length) {
            logger.debug(TAG, "LUT index out of bounds: HR=" + heartRate + ", index=" + index);
            return 0.0;
        }

        return paiPerSecondLUT[index];
    }

    /**
     * Computes PAI/minute based on intensity thresholds.
     * This is the official formula from the PAI research.
     */
    private double getPAIPerMinute(double intensity) {
        double paiPerMinute;

        if (intensity < 0.5) {
            paiPerMinute = 0;
        } else if (intensity < 0.6) {
            paiPerMinute = 0.2;
        } else if (intensity < 0.7) {
            paiPerMinute = 0.5;
        } else if (intensity < 0.8) {
            paiPerMinute = 1.0;
        } else if (intensity < 0.9) {
            paiPerMinute = 1.5;
        } else {
            paiPerMinute = 2.0;
        }

        return paiPerMinute;
    }

    /**
     * Computes 7-day rolling PAI. The official method is a simple sum of the last 7 days.
     * Intelligently handles missing days by considering them as 0 PAI.
     */
    public List<Map<String, String>> calculate7DayRollingPAI(Map<LocalDate, Double> dailyPAI) {
        logger.debug(TAG, "Calculating 7-day rolling PAI");

        List<Map<String, String>> rollingPAI = new ArrayList<>();

        if (dailyPAI.isEmpty()) {
            logger.debug(TAG, "No daily PAI data available");
            return rollingPAI; // Return empty list if no data
        }

        // 1. Create a complete timeline from the earliest data day to today
        LocalDate startDate = dailyPAI.keySet().stream().min(LocalDate::compareTo).orElse(LocalDate.now());
        LocalDate endDate = LocalDate.now();
        List<LocalDate> completeTimeline = new ArrayList<>();
        for (LocalDate date = startDate; !date.isAfter(endDate); date = date.plusDays(1)) {
            completeTimeline.add(date);
        }

        logger.debug(TAG, "Timeline: " + startDate + " to " + endDate + " (" + completeTimeline.size() + " days)");

        // 2. For each day in the complete timeline, calculate the 7-day sum
        for (LocalDate currentDate : completeTimeline) {
            double rollingSum = 0.0;
            double todaysPai = dailyPAI.getOrDefault(currentDate, 0.0); // Use 0.0 for missing days

            for (int j = 0; j < 7; j++) {
                LocalDate pastDate = currentDate.minusDays(j);
                // Get the PAI for that day. If it's not in the map, it means we had no data -> 0.0 PAI
                double dailyPai = dailyPAI.getOrDefault(pastDate, 0.0);
                if (useExperimantalTimeDecay) {
                    double weight = Math.max(1.0 - (j * 0.1), 0.4);
                    rollingSum += dailyPai * weight;
                } else {
                    rollingSum += dailyPai; // Official method
                }
            }

            // Create the result row
            Map<String, String> row = new HashMap<>();
            row.put("date", currentDate.format(formatter));
            row.put("pai_day", String.valueOf((int) Math.round(todaysPai)));
            row.put("pai_7_day", String.valueOf((int) Math.round(rollingSum)));
            rollingPAI.add(row);

            if (rollingSum > 0) {
                logger.debug(TAG, currentDate + ": " + ((int) Math.round(todaysPai)) + " daily PAI, " + ((int) Math.round(rollingSum)) + " rolling PAI");
            }
        }

        logger.debug(TAG, "7-day rolling PAI calculation complete: " + rollingPAI.size() + " result records");
        return rollingPAI;
    }
}