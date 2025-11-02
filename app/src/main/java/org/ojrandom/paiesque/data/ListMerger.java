package org.ojrandom.paiesque.data;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class ListMerger {

    // Constants for overwrite preference
    public static final int OVERWRITE_IF_GREATER = 1;
    public static final int OVERWRITE_IF_LOWER = 2;
    public static final int OVERWRITE_NEVER = 0;


    /**
     * Sorts a list of maps by the specified key value with custom order
     */
    private void sortListByKey(List<Map<String, String>> list, String key, boolean ascending) {
        if (list == null || list.size() <= 1) {
            return;
        }

        list.sort((map1, map2) -> {
            String value1 = map1.get(key);
            String value2 = map2.get(key);

            // Handle null values
            if (value1 == null && value2 == null) return 0;
            if (value1 == null) return -1;
            if (value2 == null) return 1;

            int comparison = value1.compareTo(value2);
            return ascending ? comparison : -comparison;
        });
    }

    /**
     * Sorts a list of maps by key value treating the values as numeric (for timestamps)
     */
    private void sortListByKeyNumeric(List<Map<String, String>> list, String key, boolean ascending) {
        if (list == null || list.size() <= 1) {
            return;
        }

        list.sort((map1, map2) -> {
            String value1 = map1.get(key);
            String value2 = map2.get(key);

            // Handle null values
            if (value1 == null && value2 == null) return 0;
            if (value1 == null) return -1;
            if (value2 == null) return 1;

            try {
                // Try numeric comparison first (for timestamps)
                long num1 = Long.parseLong(value1);
                long num2 = Long.parseLong(value2);
                int comparison = Long.compare(num1, num2);
                return ascending ? comparison : -comparison;
            } catch (NumberFormatException e) {
                // Fall back to string comparison if not numeric
                int comparison = value1.compareTo(value2);
                return ascending ? comparison : -comparison;
            }
        });
    }

    /**
     * Safe merge that returns a new sorted list with auto-detection of numeric values
     */
    public OptimizedMergeResult mergeOptimizedSortedSafe(List<Map<String, String>> firstList,
                                                         List<Map<String, String>> secondList,
                                                         String key) {
        return mergeOptimizedSortedSafe(firstList, secondList, key, null, OVERWRITE_NEVER);
    }

    /**
     * Enhanced safe merge with value comparison and overwrite options
     *
     * @param firstList The base list to merge into
     * @param secondList The list to merge from
     * @param key The key to use for identifying duplicate entries
     * @param valueKey The key to compare values for overwrite logic (null = no value comparison)
     * @param overwritePreference OVERWRITE_IF_GREATER, OVERWRITE_IF_LOWER, or OVERWRITE_NEVER
     * @return OptimizedMergeResult containing the merged list and statistics
     */
    public OptimizedMergeResult mergeOptimizedSortedSafe(List<Map<String, String>> firstList,
                                                         List<Map<String, String>> secondList,
                                                         String key,
                                                         String valueKey,
                                                         int overwritePreference) {
        OptimizedMergeResult result = new OptimizedMergeResult();

        if (firstList == null) {
            result.mergedList = new ArrayList<>();
            return result;
        }

        result.mergedList = new ArrayList<>(firstList);

        if (secondList == null || secondList.isEmpty()) {
            // Auto-detect whether to use numeric or string sorting
            autoSortListByKey(result.mergedList, key);
            return result;
        }

        result.newEntries = new ArrayList<>(secondList.size());
        result.overwrittenEntries = new ArrayList<>();

        // Create a map for faster lookup of existing entries by key
        Map<String, Map<String, String>> keyToEntryMap = new HashMap<>();
        for (Map<String, String> entry : result.mergedList) {
            String keyValue = entry.get(key);
            if (keyValue != null) {
                keyToEntryMap.put(keyValue, entry);
            }
        }

        for (Map<String, String> newEntry : secondList) {
            String newKeyValue = newEntry.get(key);
            if (newKeyValue == null) {
                result.skippedEntries++;
                continue;
            }

            if (!keyToEntryMap.containsKey(newKeyValue)) {
                // New entry - add it
                Map<String, String> entryCopy = new HashMap<>(newEntry);
                result.mergedList.add(entryCopy);
                result.newEntries.add(entryCopy);
                keyToEntryMap.put(newKeyValue, entryCopy);
                result.newEntryCount++;
            } else {
                // Existing entry - check if we should overwrite based on value comparison
                Map<String, String> existingEntry = keyToEntryMap.get(newKeyValue);

                boolean shouldOverwrite = shouldOverwriteEntry(existingEntry, newEntry, valueKey, overwritePreference);

                if (shouldOverwrite) {
                    // Overwrite the existing entry with the new one
                    Map<String, String> oldEntryCopy = new HashMap<>(existingEntry);
                    existingEntry.clear();
                    existingEntry.putAll(newEntry);

                    result.overwrittenEntries.add(oldEntryCopy);
                    result.overwriteCount++;
                } else {
                    result.duplicateCount++;
                }
            }
        }

        // Auto-detect whether to use numeric or string sorting
        autoSortListByKey(result.mergedList, key);

        return result;
    }

    /**
     * Determines whether an entry should be overwritten based on the comparison criteria
     */
    private boolean shouldOverwriteEntry(Map<String, String> existingEntry,
                                         Map<String, String> newEntry,
                                         String valueKey,
                                         int overwritePreference) {
        if (overwritePreference == OVERWRITE_NEVER || valueKey == null) {
            return false;
        }

        String existingValueStr = existingEntry.get(valueKey);
        String newValueStr = newEntry.get(valueKey);

        // If either value is null, don't overwrite (safer approach)
        if (existingValueStr == null || newValueStr == null) {
            return false;
        }

        try {
            // Try numeric comparison first
            double existingValue = Double.parseDouble(existingValueStr);
            double newValue = Double.parseDouble(newValueStr);

            switch (overwritePreference) {
                case OVERWRITE_IF_GREATER:
                    return newValue > existingValue;
                case OVERWRITE_IF_LOWER:
                    return newValue < existingValue;
                default:
                    return false;
            }
        } catch (NumberFormatException e) {
            // Fall back to string comparison if values aren't numeric
            int comparison = newValueStr.compareTo(existingValueStr);

            switch (overwritePreference) {
                case OVERWRITE_IF_GREATER:
                    return comparison > 0;
                case OVERWRITE_IF_LOWER:
                    return comparison < 0;
                default:
                    return false;
            }
        }
    }

    /**
     * Auto-detects if values are numeric and sorts accordingly
     */
    private void autoSortListByKey(List<Map<String, String>> list, String key) {
        if (list == null || list.size() <= 1) {
            return;
        }

        // Sample some values to detect if they're numeric
        boolean isNumeric = detectIfNumericValues(list, key);

        if (isNumeric) {
            sortListByKeyNumeric(list, key, true); // numeric ascending
        } else {
            sortListByKey(list, key, true); // string ascending
        }
    }

    /**
     * Detects if the values for a given key are predominantly numeric
     */
    private boolean detectIfNumericValues(List<Map<String, String>> list, String key) {
        if (list == null || list.isEmpty()) {
            return false;
        }

        int numericCount = 0;
        int sampleSize = Math.min(10, list.size()); // Sample first 10 entries

        for (int i = 0; i < sampleSize; i++) {
            Map<String, String> entry = list.get(i);
            String value = entry.get(key);
            if (isNumeric(value)) {
                numericCount++;
            }
        }

        // If more than 70% of sampled values are numeric, treat as numeric
        return numericCount > sampleSize * 0.7;
    }

    /**
     * Checks if a string represents a numeric value
     */
    private boolean isNumeric(String str) {
        if (str == null || str.trim().isEmpty()) {
            return false;
        }
        try {
            Long.parseLong(str.trim());
            return true;
        } catch (NumberFormatException e) {
            try {
                Double.parseDouble(str.trim());
                return true;
            } catch (NumberFormatException e2) {
                return false;
            }
        }
    }

    /**
     * Result container for the optimized merge operation
     */
    public class OptimizedMergeResult {
        public List<Map<String, String>> mergedList;
        public List<Map<String, String>> newEntries;
        public List<Map<String, String>> overwrittenEntries;
        public int newEntryCount = 0;
        public int duplicateCount = 0;
        public int overwriteCount = 0;
        public int skippedEntries = 0;

        public OptimizedMergeResult() {
            this.newEntries = new ArrayList<>();
            this.overwrittenEntries = new ArrayList<>();
        }

    }
}