package org.ojrandom.paiesque.analysis;

import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.util.Pair;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import android.Manifest;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.documentfile.provider.DocumentFile;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;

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
import org.ojrandom.paiesque.recording.RecordingActivity;
import org.ojrandom.paiesque.recording.RecordingService;

import java.io.File;
import java.text.SimpleDateFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;

import javax.annotation.Nullable;

public class AnalysisActivity extends AppCompatActivity
        implements MapSettingsDialogFragment.MapSettingsListener, LiveRecordingManager.LiveRecordingListener {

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

    private AlertDialog filterDialog;

    private Calendar startCal = Calendar.getInstance();
    private Calendar endCal = Calendar.getInstance();

    private List<TileServerConfig> allTileServers;
    private SessionCacheManager sessionCacheManager;
    private MapSettingsDialogFragment currentMapSettingsDialog;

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
    private Spinner deviceSpinner;
    private TextView liveHrText;
    private View bottomControlBar;
    private MaterialButton btnPauseResume;
    private MaterialButton btnStop;

    private LiveRecordingManager liveManager;

    // Location tracking (independent of recording)
    private LocationManager locationManager;
    private LocationListener locationListener;
    private Location currentLocation;
    private boolean hasCenteredMap = false;

    private MenuItem filterMenuItem;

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
                                sessionCacheManager = new SessionCacheManager(this, folderUri,
                                        new File(getFilesDir(), "analysis_cache.json"),
                                        new AnalysisCacheDbHelper(this));
                                // After folder is selected, scan and show filter dialog
                                scanAndShowDevices();
                            } else {
                                Toast.makeText(this, "Selected folder is not accessible", Toast.LENGTH_LONG).show();
                            }
                        } catch (Exception e) {
                            AppLogger.e(TAG, "Error saving folder permission", e);
                            Toast.makeText(this, "Failed to save folder permission", Toast.LENGTH_LONG).show();
                        }
                    }
                } else {
                    // User cancelled – show fallback (if any recordings exist via MediaStore)
                    List<String> devices = SessionCacheManager.getAvailableDevicesFromMediaStore(this);
                    if (!devices.isEmpty()) {
                        showFilterDialog(devices);
                    } else {
                        Toast.makeText(this, "No recordings found", Toast.LENGTH_LONG).show();
                    }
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
        activeTrimpMethod = settingsManager.getTrimpMethod();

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
            long visibleStart = chartView.getVisibleStartTimeMs();
            long visibleEnd = chartView.getVisibleEndTimeMs();
            if (visibleStart == 0 || visibleEnd == 0 || visibleStart >= visibleEnd) {
                runOnUiThread(() -> trimpCard.updateForRange(0, 0, 0, 0, activeTrimpMethod, 0, 0, 0));
                return;
            }
            // Calculate TRIMP on background thread
            new Thread(() -> {
                List<RecordSample> visibleSamples = new ArrayList<>();
                for (RecordSample s : lastLoadedSamples) {
                    if (s.timestampUtcMillis >= visibleStart && s.timestampUtcMillis <= visibleEnd) {
                        visibleSamples.add(s);
                    }
                }
                if (visibleSamples.isEmpty()) {
                    runOnUiThread(() -> trimpCard.updateForRange(0, 0, 0, 0, activeTrimpMethod, 0, 0, 0));
                    return;
                }
                ZoneId zone = ZoneId.systemDefault();
                List<HRPoint> points = new ArrayList<>();
                for (RecordSample s : visibleSamples) {
                    ZonedDateTime zdt = Instant.ofEpochMilli(s.timestampUtcMillis).atZone(zone);
                    points.add(new HRPoint(zdt, s.heartRate, null));
                }
                TrimpCalculator calc = new TrimpCalculator(
                        settingsManager.getManualRHR(),
                        settingsManager.getManualHrmax(),
                        settingsManager);
                TrimpCalculator.DailyTrimpResult result = calc.calculateDailyTrimp(points, activeTrimpMethod);
                double totalMinutes = (result.secondsLow + result.secondsModerate + result.secondsHigh) / 60.0;
                double targetLow = settingsManager.getPolarizedTargetLow();
                double targetModerate = settingsManager.getPolarizedTargetModerate();
                double targetHigh = settingsManager.getPolarizedTargetHigh();
                double targetLowMinutes = totalMinutes * (targetLow / 100.0);
                double targetModerateMinutes = totalMinutes * (targetModerate / 100.0);
                double targetHighMinutes = totalMinutes * (targetHigh / 100.0);
                double lowAchievement = targetLowMinutes > 0 ? Math.min(100, ((result.secondsLow / 60.0) / targetLowMinutes) * 100) : 0;
                double modAchievement = targetModerateMinutes > 0 ? Math.min(100, ((result.secondsModerate / 60.0) / targetModerateMinutes) * 100) : 0;
                double highAchievement = targetHighMinutes > 0 ? Math.min(100, ((result.secondsHigh / 60.0) / targetHighMinutes) * 100) : 0;
                runOnUiThread(() -> trimpCard.updateForRange(result.totalTrimp,
                        result.secondsLow, result.secondsModerate, result.secondsHigh,
                        activeTrimpMethod, lowAchievement, modAchievement, highAchievement));
            }).start();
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

        allTileServers = TileServerConfig.load(settingsManager);
        selectedTileServerName = settingsManager.getStringSetting(
                AppConstants.Settings.KEY_ANALYSIS_TILE_SERVER,
                allTileServers.isEmpty() ? "OpenStreetMap Standard" : allTileServers.get(0).name);
        applyTileServer(selectedTileServerName);

        registerDownloadReceiver();

        // UI elements – no toggle group
        btnRecord = findViewById(R.id.btn_record);
        deviceSpinner = findViewById(R.id.device_spinner);
        liveHrText = findViewById(R.id.live_hr_text);
        bottomControlBar = findViewById(R.id.bottom_control_bar);
        btnPauseResume = findViewById(R.id.btn_pause_resume);
        btnStop = findViewById(R.id.btn_stop);

        btnRecord.setOnClickListener(v -> startActivity(new Intent(this, RecordingActivity.class)));

        btnPauseResume.setOnClickListener(v -> {
            if (liveManager == null) return;
            if (liveManager.isPaused()) liveManager.resumeRecording();
            else liveManager.pauseRecording();
        });

        btnStop.setOnClickListener(v -> {
            if (liveManager == null) return;
            new AlertDialog.Builder(this)
                    .setTitle("Stop recording?")
                    .setMessage("Save the recorded session?")
                    .setPositiveButton("Save", (d, w) -> liveManager.stopRecording())
                    .setNegativeButton("Discard", (d, w) -> liveManager.discardRecording())
                    .setNeutralButton("Cancel", null)
                    .show();
        });

        // Initial mode: history (no recording running)
        currentMode = Mode.HISTORY;
        showHistoryModeUI();

        // Restore folder URI
        String savedRecordingUri = getPreferences(MODE_PRIVATE).getString(PREFS_KEY_FOLDER_URI, null);
        if (savedRecordingUri != null) {
            folderUri = Uri.parse(savedRecordingUri);
            AppLogger.d(TAG, "Restoring saved folder URI: " + folderUri);
            if (isFolderAccessible(folderUri)) {
                sessionCacheManager = new SessionCacheManager(this, folderUri,
                        new File(getFilesDir(), "analysis_cache.json"),
                        new AnalysisCacheDbHelper(this));
                sessionCacheManager.loadCache();
                AppLogger.d(TAG, "Folder accessible, sessionCacheManager created and cache loaded");
            } else {
                AppLogger.w(TAG, "Saved folder URI is not accessible – clearing");
                getPreferences(MODE_PRIVATE).edit().remove(PREFS_KEY_FOLDER_URI).apply();
                folderUri = null;
                sessionCacheManager = null;
            }
        }

        // If a recording is already running (e.g., from background), switch to live mode
        if (RecordingService.isRunning()) {
            startLiveMode();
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

    private void createDefaultRecordingsFolder() {
        try {
            File docsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS);
            File recordingsDir = new File(docsDir, "Paiesque/Recordings");
            if (!recordingsDir.exists()) {
                boolean created = recordingsDir.mkdirs();
                AppLogger.d(TAG, "Created default recordings folder: " + recordingsDir.getAbsolutePath() + " success=" + created);
            } else {
                AppLogger.d(TAG, "Default recordings folder already exists: " + recordingsDir.getAbsolutePath());
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Failed to create default recordings folder", e);
        }
    }

    private boolean isFolderAccessible(Uri treeUri) {
        if (treeUri == null) return false;
        try {
            DocumentFile doc = DocumentFile.fromTreeUri(this, treeUri);
            if (doc == null || !doc.exists() || !doc.canRead()) return false;
            // Try to list children – if any exception, treat as inaccessible
            DocumentFile[] children = doc.listFiles();
            return children != null; // even empty list is fine
        } catch (Exception e) {
            AppLogger.e(TAG, "isFolderAccessible failed", e);
            return false;
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopLiveMode();
        unregisterDownloadReceiver();
        if (trimpExecutor != null) trimpExecutor.shutdownNow();
        if (mapHelper != null) mapHelper.onDestroy();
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
                // Force refresh samples from service
                List<RecordSample> current = liveManager.getCurrentSamples();
                if (current != null && !current.isEmpty()) {
                    onSamplesUpdated(current);
                }
            }
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        // Don't stop live manager, keep receiving updates in background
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
                .setNegativeButton("Skip", (d, w) -> {
                    List<String> devices = SessionCacheManager.getAvailableDevicesFromMediaStore(this);
                    if (devices.isEmpty()) {
                        Toast.makeText(this, "No recordings found", Toast.LENGTH_LONG).show();
                    } else {
                        showFilterDialog(devices);
                    }
                })
                .setCancelable(false)
                .show();
    }
    private void scanAndShowDevices() {
        loadingCard = findViewById(R.id.loading_card);
        loadingText = findViewById(R.id.loading_text);
        loadingCard.setVisibility(View.VISIBLE);
        loadingText.setText("Scanning folder…");

        new Thread(() -> {
            sessionCacheManager.scanAndLoadDevices(new SessionCacheManager.SessionLoadListener() {
                @Override
                public void onDevicesReady(List<String> devices) {
                    runOnUiThread(() -> {
                        loadingCard.setVisibility(View.GONE);
                        // Always show filter dialog – even if devices list is empty
                        showFilterDialog(devices);
                    });
                }

                @Override
                public void onLoadProgress(int current, int total) {
                    runOnUiThread(() -> loadingText.setText("Loading " + current + "/" + total + " files…"));
                }

                @Override
                public void onLoadComplete(List<RecordSample> samples, long startMs, long endMs) {
                    // Not used here
                }

                @Override
                public void onError(String message) {
                    runOnUiThread(() -> {
                        loadingCard.setVisibility(View.GONE);
                        Toast.makeText(AnalysisActivity.this, message, Toast.LENGTH_SHORT).show();
                    });
                }
            });
        }).start();
    }

    // ========== Live mode ==========

    private void startLiveMode() {
        if (liveManager == null) {
            liveManager = new LiveRecordingManager(this, this);
        }
        Set<String> savedAddresses = settingsManager.getLastSelectedDeviceAddresses();
        Map<String, String> savedNames = settingsManager.getLastSelectedDeviceNames();
        List<Pair<String, String>> devices = new ArrayList<>();
        for (String addr : savedAddresses) {
            String name = savedNames.get(addr);
            if (name != null) devices.add(new Pair<>(name, addr));
        }
        if (!devices.isEmpty()) liveManager.setSelectedDevices(devices);
        liveManager.start();
        currentMode = Mode.LIVE;
        showLiveModeUI();
    }

    private void stopLiveMode() {
        if (liveManager != null) {
            liveManager.stop();
            liveManager = null;
        }
        lastLoadedSamples = null;
        chartView.setSamples(null, 0, 0);
        mapHelper.plotSamples(null, null);
        trimpCard.updateForRange(0, 0, 0, 0, activeTrimpMethod, 0, 0, 0);
        liveHrText.setText("-- bpm");
        currentMode = Mode.HISTORY;
        showHistoryModeUI();
    }

    private void showLiveModeUI() {
        btnRecord.setVisibility(View.VISIBLE);
        deviceSpinner.setVisibility(View.VISIBLE);
        bottomControlBar.setVisibility(liveManager != null && liveManager.isRecording() ? View.VISIBLE : View.GONE);
        if (liveManager != null) {
            onConnectedDevicesChanged(liveManager.getConnectedDeviceNames());
        }
        // Hide filter icon in Live mode
        if (filterMenuItem != null) {
            filterMenuItem.setVisible(false);
        }
    }

    private void showHistoryModeUI() {
        btnRecord.setVisibility(View.VISIBLE);
        bottomControlBar.setVisibility(View.GONE);
        deviceSpinner.setVisibility(View.GONE);
        lastLoadedSamples = null;
        chartView.setSamples(null, 0, 0);
        mapHelper.plotSamples(null, null);
        trimpCard.updateForRange(0, 0, 0, 0, activeTrimpMethod, 0, 0, 0);
        // Show filter icon in History mode
        if (filterMenuItem != null) {
            filterMenuItem.setVisible(true);
        }
    }


    // ========== LiveRecordingListener callbacks ==========

    @Override
    public void onSamplesUpdated(List<RecordSample> samples) {
        AppLogger.d(TAG, "onSamplesUpdated called with " + (samples == null ? "null" : samples.size()) + " samples");
        if (samples == null || samples.isEmpty()) {
            runOnUiThread(() -> {
                lastLoadedSamples = null;
                chartView.setSamples(null, 0, 0);
                mapHelper.plotSamples(null, null);
                trimpCard.updateForRange(0, 0, 0, 0, activeTrimpMethod, 0, 0, 0);
            });
            return;
        }
        // Log first few heart rates for debugging
        StringBuilder hrLog = new StringBuilder("Heart rates: ");
        for (int i = 0; i < Math.min(5, samples.size()); i++) {
            hrLog.append(samples.get(i).heartRate).append(" ");
        }
        AppLogger.d(TAG, hrLog.toString());

        runOnUiThread(() -> {
            if (currentMode != Mode.LIVE) return;
            lastLoadedSamples = samples;
            long startMs = samples.get(0).timestampUtcMillis;
            long endMs = samples.get(samples.size() - 1).timestampUtcMillis;
            // Update chart regardless of map
            chartView.setSamples(samples, startMs, endMs);
            // Update map only if we have coordinates (otherwise skip)
            boolean hasValidLocation = false;
            for (RecordSample s : samples) {
                if (s.latitude != 0 || s.longitude != 0) {
                    hasValidLocation = true;
                    break;
                }
            }
            if (hasValidLocation) {
                int[] thresholds = getZoneThresholds();
                mapHelper.plotSamples(samples, thresholds);
                // Center on last location
                RecordSample last = samples.get(samples.size() - 1);
                if (last.latitude != 0 || last.longitude != 0) {
                    mapHelper.setCenter(last.latitude, last.longitude);
                    if (mapHelper.isOfflineOnly()) {
                        float accuracy = 0;
                        if (liveManager != null) {
                            Location loc = liveManager.getLastLocation();
                            if (loc != null && loc.hasAccuracy()) accuracy = loc.getAccuracy();
                        }
                        mapHelper.updateOfflineCursor(last.latitude, last.longitude, accuracy);
                    }
                }
            } else {
                // Still clear the map to avoid showing old track
                mapHelper.plotSamples(null, null);
            }
            // Trigger TRIMP recalculation
            long visibleStart = chartView.getVisibleStartTimeMs();
            long visibleEnd = chartView.getVisibleEndTimeMs();
            if (visibleStart == 0 || visibleEnd == 0) {
                visibleStart = startMs;
                visibleEnd = endMs;
            }
            List<RecordSample> visible = filterSamplesByTimeRange(samples, visibleStart, visibleEnd);
            if (!visible.isEmpty()) {
                calculateTrimpForRange(visible, visibleStart, visibleEnd);
            }
        });
    }

    @Override
    public void onHeartRateUpdate(String deviceName, int heartRate) {
        runOnUiThread(() -> {
            if (currentMode != Mode.LIVE) return;
            if (bottomControlBar.getVisibility() == View.VISIBLE) {
                liveHrText.setText(heartRate + " bpm");
                liveHrText.setTextColor(getZoneColorForHR(heartRate));
            }
        });
    }

    @Override
    public void onRecordingStateChanged(boolean isRecording, boolean isPaused) {
        runOnUiThread(() -> {
            if (isRecording) {
                if (currentMode != Mode.LIVE) {
                    startLiveMode();
                }
                bottomControlBar.setVisibility(View.VISIBLE);
                btnPauseResume.setText(isPaused ? "RESUME" : "PAUSE");
            } else {
                if (currentMode != Mode.HISTORY) {
                    stopLiveMode();
                }
                bottomControlBar.setVisibility(View.GONE);
            }
        });
    }

    @Override
    public void onConnectedDevicesChanged(List<String> deviceNames) {
        runOnUiThread(() -> {
            if (currentMode != Mode.LIVE) return;
            if (deviceNames == null || deviceNames.isEmpty()) {
                deviceSpinner.setVisibility(View.GONE);
                if (liveManager != null) {
                    liveManager.setSelectedDevice(null);
                }
                return;
            }
            // Normalize device names for display
            List<String> displayNames = new ArrayList<>();
            Map<String, String> originalMap = new HashMap<>();
            for (String dev : deviceNames) {
                String normalized = dev.replace('_', ' ').replaceAll("\\s+", " ").trim();
                displayNames.add(normalized);
                originalMap.put(normalized, dev);
            }
            if (displayNames.size() <= 1) {
                deviceSpinner.setVisibility(View.GONE);
                if (liveManager != null) {
                    liveManager.setSelectedDevice(deviceNames.get(0));
                }
            } else {
                deviceSpinner.setVisibility(View.VISIBLE);
                ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, displayNames);
                adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
                deviceSpinner.setAdapter(adapter);
                deviceSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                    @Override
                    public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                        String selectedDisplay = displayNames.get(position);
                        String original = originalMap.get(selectedDisplay);
                        if (liveManager != null && original != null) {
                            liveManager.setSelectedDevice(original);
                        }
                    }
                    @Override public void onNothingSelected(AdapterView<?> parent) {}
                });
                // Select first device by default
                String firstOriginal = deviceNames.get(0);
                if (liveManager != null) {
                    liveManager.setSelectedDevice(firstOriginal);
                }
            }
        });
    }

    private void startLocationUpdates() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            AppLogger.w(TAG, "Location permission not granted, cannot show current location");
            return;
        }
        if (locationManager == null) {
            locationManager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        }
        if (locationListener == null) {
            locationListener = new LocationListener() {
                @Override
                public void onLocationChanged(@NonNull Location location) {
                    currentLocation = location;
                    updateMapWithLocation(location);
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
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, locationListener);
            locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 1000, 0, locationListener);
            Location lastGps = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER);
            Location lastNet = locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
            if (lastGps != null) currentLocation = lastGps;
            else if (lastNet != null) currentLocation = lastNet;
            if (currentLocation != null) {
                updateMapWithLocation(currentLocation);
            }
        } catch (SecurityException e) {
            AppLogger.e(TAG, "SecurityException in startLocationUpdates", e);
        }
    }

    private void stopLocationUpdates() {
        if (locationListener != null && locationManager != null) {
            try {
                locationManager.removeUpdates(locationListener);
            } catch (SecurityException e) {
                AppLogger.e(TAG, "Error removing location updates", e);
            }
        }
        locationListener = null;
    }

    private void updateMapWithLocation(Location location) {
        if (mapHelper == null) return;
        mapHelper.setCurrentLocationForOffline(location);
        if (mapHelper.isOfflineOnly()) {
            mapHelper.updateOfflineCursor(location.getLatitude(), location.getLongitude(), location.getAccuracy());
            if (!hasCenteredMap) {
                mapHelper.zoomToCurrentLocation(location);
                hasCenteredMap = true;
            }
        } else {
            if (!hasCenteredMap) {
                mapHelper.zoomToCurrentLocation();
                hasCenteredMap = true;
            }
        }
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

    private void saveFolderUri(Uri uri) {
        getPreferences(MODE_PRIVATE).edit().putString(PREFS_KEY_FOLDER_URI, uri.toString()).apply();
    }

    private void showFilterDialog(List<String> devices) {
        // Normalize device names
        List<String> displayDevices = new ArrayList<>();
        Map<String, String> originalMap = new HashMap<>();
        for (String dev : devices) {
            String normalized = dev.replace('_', ' ').replaceAll("\\s+", " ").trim();
            displayDevices.add(normalized);
            originalMap.put(normalized, dev);
        }

        // If empty, add placeholder and set flag
        boolean isEmpty = displayDevices.isEmpty();
        if (isEmpty) {
            displayDevices.add("No recordings found – tap 'Change recordings folder'");
            originalMap.put("No recordings found – tap 'Change recordings folder'", "");
        }

        String lastDeviceRaw = settingsManager.getAnalysisLastDevice();
        String lastDeviceDisplay = lastDeviceRaw != null ? lastDeviceRaw.replace('_', ' ').replaceAll("\\s+", " ").trim() : null;
        int deviceIndex = lastDeviceDisplay != null ? displayDevices.indexOf(lastDeviceDisplay) : 0;
        if (deviceIndex < 0) deviceIndex = 0;

        long savedStart = settingsManager.getAnalysisStartMillis();
        long savedEnd   = settingsManager.getAnalysisEndMillis();
        if (savedStart > 0 && savedEnd > 0) {
            startCal.setTimeInMillis(savedStart);
            endCal.setTimeInMillis(savedEnd);
        }

        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(32, 16, 32, 16);

        // Change folder button – always visible
        MaterialButton btnChangeFolder = new MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        btnChangeFolder.setText("Change recordings folder");
        btnChangeFolder.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            folderPickerLauncher.launch(intent);
            if (filterDialog != null) filterDialog.dismiss();
        });
        layout.addView(btnChangeFolder);

        // Device spinner
        TextView tvDevice = new TextView(this);
        tvDevice.setText("Device:");
        layout.addView(tvDevice);
        Spinner deviceSpinnerDialog = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, displayDevices);
        deviceSpinnerDialog.setAdapter(adapter);
        deviceSpinnerDialog.setSelection(deviceIndex);
        if (isEmpty) deviceSpinnerDialog.setEnabled(false);
        layout.addView(deviceSpinnerDialog);

        // Start date
        TextView tvStart = new TextView(this);
        tvStart.setText("Start date:");
        layout.addView(tvStart);
        MaterialButton btnStartDate = new MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        btnStartDate.setText(sdf.format(startCal.getTime()));
        layout.addView(btnStartDate);

        // End date
        TextView tvEnd = new TextView(this);
        tvEnd.setText("End date:");
        layout.addView(tvEnd);
        MaterialButton btnEndDate = new MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        btnEndDate.setText(sdf.format(endCal.getTime()));
        layout.addView(btnEndDate);

        // Date pickers (only enabled if not empty)
        if (!isEmpty) {
            btnStartDate.setOnClickListener(v -> {
                String selectedDisplay = (String) deviceSpinnerDialog.getSelectedItem();
                String selectedDeviceRaw = originalMap.get(selectedDisplay);
                if (selectedDeviceRaw == null || selectedDeviceRaw.isEmpty()) return;
                Set<LocalDate> datesWithData = sessionCacheManager.getDatesWithDataForDevice(selectedDeviceRaw);
                new CustomCalendarDialog(this, startCal, datesWithData, selectedCal -> {
                    startCal.setTimeInMillis(selectedCal.getTimeInMillis());
                    startCal.set(Calendar.HOUR_OF_DAY, 0);
                    startCal.set(Calendar.MINUTE, 0);
                    startCal.set(Calendar.SECOND, 0);
                    startCal.set(Calendar.MILLISECOND, 0);
                    btnStartDate.setText(sdf.format(startCal.getTime()));
                    if (startCal.after(endCal)) {
                        endCal.setTimeInMillis(selectedCal.getTimeInMillis());
                        endCal.set(Calendar.HOUR_OF_DAY, 23);
                        endCal.set(Calendar.MINUTE, 59);
                        endCal.set(Calendar.SECOND, 59);
                        btnEndDate.setText(sdf.format(endCal.getTime()));
                    }
                }).show();
            });

            btnEndDate.setOnClickListener(v -> {
                String selectedDisplay = (String) deviceSpinnerDialog.getSelectedItem();
                String selectedDeviceRaw = originalMap.get(selectedDisplay);
                if (selectedDeviceRaw == null || selectedDeviceRaw.isEmpty()) return;
                Set<LocalDate> datesWithData = sessionCacheManager.getDatesWithDataForDevice(selectedDeviceRaw);
                new CustomCalendarDialog(this, endCal, datesWithData, selectedCal -> {
                    endCal.setTimeInMillis(selectedCal.getTimeInMillis());
                    endCal.set(Calendar.HOUR_OF_DAY, 23);
                    endCal.set(Calendar.MINUTE, 59);
                    endCal.set(Calendar.SECOND, 59);
                    endCal.set(Calendar.MILLISECOND, 999);
                    btnEndDate.setText(sdf.format(endCal.getTime()));
                }).show();
            });
        } else {
            // Disable date pickers when no devices
            btnStartDate.setEnabled(false);
            btnEndDate.setEnabled(false);
        }

        filterDialog = new AlertDialog.Builder(this)
                .setTitle("Select session")
                .setView(layout)
                .setPositiveButton("OK", (dialog, which) -> {
                    if (isEmpty) {
                        Toast.makeText(this, "No recordings available. Use 'Change recordings folder'.", Toast.LENGTH_LONG).show();
                        return;
                    }
                    String selectedDisplay = (String) deviceSpinnerDialog.getSelectedItem();
                    String selectedDeviceRaw = originalMap.get(selectedDisplay);
                    if (selectedDeviceRaw == null || selectedDeviceRaw.isEmpty()) {
                        Toast.makeText(this, "No device selected", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    long startMillis = startCal.getTimeInMillis();
                    long endMillis = endCal.getTimeInMillis();
                    settingsManager.setAnalysisLastDevice(selectedDeviceRaw);
                    settingsManager.setAnalysisStartMillis(startMillis);
                    settingsManager.setAnalysisEndMillis(endMillis);
                    loadSessions(selectedDeviceRaw, startMillis, endMillis);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void loadSessions(String deviceFilter, long startTime, long endTime) {
        loadingCard.setVisibility(View.VISIBLE);
        loadingText.setText("Loading 0/0 files…");
        sessionCacheManager.loadSessions(deviceFilter, startTime, endTime,
                new SessionCacheManager.SessionLoadListener() {
                    @Override public void onDevicesReady(List<String> devices) {}
                    @Override public void onLoadProgress(int current, int total) {
                        runOnUiThread(() -> loadingText.setText("Loading " + current + "/" + total + " files…"));
                    }
                    @Override public void onLoadComplete(List<RecordSample> samples, long startMs, long endMs) {
                        runOnUiThread(() -> {
                            loadingCard.setVisibility(View.GONE);
                            if (samples == null || samples.isEmpty()) {
                                Toast.makeText(AnalysisActivity.this, "No samples for this filter", Toast.LENGTH_SHORT).show();
                                return;
                            }
                            lastLoadedSamples = samples;
                            // REMOVED: setTitle with date range (user requested removal)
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

    private void calculateTrimpForRange(List<RecordSample> samples, long startMs, long endMs) {
        if (samples == null || samples.isEmpty()) {
            runOnUiThread(() -> trimpCard.updateForRange(0, 0, 0, 0, activeTrimpMethod, 0, 0, 0));
            return;
        }

        // Compute extra metrics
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

        org.ojrandom.paiesque.calculation.trimp.TrimpCalculator calculator =
                new org.ojrandom.paiesque.calculation.trimp.TrimpCalculator(
                        settingsManager.getManualRHR(),
                        settingsManager.getManualHrmax(),
                        settingsManager);

        org.ojrandom.paiesque.calculation.trimp.TrimpCalculator.DailyTrimpResult result =
                calculator.calculateDailyTrimp(points, activeTrimpMethod);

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
        // Ensure lt is not zero to avoid division issues
        if (lt <= 0) {
            lt = 100; // fallback
        }
        int low = (int)(lt * 0.85);
        int high = (int)(lt * 1.05);
        // Ensure values are reasonable
        if (thrBpm < 30) thrBpm = 60;
        if (low < thrBpm) low = thrBpm + 1;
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

    private List<RecordSample> filterSamplesByTimeRange(List<RecordSample> allSamples, long startMs, long endMs) {
        if (allSamples == null) return new ArrayList<>();
        List<RecordSample> filtered = new ArrayList<>();
        for (RecordSample s : allSamples) {
            if (s.timestampUtcMillis >= startMs && s.timestampUtcMillis <= endMs) {
                filtered.add(s);
            }
        }
        return filtered;
    }

    // ========== MapSettingsListener methods ==========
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
        android.widget.LinearLayout layout = new android.widget.LinearLayout(this);
        layout.setOrientation(android.widget.LinearLayout.VERTICAL);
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

        filterMenuItem = menu.findItem(R.id.action_filter);
        // Initial visibility based on current mode
        if (filterMenuItem != null) {
            filterMenuItem.setVisible(currentMode == Mode.HISTORY);
        }
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int itemId = item.getItemId();
        if (itemId == R.id.action_filter) {
            if (sessionCacheManager == null) {
                showFolderPickerDialog();
            } else {
                // Always scan the folder to pick up new recordings
                scanAndShowDevices();
            }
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

        android.widget.LinearLayout layout = new android.widget.LinearLayout(this);
        layout.setOrientation(android.widget.LinearLayout.VERTICAL);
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

    private static class CustomCalendarDialog {
        private final Context context;
        private Calendar currentMonth;
        private final Set<LocalDate> recordingDates;
        private final OnDateSelectedListener listener;
        private AlertDialog dialog;

        interface OnDateSelectedListener {
            void onDateSelected(Calendar selectedCal);
        }

        CustomCalendarDialog(Context context, Calendar initialCal, Set<LocalDate> dates, OnDateSelectedListener listener) {
            this.context = context;
            this.currentMonth = (Calendar) initialCal.clone();
            this.currentMonth.set(Calendar.DAY_OF_MONTH, 1);
            this.recordingDates = dates;
            this.listener = listener;
        }

        void show() {
            View view = LayoutInflater.from(context).inflate(R.layout.dialog_calendar, null);
            TextView tvMonthYear = view.findViewById(R.id.tv_month_year);
            LinearLayout gridContainer = view.findViewById(R.id.grid_container);
            ImageButton btnPrev = view.findViewById(R.id.btn_prev_month);
            ImageButton btnNext = view.findViewById(R.id.btn_next_month);

            btnPrev.setOnClickListener(v -> {
                currentMonth.add(Calendar.MONTH, -1);
                refreshGrid(tvMonthYear, gridContainer);
            });
            btnNext.setOnClickListener(v -> {
                currentMonth.add(Calendar.MONTH, 1);
                refreshGrid(tvMonthYear, gridContainer);
            });

            refreshGrid(tvMonthYear, gridContainer);

            dialog = new AlertDialog.Builder(context)
                    .setView(view)
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        }

        private void refreshGrid(TextView tvMonthYear, LinearLayout gridContainer) {
            SimpleDateFormat monthFmt = new SimpleDateFormat("MMMM yyyy", Locale.getDefault());
            tvMonthYear.setText(monthFmt.format(currentMonth.getTime()));

            gridContainer.removeAllViews();

            int year = currentMonth.get(Calendar.YEAR);
            int month = currentMonth.get(Calendar.MONTH);

            Calendar firstDay = (Calendar) currentMonth.clone();
            firstDay.set(Calendar.DAY_OF_MONTH, 1);
            int dayOfWeek = firstDay.get(Calendar.DAY_OF_WEEK);
            int offset = (dayOfWeek == Calendar.SUNDAY) ? 6 : dayOfWeek - 2;

            int daysInMonth = firstDay.getActualMaximum(Calendar.DAY_OF_MONTH);
            int totalCells = offset + daysInMonth;
            int rows = (int) Math.ceil(totalCells / 7.0);

            LocalDate today = LocalDate.now();

            int cellIndex = 0;
            for (int r = 0; r < rows; r++) {
                LinearLayout rowLayout = new LinearLayout(context);
                rowLayout.setOrientation(LinearLayout.HORIZONTAL);
                rowLayout.setWeightSum(7);
                rowLayout.setLayoutParams(new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

                for (int c = 0; c < 7; c++) {
                    cellIndex++;
                    View cell;

                    if (cellIndex <= offset || cellIndex > offset + daysInMonth) {
                        cell = new View(context);
                        LinearLayout.LayoutParams cellParams = new LinearLayout.LayoutParams(
                                0, dpToPx(44), 1f);
                        cell.setLayoutParams(cellParams);
                    } else {
                        int day = cellIndex - offset;
                        Calendar cellCal = (Calendar) currentMonth.clone();
                        cellCal.set(Calendar.DAY_OF_MONTH, day);
                        LocalDate date = LocalDate.of(year, month + 1, day);
                        boolean isFuture = date.isAfter(today);

                        LinearLayout dayLayout = new LinearLayout(context);
                        dayLayout.setOrientation(LinearLayout.VERTICAL);
                        dayLayout.setGravity(Gravity.CENTER);
                        dayLayout.setClickable(!isFuture);
                        dayLayout.setFocusable(!isFuture);
                        LinearLayout.LayoutParams cellParams = new LinearLayout.LayoutParams(
                                0, dpToPx(44), 1f);
                        dayLayout.setLayoutParams(cellParams);

                        TextView dayView = new TextView(context);
                        dayView.setText(String.valueOf(day));
                        dayView.setGravity(Gravity.CENTER);
                        dayView.setTextSize(16);

                        boolean nightMode = (context.getResources().getConfiguration().uiMode
                                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
                        int textColor;
                        if (isFuture) {
                            textColor = nightMode ? 0x66FFFFFF : 0x66000000;
                        } else {
                            textColor = nightMode ? Color.WHITE : Color.BLACK;
                        }
                        dayView.setTextColor(textColor);
                        dayLayout.addView(dayView);

                        if (recordingDates != null && recordingDates.contains(date)) {
                            AppLogger.d("CustomCalendar", "Date " + date + " has recording, showing dot");
                            View dot = new View(context);
                            dot.setBackgroundResource(R.drawable.date_dot);
                            LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(
                                    dpToPx(8), dpToPx(8));
                            dotParams.gravity = Gravity.CENTER;
                            dot.setLayoutParams(dotParams);
                            if (isFuture) dot.setAlpha(0.4f);
                            dayLayout.addView(dot);
                        } else {
                            View spacer = new View(context);
                            LinearLayout.LayoutParams spacerParams = new LinearLayout.LayoutParams(
                                    dpToPx(8), dpToPx(8));
                            spacer.setLayoutParams(spacerParams);
                            dayLayout.addView(spacer);
                        }

                        if (!isFuture) {
                            TypedValue bg = new TypedValue();
                            context.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, bg, true);
                            dayLayout.setBackgroundResource(bg.resourceId);
                        }

                        Calendar selectedCal = (Calendar) cellCal.clone();
                        dayLayout.setOnClickListener(v -> {
                            if (!isFuture) {
                                listener.onDateSelected(selectedCal);
                                if (dialog != null) dialog.dismiss();
                            }
                        });

                        cell = dayLayout;
                    }
                    rowLayout.addView(cell);
                }
                gridContainer.addView(rowLayout);
            }
        }

        private int dpToPx(int dp) {
            return (int) (dp * context.getResources().getDisplayMetrics().density + 0.5f);
        }
    }

    public void selectOfflineMap(MapHelper.OfflineMapItem item) {
        if (mapHelper != null) {
            mapHelper.selectOfflineMap(item);
        }
    }
}