package org.ojrandom.paiesque.recording;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ContentValues;
import android.content.Intent;
import android.location.Location;
import android.net.Uri;
import android.os.Binder;
import android.os.Build;
import android.os.Environment;
import android.os.IBinder;
import android.os.Looper;
import android.provider.MediaStore;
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
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public class RecordingService extends Service {

    private static final String TAG = "RecordingService";
    private static final int NOTIFICATION_ID = 2001;
    private static final String CHANNEL_ID = "recording_channel";

    public static final String ACTION_START  = "org.ojrandom.paiesque.recording.START";
    public static final String ACTION_STOP   = "org.ojrandom.paiesque.recording.STOP";
    public static final String ACTION_PAUSE  = "org.ojrandom.paiesque.recording.PAUSE";
    public static final String ACTION_RESUME = "org.ojrandom.paiesque.recording.RESUME";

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
    private boolean gpsActive = false;   // true when GPS is running (even without recording)

    private volatile Map<String, Integer> liveHeartRates = new ConcurrentHashMap<>();
    private volatile float currentSpeedKmh = 0f;
    private volatile float totalDistanceKm = 0f;

    private final Map<String, List<HealthConnectHelper.HeartRateSample>> pendingHrBatches = new ConcurrentHashMap<>();
    private final Map<String, Long> lastSampleTimePerDevice = new ConcurrentHashMap<>();

    private List<android.util.Pair<String, String>> selectedDevices = new ArrayList<>();

    @Override
    public IBinder onBind(Intent intent) { return binder; }

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        dbHelper = new RecordingDatabaseHelper(this);
        bleManager = new BleHeartRateManager(this);
        gpsTracker = new GpsTracker(this);

        bleManager.setHeartRateListener((address, bpm) -> {
            if (!isPaused && isRecording) {
                String deviceName = bleManager.getDeviceName(address);
                liveHeartRates.put(deviceName, bpm);
                updateNotification();

                long now = System.currentTimeMillis();
                Long lastTime = lastSampleTimePerDevice.get(deviceName);
                int intervalSec = getSampleInterval();
                long intervalMillis = TimeUnit.SECONDS.toMillis(intervalSec);

                if (lastTime == null || (now - lastTime) >= intervalMillis) {
                    lastSampleTimePerDevice.put(deviceName, now);

                    HealthConnectHelper.HeartRateSample sample = new HealthConnectHelper.HeartRateSample(now, bpm);
                    pendingHrBatches
                            .computeIfAbsent(deviceName, k -> Collections.synchronizedList(new ArrayList<>()))
                            .add(sample);

                    Location loc = gpsTracker.getLastLocation();
                    final double lat = loc != null ? loc.getLatitude() : 0.0;
                    final double lng = loc != null ? loc.getLongitude() : 0.0;
                    final double alt = loc != null ? loc.getAltitude() : 0.0;
                    final float speed = loc != null ? loc.getSpeed() * 3.6f : 0f;
                    final float dist = gpsTracker.getTotalDistanceMeters() / 1000f;

                    // --- GPS accuracy filter ---
                    int accuracyThreshold = getGpsAccuracyThreshold();
                    if (loc != null && accuracyThreshold > 0 && loc.getAccuracy() > accuracyThreshold) {
                        // skip this sample – GPS accuracy worse than threshold
                        return;
                    }

                    dbExecutor.execute(() -> dbHelper.insertSample(now, deviceName, bpm, lat, lng, alt, speed, dist));
                }
            }
        });

        gpsTracker.addListener((location, distanceMeters, speedKmh) -> {
            currentSpeedKmh = speedKmh;
            totalDistanceKm = distanceMeters / 1000f;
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
        }
        return START_STICKY;
    }

    private void startRecording() {
        if (isRecording) return;
        setRecordingRunning(true);
        isRecording = true;
        isPaused = false;
        recordingStartTime = System.currentTimeMillis();
        totalPausedDuration = 0L;
        startForeground(NOTIFICATION_ID, buildNotification());

        bleManager.stopDiscovery();
        for (android.util.Pair<String, String> device : selectedDevices) {
            bleManager.connectToDevice(device.first, device.second);
        }

        if (!gpsActive) {
            gpsTracker.start();
            gpsActive = true;
        }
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
        setRecordingRunning(false);
        isRecording = false;
        flushAllHealthConnect();
        generateGpxFile();

        bleManager.shutdown();
        gpsTracker.stop();
        gpsActive = false;
        stopForeground(true);
        dbHelper.clear();
        Toast.makeText(this, "Recording saved", Toast.LENGTH_SHORT).show();
        stopSelf();
    }

    // ---- GPS Preview methods ----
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

    private int getGpsAccuracyThreshold() {
        try {
            return getSettingsManager().getRecordingGpsAccuracyThreshold();
        } catch (Exception e) {
            return 0;
        }
    }

    // ---- Health Connect flush ----
    private void startHealthConnectFlushTimer() {
        new android.os.Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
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
        for (Map.Entry<String, List<HealthConnectHelper.HeartRateSample>> entry : snapshot.entrySet()) {
            String deviceName = entry.getKey();
            List<HealthConnectHelper.HeartRateSample> points = entry.getValue();
            if (points.isEmpty()) continue;
            HealthConnectHelper.writeHeartRateSamples(
                    RecordingService.this, points, deviceName.isEmpty() ? null : deviceName);
        }
    }

    // ---- GPX generation ----
    private void generateGpxFile() {
        String fileName = "Paiesque_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
                .format(new Date(recordingStartTime)) + ".gpx";

        ContentValues values = new ContentValues();
        values.put(MediaStore.Files.FileColumns.DISPLAY_NAME, fileName);
        values.put(MediaStore.Files.FileColumns.MIME_TYPE, "application/gpx+xml");
        values.put(MediaStore.Files.FileColumns.RELATIVE_PATH,
                Environment.DIRECTORY_DOCUMENTS + "/Paiesque/Recordings");
        values.put(MediaStore.Files.FileColumns.IS_PENDING, 1);

        Uri uri = getContentResolver().insert(MediaStore.Files.getContentUri("external"), values);
        if (uri == null) {
            AppLogger.e(TAG, "Failed to create MediaStore entry for GPX");
            Toast.makeText(this, "Failed to save GPX", Toast.LENGTH_LONG).show();
            return;
        }

        try (OutputStream out = getContentResolver().openOutputStream(uri)) {
            if (out == null) throw new IOException("null output stream");
            GpxWriter.writeGpx(dbHelper, out);
            values.clear();
            values.put(MediaStore.Files.FileColumns.IS_PENDING, 0);
            getContentResolver().update(uri, values, null, null);
            AppLogger.i(TAG, "GPX file saved: " + uri.toString());
        } catch (Exception e) {
            AppLogger.e(TAG, "Failed to write GPX", e);
            Toast.makeText(this, "Failed to write GPX", Toast.LENGTH_LONG).show();
        }
    }

    // ---- Notification ----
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

        long elapsed = recordingStartTime > 0 ? System.currentTimeMillis() - recordingStartTime - totalPausedDuration : 0;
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

    // ---- Public getters for UI ----
    public Map<String, Integer> getLiveHeartRates() {
        return new HashMap<>(liveHeartRates);
    }

    public float getCurrentSpeedKmh() {
        return currentSpeedKmh;
    }

    public float getTotalDistanceKm() {
        return totalDistanceKm;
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

    public void setSelectedDevices(List<android.util.Pair<String, String>> devices) {
        this.selectedDevices = new ArrayList<>(devices);
    }

    public List<android.util.Pair<String, String>> getSelectedDevices() {
        return new ArrayList<>(selectedDevices);
    }

    private int getSampleInterval() {
        try {
            return getSettingsManager().getRecordingSampleIntervalSeconds();
        } catch (Exception e) {
            return 1;
        }
    }

    private SettingsManager getSettingsManager() {
        return ((PaiesqueApplication) getApplication()).getDataManager().getSettingsManager();
    }

    @Override
    public void onDestroy() {
        setRecordingRunning(false);
        if (bleManager != null) bleManager.shutdown();
        if (gpsTracker != null) gpsTracker.stop();
        gpsActive = false;
        dbExecutor.shutdownNow();
        super.onDestroy();
    }
}