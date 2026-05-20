package org.ojrandom.paiesque.analysis;

import android.Manifest;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.database.Cursor;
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
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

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
    private SessionCacheManager sessionCacheManager;

    // NEW UI elements
    private Spinner deviceSpinner;
    private Button dateRangeButton;
    private TextView liveHrText;               // shown only in live mode (floating chip)

    private final java.util.concurrent.ExecutorService trimpExecutor =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private java.util.concurrent.Future<?> currentTrimpTask;
    private final Object trimpTaskLock = new Object();

    private List<RecordSample> lastLoadedSamples;

    // Extra metrics
    private double lastAvgHr;
    private int lastMaxHr;
    private float lastDistanceKm;
    private float lastAvgSpeedKmh;
    private float lastAscentM;

    // Live recording members
    private enum Mode { LIVE, HISTORY }
    private Mode currentMode = Mode.HISTORY;

    private MaterialButtonToggleGroup modeToggle;
    private MaterialButton btnRecord;
    private LiveRecordingManager liveManager;

    // UUID-based device selection
    private DeviceRegistry deviceRegistry;
    private UUID selectedDeviceUuid = null;
    private List<PaiesqueDevice> availableDevices = new ArrayList<>();

    // Current date range (stored as LocalDate to avoid timezone issues)
    private LocalDate startDate;
    private LocalDate endDate;

    // Location updates for offline map
    private LocationManager locationManager;
    private LocationListener locationListener;
    private Location currentLocationForOffline;

    private PaiesqueDevice selectedDevice = null;
    private boolean isLiveModeActive = false;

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
                                // Only scan if not in live mode
                                if (!isLiveModeActive) {
                                    sessionCacheManager = new SessionCacheManager(this, folderUri,
                                            new File(getFilesDir(), "analysis_cache.json"),
                                            new AnalysisCacheDbHelper(this));
                                    scanAndShowDevices();
                                } else {
                                    AppLogger.d(TAG, "Folder selected but live mode active – skipping scan");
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
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_analysis);
        setSupportActionBar(findViewById(R.id.toolbar));
        if (getSupportActionBar() != null) getSupportActionBar().setTitle(null);

        dataManager = ((PaiesqueApplication) getApplication()).getDataManager();
        settingsManager = dataManager.getSettingsManager();
        deviceRegistry = DeviceRegistry.getInstance(this);
        activeTrimpMethod = settingsManager.getTrimpMethod();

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

        // Initialize UI elements
        deviceSpinner = findViewById(R.id.device_spinner);
        dateRangeButton = findViewById(R.id.date_range_button);
        liveHrText = findViewById(R.id.live_hr_text);

        allTileServers = TileServerConfig.load(settingsManager);
        selectedTileServerName = settingsManager.getStringSetting(
                AppConstants.Settings.KEY_ANALYSIS_TILE_SERVER,
                allTileServers.isEmpty() ? "OpenStreetMap Standard" : allTileServers.get(0).name);
        applyTileServer(selectedTileServerName);

        registerDownloadReceiver();

        // Set up date range button
        dateRangeButton.setOnClickListener(v -> showRangeCalendarDialog());

        // Set up device spinner
        deviceSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (position >= 0 && position < availableDevices.size()) {
                    PaiesqueDevice newDevice = (PaiesqueDevice) parent.getItemAtPosition(position);
                    if (selectedDevice == null || !selectedDevice.getInternalId().equals(newDevice.getInternalId())) {
                        selectedDevice = newDevice;
                        selectedDeviceUuid = newDevice.getInternalId();
                        settingsManager.setStringSetting(AppConstants.Settings.KEY_ANALYSIS_LAST_DEVICE, selectedDeviceUuid.toString());
                        if (currentMode == Mode.LIVE) {
                            refreshLiveSamplesForDevice(selectedDevice);
                            if (liveManager != null) {
                                liveManager.setSelectedDevice(selectedDevice.getDisplayName());
                            }
                        } else {
                            loadSessionsForCurrentDeviceAndRange();
                        }
                    }
                }
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });

        // Load stored device and date range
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

        // Try to load cached data immediately for the saved device (if any)
        loadCachedDataForLastDevice();

        // Then start folder scan in background
        String savedFolderUri = getPreferences(MODE_PRIVATE).getString(PREFS_KEY_FOLDER_URI, null);
        if (savedFolderUri != null) {
            folderUri = Uri.parse(savedFolderUri);
            if (isFolderAccessible(folderUri)) {
                sessionCacheManager = new SessionCacheManager(this, folderUri,
                        new File(getFilesDir(), "analysis_cache.json"),
                        new AnalysisCacheDbHelper(this));
                // Start scan in background thread (does not block UI)
                new Thread(() -> scanAndShowDevices()).start();
            } else {
                getPreferences(MODE_PRIVATE).edit().remove(PREFS_KEY_FOLDER_URI).apply();
                folderUri = null;
                sessionCacheManager = null;
                showFolderPickerDialog();
            }
        } else {
            showFolderPickerDialog();
        }

        if (RecordingService.isRunning()) {
            startLiveMode();
        }
    }

    private void loadCachedDataForLastDevice() {
        if (selectedDeviceUuid == null || startDate == null || endDate == null) {
            AppLogger.d(TAG, "loadCachedDataForLastDevice: missing device or date range");
            return;
        }
        // Try to find the device in registry (it may exist)
        PaiesqueDevice device = deviceRegistry.getDeviceByUuid(selectedDeviceUuid);
        if (device == null) {
            AppLogger.d(TAG, "loadCachedDataForLastDevice: device not found in registry");
            return;
        }

        // Read analysis_cache.json from disk (it's small)
        File cacheFile = new File(getFilesDir(), "analysis_cache.json");
        if (!cacheFile.exists()) {
            AppLogger.d(TAG, "loadCachedDataForLastDevice: no cache file");
            return;
        }

        try {
            byte[] bytes = new byte[(int) cacheFile.length()];
            try (FileInputStream fis = new FileInputStream(cacheFile)) {
                fis.read(bytes);
            }
            JSONArray arr = new JSONArray(new String(bytes, "UTF-8"));
            List<String> matchingFiles = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject obj = arr.getJSONObject(i);
                String uuid = obj.optString("deviceUuid", null);
                if (uuid != null && uuid.equals(selectedDeviceUuid.toString())) {
                    String filename = obj.getString("filename");
                    matchingFiles.add(filename);
                }
            }
            if (matchingFiles.isEmpty()) {
                AppLogger.d(TAG, "loadCachedDataForLastDevice: no cached files for this device");
                return;
            }

            // Load samples from cache DB for these files within the date range
            long startMillis = startDate.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
            long endMillis = endDate.atTime(23, 59, 59).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
            AnalysisCacheDbHelper cacheDb = new AnalysisCacheDbHelper(this);
            List<RecordSample> allSamples = new ArrayList<>();
            for (String filename : matchingFiles) {
                List<RecordSample> samples = cacheDb.getPoints(filename, startMillis, endMillis);
                allSamples.addAll(samples);
            }
            if (!allSamples.isEmpty()) {
                Collections.sort(allSamples, Comparator.comparingLong(s -> s.timestampUtcMillis));
                lastLoadedSamples = allSamples;
                runOnUiThread(() -> {
                    mapHelper.plotSamples(allSamples, getZoneThresholds());
                    chartView.setSamples(allSamples, startMillis, endMillis);
                    chartView.setZoneThresholds(lowBoundary(), highBoundary());
                    chartView.invalidate();
                    mapHelper.goToStart();
                    // Also update TRIMP card for the visible range (full range initially)
                    calculateTrimpForRange(allSamples, startMillis, endMillis);
                });
                AppLogger.d(TAG, "loadCachedDataForLastDevice: loaded " + allSamples.size() + " samples from cache");
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "loadCachedDataForLastDevice error", e);
        }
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
                .setMessage("To see your recorded sessions, please select the\nDocuments/Paiesque/Recordings folder.\n\nThis is required only once.")
                .setPositiveButton("Select folder", (d, w) -> {
                    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    folderPickerLauncher.launch(intent);
                })
                .setNegativeButton("Cancel", (d, w) -> {
                    Toast.makeText(this, "Cannot proceed without folder access", Toast.LENGTH_LONG).show();
                    finish();
                })
                .setCancelable(false)
                .show();
    }

    private void scanAndShowDevices() {
        if (isLiveModeActive) {
            AppLogger.d(TAG, "scanAndShowDevices: skipped because live mode is active");
            return;
        }
        // Show loading indicator only if devices are not already loaded
        runOnUiThread(() -> {
            if (loadingCard != null && loadingText != null && availableDevices.isEmpty()) {
                loadingCard.setVisibility(View.VISIBLE);
                loadingText.setText("Scanning folder…");
            }
        });

        sessionCacheManager.scanAndLoadDevices(new SessionCacheManager.SessionLoadListener() {
            @Override
            public void onDevicesReady(List<PaiesqueDevice> devices) {
                runOnUiThread(() -> {
                    if (loadingCard != null) loadingCard.setVisibility(View.GONE);
                    availableDevices = new ArrayList<>(devices);
                    if (availableDevices.isEmpty()) {
                        Toast.makeText(AnalysisActivity.this, "No recordings found in folder", Toast.LENGTH_LONG).show();
                        deviceSpinner.setEnabled(false);
                        return;
                    }

                    // Custom adapter that holds PaiesqueDevice objects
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

                    // Find saved device index using UUID
                    int selectedIndex = -1;
                    if (selectedDeviceUuid != null) {
                        for (int i = 0; i < availableDevices.size(); i++) {
                            if (availableDevices.get(i).getInternalId().equals(selectedDeviceUuid)) {
                                selectedIndex = i;
                                break;
                            }
                        }
                    }
                    if (selectedIndex == -1 && !availableDevices.isEmpty()) {
                        selectedIndex = 0;
                        selectedDeviceUuid = availableDevices.get(0).getInternalId();
                        settingsManager.setStringSetting(AppConstants.Settings.KEY_ANALYSIS_LAST_DEVICE, selectedDeviceUuid.toString());
                    }
                    if (selectedIndex >= 0) {
                        deviceSpinner.setSelection(selectedIndex);
                        selectedDevice = availableDevices.get(selectedIndex);
                        selectedDeviceUuid = selectedDevice.getInternalId();
                    }

                    // Set default date range if not set
                    if (startDate == null || endDate == null) {
                        Set<LocalDate> dates = sessionCacheManager.getDatesWithDataForDevice(selectedDeviceUuid);
                        if (!dates.isEmpty()) {
                            LocalDate latest = dates.stream().max(LocalDate::compareTo).orElse(null);
                            if (latest != null) {
                                startDate = latest;
                                endDate = latest;
                                saveDateRange(startDate, endDate);
                            } else {
                                startDate = LocalDate.now();
                                endDate = LocalDate.now();
                            }
                        } else {
                            startDate = LocalDate.now();
                            endDate = LocalDate.now();
                        }
                        updateDateButtonText();
                    }
                    // Reload sessions now that we have the full device list (this will replace cached data)
                    loadSessionsForCurrentDeviceAndRange();
                });
            }

            @Override
            public void onLoadProgress(int current, int total) {
                runOnUiThread(() -> {
                    if (loadingText != null) loadingText.setText("Loading " + current + "/" + total + " files…");
                });
            }

            @Override
            public void onLoadComplete(List<RecordSample> samples, long startMs, long endMs) {
                // Not used here
            }

            @Override
            public void onError(String message) {
                runOnUiThread(() -> {
                    if (loadingCard != null) loadingCard.setVisibility(View.GONE);
                    Toast.makeText(AnalysisActivity.this, message, Toast.LENGTH_SHORT).show();
                });
            }
        });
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

        loadingCard.setVisibility(View.VISIBLE);
        loadingText.setText("Loading sessions...");
        sessionCacheManager.loadSessions(selectedDevice, startMillis, endMillis,
                new SessionCacheManager.SessionLoadListener() {
                    @Override public void onDevicesReady(List<PaiesqueDevice> devices) {}
                    @Override public void onLoadProgress(int current, int total) {
                        runOnUiThread(() -> loadingText.setText("Loading " + current + "/" + total + " files…"));
                    }
                    @Override public void onLoadComplete(List<RecordSample> samples, long startMs, long endMs) {
                        runOnUiThread(() -> {
                            loadingCard.setVisibility(View.GONE);
                            if (samples == null || samples.isEmpty()) {
                                // No samples in current range – try to auto-adjust to most recent day with data
                                Set<LocalDate> datesWithData = sessionCacheManager.getDatesWithDataForDevice(selectedDevice.getInternalId());
                                if (datesWithData != null && !datesWithData.isEmpty()) {
                                    LocalDate latest = datesWithData.stream().max(LocalDate::compareTo).orElse(null);
                                    if (latest != null && (!latest.equals(startDate) || !latest.equals(endDate))) {
                                        startDate = latest;
                                        endDate = latest;
                                        saveDateRange(startDate, endDate);
                                        updateDateButtonText();
                                        // Reload with new range
                                        loadSessionsForCurrentDeviceAndRange();
                                        return;
                                    }
                                }
                                Toast.makeText(AnalysisActivity.this, "No samples for this filter", Toast.LENGTH_SHORT).show();
                                lastLoadedSamples = null;
                                mapHelper.plotSamples(null, null);
                                chartView.setSamples(null, 0, 0);
                                trimpCard.updateForRange(0, 0, 0, 0, activeTrimpMethod, 0, 0, 0);
                                return;
                            }
                            lastLoadedSamples = samples;
                            mapHelper.plotSamples(samples, getZoneThresholds());
                            chartView.setSamples(samples, startMs, endMs);
                            chartView.setZoneThresholds(lowBoundary(), highBoundary());
                            chartView.invalidate();
                            mapHelper.goToStart();
                        });
                    }
                    @Override public void onError(String message) {
                        runOnUiThread(() -> {
                            loadingCard.setVisibility(View.GONE);
                            Toast.makeText(AnalysisActivity.this, message, Toast.LENGTH_SHORT).show();
                        });
                    }
                });
    }

    private void refreshLiveSamplesForDevice(PaiesqueDevice device) {
        AppLogger.d(TAG, "refreshLiveSamplesForDevice called for " + device.getDisplayName());
        if (liveManager == null || device == null) {
            AppLogger.w(TAG, "liveManager or device is null");
            return;
        }
        List<RecordSample> allSamples = liveManager.getCurrentSamples();
        if (allSamples == null || allSamples.isEmpty()) {
            AppLogger.d(TAG, "No samples from liveManager");
            mapHelper.plotSamples(null, null);
            chartView.setSamples(null, 0, 0);
            trimpCard.updateForRange(0, 0, 0, 0, activeTrimpMethod, 0, 0, 0);
            return;
        }
        AppLogger.d(TAG, "Total samples from liveManager: " + allSamples.size());
        // Log first few sample device names and HR values
        for (int i = 0; i < Math.min(5, allSamples.size()); i++) {
            AppLogger.d(TAG, "Sample " + i + " device: " + allSamples.get(i).deviceName + " HR=" + allSamples.get(i).heartRate);
        }
        List<RecordSample> filtered = new ArrayList<>();
        for (RecordSample s : allSamples) {
            if (s.deviceName.equals(device.getDisplayName())) {
                filtered.add(s);
            }
        }
        AppLogger.d(TAG, "Filtered " + filtered.size() + " samples for device " + device.getDisplayName());
        if (filtered.isEmpty()) {
            mapHelper.plotSamples(null, null);
            chartView.setSamples(null, 0, 0);
            trimpCard.updateForRange(0, 0, 0, 0, activeTrimpMethod, 0, 0, 0);
            return;
        }
        long startMs = filtered.get(0).timestampUtcMillis;
        long endMs = filtered.get(filtered.size() - 1).timestampUtcMillis;
        AppLogger.d(TAG, "Time range: " + startMs + " to " + endMs);
        mapHelper.plotSamples(filtered, getZoneThresholds());
        chartView.setSamples(new ArrayList<>(filtered), startMs, endMs); // copy to force change detection
        chartView.setZoneThresholds(lowBoundary(), highBoundary());
        chartView.invalidate();
        chartView.requestLayout(); // force redraw
        RecordSample last = filtered.get(filtered.size() - 1);
        if (last.latitude != 0 || last.longitude != 0) {
            mapHelper.setCenter(last.latitude, last.longitude);
        }
    }

    private void showRangeCalendarDialog() {
        if (selectedDeviceUuid == null) {
            Toast.makeText(this, "No device selected", Toast.LENGTH_SHORT).show();
            return;
        }
        Set<LocalDate> datesWithData = sessionCacheManager.getDatesWithDataForDevice(selectedDeviceUuid);
        RangeCalendarDialog dialog = RangeCalendarDialog.newInstance(startDate, endDate, datesWithData);
        dialog.setDateRangeListener(this);
        dialog.show(getSupportFragmentManager(), "RangeCalendarDialog");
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

    // ========== Live mode handling ==========

    private void startLiveMode() {
        if (liveManager == null) {
            liveManager = new LiveRecordingManager(this, this);
        }
        isLiveModeActive = true;
        // Clear any temporary devices from previous folder scans
        if (sessionCacheManager != null) {
            sessionCacheManager.clearTemporaryDevices();
        }
        // Clear any temporary devices from previous folder scan
        if (sessionCacheManager != null) {
            sessionCacheManager.clearTemporaryDevices();
        }
        availableDevices.clear();
        liveManager.start();
        currentMode = Mode.LIVE;
        showLiveModeUI();
        startLocationUpdates();
        liveManager.refreshDeviceList();
        if (liveManager.getCurrentSamples() != null && !liveManager.getCurrentSamples().isEmpty()) {
            onSamplesUpdated(liveManager.getCurrentSamples());
        }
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

    // LiveRecordingListener callbacks

    @Override
    public void onSamplesUpdated(List<RecordSample> samples) {
        if (samples == null || samples.isEmpty()) {
            runOnUiThread(() -> {
                if (currentMode == Mode.LIVE) {
                    lastLoadedSamples = null;
                    chartView.setSamples(null, 0, 0);
                    mapHelper.plotSamples(null, null);
                    trimpCard.updateForRange(0, 0, 0, 0, activeTrimpMethod, 0, 0, 0);
                }
            });
            return;
        }
        runOnUiThread(() -> {
            if (currentMode != Mode.LIVE) return;
            lastLoadedSamples = samples;
            AppLogger.d(TAG, "onSamplesUpdated: total samples=" + samples.size());
            List<RecordSample> deviceSamples = samples;
            if (selectedDevice != null) {
                deviceSamples = new ArrayList<>();
                for (RecordSample s : samples) {
                    if (s.deviceName.equals(selectedDevice.getDisplayName())) {
                        deviceSamples.add(s);
                    }
                }
                AppLogger.d(TAG, "Filtered to " + deviceSamples.size() + " samples for selected device " + selectedDevice.getDisplayName());
            }
            if (deviceSamples.isEmpty()) {
                mapHelper.plotSamples(null, null);
                chartView.setSamples(null, 0, 0);
                trimpCard.updateForRange(0, 0, 0, 0, activeTrimpMethod, 0, 0, 0);
                return;
            }
            long startMs = deviceSamples.get(0).timestampUtcMillis;
            long endMs = deviceSamples.get(deviceSamples.size() - 1).timestampUtcMillis;
            mapHelper.plotSamples(deviceSamples, getZoneThresholds());
            chartView.setSamples(deviceSamples, startMs, endMs);
            chartView.setZoneThresholds(lowBoundary(), highBoundary());
            chartView.invalidate();
            RecordSample last = deviceSamples.get(deviceSamples.size() - 1);
            if (last.latitude != 0 || last.longitude != 0) {
                mapHelper.setCenter(last.latitude, last.longitude);
            }
        });
    }

    @Override
    public void onHeartRateUpdate(String deviceName, int heartRate) {
        runOnUiThread(() -> {
            if (currentMode != Mode.LIVE) return;
            liveHrText.setText(heartRate + " bpm");
            liveHrText.setTextColor(getZoneColorForHR(heartRate));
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
    public void onConnectedDevicesChanged(List<String> deviceNames) {
        runOnUiThread(() -> {
            AppLogger.d(TAG, "onConnectedDevicesChanged: deviceNames=" + deviceNames);
            if (currentMode != Mode.LIVE) return;

            if (deviceNames == null || deviceNames.isEmpty()) {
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

            List<PaiesqueDevice> liveDevices = new ArrayList<>();
            for (String name : deviceNames) {
                PaiesqueDevice matched = null;
                for (PaiesqueDevice dev : deviceRegistry.getAllDevices()) {
                    if (dev.getBleAddress() != null && dev.getDisplayName().equals(name)) {
                        matched = dev;
                        break;
                    }
                }
                if (matched != null) {
                    liveDevices.add(matched);
                    AppLogger.d(TAG, "Matched device: " + matched.getDisplayName() + " (" + matched.getShortId() + ")");
                } else {
                    AppLogger.w(TAG, "Connected device '" + name + "' has no matching BLE device in registry – skipping");
                }
            }

            if (liveDevices.isEmpty()) {
                List<String> placeholder = new ArrayList<>();
                placeholder.add("No matching devices");
                ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, placeholder);
                adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
                deviceSpinner.setAdapter(adapter);
                deviceSpinner.setEnabled(false);
                liveHrText.setText("-- bpm");
                availableDevices.clear();
                return;
            }

            // Set availableDevices for live mode (important for other parts)
            availableDevices = liveDevices;

            // Custom adapter for PaiesqueDevice
            ArrayAdapter<PaiesqueDevice> adapter = new ArrayAdapter<PaiesqueDevice>(
                    this,
                    android.R.layout.simple_spinner_item,
                    liveDevices) {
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

            // Determine which device to select (try to keep previous selection)
            PaiesqueDevice deviceToSelect = null;
            if (selectedDevice != null) {
                for (PaiesqueDevice dev : liveDevices) {
                    if (dev.getInternalId().equals(selectedDevice.getInternalId())) {
                        deviceToSelect = dev;
                        break;
                    }
                }
            }
            if (deviceToSelect == null && !liveDevices.isEmpty()) {
                deviceToSelect = liveDevices.get(0);
            }

            if (deviceToSelect != null) {
                selectedDevice = deviceToSelect;
                selectedDeviceUuid = selectedDevice.getInternalId();
                int position = liveDevices.indexOf(deviceToSelect);
                deviceSpinner.setSelection(position, false); // false to not trigger listener
                AppLogger.d(TAG, "Set spinner selection to " + deviceToSelect.getDisplayName());
                refreshLiveSamplesForDevice(selectedDevice);
                if (liveManager != null) {
                    liveManager.setSelectedDevice(selectedDevice.getDisplayName());
                }
            }
        });
    }

    // ========== Map settings, etc. ==========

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

    private void showEditTileServerDialog(@androidx.annotation.Nullable TileServerConfig server) {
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

    // ========== Helper methods (original, unchanged) ==========

    private void calculateTrimpForRange(List<RecordSample> samples, long startMs, long endMs) {
        if (samples == null || samples.isEmpty()) {
            runOnUiThread(() -> trimpCard.updateForRange(0, 0, 0, 0, activeTrimpMethod, 0, 0, 0));
            return;
        }

        double sumHr = 0;
        int maxHr = 0;
        int validHrCount = 0;
        float totalDistanceKm = 0;
        float totalAscentM = 0;
        double lastAltitude = Double.NaN;
        float totalSeconds = (endMs - startMs) / 1000f;

        for (int i = 1; i < samples.size(); i++) {
            RecordSample prev = samples.get(i-1);
            RecordSample curr = samples.get(i);
            totalDistanceKm += haversineDistance(prev.latitude, prev.longitude, curr.latitude, curr.longitude);
        }

        for (RecordSample s : samples) {
            int hr = s.heartRate;
            if (hr > 0) {
                sumHr += hr;
                validHrCount++;
                if (hr > maxHr) maxHr = hr;
            }
            if (!Double.isNaN(lastAltitude) && s.altitude > lastAltitude) {
                totalAscentM += (s.altitude - lastAltitude);
            }
            lastAltitude = s.altitude;
        }
        double avgHr = validHrCount > 0 ? sumHr / validHrCount : 0;
        float avgSpeedKmh = totalSeconds > 0 ? totalDistanceKm / (totalSeconds / 3600f) : 0;

        lastAvgHr = avgHr;
        lastMaxHr = maxHr;
        lastDistanceKm = totalDistanceKm;
        lastAvgSpeedKmh = avgSpeedKmh;
        lastAscentM = totalAscentM;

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
        if (thrBpm < 30) thrBpm = 60;
        if (low < thrBpm) low = thrBpm + 1;
        if (high <= low) high = low + 10;
        if (thrBpm <= 0) thrBpm = 60;
        if (low <= 0) low = thrBpm + 1;
        if (high <= 0) high = low + 10;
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

    private void startLocationUpdates() {
        if (locationManager == null) {
            locationManager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        }
        if (locationListener == null) {
            locationListener = new LocationListener() {
                @Override
                public void onLocationChanged(@NonNull Location location) {
                    currentLocationForOffline = location;
                    runOnUiThread(() -> {
                        if (mapHelper != null && mapHelper.isOfflineOnly()) {
                            mapHelper.updateOfflineCursor(location.getLatitude(), location.getLongitude(), location.getAccuracy());
                        }
                    });
                }
                @Override
                public void onStatusChanged(String provider, int status, Bundle extras) {}
                @Override
                public void onProviderEnabled(String provider) {}
                @Override
                public void onProviderDisabled(String provider) {}
            };
        }
        try {
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, locationListener);
                locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 1000, 0, locationListener);
                // Get last known location
                Location lastGps = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER);
                Location lastNet = locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
                Location last = (lastGps != null) ? lastGps : lastNet;
                if (last != null) {
                    final Location finalLast = last;
                    currentLocationForOffline = finalLast;
                    runOnUiThread(() -> {
                        if (mapHelper != null && mapHelper.isOfflineOnly()) {
                            mapHelper.updateOfflineCursor(finalLast.getLatitude(), finalLast.getLongitude(), finalLast.getAccuracy());
                        }
                    });
                }
            }
        } catch (SecurityException e) {
            AppLogger.e(TAG, "startLocationUpdates security exception", e);
        }
    }

    private void stopLocationUpdates() {
        if (locationListener != null && locationManager != null) {
            try {
                locationManager.removeUpdates(locationListener);
            } catch (SecurityException e) {
                AppLogger.e(TAG, "stopLocationUpdates security exception", e);
            }
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopLocationUpdates();
        unregisterDownloadReceiver();
        if (trimpExecutor != null) trimpExecutor.shutdownNow();
        if (mapHelper != null) mapHelper.onDestroy();
        if (liveManager != null) liveManager.stop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        checkAndMoveCompletedDownload();
        mapHelper.verifyOfflineMapStillExists();
        if (currentMode == Mode.LIVE) {
            if (liveManager == null) {
                startLiveMode();
            } else {
                List<RecordSample> current = liveManager.getCurrentSamples();
                if (current != null && !current.isEmpty()) {
                    onSamplesUpdated(current);
                }
            }
        }
        invalidateOptionsMenu();
    }

    @Override
    protected void onPause() {
        super.onPause();
    }
}