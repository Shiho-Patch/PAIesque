package org.ojrandom.paiesque.analysis;

import android.Manifest;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Color;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.util.Pair;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import android.content.ServiceConnection;
import android.os.IBinder;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.documentfile.provider.DocumentFile;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;

import org.json.JSONArray;
import org.json.JSONObject;
import org.maplibre.android.maps.MapView;
import org.maplibre.android.offline.OfflineManager;
import org.maplibre.android.offline.OfflineRegion;
import org.ojrandom.paiesque.PaiesqueApplication;
import org.ojrandom.paiesque.R;
import org.ojrandom.paiesque.calculation.trimp.TrimpCalculator;
import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.data.models.HRPoint;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.managers.DataManager;
import org.ojrandom.paiesque.managers.SettingsManager;
import org.ojrandom.paiesque.recording.DeviceRegistry;
import org.ojrandom.paiesque.recording.PaiesqueDevice;
import org.ojrandom.paiesque.recording.RecordingActivity;
import org.ojrandom.paiesque.recording.RecordingRepository;
import org.ojrandom.paiesque.recording.RecordingService;

import java.io.File;
import java.io.FileInputStream;
import java.text.SimpleDateFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import javax.annotation.Nullable;

public class AnalysisActivity extends AppCompatActivity
        implements MapSettingsDialogFragment.MapSettingsListener, LiveRecordingManager.LiveRecordingListener,
        RangeCalendarDialog.DateRangeListener {

    private static final String TAG = "AnalysisActivity";
    private static final String PREFS_KEY_FOLDER_URI = "analysis_folder_uri";

    private MapHelper mapHelper;
    private SessionChartView chartView;
    private TrimpSummaryCard trimpCard;
    private View loadingCard;
    private TextView loadingText;

    private SettingsManager settingsManager;
    private DataManager dataManager;
    private int activeTrimpMethod;

    private Uri folderUri;
    private boolean offlineScanComplete = false;
    private String selectedTileServerName;

    private BroadcastReceiver downloadCompleteReceiver;

    private List<TileServerConfig> allTileServers;
    private RecordingRepository recordingRepository;

    private Spinner deviceSpinner;
    private Button dateRangeButton;
    private TextView liveHrText;

    private final java.util.concurrent.ExecutorService trimpExecutor =
            java.util.concurrent.Executors.newSingleThreadExecutor();

    private List<RecordSample> lastLoadedSamples;

    private double lastAvgHr;
    private int lastMaxHr;
    private float lastDistanceKm;
    private float lastAvgSpeedKmh;
    private float lastAscentM;

    private enum Mode { LIVE, HISTORY }
    private Mode currentMode = Mode.HISTORY;
    private LiveRecordingManager liveManager;

    private DeviceRegistry deviceRegistry;
    private UUID selectedDeviceUuid = null;
    private List<PaiesqueDevice> availableDevices = new ArrayList<>();

    private LocalDate startDate;
    private LocalDate endDate;

    private PaiesqueDevice selectedDevice = null;
    private boolean isLiveModeActive = false;
    private long currentUserId = 1; // Will be derived from user UUID

    private android.location.LocationListener offlineLocationListener;

    private Set<LocalDate> currentDatesWithData = new HashSet<>();
    // Add to the fields of AnalysisActivity
    private RecordingService recordingService;
    private boolean isServiceBound = false;

    private final ServiceConnection serviceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            RecordingService.LocalBinder binder = (RecordingService.LocalBinder) service;
            recordingService = binder.getService();
            isServiceBound = true;
            recordingService.addListener(recordingStateListener);
            // If recording is already running, switch to live mode now
            if (recordingService.isRecording() && !isLiveModeActive) {
                startLiveMode();
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            isServiceBound = false;
            recordingService = null;
        }
    };

    private final RecordingService.RecordingListener recordingStateListener = new RecordingService.RecordingListener() {
        @Override
        public void onRecordingStateChanged(boolean isRecording, boolean isPaused) {
            runOnUiThread(() -> {
                if (isRecording && !isLiveModeActive) {
                    startLiveMode();
                } else if (!isRecording && isLiveModeActive) {
                    stopLiveMode();
                    loadSessionsForCurrentDeviceAndRange();
                }
            });
        }

        @Override public void onHeartRateUpdate(String address, int heartRate) { /* not needed */ }
        @Override public void onSampleAdded(RecordSample sample) { /* not needed */ }
        @Override public void onConnectedDevicesChanged(List<PaiesqueDevice> devices) { /* not needed */ }
    };

    private final ActivityResultLauncher<Intent> folderPickerLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                    Uri treeUri = result.getData().getData();
                    if (treeUri != null) {
                        try {
                            getContentResolver().takePersistableUriPermission(treeUri,
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            getPreferences(MODE_PRIVATE).edit().putString(PREFS_KEY_FOLDER_URI, treeUri.toString()).apply();
                            folderUri = treeUri;
                            if (isFolderAccessible(folderUri)) {
                                if (!isLiveModeActive) {
                                    loadDevicesFromRepository();
                                } else {
                                    AppLogger.d(TAG, "Folder selected but live mode active – skipping");
                                }
                            } else {
                                Toast.makeText(this, "Selected folder is not accessible", Toast.LENGTH_LONG).show();
                            }
                        } catch (Exception e) {
                            AppLogger.e(TAG, "Error saving folder permission", e);
                            Toast.makeText(this, "Failed to save folder permission", Toast.LENGTH_LONG).show();
                        }
                    }
                } else {
                    Toast.makeText(this, "Please grant folder access to see your recordings", Toast.LENGTH_LONG).show();
                }
            });

    private final ActivityResultLauncher<String[]> importMapLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenMultipleDocuments(),
                    uris -> {
                        if (uris != null) {
                            for (Uri uri : uris) {
                                mapHelper.importMapFile(uri);
                            }
                            showMapSettingsDialog();
                        }
                    });

    @Override
    protected void onStart() {
        super.onStart();
        if (!isServiceBound) {
            Intent intent = new Intent(this, RecordingService.class);
            bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE);
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (isServiceBound) {
            if (recordingService != null) {
                recordingService.removeListener(recordingStateListener);
            }
            unbindService(serviceConnection);
            isServiceBound = false;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_analysis);
        setSupportActionBar(findViewById(R.id.toolbar));
        if (getSupportActionBar() != null) getSupportActionBar().setTitle(null);

        dataManager = ((PaiesqueApplication) getApplication()).getDataManager();
        settingsManager = dataManager.getSettingsManager();
        deviceRegistry = DeviceRegistry.getInstance(this);
        recordingRepository = dataManager.getRecordingRepository();
        activeTrimpMethod = settingsManager.getTrimpMethod();

        currentUserId = recordingRepository.getOrCreateUserId(dataManager.getUserUuid());

        if (settingsManager.getManualHrmax() <= 0) {
            settingsManager.setManualHrmax(180);
        }
        if (settingsManager.getManualRHR() <= 0) {
            settingsManager.setManualRHR(60);
        }

        chartView = findViewById(R.id.chart_view);
        restoreChartMetrics();

        chartView.setCursorChangeListener(offset -> {
            if (mapHelper != null) mapHelper.updateMarkerToTime(offset);
        });

        chartView.setOnVisibleRangeChangedListener((startMs, endMs) -> {
            if (lastLoadedSamples == null || lastLoadedSamples.isEmpty()) {
                runOnUiThread(() -> trimpCard.updateForRange(0, 0, 0, 0, activeTrimpMethod, 0, 0, 0));
                return;
            }
            List<RecordSample> visibleSamples = new ArrayList<>();
            for (RecordSample s : lastLoadedSamples) {
                if (s.timestampUtcMillis >= startMs && s.timestampUtcMillis <= endMs) {
                    visibleSamples.add(s);
                }
            }
            calculateTrimpForRange(visibleSamples, startMs, endMs);
        });

        MapView onlineMapView = findViewById(R.id.map_view);
        org.mapsforge.map.android.view.MapView offlineMapView = findViewById(R.id.map_view_offline);
        mapHelper = new MapHelper(this, onlineMapView, offlineMapView, !isNetworkAvailable());
        mapHelper.setOfflineScanListener(num -> runOnUiThread(() -> offlineScanComplete = true));

        OfflineManager.getInstance(this).listOfflineRegions(new OfflineManager.ListOfflineRegionsCallback() {
            @Override public void onList(OfflineRegion[] offlineRegions) { }
            @Override public void onError(String error) { }
        });

        trimpCard = findViewById(R.id.trimp_card);
        trimpCard.setVisibility(settingsManager.getAnalysisShowTrimp() ? View.VISIBLE : View.GONE);

        loadingCard = findViewById(R.id.loading_card);
        loadingText = findViewById(R.id.loading_text);

        deviceSpinner = findViewById(R.id.device_spinner);
        dateRangeButton = findViewById(R.id.date_range_button);
        liveHrText = findViewById(R.id.live_hr_text);

        allTileServers = TileServerConfig.load(settingsManager);
        selectedTileServerName = settingsManager.getStringSetting(
                AppConstants.Settings.KEY_ANALYSIS_TILE_SERVER,
                allTileServers.isEmpty() ? "OpenStreetMap Standard" : allTileServers.get(0).name);
        applyTileServer(selectedTileServerName);

        registerDownloadReceiver();

        dateRangeButton.setOnClickListener(v -> showRangeCalendarDialog());

        deviceSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (position >= 0 && position < availableDevices.size()) {
                    PaiesqueDevice newDevice = availableDevices.get(position);
                    if (selectedDevice == null || !selectedDevice.getUuid().equals(newDevice.getUuid())) {
                        selectedDevice = newDevice;
                        selectedDeviceUuid = newDevice.getUuid();
                        settingsManager.setStringSetting(AppConstants.Settings.KEY_ANALYSIS_LAST_DEVICE, selectedDeviceUuid.toString());
                        if (currentMode == Mode.LIVE) {
                            refreshLiveSamplesForDevice(selectedDevice);
                            if (liveManager != null) {
                                liveManager.setSelectedDevice(selectedDevice);
                            }
                            updateFilteredUI();
                        } else {
                            loadSessionsForCurrentDeviceAndRange();
                        }
                    }
                }
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });

        String savedDeviceUuid = settingsManager.getStringSetting(AppConstants.Settings.KEY_ANALYSIS_LAST_DEVICE, "");
        if (!savedDeviceUuid.isEmpty()) {
            selectedDeviceUuid = UUID.fromString(savedDeviceUuid);
        }

        long savedStart = settingsManager.getAnalysisStartMillis();
        long savedEnd   = settingsManager.getAnalysisEndMillis();
        if (savedStart > 0 && savedEnd > 0 && savedEnd >= savedStart) {
            startDate = LocalDate.ofInstant(Instant.ofEpochMilli(savedStart), ZoneId.systemDefault());
            endDate   = LocalDate.ofInstant(Instant.ofEpochMilli(savedEnd), ZoneId.systemDefault());
        } else {
            startDate = null;
            endDate = null;
        }
        updateDateButtonText();

        // ========== CRITICAL FIX: Check if recording is already running BEFORE loading history ==========
        if (RecordingService.isRunning()) {
            AppLogger.d(TAG, "onCreate: recording is already running, switching to live mode");
            startLiveMode();  // This will also call loadDevicesFromRepository() and set up live UI
        } else {
            // Only load history data if no recording is active
            loadCachedDataForLastDevice();

            String savedFolderUri = getPreferences(MODE_PRIVATE).getString(PREFS_KEY_FOLDER_URI, null);
            if (savedFolderUri != null) {
                folderUri = Uri.parse(savedFolderUri);
                if (isFolderAccessible(folderUri)) {
                    loadDevicesFromRepository();
                } else {
                    getPreferences(MODE_PRIVATE).edit().remove(PREFS_KEY_FOLDER_URI).apply();
                    folderUri = null;
                    showFolderPickerDialog();
                }
            } else {
                showFolderPickerDialog();
            }
        }
    }

    private void loadDevicesFromRepository() {
        // Query the devices table from recordings.db
        SQLiteDatabase db = recordingRepository.getPermanentDb();
        List<PaiesqueDevice> devicesFromDb = new ArrayList<>();
        String sql = "SELECT " + AppConstants.DevicesTable.DEVICE_UUID + ", " +
                AppConstants.DevicesTable.MANUFACTURER + ", " +
                AppConstants.DevicesTable.MODEL + ", " +
                AppConstants.DevicesTable.ADVERTISING_NAME + ", " +
                AppConstants.DevicesTable.SERIAL_NUMBER +
                " FROM " + AppConstants.DevicesTable.TABLE_NAME +
                " WHERE " + AppConstants.DevicesTable.DEVICE_ID + " IN (" +
                " SELECT DISTINCT " + AppConstants.RecordingColumns.DEVICE_ID +
                " FROM recording_samples" +
                ")";
        try (Cursor cursor = db.rawQuery(sql, null)) {
            while (cursor.moveToNext()) {
                String deviceUuidStr = cursor.getString(0);
                String manufacturer = cursor.getString(1);
                String model = cursor.getString(2);
                String advertisingName = cursor.getString(3);
                String serialNumber = cursor.getString(4);
                UUID deviceUuid;
                try {
                    deviceUuid = UUID.fromString(deviceUuidStr);
                } catch (IllegalArgumentException e) {
                    AppLogger.e(TAG, "Invalid UUID in devices table: " + deviceUuidStr, e);
                    continue;
                }
                // Try to get existing PaiesqueDevice from registry
                PaiesqueDevice device = deviceRegistry.getDeviceByUuid(deviceUuid);
                if (device == null) {
                    // Create a minimal device from database info and add to registry
                    device = new PaiesqueDevice(deviceUuid, null, advertisingName, manufacturer, model, null, null, 0, 0);
                    device.setSerialNumber(serialNumber);
                    deviceRegistry.addOrUpdate(device);
                    AppLogger.d(TAG, "Created new device from database: " + device.getDisplayName());
                }
                // Ensure dbId is set
                long dbId = recordingRepository.getOrCreateDeviceId(
                        deviceUuid.toString(),
                        manufacturer,
                        model,
                        advertisingName,
                        serialNumber
                );
                device.setDbId(dbId);
                devicesFromDb.add(device);
            }
        }

        if (devicesFromDb.isEmpty()) {
            runOnUiThread(() -> {
                deviceSpinner.setEnabled(false);
                Toast.makeText(this, "No devices found. Record a session first.", Toast.LENGTH_LONG).show();
            });
            return;
        }

        availableDevices = devicesFromDb;

        runOnUiThread(() -> {
            ArrayAdapter<PaiesqueDevice> adapter = new ArrayAdapter<PaiesqueDevice>(
                    AnalysisActivity.this,
                    android.R.layout.simple_spinner_item,
                    availableDevices) {
                @NonNull
                @Override
                public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
                    TextView view = (TextView) super.getView(position, convertView, parent);
                    PaiesqueDevice dev = getItem(position);
                    view.setText(dev.getDisplayName() + " (" + dev.getShortId() + ")");
                    return view;
                }

                @Override
                public View getDropDownView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
                    TextView view = (TextView) super.getDropDownView(position, convertView, parent);
                    PaiesqueDevice dev = getItem(position);
                    view.setText(dev.getDisplayName() + " (" + dev.getShortId() + ")");
                    return view;
                }
            };
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            deviceSpinner.setAdapter(adapter);
            deviceSpinner.setEnabled(true);

            int selectedIndex = -1;
            if (selectedDeviceUuid != null) {
                for (int i = 0; i < availableDevices.size(); i++) {
                    if (availableDevices.get(i).getUuid().equals(selectedDeviceUuid)) {
                        selectedIndex = i;
                        break;
                    }
                }
            }
            if (selectedIndex == -1 && !availableDevices.isEmpty()) {
                selectedIndex = 0;
                selectedDeviceUuid = availableDevices.get(0).getUuid();
                settingsManager.setStringSetting(AppConstants.Settings.KEY_ANALYSIS_LAST_DEVICE, selectedDeviceUuid.toString());
            }
            if (selectedIndex >= 0) {
                deviceSpinner.setSelection(selectedIndex);
                selectedDevice = availableDevices.get(selectedIndex);
                selectedDeviceUuid = selectedDevice.getUuid();

                // Set default date range to the most recent recording day
                if (startDate == null || endDate == null) {
                    long deviceId = selectedDevice.getDbId();
                    if (deviceId != -1) {
                        long latestTimestamp = recordingRepository.getLatestTimestampForDevice(deviceId);
                        if (latestTimestamp > 0) {
                            LocalDate latestDate = Instant.ofEpochMilli(latestTimestamp)
                                    .atZone(ZoneId.systemDefault()).toLocalDate();
                            startDate = latestDate;
                            endDate = latestDate;
                            saveDateRange(startDate, endDate);
                            updateDateButtonText();
                            AppLogger.d(TAG, "Set default date range to most recent recording: " + latestDate);
                        } else {
                            startDate = LocalDate.now();
                            endDate = LocalDate.now();
                        }
                    } else {
                        startDate = LocalDate.now();
                        endDate = LocalDate.now();
                    }
                }

                loadSessionsForCurrentDeviceAndRange();
            }
        });
    }

    private void loadCachedDataForLastDevice() {
        if (selectedDeviceUuid == null || startDate == null || endDate == null) {
            AppLogger.d(TAG, "loadCachedDataForLastDevice: missing device or date range");
            return;
        }
        PaiesqueDevice device = deviceRegistry.getDeviceByUuid(selectedDeviceUuid);
        if (device == null) {
            AppLogger.d(TAG, "loadCachedDataForLastDevice: device not found in registry");
            return;
        }
        // Ensure dbId is set
        UUID globalUuid = device.getUuid();
        if (globalUuid != null) {
            long dbId = recordingRepository.getOrCreateDeviceId(
                    globalUuid.toString(),
                    device.getManufacturer(),
                    device.getModel(),
                    device.getAdvertisingName(),
                    device.getSerialNumber()
            );
            device.setDbId(dbId);
        }
        if (device.getDbId() == -1) {
            AppLogger.e(TAG, "Cannot get dbId for device " + device.getDisplayName());
            return;
        }

        long startMillis = startDate.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
        long endMillis = endDate.atTime(23, 59, 59).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        settingsManager.setAnalysisStartMillis(startMillis);
        settingsManager.setAnalysisEndMillis(endMillis);

        if (mapHelper != null) {
            mapHelper.setCurrentRangeStartMillis(startMillis);
        }

        new Thread(() -> {
            List<RecordSample> samples = recordingRepository.getSamples(currentUserId, device.getDbId(), startMillis, endMillis);
            runOnUiThread(() -> {
                if (!samples.isEmpty()) {
                    lastLoadedSamples = samples;
                    mapHelper.plotSamples(samples, getZoneThresholds());
                    chartView.setSamples(samples, startMillis, endMillis);
                    chartView.setZoneThresholds(lowBoundary(), highBoundary());
                    chartView.invalidate();
                    mapHelper.goToStart();
                    calculateTrimpForRange(samples, startMillis, endMillis);
                }
            });
        }).start();
    }

    private void updateFilteredUI() {
        if (lastLoadedSamples == null || lastLoadedSamples.isEmpty()) {
            mapHelper.plotSamples(null, null);
            chartView.setSamples(null, 0, 0);
            trimpCard.updateForRange(0, 0, 0, 0, activeTrimpMethod, 0, 0, 0);
            return;
        }

        long targetDeviceId = selectedDevice != null ? selectedDevice.getDbId() : -1;
        if (targetDeviceId == -1) {
            AppLogger.w(TAG, "updateFilteredUI: selected device has no dbId");
            mapHelper.plotSamples(null, null);
            chartView.setSamples(null, 0, 0);
            trimpCard.updateForRange(0, 0, 0, 0, activeTrimpMethod, 0, 0, 0);
            return;
        }

        List<RecordSample> filtered = new ArrayList<>();
        for (RecordSample s : lastLoadedSamples) {
            if (s.deviceId == targetDeviceId) {
                filtered.add(s);
            }
        }

        AppLogger.d(TAG, "Filtered " + filtered.size() + " of " + lastLoadedSamples.size() + " samples for device " +
                (selectedDevice != null ? selectedDevice.getDisplayName() : "null") + " (dbId=" + targetDeviceId + ")");

        if (filtered.isEmpty()) {
            mapHelper.plotSamples(null, null);
            chartView.setSamples(null, 0, 0);
            trimpCard.updateForRange(0, 0, 0, 0, activeTrimpMethod, 0, 0, 0);
            return;
        }

        long startMs = filtered.get(0).timestampUtcMillis;
        long endMs = filtered.get(filtered.size() - 1).timestampUtcMillis;

        int[] thresholds = getZoneThresholds();
        if (currentMode == Mode.LIVE) {
            mapHelper.plotSamplesLive(filtered, thresholds);
        } else {
            mapHelper.plotSamples(filtered, thresholds);
        }
        chartView.setSamples(filtered, startMs, endMs);
        chartView.setZoneThresholds(lowBoundary(), highBoundary());
        chartView.invalidate();
        if (currentMode != Mode.LIVE) {
            mapHelper.goToStart();
        }
        calculateTrimpForRange(filtered, startMs, endMs);
    }

    private void restoreChartMetrics() {
        String m1 = settingsManager.getAnalysisMetric1();
        String m2 = settingsManager.getAnalysisMetric2();
        List<SessionChartView.Metric> restored = new ArrayList<>();
        try {
            if (m1 != null && !m1.isEmpty()) restored.add(SessionChartView.Metric.valueOf(m1));
        } catch (IllegalArgumentException ignored) {}
        try {
            if (m2 != null && !m2.isEmpty()) restored.add(SessionChartView.Metric.valueOf(m2));
        } catch (IllegalArgumentException ignored) {}
        if (restored.isEmpty()) {
            restored.add(SessionChartView.Metric.HR);
            restored.add(SessionChartView.Metric.SPEED);
        }
        chartView.setActiveMetrics(restored);
    }

    private boolean isFolderAccessible(Uri treeUri) {
        if (treeUri == null) return false;
        try {
            DocumentFile doc = DocumentFile.fromTreeUri(this, treeUri);
            if (doc == null || !doc.exists() || !doc.canRead()) return false;
            DocumentFile[] children = doc.listFiles();
            return children != null;
        } catch (Exception e) {
            AppLogger.e(TAG, "isFolderAccessible failed", e);
            return false;
        }
    }

    private void showFolderPickerDialog() {
        new AlertDialog.Builder(this)
                .setTitle("Grant folder access")
                .setMessage("To access offline maps, please select the folder where your .map files are stored.\n\nThis is optional.")
                .setPositiveButton("Select folder", (d, w) -> {
                    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    folderPickerLauncher.launch(intent);
                })
                .setNegativeButton("Skip", (d, w) -> {})
                .setCancelable(true)
                .show();
    }

    private void loadSessionsForCurrentDeviceAndRange() {
        if (isLiveModeActive) {
            AppLogger.d(TAG, "loadSessionsForCurrentDeviceAndRange: skipped because live mode is active");
            return;
        }
        if (selectedDevice == null || startDate == null || endDate == null) {
            AppLogger.d(TAG, "loadSessionsForCurrentDeviceAndRange: missing device or date range");
            return;
        }

        long deviceId = getSelectedDeviceId();
        if (deviceId == -1) {
            runOnUiThread(() -> {
                loadingCard.setVisibility(View.GONE);
                Toast.makeText(AnalysisActivity.this, "Device ID not available", Toast.LENGTH_SHORT).show();
            });
            return;
        }

        long startMillis = startDate.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
        long endMillis = endDate.atTime(23, 59, 59).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        settingsManager.setAnalysisStartMillis(startMillis);
        settingsManager.setAnalysisEndMillis(endMillis);

        if (mapHelper != null) {
            mapHelper.setCurrentRangeStartMillis(startMillis);
        }

        loadingCard.setVisibility(View.VISIBLE);
        loadingText.setText("Loading sessions...");

        new Thread(() -> {
            List<RecordSample> samples = recordingRepository.getSamples(currentUserId, deviceId, startMillis, endMillis);

            runOnUiThread(() -> {
                loadingCard.setVisibility(View.GONE);
                if (samples == null || samples.isEmpty()) {
                    Toast.makeText(AnalysisActivity.this, "No samples for this filter", Toast.LENGTH_SHORT).show();
                    lastLoadedSamples = null;
                    mapHelper.plotSamples(null, null);
                    chartView.setSamples(null, 0, 0);
                    trimpCard.updateForRange(0, 0, 0, 0, activeTrimpMethod, 0, 0, 0);
                    currentDatesWithData.clear();
                    return;
                }

                AppLogger.d(TAG, "Found " + samples.size() + " samples");
                lastLoadedSamples = samples;

                // Plot samples on map
                mapHelper.plotSamples(samples, getZoneThresholds());

                // Zoom offline map after layout (online map zooms automatically inside plotSamples)
                mapHelper.scheduleZoomToTrackWhenReady();

                chartView.setSamples(samples, startMillis, endMillis);
                chartView.setZoneThresholds(lowBoundary(), highBoundary());
                chartView.invalidate();
                mapHelper.goToStart();

                // Update date set for calendar
                currentDatesWithData.clear();
                for (RecordSample s : samples) {
                    LocalDate date = Instant.ofEpochMilli(s.timestampUtcMillis)
                            .atZone(ZoneId.systemDefault()).toLocalDate();
                    currentDatesWithData.add(date);
                }
                AppLogger.d(TAG, "Dates with data: " + currentDatesWithData.size());

                // Recalculate TRIMP summary for the visible range
                calculateTrimpForRange(samples, startMillis, endMillis);
            });
        }).start();
    }

    private void refreshLiveSamplesForDevice(PaiesqueDevice device) {
        if (liveManager != null && device != null) {
            liveManager.setSelectedDevice(device);
        }
    }

    private void showRangeCalendarDialog() {
        if (selectedDeviceUuid == null) {
            Toast.makeText(this, "No device selected", Toast.LENGTH_SHORT).show();
            return;
        }

        ProgressBar progressBar = new ProgressBar(this);
        AlertDialog loadingDialog = new AlertDialog.Builder(this)
                .setTitle("Loading dates...")
                .setView(progressBar)
                .setCancelable(false)
                .create();
        loadingDialog.show();

        new Thread(() -> {
            long deviceId = -1;
            if (selectedDevice != null) {
                UUID globalUuid = selectedDevice.getUuid();
                if (globalUuid != null) {
                    deviceId = recordingRepository.getOrCreateDeviceId(
                            globalUuid.toString(),
                            selectedDevice.getManufacturer(),
                            selectedDevice.getModel(),
                            selectedDevice.getAdvertisingName(),
                            selectedDevice.getSerialNumber()
                    );
                }
            }
            if (deviceId == -1) {
                runOnUiThread(() -> {
                    loadingDialog.dismiss();
                    Toast.makeText(this, "Cannot identify device", Toast.LENGTH_SHORT).show();
                });
                return;
            }

            List<LocalDate> dates = recordingRepository.getDistinctDatesForUserAndDevice(currentUserId, deviceId);
            Set<LocalDate> dateSet = new HashSet<>(dates);
            runOnUiThread(() -> {
                loadingDialog.dismiss();
                currentDatesWithData = dateSet;
                AppLogger.d(TAG, "showRangeCalendarDialog: queried " + dateSet.size() + " dates from database");
                RangeCalendarDialog dialog = RangeCalendarDialog.newInstance(startDate, endDate, dateSet);
                dialog.setDateRangeListener(this);
                dialog.show(getSupportFragmentManager(), "RangeCalendarDialog");
            });
        }).start();
    }

    private long getSelectedDeviceId() {
        return selectedDevice != null ? selectedDevice.getDbId() : -1;
    }

    @Override
    public void onDateRangeSelected(LocalDate newStart, LocalDate newEnd) {
        if (newStart == null || newEnd == null) return;
        startDate = newStart;
        endDate = newEnd;
        saveDateRange(startDate, endDate);
        updateDateButtonText();
        loadSessionsForCurrentDeviceAndRange();
    }

    private void saveDateRange(LocalDate start, LocalDate end) {
        long startMillis = start.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
        long endMillis = end.atTime(23, 59, 59).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        settingsManager.setAnalysisStartMillis(startMillis);
        settingsManager.setAnalysisEndMillis(endMillis);
    }

    private void updateDateButtonText() {
        if (startDate == null || endDate == null) {
            dateRangeButton.setText("today");
            return;
        }
        SimpleDateFormat dayMonthFormat = new SimpleDateFormat("dd.MM", Locale.getDefault());
        String startStr = dayMonthFormat.format(Date.from(startDate.atStartOfDay(ZoneId.systemDefault()).toInstant()));
        String endStr = dayMonthFormat.format(Date.from(endDate.atStartOfDay(ZoneId.systemDefault()).toInstant()));
        if (startDate.equals(endDate)) {
            dateRangeButton.setText(startStr);
        } else {
            dateRangeButton.setText(startStr + " – " + endStr);
        }
    }

    private void startLiveMode() {
        if (liveManager == null) {
            liveManager = new LiveRecordingManager(this, this, recordingRepository);
        }
        isLiveModeActive = true;
        liveManager.start();
        currentMode = Mode.LIVE;
        showLiveModeUI();

        int sampleInterval = settingsManager.getRecordingSampleIntervalSeconds();
        long pollIntervalMs = Math.max(10000, sampleInterval * 1000L);
        liveManager.setPollInterval(pollIntervalMs);

        liveManager.refreshDeviceList();
        new Thread(() -> {
            List<RecordSample> existing = recordingRepository.getLiveSamples(0);
            runOnUiThread(() -> {
                if (!existing.isEmpty()) {
                    lastLoadedSamples = existing;
                    mapHelper.setCurrentRangeStartMillis(existing.get(0).timestampUtcMillis);
                    updateFilteredUI();  // <-- filter by current device
                }
            });
        }).start();
    }

    private void stopLiveMode() {
        if (liveManager != null) {
            liveManager.stop();
            liveManager = null;
        }
        isLiveModeActive = false;
        lastLoadedSamples = null;
        chartView.setSamples(null, 0, 0);
        mapHelper.plotSamples(null, null);
        trimpCard.updateForRange(0, 0, 0, 0, activeTrimpMethod, 0, 0, 0);
        currentMode = Mode.HISTORY;
        showHistoryModeUI();
    }

    private void showLiveModeUI() {
        dateRangeButton.setVisibility(View.GONE);
        liveHrText.setVisibility(View.VISIBLE);
    }

    private void showHistoryModeUI() {
        dateRangeButton.setVisibility(View.VISIBLE);
        liveHrText.setVisibility(View.GONE);
        if (availableDevices.isEmpty()) {
            deviceSpinner.setEnabled(false);
        } else {
            deviceSpinner.setEnabled(true);
        }
    }

    @Override
    public void onSamplesUpdated(List<RecordSample> samples) {
        if (samples == null || samples.isEmpty()) return;
        runOnUiThread(() -> {
            if (currentMode != Mode.LIVE) return;
            lastLoadedSamples = samples;
            if (!samples.isEmpty()) {
                mapHelper.setCurrentRangeStartMillis(samples.get(0).timestampUtcMillis);
            }
            updateFilteredUI();
        });
    }

    @Override
    public void onHeartRateUpdate(PaiesqueDevice device, int heartRate) {
        runOnUiThread(() -> {
            if (currentMode != Mode.LIVE) return;
            if (selectedDevice != null && selectedDevice.getUuid().equals(device.getUuid())) {
                liveHrText.setText(heartRate + " bpm");
                liveHrText.setTextColor(getZoneColorForHR(heartRate));
            }
        });
    }

    @Override
    public void onRecordingStateChanged(boolean isRecording, boolean isPaused) {
        runOnUiThread(() -> {
            if (isRecording) {
                if (currentMode != Mode.LIVE) startLiveMode();
            } else {
                if (currentMode != Mode.HISTORY) stopLiveMode();
            }
            invalidateOptionsMenu();
        });
    }

    @Override
    public void onConnectedDevicesChanged(List<PaiesqueDevice> devices) {
        runOnUiThread(() -> {
            AppLogger.d(TAG, "onConnectedDevicesChanged: " + devices.size() + " devices");
            if (currentMode != Mode.LIVE) return;

            if (devices == null || devices.isEmpty()) {
                List<String> placeholder = new ArrayList<>();
                placeholder.add("No devices connected");
                ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, placeholder);
                adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
                deviceSpinner.setAdapter(adapter);
                deviceSpinner.setEnabled(false);
                liveHrText.setText("-- bpm");
                availableDevices.clear();
                return;
            }

            // Ensure dbId is set for each device using its global UUID
            for (PaiesqueDevice dev : devices) {
                UUID globalUuid = dev.getUuid();
                long dbId = recordingRepository.getOrCreateDeviceId(
                        globalUuid.toString(),
                        dev.getManufacturer(),
                        dev.getModel(),
                        dev.getAdvertisingName(),
                        dev.getSerialNumber()
                );
                dev.setDbId(dbId);
                AppLogger.d(TAG, "Set dbId " + dbId + " for live device " + dev.getDisplayName());
            }

            availableDevices = new ArrayList<>(devices);

            ArrayAdapter<PaiesqueDevice> adapter = new ArrayAdapter<PaiesqueDevice>(
                    this,
                    android.R.layout.simple_spinner_item,
                    availableDevices) {
                @NonNull
                @Override
                public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
                    TextView view = (TextView) super.getView(position, convertView, parent);
                    PaiesqueDevice dev = getItem(position);
                    view.setText(dev.getDisplayName() + " (" + dev.getShortId() + ")");
                    return view;
                }

                @Override
                public View getDropDownView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
                    TextView view = (TextView) super.getDropDownView(position, convertView, parent);
                    PaiesqueDevice dev = getItem(position);
                    view.setText(dev.getDisplayName() + " (" + dev.getShortId() + ")");
                    return view;
                }
            };
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            deviceSpinner.setAdapter(adapter);
            deviceSpinner.setEnabled(true);

            PaiesqueDevice deviceToSelect = null;
            if (selectedDevice != null) {
                for (PaiesqueDevice dev : devices) {
                    if (dev.getUuid().equals(selectedDevice.getUuid())) {
                        deviceToSelect = dev;
                        break;
                    }
                }
            }
            if (deviceToSelect == null && !devices.isEmpty()) {
                deviceToSelect = devices.get(0);
            }

            if (deviceToSelect != null) {
                selectedDevice = deviceToSelect;
                selectedDeviceUuid = selectedDevice.getUuid();
                int position = devices.indexOf(deviceToSelect);
                deviceSpinner.setSelection(position, false);
                AppLogger.d(TAG, "Set spinner selection to " + deviceToSelect.getDisplayName());
                refreshLiveSamplesForDevice(selectedDevice);
                if (liveManager != null) {
                    liveManager.setSelectedDevice(selectedDevice);
                }
                // Trigger UI update immediately
                updateFilteredUI();
            }
        });
    }

    private void applyTileServer(String name) {
        for (TileServerConfig cfg : allTileServers) {
            if (cfg.name.equals(name)) {
                if (mapHelper.isMapReady()) {
                    mapHelper.setTileServer(cfg);
                } else {
                    mapHelper.setPendingTileServer(cfg);
                }
                return;
            }
        }
        if (!allTileServers.isEmpty() && mapHelper.isMapReady()) {
            mapHelper.setTileServer(allTileServers.get(0));
        }
    }

    private void showMapSettingsDialog() {
        checkAndMoveCompletedDownload();
        if (currentMapSettingsDialog != null && currentMapSettingsDialog.isVisible()) {
            currentMapSettingsDialog.dismiss();
        }
        MapSettingsDialogFragment fragment = MapSettingsDialogFragment.newInstance();
        currentMapSettingsDialog = fragment;
        fragment.show(getSupportFragmentManager(), "map_settings");
    }

    private MapSettingsDialogFragment currentMapSettingsDialog;

    @Override public void onTileServerSelected(String serverName) {
        selectedTileServerName = serverName;
        settingsManager.setStringSetting(AppConstants.Settings.KEY_ANALYSIS_TILE_SERVER, serverName);
        applyTileServer(serverName);
    }
    @Override public void onAddCustomServer() { showEditTileServerDialog(null); }
    @Override public void onEditCustomServer(TileServerConfig config) { showEditTileServerDialog(config); }
    @Override public void onOfflineModeChanged(boolean offline) {
        mapHelper.setOfflineMode(offline);
        settingsManager.setBooleanSetting(AppConstants.Settings.KEY_OFFLINE_MODE, offline);
    }
    @Override public boolean isOfflineModeActive() { return mapHelper.isOfflineOnly(); }
    @Override public void onCatalogDownload() { showCatalogDownloadDialog(); }
    @Override public List<TileServerConfig> getTileServers() { return allTileServers; }
    @Override public String getSelectedTileServerName() { return selectedTileServerName; }
    @Override public List<MapHelper.OfflineMapItem> getOfflineMapItems() { return mapHelper.getAvailableOfflineMaps(); }
    @Override public void onImportMapFile() { importMapLauncher.launch(new String[]{"*/*"}); }
    @Override public void onDeleteOfflineMap(MapHelper.OfflineMapItem item) {
        mapHelper.deleteOfflineMap(item);
        new android.os.Handler().postDelayed(() -> showMapSettingsDialog(), 200);
    }

    private void showEditTileServerDialog(@Nullable TileServerConfig server) {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(32, 16, 32, 16);
        android.widget.EditText etName = new android.widget.EditText(this);
        etName.setHint("Server name");
        if (server != null) etName.setText(server.name);
        layout.addView(etName);
        android.widget.EditText etUrl = new android.widget.EditText(this);
        etUrl.setHint("URL template (e.g. https://.../{z}/{x}/{y}.png)");
        if (server != null) etUrl.setText(server.urlTemplate);
        layout.addView(etUrl);
        android.widget.EditText etApiKey = new android.widget.EditText(this);
        etApiKey.setHint("API key (optional)");
        if (server != null && server.apiKey != null) etApiKey.setText(server.apiKey);
        layout.addView(etApiKey);
        android.widget.EditText etHeaders = new android.widget.EditText(this);
        etHeaders.setHint("Headers (one per line: Name: Value)");
        if (server != null && !server.customHeaders.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (String[] h : server.customHeaders) sb.append(h[0]).append(": ").append(h[1]).append("\n");
            etHeaders.setText(sb.toString().trim());
        }
        layout.addView(etHeaders);
        builder.setView(layout).setTitle(server == null ? "Add custom server" : "Edit server")
                .setPositiveButton("OK", (d, w) -> {
                    String name = etName.getText().toString().trim();
                    String url = etUrl.getText().toString().trim();
                    if (name.isEmpty() || url.isEmpty()) {
                        Toast.makeText(this, "Name and URL required", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    TileServerConfig cfg = server != null ? server : new TileServerConfig();
                    cfg.name = name; cfg.urlTemplate = url;
                    String apiKey = etApiKey.getText().toString().trim();
                    cfg.apiKey = apiKey.isEmpty() ? null : apiKey;
                    cfg.customHeaders.clear();
                    String headersText = etHeaders.getText().toString().trim();
                    if (!headersText.isEmpty()) {
                        for (String line : headersText.split("\n")) {
                            String[] parts = line.split(":", 2);
                            if (parts.length == 2) cfg.customHeaders.add(new String[]{parts[0].trim(), parts[1].trim()});
                        }
                    }
                    if (server == null) allTileServers.add(cfg);
                    TileServerConfig.save(settingsManager, allTileServers);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showCatalogDownloadDialog() {
        List<MapCatalogManager.CatalogEntry> catalog;
        try {
            catalog = MapCatalogManager.loadCatalog(this);
        } catch (Exception e) {
            Toast.makeText(this, "Could not load catalog", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] items = new String[catalog.size()];
        for (int i = 0; i < catalog.size(); i++) {
            items[i] = catalog.get(i).name + " (" + humanReadableByteCount(catalog.get(i).sizeBytes) + ")";
        }
        new AlertDialog.Builder(this)
                .setTitle("Download offline map (.map)")
                .setItems(items, (d, which) -> {
                    MapCatalogManager.CatalogEntry entry = catalog.get(which);
                    long id = MapCatalogManager.downloadFile(this, entry);
                    getSharedPreferences("map_display", MODE_PRIVATE).edit()
                            .putString("map_name_" + id, entry.name).apply();
                    getSharedPreferences("map_display", MODE_PRIVATE).edit()
                            .putLong("last_map_download_id", id).apply();
                    Toast.makeText(this,
                            "Download started – the map will appear automatically when finished.",
                            Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    private void registerDownloadReceiver() {
        downloadCompleteReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                long downloadId = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
                if (downloadId == -1) return;
                moveDownloadToInternalDir(downloadId);
            }
        };
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(downloadCompleteReceiver,
                    new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
                    android.content.Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(downloadCompleteReceiver,
                    new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE));
        }
    }

    private void unregisterDownloadReceiver() {
        if (downloadCompleteReceiver != null) {
            unregisterReceiver(downloadCompleteReceiver);
        }
    }

    private void moveDownloadToInternalDir(long downloadId) {
        DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
        Uri downloadedUri = dm.getUriForDownloadedFile(downloadId);
        if (downloadedUri == null) return;

        String displayName = getSharedPreferences("map_display", MODE_PRIVATE)
                .getString("map_name_" + downloadId, null);
        getSharedPreferences("map_display", MODE_PRIVATE).edit()
                .remove("map_name_" + downloadId).apply();

        String fileName;
        if (displayName != null && !displayName.isEmpty()) {
            fileName = displayName.replaceAll("[^a-zA-Z0-9_.]", "_") + ".map";
        } else {
            fileName = "map_" + downloadId + ".map";
        }

        File internalDir = new File(getFilesDir(), "offline_maps");
        internalDir.mkdirs();
        File outFile = new File(internalDir, fileName);

        try (java.io.InputStream in = getContentResolver().openInputStream(downloadedUri);
             java.io.OutputStream out = new java.io.FileOutputStream(outFile)) {
            byte[] buf = new byte[65536];
            int len;
            while ((len = in.read(buf)) > 0) out.write(buf, 0, len);
            out.flush();
            dm.remove(downloadId);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error moving downloaded file", e);
        }
    }

    private void checkAndMoveCompletedDownload() {
        long downloadId = getSharedPreferences("map_display", MODE_PRIVATE)
                .getLong("last_map_download_id", -1);
        if (downloadId == -1) return;

        DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
        DownloadManager.Query query = new DownloadManager.Query().setFilterById(downloadId);
        try (Cursor c = dm.query(query)) {
            if (c != null && c.moveToFirst()) {
                int status = c.getInt(c.getColumnIndex(DownloadManager.COLUMN_STATUS));
                if (status == DownloadManager.STATUS_SUCCESSFUL) {
                    moveDownloadToInternalDir(downloadId);
                    getSharedPreferences("map_display", MODE_PRIVATE).edit()
                            .remove("last_map_download_id").apply();
                } else if (status == DownloadManager.STATUS_FAILED) {
                    dm.remove(downloadId);
                    getSharedPreferences("map_display", MODE_PRIVATE).edit()
                            .remove("last_map_download_id").apply();
                }
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error checking download status", e);
        }
    }

    private String humanReadableByteCount(long bytes) {
        if (bytes < 1024) return bytes + " B";
        int exp = (int) (Math.log(bytes) / Math.log(1024));
        String pre = "KMGTPE".charAt(exp - 1) + "";
        return String.format("%.1f %sB", bytes / Math.pow(1024, exp), pre);
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.analysis_menu, menu);
        MenuItem trimpItem = menu.findItem(R.id.action_trimp_card);
        if (trimpItem != null) trimpItem.setChecked(settingsManager.getAnalysisShowTrimp());

        MenuItem recordItem = menu.findItem(R.id.action_record);
        if (recordItem != null) {
            recordItem.setIcon(R.drawable.ic_fiber_manual_record);
            if (RecordingService.isRunning()) {
                recordItem.getIcon().setTint(ContextCompat.getColor(this, R.color.high_red));
            } else {
                recordItem.getIcon().setTint(ContextCompat.getColor(this, R.color.text_secondary));
            }
        }
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int itemId = item.getItemId();
        if (itemId == R.id.action_record) {
            Intent intent = new Intent(this, RecordingActivity.class);
            startActivity(intent);
            return true;
        } else if (itemId == R.id.action_change_folder) {
            showFolderPickerDialog();
            return true;
        } else if (itemId == R.id.action_chart_options) {
            showChartOptionsDialog();
            return true;
        } else if (itemId == R.id.action_trimp_card) {
            boolean show = !item.isChecked();
            item.setChecked(show);
            settingsManager.setAnalysisShowTrimp(show);
            trimpCard.setVisibility(show ? View.VISIBLE : View.GONE);
            return true;
        } else if (itemId == R.id.action_map_settings) {
            showMapSettingsDialog();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void showChartOptionsDialog() {
        final String[] metricLabels = {"Heart Rate", "Speed", "HRV (RMSSD)", "Altitude", "Distance"};
        final SessionChartView.Metric[] metricValues = {
                SessionChartView.Metric.HR, SessionChartView.Metric.SPEED, SessionChartView.Metric.HRV,
                SessionChartView.Metric.ALT, SessionChartView.Metric.DISTANCE
        };
        final boolean[] checked = new boolean[5];
        List<SessionChartView.Metric> current = chartView.getActiveMetrics();
        for (int i = 0; i < 5; i++) checked[i] = current.contains(metricValues[i]);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(32, 16, 32, 16);
        final android.widget.CheckBox[] boxes = new android.widget.CheckBox[5];
        for (int i = 0; i < 5; i++) {
            android.widget.CheckBox cb = new android.widget.CheckBox(this);
            cb.setText(metricLabels[i]);
            cb.setChecked(checked[i]);
            boxes[i] = cb;
            layout.addView(cb);
            int idx = i;
            cb.setOnCheckedChangeListener((btn, isChecked) -> {
                checked[idx] = isChecked;
                int count = 0;
                for (boolean b : checked) if (b) count++;
                if (count > 2) {
                    for (int j = 0; j < 5; j++) {
                        if (checked[j] && j != idx) {
                            checked[j] = false;
                            boxes[j].setChecked(false);
                            break;
                        }
                    }
                }
            });
        }
        android.widget.CheckBox cbElapsed = new android.widget.CheckBox(this);
        cbElapsed.setText("Show elapsed time");
        cbElapsed.setChecked(chartView.isShowElapsed());
        layout.addView(cbElapsed);

        android.widget.CheckBox cbCompressGaps = new android.widget.CheckBox(this);
        cbCompressGaps.setText("Compress gaps (hide idle time)");
        cbCompressGaps.setChecked(chartView.isCompressGaps());
        layout.addView(cbCompressGaps);

        new AlertDialog.Builder(this)
                .setTitle("Chart options (max 2 metrics)")
                .setView(layout)
                .setPositiveButton("OK", (dialog, which) -> {
                    List<SessionChartView.Metric> selected = new ArrayList<>();
                    for (int i = 0; i < 5; i++) if (checked[i]) selected.add(metricValues[i]);
                    if (selected.isEmpty()) selected.add(SessionChartView.Metric.HR);
                    chartView.setActiveMetrics(selected);
                    chartView.setShowElapsed(cbElapsed.isChecked());
                    chartView.setCompressGaps(cbCompressGaps.isChecked());
                    if (selected.size() >= 1) settingsManager.setAnalysisMetric1(selected.get(0).name());
                    else settingsManager.setAnalysisMetric1(SessionChartView.Metric.HR.name());
                    if (selected.size() >= 2) settingsManager.setAnalysisMetric2(selected.get(1).name());
                    else settingsManager.setAnalysisMetric2(SessionChartView.Metric.SPEED.name());
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void calculateTrimpForRange(List<RecordSample> samples, long startMs, long endMs) {
        if (samples == null || samples.isEmpty()) {
            runOnUiThread(() -> trimpCard.updateForRange(0, 0, 0, 0, activeTrimpMethod, 0, 0, 0));
            return;
        }

        // Check if any sample uses barometer (hybrid source)
        boolean hasBarometer = false;
        for (RecordSample s : samples) {
            if (s.altitudeSource == AppConstants.AltitudeSource.HYBRID) {
                hasBarometer = true;
                break;
            }
        }

        double sumHr = 0;
        int maxHr = 0;
        int validHrCount = 0;
        float totalDistanceKm = 0;
        float totalAscentM = 0;
        double lastAltitude = Double.NaN;
        float totalSeconds = (endMs - startMs) / 1000f;

        // Rolling threshold constants
        final long GAP_THRESHOLD_MS = 120_000;          // 2 minutes
        final double MAX_ASCENT_M = 50.0;               // Max plausible climb per sample (meters)
        final double ASCENT_THRESHOLD_M = hasBarometer ? 3.0 : 10.0;  // 3m for barometer, 10m for GPS
        final double DISTANCE_THRESHOLD_M = 20.0;       // Rolling threshold for distance (meters)

        double runningAscent = 0.0;
        double runningDistanceM = 0.0;

        for (int i = 1; i < samples.size(); i++) {
            RecordSample prev = samples.get(i - 1);
            RecordSample curr = samples.get(i);

            // ----- Distance calculation with rolling threshold -----
            boolean prevValid = prev.latitude != 0.0 || prev.longitude != 0.0;
            boolean currValid = curr.latitude != 0.0 || curr.longitude != 0.0;
            long timeDiff = curr.timestampUtcMillis - prev.timestampUtcMillis;

            if (prevValid && currValid && timeDiff <= GAP_THRESHOLD_MS) {
                double distKm = haversineDistance(prev.latitude, prev.longitude, curr.latitude, curr.longitude);
                double distM = distKm * 1000.0;
                if (distM > 0) {
                    runningDistanceM += distM;
                    if (runningDistanceM >= DISTANCE_THRESHOLD_M) {
                        int steps = (int)(runningDistanceM / DISTANCE_THRESHOLD_M);
                        totalDistanceKm += steps * DISTANCE_THRESHOLD_M / 1000.0f;
                        runningDistanceM = runningDistanceM % DISTANCE_THRESHOLD_M;
                    }
                }
            }

            // ----- Ascent calculation using calibrated_altitude -----
            boolean prevAltValid = prevValid && prev.calibratedAltitude > 0;
            boolean currAltValid = currValid && curr.calibratedAltitude > 0;
            long timeDiffAlt = curr.timestampUtcMillis - prev.timestampUtcMillis;

            if (!currAltValid) {
                lastAltitude = Double.NaN;
                runningAscent = 0.0;
            } else if (timeDiffAlt > GAP_THRESHOLD_MS) {
                lastAltitude = Double.NaN;
                runningAscent = 0.0;
            } else if (!Double.isNaN(lastAltitude)) {
                double diff = curr.calibratedAltitude - lastAltitude;
                if (diff > 0 && diff <= MAX_ASCENT_M) {
                    runningAscent += diff;
                    if (runningAscent >= ASCENT_THRESHOLD_M) {
                        int steps = (int)(runningAscent / ASCENT_THRESHOLD_M);
                        totalAscentM += steps * ASCENT_THRESHOLD_M;
                        runningAscent = runningAscent % ASCENT_THRESHOLD_M;
                    }
                }
                lastAltitude = curr.calibratedAltitude;
            } else {
                lastAltitude = curr.calibratedAltitude;
                runningAscent = 0.0;
            }
        }

        // ----- Heart rate and other metrics -----
        for (RecordSample s : samples) {
            int hr = s.heartRate;
            if (hr > 0) {
                sumHr += hr;
                validHrCount++;
                if (hr > maxHr) maxHr = hr;
            }
        }
        double avgHr = validHrCount > 0 ? sumHr / validHrCount : 0;
        float avgSpeedKmh = totalSeconds > 0 ? totalDistanceKm / (totalSeconds / 3600f) : 0;

        lastAvgHr = avgHr;
        lastMaxHr = maxHr;
        lastDistanceKm = totalDistanceKm;
        lastAvgSpeedKmh = avgSpeedKmh;
        lastAscentM = totalAscentM;

        // ----- TRIMP calculation (unchanged) -----
        java.time.ZoneId zone = java.time.ZoneId.systemDefault();
        List<HRPoint> points = new ArrayList<>();
        for (RecordSample s : samples) {
            java.time.ZonedDateTime zdt = java.time.Instant.ofEpochMilli(s.timestampUtcMillis).atZone(zone);
            points.add(new HRPoint(zdt, s.heartRate, null));
        }

        TrimpCalculator calculator = new TrimpCalculator(
                settingsManager.getManualRHR(),
                settingsManager.getManualHrmax(),
                settingsManager);

        TrimpCalculator.DailyTrimpResult result = calculator.calculateDailyTrimp(points, activeTrimpMethod);

        double lowSec = result.secondsLow;
        double modSec = result.secondsModerate;
        double highSec = result.secondsHigh;
        double totalMinutes = (lowSec + modSec + highSec) / 60.0;

        double targetLow = settingsManager.getPolarizedTargetLow();
        double targetModerate = settingsManager.getPolarizedTargetModerate();
        double targetHigh = settingsManager.getPolarizedTargetHigh();

        double targetLowMinutes = totalMinutes * (targetLow / 100.0);
        double targetModerateMinutes = totalMinutes * (targetModerate / 100.0);
        double targetHighMinutes = totalMinutes * (targetHigh / 100.0);

        double lowAchievement = targetLowMinutes > 0 ? Math.min(100, ((lowSec / 60.0) / targetLowMinutes) * 100) : 0;
        double modAchievement = targetModerateMinutes > 0 ? Math.min(100, ((modSec / 60.0) / targetModerateMinutes) * 100) : 0;
        double highAchievement = targetHighMinutes > 0 ? Math.min(100, ((highSec / 60.0) / targetHighMinutes) * 100) : 0;

        runOnUiThread(() -> {
            trimpCard.updateForRange(result.totalTrimp, lowSec, modSec, highSec,
                    activeTrimpMethod, lowAchievement, modAchievement, highAchievement);
            trimpCard.setExtraMetrics(lastAvgHr, lastMaxHr, lastDistanceKm, lastAvgSpeedKmh, lastAscentM);
        });
    }

    private double haversineDistance(double lat1, double lon1, double lat2, double lon2) {
        final double R = 6371.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
                Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) *
                        Math.sin(dLon / 2) * Math.sin(dLon / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return R * c;
    }

    private boolean isNetworkAvailable() {
        android.net.ConnectivityManager cm = (android.net.ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        android.net.NetworkInfo ni = cm.getActiveNetworkInfo();
        return ni != null && ni.isConnectedOrConnecting();
    }

    private int[] getZoneThresholds() {
        int thrBpm = settingsManager.getTrimpThresholdBpm(activeTrimpMethod);
        double lt = settingsManager.getHrLt();
        if (lt <= 0) {
            int hrMax = settingsManager.getManualHrmax();
            int fitness = settingsManager.getFitnessLevel();
            double ltPercent;
            if (fitness < 25) ltPercent = 0.70;
            else if (fitness < 50) ltPercent = 0.78;
            else if (fitness < 75) ltPercent = 0.85;
            else ltPercent = 0.91;
            lt = hrMax * ltPercent;
        }
        int low = (int)(lt * 0.85);
        int high = (int)(lt * 1.05);

        // Final safety fallback
        if (thrBpm <= 0) thrBpm = 60;
        if (low <= 0) low = 100;
        if (high <= 0) high = 150;
        if (high <= low) high = low + 10;

        return new int[]{thrBpm, low, high};
    }

    private int lowBoundary() { return (int)(settingsManager.getHrLt() * 0.85); }
    private int highBoundary() { return (int)(settingsManager.getHrLt() * 1.05); }

    private int getZoneColorForHR(int heartRate) {
        if (heartRate <= 0) {
            return getColor(R.color.text_secondary);
        }
        float lt = (float) settingsManager.getHrLt();
        float lowBoundary = lt * 0.85f;
        float highBoundary = lt * 1.05f;
        if (heartRate < lowBoundary) {
            return getColor(R.color.green);
        } else if (heartRate < highBoundary) {
            return getColor(R.color.average_yellow);
        } else {
            return getColor(R.color.high_red);
        }
    }

    public void selectOfflineMap(MapHelper.OfflineMapItem item) {
        if (mapHelper != null) {
            mapHelper.selectOfflineMap(item);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        unregisterDownloadReceiver();
        if (trimpExecutor != null) trimpExecutor.shutdownNow();
        if (mapHelper != null) mapHelper.onDestroy();
        if (liveManager != null) liveManager.stop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        startOfflineLocationUpdates();
        checkAndMoveCompletedDownload();
        mapHelper.verifyOfflineMapStillExists();

        // If a recording is running but we are not in live mode, switch now
        if (RecordingService.isRunning() && !isLiveModeActive) {
            AppLogger.d(TAG, "onResume: recording is running, switching to live mode");
            startLiveMode();
        }
        // If we are in history mode (no recording), refresh the data
        else if (currentMode == Mode.HISTORY && selectedDevice != null) {
            long deviceId = getSelectedDeviceId();
            if (deviceId != -1) {
                long latestTimestamp = recordingRepository.getLatestTimestampForDevice(deviceId);
                if (latestTimestamp > 0) {
                    LocalDate latestDate = Instant.ofEpochMilli(latestTimestamp)
                            .atZone(ZoneId.systemDefault()).toLocalDate();
                    if (endDate == null || latestDate.isAfter(endDate)) {
                        startDate = latestDate;
                        endDate = latestDate;
                        saveDateRange(startDate, endDate);
                        updateDateButtonText();
                        AppLogger.d(TAG, "onResume: updated date range to most recent recording: " + latestDate);
                    }
                }
            }
            loadSessionsForCurrentDeviceAndRange();
        }

        invalidateOptionsMenu();
    }

    @Override
    protected void onPause() {
        stopOfflineLocationUpdates();
        super.onPause();
    }

    private void startOfflineLocationUpdates() {
        if (offlineLocationListener != null) return;
        android.location.LocationManager locationManager = (android.location.LocationManager) getSystemService(Context.LOCATION_SERVICE);
        if (locationManager == null) return;

        offlineLocationListener = new android.location.LocationListener() {
            @Override
            public void onLocationChanged(@NonNull android.location.Location location) {
                if (mapHelper != null && mapHelper.isOfflineOnly()) {
                    mapHelper.updateOfflineCursor(location.getLatitude(), location.getLongitude(), location.getAccuracy());
                }
            }
            @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
            @Override public void onProviderEnabled(@NonNull String provider) {}
            @Override public void onProviderDisabled(@NonNull String provider) {}
        };

        try {
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, offlineLocationListener);
        } catch (SecurityException e) {
            AppLogger.d(TAG, "No permission for GPS location updates");
        }
    }

    private void stopOfflineLocationUpdates() {
        if (offlineLocationListener == null) return;
        android.location.LocationManager locationManager = (android.location.LocationManager) getSystemService(Context.LOCATION_SERVICE);
        if (locationManager != null) {
            try {
                locationManager.removeUpdates(offlineLocationListener);
            } catch (SecurityException e) {
                // ignore
            }
        }
        offlineLocationListener = null;
    }
}