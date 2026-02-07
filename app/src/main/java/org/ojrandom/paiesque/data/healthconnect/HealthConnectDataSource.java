package org.ojrandom.paiesque.data.healthconnect;

import android.content.Context;

import org.ojrandom.paiesque.logging.AppLogger;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import androidx.health.connect.client.records.HeartRateRecord;

/**
 * SIMPLE Health Connect wrapper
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

    public boolean isHeartRatePermissionGranted() {
        try {
            return HealthConnectHelper.hasHeartRatePermission(context)
                    .get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error checking permission", e);
            return false;
        }
    }

    public List<HeartRateRecord> readAllHeartRateRecords() {
        try {
            Instant endTime = Instant.now();
            Instant startTime = endTime.minusSeconds(90L * 24 * 60 * 60); // Last 90 days

            return HealthConnectHelper.readHeartRateRecords(context, startTime, endTime, 1000)
                    .get(60, TimeUnit.SECONDS);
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

    public boolean openHealthConnectApp() {
        return HealthConnectHelper.openHealthConnectForPermissions(context);
    }

    public void shutdown() {
        // Nothing to shutdown
    }
}