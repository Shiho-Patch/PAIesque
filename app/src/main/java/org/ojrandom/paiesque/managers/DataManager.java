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
import java.util.concurrent.atomic.AtomicLong;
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
            AppLogger.w(TAG, "Sync already in progress (CAS failed), skipping");
            if (listener != null) {
                listener.onError("Sync already in progress");
                listener.onComplete(false);
            }
            return false;
        }

        PerformanceTracker perf = new PerformanceTracker(TAG, "HealthConnect sync (collection)");
        AppLogger.i(TAG, "=== Health Connect import started (collection mode) ===");

        final DatabaseProgressListener finalListener = listener;

        backgroundExecutor.execute(() -> {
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

                final List<HeartRateRecord> allHeartRateRecords = new ArrayList<>();
                final List<HeartRateVariabilityRmssdRecord> allHrvRecords = new ArrayList<>();
                final AtomicBoolean hasError = new AtomicBoolean(false);
                final String[] errorMessage = {null};

                // ========== STEP 1: Collect Heart Rate Records with Idle Timeout ==========
                runOnUiThread(() -> {
                    if (finalListener != null)
                        finalListener.onProgress("Reading heart rate data...");
                });

                final AtomicBoolean hrCompleted = new AtomicBoolean(false);
                final AtomicLong hrLastPageTime = new AtomicLong(System.currentTimeMillis());
                final int IDLE_TIMEOUT_SECONDS = 60;

                // Start watchdog thread for heart rate collection
                Thread hrWatchdog = new Thread(() -> {
                    while (!hrCompleted.get() && !hasError.get()) {
                        long idleTime = System.currentTimeMillis() - hrLastPageTime.get();
                        if (idleTime > IDLE_TIMEOUT_SECONDS * 1000) {
                            AppLogger.e(TAG, "Heart rate collection stalled - no page received for " + IDLE_TIMEOUT_SECONDS + " seconds");
                            hasError.set(true);
                            errorMessage[0] = "Heart rate sync stalled - no data received for " + IDLE_TIMEOUT_SECONDS + " seconds";
                            break;
                        }
                        try {
                            Thread.sleep(5000); // Check every 5 seconds
                        } catch (InterruptedException e) {
                            break;
                        }
                    }
                });
                hrWatchdog.start();

                HealthConnectHelper.PageCallback<HeartRateRecord> hrCallback =
                        new HealthConnectHelper.PageCallback<HeartRateRecord>() {
                            @Override
                            public void onPage(List<HeartRateRecord> page, int pageNumber) {
                                hrLastPageTime.set(System.currentTimeMillis());
                                synchronized (allHeartRateRecords) {
                                    allHeartRateRecords.addAll(page);
                                }
                                runOnUiThread(() -> {
                                    if (finalListener != null)
                                        finalListener.onProgress("Heart rate: " + allHeartRateRecords.size() + " records (page " + pageNumber + ")");
                                });
                            }

                            @Override
                            public void onComplete(int totalPages, int totalRecords) {
                                AppLogger.i(TAG, "Heart rate collection complete: " + allHeartRateRecords.size() + " records");
                                hrCompleted.set(true);
                                hrWatchdog.interrupt();
                            }

                            @Override
                            public void onError(Exception e) {
                                AppLogger.e(TAG, "Heart rate collection error", e);
                                hasError.set(true);
                                errorMessage[0] = "Heart rate read error: " + e.getMessage();
                                hrCompleted.set(true);
                                hrWatchdog.interrupt();
                            }
                        };

                if (isFirstImport) {
                    healthConnectDataSource.streamAllHeartRateRecords(hrCallback);
                } else {
                    healthConnectDataSource.streamHeartRateRecordsSince(lastSync, hrCallback);
                }

                // Wait for heart rate collection to complete (no timeout - watchdog handles stall detection)
                try {
                    hrWatchdog.join();
                } catch (InterruptedException e) {
                    AppLogger.e(TAG, "Heart rate watchdog interrupted", e);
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

                // ========== STEP 2: Collect HRV Records with Idle Timeout ==========
                runOnUiThread(() -> {
                    if (finalListener != null)
                        finalListener.onProgress("Reading HRV data...");
                });

                final AtomicBoolean hrvCompleted = new AtomicBoolean(false);
                final AtomicLong hrvLastPageTime = new AtomicLong(System.currentTimeMillis());

                // Start watchdog thread for HRV collection
                Thread hrvWatchdog = new Thread(() -> {
                    while (!hrvCompleted.get() && !hasError.get()) {
                        long idleTime = System.currentTimeMillis() - hrvLastPageTime.get();
                        if (idleTime > IDLE_TIMEOUT_SECONDS * 1000) {
                            AppLogger.e(TAG, "HRV collection stalled - no page received for " + IDLE_TIMEOUT_SECONDS + " seconds");
                            hasError.set(true);
                            errorMessage[0] = "HRV sync stalled - no data received for " + IDLE_TIMEOUT_SECONDS + " seconds";
                            break;
                        }
                        try {
                            Thread.sleep(5000);
                        } catch (InterruptedException e) {
                            break;
                        }
                    }
                });
                hrvWatchdog.start();

                HealthConnectHelper.PageCallback<HeartRateVariabilityRmssdRecord> hrvCallback =
                        new HealthConnectHelper.PageCallback<HeartRateVariabilityRmssdRecord>() {
                            @Override
                            public void onPage(List<HeartRateVariabilityRmssdRecord> page, int pageNumber) {
                                hrvLastPageTime.set(System.currentTimeMillis());
                                synchronized (allHrvRecords) {
                                    allHrvRecords.addAll(page);
                                }
                                runOnUiThread(() -> {
                                    if (finalListener != null)
                                        finalListener.onProgress("HRV: " + allHrvRecords.size() + " records (page " + pageNumber + ")");
                                });
                            }

                            @Override
                            public void onComplete(int totalPages, int totalRecords) {
                                AppLogger.i(TAG, "HRV collection complete: " + allHrvRecords.size() + " records");
                                hrvCompleted.set(true);
                                hrvWatchdog.interrupt();
                            }

                            @Override
                            public void onError(Exception e) {
                                AppLogger.e(TAG, "HRV collection error", e);
                                hasError.set(true);
                                errorMessage[0] = "HRV read error: " + e.getMessage();
                                hrvCompleted.set(true);
                                hrvWatchdog.interrupt();
                            }
                        };

                if (isFirstImport) {
                    healthConnectDataSource.streamAllHrvRecords(hrvCallback);
                } else {
                    healthConnectDataSource.streamHrvRecordsSince(lastSync, hrvCallback);
                }

                // Wait for HRV collection to complete
                try {
                    hrvWatchdog.join();
                } catch (InterruptedException e) {
                    AppLogger.e(TAG, "HRV watchdog interrupted", e);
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

                // ========== STEP 3: Process All Collected Data ==========
                runOnUiThread(() -> {
                    if (finalListener != null)
                        finalListener.onProgress("Processing collected data...");
                });

                int heartRateCount = 0;
                int hrvCount = 0;
                int deviceCount = 0;

                paiesqueDBManager.getWritableDatabase().beginTransaction();
                try {
                    if (!allHeartRateRecords.isEmpty()) {
                        runOnUiThread(() -> {
                            if (finalListener != null)
                                finalListener.onProgress("Processing heart rate records...");
                        });

                        Map<String, HealthConnectHelper.HealthConnectDevice> healthConnectDevices =
                                healthConnectDataSource.extractDevicesFromRecords(allHeartRateRecords);

                        if (!healthConnectDevices.isEmpty()) {
                            DeviceRepository deviceRepo = paiesqueDBManager.getDeviceRepository();
                            if (deviceRepo != null) {
                                for (HealthConnectHelper.HealthConnectDevice device : healthConnectDevices.values()) {
                                    Long existingId = deviceRepo.findDeviceByManufacturerAndModel(
                                            device.getManufacturer(), device.getModel());
                                    if (existingId == null) {
                                        long newId = deviceRepo.insertDevice(device);
                                        AppLogger.i(TAG, "Created device: " + device.getModel() + " (ID: " + newId + ")");
                                        deviceCount++;
                                    }
                                }

                                Map<String, Long> deviceIdMap = deviceRepo.getDeviceIdMapping(healthConnectDevices);
                                Map<String, List<HealthConnectHelper.HeartRateSample>> batches =
                                        healthConnectDataSource.prepareHeartRateBatches(allHeartRateRecords, healthConnectDevices);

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
                                            deviceNames.put(deviceId, healthConnectDevices.get(entry.getKey()).getModel());
                                        }
                                    }

                                    if (!deviceBatches.isEmpty()) {
                                        HeartRateRepository heartRateRepo = paiesqueDBManager.getHeartRateRepository();
                                        if (heartRateRepo != null) {
                                            heartRateCount = heartRateRepo.processHeartRateBatches(deviceBatches, deviceNames);
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (!allHrvRecords.isEmpty()) {
                        runOnUiThread(() -> {
                            if (finalListener != null)
                                finalListener.onProgress("Processing HRV records...");
                        });

                        Map<String, HealthConnectHelper.HealthConnectDevice> hrvDevices =
                                healthConnectDataSource.extractDevicesFromHrvRecords(allHrvRecords);

                        if (!hrvDevices.isEmpty()) {
                            DeviceRepository deviceRepo = paiesqueDBManager.getDeviceRepository();
                            if (deviceRepo != null) {
                                for (HealthConnectHelper.HealthConnectDevice device : hrvDevices.values()) {
                                    Long existingId = deviceRepo.findDeviceByManufacturerAndModel(
                                            device.getManufacturer(), device.getModel());
                                    if (existingId == null) {
                                        deviceRepo.insertDevice(device);
                                    }
                                }

                                Map<String, Long> deviceIdMap = deviceRepo.getDeviceIdMapping(hrvDevices);
                                Map<String, List<HealthConnectHelper.HrvSample>> batches =
                                        healthConnectDataSource.prepareHrvBatches(allHrvRecords, hrvDevices);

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
                                            deviceNames.put(deviceId, hrvDevices.get(entry.getKey()).getModel());
                                        }
                                    }

                                    if (!deviceBatches.isEmpty()) {
                                        HrvRepository hrvRepo = paiesqueDBManager.getHrvRepository();
                                        if (hrvRepo != null) {
                                            hrvCount = hrvRepo.processHrvBatches(deviceBatches, deviceNames);
                                        }
                                    }
                                }
                            }
                        }
                    }

                    paiesqueDBManager.getWritableDatabase().setTransactionSuccessful();
                    AppLogger.i(TAG, String.format("Stored %d heart rate records, %d HRV records", heartRateCount, hrvCount));

                } catch (Exception e) {
                    AppLogger.e(TAG, "Error processing collected data", e);
                    hasError.set(true);
                    errorMessage[0] = "Processing error: " + e.getMessage();
                } finally {
                    try {
                        if (paiesqueDBManager.getWritableDatabase().inTransaction()) {
                            paiesqueDBManager.getWritableDatabase().endTransaction();
                        }
                    } catch (Exception e) {
                        AppLogger.e(TAG, "Error ending transaction", e);
                    }
                }

                boolean actuallyGotData = (heartRateCount > 0) || (hrvCount > 0);
                if (!hasError.get() && actuallyGotData) {
                    updateHealthConnectSyncCheckpoint();
                    AppLogger.d(TAG, "Updated Health Connect sync checkpoint");
                } else if (!hasError.get() && !actuallyGotData) {
                    AppLogger.w(TAG, "Skipping sync checkpoint update - no data received");
                }

                isSyncInProgress.set(false);
                perf.addMetric("heartRateRecords", allHeartRateRecords.size());
                perf.addMetric("hrvRecords", allHrvRecords.size());
                perf.addMetric("heartRateInserted", heartRateCount);
                perf.addMetric("hrvInserted", hrvCount);
                perf.stop();

                final boolean success = !hasError.get() && actuallyGotData;
                final String finalError = errorMessage[0];

                runOnUiThread(() -> {
                    if (finalListener != null) {
                        if (success) {
                            finalListener.onComplete(true);
                        } else if (hasError.get()) {
                            finalListener.onError(finalError);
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
        AppLogger.i(TAG, "Updated Health Connect sync checkpoint to: " + currentTime +
                " (" + new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new java.util.Date(currentTime)) + ")");
    }

    public boolean isHealthConnectAvailable() {
        return healthConnectDataSource.isHealthConnectAvailable();
    }

    @Deprecated
    public synchronized boolean initializeDatabase(Uri databaseUri, DatabaseProgressListener listener) {
        AppLogger.w(TAG, "Gadgetbridge import is no longer supported");
        if (listener != null) {
            listener.onError("Gadgetbridge import is no longer supported. Please use Health Connect or restore a backup.");
            listener.onComplete(false);
        }
        return false;
    }

    public Map<LocalDate, DailyHeartRates> loadDailyHeartRatesForRHR(int deviceId) {
        String recoverySource = settingsManager.getRecoveryDataSource();
        int actualDeviceId;

        if (AppConstants.RecoveryDataSource.ALWAYS_ALL.equals(recoverySource)) {
            actualDeviceId = -1;
            AppLogger.d(TAG, "RHR source: ALWAYS_ALL, using deviceId=-1 (original=" + deviceId + ")");
        } else {
            actualDeviceId = deviceId;
            AppLogger.d(TAG, "RHR source: SAME_AS_TRAINING, using deviceId=" + deviceId);
        }

        TimestampRepository timestampRepo = paiesqueDBManager.getTimestampRepository();
        if (timestampRepo == null) {
            AppLogger.e(TAG, "TimestampRepository not available");
            return new HashMap<>();
        }

        long lastProcessedTimestamp = timestampRepo.getLastProcessedTimestamp(actualDeviceId,
                AppConstants.TimestampTable.Types.RHR);
        long maxTimestamp = timestampRepo.getMaxHeartRateTimestamp(actualDeviceId);

        if (maxTimestamp <= lastProcessedTimestamp) {
            AppLogger.d(TAG, "No new RHR data for device=" + actualDeviceId +
                    ", maxTimestamp=" + maxTimestamp +
                    ", lastProcessed=" + lastProcessedTimestamp);
            return new HashMap<>();
        }

        int startLocalDate = timestampRepo.getStartLocalDateForNewData(actualDeviceId,
                lastProcessedTimestamp, AppConstants.Tables.HEART_RATE_SAMPLES);

        if (startLocalDate == 0 && maxTimestamp > lastProcessedTimestamp) {
            startLocalDate = getLocalDateFromTimestamp(lastProcessedTimestamp);
            AppLogger.d(TAG, "RHR: New data within same LOCAL_DATE, using startLocalDate=" + startLocalDate);
        }

        int upperBound = getRhrUpperBound(actualDeviceId);

        AppLogger.d(TAG, "Loading RHR data for device=" + actualDeviceId +
                ", lastProcessedTimestamp=" + lastProcessedTimestamp +
                ", maxTimestamp=" + maxTimestamp +
                ", startLocalDate=" + startLocalDate +
                ", upperBound=" + upperBound + " bpm");

        return paiesqueDBManager.getDailyHeartRatesForRHR(actualDeviceId, startLocalDate, upperBound);
    }

    private int getRhrUpperBound(int deviceId) {
        TreeMap<LocalDate, Integer> historicalRHR = paiesqueDBManager.loadHistoricalRHR(deviceId);

        if (historicalRHR.isEmpty()) {
            AppLogger.d(TAG, "No historical RHR data, using default upper bound: 90 bpm");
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

        int upperBound = Math.min(100, median + 20);

        AppLogger.d(TAG, "Calculated RHR upper bound: " + upperBound + " bpm (median=" + median + ")");
        return upperBound;
    }

    public Map<LocalDate, DailyHeartRates> loadDailyHeartRatesForTRIMP(int deviceId) {
        TimestampRepository timestampRepo = paiesqueDBManager.getTimestampRepository();
        if (timestampRepo == null) {
            AppLogger.e(TAG, "TimestampRepository not available");
            return new HashMap<>();
        }

        long lastProcessedTimestamp = timestampRepo.getLastProcessedTimestamp(deviceId,
                AppConstants.TimestampTable.Types.TRIMP);
        long maxTimestamp = timestampRepo.getMaxHeartRateTimestamp(deviceId);

        if (maxTimestamp <= lastProcessedTimestamp) {
            AppLogger.d(TAG, "No new TRIMP data for device=" + deviceId +
                    ", maxTimestamp=" + maxTimestamp +
                    ", lastProcessed=" + lastProcessedTimestamp);
            return new HashMap<>();
        }

        int startLocalDate = timestampRepo.getStartLocalDateForNewData(deviceId,
                lastProcessedTimestamp, AppConstants.Tables.HEART_RATE_SAMPLES);

        if (startLocalDate == 0 && maxTimestamp > lastProcessedTimestamp) {
            startLocalDate = getLocalDateFromTimestamp(lastProcessedTimestamp);
            AppLogger.d(TAG, "New data within same LOCAL_DATE, using startLocalDate=" + startLocalDate +
                    " from lastProcessedTimestamp=" + lastProcessedTimestamp);
        }

        int filterHR = calculateDatabaseFilterHR();

        AppLogger.d(TAG, "Loading TRIMP data for device=" + deviceId +
                ", lastProcessedTimestamp=" + lastProcessedTimestamp +
                ", maxTimestamp=" + maxTimestamp +
                ", startLocalDate=" + startLocalDate +
                ", filter=" + filterHR + "bpm");

        return paiesqueDBManager.getDailyHeartRates(deviceId, startLocalDate, filterHR);
    }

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

        int filterHR = (int) (minThreshold * 0.8);
        filterHR = Math.max(filterHR, hrRest);

        return filterHR;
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

    public Map<LocalDate, List<HrvReading>> loadDailyHRVReadingsForHRV(int deviceId) {
        String recoverySource = settingsManager.getRecoveryDataSource();
        int actualDeviceId;

        if (AppConstants.RecoveryDataSource.ALWAYS_ALL.equals(recoverySource)) {
            actualDeviceId = -1;
            AppLogger.d(TAG, "HRV source: ALWAYS_ALL, using deviceId=-1 (original=" + deviceId + ")");
        } else {
            actualDeviceId = deviceId;
            AppLogger.d(TAG, "HRV source: SAME_AS_TRAINING, using deviceId=" + deviceId);
        }

        TimestampRepository timestampRepo = paiesqueDBManager.getTimestampRepository();
        if (timestampRepo == null) {
            AppLogger.e(TAG, "TimestampRepository not available");
            return new HashMap<>();
        }

        long lastProcessedTimestamp = timestampRepo.getLastProcessedTimestamp(actualDeviceId,
                AppConstants.TimestampTable.Types.HRV);
        long maxTimestamp = timestampRepo.getMaxHrvTimestamp(actualDeviceId);

        if (maxTimestamp <= lastProcessedTimestamp) {
            AppLogger.d(TAG, "No new HRV data for device=" + actualDeviceId +
                    ", maxTimestamp=" + maxTimestamp +
                    ", lastProcessed=" + lastProcessedTimestamp);
            return new HashMap<>();
        }

        int startLocalDate = timestampRepo.getStartLocalDateForNewData(actualDeviceId,
                lastProcessedTimestamp, AppConstants.Tables.HRV_SAMPLES);

        if (startLocalDate == 0 && maxTimestamp > lastProcessedTimestamp) {
            startLocalDate = getLocalDateFromTimestamp(lastProcessedTimestamp);
            AppLogger.d(TAG, "HRV: New data within same LOCAL_DATE, using startLocalDate=" + startLocalDate);
        }

        AppLogger.d(TAG, "Loading HRV data for device=" + actualDeviceId +
                ", lastProcessedTimestamp=" + lastProcessedTimestamp +
                ", maxTimestamp=" + maxTimestamp +
                ", startLocalDate=" + startLocalDate);

        return paiesqueDBManager.getDailyHRVReadings(actualDeviceId, startLocalDate);
    }

    public TrimpCalculationResult calculateDailyTrimpOnly(
            Map<LocalDate, DailyHeartRates> dailyData, int deviceId) {
        PerformanceTracker perf = new PerformanceTracker(TAG, "Daily TRIMP calculation");

        AppLogger.i(TAG, "=== DAILY TRIMP CALCULATION ===");
        AppLogger.i(TAG, String.format("Processing %d new days for device %d", dailyData.size(), deviceId));

        int startLocalDate = 0;
        if (!dailyData.isEmpty()) {
            LocalDate firstDate = dailyData.keySet().stream().min(LocalDate::compareTo).orElse(null);
            if (firstDate != null) {
                startLocalDate = localDateToInt(firstDate);
                AppLogger.d(TAG, "First date with new data: " + firstDate + " (" + startLocalDate + ")");
            }
        }

        int restingHR = settingsManager.getRHR();
        int maxHR = settingsManager.getMaxHR();

        AppLogger.i(TAG, String.format("Global settings: RHR=%d bpm, HRmax=%d bpm", restingHR, maxHR));

        AppLogger.d(TAG, String.format("Threshold settings - Cheng: %s, Banister: %s, iTRIMP: %s, PAI: %s",
                settingsManager.getTrimpThresholdMethod3(),
                settingsManager.getTrimpThresholdMethod1(),
                settingsManager.getTrimpThresholdMethod2(),
                settingsManager.getTrimpThresholdMethod4()));

        TrimpCalculator trimpCalculator = new TrimpCalculator(restingHR, maxHR, settingsManager);

        Map<LocalDate, Map<Integer, TrimpCalculator.DailyTrimpResult>> allDailyResults = new HashMap<>();

        double minTrimp = Double.MAX_VALUE;
        double maxTrimp = 0;
        LocalDate minDate = null;
        LocalDate maxDate = null;

        long chengTotal = 0;
        long banisterTotal = 0;
        long itrimpTotal = 0;
        long paiTotal = 0;
        int totalRecords = 0;

        if (!dailyData.isEmpty()) {
            int daysProcessed = 0;
            int daysSkipped = 0;

            for (Map.Entry<LocalDate, DailyHeartRates> entry : dailyData.entrySet()) {
                LocalDate date = entry.getKey();
                DailyHeartRates dailyRates = entry.getValue();
                int readingCount = dailyRates.getCount();
                totalRecords += readingCount;

                if (readingCount < 10) {
                    AppLogger.d(TAG, String.format("Skipping %s: insufficient readings (%d)", date, readingCount));
                    daysSkipped++;
                    continue;
                }

                daysProcessed++;

                List<HRPoint> hrPoints = dailyRates.getRecords().stream()
                        .map(record -> new HRPoint(
                                record.getTimestamp(),
                                record.getHeartRate(),
                                record.getMinutesOfDay()
                        ))
                        .collect(Collectors.toList());

                Map<Integer, TrimpCalculator.DailyTrimpResult> dayResults = new HashMap<>();

                long start = System.currentTimeMillis();
                dayResults.put(AppConstants.TrimpMethods.CHENG,
                        trimpCalculator.calculateDailyTrimp(hrPoints, AppConstants.TrimpMethods.CHENG));
                chengTotal += System.currentTimeMillis() - start;

                start = System.currentTimeMillis();
                dayResults.put(AppConstants.TrimpMethods.BANISTER,
                        trimpCalculator.calculateDailyTrimp(hrPoints, AppConstants.TrimpMethods.BANISTER));
                banisterTotal += System.currentTimeMillis() - start;

                start = System.currentTimeMillis();
                dayResults.put(AppConstants.TrimpMethods.ITRIMP,
                        trimpCalculator.calculateDailyTrimp(hrPoints, AppConstants.TrimpMethods.ITRIMP));
                itrimpTotal += System.currentTimeMillis() - start;

                start = System.currentTimeMillis();
                TrimpCalculator.DailyTrimpResult paiResult =
                        trimpCalculator.calculateDailyTrimp(hrPoints, AppConstants.TrimpMethods.PAI);
                paiTotal += System.currentTimeMillis() - start;
                dayResults.put(AppConstants.TrimpMethods.PAI, paiResult);

                allDailyResults.put(date, dayResults);

                if (paiResult.totalTrimp > maxTrimp) {
                    maxTrimp = paiResult.totalTrimp;
                    maxDate = date;
                }
                if (paiResult.totalTrimp < minTrimp) {
                    minTrimp = paiResult.totalTrimp;
                    minDate = date;
                }

                if (daysProcessed % 7 == 0) {
                    AppLogger.d(TAG, String.format("Progress: processed %d/%d days",
                            daysProcessed, dailyData.size()));
                }
            }

            AppLogger.d(TAG, String.format("Processing summary: %d days processed, %d skipped",
                    daysProcessed, daysSkipped));

            if (!allDailyResults.isEmpty()) {
                AppLogger.i(TAG, String.format("Storing daily TRIMP scores for %d days", allDailyResults.size()));
                paiesqueDBManager.storeDailyTrimpScores(allDailyResults, deviceId);

                TimestampRepository timestampRepo = paiesqueDBManager.getTimestampRepository();
                if (timestampRepo != null) {
                    long maxTimestamp = timestampRepo.getMaxHeartRateTimestamp(deviceId);
                    if (maxTimestamp > 0) {
                        timestampRepo.updateLastProcessedTimestamp(deviceId,
                                AppConstants.TimestampTable.Types.TRIMP, maxTimestamp);
                        AppLogger.d(TAG, "Updated TRIMP timestamp for device " + deviceId + " to " + maxTimestamp);
                    }
                }
            }
        }

        perf.addMetric("deviceId", deviceId);
        perf.addMetric("newDays", allDailyResults.size());
        perf.addMetric("chengMs", chengTotal);
        perf.addMetric("banisterMs", banisterTotal);
        perf.addMetric("itrimpMs", itrimpTotal);
        perf.addMetric("paiMs", paiTotal);
        perf.addMetric("totalRecords", totalRecords);
        perf.stop();

        AppLogger.i(TAG, String.format("=== DAILY TRIMP CALCULATION COMPLETE ==="));
        if (allDailyResults.isEmpty()) {
            AppLogger.i(TAG, "Processed 0 new days for device " + deviceId + ", no TRIMP data available");
        } else {
            AppLogger.i(TAG, "Processed " + allDailyResults.size() + " new days for device " + deviceId +
                    ", TRIMP range: " + minTrimp + "-" + maxTrimp);
        }

        return new TrimpCalculationResult(allDailyResults, startLocalDate);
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
        int daysSingleZone = 0;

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
                    AppLogger.d(TAG, String.format("Loaded EWMA state for method %d from %s: 7d=%.2f, 30d=%.2f",
                            methodId, dayBeforeStart, ewmaValues[0], ewmaValues[1]));

                    historicalTrimp = trimpRepo.loadTrimpScoresFrom(deviceId, methodId, startDate);
                    AppLogger.d(TAG, String.format("Incremental: loaded %d days of TRIMP data for method %d from %s",
                            historicalTrimp.size(), methodId, startDate));
                } else {
                    AppLogger.w(TAG, String.format("No EWMA state found for method %d at %s, falling back to full recalculation",
                            methodId, dayBeforeStart));
                    previousEWMA = null;
                    previousDate = null;
                    historicalTrimp = trimpRepo.loadTrimpScores(deviceId, methodId);
                    AppLogger.d(TAG, String.format("Full recalculation: loaded %d days of TRIMP data for method %d",
                            historicalTrimp.size(), methodId));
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
                AppLogger.d(TAG, String.format("Full recalculation: loaded %d days of TRIMP data for method %d",
                        historicalTrimp.size(), methodId));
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

                    if (zoneAchievement != null) {
                        if ((zoneAchievement[0] > 0 && zoneAchievement[1] == 0 && zoneAchievement[2] == 0) ||
                                (zoneAchievement[0] == 0 && zoneAchievement[1] > 0 && zoneAchievement[2] == 0) ||
                                (zoneAchievement[0] == 0 && zoneAchievement[1] == 0 && zoneAchievement[2] > 0)) {
                            daysSingleZone++;
                        }
                    }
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

    private int localDateToInt(LocalDate date) {
        return date.getYear() * 10000 + date.getMonthValue() * 100 + date.getDayOfMonth();
    }

    public void calculateTRIMP(Map<LocalDate, DailyHeartRates> dailyData, int deviceId) {
        PerformanceTracker totalPerf = new PerformanceTracker(TAG, "TRIMP total for device " + deviceId);

        TrimpCalculationResult result = calculateDailyTrimpOnly(dailyData, deviceId);
        Map<LocalDate, Map<Integer, TrimpCalculator.DailyTrimpResult>> dailyResults = result.dailyResults;
        int startLocalDate = result.startLocalDate;

        if (!dailyResults.isEmpty()) {
            calculateTrainingMetrics(dailyResults, deviceId, startLocalDate);
        }

        totalPerf.stop();
    }

    public RhrResult calculateRHR(Map<LocalDate, DailyHeartRates> dailyData, int deviceId) {
        PerformanceTracker perf = new PerformanceTracker(TAG, "RHR calculation");
        perf.addMetric("deviceId", deviceId);
        perf.addMetric("inputDays", dailyData.size());

        String recoverySource = settingsManager.getRecoveryDataSource();
        int effectiveDeviceId;
        if (AppConstants.RecoveryDataSource.ALWAYS_ALL.equals(recoverySource)) {
            effectiveDeviceId = -1;
        } else {
            effectiveDeviceId = deviceId;
        }

        AppLogger.i(TAG, "=== RHR calculation ===");
        AppLogger.i(TAG, String.format("Requested device ID: %d, Effective device ID: %d, Recovery source: %s",
                deviceId, effectiveDeviceId, recoverySource));
        AppLogger.i(TAG, String.format("Sleep window: %02d:%02d - %02d:%02d (%d minutes total)",
                settingsManager.getSleepStartHour(),
                settingsManager.getSleepStartMinute(),
                settingsManager.getSleepEndHour(),
                settingsManager.getSleepEndMinute(),
                calculateSleepWindowMinutes()));
        AppLogger.i(TAG, String.format("EWMA windows: acute=%d days, chronic=%d days",
                settingsManager.getRhrHrvAcuteWindow(),
                settingsManager.getRhrHrvChronicWindow()));

        long startTime = System.currentTimeMillis();

        TreeMap<LocalDate, Integer> historicalRHR = paiesqueDBManager.loadHistoricalRHR(effectiveDeviceId);
        perf.addMetric("historicalSize", historicalRHR.size());

        AppLogger.i(TAG, String.format("Loaded %d historical RHR records for device=%d",
                historicalRHR.size(), effectiveDeviceId));

        if (!historicalRHR.isEmpty()) {
            AppLogger.d(TAG, String.format("Historical RHR range: %s to %s (values: %d-%d bpm)",
                    historicalRHR.firstKey(), historicalRHR.lastKey(),
                    historicalRHR.firstEntry().getValue(), historicalRHR.lastEntry().getValue()));
        }

        RhrRepository rhrRepo = paiesqueDBManager.getRhrRepository();
        if (rhrRepo == null) {
            AppLogger.e(TAG, "RhrRepository not available - cannot calculate RHR");
            return null;
        }

        TimestampRepository timestampRepo = paiesqueDBManager.getTimestampRepository();
        long lastProcessedTimestamp = 0;
        if (timestampRepo != null) {
            lastProcessedTimestamp = timestampRepo.getLastProcessedTimestamp(effectiveDeviceId,
                    AppConstants.TimestampTable.Types.RHR);
        }
        boolean isFullRecalculation = (lastProcessedTimestamp == 0);

        AppLogger.i(TAG, String.format("RHR calculation mode: %s (lastProcessedTimestamp=%d)",
                isFullRecalculation ? "FULL RECALCULATION" : "INCREMENTAL",
                lastProcessedTimestamp));

        AppLogger.i(TAG, String.format("Processing %d days of heart rate data for RHR calculation",
                dailyData.size()));

        RHRService rhrService = new RHRService(historicalRHR, settingsManager, rhrRepo,
                effectiveDeviceId, isFullRecalculation);
        Map<LocalDate, RhrResult> dailyEnhancedRhr = rhrService.calculateEnhancedDailyRHR(dailyData);
        perf.addMetric("newValues", dailyEnhancedRhr.size());

        AppLogger.i(TAG, String.format("Generated %d new daily RHR values", dailyEnhancedRhr.size()));

        if (!dailyEnhancedRhr.isEmpty()) {
            if (timestampRepo != null) {
                long maxTimestamp = timestampRepo.getMaxHeartRateTimestamp(effectiveDeviceId);
                if (maxTimestamp > 0) {
                    timestampRepo.updateLastProcessedTimestamp(effectiveDeviceId,
                            AppConstants.TimestampTable.Types.RHR, maxTimestamp);
                    AppLogger.d(TAG, "Updated RHR timestamp for device " + effectiveDeviceId + " to " + maxTimestamp);
                }
            }
        }

        dailyEnhancedRhr.forEach((date, result) -> {
            historicalRHR.put(date, result.getRhrValue());
        });

        RHRSummaryCalculator summaryCalculator = new RHRSummaryCalculator();
        RHRSummary rhrSummary = summaryCalculator.getSummary(historicalRHR, effectiveDeviceId);

        int restingHeartRate = rhrSummary.currentBaselineRHR;

        List<LocalDate> sampleDates = dailyEnhancedRhr.keySet().stream()
                .sorted().limit(3).collect(Collectors.toList());
        for (LocalDate sampleDate : sampleDates) {
            RhrResult result = dailyEnhancedRhr.get(sampleDate);
            AppLogger.d(TAG, String.format("Sample RHR - %s: %d bpm from %d readings",
                    sampleDate, result.getRhrValue(), result.getSampleSize()));
        }

        if (!dailyEnhancedRhr.isEmpty()) {
            int min = Integer.MAX_VALUE;
            int max = 0;
            LocalDate minDate = null;
            LocalDate maxDate = null;

            for (Map.Entry<LocalDate, RhrResult> entry : dailyEnhancedRhr.entrySet()) {
                int val = entry.getValue().getRhrValue();
                if (val < min) {
                    min = val;
                    minDate = entry.getKey();
                }
                if (val > max) {
                    max = val;
                    maxDate = entry.getKey();
                }
            }
            AppLogger.d(TAG, String.format("New RHR range: %d-%d bpm (min %s, max %s)",
                    min, max, minDate, maxDate));
        }

        long duration = System.currentTimeMillis() - startTime;
        perf.addMetric("totalTimeMs", duration);

        AppLogger.i(TAG, String.format("RHR calculation complete: baseline=%d bpm, total records=%d, time=%dms",
                restingHeartRate, historicalRHR.size(), duration));

        RhrResult latestDailyResult = dailyEnhancedRhr.isEmpty() ? null :
                dailyEnhancedRhr.values().stream()
                        .reduce((first, second) -> second)
                        .orElse(null);

        if (latestDailyResult != null) {
            AppLogger.i(TAG, String.format("Latest daily RHR: %d bpm", latestDailyResult.getRhrValue()));
        } else {
            AppLogger.i(TAG, String.format("No new daily RHR, returning baseline: %d bpm", restingHeartRate));
        }

        perf.stop();

        return latestDailyResult != null ? latestDailyResult : new RhrResult(restingHeartRate, historicalRHR.size());
    }

    private int calculateSleepWindowMinutes() {
        int startHour = settingsManager.getSleepStartHour();
        int startMinute = settingsManager.getSleepStartMinute();
        int endHour = settingsManager.getSleepEndHour();
        int endMinute = settingsManager.getSleepEndMinute();

        int startTotal = startHour * 60 + startMinute;
        int endTotal = endHour * 60 + endMinute;

        return endTotal - startTotal;
    }

    public HrvResult calculateHRV(Map<LocalDate, List<HrvReading>> dailyData, int deviceId) {
        PerformanceTracker perf = new PerformanceTracker(TAG, "HRV calculation");
        perf.addMetric("deviceId", deviceId);
        perf.addMetric("inputDays", dailyData.size());

        String recoverySource = settingsManager.getRecoveryDataSource();
        int effectiveDeviceId;
        if (AppConstants.RecoveryDataSource.ALWAYS_ALL.equals(recoverySource)) {
            effectiveDeviceId = -1;
        } else {
            effectiveDeviceId = deviceId;
        }

        AppLogger.i(TAG, "=== HRV calculation ===");
        AppLogger.i(TAG, String.format("Requested device ID: %d, Effective device ID: %d, Recovery source: %s",
                deviceId, effectiveDeviceId, recoverySource));
        AppLogger.i(TAG, String.format("Sleep window: %02d:%02d - %02d:%02d (%d minutes total)",
                settingsManager.getSleepStartHour(),
                settingsManager.getSleepStartMinute(),
                settingsManager.getSleepEndHour(),
                settingsManager.getSleepEndMinute(),
                calculateSleepWindowMinutes()));
        AppLogger.i(TAG, String.format("EWMA windows: acute=%d days, chronic=%d days",
                settingsManager.getRhrHrvAcuteWindow(),
                settingsManager.getRhrHrvChronicWindow()));

        long startTime = System.currentTimeMillis();

        TreeMap<LocalDate, Double> historicalHRV = paiesqueDBManager.loadHistoricalHRV(effectiveDeviceId);
        perf.addMetric("historicalSize", historicalHRV.size());

        AppLogger.i(TAG, String.format("Loaded %d historical HRV records for device=%d",
                historicalHRV.size(), effectiveDeviceId));

        if (!historicalHRV.isEmpty()) {
            AppLogger.d(TAG, String.format("Historical HRV range: %s to %s (values: %.1f-%.1f ms)",
                    historicalHRV.firstKey(), historicalHRV.lastKey(),
                    historicalHRV.firstEntry().getValue(), historicalHRV.lastEntry().getValue()));
        }

        DailyHrvRepository dailyHrvRepo = paiesqueDBManager.getDailyHrvRepository();
        if (dailyHrvRepo == null) {
            AppLogger.e(TAG, "DailyHrvRepository not available - cannot calculate HRV");
            return null;
        }

        int totalReadings = dailyData.values().stream().mapToInt(List::size).sum();
        perf.addMetric("totalReadings", totalReadings);

        AppLogger.i(TAG, String.format("Processing %d days of HRV data with %d total readings",
                dailyData.size(), totalReadings));

        TimestampRepository timestampRepo = paiesqueDBManager.getTimestampRepository();
        long lastProcessedTimestamp = 0;
        if (timestampRepo != null) {
            lastProcessedTimestamp = timestampRepo.getLastProcessedTimestamp(effectiveDeviceId,
                    AppConstants.TimestampTable.Types.HRV);
        }
        boolean isFullRecalculation = (lastProcessedTimestamp == 0);

        AppLogger.i(TAG, String.format("HRV calculation mode: %s (lastProcessedTimestamp=%d)",
                isFullRecalculation ? "FULL RECALCULATION" : "INCREMENTAL",
                lastProcessedTimestamp));

        HrvService hrvService = new HrvService(historicalHRV, settingsManager, dailyHrvRepo,
                effectiveDeviceId, isFullRecalculation);
        Map<LocalDate, HrvResult> dailyHRV = hrvService.calculateDailyHRV(dailyData);
        perf.addMetric("newValues", dailyHRV.size());

        AppLogger.i(TAG, String.format("Generated %d daily HRV averages", dailyHRV.size()));

        if (!dailyHRV.isEmpty()) {
            if (timestampRepo != null) {
                long maxTimestamp = timestampRepo.getMaxHrvTimestamp(effectiveDeviceId);
                if (maxTimestamp > 0) {
                    timestampRepo.updateLastProcessedTimestamp(effectiveDeviceId,
                            AppConstants.TimestampTable.Types.HRV, maxTimestamp);
                    AppLogger.d(TAG, "Updated HRV timestamp for device " + effectiveDeviceId + " to " + maxTimestamp);
                }
            }
        }

        List<LocalDate> sampleDates = dailyHRV.keySet().stream()
                .sorted().limit(3).collect(Collectors.toList());
        for (LocalDate sampleDate : sampleDates) {
            HrvResult result = dailyHRV.get(sampleDate);
            AppLogger.d(TAG, String.format("Sample HRV - %s: %.1f ms from %d readings",
                    sampleDate, result.getHrvAvg(), result.getSampleSize()));
        }

        if (!dailyHRV.isEmpty()) {
            double min = Double.MAX_VALUE;
            double max = 0;
            LocalDate minDate = null;
            LocalDate maxDate = null;

            for (Map.Entry<LocalDate, HrvResult> entry : dailyHRV.entrySet()) {
                double val = entry.getValue().getHrvAvg();
                if (val < min) {
                    min = val;
                    minDate = entry.getKey();
                }
                if (val > max) {
                    max = val;
                    maxDate = entry.getKey();
                }
            }
            AppLogger.d(TAG, String.format("New HRV range: %.1f-%.1f ms (min %s, max %s)",
                    min, max, minDate, maxDate));
        }

        long validDays = dailyHRV.values().stream()
                .filter(r -> r.getSampleSize() >= 5)
                .count();
        AppLogger.d(TAG, String.format("HRV quality: %d/%d days with sufficient readings (>=5)",
                validDays, dailyHRV.size()));

        HrvResult latestResult = dailyHRV.isEmpty() ? null :
                dailyHRV.values().stream().reduce((first, second) -> second).orElse(null);

        long duration = System.currentTimeMillis() - startTime;
        perf.addMetric("totalTimeMs", duration);

        if (latestResult != null) {
            AppLogger.i(TAG, String.format("HRV calculation complete: latest=%.1f ms, avg=%.1f ms, days=%d, time=%dms",
                    latestResult.getHrvAvg(),
                    dailyHRV.values().stream().mapToDouble(HrvResult::getHrvAvg).average().orElse(0),
                    dailyHRV.size(), duration));
        } else {
            AppLogger.i(TAG, String.format("HRV calculation complete: no valid results, time=%dms", duration));
        }

        perf.stop();

        return latestResult;
    }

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
}