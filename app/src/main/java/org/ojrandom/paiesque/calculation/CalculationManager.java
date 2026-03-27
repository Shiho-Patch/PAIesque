package org.ojrandom.paiesque.calculation;

import org.ojrandom.paiesque.calculation.trimp.TrimpCalculator;
import org.ojrandom.paiesque.data.models.DailyHeartRates;
import org.ojrandom.paiesque.logging.PerformanceTracker;
import org.ojrandom.paiesque.managers.DataManager;
import org.ojrandom.paiesque.data.models.HrvReading;
import org.ojrandom.paiesque.logging.AppLogger;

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

        // Step 1: Load heart rates for TRIMP
        listener.onProgressUpdate(1, 7, "Loading heart rate data...");
        long stepStart = System.currentTimeMillis();
        Map<LocalDate, DailyHeartRates> dailyHeartRatesForTRIMP = dataManager.loadDailyHeartRatesForTRIMP(deviceId);
        long stepDuration = System.currentTimeMillis() - stepStart;
        perf.addMetric("loadHRMs", stepDuration);
        perf.addMetric("trimpDays", dailyHeartRatesForTRIMP.size());

        if (dailyHeartRatesForTRIMP != null && !dailyHeartRatesForTRIMP.isEmpty()) {
            hasHeartRateData = true;
            AppLogger.d(TAG, "New TRIMP data found, processing " + dailyHeartRatesForTRIMP.size() + " days");
        } else {
            AppLogger.d(TAG, "No new TRIMP data, skipping TRIMP calculation");
        }

        if (Thread.currentThread().isInterrupted()) return hasHeartRateData;

        // Step 2: Calculate daily TRIMP scores (only if new data exists)
        if (hasHeartRateData) {
            listener.onProgressUpdate(2, 7, "Calculating daily TRIMP scores...");
            stepStart = System.currentTimeMillis();
            Map<LocalDate, Map<Integer, TrimpCalculator.DailyTrimpResult>> dailyResults =
                    dataManager.calculateDailyTrimpOnly(dailyHeartRatesForTRIMP, deviceId);
            stepDuration = System.currentTimeMillis() - stepStart;
            perf.addMetric("dailyTrimpMs", stepDuration);

            // Step 3: Calculate training metrics (only if TRIMP was calculated)
            if (!dailyResults.isEmpty()) {
                listener.onProgressUpdate(3, 7, "Calculating EWMA, ACWR, and polarized scores...");
                stepStart = System.currentTimeMillis();
                dataManager.calculateTrainingMetrics(dailyResults, deviceId);
                stepDuration = System.currentTimeMillis() - stepStart;
                perf.addMetric("trainingMetricsMs", stepDuration);
            }
        } else {
            listener.onProgressUpdate(2, 7, "Skipping TRIMP calculation - no new heart rate data");
            listener.onProgressUpdate(3, 7, "Skipping training metrics - no new TRIMP data");
        }

        if (Thread.currentThread().isInterrupted()) return hasHeartRateData;

        // Step 4: Prepare for RHR
        listener.onProgressUpdate(4, 7, "Preparing data for RHR calculation...");

        if (Thread.currentThread().isInterrupted()) return hasHeartRateData;

        // Step 5: Calculate RHR (check for new data inside the method)
        listener.onProgressUpdate(5, 7, "Checking for new RHR data...");
        stepStart = System.currentTimeMillis();
        Map<LocalDate, DailyHeartRates> dailyHeartRatesForRHR = dataManager.loadDailyHeartRatesForRHR(deviceId);

        if (dailyHeartRatesForRHR != null && !dailyHeartRatesForRHR.isEmpty()) {
            AppLogger.d(TAG, "New RHR data found, processing " + dailyHeartRatesForRHR.size() + " days");
            listener.onProgressUpdate(5, 7, "Calculating and storing resting heart rates...");
            dataManager.calculateRHR(dailyHeartRatesForRHR, deviceId);
        } else {
            AppLogger.d(TAG, "No new RHR data, skipping RHR calculation");
            listener.onProgressUpdate(5, 7, "Skipping RHR calculation - no new heart rate data");
        }
        stepDuration = System.currentTimeMillis() - stepStart;
        perf.addMetric("rhrMs", stepDuration);

        if (Thread.currentThread().isInterrupted()) return hasHeartRateData;

        // Step 6: Calculate HRV (check for new data inside the method)
        listener.onProgressUpdate(6, 7, "Checking for new HRV data...");
        stepStart = System.currentTimeMillis();
        Map<LocalDate, List<HrvReading>> dailyHRVReadings = dataManager.loadDailyHRVReadingsForHRV(deviceId);

        if (dailyHRVReadings != null && !dailyHRVReadings.isEmpty()) {
            AppLogger.d(TAG, "New HRV data found, processing " + dailyHRVReadings.size() + " days");
            listener.onProgressUpdate(6, 7, "Calculating heart rate variability...");
            dataManager.calculateHRV(dailyHRVReadings, deviceId);
        } else {
            AppLogger.d(TAG, "No new HRV data, skipping HRV calculation");
            listener.onProgressUpdate(6, 7, "Skipping HRV calculation - no new HRV data");
        }
        stepDuration = System.currentTimeMillis() - stepStart;
        perf.addMetric("hrvMs", stepDuration);

        if (Thread.currentThread().isInterrupted()) return hasHeartRateData;

        // Step 7: Storage complete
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