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
     * Normalize device strings by trimming and collapsing multiple spaces
     */
    private String normalizeDeviceString(String s) {
        if (s == null) return "Unknown";
        return s.trim().replaceAll("\\s+", " ");
    }

    /**
     * Find device by identifier (UNIQUE constraint)
     */
    public Long findDeviceByIdentifier(String identifier) {
        // Normalize the search identifier for consistency
        String normalizedIdentifier = identifier;
        if (identifier != null && identifier.contains("|")) {
            String[] parts = identifier.split("\\|");
            if (parts.length >= 2) {
                String normalizedManufacturer = normalizeDeviceString(parts[0]);
                String normalizedModel = normalizeDeviceString(parts[1]);
                String type = parts.length >= 3 ? parts[2] : "0";
                normalizedIdentifier = normalizedManufacturer + "|" + normalizedModel + "|" + type;
            }
        }

        String sql = "SELECT " + AppConstants.Columns.ID +
                " FROM " + AppConstants.Database.TABLE_DEVICE +
                " WHERE " + AppConstants.Columns.IDENTIFIER + " = ?";

        try (Cursor cursor = database.rawQuery(sql, new String[]{normalizedIdentifier})) {
            if (cursor != null && cursor.moveToFirst()) {
                return cursor.getLong(0);
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error finding device by identifier: " + normalizedIdentifier, e);
        }
        return null;
    }

    /**
     * Insert new device into database with complete metadata
     * When a new device is added, reset merged device (-1) timestamps
     * to ensure all data is included in combined view
     */
    public long insertDevice(HealthConnectHelper.HealthConnectDevice device) {
        // Name is always the model name (or "Unknown")
        String name = device.getModel();

        String sql = "INSERT INTO " + AppConstants.Database.TABLE_DEVICE + " (" +
                AppConstants.Columns.NAME + ", " +
                AppConstants.Columns.MANUFACTURER + ", " +
                AppConstants.Columns.MODEL + ", " +
                AppConstants.Columns.TYPE + ", " +
                AppConstants.Columns.PACKAGE_NAME + ", " +
                AppConstants.Columns.IDENTIFIER +
                ") VALUES (?, ?, ?, ?, ?, ?)";

        long newId = -1;
        try {
            SQLiteStatement stmt = database.compileStatement(sql);
            stmt.bindString(1, name);
            stmt.bindString(2, device.getManufacturer());
            stmt.bindString(3, device.getModel());
            stmt.bindLong(4, device.getType());
            stmt.bindString(5, device.getPackageName());
            stmt.bindString(6, device.getIdentifier());

            newId = stmt.executeInsert();
            stmt.close();

            AppLogger.d(TAG, "Created new device: " + name + " (ID: " + newId + ")");

            // NEW: After successful insert, reset merged device (-1) timestamps
            // This ensures the combined view includes all data from the new device
            TimestampRepository timestampRepo = new TimestampRepository(database);
            timestampRepo.resetAllForDevice(-1);  // Reset all calculation types for merged device
            AppLogger.d(TAG, "Reset merged device (-1) timestamps due to new device addition");

        } catch (Exception e) {
            AppLogger.e(TAG, "Error inserting device: " + name, e);
            throw new RuntimeException("Failed to insert device", e);
        }
        return newId;
    }

    /**
     * Get all devices from database
     */
    public Map<String, Long> getAllDeviceIdentifiers() {
        Map<String, Long> deviceMap = new HashMap<>();
        String sql = "SELECT " + AppConstants.Columns.IDENTIFIER + ", " +
                AppConstants.Columns.ID +
                " FROM " + AppConstants.Database.TABLE_DEVICE;

        try (Cursor cursor = database.rawQuery(sql, null)) {
            while (cursor.moveToNext()) {
                String identifier = cursor.getString(0);
                long id = cursor.getLong(1);
                deviceMap.put(identifier, id);
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error loading device identifiers", e);
        }
        return deviceMap;
    }

    /**
     * Get mapping from Health Connect identifier to database device ID
     */
    public Map<String, Long> getDeviceIdMapping(Map<String, HealthConnectHelper.HealthConnectDevice> healthConnectDevices) {
        Map<String, Long> deviceIdMap = new HashMap<>();

        for (HealthConnectHelper.HealthConnectDevice device : healthConnectDevices.values()) {
            Long deviceId = findDeviceByIdentifier(device.getIdentifier());
            if (deviceId == null) {
                deviceId = insertDevice(device);
            }
            if (deviceId != null) {
                deviceIdMap.put(device.getIdentifier(), deviceId);
            }
        }

        AppLogger.d(TAG, "Mapped " + deviceIdMap.size() + " devices to database IDs");
        return deviceIdMap;
    }

    /**
     * Get all device IDs (including the merged device -1 if it has data)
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
                if (manufacturer.equals("Unknown") && model.equals("Unknown")) {
                    displayName = "Unknown";
                } else if (manufacturer.equals("Unknown")) {
                    displayName = "Unknown " + model;
                } else if (model.equals("Unknown")) {
                    displayName = manufacturer + " Unknown";
                } else {
                    displayName = manufacturer + " " + model;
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
}