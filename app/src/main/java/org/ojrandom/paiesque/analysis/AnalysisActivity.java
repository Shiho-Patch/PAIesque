package org.ojrandom.paiesque.analysis;

import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.database.Cursor;
import android.location.Location;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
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

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.documentfile.provider.DocumentFile;

import org.json.JSONArray;
import org.json.JSONObject;
import org.maplibre.android.maps.MapView;
import org.maplibre.android.offline.OfflineManager;
import org.maplibre.android.offline.OfflineRegion;
import org.ojrandom.paiesque.PaiesqueApplication;
import org.ojrandom.paiesque.R;
import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.managers.DataManager;
import org.ojrandom.paiesque.managers.SettingsManager;
import org.ojrandom.paiesque.recording.RecordingActivity;
import org.ojrandom.paiesque.recording.RecordingRepository;
import org.ojrandom.paiesque.recording.RecordingService;
import org.ojrandom.paiesque.sharing.SharedRecordingRepository;
import org.ojrandom.paiesque.sharing.SharingManager;

import java.io.File;
import java.text.SimpleDateFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.HashMap;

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

    private long currentUserId = 1;
    private RecordingRepository.DeviceInfo selectedDevice = null;
    private List<RecordingRepository.DeviceInfo> availableDevices = new ArrayList<>();

    private LocalDate startDate;
    private LocalDate endDate;

    private boolean isLiveModeActive = false;
    private Set<LocalDate> currentDatesWithData = new HashSet<>();

    private RecordingService recordingService;
    private boolean isServiceBound = false;
    private boolean firstLiveUpdateDone = false;

    // Sharing related fields
    private LiveSharingHelper liveSharingHelper;
    private HistorySharingHelper historySharingHelper;
    private String selectedRemoteUserUuid;
    private Map<Long, SharedRecordingRepository.SharedDeviceEntry> sharedDeviceMap = new HashMap<>();

    private final ServiceConnection serviceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            RecordingService.LocalBinder binder = (RecordingService.LocalBinder) service;
            recordingService = binder.getService();
            isServiceBound = true;
            recordingService.addListener(recordingStateListener);
            AppLogger.d(TAG, "onServiceConnected: binding to RecordingService");

            if (recordingService.isRecording() && !isLiveModeActive) {
                startLiveMode();
            }
            // If live mode is already active (e.g., started from onCreate), populate spinner now
            if (isLiveModeActive) {
                updateSpinnerForLiveMode();
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            isServiceBound = false;
            recordingService = null;
            AppLogger.d(TAG, "onServiceDisconnected: service unbound");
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
        @Override public void onHeartRateUpdate(String address, int heartRate) { }
        @Override public void onSampleAdded(RecordSample sample) { }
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
        recordingRepository = dataManager.getRecordingRepository();
        activeTrimpMethod = settingsManager.getTrimpMethod();

        currentUserId = recordingRepository.getOrCreateUserId(dataManager.getUserUuid());

        if (settingsManager.getManualHrmax() <= 0) settingsManager.setManualHrmax(180);
        if (settingsManager.getManualRHR() <= 0) settingsManager.setManualRHR(60);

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

        // Initialize sharing helpers
        liveSharingHelper = new LiveSharingHelper(this);
        historySharingHelper = new HistorySharingHelper(this);

        dateRangeButton.setOnClickListener(v -> {
            if (selectedDevice == null) {
                Toast.makeText(this, "No device selected", Toast.LENGTH_SHORT).show();
                return;
            }
            showRangeCalendarDialog();
        });

        deviceSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (position >= 0 && position < availableDevices.size()) {
                    RecordingRepository.DeviceInfo newDevice = availableDevices.get(position);
                    if (selectedDevice == null || selectedDevice.deviceId != newDevice.deviceId) {
                        selectedDevice = newDevice;
                        settingsManager.setStringSetting(AppConstants.Settings.KEY_ANALYSIS_LAST_DEVICE, String.valueOf(selectedDevice.deviceId));
                        // Handle shared device selection
                        if (selectedDevice.deviceId < 0) {
                            long key = -selectedDevice.deviceId;
                            SharedRecordingRepository.SharedDeviceEntry entry = sharedDeviceMap.get(key);
                            if (entry != null) {
                                selectedRemoteUserUuid = entry.userUuid;
                                liveSharingHelper.onRemoteDeviceSelected(entry);
                                if (currentMode == Mode.HISTORY) {
                                    // Immediately download and show remote recordings
                                    historySharingHelper.loadAndSyncRemoteDevice(entry);
                                }
                            }
                        } else {
                            selectedRemoteUserUuid = null;
                            liveSharingHelper.onRemoteDeviceSelected(null);
                        }

                        if (currentMode == Mode.LIVE) {
                            refreshLiveSamplesForDevice(selectedDevice);
                            if (liveManager != null) {
                                liveManager.setSelectedDeviceId(selectedDevice.deviceId);
                            }
                            updateFilteredUI();
                        } else {
                            // History mode: local device loads immediately; shared handled above
                            if (selectedDevice.deviceId >= 0) {
                                loadSessionsForCurrentDeviceAndRange();
                            }
                        }
                    }
                }
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });

        String savedDeviceIdStr = settingsManager.getStringSetting(AppConstants.Settings.KEY_ANALYSIS_LAST_DEVICE, "");
        long savedDeviceId = -1;
        if (!savedDeviceIdStr.isEmpty()) {
            try { savedDeviceId = Long.parseLong(savedDeviceIdStr); } catch (NumberFormatException e) {}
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

        if (RecordingService.isRunning()) {
            AppLogger.d(TAG, "onCreate: recording is already running, switching to live mode");
            startLiveMode();
        } else {
            loadCachedDataForLastDevice();

            String savedFolderUri = getPreferences(MODE_PRIVATE).getString(PREFS_KEY_FOLDER_URI, null);
            if (savedFolderUri != null) {
                folderUri = Uri.parse(savedFolderUri);
                if (isFolderAccessible(folderUri)) {
                    syncGroupDevicesForHistoryMode();   // <-- sync remote devices before loading
                } else {
                    getPreferences(MODE_PRIVATE).edit().remove(PREFS_KEY_FOLDER_URI).apply();
                    folderUri = null;
                    showFolderPickerDialog();
                }
            } else {
                showFolderPickerDialog();
            }
        }

        onlineMapView.setOnTouchListener((v, event) -> {
            if (mapHelper != null) mapHelper.onMapTouched();
            return false;
        });
        offlineMapView.setOnTouchListener((v, event) -> {
            if (mapHelper != null) mapHelper.onMapTouched();
            return false;
        });
    }

    // ---------- Public helper methods used by sharing helpers ----------

    public void showLoadingCard(String text) {
        loadingCard.setVisibility(View.VISIBLE);
        loadingText.setText(text);
    }

    public void hideLoadingCard() {
        loadingCard.setVisibility(View.GONE);
    }

    public void showToast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    public void setCurrentDatesWithData(Set<LocalDate> dates) {
        currentDatesWithData = dates;
    }

    public void showDateRangeDialog() {
        RangeCalendarDialog dialog = RangeCalendarDialog.newInstance(startDate, endDate, currentDatesWithData);
        dialog.setDateRangeListener(this);
        dialog.show(getSupportFragmentManager(), "RangeCalendarDialog");
    }

    public void refreshRemoteMarkers() {
        SharedRecordingRepository repo = SharedRecordingRepository.getInstance(this);
        Map<String, SharedRecordingRepository.SharedLocation> locs = repo.getLatestLocations();
        List<org.mapsforge.core.model.LatLong> markers = new ArrayList<>();
        for (SharedRecordingRepository.SharedLocation loc : locs.values()) {
            markers.add(new org.mapsforge.core.model.LatLong(loc.lat, loc.lon));
        }
        if (mapHelper != null) {
            mapHelper.updateRemoteMarkers(markers);
        }
    }

    /**
     * Set start/end date and load sessions. Called from sharing helpers.
     */
    public void setDateRangeAndLoad(LocalDate start, LocalDate end) {
        startDate = start;
        endDate = end;
        saveDateRange(startDate, endDate);
        updateDateButtonText();
        loadSessionsForCurrentDeviceAndRange();
    }

    public MapHelper getMapHelper() { return mapHelper; }
    public SettingsManager getSettingsManager() { return settingsManager; }
    public DataManager getDataManager() { return dataManager; }
    public boolean isLiveModeActive() { return isLiveModeActive; }

    // ---------- End of public helper methods ----------

    private void loadDevicesFromRepository() {
        List<RecordingRepository.DeviceInfo> devicesFromDb = recordingRepository.getDevicesForUser(currentUserId);
        if (devicesFromDb.isEmpty()) {
            runOnUiThread(() -> {
                deviceSpinner.setEnabled(false);
                Toast.makeText(this, "No devices found. Record a session first.", Toast.LENGTH_LONG).show();
            });
            return;
        }

        long savedDeviceId = -1;
        String savedIdStr = settingsManager.getStringSetting(AppConstants.Settings.KEY_ANALYSIS_LAST_DEVICE, "");
        if (!savedIdStr.isEmpty()) {
            try { savedDeviceId = Long.parseLong(savedIdStr); } catch (NumberFormatException e) {}
        }
        final long finalSavedDeviceId = savedDeviceId;

        runOnUiThread(() -> {
            setupDeviceSpinnerAdapter(devicesFromDb, finalSavedDeviceId);
            if (selectedDevice == null) return;

            if (startDate == null || endDate == null) {
                long latestTimestamp = recordingRepository.getLatestTimestampForDevice(selectedDevice.deviceId);
                if (latestTimestamp > 0) {
                    LocalDate latestDate = Instant.ofEpochMilli(latestTimestamp).atZone(ZoneId.systemDefault()).toLocalDate();
                    startDate = latestDate;
                    endDate = latestDate;
                    saveDateRange(startDate, endDate);
                    updateDateButtonText();
                } else {
                    startDate = LocalDate.now();
                    endDate = LocalDate.now();
                }
            }
            loadSessionsForCurrentDeviceAndRange();
        });
    }

    private void setupDeviceSpinnerAdapter(List<RecordingRepository.DeviceInfo> localDevices, long preselectedDeviceId) {
        availableDevices.clear();

        // Add local devices
        if (localDevices != null) {
            availableDevices.addAll(localDevices);
        }

        // Add shared devices (excluding our own user UUID)
        String myUuid = dataManager.getUserUuid();
        SharedRecordingRepository sharedRepo = SharedRecordingRepository.getInstance(this);
        List<SharedRecordingRepository.SharedDeviceEntry> sharedList = sharedRepo.getSharedDevices();
        sharedDeviceMap.clear(); // rebuild map
        for (SharedRecordingRepository.SharedDeviceEntry entry : sharedList) {
            if (entry.userUuid.equals(myUuid)) continue;   // skip own remote status
            RecordingRepository.DeviceInfo info = new RecordingRepository.DeviceInfo();
            info.deviceId = -entry.localId;  // negative to mark as shared
            info.advertisingName = entry.userName + " (" + entry.deviceName + ")";
            availableDevices.add(info);
            sharedDeviceMap.put(entry.localId, entry);   // map by positive localId for later lookup
        }

        if (availableDevices.isEmpty()) {
            deviceSpinner.setEnabled(false);
            return;
        }

        ArrayAdapter<RecordingRepository.DeviceInfo> adapter = new ArrayAdapter<RecordingRepository.DeviceInfo>(
                this, android.R.layout.simple_spinner_item, availableDevices) {
            @NonNull
            @Override
            public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
                TextView view = (TextView) super.getView(position, convertView, parent);
                RecordingRepository.DeviceInfo dev = getItem(position);
                if (dev != null) {
                    view.setText(dev.advertisingName);
                }
                return view;
            }

            @Override
            public View getDropDownView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
                TextView view = (TextView) super.getDropDownView(position, convertView, parent);
                RecordingRepository.DeviceInfo dev = getItem(position);
                if (dev != null) {
                    view.setText(dev.advertisingName);
                }
                return view;
            }
        };
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        deviceSpinner.setAdapter(adapter);
        deviceSpinner.setEnabled(true);

        int selectedIndex = -1;
        if (preselectedDeviceId != -1) {
            for (int i = 0; i < availableDevices.size(); i++) {
                if (availableDevices.get(i).deviceId == preselectedDeviceId) {
                    selectedIndex = i;
                    break;
                }
            }
        }
        if (selectedIndex == -1 && !availableDevices.isEmpty()) {
            selectedIndex = 0;
        }
        if (selectedIndex >= 0) {
            deviceSpinner.setSelection(selectedIndex);
            selectedDevice = availableDevices.get(selectedIndex);
        }
    }

    public void updateSpinnerForLiveMode() {
        if (recordingService == null || currentMode != Mode.LIVE) return;
        List<RecordingRepository.DeviceInfo> devices = recordingService.getSelectedDevices();
        if (devices == null || devices.isEmpty()) {
            AppLogger.w(TAG, "updateSpinnerForLiveMode: service returned no devices");
            return;
        }

        long savedDeviceId = -1;
        String savedIdStr = settingsManager.getStringSetting(AppConstants.Settings.KEY_ANALYSIS_LAST_DEVICE, "");
        if (!savedIdStr.isEmpty()) {
            try { savedDeviceId = Long.parseLong(savedIdStr); } catch (NumberFormatException e) {}
        }

        setupDeviceSpinnerAdapter(devices, savedDeviceId);
        if (selectedDevice != null && liveManager != null) {
            liveManager.setSelectedDeviceId(selectedDevice.deviceId);
        }
    }

    private void loadCachedDataForLastDevice() {
        String savedDeviceIdStr = settingsManager.getStringSetting(AppConstants.Settings.KEY_ANALYSIS_LAST_DEVICE, "");
        if (savedDeviceIdStr.isEmpty() || startDate == null || endDate == null) {
            return;
        }
        long savedDeviceId;
        try { savedDeviceId = Long.parseLong(savedDeviceIdStr); } catch (NumberFormatException e) { return; }
        RecordingRepository.DeviceInfo device = null;
        for (RecordingRepository.DeviceInfo d : recordingRepository.getDevicesForUser(currentUserId)) {
            if (d.deviceId == savedDeviceId) {
                device = d;
                break;
            }
        }
        if (device == null) return;

        long startMillis = startDate.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
        long endMillis = endDate.atTime(23, 59, 59).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        settingsManager.setAnalysisStartMillis(startMillis);
        settingsManager.setAnalysisEndMillis(endMillis);
        if (mapHelper != null) mapHelper.setCurrentRangeStartMillis(startMillis);

        final long deviceId = device.deviceId;
        new Thread(() -> {
            List<RecordSample> samples = recordingRepository.getSamples(currentUserId, deviceId, startMillis, endMillis);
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

    private void refreshLiveSamplesForDevice(RecordingRepository.DeviceInfo device) {
        if (liveManager != null && device != null) {
            liveManager.setSelectedDeviceId(device.deviceId);
            // Force refresh with already loaded samples
            updateFilteredUI();
        }
    }

    private void showRangeCalendarDialog() {
        if (selectedDevice == null) {
            Toast.makeText(this, "No device selected", Toast.LENGTH_SHORT).show();
            return;
        }

        // Shared device – use already-fetched dates, no DB query
        if (selectedDevice.deviceId < 0) {
            RangeCalendarDialog dialog = RangeCalendarDialog.newInstance(startDate, endDate, currentDatesWithData);
            dialog.setDateRangeListener(this);
            dialog.show(getSupportFragmentManager(), "RangeCalendarDialog");
            return;
        }

        // Local device – query DB as before
        ProgressBar progressBar = new ProgressBar(this);
        AlertDialog loadingDialog = new AlertDialog.Builder(this)
                .setTitle("Loading dates...")
                .setView(progressBar)
                .setCancelable(false)
                .create();
        loadingDialog.show();

        new Thread(() -> {
            List<LocalDate> dates = recordingRepository.getDistinctDatesForUserAndDevice(currentUserId, selectedDevice.deviceId);
            Set<LocalDate> dateSet = new HashSet<>(dates);
            runOnUiThread(() -> {
                loadingDialog.dismiss();
                currentDatesWithData = dateSet;
                RangeCalendarDialog dialog = RangeCalendarDialog.newInstance(startDate, endDate, dateSet);
                dialog.setDateRangeListener(this);
                dialog.show(getSupportFragmentManager(), "RangeCalendarDialog");
            });
        }).start();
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

    public void updateDateButtonText() {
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
        // Clear stale UI first – prevents old track/chart from showing
        lastLoadedSamples = null;
        mapHelper.plotSamples(null, null);
        chartView.setSamples(null, 0, 0);
        trimpCard.updateForRange(0, 0, 0, 0, activeTrimpMethod, 0, 0, 0);

        AppLogger.d(TAG, "startLiveMode called, isLiveModeActive=" + isLiveModeActive + ", liveManager=" + liveManager);

        if (liveManager == null) {
            liveManager = new LiveRecordingManager(this, this, recordingRepository);
        }
        isLiveModeActive = true;
        firstLiveUpdateDone = false;
        liveManager.start();
        currentMode = Mode.LIVE;
        showLiveModeUI();

        // Initial fast polling (5 seconds) to get first sample quickly
        liveManager.setPollInterval(5000);

        liveManager.refreshDeviceList();
        new Thread(() -> {
            List<RecordSample> existing = recordingRepository.getLiveSamples(0);
            runOnUiThread(() -> {
                if (!existing.isEmpty()) {
                    lastLoadedSamples = existing;
                    mapHelper.setCurrentRangeStartMillis(existing.get(0).timestampUtcMillis);
                    updateFilteredUI();
                }
            });
        }).start();

        // Try to zoom to current GPS location immediately, with a retry if service not yet bound
        attemptGpsZoomWithRetry();

        // Start live sharing polling for remote users
        liveSharingHelper.start();
    }

    private void attemptGpsZoomWithRetry() {
        if (recordingService != null) {
            Location lastLoc = recordingService.getLastGpsLocation();
            if (lastLoc != null && lastLoc.getLatitude() != 0.0 && lastLoc.getLongitude() != 0.0) {
                mapHelper.zoomToLocationWhenReady(lastLoc.getLatitude(), lastLoc.getLongitude());
                return;
            }
        }
        // Retry after 500ms
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (recordingService != null) {
                Location lastLoc = recordingService.getLastGpsLocation();
                if (lastLoc != null && lastLoc.getLatitude() != 0.0 && lastLoc.getLongitude() != 0.0) {
                    mapHelper.zoomToLocationWhenReady(lastLoc.getLatitude(), lastLoc.getLongitude());
                }
            }
        }, 500);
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

        // Stop live sharing polling
        liveSharingHelper.stop();
    }

    private void showLiveModeUI() {
        dateRangeButton.setVisibility(View.GONE);
        liveHrText.setVisibility(View.VISIBLE);
    }

    private void showHistoryModeUI() {
        dateRangeButton.setVisibility(View.VISIBLE);
        liveHrText.setVisibility(View.GONE);
        deviceSpinner.setEnabled(!availableDevices.isEmpty());
    }

    @Override
    public void onSamplesUpdated(List<RecordSample> samples) {
        if (samples == null || samples.isEmpty()) return;
        runOnUiThread(() -> {
            if (currentMode != Mode.LIVE) return;

            // After first update, switch to normal polling interval (minimum 10 seconds)
            if (!firstLiveUpdateDone) {
                firstLiveUpdateDone = true;
                int sampleIntervalSec = settingsManager.getRecordingSampleIntervalSeconds();
                long normalInterval = Math.max(10000, sampleIntervalSec * 1000L);
                liveManager.setPollInterval(normalInterval);
                AppLogger.d(TAG, "Switched live polling interval to " + normalInterval + " ms");
            }

            lastLoadedSamples = samples;
            if (!samples.isEmpty()) {
                mapHelper.setCurrentRangeStartMillis(samples.get(0).timestampUtcMillis);
            }
            updateFilteredUI();

            // Pass the latest location to MapHelper – it handles first‑time zoom and margin‑based centering
            RecordSample last = samples.get(samples.size() - 1);
            if (mapHelper != null) {
                mapHelper.updateLiveLocation(last.latitude, last.longitude);
            }
        });
    }

    @Override
    public void onHeartRateUpdate(RecordingRepository.DeviceInfo device, int heartRate) {
        runOnUiThread(() -> {
            if (currentMode != Mode.LIVE) return;
            if (selectedDevice != null && selectedDevice.deviceId == device.deviceId) {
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

    private void loadSessionsForCurrentDeviceAndRange() {
        if (isLiveModeActive) {
            AppLogger.d(TAG, "loadSessionsForCurrentDeviceAndRange: skipped because live mode is active");
            return;
        }
        if (selectedDevice == null || startDate == null || endDate == null) {
            AppLogger.d(TAG, "loadSessionsForCurrentDeviceAndRange: missing device or date range");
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

        // Shared device branch
        if (selectedDevice.deviceId < 0 && selectedRemoteUserUuid != null) {
            long key = -selectedDevice.deviceId;
            SharedRecordingRepository.SharedDeviceEntry entry = sharedDeviceMap.get(key);
            if (entry == null) {
                loadingCard.setVisibility(View.GONE);
                return;
            }
            String userUuid = entry.userUuid;
            String deviceName = entry.deviceName;
            new Thread(() -> {
                List<RecordSample> samples = SharedRecordingRepository.getInstance(AnalysisActivity.this)
                        .getSamples(userUuid, deviceName, startMillis, endMillis);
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

                    lastLoadedSamples = samples;
                    AppLogger.d(TAG, "Loaded " + samples.size() + " shared samples for " + userUuid + "/" + deviceName);
                    mapHelper.plotSamples(samples, getZoneThresholds());
                    mapHelper.scheduleZoomToTrackWhenReady();
                    chartView.setSamples(samples, startMillis, endMillis);
                    chartView.setZoneThresholds(lowBoundary(), highBoundary());
                    chartView.invalidate();
                    mapHelper.goToStart();

                    currentDatesWithData.clear();
                    for (RecordSample s : samples) {
                        LocalDate date = Instant.ofEpochMilli(s.timestampUtcMillis)
                                .atZone(ZoneId.systemDefault()).toLocalDate();
                        currentDatesWithData.add(date);
                    }
                    calculateTrimpForRange(samples, startMillis, endMillis);
                });
            }).start();
            return;
        }

        // Local device branch (original code)
        long deviceId = selectedDevice.deviceId;
        AppLogger.d(TAG, String.format("Loading samples for device %d from %s to %s",
                deviceId, startDate, endDate));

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
                    AppLogger.d(TAG, "No samples found for range");
                    return;
                }

                lastLoadedSamples = samples;
                AppLogger.d(TAG, "Loaded " + samples.size() + " samples from database");
                mapHelper.plotSamples(samples, getZoneThresholds());
                mapHelper.scheduleZoomToTrackWhenReady();
                chartView.setSamples(samples, startMillis, endMillis);
                chartView.setZoneThresholds(lowBoundary(), highBoundary());
                chartView.invalidate();
                mapHelper.goToStart();

                currentDatesWithData.clear();
                for (RecordSample s : samples) {
                    LocalDate date = Instant.ofEpochMilli(s.timestampUtcMillis)
                            .atZone(ZoneId.systemDefault()).toLocalDate();
                    currentDatesWithData.add(date);
                }
                calculateTrimpForRange(samples, startMillis, endMillis);
            });
        }).start();
    }

    private void updateFilteredUI() {
        AppLogger.d(TAG, "updateFilteredUI: lastLoadedSamples=" + (lastLoadedSamples != null ? lastLoadedSamples.size() : "null") + ", selectedDevice=" + (selectedDevice != null ? selectedDevice.deviceId : "null"));
        if (lastLoadedSamples == null || lastLoadedSamples.isEmpty()) {
            mapHelper.plotSamples(null, null);
            chartView.setSamples(null, 0, 0);
            trimpCard.updateForRange(0, 0, 0, 0, activeTrimpMethod, 0, 0, 0);
            return;
        }

        long targetDeviceId = selectedDevice != null ? selectedDevice.deviceId : -1;
        if (targetDeviceId == -1) {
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

    private void calculateTrimpForRange(List<RecordSample> samples, long startMs, long endMs) {
        if (samples == null || samples.isEmpty()) {
            runOnUiThread(() -> trimpCard.updateForRange(0, 0, 0, 0, activeTrimpMethod, 0, 0, 0));
            return;
        }

        SessionMetricsCalculator.Result result = SessionMetricsCalculator.calculate(
                samples, settingsManager, activeTrimpMethod, startMs, endMs);

        lastAvgHr = result.avgHeartRate;
        lastMaxHr = result.maxHeartRate;
        lastDistanceKm = result.totalDistanceKm;
        lastAvgSpeedKmh = result.avgSpeedKmh;
        lastAscentM = result.totalAscentM;

        runOnUiThread(() -> {
            trimpCard.updateForRange(result.totalTrimp,
                    result.lowSeconds, result.moderateSeconds, result.highSeconds,
                    activeTrimpMethod,
                    result.lowAchievementPercent, result.moderateAchievementPercent, result.highAchievementPercent);
            trimpCard.setExtraMetrics(lastAvgHr, lastMaxHr, lastDistanceKm, lastAvgSpeedKmh, lastAscentM);
        });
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
        if (liveSharingHelper != null) liveSharingHelper.stop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        startOfflineLocationUpdates();
        checkAndMoveCompletedDownload();
        mapHelper.verifyOfflineMapStillExists();

        if (RecordingService.isRunning() && !isLiveModeActive) {
            AppLogger.d(TAG, "onResume: recording is running, switching to live mode");
            startLiveMode();
            updateSpinnerForLiveMode();
        } else if (isLiveModeActive && recordingService != null) {
            updateSpinnerForLiveMode();
            // First‑time zoom is now handled inside MapHelper.updateLiveLocation()
            // No manual zoom needed here
            AppLogger.d(TAG, "onResume: live mode active, samples=" +
                    (lastLoadedSamples != null ? lastLoadedSamples.size() : "null"));
        } else if (currentMode == Mode.HISTORY && selectedDevice != null) {
            long latestTimestamp = recordingRepository.getLatestTimestampForDevice(selectedDevice.deviceId);
            if (latestTimestamp > 0) {
                LocalDate latestDate = Instant.ofEpochMilli(latestTimestamp)
                        .atZone(ZoneId.systemDefault()).toLocalDate();
                if (endDate == null || latestDate.isAfter(endDate)) {
                    startDate = latestDate;
                    endDate = latestDate;
                    saveDateRange(startDate, endDate);
                    updateDateButtonText();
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
                    mapHelper.setCurrentLocationForOffline(location);
                }
            }
            @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
            @Override public void onProviderEnabled(@NonNull String provider) {}
            @Override public void onProviderDisabled(@NonNull String provider) {}
        };

        try {
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, offlineLocationListener);
            AppLogger.d(TAG, "Started offline location updates (GPS, 1s interval)");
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

    private android.location.LocationListener offlineLocationListener;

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

    private void syncGroupDevicesForHistoryMode() {
        SettingsManager sm = settingsManager;
        String groupName = sm.getStringSetting(AppConstants.Settings.KEY_SHARING_GROUP_NAME, "");
        if (groupName.isEmpty()) {
            loadDevicesFromRepository();
            return;
        }
        if (!SharingManager.getInstance(this).isEnabled()) {
            loadDevicesFromRepository();
            return;
        }

        loadingCard.setVisibility(View.VISIBLE);
        loadingText.setText("Syncing group members...");

        new Thread(() -> {
            try {
                String serverUrl = sm.getStringSetting(AppConstants.Settings.KEY_SHARING_SERVER_URL, "");
                String apiKey    = sm.getStringSetting(AppConstants.Settings.KEY_SHARING_API_KEY, "");
                String groupUuid = dataManager.getGroupUuid(groupName);
                String myUuid    = dataManager.getUserUuid();

                String response = SharingManager.getInstance(AnalysisActivity.this)
                        .fetchGroupMembers(serverUrl, apiKey, groupUuid);
                if (response != null) {
                    JSONObject json = new JSONObject(response);
                    JSONArray members = json.getJSONArray("members");
                    SharedRecordingRepository repo = SharedRecordingRepository.getInstance(AnalysisActivity.this);

                    for (int i = 0; i < members.length(); i++) {
                        JSONObject member = members.getJSONObject(i);
                        String userUuid = member.getString("user_uuid");
                        if (userUuid.equals(myUuid)) continue;

                        String userName = member.optString("user_name", "Unknown");
                        // Create user entry (without storing full status)
                        repo.getOrCreateSharedUser(userUuid, userName);

                        JSONArray devices = member.optJSONArray("devices");
                        if (devices != null) {
                            for (int j = 0; j < devices.length(); j++) {
                                String devName = devices.getString(j);
                                repo.getOrCreateSharedDevice(userUuid, devName);
                            }
                        }
                    }
                }
            } catch (Exception e) {
                AppLogger.e(TAG, "Error syncing group members for history mode", e);
            }

            runOnUiThread(() -> {
                loadingCard.setVisibility(View.GONE);
                loadDevicesFromRepository();   // now the shared repository contains remote entries
            });
        }).start();
    }
}