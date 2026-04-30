package org.ojrandom.paiesque.recording;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ContentValues;
import android.content.Intent;
import android.database.Cursor;
import android.location.Location;
import android.net.Uri;
import android.os.Binder;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.Pair;
import android.widget.Toast;

import androidx.core.app.NotificationCompat;

import org.ojrandom.paiesque.PaiesqueApplication;
import org.ojrandom.paiesque.R;
import org.ojrandom.paiesque.data.healthconnect.HealthConnectHelper;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.managers.SettingsManager;

import java.io.IOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public class RecordingService extends Service {

    private static final String TAG = "RecordingService";
    private static final int NOTIFICATION_ID = 2001;
    private static final String CHANNEL_ID = "recording_channel";

    public static final String ACTION_START   = "org.ojrandom.paiesque.recording.START";
    public static final String ACTION_STOP    = "org.ojrandom.paiesque.recording.STOP";
    public static final String ACTION_PAUSE   = "org.ojrandom.paiesque.recording.PAUSE";
    public static final String ACTION_RESUME  = "org.ojrandom.paiesque.recording.RESUME";
    public static final String ACTION_DISCARD = "org.ojrandom.paiesque.recording.DISCARD";

    private static volatile boolean sIsRecording = false;

    public static boolean isRunning() {
        return sIsRecording;
    }

    private void setRecordingRunning(boolean running) {
        sIsRecording = running;
    }

    public class LocalBinder extends Binder {
        public RecordingService getService() { return RecordingService.this; }
    }
    private final IBinder binder = new LocalBinder();

    private BleHeartRateManager bleManager;
    private GpsTracker gpsTracker;
    private RecordingDatabaseHelper dbHelper;
    private ExecutorService dbExecutor = Executors.newSingleThreadExecutor();

    private boolean isRecording = false;
    private boolean isPaused = false;
    private long recordingStartTime = 0L;
    private long pauseStartTime = 0L;
    private long totalPausedDuration = 0L;
    private boolean gpsActive = false;
    private float distanceAtRecordingStart = 0f;

    private volatile Map<String, Integer> liveHeartRates = new ConcurrentHashMap<>();
    private volatile float currentSpeedKmh = 0f;
    private volatile float totalDistanceKm = 0f;

    private final Map<String, List<HealthConnectHelper.HeartRateSample>> pendingHrBatches = new ConcurrentHashMap<>();
    private final Map<String, String> deviceNameToAddress = new ConcurrentHashMap<>();

    // Device info waiting – avoid duplicate Health Connect entries
    private final Set<String> waitingForDeviceInfo = Collections.newSetFromMap(new ConcurrentHashMap<>());
    private final Map<String, Long> waitingStartTimes = new ConcurrentHashMap<>();
    private static final long DEVICE_INFO_TIMEOUT_MS = 10_000;

    private List<Pair<String, String>> selectedDevices = new ArrayList<>();

    private Handler sampleTimerHandler;
    private Runnable sampleTimerRunnable;

    @Override
    public IBinder onBind(Intent intent) { return binder; }

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        dbHelper = new RecordingDatabaseHelper(this);
        bleManager = new BleHeartRateManager(this);
        gpsTracker = new GpsTracker(this);

        // BLE heart‑rate listener – updates live map, manages device‑info waiting
        bleManager.setHeartRateListener((address, bpm) -> {
            if (!isPaused && isRecording) {
                String deviceName = bleManager.getDeviceName(address);
                liveHeartRates.put(deviceName, bpm);
                updateNotification();

                deviceNameToAddress.put(deviceName, address);

                // Check if we still need manufacturer/model
                if (bleManager.getDeviceManufacturer(address) == null ||
                        bleManager.getDeviceModel(address) == null) {
                    waitingForDeviceInfo.add(address);
                    waitingStartTimes.putIfAbsent(address, System.currentTimeMillis());
                }
            }
        });

        // Device info listener – remove from waiting set when info arrives
        bleManager.setDeviceInfoListener(address -> {
            if (bleManager.getDeviceManufacturer(address) != null &&
                    bleManager.getDeviceModel(address) != null) {
                waitingForDeviceInfo.remove(address);
                waitingStartTimes.remove(address);
                AppLogger.d(TAG, "Device info complete for " + address +
                        " – Health Connect writes will use rich name");
            }
        });

        // GPS updates
        gpsTracker.addListener((location, distanceMeters, speedKmh) -> {
            currentSpeedKmh = speedKmh;
            totalDistanceKm = (distanceMeters - distanceAtRecordingStart) / 1000f;
        });

        startHealthConnectFlushTimer();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) return START_STICKY;
        String action = intent.getAction();
        if (ACTION_START.equals(action)) {
            startRecording();
        } else if (ACTION_PAUSE.equals(action)) {
            pauseRecording();
        } else if (ACTION_RESUME.equals(action)) {
            resumeRecording();
        } else if (ACTION_STOP.equals(action)) {
            stopRecording();
        } else if (ACTION_DISCARD.equals(action)) {
            discardRecording();
        }
        return START_STICKY;
    }

    // ──────────────────────────────────────────────
    // Recording lifecycle
    // ──────────────────────────────────────────────

    private void startRecording() {
        if (isRecording) return;
        setRecordingRunning(true);
        isRecording = true;
        isPaused = false;
        recordingStartTime = System.currentTimeMillis();
        totalPausedDuration = 0L;
        startForeground(NOTIFICATION_ID, buildNotification());

        bleManager.stopDiscovery();
        for (Pair<String, String> device : selectedDevices) {
            bleManager.connectToDevice(device.first, device.second);
        }

        if (!gpsActive) {
            gpsTracker.start();
            gpsActive = true;
        }
        distanceAtRecordingStart = gpsTracker.getTotalDistanceMeters();
        startSampleTimer();
    }

    private void pauseRecording() {
        if (!isRecording || isPaused) return;
        isPaused = true;
        pauseStartTime = System.currentTimeMillis();
        updateNotification();
    }

    private void resumeRecording() {
        if (!isRecording || !isPaused) return;
        isPaused = false;
        totalPausedDuration += (System.currentTimeMillis() - pauseStartTime);
        updateNotification();
    }

    private void stopRecording() {
        if (!isRecording) return;
        stopSampleTimer();
        setRecordingRunning(false);
        isRecording = false;
        flushAllHealthConnect();
        generateFiles();

        bleManager.shutdown();
        gpsTracker.stop();
        gpsActive = false;
        stopForeground(true);
        dbHelper.clear();

        waitingForDeviceInfo.clear();
        waitingStartTimes.clear();
        deviceNameToAddress.clear();

        Toast.makeText(this, "Recording saved", Toast.LENGTH_SHORT).show();
    }

    private void discardRecording() {
        if (!isRecording) return;
        stopSampleTimer();
        setRecordingRunning(false);
        isRecording = false;
        isPaused = false;
        totalPausedDuration = 0L;
        pauseStartTime = 0L;
        recordingStartTime = 0L;
        distanceAtRecordingStart = 0f;

        bleManager.shutdown();
        gpsTracker.stop();
        gpsActive = false;
        stopForeground(true);
        dbHelper.clear();

        waitingForDeviceInfo.clear();
        waitingStartTimes.clear();
        deviceNameToAddress.clear();
    }

    // ──────────────────────────────────────────────
    // Timer‑based sampling (GPS + HR)
    // ──────────────────────────────────────────────

    private void startSampleTimer() {
        stopSampleTimer();
        sampleTimerHandler = new Handler(Looper.getMainLooper());
        sampleTimerRunnable = new Runnable() {
            @Override
            public void run() {
                if (!isRecording || isPaused) {
                    sampleTimerHandler.postDelayed(this, getSampleIntervalMs());
                    return;
                }

                Location loc = gpsTracker.getLastLocation();
                long now = System.currentTimeMillis();

                for (Pair<String, String> device : selectedDevices) {
                    String deviceName = device.first;
                    Integer hr = liveHeartRates.get(deviceName);
                    int heartRate = (hr != null) ? hr : 0;

                    if (loc == null && heartRate == 0) continue;

                    if (loc != null) {
                        int threshold = getGpsAccuracyThreshold();
                        if (threshold > 0 && loc.getAccuracy() > threshold) continue;
                    }

                    final double lat = loc != null ? loc.getLatitude() : 0.0;
                    final double lng = loc != null ? loc.getLongitude() : 0.0;
                    final double alt = loc != null ? loc.getAltitude() : 0.0;
                    final float speed = loc != null ? loc.getSpeed() * 3.6f : 0f;
                    final float distOffset = (gpsTracker.getTotalDistanceMeters() - distanceAtRecordingStart) / 1000f;

                    dbExecutor.execute(() ->
                            dbHelper.insertSample(now, deviceName, heartRate, lat, lng, alt, speed, distOffset)
                    );

                    if (heartRate > 0) {
                        HealthConnectHelper.HeartRateSample sample =
                                new HealthConnectHelper.HeartRateSample(now, heartRate);
                        pendingHrBatches
                                .computeIfAbsent(deviceName, k -> Collections.synchronizedList(new ArrayList<>()))
                                .add(sample);
                    }
                }

                sampleTimerHandler.postDelayed(this, getSampleIntervalMs());
            }
        };
        sampleTimerHandler.post(sampleTimerRunnable);
    }

    private void stopSampleTimer() {
        if (sampleTimerHandler != null && sampleTimerRunnable != null) {
            sampleTimerHandler.removeCallbacks(sampleTimerRunnable);
        }
    }

    // ──────────────────────────────────────────────
    // GPS preview helpers
    // ──────────────────────────────────────────────

    public void startGpsPreview() {
        if (!gpsActive) {
            gpsTracker.start();
            gpsActive = true;
            AppLogger.d(TAG, "GPS preview started");
        }
    }

    public void stopGpsPreview() {
        if (gpsActive && !isRecording) {
            gpsTracker.stop();
            gpsActive = false;
            AppLogger.d(TAG, "GPS preview stopped");
        }
    }

    // ──────────────────────────────────────────────
    // Health Connect flush (with device‑info waiting)
    // ──────────────────────────────────────────────

    private void startHealthConnectFlushTimer() {
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override
            public void run() {
                if (isRecording && !isPaused) {
                    flushAllHealthConnect();
                }
                startHealthConnectFlushTimer();
            }
        }, 60_000);
    }

    private void flushAllHealthConnect() {
        Map<String, List<HealthConnectHelper.HeartRateSample>> snapshot;
        synchronized (pendingHrBatches) {
            snapshot = new HashMap<>(pendingHrBatches);
            pendingHrBatches.clear();
        }
        long now = System.currentTimeMillis();
        for (Map.Entry<String, List<HealthConnectHelper.HeartRateSample>> entry : snapshot.entrySet()) {
            String deviceName = entry.getKey();
            String addr = deviceNameToAddress.get(deviceName);
            if (addr != null && waitingForDeviceInfo.contains(addr)) {
                Long startTime = waitingStartTimes.get(addr);
                if (startTime != null && (now - startTime) < DEVICE_INFO_TIMEOUT_MS) {
                    // still waiting – re‑queue samples for next flush
                    pendingHrBatches
                            .computeIfAbsent(deviceName, k -> Collections.synchronizedList(new ArrayList<>()))
                            .addAll(entry.getValue());
                    continue;
                }
                // timeout – give up and use BLE name
                waitingForDeviceInfo.remove(addr);
                waitingStartTimes.remove(addr);
                AppLogger.d(TAG, "Device info timeout for " + deviceName +
                        " – using BLE name for Health Connect writes");
            }

            List<HealthConnectHelper.HeartRateSample> points = entry.getValue();
            if (points.isEmpty()) continue;
            String bestName = getBestDeviceName(deviceName);
            HealthConnectHelper.writeHeartRateSamples(
                    RecordingService.this, points, bestName.isEmpty() ? null : bestName);
        }
    }

    private String getBestDeviceName(String deviceName) {
        String addr = deviceNameToAddress.get(deviceName);
        if (addr == null) return deviceName;
        String mfr = bleManager.getDeviceManufacturer(addr);
        String shortModel = bleManager.getShortModel(addr);
        if (mfr != null && shortModel != null) {
            return mfr + " " + shortModel;
        }
        if (shortModel != null) {
            return shortModel;
        }
        return deviceName;
    }

    // ──────────────────────────────────────────────
    // File generation (GPX + CSV per device)
    // ──────────────────────────────────────────────

    private void generateFiles() {
        Set<String> deviceNames = new HashSet<>();
        Cursor cursor = dbHelper.getAllSamples();
        if (cursor != null) {
            while (cursor.moveToNext()) {
                deviceNames.add(cursor.getString(1));
            }
            cursor.close();
        }
        if (deviceNames.isEmpty()) return;

        String baseName = "Paiesque_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
                .format(new Date(recordingStartTime));

        for (String device : deviceNames) {
            // GPX
            String gpxFileName = baseName + "_" + sanitizeFileName(device) + ".gpx";
            Uri gpxUri = createMediaFile(gpxFileName, "application/gpx+xml");
            if (gpxUri != null) {
                try (OutputStream out = getContentResolver().openOutputStream(gpxUri)) {
                    GpxWriter.writeGpx(dbHelper, out, device);
                    finalizeMediaFile(gpxUri);
                    AppLogger.i(TAG, "GPX file saved: " + gpxUri);
                } catch (Exception e) {
                    AppLogger.e(TAG, "Failed to write GPX for " + device, e);
                }
            }

            // CSV
            String csvFileName = baseName + "_" + sanitizeFileName(device) + ".csv";
            Uri csvUri = createMediaFile(csvFileName, "text/csv");
            if (csvUri != null) {
                try (OutputStream out = getContentResolver().openOutputStream(csvUri)) {
                    CsvWriter.writeCsv(dbHelper, out, device);
                    finalizeMediaFile(csvUri);
                    AppLogger.i(TAG, "CSV file saved: " + csvUri);
                } catch (Exception e) {
                    AppLogger.e(TAG, "Failed to write CSV for " + device, e);
                }
            }
        }
    }

    private Uri createMediaFile(String fileName, String mimeType) {
        ContentValues values = new ContentValues();
        values.put(MediaStore.Files.FileColumns.DISPLAY_NAME, fileName);
        values.put(MediaStore.Files.FileColumns.MIME_TYPE, mimeType);
        values.put(MediaStore.Files.FileColumns.RELATIVE_PATH,
                Environment.DIRECTORY_DOCUMENTS + "/Paiesque/Recordings");
        values.put(MediaStore.Files.FileColumns.IS_PENDING, 1);
        return getContentResolver().insert(MediaStore.Files.getContentUri("external"), values);
    }

    private void finalizeMediaFile(Uri uri) {
        ContentValues values = new ContentValues();
        values.put(MediaStore.Files.FileColumns.IS_PENDING, 0);
        getContentResolver().update(uri, values, null, null);
    }

    private String sanitizeFileName(String s) {
        return s.replaceAll("[^a-zA-Z0-9_.-]", "_");
    }

    // ──────────────────────────────────────────────
    // Notification
    // ──────────────────────────────────────────────

    private void createNotificationChannel() {
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "Recording", NotificationManager.IMPORTANCE_LOW);
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager != null) manager.createNotificationChannel(channel);
    }

    private Notification buildNotification() {
        Intent stopIntent = new Intent(this, RecordingService.class).setAction(ACTION_STOP);
        PendingIntent stopPI = PendingIntent.getService(this, 0, stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));

        String hrText = "---";
        if (!liveHeartRates.isEmpty()) {
            int hr = liveHeartRates.values().iterator().next();
            hrText = hr + " bpm";
        }

        long elapsed = recordingStartTime > 0 ?
                System.currentTimeMillis() - recordingStartTime - totalPausedDuration : 0;
        if (isPaused && pauseStartTime > 0) {
            elapsed -= (System.currentTimeMillis() - pauseStartTime);
        }
        String elapsedStr = String.format("%02d:%02d:%02d",
                TimeUnit.MILLISECONDS.toHours(elapsed),
                TimeUnit.MILLISECONDS.toMinutes(elapsed) % 60,
                TimeUnit.MILLISECONDS.toSeconds(elapsed) % 60);

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("Recording")
                .setContentText("HR: " + hrText + "  |  " + elapsedStr)
                .setSmallIcon(R.drawable.ic_activity)
                .setOngoing(true)
                .addAction(android.R.drawable.ic_media_pause, "Stop", stopPI)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build();
    }

    private void updateNotification() {
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager != null) manager.notify(NOTIFICATION_ID, buildNotification());
    }

    // ──────────────────────────────────────────────
    // Public getters for UI
    // ──────────────────────────────────────────────

    public Map<String, Integer> getLiveHeartRates() {
        return new HashMap<>(liveHeartRates);
    }

    public float getCurrentSpeedKmh() {
        return currentSpeedKmh;
    }

    public float getTotalDistanceKm() {
        if (!isRecording) return 0;
        return (gpsTracker.getTotalDistanceMeters() - distanceAtRecordingStart) / 1000f;
    }

    public String getElapsedTimeFormatted() {
        if (recordingStartTime == 0) return "00:00:00";
        long now = System.currentTimeMillis();
        long elapsed = now - recordingStartTime - totalPausedDuration;
        if (isPaused && pauseStartTime > 0) {
            elapsed -= (now - pauseStartTime);
        }
        return String.format("%02d:%02d:%02d",
                TimeUnit.MILLISECONDS.toHours(elapsed),
                TimeUnit.MILLISECONDS.toMinutes(elapsed) % 60,
                TimeUnit.MILLISECONDS.toSeconds(elapsed) % 60);
    }

    public double getCurrentAltitude() {
        Location loc = gpsTracker.getLastLocation();
        return loc != null ? loc.getAltitude() : 0.0;
    }

    public String getGpsStatus() {
        return gpsTracker.getGpsStatus();
    }

    public float getGpsAccuracy() {
        return gpsTracker.getAccuracy();
    }

    public boolean isRecording() { return isRecording; }
    public boolean isPaused() { return isPaused; }

    public void setSelectedDevices(List<Pair<String, String>> devices) {
        this.selectedDevices = new ArrayList<>(devices);
    }

    public List<Pair<String, String>> getSelectedDevices() {
        return new ArrayList<>(selectedDevices);
    }

    // ──────────────────────────────────────────────
    // Settings helpers
    // ──────────────────────────────────────────────

    private int getSampleInterval() {
        try {
            return getSettingsManager().getRecordingSampleIntervalSeconds();
        } catch (Exception e) {
            return 1;
        }
    }

    private long getSampleIntervalMs() {
        return TimeUnit.SECONDS.toMillis(getSampleInterval());
    }

    private int getGpsAccuracyThreshold() {
        try {
            return getSettingsManager().getRecordingGpsAccuracyThreshold();
        } catch (Exception e) {
            return 0;
        }
    }

    private SettingsManager getSettingsManager() {
        return ((PaiesqueApplication) getApplication()).getDataManager().getSettingsManager();
    }

    @Override
    public void onDestroy() {
        stopSampleTimer();
        setRecordingRunning(false);
        if (bleManager != null) bleManager.shutdown();
        if (gpsTracker != null) gpsTracker.stop();
        gpsActive = false;
        dbExecutor.shutdownNow();
        super.onDestroy();
    }
}