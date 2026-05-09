package org.ojrandom.paiesque.recording;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.TypedArray;
import android.graphics.Color;
import android.location.Location;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.TypedValue;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.google.android.material.button.MaterialButton;

import org.ojrandom.paiesque.PaiesqueApplication;
import org.ojrandom.paiesque.R;
import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.data.healthconnect.HealthConnectHelper;
import org.ojrandom.paiesque.data.healthconnect.HealthConnectPermissionHelper;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.managers.SettingsManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class RecordingActivity extends AppCompatActivity implements BleHeartRateManager.BondStateListener {

    private static final String TAG = "RecordingActivity";
    private static final int REQ_BLE_LOCATION_PERMISSIONS = 100;
    private static final int REQUEST_ENABLE_BT = 101;

    private MaterialButton startPauseResumeBtn;
    private Button discardBtn;
    private Button stopBtn;
    private Button btnSelectDevices;
    private Button btnSampleInterval;

    private LinearLayout selectedDevicesContainer;
    private TextView speedText, distanceText, elapsedText, altitudeText, gpsStatusText;

    private BleHeartRateManager bleManager;
    private RecordingService recordingService;
    private boolean isServiceBound = false;
    private boolean isRecording = false;
    private boolean isPaused = false;
    private boolean mServiceAlreadyRunning = false;

    private HealthConnectPermissionHelper permissionHelper;
    private ActivityResultLauncher<Set<String>> healthConnectPermissionLauncher;
    private SettingsManager settingsManager;

    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private Runnable uiUpdateRunnable;
    private Runnable gpsPreviewRunnable;

    private BleHeartRateManager.HeartRateListener activityHrListener;

    private final Map<String, String> discoveredNames = new HashMap<>();
    private final Set<String> selectedAddresses = new HashSet<>();
    private final Map<String, View> deviceViews = new HashMap<>();
    private final Map<String, TextView> hrTextViews = new HashMap<>();
    private final Map<String, TextView> batteryViews = new HashMap<>();
    private final Map<String, TextView> hrvViews = new HashMap<>();
    private final Map<String, TextView> bondStateViews = new HashMap<>();

    private final ServiceConnection connection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder serviceBinder) {
            RecordingService.LocalBinder binder = (RecordingService.LocalBinder) serviceBinder;
            recordingService = binder.getService();
            isServiceBound = true;
            AppLogger.d(TAG, "Service bound");

            // Register for bond state changes so we can update the UI icons
            bleManager.setBondStateListener(RecordingActivity.this);

            if (RecordingService.isRunning()) {
                mServiceAlreadyRunning = true;
                onRecordingServiceAlreadyRunning();
            } else {
                mServiceAlreadyRunning = false;
                recordingService.startGpsPreview();
                startGpsPreviewUpdates();

                Set<String> saved = settingsManager.getLastSelectedDeviceAddresses();
                selectedAddresses.clear();
                selectedAddresses.addAll(saved);

                Map<String, String> savedNames = settingsManager.getLastSelectedDeviceNames();
                for (String addr : selectedAddresses) {
                    String savedName = savedNames.get(addr);
                    if (savedName != null) discoveredNames.put(addr, savedName);
                }

                for (String addr : selectedAddresses) {
                    String mfr = settingsManager.getDeviceManufacturerForAddress(addr);
                    String model = settingsManager.getDeviceModelForAddress(addr);
                    if (mfr != null && model != null) {
                        String rich = model.toLowerCase().contains(mfr.toLowerCase()) ? model : mfr + " " + model;
                        discoveredNames.put(addr, rich);
                    }
                }

                handlePostBind();

                new Handler(Looper.getMainLooper()).postDelayed(() -> {
                    if (!isFinishing() && !isRecording) {
                        refreshDeviceViewsAndConnections();
                        updateSelectButtonText();
                    }
                }, 2500);

                new Handler(Looper.getMainLooper()).postDelayed(() -> {
                    if (!isFinishing() && !isRecording) {
                        refreshDeviceViewsAndConnections();
                        updateSelectButtonText();
                    }
                }, 10500);
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            isServiceBound = false;
            AppLogger.d(TAG, "Service unbound");
            bleManager.setBondStateListener(null);
        }
    };

    @Override
    public void finish() {
        AppLogger.d(TAG, "finish() called", new Exception("Dump stack"));
        super.finish();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AppLogger.d(TAG, "onCreate");
        setContentView(R.layout.activity_recording);

        startPauseResumeBtn = findViewById(R.id.btn_start_pause_resume);
        stopBtn            = findViewById(R.id.btn_stop);
        btnSelectDevices   = findViewById(R.id.btn_select_devices);
        btnSampleInterval  = findViewById(R.id.btn_sample_interval);

        selectedDevicesContainer = findViewById(R.id.selected_devices_container);
        speedText      = findViewById(R.id.speed);
        distanceText   = findViewById(R.id.distance);
        altitudeText   = findViewById(R.id.altitude);
        elapsedText    = findViewById(R.id.elapsed);
        gpsStatusText  = findViewById(R.id.gps_status);

        bleManager      = BleHeartRateManager.getInstance(this);
        permissionHelper = new HealthConnectPermissionHelper(this);
        settingsManager = ((PaiesqueApplication) getApplication()).getDataManager().getSettingsManager();

        // Long‑press for speed settings (no single‑tap action)
        speedText.setOnClickListener(null);
        speedText.setOnLongClickListener(v -> {
            showSpeedSettingsDialog();
            return true;
        });

        activityHrListener = (address, bpm) -> runOnUiThread(() -> {
            TextView hrTextView = hrTextViews.get(address);
            if (hrTextView != null) {
                hrTextView.setText(bpm + " bpm");
                hrTextView.setTextColor(getZoneColorForHR(bpm));
            }
            updateZoneBarForAddress(address, bpm);
        });
        bleManager.setHeartRateListener(activityHrListener);

        bleManager.setDeviceDiscoveryListener((name, address) -> {
            discoveredNames.put(address, name);
        });

        bleManager.setBatteryListener((address, level) -> runOnUiThread(() -> {
            TextView batteryView = batteryViews.get(address);
            if (batteryView != null) {
                updateBatteryView(batteryView, level);
            }
        }));

        bleManager.setHeartRateVariabilityListener((address, rmssd) -> runOnUiThread(() -> {
            TextView hrvView = hrvViews.get(address);
            if (hrvView != null) {
                updateHrvView(hrvView, rmssd);
            }
        }));

        bleManager.setDeviceInfoListener(address -> runOnUiThread(() -> {
            String mfr = bleManager.getDeviceManufacturer(address);
            String deviceName = bleManager.getDeviceName(address);
            if (mfr != null && deviceName != null) {
                String model = deviceName;
                if (model.toLowerCase().startsWith(mfr.toLowerCase())) {
                    model = model.substring(mfr.length()).trim();
                    if (model.isEmpty()) model = deviceName;
                }
                String displayName = mfr + " " + model;
                // Update the UI
                View deviceView = deviceViews.get(address);
                if (deviceView instanceof LinearLayout) {
                    View topRow = ((LinearLayout) deviceView).getChildAt(0);
                    if (topRow instanceof LinearLayout) {
                        View nameView = ((LinearLayout) topRow).getChildAt(0);
                        if (nameView instanceof TextView) {
                            ((TextView) nameView).setText(displayName);
                        }
                    }
                }
                // Persist both for future use
                discoveredNames.put(address, displayName);
                settingsManager.setLastSelectedDeviceNames(Collections.singletonMap(address, displayName));
                settingsManager.putDeviceInfo(address, mfr, model);
                settingsManager.putDeviceDisplayName(address, displayName);   // NEW
            }
        }));

        btnSelectDevices.setOnClickListener(v -> showDeviceSelectionDialog());
        btnSampleInterval.setOnClickListener(v -> showSampleIntervalDialog(settingsManager));

        // Long‑press for accuracy settings (no single‑tap action)
        gpsStatusText.setOnClickListener(null);
        gpsStatusText.setOnLongClickListener(v -> {
            showGpsAccuracyDialog();
            return true;
        });

        startPauseResumeBtn.setOnClickListener(v -> onStartPauseResume());

        stopBtn.setEnabled(false);
        stopBtn.setOnClickListener(v -> {
            new AlertDialog.Builder(this)
                    .setTitle("Save recording?")
                    .setPositiveButton("Save", (d, w) -> onStopRecording())
                    .setNegativeButton("Cancel", null)
                    .show();
        });

        stopBtn.setOnLongClickListener(v -> {
            startService(new Intent(RecordingService.ACTION_DISCARD, null, this, RecordingService.class));
            resetToPreRecordingState();
            bleManager.setHeartRateListener(activityHrListener);
            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                if (!isFinishing()) {
                    refreshDeviceViewsAndConnections();
                }
            }, 1500);
            return true;
        });

        int curInterval = settingsManager.getRecordingSampleIntervalSeconds();
        btnSampleInterval.setText("Every " + curInterval + "s");

        healthConnectPermissionLauncher = HealthConnectHelper.createPermissionLauncher(this, granted -> {
            Set<String> readPerms = permissionHelper.getRequiredReadPermissions();
            Set<String> writePerms = HealthConnectHelper.getRequiredWritePermissions();
            boolean allGranted = granted.containsAll(readPerms) && granted.containsAll(writePerms);
            AppLogger.d(TAG, "Health Connect permissions result: allGranted=" + allGranted);
            if (!allGranted) {
                Toast.makeText(this, "Health Connect permissions not fully granted – recording will not save to Health Connect.", Toast.LENGTH_LONG).show();
            }
        });

        checkPermissionsAndResume();
    }

    private void checkPermissionsAndResume() {
        AppLogger.d(TAG, "Checking permissions...");
        if (!hasBlePermissions() || !hasLocationPermission()) {
            ActivityCompat.requestPermissions(this,
                    new String[]{
                            Manifest.permission.BLUETOOTH_SCAN,
                            Manifest.permission.BLUETOOTH_CONNECT,
                            Manifest.permission.ACCESS_FINE_LOCATION
                    },
                    REQ_BLE_LOCATION_PERMISSIONS);
            // Scanning will start automatically in onResume after permissions are granted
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
            if (granted) {
                checkHealthConnectAndProceed();
            } else {
                Toast.makeText(this, "Bluetooth and Location permissions are required.", Toast.LENGTH_LONG).show();
                startPauseResumeBtn.setEnabled(false);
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
        BluetoothManager btManager = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter adapter = btManager.getAdapter();
        if (adapter == null) {
            Toast.makeText(this, "Bluetooth not supported", Toast.LENGTH_LONG).show();
            return;
        }
        if (!adapter.isEnabled()) {
            startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), REQUEST_ENABLE_BT);
        } else {
            bindToService();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_ENABLE_BT && resultCode == RESULT_OK) {
            bindToService();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (!isRecording && bleManager != null && !RecordingService.isRunning()) {
            bleManager.stopDiscovery();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Only start BLE scan if we have the required runtime permission
        if (!isRecording && bleManager != null && !RecordingService.isRunning()
                && selectedAddresses.isEmpty()
                && hasBlePermissions()) {
            try {
                bleManager.startDiscovery();
            } catch (SecurityException e) {
                AppLogger.w(TAG, "Cannot start BLE discovery: " + e.getMessage());
            }
        }
    }

    private void bindToService() {
        Intent intent = new Intent(this, RecordingService.class);
        bindService(intent, connection, Context.BIND_AUTO_CREATE);
    }

    private void startGpsPreviewUpdates() {
        stopGpsPreviewUpdates();
        gpsPreviewRunnable = new Runnable() {
            @Override
            public void run() {
                if (isServiceBound && !isRecording) {
                    if (recordingService.isGpsStale()) {
                        speedText.setText("---");
                        distanceText.setText("---");
                        altitudeText.setText("---");
                        gpsStatusText.setText("Searching...");
                    } else {
                        Location loc = recordingService.getLastGpsLocation();
                        if (loc == null) {
                            speedText.setText("---");
                            distanceText.setText("---");
                            altitudeText.setText("---");
                            gpsStatusText.setText("Searching...");
                        } else {
                            int threshold = settingsManager.getRecordingGpsAccuracyThreshold();
                            if (threshold > 0 && loc.getAccuracy() > threshold) {
                                speedText.setText("---");
                                distanceText.setText("---");
                                altitudeText.setText("---");
                                gpsStatusText.setText("🚫 Weak signal (±" + Math.round(loc.getAccuracy()) + "m) · ignoring");
                            } else {
                                float currentSpeed = recordingService.getCurrentSpeedKmh();
                                if (currentSpeed < 1.0f) {
                                    speedText.setText("0.0 km/h");
                                } else {
                                    speedText.setText(String.format("%.1f km/h", currentSpeed));
                                }
                                distanceText.setText("0.00 km");
                                altitudeText.setText(String.format("%.0f m", loc.getAltitude()));
                                gpsStatusText.setText(recordingService.getGpsStatus());
                            }
                        }
                    }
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

    private void onRecordingServiceAlreadyRunning() {
        stopGpsPreviewUpdates();

        List<android.util.Pair<String, String>> devices = recordingService.getSelectedDevices();
        selectedAddresses.clear();
        for (android.util.Pair<String, String> d : devices) {
            discoveredNames.put(d.second, d.first);
            selectedAddresses.add(d.second);
        }
        refreshDeviceViewsAndConnections();
        updateSelectButtonText();

        isRecording = true;
        isPaused = recordingService.isPaused();
        startPauseResumeBtn.setText(isPaused ? "Resume" : "Pause");
        stopBtn.setEnabled(true);
        btnSelectDevices.setEnabled(false);

        uiUpdateRunnable = new Runnable() {
            @Override
            public void run() {
                if (isServiceBound && isRecording) {
                    Map<String, Integer> hrs = bleManager.getLatestHeartRates();
                    for (Map.Entry<String, Integer> e : hrs.entrySet()) {
                        for (String addr : selectedAddresses) {
                            if (e.getKey().equals(bleManager.getDeviceName(addr))) {
                                TextView tv = hrTextViews.get(addr);
                                if (tv != null) {
                                    int hr = e.getValue();
                                    tv.setText(hr + " bpm");
                                    tv.setTextColor(getZoneColorForHR(hr));
                                }
                                updateZoneBarForAddress(addr, e.getValue());
                                break;
                            }
                        }
                    }

                    // --- Stale GPS (no fix for 15 s) ---
                    if (recordingService.isGpsStale()) {
                        speedText.setText("---");
                        // Keep the last known distance – it won't change while signal is weak
                        distanceText.setText(String.format("%.2f km", recordingService.getTotalDistanceKm()));
                        altitudeText.setText("---");
                        gpsStatusText.setText("Searching...");
                        TypedValue defColor = new TypedValue();
                        getTheme().resolveAttribute(com.google.android.material.R.attr.colorOnSurfaceVariant, defColor, true);
                        gpsStatusText.setTextColor(defColor.data);
                    } else {
                        boolean ignoring = recordingService.isIgnoringPoorAccuracy();
                        if (ignoring) {
                            speedText.setText("---");
                            distanceText.setText(String.format("%.2f km", recordingService.getTotalDistanceKm()));
                            altitudeText.setText("---");
                            float acc = recordingService.getLastGpsAccuracy();
                            gpsStatusText.setText("🚫 Weak signal (±" + Math.round(acc) + "m) · ignoring");
                            TypedValue tv = new TypedValue();
                            getTheme().resolveAttribute(com.google.android.material.R.attr.colorError, tv, true);
                            gpsStatusText.setTextColor(tv.data);
                        } else {
                            float currentSpeed = recordingService.getCurrentSpeedKmh();
                            if (currentSpeed < 1.0f) {
                                speedText.setText("0.0 km/h");
                            } else {
                                speedText.setText(String.format("%.1f km/h", currentSpeed));
                            }
                            distanceText.setText(String.format("%.2f km", recordingService.getTotalDistanceKm()));
                            altitudeText.setText(String.format("%.0f m", recordingService.getCurrentAltitude()));
                            gpsStatusText.setText(recordingService.getGpsStatus());
                            TypedValue defColor = new TypedValue();
                            getTheme().resolveAttribute(com.google.android.material.R.attr.colorOnSurfaceVariant, defColor, true);
                            gpsStatusText.setTextColor(defColor.data);
                        }
                    }
                    elapsedText.setText(recordingService.getElapsedTimeFormatted());
                }
                uiHandler.postDelayed(this, 1000);
            }
        };
        uiHandler.post(uiUpdateRunnable);
    }

    private float getCurrentTrimpThreshold() {
        int activeMethod = settingsManager.getTrimpMethod();
        return settingsManager.getTrimpThresholdBpm(activeMethod);
    }

    private void handlePostBind() {
        RecordingDatabaseHelper tempDb = new RecordingDatabaseHelper(this);
        if (tempDb.hasData()) {
            new AlertDialog.Builder(this)
                    .setTitle("Unfinished recording found")
                    .setMessage("A previous recording did not finish properly.")
                    .setPositiveButton("Keep Data", (d, w) -> {
                        tempDb.close();
                        Toast.makeText(RecordingActivity.this,
                                "Data kept. Devices reconnecting – press Start when ready.",
                                Toast.LENGTH_LONG).show();
                    })
                    .setNeutralButton("Save", (d, w) -> {
                        tempDb.close();
                        saveUnfinishedRecording();
                    })
                    .setNegativeButton("Discard", (d, w) -> {
                        tempDb.clear();
                        tempDb.close();
                        if (hasBlePermissions()) {
                            try {
                                bleManager.startDiscovery();
                            } catch (SecurityException e) {
                                AppLogger.w(TAG, "Cannot start BLE discovery: " + e.getMessage());
                            }
                        }
                    })
                    .show();
        } else {
            tempDb.close();
            if (hasBlePermissions()) {
                try {
                    bleManager.startDiscovery();
                } catch (SecurityException e) {
                    AppLogger.w(TAG, "Cannot start BLE discovery: " + e.getMessage());
                }
            }
        }
    }

    private void saveUnfinishedRecording() {
        Toast.makeText(this, "Saving recording...", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            RecordingDatabaseHelper tempDb = new RecordingDatabaseHelper(this);
            RecordingDataExporter exporter = new RecordingDataExporter();
            exporter.exportToMediaStore(tempDb, this);
            tempDb.clear();
            tempDb.close();
            runOnUiThread(() -> {
                Toast.makeText(RecordingActivity.this, "Recording saved", Toast.LENGTH_SHORT).show();
                resetToPreRecordingState();
            });
        }).start();
    }

    private void showDeviceSelectionDialog() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        Map<String, CheckBox> checkBoxes = new HashMap<>();

        for (String address : discoveredNames.keySet()) {
            CheckBox cb = new CheckBox(this);
            String name = discoveredNames.get(address);
            String label = name + " (" + address.substring(address.length() - 5) + ")";
            cb.setText(label);
            cb.setChecked(selectedAddresses.contains(address));
            layout.addView(cb);
            checkBoxes.put(address, cb);
        }

        if (discoveredNames.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("No devices found. Ensure Bluetooth is on and your HR sensor is active.");
            layout.addView(empty);
        }

        new AlertDialog.Builder(this)
                .setTitle("Select Heart Rate Devices")
                .setView(layout)
                .setPositiveButton("Done", (dialog, which) -> {
                    selectedAddresses.clear();
                    Map<String, String> nameMap = new HashMap<>();
                    for (Map.Entry<String, CheckBox> e : checkBoxes.entrySet()) {
                        if (e.getValue().isChecked()) {
                            String addr = e.getKey();
                            selectedAddresses.add(addr);
                            String name = discoveredNames.get(addr);
                            if (name != null) nameMap.put(addr, name);
                        }
                    }
                    settingsManager.setLastSelectedDeviceAddresses(new HashSet<>(selectedAddresses));
                    settingsManager.setLastSelectedDeviceNames(nameMap);
                    refreshDeviceViewsAndConnections();
                    updateSelectButtonText();
                })
                .setNegativeButton("Cancel", (dialog, which) -> {})
                .show();
    }

    private void refreshDeviceViewsAndConnections() {
        selectedDevicesContainer.removeAllViews();
        deviceViews.clear();
        hrTextViews.clear();
        batteryViews.clear();
        hrvViews.clear();
        bondStateViews.clear();

        int primaryColor, secondaryColor;
        TypedArray ta = obtainStyledAttributes(new int[]{
                android.R.attr.textColorPrimary,
                android.R.attr.textColorSecondary
        });
        primaryColor = ta.getColor(0, 0xFFFFFFFF);
        secondaryColor = ta.getColor(1, 0xFFCCCCCC);
        ta.recycle();

        for (String addr : discoveredNames.keySet()) {
            if (!selectedAddresses.contains(addr)) {
                bleManager.disconnectDevice(addr);
            }
        }

        for (String address : selectedAddresses) {
            String name = buildDeviceDisplayName(address);
            if (name == null) continue;

            if (!mServiceAlreadyRunning) {
                bleManager.connectToDevice(name, address);
            }

            LinearLayout devLayout = new LinearLayout(this);
            devLayout.setOrientation(LinearLayout.VERTICAL);
            devLayout.setPadding(16, 12, 16, 12);

            LinearLayout topRow = new LinearLayout(this);
            topRow.setOrientation(LinearLayout.HORIZONTAL);

            TextView nameView = new TextView(this);
            nameView.setText(name);
            nameView.setTextSize(14);
            nameView.setTextColor(secondaryColor);
            topRow.addView(nameView);

            // Bond icon: only show if the device is currently connected AND bonded
            TextView bondView = new TextView(this);
            bondView.setTextSize(14);
            bondView.setPadding(8, 0, 0, 0);
            int bondState = bleManager.getBondState(address);
            if (bleManager.isConnected(address) && bondState == BluetoothDevice.BOND_BONDED) {
                bondView.setText("🔐");
            } else {
                bondView.setText("");
            }
            bondStateViews.put(address, bondView);
            topRow.addView(bondView);

            TextView batteryLabel = new TextView(this);
            batteryLabel.setTextSize(14);
            int battery = bleManager.getDeviceBatteryLevel(address);
            updateBatteryView(batteryLabel, battery);
            topRow.addView(batteryLabel);

            TextView hrvLabel = new TextView(this);
            hrvLabel.setTextSize(14);
            double rmssd = bleManager.getLatestRmssd(address);
            updateHrvView(hrvLabel, rmssd);
            hrvLabel.setTextColor(secondaryColor);
            topRow.addView(hrvLabel);

            devLayout.addView(topRow);

            // ... rest of the method (HR text, zone bar) remains exactly the same ...
            TextView hrView = new TextView(this);
            hrView.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));
            hrView.setText("-- bpm");
            hrView.setTextSize(72);
            hrView.setTextColor(primaryColor);
            hrView.setTypeface(hrView.getTypeface(), android.graphics.Typeface.BOLD);
            hrView.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
            devLayout.addView(hrView);

            ZoneIndicatorView zoneBar = new ZoneIndicatorView(this);
            LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            barParams.topMargin = dpToPx(this, 8);
            zoneBar.setLayoutParams(barParams);
            zoneBar.setTag(address);
            devLayout.addView(zoneBar);

            selectedDevicesContainer.addView(devLayout);
            deviceViews.put(address, devLayout);
            hrTextViews.put(address, hrView);
            batteryViews.put(address, batteryLabel);
            hrvViews.put(address, hrvLabel);
        }

        selectedDevicesContainer.requestLayout();
        if (selectedDevicesContainer.getParent() instanceof View) {
            ((View) selectedDevicesContainer.getParent()).requestLayout();
        }
    }

    @Nullable
    private String getManufacturer(String address) {
        String mfr = settingsManager.getDeviceManufacturerForAddress(address);
        if (mfr != null) return mfr;
        return bleManager.getDeviceManufacturer(address);
    }

    private String buildDeviceDisplayName(String address) {
        // 1. Use the persisted display name if available (fast, never "Unknown")
        String saved = settingsManager.getDeviceDisplayName(address);
        if (saved != null && !saved.isEmpty()) {
            return saved;
        }

        // 2. Try to build from known manufacturer + model
        String mfr = getManufacturer(address);
        String rawName = bleManager.getDeviceName(address);

        if (mfr != null && rawName != null) {
            String model = rawName;
            if (model.toLowerCase().startsWith(mfr.toLowerCase())) {
                model = model.substring(mfr.length()).trim();
                if (model.isEmpty()) model = rawName;
            }
            String displayName = mfr + " " + model;

            // Persist this name immediately so we never lose it
            settingsManager.putDeviceDisplayName(address, displayName);
            return displayName;
        }

        // 3. Fallback: discovered name or raw name
        String discovered = discoveredNames.get(address);
        if (discovered != null) return discovered;

        return rawName != null ? rawName : "Unknown";
    }

    private void updateZoneBarForAddress(String address, int heartRate) {
        View devView = deviceViews.get(address);
        if (devView == null) return;
        ZoneIndicatorView bar = devView.findViewWithTag(address);
        if (bar == null) return;
        float threshold = getCurrentTrimpThreshold();
        float lt = (float) settingsManager.getHrLt();
        int hrMax = settingsManager.getManualHrmax();
        bar.setParams(threshold, lt, hrMax, heartRate);
    }

    private void updateSelectButtonText() {
        int count = selectedAddresses.size();
        btnSelectDevices.setText(count == 0 ? "Select heart rate device(s)" : count + " device" + (count > 1 ? "s" : "") + " selected");
    }

    private void onStartPauseResume() {
        if (!isRecording) onStartRecording();
        else if (isPaused) onResumeRecording();
        else onPauseRecording();
    }

    private void onStartRecording() {
        if (!isServiceBound || RecordingService.isRunning()) return;
        if (selectedAddresses.isEmpty()) {
            Toast.makeText(this, "Select at least one device", Toast.LENGTH_SHORT).show();
            return;
        }

        bleManager.stopDiscovery();

        List<android.util.Pair<String, String>> sel = new ArrayList<>();
        for (String addr : selectedAddresses) {
            // Always use buildDeviceDisplayName to get the full manufacturer+model name
            // even if the async device info listener hasn't completed yet.
            String name = buildDeviceDisplayName(addr);
            if (name != null) {
                sel.add(new android.util.Pair<>(name, addr));
            }
        }

        for (android.util.Pair<String, String> d : sel) {
            bleManager.connectToDevice(d.first, d.second);
        }

        recordingService.setSelectedDevices(sel);
        startService(new Intent(RecordingService.ACTION_START, null, this, RecordingService.class));

        isRecording = true;
        isPaused = false;
        applyButtonPauseStyle(false);
        stopBtn.setEnabled(true);
        btnSelectDevices.setEnabled(false);
        stopGpsPreviewUpdates();

        uiUpdateRunnable = new Runnable() {
            @Override
            public void run() {
                if (isServiceBound && isRecording) {
                    Map<String, Integer> hrs = bleManager.getLatestHeartRates();
                    for (Map.Entry<String, Integer> e : hrs.entrySet()) {
                        for (String addr : selectedAddresses) {
                            if (e.getKey().equals(bleManager.getDeviceName(addr))) {
                                TextView tv = hrTextViews.get(addr);
                                if (tv != null) {
                                    int hr = e.getValue();
                                    tv.setText(hr + " bpm");
                                    tv.setTextColor(getZoneColorForHR(hr));
                                }
                                updateZoneBarForAddress(addr, e.getValue());
                                break;
                            }
                        }
                    }

                    // --- Stale GPS (no fix for 15 s) ---
                    if (recordingService.isGpsStale()) {
                        speedText.setText("---");
                        // Keep the last known distance – it won't change while signal is weak
                        distanceText.setText(String.format("%.2f km", recordingService.getTotalDistanceKm()));
                        altitudeText.setText("---");
                        gpsStatusText.setText("Searching...");
                        TypedValue defColor = new TypedValue();
                        getTheme().resolveAttribute(com.google.android.material.R.attr.colorOnSurfaceVariant, defColor, true);
                        gpsStatusText.setTextColor(defColor.data);
                    } else {
                        boolean ignoring = recordingService.isIgnoringPoorAccuracy();
                        if (ignoring) {
                            speedText.setText("---");
                            distanceText.setText(String.format("%.2f km", recordingService.getTotalDistanceKm()));
                            altitudeText.setText("---");
                            float acc = recordingService.getLastGpsAccuracy();
                            gpsStatusText.setText("🚫 Weak signal (±" + Math.round(acc) + "m) · ignoring");
                            TypedValue tv = new TypedValue();
                            getTheme().resolveAttribute(com.google.android.material.R.attr.colorError, tv, true);
                            gpsStatusText.setTextColor(tv.data);
                        } else {
                            float currentSpeed = recordingService.getCurrentSpeedKmh();
                            if (currentSpeed < 1.0f) {
                                speedText.setText("0.0 km/h");
                            } else {
                                speedText.setText(String.format("%.1f km/h", currentSpeed));
                            }
                            distanceText.setText(String.format("%.2f km", recordingService.getTotalDistanceKm()));
                            altitudeText.setText(String.format("%.0f m", recordingService.getCurrentAltitude()));
                            gpsStatusText.setText(recordingService.getGpsStatus());
                            TypedValue defColor = new TypedValue();
                            getTheme().resolveAttribute(com.google.android.material.R.attr.colorOnSurfaceVariant, defColor, true);
                            gpsStatusText.setTextColor(defColor.data);
                        }
                    }
                    elapsedText.setText(recordingService.getElapsedTimeFormatted());
                }
                uiHandler.postDelayed(this, 1000);
            }
        };
        uiHandler.post(uiUpdateRunnable);
    }

    private int getZoneColorForHR(int heartRate) {
        if (heartRate <= 0) {
            // Default to primary text color when no HR
            TypedValue tv = new TypedValue();
            getTheme().resolveAttribute(android.R.attr.textColorPrimary, tv, true);
            return tv.data;
        }

        float threshold = getCurrentTrimpThreshold();
        float lt = (float) settingsManager.getHrLt();
        float lowBoundary = lt * 0.85f;
        float highBoundary = lt * 1.05f;

        if (heartRate < lowBoundary) {
            return ContextCompat.getColor(this, R.color.green);
        } else if (heartRate < highBoundary) {
            return ContextCompat.getColor(this, R.color.average_yellow);
        } else {
            return ContextCompat.getColor(this, R.color.high_red);
        }
    }

    private void onPauseRecording() {
        if (!isServiceBound) return;
        startService(new Intent(RecordingService.ACTION_PAUSE, null, this, RecordingService.class));
        isPaused = true;
        applyButtonPauseStyle(true);
    }

    private void onResumeRecording() {
        if (!isServiceBound) return;
        startService(new Intent(RecordingService.ACTION_RESUME, null, this, RecordingService.class));
        isPaused = false;
        applyButtonPauseStyle(false);
    }

    private void onDiscard() {
        if (isServiceBound && isRecording) {
            startService(new Intent(RecordingService.ACTION_DISCARD, null, this, RecordingService.class));
        }
        resetToPreRecordingState();
        bleManager.setHeartRateListener(activityHrListener);
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (!isFinishing()) {
                refreshDeviceViewsAndConnections();
            }
        }, 1500);
    }

    private void onStopRecording() {
        AppLogger.d(TAG, "Stop recording");
        if (isServiceBound) {
            startService(new Intent(RecordingService.ACTION_STOP, null, this, RecordingService.class));
        }
        uiHandler.removeCallbacks(uiUpdateRunnable);
        stopGpsPreviewUpdates();
        resetToPreRecordingState();
        bleManager.setHeartRateListener(activityHrListener);
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (!isFinishing()) {
                refreshDeviceViewsAndConnections();
            }
        }, 1500);
    }

    private void resetToPreRecordingState() {
        isRecording = false;
        isPaused = false;
        startPauseResumeBtn.setText("Start");
        startPauseResumeBtn.setIcon(null);
        startPauseResumeBtn.setBackgroundTintList(null);
        // Reset stroke width to default 1dp (in pixels)
        startPauseResumeBtn.setStrokeWidth((int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, 1, getResources().getDisplayMetrics()));
        startPauseResumeBtn.setStrokeColor(null);

        // Reset text color to default (colorPrimary, same as outlined style)
        TypedValue primaryValue = new TypedValue();
        getTheme().resolveAttribute(com.google.android.material.R.attr.colorPrimary, primaryValue, true);
        startPauseResumeBtn.setTextColor(primaryValue.data);

        stopBtn.setEnabled(false);
        btnSelectDevices.setEnabled(true);

        for (TextView tv : hrTextViews.values()) tv.setText("-- bpm");
        speedText.setText("0.0 km/h");
        distanceText.setText("0.00 km");
        altitudeText.setText("--- m");
        elapsedText.setText("00:00:00");
        gpsStatusText.setText("Searching...");

        if (recordingService != null) recordingService.startGpsPreview();
        startGpsPreviewUpdates();

        if (bleManager != null) {
            bleManager.startDiscovery();
        }
    }

    private void showSpeedSettingsDialog() {
        final float[] multValues = {0.5f, 1.0f, 2.0f, 0f};
        String[] multLabels = {"Smooth", "Balanced", "Instant", "Off"};
        String[] sourceLabels = {"Location‑based", "GPS chip"};

        float curMult = settingsManager.getRecordingSpeedSmoothingMultiplier();
        String curSource = settingsManager.getRecordingSpeedSource();

        int multChecked = 1;
        if (curMult <= 0.5f && curMult > 0) multChecked = 0;
        else if (curMult <= 1.0f && curMult > 0) multChecked = 1;
        else if (curMult > 1.0f) multChecked = 2;
        else multChecked = 3;

        int sourceChecked = AppConstants.Settings.SPEED_SOURCE_GPS_CHIP.equals(curSource) ? 1 : 0;

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(16, 16, 16, 16);

        TextView srcTitle = new TextView(this);
        srcTitle.setText("Speed Source");
        srcTitle.setTextSize(16);
        srcTitle.setPadding(0, 0, 0, 8);
        layout.addView(srcTitle);

        RadioGroup srcGroup = new RadioGroup(this);
        srcGroup.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < sourceLabels.length; i++) {
            RadioButton rb = new RadioButton(this);
            rb.setText(sourceLabels[i]);
            rb.setId(i);
            if (i == sourceChecked) rb.setChecked(true);
            srcGroup.addView(rb);
        }
        layout.addView(srcGroup);

        TextView smoothTitle = new TextView(this);
        smoothTitle.setText("Smoothing");
        smoothTitle.setTextSize(16);
        smoothTitle.setPadding(0, 16, 0, 8);
        layout.addView(smoothTitle);

        RadioGroup smoothGroup = new RadioGroup(this);
        smoothGroup.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < multLabels.length; i++) {
            RadioButton rb = new RadioButton(this);
            rb.setText(multLabels[i]);
            rb.setId(i);
            if (i == multChecked) rb.setChecked(true);
            smoothGroup.addView(rb);
        }
        layout.addView(smoothGroup);

        new AlertDialog.Builder(this)
                .setTitle("Speed Settings")
                .setView(layout)
                .setPositiveButton("OK", (d, w) -> {
                    int srcId = srcGroup.getCheckedRadioButtonId();
                    String newSource = (srcId == 1) ? AppConstants.Settings.SPEED_SOURCE_GPS_CHIP : AppConstants.Settings.SPEED_SOURCE_LOCATION;
                    settingsManager.setRecordingSpeedSource(newSource);

                    int multId = smoothGroup.getCheckedRadioButtonId();
                    float newMult = multValues[multId];
                    settingsManager.setRecordingSpeedSmoothingMultiplier(newMult);

                    if (recordingService != null) {
                        recordingService.setSpeedSmoothingMultiplier(newMult);
                        recordingService.setUseLocationBasedSpeed(AppConstants.Settings.SPEED_SOURCE_LOCATION.equals(newSource));
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void updateBatteryView(TextView tv, int level) {
        if (level < 0) {
            tv.setText("");
            return;
        }
        int color;
        if (level > 50) color = Color.parseColor("#4CAF50");
        else if (level > 20) color = Color.parseColor("#FFC107");
        else color = Color.parseColor("#F44336");
        tv.setText("  ● " + level + "%");
        tv.setTextColor(color);
    }

    private void updateHrvView(TextView tv, double rmssd) {
        if (rmssd < 0) {
            tv.setText("");
            return;
        }
        tv.setText("  HRV " + (int) rmssd + " ms");
        tv.setTextColor(Color.parseColor("#888888"));
    }

    private void showSampleIntervalDialog(SettingsManager sm) {
        final int[] opts = {1, 2, 5, 10, 30, 60};
        String[] labels = new String[opts.length];
        int cur = sm.getRecordingSampleIntervalSeconds();
        int checked = 0;
        for (int i = 0; i < opts.length; i++) {
            labels[i] = opts[i] + " seconds";
            if (opts[i] == cur) checked = i;
        }
        new AlertDialog.Builder(this)
                .setTitle("Recording interval")
                .setSingleChoiceItems(labels, checked, (d, w) -> {
                    sm.setRecordingSampleIntervalSeconds(opts[w]);
                    btnSampleInterval.setText("Every " + opts[w] + "s");
                    d.dismiss();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showGpsAccuracyDialog() {
        SettingsManager sm = ((PaiesqueApplication) getApplication()).getDataManager().getSettingsManager();
        int cur = sm.getRecordingGpsAccuracyThreshold();
        final int[] vals = {0, 5, 10, 20, 50, 100};
        String[] labels = new String[vals.length];
        int checked = 0;
        for (int i = 0; i < vals.length; i++) {
            labels[i] = vals[i] == 0 ? "No limit" : vals[i] + " m";
            if (vals[i] == cur) checked = i;
        }
        new AlertDialog.Builder(this)
                .setTitle("Minimum GPS accuracy")
                .setSingleChoiceItems(labels, checked, (d, w) -> {
                    sm.setRecordingGpsAccuracyThreshold(vals[w]);
                    if (recordingService != null) {
                        recordingService.setGpsAccuracyThreshold(vals[w]);
                    }
                    d.dismiss();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private static int dpToPx(Context context, int dp) {
        float density = context.getResources().getDisplayMetrics().density;
        return Math.round(dp * density);
    }

    private void updateBondStateView(TextView view, int bondState) {
        if (bondState == BluetoothDevice.BOND_BONDED) {
            view.setText("🔐");
            view.setVisibility(View.VISIBLE);
        } else if (bondState == BluetoothDevice.BOND_BONDING) {
            view.setText("⏳");
            view.setVisibility(View.VISIBLE);
        } else {
            view.setText("");
            view.setVisibility(View.GONE);
        }
    }

    /**
     * Applies the visual style for the Start/Pause/Resume button based on pause state.
     * <ul>
     *   <li><b>Not paused:</b> outlined (default theme attributes, pause icon)</li>
     *   <li><b>Paused:</b> filled with primary colour, play icon</li>
     * </ul>
     */
    private void applyButtonPauseStyle(boolean paused) {
        TypedValue primaryValue = new TypedValue();
        TypedValue onPrimaryValue = new TypedValue();
        TypedValue outlineValue = new TypedValue();
        getTheme().resolveAttribute(com.google.android.material.R.attr.colorPrimary, primaryValue, true);
        getTheme().resolveAttribute(com.google.android.material.R.attr.colorOnPrimary, onPrimaryValue, true);
        getTheme().resolveAttribute(com.google.android.material.R.attr.colorOutline, outlineValue, true);

        int primaryColor = primaryValue.data;
        int onPrimaryColor = onPrimaryValue.data;
        int outlineColor = outlineValue.data;

        if (paused) {
            startPauseResumeBtn.setText("Resume");
            startPauseResumeBtn.setIconResource(android.R.drawable.ic_media_play);
            startPauseResumeBtn.setBackgroundTintList(ColorStateList.valueOf(primaryColor));
            startPauseResumeBtn.setStrokeWidth(0);
            startPauseResumeBtn.setTextColor(onPrimaryColor);
        } else {
            startPauseResumeBtn.setText("Pause");
            startPauseResumeBtn.setIconResource(android.R.drawable.ic_media_pause);
            startPauseResumeBtn.setBackgroundTintList(null);
            startPauseResumeBtn.setStrokeWidth((int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 1, getResources().getDisplayMetrics()));
            startPauseResumeBtn.setStrokeColor(ColorStateList.valueOf(outlineColor));
            startPauseResumeBtn.setTextColor(primaryColor);
        }
    }

    @Override
    public void onBondStateChanged(String address, int bondState) {
        runOnUiThread(() -> {
            TextView view = bondStateViews.get(address);
            if (view != null) {
                updateBondStateView(view, bondState);
            }
        });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        AppLogger.d(TAG, "onDestroy");
        if (isServiceBound) {
            if (!RecordingService.isRunning()) recordingService.stopGpsPreview();
            unbindService(connection);
            isServiceBound = false;
        }
        uiHandler.removeCallbacks(uiUpdateRunnable);
        stopGpsPreviewUpdates();

        if (bleManager != null && !RecordingService.isRunning()) {
            bleManager.stopDiscovery();
        }
        if (bleManager != null && !RecordingService.isRunning()) {
            bleManager.disconnectAll();
        }
        if (recordingService != null && !RecordingService.isRunning()) {
            recordingService.stopGpsPreview();
        }
    }
}