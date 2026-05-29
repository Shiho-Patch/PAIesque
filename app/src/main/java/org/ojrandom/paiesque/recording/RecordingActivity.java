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
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.appcompat.widget.Toolbar;

import com.google.android.material.button.MaterialButton;

import org.ojrandom.paiesque.PaiesqueApplication;
import org.ojrandom.paiesque.R;
import org.ojrandom.paiesque.analysis.AnalysisActivity;
import org.ojrandom.paiesque.analysis.RecordSample;
import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.data.healthconnect.HealthConnectHelper;
import org.ojrandom.paiesque.data.healthconnect.HealthConnectPermissionHelper;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.managers.DataManager;
import org.ojrandom.paiesque.managers.SettingsManager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class RecordingActivity extends AppCompatActivity implements BleHeartRateManager.BondStateListener, RecordingService.RecordingListener {

    private static final String TAG = "RecordingActivity";
    private static final int REQ_BLE_LOCATION_PERMISSIONS = 100;
    private static final int REQUEST_ENABLE_BT = 101;

    private MaterialButton startPauseResumeBtn;
    private MaterialButton btnSave;
    private MaterialButton btnDiscard;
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

    private DeviceRegistry deviceRegistry;
    private final Map<UUID, PaiesqueDevice> selectedDevicesMap = new HashMap<>();
    private final Map<UUID, View> deviceViewsByUuid = new HashMap<>();
    private final Map<UUID, TextView> hrTextViewsByUuid = new HashMap<>();
    private final Map<UUID, TextView> batteryViewsByUuid = new HashMap<>();
    private final Map<UUID, TextView> hrvViewsByUuid = new HashMap<>();
    private final Map<UUID, TextView> bondStateViewsByUuid = new HashMap<>();

    private final Map<String, UUID> addressToUuid = new HashMap<>();

    private RecordSample lastSample;

    private AlertDialog currentDeviceDialog;

    private BarometerCalibrationHelper barometerHelper;   // only for calibration (offset)
    private android.location.LocationListener gpsLocationListener;
    private LinearLayout dialogLayout;
    private Map<UUID, CheckBox> dialogCheckBoxes = new HashMap<>();
    private Set<String> addedDeviceAddresses = new HashSet<>();

    private DeviceRegistry.DeviceRegistryListener registryListener;

    private final ServiceConnection connection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder serviceBinder) {
            RecordingService.LocalBinder binder = (RecordingService.LocalBinder) serviceBinder;
            recordingService = binder.getService();
            recordingService.addListener(RecordingActivity.this);
            isServiceBound = true;
            AppLogger.d(TAG, "Service bound");

            bleManager.setBondStateListener(RecordingActivity.this);

            if (RecordingService.isRunning()) {
                mServiceAlreadyRunning = true;
                onRecordingServiceAlreadyRunning();
            } else {
                mServiceAlreadyRunning = false;
                recordingService.startGpsPreview();
                startGpsPreviewUpdates();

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
    public void onSampleAdded(RecordSample sample) {
        runOnUiThread(() -> {
            speedText.setText(String.format("%.1f km/h", sample.speedKmh));
            distanceText.setText(String.format("%.2f km", sample.distanceKm));
            altitudeText.setText(String.format("%.0f m", sample.altitude));
            lastSample = sample;
        });
    }

    @Override
    public void onRecordingStateChanged(boolean isRecording, boolean isPaused) {
        // Not needed for UI updates – can be empty
    }

    @Override
    public void onConnectedDevicesChanged(List<PaiesqueDevice> devices) {
        // Not needed for UI updates – can be empty
    }

    @Override
    public void onHeartRateUpdate(String address, int heartRate) {
        // Already handled by the existing activityHrListener
    }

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

        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);

        startPauseResumeBtn = findViewById(R.id.btn_start_pause_resume);
        btnSave = findViewById(R.id.btn_save);
        btnDiscard = findViewById(R.id.btn_discard);
        btnSelectDevices = findViewById(R.id.btn_select_devices);
        btnSampleInterval = findViewById(R.id.btn_sample_interval);

        selectedDevicesContainer = findViewById(R.id.selected_devices_container);
        speedText      = findViewById(R.id.speed);
        distanceText   = findViewById(R.id.distance);
        altitudeText   = findViewById(R.id.altitude);
        elapsedText    = findViewById(R.id.elapsed);
        gpsStatusText  = findViewById(R.id.gps_status);

        bleManager      = BleHeartRateManager.getInstance(this);
        permissionHelper = new HealthConnectPermissionHelper(this);
        settingsManager = ((PaiesqueApplication) getApplication()).getDataManager().getSettingsManager();
        deviceRegistry = DeviceRegistry.getInstance(this);

        // Registry listener to refresh device selection dialog when a new device is persisted
        deviceRegistry.setListener(() -> {
            runOnUiThread(() -> {
                if (currentDeviceDialog != null && currentDeviceDialog.isShowing()) {
                    refreshDialogWithExistingDevices();
                }
            });
        });

        speedText.setOnLongClickListener(v -> {
            showSpeedSettingsDialog();
            return true;
        });

        btnDiscard.setOnLongClickListener(v -> {
            new AlertDialog.Builder(this)
                    .setTitle("Discard recording?")
                    .setMessage("All data from this recording will be lost.")
                    .setPositiveButton("Discard", (d, w) -> onDiscardRecording())
                    .setNegativeButton("Keep", null)
                    .show();
            return true;
        });

        startPauseResumeBtn.setOnClickListener(v -> onStartPauseResume());

        btnSave.setOnClickListener(v -> {
            new AlertDialog.Builder(this)
                    .setTitle("Save recording?")
                    .setMessage("Save the recorded session to the database?")
                    .setPositiveButton("Save", (d, w) -> onSaveRecording())
                    .setNegativeButton("Cancel", null)
                    .show();
        });

        activityHrListener = (address, bpm) -> runOnUiThread(() -> {
            UUID uuid = addressToUuid.get(address);
            if (uuid == null) return;
            TextView hrTextView = hrTextViewsByUuid.get(uuid);
            if (hrTextView != null) {
                hrTextView.setText(bpm + " bpm");
                hrTextView.setTextColor(getZoneColorForHR(bpm));
            }
            updateZoneBarForAddress(address, bpm);

            if (recordingService != null && recordingService.isRecording()) {
                PaiesqueDevice device = deviceRegistry.getDeviceByUuid(uuid);
                if (device != null) {
                    recordingService.onHeartRateUpdateFromBle(device, bpm);
                }
            }
        });
        bleManager.setHeartRateListener(activityHrListener);

        // Device discovery listener – not needed for dialog updates anymore (registry listener handles refresh)
        // But we keep a minimal one for other purposes (e.g., updating addressToUuid when a device is discovered)
        bleManager.setDeviceDiscoveryListener2(device -> {
            runOnUiThread(() -> {
                if (currentDeviceDialog != null && currentDeviceDialog.isShowing()) {
                    addDeviceToDialog(device);
                }
                // Also update addressToUuid mapping for heart rate updates
                String address = device.getBleAddress();
                if (address != null && !addressToUuid.containsKey(address)) {
                    addressToUuid.put(address, device.getUuid());
                }
            });
        });

        bleManager.setBatteryListener2((device, level) -> runOnUiThread(() -> {
            UUID uuid = device.getUuid();
            TextView batteryView = batteryViewsByUuid.get(uuid);
            if (batteryView != null) {
                updateBatteryView(batteryView, level);
            }
        }));

        bleManager.setHeartRateVariabilityListener2((device, rmssd) -> runOnUiThread(() -> {
            UUID uuid = device.getUuid();
            TextView hrvView = hrvViewsByUuid.get(uuid);
            if (hrvView != null) {
                updateHrvView(hrvView, rmssd);
            }
        }));

        bleManager.setDeviceInfoListener2(device -> runOnUiThread(() -> {
            UUID uuid = device.getUuid();
            String displayName = device.getDisplayName();
            View deviceView = deviceViewsByUuid.get(uuid);
            if (deviceView instanceof LinearLayout) {
                View topRow = ((LinearLayout) deviceView).getChildAt(0);
                if (topRow instanceof LinearLayout) {
                    View nameView = ((LinearLayout) topRow).getChildAt(0);
                    if (nameView instanceof TextView) {
                        ((TextView) nameView).setText(displayName);
                    }
                }
            }
            deviceRegistry.addOrUpdate(device);
        }));

        btnSelectDevices.setOnClickListener(v -> showDeviceSelectionDialog());
        btnSampleInterval.setOnClickListener(v -> showSampleIntervalDialog(settingsManager));

        gpsStatusText.setOnLongClickListener(v -> {
            showGpsAccuracyDialog();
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

        // Barometer calibration helper (only for offset, not for streaming)
        barometerHelper = new BarometerCalibrationHelper(this);
        barometerHelper.loadSavedOffset();

        checkPermissionsAndResume();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.recording_menu, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == R.id.action_analysis) {
            Intent intent = new Intent(this, AnalysisActivity.class);
            intent.putExtra("mode_live", true);
            startActivity(intent);
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void addDeviceToDialog(PaiesqueDevice device) {
        String address = device.getBleAddress();
        if (address == null || addedDeviceAddresses.contains(address)) return;
        if (deviceRegistry.getDeviceByBleAddress(address) != null) return; // already persisted

        addedDeviceAddresses.add(address);
        String displayName = device.getAdvertisingName();
        String shortAddress = address.length() >= 5 ? address.substring(address.length() - 5) : "??";
        int rssi = device.getRssi();

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, 8, 0, 8);

        TextView label = new TextView(this);
        label.setText(displayName + " (" + shortAddress + ", " + rssi + " dBm)");
        label.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        row.addView(label);

        Button addButton = new Button(this);
        addButton.setText("Add");
        addButton.setOnClickListener(v -> {
            Toast.makeText(this, "Connecting to " + displayName + "...", Toast.LENGTH_SHORT).show();
            bleManager.connectToDevice(device.getAdvertisingName(), address);
        });
        row.addView(addButton);

        dialogLayout.addView(row);
    }

    private void refreshDialogWithExistingDevices() {
        if (dialogLayout == null) return;

        // Clear everything except the first hint (if any) – simpler to remove all and rebuild
        dialogLayout.removeAllViews();
        dialogCheckBoxes.clear();
        addedDeviceAddresses.clear();

        // Persisted devices (with checkboxes)
        List<PaiesqueDevice> persistedDevices = deviceRegistry.getAllDevices();
        for (PaiesqueDevice device : persistedDevices) {
            String displayName = device.getDisplayName();
            String address = device.getBleAddress();
            String shortAddress = address != null && address.length() >= 5 ? address.substring(address.length() - 5) : "??";
            String label = displayName + " (" + shortAddress + ")";
            CheckBox cb = new CheckBox(this);
            cb.setText(label);
            cb.setChecked(selectedDevicesMap.containsKey(device.getUuid()));
            dialogLayout.addView(cb);
            dialogCheckBoxes.put(device.getUuid(), cb);
            if (address != null) addedDeviceAddresses.add(address);
        }

        // Discovered devices (with Add button)
        Map<String, PaiesqueDevice> discovered = bleManager.getDiscoveredDevices();
        List<PaiesqueDevice> discoveredList = new ArrayList<>(discovered.values());
        discoveredList.sort((a, b) -> Integer.compare(b.getRssi(), a.getRssi()));

        for (PaiesqueDevice device : discoveredList) {
            String address = device.getBleAddress();
            if (address == null) continue;
            if (deviceRegistry.getDeviceByBleAddress(address) != null) continue; // already persisted
            if (addedDeviceAddresses.contains(address)) continue;

            addedDeviceAddresses.add(address);
            String displayName = device.getAdvertisingName();
            String shortAddress = address.length() >= 5 ? address.substring(address.length() - 5) : "??";
            int rssi = device.getRssi();

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, 8, 0, 8);

            TextView label = new TextView(this);
            label.setText(displayName + " (" + shortAddress + ", " + rssi + " dBm)");
            label.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            row.addView(label);

            Button addButton = new Button(this);
            addButton.setText("Add");
            addButton.setOnClickListener(v -> {
                Toast.makeText(this, "Connecting to " + displayName + "...", Toast.LENGTH_SHORT).show();
                bleManager.connectToDevice(displayName, address);
            });
            row.addView(addButton);

            dialogLayout.addView(row);
        }

        if (persistedDevices.isEmpty() && discovered.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("No BLE devices found.");
            empty.setGravity(android.view.Gravity.CENTER);
            empty.setPadding(32, 32, 32, 32);
            dialogLayout.addView(empty);
        }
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
        if (currentDeviceDialog != null && currentDeviceDialog.isShowing()) {
            currentDeviceDialog.dismiss();
            currentDeviceDialog = null;
        }
        if (!isRecording && bleManager != null && !RecordingService.isRunning()) {
            bleManager.stopDiscovery();
        }

        // Stop calibration location updates (barometer helper still stops)
        stopCalibrationLocationUpdates();
        if (barometerHelper != null) {
            barometerHelper.stop();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (isServiceBound && recordingService != null) {
            refreshDeviceViewsAndConnections();
            if (isRecording) {
                if (uiUpdateRunnable != null) {
                    uiHandler.removeCallbacks(uiUpdateRunnable);
                    uiHandler.post(uiUpdateRunnable);
                }
                if (gpsPreviewRunnable != null) {
                    uiHandler.removeCallbacks(gpsPreviewRunnable);
                    startGpsPreviewUpdates();
                }
            }
        } else if (!isServiceBound) {
            bindToService();
        }

        // Start calibration (only for computing offset)
        if (barometerHelper != null) {
            barometerHelper.start();
        }
        startCalibrationLocationUpdates();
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
        selectedDevicesMap.clear();
        for (android.util.Pair<String, String> d : devices) {
            String addr = d.second;
            PaiesqueDevice device = bleManager.getPaiesqueDeviceByAddress(addr);
            if (device != null) {
                selectedDevicesMap.put(device.getUuid(), device);
                addressToUuid.put(addr, device.getUuid());
            }
        }
        refreshDeviceViewsAndConnections();
        updateSelectButtonText();

        isRecording = true;
        isPaused = recordingService.isPaused();
        updateRecordingButtonState(isPaused ? RecordingState.PAUSED : RecordingState.RECORDING);
        btnSelectDevices.setEnabled(false);

        uiUpdateRunnable = new Runnable() {
            @Override
            public void run() {
                if (isServiceBound && isRecording) {
                    Map<String, Integer> hrs = bleManager.getLatestHeartRates();
                    for (Map.Entry<String, Integer> e : hrs.entrySet()) {
                        String addr = e.getKey();
                        UUID uuid = addressToUuid.get(addr);
                        if (uuid != null) {
                            TextView tv = hrTextViewsByUuid.get(uuid);
                            if (tv != null) {
                                int hr = e.getValue();
                                tv.setText(hr + " bpm");
                                tv.setTextColor(getZoneColorForHR(hr));
                            }
                            updateZoneBarForAddress(addr, e.getValue());
                        }
                    }
                    elapsedText.setText(recordingService.getElapsedTimeFormatted());
                    if (recordingService.isGpsStale()) {
                        gpsStatusText.setText("Searching...");
                        TypedValue defColor = new TypedValue();
                        getTheme().resolveAttribute(com.google.android.material.R.attr.colorOnSurfaceVariant, defColor, true);
                        gpsStatusText.setTextColor(defColor.data);
                    } else {
                        boolean ignoring = recordingService.isIgnoringPoorAccuracy();
                        if (ignoring) {
                            float acc = recordingService.getLastGpsAccuracy();
                            gpsStatusText.setText("🚫 Weak signal (±" + Math.round(acc) + "m) · ignoring");
                            TypedValue tv = new TypedValue();
                            getTheme().resolveAttribute(com.google.android.material.R.attr.colorError, tv, true);
                            gpsStatusText.setTextColor(tv.data);
                        } else {
                            gpsStatusText.setText(recordingService.getGpsStatus());
                            TypedValue defColor = new TypedValue();
                            getTheme().resolveAttribute(com.google.android.material.R.attr.colorOnSurfaceVariant, defColor, true);
                            gpsStatusText.setTextColor(defColor.data);
                        }
                    }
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
        if (hasBlePermissions()) {
            try {
                bleManager.startDiscovery();
            } catch (SecurityException e) {
                AppLogger.w(TAG, "Cannot start BLE discovery: " + e.getMessage());
            }
        }
        loadSelectedDevicesAndPrune();
    }

    private void showDeviceSelectionDialog() {
        if (currentDeviceDialog != null && currentDeviceDialog.isShowing()) {
            currentDeviceDialog.dismiss();
        }

        // Ensure scan is running
        if (bleManager != null) {
            bleManager.startDiscovery();
        }

        dialogLayout = new LinearLayout(this);
        dialogLayout.setOrientation(LinearLayout.VERTICAL);
        dialogLayout.setPadding(16, 16, 16, 16);

        // Show initial "scanning" hint (optional, not a delay)
        TextView hint = new TextView(this);
        hint.setText("Scanning for devices...");
        hint.setGravity(android.view.Gravity.CENTER);
        hint.setPadding(32, 32, 32, 32);
        dialogLayout.addView(hint);

        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle("Select Heart Rate Devices")
                .setView(dialogLayout)
                .setPositiveButton("Done", (dialog, which) -> {
                    selectedDevicesMap.clear();
                    addressToUuid.clear();
                    for (Map.Entry<UUID, CheckBox> e : dialogCheckBoxes.entrySet()) {
                        if (e.getValue().isChecked()) {
                            UUID uuid = e.getKey();
                            PaiesqueDevice device = deviceRegistry.getDeviceByUuid(uuid);
                            if (device != null) {
                                selectedDevicesMap.put(uuid, device);
                                String addr = device.getBleAddress();
                                if (addr != null) {
                                    addressToUuid.put(addr, uuid);
                                }
                            }
                        }
                    }
                    settingsManager.setLastSelectedDeviceUuids(selectedDevicesMap.keySet());
                    loadSelectedDevicesAndPrune();
                    updateSelectButtonText();
                    currentDeviceDialog = null;
                    addedDeviceAddresses.clear();
                    dialogCheckBoxes.clear();
                })
                .setNegativeButton("Cancel", (dialog, which) -> {
                    currentDeviceDialog = null;
                    addedDeviceAddresses.clear();
                    dialogCheckBoxes.clear();
                });

        currentDeviceDialog = builder.show();

        // Immediately populate with any already-discovered devices
        refreshDialogWithExistingDevices();
    }

    private void refreshDeviceViewsAndConnections() {
        selectedDevicesContainer.removeAllViews();
        deviceViewsByUuid.clear();
        hrTextViewsByUuid.clear();
        batteryViewsByUuid.clear();
        hrvViewsByUuid.clear();
        bondStateViewsByUuid.clear();

        int primaryColor, secondaryColor;
        TypedArray ta = obtainStyledAttributes(new int[]{
                android.R.attr.textColorPrimary,
                android.R.attr.textColorSecondary
        });
        primaryColor = ta.getColor(0, 0xFFFFFFFF);
        secondaryColor = ta.getColor(1, 0xFFCCCCCC);
        ta.recycle();

        for (Map.Entry<UUID, PaiesqueDevice> entry : selectedDevicesMap.entrySet()) {
            PaiesqueDevice device = entry.getValue();
            String addr = device.getBleAddress();
            if (addr != null && !bleManager.isConnected(addr) && !mServiceAlreadyRunning) {
                bleManager.connectToDevice(device.getDisplayName(), addr);
            }
        }

        for (Map.Entry<UUID, PaiesqueDevice> entry : selectedDevicesMap.entrySet()) {
            UUID uuid = entry.getKey();
            PaiesqueDevice device = entry.getValue();
            String displayName = device.getDisplayName();
            String address = device.getBleAddress();

            LinearLayout devLayout = new LinearLayout(this);
            devLayout.setOrientation(LinearLayout.VERTICAL);
            devLayout.setPadding(16, 12, 16, 12);

            LinearLayout topRow = new LinearLayout(this);
            topRow.setOrientation(LinearLayout.HORIZONTAL);

            TextView nameView = new TextView(this);
            nameView.setText(displayName);
            nameView.setTextSize(14);
            nameView.setTextColor(secondaryColor);
            topRow.addView(nameView);

            TextView bondView = new TextView(this);
            bondView.setTextSize(14);
            bondView.setPadding(8, 0, 0, 0);
            int bondState = (address != null) ? bleManager.getBondState(address) : BluetoothDevice.BOND_NONE;
            if (address != null && bleManager.isConnected(address) && bondState == BluetoothDevice.BOND_BONDED) {
                bondView.setText("🔐");
            } else {
                bondView.setText("");
            }
            bondStateViewsByUuid.put(uuid, bondView);
            topRow.addView(bondView);

            TextView batteryLabel = new TextView(this);
            batteryLabel.setTextSize(14);
            int battery = (address != null) ? bleManager.getDeviceBatteryLevel(address) : -1;
            updateBatteryView(batteryLabel, battery);
            topRow.addView(batteryLabel);

            TextView hrvLabel = new TextView(this);
            hrvLabel.setTextSize(14);
            double rmssd = (address != null) ? bleManager.getLatestRmssd(address) : -1;
            updateHrvView(hrvLabel, rmssd);
            hrvLabel.setTextColor(secondaryColor);
            topRow.addView(hrvLabel);

            devLayout.addView(topRow);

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
            zoneBar.setTag(address != null ? address : uuid.toString());
            devLayout.addView(zoneBar);

            selectedDevicesContainer.addView(devLayout);
            deviceViewsByUuid.put(uuid, devLayout);
            hrTextViewsByUuid.put(uuid, hrView);
            batteryViewsByUuid.put(uuid, batteryLabel);
            hrvViewsByUuid.put(uuid, hrvLabel);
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

    private void updateZoneBarForAddress(String address, int heartRate) {
        UUID uuid = addressToUuid.get(address);
        if (uuid == null) return;
        View devView = deviceViewsByUuid.get(uuid);
        if (devView == null) return;
        ZoneIndicatorView bar = devView.findViewWithTag(address);
        if (bar == null) return;
        float threshold = getCurrentTrimpThreshold();
        float lt = (float) settingsManager.getHrLt();
        int hrMax = settingsManager.getManualHrmax();
        bar.setParams(threshold, lt, hrMax, heartRate);
    }

    private void updateSelectButtonText() {
        int count = selectedDevicesMap.size();
        btnSelectDevices.setText(count == 0 ? "Select heart rate device(s)" : count + " device" + (count > 1 ? "s" : "") + " selected");
    }

    private enum RecordingState { IDLE, RECORDING, PAUSED }

    private void updateRecordingButtonState(RecordingState state) {
        TypedValue typedValue = new TypedValue();
        getTheme().resolveAttribute(com.google.android.material.R.attr.colorOnPrimary, typedValue, true);
        int colorOnPrimary = typedValue.data;

        switch (state) {
            case IDLE:
                startPauseResumeBtn.setText("START RECORDING");
                startPauseResumeBtn.setIcon(null);
                startPauseResumeBtn.setBackgroundTintList(null);
                startPauseResumeBtn.setStrokeWidth((int) TypedValue.applyDimension(
                        TypedValue.COMPLEX_UNIT_DIP, 2, getResources().getDisplayMetrics()));
                startPauseResumeBtn.setStrokeColor(ColorStateList.valueOf(
                        ContextCompat.getColor(this, R.color.primaryColor)));
                startPauseResumeBtn.setTextColor(ContextCompat.getColor(this, R.color.primaryColor));
                btnSave.setVisibility(View.GONE);
                btnDiscard.setVisibility(View.GONE);
                break;

            case RECORDING:
                startPauseResumeBtn.setText("PAUSE");
                startPauseResumeBtn.setIconResource(android.R.drawable.ic_media_pause);
                startPauseResumeBtn.setBackgroundTintList(ColorStateList.valueOf(
                        ContextCompat.getColor(this, R.color.primaryColor)));
                startPauseResumeBtn.setStrokeWidth(0);
                startPauseResumeBtn.setTextColor(colorOnPrimary);
                btnSave.setVisibility(View.VISIBLE);
                btnDiscard.setVisibility(View.VISIBLE);
                break;

            case PAUSED:
                startPauseResumeBtn.setText("RESUME");
                startPauseResumeBtn.setIconResource(android.R.drawable.ic_media_play);
                startPauseResumeBtn.setBackgroundTintList(null);
                startPauseResumeBtn.setStrokeWidth((int) TypedValue.applyDimension(
                        TypedValue.COMPLEX_UNIT_DIP, 2, getResources().getDisplayMetrics()));
                startPauseResumeBtn.setStrokeColor(ColorStateList.valueOf(
                        ContextCompat.getColor(this, R.color.primaryColor)));
                startPauseResumeBtn.setTextColor(ContextCompat.getColor(this, R.color.primaryColor));
                btnSave.setVisibility(View.VISIBLE);
                btnDiscard.setVisibility(View.VISIBLE);
                break;
        }
    }

    private void onStartPauseResume() {
        if (!isRecording) {
            onStartRecording();
        } else if (isPaused) {
            onResumeRecording();
        } else {
            onPauseRecording();
        }
    }

    private void onStartRecording() {
        if (!isServiceBound || RecordingService.isRunning()) return;

        bleManager.stopDiscovery();

        List<android.util.Pair<UUID, String>> selectedDevices = new ArrayList<>();
        for (Map.Entry<UUID, PaiesqueDevice> entry : selectedDevicesMap.entrySet()) {
            UUID uuid = entry.getKey();
            PaiesqueDevice device = entry.getValue();
            String address = device.getBleAddress();
            if (address != null) {
                selectedDevices.add(new android.util.Pair<>(uuid, address));
                bleManager.connectToDevice(device.getDisplayName(), address);
            }
        }

        recordingService.setSelectedDevicesByUuid(selectedDevices);
        // Set barometer offset before starting the service
        if (recordingService != null && barometerHelper != null) {
            recordingService.setBarometerOffset(barometerHelper.getCurrentOffset());
        }
        startService(new Intent(RecordingService.ACTION_START, null, this, RecordingService.class));

        runOnUiThread(() -> {
            isRecording = true;
            isPaused = false;
            updateRecordingButtonState(RecordingState.RECORDING);
            btnSelectDevices.setEnabled(false);
        });

        stopGpsPreviewUpdates();

        uiUpdateRunnable = new Runnable() {
            @Override
            public void run() {
                if (isServiceBound && isRecording) {
                    Map<String, Integer> hrs = bleManager.getLatestHeartRates();
                    for (Map.Entry<String, Integer> e : hrs.entrySet()) {
                        UUID uuid = addressToUuid.get(e.getKey());
                        if (uuid != null) {
                            TextView tv = hrTextViewsByUuid.get(uuid);
                            if (tv != null) {
                                int hr = e.getValue();
                                tv.setText(hr + " bpm");
                                tv.setTextColor(getZoneColorForHR(hr));
                            }
                            updateZoneBarForAddress(e.getKey(), e.getValue());
                        }
                    }
                    elapsedText.setText(recordingService.getElapsedTimeFormatted());
                    if (recordingService.isGpsStale()) {
                        gpsStatusText.setText("Searching...");
                        TypedValue defColor = new TypedValue();
                        getTheme().resolveAttribute(com.google.android.material.R.attr.colorOnSurfaceVariant, defColor, true);
                        gpsStatusText.setTextColor(defColor.data);
                    } else {
                        boolean ignoring = recordingService.isIgnoringPoorAccuracy();
                        if (ignoring) {
                            float acc = recordingService.getLastGpsAccuracy();
                            gpsStatusText.setText("🚫 Weak signal (±" + Math.round(acc) + "m) · ignoring");
                            TypedValue tv = new TypedValue();
                            getTheme().resolveAttribute(com.google.android.material.R.attr.colorError, tv, true);
                            gpsStatusText.setTextColor(tv.data);
                        } else {
                            gpsStatusText.setText(recordingService.getGpsStatus());
                            TypedValue defColor = new TypedValue();
                            getTheme().resolveAttribute(com.google.android.material.R.attr.colorOnSurfaceVariant, defColor, true);
                            gpsStatusText.setTextColor(defColor.data);
                        }
                    }
                }
                uiHandler.postDelayed(this, 1000);
            }
        };
        uiHandler.post(uiUpdateRunnable);
    }

    private int getZoneColorForHR(int heartRate) {
        if (heartRate <= 0) {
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
        updateRecordingButtonState(RecordingState.PAUSED);
    }

    private void onResumeRecording() {
        if (!isServiceBound) return;
        startService(new Intent(RecordingService.ACTION_RESUME, null, this, RecordingService.class));
        isPaused = false;
        updateRecordingButtonState(RecordingState.RECORDING);
    }

    private void onSaveRecording() {
        if (!isServiceBound) return;
        startService(new Intent(RecordingService.ACTION_STOP, null, this, RecordingService.class));
        uiHandler.removeCallbacks(uiUpdateRunnable);
        stopGpsPreviewUpdates();
        resetToIdleState();
        bleManager.setHeartRateListener(activityHrListener);
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (!isFinishing()) refreshDeviceViewsAndConnections();
        }, 1500);
    }

    private void onDiscardRecording() {
        if (!isServiceBound) return;
        startService(new Intent(RecordingService.ACTION_DISCARD, null, this, RecordingService.class));
        uiHandler.removeCallbacks(uiUpdateRunnable);
        stopGpsPreviewUpdates();
        resetToIdleState();
        bleManager.setHeartRateListener(activityHrListener);
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (!isFinishing()) refreshDeviceViewsAndConnections();
        }, 1500);
    }

    private void resetToIdleState() {
        isRecording = false;
        isPaused = false;
        updateRecordingButtonState(RecordingState.IDLE);
        btnSelectDevices.setEnabled(true);

        for (TextView tv : hrTextViewsByUuid.values()) tv.setText("-- bpm");
        speedText.setText("0.0 km/h");
        distanceText.setText("0.00 km");
        altitudeText.setText("--- m");
        elapsedText.setText("00:00:00");
        gpsStatusText.setText("Searching...");

        if (recordingService != null) recordingService.startGpsPreview();
        startGpsPreviewUpdates();

        if (bleManager != null) bleManager.startDiscovery();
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

    @Override
    public void onBondStateChanged(String address, int bondState) {
        runOnUiThread(() -> {
            UUID uuid = addressToUuid.get(address);
            if (uuid != null) {
                TextView view = bondStateViewsByUuid.get(uuid);
                if (view != null) {
                    updateBondStateView(view, bondState);
                }
            }
        });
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

        // Clean up barometer calibration helper
        if (barometerHelper != null) {
            barometerHelper.stop();
        }
    }

    private void startCalibrationLocationUpdates() {
        if (gpsLocationListener != null) return;

        // Check location permission before proceeding
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            AppLogger.d(TAG, "Location permission not granted, skipping calibration location updates");
            return;
        }

        LocationManager locationManager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        if (locationManager == null) return;

        gpsLocationListener = new android.location.LocationListener() {
            @Override
            public void onLocationChanged(@NonNull Location location) {
                if (barometerHelper != null) {
                    barometerHelper.onGpsLocation(location);
                }
            }

            @Override
            public void onStatusChanged(String provider, int status, Bundle extras) {}

            @Override
            public void onProviderEnabled(@NonNull String provider) {}

            @Override
            public void onProviderDisabled(@NonNull String provider) {}
        };

        try {
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, gpsLocationListener);
            AppLogger.d(TAG, "Started calibration location updates (GPS, 1s interval)");
        } catch (SecurityException e) {
            // This should not happen after the check, but keep the catch for safety
            AppLogger.e(TAG, "SecurityException while requesting location updates for calibration", e);
        }
    }

    private void stopCalibrationLocationUpdates() {
        if (gpsLocationListener == null) return;
        LocationManager locationManager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        if (locationManager != null) {
            try {
                locationManager.removeUpdates(gpsLocationListener);
            } catch (SecurityException e) {
                // ignore, we are stopping anyway
            }
        }
        gpsLocationListener = null;
        AppLogger.d(TAG, "Stopped calibration location updates");
    }

    private void loadSelectedDevicesAndPrune() {
        Set<UUID> savedUuids = settingsManager.getLastSelectedDeviceUuids();
        selectedDevicesMap.clear();
        addressToUuid.clear();

        for (UUID uuid : savedUuids) {
            PaiesqueDevice dev = deviceRegistry.getDeviceByUuid(uuid);
            if (dev != null) {
                selectedDevicesMap.put(uuid, dev);
                String addr = dev.getBleAddress();
                if (addr != null) {
                    addressToUuid.put(addr, uuid);
                }
            }
        }

        Set<UUID> toRemove = new HashSet<>();
        for (PaiesqueDevice dev : deviceRegistry.getAllDevices()) {
            if (!selectedDevicesMap.containsKey(dev.getUuid())) {
                toRemove.add(dev.getUuid());
            }
        }
        for (UUID uuid : toRemove) {
            deviceRegistry.removeDevice(uuid);
        }

        refreshDeviceViewsAndConnections();
        updateSelectButtonText();
    }

    private void clearDisconnectedDevices() {
        List<PaiesqueDevice> allDevices = deviceRegistry.getAllDevices();
        List<PaiesqueDevice> toRemove = new ArrayList<>();
        for (PaiesqueDevice device : allDevices) {
            if (device.getBleAddress() == null) {
                toRemove.add(device);
                AppLogger.d(TAG, "Removing device without BLE address: " + device.getDisplayName());
            } else if (!bleManager.isConnected(device.getBleAddress())) {
                toRemove.add(device);
                AppLogger.d(TAG, "Removing disconnected BLE device: " + device.getDisplayName());
            }
        }
        for (PaiesqueDevice device : toRemove) {
            deviceRegistry.removeDevice(device.getUuid());
        }
        refreshDeviceViewsAndConnections();
        updateSelectButtonText();
        if (currentDeviceDialog != null && currentDeviceDialog.isShowing()) {
            currentDeviceDialog.dismiss();
            showDeviceSelectionDialog();
        }
        Toast.makeText(this, "Removed " + toRemove.size() + " devices", Toast.LENGTH_SHORT).show();
    }
}