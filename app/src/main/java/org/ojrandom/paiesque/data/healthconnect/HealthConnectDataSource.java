package org.ojrandom.paiesque.data.healthconnect;

import android.content.Context;

import org.ojrandom.paiesque.logging.AppLogger;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import androidx.health.connect.client.HealthConnectClient;
import androidx.health.connect.client.records.HeartRateRecord;

/**
 * SIMPLE Java wrapper for Kotlin Health Connect methods
 * UPDATED to match new HealthConnectHelper methods
 */
public class HealthConnectDataSource {
    private static final String TAG = "HealthConnectDataSource";
    private final Context context;

    public HealthConnectDataSource(Context context) {
        this.context = context.getApplicationContext();
    }

    public boolean isHealthConnectAvailable() {
        return HealthConnectHelper.isHealthConnectAvailable(context);
    }

    // UPDATED: Use new permission status method
    public CompletableFuture<HealthConnectHelper.PermissionStatus> getPermissionStatus() {
        return HealthConnectHelper.getPermissionStatus(context);
    }

    // UPDATED: Check if permissions are already granted
    public CompletableFuture<Boolean> checkHeartRatePermission() {
        return CompletableFuture.supplyAsync(() -> {
            try {
                HealthConnectHelper.PermissionStatus status =
                        HealthConnectHelper.getPermissionStatus(context).get(5, TimeUnit.SECONDS);
                return status != HealthConnectHelper.PermissionStatus.NOT_GRANTED;
            } catch (Exception e) {
                AppLogger.e(TAG, "Error checking heart rate permission", e);
                return false;
            }
        });
    }

    public List<HeartRateRecord> readAllHeartRateRecords() {
        try {
            Instant endTime = Instant.now();
            Instant startTime = endTime.minusSeconds(90L * 24 * 60 * 60); // Last 90 days

            // Use sync version instead of async
            return HealthConnectHelper.readHeartRateRecordsSync(context, startTime, endTime);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error reading heart rate records", e);
            throw new RuntimeException("Failed to read heart rate data: " + e.getMessage(), e);
        }
    }

    public Map<String, HealthConnectHelper.DeviceInfo> extractDevicesFromRecords(List<HeartRateRecord> records) {
        try {
            return HealthConnectHelper.extractDevicesFromRecords(records);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error extracting devices", e);
            return Map.of();
        }
    }

    public Map<String, List<Object[]>> prepareHeartRateBatches(
            List<HeartRateRecord> records,
            Map<String, HealthConnectHelper.DeviceInfo> deviceMap) {

        try {
            Map<String, List<HealthConnectHelper.HeartRateSample>> samples =
                    HealthConnectHelper.prepareHeartRateBatches(records, deviceMap);

            Map<String, List<Object[]>> result = new java.util.HashMap<>();

            for (Map.Entry<String, List<HealthConnectHelper.HeartRateSample>> entry : samples.entrySet()) {
                List<Object[]> batch = new java.util.ArrayList<>();
                for (HealthConnectHelper.HeartRateSample sample : entry.getValue()) {
                    batch.add(new Object[]{
                            sample.getTimestamp(),
                            0L,
                            sample.getHeartRate(),
                            0,
                            0
                    });
                }
                result.put(entry.getKey(), batch);
            }

            return result;
        } catch (Exception e) {
            AppLogger.e(TAG, "Error preparing batches", e);
            return Map.of();
        }
    }

    // REMOVED: This method is no longer needed - permissions are handled by HealthConnectHelper
    // public CompletableFuture<android.content.Intent> requestHealthConnectPermissions() {
    // }

    // NEW: Get required permissions for display
    public Set<String> getRequiredWritePermissions() {
        return HealthConnectHelper.getRequiredWritePermissions();
    }

    public Set<String> getRequiredReadPermissions() {
        return HealthConnectHelper.getRequiredReadPermissions();
    }

    // NEW: Get HealthConnectClient instance
    public HealthConnectClient getHealthConnectClient() {
        return HealthConnectHelper.getHealthConnectClient(context);
    }

    // NEW: Test methods for HealthConnectTestActivity
    public CompletableFuture<Boolean> testWriteHeartRate() {
        return HealthConnectHelper.testWriteHeartRate(context);
    }

    public CompletableFuture<List<HeartRateRecord>> testReadHeartRate() {
        return HealthConnectHelper.testReadHeartRate(context);
    }

    public void shutdown() {
        AppLogger.d(TAG, "HealthConnectDataSource shutdown");
    }
}