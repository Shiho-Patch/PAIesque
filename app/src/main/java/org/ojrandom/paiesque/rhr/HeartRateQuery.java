package org.ojrandom.paiesque.rhr;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Map;

public class HeartRateQuery {
    private static final String TAG = "HeartRateQuery";
    private static final boolean DEBUG = false; // Set to true for debug output

    private final List<Map<String, String>> sortedData;
    private final String timestampKey;

    public HeartRateQuery(List<Map<String, String>> heartRateData, String timestampKey) {
        if (DEBUG) System.out.println(TAG + ": Step 1: Initializing HeartRateQuery with SECONDS only");
        this.timestampKey = timestampKey;

        if (DEBUG) System.out.println(TAG + ": Step 2: Validating and sorting data");
        validateTimestampKey();

        // Create a copy and sort the data
        List<Map<String, String>> dataToSort = heartRateData != null ?
                new ArrayList<>(heartRateData) : new ArrayList<>();
        this.sortedData = sortDataByTimestampOptimized(dataToSort);

        if (DEBUG) System.out.println(TAG + ": Step 3: HeartRateQuery initialization completed");
    }

    public List<Map<String, String>> getEntriesInTimeRange(long startTimestampSeconds, long endTimestampSeconds) {
        if (DEBUG) System.out.println(TAG + ": Step 4: Starting query for timestamp between " + startTimestampSeconds + " and " + endTimestampSeconds + " (SECONDS)");

        if (sortedData.isEmpty()) {
            if (DEBUG) System.out.println(TAG + ": Step 6: No data available, returning empty list");
            return Collections.emptyList();
        }

        if (DEBUG) System.out.println(TAG + ": Step 7: Performing binary search on " + sortedData.size() + " entries");
        int startIndex = binarySearchFirstIndex(startTimestampSeconds);
        int endIndex = binarySearchLastIndex(endTimestampSeconds);

        if (startIndex == -1 || endIndex == -1 || startIndex > endIndex) {
            if (DEBUG) System.out.println(TAG + ": Step 8: No entries found in range [" + startTimestampSeconds + "-" + endTimestampSeconds + "] (SECONDS)");
            return Collections.emptyList();
        }

        int resultSize = endIndex - startIndex + 1;
        if (DEBUG) System.out.println(TAG + ": Step 9: Found " + resultSize + " entries from index " + startIndex + " to " + endIndex);
        return new ArrayList<>(sortedData.subList(startIndex, endIndex + 1));
    }

    public List<Map<String, String>> getEntriesFromTimestamp(long timestampSeconds) {
        if (DEBUG) System.out.println(TAG + ": Step 4: Starting query for timestamp >= " + timestampSeconds + " (SECONDS)");

        if (sortedData.isEmpty()) {
            if (DEBUG) System.out.println(TAG + ": Step 6: No data available, returning empty list");
            return Collections.emptyList();
        }

        if (DEBUG) System.out.println(TAG + ": Step 7: Performing binary search on " + sortedData.size() + " entries");
        int startIndex = binarySearchFirstIndex(timestampSeconds);

        if (startIndex == -1) {
            if (DEBUG) System.out.println(TAG + ": Step 8: No entries found for timestamp >= " + timestampSeconds + " (SECONDS)");
            return Collections.emptyList();
        }

        int resultSize = sortedData.size() - startIndex;
        if (DEBUG) System.out.println(TAG + ": Step 9: Found " + resultSize + " entries starting from index " + startIndex);
        return new ArrayList<>(sortedData.subList(startIndex, sortedData.size()));
    }

    private int binarySearchLastIndex(long timestampSeconds) {
        if (DEBUG) System.out.println(TAG + ": Step 11: Starting binary search for last index <= " + timestampSeconds);
        int low = 0;
        int high = sortedData.size() - 1;
        int result = -1;
        int iterations = 0;

        while (low <= high) {
            iterations++;
            int mid = (low + high) >>> 1;
            Long midTimestamp = getTimestampSafe(sortedData.get(mid));

            if (midTimestamp == null) {
                if (DEBUG) System.out.println(TAG + ": Step 12: Invalid timestamp at index " + mid + ", searching around it");
                int rightResult = binarySearchLastIndexInRange(timestampSeconds, mid + 1, high);
                if (rightResult != -1) {
                    if (DEBUG) System.out.println(TAG + ": Step 13: Found valid entry in right partition at index " + rightResult);
                    return rightResult;
                }
                if (DEBUG) System.out.println(TAG + ": Step 14: No valid entry in right partition, searching left");
                return binarySearchLastIndexInRange(timestampSeconds, low, mid - 1);
            }

            if (DEBUG) System.out.println(TAG + ": Binary search iteration " + iterations + ": low=" + low + ", high=" + high +
                    ", mid=" + mid + ", midTimestamp=" + midTimestamp);

            if (midTimestamp <= timestampSeconds) {
                if (DEBUG) System.out.println(TAG + ": Step 15: Candidate found at index " + mid + " (timestamp: " + midTimestamp + ")");
                result = mid;
                low = mid + 1;
            } else {
                if (DEBUG) System.out.println(TAG + ": Step 16: Too high at index " + mid + " (timestamp: " + midTimestamp + ")");
                high = mid - 1;
            }
        }

        if (DEBUG) System.out.println(TAG + ": Step 17: Binary search completed in " + iterations + " iterations, result: " + result);
        return result;
    }

    private int binarySearchLastIndexInRange(long timestampSeconds, int low, int high) {
        if (DEBUG) System.out.println(TAG + ": Step 18: Starting partition search for last index from " + low + " to " + high);
        int result = -1;
        int iterations = 0;

        while (low <= high) {
            iterations++;
            int mid = (low + high) >>> 1;
            Long midTimestamp = getTimestampSafe(sortedData.get(mid));

            if (midTimestamp == null) {
                if (DEBUG) System.out.println(TAG + ": Step 19: Skipping invalid entry at index " + mid);
                high = mid - 1;
                continue;
            }

            if (DEBUG) System.out.println(TAG + ": Partition search iteration " + iterations + ": low=" + low + ", high=" + high +
                    ", mid=" + mid + ", midTimestamp=" + midTimestamp);

            if (midTimestamp <= timestampSeconds) {
                if (DEBUG) System.out.println(TAG + ": Step 20: Valid candidate found at index " + mid + " in partition");
                result = mid;
                low = mid + 1;
            } else {
                if (DEBUG) System.out.println(TAG + ": Step 21: Too high at index " + mid + " in partition");
                high = mid - 1;
            }
        }

        if (DEBUG) System.out.println(TAG + ": Step 22: Partition search completed, result: " + result);
        return result;
    }

    private int binarySearchFirstIndex(long timestampSeconds) {
        if (DEBUG) System.out.println(TAG + ": Step 11: Starting binary search for timestamp " + timestampSeconds);
        int low = 0;
        int high = sortedData.size() - 1;
        int result = -1;
        int iterations = 0;

        while (low <= high) {
            iterations++;
            int mid = (low + high) >>> 1;
            Long midTimestamp = getTimestampSafe(sortedData.get(mid));

            if (midTimestamp == null) {
                if (DEBUG) System.out.println(TAG + ": Step 12: Invalid timestamp at index " + mid + ", searching around it");
                int leftResult = binarySearchFirstIndexInRange(timestampSeconds, low, mid - 1);
                if (leftResult != -1) {
                    if (DEBUG) System.out.println(TAG + ": Step 13: Found valid entry in left partition at index " + leftResult);
                    return leftResult;
                }
                if (DEBUG) System.out.println(TAG + ": Step 14: No valid entry in left partition, searching right");
                return binarySearchFirstIndexInRange(timestampSeconds, mid + 1, high);
            }

            if (DEBUG) System.out.println(TAG + ": Binary search iteration " + iterations + ": low=" + low + ", high=" + high +
                    ", mid=" + mid + ", midTimestamp=" + midTimestamp);

            if (midTimestamp >= timestampSeconds) {
                if (DEBUG) System.out.println(TAG + ": Step 15: Candidate found at index " + mid + " (timestamp: " + midTimestamp + ")");
                result = mid;
                high = mid - 1;
            } else {
                if (DEBUG) System.out.println(TAG + ": Step 16: Too low at index " + mid + " (timestamp: " + midTimestamp + ")");
                low = mid + 1;
            }
        }

        if (DEBUG) System.out.println(TAG + ": Step 17: Binary search completed in " + iterations + " iterations, result: " + result);
        return result;
    }

    private int binarySearchFirstIndexInRange(long timestampSeconds, int low, int high) {
        if (DEBUG) System.out.println(TAG + ": Step 18: Starting partition search from " + low + " to " + high);
        int result = -1;
        int iterations = 0;

        while (low <= high) {
            iterations++;
            int mid = (low + high) >>> 1;
            Long midTimestamp = getTimestampSafe(sortedData.get(mid));

            if (midTimestamp == null) {
                if (DEBUG) System.out.println(TAG + ": Step 19: Skipping invalid entry at index " + mid);
                low = mid + 1;
                continue;
            }

            if (DEBUG) System.out.println(TAG + ": Partition search iteration " + iterations + ": low=" + low + ", high=" + high +
                    ", mid=" + mid + ", midTimestamp=" + midTimestamp);

            if (midTimestamp >= timestampSeconds) {
                if (DEBUG) System.out.println(TAG + ": Step 20: Valid candidate found at index " + mid + " in partition");
                result = mid;
                high = mid - 1;
            } else {
                if (DEBUG) System.out.println(TAG + ": Step 21: Too low at index " + mid + " in partition");
                low = mid + 1;
            }
        }

        if (DEBUG) System.out.println(TAG + ": Step 22: Partition search completed, result: " + result);
        return result;
    }

    private Long getTimestampSafe(Map<String, String> entry) {
        if (entry == null) {
            if (DEBUG) System.out.println(TAG + ": Step 23: Entry is null");
            return null;
        }

        String timestampStr = entry.get(timestampKey);
        if (timestampStr == null) {
            if (DEBUG) System.out.println(TAG + ": Step 24: Timestamp key '" + timestampKey + "' not found in entry");
            return null;
        }

        try {
            long timestamp = Long.parseLong(timestampStr.trim());
            if (DEBUG) System.out.println(TAG + ": Step 25: Successfully parsed timestamp: " + timestamp);
            return timestamp;
        } catch (NumberFormatException e) {
            if (DEBUG) System.out.println(TAG + ": Step 26: Invalid timestamp format: '" + timestampStr + "'");
            return null;
        }
    }

    public void printDataQualityReport() {
        if (DEBUG) System.out.println(TAG + ": Step 42: Generating data quality report");

        if (sortedData.isEmpty()) {
            System.out.println(TAG + ": Data quality report - No data available");
            return;
        }

        int totalEntries = sortedData.size();
        int validTimestamps = 0;
        int missingKey = 0;
        int invalidFormat = 0;

        if (DEBUG) System.out.println(TAG + ": Step 44: Analyzing " + totalEntries + " entries");
        for (int i = 0; i < sortedData.size(); i++) {
            Map<String, String> entry = sortedData.get(i);
            String timestampStr = entry.get(timestampKey);
            if (timestampStr == null) {
                missingKey++;
            } else {
                try {
                    Long.parseLong(timestampStr.trim());
                    validTimestamps++;
                } catch (NumberFormatException e) {
                    invalidFormat++;
                }
            }

            if (totalEntries > 1000 && (i + 1) % 1000 == 0) {
                if (DEBUG) System.out.println(TAG + ": Step 45: Processed " + (i + 1) + "/" + totalEntries + " entries for quality report");
            }
        }

        int validPercent = (validTimestamps * 100) / totalEntries;
        int missingPercent = (missingKey * 100) / totalEntries;
        int invalidPercent = (invalidFormat * 100) / totalEntries;

        System.out.println(TAG + ": Data Quality Report:");
        System.out.println(TAG + ": Total entries: " + totalEntries);
        System.out.println(TAG + ": Valid timestamps: " + validTimestamps + " (" + validPercent + "%)");
        System.out.println(TAG + ": Missing key: " + missingKey + " (" + missingPercent + "%)");
        System.out.println(TAG + ": Invalid format: " + invalidFormat + " (" + invalidPercent + "%)");
        System.out.println(TAG + ": All timestamps are in SECONDS");

        if (validPercent < 50) {
            System.out.println(TAG + ": WARNING: Less than 50% of timestamps are valid");
        }
    }

    private void validateTimestampKey() {
        if (DEBUG) System.out.println(TAG + ": Step 27: Validating timestamp key configuration");

        if (timestampKey == null || timestampKey.trim().isEmpty()) {
            String error = "Timestamp key cannot be null or empty";
            if (DEBUG) System.out.println(TAG + ": Step 28: " + error);
            throw new IllegalArgumentException(error);
        }

        if (DEBUG) System.out.println(TAG + ": Step 29: Timestamp key is valid: '" + timestampKey + "'");
    }

    /**
     * Sorts the data by timestamp in ascending order to ensure binary search works correctly
     */
    private List<Map<String, String>> sortDataByTimestamp(List<Map<String, String>> data) {
        if (DEBUG) System.out.println(TAG + ": Step 30: Sorting " + data.size() + " entries by timestamp");

        if (data.size() <= 1) {
            if (DEBUG) System.out.println(TAG + ": Step 31: No sorting needed for " + data.size() + " entries");
            return data;
        }

        // Remove entries with invalid timestamps first
        List<Map<String, String>> validData = new ArrayList<>();
        List<Map<String, String>> invalidData = new ArrayList<>();

        for (Map<String, String> entry : data) {
            if (getTimestampSafe(entry) != null) {
                validData.add(entry);
            } else {
                invalidData.add(entry);
            }
        }

        if (DEBUG) System.out.println(TAG + ": Step 32: Found " + validData.size() + " valid entries and " +
                invalidData.size() + " invalid entries");

        // Sort valid entries by timestamp
        Collections.sort(validData, new Comparator<Map<String, String>>() {
            @Override
            public int compare(Map<String, String> entry1, Map<String, String> entry2) {
                Long ts1 = getTimestampSafe(entry1);
                Long ts2 = getTimestampSafe(entry2);

                // Both should be non-null since we filtered, but defensive programming
                if (ts1 == null && ts2 == null) return 0;
                if (ts1 == null) return -1;
                if (ts2 == null) return 1;

                return Long.compare(ts1, ts2);
            }
        });

        // Add invalid entries at the end (they'll be skipped during binary search)
        if (!invalidData.isEmpty()) {
            if (DEBUG) System.out.println(TAG + ": Step 33: Adding " + invalidData.size() + " invalid entries to end of list");
            validData.addAll(invalidData);
        }

        if (DEBUG) {
            System.out.println(TAG + ": Step 34: Sorting completed");
            // Verify sorting
            if (validData.size() > 1) {
                boolean isSorted = true;
                Long prev = getTimestampSafe(validData.get(0));
                for (int i = 1; i < Math.min(5, validData.size()); i++) {
                    Long current = getTimestampSafe(validData.get(i));
                    if (prev != null && current != null && current < prev) {
                        isSorted = false;
                        break;
                    }
                    prev = current;
                }
                System.out.println(TAG + ": Step 35: Data verification - sorted: " + isSorted);
            }
        }

        return validData;
    }

    private List<Map<String, String>> sortDataByTimestampOptimized(List<Map<String, String>> data) {
        if (data.size() <= 1) return data;

        // Precompute timestamps once to avoid repeated parsing
        List<TimestampedEntry> entries = new ArrayList<>(data.size());

        for (Map<String, String> entry : data) {
            Long timestamp = getTimestampSafe(entry);
            entries.add(new TimestampedEntry(entry, timestamp));
        }

        // Sort using precomputed timestamps
        Collections.sort(entries, (e1, e2) -> {
            if (e1.timestamp == null && e2.timestamp == null) return 0;
            if (e1.timestamp == null) return -1;
            if (e2.timestamp == null) return 1;
            return Long.compare(e1.timestamp, e2.timestamp);
        });

        // Extract sorted entries
        List<Map<String, String>> result = new ArrayList<>(data.size());
        for (TimestampedEntry entry : entries) {
            result.add(entry.data);
        }

        return result;
    }

    // Helper class to cache parsed timestamps
    private static class TimestampedEntry {
        final Map<String, String> data;
        final Long timestamp;

        TimestampedEntry(Map<String, String> data, Long timestamp) {
            this.data = data;
            this.timestamp = timestamp;
        }
    }

    public void debugTimestampUnits() {
        System.out.println("=== TIMESTAMP DEBUG ===");
        if (sortedData.isEmpty()) {
            System.out.println("No data available");
            return;
        }

        System.out.println("All timestamps are in SECONDS");
        for (int i = 0; i < Math.min(5, sortedData.size()); i++) {
            Long ts = getTimestampSafe(sortedData.get(i));
            if (ts != null) {
                Date date = new Date(ts * 1000L); // Convert seconds to milliseconds for Date
                System.out.println("Entry " + i + ": " + ts + " seconds -> " + date);
            }
        }
        System.out.println("=== END DEBUG ===");
    }

    // Getters
    public int getDataSize() {
        return sortedData.size();
    }

    public String getTimestampKey() {
        return timestampKey;
    }

    public boolean verifyDataIsSorted() {
        if (DEBUG) System.out.println(TAG + ": Verifying data is sorted...");
        if (sortedData.size() < 2) {
            if (DEBUG) System.out.println(TAG + ": Not enough data to verify sorting");
            return true;
        }

        Long prev = getTimestampSafe(sortedData.get(0));
        for (int i = 1; i < Math.min(100, sortedData.size()); i++) {
            Long current = getTimestampSafe(sortedData.get(i));
            if (prev != null && current != null && current < prev) {
                System.out.println(TAG + ": Data NOT sorted at index " + i + ": " + prev + " -> " + current);
                return false;
            }
            prev = current;
        }
        if (DEBUG) System.out.println(TAG + ": Data appears to be sorted correctly");
        return true;
    }

    public void debugQuery(long timestampSeconds) {
        System.out.println("=== QUERY DEBUG ===");
        System.out.println("Query timestamp: " + timestampSeconds + " SECONDS");
        System.out.println("Data size: " + sortedData.size());

        if (sortedData.isEmpty()) {
            System.out.println("No data available");
            return;
        }

        // Show first few timestamps
        System.out.println("First 5 data timestamps (SECONDS):");
        for (int i = 0; i < Math.min(5, sortedData.size()); i++) {
            Long ts = getTimestampSafe(sortedData.get(i));
            if (ts != null) {
                Date date = new Date(ts * 1000L);
                System.out.println("  [" + i + "] " + ts + " seconds -> " + date);
            }
        }

        // Show last few timestamps
        System.out.println("Last 5 data timestamps (SECONDS):");
        for (int i = Math.max(0, sortedData.size() - 5); i < sortedData.size(); i++) {
            Long ts = getTimestampSafe(sortedData.get(i));
            if (ts != null) {
                Date date = new Date(ts * 1000L);
                System.out.println("  [" + i + "] " + ts + " seconds -> " + date);
            }
        }

        Date queryDate = new Date(timestampSeconds * 1000L);
        System.out.println("Query timestamp: " + timestampSeconds + " seconds -> " + queryDate);

        System.out.println("=== END DEBUG ===");
    }

    public void debugTimeRangeQueryDetailed(long startTimestampSeconds, long endTimestampSeconds) {
        System.out.println("=== DETAILED TIME RANGE DEBUG ===");
        System.out.println("Query range: " + startTimestampSeconds + " to " + endTimestampSeconds + " seconds");
        System.out.println("Query range dates: " + formatDate(startTimestampSeconds) + " to " + formatDate(endTimestampSeconds));

        if (sortedData.isEmpty()) {
            System.out.println("No data available");
            return;
        }

        // Show first and last timestamps in data
        Long firstTs = getTimestampSafe(sortedData.get(0));
        Long lastTs = getTimestampSafe(sortedData.get(sortedData.size() - 1));
        System.out.println("Data range: " + firstTs + " to " + lastTs + " seconds");
        System.out.println("Data range dates: " + formatDate(firstTs) + " to " + formatDate(lastTs));

        // Perform the search steps manually with detailed logging
        System.out.println("Performing binary search for start index...");
        int startIndex = binarySearchFirstIndex(startTimestampSeconds);
        System.out.println("Start index result: " + startIndex);

        System.out.println("Performing binary search for end index...");
        int endIndex = binarySearchLastIndex(endTimestampSeconds);
        System.out.println("End index result: " + endIndex);

        if (startIndex != -1) {
            Long startTs = getTimestampSafe(sortedData.get(startIndex));
            System.out.println("Start index timestamp: " + startTs + " -> " + formatDate(startTs));
        }
        if (endIndex != -1) {
            Long endTs = getTimestampSafe(sortedData.get(endIndex));
            System.out.println("End index timestamp: " + endTs + " -> " + formatDate(endTs));
        }

        if (startIndex == -1 || endIndex == -1 || startIndex > endIndex) {
            System.out.println("No valid range found");
        } else {
            System.out.println("Returning entries from index " + startIndex + " to " + endIndex);
            System.out.println("This should include " + (endIndex - startIndex + 1) + " entries");

            // Show what we're actually returning
            System.out.println("Actual entries being returned:");
            for (int i = startIndex; i <= endIndex; i++) {
                Long ts = getTimestampSafe(sortedData.get(i));
                if (ts != null) {
                    System.out.println("  [" + i + "] " + ts + " -> " + formatDate(ts));
                }
            }
        }
        System.out.println("=== END DEBUG ===");
    }

    private static String formatDate(long timestamp) {
        return Instant.ofEpochSecond(timestamp)
                .atZone(ZoneId.systemDefault())
                .toLocalDate()
                .toString();
    }
}