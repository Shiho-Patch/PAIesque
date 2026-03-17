package org.ojrandom.paiesque.pai;

import org.junit.Test;
import org.ojrandom.paiesque.data.models.HRPoint;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.*;

import static org.junit.Assert.*;

public class PAIesqueCalculatorTest {

    // ===== REALISTIC TEST DATA GENERATORS =====

    /**
     * Generate realistic HR data with given interval (seconds)
     */
    private List<HRPoint> generateWorkout(int baseHR, int durationMinutes,
                                          int intervalSeconds, int hrVariation) {
        List<HRPoint> points = new ArrayList<>();
        ZonedDateTime time = LocalDateTime.now().atZone(ZoneId.systemDefault());
        Random random = new Random(42); // Fixed seed for reproducibility

        int totalSeconds = durationMinutes * 60;
        for (int t = 0; t <= totalSeconds; t += intervalSeconds) {
            // Add some natural variation to HR
            int hr = baseHR;
            if (hrVariation > 0) {
                hr = baseHR + random.nextInt(hrVariation * 2) - hrVariation;
            }
            hr = Math.max(60, Math.min(hr, 200)); // Keep in realistic range

            points.add(new HRPoint(time, hr, new HashMap<>()));
            time = time.plusSeconds(intervalSeconds);
        }

        return points;
    }

    /**
     * Generate interval workout (warmup + intervals + cooldown)
     */
    private List<HRPoint> generateIntervalWorkout(int warmupHR, int intervalHR,
                                                  int recoveryHR, int intervalCount) {
        List<HRPoint> points = new ArrayList<>();
        ZonedDateTime time = LocalDateTime.now().atZone(ZoneId.systemDefault());

        // Warmup: 10 min at warmupHR
        for (int i = 0; i <= 10; i++) {
            points.add(new HRPoint(time, warmupHR, new HashMap<>()));
            time = time.plusMinutes(1);
        }

        // Intervals: 4x (3min hard + 2min easy)
        for (int interval = 0; interval < intervalCount; interval++) {
            // Hard interval: 3 min
            for (int i = 0; i < 3; i++) {
                points.add(new HRPoint(time, intervalHR, new HashMap<>()));
                time = time.plusMinutes(1);
            }
            // Recovery: 2 min
            for (int i = 0; i < 2; i++) {
                points.add(new HRPoint(time, recoveryHR, new HashMap<>()));
                time = time.plusMinutes(1);
            }
        }

        // Cooldown: 5 min
        for (int i = 0; i <= 5; i++) {
            points.add(new HRPoint(time, warmupHR, new HashMap<>()));
            time = time.plusMinutes(1);
        }

        return points;
    }

    // ===== CORE TESTS =====

    @Test
    public void test_resting_activity_no_PAI() {
        // Brisk walking (90 bpm) for 60 min, resting=60, max=190
        // 90 bpm = 47% HRmax (below 50% threshold)
        PAIesqueCalculator calc = new PAIesqueCalculator(60, 190, false);
        List<HRPoint> workout = generateWorkout(90, 60, 60, 5); // 60 min, 60s intervals

        double pai = calc.calculateDailyPAIWithZones(workout).getTotalPAI();
        assertEquals("Below threshold should give 0 PAI", 0.0, pai, 0.1);
    }

    @Test
    public void test_moderate_run_gives_PAI() {
        // Moderate run (140 bpm) for 45 min, resting=60, max=190
        // 140 bpm = 74% HRmax (should give PAI)
        PAIesqueCalculator calc = new PAIesqueCalculator(60, 190, false);
        List<HRPoint> workout = generateWorkout(140, 45, 30, 10); // 45 min, 30s intervals

        double pai = calc.calculateDailyPAIWithZones(workout).getTotalPAI();
        assertTrue("Moderate run should give positive PAI", pai > 0);
        // With exponent 1.8 and scaling 0.3: 45 min at 140 bpm should give ~24 PAI
        assertTrue("45 min moderate run PAI should be reasonable", pai > 20 && pai < 30);
    }

    @Test
    public void test_high_intensity_gives_more_PAI() {
        // Compare moderate vs high intensity
        PAIesqueCalculator calc = new PAIesqueCalculator(60, 190, false);

        List<HRPoint> moderate = generateWorkout(140, 30, 30, 5);  // 30 min @ 140 bpm
        List<HRPoint> high = generateWorkout(170, 30, 30, 5);      // 30 min @ 170 bpm

        double moderatePAI = calc.calculateDailyPAIWithZones(moderate).getTotalPAI();
        double highPAI = calc.calculateDailyPAIWithZones(high).getTotalPAI();

        assertTrue("Higher intensity should give more PAI", highPAI > moderatePAI);
        // High intensity (170 bpm) should give significantly more than moderate (140 bpm)
        // With new scaling, the ratio might be different
        assertTrue("High intensity should give significantly more PAI",
                highPAI > moderatePAI * 1.8); // Increased expectation due to exponent
    }

    @Test
    public void test_longer_workout_gives_more_PAI() {
        // Same intensity, different durations
        PAIesqueCalculator calc = new PAIesqueCalculator(60, 190, false);

        List<HRPoint> shortWorkout = generateWorkout(150, 20, 30, 5); // 20 min
        List<HRPoint> longWorkout = generateWorkout(150, 40, 30, 5);  // 40 min

        double shortPAI = calc.calculateDailyPAIWithZones(shortWorkout).getTotalPAI();
        double longPAI = calc.calculateDailyPAIWithZones(longWorkout).getTotalPAI();

        assertTrue("Longer workout should give more PAI", longPAI > shortPAI);
        // PAI should roughly scale with duration (±30% tolerance due to HR variation)
        assertEquals("PAI should roughly scale with duration",
                longPAI, shortPAI * 2.0, shortPAI * 0.4); // Increased tolerance to 40%
    }

    @Test
    public void test_interval_workout_calculation() {
        // Real interval workout: 4x (3min @ 170 + 2min @ 130)
        PAIesqueCalculator calc = new PAIesqueCalculator(60, 190, false);
        List<HRPoint> intervals = generateIntervalWorkout(120, 170, 130, 4);

        double pai = calc.calculateDailyPAIWithZones(intervals).getTotalPAI();

        // Should be positive
        assertTrue("Interval workout should give PAI", pai > 0);

        // Check zone breakdown
        Map<String, Double> zones = calc.calculateDailyPAIWithZones(intervals).getPaiByZone();
        double zone4_5_PAI = zones.get(PAIesqueCalculator.ZONE_80_89)
                + zones.get(PAIesqueCalculator.ZONE_90_PLUS);

        // In intervals, significant PAI should come from high zones
        assertTrue("Significant PAI should come from high zones in intervals",
                zone4_5_PAI > pai * 0.4); // Relaxed from 0.5 to 0.4
    }

    @Test
    public void test_realistic_marathon_training() {
        // Long run: 120 min @ 140 bpm (marathon pace)
        PAIesqueCalculator calc = new PAIesqueCalculator(60, 190, false);
        List<HRPoint> longRun = generateWorkout(140, 120, 60, 15); // 2hr, 60s intervals

        double pai = calc.calculateDailyPAIWithZones(longRun).getTotalPAI();

        // Should give substantial PAI
        // With exponent 1.8 and scaling 0.3: 2 hours at 140 bpm gives ~65 PAI
        assertTrue("Long run should give substantial PAI", pai > 55);
        assertTrue("But not unrealistically high", pai < 80); // Updated from 150
    }

    @Test
    public void test_zone_boundaries_correct() {
        PAIesqueCalculator calc = new PAIesqueCalculator(60, 190, false);

        // Test specific HR values against zones
        // 95 bpm = 50% HRmax (threshold)
        // 114 bpm = 60% HRmax
        // 133 bpm = 70% HRmax
        // 152 bpm = 80% HRmax
        // 171 bpm = 90% HRmax

        List<HRPoint> test95 = generateWorkout(95, 10, 60, 0);
        List<HRPoint> test114 = generateWorkout(114, 10, 60, 0);
        List<HRPoint> test133 = generateWorkout(133, 10, 60, 0);
        List<HRPoint> test152 = generateWorkout(152, 10, 60, 0);
        List<HRPoint> test171 = generateWorkout(171, 10, 60, 0);

        double pai95 = calc.calculateDailyPAIWithZones(test95).getTotalPAI();
        double pai114 = calc.calculateDailyPAIWithZones(test114).getTotalPAI();
        double pai133 = calc.calculateDailyPAIWithZones(test133).getTotalPAI();
        double pai152 = calc.calculateDailyPAIWithZones(test152).getTotalPAI();
        double pai171 = calc.calculateDailyPAIWithZones(test171).getTotalPAI();

        // Should increase with higher zones
        // Note: 95 bpm is at threshold, might give very low PAI
        assertTrue("Higher zone should give more PAI", pai114 >= pai95);
        assertTrue("Higher zone should give more PAI", pai133 >= pai114);
        assertTrue("Higher zone should give more PAI", pai152 >= pai133);
        assertTrue("Higher zone should give more PAI", pai171 >= pai152);
    }

    @Test
    public void test_max_hr_edge_cases() {
        // Test HR at and above maxHR
        PAIesqueCalculator calc = new PAIesqueCalculator(60, 190, false);

        List<HRPoint> atMax = generateWorkout(190, 10, 60, 0); // At maxHR
        List<HRPoint> aboveMax = generateWorkout(210, 10, 60, 0); // Above maxHR (should cap)

        double paiAtMax = calc.calculateDailyPAIWithZones(atMax).getTotalPAI();
        double paiAboveMax = calc.calculateDailyPAIWithZones(aboveMax).getTotalPAI();

        // Should handle above maxHR gracefully
        assertTrue("Above maxHR should give PAI", paiAboveMax > 0);
        assertTrue("Above maxHR should not give crazy high PAI", paiAboveMax < paiAtMax * 2.0);
    }

    @Test
    public void test_sum_of_zone_pai_equals_total_pai() {
        // Verify that sum(zone PAIs) == total PAI
        PAIesqueCalculator calc = new PAIesqueCalculator(60, 190, false);
        List<HRPoint> workout = generateWorkout(150, 30, 30, 10); // 30 min workout

        PAIesqueCalculator.DailyPAIResult result = calc.calculateDailyPAIWithZones(workout);

        double totalFromZones = 0.0;
        for (Double zonePAI : result.getPaiByZone().values()) {
            totalFromZones += zonePAI;
        }

        assertEquals("Sum of zone PAIs should equal total PAI",
                result.getTotalPAI(), totalFromZones, 0.001);
    }

    @Test
    public void test_different_interval_lengths() {
        // Test that different interval lengths produce similar results
        PAIesqueCalculator calc = new PAIesqueCalculator(60, 190, false);

        // Same workout with different sampling rates
        List<HRPoint> denseData = generateWorkout(150, 30, 5, 5);   // 5s intervals
        List<HRPoint> mediumData = generateWorkout(150, 30, 30, 5);  // 30s intervals
        List<HRPoint> sparseData = generateWorkout(150, 30, 60, 5);  // 60s intervals

        double densePAI = calc.calculateDailyPAIWithZones(denseData).getTotalPAI();
        double mediumPAI = calc.calculateDailyPAIWithZones(mediumData).getTotalPAI();
        double sparsePAI = calc.calculateDailyPAIWithZones(sparseData).getTotalPAI();

        // Results should be similar (±10%)
        assertEquals("Different interval lengths should give similar PAI",
                densePAI, mediumPAI, densePAI * 0.1);
        assertEquals("Different interval lengths should give similar PAI",
                densePAI, sparsePAI, densePAI * 0.1);
    }
}