package org.ojrandom.paiesque.analysis;

import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.text.InputType;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.documentfile.provider.DocumentFile;
import com.google.android.material.button.MaterialButton;
import org.maplibre.android.offline.OfflineManager;
import org.maplibre.android.offline.OfflineRegion;
import org.ojrandom.paiesque.PaiesqueApplication;
import org.ojrandom.paiesque.R;
import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.data.models.HRPoint;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.managers.DataManager;
import org.ojrandom.paiesque.managers.SettingsManager;

import java.io.*;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.Executors;

public class AnalysisActivity extends AppCompatActivity
        implements MapSettingsDialogFragment.MapSettingsListener {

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
    private long cacheMaxBytes = 250 * 1024 * 1024;
    private BroadcastReceiver downloadCompleteReceiver;

    private AlertDialog filterDialog;
    private Calendar startCal;
    private Calendar endCal;

    private List<TileServerConfig> allTileServers;
    private SessionCacheManager sessionCacheManager;

    private MapSettingsDialogFragment currentMapSettingsDialog;

    private final java.util.concurrent.ExecutorService trimpExecutor =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private java.util.concurrent.Future<?> currentTrimpTask;
    private final Object trimpTaskLock = new Object();

    private List<RecordSample> lastLoadedSamples;


    private final ActivityResultLauncher<Intent> folderPickerLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(),
                    result -> {
                        if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                            Uri treeUri = result.getData().getData();
                            if (treeUri != null) {
                                getContentResolver().takePersistableUriPermission(treeUri,
                                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
                                saveFolderUri(treeUri);
                                folderUri = treeUri;
                                sessionCacheManager = new SessionCacheManager(this, folderUri,
                                        new File(getFilesDir(), "analysis_cache.json"),
                                        new AnalysisCacheDbHelper(this));
                                scanAndShowDevices();
                            }
                        } else {
                            Toast.makeText(this, "Access denied – only recently recorded sessions are available", Toast.LENGTH_LONG).show();
                            List<String> devices = SessionCacheManager.getAvailableDevicesFromMediaStore(this);
                            showFilterDialog(devices);
                        }
                    });

    private final ActivityResultLauncher<String[]> importMapLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenMultipleDocuments(),
                    uris -> {
                        if (uris != null) {
                            for (Uri uri : uris) {
                                mapHelper.importMapFile(uri);
                            }
                            // Refresh the dialog to show the newly imported files
                            showMapSettingsDialog();
                        }
                    });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_analysis);

        setSupportActionBar(findViewById(R.id.toolbar));
        if (getSupportActionBar() != null) {
            getSupportActionBar().setTitle("Session Analysis");
        }

        startCal = Calendar.getInstance();
        startCal.set(Calendar.HOUR_OF_DAY, 0);
        startCal.set(Calendar.MINUTE, 0);
        startCal.set(Calendar.SECOND, 0);
        startCal.set(Calendar.MILLISECOND, 0);

        endCal = Calendar.getInstance();
        endCal.set(Calendar.HOUR_OF_DAY, 23);
        endCal.set(Calendar.MINUTE, 59);
        endCal.set(Calendar.SECOND, 59);
        endCal.set(Calendar.MILLISECOND, 999);

        loadingCard = findViewById(R.id.loading_card);
        loadingText = findViewById(R.id.loading_text);

        dataManager = ((PaiesqueApplication) getApplication()).getDataManager();
        settingsManager = dataManager.getSettingsManager();
        activeTrimpMethod = settingsManager.getTrimpMethod();

        // Chart view
        chartView = findViewById(R.id.chart_view);
        String m1 = settingsManager.getAnalysisMetric1();
        String m2 = settingsManager.getAnalysisMetric2();
        List<SessionChartView.Metric> restoredMetrics = new ArrayList<>();
        try { if (m1 != null && !m1.isEmpty()) restoredMetrics.add(SessionChartView.Metric.valueOf(m1)); } catch (IllegalArgumentException ignored) {}
        try { if (m2 != null && !m2.isEmpty()) restoredMetrics.add(SessionChartView.Metric.valueOf(m2)); } catch (IllegalArgumentException ignored) {}
        if (restoredMetrics.isEmpty()) {
            restoredMetrics.add(SessionChartView.Metric.HR);
            restoredMetrics.add(SessionChartView.Metric.SPEED);
        }
        chartView.setActiveMetrics(restoredMetrics);
        chartView.setCursorChangeListener(offset -> {
            if (mapHelper != null) mapHelper.updateMarkerToTime(offset);
        });

        // Dynamic TRIMP visible‑range listener
        chartView.setOnVisibleRangeChangedListener((startMs, endMs) -> {
            // Compute visible timestamps by scanning all loaded samples
            if (lastLoadedSamples == null || lastLoadedSamples.isEmpty()) {
                runOnUiThread(() -> trimpCard.updateForRange(0, 0, 0, 0, activeTrimpMethod));
                return;
            }

            long minVisible = Long.MAX_VALUE;
            long maxVisible = Long.MIN_VALUE;
            int leftEdge = chartView.getMargin();
            int rightEdge = leftEdge + chartView.getContentWidth();

            for (RecordSample s : lastLoadedSamples) {
                float x = chartView.computeVirtualX(s.timestampUtcMillis);
                if (x >= leftEdge && x <= rightEdge) {
                    if (s.timestampUtcMillis < minVisible) minVisible = s.timestampUtcMillis;
                    if (s.timestampUtcMillis > maxVisible) maxVisible = s.timestampUtcMillis;
                }
            }

            if (minVisible == Long.MAX_VALUE || maxVisible == Long.MIN_VALUE) {
                runOnUiThread(() -> trimpCard.updateForRange(0, 0, 0, 0, activeTrimpMethod));
                return;
            }

            // Create final copies for lambda capture
            final long visibleStart = minVisible;
            final long visibleEnd = maxVisible;

            SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
            AppLogger.d(TAG, "Computed visible range: " + sdf.format(new Date(visibleStart)) + " to " + sdf.format(new Date(visibleEnd)));

            // Filter samples by this exact time range
            List<RecordSample> filtered = filterSamplesByTimeRange(lastLoadedSamples, visibleStart, visibleEnd);
            if (filtered.isEmpty()) {
                runOnUiThread(() -> trimpCard.updateForRange(0, 0, 0, 0, activeTrimpMethod));
                return;
            }

            // Log first/last HR values
            StringBuilder hrLog = new StringBuilder("Filtered HR (first 5): ");
            for (int i = 0; i < Math.min(5, filtered.size()); i++) {
                hrLog.append(filtered.get(i).heartRate).append(" ");
            }
            hrLog.append("(last 5): ");
            for (int i = Math.max(0, filtered.size() - 5); i < filtered.size(); i++) {
                hrLog.append(filtered.get(i).heartRate).append(" ");
            }
            AppLogger.d(TAG, hrLog.toString());

            final List<RecordSample> snapshot = new ArrayList<>(filtered);
            synchronized (trimpTaskLock) {
                if (currentTrimpTask != null && !currentTrimpTask.isDone()) {
                    currentTrimpTask.cancel(true);
                }
                currentTrimpTask = trimpExecutor.submit(() ->
                        calculateTrimpForRange(snapshot, visibleStart, visibleEnd)
                );
            }
        });

        // Map views
        org.maplibre.android.maps.MapView onlineMapView = findViewById(R.id.map_view);
        org.mapsforge.map.android.view.MapView offlineMapView = findViewById(R.id.map_view_offline);
        mapHelper = new MapHelper(this, onlineMapView, offlineMapView, !isNetworkAvailable());
        mapHelper.setOfflineScanListener(num -> runOnUiThread(() -> offlineScanComplete = true));

        OfflineManager.getInstance(this).listOfflineRegions(
                new OfflineManager.ListOfflineRegionsCallback() {
                    @Override public void onList(OfflineRegion[] offlineRegions) { }
                    @Override public void onError(String error) { }
                });

        trimpCard = findViewById(R.id.trimp_card);
        trimpCard.setVisibility(settingsManager.getAnalysisShowTrimp() ? View.VISIBLE : View.GONE);

        // Tile servers
        allTileServers = TileServerConfig.load(settingsManager);
        selectedTileServerName = settingsManager.getStringSetting(
                AppConstants.Settings.KEY_ANALYSIS_TILE_SERVER,
                allTileServers.isEmpty() ? "OpenStreetMap Standard" : allTileServers.get(0).name);
        applyTileServer(selectedTileServerName);

        // Online tile cache is managed automatically by MapLibre (default 50 MB)

        registerDownloadReceiver();

        // Try to use a previously selected SAF folder; otherwise fall back to MediaStore
        String savedRecordingUri = getPreferences(MODE_PRIVATE).getString(PREFS_KEY_FOLDER_URI, null);
        boolean usedSaf = false;
        if (savedRecordingUri != null) {
            folderUri = Uri.parse(savedRecordingUri);
            try {
                DocumentFile doc = DocumentFile.fromTreeUri(this, folderUri);
                if (doc != null && doc.exists() && doc.canRead()) {
                    usedSaf = true;
                    sessionCacheManager = new SessionCacheManager(this, folderUri,
                            new File(getFilesDir(), "analysis_cache.json"),
                            new AnalysisCacheDbHelper(this));
                    scanAndShowDevices();
                }
            } catch (Exception e) { /* permission lost, fall back to MediaStore */ }
        }

        if (!usedSaf) {
            // No valid SAF folder – use MediaStore (same location as recording exports)
            List<String> devices = SessionCacheManager.getAvailableDevicesFromMediaStore(this);
            showFilterDialog(devices);
        }
    }

    // ---------- MapSettingsListener implementations ----------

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
    @Override public void onCatalogDownload() {
        showCatalogDownloadDialog();
    }
    @Override public List<TileServerConfig> getTileServers() { return allTileServers; }
    @Override public String getSelectedTileServerName() { return selectedTileServerName; }
    @Override public List<MapHelper.OfflineMapItem> getOfflineMapItems() { return mapHelper.getAvailableOfflineMaps(); }

    // ---------- Helper methods (unchanged from original) ----------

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
        // Dismiss the currently open dialog if any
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

    private void scanAndShowDevices() {
        loadingCard.setVisibility(View.VISIBLE);
        loadingText.setText("Scanning folder…");

        Executors.newSingleThreadExecutor().execute(() -> {
            sessionCacheManager.scanAndLoadDevices(new SessionCacheManager.SessionLoadListener() {
                @Override public void onDevicesReady(List<String> devices) {
                    runOnUiThread(() -> {
                        loadingCard.setVisibility(View.GONE);
                        if (devices.isEmpty()) {
                            Toast.makeText(AnalysisActivity.this, "No recordings found in this folder", Toast.LENGTH_LONG).show();
                            showFolderPickerDialog();
                        } else {
                            showFilterDialog(devices);
                        }
                    });
                }
                @Override public void onLoadProgress(int current, int total) {}
                @Override public void onLoadComplete(List<RecordSample> samples, long startMs, long endMs) {
                    runOnUiThread(() -> {
                        loadingCard.setVisibility(View.GONE);
                        if (samples == null || samples.isEmpty()) {
                            Toast.makeText(AnalysisActivity.this, "No samples for this filter", Toast.LENGTH_SHORT).show();
                            List<String> devices = SessionCacheManager.getAvailableDevicesFromMediaStore(AnalysisActivity.this);
                            showFilterDialog(devices);
                            return;
                        }
                        lastLoadedSamples = samples;   // <-- store for dynamic TRIMP
                        SimpleDateFormat titleFmt = new SimpleDateFormat("MM.dd.", Locale.US);
                        if (getSupportActionBar() != null) {
                            getSupportActionBar().setTitle(titleFmt.format(new Date(startMs)) +
                                    " – " + titleFmt.format(new Date(endMs)));
                        }
                        mapHelper.plotSamples(samples, getZoneThresholds());
                        chartView.setSamples(samples, startMs, endMs);
                        chartView.setZoneThresholds(lowBoundary(), highBoundary());
                        chartView.invalidate();
                        trimpCard.update(samples, settingsManager, activeTrimpMethod);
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
        });
    }

    private void showFolderPickerDialog() {
        new AlertDialog.Builder(this)
                .setTitle("Grant folder access")
                .setMessage("To see all recorded sessions, please select the\nDocuments/Paiesque/Recordings folder.\n\nThis is required only once.")
                .setPositiveButton("Select folder", (d, w) -> {
                    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    folderPickerLauncher.launch(intent);
                })
                .setNegativeButton("Skip", (d, w) -> showFilterDialog(SessionCacheManager.getAvailableDevicesFromMediaStore(this)))
                .setCancelable(false)
                .show();
    }

    private void showFilterDialog(List<String> devices) {
        if (devices.isEmpty()) {
            Toast.makeText(this, "No recordings found", Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        String lastDevice = settingsManager.getAnalysisLastDevice();
        int deviceIndex = devices.indexOf(lastDevice);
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

        MaterialButton btnChangeFolder = new MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        btnChangeFolder.setText("Change recordings folder");
        btnChangeFolder.setOnClickListener(v -> {
            filterDialog.dismiss();
            showFolderPickerDialog();
        });
        layout.addView(btnChangeFolder);

        TextView tvDevice = new TextView(this);
        tvDevice.setText("Device:");
        layout.addView(tvDevice);
        Spinner deviceSpinner = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, devices);
        deviceSpinner.setAdapter(adapter);
        deviceSpinner.setSelection(deviceIndex);
        layout.addView(deviceSpinner);

        TextView tvStart = new TextView(this);
        tvStart.setText("Start date:");
        layout.addView(tvStart);
        MaterialButton btnStartDate = new MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        TextView tvEnd = new TextView(this);
        tvEnd.setText("End date:");
        MaterialButton btnEndDate = new MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        layout.addView(btnStartDate);
        layout.addView(tvEnd);
        layout.addView(btnEndDate);
        btnStartDate.setText(sdf.format(startCal.getTime()));
        btnEndDate.setText(sdf.format(endCal.getTime()));

        btnStartDate.setOnClickListener(v -> {
            String selectedDevice = (String) deviceSpinner.getSelectedItem();
            Set<LocalDate> datesWithData = sessionCacheManager.getDatesWithDataForDevice(selectedDevice);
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
            String selectedDevice = (String) deviceSpinner.getSelectedItem();
            Set<LocalDate> datesWithData = sessionCacheManager.getDatesWithDataForDevice(selectedDevice);
            new CustomCalendarDialog(this, endCal, datesWithData, selectedCal -> {
                endCal.setTimeInMillis(selectedCal.getTimeInMillis());
                endCal.set(Calendar.HOUR_OF_DAY, 23);
                endCal.set(Calendar.MINUTE, 59);
                endCal.set(Calendar.SECOND, 59);
                endCal.set(Calendar.MILLISECOND, 999);
                btnEndDate.setText(sdf.format(endCal.getTime()));
            }).show();
        });

        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle("Select session")
                .setView(layout)
                .setPositiveButton("OK", (dialog, which) -> {
                    String device = (String) deviceSpinner.getSelectedItem();
                    long startMillis = startCal.getTimeInMillis();
                    long endMillis = endCal.getTimeInMillis();
                    settingsManager.setAnalysisLastDevice(device);
                    settingsManager.setAnalysisStartMillis(startMillis);
                    settingsManager.setAnalysisEndMillis(endMillis);
                    dialog.dismiss();
                    loadSessions(device, startMillis, endMillis);
                })
                .setNegativeButton("Cancel", (dialog, which) -> dialog.dismiss());
        filterDialog = builder.show();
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
                                List<String> devices = SessionCacheManager.getAvailableDevicesFromMediaStore(AnalysisActivity.this);
                                showFilterDialog(devices);
                                return;
                            }
                            lastLoadedSamples = samples;   // <-- store for dynamic TRIMP
                            SimpleDateFormat titleFmt = new SimpleDateFormat("MM.dd.", Locale.US);
                            if (getSupportActionBar() != null) {
                                getSupportActionBar().setTitle(titleFmt.format(new Date(startMs)) +
                                        " – " + titleFmt.format(new Date(endMs)));
                            }
                            mapHelper.plotSamples(samples, getZoneThresholds());
                            chartView.setSamples(samples, startMs, endMs);
                            chartView.setZoneThresholds(lowBoundary(), highBoundary());
                            chartView.invalidate();
                            trimpCard.update(samples, settingsManager, activeTrimpMethod);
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
            runOnUiThread(() -> trimpCard.updateForRange(0, 0, 0, 0, activeTrimpMethod));
            return;
        }

        // Convert to HRPoint list
        java.time.ZoneId zone = java.time.ZoneId.systemDefault();
        List<org.ojrandom.paiesque.data.models.HRPoint> points = new ArrayList<>();
        for (RecordSample s : samples) {
            java.time.ZonedDateTime zdt = java.time.Instant.ofEpochMilli(s.timestampUtcMillis).atZone(zone);
            points.add(new org.ojrandom.paiesque.data.models.HRPoint(zdt, s.heartRate, null));
        }

        // Log heart rate statistics
        int minHr = Integer.MAX_VALUE, maxHr = Integer.MIN_VALUE;
        double sumHr = 0;
        int lowCount = 0, modCount = 0, highCount = 0;
        for (org.ojrandom.paiesque.data.models.HRPoint p : points) {
            int hr = p.getHeartRate();
            if (hr > 0) {
                minHr = Math.min(minHr, hr);
                maxHr = Math.max(maxHr, hr);
                sumHr += hr;
                // Zone boundaries based on LT=158 (low<134, moderate 134-166, high>166)
                if (hr < 134) lowCount++;
                else if (hr < 166) modCount++;
                else highCount++;
            }
        }
        double avgHr = points.size() > 0 ? sumHr / points.size() : 0;
        AppLogger.d(TAG, String.format("HR stats: min=%d, max=%d, avg=%.1f, low=%d, mod=%d, high=%d",
                minHr, maxHr, avgHr, lowCount, modCount, highCount));

        org.ojrandom.paiesque.calculation.trimp.TrimpCalculator calculator =
                new org.ojrandom.paiesque.calculation.trimp.TrimpCalculator(
                        settingsManager.getManualRHR(),
                        settingsManager.getManualHrmax(),
                        settingsManager);

        org.ojrandom.paiesque.calculation.trimp.TrimpCalculator.DailyTrimpResult result =
                calculator.calculateDailyTrimp(points, activeTrimpMethod);

        runOnUiThread(() -> trimpCard.updateForRange(
                result.totalTrimp, result.secondsLow, result.secondsModerate, result.secondsHigh, activeTrimpMethod));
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
        final CheckBox[] boxes = new CheckBox[5];
        for (int i = 0; i < 5; i++) {
            CheckBox cb = new CheckBox(this);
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
        CheckBox cbElapsed = new CheckBox(this);
        cbElapsed.setText("Show elapsed time");
        cbElapsed.setChecked(chartView.isShowElapsed());
        layout.addView(cbElapsed);

        // NEW: Compress gaps checkbox (default on)
        CheckBox cbCompressGaps = new CheckBox(this);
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

    private boolean isNetworkAvailable() {
        android.net.ConnectivityManager cm = (android.net.ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        android.net.NetworkInfo ni = cm.getActiveNetworkInfo();
        return ni != null && ni.isConnectedOrConnecting();
    }

    private int[] getZoneThresholds() {
        int thrBpm = settingsManager.getTrimpThresholdBpm(activeTrimpMethod);
        double lt = settingsManager.getHrLt();
        return new int[]{thrBpm, (int)(lt*0.85), (int)(lt*1.05)};
    }

    private int lowBoundary() { return (int)(settingsManager.getHrLt() * 0.85); }
    private int highBoundary() { return (int)(settingsManager.getHrLt() * 1.05); }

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
        AppLogger.d(TAG, "moveDownloadToInternalDir called for downloadId=" + downloadId);
        DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
        Uri downloadedUri = dm.getUriForDownloadedFile(downloadId);
        if (downloadedUri == null) {
            AppLogger.e(TAG, "Downloaded URI is null for id " + downloadId);
            return;
        }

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

        try (InputStream in = getContentResolver().openInputStream(downloadedUri);
             OutputStream out = new FileOutputStream(outFile)) {
            byte[] buf = new byte[65536];
            int len;
            while ((len = in.read(buf)) > 0) out.write(buf, 0, len);
            out.flush();
            AppLogger.i(TAG, "Successfully moved downloaded file to " + outFile.getAbsolutePath());
            dm.remove(downloadId);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error moving downloaded file", e);
            Toast.makeText(this, "Failed to import downloaded map", Toast.LENGTH_SHORT).show();
        }
    }

    private String humanReadableByteCount(long bytes) {
        if (bytes < 1024) return bytes + " B";
        int exp = (int) (Math.log(bytes) / Math.log(1024));
        String pre = "KMGTPE".charAt(exp - 1) + "";
        return String.format("%.1f %sB", bytes / Math.pow(1024, exp), pre);
    }

    @Override
    protected void onDestroy() {
        unregisterDownloadReceiver();
        if (trimpExecutor != null) trimpExecutor.shutdownNow();
        super.onDestroy();
        if (mapHelper != null) mapHelper.onDestroy();
    }

    @Override
    protected void onResume() {
        super.onResume();
        checkAndMoveCompletedDownload();
        mapHelper.verifyOfflineMapStillExists();
    }

    @Override public boolean onCreateOptionsMenu(android.view.Menu menu) {
        getMenuInflater().inflate(R.menu.analysis_menu, menu);
        android.view.MenuItem trimpItem = menu.findItem(R.id.action_trimp_card);
        if (trimpItem != null) trimpItem.setChecked(settingsManager.getAnalysisShowTrimp());
        return true;
    }

    @Override public void onImportMapFile() {
        importMapLauncher.launch(new String[]{"*/*"});
    }

    @Override public void onDeleteOfflineMap(MapHelper.OfflineMapItem item) {
        mapHelper.deleteOfflineMap(item);
        new android.os.Handler().postDelayed(() -> showMapSettingsDialog(), 200);
    }

    @Override public boolean onOptionsItemSelected(android.view.MenuItem item) {
        int itemId = item.getItemId();
        if (itemId == R.id.action_filter) {
            List<String> devices;
            if (sessionCacheManager != null) {
                devices = new ArrayList<>(sessionCacheManager.getCachedDeviceNames());
            } else {
                devices = SessionCacheManager.getAvailableDevicesFromMediaStore(this);
            }
            showFilterDialog(devices);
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

    @Override protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        // no special handling needed – file import uses ActivityResultLauncher
    }

    private void showEditTileServerDialog(@Nullable TileServerConfig server) {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(32, 16, 32, 16);

        EditText etName = new EditText(this); etName.setHint("Server name");
        if (server != null) etName.setText(server.name);
        layout.addView(etName);

        EditText etUrl = new EditText(this); etUrl.setHint("URL template (e.g. https://.../{z}/{x}/{y}.png)");
        if (server != null) etUrl.setText(server.urlTemplate);
        layout.addView(etUrl);

        EditText etApiKey = new EditText(this); etApiKey.setHint("API key (optional)");
        if (server != null && server.apiKey != null) etApiKey.setText(server.apiKey);
        layout.addView(etApiKey);

        EditText etHeaders = new EditText(this); etHeaders.setHint("Headers (one per line: Name: Value)");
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

    // --- Inner class: CustomCalendarDialog (unchanged) ---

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
                                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
                        int textColor;
                        if (isFuture) {
                            textColor = nightMode ? 0x66FFFFFF : 0x66000000;
                        } else {
                            textColor = nightMode ? Color.WHITE : Color.BLACK;
                        }
                        dayView.setTextColor(textColor);
                        dayLayout.addView(dayView);

                        if (recordingDates.contains(date)) {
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
                            android.util.TypedValue bg = new android.util.TypedValue();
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

    public void selectOfflineMap(MapHelper.OfflineMapItem item) {
        mapHelper.selectOfflineMap(item);
    }

    /**
     * Returns a new list of samples whose timestamps fall within [startMs, endMs].
     * The original list is assumed to be already sorted by timestamp.
     */
    private List<RecordSample> filterSamplesByTimeRange(List<RecordSample> allSamples,
                                                        long startMs, long endMs) {
        if (allSamples == null || allSamples.isEmpty()) return new ArrayList<>();
        List<RecordSample> filtered = new ArrayList<>();
        for (RecordSample s : allSamples) {
            if (s.timestampUtcMillis >= startMs && s.timestampUtcMillis <= endMs) {
                filtered.add(s);
            }
        }
        return filtered;
    }
}