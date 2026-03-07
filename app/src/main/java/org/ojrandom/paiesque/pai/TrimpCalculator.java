package org.ojrandom.paiesque.pai;

import org.ojrandom.paiesque.data.HRPoint;
import org.ojrandom.paiesque.data.SettingsManager;
import org.ojrandom.paiesque.data.AppConstants;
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
 * - PAI-like (base method × calibration)
 *
 * Uses pre-calculated caches for O(1) performance.
 * Zone boundaries based on Seiler & Tønnessen (2009) polarized model.
 * Now supports configurable scoring thresholds per method.
 */
public class TrimpCalculator {
    private static final String TAG = "TrimpCalculator";

    // ========== FIXED CONSTANTS (from original papers) ==========

    // Cheng Constants (Cheng et al., 1992) - fixed coefficients
    private static final double K1 = 0.006;
    private static final double K2 = 0.012;

    // Zone Boundaries (Seiler & Tønnessen, 2009) - fixed
    private static final double ZONE_LOW_UPPER = 0.85;      // 85% of LT
    private static final double ZONE_MODERATE_UPPER = 1.05; // 105% of LT

    // Constants from original PAIesqueCalculator (keep for compatibility)
    private static final int MIN_HR = 30;
    private static final int MAX_HR = 250;
    private static final long MAX_INTERPOLATION_SECONDS = 300L;
    private static final double EPSILON = 0.001;

    // ========== INSTANCE VARIABLES (loaded from settings) ==========

    private final int hrRest;
    private final int hrMax;
    private final double hrLT;  // Lactate threshold HR

    // Settings-loaded parameters
    private final double ltPercent;           // From fitness level
    private final double chengBeta;            // From settings
    private final double banisterA;            // Gender-based from settings
    private final double banisterB;            // From settings
    private final double itrimB;               // From settings
    private final double paiCalibration;       // Method-specific from settings
    private final String paiMethod;            // Selected PAI base method

    // Threshold types for each method (loaded from settings)
    private final String thresholdTypeMethod1; // Banister in settings
    private final String thresholdTypeMethod2; // iTRIMP in settings
    private final String thresholdTypeMethod3; // LT-TRIMP in settings
    private final String thresholdTypeMethod4; // PAI in settings

    // Pre-calculated threshold BPM values - REMAPPED to correct method IDs
    private final int thresholdBpmCheng;      // Method 1 (CHENG) uses thresholdTypeMethod3 (LT-TRIMP)
    private final int thresholdBpmBanister;   // Method 2 (BANISTER) uses thresholdTypeMethod1 (Banister)
    private final int thresholdBpmItrimp;     // Method 3 (ITRIMP) uses thresholdTypeMethod2 (iTRIMP)
    private final int thresholdBpmPai;        // Method 4 (PAI) uses thresholdTypeMethod4 (PAI)

    // Pre-calculated caches for O(1) lookup (ultra-fast approach)
    private final double[][] trimpCache;  // [method][hrIndex]
    private final int[] zoneCache;        // [hrIndex] 0=low, 1=moderate, 2=high

    private final DateTimeFormatter formatter;

    // ========== CONSTRUCTOR ==========

    public TrimpCalculator(int hrRest, int hrMax, SettingsManager settingsManager) {
        this.hrRest = hrRest;
        this.hrMax = hrMax;

        // Load all settings
        this.chengBeta = settingsManager.getChengBeta();
        this.banisterB = settingsManager.getBanisterB();
        this.itrimB = settingsManager.getItrimpB();
        this.paiMethod = settingsManager.getPaiMethod();

        // Load threshold types from settings
        this.thresholdTypeMethod1 = settingsManager.getTrimpThresholdMethod1(); // Banister
        this.thresholdTypeMethod2 = settingsManager.getTrimpThresholdMethod2(); // iTRIMP
        this.thresholdTypeMethod3 = settingsManager.getTrimpThresholdMethod3(); // LT-TRIMP
        this.thresholdTypeMethod4 = settingsManager.getTrimpThresholdMethod4(); // PAI

        // Load the correct PAI calibration based on selected method
        switch (paiMethod) {
            case "banister":
                this.paiCalibration = settingsManager.getPaiCalibrationBanister();
                AppLogger.d(TAG, "Using Banister PAI calibration: " + paiCalibration);
                break;
            case "itrimp":
                this.paiCalibration = settingsManager.getPaiCalibrationItrimp();
                AppLogger.d(TAG, "Using iTRIMP PAI calibration: " + paiCalibration);
                break;
            case "lttrimp":
            default:
                this.paiCalibration = settingsManager.getPaiCalibrationLtTrimp();
                AppLogger.d(TAG, "Using LT-TRIMP PAI calibration: " + paiCalibration);
                break;
        }

        // Banister a coefficient is gender-based
        boolean isFemale = "female".equals(settingsManager.getGender());
        this.banisterA = isFemale ? 0.86 : 0.64;

        // Calculate LT% from fitness level
        int fitness = settingsManager.getFitnessLevel();
        this.ltPercent = calculateLTPercent(fitness);

        // Calculate LT heart rate
        this.hrLT = hrRest + (ltPercent / 100.0) * (hrMax - hrRest);

        this.formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd");

        // ========== FIX: Remap thresholds to correct method IDs ==========
        // Method ID 1 = CHENG (LT-TRIMP) -> uses LT-TRIMP threshold (type 3)
        this.thresholdBpmCheng = getThresholdBpm(thresholdTypeMethod3, hrRest, hrMax);

        // Method ID 2 = BANISTER -> uses Banister threshold (type 1)
        this.thresholdBpmBanister = getThresholdBpm(thresholdTypeMethod1, hrRest, hrMax);

        // Method ID 3 = ITRIMP -> uses iTRIMP threshold (type 2)
        this.thresholdBpmItrimp = getThresholdBpm(thresholdTypeMethod2, hrRest, hrMax);

        // Method ID 4 = PAI -> uses PAI threshold (type 4)
        this.thresholdBpmPai = getThresholdBpm(thresholdTypeMethod4, hrRest, hrMax);

        AppLogger.d(TAG, String.format("Threshold BPM values - Cheng: %d, Banister: %d, iTRIMP: %d, PAI: %d",
                thresholdBpmCheng, thresholdBpmBanister, thresholdBpmItrimp, thresholdBpmPai));

        // Initialize caches (30-250 inclusive = 221 values)
        this.trimpCache = new double[4][MAX_HR - MIN_HR + 1];
        this.zoneCache = new int[MAX_HR - MIN_HR + 1];

        initializeCaches();

        AppLogger.d(TAG, String.format("Settings: RHR=%d, HRmax=%d, LT=%.1f bpm (%.1f%% of HRmax)",
                hrRest, hrMax, hrLT, ltPercent));

        AppLogger.d(TAG, String.format("LT-TRIMP: β=%.3f, threshold=%d bpm",
                chengBeta, thresholdBpmCheng));
        AppLogger.d(TAG, String.format("Banister: a=%.2f, b=%.2f, threshold=%d bpm",
                banisterA, banisterB, thresholdBpmBanister));
        AppLogger.d(TAG, String.format("iTRIMP: b=%.2f, threshold=%d bpm",
                itrimB, thresholdBpmItrimp));
        AppLogger.d(TAG, String.format("PAI: base=%s, calibration=%.2f, threshold=%d bpm",
                paiMethod, paiCalibration, thresholdBpmPai));

        AppLogger.d(TAG, String.format(
                "TrimpCalculator initialized: rest=%d, max=%d, LT=%.1f bpm, LT%%=%.1f, " +
                        "LT-TRIMP β=%.3f, Banister a=%.2f, Banister b=%.2f, iTRIMP b=%.2f, PAI cal=%.2f (method: %s)",
                hrRest, hrMax, hrLT, ltPercent, chengBeta, banisterA, banisterB, itrimB, paiCalibration, paiMethod));
    }

    /**
     * Calculate LT% from fitness level (0-100)
     * Maps: Untrained (0-24) → 63%, Recreational (25-49) → 75%,
     *       Trained (50-74) → 82%, Elite (75-100) → 88%
     */
    private double calculateLTPercent(int fitness) {
        if (fitness < 25) return 63.0;
        if (fitness < 50) return 75.0;
        if (fitness < 75) return 82.0;
        return 88.0;
    }

    /**
     * Convert threshold type to actual BPM value
     */
    private int getThresholdBpm(String thresholdType, int hrRest, int hrMax) {
        switch (thresholdType) {
            case AppConstants.TrimpThresholdTypes.HRREST:
                return hrRest;
            case AppConstants.TrimpThresholdTypes.HRMAX_50:
                return (int)Math.round(hrMax * 0.5);
            case AppConstants.TrimpThresholdTypes.HRR_50:
                return hrRest + (int)Math.round((hrMax - hrRest) * 0.5);
            default:
                AppLogger.w(TAG, "Unknown threshold type: " + thresholdType + ", using HRrest");
                return hrRest;
        }
    }

    /**
     * Initialize caches with threshold-based zeroing
     * Uses the remapped threshold values for each method
     */
    private void initializeCaches() {
        for (int hr = MIN_HR; hr <= MAX_HR; hr++) {
            int index = hr - MIN_HR;

            // Method 1 (Cheng/LT-TRIMP) - zero if below threshold
            if (hr < thresholdBpmCheng) {
                trimpCache[0][index] = 0.0;
            } else {
                trimpCache[0][index] = chengPerSecond(hr);
            }

            // Method 2 (Banister) - zero if below threshold
            if (hr < thresholdBpmBanister) {
                trimpCache[1][index] = 0.0;
            } else {
                trimpCache[1][index] = banisterPerSecond(hr);
            }

            // Method 3 (iTRIMP) - zero if below threshold
            if (hr < thresholdBpmItrimp) {
                trimpCache[2][index] = 0.0;
            } else {
                trimpCache[2][index] = itrimpPerSecond(hr);
            }

            // Method 4 (PAI) - zero if below threshold
            if (hr < thresholdBpmPai) {
                trimpCache[3][index] = 0.0;
            } else {
                trimpCache[3][index] = paiPerSecond(hr);
            }

            // Pre-calculate zone (0=low, 1=moderate, 2=high) - unchanged
            zoneCache[index] = getZoneForHR(hr);
        }

        AppLogger.d(TAG, "Caches initialized with threshold-based zeroing");
    }

    // ========== PER-SECOND CALCULATIONS (use instance variables) ==========

    private double chengPerSecond(int hr) {
        double percentVO2 = ((hr - hrRest) / (double)(hrMax - hrRest)) * 100;

        if (percentVO2 <= ltPercent) {
            return K1 * percentVO2 / 60.0;
        } else {
            double excess = percentVO2 - ltPercent;
            double load = K1 * ltPercent + K2 * excess * Math.exp(chengBeta * excess);
            return load / 60.0;
        }
    }

    private double banisterPerSecond(int hr) {
        double hrr = (hr - hrRest) / (double)(hrMax - hrRest);
        if (hrr <= 0) return 0;

        double trimp = hrr * banisterA * Math.exp(banisterB * hrr);
        return trimp / 60.0;
    }

    private double itrimpPerSecond(int hr) {
        double hrr = (hr - hrRest) / (double)(hrMax - hrRest);
        if (hrr <= 0) return 0;

        double itrimp = hrr * Math.exp(itrimB * hrr);
        return itrimp / 60.0;
    }

    /**
     * PAI is the selected base method scaled by method-specific calibration
     */
    private double paiPerSecond(int hr) {
        double baseLoad;

        // Use the selected base method
        switch (paiMethod) {
            case "banister":
                baseLoad = banisterPerSecond(hr);
                break;
            case "itrimp":
                baseLoad = itrimpPerSecond(hr);
                break;
            case "lttrimp":
            default:
                baseLoad = chengPerSecond(hr);
                break;
        }

        return baseLoad * paiCalibration;
    }

    /**
     * Fast O(1) lookup from cache
     * methodIndex: 0=Cheng, 1=Banister, 2=iTRIMP, 3=PAI
     */
    private double getTrimpPerSecond(int hr, int methodIndex) {
        if (hr < MIN_HR) return 0.0;
        int clampedHr = hr;
        if (clampedHr > MAX_HR) clampedHr = MAX_HR;
        return trimpCache[methodIndex][clampedHr - MIN_HR];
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
        int clampedHr = hr;
        if (clampedHr > MAX_HR) clampedHr = MAX_HR;
        return zoneCache[clampedHr - MIN_HR];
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

    // ========== GETTERS ==========

    public double getChengBeta() { return chengBeta; }
    public double getBanisterA() { return banisterA; }
    public double getBanisterB() { return banisterB; }
    public double getItrimB() { return itrimB; }
    public double getPaiCalibration() { return paiCalibration; }
    public double getLtPercent() { return ltPercent; }
    public double getHrLT() { return hrLT; }

    // Getters for threshold values
    public int getThresholdBpmCheng() { return thresholdBpmCheng; }
    public int getThresholdBpmBanister() { return thresholdBpmBanister; }
    public int getThresholdBpmItrimp() { return thresholdBpmItrimp; }
    public int getThresholdBpmPai() { return thresholdBpmPai; }
}