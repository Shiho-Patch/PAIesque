package org.ojrandom.paiesque.data.healthconnect;

import android.content.Context;

import androidx.health.connect.client.records.HeartRateRecord;

import org.ojrandom.paiesque.logging.AppLogger;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public class HealthConnectDataSource {
    private static final String TAG = "HealthConnectDataSource";
    private static final int DEFAULT_DAYS_TO_READ = 30;

    private final Context context;

    public HealthConnectDataSource(Context context) {
        this.context = context.getApplicationContext();
    }

    /**
     * Check if Health Connect is available
     */
    public boolean isHealthConnectAvailable() {
        return HealthConnectHelper.isHealthConnectAvailable(context);
    }

    /**
     * Get current permission status
     */
    public HealthConnectHelper.PermissionStatus getPermissionStatus() {
        try {
            CompletableFuture<HealthConnectHelper.PermissionStatus> future =
                    HealthConnectHelper.getPermissionStatus(context);
            return future.get(10, TimeUnit.SECONDS);  // ← This already does the .get() and returns the enum
        } catch (Exception e) {
            AppLogger.e(TAG, "Error getting permission status", e);
            return HealthConnectHelper.PermissionStatus.NOT_AVAILABLE;
        }
    }

    /**
     * Read ALL heart rate records from Health Connect (last 30 days, auto-recorded only)
     */
    public List<HeartRateRecord> readAllHeartRateRecords() {
        try {
            CompletableFuture<List<HeartRateRecord>> future =
                    HealthConnectHelper.readHeartRateRecords(context, DEFAULT_DAYS_TO_READ);
            return future.get(30, TimeUnit.SECONDS);
        } catch (ExecutionException | InterruptedException | TimeoutException e) {
            AppLogger.e(TAG, "Error reading heart rate records", e);
            return Collections.emptyList();
        }
    }

    /**
     * Read heart rate records from Health Connect for specific time range
     */
    public List<HeartRateRecord> readHeartRateRecords(int days) {
        try {
            CompletableFuture<List<HeartRateRecord>> future =
                    HealthConnectHelper.readHeartRateRecords(context, days);
            return future.get(30, TimeUnit.SECONDS);
        } catch (ExecutionException | InterruptedException | TimeoutException e) {
            AppLogger.e(TAG, "Error reading heart rate records", e);
            return Collections.emptyList();
        }
    }

    /**
     * Extract unique devices from heart rate records
     */
    public Map<String, HealthConnectHelper.HealthConnectDevice> extractDevicesFromRecords(
            List<HeartRateRecord> records) {
        return HealthConnectHelper.extractDevicesFromRecords(records);
    }

    /**
     * Prepare heart rate batches for database insertion
     */
    public Map<String, List<HealthConnectHelper.HeartRateSample>> prepareHeartRateBatches(
            List<HeartRateRecord> records,
            Map<String, HealthConnectHelper.HealthConnectDevice> deviceMap) {
        return HealthConnectHelper.prepareHeartRateBatches(records, deviceMap);
    }

    /**
     * Shutdown - no resources to clean up
     */
    public void shutdown() {
        // Nothing to clean up
        AppLogger.d(TAG, "HealthConnectDataSource shutdown");
    }
}