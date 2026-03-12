package org.ojrandom.paiesque.data.healthconnect;

import android.content.Context;

import androidx.health.connect.client.records.HeartRateRecord;
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord;

import org.ojrandom.paiesque.logging.AppLogger;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public class HealthConnectDataSource {
    private static final String TAG = "HealthConnectDataSource";
    private static final int DEFAULT_DAYS_TO_READ = 30;
    private static final int ALL_DATA = 0; // Special value for history permission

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
            return future.get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error getting permission status", e);
            return HealthConnectHelper.PermissionStatus.NOT_AVAILABLE;
        }
    }

    /**
     * Read ALL heart rate records from Health Connect (using history permission if granted)
     */
    public List<HeartRateRecord> readAllHeartRateRecords() {
        return readHeartRateRecords(ALL_DATA);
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
            AppLogger.d(TAG, "Error reading heart rate records: " + e.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * Read heart rate records from Health Connect (last 30 days)
     */
    public List<HeartRateRecord> readHeartRateRecords() {
        return readHeartRateRecords(DEFAULT_DAYS_TO_READ);
    }

    /**
     * Read ALL HRV records from Health Connect (using history permission if granted)
     */
    public List<HeartRateVariabilityRmssdRecord> readAllHrvRecords() {
        return readHrvRecords(ALL_DATA);
    }

    /**
     * Read HRV records from Health Connect for specific time range
     */
    public List<HeartRateVariabilityRmssdRecord> readHrvRecords(int days) {
        try {
            CompletableFuture<List<HeartRateVariabilityRmssdRecord>> future =
                    HealthConnectHelper.readHrvRecords(context, days);
            return future.get(30, TimeUnit.SECONDS);
        } catch (ExecutionException | InterruptedException | TimeoutException e) {
            AppLogger.d(TAG, "Error reading HRV records: " + e.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * Read HRV records from Health Connect (last 30 days)
     */
    public List<HeartRateVariabilityRmssdRecord> readHrvRecords() {
        return readHrvRecords(DEFAULT_DAYS_TO_READ);
    }

    /**
     * Read heart rate records from Health Connect since a specific timestamp
     */
    public List<HeartRateRecord> readHeartRateRecordsSince(long sinceTimestamp) {
        try {
            CompletableFuture<List<HeartRateRecord>> future =
                    HealthConnectHelper.readHeartRateRecordsSince(context, sinceTimestamp);
            return future.get(30, TimeUnit.SECONDS);
        } catch (ExecutionException | InterruptedException | TimeoutException e) {
            AppLogger.d(TAG, "Error reading heart rate records since " + sinceTimestamp + ": " + e.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * Read HRV records from Health Connect since a specific timestamp
     */
    public List<HeartRateVariabilityRmssdRecord> readHrvRecordsSince(long sinceTimestamp) {
        try {
            CompletableFuture<List<HeartRateVariabilityRmssdRecord>> future =
                    HealthConnectHelper.readHrvRecordsSince(context, sinceTimestamp);
            return future.get(30, TimeUnit.SECONDS);
        } catch (ExecutionException | InterruptedException | TimeoutException e) {
            AppLogger.d(TAG, "Error reading HRV records since " + sinceTimestamp + ": " + e.getMessage());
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
     * Extract unique devices from HRV records
     */
    public Map<String, HealthConnectHelper.HealthConnectDevice> extractDevicesFromHrvRecords(
            List<HeartRateVariabilityRmssdRecord> records) {
        return HealthConnectHelper.extractDevicesFromHrvRecords(records);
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
     * Prepare HRV batches for database insertion
     */
    public Map<String, List<HealthConnectHelper.HrvSample>> prepareHrvBatches(
            List<HeartRateVariabilityRmssdRecord> records,
            Map<String, HealthConnectHelper.HealthConnectDevice> deviceMap) {
        return HealthConnectHelper.prepareHrvBatches(records, deviceMap);
    }

    /**
     * Shutdown - no resources to clean up
     */
    public void shutdown() {
        // Nothing to clean up
        AppLogger.d(TAG, "HealthConnectDataSource shutdown");
    }
}