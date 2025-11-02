package org.ojrandom.paiesque.data;

import android.content.Context;
import android.util.Log;
import android.widget.Toast;

import java.io.File;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

public class AppCache {

    private ListMerger.OptimizedMergeResult hr_cache;
    private ListMerger.OptimizedMergeResult pai_cache;
    private ListMerger.OptimizedMergeResult pai_rolling_cache;
    private ListMerger.OptimizedMergeResult rhr_cache;

    private static Context appContext;

    public AppCache(Context context) {
        appContext = context.getApplicationContext();
    }

    private String getFileNameForRAWData(String device) {
        return AppConstants.KEY_PREFIX_CSV_RAW + device.replaceAll("\\s+", "") + ".csv";
    }

    private String getFileNameForPAIData(String device) {
        return AppConstants.KEY_PREFIX_CSV_PAI + device.replaceAll("\\s+", "") + ".csv";
    }

    private String getFileNameForRollingPAIData(String device) {
        return AppConstants.KEY_PREFIX_CSV_ROLLING_PAI + device.replaceAll("\\s+", "") + ".csv";
    }

    private String getFileNameForRHRData(String device) {
        return AppConstants.KEY_PREFIX_CSV_RHR + device.replaceAll("\\s+", "") + ".csv";
    }

    public int getDateLastPAI(String deviceName, int minusDays) {
        List<Map<String, String>> rollingPAI = getStoredRollingPAI(deviceName);
        DateUtils utils = new DateUtils();
        String day = utils.getMostRecentDateMinusDays(rollingPAI, minusDays);
        return utils.dateToTimestamp(day);
    }

    public void loadHistoricalRHR(String deviceName) {
        List<Map<String, String>> existingRHRs = getRHRData(deviceName);
        ListMerger merger = new ListMerger();
        rhr_cache = merger.mergeOptimizedSortedSafe(existingRHRs, new ArrayList<>(), "TIMESTAMP");
    }

    public int getDateLastRHR(String deviceName, int minusDays) {
        List<Map<String, String>> existingRHRs = getRHRData(deviceName);
        DateUtils utils = new DateUtils();
        String day = utils.getMostRecentDateMinusDays(existingRHRs, minusDays);
        return utils.dateToTimestamp(day);
    }

    private List<Map<String, String>> getStoredRollingPAI(String deviceName) {
        String fileName = getFileNameForRollingPAIData(deviceName);
        return readFile(fileName);
    }

    private List<Map<String, String>> getStoredPAIdata(String deviceName) {
        String fileName = getFileNameForPAIData(deviceName);
        return readFile(fileName);
    }

    private List<Map<String, String>> getHeartRates(String deviceName) {
        String fileName = getFileNameForRAWData(deviceName);
        return readFile(fileName);
    }

    private List<Map<String, String>> getRHRData(String deviceName) {
        if(rhr_cache == null) {
            String fileName = getFileNameForRHRData(deviceName);
            return readFile(fileName);
        } else {
            return rhr_cache.mergedList;
        }
    }

    public List<Map<String, String>> storeRollingPAI(List<Map<String, String>> newData, String deviceName) {
        List<Map<String, String>> existing = getStoredRollingPAI(deviceName);
        ListMerger merger = new ListMerger();
        pai_rolling_cache = merger.mergeOptimizedSortedSafe(existing, newData, "date", "pai_day", ListMerger.OVERWRITE_IF_GREATER);
        String fileName = getFileNameForRollingPAIData(deviceName);
        if (!appendFile(pai_rolling_cache.newEntries, fileName)) {
            return null;
        }
        return pai_rolling_cache.mergedList;
    }

    public boolean storePAIdata(List<Map<String, String>> newData, String deviceName) {
        List<Map<String, String>> existing = getStoredPAIdata(deviceName);
        ListMerger merger = new ListMerger();
        pai_cache = merger.mergeOptimizedSortedSafe(existing, newData, "timestamp");
        String fileName = getFileNameForPAIData(deviceName);
        return appendFile(pai_cache.newEntries, fileName);
    }

    public boolean storeHeartRates(List<Map<String, String>> newData, String deviceName) {
        List<Map<String, String>> existing = getHeartRates(deviceName);
        ListMerger merger = new ListMerger();
        hr_cache = merger.mergeOptimizedSortedSafe(existing, newData, "TIMESTAMP");
        String fileName = getFileNameForRAWData(deviceName);
        return appendFile(hr_cache.newEntries, fileName);
    }

    public List<Map<String, String>> getAllHeartRates() {
        return hr_cache.mergedList;
    }

    public boolean storeRHR(Map<LocalDate, Integer> newData, String deviceName) {
        List<Map<String, String>> rhrExisting = getRHRData(deviceName);
        List<Map<String, String>> rhrCalculated = convertToMapList(newData, "date", "rhr");
        ListMerger merger = new ListMerger();
        rhr_cache = merger.mergeOptimizedSortedSafe(rhrExisting, rhrCalculated, "date", "rhr", ListMerger.OVERWRITE_IF_LOWER);
        String fileName = getFileNameForRHRData(deviceName);
        return appendFile(rhr_cache.newEntries, fileName);
    }

    public TreeMap<LocalDate, Integer> getRHR() {
        TreeMap<LocalDate, Integer> dailyRHR = convertListToLocalDateMap(rhr_cache.mergedList, "yyyy-MM-dd", "date", "rhr");
        return dailyRHR;
    }

    // Convert Map<LocalDate, Integer> to List<Map<String, String>>
    public List<Map<String, String>> convertToMapList(Map<LocalDate, Integer> inputMap,
                                                      String dateColumn,
                                                      String valueColumn) {
        List<Map<String, String>> result = new ArrayList<>();

        for (Map.Entry<LocalDate, Integer> entry : inputMap.entrySet()) {
            Map<String, String> row = new HashMap<>();
            row.put(dateColumn, entry.getKey().toString());
            row.put(valueColumn, String.valueOf(entry.getValue()));
            result.add(row);
        }

        return result;
    }

    public TreeMap<LocalDate, Integer> convertListToLocalDateMap(List<Map<String, String>> inputList,
                                                                 String dateFormatPattern,
                                                                 String dateColumnName,
                                                                 String valueColumnName) {
        TreeMap<LocalDate, Integer> resultMap = new TreeMap<>(); // Changed to TreeMap for sorting

        if (inputList == null) {
            return resultMap;
        }

        DateTimeFormatter formatter = DateTimeFormatter.ofPattern(dateFormatPattern);

        for (Map<String, String> row : inputList) {
            try {
                String dateStr = row.get(dateColumnName);
                String valueStr = row.get(valueColumnName);

                if (dateStr != null && valueStr != null) {
                    LocalDate date = LocalDate.parse(dateStr, formatter);
                    Integer value = Integer.parseInt(valueStr);
                    resultMap.put(date, value);
                }
            } catch (DateTimeParseException e) {
                System.err.println("Error parsing date: " + row.get(dateColumnName) + " - " + e.getMessage());
            } catch (NumberFormatException e) {
                System.err.println("Error parsing value: " + row.get(valueColumnName) + " - " + e.getMessage());
            } catch (Exception e) {
                System.err.println("Error parsing row: " + row + " - " + e.getMessage());
            }
        }

        return resultMap; // Now returns a TreeMap sorted by date
    }

    private List<Map<String, String>> readFile(String fileName) {
        File dir = appContext.getFilesDir();
        File f = new File(dir, fileName);
        CSVHandler ch = new CSVHandler();
        return ch.readCSV(f);
    }

    private boolean writeFile(List<Map<String, String>> data, String fileName) {
        File dir = appContext.getFilesDir();
        File f = new File(dir, fileName);
        CSVHandler ch = new CSVHandler();
        return ch.writeCSV(f, data);
    }

    private boolean appendFile(List<Map<String, String>> data, String fileName) {
        File dir = appContext.getFilesDir();
        File f = new File(dir, fileName);
        CSVHandler ch = new CSVHandler();
        return ch.appendToCSV(f, data);
    }

    /**
     * In-place sorting by "TIMESTAMP"
     *
     * @param heartRates
     * @param ascending
     */
    public void sortHeartRatesByTimestamp(List<Map<String, String>> heartRates, final boolean ascending) {
        if (heartRates == null || heartRates.isEmpty()) {
            return;
        }

        Collections.sort(heartRates, new Comparator<Map<String, String>>() {
            @Override
            public int compare(Map<String, String> o1, Map<String, String> o2) {
                try {
                    long timestamp1 = Long.parseLong(o1.get("TIMESTAMP"));
                    long timestamp2 = Long.parseLong(o2.get("TIMESTAMP"));

                    if (ascending) {
                        return Long.compare(timestamp1, timestamp2);
                    } else {
                        return Long.compare(timestamp2, timestamp1);
                    }
                } catch (Exception e) {
                    return 0; // Keep original order if parsing fails
                }
            }
        });
    }

    public void cleanupInternalFiles(String deviceName) {
        File targetDirectory = appContext.getFilesDir(); // Internal storage
        Toast.makeText(appContext, "Deleting internal data files for " + deviceName, Toast.LENGTH_SHORT).show();
        cleanupFile(targetDirectory, AppConstants.KEY_PREFIX_CSV_PAI + deviceName + ".csv");
        cleanupFile(targetDirectory, AppConstants.KEY_PREFIX_CSV_ROLLING_PAI + deviceName + ".csv");
        cleanupFile(targetDirectory, AppConstants.KEY_PREFIX_CSV_RHR + deviceName + ".csv");
        cleanupFile(targetDirectory, AppConstants.KEY_PREFIX_CSV_RAW + deviceName + ".csv");
    }

    private void cleanupFile(File targetDirectory, String fileName) {
        try {

            if (targetDirectory.exists() && targetDirectory.isDirectory()) {
                File[] files = targetDirectory.listFiles();

                int deletedCount = 0;
                if (files != null) {
                    for (File file : files) {
                        if (file.isFile() && file.getName().equals(fileName)) {

                            if (file.delete()) {
                                deletedCount++;
                                Log.d("Cleanup", "Deleted: " + file.getName());
                            } else {
                                Log.w("Cleanup", "Failed to delete: " + file.getName());
                            }
                        }
                    }
                }

            }
        } catch (SecurityException e) {
            Log.e("Cleanup", "Permission denied", e);
            Toast.makeText(appContext, "Permission denied for file operations", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Log.e("Cleanup", "Error during file cleanup", e);
            Toast.makeText(appContext, "Error cleaning up files", Toast.LENGTH_SHORT).show();
        }
    }

    public void cleanupInternalFiles() {
        File targetDirectory = appContext.getFilesDir(); // Internal storage
        Toast.makeText(appContext, "Deleting all internal data files", Toast.LENGTH_SHORT).show();
        cleanupFiles(targetDirectory, AppConstants.KEY_PREFIX_CSV_RAW, "csv");
        cleanupFiles(targetDirectory, AppConstants.KEY_PREFIX_CSV_PAI, "csv");
        cleanupFiles(targetDirectory, AppConstants.KEY_PREFIX_CSV_ROLLING_PAI, "csv");
        cleanupFiles(targetDirectory, AppConstants.KEY_PREFIX_CSV_RHR, "csv");
        String filePrefix = AppConstants.KEY_DB_NAME.substring(0, AppConstants.KEY_DB_NAME.indexOf("."));
        cleanupFiles(targetDirectory, filePrefix, "db");
    }

    private void cleanupFiles(File targetDirectory, String prefix, String extension) {
        try {

            if (targetDirectory.exists() && targetDirectory.isDirectory()) {
                File[] files = targetDirectory.listFiles();

                int deletedCount = 0;
                if (files != null) {
                    for (File file : files) {
                        if (file.isFile() &&
                                file.getName().startsWith(prefix) &&
                                file.getName().toLowerCase().endsWith("." + extension)) {

                            if (file.delete()) {
                                deletedCount++;
                                Log.d("Cleanup", "Deleted: " + file.getName());
                            } else {
                                Log.w("Cleanup", "Failed to delete: " + file.getName());
                            }
                        }
                    }
                }
            }
        } catch (SecurityException e) {
            Log.e("Cleanup", "Permission denied", e);
            Toast.makeText(appContext, "Permission denied for file operations", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Log.e("Cleanup", "Error during file cleanup", e);
            Toast.makeText(appContext, "Error cleaning up files", Toast.LENGTH_SHORT).show();
        }
    }

    public File[] getInternalCsvFiles() {
        File deviceDir = appContext.getFilesDir();
        if (!deviceDir.exists() || !deviceDir.isDirectory()) {
            Log.e("AppCache", "Files directory does not exist or is not a directory: " + deviceDir.getAbsolutePath());
            return null;
        }

        File[] csvFiles = deviceDir.listFiles((dir, name) -> name.toLowerCase().endsWith(".csv"));
        Log.d("AppCache", "Found " + (csvFiles != null ? csvFiles.length : 0) + " CSV files");

        return csvFiles;
    }
}
