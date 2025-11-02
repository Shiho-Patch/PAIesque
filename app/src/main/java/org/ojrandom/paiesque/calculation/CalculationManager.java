package org.ojrandom.paiesque.calculation;

import android.net.Uri;

import org.ojrandom.paiesque.data.DailyHeartRates;
import org.ojrandom.paiesque.data.DataManager;
import org.ojrandom.paiesque.rhr.RhrResult;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

public class CalculationManager {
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
        calculateAll(listener, deviceId, deviceName, null);
    }

    // ADD the new method with database URI for initial setup
    public void calculateAll(CalculationProgressListener listener,
                             int deviceId, String deviceName,
                             Uri databaseUri) {
        if (isCalculationRunning.get()) {
            listener.onError("Calculation already in progress");
            return;
        }

        stopCalculation();

        isCalculationRunning.set(true);
        currentCalculationFuture = executor.submit(() -> {
            try {
                if (databaseUri != null) {
                    // New database needs to be initialized
                    performCalculationsWithDatabaseInit(listener, deviceId, deviceName, databaseUri);
                } else {
                    // Database already initialized, just do calculations
                    performCalculationsWithProgress(listener, deviceId, deviceName);
                }

                if (!Thread.currentThread().isInterrupted()) {
                    listener.onAllCalculationsComplete(null);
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

    private void performCalculationsWithDatabaseInit(CalculationProgressListener listener,
                                                     int deviceId, String deviceName,
                                                     Uri databaseUri) {
        // Step 0: Initialize database (copy and sync)
        listener.onProgressUpdate(0, 6, "Initializing database...");
        boolean dbInitialized = dataManager.initializeDatabase(databaseUri, new DataManager.DatabaseProgressListener() {
            @Override
            public void onProgress(String status) {
                listener.onProgressUpdate(0, 6, status);
            }

            @Override
            public void onComplete(boolean success) {
                if (!success) {
                    throw new RuntimeException("Database initialization failed");
                }
            }
        });

        if (!dbInitialized || Thread.currentThread().isInterrupted()) return;

        // Continue with normal calculations
        performCalculationsWithProgress(listener, deviceId, deviceName);
    }

    private void performCalculationsWithProgress(CalculationProgressListener listener,
                                                 int deviceId, String deviceName) {
        // Step 1: Load heart rates as pre-grouped daily data
        listener.onProgressUpdate(1, 5, "Loading heart rate data...");
        Map<LocalDate, DailyHeartRates> dailyHeartRatesForPAI = dataManager.loadDailyHeartRatesForPAI(deviceId);
        listener.onHeartRatesLoaded(dailyHeartRatesForPAI);

        if (Thread.currentThread().isInterrupted()) return;

        // Step 2: Calculate and store PAI - THIS ALREADY CALLS OUR UPDATED METHOD!
        listener.onProgressUpdate(2, 5, "Calculating and storing PAI scores...");
        List<Map<String, String>> rollingPAI = dataManager.calculatePAI(dailyHeartRatesForPAI, deviceId);
        listener.onPaiCalculated(rollingPAI);

        if (Thread.currentThread().isInterrupted()) return;

        // Step 3: Prepare for RHR calculation
        listener.onProgressUpdate(3, 5, "Preparing data for RHR calculation...");
        listener.onHrStored();

        if (Thread.currentThread().isInterrupted()) return;

        // Step 4: Calculate and store RHR using same pre-grouped data
        listener.onProgressUpdate(4, 5, "Calculating and storing resting heart rates...");
        Map<LocalDate, DailyHeartRates> dailyHeartRatesForRHR = dataManager.loadDailyHeartRatesForRHR(deviceId);
        RhrResult rhrResult = dataManager.calculateRHR(dailyHeartRatesForRHR, deviceId);
        listener.onRhrCalculated(rhrResult);

        if (Thread.currentThread().isInterrupted()) return;

        // Step 5: Final operations
        listener.onProgressUpdate(5, 5, "Completing operations...");
        dataManager.completeStorageOperations(rollingPAI, deviceId);
        listener.onStorageComplete();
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