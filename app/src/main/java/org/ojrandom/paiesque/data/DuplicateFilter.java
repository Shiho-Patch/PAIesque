package org.ojrandom.paiesque.data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class DuplicateFilter {

    // Thread-safe set for storing seen timestamps (rounded to 5-second intervals)
    private final Set<Long> seenFiveSecondTimestamps = Collections.synchronizedSet(new HashSet<>());

    /**
     * Filters out heart rate data that has duplicate timestamps (at 5-second accuracy)
     * compared to previously seen data.
     *
     * @param heartRatesList The list of heart rate measurements to filter
     * @return A list of heart rate data that has no duplicate timestamps at 5-second level
     */
    public synchronized List<Map<String, String>> filterAndRemember(List<Map<String, String>> heartRatesList) {
        List<Map<String, String>> filteredList = new ArrayList<>();

        if (heartRatesList == null) {
            return filteredList;
        }

        processList(heartRatesList, filteredList);
        return filteredList;
    }

    /**
     * Processes a list of heart rate data, filtering out duplicates and remembering new timestamps.
     */
    private void processList(List<Map<String, String>> inputList, List<Map<String, String>> outputList) {
        for (Map<String, String> data : inputList) {
            String timestampStr = data.get("TIMESTAMP");
            if (timestampStr == null || timestampStr.trim().isEmpty()) {
                continue; // Skip entries with missing timestamps
            }

            try {
                long timestamp = Long.parseLong(timestampStr.trim());
                long fiveSecondTimestamp = roundToFiveSeconds(timestamp);

                // Synchronized check and add operation
                synchronized (seenFiveSecondTimestamps) {
                    if (!seenFiveSecondTimestamps.contains(fiveSecondTimestamp)) {
                        outputList.add(data);
                        seenFiveSecondTimestamps.add(fiveSecondTimestamp);
                    }
                }
            } catch (NumberFormatException e) {
                // Skip entries with invalid timestamp format
                continue;
            }
        }
    }

    /**
     * Rounds a timestamp to 5-second accuracy.
     * @param timestamp The timestamp in seconds.
     * @return The timestamp rounded down to the nearest 5-second interval.
     */
    private long roundToFiveSeconds(long timestamp) {
        return (timestamp / 5) * 5; // Round down to the nearest 5-second boundary
    }

    /**
     * Clears all stored timestamp information.
     */
    public synchronized void clear() {
        seenFiveSecondTimestamps.clear();
    }

    /**
     * Returns the number of unique 5-second timestamps stored.
     * @return Count of unique 5-second timestamps.
     */
    public synchronized int getSeenTimestampCount() {
        return seenFiveSecondTimestamps.size();
    }

    /**
     * Checks if a specific 5-second timestamp has been seen before.
     * @param timestamp The timestamp in seconds to check
     * @return true if the 5-second version of this timestamp has been seen
     */
    public synchronized boolean hasSeenTimestamp(long timestamp) {
        return seenFiveSecondTimestamps.contains(roundToFiveSeconds(timestamp));
    }

    /**
     * Bulk add timestamps to the seen set (useful for initialization).
     * @param timestamps List of timestamps in seconds to add
     */
    public synchronized void addSeenTimestamps(List<Long> timestamps) {
        if (timestamps != null) {
            for (Long timestamp : timestamps) {
                if (timestamp != null) {
                    seenFiveSecondTimestamps.add(roundToFiveSeconds(timestamp));
                }
            }
        }
    }

    /**
     * Get a copy of all seen 5-second timestamps (for debugging or inspection).
     * @return A copy of the seen timestamps set
     */
    public synchronized Set<Long> getSeenTimestamps() {
        return new HashSet<>(seenFiveSecondTimestamps);
    }
}