package org.ojrandom.paiesque.calculation;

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
    private final DataManager dataManager;
    private final ExecutorService executor;
    private final AtomicBoolean isCalculationRunning;
    private Future<?> currentCalculationFuture;

    public CalculationManager(DataManager dataManager) {
        this.dataManager = dataManager;
        this.executor = Executors.newSingleThreadExecutor();
        this.isCalculationRunning = new AtomicBoolean(false);
    }

    public void calculateAll(CalculationProgressListener listener,
                             int deviceId, String deviceName) {
        synchronized (isCalculationRunning) {
            if (isCalculationRunning.get()) {
                listener.onError("Calculation already in progress");
                return;
            }
            isCalculationRunning.set(true);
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
                isCalculationRunning.set(false);
            }
        });
    }

    private Boolean performCalculationsWithProgress(CalculationProgressListener listener,
                                                    int deviceId, String deviceName) {
        PerformanceTracker perf = new PerformanceTracker(TAG, "Full calculation for " + deviceName);
        perf.addMetric("deviceId", deviceId);

        boolean hasHeartRateData = false;

        AppLogger.i(TAG, "Starting TRIMP, RHR and HRV calculations for " + deviceName);

        // Step 1: Load heart rates
        listener.onProgressUpdate(1, 6, "Loading heart rate data...");
        long stepStart = System.currentTimeMillis();
        Map<LocalDate, DailyHeartRates> dailyHeartRatesForTRIMP = dataManager.loadDailyHeartRatesForTRIMP(deviceId);
        long stepDuration = System.currentTimeMillis() - stepStart;
        perf.addMetric("loadHRMs", stepDuration);
        perf.addMetric("days", dailyHeartRatesForTRIMP.size());

        if (dailyHeartRatesForTRIMP != null && !dailyHeartRatesForTRIMP.isEmpty()) {
            hasHeartRateData = true;
        }

        if (Thread.currentThread().isInterrupted()) return hasHeartRateData;

        // Step 2: Calculate TRIMP
        if (hasHeartRateData) {
            listener.onProgressUpdate(2, 6, "Calculating and storing TRIMP scores...");
            stepStart = System.currentTimeMillis();
            dataManager.calculateTRIMP(dailyHeartRatesForTRIMP, deviceId);
            stepDuration = System.currentTimeMillis() - stepStart;
            perf.addMetric("trimpMs", stepDuration);
        } else {
            listener.onProgressUpdate(2, 6, "Skipping TRIMP calculation - no heart rate data");
        }

        if (Thread.currentThread().isInterrupted()) return hasHeartRateData;

        // Step 3: Prepare for RHR
        listener.onProgressUpdate(3, 6, "Preparing data for RHR calculation...");

        if (Thread.currentThread().isInterrupted()) return hasHeartRateData;

        // Step 4: Calculate RHR
        if (hasHeartRateData) {
            listener.onProgressUpdate(4, 6, "Calculating and storing resting heart rates...");
            stepStart = System.currentTimeMillis();
            Map<LocalDate, DailyHeartRates> dailyHeartRatesForRHR = dataManager.loadDailyHeartRatesForRHR(deviceId);
            dataManager.calculateRHR(dailyHeartRatesForRHR, deviceId);
            stepDuration = System.currentTimeMillis() - stepStart;
            perf.addMetric("rhrMs", stepDuration);
        } else {
            listener.onProgressUpdate(4, 6, "Skipping RHR calculation - no heart rate data");
        }

        if (Thread.currentThread().isInterrupted()) return hasHeartRateData;

        // Step 5: Calculate HRV
        if (hasHeartRateData) {
            listener.onProgressUpdate(5, 6, "Calculating heart rate variability...");
            stepStart = System.currentTimeMillis();
            Map<LocalDate, List<HrvReading>> dailyHRVReadings = dataManager.loadDailyHRVReadingsForHRV(deviceId);
            dataManager.calculateHRV(dailyHRVReadings, deviceId);
            stepDuration = System.currentTimeMillis() - stepStart;
            perf.addMetric("hrvMs", stepDuration);
        } else {
            listener.onProgressUpdate(5, 6, "Skipping HRV calculation - no heart rate data");
        }

        if (Thread.currentThread().isInterrupted()) return hasHeartRateData;

        // Step 6: Storage complete
        listener.onProgressUpdate(6, 6, "Saving data complete");

        perf.addMetric("hasData", hasHeartRateData);
        perf.stop();

        AppLogger.i(TAG, "All calculations finished successfully");

        return hasHeartRateData;
    }

    public void stopCalculation() {
        if (currentCalculationFuture != null && !currentCalculationFuture.isDone()) {
            currentCalculationFuture.cancel(true);
            isCalculationRunning.set(false);
        }
    }

    public void shutdown() {
        stopCalculation();
        if (executor != null) {
            executor.shutdownNow();
        }
    }
}