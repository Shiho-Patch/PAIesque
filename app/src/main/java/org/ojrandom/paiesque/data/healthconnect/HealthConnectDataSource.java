package org.ojrandom.paiesque.data.healthconnect;

import android.content.Context;

import androidx.health.connect.client.records.HeartRateRecord;
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord;

import org.ojrandom.paiesque.logging.AppLogger;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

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
            return future.get();
        } catch (Exception e) {
            AppLogger.e(TAG, "Error getting permission status", e);
            return HealthConnectHelper.PermissionStatus.NOT_AVAILABLE;
        }
    }

    // ==================== STREAMING METHODS ====================

    /**
     * Stream ALL heart rate records from Health Connect
     */
    public void streamAllHeartRateRecords(HealthConnectHelper.PageCallback<HeartRateRecord> callback) {
        streamHeartRateRecords(ALL_DATA, callback);
    }

    /**
     * Stream heart rate records from Health Connect for specific time range
     */
    public void streamHeartRateRecords(int days, HealthConnectHelper.PageCallback<HeartRateRecord> callback) {
        HealthConnectHelper.streamHeartRateRecords(context, days, callback);
    }

    /**
     * Stream heart rate records from Health Connect (last 30 days)
     */
    public void streamHeartRateRecords(HealthConnectHelper.PageCallback<HeartRateRecord> callback) {
        streamHeartRateRecords(DEFAULT_DAYS_TO_READ, callback);
    }

    /**
     * Stream heart rate records from Health Connect since a specific timestamp
     */
    public void streamHeartRateRecordsSince(long sinceTimestamp, HealthConnectHelper.PageCallback<HeartRateRecord> callback) {
        HealthConnectHelper.streamHeartRateRecordsSince(context, sinceTimestamp, callback);
    }

    /**
     * Stream ALL HRV records from Health Connect
     */
    public void streamAllHrvRecords(HealthConnectHelper.PageCallback<HeartRateVariabilityRmssdRecord> callback) {
        streamHrvRecords(ALL_DATA, callback);
    }

    /**
     * Stream HRV records from Health Connect for specific time range
     */
    public void streamHrvRecords(int days, HealthConnectHelper.PageCallback<HeartRateVariabilityRmssdRecord> callback) {
        HealthConnectHelper.streamHrvRecords(context, days, callback);
    }

    /**
     * Stream HRV records from Health Connect (last 30 days)
     */
    public void streamHrvRecords(HealthConnectHelper.PageCallback<HeartRateVariabilityRmssdRecord> callback) {
        streamHrvRecords(DEFAULT_DAYS_TO_READ, callback);
    }

    /**
     * Stream HRV records from Health Connect since a specific timestamp
     */
    public void streamHrvRecordsSince(long sinceTimestamp, HealthConnectHelper.PageCallback<HeartRateVariabilityRmssdRecord> callback) {
        HealthConnectHelper.streamHrvRecordsSince(context, sinceTimestamp, callback);
    }

    // ==================== DEVICE EXTRACTION ====================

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

    // ==================== BATCH PREPARATION ====================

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
        AppLogger.d(TAG, "HealthConnectDataSource shutdown");
    }
}