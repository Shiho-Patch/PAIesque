package org.ojrandom.paiesque.analysis;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.location.Location;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Pair;

import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.recording.RecordingService;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public class LiveRecordingManager implements RecordingService.RecordingListener {

    private static final String TAG = "LiveRecordingManager";

    private final Context context;
    private final LiveRecordingListener listener;

    private RecordingService recordingService;
    private boolean isServiceBound = false;

    private String selectedDeviceName = null;
    private final List<RecordSample> allSamples = new ArrayList<>();
    private boolean isRecording = false;
    private boolean isPaused = false;
    private List<String> connectedDeviceNames = new ArrayList<>();
    private List<Pair<String, String>> pendingDevices = null;

    public interface LiveRecordingListener {
        void onSamplesUpdated(List<RecordSample> samples);
        void onHeartRateUpdate(String deviceName, int heartRate);
        void onRecordingStateChanged(boolean isRecording, boolean isPaused);
        void onConnectedDevicesChanged(List<String> deviceNames);
    }

    public LiveRecordingManager(Context context, LiveRecordingListener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    private final ServiceConnection serviceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            RecordingService.LocalBinder binder = (RecordingService.LocalBinder) service;
            recordingService = binder.getService();
            isServiceBound = true;
            recordingService.addListener(LiveRecordingManager.this);

            // Apply any pending devices
            if (pendingDevices != null && !pendingDevices.isEmpty()) {
                recordingService.setSelectedDevices(pendingDevices);
                pendingDevices = null;
            }

            // Fetch initial state
            isRecording = recordingService.isRecording();
            isPaused = recordingService.isPaused();
            connectedDeviceNames = recordingService.getSelectedDeviceNames();

            loadSamplesAndNotify();

            // If not recording but devices are set, auto-start
            if (!isRecording && recordingService.getSelectedDevices() != null && !recordingService.getSelectedDevices().isEmpty()) {
                AppLogger.d(TAG, "Auto-starting recording after service connected");
                recordingService.startRecording();
            }

            listener.onConnectedDevicesChanged(connectedDeviceNames);
            if (!connectedDeviceNames.isEmpty()) {
                int hr = recordingService.getHeartRateForDevice(connectedDeviceNames.get(0));
                if (hr > 0) {
                    listener.onHeartRateUpdate(connectedDeviceNames.get(0), hr);
                }
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            isServiceBound = false;
            recordingService = null;
        }
    };

    private void loadSamplesAndNotify() {
        if (recordingService == null) return;
        allSamples.clear();
        List<RecordSample> fresh = recordingService.getAllSamples();
        allSamples.addAll(fresh);
        AppLogger.d(TAG, "loadSamplesAndNotify: loaded " + fresh.size() + " samples");
        listener.onRecordingStateChanged(isRecording, isPaused);
        listener.onSamplesUpdated(filterSamplesByDevice(allSamples));
    }

    public void start() {
        if (!isServiceBound) {
            Intent intent = new Intent(context, RecordingService.class);
            context.bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE);
        }
    }

    public void stop() {
        if (isServiceBound) {
            if (recordingService != null) {
                recordingService.removeListener(this);
            }
            context.unbindService(serviceConnection);
            isServiceBound = false;
            recordingService = null;
        }
        allSamples.clear();
        connectedDeviceNames.clear();
        isRecording = false;
        isPaused = false;
        selectedDeviceName = null;
        pendingDevices = null;
    }

    public void setSelectedDevices(List<Pair<String, String>> devices) {
        if (recordingService != null) {
            recordingService.setSelectedDevices(devices);
        } else {
            pendingDevices = new ArrayList<>(devices);
        }
    }

    public void setSelectedDevice(String deviceName) {
        selectedDeviceName = deviceName;
        if (allSamples.isEmpty()) {
            listener.onSamplesUpdated(new ArrayList<>());
        } else {
            listener.onSamplesUpdated(filterSamplesByDevice(allSamples));
        }
    }

    public List<String> getConnectedDeviceNames() {
        return new ArrayList<>(connectedDeviceNames);
    }

    public boolean isRecording() {
        return isRecording;
    }

    public boolean isPaused() {
        return isPaused;
    }

    public List<RecordSample> getCurrentSamples() {
        return new ArrayList<>(allSamples);
    }

    public Location getLastLocation() {
        if (recordingService != null) {
            return recordingService.getLastGpsLocation();
        }
        return null;
    }

    public void pauseRecording() {
        if (recordingService != null) {
            recordingService.pauseRecording();
        }
    }

    public void resumeRecording() {
        if (recordingService != null) {
            recordingService.resumeRecording();
        }
    }

    public void stopRecording() {
        if (recordingService != null) {
            recordingService.stopRecording();
        }
    }

    public void discardRecording() {
        if (recordingService != null) {
            recordingService.discardRecording();
        }
    }

    @Override
    public void onHeartRateUpdate(String deviceName, int heartRate) {
        listener.onHeartRateUpdate(deviceName, heartRate);
    }

    @Override
    public void onSampleAdded(RecordSample sample) {
        allSamples.add(sample);
        listener.onSamplesUpdated(filterSamplesByDevice(allSamples));
    }

    @Override
    public void onRecordingStateChanged(boolean recording, boolean paused) {
        isRecording = recording;
        isPaused = paused;
        listener.onRecordingStateChanged(recording, paused);
    }

    @Override
    public void onConnectedDevicesChanged(List<String> deviceNames) {
        connectedDeviceNames.clear();
        connectedDeviceNames.addAll(deviceNames);
        listener.onConnectedDevicesChanged(deviceNames);
    }

    private List<RecordSample> filterSamplesByDevice(List<RecordSample> samples) {
        if (selectedDeviceName == null || selectedDeviceName.isEmpty()) {
            return new ArrayList<>(samples);
        }
        List<RecordSample> filtered = new ArrayList<>();
        for (RecordSample s : samples) {
            if (selectedDeviceName.equals(s.deviceName)) {
                filtered.add(s);
            }
        }
        return filtered;
    }
}