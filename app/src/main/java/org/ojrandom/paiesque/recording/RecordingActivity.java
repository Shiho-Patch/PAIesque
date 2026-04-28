package org.ojrandom.paiesque.recording;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.content.res.TypedArray;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import org.ojrandom.paiesque.PaiesqueApplication;
import org.ojrandom.paiesque.R;
import org.ojrandom.paiesque.data.healthconnect.HealthConnectHelper;
import org.ojrandom.paiesque.data.healthconnect.HealthConnectPermissionHelper;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.managers.SettingsManager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class RecordingActivity extends AppCompatActivity {

    private static final String TAG = "RecordingActivity";
    private static final int REQ_BLE_LOCATION_PERMISSIONS = 100;
    private static final int REQUEST_ENABLE_BT = 101;

    private Button btnSelectDevices;
    private Button btnSampleInterval;
    private LinearLayout selectedDevicesContainer;
    private TextView speedText, distanceText, elapsedText, altitudeText, gpsStatusText;
    private Button startBtn, pauseResumeBtn, stopBtn;

    private BleHeartRateManager bleManager;
    private RecordingService recordingService;
    private boolean isServiceBound = false;
    private boolean isRecording = false;
    private boolean isPaused = false;
    private boolean mServiceAlreadyRunning = false;

    private HealthConnectPermissionHelper permissionHelper;
    private ActivityResultLauncher<Set<String>> healthConnectPermissionLauncher;

    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private Runnable uiUpdateRunnable;
    private Runnable gpsPreviewRunnable;

    private final Map<String, String> discoveredNames = new HashMap<>();
    private final Map<String, String> discoveredAddresses = new HashMap<>();
    private final Set<String> selectedAddresses = new HashSet<>();
    private final Map<String, View> deviceViews = new HashMap<>();
    private final Map<String, TextView> hrTextViews = new HashMap<>();

    private final ServiceConnection connection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder serviceBinder) {
            RecordingService.LocalBinder binder = (RecordingService.LocalBinder) serviceBinder;
            recordingService = binder.getService();
            isServiceBound = true;
            AppLogger.d(TAG, "Service bound");

            if (RecordingService.isRunning()) {
                mServiceAlreadyRunning = true;
                onRecordingServiceAlreadyRunning();
            } else {
                mServiceAlreadyRunning = false;
                recordingService.startGpsPreview();
                startGpsPreviewUpdates();
                handlePostBind();
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            isServiceBound = false;
            AppLogger.d(TAG, "Service unbound");
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AppLogger.d(TAG, "onCreate");
        setContentView(R.layout.activity_recording);

        btnSelectDevices = findViewById(R.id.btn_select_devices);
        selectedDevicesContainer = findViewById(R.id.selected_devices_container);
        speedText = findViewById(R.id.speed);
        distanceText = findViewById(R.id.distance);
        elapsedText = findViewById(R.id.elapsed);
        altitudeText = findViewById(R.id.altitude);
        gpsStatusText = findViewById(R.id.gps_status);
        startBtn = findViewById(R.id.btn_start);
        pauseResumeBtn = findViewById(R.id.btn_pause_resume);
        stopBtn = findViewById(R.id.btn_stop);
        btnSampleInterval = findViewById(R.id.btn_sample_interval);

        bleManager = new BleHeartRateManager(this);
        permissionHelper = new HealthConnectPermissionHelper(this);

        bleManager.setDeviceDiscoveryListener((name, address) -> {
            discoveredNames.put(address, name);
            discoveredAddresses.put(name, address);
        });

        bleManager.setHeartRateListener((address, bpm) -> runOnUiThread(() -> {
            TextView hrTextView = hrTextViews.get(address);
            if (hrTextView != null) {
                hrTextView.setText(bpm + " bpm");
            }
        }));

        btnSelectDevices.setOnClickListener(v -> showDeviceSelectionDialog());

        SettingsManager sm = ((PaiesqueApplication) getApplication()).getDataManager().getSettingsManager();
        int curInterval = sm.getRecordingSampleIntervalSeconds();
        btnSampleInterval.setText("Every " + curInterval + "s");
        btnSampleInterval.setOnClickListener(v -> showSampleIntervalDialog(sm));

        // ----- GPS accuracy threshold dialog, tappable label -----
        gpsStatusText.setClickable(true);
        gpsStatusText.setOnClickListener(v -> showGpsAccuracyDialog());

        healthConnectPermissionLauncher = HealthConnectHelper.createPermissionLauncher(this, granted -> {
            Set<String> readPerms = permissionHelper.getRequiredReadPermissions();
            Set<String> writePerms = HealthConnectHelper.getRequiredWritePermissions();
            boolean allGranted = granted.containsAll(readPerms) && granted.containsAll(writePerms);
            AppLogger.d(TAG, "Health Connect permissions result: allGranted=" + allGranted);
            if (!allGranted) {
                Toast.makeText(this, "Health Connect permissions not fully granted – recording will not save to Health Connect.", Toast.LENGTH_LONG).show();
            }
        });

        startBtn.setOnClickListener(v -> onStartRecording());
        pauseResumeBtn.setOnClickListener(v -> onPauseResume());
        stopBtn.setOnClickListener(v -> onStopRecording());
        pauseResumeBtn.setEnabled(false);
        stopBtn.setEnabled(false);

        checkPermissionsAndResume();
    }

    // ==================== Permission flow ====================
    private void checkPermissionsAndResume() {
        AppLogger.d(TAG, "Checking permissions...");
        if (!hasBlePermissions() || !hasLocationPermission()) {
            AppLogger.d(TAG, "Missing BLE/Location permissions, requesting...");
            ActivityCompat.requestPermissions(this,
                    new String[]{
                            Manifest.permission.BLUETOOTH_SCAN,
                            Manifest.permission.BLUETOOTH_CONNECT,
                            Manifest.permission.ACCESS_FINE_LOCATION
                    },
                    REQ_BLE_LOCATION_PERMISSIONS);
        } else {
            checkHealthConnectAndProceed();
        }
    }

    private void checkHealthConnectAndProceed() {
        AppLogger.d(TAG, "Checking Health Connect permissions...");
        if (permissionHelper.isHealthConnectAvailable()) {
            Set<String> required = new HashSet<>(permissionHelper.getRequiredReadPermissions());
            required.addAll(HealthConnectHelper.getRequiredWritePermissions());
            healthConnectPermissionLauncher.launch(required);
        } else {
            AppLogger.d(TAG, "Health Connect not available, skipping");
        }
        ensureBluetoothEnabled();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_BLE_LOCATION_PERMISSIONS) {
            boolean granted = true;
            for (int res : grantResults) {
                if (res != PackageManager.PERMISSION_GRANTED) {
                    granted = false;
                    break;
                }
            }
            AppLogger.d(TAG, "BLE/Location permissions result: allGranted=" + granted);
            if (granted) {
                checkHealthConnectAndProceed();
            } else {
                Toast.makeText(this, "Bluetooth and Location permissions are required.", Toast.LENGTH_LONG).show();
                startBtn.setEnabled(false);
            }
        }
    }

    private boolean hasBlePermissions() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
                && ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean hasLocationPermission() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private void ensureBluetoothEnabled() {
        AppLogger.d(TAG, "Checking Bluetooth state...");
        BluetoothManager btManager = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter adapter = btManager.getAdapter();
        if (adapter == null) {
            AppLogger.e(TAG, "Bluetooth not supported");
            Toast.makeText(this, "Bluetooth not supported on this device", Toast.LENGTH_LONG).show();
            return;
        }
        if (!adapter.isEnabled()) {
            AppLogger.d(TAG, "Bluetooth disabled, requesting enable");
            Intent enableBtIntent = new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE);
            startActivityForResult(enableBtIntent, REQUEST_ENABLE_BT);
        } else {
            AppLogger.d(TAG, "Bluetooth already enabled");
            bindToService();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_ENABLE_BT) {
            if (resultCode == RESULT_OK) {
                AppLogger.d(TAG, "User enabled Bluetooth");
                bindToService();
            } else {
                AppLogger.w(TAG, "User declined to enable Bluetooth");
                Toast.makeText(this, "Bluetooth is required to record heart rate", Toast.LENGTH_LONG).show();
            }
        }
    }

    private void bindToService() {
        AppLogger.d(TAG, "Binding to service...");
        Intent intent = new Intent(this, RecordingService.class);
        bindService(intent, connection, Context.BIND_AUTO_CREATE);
    }

    // ==================== GPS preview updates (before recording starts) ====================
    private void startGpsPreviewUpdates() {
        stopGpsPreviewUpdates();
        gpsPreviewRunnable = new Runnable() {
            @Override
            public void run() {
                if (isServiceBound && !isRecording) {
                    speedText.setText(String.format("%.1f km/h", recordingService.getCurrentSpeedKmh()));
                    distanceText.setText(String.format("%.2f km", recordingService.getTotalDistanceKm()));
                    altitudeText.setText(String.format("%.0f m", recordingService.getCurrentAltitude()));
                    gpsStatusText.setText(recordingService.getGpsStatus());
                    elapsedText.setText("00:00:00");
                }
                uiHandler.postDelayed(this, 1000);
            }
        };
        uiHandler.post(gpsPreviewRunnable);
    }

    private void stopGpsPreviewUpdates() {
        if (gpsPreviewRunnable != null) {
            uiHandler.removeCallbacks(gpsPreviewRunnable);
            gpsPreviewRunnable = null;
        }
    }

    // ==================== Reconnect to running service ====================
    private void onRecordingServiceAlreadyRunning() {
        stopGpsPreviewUpdates();
        List<android.util.Pair<String, String>> devices = recordingService.getSelectedDevices();
        selectedAddresses.clear();
        for (android.util.Pair<String, String> device : devices) {
            String name = device.first;
            String addr = device.second;
            discoveredNames.put(addr, name);
            discoveredAddresses.put(name, addr);
            selectedAddresses.add(addr);
        }
        refreshDeviceViewsAndConnections();
        updateSelectButtonText();

        isRecording = true;
        isPaused = recordingService.isPaused();
        startBtn.setEnabled(false);
        pauseResumeBtn.setEnabled(true);
        pauseResumeBtn.setText(isPaused ? "Resume" : "Pause");
        stopBtn.setEnabled(true);
        btnSelectDevices.setEnabled(false);

        uiUpdateRunnable = new Runnable() {
            @Override
            public void run() {
                if (isServiceBound && isRecording) {
                    Map<String, Integer> hrs = recordingService.getLiveHeartRates();
                    for (Map.Entry<String, Integer> entry : hrs.entrySet()) {
                        String deviceName = entry.getKey();
                        for (String addr : selectedAddresses) {
                            if (deviceName.equals(discoveredNames.get(addr))) {
                                TextView hrTextView = hrTextViews.get(addr);
                                if (hrTextView != null) {
                                    hrTextView.setText(entry.getValue() + " bpm");
                                }
                                break;
                            }
                        }
                    }
                    speedText.setText(String.format("%.1f km/h", recordingService.getCurrentSpeedKmh()));
                    distanceText.setText(String.format("%.2f km", recordingService.getTotalDistanceKm()));
                    elapsedText.setText(recordingService.getElapsedTimeFormatted());
                    altitudeText.setText(String.format("%.0f m", recordingService.getCurrentAltitude()));
                    gpsStatusText.setText(recordingService.getGpsStatus());
                }
                uiHandler.postDelayed(this, 1000);
            }
        };
        uiHandler.post(uiUpdateRunnable);
    }

    // ==================== Abandoned recording check ====================
    private void handlePostBind() {
        RecordingDatabaseHelper tempDb = new RecordingDatabaseHelper(this);
        if (tempDb.hasData()) {
            AppLogger.d(TAG, "Abandoned recording found");
            new AlertDialog.Builder(this)
                    .setTitle("Unfinished recording found")
                    .setMessage("A previous recording did not finish properly. Resume it?")
                    .setPositiveButton("Resume", (d, w) -> {
                        tempDb.close();
                        bleManager.startDiscovery();
                    })
                    .setNegativeButton("Discard", (d, w) -> {
                        tempDb.clear();
                        tempDb.close();
                        bleManager.startDiscovery();
                    })
                    .show();
        } else {
            tempDb.close();
            bleManager.startDiscovery();
        }
    }

    // ==================== Device selection dialog ====================
    private void showDeviceSelectionDialog() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Select Heart Rate Devices");

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);

        Map<String, CheckBox> checkBoxes = new HashMap<>();
        for (String address : discoveredNames.keySet()) {
            String name = discoveredNames.get(address);
            CheckBox cb = new CheckBox(this);
            cb.setText(name);
            cb.setChecked(selectedAddresses.contains(address));
            layout.addView(cb);
            checkBoxes.put(address, cb);
        }

        if (discoveredNames.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("No devices found. Ensure Bluetooth is on and your HR sensor is active.");
            layout.addView(empty);
        }

        builder.setView(layout);
        builder.setPositiveButton("Done", (dialog, which) -> {
            bleManager.stopDiscovery();
            selectedAddresses.clear();
            for (Map.Entry<String, CheckBox> entry : checkBoxes.entrySet()) {
                if (entry.getValue().isChecked()) {
                    selectedAddresses.add(entry.getKey());
                }
            }
            refreshDeviceViewsAndConnections();
            updateSelectButtonText();
        });
        builder.setNegativeButton("Cancel", (dialog, which) -> bleManager.stopDiscovery());
        builder.show();
    }

    private void refreshDeviceViewsAndConnections() {
        selectedDevicesContainer.removeAllViews();
        deviceViews.clear();
        hrTextViews.clear();

        TypedArray ta = obtainStyledAttributes(new int[]{
                android.R.attr.textColorPrimary,
                android.R.attr.textColorSecondary
        });
        int primaryTextColor = ta.getColor(0, ContextCompat.getColor(this, R.color.text_primary));
        int secondaryTextColor = ta.getColor(1, ContextCompat.getColor(this, R.color.text_secondary));
        ta.recycle();

        for (String addr : discoveredNames.keySet()) {
            if (!selectedAddresses.contains(addr)) {
                bleManager.disconnectDevice(addr);
            }
        }

        for (String address : selectedAddresses) {
            String name = discoveredNames.get(address);
            if (!mServiceAlreadyRunning) {
                bleManager.connectToDevice(name, address);
            }

            LinearLayout deviceLayout = new LinearLayout(this);
            deviceLayout.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            deviceLayout.setLayoutParams(params);
            deviceLayout.setPadding(16, 12, 16, 12);

            TextView nameView = new TextView(this);
            nameView.setText(name);
            nameView.setTextSize(14);
            nameView.setTextColor(secondaryTextColor);
            deviceLayout.addView(nameView);

            TextView hrView = new TextView(this);
            hrView.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));
            hrView.setText("-- bpm");
            hrView.setTextSize(72);
            hrView.setTextColor(primaryTextColor);
            hrView.setTypeface(hrView.getTypeface(), android.graphics.Typeface.BOLD);
            hrView.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
            deviceLayout.addView(hrView);

            selectedDevicesContainer.addView(deviceLayout);
            deviceViews.put(address, deviceLayout);
            hrTextViews.put(address, hrView);
        }

        AppLogger.d(TAG, "refreshDeviceViewsAndConnections: added " + selectedAddresses.size() + " device views");
        selectedDevicesContainer.requestLayout();
        selectedDevicesContainer.invalidate();
        if (selectedDevicesContainer.getParent() instanceof View) {
            ((View) selectedDevicesContainer.getParent()).requestLayout();
            ((View) selectedDevicesContainer.getParent()).invalidate();
        }
    }

    private void updateSelectButtonText() {
        int count = selectedAddresses.size();
        if (count == 0) {
            btnSelectDevices.setText("Select heart rate device(s)");
        } else {
            btnSelectDevices.setText(count + " device" + (count > 1 ? "s" : "") + " selected");
        }
    }

    // ==================== Sample interval dialog ====================
    private void showSampleIntervalDialog(SettingsManager sm) {
        final int[] options = {1, 2, 5, 10, 30, 60};
        String[] labels = new String[options.length];
        int current = sm.getRecordingSampleIntervalSeconds();
        int checkedIndex = 0;
        for (int i = 0; i < options.length; i++) {
            labels[i] = options[i] + " seconds";
            if (options[i] == current) checkedIndex = i;
        }

        new AlertDialog.Builder(this)
                .setTitle("Recording interval")
                .setSingleChoiceItems(labels, checkedIndex, (dialog, which) -> {
                    int selected = options[which];
                    sm.setRecordingSampleIntervalSeconds(selected);
                    btnSampleInterval.setText("Every " + selected + "s");
                    dialog.dismiss();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    // ==================== GPS accuracy threshold dialog ====================
    private void showGpsAccuracyDialog() {
        SettingsManager sm = ((PaiesqueApplication) getApplication()).getDataManager().getSettingsManager();
        int current = sm.getRecordingGpsAccuracyThreshold();
        final int[] metersValues = {0, 5, 10, 20, 50, 100};
        String[] labels = new String[metersValues.length];
        int checkedIndex = 0;
        for (int i = 0; i < metersValues.length; i++) {
            if (metersValues[i] == 0) {
                labels[i] = "No limit";
            } else {
                labels[i] = metersValues[i] + " m";
            }
            if (metersValues[i] == current) checkedIndex = i;
        }

        new AlertDialog.Builder(this)
                .setTitle("Minimum GPS accuracy")
                .setSingleChoiceItems(labels, checkedIndex, (dialog, which) -> {
                    int selected = metersValues[which];
                    sm.setRecordingGpsAccuracyThreshold(selected);
                    dialog.dismiss();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    // ==================== Recording controls ====================
    private void onStartRecording() {
        AppLogger.d(TAG, "Start recording requested  bound=" + isServiceBound);
        if (!isServiceBound) {
            Toast.makeText(this, "Service not ready", Toast.LENGTH_SHORT).show();
            return;
        }
        if (RecordingService.isRunning()) return;

        if (selectedAddresses.isEmpty()) {
            Toast.makeText(this, "Select at least one device", Toast.LENGTH_SHORT).show();
            return;
        }

        stopGpsPreviewUpdates();

        bleManager.stopDiscovery();

        List<android.util.Pair<String, String>> selected = new ArrayList<>();
        for (String addr : selectedAddresses) {
            String name = discoveredNames.get(addr);
            selected.add(new android.util.Pair<>(name, addr));
        }
        recordingService.setSelectedDevices(selected);
        startService(new Intent(RecordingService.ACTION_START, null, this, RecordingService.class));

        isRecording = true;
        isPaused = false;
        startBtn.setEnabled(false);
        pauseResumeBtn.setEnabled(true);
        pauseResumeBtn.setText("Pause");
        stopBtn.setEnabled(true);
        btnSelectDevices.setEnabled(false);

        uiUpdateRunnable = new Runnable() {
            @Override
            public void run() {
                if (isServiceBound && isRecording) {
                    Map<String, Integer> hrs = recordingService.getLiveHeartRates();
                    for (Map.Entry<String, Integer> entry : hrs.entrySet()) {
                        String deviceName = entry.getKey();
                        for (String addr : selectedAddresses) {
                            if (deviceName.equals(discoveredNames.get(addr))) {
                                TextView hrTextView = hrTextViews.get(addr);
                                if (hrTextView != null) {
                                    hrTextView.setText(entry.getValue() + " bpm");
                                }
                                break;
                            }
                        }
                    }
                    speedText.setText(String.format("%.1f km/h", recordingService.getCurrentSpeedKmh()));
                    distanceText.setText(String.format("%.2f km", recordingService.getTotalDistanceKm()));
                    elapsedText.setText(recordingService.getElapsedTimeFormatted());
                    altitudeText.setText(String.format("%.0f m", recordingService.getCurrentAltitude()));
                    gpsStatusText.setText(recordingService.getGpsStatus());
                }
                uiHandler.postDelayed(this, 1000);
            }
        };
        uiHandler.post(uiUpdateRunnable);
    }

    private void onPauseResume() {
        if (!isServiceBound) return;
        if (isPaused) {
            AppLogger.d(TAG, "Resume recording");
            startService(new Intent(RecordingService.ACTION_RESUME, null, this, RecordingService.class));
            pauseResumeBtn.setText("Pause");
        } else {
            AppLogger.d(TAG, "Pause recording");
            startService(new Intent(RecordingService.ACTION_PAUSE, null, this, RecordingService.class));
            pauseResumeBtn.setText("Resume");
        }
        isPaused = !isPaused;
    }

    private void onStopRecording() {
        AppLogger.d(TAG, "Stop recording");
        if (isServiceBound) {
            startService(new Intent(RecordingService.ACTION_STOP, null, this, RecordingService.class));
            unbindService(connection);
            isServiceBound = false;
        }
        for (String addr : selectedAddresses) {
            bleManager.disconnectDevice(addr);
        }
        uiHandler.removeCallbacks(uiUpdateRunnable);
        stopGpsPreviewUpdates();
        finish();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        AppLogger.d(TAG, "onDestroy");
        if (isServiceBound) {
            if (!RecordingService.isRunning()) {
                recordingService.stopGpsPreview();
            }
            unbindService(connection);
            isServiceBound = false;
        }
        bleManager.shutdown();
        uiHandler.removeCallbacks(uiUpdateRunnable);
        stopGpsPreviewUpdates();
    }
}