package org.ojrandom.paiesque.calculation;

import android.util.Log;

import org.ojrandom.paiesque.data.DailyHeartRates;
import org.ojrandom.paiesque.data.DataManager;
import org.ojrandom.paiesque.data.HrvReading;
import org.ojrandom.paiesque.hrv.HrvResult;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.rhr.RhrResult;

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
                // Database already initialized, just do calculations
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
        boolean hasHeartRateData = false;

        AppLogger.i(TAG, "Starting TRIMP, RHR and HRV calculations for " + deviceName);

        // Step 1: Load heart rates
        listener.onProgressUpdate(1, 6, "Loading heart rate data...");
        Map<LocalDate, DailyHeartRates> dailyHeartRatesForPAI = dataManager.loadDailyHeartRatesForPAI(deviceId);

        if (dailyHeartRatesForPAI != null && !dailyHeartRatesForPAI.isEmpty()) {
            hasHeartRateData = true;
            listener.onHeartRatesLoaded(dailyHeartRatesForPAI);
        }

        if (Thread.currentThread().isInterrupted()) return hasHeartRateData;

        // Step 2: Calculate TRIMP (Cheng, Banister, iTRIMP, PAI)
        if (hasHeartRateData) {
            listener.onProgressUpdate(2, 6, "Calculating and storing TRIMP scores (Cheng, Banister, iTRIMP, PAI)...");
            List<Map<String, String>> rollingPAI = dataManager.calculatePAI(dailyHeartRatesForPAI, deviceId);
            listener.onPaiCalculated(rollingPAI);
        } else {
            listener.onProgressUpdate(2, 6, "Skipping TRIMP calculation - no heart rate data");
        }

        if (Thread.currentThread().isInterrupted()) return hasHeartRateData;

        // Step 3: Prepare for RHR
        listener.onProgressUpdate(3, 6, "Preparing data for RHR calculation...");
        listener.onHrStored();

        if (Thread.currentThread().isInterrupted()) return hasHeartRateData;

        // Step 4: Calculate RHR
        if (hasHeartRateData) {
            listener.onProgressUpdate(4, 6, "Calculating and storing resting heart rates...");
            Map<LocalDate, DailyHeartRates> dailyHeartRatesForRHR = dataManager.loadDailyHeartRatesForRHR(deviceId);
            RhrResult rhrResult = dataManager.calculateRHR(dailyHeartRatesForRHR, deviceId);
            listener.onRhrCalculated(rhrResult);
        } else {
            listener.onProgressUpdate(4, 6, "Skipping RHR calculation - no heart rate data");
        }

        if (Thread.currentThread().isInterrupted()) return hasHeartRateData;

        // Step 5: Calculate HRV
        if (hasHeartRateData) {
            listener.onProgressUpdate(5, 6, "Calculating heart rate variability...");
            Map<LocalDate, List<HrvReading>> dailyHRVReadings = dataManager.loadDailyHRVReadingsForHRV(deviceId);
            HrvResult hrvResult = dataManager.calculateHRV(dailyHRVReadings, deviceId);
            listener.onHrvCalculated(hrvResult);
        } else {
            listener.onProgressUpdate(5, 6, "Skipping HRV calculation - no heart rate data");
        }

        if (Thread.currentThread().isInterrupted()) return hasHeartRateData;

        // Step 6: Storage complete
        listener.onStorageComplete();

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