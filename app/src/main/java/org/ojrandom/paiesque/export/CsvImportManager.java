package org.ojrandom.paiesque.export;

import android.content.ContentResolver;
import android.net.Uri;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.data.PaiesqueDBManager;
import org.ojrandom.paiesque.data.healthconnect.HealthConnectHelper;
import org.ojrandom.paiesque.data.repositories.DailyHrvRepository;
import org.ojrandom.paiesque.data.repositories.DeviceRepository;
import org.ojrandom.paiesque.data.repositories.HeartRateRepository;
import org.ojrandom.paiesque.data.repositories.HrvRepository;
import org.ojrandom.paiesque.data.repositories.TimestampRepository;
import org.ojrandom.paiesque.logging.AppLogger;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Imports CSV files exported by the app (DEVICE, HEART_RATES, HRV_VALUES)
 * Single file picker - auto-detects table type from headers
 * Uses existing repositories for all database operations
 */
public class CsvImportManager {
    private static final String TAG = "CsvImportManager";

    // Expected columns for each table (case-insensitive comparison)
    private static final Set<String> DEVICE_COLUMNS = new HashSet<>();
    private static final Set<String> HEART_RATES_COLUMNS = new HashSet<>();
    private static final Set<String> HRV_COLUMNS = new HashSet<>();

    static {
        DEVICE_COLUMNS.add("NAME");
        DEVICE_COLUMNS.add("MANUFACTURER");
        DEVICE_COLUMNS.add("MODEL");
        DEVICE_COLUMNS.add("TYPE");
        DEVICE_COLUMNS.add("PACKAGE_NAME");
        DEVICE_COLUMNS.add("IDENTIFIER");

        HEART_RATES_COLUMNS.add("TIMESTAMP");
        HEART_RATES_COLUMNS.add("DEVICE_ID");
        HEART_RATES_COLUMNS.add("HEART_RATE");
        HEART_RATES_COLUMNS.add("LOCAL_DATE");
        HEART_RATES_COLUMNS.add("MINUTE_OF_DAY");

        HRV_COLUMNS.add("TIMESTAMP");
        HRV_COLUMNS.add("DEVICE_ID");
        HRV_COLUMNS.add("HRV_VALUE");
        HRV_COLUMNS.add("LOCAL_DATE");
        HRV_COLUMNS.add("MINUTE_OF_DAY");
    }

    private final PaiesqueDBManager dbManager;
    private ImportListener listener;

    public interface ImportListener {
        void onSuccess(String tableName, int rowCount);
        void onError(String errorMessage);
    }

    public CsvImportManager(PaiesqueDBManager dbManager) {
        this.dbManager = dbManager;
    }

    public void setListener(ImportListener listener) {
        this.listener = listener;
    }

    /**
     * Main entry point - import a single CSV file
     */
    public void importCsvFile(Uri fileUri, ContentResolver contentResolver) {
        AppLogger.d(TAG, "Starting CSV import: " + fileUri);

        BufferedReader reader = null;
        try {
            InputStream inputStream = contentResolver.openInputStream(fileUri);
            if (inputStream == null) {
                if (listener != null) listener.onError("Cannot open file");
                return;
            }

            reader = new BufferedReader(new InputStreamReader(inputStream));

            // Read header line
            String headerLine = reader.readLine();
            if (headerLine == null) {
                if (listener != null) listener.onError("Empty CSV file");
                return;
            }

            String[] headers = parseCsvLine(headerLine);
            if (headers.length == 0) {
                if (listener != null) listener.onError("Invalid CSV header");
                return;
            }

            // Detect table type from headers
            String tableType = detectTableType(headers);
            if (tableType == null) {
                if (listener != null) listener.onError("Unknown CSV format - cannot match to DEVICE, HEART_RATES, or HRV_VALUES");
                return;
            }

            AppLogger.d(TAG, "Detected table type: " + tableType);

            // Import based on detected type
            int rowCount = 0;
            switch (tableType) {
                case "DEVICE":
                    rowCount = importDeviceTable(reader, headers);
                    break;
                case "HEART_RATES":
                    rowCount = importHeartRatesTable(reader, headers);
                    break;
                case "HRV_VALUES":
                    rowCount = importHrvTable(reader, headers);
                    break;
            }

            if (rowCount > 0) {
                // Clear timestamp tables to force recalculation
                resetTimestampTables();

                if (listener != null) {
                    listener.onSuccess(tableType, rowCount);
                }
            } else {
                if (listener != null) listener.onError("No valid rows found in file");
            }

        } catch (Exception e) {
            AppLogger.e(TAG, "CSV import error", e);
            if (listener != null) listener.onError("Import failed: " + e.getMessage());
        } finally {
            if (reader != null) {
                try {
                    reader.close();
                } catch (Exception e) {
                    AppLogger.e(TAG, "Error closing reader", e);
                }
            }
        }
    }

    /**
     * Detect which table this CSV belongs to based on headers
     */
    private String detectTableType(String[] headers) {
        // Convert headers to uppercase for case-insensitive comparison
        Set<String> headerSet = new HashSet<>();
        for (String header : headers) {
            headerSet.add(header.trim().toUpperCase(Locale.US));
        }

        // Check against each table's required columns
        if (headerSet.containsAll(DEVICE_COLUMNS)) {
            return "DEVICE";
        } else if (headerSet.containsAll(HEART_RATES_COLUMNS)) {
            return "HEART_RATES";
        } else if (headerSet.containsAll(HRV_COLUMNS)) {
            return "HRV_VALUES";
        }

        return null;
    }

    /**
     * Import DEVICE table rows using DeviceRepository
     */
    private int importDeviceTable(BufferedReader reader, String[] headers) throws Exception {
        // Map header positions
        Map<String, Integer> columnIndex = mapHeaderIndices(headers);

        DeviceRepository deviceRepo = dbManager.getDeviceRepository();
        if (deviceRepo == null) {
            throw new Exception("DeviceRepository not available");
        }

        int inserted = 0;
        int skipped = 0;
        String line;

        while ((line = reader.readLine()) != null) {
            if (line.trim().isEmpty()) continue;

            String[] values = parseCsvLine(line);
            if (values.length != headers.length) {
                AppLogger.w(TAG, "Skipping row - column count mismatch");
                continue;
            }

            // Extract device data
            String name = getValue(values, columnIndex, "NAME");
            String manufacturer = getValue(values, columnIndex, "MANUFACTURER");
            String model = getValue(values, columnIndex, "MODEL");
            String typeStr = getValue(values, columnIndex, "TYPE");
            String packageName = getValue(values, columnIndex, "PACKAGE_NAME");
            String identifier = getValue(values, columnIndex, "IDENTIFIER");

            // Validate required fields
            if (name == null || manufacturer == null || identifier == null) {
                AppLogger.w(TAG, "Skipping row - missing required fields");
                continue;
            }

            // Parse type (int)
            int type = 0;
            try {
                if (typeStr != null && !typeStr.isEmpty()) {
                    type = Integer.parseInt(typeStr);
                }
            } catch (NumberFormatException e) {
                AppLogger.w(TAG, "Invalid TYPE value: " + typeStr);
            }

            // Check if device already exists by identifier
            Long existingId = deviceRepo.findDeviceByIdentifier(identifier);
            if (existingId != null) {
                skipped++;
                continue; // Skip existing devices
            }

            // Insert new device
            HealthConnectHelper.HealthConnectDevice device =
                    new HealthConnectHelper.HealthConnectDevice(
                            packageName != null ? packageName : "",
                            manufacturer,
                            model != null ? model : "Unknown",
                            type,
                            identifier
                    );

            deviceRepo.insertDevice(device);
            inserted++;
        }

        AppLogger.i(TAG, "DEVICE import: " + inserted + " inserted, " + skipped + " skipped (existing)");
        return inserted;
    }

    /**
     * Import HEART_RATES table rows using HeartRateRepository
     */
    private int importHeartRatesTable(BufferedReader reader, String[] headers) throws Exception {
        Map<String, Integer> columnIndex = mapHeaderIndices(headers);

        HeartRateRepository heartRateRepo = dbManager.getHeartRateRepository();
        if (heartRateRepo == null) {
            throw new Exception("HeartRateRepository not available");
        }

        // Group records by device ID
        Map<Long, List<Object[]>> deviceBatches = new HashMap<>();
        Map<Long, String> deviceNames = new HashMap<>(); // Not used but required by repository
        int validRows = 0;
        String line;

        while ((line = reader.readLine()) != null) {
            if (line.trim().isEmpty()) continue;

            String[] values = parseCsvLine(line);
            if (values.length != headers.length) continue;

            try {
                // Parse and validate each field
                String timestampStr = getValue(values, columnIndex, "TIMESTAMP");
                String deviceIdStr = getValue(values, columnIndex, "DEVICE_ID");
                String heartRateStr = getValue(values, columnIndex, "HEART_RATE");
                String localDateStr = getValue(values, columnIndex, "LOCAL_DATE");
                String minuteOfDayStr = getValue(values, columnIndex, "MINUTE_OF_DAY");

                if (timestampStr == null || deviceIdStr == null || heartRateStr == null ||
                        localDateStr == null || minuteOfDayStr == null) {
                    continue;
                }

                long timestamp = Long.parseLong(timestampStr);
                long deviceId = Long.parseLong(deviceIdStr);
                int heartRate = Integer.parseInt(heartRateStr);
                int localDate = Integer.parseInt(localDateStr);
                int minuteOfDay = Integer.parseInt(minuteOfDayStr);

                // Basic validation
                if (heartRate < 30 || heartRate > 250) continue;

                // Add to batch
                Object[] record = new Object[]{timestamp, deviceId, heartRate, localDate, minuteOfDay};
                deviceBatches.computeIfAbsent(deviceId, k -> new ArrayList<>()).add(record);
                validRows++;

            } catch (NumberFormatException e) {
                // Skip invalid rows
                AppLogger.d(TAG, "Skipping invalid row: " + e.getMessage());
            }
        }

        if (deviceBatches.isEmpty()) return 0;

        // Use HeartRateRepository to process batches
        int inserted = heartRateRepo.processHeartRateBatches(deviceBatches, deviceNames);
        AppLogger.i(TAG, "HEART_RATES import: " + inserted + " inserted from " + validRows + " valid rows");
        return inserted;
    }

    /**
     * Import HRV_VALUES table rows using HrvRepository
     */
    private int importHrvTable(BufferedReader reader, String[] headers) throws Exception {
        Map<String, Integer> columnIndex = mapHeaderIndices(headers);

        HrvRepository hrvRepo = dbManager.getHrvRepository();
        if (hrvRepo == null) {
            throw new Exception("HrvRepository not available");
        }

        // Group records by device ID
        Map<Long, List<Object[]>> deviceBatches = new HashMap<>();
        Map<Long, String> deviceNames = new HashMap<>(); // Not used but required by repository
        int validRows = 0;
        String line;

        while ((line = reader.readLine()) != null) {
            if (line.trim().isEmpty()) continue;

            String[] values = parseCsvLine(line);
            if (values.length != headers.length) continue;

            try {
                // Parse and validate each field
                String timestampStr = getValue(values, columnIndex, "TIMESTAMP");
                String deviceIdStr = getValue(values, columnIndex, "DEVICE_ID");
                String hrvValueStr = getValue(values, columnIndex, "HRV_VALUE");
                String localDateStr = getValue(values, columnIndex, "LOCAL_DATE");
                String minuteOfDayStr = getValue(values, columnIndex, "MINUTE_OF_DAY");

                if (timestampStr == null || deviceIdStr == null || hrvValueStr == null ||
                        localDateStr == null || minuteOfDayStr == null) {
                    continue;
                }

                long timestamp = Long.parseLong(timestampStr);
                long deviceId = Long.parseLong(deviceIdStr);
                int hrvValue = Integer.parseInt(hrvValueStr);
                int localDate = Integer.parseInt(localDateStr);
                int minuteOfDay = Integer.parseInt(minuteOfDayStr);

                // Basic validation
                if (hrvValue < 0 || hrvValue > 200) continue;

                // Add to batch
                Object[] record = new Object[]{timestamp, deviceId, hrvValue, localDate, minuteOfDay};
                deviceBatches.computeIfAbsent(deviceId, k -> new ArrayList<>()).add(record);
                validRows++;

            } catch (NumberFormatException e) {
                // Skip invalid rows
                AppLogger.d(TAG, "Skipping invalid row: " + e.getMessage());
            }
        }

        if (deviceBatches.isEmpty()) return 0;

        // Use HrvRepository to process batches
        int inserted = hrvRepo.processHrvBatches(deviceBatches, deviceNames);
        AppLogger.i(TAG, "HRV_VALUES import: " + inserted + " inserted from " + validRows + " valid rows");
        return inserted;
    }

    /**
     * Reset timestamp tables to force recalculation using unified timestamp table
     */
    private void resetTimestampTables() {
        // Get all devices to reset their timestamps
        DeviceRepository deviceRepo = dbManager.getDeviceRepository();
        if (deviceRepo == null) {
            AppLogger.e(TAG, "Cannot reset timestamps - DeviceRepository not available");
            return;
        }

        // Get all device IDs
        Map<String, Long> allDevices = deviceRepo.getAllDeviceIdentifiers();

        // Reset all calculation types to 0 for all devices using unified timestamp repository
        TimestampRepository timestampRepo = dbManager.getTimestampRepository();
        if (timestampRepo != null) {
            for (Long deviceId : allDevices.values()) {
                // Reset TRIMP timestamps
                timestampRepo.resetTimestamp(deviceId.intValue(), AppConstants.TimestampTable.Types.TRIMP);
                // Reset RHR timestamps
                timestampRepo.resetTimestamp(deviceId.intValue(), AppConstants.TimestampTable.Types.RHR);
                // Reset HRV timestamps
                timestampRepo.resetTimestamp(deviceId.intValue(), AppConstants.TimestampTable.Types.HRV);
            }
            // Also reset merged device (-1) if it exists
            timestampRepo.resetTimestamp(-1, AppConstants.TimestampTable.Types.TRIMP);
            timestampRepo.resetTimestamp(-1, AppConstants.TimestampTable.Types.RHR);
            timestampRepo.resetTimestamp(-1, AppConstants.TimestampTable.Types.HRV);

            AppLogger.d(TAG, "Reset timestamp tables for " + allDevices.size() + " devices and merged device");
        } else {
            AppLogger.e(TAG, "TimestampRepository not available");
        }
    }

    // ========== CSV PARSING HELPER METHODS ==========

    /**
     * Parse a CSV line, handling quoted fields
     */
    private String[] parseCsvLine(String line) {
        List<String> result = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;

        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);

            if (c == '"') {
                if (inQuotes && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    // Double quotes inside quoted field - escaped quote
                    current.append('"');
                    i++; // Skip next quote
                } else {
                    // Toggle quote mode
                    inQuotes = !inQuotes;
                }
            } else if (c == ',' && !inQuotes) {
                // End of field
                result.add(current.toString());
                current = new StringBuilder();
            } else {
                current.append(c);
            }
        }

        // Add last field
        result.add(current.toString());

        return result.toArray(new String[0]);
    }

    /**
     * Map header names to column indices
     */
    private Map<String, Integer> mapHeaderIndices(String[] headers) {
        Map<String, Integer> map = new HashMap<>();
        for (int i = 0; i < headers.length; i++) {
            map.put(headers[i].trim().toUpperCase(Locale.US), i);
        }
        return map;
    }

    /**
     * Get value from parsed row by column name
     */
    private String getValue(String[] values, Map<String, Integer> columnIndex, String columnName) {
        Integer idx = columnIndex.get(columnName.toUpperCase(Locale.US));
        if (idx == null || idx >= values.length) return null;
        String val = values[idx].trim();
        return val.isEmpty() ? null : val;
    }
}