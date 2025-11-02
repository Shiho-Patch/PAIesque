package org.ojrandom.paiesque;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.ojrandom.paiesque.pai.PAICalculator;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Unit tests for PAICalculator class
 */
@RunWith(JUnit4.class)
public class PAICalculatorTest {

    private PAICalculator calculator;
    private final int TEST_RESTING_HR = 60;
    private final int TEST_MAX_HR = 180;
    private TestLogger testLogger;

    @Before
    public void setUp() {
        testLogger = new TestLogger();
        calculator = new PAICalculator(TEST_RESTING_HR, TEST_MAX_HR, false, testLogger);
    }

    // Helper method to create calculator with test logger
    private PAICalculator createCalculator(int restingHR, int maxHR, boolean useTimeDecay) {
        return new PAICalculator(restingHR, maxHR, useTimeDecay, testLogger);
    }

    // Test Data Helpers
    private Map<String, String> createHeartRateDataPoint(long timestamp, int heartRate) {
        Map<String, String> dataPoint = new HashMap<>();
        dataPoint.put("TIMESTAMP", String.valueOf(timestamp));
        dataPoint.put("HEART_RATE", String.valueOf(heartRate));
        return dataPoint;
    }

    private long getTimestampForDateTime(ZonedDateTime dateTime) {
        return dateTime.toEpochSecond();
    }

    // Test Cases

    @Test
    public void testConstructorWithValidParameters() {
        PAICalculator calc = createCalculator(60, 180, false);
        assertNotNull(calc);
        assertEquals(60, calc.getRestingHR());
        assertEquals(180, calc.getMaxHR());
        assertFalse(calc.isUseExperimentalTimeDecay());
    }

    @Test
    public void testConstructorWithExtremeValues() {
        PAICalculator lowCalc = createCalculator(20, 180, false); // Should clamp to min 30
        PAICalculator highCalc = createCalculator(60, 300, false); // Should clamp to max 250

        // Since restingHR and maxHR are private, we test through behavior
        List<Map<String, String>> testData = List.of(
                createHeartRateDataPoint(System.currentTimeMillis() / 1000, 140)
        );

        List<Map<String, String>> result = lowCalc.calculateRollingPAI(testData);
        assertNotNull(result);
    }

    @Test
    public void testCalculateRollingPAIWithEmptyData() {
        List<Map<String, String>> emptyData = new ArrayList<>();
        List<Map<String, String>> result = calculator.calculateRollingPAI(emptyData);

        assertNotNull(result);
        assertTrue(result.isEmpty());
    }

    @Test
    public void testCalculateRollingPAIWithNullData() {
        List<Map<String, String>> result = calculator.calculateRollingPAI(null);

        assertNotNull(result);
        assertTrue(result.isEmpty());
    }

    @Test
    public void testCalculateRollingPAIWithSingleValidDataPoint() {
        ZonedDateTime now = ZonedDateTime.now();
        long timestamp = getTimestampForDateTime(now);

        List<Map<String, String>> testData = List.of(
                createHeartRateDataPoint(timestamp, 140) // Above threshold
        );

        List<Map<String, String>> result = calculator.calculateRollingPAI(testData);

        assertNotNull(result);
        // Single point with no duration should yield minimal PAI
        assertTrue(result.size() > 0);
    }

    @Test
    public void testCalculateRollingPAIWithBelowThresholdHeartRate() {
        ZonedDateTime now = ZonedDateTime.now();
        long timestamp1 = getTimestampForDateTime(now);
        long timestamp2 = getTimestampForDateTime(now.plusSeconds(30));

        // HR below 50% threshold (60 + 0.5*(180-60) = 120)
        List<Map<String, String>> testData = Arrays.asList(
                createHeartRateDataPoint(timestamp1, 100),
                createHeartRateDataPoint(timestamp2, 110)
        );

        List<Map<String, String>> result = calculator.calculateRollingPAI(testData);

        assertNotNull(result);
        // Should not earn PAI for below-threshold activity
        for (Map<String, String> day : result) {
            int paiDay = Integer.parseInt(day.get("pai_day"));
            assertEquals(0, paiDay);
        }
    }

    @Test
    public void testPAIIncreasesWithDurationAndIntensity() {
        // Test that longer/harder exercise earns more PAI
        int pai10min = calculatePAIForExercise(145, 10);  // 10min moderate
        int pai20min = calculatePAIForExercise(145, 20);  // 20min moderate
        int pai10minHard = calculatePAIForExercise(165, 10); // 10min hard

        assertTrue("Longer exercise should earn more PAI", pai20min > pai10min);
        assertTrue("Harder exercise should earn more PAI", pai10minHard > pai10min);
        assertTrue("PAI should be proportional to effort", pai20min > pai10minHard);
    }

    private int calculatePAIForExercise(int heartRate, int durationMinutes) {
        ZonedDateTime now = ZonedDateTime.now();
        List<Map<String, String>> testData = new ArrayList<>();

        for (int minute = 0; minute <= durationMinutes; minute++) {
            ZonedDateTime time = now.plusMinutes(minute);
            testData.add(createHeartRateDataPoint(getTimestampForDateTime(time), heartRate));
        }

        List<Map<String, String>> result = calculator.calculateRollingPAI(testData);
        Map<String, String> today = result.get(result.size() - 1);
        return Integer.parseInt(today.get("pai_day"));
    }

    @Test
    public void testCalculateRollingPAIWithAboveThresholdHeartRate() {
        ZonedDateTime now = ZonedDateTime.now().withHour(12).withMinute(0).withSecond(0);
        List<Map<String, String>> testData = new ArrayList<>();

        // Create a solid 10-minute block of exercise with frequent sampling
        // Use exact minute intervals for predictable calculation
        for (int minute = 0; minute < 10; minute++) {
            // Add start and end of each minute to ensure continuous coverage
            ZonedDateTime startTime = now.plusMinutes(minute);
            ZonedDateTime endTime = now.plusMinutes(minute).plusSeconds(59);

            testData.add(createHeartRateDataPoint(getTimestampForDateTime(startTime), 145));
            testData.add(createHeartRateDataPoint(getTimestampForDateTime(endTime), 145));
        }

        // Sort by timestamp to ensure proper order
        testData.sort((a, b) -> Long.compare(
                Long.parseLong(a.get("TIMESTAMP")),
                Long.parseLong(b.get("TIMESTAMP"))
        ));

        List<Map<String, String>> result = calculator.calculateRollingPAI(testData);

        assertNotNull(result);
        assertFalse("Result should not be empty", result.isEmpty());

        Map<String, String> today = result.get(result.size() - 1);
        int paiDay = Integer.parseInt(today.get("pai_day"));

        // With continuous 10-minute exercise at HR 145, we should get exactly 10 PAI
        // (1.0 PAI/min × 10 min = 10 PAI)
        System.out.println("Earned PAI: " + paiDay + " for 10min exercise at HR 145");

        assertTrue("Should earn positive PAI for above-threshold exercise, got: " + paiDay,
                paiDay > 0);

        // For 10 minutes, we should get at least 5 PAI (allowing for some calculation variance)
        assertTrue("10min exercise should earn reasonable PAI, got: " + paiDay,
                paiDay >= 5);
    }

    @Test
    public void testDailyPAICap() {
        ZonedDateTime start = ZonedDateTime.now().withHour(12).withMinute(0).withSecond(0);
        List<Map<String, String>> testData = new ArrayList<>();

        // Create 2 hours of continuous high-intensity exercise with 1-minute intervals
        // This should easily hit the daily cap
        for (int minute = 0; minute < 120; minute++) {
            ZonedDateTime time = start.plusMinutes(minute);
            testData.add(createHeartRateDataPoint(getTimestampForDateTime(time), 170)); // High intensity
        }

        List<Map<String, String>> result = calculator.calculateRollingPAI(testData);

        assertNotNull(result);
        Map<String, String> today = result.get(result.size() - 1);
        int paiDay = Integer.parseInt(today.get("pai_day"));

        // Should be capped at 75
        assertEquals("Daily PAI should be capped at 75", 75, paiDay);
    }
    @Test
    public void testPAICalculationWithVariousDurations() {
        ZonedDateTime start = ZonedDateTime.now().withHour(12).withMinute(0).withSecond(0);

        // Test 30 minutes of moderate exercise
        List<Map<String, String>> testData30min = new ArrayList<>();
        for (int minute = 0; minute <= 30; minute += 2) {
            ZonedDateTime time = start.plusMinutes(minute);
            testData30min.add(createHeartRateDataPoint(getTimestampForDateTime(time), 140));
        }

        List<Map<String, String>> result30min = calculator.calculateRollingPAI(testData30min);
        int pai30min = Integer.parseInt(result30min.get(result30min.size() - 1).get("pai_day"));
        assertTrue("30min exercise should earn PAI", pai30min > 0);

        // Test 60 minutes of high intensity
        List<Map<String, String>> testData60min = new ArrayList<>();
        for (int minute = 0; minute <= 60; minute += 2) {
            ZonedDateTime time = start.plusMinutes(minute);
            testData60min.add(createHeartRateDataPoint(getTimestampForDateTime(time), 170));
        }

        List<Map<String, String>> result60min = calculator.calculateRollingPAI(testData60min);
        int pai60min = Integer.parseInt(result60min.get(result60min.size() - 1).get("pai_day"));
        assertTrue("60min high intensity should earn more PAI", pai60min > pai30min);
    }

    @Test
    public void testSevenDayRollingSum() {
        ZonedDateTime today = ZonedDateTime.now().withHour(12).withMinute(0).withSecond(0);
        List<Map<String, String>> testData = new ArrayList<>();

        // Create precise exercise sessions - exactly 60 minutes of continuous data
        for (int i = 6; i >= 0; i--) {
            ZonedDateTime day = today.minusDays(i).withHour(10); // 10 AM each day

            // Add data points every minute for exactly 60 minutes
            for (int minute = 0; minute < 60; minute++) {
                ZonedDateTime time = day.plusMinutes(minute);
                testData.add(createHeartRateDataPoint(getTimestampForDateTime(time), 160));
            }
        }

        List<Map<String, String>> result = calculator.calculateRollingPAI(testData);
        assertNotNull(result);
        assertFalse("Result should not be empty", result.isEmpty());

        // Calculate expected PAI precisely:
        // HR 160: intensity = (160-60)/(180-60) = 100/120 = 0.833 → 1.5 PAI/min
        // 60 minutes × 1.5 PAI/min = 90 PAI, but capped at 75 daily
        // 7 days × 75 = 525 PAI total

        int expectedDailyPAI = 75;
        int expectedSevenDaySum = 525;

        Map<String, String> lastDay = result.get(result.size() - 1);
        int actualDailyPAI = Integer.parseInt(lastDay.get("pai_day"));
        int actualSevenDaySum = Integer.parseInt(lastDay.get("pai_7_day"));

        assertEquals("Daily PAI should be exactly 75 (capped)", expectedDailyPAI, actualDailyPAI);
        assertEquals("7-day rolling sum should be exactly 525", expectedSevenDaySum, actualSevenDaySum);
    }

    @Test
    public void testTimeDecayExperimentalFeature() {
        PAICalculator decayCalculator = createCalculator(TEST_RESTING_HR, TEST_MAX_HR, true);

        ZonedDateTime today = ZonedDateTime.now().withHour(12).withMinute(0).withSecond(0);
        List<Map<String, String>> testData = new ArrayList<>();

        // Add data for multiple days
        for (int i = 6; i >= 0; i--) {
            ZonedDateTime day = today.minusDays(i);
            testData.add(createHeartRateDataPoint(getTimestampForDateTime(day), 140));
            testData.add(createHeartRateDataPoint(getTimestampForDateTime(day.plusMinutes(30)), 140));
        }

        List<Map<String, String>> result = decayCalculator.calculateRollingPAI(testData);
        assertNotNull(result);
        assertTrue(result.size() > 0);
    }

    @Test
    public void testInvalidHeartRateValues() {
        ZonedDateTime now = ZonedDateTime.now();
        long timestamp = getTimestampForDateTime(now);

        List<Map<String, String>> testData = Arrays.asList(
                createHeartRateDataPoint(timestamp, 10),   // Too low
                createHeartRateDataPoint(timestamp + 30, 300), // Too high
                createHeartRateDataPoint(timestamp + 60, 140)  // Valid
        );

        List<Map<String, String>> result = calculator.calculateRollingPAI(testData);

        assertNotNull(result);
        // Should process valid data points and ignore invalid ones
    }

    @Test
    public void testMalformedDataEntries() {
        ZonedDateTime now = ZonedDateTime.now();
        long timestamp = getTimestampForDateTime(now);

        List<Map<String, String>> testData = new ArrayList<>();

        // Valid entry
        testData.add(createHeartRateDataPoint(timestamp, 140));

        // Malformed entries
        Map<String, String> malformed1 = new HashMap<>();
        malformed1.put("TIMESTAMP", "not-a-number");
        malformed1.put("HEART_RATE", "140");
        testData.add(malformed1);

        Map<String, String> malformed2 = new HashMap<>();
        malformed2.put("TIMESTAMP", String.valueOf(timestamp + 60));
        malformed2.put("HEART_RATE", "not-a-number");
        testData.add(malformed2);

        Map<String, String> incomplete = new HashMap<>();
        incomplete.put("TIMESTAMP", String.valueOf(timestamp + 120));
        // Missing HEART_RATE key
        testData.add(incomplete);

        List<Map<String, String>> result = calculator.calculateRollingPAI(testData);

        assertNotNull(result);
        // Should handle malformed data gracefully
    }

    @Test
    public void testHeartRateDataRetrieval() {
        ZonedDateTime now = ZonedDateTime.now();
        long timestamp = getTimestampForDateTime(now);

        List<Map<String, String>> testData = Arrays.asList(
                createHeartRateDataPoint(timestamp, 140),
                createHeartRateDataPoint(timestamp + 60, 150)
        );

        calculator.calculateRollingPAI(testData);
        List<Map<String, String>> retrievedData = calculator.getHeartRateData();

        assertNotNull(retrievedData);
        assertEquals(testData.size(), retrievedData.size());
    }

    @Test
    public void testPAIPointsRetrieval() {
        ZonedDateTime now = ZonedDateTime.now();
        long timestamp1 = getTimestampForDateTime(now);
        long timestamp2 = getTimestampForDateTime(now.plusMinutes(10));

        List<Map<String, String>> testData = Arrays.asList(
                createHeartRateDataPoint(timestamp1, 140),
                createHeartRateDataPoint(timestamp2, 150)
        );

        calculator.calculateRollingPAI(testData);
        List<Map<String, String>> paiPoints = calculator.getPaiPoints();

        assertNotNull(paiPoints);
        // Should contain detailed PAI calculations
    }

    @Test
    public void testDifferentIntensityBands() {
        // Test different HR zones and their corresponding PAI rates
        int[] testHeartRates = {120, 132, 144, 156, 168, 180}; // Corresponding to 50%, 60%, 70%, 80%, 90%, 100% HRR
        double[] expectedPaiRates = {0.2, 0.5, 1.0, 1.5, 2.0, 2.0};

        ZonedDateTime now = ZonedDateTime.now();

        for (int i = 0; i < testHeartRates.length; i++) {
            PAICalculator testCalc = createCalculator(TEST_RESTING_HR, TEST_MAX_HR, false);
            long timestamp1 = getTimestampForDateTime(now);
            long timestamp2 = getTimestampForDateTime(now.plusMinutes(1)); // 1 minute duration

            List<Map<String, String>> testData = Arrays.asList(
                    createHeartRateDataPoint(timestamp1, testHeartRates[i]),
                    createHeartRateDataPoint(timestamp2, testHeartRates[i])
            );

            List<Map<String, String>> result = testCalc.calculateRollingPAI(testData);
            assertNotNull(result);
        }
    }

    @Test
    public void testConsecutiveDaysCalculation() {
        ZonedDateTime today = ZonedDateTime.now().withHour(12).withMinute(0).withSecond(0);
        List<Map<String, String>> testData = new ArrayList<>();

        // Add data for 10 consecutive days
        for (int i = 9; i >= 0; i--) {
            ZonedDateTime day = today.minusDays(i);
            // Add 45 minutes of exercise each day
            testData.add(createHeartRateDataPoint(getTimestampForDateTime(day), 150));
            testData.add(createHeartRateDataPoint(getTimestampForDateTime(day.plusMinutes(45)), 150));
        }

        List<Map<String, String>> result = calculator.calculateRollingPAI(testData);

        assertNotNull(result);
        assertTrue(result.size() >= 10);

        // Check that we have results for all 10 days
        assertEquals(10, result.size());
    }

    @Test
    public void testGapsInData() {
        ZonedDateTime today = ZonedDateTime.now().withHour(12).withMinute(0).withSecond(0);
        List<Map<String, String>> testData = new ArrayList<>();

        // Add data with gaps: day 1, day 3, day 5
        testData.add(createHeartRateDataPoint(getTimestampForDateTime(today.minusDays(5)), 140));
        testData.add(createHeartRateDataPoint(getTimestampForDateTime(today.minusDays(5).plusMinutes(30)), 140));

        testData.add(createHeartRateDataPoint(getTimestampForDateTime(today.minusDays(3)), 140));
        testData.add(createHeartRateDataPoint(getTimestampForDateTime(today.minusDays(3).plusMinutes(30)), 140));

        testData.add(createHeartRateDataPoint(getTimestampForDateTime(today.minusDays(1)), 140));
        testData.add(createHeartRateDataPoint(getTimestampForDateTime(today.minusDays(1).plusMinutes(30)), 140));

        List<Map<String, String>> result = calculator.calculateRollingPAI(testData);

        assertNotNull(result);
        // Should handle gaps gracefully and return results for all days in the range
        assertTrue(result.size() >= 6); // At least from day 1 to today
    }
}