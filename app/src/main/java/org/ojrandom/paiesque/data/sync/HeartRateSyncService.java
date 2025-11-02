// HeartRateSyncService.java
package org.ojrandom.paiesque.data.sync;

import android.database.Cursor;
import android.util.Log;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.data.DatabaseHelper;
import org.ojrandom.paiesque.data.SyncCheckpointManager;
import org.ojrandom.paiesque.data.repositories.HeartRateRepository;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
public class HeartRateSyncService {
    private static final String TAG = "HeartRateSyncService";
    private static final int BATCH_SIZE = 1000;

    private final DatabaseHelper sourceDbHelper;
    private final HeartRateRepository heartRateRepository;
    private final SyncCheckpointManager checkpointManager;
    private final ExecutorService executorService;

    public HeartRateSyncService(DatabaseHelper sourceDbHelper,
                                HeartRateRepository heartRateRepository,
                                SyncCheckpointManager checkpointManager,
                                ExecutorService executorService) {
        this.sourceDbHelper = sourceDbHelper;
        this.heartRateRepository = heartRateRepository;
        this.checkpointManager = checkpointManager;
        this.executorService = executorService;
    }

    public void syncAllHeartRateTablesOptimized(Map<String, Long> deviceMap) {
        Log.d(TAG, "Starting optimized heart rate sync from all tables");
        Map<String, String[]> manufacturerTables = AppConstants.Manufacturers.getHeartRateTables();

        List<CompletableFuture<Void>> futures = new ArrayList<>();
        for (Map.Entry<String, String[]> entry : manufacturerTables.entrySet()) {
            String manufacturer = entry.getKey();
            for (String tableName : entry.getValue()) {
                CompletableFuture<Void> future = CompletableFuture.runAsync(() -> {
                    syncHeartRateTableStreaming(tableName, deviceMap, manufacturer);
                }, executorService);
                futures.add(future);
            }
        }

        // Wait for all to complete
        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();
        Log.d(TAG, "All heart rate table syncs completed");
    }

    private void syncHeartRateTableStreaming(String sourceTableName, Map<String, Long> deviceMap, String manufacturer) {
        Log.d(TAG, "Streaming sync from " + manufacturer + " table: " + sourceTableName);

        // SIMPLIFICATION: Use single global timestamp for all tables
        long globalLastTimestamp = checkpointManager.getGlobalLastSyncTimestamp();
        Log.d(TAG, "Global last sync timestamp: " + globalLastTimestamp);

        // Track the maximum timestamp we see in this sync
        long maxTimestampInThisSync = globalLastTimestamp;

        String query = buildQueryForTable(sourceTableName, globalLastTimestamp);
        String[] selectionArgs = {String.valueOf(globalLastTimestamp)};

        Map<Long, List<Object[]>> deviceBatches = new HashMap<>();
        int totalProcessed = 0;
        int totalSynced = 0;

        try (Cursor cursor = sourceDbHelper.getDatabase().rawQuery(query, selectionArgs)) {
            if (cursor == null) {
                Log.w(TAG, "Null cursor for table: " + sourceTableName);
                return;
            }

            while (cursor.moveToNext()) {
                long timestamp = cursor.getLong(0);
                Long targetDeviceId;

                if ("HUAWEI_WORKOUT_DATA_SAMPLE".equals(sourceTableName)) {
                    // For workout tables, we need to map workout ID to device
                    long workoutId = cursor.getLong(1);
                    targetDeviceId = mapWorkoutToDevice(workoutId, deviceMap);
                    if (targetDeviceId == null) {
                        Log.w(TAG, "No device mapping found for WORKOUT_ID: " + workoutId);
                        continue;
                    }
                } else {
                    // For regular tables, map source device ID to target device ID
                    String sourceDeviceId = String.valueOf(cursor.getLong(1));
                    targetDeviceId = deviceMap.get(sourceDeviceId);
                    if (targetDeviceId == null) continue;
                }

                int heartRate = cursor.getInt(2);

                // Apply corrections and validation
                int correctedHr = correctHeartRate(heartRate);
                if (!isValidHeartRate(correctedHr)) continue;

                // Update max timestamp
                if (timestamp > maxTimestampInThisSync) {
                    maxTimestampInThisSync = timestamp;
                }

                // Add to batch
                deviceBatches.computeIfAbsent(targetDeviceId, k -> new ArrayList<>())
                        .add(new Object[]{timestamp, targetDeviceId, correctedHr});

                // Process batch when full
                if (deviceBatches.values().stream().mapToInt(List::size).sum() >= BATCH_SIZE) {
                    totalSynced += heartRateRepository.processHeartRateBatches(deviceBatches);
                    deviceBatches.clear();
                }

                totalProcessed++;
                if (totalProcessed % 10000 == 0) {
                    Log.i(TAG, "Processed " + totalProcessed + " records from " + sourceTableName);
                }
            }

            // Process final batch
            if (!deviceBatches.isEmpty()) {
                totalSynced += heartRateRepository.processHeartRateBatches(deviceBatches);
            }

            // Update global checkpoint if we found newer data
            if (maxTimestampInThisSync > globalLastTimestamp) {
                checkpointManager.updateGlobalSyncTimestamp(maxTimestampInThisSync);
                Log.d(TAG, "Updated global sync timestamp to: " + maxTimestampInThisSync);
            }

        } catch (Exception e) {
            Log.e(TAG, "Error in streaming sync for table: " + sourceTableName, e);
        }

        Log.i(TAG, String.format(
                "Sync completed for %s: %d processed, %d synced",
                sourceTableName, totalProcessed, totalSynced
        ));
    }

    // Simplified workout mapping - no need for complex checkpoint tracking
    private Long mapWorkoutToDevice(long workoutId, Map<String, Long> deviceMap) {
        try {
            // Query to get the device identifier for this workout
            String query = "SELECT w.DEVICE_ID FROM HUAWEI_WORKOUT_SUMMARY_SAMPLE w " +
                    "WHERE w.WORKOUT_ID = ?";

            try (Cursor cursor = sourceDbHelper.getDatabase().rawQuery(query, new String[]{String.valueOf(workoutId)})) {
                if (cursor.moveToFirst()) {
                    String sourceDeviceId = String.valueOf(cursor.getLong(0));
                    return deviceMap.get(sourceDeviceId);
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Error mapping workout to device: " + workoutId, e);
        }
        return null;
    }

    private String buildQueryForTable(String tableName, long globalLastTimestamp) {
        switch (tableName) {
            case "HUAWEI_WORKOUT_DATA_SAMPLE":
                return "SELECT " +
                        AppConstants.Columns.TIMESTAMP + ", " +
                        "WORKOUT_ID, " +
                        AppConstants.Columns.HEART_RATE +
                        " FROM " + tableName +
                        " WHERE " + AppConstants.Columns.TIMESTAMP + " > ?" +
                        " ORDER BY " + AppConstants.Columns.TIMESTAMP;

            default:
                return "SELECT " +
                        AppConstants.Columns.TIMESTAMP + ", " +
                        "DEVICE_ID, " +
                        AppConstants.Columns.HEART_RATE +
                        " FROM " + tableName +
                        " WHERE " + AppConstants.Columns.TIMESTAMP + " > ?" +
                        " ORDER BY " + AppConstants.Columns.TIMESTAMP;
        }
    }

    private int correctHeartRate(int heartRate) {
        if (heartRate < 0) {
            int corrected = heartRate + 256;
            return (corrected >= 128 && corrected <= 255) ? corrected : heartRate;
        }
        return heartRate;
    }

    private boolean isValidHeartRate(int heartRate) {
        return heartRate >= 30 && heartRate <= 220;
    }
}