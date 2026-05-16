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
import org.ojrandom.paiesque.analysis.RecordSample;
import org.ojrandom.paiesque.data.healthconnect.HealthConnectHelper;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.managers.SettingsManager;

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
import java.util.concurrent.CopyOnWriteArrayList;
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

    public static boolean isRunning() { return sIsRecording; }

    private void setRecordingRunning(boolean running) { sIsRecording = running; }

    public class LocalBinder extends Binder {
        public RecordingService getService() { return RecordingService.this; }
    }
    private final IBinder binder = new LocalBinder();

    private BleHeartRateManager bleManager;
    private GpsTracker gpsTracker;
    private RecordingDatabaseHelper dbHelper;

    private boolean isRecording = false;
    private boolean isPaused = false;
    private long recordingStartTime = 0L;
    private long pauseStartTime = 0L;
    private long totalPausedDuration = 0L;
    private boolean gpsActive = false;
    private float distanceAtRecordingStart = 0f;
    private volatile float totalDistanceKm = 0f;

    private static final long GPS_STALE_TIMEOUT_MS = 15_000;

    private final Map<String, List<HealthConnectHelper.HeartRateSample>> pendingHrBatches = new ConcurrentHashMap<>();
    private final Map<String, List<Pair<Long, Integer>>> pendingHrvSamples = new ConcurrentHashMap<>();

    private List<Pair<String, String>> selectedDevices = new ArrayList<>();
    private Handler sampleTimerHandler;
    private Runnable sampleTimerRunnable;

    private volatile boolean isIgnoringPoorAccuracy = false;
    private float lastAccuracy = 0f;

    // ========== NEW: LIVE ANALYSIS LISTENER ==========
    public interface RecordingListener {
        void onHeartRateUpdate(String deviceName, int heartRate);
        void onSampleAdded(RecordSample sample);
        void onRecordingStateChanged(boolean isRecording, boolean isPaused);
        void onConnectedDevicesChanged(List<String> deviceNames);
    }

    private final List<RecordingListener> listeners = new CopyOnWriteArrayList<>();

    public void addListener(RecordingListener listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public void removeListener(RecordingListener listener) {
        listeners.remove(listener);
    }

    private void notifySampleAdded(RecordSample sample) {
        for (RecordingListener l : listeners) {
            l.onSampleAdded(sample);
        }
    }

    private void notifyHeartRateUpdate(String deviceName, int heartRate) {
        for (RecordingListener l : listeners) {
            l.onHeartRateUpdate(deviceName, heartRate);
        }
    }

    private void notifyStateChanged(boolean recording, boolean paused) {
        for (RecordingListener l : listeners) {
            l.onRecordingStateChanged(recording, paused);
        }
    }

    private void notifyConnectedDevicesChanged() {
        List<String> names = new ArrayList<>();
        for (Pair<String, String> p : selectedDevices) {
            names.add(p.first);
        }
        for (RecordingListener l : listeners) {
            l.onConnectedDevicesChanged(names);
        }
    }

    public List<RecordSample> getAllSamples() {
        List<RecordSample> samples = new ArrayList<>();
        Cursor cursor = dbHelper.getReadableDatabase().rawQuery("SELECT * FROM samples ORDER BY timestamp", null);
        if (cursor == null) return samples;
        while (cursor.moveToNext()) {
            long ts = cursor.getLong(0);
            String device = cursor.getString(1);
            int hr = cursor.getInt(2);
            double lat = cursor.getDouble(3);
            double lon = cursor.getDouble(4);
            double alt = cursor.getDouble(5);
            float speed = cursor.getFloat(6);
            float dist = cursor.getFloat(7);
            int rmssd = cursor.getInt(8);
            int rr = cursor.getInt(9);
            RecordSample s = new RecordSample(ts, lat, lon, alt, speed, hr, rmssd, device);
            s.distanceKm = dist;
            samples.add(s);
        }
        cursor.close();
        return samples;
    }

    public List<String> getSelectedDeviceNames() {
        List<String> names = new ArrayList<>();
        for (Pair<String, String> p : selectedDevices) {
            names.add(p.first);
        }
        return names;
    }

    public int getHeartRateForDevice(String deviceName) {
        Integer hr = bleManager.getLatestHeartRates().get(deviceName);
        return hr != null ? hr : 0;
    }

    public void setSelectedDevices(List<Pair<String, String>> devices) {
        this.selectedDevices = new ArrayList<>(devices);
        notifyConnectedDevicesChanged();
    }

    // ========== END OF NEW CODE ==========

    @Override
    public IBinder onBind(Intent intent) { return binder; }

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        dbHelper = new RecordingDatabaseHelper(this);
        bleManager = BleHeartRateManager.getInstance(this);
        gpsTracker = new GpsTracker(this);
        startHealthConnectFlushTimer();
        AppLogger.d(TAG, "RecordingService onCreate");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) return START_STICKY;
        String action = intent.getAction();
        if (ACTION_START.equals(action)) startRecording();
        else if (ACTION_PAUSE.equals(action)) pauseRecording();
        else if (ACTION_RESUME.equals(action)) resumeRecording();
        else if (ACTION_STOP.equals(action)) stopRecording();
        else if (ACTION_DISCARD.equals(action)) discardRecording();
        return START_STICKY;
    }

    public void startRecording() {
        if (isRecording) return;
        setRecordingRunning(true);
        isRecording = true;
        isPaused = false;
        recordingStartTime = System.currentTimeMillis();
        totalPausedDuration = 0L;
        startForeground(NOTIFICATION_ID, buildNotification());
        if (!gpsActive) {
            gpsTracker.start();
            gpsActive = true;
        }
        float mult = getSpeedSmoothingMultiplier();
        gpsTracker.setSpeedSmoothingMultiplier(mult);
        distanceAtRecordingStart = gpsTracker.getTotalDistanceMeters();
        gpsTracker.setAccuracyThresholdMeters(getGpsAccuracyThreshold());
        sampleTimerHandler = new Handler(Looper.getMainLooper());
        sampleTimerHandler.postDelayed(this::startSampleTimer, 3000);
        notifyStateChanged(true, false); // ADDED
    }

    public void pauseRecording() {
        if (!isRecording || isPaused) return;
        isPaused = true;
        pauseStartTime = System.currentTimeMillis();
        updateNotification();
        notifyStateChanged(true, true); // ADDED
    }

    public void resumeRecording() {
        if (!isRecording || !isPaused) return;
        isPaused = false;
        totalPausedDuration += (System.currentTimeMillis() - pauseStartTime);
        updateNotification();
        notifyStateChanged(true, false); // ADDED
    }

    public void stopRecording() {
        if (!isRecording) return;
        stopSampleTimer();
        setRecordingRunning(false);
        isRecording = false;
        flushAllHealthConnect();
        generateFiles();
        stopForeground(true);
        dbHelper.clear();
        pendingHrvSamples.clear();
        Toast.makeText(this, "Recording saved", Toast.LENGTH_SHORT).show();
        notifyStateChanged(false, false); // ADDED
    }

    public void discardRecording() {
        if (!isRecording) return;
        stopSampleTimer();
        setRecordingRunning(false);
        isRecording = false;
        isPaused = false;
        totalPausedDuration = 0L;
        pauseStartTime = 0L;
        recordingStartTime = 0L;
        distanceAtRecordingStart = 0f;
        stopForeground(true);
        dbHelper.clear();
        pendingHrvSamples.clear();
        notifyStateChanged(false, false); // ADDED
    }

    public void startGpsPreview() {
        if (!gpsActive) {
            gpsTracker.start();
            gpsActive = true;
        }
        gpsTracker.clearLastLocation();
    }

    public void stopGpsPreview() {
        if (gpsActive && !isRecording) {
            gpsTracker.stop();
            gpsActive = false;
        }
    }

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

                long timeSinceLastFix = System.currentTimeMillis() - gpsTracker.getLastLocationTimestampMs();
                if (timeSinceLastFix > GPS_STALE_TIMEOUT_MS) {
                    isIgnoringPoorAccuracy = true;
                    sampleTimerHandler.postDelayed(this, getSampleIntervalMs());
                    return;
                }

                Location loc = gpsTracker.getLastLocation();
                long now = System.currentTimeMillis();

                if (loc != null) {
                    lastAccuracy = loc.getAccuracy();
                    int threshold = getGpsAccuracyThreshold();
                    if (threshold > 0 && lastAccuracy > threshold) {
                        isIgnoringPoorAccuracy = true;
                        sampleTimerHandler.postDelayed(this, getSampleIntervalMs());
                        return;
                    }
                }
                isIgnoringPoorAccuracy = false;

                if (selectedDevices.isEmpty() && loc != null) {
                    String deviceName = "GPS Track";
                    final double lat = loc.getLatitude();
                    final double lng = loc.getLongitude();
                    final double alt = loc.getAltitude();
                    final float speed = gpsTracker.getSmoothedSpeedKmh();
                    final float distOffset = (gpsTracker.getTotalDistanceMeters() - distanceAtRecordingStart) / 1000f;

                    dbHelper.insertSample(now, deviceName, 0, lat, lng, alt, speed, distOffset, 0, 0);
                    RecordSample sample = new RecordSample(now, lat, lng, alt, speed, 0, 0, deviceName);
                    sample.distanceKm = distOffset;
                    notifySampleAdded(sample);
                    sampleTimerHandler.postDelayed(this, getSampleIntervalMs());
                    return;
                }

                for (Pair<String, String> device : selectedDevices) {
                    String deviceName = device.first;
                    String addr = device.second;

                    Map<String, Integer> hrs = bleManager.getLatestHeartRates();
                    String bleName = bleManager.getDeviceName(addr);
                    Integer hr = hrs.get(bleName);
                    int heartRate = (hr != null) ? hr : 0;

                    // ADDED: detailed logging
                    AppLogger.d(TAG, "Device mapping: addr=" + addr + ", bleName=" + bleName +
                            ", deviceName=" + deviceName + ", heartRate=" + heartRate);

                    double rmssd = bleManager.getLatestRmssd(addr);
                    int r = (rmssd > 0) ? (int) rmssd : 0;
                    int rrInterval = bleManager.getLatestRRInterval(addr);

                    // MODIFIED: Always insert if heartRate > 0, even without GPS
                    if (heartRate > 0) {
                        double lat = (loc != null) ? loc.getLatitude() : 0.0;
                        double lng = (loc != null) ? loc.getLongitude() : 0.0;
                        double alt = (loc != null) ? loc.getAltitude() : 0.0;
                        float speed = (loc != null) ? gpsTracker.getSmoothedSpeedKmh() : 0f;
                        float distOffset = (loc != null) ? (gpsTracker.getTotalDistanceMeters() - distanceAtRecordingStart) / 1000f : 0f;

                        dbHelper.insertSample(now, deviceName, heartRate, lat, lng, alt, speed, distOffset, r, rrInterval);
                        RecordSample sample = new RecordSample(now, lat, lng, alt, speed, heartRate, r, deviceName);
                        sample.distanceKm = distOffset;
                        notifySampleAdded(sample);

                        HealthConnectHelper.HeartRateSample sampleHc =
                                new HealthConnectHelper.HeartRateSample(now, heartRate);
                        pendingHrBatches
                                .computeIfAbsent(deviceName, k -> Collections.synchronizedList(new ArrayList<>()))
                                .add(sampleHc);
                        notifyHeartRateUpdate(deviceName, heartRate);
                    }
                    // Also handle location-only samples if needed (optional)
                    else if (loc != null) {
                        final double lat = loc.getLatitude();
                        final double lng = loc.getLongitude();
                        final double alt = loc.getAltitude();
                        final float speed = gpsTracker.getSmoothedSpeedKmh();
                        final float distOffset = (gpsTracker.getTotalDistanceMeters() - distanceAtRecordingStart) / 1000f;

                        dbHelper.insertSample(now, deviceName, 0, lat, lng, alt, speed, distOffset, r, rrInterval);
                        RecordSample sample = new RecordSample(now, lat, lng, alt, speed, 0, r, deviceName);
                        sample.distanceKm = distOffset;
                        notifySampleAdded(sample);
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

    public void onHeartRateUpdateFromBle(String deviceName, int heartRate) {
        if (!isRecording || isPaused) return;
        long now = System.currentTimeMillis();
        Location loc = gpsTracker.getLastLocation();
        double lat = (loc != null) ? loc.getLatitude() : 0.0;
        double lng = (loc != null) ? loc.getLongitude() : 0.0;
        double alt = (loc != null) ? loc.getAltitude() : 0.0;
        float speed = (loc != null) ? gpsTracker.getSmoothedSpeedKmh() : 0f;
        float distOffset = (loc != null) ? (gpsTracker.getTotalDistanceMeters() - distanceAtRecordingStart) / 1000f : 0f;

        dbHelper.insertSample(now, deviceName, heartRate, lat, lng, alt, speed, distOffset, 0, 0);
        RecordSample sample = new RecordSample(now, lat, lng, alt, speed, heartRate, 0, deviceName);
        sample.distanceKm = distOffset;
        notifySampleAdded(sample);
        notifyHeartRateUpdate(deviceName, heartRate);
    }

    private void flushAllHealthConnect() {
        // HR flush
        Map<String, List<HealthConnectHelper.HeartRateSample>> hrSnapshot;
        synchronized (pendingHrBatches) {
            hrSnapshot = new HashMap<>(pendingHrBatches);
            pendingHrBatches.clear();
        }
        for (Map.Entry<String, List<HealthConnectHelper.HeartRateSample>> entry : hrSnapshot.entrySet()) {
            String deviceName = entry.getKey();
            List<HealthConnectHelper.HeartRateSample> points = entry.getValue();
            if (points.isEmpty()) continue;
            logDevice(deviceName, "Writing " + points.size() + " HR samples to Health Connect");

            String addr = selectedDevices.stream()
                    .filter(d -> d.first.equals(deviceName))
                    .map(d -> d.second)
                    .findFirst().orElse(null);

            String mfr = resolveManufacturer(addr);
            String mod = resolveModel(addr);

            if (mfr == null || mod == null) {
                pendingHrBatches
                        .computeIfAbsent(deviceName, k -> Collections.synchronizedList(new ArrayList<>()))
                        .addAll(points);
                continue;
            }

            HealthConnectHelper.writeHeartRateSamples(RecordingService.this, points,
                    deviceName, mfr, mod);
        }

        // HRV flush
        Map<String, List<Pair<Long, Integer>>> hrvSnapshot;
        synchronized (pendingHrvSamples) {
            hrvSnapshot = new HashMap<>(pendingHrvSamples);
            pendingHrvSamples.clear();
        }
        for (Map.Entry<String, List<Pair<Long, Integer>>> entry : hrvSnapshot.entrySet()) {
            String deviceName = entry.getKey();
            List<Pair<Long, Integer>> allPoints = entry.getValue();
            if (allPoints.isEmpty()) continue;

            String addr = selectedDevices.stream()
                    .filter(d -> d.first.equals(deviceName))
                    .map(d -> d.second)
                    .findFirst().orElse(null);

            String mfr = resolveManufacturer(addr);
            String mod = resolveModel(addr);

            if (mfr == null || mod == null) {
                pendingHrvSamples
                        .computeIfAbsent(deviceName, k -> Collections.synchronizedList(new ArrayList<>()))
                        .addAll(allPoints);
                continue;
            }

            Map<Long, Pair<Long, Integer>> perMinute = new HashMap<>();
            for (Pair<Long, Integer> p : allPoints) {
                long minuteBucket = (p.first / 60_000L) * 60_000L;
                perMinute.put(minuteBucket, p);
            }
            List<Pair<Long, Integer>> points = new ArrayList<>(perMinute.values());

            HealthConnectHelper.writeHrvSamples(this, points, deviceName, mfr, mod);
        }
    }

    private String resolveManufacturer(String addr) {
        if (addr == null) return null;
        String stored = getSettingsManager().getDeviceManufacturerForAddress(addr);
        if (stored != null) return stored;
        return bleManager.getDeviceManufacturer(addr);
    }

    private String resolveModel(String addr) {
        if (addr == null) return null;
        String stored = getSettingsManager().getDeviceModelForAddress(addr);
        if (stored != null) return stored;
        return bleManager.getShortModel(addr);
    }

    private void generateFiles() {
        RecordingDataExporter exporter = new RecordingDataExporter();
        exporter.exportToMediaStore(dbHelper, this);
    }

    private void createNotificationChannel() {
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID, "Recording", NotificationManager.IMPORTANCE_LOW);
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager != null) manager.createNotificationChannel(channel);
    }

    private Notification buildNotification() {
        Intent stopIntent = new Intent(this, RecordingService.class).setAction(ACTION_STOP);
        PendingIntent stopPI = PendingIntent.getService(this, 0, stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
        String hrText = "---";
        if (!selectedDevices.isEmpty()) {
            String addr = selectedDevices.get(0).second;
            Map<String, Integer> hrs = bleManager.getLatestHeartRates();
            String name = bleManager.getDeviceName(addr);
            Integer hr = hrs.get(name);
            if (hr != null) hrText = hr + " bpm";
        }
        long elapsed = recordingStartTime > 0 ? System.currentTimeMillis() - recordingStartTime - totalPausedDuration : 0;
        if (isPaused && pauseStartTime > 0) elapsed -= (System.currentTimeMillis() - pauseStartTime);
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

    public float getCurrentSpeedKmh() {
        return gpsTracker.getSmoothedSpeedKmh();
    }

    public float getTotalDistanceKm() {
        if (!isRecording) return 0;
        return (gpsTracker.getTotalDistanceMeters() - distanceAtRecordingStart) / 1000f;
    }

    public String getElapsedTimeFormatted() {
        long elapsed = recordingStartTime > 0 ? System.currentTimeMillis() - recordingStartTime - totalPausedDuration : 0;
        if (isPaused && pauseStartTime > 0) {
            elapsed -= (System.currentTimeMillis() - pauseStartTime);
        }
        if (elapsed < 0) elapsed = 0;
        return String.format("%02d:%02d:%02d",
                TimeUnit.MILLISECONDS.toHours(elapsed),
                TimeUnit.MILLISECONDS.toMinutes(elapsed) % 60,
                TimeUnit.MILLISECONDS.toSeconds(elapsed) % 60);
    }

    public double getCurrentAltitude() {
        Location loc = gpsTracker.getLastLocation();
        return loc != null ? loc.getAltitude() : 0.0;
    }

    public String getGpsStatus() { return gpsTracker.getGpsStatus(); }

    public float getGpsAccuracy() { return gpsTracker.getAccuracy(); }

    public boolean isRecording() { return isRecording; }

    public boolean isPaused() { return isPaused; }

    public boolean isGpsStale() {
        return (System.currentTimeMillis() - gpsTracker.getLastLocationTimestampMs()) > GPS_STALE_TIMEOUT_MS;
    }

    public Location getLastGpsLocation() {
        return gpsTracker.getLastLocation();
    }

    public boolean isIgnoringPoorAccuracy() {
        return isIgnoringPoorAccuracy;
    }

    public float getLastGpsAccuracy() {
        return lastAccuracy;
    }

    public void setSpeedSmoothingMultiplier(float mult) {
        if (gpsTracker != null) {
            gpsTracker.setSpeedSmoothingMultiplier(mult);
        }
    }

    public void setUseLocationBasedSpeed(boolean useLocation) {
        if (gpsTracker != null) {
            gpsTracker.setUseLocationBasedSpeed(useLocation);
        }
    }

    public void setGpsAccuracyThreshold(int meters) {
        if (gpsTracker != null) {
            gpsTracker.setAccuracyThresholdMeters(meters);
        }
    }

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

    private float getSpeedSmoothingMultiplier() {
        return getSettingsManager().getRecordingSpeedSmoothingMultiplier();
    }

    private SettingsManager getSettingsManager() {
        return ((PaiesqueApplication) getApplication()).getDataManager().getSettingsManager();
    }

    private void logDevice(String deviceName, String msg) {
        AppLogger.d(TAG, "[" + deviceName + "] " + msg);
    }

    @Override
    public void onDestroy() {
        stopSampleTimer();
        setRecordingRunning(false);
        if (gpsTracker != null) gpsTracker.stop();
        gpsActive = false;
        super.onDestroy();
    }

    public List<Pair<String, String>> getSelectedDevices() {
        return new ArrayList<>(selectedDevices);
    }
}