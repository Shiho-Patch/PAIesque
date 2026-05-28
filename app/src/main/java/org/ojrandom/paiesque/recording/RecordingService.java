package org.ojrandom.paiesque.recording;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.location.Location;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Pair;
import android.widget.Toast;

import androidx.core.app.NotificationCompat;

import org.ojrandom.paiesque.PaiesqueApplication;
import org.ojrandom.paiesque.R;
import org.ojrandom.paiesque.analysis.RecordSample;
import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.data.healthconnect.HealthConnectHelper;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.managers.SettingsManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class RecordingService extends Service implements SensorEventListener {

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
    private RecordingRepository recordingRepository;

    private boolean isRecording = false;
    private boolean isPaused = false;
    private long recordingStartTime = 0L;
    private long pauseStartTime = 0L;
    private long totalPausedDuration = 0L;
    private boolean gpsActive = false;
    private float distanceAtRecordingStart = 0f;
    private volatile float totalDistanceKm = 0f;

    private static final long GPS_STALE_TIMEOUT_MS = 15_000;

    private final Map<UUID, String> selectedUuidToAddress = new ConcurrentHashMap<>();
    private final Map<String, UUID> selectedAddressToUuid = new ConcurrentHashMap<>();
    private final Map<UUID, PaiesqueDevice> selectedDevicesByUuid = new ConcurrentHashMap<>();

    private final Map<String, List<HealthConnectHelper.HeartRateSample>> pendingHrBatches = new ConcurrentHashMap<>();
    private final Map<String, List<Pair<Long, Integer>>> pendingHrvSamples = new ConcurrentHashMap<>();

    private List<Pair<String, String>> selectedDevicesLegacy = new ArrayList<>();

    private ScheduledExecutorService sampleTimerExecutor;

    private volatile boolean isIgnoringPoorAccuracy = false;
    private float lastAccuracy = 0f;

    // Recording metadata – foreign keys (auto‑increment IDs)
    private long currentUserId = -1;
    private long currentDeviceId = -1;
    private long currentGroupId = 0;
    private String currentDeviceUuid = null;
    private String currentUserUuid = null;

    // Barometer offset (set by activity)
    private double barometerOffset = 0.0;

    // Barometer sensor handling
    private SensorManager sensorManager;
    private Sensor barometerSensor;
    private float rawPressure = 0f;
    private float filteredPressure = 0f;
    private boolean hasPressure = false;
    private static final float EWMA_ALPHA = 0.2f;

    public interface RecordingListener {
        void onHeartRateUpdate(String address, int heartRate);
        void onSampleAdded(RecordSample sample);
        void onRecordingStateChanged(boolean isRecording, boolean isPaused);
        void onConnectedDevicesChanged(List<PaiesqueDevice> devices);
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
        for (RecordingListener l : listeners) l.onSampleAdded(sample);
    }

    private void notifyHeartRateUpdate(String deviceName, int heartRate) {
        for (RecordingListener l : listeners) l.onHeartRateUpdate(deviceName, heartRate);
    }

    private void notifyStateChanged(boolean recording, boolean paused) {
        for (RecordingListener l : listeners) l.onRecordingStateChanged(recording, paused);
    }

    private void notifyConnectedDevicesChanged() {
        List<PaiesqueDevice> devices = new ArrayList<>(selectedDevicesByUuid.values());
        for (RecordingListener l : listeners) {
            l.onConnectedDevicesChanged(devices);
        }
    }

    public void setSelectedDevicesByUuid(List<Pair<UUID, String>> devices) {
        selectedUuidToAddress.clear();
        selectedAddressToUuid.clear();
        selectedDevicesByUuid.clear();
        selectedDevicesLegacy.clear();
        DeviceRegistry registry = DeviceRegistry.getInstance(this);
        for (Pair<UUID, String> p : devices) {
            UUID uuid = p.first;
            String addr = p.second;
            PaiesqueDevice device = registry.getDeviceByUuid(uuid);
            if (device == null) {
                device = new PaiesqueDevice(addr, "Unknown");
                registry.addOrUpdate(device);
            }
            selectedUuidToAddress.put(uuid, addr);
            selectedAddressToUuid.put(addr, uuid);
            selectedDevicesByUuid.put(uuid, device);
            selectedDevicesLegacy.add(new Pair<>(device.getDisplayName(), addr));
        }
        notifyConnectedDevicesChanged();
    }

    public List<PaiesqueDevice> getSelectedPaiesqueDevices() {
        return new ArrayList<>(selectedDevicesByUuid.values());
    }

    public List<Pair<String, String>> getSelectedDevices() {
        return new ArrayList<>(selectedDevicesLegacy);
    }

    @Override
    public IBinder onBind(Intent intent) { return binder; }

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        PaiesqueApplication app = (PaiesqueApplication) getApplication();
        recordingRepository = app.getDataManager().getRecordingRepository();
        bleManager = BleHeartRateManager.getInstance(this);
        gpsTracker = new GpsTracker(this);
        startHealthConnectFlushTimer();

        // Initialise barometer sensor
        sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        if (sensorManager != null) {
            barometerSensor = sensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE);
            if (barometerSensor == null) {
                AppLogger.d(TAG, "Barometer sensor not available on this device");
            }
        }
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

        // Get user UUID and resolve to auto‑increment user_id
        currentUserUuid = getCurrentUserUuid();
        currentUserId = recordingRepository.getOrCreateUserId(currentUserUuid);
        if (currentUserId == -1) {
            AppLogger.e(TAG, "Failed to get or create user");
            Toast.makeText(this, "User error – cannot record", Toast.LENGTH_SHORT).show();
            return;
        }

        if (selectedDevicesByUuid.isEmpty()) {
            AppLogger.w(TAG, "No device selected, cannot start recording");
            Toast.makeText(this, "No device selected", Toast.LENGTH_SHORT).show();
            return;
        }
        PaiesqueDevice firstDevice = selectedDevicesByUuid.values().iterator().next();
        UUID deviceGlobalUuid = firstDevice.getGlobalDeviceUuid();
        if (deviceGlobalUuid == null) {
            AppLogger.e(TAG, "Selected device has no global UUID");
            Toast.makeText(this, "Device cannot be uniquely identified", Toast.LENGTH_SHORT).show();
            return;
        }
        String deviceUuidStr = deviceGlobalUuid.toString();
        currentDeviceId = recordingRepository.getOrCreateDeviceId(
                deviceUuidStr,
                firstDevice.getManufacturer(),
                firstDevice.getModel(),
                firstDevice.getAdvertisingName(),
                firstDevice.getSerialNumber()
        );
        if (currentDeviceId == -1) {
            AppLogger.e(TAG, "Failed to get or create device");
            Toast.makeText(this, "Device error – cannot record", Toast.LENGTH_SHORT).show();
            return;
        }
        currentDeviceUuid = deviceUuidStr;
        currentGroupId = 0;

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

        // Start barometer sensor listener
        if (barometerSensor != null) {
            sensorManager.registerListener(this, barometerSensor, SensorManager.SENSOR_DELAY_UI);
            AppLogger.d(TAG, "Barometer sensor listener registered");
        } else {
            AppLogger.d(TAG, "No barometer sensor, altitude will be GPS only");
        }

        recordingRepository.startRecording(currentUserId, currentDeviceId, currentGroupId, currentDeviceUuid);
        AppLogger.d(TAG, "Recording started with user_id=" + currentUserId + ", device_id=" + currentDeviceId + ", group_id=" + currentGroupId);

        startSampleTimer();
        AppLogger.d(TAG, "Timer started immediately");
        notifyStateChanged(true, false);
    }

    public void pauseRecording() {
        if (!isRecording || isPaused) return;
        isPaused = true;
        pauseStartTime = System.currentTimeMillis();
        updateNotification();
        notifyStateChanged(true, true);
    }

    public void resumeRecording() {
        if (!isRecording || !isPaused) return;
        isPaused = false;
        totalPausedDuration += (System.currentTimeMillis() - pauseStartTime);
        updateNotification();
        notifyStateChanged(true, false);
    }

    public void stopRecording() {
        if (!isRecording) return;
        stopSampleTimer();
        setRecordingRunning(false);
        isRecording = false;
        AppLogger.d(TAG, "stopRecording: calling saveRecording()");
        recordingRepository.saveRecording();
        flushAllHealthConnect();
        stopBarometer();
        stopForeground(true);
        Toast.makeText(this, "Recording saved", Toast.LENGTH_SHORT).show();
        notifyStateChanged(false, false);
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
        recordingRepository.discardRecording();
        stopBarometer();
        stopForeground(true);
        notifyStateChanged(false, false);
    }

    private void stopBarometer() {
        if (sensorManager != null && barometerSensor != null) {
            sensorManager.unregisterListener(this);
            AppLogger.d(TAG, "Barometer sensor listener unregistered");
        }
        hasPressure = false;
        rawPressure = 0f;
        filteredPressure = 0f;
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
        sampleTimerExecutor = Executors.newSingleThreadScheduledExecutor();
        final long intervalMs = getSampleIntervalMs();
        AppLogger.d(TAG, "Starting sample timer with fixed delay " + intervalMs + " ms");

        sampleTimerExecutor.scheduleWithFixedDelay(new Runnable() {
            @Override
            public void run() {
                AppLogger.d(TAG, "Timer runnable executing");
                if (!isRecording || isPaused) return;

                for (Map.Entry<UUID, PaiesqueDevice> entry : selectedDevicesByUuid.entrySet()) {
                    PaiesqueDevice device = entry.getValue();
                    String addr = device.getBleAddress();
                    if (addr == null) continue;

                    // Make sure device has a global UUID (should have been checked earlier)
                    UUID deviceGlobalUuid = device.getGlobalDeviceUuid();
                    if (deviceGlobalUuid == null) {
                        AppLogger.w(TAG, "Skipping device without global UUID: " + device.getDisplayName());
                        continue;
                    }
                    // Resolve device_id for this device (should already exist)
                    long deviceId = recordingRepository.getOrCreateDeviceId(
                            deviceGlobalUuid.toString(),
                            device.getManufacturer(),
                            device.getModel(),
                            device.getAdvertisingName(),
                            device.getSerialNumber()
                    );
                    if (deviceId == -1) {
                        AppLogger.w(TAG, "Skipping device that cannot be stored: " + device.getDisplayName());
                        continue;
                    }

                    Location loc = gpsTracker.getLastLocation();
                    long now = System.currentTimeMillis();

                    int heartRate = bleManager.getLatestHeartRates().getOrDefault(addr, 0);
                    int hrv = (int) bleManager.getLatestRmssd(addr);
                    int rr = bleManager.getLatestRRInterval(addr);
                    String deviceName = device.getDisplayName();

                    double lat = 0.0;
                    double lon = 0.0;
                    double rawGpsAlt = 0.0;
                    float speed = 0f;
                    float distOffset = 0f;

                    double calibratedAlt = 0.0;
                    int altitudeSource = AppConstants.AltitudeSource.GPS;
                    float rawPressureVal = 0f;
                    float filteredPressureVal = 0f;

                    // Always read barometer data if available (independent of GPS)
                    if (hasPressure && barometerSensor != null) {
                        rawPressureVal = rawPressure;
                        filteredPressureVal = filteredPressure;
                        double baroAlt = pressureToAltitude(filteredPressure);
                        calibratedAlt = baroAlt + barometerOffset;
                        altitudeSource = AppConstants.AltitudeSource.HYBRID;
                    }

                    if (loc != null) {
                        int accuracyThreshold = getGpsAccuracyThreshold();
                        boolean locationValid = true;
                        if (accuracyThreshold > 0 && loc.hasAccuracy() && loc.getAccuracy() > accuracyThreshold) {
                            locationValid = false;
                            AppLogger.d(TAG, "Ignoring location due to poor accuracy: " + loc.getAccuracy() + "m > " + accuracyThreshold + "m");
                        }
                        if (locationValid) {
                            lat = loc.getLatitude();
                            lon = loc.getLongitude();
                            rawGpsAlt = loc.getAltitude();
                            speed = gpsTracker.getSmoothedSpeedKmh();
                            distOffset = (gpsTracker.getTotalDistanceMeters() - distanceAtRecordingStart) / 1000f;
                        }
                    }

                    // If barometer was not available, fall back to GPS altitude
                    if (!hasPressure || barometerSensor == null) {
                        calibratedAlt = rawGpsAlt;
                        altitudeSource = AppConstants.AltitudeSource.GPS;
                    }

                    RecordSample sample = new RecordSample(now, lat, lon, rawGpsAlt, speed,
                            heartRate, hrv, rr, deviceName, currentUserId, deviceId, currentGroupId);
                    sample.rawPressure = rawPressureVal;
                    sample.filteredPressure = filteredPressureVal;
                    sample.calibratedAltitude = calibratedAlt;
                    sample.altitudeSource = altitudeSource;
                    sample.distanceKm = distOffset;

                    recordingRepository.addSample(sample);
                    notifySampleAdded(sample);
                    AppLogger.d(TAG, "Timer sample added for " + deviceName + " at " + now);

                    if (heartRate > 0) {
                        HealthConnectHelper.HeartRateSample sampleHc =
                                new HealthConnectHelper.HeartRateSample(now, heartRate);
                        pendingHrBatches
                                .computeIfAbsent(deviceName, k -> Collections.synchronizedList(new ArrayList<>()))
                                .add(sampleHc);
                        notifyHeartRateUpdate(addr, heartRate);
                    }
                }
            }
        }, 0, intervalMs, TimeUnit.MILLISECONDS);
    }

    private double pressureToAltitude(float pressureHPa) {
        return 44330.0 * (1.0 - Math.pow(pressureHPa / 1013.25, 0.190284));
    }

    private void stopSampleTimer() {
        if (sampleTimerExecutor != null && !sampleTimerExecutor.isShutdown()) {
            sampleTimerExecutor.shutdownNow();
            sampleTimerExecutor = null;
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

    public void onHeartRateUpdateFromBle(PaiesqueDevice device, int heartRate) {
        if (!isRecording || isPaused) return;
        String addr = device.getBleAddress();
        if (addr != null) {
            notifyHeartRateUpdate(addr, heartRate);
        }
    }

    private void flushAllHealthConnect() {
        Map<String, List<HealthConnectHelper.HeartRateSample>> hrSnapshot;
        synchronized (pendingHrBatches) {
            hrSnapshot = new HashMap<>(pendingHrBatches);
            pendingHrBatches.clear();
        }
        for (Map.Entry<String, List<HealthConnectHelper.HeartRateSample>> entry : hrSnapshot.entrySet()) {
            String deviceName = entry.getKey();
            List<HealthConnectHelper.HeartRateSample> points = entry.getValue();
            if (points.isEmpty()) continue;

            PaiesqueDevice device = null;
            for (PaiesqueDevice d : selectedDevicesByUuid.values()) {
                if (d.getDisplayName().equals(deviceName)) {
                    device = d;
                    break;
                }
            }

            if (device == null) {
                pendingHrBatches
                        .computeIfAbsent(deviceName, k -> Collections.synchronizedList(new ArrayList<>()))
                        .addAll(points);
                continue;
            }

            String mfr = device.getManufacturer();
            String modelForHc = device.getModel();
            if (mfr == null || modelForHc == null || modelForHc.isEmpty()) {
                pendingHrBatches
                        .computeIfAbsent(deviceName, k -> Collections.synchronizedList(new ArrayList<>()))
                        .addAll(points);
                continue;
            }

            HealthConnectHelper.writeHeartRateSamples(RecordingService.this, points,
                    deviceName, mfr, modelForHc);
        }

        Map<String, List<Pair<Long, Integer>>> hrvSnapshot;
        synchronized (pendingHrvSamples) {
            hrvSnapshot = new HashMap<>(pendingHrvSamples);
            pendingHrvSamples.clear();
        }
        for (Map.Entry<String, List<Pair<Long, Integer>>> entry : hrvSnapshot.entrySet()) {
            String deviceName = entry.getKey();
            List<Pair<Long, Integer>> allPoints = entry.getValue();
            if (allPoints.isEmpty()) continue;

            PaiesqueDevice device = null;
            for (PaiesqueDevice d : selectedDevicesByUuid.values()) {
                if (d.getDisplayName().equals(deviceName)) {
                    device = d;
                    break;
                }
            }

            if (device == null) {
                pendingHrvSamples
                        .computeIfAbsent(deviceName, k -> Collections.synchronizedList(new ArrayList<>()))
                        .addAll(allPoints);
                continue;
            }

            String mfr = device.getManufacturer();
            String modelForHc = device.getModel();
            if (mfr == null || modelForHc == null || modelForHc.isEmpty()) {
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

            HealthConnectHelper.writeHrvSamples(this, points, deviceName, mfr, modelForHc);
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID, "Recording", NotificationManager.IMPORTANCE_LOW);
            NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (manager != null) manager.createNotificationChannel(channel);
        }
    }

    private Notification buildNotification() {
        Intent stopIntent = new Intent(this, RecordingService.class).setAction(ACTION_STOP);
        PendingIntent stopPI = PendingIntent.getService(this, 0, stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
        String hrText = "---";
        if (!selectedDevicesByUuid.isEmpty()) {
            PaiesqueDevice firstDevice = selectedDevicesByUuid.values().iterator().next();
            String addr = firstDevice.getBleAddress();
            if (addr != null) {
                Map<String, Integer> hrs = bleManager.getLatestHeartRates();
                Integer hr = hrs.get(firstDevice.getDisplayName());
                if (hr != null) hrText = hr + " bpm";
            }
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

    public float getCurrentSpeedKmh() { return gpsTracker.getSmoothedSpeedKmh(); }

    public String getElapsedTimeFormatted() {
        long elapsed = recordingStartTime > 0 ? System.currentTimeMillis() - recordingStartTime - totalPausedDuration : 0;
        if (isPaused && pauseStartTime > 0) elapsed -= (System.currentTimeMillis() - pauseStartTime);
        if (elapsed < 0) elapsed = 0;
        return String.format("%02d:%02d:%02d",
                TimeUnit.MILLISECONDS.toHours(elapsed),
                TimeUnit.MILLISECONDS.toMinutes(elapsed) % 60,
                TimeUnit.MILLISECONDS.toSeconds(elapsed) % 60);
    }

    public String getGpsStatus() { return gpsTracker.getGpsStatus(); }
    public float getGpsAccuracy() { return gpsTracker.getAccuracy(); }

    public boolean isRecording() { return isRecording; }
    public boolean isPaused() { return isPaused; }
    public boolean isGpsStale() {
        return (System.currentTimeMillis() - gpsTracker.getLastLocationTimestampMs()) > GPS_STALE_TIMEOUT_MS;
    }
    public Location getLastGpsLocation() { return gpsTracker.getLastLocation(); }
    public boolean isIgnoringPoorAccuracy() { return isIgnoringPoorAccuracy; }
    public float getLastGpsAccuracy() { return lastAccuracy; }

    public void setSpeedSmoothingMultiplier(float mult) {
        if (gpsTracker != null) gpsTracker.setSpeedSmoothingMultiplier(mult);
    }
    public void setUseLocationBasedSpeed(boolean useLocation) {
        if (gpsTracker != null) gpsTracker.setUseLocationBasedSpeed(useLocation);
    }
    public void setGpsAccuracyThreshold(int meters) {
        if (gpsTracker != null) gpsTracker.setAccuracyThresholdMeters(meters);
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

    private long getCurrentUserId() {
        return ((PaiesqueApplication) getApplication()).getDataManager().getUserId();
    }

    private String getCurrentUserUuid() {
        return ((PaiesqueApplication) getApplication()).getDataManager().getUserUuid();
    }

    public void setBarometerOffset(double offset) {
        this.barometerOffset = offset;
        AppLogger.d(TAG, "Barometer offset set to: " + offset);
    }

    // ========== SensorEventListener implementation ==========
    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event.sensor.getType() == Sensor.TYPE_PRESSURE) {
            rawPressure = event.values[0];
            if (!hasPressure) {
                filteredPressure = rawPressure;
                hasPressure = true;
            } else {
                filteredPressure = EWMA_ALPHA * rawPressure + (1 - EWMA_ALPHA) * filteredPressure;
            }
            // Logging at verbose level to avoid spam
            if (AppLogger.getLogLevel() == AppLogger.Level.VERBOSE) {
                AppLogger.v(TAG, String.format("Pressure: raw=%.2f, filtered=%.2f", rawPressure, filteredPressure));
            }
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
        // Not needed
    }

    @Override
    public void onDestroy() {
        stopSampleTimer();
        stopBarometer();
        setRecordingRunning(false);
        if (gpsTracker != null) gpsTracker.stop();
        gpsActive = false;
        super.onDestroy();
    }
}