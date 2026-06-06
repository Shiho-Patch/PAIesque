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
import android.util.Pair;
import android.util.TypedValue;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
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
import org.ojrandom.paiesque.sharing.SharingManager;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class RecordingActivity extends AppCompatActivity implements
        BleHeartRateManager.DeviceDiscoveryListener,
        BleHeartRateManager.HeartRateListener,
        BleHeartRateManager.BatteryListener,
        BleHeartRateManager.HeartRateVariabilityListener,
        BleHeartRateManager.BondStateListener,
        RecordingService.RecordingListener {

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
    private TextView tvAltitudeIcon;  // 🛰️ icon

    private BleHeartRateManager bleManager;
    private RecordingService recordingService;
    private boolean isServiceBound = false;
    private boolean isRecording = false;
    private boolean isPaused = false;
    private boolean mServiceAlreadyRunning = false;

    private HealthConnectPermissionHelper permissionHelper;
    private ActivityResultLauncher<Set<String>> healthConnectPermissionLauncher;
    private SettingsManager settingsManager;
    private DataManager dataManager;
    private RecordingRepository recordingRepository;
    private long currentUserId;

    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private Runnable uiUpdateRunnable;
    private Runnable gpsPreviewRunnable;

    // Device selection data
    private final Map<String, DiscoveredDevice> discoveredDevices = new HashMap<>();
    private final Set<String> selectedDeviceNames = new HashSet<>();
    private final Map<String, CheckBox> dialogCheckBoxes = new HashMap<>();
    private LinearLayout dialogLayout;
    private AlertDialog currentDeviceDialog;
    private RecordSample lastSample;

    private final Map<String, TextView> hrViewsByAddress = new HashMap<>();
    private final Map<String, TextView> batteryViewsByAddress = new HashMap<>();
    private final Map<String, TextView> hrvViewsByAddress = new HashMap<>();
    private final Map<String, TextView> bondViewsByAddress = new HashMap<>();
    private final Map<String, ZoneIndicatorView> zoneBarsByAddress = new HashMap<>();
    private final Map<String, Integer> bondStatesByAddress = new HashMap<>();
    private final Set<String> addedDeviceNames = new HashSet<>();

    // Altitude calibration
    private AltitudeCalibrator altitudeCalibrator;

    private Runnable delayedRefreshRunnable1;
    private Runnable delayedRefreshRunnable2;

    private static class DiscoveredDevice {
        final String name;
        final String address;
        final int rssi;
        DiscoveredDevice(String name, String address, int rssi) {
            this.name = name;
            this.address = address;
            this.rssi = rssi;
        }
    }

    private final ServiceConnection connection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder serviceBinder) {
            RecordingService.LocalBinder binder = (RecordingService.LocalBinder) serviceBinder;
            recordingService = binder.getService();
            recordingService.addListener(RecordingActivity.this);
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

                delayedRefreshRunnable1 = () -> {
                    if (!isFinishing() && !isRecording) {
                        refreshDeviceViewsAndConnections();
                        updateSelectButtonText();
                    }
                };
                new Handler(Looper.getMainLooper()).postDelayed(delayedRefreshRunnable1, 2500);

                delayedRefreshRunnable2 = () -> {
                    if (!isFinishing() && !isRecording) {
                        refreshDeviceViewsAndConnections();
                        updateSelectButtonText();
                    }
                };
                new Handler(Looper.getMainLooper()).postDelayed(delayedRefreshRunnable2, 10500);
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            isServiceBound = false;
            AppLogger.d(TAG, "Service unbound");
        }
    };

    @Override
    public void onSampleAdded(RecordSample sample) {
        runOnUiThread(() -> {
            speedText.setText(String.format("%.1f km/h", sample.speedKmh));
            distanceText.setText(String.format("%.2f km", sample.distanceKm));

            double altitudeToShow = sample.altitude;
            if (Double.isNaN(altitudeToShow) || altitudeToShow == 0) {
                altitudeText.setText("--- m");
            } else {
                altitudeText.setText(String.format("%.0f m", altitudeToShow));
            }
            lastSample = sample;
        });
    }

    @Override
    public void onHeartRateUpdate(String address, int heartRate) {
        TextView hrView = hrViewsByAddress.get(address);
        if (hrView != null) {
            runOnUiThread(() -> {
                if (heartRate > 0) {
                    hrView.setText(heartRate + " bpm");
                    hrView.setTextColor(getZoneColorForHR(heartRate));
                } else {
                    hrView.setText("-- bpm");
                    TypedValue tv = new TypedValue();
                    getTheme().resolveAttribute(android.R.attr.textColorPrimary, tv, true);
                    hrView.setTextColor(tv.data);
                }
            });
        }
        ZoneIndicatorView zoneBar = zoneBarsByAddress.get(address);
        if (zoneBar != null) {
            runOnUiThread(() -> {
                float threshold = getCurrentTrimpThreshold();
                float lt = (float) settingsManager.getHrLt();
                int hrMax = settingsManager.getManualHrmax();
                zoneBar.setParams(threshold, lt, hrMax, heartRate > 0 ? heartRate : 0);
            });
        }
    }

    @Override
    public void onBatteryLevelUpdated(String address, int level) {
        TextView batteryView = batteryViewsByAddress.get(address);
        if (batteryView != null) {
            runOnUiThread(() -> {
                if (level >= 0) {
                    int color;
                    if (level > 50) color = Color.parseColor("#4CAF50");
                    else if (level > 20) color = Color.parseColor("#FFC107");
                    else color = Color.parseColor("#F44336");
                    batteryView.setText("  ● " + level + "%");
                    batteryView.setTextColor(color);
                } else {
                    batteryView.setText("");
                }
            });
        }
    }

    @Override
    public void onHrvUpdate(String address, double rmssd) {
        TextView hrvView = hrvViewsByAddress.get(address);
        if (hrvView != null) {
            runOnUiThread(() -> {
                int val = (int) rmssd;
                if (val >= 0) {
                    hrvView.setText("  HRV " + val + " ms");
                    hrvView.setTextColor(Color.parseColor("#888888"));
                } else {
                    hrvView.setText("");
                }
            });
        }
    }

    @Override
    public void onBondStateChanged(String address, int bondState) {
        bondStatesByAddress.put(address, bondState);
        TextView bondView = bondViewsByAddress.get(address);
        if (bondView != null) {
            runOnUiThread(() -> {
                if (bondState == BluetoothDevice.BOND_BONDED) {
                    bondView.setText("🔐");
                    bondView.setVisibility(View.VISIBLE);
                } else if (bondState == BluetoothDevice.BOND_BONDING) {
                    bondView.setText("⏳");
                    bondView.setVisibility(View.VISIBLE);
                } else {
                    bondView.setText("");
                    bondView.setVisibility(View.GONE);
                }
            });
        }
    }

    @Override
    public void onDeviceDiscovered(String name, String address, int rssi) {
        runOnUiThread(() -> {
            discoveredDevices.put(address, new DiscoveredDevice(name, address, rssi));

            // If the dialog is open, add this device incrementally if not already present
            if (currentDeviceDialog != null && currentDeviceDialog.isShowing() && !addedDeviceNames.contains(name)) {
                boolean alreadyPersisted = false;
                for (RecordingRepository.DeviceInfo info : recordingRepository.getDevicesForUser(currentUserId)) {
                    if (info.advertisingName.equals(name)) {
                        alreadyPersisted = true;
                        break;
                    }
                }
                if (!alreadyPersisted) {
                    String label = name + " (" + rssi + " dBm)";
                    CheckBox cb = new CheckBox(RecordingActivity.this);
                    cb.setText(label);
                    cb.setChecked(selectedDeviceNames.contains(name));
                    cb.setOnCheckedChangeListener((buttonView, isChecked) -> {
                        if (isChecked) selectedDeviceNames.add(name);
                        else selectedDeviceNames.remove(name);
                    });
                    dialogLayout.addView(cb);
                    dialogCheckBoxes.put(name, cb);
                    addedDeviceNames.add(name);
                }
            }
        });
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
        tvAltitudeIcon = findViewById(R.id.tv_altitude_icon);
        tvAltitudeIcon.setVisibility(View.VISIBLE);

        bleManager = BleHeartRateManager.getInstance(this);
        permissionHelper = new HealthConnectPermissionHelper(this);
        settingsManager = ((PaiesqueApplication) getApplication()).getDataManager().getSettingsManager();
        dataManager = ((PaiesqueApplication) getApplication()).getDataManager();
        recordingRepository = dataManager.getRecordingRepository();
        currentUserId = recordingRepository.getOrCreateUserId(dataManager.getUserUuid());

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

        bleManager.setDeviceDiscoveryListener(this);
        bleManager.setHeartRateListener(this);
        bleManager.setBatteryListener(this);
        bleManager.setHeartRateVariabilityListener(this);
        bleManager.setBondStateListener(this);

        bleManager.setDeviceInfoListener(new BleHeartRateManager.DeviceInfoListener() {
            @Override
            public void onDeviceInfoUpdated(String address, String manufacturer, String model, String serialNumber, byte[] systemId) {
                AppLogger.d(TAG, String.format("DeviceInfoListener: address=%s, mfr=%s, model=%s, serial=%s",
                        address, manufacturer, model, serialNumber));

                String deviceName = null;
                for (DiscoveredDevice d : discoveredDevices.values()) {
                    if (d.address.equals(address)) {
                        deviceName = d.name;
                        break;
                    }
                }
                if (deviceName == null) {
                    for (RecordingRepository.DeviceInfo info : recordingRepository.getDevicesForUser(currentUserId)) {
                        if (address.equals(info.lastBleAddress)) {
                            deviceName = info.advertisingName;
                            discoveredDevices.put(address, new DiscoveredDevice(deviceName, address, 0));
                            break;
                        }
                    }
                }
                if (deviceName == null) {
                    AppLogger.w(TAG, "Device info: unknown address " + address);
                    return;
                }
                long id = recordingRepository.getOrCreateDeviceId(currentUserId, deviceName, address,
                        manufacturer, model, serialNumber, systemId);
                AppLogger.d(TAG, "Device info: updated device " + deviceName + " -> id=" + id);
            }
        });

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

        // Initialize altitude calibrator
        int accuracyThreshold = settingsManager.getRecordingGpsAccuracyThreshold();
        altitudeCalibrator = new AltitudeCalibrator(accuracyThreshold);

        // Long-press on altitude text for calibration reset/recalibration
        altitudeText.setOnLongClickListener(v -> {
            if (isRecording) {
                // Check GPS availability directly
                boolean gpsAvailable = false;
                if (recordingService != null) {
                    Location loc = recordingService.getLastGpsLocation();
                    long lastTimestamp = recordingService.getLastGpsLocationTimestampMs();
                    long now = System.currentTimeMillis();
                    int gpsAccuracyThreshold = settingsManager.getRecordingGpsAccuracyThreshold();
                    if (loc != null && lastTimestamp > 0 && (now - lastTimestamp) <= 10_000) {
                        if (gpsAccuracyThreshold == 0 || (loc.hasAccuracy() && loc.getAccuracy() <= gpsAccuracyThreshold)) {
                            gpsAvailable = true;
                        }
                    }
                }
                if (!gpsAvailable) {
                    Toast.makeText(RecordingActivity.this,
                            "Recalibration requires a GPS signal. Please go outside or wait for GPS fix.",
                            Toast.LENGTH_LONG).show();
                    return true;
                }
                new AlertDialog.Builder(RecordingActivity.this)
                        .setTitle("Recalibrate altitude?")
                        .setMessage("Recalibrating during recording will cause a sudden jump in the altitude data. Continue?")
                        .setPositiveButton("Yes", (dialog, which) -> performRecalibration())
                        .setNegativeButton("No", null)
                        .show();
            } else {
                new AlertDialog.Builder(RecordingActivity.this)
                        .setTitle("Altitude options")
                        .setPositiveButton("Reset calibration", (dialog, which) -> {
                            altitudeCalibrator.reset();
                            tvAltitudeIcon.setVisibility(View.VISIBLE);
                            Toast.makeText(RecordingActivity.this, "Altitude calibration reset", Toast.LENGTH_SHORT).show();
                        })
                        .setNeutralButton("Ascent thresholds", (d, w) -> showAscentThresholdsDialog())
                        .setNegativeButton("Cancel", null)
                        .show();
            }
            return true;
        });

        checkPermissionsAndResume();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.recording_menu, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int itemId = item.getItemId();
        if (itemId == R.id.action_analysis) {
            Intent intent = new Intent(this, AnalysisActivity.class);
            intent.putExtra("mode_live", true);
            startActivity(intent);
            return true;
        }
        if (itemId == R.id.action_sharing_settings) {
            showSharingSettingsDialog();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }


    @Override
    public void onRecordingStateChanged(boolean isRecording, boolean isPaused) {
        // Not needed for this activity
    }

    // ========== Device Selection Dialog ==========
    private void showDeviceSelectionDialog() {
        if (currentDeviceDialog != null && currentDeviceDialog.isShowing()) {
            currentDeviceDialog.dismiss();
        }

        if (bleManager != null && !bleManager.isScanning()) {
            bleManager.startDiscovery();
        }

        addedDeviceNames.clear();

        dialogLayout = new LinearLayout(this);
        dialogLayout.setOrientation(LinearLayout.VERTICAL);
        dialogLayout.setPadding(16, 16, 16, 16);

        List<RecordingRepository.DeviceInfo> persistedDevices = recordingRepository.getDevicesForUser(currentUserId);
        for (RecordingRepository.DeviceInfo info : persistedDevices) {
            String label = info.advertisingName +
                    (info.lastBleAddress != null ? " (" + info.lastBleAddress.substring(Math.max(0, info.lastBleAddress.length() - 5)) + ")" : "");
            CheckBox cb = new CheckBox(this);
            cb.setText(label);
            cb.setChecked(selectedDeviceNames.contains(info.advertisingName));
            cb.setOnCheckedChangeListener((buttonView, isChecked) -> {
                if (isChecked) selectedDeviceNames.add(info.advertisingName);
                else selectedDeviceNames.remove(info.advertisingName);
            });
            dialogLayout.addView(cb);
            dialogCheckBoxes.put(info.advertisingName, cb);
            addedDeviceNames.add(info.advertisingName);
        }

        for (DiscoveredDevice device : discoveredDevices.values()) {
            boolean alreadyPersisted = false;
            for (RecordingRepository.DeviceInfo info : persistedDevices) {
                if (info.advertisingName.equals(device.name)) {
                    alreadyPersisted = true;
                    break;
                }
            }
            if (alreadyPersisted) continue;

            String label = device.name + " (" + device.rssi + " dBm)";
            CheckBox cb = new CheckBox(this);
            cb.setText(label);
            cb.setChecked(selectedDeviceNames.contains(device.name));
            cb.setOnCheckedChangeListener((buttonView, isChecked) -> {
                if (isChecked) selectedDeviceNames.add(device.name);
                else selectedDeviceNames.remove(device.name);
            });
            dialogLayout.addView(cb);
            dialogCheckBoxes.put(device.name, cb);
            addedDeviceNames.add(device.name);
        }

        if (persistedDevices.isEmpty() && discoveredDevices.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("No BLE devices found. Ensure Bluetooth is on and your HR sensor is active.");
            empty.setGravity(android.view.Gravity.CENTER);
            empty.setPadding(32, 32, 32, 32);
            dialogLayout.addView(empty);
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle("Select Heart Rate Devices")
                .setView(dialogLayout)
                .setPositiveButton("Done", (dialog, which) -> {
                    saveSelectedDevices();
                    refreshDeviceViewsAndConnections();
                    updateSelectButtonText();
                    currentDeviceDialog = null;
                })
                .setNegativeButton("Cancel", (dialog, which) -> {
                    currentDeviceDialog = null;
                });

        currentDeviceDialog = builder.show();
    }

    // ========== UI Helpers ==========
    private void refreshDeviceViewsAndConnections() {
        selectedDevicesContainer.removeAllViews();
        hrViewsByAddress.clear();
        batteryViewsByAddress.clear();
        hrvViewsByAddress.clear();
        bondViewsByAddress.clear();
        zoneBarsByAddress.clear();

        int primaryColor, secondaryColor;
        TypedArray ta = obtainStyledAttributes(new int[]{android.R.attr.textColorPrimary, android.R.attr.textColorSecondary});
        primaryColor = ta.getColor(0, 0xFFFFFFFF);
        secondaryColor = ta.getColor(1, 0xFFCCCCCC);
        ta.recycle();

        for (String deviceName : selectedDeviceNames) {
            DiscoveredDevice discovered = null;
            for (DiscoveredDevice d : discoveredDevices.values()) {
                if (d.name.equals(deviceName)) {
                    discovered = d;
                    break;
                }
            }
            if (discovered == null) {
                for (RecordingRepository.DeviceInfo info : recordingRepository.getDevicesForUser(currentUserId)) {
                    if (info.advertisingName.equals(deviceName) && info.lastBleAddress != null) {
                        discovered = new DiscoveredDevice(deviceName, info.lastBleAddress, 0);
                        discoveredDevices.put(info.lastBleAddress, discovered);
                        break;
                    }
                }
            }
            if (discovered == null) continue;

            String displayName = deviceName;
            String address = discovered.address;

            LinearLayout devLayout = new LinearLayout(this);
            devLayout.setOrientation(LinearLayout.VERTICAL);
            devLayout.setPadding(16, 12, 16, 12);
            devLayout.setTag(deviceName);

            LinearLayout topRow = new LinearLayout(this);
            topRow.setOrientation(LinearLayout.HORIZONTAL);

            TextView nameView = new TextView(this);
            nameView.setText(displayName);
            nameView.setTextSize(14);
            nameView.setTextColor(secondaryColor);
            topRow.addView(nameView);

            int bondState = bondStatesByAddress.getOrDefault(address, bleManager.getBondState(address));
            TextView bondView = new TextView(this);
            bondView.setTextSize(14);
            bondView.setPadding(8, 0, 0, 0);
            if (bondState == BluetoothDevice.BOND_BONDED) {
                bondView.setText("🔐");
                bondView.setVisibility(View.VISIBLE);
            } else if (bondState == BluetoothDevice.BOND_BONDING) {
                bondView.setText("⏳");
                bondView.setVisibility(View.VISIBLE);
            } else {
                bondView.setText("");
                bondView.setVisibility(View.GONE);
            }
            topRow.addView(bondView);
            bondViewsByAddress.put(address, bondView);

            TextView batteryLabel = new TextView(this);
            batteryLabel.setTextSize(14);
            int battery = bleManager.getDeviceBatteryLevel(address);
            if (battery >= 0) {
                int color;
                if (battery > 50) color = Color.parseColor("#4CAF50");
                else if (battery > 20) color = Color.parseColor("#FFC107");
                else color = Color.parseColor("#F44336");
                batteryLabel.setText("  ● " + battery + "%");
                batteryLabel.setTextColor(color);
            } else {
                batteryLabel.setText("  ● --");          // placeholder when battery service absent
                batteryLabel.setTextColor(Color.parseColor("#888888"));
            }
            topRow.addView(batteryLabel);
            batteryViewsByAddress.put(address, batteryLabel);

            TextView hrvLabel = new TextView(this);
            hrvLabel.setTextSize(14);
            double rmssd = bleManager.getLatestRmssd(address);
            if (rmssd >= 0) {
                hrvLabel.setText("  HRV " + (int) rmssd + " ms");
                hrvLabel.setTextColor(Color.parseColor("#888888"));
            } else {
                hrvLabel.setText("");
            }
            topRow.addView(hrvLabel);
            hrvViewsByAddress.put(address, hrvLabel);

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
            hrViewsByAddress.put(address, hrView);

            ZoneIndicatorView zoneBar = new ZoneIndicatorView(this);
            LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            barParams.topMargin = dpToPx(this, 8);
            zoneBar.setLayoutParams(barParams);
            devLayout.addView(zoneBar);
            zoneBarsByAddress.put(address, zoneBar);

            selectedDevicesContainer.addView(devLayout);

            if (!bleManager.isConnected(address)) {
                bleManager.connectToDevice(displayName, address);
            }
        }

        stopScanIfAllConnected();
    }

    private void showAscentThresholdsDialog() {
        android.hardware.SensorManager sm = (android.hardware.SensorManager) getSystemService(SENSOR_SERVICE);
        boolean hasBarometer = sm != null && sm.getDefaultSensor(android.hardware.Sensor.TYPE_PRESSURE) != null;

        final Integer[] gpsValues  = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 12, 15, 20, 25, 30};
        final Integer[] baroValues = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10};

        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(32, 16, 32, 16);

        // GPS threshold
        TextView gpsLabel = new TextView(this);
        gpsLabel.setText("GPS dead‑band (metres)");
        layout.addView(gpsLabel);

        Spinner gpsSpinner = new Spinner(this);
        ArrayAdapter<Integer> gpsAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, gpsValues);
        gpsAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        gpsSpinner.setAdapter(gpsAdapter);

        int currentGps = (int) Math.round(settingsManager.getAscentGpsThreshold());
        int gpsIndex = Arrays.asList(gpsValues).indexOf(currentGps);
        if (gpsIndex < 0) gpsIndex = 9;   // default 10 m
        gpsSpinner.setSelection(gpsIndex);
        layout.addView(gpsSpinner);

        // Barometric threshold (only if sensor present)
        final Spinner baroSpinner;
        if (hasBarometer) {
            TextView baroLabel = new TextView(this);
            baroLabel.setText("Barometric dead‑band (metres)");
            layout.addView(baroLabel);

            baroSpinner = new Spinner(this);
            ArrayAdapter<Integer> baroAdapter = new ArrayAdapter<>(this,
                    android.R.layout.simple_spinner_item, baroValues);
            baroAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            baroSpinner.setAdapter(baroAdapter);

            int currentBaro = (int) Math.round(settingsManager.getAscentBaroThreshold());
            int baroIndex = Arrays.asList(baroValues).indexOf(currentBaro);
            if (baroIndex < 0) baroIndex = 2;   // default 3 m
            baroSpinner.setSelection(baroIndex);
            layout.addView(baroSpinner);
        } else {
            baroSpinner = null;
        }

        // "Default" button inside the layout – resets spinners without closing dialog
        Button btnDefault = new Button(this);
        btnDefault.setText("Default");
        btnDefault.setOnClickListener(v -> {
            gpsSpinner.setSelection(9);   // 10 m
            if (baroSpinner != null) {
                baroSpinner.setSelection(2);   // 3 m
            }
        });
        layout.addView(btnDefault);

        builder.setTitle("Ascent dead‑band thresholds")
                .setView(layout)
                .setPositiveButton("Save", (dialog, which) -> {
                    int selectedGps = (int) gpsSpinner.getSelectedItem();
                    settingsManager.setAscentGpsThreshold(selectedGps);

                    if (baroSpinner != null) {
                        int selectedBaro = (int) baroSpinner.getSelectedItem();
                        settingsManager.setAscentBaroThreshold(selectedBaro);
                    }
                    Toast.makeText(RecordingActivity.this, "Ascent thresholds updated", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void stopScanIfAllConnected() {
        if (bleManager == null) return;
        boolean allConnected = true;
        for (String deviceName : selectedDeviceNames) {
            String address = null;
            for (DiscoveredDevice d : discoveredDevices.values()) {
                if (d.name.equals(deviceName)) {
                    address = d.address;
                    break;
                }
            }
            if (address == null) {
                for (RecordingRepository.DeviceInfo info : recordingRepository.getDevicesForUser(currentUserId)) {
                    if (info.advertisingName.equals(deviceName) && info.lastBleAddress != null) {
                        address = info.lastBleAddress;
                        break;
                    }
                }
            }
            if (address == null || !bleManager.isConnected(address)) {
                allConnected = false;
                break;
            }
        }
        if (allConnected && bleManager.isScanning()) {
            AppLogger.d(TAG, "All selected devices connected, stopping BLE scan");
            bleManager.stopDiscovery();
        }
    }

    private void updateSelectButtonText() {
        int count = selectedDeviceNames.size();
        btnSelectDevices.setText(count == 0 ? "Select heart rate device(s)" : count + " device" + (count > 1 ? "s" : "") + " selected");
    }

    // ========== Recording Flow ==========
    private void onStartRecording() {
        if (!isServiceBound || RecordingService.isRunning()) return;

        bleManager.stopDiscovery();

        List<RecordingRepository.DeviceInfo> selectedDevicesList = new ArrayList<>();
        for (String deviceName : selectedDeviceNames) {
            String bleAddress = null;
            for (DiscoveredDevice dev : discoveredDevices.values()) {
                if (dev.name.equals(deviceName)) {
                    bleAddress = dev.address;
                    break;
                }
            }
            if (bleAddress == null) {
                for (RecordingRepository.DeviceInfo info : recordingRepository.getDevicesForUser(currentUserId)) {
                    if (info.advertisingName.equals(deviceName)) {
                        bleAddress = info.lastBleAddress;
                        break;
                    }
                }
            }
            if (bleAddress != null) {
                long deviceId = recordingRepository.getOrCreateDeviceId(currentUserId, deviceName, bleAddress, null, null, null, null);
                if (deviceId != -1) {
                    RecordingRepository.DeviceInfo info = new RecordingRepository.DeviceInfo();
                    info.deviceId = deviceId;
                    info.advertisingName = deviceName;
                    info.lastBleAddress = bleAddress;
                    selectedDevicesList.add(info);
                    bleManager.connectToDevice(deviceName, bleAddress);
                }
            }
        }

        recordingService.setSelectedDevices(selectedDevicesList);

        // Apply fixed barometer offset from calibration
        Double offset = altitudeCalibrator.getOffset();
        if (offset == null) offset = 0.0;
        recordingService.setBarometerOffset(offset);
        tvAltitudeIcon.setVisibility(View.GONE);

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
        AppLogger.i(TAG, "Recording started by user");
    }

    private void onPauseRecording() {
        if (!isServiceBound) return;
        startService(new Intent(RecordingService.ACTION_PAUSE, null, this, RecordingService.class));
        isPaused = true;
        updateRecordingButtonState(RecordingState.PAUSED);
        AppLogger.i(TAG, "Recording paused by user");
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
        AppLogger.i(TAG, "Recording saved by user");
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
        AppLogger.i(TAG, "Recording discarded by user");
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (!isFinishing()) refreshDeviceViewsAndConnections();
        }, 1500);
    }

    private void resetToIdleState() {
        isRecording = false;
        isPaused = false;
        updateRecordingButtonState(RecordingState.IDLE);
        btnSelectDevices.setEnabled(true);

        speedText.setText("0.0 km/h");
        distanceText.setText("0.00 km");
        altitudeText.setText("--- m");
        elapsedText.setText("00:00:00");
        gpsStatusText.setText("Searching...");

        if (recordingService != null) recordingService.startGpsPreview();
        startGpsPreviewUpdates();

        if (bleManager != null) bleManager.startDiscovery();
    }

    // ========== Remaining Existing Methods ==========
    private void onStartPauseResume() {
        if (!isRecording) {
            onStartRecording();
        } else if (isPaused) {
            onResumeRecording();
        } else {
            onPauseRecording();
        }
    }

    private float getCurrentTrimpThreshold() {
        int activeMethod = settingsManager.getTrimpMethod();
        return settingsManager.getTrimpThresholdBpm(activeMethod);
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

    private void onRecordingServiceAlreadyRunning() {
        stopGpsPreviewUpdates();

        List<RecordingRepository.DeviceInfo> devices = recordingService.getSelectedDevices();
        selectedDeviceNames.clear();
        for (RecordingRepository.DeviceInfo dev : devices) {
            selectedDeviceNames.add(dev.advertisingName);
            if (dev.lastBleAddress != null) {
                discoveredDevices.put(dev.lastBleAddress, new DiscoveredDevice(dev.advertisingName, dev.lastBleAddress, 0));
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
                                // Use barometric altitude for calibration
                                double baroAlt = recordingService.getBarometricAltitude();
                                if (baroAlt > 0 && loc.hasAccuracy()) {
                                    altitudeCalibrator.addSample(loc.getAltitude(), baroAlt, loc.getAccuracy());
                                    // Update icon visibility
                                    runOnUiThread(() -> {
                                        tvAltitudeIcon.setVisibility(altitudeCalibrator.isCalibrated() ? View.GONE : View.VISIBLE);
                                    });
                                }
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

    private void handlePostBind() {
        if (hasBlePermissions()) {
            try {
                AppLogger.d(TAG, "handlePostBind: starting BLE discovery");
                bleManager.startDiscovery();
            } catch (SecurityException e) {
                AppLogger.w(TAG, "Cannot start BLE discovery: " + e.getMessage());
            }
        } else {
            AppLogger.w(TAG, "handlePostBind: missing BLE permissions");
        }
        loadSelectedDevicesAndPrune();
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

    private void bindToService() {
        Intent intent = new Intent(this, RecordingService.class);
        bindService(intent, connection, Context.BIND_AUTO_CREATE);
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
        AppLogger.i(TAG, "Recording paused by user");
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
        AppLogger.i(TAG, "Resumed by user");
    }

    private void saveSelectedDevices() {
        org.json.JSONArray arr = new org.json.JSONArray();
        for (String name : selectedDeviceNames) arr.put(name);
        settingsManager.setStringSetting("selected_device_names", arr.toString());

        for (String deviceName : selectedDeviceNames) {
            String bleAddress = null;
            for (DiscoveredDevice dev : discoveredDevices.values()) {
                if (dev.name.equals(deviceName)) {
                    bleAddress = dev.address;
                    break;
                }
            }
            if (bleAddress != null) {
                recordingRepository.getOrCreateDeviceId(currentUserId, deviceName, bleAddress, null, null, null, null);
            }
        }
        AppLogger.i(TAG, "Saved device selection: " + selectedDeviceNames);
    }

    private void clearDisconnectedDevices() {
        refreshDeviceViewsAndConnections();
        updateSelectButtonText();
        if (currentDeviceDialog != null && currentDeviceDialog.isShowing()) {
            currentDeviceDialog.dismiss();
            showDeviceSelectionDialog();
        }
        Toast.makeText(this, "Device list refreshed", Toast.LENGTH_SHORT).show();
    }

    private void loadSelectedDevicesAndPrune() {
        String savedNamesJson = settingsManager.getStringSetting("selected_device_names", "[]");
        selectedDeviceNames.clear();
        try {
            org.json.JSONArray arr = new org.json.JSONArray(savedNamesJson);
            for (int i = 0; i < arr.length(); i++) {
                selectedDeviceNames.add(arr.getString(i));
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error loading selected device names", e);
        }

        for (String deviceName : selectedDeviceNames) {
            for (RecordingRepository.DeviceInfo info : recordingRepository.getDevicesForUser(currentUserId)) {
                if (info.advertisingName.equals(deviceName) && info.lastBleAddress != null) {
                    discoveredDevices.put(info.lastBleAddress, new DiscoveredDevice(deviceName, info.lastBleAddress, 0));
                    break;
                }
            }
        }

        refreshDeviceViewsAndConnections();
        updateSelectButtonText();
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

    private void performRecalibration() {
        AlertDialog progressDialog = new AlertDialog.Builder(this)
                .setTitle("Recalibrating altitude")
                .setMessage("Collecting GPS/barometer samples...")
                .setCancelable(false)
                .create();
        progressDialog.show();

        new Thread(() -> {
            List<Double> offsets = new ArrayList<>();
            long startTime = System.currentTimeMillis();
            long timeoutMs = 5000;
            int targetSamples = 5;

            while (System.currentTimeMillis() - startTime < timeoutMs && offsets.size() < targetSamples) {
                if (recordingService != null) {
                    Location loc = recordingService.getLastGpsLocation();
                    double baroAlt = recordingService.getBarometricAltitude();
                    if (loc != null && loc.hasAccuracy() && baroAlt > 0) {
                        int threshold = settingsManager.getRecordingGpsAccuracyThreshold();
                        if (threshold == 0 || loc.getAccuracy() <= threshold) {
                            double offset = loc.getAltitude() - baroAlt;
                            offsets.add(offset);
                            AppLogger.d(TAG, "Recalibration sample " + offsets.size() + ": offset=" + offset);
                        }
                    }
                }
                try { Thread.sleep(500); } catch (InterruptedException e) { break; }
            }

            runOnUiThread(() -> {
                progressDialog.dismiss();
                if (offsets.size() >= 3) {
                    Collections.sort(offsets);
                    double medianOffset = offsets.get(offsets.size() / 2);
                    recordingService.setBarometerOffset(medianOffset);
                    altitudeCalibrator.setCalibratedOffset(medianOffset); // NEW: mark as calibrated
                    Toast.makeText(RecordingActivity.this, "Altitude recalibrated", Toast.LENGTH_SHORT).show();
                    AppLogger.i(TAG, "Recalibration completed with " + offsets.size() + " samples, median offset=" + medianOffset);
                } else {
                    Toast.makeText(RecordingActivity.this, "Recalibration failed – insufficient GPS/barometer data", Toast.LENGTH_LONG).show();
                }
            });
        }).start();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        AppLogger.d(TAG, "onDestroy");

        // Cancel delayed UI refreshes to prevent crashes if activity finishes
        if (delayedRefreshRunnable1 != null) {
            uiHandler.removeCallbacks(delayedRefreshRunnable1);
        }
        if (delayedRefreshRunnable2 != null) {
            uiHandler.removeCallbacks(delayedRefreshRunnable2);
        }

        if (isServiceBound) {
            if (!RecordingService.isRunning()) recordingService.stopGpsPreview();
            if (recordingService != null) {
                recordingService.removeListener(this);
            }
            unbindService(connection);
            isServiceBound = false;
        }
        uiHandler.removeCallbacks(uiUpdateRunnable);
        stopGpsPreviewUpdates();

        // Remove listeners to avoid leaks
        if (bleManager != null) {
            bleManager.setDeviceDiscoveryListener(null);
            bleManager.setHeartRateListener(null);
            bleManager.setBatteryListener(null);
            bleManager.setHeartRateVariabilityListener(null);
            bleManager.setBondStateListener(null);
            bleManager.setDeviceInfoListener(null);
        }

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

    private void showSharingSettingsDialog() {
        SettingsManager sm = ((PaiesqueApplication) getApplication()).getDataManager().getSettingsManager();
        Context ctx = this;

        LinearLayout layout = new LinearLayout(ctx);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(32, 24, 32, 24);

        // Enable/disable master switch
        CheckBox cbEnabled = new CheckBox(ctx);
        cbEnabled.setText("Enable sharing");
        cbEnabled.setChecked(sm.getBooleanSetting(AppConstants.Settings.KEY_SHARING_ENABLED, false));
        layout.addView(cbEnabled);

        // User name
        TextView tvUser = new TextView(ctx);
        tvUser.setText("Your display name");
        layout.addView(tvUser);
        EditText etUser = new EditText(ctx);
        etUser.setText(sm.getStringSetting(AppConstants.Settings.KEY_SHARING_USER_NAME, ""));
        etUser.setEnabled(cbEnabled.isChecked());
        layout.addView(etUser);

        // Group name
        TextView tvGroup = new TextView(ctx);
        tvGroup.setText("Group name (empty = no group)");
        layout.addView(tvGroup);
        EditText etGroup = new EditText(ctx);
        etGroup.setText(sm.getStringSetting(AppConstants.Settings.KEY_SHARING_GROUP_NAME, ""));
        etGroup.setEnabled(cbEnabled.isChecked());
        layout.addView(etGroup);

        // Server URL
        TextView tvUrl = new TextView(ctx);
        tvUrl.setText("Server URL");
        layout.addView(tvUrl);
        EditText etUrl = new EditText(ctx);
        etUrl.setText(sm.getStringSetting(AppConstants.Settings.KEY_SHARING_SERVER_URL, ""));
        etUrl.setEnabled(cbEnabled.isChecked());
        layout.addView(etUrl);

        // API key
        TextView tvKey = new TextView(ctx);
        tvKey.setText("API key");
        layout.addView(tvKey);
        EditText etKey = new EditText(ctx);
        etKey.setText(sm.getStringSetting(AppConstants.Settings.KEY_SHARING_API_KEY, ""));
        etKey.setEnabled(cbEnabled.isChecked());
        layout.addView(etKey);

        // Interval spinner
        TextView tvInterval = new TextView(ctx);
        tvInterval.setText("Status update interval");
        layout.addView(tvInterval);
        final Spinner spinner = new Spinner(ctx);
        final int[] intervals = {10, 30, 60, 300, 600, 1800, 3600};
        String[] labels = {"10 s", "30 s", "1 min", "5 min", "10 min", "30 min", "60 min"};
        int current = sm.getIntSetting(AppConstants.Settings.KEY_SHARING_INTERVAL, 60);
        int selectedIndex = 0;
        for (int i = 0; i < intervals.length; i++) {
            if (intervals[i] == current) {
                selectedIndex = i;
                break;
            }
        }
        ArrayAdapter<String> adapter = new ArrayAdapter<>(ctx, android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        spinner.setSelection(selectedIndex);
        spinner.setEnabled(cbEnabled.isChecked());
        layout.addView(spinner);

        // New identity button
        Button btnNewIdentity = new Button(ctx);
        btnNewIdentity.setText("New identity");
        layout.addView(btnNewIdentity);

        // Toggle all other controls when the master switch changes
        cbEnabled.setOnCheckedChangeListener((buttonView, isChecked) -> {
            etUser.setEnabled(isChecked);
            etGroup.setEnabled(isChecked);
            etUrl.setEnabled(isChecked);
            etKey.setEnabled(isChecked);
            spinner.setEnabled(isChecked);
        });

        AlertDialog.Builder builder = new AlertDialog.Builder(ctx)
                .setTitle("Sharing Settings")
                .setView(layout)
                .setPositiveButton("Save", (d, which) -> {
                    boolean enabled = cbEnabled.isChecked();
                    sm.setBooleanSetting(AppConstants.Settings.KEY_SHARING_ENABLED, enabled);
                    sm.setStringSetting(AppConstants.Settings.KEY_SHARING_USER_NAME, etUser.getText().toString().trim());
                    sm.setStringSetting(AppConstants.Settings.KEY_SHARING_GROUP_NAME, etGroup.getText().toString().trim());
                    sm.setStringSetting(AppConstants.Settings.KEY_SHARING_SERVER_URL, etUrl.getText().toString().trim());
                    sm.setStringSetting(AppConstants.Settings.KEY_SHARING_API_KEY, etKey.getText().toString().trim());
                    int newInterval = intervals[spinner.getSelectedItemPosition()];
                    sm.setIntSetting(AppConstants.Settings.KEY_SHARING_INTERVAL, newInterval);

                    SharingManager.getInstance(ctx).setEnabled(enabled);
                    if (enabled) {
                        Toast.makeText(ctx, "Sharing enabled", Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(ctx, "Sharing disabled", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancel", null);

        AlertDialog dialog = builder.create();

        // New identity action – must be set after dialog creation to reference it
        btnNewIdentity.setOnClickListener(v -> {
            new AlertDialog.Builder(ctx)
                    .setTitle("Generate new identity?")
                    .setMessage("This will change your user UUID. All local and shared recordings on this device will be deleted, and you will appear as a new user in your groups.")
                    .setPositiveButton("Generate", (d2, w2) -> {
                        String newUuid = ((PaiesqueApplication) getApplication()).getDataManager().regenerateUserUuid();
                        Toast.makeText(ctx, "New identity generated", Toast.LENGTH_SHORT).show();
                        dialog.dismiss();
                        showSharingSettingsDialog(); // reopen to reflect changes
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        });

        dialog.show();
    }
}