// DeviceRepository.java
package org.ojrandom.paiesque.data.repositories;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.util.Log;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.data.GadgetbridgeSyncSource;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class DeviceRepository {
    private static final String TAG = "DeviceRepository";
    private final SQLiteDatabase database;

    public DeviceRepository(SQLiteDatabase database) {
        this.database = database;
    }

    public Map<String, Long> getDeviceIdMap(GadgetbridgeSyncSource sourceDbHelper) {
        Map<String, Long> deviceMap = new HashMap<>();
        Map<String, String> sourceDeviceIdentifiers = new HashMap<>();

        try {
            // Read all devices from source database (gadgetbridge.de)
            List<Map<String, String>> sourceDevices = sourceDbHelper.readDataFromTable(
                    AppConstants.Database.TABLE_DEVICE,
                    new String[]{AppConstants.Columns.ID, AppConstants.Columns.IDENTIFIER},
                    null, null);

            // Build lookup: source_device_id -> identifier
            for (Map<String, String> device : sourceDevices) {
                String sourceId = device.get(AppConstants.Columns.ID);
                String identifier = device.get(AppConstants.Columns.IDENTIFIER);
                if (sourceId != null && identifier != null) {
                    sourceDeviceIdentifiers.put(sourceId, identifier);
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Error reading source device identifiers", e);
        }

        // Read all devices from target database (paiesque.db)
        String targetSql = "SELECT " + AppConstants.Columns.ID + ", " +
                AppConstants.Columns.IDENTIFIER +
                " FROM " + AppConstants.Database.TABLE_DEVICE;

        try (Cursor cursor = database.rawQuery(targetSql, null)) {
            while (cursor.moveToNext()) {
                long targetDeviceId = cursor.getLong(0);
                String targetIdentifier = cursor.getString(1);

                // Find matching source device by identifier and create mapping
                for (Map.Entry<String, String> entry : sourceDeviceIdentifiers.entrySet()) {
                    if (targetIdentifier.equals(entry.getValue())) {
                        String sourceDeviceId = entry.getKey();
                        deviceMap.put(sourceDeviceId, targetDeviceId);
                        break;
                    }
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Error creating device ID map", e);
        }

        Log.d(TAG, "Created device ID map with " + deviceMap.size() + " entries");
        return deviceMap;
    }
}