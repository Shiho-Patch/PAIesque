package org.ojrandom.paiesque.calculation;

import org.ojrandom.paiesque.data.models.DailyHeartRates;
import org.ojrandom.paiesque.logging.PerformanceTracker;
import org.ojrandom.paiesque.managers.DataManager;
import org.ojrandom.paiesque.data.models.HrvReading;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.calculation.recovery.models.RhrResult;
import org.ojrandom.paiesque.calculation.recovery.models.HrvResult;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

public class CalculationManager {
    private static final String TAG = "CalculationManager";

    // STATIC flag to track running state across Activity instances
    private static final AtomicBoolean isCalculationRunningStatic = new AtomicBoolean(false);

    private final DataManager dataManager;
    private final ExecutorService executor;
    private Future<?> currentCalculationFuture;

    public CalculationManager(DataManager dataManager) {
        this.dataManager = dataManager;
        this.executor = Executors.newSingleThreadExecutor();
    }

    /**
     * Check if a calculation is currently running (across all instances)
     */
    public static boolean isCalculationRunning() {
        return isCalculationRunningStatic.get();
    }

    public void calculateAll(CalculationProgressListener listener,
                             int deviceId, String deviceName) {
        // Check static flag first - prevents concurrent calculations across Activity instances
        if (isCalculationRunningStatic.get()) {
            listener.onError("Calculation already in progress");
            return;
        }

        // Set static flag immediately
        if (!isCalculationRunningStatic.compareAndSet(false, true)) {
            listener.onError("Calculation already in progress");
            return;
        }

        stopCalculation();

        currentCalculationFuture = executor.submit(() -> {
            Boolean hasHeartRateData = null;
            try {
                hasHeartRateData = performCalculationsWithProgress(listener, deviceId, deviceName);

                if (!Thread.currentThread().isInterrupted()) {
                    listener.onAllCalculationsComplete(hasHeartRateData);
                }
            } catch (Exception e) {
                if (!Thread.currentThread().isInterrupted()) {
                    listener.onError("Calculation failed: " + e.getMessage());
                }
            } finally {
                // Clear static flag when calculation finishes
                isCalculationRunningStatic.set(false);
            }
        });
    }

    private Boolean performCalculationsWithProgress(CalculationProgressListener listener,
                                                    int deviceId, String deviceName) {
        PerformanceTracker perf = new PerformanceTracker(TAG, "Full calculation for " + deviceName);
        perf.addMetric("deviceId", deviceId);

        boolean hasHeartRateData = false;

        AppLogger.i(TAG, "Starting TRIMP, RHR and HRV calculations for " + deviceName);

        // Step 1: Calculate TRIMP (streaming internally)
        listener.onProgressUpdate(1, 7, "Loading heart rate data...");
        long stepStart = System.currentTimeMillis();
        dataManager.calculateTRIMP(deviceId, deviceName, listener);
        long stepDuration = System.currentTimeMillis() - stepStart;
        perf.addMetric("trimpAndMetricsMs", stepDuration);

        if (Thread.currentThread().isInterrupted()) return hasHeartRateData;

        // Step 2: Calculate RHR (streaming internally)
        listener.onProgressUpdate(4, 7, "Preparing data for RHR calculation...");

        if (Thread.currentThread().isInterrupted()) return hasHeartRateData;

        listener.onProgressUpdate(5, 7, "Checking for new RHR data...");
        stepStart = System.currentTimeMillis();
        RhrResult rhrResult = dataManager.calculateRHR(deviceId, listener);
        stepDuration = System.currentTimeMillis() - stepStart;
        perf.addMetric("rhrMs", stepDuration);

        if (rhrResult != null) {
            hasHeartRateData = true;
            AppLogger.d(TAG, "RHR calculation completed");
        } else {
            AppLogger.d(TAG, "No new RHR data, skipping RHR calculation");
        }

        if (Thread.currentThread().isInterrupted()) return hasHeartRateData;

        // Step 3: Calculate HRV (streaming internally)
        listener.onProgressUpdate(6, 7, "Checking for new HRV data...");
        stepStart = System.currentTimeMillis();
        HrvResult hrvResult = dataManager.calculateHRV(deviceId, listener);
        stepDuration = System.currentTimeMillis() - stepStart;
        perf.addMetric("hrvMs", stepDuration);

        if (hrvResult != null) {
            hasHeartRateData = true;
            AppLogger.d(TAG, "HRV calculation completed");
        } else {
            AppLogger.d(TAG, "No new HRV data, skipping HRV calculation");
        }

        if (Thread.currentThread().isInterrupted()) return hasHeartRateData;

        // Step 4: Storage complete
        listener.onProgressUpdate(7, 7, "Saving data complete");

        perf.addMetric("hasData", hasHeartRateData);
        perf.stop();

        AppLogger.i(TAG, "All calculations finished successfully");

        return hasHeartRateData;
    }

    public void stopCalculation() {
        if (currentCalculationFuture != null && !currentCalculationFuture.isDone()) {
            currentCalculationFuture.cancel(true);
        }
    }

    public void shutdown() {
        stopCalculation();
        if (executor != null) {
            executor.shutdownNow();
        }
    }
}