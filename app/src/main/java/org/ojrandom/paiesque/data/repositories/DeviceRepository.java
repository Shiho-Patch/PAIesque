package org.ojrandom.paiesque.data.repositories;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.data.healthconnect.HealthConnectHelper;
import org.ojrandom.paiesque.logging.AppLogger;

import java.util.HashMap;
import java.util.Map;

public class DeviceRepository {
    private static final String TAG = "DeviceRepository";
    private final SQLiteDatabase database;

    public DeviceRepository(SQLiteDatabase database) {
        this.database = database;
    }

    /**
     * Find device by manufacturer and model (case-sensitive exact match)
     * @param manufacturer Device manufacturer
     * @param model Device model
     * @return Device ID if found, null otherwise
     */
    public Long findDeviceByManufacturerAndModel(String manufacturer, String model) {
        String normalizedManufacturer = normalizeDeviceString(manufacturer);
        String normalizedModel = normalizeDeviceString(model);

        String sql = "SELECT " + AppConstants.Columns.ID +
                " FROM " + AppConstants.Database.TABLE_DEVICE +
                " WHERE " + AppConstants.Columns.MANUFACTURER + " = ? AND " +
                AppConstants.Columns.MODEL + " = ?";

        try (Cursor cursor = database.rawQuery(sql, new String[]{normalizedManufacturer, normalizedModel})) {
            if (cursor != null && cursor.moveToFirst()) {
                long deviceId = cursor.getLong(0);
                AppLogger.d(TAG, "Found existing device: " + normalizedManufacturer + " " + normalizedModel + " (ID: " + deviceId + ")");
                return deviceId;
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error finding device by manufacturer/model: " + manufacturer + "/" + model, e);
        }
        return null;
    }

    /**
     * Insert new device into database with complete metadata
     */
    public long insertDevice(HealthConnectHelper.HealthConnectDevice device) {
        String normalizedManufacturer = normalizeDeviceString(device.getManufacturer());
        String normalizedModel = normalizeDeviceString(device.getModel());

        // First, check if device already exists by manufacturer+model
        Long existingId = findDeviceByManufacturerAndModel(normalizedManufacturer, normalizedModel);
        if (existingId != null) {
            AppLogger.d(TAG, "Device already exists: " + normalizedManufacturer + " " + normalizedModel + " (ID: " + existingId + ")");
            return existingId;
        }

        // Name is the model name (or "Unknown")
        String name = normalizedModel;

        String sql = "INSERT INTO " + AppConstants.Database.TABLE_DEVICE + " (" +
                AppConstants.Columns.NAME + ", " +
                AppConstants.Columns.MANUFACTURER + ", " +
                AppConstants.Columns.MODEL + ", " +
                AppConstants.Columns.TYPE + ", " +
                AppConstants.Columns.PACKAGE_NAME +
                ") VALUES (?, ?, ?, ?, ?)";

        long newId = -1;
        try {
            SQLiteStatement stmt = database.compileStatement(sql);
            stmt.bindString(1, name);
            stmt.bindString(2, normalizedManufacturer);
            stmt.bindString(3, normalizedModel);
            stmt.bindLong(4, device.getType());
            stmt.bindString(5, device.getPackageName());

            newId = stmt.executeInsert();
            stmt.close();

            AppLogger.i(TAG, "Created new device: " + normalizedManufacturer + " " + normalizedModel + " (ID: " + newId + ")");

            // Reset merged device (-1) timestamps to ensure combined view includes new device
            TimestampRepository timestampRepo = new TimestampRepository(database);
            timestampRepo.resetAllForDevice(-1);
            AppLogger.d(TAG, "Reset merged device (-1) timestamps due to new device addition");

        } catch (Exception e) {
            AppLogger.e(TAG, "Error inserting device: " + normalizedManufacturer + " " + normalizedModel, e);
            throw new RuntimeException("Failed to insert device", e);
        }
        return newId;
    }

    /**
     * Get all devices from database
     * Returns map of "manufacturer|model" -> device ID (for compatibility with existing code)
     */
    public Map<String, Long> getAllDeviceIdentifiers() {
        Map<String, Long> deviceMap = new HashMap<>();
        String sql = "SELECT " + AppConstants.Columns.MANUFACTURER + ", " +
                AppConstants.Columns.MODEL + ", " +
                AppConstants.Columns.ID +
                " FROM " + AppConstants.Database.TABLE_DEVICE;

        try (Cursor cursor = database.rawQuery(sql, null)) {
            while (cursor.moveToNext()) {
                String manufacturer = cursor.getString(0);
                String model = cursor.getString(1);
                long id = cursor.getLong(2);

                if (manufacturer == null) manufacturer = "Unknown";
                if (model == null) model = "Unknown";

                String key = manufacturer + "|" + model;
                deviceMap.put(key, id);
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error loading device identifiers", e);
        }
        return deviceMap;
    }

    /**
     * Get mapping from Health Connect device to database device ID
     * Now uses manufacturer+model as key instead of identifier string
     */
    public Map<String, Long> getDeviceIdMapping(Map<String, HealthConnectHelper.HealthConnectDevice> healthConnectDevices) {
        Map<String, Long> deviceIdMap = new HashMap<>();

        for (HealthConnectHelper.HealthConnectDevice device : healthConnectDevices.values()) {
            String key = device.getManufacturer() + "|" + device.getModel();

            Long deviceId = findDeviceByManufacturerAndModel(device.getManufacturer(), device.getModel());
            if (deviceId == null) {
                deviceId = insertDevice(device);
            }
            if (deviceId != null) {
                deviceIdMap.put(key, deviceId);
            }
        }

        AppLogger.d(TAG, "Mapped " + deviceIdMap.size() + " devices to database IDs");
        return deviceIdMap;
    }

    /**
     * Get all device IDs with display names
     */
    public Map<Long, String> getAllDeviceDisplayNames() {
        Map<Long, String> deviceMap = new HashMap<>();
        String sql = "SELECT " + AppConstants.Columns.ID + ", " +
                AppConstants.Columns.NAME + ", " +
                AppConstants.Columns.MANUFACTURER + ", " +
                AppConstants.Columns.MODEL +
                " FROM " + AppConstants.Database.TABLE_DEVICE;

        try (Cursor cursor = database.rawQuery(sql, null)) {
            while (cursor.moveToNext()) {
                long id = cursor.getLong(0);
                String name = cursor.getString(1);
                String manufacturer = cursor.getString(2);
                String model = cursor.getString(3);

                String displayName;
                if (manufacturer == null) manufacturer = "Unknown";
                if (model == null) model = "Unknown";

                String normManufacturer = normalizeDeviceString(manufacturer);
                String normModel = normalizeDeviceString(model);

                if (normManufacturer.equals("Unknown") && normModel.equals("Unknown")) {
                    displayName = "Unknown";
                } else if (normManufacturer.equals("Unknown")) {
                    displayName = "Unknown " + normModel;
                } else if (normModel.equals("Unknown")) {
                    displayName = normManufacturer + " Unknown";
                } else {
                    displayName = normManufacturer + " " + normModel;
                }
                deviceMap.put(id, displayName);
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error loading device display names", e);
        }

        // Add merged device if there's at least one real device
        if (!deviceMap.isEmpty()) {
            deviceMap.put(-1L, "All Devices Combined");
        }

        return deviceMap;
    }

    /**
     * Normalize device string: trim and collapse multiple spaces
     */
    private String normalizeDeviceString(String s) {
        if (s == null) return "Unknown";
        return s.trim().replaceAll("\\s+", " ");
    }
}