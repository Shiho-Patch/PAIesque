package org.ojrandom.paiesque.recording;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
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
import android.os.PowerManager;

import java.io.ByteArrayOutputStream;
import java.util.concurrent.atomic.AtomicBoolean;

import androidx.core.app.NotificationCompat;

import org.json.JSONArray;
import org.json.JSONObject;
import org.ojrandom.paiesque.PaiesqueApplication;
import org.ojrandom.paiesque.R;
import org.ojrandom.paiesque.analysis.RecordSample;
import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.data.healthconnect.HealthConnectHelper;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.managers.SettingsManager;
import org.ojrandom.paiesque.sharing.SharingManager;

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

    private final Map<Long, RecordingRepository.DeviceInfo> selectedDevicesById = new ConcurrentHashMap<>();
    private final Map<String, Long> selectedAddressToDeviceId = new ConcurrentHashMap<>();

    private final Map<String, List<HealthConnectHelper.HeartRateSample>> pendingHrBatches = new ConcurrentHashMap<>();
    private final Map<String, List<Pair<Long, Integer>>> pendingHrvSamples = new ConcurrentHashMap<>();

    private ScheduledExecutorService sampleTimerExecutor;

    private volatile boolean isIgnoringPoorAccuracy = false;
    private float lastAccuracy = 0f;

    private long currentUserId = -1;
    private long currentGroupId = 0;

    private double fixedBarometerOffset = 0.0;

    private SensorManager sensorManager;
    private Sensor barometerSensor;
    private float rawPressure = 0f;
    private float filteredPressure = 0f;
    private boolean hasPressure = false;
    private static final float EWMA_ALPHA = 0.2f;

    private Handler healthConnectHandler;
    private Runnable healthConnectFlushRunnable;

    private PowerManager.WakeLock wakeLock;
    private final AtomicBoolean recordingInProgress = new AtomicBoolean(false);
    private boolean firstAltitudeLogged = false;
    private boolean gpsFixLogged = false;

    private android.content.SharedPreferences prefs;
    private Location lastKnownLocation;
    private long lastStatusUploadTime = 0;

    public interface RecordingListener {
        void onHeartRateUpdate(String address, int heartRate);
        void onSampleAdded(RecordSample sample);
        void onRecordingStateChanged(boolean isRecording, boolean isPaused);
    }

    private final List<RecordingListener> listeners = new CopyOnWriteArrayList<>();

    public void addListener(RecordingListener listener) {
        if (listener != null && !listeners.contains(listener)) listeners.add(listener);
    }
    public void removeListener(RecordingListener listener) { listeners.remove(listener); }

    private void notifySampleAdded(RecordSample sample) {
        for (RecordingListener l : listeners) l.onSampleAdded(sample);
    }
    private void notifyHeartRateUpdate(String address, int heartRate) {
        for (RecordingListener l : listeners) l.onHeartRateUpdate(address, heartRate);
    }
    private void notifyStateChanged(boolean recording, boolean paused) {
        for (RecordingListener l : listeners) l.onRecordingStateChanged(recording, paused);
    }

    public List<RecordingRepository.DeviceInfo> getSelectedDevices() {
        List<RecordingRepository.DeviceInfo> result = new ArrayList<>(selectedDevicesById.values());
        AppLogger.d(TAG, "getSelectedDevices returning " + result.size() + " devices");
        for (RecordingRepository.DeviceInfo dev : result) {
            AppLogger.v(TAG, "  - device: id=" + dev.deviceId + ", name=" + dev.advertisingName);
        }
        return result;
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

        // Health Connect flush timer setup
        healthConnectHandler = new Handler(Looper.getMainLooper());
        healthConnectFlushRunnable = new Runnable() {
            @Override
            public void run() {
                if (isRecording && !isPaused) {
                    flushAllHealthConnect();
                }
                // Only re‑schedule if still recording
                if (isRecording) {
                    healthConnectHandler.postDelayed(this, 60_000);
                }
            }
        };

        sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        if (sensorManager != null) {
            barometerSensor = sensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE);
            if (barometerSensor != null) {
                sensorManager.registerListener(this, barometerSensor, SensorManager.SENSOR_DELAY_UI);
            }
        }

        // Load last known location for sharing fallback
        prefs = getSharedPreferences("sharing_last_location", MODE_PRIVATE);
        double savedLat = Double.longBitsToDouble(prefs.getLong("last_lat", Double.doubleToLongBits(Double.NaN)));
        double savedLon = Double.longBitsToDouble(prefs.getLong("last_lon", Double.doubleToLongBits(Double.NaN)));
        if (!Double.isNaN(savedLat) && !Double.isNaN(savedLon)) {
            lastKnownLocation = new Location("sharing");
            lastKnownLocation.setLatitude(savedLat);
            lastKnownLocation.setLongitude(savedLon);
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
        // Prevent two concurrent recordings from being started (e.g., double tap).
        // WHY: Without this, two rapid calls to startRecording() could both pass the
        // initial isRecording check before either sets the flag, leading to duplicate
        // service state, double wake locks, and corrupted data.
        if (!recordingInProgress.compareAndSet(false, true)) {
            AppLogger.w(TAG, "Recording already starting – ignoring duplicate start request");
            return;
        }

        if (isRecording) {
            recordingInProgress.set(false);
            return;
        }

        // Re‑fetch the repository in case the database was deleted (new identity)
        recordingRepository = ((PaiesqueApplication) getApplication()).getDataManager().getRecordingRepository();

        String userUuid = getCurrentUserUuid();
        currentUserId = recordingRepository.getOrCreateUserId(userUuid);
        if (currentUserId == -1) {
            AppLogger.e(TAG, "Failed to get or create user");
            Toast.makeText(this, "User error – cannot record", Toast.LENGTH_SHORT).show();
            recordingInProgress.set(false);
            return;
        }

        if (selectedDevicesById.isEmpty()) {
            AppLogger.w(TAG, "No device selected, cannot start recording");
            Toast.makeText(this, "No device selected", Toast.LENGTH_SHORT).show();
            recordingInProgress.set(false);
            return;
        }

        RecordingRepository.DeviceInfo firstDevice = selectedDevicesById.values().iterator().next();
        long currentDeviceId = firstDevice.deviceId;

        setRecordingRunning(true);
        isRecording = true;
        isPaused = false;
        recordingStartTime = System.currentTimeMillis();
        totalPausedDuration = 0L;
        startForeground(NOTIFICATION_ID, buildNotification());

        // Keep CPU awake for the whole recording
        acquireWakeLock();

        if (!gpsActive) {
            gpsTracker.start();
            gpsActive = true;
        }
        float mult = getSpeedSmoothingMultiplier();
        gpsTracker.setSpeedSmoothingMultiplier(mult);
        distanceAtRecordingStart = gpsTracker.getTotalDistanceMeters();
        gpsTracker.setAccuracyThresholdMeters(getGpsAccuracyThreshold());

        // Reset altitude/GPS first‑event flags for this recording
        firstAltitudeLogged = false;
        gpsFixLogged = false;

        boolean hasBaroHardware = (barometerSensor != null);
        SettingsManager sm = getSettingsManager();

        if (hasBaroHardware) {
            AppLogger.i(TAG, "Altitude source: barometer (phone has pressure sensor) – dead‑band: " +
                    sm.getAscentBaroThreshold() + " m (barometric)");
        } else {
            AppLogger.i(TAG, "Altitude source: GPS only (no barometer available) – dead‑band: " +
                    sm.getAscentGpsThreshold() + " m (GPS)");
        }

        recordingRepository.startRecording(currentUserId, currentDeviceId, currentGroupId);
        startSampleTimer();
        startHealthConnectFlushTimer();
        notifyStateChanged(true, false);
        AppLogger.i(TAG, "Recording started (session " + recordingRepository.getCurrentSessionId() + ")");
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
        startHealthConnectFlushTimer();
        notifyStateChanged(true, false);
    }

    public void stopRecording() {
        if (!isRecording) return;
        stopSampleTimer();
        setRecordingRunning(false);
        isRecording = false;
        recordingInProgress.set(false);

        AppLogger.i(TAG, "Recording stopping (session " + recordingRepository.getCurrentSessionId() + ")");
        recordingRepository.saveRecording(() -> {
            flushAllHealthConnect();
            exportRecordingSamples();

            // Sharing: upload recording CSVs for all selected devices
            if (SharingManager.getInstance(RecordingService.this).isEnabled()) {
                SettingsManager sm = getSettingsManager();
                String serverUrl = sm.getStringSetting(AppConstants.Settings.KEY_SHARING_SERVER_URL, "");
                String apiKey    = sm.getStringSetting(AppConstants.Settings.KEY_SHARING_API_KEY, "");
                if (!serverUrl.isEmpty() && !apiKey.isEmpty()) {
                    String userUuid  = getCurrentUserUuid();
                    String groupName = sm.getStringSetting(AppConstants.Settings.KEY_SHARING_GROUP_NAME, "");
                    String groupUuid = ((PaiesqueApplication) getApplication()).getDataManager().getGroupUuid(groupName);
                    String date = new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date());

                    for (RecordingRepository.DeviceInfo dev : selectedDevicesById.values()) {
                        String deviceName = dev.advertisingName.replace(" ", "_");
                        AppLogger.d(TAG, "Sharing: preparing upload for device " + deviceName);
                        new Thread(() -> {
                            try {
                                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                                CsvWriter csvWriter = new CsvWriter();
                                csvWriter.writeCsv(
                                        recordingRepository.getSamples(currentUserId, dev.deviceId, recordingStartTime, System.currentTimeMillis()),
                                        baos, deviceName, userUuid);
                                String csvBody = baos.toString("UTF-8");
                                SharingManager.getInstance(RecordingService.this).uploadRecording(
                                        serverUrl, apiKey, userUuid, groupUuid, deviceName, date, csvBody);
                            } catch (Exception e) {
                                AppLogger.e(TAG, "Error uploading recording CSV for " + deviceName, e);
                            }
                        }).start();
                    }
                }
            }

            stopForeground(true);
            releaseWakeLock();
            Toast.makeText(this, "Recording saved", Toast.LENGTH_SHORT).show();
            notifyStateChanged(false, false);
        });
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
        recordingInProgress.set(false);
        stopForeground(true);
        releaseWakeLock();
        notifyStateChanged(false, false);
        AppLogger.i(TAG, "Recording discarded (session " + recordingRepository.getCurrentSessionId() + ")");
    }

    private void stopBarometer() {
        if (sensorManager != null && barometerSensor != null) {
            sensorManager.unregisterListener(this);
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
        if (sampleTimerExecutor != null && !sampleTimerExecutor.isShutdown()) {
            AppLogger.w(TAG, "Sample timer already running, ignoring start request");
            return;
        }

        stopSampleTimer();
        sampleTimerExecutor = Executors.newSingleThreadScheduledExecutor();
        final long intervalMs = getSampleIntervalMs();
        sampleTimerExecutor.scheduleWithFixedDelay(() -> {
            try {
                if (!isRecording || isPaused) return;
                for (RecordingRepository.DeviceInfo device : selectedDevicesById.values()) {
                    String addr = device.lastBleAddress;
                    if (addr == null) continue;

                    long deviceId = device.deviceId;
                    Location loc = gpsTracker.getLastLocation();
                    long now = System.currentTimeMillis();
                    long lastTimestamp = gpsTracker.getLastLocationTimestampMs();

                    if (loc == null && lastTimestamp > 0 && (now - lastTimestamp) > 30_000) {
                        AppLogger.w(TAG, "GPS signal stale for " + (now - lastTimestamp) + " ms");
                    }

                    int heartRate = 0;
                    if (bleManager.isConnected(addr)) {
                        heartRate = bleManager.getLatestHeartRates().getOrDefault(addr, 0);
                    }
                    int hrv = (int) bleManager.getLatestRmssd(addr);
                    int rr = bleManager.getLatestRRInterval(addr);
                    String deviceName = device.advertisingName;

                    double lat = 0.0, lon = 0.0;
                    float speed = 0f, distOffset = 0f;
                    double altitude = Double.NaN;
                    int altitudeSource = AppConstants.AltitudeSource.GPS;   // default

                    if (hasPressure && barometerSensor != null) {
                        double baroAlt = pressureToAltitude(filteredPressure);
                        altitude = baroAlt + fixedBarometerOffset;
                        altitudeSource = AppConstants.AltitudeSource.HYBRID;
                    } else if (loc != null && loc.hasAltitude()) {
                        altitude = loc.getAltitude();
                        altitudeSource = AppConstants.AltitudeSource.GPS;
                    }

                    if (!firstAltitudeLogged && !Double.isNaN(altitude)) {
                        String source = (altitudeSource == AppConstants.AltitudeSource.HYBRID) ? "barometer" : "GPS";
                        AppLogger.i(TAG, "First altitude sample: " + altitude + " m (source: " + source + ")");
                        firstAltitudeLogged = true;
                    }

                    if (!gpsFixLogged && loc != null && loc.hasAccuracy()) {
                        AppLogger.i(TAG, "First GPS fix acquired: accuracy ±" + Math.round(loc.getAccuracy()) + " m");
                        gpsFixLogged = true;
                    }

                    if (loc != null) {
                        int accuracyThreshold = getGpsAccuracyThreshold();
                        boolean locationValid = (accuracyThreshold == 0) || (loc.hasAccuracy() && loc.getAccuracy() <= accuracyThreshold);
                        if (locationValid) {
                            lat = loc.getLatitude();
                            lon = loc.getLongitude();
                            speed = gpsTracker.getSmoothedSpeedKmh();
                            distOffset = (gpsTracker.getTotalDistanceMeters() - distanceAtRecordingStart) / 1000f;

                            // Persist last known location for sharing fallback
                            prefs.edit()
                                    .putLong("last_lat", Double.doubleToLongBits(loc.getLatitude()))
                                    .putLong("last_lon", Double.doubleToLongBits(loc.getLongitude()))
                                    .apply();
                            lastKnownLocation = loc;
                        }
                    }

                    RecordSample sample = new RecordSample(now, lat, lon, altitude, speed,
                            heartRate, hrv, rr, deviceName, currentUserId, deviceId, currentGroupId);
                    sample.altitudeSource = altitudeSource;
                    sample.distanceKm = distOffset;

                    recordingRepository.addSample(sample);
                    notifySampleAdded(sample);

                    if (heartRate > 0) {
                        HealthConnectHelper.HeartRateSample sampleHc = new HealthConnectHelper.HeartRateSample(now, heartRate);
                        pendingHrBatches.computeIfAbsent(deviceName, k -> Collections.synchronizedList(new ArrayList<>())).add(sampleHc);
                        notifyHeartRateUpdate(addr, heartRate);
                    }

                    if (hrv > 0) {
                        pendingHrvSamples.computeIfAbsent(deviceName, k -> Collections.synchronizedList(new ArrayList<>()))
                                .add(new Pair<>(now, hrv));
                    }

                    // Sharing: upload status only after the sharing interval has passed
                    long sharingIntervalMs = TimeUnit.SECONDS.toMillis(
                            getSettingsManager().getIntSetting(AppConstants.Settings.KEY_SHARING_INTERVAL, 60));
                    if (now - lastStatusUploadTime >= sharingIntervalMs) {
                        boolean hasValidLocation = loc != null && loc.hasAccuracy() &&
                                (getGpsAccuracyThreshold() == 0 || loc.getAccuracy() <= getGpsAccuracyThreshold());
                        if ((heartRate > 0 || hasValidLocation) && SharingManager.getInstance(RecordingService.this).isEnabled()) {
                            SettingsManager sm = getSettingsManager();
                            String serverUrl = sm.getStringSetting(AppConstants.Settings.KEY_SHARING_SERVER_URL, "");
                            String apiKey    = sm.getStringSetting(AppConstants.Settings.KEY_SHARING_API_KEY, "");
                            if (!serverUrl.isEmpty() && !apiKey.isEmpty()) {
                                String userUuid  = getCurrentUserUuid();
                                String groupName = sm.getStringSetting(AppConstants.Settings.KEY_SHARING_GROUP_NAME, "");
                                String groupUuid = ((PaiesqueApplication) getApplication()).getDataManager().getGroupUuid(groupName);
                                String userName  = sm.getStringSetting(AppConstants.Settings.KEY_SHARING_USER_NAME, "Unknown");

                                try {
                                    JSONObject status = new JSONObject();
                                    status.put("user_uuid", userUuid);
                                    status.put("group_uuid", groupUuid);
                                    status.put("user_name", userName);
                                    status.put("group_name", groupName);
                                    status.put("last_sample_time", new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).format(new Date()));
                                    status.put("heart_rate", heartRate > 0 ? heartRate : null);
                                    status.put("hrv", hrv > 0 ? hrv : null);

                                    // Use current location if valid, else fall back to last known
                                    Location locToSend = null;
                                    if (hasValidLocation) {
                                        locToSend = loc;
                                    } else if (lastKnownLocation != null) {
                                        locToSend = lastKnownLocation;
                                    }
                                    if (locToSend != null) {
                                        JSONObject locJson = new JSONObject();
                                        locJson.put("lat", locToSend.getLatitude());
                                        locJson.put("lon", locToSend.getLongitude());
                                        locJson.put("accuracy", locToSend.hasAccuracy() ? locToSend.getAccuracy() : 0);
                                        status.put("location", locJson);
                                    }

                                    status.put("speed", speed);
                                    status.put("altitude", Double.isNaN(altitude) ? null : altitude);
                                    status.put("distance", distOffset);
                                    status.put("device", deviceName.replace(" ", "_"));

                                    String statusStr = status.toString();
                                    AppLogger.d(TAG, "Sharing status JSON: " + statusStr);
                                    SharingManager.getInstance(RecordingService.this).uploadStatus(
                                            serverUrl, apiKey, userUuid, groupUuid, userName, groupName, statusStr);
                                    lastStatusUploadTime = now;
                                } catch (Exception e) {
                                    AppLogger.e(TAG, "Error building/uploading status JSON", e);
                                }
                            }
                        }
                    }
                }
            } catch (Exception e) {
                AppLogger.e(TAG, "Unhandled exception in sample timer loop", e);
            }
        }, 0, intervalMs, TimeUnit.MILLISECONDS);
    }

    private void stopSampleTimer() {
        if (sampleTimerExecutor != null && !sampleTimerExecutor.isShutdown()) {
            sampleTimerExecutor.shutdownNow();
            sampleTimerExecutor = null;
        }
    }

    private void startHealthConnectFlushTimer() {
        if (healthConnectHandler != null && healthConnectFlushRunnable != null) {
            healthConnectHandler.removeCallbacks(healthConnectFlushRunnable);
            if (isRecording) {
                healthConnectHandler.postDelayed(healthConnectFlushRunnable, 60_000);
            }
        }
    }

    private void flushAllHealthConnect() {
        // Heart rate batches
        Map<String, List<HealthConnectHelper.HeartRateSample>> hrSnapshot;
        synchronized (pendingHrBatches) {
            hrSnapshot = new HashMap<>(pendingHrBatches);
            pendingHrBatches.clear();
        }
        for (Map.Entry<String, List<HealthConnectHelper.HeartRateSample>> entry : hrSnapshot.entrySet()) {
            String deviceName = entry.getKey();
            List<HealthConnectHelper.HeartRateSample> points = entry.getValue();
            if (points.isEmpty()) continue;

            RecordingRepository.DeviceInfo cached = null;
            for (RecordingRepository.DeviceInfo d : selectedDevicesById.values()) {
                if (d.advertisingName.equals(deviceName)) {
                    cached = d;
                    break;
                }
            }
            if (cached == null) {
                pendingHrBatches.computeIfAbsent(deviceName, k -> Collections.synchronizedList(new ArrayList<>())).addAll(points);
                continue;
            }

            RecordingRepository.DeviceInfo fresh = getFreshDeviceInfo(cached);
            if (fresh == null) fresh = cached;

            String mfr = fresh.manufacturer != null ? fresh.manufacturer : "";
            String modelForHc = buildModelForHealthConnect(fresh.advertisingName, mfr);

            try {
                HealthConnectHelper.writeHeartRateSamples(RecordingService.this, points,
                        fresh.advertisingName, mfr, modelForHc);
                AppLogger.i(TAG, "Health Connect: wrote " + points.size() + " HR samples for " + fresh.advertisingName);
            } catch (Exception e) {
                AppLogger.e(TAG, "Health Connect write failed (HR) for " + fresh.advertisingName, e);
            }
        }

        // HRV batches
        Map<String, List<Pair<Long, Integer>>> hrvSnapshot;
        synchronized (pendingHrvSamples) {
            hrvSnapshot = new HashMap<>(pendingHrvSamples);
            pendingHrvSamples.clear();
        }
        for (Map.Entry<String, List<Pair<Long, Integer>>> entry : hrvSnapshot.entrySet()) {
            String deviceName = entry.getKey();
            List<Pair<Long, Integer>> points = entry.getValue();
            if (points.isEmpty()) continue;

            RecordingRepository.DeviceInfo cached = null;
            for (RecordingRepository.DeviceInfo d : selectedDevicesById.values()) {
                if (d.advertisingName.equals(deviceName)) {
                    cached = d;
                    break;
                }
            }
            if (cached == null) {
                pendingHrvSamples.computeIfAbsent(deviceName, k -> Collections.synchronizedList(new ArrayList<>())).addAll(points);
                continue;
            }

            RecordingRepository.DeviceInfo fresh = getFreshDeviceInfo(cached);
            if (fresh == null) fresh = cached;

            String mfr = fresh.manufacturer != null ? fresh.manufacturer : "";
            String modelForHc = buildModelForHealthConnect(fresh.advertisingName, mfr);

            try {
                HealthConnectHelper.writeHrvSamples(RecordingService.this, points,
                        fresh.advertisingName, mfr, modelForHc);
                AppLogger.i(TAG, "Health Connect: wrote " + points.size() + " HRV samples for " + fresh.advertisingName);
            } catch (Exception e) {
                AppLogger.e(TAG, "Health Connect write failed (HRV) for " + fresh.advertisingName, e);
            }
        }
    }

    private RecordingRepository.DeviceInfo getFreshDeviceInfo(RecordingRepository.DeviceInfo cached) {
        if (cached == null) return null;
        SQLiteDatabase db = recordingRepository.getPermanentDb();
        String sql = "SELECT advertising_name, manufacturer, model FROM devices WHERE device_id = ?";
        try (Cursor cursor = db.rawQuery(sql, new String[]{String.valueOf(cached.deviceId)})) {
            if (cursor.moveToFirst()) {
                RecordingRepository.DeviceInfo fresh = new RecordingRepository.DeviceInfo();
                fresh.deviceId = cached.deviceId;
                fresh.advertisingName = cursor.getString(0);
                fresh.manufacturer = cursor.getString(1);
                fresh.model = cursor.getString(2);
                fresh.lastBleAddress = cached.lastBleAddress;
                AppLogger.d(TAG, "Refreshed device info for deviceId=" + fresh.deviceId +
                        ": manufacturer=" + fresh.manufacturer);
                return fresh;
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error refreshing device info", e);
        }
        return cached;
    }

    private String buildModelForHealthConnect(String advertisingName, String manufacturer) {
        if (manufacturer == null || manufacturer.isEmpty()) {
            return advertisingName;
        }
        String result = advertisingName;
        String lowerManufacturer = manufacturer.toLowerCase();
        String lowerResult = result.toLowerCase();
        int index = lowerResult.indexOf(lowerManufacturer);
        while (index != -1) {
            result = result.substring(0, index) + result.substring(index + manufacturer.length());
            lowerResult = result.toLowerCase();
            index = lowerResult.indexOf(lowerManufacturer);
        }
        result = result.trim();
        if (result.isEmpty()) {
            return advertisingName;
        }
        return result;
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
        if (!selectedDevicesById.isEmpty()) {
            RecordingRepository.DeviceInfo firstDevice = selectedDevicesById.values().iterator().next();
            String addr = firstDevice.lastBleAddress;
            if (addr != null) {
                Map<String, Integer> hrs = bleManager.getLatestHeartRates();
                Integer hr = hrs.get(firstDevice.advertisingName);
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
    public long getLastGpsLocationTimestampMs() {
        return gpsTracker.getLastLocationTimestampMs();
    }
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
        this.fixedBarometerOffset = offset;
        AppLogger.d(TAG, "Fixed barometer offset set to " + offset + " m");
    }

    public double getBarometricAltitude() {
        if (!hasPressure) return 0.0;
        return pressureToAltitude(filteredPressure);
    }

    public void setSelectedDevices(List<RecordingRepository.DeviceInfo> devices) {
        AppLogger.d(TAG, "setSelectedDevices called with " + (devices != null ? devices.size() : 0) + " devices");
        selectedDevicesById.clear();
        selectedAddressToDeviceId.clear();
        for (RecordingRepository.DeviceInfo dev : devices) {
            AppLogger.v(TAG, "  - adding device: id=" + dev.deviceId + ", name=" + dev.advertisingName + ", address=" + dev.lastBleAddress);
            selectedDevicesById.put(dev.deviceId, dev);
            if (dev.lastBleAddress != null) {
                selectedAddressToDeviceId.put(dev.lastBleAddress, dev.deviceId);
            }
        }
    }

    private double pressureToAltitude(float pressureHPa) {
        return 44330.0 * (1.0 - Math.pow(pressureHPa / 1013.25, 0.190284));
    }

    private void exportRecordingSamples() {
        if (selectedDevicesById.isEmpty() || recordingStartTime == 0) {
            AppLogger.d(TAG, "No devices or start time, skipping export");
            return;
        }

        long endTime = System.currentTimeMillis();
        new Thread(() -> {
            for (RecordingRepository.DeviceInfo device : selectedDevicesById.values()) {
                try {
                    List<RecordSample> samples = recordingRepository.getSamples(
                            currentUserId, device.deviceId, recordingStartTime, endTime);
                    if (samples.isEmpty()) continue;

                    String timestamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date(recordingStartTime));
                    String baseName = "Paiesque_Recording_" + device.advertisingName.replaceAll("[^a-zA-Z0-9]", "_") + "_" + timestamp;
                    exportGpx(samples, device, baseName);
                    exportCsv(samples, device, baseName);
                } catch (Exception e) {
                    AppLogger.e(TAG, "Export failed for device " + device.advertisingName, e);
                }
            }
        }).start();
    }

    private void exportGpx(List<RecordSample> samples, RecordingRepository.DeviceInfo device, String baseName) {
        try {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Files.FileColumns.DISPLAY_NAME, baseName + ".gpx");
            values.put(MediaStore.Files.FileColumns.MIME_TYPE, "application/gpx+xml");
            values.put(MediaStore.Files.FileColumns.RELATIVE_PATH,
                    Environment.DIRECTORY_DOCUMENTS + "/" + AppConstants.Directories.RECORDINGS);

            Uri uri = getContentResolver().insert(MediaStore.Files.getContentUri("external"), values);
            if (uri == null) {
                AppLogger.e(TAG, "Failed to create GPX file entry");
                return;
            }
            String fullPath = getFilePathFromUri(uri);
            AppLogger.i(TAG, "GPX file saved to: " + (fullPath != null ? fullPath : uri.toString()));

            try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                String deviceUuid = String.valueOf(device.deviceId);
                String userUuid = getCurrentUserUuid();
                new GpxWriter().writeGpx(samples, os, device.advertisingName, deviceUuid, userUuid);
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error writing GPX for " + device.advertisingName, e);
        }
    }

    private void exportCsv(List<RecordSample> samples, RecordingRepository.DeviceInfo device, String baseName) {
        try {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Files.FileColumns.DISPLAY_NAME, baseName + ".csv");
            values.put(MediaStore.Files.FileColumns.MIME_TYPE, "text/csv");
            values.put(MediaStore.Files.FileColumns.RELATIVE_PATH,
                    Environment.DIRECTORY_DOCUMENTS + "/" + AppConstants.Directories.RECORDINGS);

            Uri uri = getContentResolver().insert(MediaStore.Files.getContentUri("external"), values);
            if (uri == null) {
                AppLogger.e(TAG, "Failed to create CSV file entry");
                return;
            }
            String fullPath = getFilePathFromUri(uri);
            AppLogger.i(TAG, "CSV file saved to: " + (fullPath != null ? fullPath : uri.toString()));

            try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                String userUuid = getCurrentUserUuid();
                new CsvWriter().writeCsv(samples, os, device.advertisingName, userUuid);
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error writing CSV for " + device.advertisingName, e);
        }
    }

    private String getFilePathFromUri(Uri uri) {
        String path = null;
        try (Cursor cursor = getContentResolver().query(uri, new String[]{MediaStore.MediaColumns.DATA}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int columnIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATA);
                path = cursor.getString(columnIndex);
            }
        } catch (Exception e) {
            AppLogger.w(TAG, "Could not resolve file path for URI: " + uri, e);
        }
        return path;
    }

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
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) { }

    private void setRecordingRunning(boolean running) { sIsRecording = running; }

    @Override
    public void onDestroy() {
        stopSampleTimer();
        if (sensorManager != null && barometerSensor != null) {
            sensorManager.unregisterListener(this);
        }
        setRecordingRunning(false);
        if (gpsTracker != null) gpsTracker.stop();
        gpsActive = false;

        // Cancel health connect flush timer
        if (healthConnectHandler != null && healthConnectFlushRunnable != null) {
            healthConnectHandler.removeCallbacks(healthConnectFlushRunnable);
        }

        // Release CPU wake lock if still held (e.g., unexpected service kill)
        releaseWakeLock();

        super.onDestroy();
    }

    /**
     * Acquire a PARTIAL_WAKE_LOCK for the entire recording.
     *
     * WHY: The sample timer runs on a ScheduledExecutorService. When the screen turns off,
     * Android can put the CPU to sleep (especially in Doze mode). Without a wake lock,
     * the timer stops firing, and samples are silently lost. A partial wake lock keeps
     * the CPU awake while still allowing the screen to turn off, ensuring the recording
     * continues for hours.
     *
     * The wake lock is released in stopRecording(), discardRecording(), and onDestroy().
     */
    private void acquireWakeLock() {
        if (wakeLock == null) {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Paiesque::Recording");
                wakeLock.setReferenceCounted(false);
            }
        }
        if (wakeLock != null && !wakeLock.isHeld()) {
            // Timeout is a safety net; the wakelock is released explicitly when recording stops
            wakeLock.acquire(24 * 3600 * 1000L);
            AppLogger.d(TAG, "Partial wakeLock acquired");
        }
    }

    private void releaseWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
            AppLogger.d(TAG, "Partial wakeLock released");
        }
    }
}