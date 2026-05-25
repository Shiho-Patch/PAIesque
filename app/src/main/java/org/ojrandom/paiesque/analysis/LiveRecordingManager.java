package org.ojrandom.paiesque.analysis;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.recording.PaiesqueDevice;
import org.ojrandom.paiesque.recording.RecordingRepository;
import org.ojrandom.paiesque.recording.RecordingService;

import java.util.ArrayList;
import java.util.List;

public class LiveRecordingManager implements RecordingService.RecordingListener {

    private static final String TAG = "LiveRecordingManager";
    private static final long MIN_POLL_INTERVAL_MS = 5000;

    private final Context context;
    private final LiveRecordingListener listener;
    private final RecordingRepository repository;

    private RecordingService recordingService;
    private boolean isServiceBound = false;

    private PaiesqueDevice selectedDevice = null;
    private final List<RecordSample> allSamples = new ArrayList<>();
    private boolean isRecording = false;
    private boolean isPaused = false;
    private List<PaiesqueDevice> connectedDevices = new ArrayList<>();

    private Handler pollHandler;
    private Runnable pollRunnable;
    private long pollIntervalMs = MIN_POLL_INTERVAL_MS;
    private long lastPollTimestamp = 0;
    private boolean pollingActive = false;

    public interface LiveRecordingListener {
        void onSamplesUpdated(List<RecordSample> samples);
        void onHeartRateUpdate(PaiesqueDevice device, int heartRate);
        void onRecordingStateChanged(boolean isRecording, boolean isPaused);
        void onConnectedDevicesChanged(List<PaiesqueDevice> devices);
    }

    public LiveRecordingManager(Context context, LiveRecordingListener listener, RecordingRepository repository) {
        this.context = context.getApplicationContext();
        this.listener = listener;
        this.repository = repository;
    }

    private final ServiceConnection serviceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            RecordingService.LocalBinder binder = (RecordingService.LocalBinder) service;
            recordingService = binder.getService();
            isServiceBound = true;
            recordingService.addListener(LiveRecordingManager.this);

            isRecording = recordingService.isRecording();
            isPaused = recordingService.isPaused();
            connectedDevices = recordingService.getSelectedPaiesqueDevices();

            new Thread(() -> {
                List<RecordSample> initial = repository.getLiveSamples(0);
                if (!initial.isEmpty()) {
                    allSamples.clear();
                    allSamples.addAll(initial);
                    listener.onSamplesUpdated(new ArrayList<>(allSamples));
                }
            }).start();

            listener.onConnectedDevicesChanged(connectedDevices);
            if (isRecording && !isPaused) {
                startPolling();
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            isServiceBound = false;
            recordingService = null;
        }
    };

    public void start() {
        if (!isServiceBound) {
            Intent intent = new Intent(context, RecordingService.class);
            context.bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE);
        }
    }

    public void stop() {
        stopPolling();
        if (isServiceBound) {
            if (recordingService != null) {
                recordingService.removeListener(this);
            }
            context.unbindService(serviceConnection);
            isServiceBound = false;
            recordingService = null;
        }
        allSamples.clear();
        connectedDevices.clear();
        isRecording = false;
        isPaused = false;
        selectedDevice = null;
    }

    public void setSelectedDevice(PaiesqueDevice device) {
        this.selectedDevice = device;
    }

    public void setPollInterval(long intervalMs) {
        this.pollIntervalMs = Math.max(MIN_POLL_INTERVAL_MS, intervalMs);
        if (pollingActive) {
            stopPolling();
            startPolling();
        }
    }

    private void startPolling() {
        if (pollingActive) stopPolling();
        pollingActive = true;
        lastPollTimestamp = System.currentTimeMillis();
        pollHandler = new Handler(Looper.getMainLooper());
        pollRunnable = new Runnable() {
            @Override
            public void run() {
                if (!pollingActive) return;
                if (recordingService != null && recordingService.isRecording() && !recordingService.isPaused()) {
                    List<RecordSample> newSamples = repository.getLiveSamples(lastPollTimestamp);
                    if (!newSamples.isEmpty()) {
                        lastPollTimestamp = newSamples.get(newSamples.size() - 1).timestampUtcMillis;
                        allSamples.addAll(newSamples);
                        listener.onSamplesUpdated(new ArrayList<>(allSamples));
                    }
                }
                pollHandler.postDelayed(this, pollIntervalMs);
            }
        };
        pollHandler.post(pollRunnable);
    }

    private void stopPolling() {
        pollingActive = false;
        if (pollHandler != null && pollRunnable != null) {
            pollHandler.removeCallbacks(pollRunnable);
        }
        pollHandler = null;
        pollRunnable = null;
    }

    public boolean isRecording() { return isRecording; }

    public List<RecordSample> getCurrentSamples() {
        return new ArrayList<>(allSamples);
    }

    public void refreshDeviceList() {
        if (recordingService != null) {
            connectedDevices = recordingService.getSelectedPaiesqueDevices();
            listener.onConnectedDevicesChanged(connectedDevices);
        }
    }

    // RecordingService.RecordingListener callbacks
    @Override
    public void onHeartRateUpdate(String address, int heartRate) {
        PaiesqueDevice device = null;
        for (PaiesqueDevice d : connectedDevices) {
            if (address.equals(d.getBleAddress())) {
                device = d;
                break;
            }
        }
        if (device != null) {
            listener.onHeartRateUpdate(device, heartRate);
        }
    }

    @Override
    public void onSampleAdded(RecordSample sample) {
        // Not used for chart updates – polling will pick it up.
    }

    @Override
    public void onRecordingStateChanged(boolean recording, boolean paused) {
        isRecording = recording;
        isPaused = paused;
        listener.onRecordingStateChanged(recording, paused);
        if (!recording) {
            stopPolling();
        } else if (recording && !paused && !pollingActive) {
            startPolling();
        }
    }

    @Override
    public void onConnectedDevicesChanged(List<PaiesqueDevice> devices) {
        connectedDevices = devices;
        listener.onConnectedDevicesChanged(devices);
    }
}