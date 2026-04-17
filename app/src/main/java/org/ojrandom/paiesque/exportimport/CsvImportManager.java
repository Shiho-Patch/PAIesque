package org.ojrandom.paiesque.exportimport;

import android.content.ContentResolver;
import android.net.Uri;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.managers.PaiesqueDBManager;
import org.ojrandom.paiesque.data.healthconnect.HealthConnectHelper;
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
 * Imports CSV files exported by the app (DEVICES, HEART_RATE_SAMPLES, HRV_SAMPLES)
 * Single file picker - auto-detects table type from headers
 * Uses existing repositories for all database operations
 */
public class CsvImportManager {
    private static final String TAG = "CsvImportManager";

    // Expected columns for each table (case-insensitive comparison) - UPDATED names
    private static final Set<String> DEVICE_COLUMNS = new HashSet<>();
    private static final Set<String> HEART_RATES_COLUMNS = new HashSet<>();
    private static final Set<String> HRV_COLUMNS = new HashSet<>();

    static {
        // DEVICES table columns - only what we actually need for import
        DEVICE_COLUMNS.add("NAME");
        DEVICE_COLUMNS.add("MANUFACTURER");
        DEVICE_COLUMNS.add("MODEL");
        DEVICE_COLUMNS.add("TYPE");
        DEVICE_COLUMNS.add("PACKAGE_NAME");
        // IDENTIFIER intentionally removed - not needed for device identity
        // Old CSV files with IDENTIFIER will still work (extra columns are ignored)

        // HEART_RATE_SAMPLES table columns - only timestamp, device_id, heart_rate required
        HEART_RATES_COLUMNS.add("TIMESTAMP");
        HEART_RATES_COLUMNS.add("DEVICE_ID");
        HEART_RATES_COLUMNS.add("HEART_RATE");

        // HRV_SAMPLES table columns - only timestamp, device_id, hrv_value required
        HRV_COLUMNS.add("TIMESTAMP");
        HRV_COLUMNS.add("DEVICE_ID");
        HRV_COLUMNS.add("HRV_VALUE");
    }

    private final PaiesqueDBManager dbManager;
    private ImportListener listener;

    public interface ImportListener {
        void onProgress(String message);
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
                AppLogger.e(TAG, "Cannot open file - inputStream is null");
                if (listener != null) listener.onError("Cannot open file");
                return;
            }

            reader = new BufferedReader(new InputStreamReader(inputStream));

            // Read header line
            String headerLine = reader.readLine();
            if (headerLine == null) {
                AppLogger.e(TAG, "Empty CSV file - no header");
                if (listener != null) listener.onError("Empty CSV file");
                return;
            }

            AppLogger.d(TAG, "CSV header: " + headerLine);

            String[] headers = parseCsvLine(headerLine);
            if (headers.length == 0) {
                AppLogger.e(TAG, "Invalid CSV header - no columns");
                if (listener != null) listener.onError("Invalid CSV header");
                return;
            }

            AppLogger.d(TAG, "Headers found: " + headers.length + " columns");

            // Detect table type from headers
            String tableType = detectTableType(headers);
            if (tableType == null) {
                AppLogger.e(TAG, "Unknown CSV format - cannot match to DEVICES, HEART_RATE_SAMPLES, or HRV_SAMPLES");
                AppLogger.d(TAG, "Expected DEVICE columns: " + DEVICE_COLUMNS);
                AppLogger.d(TAG, "Expected HEART_RATE columns: " + HEART_RATES_COLUMNS);
                AppLogger.d(TAG, "Expected HRV columns: " + HRV_COLUMNS);
                if (listener != null) listener.onError("Unknown CSV format - cannot match to DEVICES, HEART_RATE_SAMPLES, or HRV_SAMPLES");
                return;
            }

            AppLogger.i(TAG, "Detected table type: " + tableType);

            // Import based on detected type
            int rowCount = 0;
            switch (tableType) {
                case "DEVICES":
                    rowCount = importDeviceTable(reader, headers);
                    break;
                case "HEART_RATE_SAMPLES":
                    rowCount = importHeartRatesTable(reader, headers);
                    break;
                case "HRV_SAMPLES":
                    rowCount = importHrvTable(reader, headers);
                    break;
            }

            AppLogger.i(TAG, "Import completed for " + tableType + ". Rows imported: " + rowCount);

            if (rowCount > 0) {
                // Clear timestamp tables to force recalculation
                resetTimestampTables();

                if (listener != null) {
                    listener.onSuccess(tableType, rowCount);
                }
            } else {
                AppLogger.w(TAG, "No valid rows found in file");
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

        AppLogger.d(TAG, "Detecting table type from headers: " + headerSet);

        // Check against each table's required columns
        if (headerSet.containsAll(DEVICE_COLUMNS)) {
            AppLogger.d(TAG, "Matched DEVICES table");
            return "DEVICES";
        } else if (headerSet.containsAll(HEART_RATES_COLUMNS)) {
            AppLogger.d(TAG, "Matched HEART_RATE_SAMPLES table");
            return "HEART_RATE_SAMPLES";
        } else if (headerSet.containsAll(HRV_COLUMNS)) {
            AppLogger.d(TAG, "Matched HRV_SAMPLES table");
            return "HRV_SAMPLES";
        }

        AppLogger.w(TAG, "No table type matched");
        return null;
    }

    /**
     * Import DEVICES table rows using DeviceRepository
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
        int skippedMissingFields = 0;
        String line;
        int lineNumber = 1; // Header is line 1

        while ((line = reader.readLine()) != null) {
            lineNumber++;
            if (line.trim().isEmpty()) continue;

            String[] values = parseCsvLine(line);
            if (values.length != headers.length) {
                AppLogger.w(TAG, "Row " + lineNumber + ": column count mismatch (expected " + headers.length + ", got " + values.length + ")");
                continue;
            }

            // Extract device data
            String manufacturer = getValue(values, columnIndex, "MANUFACTURER");
            String model = getValue(values, columnIndex, "MODEL");
            String name = getValue(values, columnIndex, "NAME");
            String typeStr = getValue(values, columnIndex, "TYPE");
            String packageName = getValue(values, columnIndex, "PACKAGE_NAME");

            // Validate required fields
            if (manufacturer == null || manufacturer.isEmpty() ||
                    model == null || model.isEmpty()) {
                AppLogger.w(TAG, "Row " + lineNumber + ": missing manufacturer or model");
                skippedMissingFields++;
                continue;
            }

            // Parse type (int)
            int type = 0;
            try {
                if (typeStr != null && !typeStr.isEmpty()) {
                    type = Integer.parseInt(typeStr);
                }
            } catch (NumberFormatException e) {
                AppLogger.w(TAG, "Row " + lineNumber + ": invalid TYPE value: " + typeStr);
            }

            // Check if device already exists by manufacturer and model
            Long existingId = deviceRepo.findDeviceByManufacturerAndModel(manufacturer, model);
            if (existingId != null) {
                skipped++;
                AppLogger.d(TAG, "Row " + lineNumber + ": device already exists - " + manufacturer + " " + model + " (ID: " + existingId + ")");
                continue;
            }

            // Insert new device
            HealthConnectHelper.HealthConnectDevice device =
                    new HealthConnectHelper.HealthConnectDevice(
                            packageName != null ? packageName : "",
                            manufacturer,
                            model,
                            type
                    );

            long newId = deviceRepo.insertDevice(device);
            inserted++;
            AppLogger.i(TAG, "Row " + lineNumber + ": inserted device - " + manufacturer + " " + model + " (ID: " + newId + ")");
        }

        AppLogger.i(TAG, "DEVICES import summary: " + inserted + " inserted, " + skipped + " skipped (existing), " +
                skippedMissingFields + " skipped (missing fields)");
        return inserted;
    }

    /**
     * Import HEART_RATE_SAMPLES table rows using HeartRateRepository
     * Only requires TIMESTAMP, DEVICE_ID, HEART_RATE - LOCAL_DATE and MINUTE_OF_DAY are calculated
     */
    private int importHeartRatesTable(BufferedReader reader, String[] headers) throws Exception {
        Map<String, Integer> columnIndex = mapHeaderIndices(headers);

        HeartRateRepository heartRateRepo = dbManager.getHeartRateRepository();
        if (heartRateRepo == null) {
            throw new Exception("HeartRateRepository not available");
        }

        // Group records by device ID
        Map<Long, List<Object[]>> deviceBatches = new HashMap<>();
        Map<Long, String> deviceNames = new HashMap<>();
        int validRows = 0;
        String line;

        while ((line = reader.readLine()) != null) {
            if (line.trim().isEmpty()) continue;

            String[] values = parseCsvLine(line);
            if (values.length != headers.length) continue;

            try {
                // Parse and validate required fields
                String timestampStr = getValue(values, columnIndex, "TIMESTAMP");
                String deviceIdStr = getValue(values, columnIndex, "DEVICE_ID");
                String heartRateStr = getValue(values, columnIndex, "HEART_RATE");

                if (timestampStr == null || deviceIdStr == null || heartRateStr == null) {
                    continue;
                }

                long timestamp = Long.parseLong(timestampStr);
                long deviceId = Long.parseLong(deviceIdStr);
                int heartRate = Integer.parseInt(heartRateStr);

                // Basic validation
                if (heartRate < 30 || heartRate > 250) continue;

                // LOCAL_DATE and MINUTE_OF_DAY will be calculated by the repository
                // Pass only timestamp, deviceId, heartRate
                Object[] record = new Object[]{timestamp, deviceId, heartRate};
                deviceBatches.computeIfAbsent(deviceId, k -> new ArrayList<>()).add(record);
                validRows++;

            } catch (NumberFormatException e) {
                // Skip invalid rows
                AppLogger.d(TAG, "Skipping invalid row: " + e.getMessage());
            }
        }

        if (deviceBatches.isEmpty()) return 0;

        // Report progress: starting device processing
        if (listener != null) {
            listener.onProgress("Processing " + deviceBatches.size() + " devices...");
        }

        int totalDevices = deviceBatches.size();
        int currentDevice = 0;
        int totalInserted = 0;

        // Process each device one by one for progress reporting
        for (Map.Entry<Long, List<Object[]>> entry : deviceBatches.entrySet()) {
            currentDevice++;

            if (listener != null) {
                listener.onProgress("Processing device " + currentDevice + "/" + totalDevices);
            }

            Map<Long, List<Object[]>> singleDeviceBatch = new HashMap<>();
            singleDeviceBatch.put(entry.getKey(), entry.getValue());

            totalInserted += heartRateRepo.processHeartRateBatches(singleDeviceBatch, deviceNames);
        }

        AppLogger.i(TAG, "HEART_RATE_SAMPLES import: " + totalInserted + " inserted from " + validRows + " valid rows");
        return totalInserted;
    }

    /**
     * Import HRV_SAMPLES table rows using HrvRepository
     * Only requires TIMESTAMP, DEVICE_ID, HRV_VALUE - LOCAL_DATE and MINUTE_OF_DAY are calculated
     */
    private int importHrvTable(BufferedReader reader, String[] headers) throws Exception {
        Map<String, Integer> columnIndex = mapHeaderIndices(headers);

        HrvRepository hrvRepo = dbManager.getHrvRepository();
        if (hrvRepo == null) {
            throw new Exception("HrvRepository not available");
        }

        // Group records by device ID
        Map<Long, List<Object[]>> deviceBatches = new HashMap<>();
        Map<Long, String> deviceNames = new HashMap<>();
        int validRows = 0;
        String line;

        while ((line = reader.readLine()) != null) {
            if (line.trim().isEmpty()) continue;

            String[] values = parseCsvLine(line);
            if (values.length != headers.length) continue;

            try {
                // Parse and validate required fields
                String timestampStr = getValue(values, columnIndex, "TIMESTAMP");
                String deviceIdStr = getValue(values, columnIndex, "DEVICE_ID");
                String hrvValueStr = getValue(values, columnIndex, "HRV_VALUE");

                if (timestampStr == null || deviceIdStr == null || hrvValueStr == null) {
                    continue;
                }

                long timestamp = Long.parseLong(timestampStr);
                long deviceId = Long.parseLong(deviceIdStr);
                int hrvValue = Integer.parseInt(hrvValueStr);

                // Basic validation
                if (hrvValue < 0 || hrvValue > 200) continue;

                // LOCAL_DATE and MINUTE_OF_DAY will be calculated by the repository
                // Pass only timestamp, deviceId, hrvValue
                Object[] record = new Object[]{timestamp, deviceId, hrvValue};
                deviceBatches.computeIfAbsent(deviceId, k -> new ArrayList<>()).add(record);
                validRows++;

            } catch (NumberFormatException e) {
                // Skip invalid rows
                AppLogger.d(TAG, "Skipping invalid row: " + e.getMessage());
            }
        }

        if (deviceBatches.isEmpty()) return 0;

        // Report progress: starting device processing
        if (listener != null) {
            listener.onProgress("Processing " + deviceBatches.size() + " devices...");
        }

        int totalDevices = deviceBatches.size();
        int currentDevice = 0;
        int totalInserted = 0;

        // Process each device one by one for progress reporting
        for (Map.Entry<Long, List<Object[]>> entry : deviceBatches.entrySet()) {
            currentDevice++;

            if (listener != null) {
                listener.onProgress("Processing device " + currentDevice + "/" + totalDevices);
            }

            Map<Long, List<Object[]>> singleDeviceBatch = new HashMap<>();
            singleDeviceBatch.put(entry.getKey(), entry.getValue());

            totalInserted += hrvRepo.processHrvBatches(singleDeviceBatch, deviceNames);
        }

        AppLogger.i(TAG, "HRV_SAMPLES import: " + totalInserted + " inserted from " + validRows + " valid rows");
        return totalInserted;
    }

    /**
     * Reset timestamp tables to force recalculation using unified timestamp table
     * Also reset Health Connect sync checkpoint to force full sync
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

        // Reset Health Connect sync checkpoint via database
        // This ensures that if the CSV contains older data than the last sync,
        // Health Connect will still pull all historical data on next sync
        try {
            dbManager.setSetting("health_connect_last_sync", "0",
                    AppConstants.SettingTypes.STRING, "general");
            AppLogger.d(TAG, "Reset Health Connect sync checkpoint to force full sync");
        } catch (Exception e) {
            AppLogger.e(TAG, "Failed to reset Health Connect sync checkpoint", e);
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