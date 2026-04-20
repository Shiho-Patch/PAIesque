package org.ojrandom.paiesque.managers;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;

import androidx.health.connect.client.records.HeartRateRecord;
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.data.healthconnect.HealthConnectDataSource;
import org.ojrandom.paiesque.data.healthconnect.HealthConnectHelper;
import org.ojrandom.paiesque.data.models.DailyHeartRates;
import org.ojrandom.paiesque.data.models.HRPoint;
import org.ojrandom.paiesque.data.models.HrvReading;
import org.ojrandom.paiesque.data.repositories.DeviceRepository;
import org.ojrandom.paiesque.data.repositories.HeartRateRepository;
import org.ojrandom.paiesque.data.repositories.HrvRepository;
import org.ojrandom.paiesque.data.repositories.DailyHrvRepository;
import org.ojrandom.paiesque.data.repositories.RhrRepository;
import org.ojrandom.paiesque.data.repositories.TimestampRepository;
import org.ojrandom.paiesque.data.repositories.TrimpRepository;
import org.ojrandom.paiesque.calculation.recovery.models.HrvResult;
import org.ojrandom.paiesque.calculation.recovery.HrvService;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.calculation.trimp.TrimpCalculator;
import org.ojrandom.paiesque.calculation.recovery.RHRService;
import org.ojrandom.paiesque.calculation.recovery.rhr.RHRSummary;
import org.ojrandom.paiesque.calculation.recovery.rhr.RHRSummaryCalculator;
import org.ojrandom.paiesque.calculation.recovery.models.RhrResult;
import org.ojrandom.paiesque.calculation.trimp.TrainingMetricsCalculator;
import org.ojrandom.paiesque.logging.PerformanceTracker;
import org.ojrandom.paiesque.calculation.CalculationProgressListener;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

public class DataManager {
    private static final String TAG = "DataManager";
    private static volatile DataManager instance;

    private static final AtomicBoolean isSyncInProgress = new AtomicBoolean(false);

    private final Context appContext;
    private final PaiesqueDBManager paiesqueDBManager;
    private final SettingsManager settingsManager;
    private final ExecutorService backgroundExecutor;

    private HealthConnectDataSource healthConnectDataSource;

    public static class TrimpCalculationResult {
        public final Map<LocalDate, Map<Integer, TrimpCalculator.DailyTrimpResult>> dailyResults;
        public final int startLocalDate;

        public TrimpCalculationResult(
                Map<LocalDate, Map<Integer, TrimpCalculator.DailyTrimpResult>> dailyResults,
                int startLocalDate) {
            this.dailyResults = dailyResults;
            this.startLocalDate = startLocalDate;
        }
    }

    private DataManager(Context context) {
        this.appContext = context.getApplicationContext();
        this.paiesqueDBManager = new PaiesqueDBManager(appContext);
        this.settingsManager = new SettingsManager(appContext, paiesqueDBManager);
        this.healthConnectDataSource = new HealthConnectDataSource(appContext);
        this.backgroundExecutor = Executors.newSingleThreadExecutor();

        AppLogger.d(TAG, "DataManager initialized");
    }

    public static DataManager getInstance(Context context) {
        if (instance == null) {
            synchronized (DataManager.class) {
                if (instance == null) {
                    instance = new DataManager(context);
                }
            }
        }
        return instance;
    }

    public interface DatabaseProgressListener {
        void onProgress(String status);
        void onComplete(boolean success);
        void onError(String errorMessage);
    }

    public synchronized boolean initializeFromHealthConnect(DatabaseProgressListener listener) {
        if (isSyncInProgress.get()) {
            AppLogger.w(TAG, "Sync already in progress, skipping duplicate request");
            if (listener != null) {
                listener.onError("Sync already in progress");
                listener.onComplete(false);
            }
            return false;
        }

        if (!isSyncInProgress.compareAndSet(false, true)) {
            AppLogger.w(TAG, "Sync already in progress (compare-and-set failed), skipping");
            if (listener != null) {
                listener.onError("Sync already in progress");
                listener.onComplete(false);
            }
            return false;
        }

        PerformanceTracker perf = new PerformanceTracker(TAG, "HealthConnect sync (streaming)");
        AppLogger.i(TAG, "=== Health Connect import started (streaming mode) ===");

        final DatabaseProgressListener finalListener = listener;

        backgroundExecutor.execute(() -> {
            long syncStartTime = System.currentTimeMillis();

            try {
                runOnUiThread(() -> {
                    if (finalListener != null)
                        finalListener.onProgress("Checking Health Connect...");
                });

                if (!healthConnectDataSource.isHealthConnectAvailable()) {
                    String error = "Health Connect is not available on this device";
                    AppLogger.i(TAG, error);
                    runOnUiThread(() -> {
                        if (finalListener != null) {
                            finalListener.onError(error);
                            finalListener.onComplete(false);
                        }
                    });
                    isSyncInProgress.set(false);
                    return;
                }

                HealthConnectHelper.PermissionStatus status = healthConnectDataSource.getPermissionStatus();
                if (status == HealthConnectHelper.PermissionStatus.NOT_GRANTED) {
                    AppLogger.i(TAG, "No heart rate permission granted, skipping Health Connect sync");
                    runOnUiThread(() -> {
                        if (finalListener != null) {
                            finalListener.onComplete(paiesqueDBManager.isPaiesqueDbAvailable());
                        }
                    });
                    isSyncInProgress.set(false);
                    return;
                }

                String lastSyncStr = settingsManager.getStringSetting("health_connect_last_sync", "0");
                long lastSync = Long.parseLong(lastSyncStr);
                boolean isFirstImport = (lastSync == 0);

                AppLogger.i(TAG, "Last sync: " + (isFirstImport ? "FIRST IMPORT" : "since " + lastSync));

                final AtomicInteger totalHeartRateRecords = new AtomicInteger(0);
                final AtomicInteger totalHrvRecords = new AtomicInteger(0);
                final AtomicBoolean hasError = new AtomicBoolean(false);
                final String[] errorMessage = {null};

                // ========== STEP 1: Stream Heart Rate Records ==========
                AppLogger.i(TAG, "Starting heart rate streaming...");
                runOnUiThread(() -> {
                    if (finalListener != null)
                        finalListener.onProgress("Reading heart rate data...");
                });

                final CountDownLatch hrLatch = new CountDownLatch(1);

                HealthConnectHelper.PageCallback<HeartRateRecord> hrCallback =
                        new HealthConnectHelper.PageCallback<HeartRateRecord>() {
                            @Override
                            public void onPage(List<HeartRateRecord> page, int pageNumber) {
                                try {
                                    int inserted = processHeartRatePage(page, pageNumber, finalListener, totalHeartRateRecords);
                                    if (inserted > 0) {
                                        AppLogger.d(TAG, "HR page " + pageNumber + ": " + inserted + " records inserted (total: " + totalHeartRateRecords.get() + ")");
                                    }
                                } catch (Exception e) {
                                    AppLogger.e(TAG, "Error processing heart rate page " + pageNumber, e);
                                    hasError.set(true);
                                    errorMessage[0] = "Heart rate processing error on page " + pageNumber + ": " + e.getMessage();
                                }
                            }

                            @Override
                            public void onComplete(int totalPages, int totalRecords) {
                                AppLogger.i(TAG, "Heart rate streaming complete: " + totalPages + " pages, " + totalHeartRateRecords.get() + " records inserted");
                                hrLatch.countDown();
                            }

                            @Override
                            public void onError(Exception e) {
                                AppLogger.e(TAG, "Heart rate streaming error", e);
                                hasError.set(true);
                                errorMessage[0] = "Heart rate read error: " + e.getMessage();
                                hrLatch.countDown();
                            }
                        };

                if (isFirstImport) {
                    healthConnectDataSource.streamAllHeartRateRecords(hrCallback);
                } else {
                    healthConnectDataSource.streamHeartRateRecordsSince(lastSync, hrCallback);
                }

                try {
                    hrLatch.await();
                } catch (InterruptedException e) {
                    AppLogger.e(TAG, "Heart rate streaming interrupted", e);
                    hasError.set(true);
                    errorMessage[0] = "Heart rate sync interrupted";
                }

                if (hasError.get()) {
                    isSyncInProgress.set(false);
                    final String msg = errorMessage[0];
                    runOnUiThread(() -> {
                        if (finalListener != null) {
                            finalListener.onError(msg);
                            finalListener.onComplete(false);
                        }
                    });
                    return;
                }

                // ========== STEP 2: Stream HRV Records ==========
                AppLogger.i(TAG, "Starting HRV streaming...");
                runOnUiThread(() -> {
                    if (finalListener != null)
                        finalListener.onProgress("Reading HRV data...");
                });

                final CountDownLatch hrvLatch = new CountDownLatch(1);

                HealthConnectHelper.PageCallback<HeartRateVariabilityRmssdRecord> hrvCallback =
                        new HealthConnectHelper.PageCallback<HeartRateVariabilityRmssdRecord>() {
                            @Override
                            public void onPage(List<HeartRateVariabilityRmssdRecord> page, int pageNumber) {
                                try {
                                    int inserted = processHrvPage(page, pageNumber, finalListener, totalHrvRecords);
                                    if (inserted > 0) {
                                        AppLogger.d(TAG, "HRV page " + pageNumber + ": " + inserted + " records inserted (total: " + totalHrvRecords.get() + ")");
                                    }
                                } catch (Exception e) {
                                    AppLogger.e(TAG, "Error processing HRV page " + pageNumber, e);
                                    hasError.set(true);
                                    errorMessage[0] = "HRV processing error on page " + pageNumber + ": " + e.getMessage();
                                }
                            }

                            @Override
                            public void onComplete(int totalPages, int totalRecords) {
                                AppLogger.i(TAG, "HRV streaming complete: " + totalPages + " pages, " + totalHrvRecords.get() + " records inserted");
                                hrvLatch.countDown();
                            }

                            @Override
                            public void onError(Exception e) {
                                AppLogger.e(TAG, "HRV streaming error", e);
                                hasError.set(true);
                                errorMessage[0] = "HRV read error: " + e.getMessage();
                                hrvLatch.countDown();
                            }
                        };

                if (isFirstImport) {
                    healthConnectDataSource.streamAllHrvRecords(hrvCallback);
                } else {
                    healthConnectDataSource.streamHrvRecordsSince(lastSync, hrvCallback);
                }

                try {
                    hrvLatch.await();
                } catch (InterruptedException e) {
                    AppLogger.e(TAG, "HRV streaming interrupted", e);
                    hasError.set(true);
                    errorMessage[0] = "HRV sync interrupted";
                }

                if (hasError.get()) {
                    isSyncInProgress.set(false);
                    final String msg = errorMessage[0];
                    runOnUiThread(() -> {
                        if (finalListener != null) {
                            finalListener.onError(msg);
                            finalListener.onComplete(false);
                        }
                    });
                    return;
                }

                // ========== STEP 3: Success - Update Checkpoint ==========
                int heartRateTotal = totalHeartRateRecords.get();
                int hrvTotal = totalHrvRecords.get();
                boolean actuallyGotData = (heartRateTotal > 0) || (hrvTotal > 0);

                if (actuallyGotData) {
                    updateHealthConnectSyncCheckpoint();
                    AppLogger.d(TAG, "Updated Health Connect sync checkpoint");
                } else {
                    AppLogger.d(TAG, "No new data from Health Connect - checkpoint unchanged");
                }

                isSyncInProgress.set(false);

                long totalDuration = System.currentTimeMillis() - syncStartTime;
                AppLogger.i(TAG, "Total sync duration: " + totalDuration + "ms");

                perf.addMetric("heartRateInserted", heartRateTotal);
                perf.addMetric("hrvInserted", hrvTotal);
                perf.stop();

                final boolean success = !hasError.get() && actuallyGotData;

                runOnUiThread(() -> {
                    if (finalListener != null) {
                        if (success) {
                            finalListener.onComplete(true);
                        } else if (hasError.get()) {
                            finalListener.onComplete(false);
                        } else {
                            finalListener.onComplete(paiesqueDBManager.isPaiesqueDbAvailable());
                        }
                    }
                });

                AppLogger.i(TAG, "Health Connect import " + (success ? "successful" : "completed with no new data"));

            } catch (Exception e) {
                AppLogger.e(TAG, "Unexpected error in sync", e);
                isSyncInProgress.set(false);
                runOnUiThread(() -> {
                    if (finalListener != null) {
                        finalListener.onError("Sync failed: " + e.getMessage());
                        finalListener.onComplete(false);
                    }
                });
            }
        });

        return true;
    }

    private int processHeartRatePage(List<HeartRateRecord> page, int pageNumber,
                                     DatabaseProgressListener listener,
                                     AtomicInteger totalCounter) {
        if (page == null || page.isEmpty()) {
            return 0;
        }

        int inserted = 0;

        Map<String, HealthConnectHelper.HealthConnectDevice> devices =
                healthConnectDataSource.extractDevicesFromRecords(page);

        if (!devices.isEmpty()) {
            DeviceRepository deviceRepo = paiesqueDBManager.getDeviceRepository();
            if (deviceRepo != null) {
                Map<String, Long> deviceIdMap = deviceRepo.getDeviceIdMapping(devices);

                Map<String, List<HealthConnectHelper.HeartRateSample>> batches =
                        healthConnectDataSource.prepareHeartRateBatches(page, devices);

                if (!batches.isEmpty()) {
                    Map<Long, List<Object[]>> deviceBatches = new HashMap<>();
                    Map<Long, String> deviceNames = new HashMap<>();

                    for (Map.Entry<String, List<HealthConnectHelper.HeartRateSample>> entry : batches.entrySet()) {
                        Long deviceId = deviceIdMap.get(entry.getKey());
                        if (deviceId != null) {
                            List<Object[]> batchData = new ArrayList<>();
                            for (HealthConnectHelper.HeartRateSample sample : entry.getValue()) {
                                long timestamp = sample.getTimestamp();
                                int hr = sample.getHeartRate();
                                Instant instant = Instant.ofEpochMilli(timestamp);
                                ZonedDateTime zdt = instant.atZone(ZoneId.systemDefault());
                                int localDate = zdt.getYear() * 10000 + zdt.getMonthValue() * 100 + zdt.getDayOfMonth();
                                int minuteOfDay = zdt.getHour() * 60 + zdt.getMinute();
                                batchData.add(new Object[]{timestamp, deviceId, hr, localDate, minuteOfDay});
                            }
                            deviceBatches.put(deviceId, batchData);
                            deviceNames.put(deviceId, devices.get(entry.getKey()).getModel());
                        }
                    }

                    if (!deviceBatches.isEmpty()) {
                        HeartRateRepository heartRateRepo = paiesqueDBManager.getHeartRateRepository();
                        if (heartRateRepo != null) {
                            inserted = heartRateRepo.processHeartRateBatches(deviceBatches, deviceNames);
                        }
                    }
                }
            }
        }

        int newTotal = totalCounter.addAndGet(inserted);
        if (listener != null) {
            runOnUiThread(() -> listener.onProgress(
                    "Heart rate: " + newTotal + " records (page " + pageNumber + ")"));
        }

        return inserted;
    }

    private int processHrvPage(List<HeartRateVariabilityRmssdRecord> page, int pageNumber,
                               DatabaseProgressListener listener,
                               AtomicInteger totalCounter) {
        if (page == null || page.isEmpty()) {
            return 0;
        }

        int inserted = 0;

        Map<String, HealthConnectHelper.HealthConnectDevice> devices =
                healthConnectDataSource.extractDevicesFromHrvRecords(page);

        if (!devices.isEmpty()) {
            DeviceRepository deviceRepo = paiesqueDBManager.getDeviceRepository();
            if (deviceRepo != null) {
                Map<String, Long> deviceIdMap = deviceRepo.getDeviceIdMapping(devices);

                Map<String, List<HealthConnectHelper.HrvSample>> batches =
                        healthConnectDataSource.prepareHrvBatches(page, devices);

                if (!batches.isEmpty()) {
                    Map<Long, List<Object[]>> deviceBatches = new HashMap<>();
                    Map<Long, String> deviceNames = new HashMap<>();

                    for (Map.Entry<String, List<HealthConnectHelper.HrvSample>> entry : batches.entrySet()) {
                        Long deviceId = deviceIdMap.get(entry.getKey());
                        if (deviceId != null) {
                            List<Object[]> batchData = new ArrayList<>();
                            for (HealthConnectHelper.HrvSample sample : entry.getValue()) {
                                long timestamp = sample.getTimestamp();
                                int hrv = sample.getHrvValue();
                                Instant instant = Instant.ofEpochMilli(timestamp);
                                ZonedDateTime zdt = instant.atZone(ZoneId.systemDefault());
                                int localDate = zdt.getYear() * 10000 + zdt.getMonthValue() * 100 + zdt.getDayOfMonth();
                                int minuteOfDay = zdt.getHour() * 60 + zdt.getMinute();
                                batchData.add(new Object[]{timestamp, deviceId, hrv, localDate, minuteOfDay});
                            }
                            deviceBatches.put(deviceId, batchData);
                            deviceNames.put(deviceId, devices.get(entry.getKey()).getModel());
                        }
                    }

                    if (!deviceBatches.isEmpty()) {
                        HrvRepository hrvRepo = paiesqueDBManager.getHrvRepository();
                        if (hrvRepo != null) {
                            inserted = hrvRepo.processHrvBatches(deviceBatches, deviceNames);
                        }
                    }
                }
            }
        }

        int newTotal = totalCounter.addAndGet(inserted);
        if (listener != null) {
            runOnUiThread(() -> listener.onProgress(
                    "HRV: " + newTotal + " records (page " + pageNumber + ")"));
        }

        return inserted;
    }

    private void runOnUiThread(Runnable action) {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            action.run();
        } else {
            android.os.Handler mainHandler = new android.os.Handler(android.os.Looper.getMainLooper());
            mainHandler.post(action);
        }
    }

    private void updateHealthConnectSyncCheckpoint() {
        long currentTime = System.currentTimeMillis();
        settingsManager.setStringSetting("health_connect_last_sync",
                String.valueOf(currentTime),
                "general");
        AppLogger.i(TAG, "Updated Health Connect sync checkpoint to: " + currentTime);
    }

    public boolean isHealthConnectAvailable() {
        return healthConnectDataSource.isHealthConnectAvailable();
    }

    // ========== TRIMP CALCULATION (STREAMING) ==========

    public void calculateTRIMP(int deviceId, String deviceName, CalculationProgressListener listener) {
        PerformanceTracker totalPerf = new PerformanceTracker(TAG, "TRIMP total for " + deviceName);
        totalPerf.addMetric("deviceId", deviceId);

        AppLogger.i(TAG, "Starting TRIMP calculation for " + deviceName);

        TimestampRepository timestampRepo = paiesqueDBManager.getTimestampRepository();
        if (timestampRepo == null) {
            AppLogger.e(TAG, "TimestampRepository not available");
            if (listener != null) listener.onError("Database not available");
            return;
        }

        long lastProcessedTimestamp = timestampRepo.getLastProcessedTimestamp(deviceId,
                AppConstants.TimestampTable.Types.TRIMP);
        long maxTimestamp = timestampRepo.getMaxHeartRateTimestamp(deviceId);

        if (maxTimestamp <= lastProcessedTimestamp) {
            AppLogger.d(TAG, "No new TRIMP data for device=" + deviceId);
            calculateTrainingMetrics(new HashMap<>(), deviceId, 0);
            totalPerf.stop();
            return;
        }

        int startLocalDate = timestampRepo.getStartLocalDateForNewData(deviceId,
                lastProcessedTimestamp, AppConstants.Tables.HEART_RATE_SAMPLES);

        if (startLocalDate == 0 && maxTimestamp > lastProcessedTimestamp) {
            startLocalDate = getLocalDateFromTimestamp(lastProcessedTimestamp);
        }

        int filterHR = calculateDatabaseFilterHR();

        AppLogger.d(TAG, String.format("Streaming TRIMP data: device=%d, startDate=%d, minHR=%d bpm",
                deviceId, startLocalDate, filterHR));

        int restingHR = settingsManager.getRHR();
        int maxHR = settingsManager.getMaxHR();

        TrimpCalculator trimpCalculator = new TrimpCalculator(restingHR, maxHR, settingsManager);

        Map<LocalDate, Map<Integer, TrimpCalculator.DailyTrimpResult>> allDailyResults = new HashMap<>();
        int[] daysProcessed = {0};
        int[] totalRecords = {0};

        int daysStreamed = paiesqueDBManager.streamDailyHeartRates(deviceId, startLocalDate, filterHR,
                (date, dayData) -> {
                    int readingCount = dayData.getCount();
                    totalRecords[0] += readingCount;

                    if (readingCount < 10) {
                        AppLogger.d(TAG, String.format("Skipping %s: insufficient readings (%d)", date, readingCount));
                        return;
                    }

                    daysProcessed[0]++;

                    List<HRPoint> hrPoints = dayData.getRecords().stream()
                            .map(record -> new HRPoint(
                                    record.getTimestamp(),
                                    record.getHeartRate(),
                                    record.getMinutesOfDay()
                            ))
                            .collect(Collectors.toList());

                    Map<Integer, TrimpCalculator.DailyTrimpResult> dayResults = new HashMap<>();
                    dayResults.put(AppConstants.TrimpMethods.CHENG,
                            trimpCalculator.calculateDailyTrimp(hrPoints, AppConstants.TrimpMethods.CHENG));
                    dayResults.put(AppConstants.TrimpMethods.BANISTER,
                            trimpCalculator.calculateDailyTrimp(hrPoints, AppConstants.TrimpMethods.BANISTER));
                    dayResults.put(AppConstants.TrimpMethods.ITRIMP,
                            trimpCalculator.calculateDailyTrimp(hrPoints, AppConstants.TrimpMethods.ITRIMP));
                    dayResults.put(AppConstants.TrimpMethods.PAI,
                            trimpCalculator.calculateDailyTrimp(hrPoints, AppConstants.TrimpMethods.PAI));

                    allDailyResults.put(date, dayResults);

                    if (listener != null && daysProcessed[0] % 7 == 0) {
                        listener.onProgressUpdate(2, 7,
                                String.format("TRIMP: processed %d days", daysProcessed[0]));
                    }
                });

        AppLogger.i(TAG, String.format("Streamed %d days, processed %d days with sufficient data",
                daysStreamed, daysProcessed[0]));

        if (!allDailyResults.isEmpty()) {
            AppLogger.i(TAG, String.format("Storing daily TRIMP scores for %d days", allDailyResults.size()));
            paiesqueDBManager.storeDailyTrimpScores(allDailyResults, deviceId);

            if (timestampRepo != null) {
                long newMaxTimestamp = timestampRepo.getMaxHeartRateTimestamp(deviceId);
                if (newMaxTimestamp > 0) {
                    timestampRepo.updateLastProcessedTimestamp(deviceId,
                            AppConstants.TimestampTable.Types.TRIMP, newMaxTimestamp);
                    AppLogger.d(TAG, "Updated TRIMP timestamp for device " + deviceId + " to " + newMaxTimestamp);
                }
            }
        }

        if (!allDailyResults.isEmpty()) {
            calculateTrainingMetrics(allDailyResults, deviceId, startLocalDate);
        }

        totalPerf.addMetric("daysStreamed", daysStreamed);
        totalPerf.addMetric("daysProcessed", daysProcessed[0]);
        totalPerf.addMetric("totalRecords", totalRecords[0]);
        totalPerf.stop();

        AppLogger.i(TAG, "=== TRIMP CALCULATION COMPLETE ===");
    }

    public void calculateTrainingMetrics(
            Map<LocalDate, Map<Integer, TrimpCalculator.DailyTrimpResult>> dailyResults,
            int deviceId,
            int startLocalDate) {

        PerformanceTracker perf = new PerformanceTracker(TAG, "Training metrics calculation");
        perf.addMetric("deviceId", deviceId);
        perf.addMetric("newDays", dailyResults.size());
        perf.addMetric("startLocalDate", startLocalDate);

        AppLogger.i(TAG, "=== Training metrics calculation ===");

        TrimpRepository trimpRepo = paiesqueDBManager.getTrimpRepository();
        if (trimpRepo == null) {
            AppLogger.e(TAG, "TrimpRepository not available - cannot calculate training metrics");
            perf.stop();
            return;
        }

        int[] dateRange = paiesqueDBManager.getMinMaxDatesForDevice(deviceId);
        if (dateRange == null) {
            AppLogger.w(TAG, "No date range found for device " + deviceId);
            perf.stop();
            return;
        }

        LocalDate minDate = intToLocalDate(dateRange[0]);
        LocalDate maxDate = intToLocalDate(dateRange[1]);

        boolean isIncremental = startLocalDate > 0;
        LocalDate startDate;

        if (isIncremental) {
            startDate = intToLocalDate(startLocalDate);
            AppLogger.d(TAG, "Incremental metrics calculation from " + startDate + " to " + maxDate);
        } else {
            startDate = minDate;
            AppLogger.d(TAG, "Full metrics calculation from " + minDate + " to " + maxDate);
        }

        List<LocalDate> datesToProcess = new ArrayList<>();
        LocalDate current = startDate;
        while (!current.isAfter(maxDate)) {
            datesToProcess.add(current);
            current = current.plusDays(1);
        }

        int[] methods = {
                AppConstants.TrimpMethods.CHENG,
                AppConstants.TrimpMethods.BANISTER,
                AppConstants.TrimpMethods.ITRIMP,
                AppConstants.TrimpMethods.PAI
        };

        int acuteWindow = settingsManager.getAcwrAcuteWindow();
        int chronicWindow = settingsManager.getAcwrChronicWindow();
        boolean uncoupled = settingsManager.isAcwrUncoupled();
        double lambda = 2.0 / (acuteWindow + 1.0);

        double targetLow = settingsManager.getPolarizedTargetLow();
        double targetModerate = settingsManager.getPolarizedTargetModerate();
        double targetHigh = settingsManager.getPolarizedTargetHigh();

        int totalDaysProcessed = 0;
        int daysWithActivity = 0;

        for (int methodId : methods) {
            double[] previousEWMA = null;
            LocalDate previousDate = null;
            TreeMap<LocalDate, Double> historicalTrimp;

            if (isIncremental && !startDate.equals(minDate)) {
                LocalDate dayBeforeStart = startDate.minusDays(1);
                double[] ewmaValues = loadEwmaForDate(trimpRepo, deviceId, methodId, dayBeforeStart);
                if (ewmaValues != null) {
                    previousEWMA = new double[]{ewmaValues[0], ewmaValues[1]};
                    previousDate = dayBeforeStart;
                    historicalTrimp = trimpRepo.loadTrimpScoresFrom(deviceId, methodId, startDate);
                } else {
                    previousEWMA = null;
                    previousDate = null;
                    historicalTrimp = trimpRepo.loadTrimpScores(deviceId, methodId);
                    List<LocalDate> fullDates = new ArrayList<>();
                    LocalDate fullCurrent = minDate;
                    while (!fullCurrent.isAfter(maxDate)) {
                        fullDates.add(fullCurrent);
                        fullCurrent = fullCurrent.plusDays(1);
                    }
                    datesToProcess = fullDates;
                    isIncremental = false;
                }
            } else {
                historicalTrimp = trimpRepo.loadTrimpScores(deviceId, methodId);
            }

            if (historicalTrimp.isEmpty()) {
                continue;
            }

            Map<LocalDate, double[]> rawScoreZones = trimpRepo.loadZoneScoreData(deviceId, methodId);
            TreeMap<LocalDate, double[]> scoreZoneMap = new TreeMap<>(rawScoreZones);

            Map<LocalDate, double[]> rawTimeZones = trimpRepo.loadZoneTimeData(deviceId, methodId);
            TreeMap<LocalDate, double[]> timeZoneMap = new TreeMap<>(rawTimeZones);

            Map<LocalDate, double[]> rawZonePercentages = trimpRepo.loadZonePercentages(deviceId, methodId);
            TreeMap<LocalDate, double[]> zonePercentMap = new TreeMap<>(rawZonePercentages);

            TreeMap<LocalDate, double[]> dailyAchievementMap = new TreeMap<>();

            double[] previousRollingEWMA = null;
            LocalDate previousRollingDate = null;

            for (LocalDate date : datesToProcess) {
                Double trimpValue = historicalTrimp.get(date);

                double[] timeZones = timeZoneMap.get(date);
                double lowSeconds = 0, modSeconds = 0, highSeconds = 0;
                if (timeZones != null && timeZones.length == 3) {
                    lowSeconds = timeZones[0];
                    modSeconds = timeZones[1];
                    highSeconds = timeZones[2];
                }

                double[] scoreZones = scoreZoneMap.get(date);
                double lowScore = 0, modScore = 0, highScore = 0;
                if (scoreZones != null && scoreZones.length == 3) {
                    lowScore = scoreZones[0];
                    modScore = scoreZones[1];
                    highScore = scoreZones[2];
                }

                double totalSeconds = lowSeconds + modSeconds + highSeconds;
                double[] zoneAchievement = null;
                if (totalSeconds > 0) {
                    zoneAchievement = TrainingMetricsCalculator.calculateZoneTargetAchievement(
                            totalSeconds, lowSeconds, modSeconds, highSeconds,
                            targetLow, targetModerate, targetHigh);
                    dailyAchievementMap.put(date, zoneAchievement);
                } else {
                    dailyAchievementMap.put(date, null);
                }

                TrainingMetricsCalculator.EwmaResult ewmaResult;
                if (isIncremental && previousEWMA != null && previousDate != null) {
                    ewmaResult = TrainingMetricsCalculator.calculateEWMA_ACWR(
                            historicalTrimp, date, acuteWindow, chronicWindow, uncoupled,
                            startDate, previousEWMA[0], previousEWMA[1]);
                } else {
                    ewmaResult = TrainingMetricsCalculator.calculateEWMA_ACWR(
                            historicalTrimp, date, acuteWindow, chronicWindow, uncoupled,
                            null, null, null);
                }

                Double acwrEwma = (ewmaResult != null) ? ewmaResult.acwr : null;
                Double ewma7d = (ewmaResult != null) ? ewmaResult.ewma7d : null;
                Double ewma30d = (ewmaResult != null) ? ewmaResult.ewma30d : null;

                boolean hasTrimp = trimpValue != null && trimpValue > 0;
                boolean hasEwma = (ewma7d != null && ewma7d > 0) || (ewma30d != null && ewma30d > 0) || (acwrEwma != null && acwrEwma > 0);

                if (hasTrimp || hasEwma) {
                    Double zoneLowPct = null, zoneModPct = null, zoneHighPct = null;
                    if (totalSeconds > 0) {
                        double[] pcts = TrainingMetricsCalculator.calculateZonePercentages(
                                lowSeconds, modSeconds, highSeconds);
                        zoneLowPct = pcts[0];
                        zoneModPct = pcts[1];
                        zoneHighPct = pcts[2];
                        totalDaysProcessed++;
                        daysWithActivity++;
                    }

                    double[] dailyAchievement = dailyAchievementMap.get(date);
                    Double dailyAchievementLow = dailyAchievement != null ? dailyAchievement[0] : null;
                    Double dailyAchievementMod = dailyAchievement != null ? dailyAchievement[1] : null;
                    Double dailyAchievementHigh = dailyAchievement != null ? dailyAchievement[2] : null;

                    Double rollingAchievementLow = null, rollingAchievementMod = null, rollingAchievementHigh = null;
                    if (!dailyAchievementMap.isEmpty()) {
                        double[] rolling = TrainingMetricsCalculator.calculateRollingZoneTargetAchievement(
                                dailyAchievementMap, date);
                        if (rolling != null) {
                            rollingAchievementLow = rolling[0];
                            rollingAchievementMod = rolling[1];
                            rollingAchievementHigh = rolling[2];
                        }
                    }

                    if (ewma30d != null && ewma30d <= 0.001 && acwrEwma != null) {
                        acwrEwma = null;
                    }

                    Double effectiveTrimpScore = hasTrimp ? trimpValue : null;
                    Double effectiveScoreLow = hasTrimp ? lowScore : null;
                    Double effectiveScoreMod = hasTrimp ? modScore : null;
                    Double effectiveScoreHigh = hasTrimp ? highScore : null;
                    Double effectiveTimeLow = hasTrimp ? lowSeconds : null;
                    Double effectiveTimeMod = hasTrimp ? modSeconds : null;
                    Double effectiveTimeHigh = hasTrimp ? highSeconds : null;

                    Double polarizedScore = null;
                    if (totalSeconds > 0) {
                        TrainingMetricsCalculator.PolarizedResult polarized =
                                TrainingMetricsCalculator.calculatePolarizedScore(
                                        totalSeconds, lowSeconds, modSeconds, highSeconds,
                                        targetLow, targetModerate, targetHigh);
                        polarizedScore = polarized.score;
                    }

                    Double rollingScorePaiLow = null, rollingScorePaiMod = null, rollingScorePaiHigh = null;
                    Double rollingScoreLowEwma = null, rollingScoreModEwma = null, rollingScoreHighEwma = null;

                    if (methodId == AppConstants.TrimpMethods.PAI) {
                        if (!scoreZoneMap.isEmpty()) {
                            if (previousRollingDate != null) {
                                long daysBetween = java.time.temporal.ChronoUnit.DAYS.between(previousRollingDate, date);
                                if (daysBetween > 1) {
                                    for (long i = 1; i < daysBetween; i++) {
                                        double[] decayed = TrainingMetricsCalculator.calculateRollingScoreEWMA(
                                                scoreZoneMap, previousRollingDate.plusDays(i), 0.25, previousRollingEWMA);
                                        if (decayed != null) {
                                            previousRollingEWMA = decayed;
                                        }
                                    }
                                }
                            }
                            double[] paiEwmaScores = TrainingMetricsCalculator.calculateRollingScoreEWMA(
                                    scoreZoneMap, date, 0.25, previousRollingEWMA);
                            if (paiEwmaScores != null) {
                                rollingScorePaiLow = paiEwmaScores[0];
                                rollingScorePaiMod = paiEwmaScores[1];
                                rollingScorePaiHigh = paiEwmaScores[2];
                                previousRollingEWMA = paiEwmaScores;
                                previousRollingDate = date;
                            }
                        }
                    } else {
                        if (!scoreZoneMap.isEmpty()) {
                            if (previousRollingDate != null) {
                                long daysBetween = java.time.temporal.ChronoUnit.DAYS.between(previousRollingDate, date);
                                if (daysBetween > 1) {
                                    for (long i = 1; i < daysBetween; i++) {
                                        double[] decayed = TrainingMetricsCalculator.calculateRollingScoreEWMA(
                                                scoreZoneMap, previousRollingDate.plusDays(i), lambda, previousRollingEWMA);
                                        if (decayed != null) {
                                            previousRollingEWMA = decayed;
                                        }
                                    }
                                }
                            }
                            double[] ewmaScores = TrainingMetricsCalculator.calculateRollingScoreEWMA(
                                    scoreZoneMap, date, lambda, previousRollingEWMA);
                            if (ewmaScores != null) {
                                rollingScoreLowEwma = ewmaScores[0];
                                rollingScoreModEwma = ewmaScores[1];
                                rollingScoreHighEwma = ewmaScores[2];
                                previousRollingEWMA = ewmaScores;
                                previousRollingDate = date;
                            }
                        }
                    }

                    Double rollingTimeLow = null, rollingTimeMod = null, rollingTimeHigh = null;
                    if (!timeZoneMap.isEmpty()) {
                        double[] rollingTimes = TrainingMetricsCalculator.calculateRollingTimeSums(
                                timeZoneMap, date);
                        if (rollingTimes != null) {
                            rollingTimeLow = rollingTimes[0];
                            rollingTimeMod = rollingTimes[1];
                            rollingTimeHigh = rollingTimes[2];
                        }
                    }

                    Double rollingPolarizedScore = null;
                    if (rollingTimeLow != null && rollingTimeMod != null && rollingTimeHigh != null) {
                        rollingPolarizedScore = TrainingMetricsCalculator.calculateRollingPolarizedScore(
                                new double[]{rollingTimeLow, rollingTimeMod, rollingTimeHigh},
                                targetLow, targetModerate, targetHigh);
                    }

                    Double rollingZoneLowPct = null, rollingZoneModPct = null, rollingZoneHighPct = null;
                    if (!zonePercentMap.isEmpty()) {
                        double[] rollingPcts = TrainingMetricsCalculator.calculateRollingZonePercentages(
                                zonePercentMap, date);
                        if (rollingPcts != null) {
                            rollingZoneLowPct = rollingPcts[0];
                            rollingZoneModPct = rollingPcts[1];
                            rollingZoneHighPct = rollingPcts[2];
                        }
                    }

                    trimpRepo.updateTrainingMetricsWithInsert(
                            deviceId,
                            methodId,
                            date,
                            effectiveTrimpScore,
                            effectiveScoreLow,
                            effectiveScoreMod,
                            effectiveScoreHigh,
                            effectiveTimeLow,
                            effectiveTimeMod,
                            effectiveTimeHigh,
                            zoneLowPct,
                            zoneModPct,
                            zoneHighPct,
                            rollingZoneLowPct,
                            rollingZoneModPct,
                            rollingZoneHighPct,
                            rollingScorePaiLow,
                            rollingScorePaiMod,
                            rollingScorePaiHigh,
                            rollingScoreLowEwma,
                            rollingScoreModEwma,
                            rollingScoreHighEwma,
                            rollingTimeLow,
                            rollingTimeMod,
                            rollingTimeHigh,
                            polarizedScore,
                            rollingPolarizedScore,
                            rollingAchievementLow,
                            rollingAchievementMod,
                            rollingAchievementHigh,
                            dailyAchievementLow,
                            dailyAchievementMod,
                            dailyAchievementHigh,
                            ewma7d,
                            ewma30d,
                            acwrEwma
                    );
                }
            }
        }

        AppLogger.i(TAG, "=== TRAINING METRICS SUMMARY ===");
        AppLogger.i(TAG, String.format("Total days processed: %d", totalDaysProcessed));
        AppLogger.i(TAG, String.format("Days with activity: %d (%.1f%%)",
                daysWithActivity,
                totalDaysProcessed > 0 ? (daysWithActivity * 100.0 / totalDaysProcessed) : 0));

        perf.addMetric("daysProcessed", totalDaysProcessed);
        perf.addMetric("daysWithActivity", daysWithActivity);
        perf.addMetric("incremental", isIncremental);
        perf.stop();
    }

    private double[] loadEwmaForDate(TrimpRepository trimpRepo, int deviceId, int methodId, LocalDate date) {
        int dateInt = localDateToInt(date);

        String sql = "SELECT TRIMP_EWMA_7D, TRIMP_EWMA_30D FROM " +
                AppConstants.Tables.DAILY_TRAINING_METRICS +
                " WHERE DEVICE_ID = ? AND METHOD_ID = ? AND LOCAL_DATE = ?";

        try (Cursor cursor = paiesqueDBManager.getWritableDatabase().rawQuery(sql,
                new String[]{String.valueOf(deviceId), String.valueOf(methodId), String.valueOf(dateInt)})) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0) && !cursor.isNull(1)) {
                double ewma7d = cursor.getDouble(0);
                double ewma30d = cursor.getDouble(1);
                return new double[]{ewma7d, ewma30d};
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error loading EWMA state for date " + date, e);
        }
        return null;
    }

    // ========== RHR CALCULATION (STREAMING) ==========

    public RhrResult calculateRHR(int deviceId, CalculationProgressListener listener) {
        PerformanceTracker perf = new PerformanceTracker(TAG, "RHR calculation");
        perf.addMetric("deviceId", deviceId);

        String recoverySource = settingsManager.getRecoveryDataSource();
        int effectiveDeviceId = AppConstants.RecoveryDataSource.ALWAYS_ALL.equals(recoverySource) ? -1 : deviceId;

        AppLogger.i(TAG, "=== RHR calculation (streaming) ===");
        AppLogger.i(TAG, String.format("Device: %d (effective: %d)", deviceId, effectiveDeviceId));

        TimestampRepository timestampRepo = paiesqueDBManager.getTimestampRepository();
        if (timestampRepo == null) {
            AppLogger.e(TAG, "TimestampRepository not available");
            return null;
        }

        long lastProcessedTimestamp = timestampRepo.getLastProcessedTimestamp(effectiveDeviceId,
                AppConstants.TimestampTable.Types.RHR);
        long maxTimestamp = timestampRepo.getMaxHeartRateTimestamp(effectiveDeviceId);

        if (maxTimestamp <= lastProcessedTimestamp) {
            AppLogger.d(TAG, "No new RHR data for device=" + effectiveDeviceId);
            return null;
        }

        int startLocalDate = timestampRepo.getStartLocalDateForNewData(effectiveDeviceId,
                lastProcessedTimestamp, AppConstants.Tables.HEART_RATE_SAMPLES);

        if (startLocalDate == 0 && maxTimestamp > lastProcessedTimestamp) {
            startLocalDate = getLocalDateFromTimestamp(lastProcessedTimestamp);
        }

        int upperBound = getRhrUpperBound(effectiveDeviceId);

        AppLogger.d(TAG, String.format("Streaming RHR data: device=%d, startDate=%d, upperBound=%d",
                effectiveDeviceId, startLocalDate, upperBound));

        TreeMap<LocalDate, Integer> historicalRHR = paiesqueDBManager.loadHistoricalRHR(effectiveDeviceId);
        boolean isFullRecalculation = (lastProcessedTimestamp == 0);

        RhrRepository rhrRepo = paiesqueDBManager.getRhrRepository();
        if (rhrRepo == null) {
            AppLogger.e(TAG, "RhrRepository not available");
            return null;
        }

        RHRService rhrService = new RHRService(historicalRHR, settingsManager, rhrRepo,
                effectiveDeviceId, isFullRecalculation);

        Map<LocalDate, DailyHeartRates> dailyData = new HashMap<>();
        int[] daysStreamed = {0};

        paiesqueDBManager.streamDailyHeartRatesForRHR(effectiveDeviceId, startLocalDate, upperBound,
                (date, dayData) -> {
                    dailyData.put(date, dayData);
                    daysStreamed[0]++;

                    if (listener != null && daysStreamed[0] % 7 == 0) {
                        listener.onProgressUpdate(5, 7,
                                String.format("RHR: processed %d days", daysStreamed[0]));
                    }
                });

        perf.addMetric("inputDays", daysStreamed[0]);

        if (dailyData.isEmpty()) {
            AppLogger.d(TAG, "No RHR data streamed");
            return null;
        }

        Map<LocalDate, RhrResult> dailyEnhancedRhr = rhrService.calculateEnhancedDailyRHR(dailyData);
        perf.addMetric("newValues", dailyEnhancedRhr.size());

        if (!dailyEnhancedRhr.isEmpty() && timestampRepo != null) {
            long newMaxTimestamp = timestampRepo.getMaxHeartRateTimestamp(effectiveDeviceId);
            if (newMaxTimestamp > 0) {
                timestampRepo.updateLastProcessedTimestamp(effectiveDeviceId,
                        AppConstants.TimestampTable.Types.RHR, newMaxTimestamp);
            }
        }

        dailyEnhancedRhr.forEach((date, result) -> historicalRHR.put(date, result.getRhrValue()));

        RHRSummaryCalculator summaryCalculator = new RHRSummaryCalculator();
        RHRSummary rhrSummary = summaryCalculator.getSummary(historicalRHR, effectiveDeviceId);

        perf.stop();

        return dailyEnhancedRhr.isEmpty() ? null :
                dailyEnhancedRhr.values().stream().reduce((first, second) -> second).orElse(null);
    }

    private int getRhrUpperBound(int deviceId) {
        TreeMap<LocalDate, Integer> historicalRHR = paiesqueDBManager.loadHistoricalRHR(deviceId);

        if (historicalRHR.isEmpty()) {
            return 90;
        }

        List<Integer> recentValues = new ArrayList<>();
        LocalDate cutoff = LocalDate.now().minusDays(30);

        for (Map.Entry<LocalDate, Integer> entry : historicalRHR.entrySet()) {
            if (!entry.getKey().isBefore(cutoff)) {
                recentValues.add(entry.getValue());
            }
        }

        if (recentValues.isEmpty()) {
            recentValues.addAll(historicalRHR.values());
        }

        Collections.sort(recentValues);
        int median = recentValues.get(recentValues.size() / 2);
        return Math.min(100, median + 20);
    }

    // ========== HRV CALCULATION (STREAMING) ==========

    public HrvResult calculateHRV(int deviceId, CalculationProgressListener listener) {
        PerformanceTracker perf = new PerformanceTracker(TAG, "HRV calculation");
        perf.addMetric("deviceId", deviceId);

        String recoverySource = settingsManager.getRecoveryDataSource();
        int effectiveDeviceId = AppConstants.RecoveryDataSource.ALWAYS_ALL.equals(recoverySource) ? -1 : deviceId;

        AppLogger.i(TAG, "=== HRV calculation (streaming) ===");
        AppLogger.i(TAG, String.format("Device: %d (effective: %d)", deviceId, effectiveDeviceId));

        TimestampRepository timestampRepo = paiesqueDBManager.getTimestampRepository();
        if (timestampRepo == null) {
            AppLogger.e(TAG, "TimestampRepository not available");
            return null;
        }

        long lastProcessedTimestamp = timestampRepo.getLastProcessedTimestamp(effectiveDeviceId,
                AppConstants.TimestampTable.Types.HRV);
        long maxTimestamp = timestampRepo.getMaxHrvTimestamp(effectiveDeviceId);

        if (maxTimestamp <= lastProcessedTimestamp) {
            AppLogger.d(TAG, "No new HRV data for device=" + effectiveDeviceId);
            return null;
        }

        int startLocalDate = timestampRepo.getStartLocalDateForNewData(effectiveDeviceId,
                lastProcessedTimestamp, AppConstants.Tables.HRV_SAMPLES);

        if (startLocalDate == 0 && maxTimestamp > lastProcessedTimestamp) {
            startLocalDate = getLocalDateFromTimestamp(lastProcessedTimestamp);
        }

        AppLogger.d(TAG, String.format("Streaming HRV data: device=%d, startDate=%d",
                effectiveDeviceId, startLocalDate));

        TreeMap<LocalDate, Double> historicalHRV = paiesqueDBManager.loadHistoricalHRV(effectiveDeviceId);
        boolean isFullRecalculation = (lastProcessedTimestamp == 0);

        DailyHrvRepository dailyHrvRepo = paiesqueDBManager.getDailyHrvRepository();
        if (dailyHrvRepo == null) {
            AppLogger.e(TAG, "DailyHrvRepository not available");
            return null;
        }

        HrvService hrvService = new HrvService(historicalHRV, settingsManager, dailyHrvRepo,
                effectiveDeviceId, isFullRecalculation);

        Map<LocalDate, List<HrvReading>> dailyData = new HashMap<>();
        int[] daysStreamed = {0};
        int[] totalReadings = {0};

        paiesqueDBManager.streamDailyHRVReadings(effectiveDeviceId, startLocalDate,
                (date, readings) -> {
                    dailyData.put(date, readings);
                    daysStreamed[0]++;
                    totalReadings[0] += readings.size();

                    if (listener != null && daysStreamed[0] % 7 == 0) {
                        listener.onProgressUpdate(6, 7,
                                String.format("HRV: processed %d days", daysStreamed[0]));
                    }
                });

        perf.addMetric("inputDays", daysStreamed[0]);
        perf.addMetric("totalReadings", totalReadings[0]);

        if (dailyData.isEmpty()) {
            AppLogger.d(TAG, "No HRV data streamed");
            return null;
        }

        Map<LocalDate, HrvResult> dailyHRV = hrvService.calculateDailyHRV(dailyData);
        perf.addMetric("newValues", dailyHRV.size());

        if (!dailyHRV.isEmpty() && timestampRepo != null) {
            long newMaxTimestamp = timestampRepo.getMaxHrvTimestamp(effectiveDeviceId);
            if (newMaxTimestamp > 0) {
                timestampRepo.updateLastProcessedTimestamp(effectiveDeviceId,
                        AppConstants.TimestampTable.Types.HRV, newMaxTimestamp);
            }
        }

        perf.stop();

        return dailyHRV.isEmpty() ? null :
                dailyHRV.values().stream().reduce((first, second) -> second).orElse(null);
    }

    // ========== HELPER METHODS ==========

    private int calculateDatabaseFilterHR() {
        int hrRest = settingsManager.getManualRHR();
        int hrMax = settingsManager.getManualHrmax();

        String[] thresholdTypes = {
                settingsManager.getTrimpThresholdMethod1(),
                settingsManager.getTrimpThresholdMethod2(),
                settingsManager.getTrimpThresholdMethod3(),
                settingsManager.getTrimpThresholdMethod4()
        };

        int minThreshold = Integer.MAX_VALUE;
        for (String type : thresholdTypes) {
            int thresholdBpm = convertThresholdToBpm(type, hrRest, hrMax);
            if (thresholdBpm < minThreshold) {
                minThreshold = thresholdBpm;
            }
        }

        return Math.max((int) (minThreshold * 0.8), hrRest);
    }

    private int convertThresholdToBpm(String thresholdType, int hrRest, int hrMax) {
        switch (thresholdType) {
            case AppConstants.TrimpThresholdTypes.HRREST:
                return hrRest;
            case AppConstants.TrimpThresholdTypes.HRMAX_50:
                return (int) Math.round(hrMax * 0.5);
            case AppConstants.TrimpThresholdTypes.HRR_50:
                return hrRest + (int) Math.round((hrMax - hrRest) * 0.5);
            default:
                return hrRest;
        }
    }

    private int getLocalDateFromTimestamp(long timestampSeconds) {
        try {
            Instant instant = Instant.ofEpochSecond(timestampSeconds);
            LocalDate date = instant.atZone(ZoneId.systemDefault()).toLocalDate();
            return date.getYear() * 10000 + date.getMonthValue() * 100 + date.getDayOfMonth();
        } catch (Exception e) {
            AppLogger.e(TAG, "Error converting timestamp to local date: " + timestampSeconds, e);
            return 0;
        }
    }

    private LocalDate intToLocalDate(int dateInt) {
        if (dateInt <= 0) {
            return null;
        }
        try {
            int year = dateInt / 10000;
            int month = (dateInt % 10000) / 100;
            int day = dateInt % 100;
            return LocalDate.of(year, month, day);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error parsing date: " + dateInt, e);
            return null;
        }
    }

    private int localDateToInt(LocalDate date) {
        return date.getYear() * 10000 + date.getMonthValue() * 100 + date.getDayOfMonth();
    }

    // ========== PUBLIC UTILITY METHODS ==========

    public int countHeartRateSamples(int deviceId, long startTimestamp, long endTimestamp) {
        return paiesqueDBManager.countHeartRateSamples(deviceId, startTimestamp, endTimestamp);
    }

    public int deleteHeartRateSamples(int deviceId, long startTimestamp, long endTimestamp) {
        return paiesqueDBManager.deleteHeartRateSamples(deviceId, startTimestamp, endTimestamp);
    }

    public PaiesqueDBManager getPaiesqueDBManager() {
        return paiesqueDBManager;
    }

    public SettingsManager getSettingsManager() {
        return settingsManager;
    }

    public ExecutorService getBackgroundExecutor() {
        return backgroundExecutor;
    }

    public void closeDatabase() {
        if (paiesqueDBManager != null) {
            paiesqueDBManager.close();
        }
        if (healthConnectDataSource != null) {
            healthConnectDataSource.shutdown();
        }
    }

    public void cleanup() {
        AppLogger.d(TAG, "Cleaning up DataManager");
        closeDatabase();
        if (backgroundExecutor != null && !backgroundExecutor.isShutdown()) {
            backgroundExecutor.shutdown();
        }
    }

    public void cleanupAfterDelete() {
        if (this.paiesqueDBManager != null) {
            this.paiesqueDBManager.resetDatabase();
        }
        AppLogger.d(TAG, "DataManager cleanup after delete completed");
    }
}