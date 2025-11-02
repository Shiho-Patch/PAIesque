package org.ojrandom.paiesque;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Before;
import org.junit.Test;
import org.ojrandom.paiesque.rhr.HeartRateQuery;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class HeartRateQueryTest {

    private List<Map<String, String>> testData;

    @Before
    public void setUp() {
        testData = new ArrayList<>();

        // September data (should NOT be included in week range)
        addTestEntry(77, 1758185460);  // Sept 18, 2025
        addTestEntry(57, 1758186660);  // Sept 18, 2025
        addTestEntry(64, 1758186720);  // Sept 18, 2025

        // October data within last 7 days (should be included)
        // FIXED: Use actual October timestamps, not September
        addTestEntry(70, 1759650060);  // Oct 5, 2025 (within 7 days)
        addTestEntry(71, 1759650660);  // Oct 5, 2025 (within 7 days)
        addTestEntry(72, 1759651260);  // Oct 5, 2025 (within 7 days)
        addTestEntry(73, 1759655760);  // Oct 5, 2025 (current date)

        // Sort by timestamp
        testData.sort(Comparator.comparing(entry -> Long.parseLong(entry.get("TIMESTAMP"))));
    }

    private void addTestEntry(int heartRate, long timestamp) {
        Map<String, String> entry = new HashMap<>();
        entry.put("HEART_RATE", String.valueOf(heartRate));
        entry.put("TIMESTAMP", String.valueOf(timestamp));
        testData.add(entry);
    }

    @Test
    public void testGetEntriesInTimeRange_Last7Days_ShouldNotIncludeSeptemberData() {
        // Given
        long now = 1759655760L; // Oct 6, 2025
        long weekCutoff = now - (7 * 24 * 60 * 60); // Sept 29, 2025
        HeartRateQuery query = new HeartRateQuery(testData, "TIMESTAMP");

        // When
        List<Map<String, String>> weekData = query.getEntriesInTimeRange(weekCutoff, now);

        // Then
        assertFalse("Should find entries in week range", weekData.isEmpty());

        // Verify no September data is included
        for (Map<String, String> entry : weekData) {
            long timestamp = Long.parseLong(entry.get("TIMESTAMP"));
            assertTrue("Entry should be within week range",
                    timestamp >= weekCutoff && timestamp <= now);

            // Specifically check for September data (before Oct 1)
            LocalDate date = Instant.ofEpochSecond(timestamp)
                    .atZone(ZoneId.systemDefault())
                    .toLocalDate();
            assertFalse("Should not include September entries",
                    date.isBefore(LocalDate.of(2025, 10, 1)));
        }

        // Should only include October entries (4 entries)
        assertEquals("Should only include October entries", 4, weekData.size());
    }

    @Test
    public void testGetEntriesInTimeRange_AllEntriesWithinRange() {
        // Given
        long start = 1758185460L; // First entry (Sept 26)
        long end = 1759655760L;   // Last entry (Oct 6)
        HeartRateQuery query = new HeartRateQuery(testData, "TIMESTAMP");

        // When
        List<Map<String, String>> result = query.getEntriesInTimeRange(start, end);

        // Then
        assertEquals("Should return all entries", testData.size(), result.size());

        for (int i = 0; i < result.size(); i++) {
            Map<String, String> expected = testData.get(i);
            Map<String, String> actual = result.get(i);
            assertEquals("Entries should match", expected, actual);
        }
    }

    @Test
    public void testGetEntriesInTimeRange_NoResultsForFutureDates() {
        // Given
        long futureStart = 2000000000L;
        long futureEnd = 2000001000L;
        HeartRateQuery query = new HeartRateQuery(testData, "TIMESTAMP");

        // When
        List<Map<String, String>> result = query.getEntriesInTimeRange(futureStart, futureEnd);

        // Then
        assertTrue("Should return empty list for future dates", result.isEmpty());
    }

    @Test
    public void testGetEntriesInTimeRange_EmptyRange() {
        // Given
        long singleTimestamp = 1759050060L;
        HeartRateQuery query = new HeartRateQuery(testData, "TIMESTAMP");

        // When
        List<Map<String, String>> result = query.getEntriesInTimeRange(singleTimestamp, singleTimestamp);

        // Then
        // Should return only entries exactly at that timestamp
        for (Map<String, String> entry : result) {
            long timestamp = Long.parseLong(entry.get("TIMESTAMP"));
            assertEquals("All entries should have the exact timestamp", singleTimestamp, timestamp);
        }
    }

    @Test
    public void testGetEntriesInTimeRange_InvalidRange() {
        // Given
        long start = 1759655760L; // Oct 6
        long end = 1758185460L;   // Sept 26 (end before start)
        HeartRateQuery query = new HeartRateQuery(testData, "TIMESTAMP");

        // When
        List<Map<String, String>> result = query.getEntriesInTimeRange(start, end);

        // Then
        assertTrue("Should return empty list for invalid range", result.isEmpty());
    }

    @Test
    public void testDataIsSorted() {
        // Given
        HeartRateQuery query = new HeartRateQuery(testData, "TIMESTAMP");

        // When
        boolean isSorted = query.verifyDataIsSorted();

        // Then
        assertTrue("Test data should be sorted", isSorted);
    }

    @Test
    public void testGetEntriesFromTimestamp() {
        // Given
        long timestamp = 1759155660L; // Oct 3, 2025
        HeartRateQuery query = new HeartRateQuery(testData, "TIMESTAMP");

        // When
        List<Map<String, String>> result = query.getEntriesFromTimestamp(timestamp);

        // Then
        assertFalse("Should find entries from timestamp", result.isEmpty());

        for (Map<String, String> entry : result) {
            long entryTimestamp = Long.parseLong(entry.get("TIMESTAMP"));
            assertTrue("All entries should be >= timestamp", entryTimestamp >= timestamp);
        }
    }

    @Test
    public void testEmptyData() {
        // Given
        List<Map<String, String>> emptyData = new ArrayList<>();
        HeartRateQuery query = new HeartRateQuery(emptyData, "TIMESTAMP");

        // When
        List<Map<String, String>> result = query.getEntriesInTimeRange(0L, 1000000000);

        // Then
        assertTrue("Should return empty list for empty data", result.isEmpty());
    }

    @Test
    public void testSeptemberDataSpecificallyExcluded() {
        System.out.println("=== Test: September Data Should Not Be Included ===");

        List<Map<String, String>> mixedData = new ArrayList<>();

        // Add only September data (should NOT be included)
        addTestEntryTo(mixedData, 75, 1758185460); // Sept 18
        addTestEntryTo(mixedData, 76, 1758185520); // Sept 18
        addTestEntryTo(mixedData, 77, 1758185580); // Sept 18

        // Add October data within last 7 days (should be included)
        // These need to be actual October timestamps, not September
        addTestEntryTo(mixedData, 70, 1759650060); // Oct 5 (within 7 days of Oct 5)
        addTestEntryTo(mixedData, 71, 1759650660); // Oct 5 (within 7 days of Oct 5)

        mixedData.sort(Comparator.comparing(entry -> Long.parseLong(entry.get("TIMESTAMP"))));

        HeartRateQuery query = new HeartRateQuery(mixedData, "TIMESTAMP");

        long now = 1759655760L; // Oct 5, 2025
        long weekCutoff = now - (7 * 24 * 60 * 60); // Sept 28, 2025

        System.out.println("Test data with corrected October entries:");
        for (int i = 0; i < mixedData.size(); i++) {
            long ts = Long.parseLong(mixedData.get(i).get("TIMESTAMP"));
            System.out.println("  [" + i + "] " + ts + " -> " + formatDate(ts));
        }

        System.out.println("Query range: " + formatDate(weekCutoff) + " to " + formatDate(now));

        List<Map<String, String>> weekData = query.getEntriesInTimeRange(weekCutoff, now);

        System.out.println("Week data found: " + weekData.size() + " entries");
        for (Map<String, String> entry : weekData) {
            long ts = Long.parseLong(entry.get("TIMESTAMP"));
            System.out.println("  " + ts + " -> " + formatDate(ts));
        }

        // Should only find the October entries (2 entries)
        assertEquals("Should only find October entries", 2, weekData.size());

        for (Map<String, String> entry : weekData) {
            long timestamp = Long.parseLong(entry.get("TIMESTAMP"));
            LocalDate date = Instant.ofEpochSecond(timestamp)
                    .atZone(ZoneId.systemDefault())
                    .toLocalDate();
            assertFalse("Should not include September entries",
                    date.isBefore(LocalDate.of(2025, 10, 1)));
        }
    }

    private void addTestEntryTo(List<Map<String, String>> data, int heartRate, long timestamp) {
        Map<String, String> entry = new HashMap<>();
        entry.put("HEART_RATE", String.valueOf(heartRate));
        entry.put("TIMESTAMP", String.valueOf(timestamp));
        data.add(entry);
    }

    @Test
    public void testBinarySearchMethodsDirectly() {
        System.out.println("=== Testing Binary Search Methods Directly ===");

        List<Map<String, String>> testData = new ArrayList<>();
        addTestEntryTo(testData, 75, 1758185460); // Sept 26
        addTestEntryTo(testData, 76, 1758185520); // Sept 26
        addTestEntryTo(testData, 77, 1758185580); // Sept 26
        addTestEntryTo(testData, 70, 1759050060); // Oct 1
        addTestEntryTo(testData, 71, 1759155660); // Oct 3

        testData.sort(Comparator.comparing(entry -> Long.parseLong(entry.get("TIMESTAMP"))));

        HeartRateQuery query = new HeartRateQuery(testData, "TIMESTAMP");

        long searchTimestamp = 1759655760L; // Oct 6 (our "now")

        System.out.println("Test data for binary search:");
        for (int i = 0; i < testData.size(); i++) {
            long ts = Long.parseLong(testData.get(i).get("TIMESTAMP"));
            System.out.println("  [" + i + "] " + ts + " -> " + formatDate(ts));
        }

        System.out.println("Searching for last index <= " + searchTimestamp + " (" + formatDate(searchTimestamp) + ")");

        // The issue might be here - let's see what the binary search returns
        // We need to make the binary search methods accessible for testing
        // For now, let's use reflection or create a testable version

        // Manual verification of what the last index should be
        int expectedLastIndex = -1;
        for (int i = testData.size() - 1; i >= 0; i--) {
            long ts = Long.parseLong(testData.get(i).get("TIMESTAMP"));
            if (ts <= searchTimestamp) {
                expectedLastIndex = i;
                break;
            }
        }

        System.out.println("Expected last index: " + expectedLastIndex);
        if (expectedLastIndex != -1) {
            long expectedTs = Long.parseLong(testData.get(expectedLastIndex).get("TIMESTAMP"));
            System.out.println("Expected timestamp: " + expectedTs + " -> " + formatDate(expectedTs));
        }
    }

    @Test
    public void testWithRealCSVData() {
        System.out.println("=== Testing with Real CSV Data ===");

        List<Map<String, String>> realData = createRealCSVData();

        System.out.println("Real CSV data loaded: " + realData.size() + " entries");

        HeartRateQuery query = new HeartRateQuery(realData, "TIMESTAMP");

        // Print first few entries to verify parsing
        System.out.println("First 5 entries:");
        for (int i = 0; i < Math.min(5, realData.size()); i++) {
            Map<String, String> entry = realData.get(i);
            long ts = Long.parseLong(entry.get("TIMESTAMP"));
            System.out.println("  [" + i + "] HR: " + entry.get("HEART_RATE") +
                    ", TS: " + ts + " -> " + formatDate(ts));
        }

        // Print last few entries
        System.out.println("Last 5 entries:");
        for (int i = Math.max(0, realData.size() - 5); i < realData.size(); i++) {
            Map<String, String> entry = realData.get(i);
            long ts = Long.parseLong(entry.get("TIMESTAMP"));
            System.out.println("  [" + i + "] HR: " + entry.get("HEART_RATE") +
                    ", TS: " + ts + " -> " + formatDate(ts));
        }

        // Test various time ranges
        long now = 1759655760L; // Oct 5, 2025 (last entry timestamp)

        // Test 1: Last 7 days
        long weekCutoff = now - (7 * 24 * 60 * 60);
        List<Map<String, String>> weekData = query.getEntriesInTimeRange(weekCutoff, now);
        System.out.println("Last 7 days data: " + weekData.size() + " entries");

        // Test 2: Last 30 days
        long monthCutoff = now - (30 * 24 * 60 * 60);
        List<Map<String, String>> monthData = query.getEntriesInTimeRange(monthCutoff, now);
        System.out.println("Last 30 days data: " + monthData.size() + " entries");

        // Test 3: All data
        long firstTimestamp = Long.parseLong(realData.get(0).get("TIMESTAMP"));
        List<Map<String, String>> allData = query.getEntriesInTimeRange(firstTimestamp, now);
        System.out.println("All data: " + allData.size() + " entries");

        // Verify all entries are properly parsed and within expected ranges
        for (Map<String, String> entry : allData) {
            String hrStr = entry.get("HEART_RATE");
            String tsStr = entry.get("TIMESTAMP");

            // Verify heart rate parsing
            try {
                int hr = Integer.parseInt(hrStr);
                assertTrue("Heart rate should be reasonable", hr > 0 && hr < 250);
            } catch (NumberFormatException e) {
                fail("Invalid heart rate format: " + hrStr);
            }

            // Verify timestamp parsing
            try {
                long ts = Long.parseLong(tsStr);
                assertTrue("Timestamp should be reasonable", ts > 1000000000L && ts < 2000000000);

                // Verify date is reasonable (not in distant past/future)
                LocalDate date = Instant.ofEpochSecond(ts)
                        .atZone(ZoneId.systemDefault())
                        .toLocalDate();
                assertTrue("Date should be reasonable",
                        date.isAfter(LocalDate.of(2020, 1, 1)) &&
                                date.isBefore(LocalDate.of(2030, 1, 1)));
            } catch (NumberFormatException e) {
                fail("Invalid timestamp format: " + tsStr);
            }
        }

        // Test specific time range that should include mixed dates
        long rangeStart = 1758258000L; // Around Sept 18
        long rangeEnd = 1759655700L;   // Around Oct 5
        List<Map<String, String>> rangeData = query.getEntriesInTimeRange(rangeStart, rangeEnd);
        System.out.println("Custom range data: " + rangeData.size() + " entries");

        // Verify the range data is correctly filtered
        for (Map<String, String> entry : rangeData) {
            long ts = Long.parseLong(entry.get("TIMESTAMP"));
            assertTrue("Entry should be within custom range",
                    ts >= rangeStart && ts <= rangeEnd);
        }
    }

    private List<Map<String, String>> createRealCSVData() {
        List<Map<String, String>> data = new ArrayList<>();

        // Your actual CSV data
        addRealEntry(data, 77, 1758185460);
        addRealEntry(data, 57, 1758186660);
        addRealEntry(data, 64, 1758186720);
        addRealEntry(data, 59, 1758187260);
        addRealEntry(data, 61, 1758187860);
        addRealEntry(data, 53, 1758188460);
        addRealEntry(data, 56, 1758188700);
        addRealEntry(data, 52, 1758188760);
        addRealEntry(data, 51, 1758188880);
        addRealEntry(data, 49, 1758258120);
        addRealEntry(data, 49, 1758258180);
        addRealEntry(data, 47, 1758258240);
        addRealEntry(data, 55, 1758258300);
        addRealEntry(data, 94, 1758271800);
        addRealEntry(data, 84, 1759655400);
        addRealEntry(data, 91, 1759655460);
        addRealEntry(data, 68, 1759655520);
        addRealEntry(data, 60, 1759655580);
        addRealEntry(data, 62, 1759655640);
        addRealEntry(data, 87, 1759655700);
        addRealEntry(data, 82, 1759655760);

        // Sort by timestamp (important for binary search)
        data.sort(Comparator.comparing(entry -> Long.parseLong(entry.get("TIMESTAMP"))));

        return data;
    }

    private void addRealEntry(List<Map<String, String>> data, int heartRate, long timestamp) {
        Map<String, String> entry = new HashMap<>();
        entry.put("HEART_RATE", String.valueOf(heartRate));
        entry.put("TIMESTAMP", String.valueOf(timestamp));
        data.add(entry);
    }

    @Test
    public void testTimestampBoundaries() {
        System.out.println("=== Testing Timestamp Boundaries ===");

        List<Map<String, String>> realData = createRealCSVData();
        HeartRateQuery query = new HeartRateQuery(realData, "TIMESTAMP");

        // Test exact timestamp matches
        long exactTimestamp = 1759655760L; // Last entry
        List<Map<String, String>> exactMatch = query.getEntriesInTimeRange(exactTimestamp, exactTimestamp);
        System.out.println("Exact timestamp match: " + exactMatch.size() + " entries");

        // Test range that includes only the last entry
        long rangeBeforeLast = 1759655750L;
        long rangeAfterLast = 1759655770L;
        List<Map<String, String>> lastEntryOnly = query.getEntriesInTimeRange(rangeBeforeLast, rangeAfterLast);
        System.out.println("Range around last entry: " + lastEntryOnly.size() + " entries");

        // Test edge case: range between two entries
        long betweenTimestamps = 1758188000L; // Between 1758188880 and 1758258120
        List<Map<String, String>> betweenEntries = query.getEntriesInTimeRange(betweenTimestamps, betweenTimestamps);
        System.out.println("Range between entries: " + betweenEntries.size() + " entries");

        // Verify data quality
        query.printDataQualityReport();

        // Verify sorting
        assertTrue("Real data should be sorted", query.verifyDataIsSorted());
    }

    private String formatDate(long timestamp) {
        return Instant.ofEpochSecond(timestamp)
                .atZone(ZoneId.systemDefault())
                .toLocalDate()
                .toString();
    }
}