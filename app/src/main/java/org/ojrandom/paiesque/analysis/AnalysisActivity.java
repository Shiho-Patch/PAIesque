package org.ojrandom.paiesque.analysis;

import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.text.InputType;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.IntentFilter;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.documentfile.provider.DocumentFile;
import com.google.android.material.button.MaterialButton;
import org.json.JSONArray;
import org.json.JSONObject;
import org.osmdroid.tileprovider.cachemanager.CacheManager;
import org.osmdroid.tileprovider.tilesource.ITileSource;
import org.osmdroid.util.BoundingBox;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.MapView;
import android.view.Gravity;
import android.widget.LinearLayout;

import org.ojrandom.paiesque.PaiesqueApplication;
import org.ojrandom.paiesque.R;
import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.managers.DataManager;
import org.ojrandom.paiesque.managers.SettingsManager;

import java.io.*;
import java.text.SimpleDateFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.Executors;

public class AnalysisActivity extends AppCompatActivity {

    private static final String TAG = "AnalysisActivity";
    private static final String PREFS_KEY_FOLDER_URI = "analysis_folder_uri";
    private static final int MAX_SAMPLES = 100_000;
    private static final int REQ_OFFLINE_FOLDER = 2001;

    private MapHelper mapHelper;
    private SessionChartView chartView;
    private TrimpSummaryCard trimpCard;

    private View loadingCard;
    private TextView loadingText;

    private List<RecordSample> allSamples = new ArrayList<>();
    private long sessionStartMs, sessionEndMs;
    private SettingsManager settingsManager;
    private DataManager dataManager;
    private int activeTrimpMethod;

    private ArrayAdapter<String> deviceSpinnerAdapter;

    // Persistent track point cache
    private AnalysisCacheDbHelper cacheDb;

    // Folder access for recordings
    private Uri folderUri;

    private Uri offlineFolderUri;   // SAF tree URI for offline maps

    private boolean offlineModeChecked = false;

    private boolean offlineScanComplete = false;
    private CheckBox cbOffline;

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
                                updateCacheAndProceed();
                            }
                        } else {
                            Toast.makeText(this, "Access denied – only recently recorded sessions are available", Toast.LENGTH_LONG).show();
                            showFilterDialog(getAvailableDevicesFromMediaStore());
                        }
                    });

    // Map settings
    private TileServerConfig currentTileServer;
    private List<TileServerConfig> allTileServers;
    private Uri offlineMapFolderUri;
    private String selectedTileServerName;
    private long cacheMaxBytes = 250 * 1024 * 1024; // default 250 MB
    private BroadcastReceiver downloadCompleteReceiver;

    // Dialog fields for session filter
    private AlertDialog filterDialog;
    private Spinner deviceSpinner;
    private Calendar startCal;
    private Calendar endCal;

    // Cache file for analysis cache (existing)
    private File cacheFile;
    private List<CacheEntry> cacheEntries = new ArrayList<>();

    private static class CacheEntry {
        final String filename;
        final String deviceName;
        final long firstTimestamp;
        final long lastModified;

        CacheEntry(String filename, String deviceName, long firstTimestamp, long lastModified) {
            this.filename = filename;
            this.deviceName = deviceName;
            this.firstTimestamp = firstTimestamp;
            this.lastModified = lastModified;
        }
    }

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

        // ---- Chart view ----
        chartView = findViewById(R.id.chart_view);
        String m1 = settingsManager.getAnalysisMetric1();
        String m2 = settingsManager.getAnalysisMetric2();
        List<SessionChartView.Metric> restoredMetrics = new ArrayList<>();
        try {
            if (m1 != null && !m1.isEmpty())
                restoredMetrics.add(SessionChartView.Metric.valueOf(m1));
        } catch (IllegalArgumentException ignored) {}
        try {
            if (m2 != null && !m2.isEmpty())
                restoredMetrics.add(SessionChartView.Metric.valueOf(m2));
        } catch (IllegalArgumentException ignored) {}
        if (restoredMetrics.isEmpty()) {
            restoredMetrics.add(SessionChartView.Metric.HR);
            restoredMetrics.add(SessionChartView.Metric.SPEED);
        }
        chartView.setActiveMetrics(restoredMetrics);
        chartView.setCursorChangeListener(offset -> {
            if (mapHelper != null) mapHelper.updateMarkerToTime(offset);
        });

        // ---- Map view ----
        mapHelper = new MapHelper(this, findViewById(R.id.map_view), !isNetworkAvailable());
        mapHelper.setCursorChangeListener(offset -> {
            chartView.setCursorTime(offset);
            chartView.invalidate();
        });

        // ---- TRIMP summary card ----
        trimpCard = findViewById(R.id.trimp_card);
        trimpCard.setVisibility(settingsManager.getAnalysisShowTrimp() ? View.VISIBLE : View.GONE);

        // ---- Cache file ----
        cacheFile = new File(getFilesDir(), "analysis_cache.json");

        // ---- Track point cache database ----
        cacheDb = new AnalysisCacheDbHelper(this);

        // ---- Tile server management ----
        allTileServers = TileServerConfig.load(settingsManager);
        selectedTileServerName = settingsManager.getStringSetting(
                AppConstants.Settings.KEY_ANALYSIS_TILE_SERVER,
                allTileServers.isEmpty() ? "OpenStreetMap Standard" : allTileServers.get(0).name);
        applyTileServer(selectedTileServerName);

        // ---- Offline map folder (SAF) ----
        String savedOffFolder = settingsManager.getStringSetting(AppConstants.Settings.KEY_OFFLINE_MAP_FOLDER_URI, null);
        if (savedOffFolder != null) {
            offlineFolderUri = Uri.parse(savedOffFolder);
            mapHelper.setOfflineFolder(offlineFolderUri);
        }

        // ---- Restore offline mode and set scan listener ----
        offlineModeChecked = settingsManager.getBooleanSetting(AppConstants.Settings.KEY_OFFLINE_MODE, false);

        mapHelper.setOfflineScanListener(numSources -> {
            runOnUiThread(() -> {
                offlineScanComplete = true;
                if (cbOffline != null) {
                    cbOffline.setEnabled(true);
                    int num = mapHelper.getOfflineTileSources().size();
                    cbOffline.setText("Work offline" + (num > 0 ? " (" + num + " maps available)" : ""));
                }
                // Do NOT automatically enable offline mode even if it was persisted.
                // The user must explicitly toggle it.
            });
        });

        // ---- Tile cache size ----
        String cacheBytesStr = settingsManager.getStringSetting(
                AppConstants.Settings.KEY_TILE_CACHE_MAX_BYTES,
                "262144000"
        );
        try {
            cacheMaxBytes = Long.parseLong(cacheBytesStr);
        } catch (NumberFormatException e) {
            cacheMaxBytes = 250 * 1024 * 1024;
        }
        org.osmdroid.config.Configuration.getInstance().setTileFileSystemCacheMaxBytes(cacheMaxBytes);

        // ---- Download completion receiver ----
        registerDownloadReceiver();

        // ---- Recording folder access flow ----
        String savedRecordingUri = getPreferences(MODE_PRIVATE).getString(PREFS_KEY_FOLDER_URI, null);
        if (savedRecordingUri != null) {
            folderUri = Uri.parse(savedRecordingUri);
            try {
                DocumentFile doc = DocumentFile.fromTreeUri(this, folderUri);
                if (doc != null && doc.exists() && doc.canRead()) {
                    updateCacheAndProceed();
                    return;
                }
            } catch (Exception e) { /* permission lost */ }
        }
        showFolderPickerDialog();
    }

    // ------------------- Tile server helpers -------------------

    private void applyTileServer(String name) {
        for (TileServerConfig cfg : allTileServers) {
            if (cfg.name.equals(name)) {
                currentTileServer = cfg;
                mapHelper.setTileServer(cfg);
                return;
            }
        }
        if (!allTileServers.isEmpty()) {
            currentTileServer = allTileServers.get(0);
            mapHelper.setTileServer(currentTileServer);
        }
    }

    // ------------------- Map Settings Dialog -------------------

    private void showMapSettingsDialog() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(32, 16, 32, 16);

        // -- Online Servers --
        TextView tvOnline = new TextView(this);
        tvOnline.setText("Online Servers");
        tvOnline.setTextSize(18);
        tvOnline.setTypeface(null, Typeface.BOLD);
        root.addView(tvOnline);

        LinearLayout serverList = new LinearLayout(this);
        serverList.setOrientation(LinearLayout.VERTICAL);
        for (final TileServerConfig cfg : allTileServers) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, 8, 0, 8);

            RadioButton rb = new RadioButton(this);
            rb.setText(cfg.name);
            rb.setChecked(cfg.name.equals(selectedTileServerName));
            rb.setOnCheckedChangeListener((btn, checked) -> {
                if (checked) {
                    selectedTileServerName = cfg.name;
                    applyTileServer(cfg.name);
                }
            });
            row.addView(rb, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            if (!cfg.isDefault) {
                Button editBtn = new Button(this);
                editBtn.setText("Edit");
                editBtn.setOnClickListener(v -> showEditTileServerDialog(cfg));
                row.addView(editBtn);
            }
            serverList.addView(row);
        }
        root.addView(serverList);

        Button addBtn = new Button(this);
        addBtn.setText("Add custom server");
        addBtn.setOnClickListener(v -> showEditTileServerDialog(null));
        root.addView(addBtn);

        // -- Offline mode toggle (persisted, disabled until scan completes) --
        cbOffline = new CheckBox(this);
        if (offlineScanComplete) {
            int num = mapHelper.getOfflineTileSources().size();
            cbOffline.setText("Work offline" + (num > 0 ? " (" + num + " maps available)" : ""));
            cbOffline.setEnabled(num > 0 || !offlineModeChecked);
        } else {
            cbOffline.setText("Work offline (scanning…)");
            cbOffline.setEnabled(false);
        }
        cbOffline.setChecked(offlineModeChecked);
        cbOffline.setOnCheckedChangeListener((btn, checked) -> {
            if (checked && !offlineScanComplete) {
                Toast.makeText(this, "Offline maps are still being scanned", Toast.LENGTH_SHORT).show();
                btn.setChecked(false);
                return;
            }
            offlineModeChecked = checked;
            settingsManager.setBooleanSetting(AppConstants.Settings.KEY_OFFLINE_MODE, checked);
            mapHelper.setOfflineMode(checked);
        });
        root.addView(cbOffline);

        // Prepare offline maps (download visible area)
        Button prepBtn = new Button(this);
        prepBtn.setText("Prepare offline maps (download visible area)");
        prepBtn.setOnClickListener(v -> {
            int z = ((MapView) findViewById(R.id.map_view)).getZoomLevel();
            mapHelper.downloadCurrentArea(Math.max(0, z - 2), z + 2, new CacheManager.CacheManagerCallback() {
                @Override public void onTaskComplete() { Toast.makeText(AnalysisActivity.this, "Download complete", Toast.LENGTH_SHORT).show(); }
                @Override public void updateProgress(int progress, int currentZoomLevel, int minZoom, int maxZoom) {}
                @Override public void downloadStarted() { Toast.makeText(AnalysisActivity.this, "Download started", Toast.LENGTH_SHORT).show(); }
                @Override public void setPossibleTilesInArea(int total) {}
                @Override public void onTaskFailed(int errors) { Toast.makeText(AnalysisActivity.this, "Download failed", Toast.LENGTH_SHORT).show(); }
            });
        });
        root.addView(prepBtn);

        // -- Offline Maps --
        TextView tvOff = new TextView(this);
        tvOff.setText("Offline Maps");
        tvOff.setTextSize(18);
        tvOff.setTypeface(null, Typeface.BOLD);
        root.addView(tvOff);

        Button folderBtn = new Button(this);
        folderBtn.setText(offlineFolderUri == null ? "Select map folder" : "Change map folder");
        folderBtn.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            startActivityForResult(intent, REQ_OFFLINE_FOLDER);
        });
        root.addView(folderBtn);

        if (offlineFolderUri != null) {
            TextView pathTv = new TextView(this);
            pathTv.setText("Folder: " + offlineFolderUri.toString());
            root.addView(pathTv);

            LinearLayout fileList = new LinearLayout(this);
            fileList.setOrientation(LinearLayout.VERTICAL);

            if (mapHelper.getOfflineTileSources().isEmpty()) {
                TextView empty = new TextView(this);
                empty.setText("No offline map files found.");
                fileList.addView(empty);
            } else {
                for (ITileSource src : mapHelper.getOfflineTileSources()) {
                    LinearLayout row = new LinearLayout(this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);

                    // File name + zoom range
                    TextView ftv = new TextView(this);
                    String info = mapHelper.getOfflineSourceDisplayName(src);
                    int minZoom = src.getMinimumZoomLevel();
                    int maxZoom = src.getMaximumZoomLevel();
                    if (minZoom != maxZoom) {
                        info += "  (zoom " + minZoom + "–" + maxZoom + ")";
                    }
                    ftv.setText(info);
                    ftv.setLayoutParams(new LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    row.addView(ftv);

                    // Remove button
                    Button removeBtn = new Button(this);
                    removeBtn.setText("✕");
                    removeBtn.setMinWidth(0);
                    removeBtn.setMinHeight(0);
                    removeBtn.setPadding(24, 8, 24, 8);
                    final ITileSource finalSrc = src;
                    removeBtn.setOnClickListener(v -> {
                        new AlertDialog.Builder(this)
                                .setTitle("Remove offline map")
                                .setMessage("Delete " + mapHelper.getOfflineSourceDisplayName(finalSrc) + " from the offline folder and cache?")
                                .setPositiveButton("Remove", (d, w) -> {
                                    mapHelper.removeOfflineFile(finalSrc);
                                    showMapSettingsDialog(); // refresh the dialog
                                })
                                .setNegativeButton("Cancel", null)
                                .show();
                    });
                    row.addView(removeBtn);

                    fileList.addView(row);
                }
            }
            root.addView(fileList);
        }

        Button catalogBtn = new Button(this);
        catalogBtn.setText("Download from catalog");
        catalogBtn.setOnClickListener(v -> {
            if (offlineFolderUri == null) {
                Toast.makeText(this, "Please select a map folder first", Toast.LENGTH_LONG).show();
            } else {
                showCatalogDownloadDialog();
            }
        });
        root.addView(catalogBtn);

        // -- Tile Cache --
        TextView tvCache = new TextView(this);
        tvCache.setText("Tile Cache");
        tvCache.setTextSize(18);
        tvCache.setTypeface(null, Typeface.BOLD);
        root.addView(tvCache);

        long currentSize = mapHelper.getCacheSizeBytes();
        TextView tvSize = new TextView(this);
        tvSize.setText(String.format("Current: %.1f MB / %d MB", currentSize / 1e6, cacheMaxBytes / (1024 * 1024)));
        root.addView(tvSize);

        EditText etLimit = new EditText(this);
        etLimit.setInputType(InputType.TYPE_CLASS_NUMBER);
        etLimit.setText(String.valueOf(cacheMaxBytes / (1024 * 1024)));
        root.addView(etLimit);

        Button clearBtn = new Button(this);
        clearBtn.setText("Clear cache now");
        clearBtn.setOnClickListener(v -> {
            mapHelper.clearCache();
            Toast.makeText(this, "Cache cleared", Toast.LENGTH_SHORT).show();
        });
        root.addView(clearBtn);

        scroll.addView(root);
        builder.setView(scroll);
        builder.setPositiveButton("Save", (d, w) -> {
            settingsManager.setStringSetting(AppConstants.Settings.KEY_ANALYSIS_TILE_SERVER, selectedTileServerName);
            String limitStr = etLimit.getText().toString();
            try {
                long newLimit = Long.parseLong(limitStr) * 1024 * 1024;
                cacheMaxBytes = Math.max(newLimit, 10 * 1024 * 1024);
                org.osmdroid.config.Configuration.getInstance().setTileFileSystemCacheMaxBytes(cacheMaxBytes);
                settingsManager.setStringSetting(AppConstants.Settings.KEY_TILE_CACHE_MAX_BYTES, String.valueOf(cacheMaxBytes));
            } catch (NumberFormatException ignored) {}
        });
        builder.setNegativeButton("Cancel", null);
        builder.show();
    }

    private void showEditTileServerDialog(@Nullable TileServerConfig server) {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(32, 16, 32, 16);

        EditText etName = new EditText(this);
        etName.setHint("Server name");
        if (server != null) etName.setText(server.name);
        layout.addView(etName);

        EditText etUrl = new EditText(this);
        etUrl.setHint("URL template (e.g. https://.../{z}/{x}/{y}.png)");
        if (server != null) etUrl.setText(server.urlTemplate);
        layout.addView(etUrl);

        EditText etApiKey = new EditText(this);
        etApiKey.setHint("API key (optional)");
        if (server != null && server.apiKey != null) etApiKey.setText(server.apiKey);
        layout.addView(etApiKey);

        EditText etHeaders = new EditText(this);
        etHeaders.setHint("Headers (one per line: Name: Value)");
        if (server != null && !server.customHeaders.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (String[] h : server.customHeaders) {
                sb.append(h[0]).append(": ").append(h[1]).append("\n");
            }
            etHeaders.setText(sb.toString().trim());
        }
        layout.addView(etHeaders);

        builder.setView(layout);
        builder.setTitle(server == null ? "Add custom server" : "Edit server");
        builder.setPositiveButton("OK", (d, w) -> {
            String name = etName.getText().toString().trim();
            String url = etUrl.getText().toString().trim();
            if (name.isEmpty() || url.isEmpty()) {
                Toast.makeText(this, "Name and URL required", Toast.LENGTH_SHORT).show();
                return;
            }
            TileServerConfig cfg = server != null ? server : new TileServerConfig();
            cfg.name = name;
            cfg.urlTemplate = url;
            String apiKey = etApiKey.getText().toString().trim();
            cfg.apiKey = apiKey.isEmpty() ? null : apiKey;
            cfg.customHeaders.clear();
            String headersText = etHeaders.getText().toString().trim();
            if (!headersText.isEmpty()) {
                for (String line : headersText.split("\n")) {
                    String[] parts = line.split(":", 2);
                    if (parts.length == 2) {
                        cfg.customHeaders.add(new String[]{parts[0].trim(), parts[1].trim()});
                    }
                }
            }
            if (server == null) {
                allTileServers.add(cfg);
            }
            TileServerConfig.save(settingsManager, allTileServers);
            showMapSettingsDialog(); // refresh
        });
        builder.setNegativeButton("Cancel", null);
        builder.show();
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
                .setTitle("Download offline map")
                .setItems(items, (d, which) -> {
                    MapCatalogManager.CatalogEntry entry = catalog.get(which);
                    MapCatalogManager.downloadFile(this, entry);
                    Toast.makeText(this, "Download started", Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    private String humanReadableByteCount(long bytes) {
        if (bytes < 1024) return bytes + " B";
        int exp = (int) (Math.log(bytes) / Math.log(1024));
        String pre = "KMGTPE".charAt(exp - 1) + "";
        return String.format("%.1f %sB", bytes / Math.pow(1024, exp), pre);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_OFFLINE_FOLDER && resultCode == RESULT_OK && data != null) {
            Uri treeUri = data.getData();
            if (treeUri != null) {
                getContentResolver().takePersistableUriPermission(treeUri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
                offlineFolderUri = treeUri;
                settingsManager.setStringSetting(AppConstants.Settings.KEY_OFFLINE_MAP_FOLDER_URI, treeUri.toString());
                mapHelper.setOfflineFolder(treeUri);
                Toast.makeText(this, "Offline maps folder updated", Toast.LENGTH_SHORT).show();
            }
        }
    }

    // ------------------- Menu -------------------

    @Override
    public boolean onCreateOptionsMenu(android.view.Menu menu) {
        getMenuInflater().inflate(R.menu.analysis_menu, menu);
        android.view.MenuItem trimpItem = menu.findItem(R.id.action_trimp_card);
        if (trimpItem != null) {
            trimpItem.setChecked(settingsManager.getAnalysisShowTrimp());
        }
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(android.view.MenuItem item) {
        int itemId = item.getItemId();
        if (itemId == R.id.action_filter) {
            List<String> devices = new ArrayList<>(getDistinctCachedDevices());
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

    // ---------- ALL ORIGINAL METHODS UNCHANGED ----------

    private void showFolderPickerDialog() {
        new AlertDialog.Builder(this)
                .setTitle("Grant folder access")
                .setMessage("To see all recorded sessions, please select the\nDocuments/Paiesque/Recordings folder.\n\nThis is required only once.")
                .setPositiveButton("Select folder", (d, w) -> {
                    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    folderPickerLauncher.launch(intent);
                })
                .setNegativeButton("Skip", (d, w) -> showFilterDialog(getAvailableDevicesFromMediaStore()))
                .setCancelable(false)
                .show();
    }

    private void saveFolderUri(Uri uri) {
        getPreferences(MODE_PRIVATE).edit().putString(PREFS_KEY_FOLDER_URI, uri.toString()).apply();
    }

    private List<CacheEntry> loadCache() {
        List<CacheEntry> entries = new ArrayList<>();
        if (!cacheFile.exists()) return entries;

        try (FileInputStream fis = new FileInputStream(cacheFile)) {
            byte[] bytes = new byte[(int) cacheFile.length()];
            fis.read(bytes);
            JSONArray arr = new JSONArray(new String(bytes, "UTF-8"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject obj = arr.getJSONObject(i);
                entries.add(new CacheEntry(
                        obj.getString("filename"),
                        obj.getString("device"),
                        obj.optLong("firstTimestamp", 0),
                        obj.optLong("lastModified", 0)
                ));
            }
        } catch (Exception e) {
            AppLogger.w(TAG, "Failed to load cache, rebuilding.", e);
        }
        return entries;
    }

    private void saveCache() {
        try {
            JSONArray arr = new JSONArray();
            for (CacheEntry e : cacheEntries) {
                JSONObject obj = new JSONObject();
                obj.put("filename", e.filename);
                obj.put("device", e.deviceName);
                obj.put("firstTimestamp", e.firstTimestamp);
                obj.put("lastModified", e.lastModified);
                arr.put(obj);
            }
            try (FileOutputStream fos = new FileOutputStream(cacheFile)) {
                fos.write(arr.toString(2).getBytes("UTF-8"));
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Failed to save cache.", e);
        }
    }

    private List<String> getCurrentFilenames() {
        List<String> names = new ArrayList<>();
        if (folderUri == null) return names;
        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                folderUri, DocumentsContract.getTreeDocumentId(folderUri));
        try (Cursor c = getContentResolver().query(childrenUri,
                new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME},
                null, null, null)) {
            if (c != null) {
                while (c.moveToNext()) names.add(c.getString(0));
            }
        } catch (Exception ignored) {}
        return names;
    }

    private void updateCacheAndProceed() {
        runOnUiThread(() -> {
            loadingCard.setVisibility(View.VISIBLE);
            loadingText.setText("Scanning folder…");
        });
        Executors.newSingleThreadExecutor().execute(() -> {
            Cursor cursor = null;
            try {
                cacheEntries = loadCache();
                AppLogger.d(TAG, "Cache loaded: " + cacheEntries.size() + " entries");

                Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                        folderUri, DocumentsContract.getTreeDocumentId(folderUri));
                cursor = getContentResolver().query(
                        childrenUri,
                        new String[]{
                                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                                DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                                DocumentsContract.Document.COLUMN_DOCUMENT_ID
                        },
                        null, null, null);

                if (cursor == null) {
                    AppLogger.e(TAG, "DocumentsContract query returned null cursor");
                    runOnUiThread(() -> {
                        loadingCard.setVisibility(View.GONE);
                        Toast.makeText(AnalysisActivity.this, "No recordings found in this folder", Toast.LENGTH_LONG).show();
                        showFolderPickerDialog();
                    });
                    return;
                }

                Map<String, Long> currentFiles = new HashMap<>();
                while (cursor.moveToNext()) {
                    String name = cursor.getString(0);
                    long lm = cursor.getLong(1);
                    if (name != null) currentFiles.put(name, lm);
                }

                AppLogger.d(TAG, "Current files count: " + currentFiles.size());

                int beforeRemove = cacheEntries.size();
                cacheEntries.removeIf(e -> {
                    boolean remove = !currentFiles.containsKey(e.filename);
                    if (remove) AppLogger.d(TAG, "Removing cached entry for missing file: " + e.filename);
                    return remove;
                });
                AppLogger.d(TAG, "Removed " + (beforeRemove - cacheEntries.size()) + " stale entries");

                int scannedCount = 0, skippedCount = 0;
                DocumentFile root = DocumentFile.fromTreeUri(AnalysisActivity.this, folderUri);

                for (Map.Entry<String, Long> entry : currentFiles.entrySet()) {
                    String name = entry.getKey();
                    long lm = entry.getValue();

                    CacheEntry existing = null;
                    for (CacheEntry e : cacheEntries) {
                        if (e.filename.equals(name)) { existing = e; break; }
                    }

                    if (existing != null && existing.lastModified == lm && existing.firstTimestamp > 0) {
                        skippedCount++;
                        continue;
                    }

                    if (existing != null) {
                        AppLogger.d(TAG, "Updating changed file: " + name);
                        cacheEntries.remove(existing);
                    } else {
                        AppLogger.d(TAG, "New file found: " + name);
                    }

                    if (name.toLowerCase().endsWith(".gpx")) {
                        DocumentFile file = (root != null) ? root.findFile(name) : null;
                        HeaderInfo info = quickParseDeviceAndDate(file);
                        String dev = (info != null && info.deviceName != null)
                                ? info.deviceName : "External Recording";
                        long ts = (info != null) ? info.firstTime : 0;
                        AppLogger.d(TAG, "Scanned GPX " + name + " → device='" + dev + "', firstTime=" + ts);
                        cacheEntries.add(new CacheEntry(name, dev, ts, lm));
                        scannedCount++;
                    } else if (name.toLowerCase().endsWith(".csv")) {
                        AppLogger.d(TAG, "CSV file " + name + " added to cache (no device info)");
                        cacheEntries.add(new CacheEntry(name, "", 0, lm));
                        scannedCount++;
                    }
                }

                AppLogger.d(TAG, "Scanned " + scannedCount + " files, skipped " + skippedCount + " unchanged");
                saveCache();

                Map<String, Long> latestPerDevice = new HashMap<>();
                for (CacheEntry e : cacheEntries) {
                    if (!e.deviceName.isEmpty()) {
                        Long cur = latestPerDevice.get(e.deviceName);
                        if (cur == null || e.firstTimestamp > cur) {
                            latestPerDevice.put(e.deviceName, e.firstTimestamp);
                        }
                    }
                }
                List<String> devices = new ArrayList<>(latestPerDevice.keySet());
                devices.sort((a, b) -> Long.compare(latestPerDevice.getOrDefault(b, 0L),
                        latestPerDevice.getOrDefault(a, 0L)));

                List<String> currentFilenames = new ArrayList<>(currentFiles.keySet());
                cacheDb.deleteOrphanedFiles(currentFilenames);

                runOnUiThread(() -> {
                    loadingCard.setVisibility(View.GONE);
                    if (devices.isEmpty()) {
                        Toast.makeText(AnalysisActivity.this, "No recordings found in this folder", Toast.LENGTH_LONG).show();
                        showFolderPickerDialog();
                        return;
                    }
                    showFilterDialog(devices);
                });

            } catch (Exception e) {
                AppLogger.e(TAG, "Cache update failed.", e);
                runOnUiThread(() -> {
                    loadingCard.setVisibility(View.GONE);
                    Toast.makeText(AnalysisActivity.this, "Error scanning folder", Toast.LENGTH_SHORT).show();
                });
            } finally {
                if (cursor != null) cursor.close();
            }
        });
    }

    private HeaderInfo quickParseDeviceAndDate(DocumentFile file) {
        String fileName = file.getName();
        AppLogger.d(TAG, "Quick-parsing: " + fileName);
        try (InputStream is = getContentResolver().openInputStream(file.getUri())) {
            if (is == null) {
                AppLogger.w(TAG, "InputStream is null for " + fileName);
                return null;
            }
            BufferedReader reader = new BufferedReader(new InputStreamReader(is), 2048);
            String line;
            String deviceName = null;
            long firstTime = 0;
            boolean inTrk = false;
            boolean inTrkpt = false;

            int lineNum = 0;
            while ((line = reader.readLine()) != null) {
                lineNum++;
                String trimmed = line.trim();
                if (lineNum <= 50) {
                    AppLogger.d(TAG, "  L" + lineNum + ": " + trimmed.substring(0, Math.min(80, trimmed.length())));
                }

                if (deviceName == null && trimmed.contains("<cmt>")) {
                    int startIdx = trimmed.indexOf("<cmt>") + 5;
                    int endIdx = trimmed.indexOf("</cmt>", startIdx);
                    if (endIdx > startIdx) {
                        deviceName = trimmed.substring(startIdx, endIdx).trim();
                        AppLogger.d(TAG, "  -> found device via <cmt>: '" + deviceName + "'");
                    }
                }

                if (deviceName == null && inTrk && trimmed.contains("<name>")) {
                    int startIdx = trimmed.indexOf("<name>") + 6;
                    int endIdx = trimmed.indexOf("</name>", startIdx);
                    if (endIdx > startIdx) {
                        deviceName = trimmed.substring(startIdx, endIdx).trim();
                        AppLogger.d(TAG, "  -> found device via <name>: '" + deviceName + "'");
                    }
                }

                if (trimmed.startsWith("<trk>") || trimmed.startsWith("<trk ")) {
                    inTrk = true;
                    AppLogger.d(TAG, "  -> inTrk=true");
                } else if (trimmed.startsWith("</trk>")) {
                    inTrk = false;
                    AppLogger.d(TAG, "  -> inTrk=false");
                }

                if (trimmed.startsWith("<trkpt")) {
                    inTrkpt = true;
                    AppLogger.d(TAG, "  -> inTrkpt=true");
                } else if (inTrkpt && trimmed.startsWith("<time>")) {
                    int endIdx = trimmed.indexOf("</time>");
                    if (endIdx > 6) {
                        String timeStr = trimmed.substring(6, endIdx).trim();
                        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
                        iso.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
                        try {
                            firstTime = iso.parse(timeStr).getTime();
                            AppLogger.d(TAG, "  -> found timestamp: " + firstTime + " (" + timeStr + ")");
                        } catch (Exception e) {
                            AppLogger.w(TAG, "  -> failed to parse time: " + timeStr);
                        }
                    }
                    break;
                } else if (inTrkpt && trimmed.startsWith("</trkpt>")) {
                    AppLogger.d(TAG, "  -> inTrkpt=false (</trkpt>)");
                    inTrkpt = false;
                }
            }
            reader.close();

            if (deviceName == null) {
                deviceName = "External Recording";
                AppLogger.d(TAG, "  -> deviceName defaulted to 'External Recording'");
            }
            AppLogger.d(TAG, "Quick-parse result for " + fileName + ": device='" + deviceName + "', timestamp=" + firstTime);
            return new HeaderInfo(deviceName, firstTime);
        } catch (Exception e) {
            AppLogger.e(TAG, "Quick-parse exception for " + fileName, e);
            return null;
        }
    }

    private static class HeaderInfo {
        final String deviceName;
        final long firstTime;
        HeaderInfo(String n, long t) { deviceName = n; firstTime = t; }
    }

    private Set<LocalDate> getDatesWithDataForDevice(String deviceName) {
        Set<LocalDate> dates = new TreeSet<>();
        for (CacheEntry e : cacheEntries) {
            if (e.deviceName.equals(deviceName) && e.firstTimestamp > 0) {
                dates.add(Instant.ofEpochMilli(e.firstTimestamp)
                        .atZone(ZoneId.systemDefault()).toLocalDate());
            }
        }
        return dates;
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

        CustomCalendarDialog(Context context, Calendar initialCal,
                             Set<LocalDate> dates, OnDateSelectedListener listener) {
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
                        int textColor = nightMode ? android.graphics.Color.WHITE : android.graphics.Color.BLACK;
                        if (isFuture) {
                            dayView.setTextColor(nightMode ? 0x66FFFFFF : 0x66000000);
                        } else {
                            dayView.setTextColor(textColor);
                        }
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

        Button btnChangeFolder = new MaterialButton(this, null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle);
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
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_dropdown_item, devices);
        deviceSpinnerAdapter = adapter;
        deviceSpinner.setAdapter(adapter);
        deviceSpinner.setSelection(deviceIndex);
        layout.addView(deviceSpinner);

        TextView tvStart = new TextView(this);
        tvStart.setText("Start date:");
        layout.addView(tvStart);
        Button btnStartDate = new MaterialButton(this, null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle);

        TextView tvEnd = new TextView(this);
        tvEnd.setText("End date:");
        Button btnEndDate = new MaterialButton(this, null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle);

        layout.addView(btnStartDate);
        layout.addView(tvEnd);
        layout.addView(btnEndDate);

        btnStartDate.setText(sdf.format(startCal.getTime()));
        btnEndDate.setText(sdf.format(endCal.getTime()));

        btnStartDate.setOnClickListener(v -> {
            String selectedDevice = (String) deviceSpinner.getSelectedItem();
            Set<LocalDate> datesWithData = getDatesWithDataForDevice(selectedDevice);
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
            Set<LocalDate> datesWithData = getDatesWithDataForDevice(selectedDevice);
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

    public void loadSessions(String deviceFilter, long startTime, long endTime) {
        AppLogger.d(TAG, ">>> loadSessions: device='" + deviceFilter + "', start=" + startTime + ", end=" + endTime);

        Executors.newSingleThreadExecutor().execute(() -> {
            try {
                List<CacheEntry> matching = new ArrayList<>();
                for (CacheEntry e : cacheEntries) {
                    if (e.deviceName.isEmpty()) continue;
                    if (deviceFilter != null && !deviceFilter.isEmpty()
                            && !normalizedContains(e.deviceName, deviceFilter))
                        continue;
                    if (e.firstTimestamp > 0) {
                        if (startTime > 0 && e.firstTimestamp < startTime) continue;
                        if (endTime < System.currentTimeMillis() && e.firstTimestamp > endTime) continue;
                    }
                    matching.add(e);
                }

                int totalFiles = matching.size();
                if (totalFiles == 0) {
                    runOnUiThread(() -> {
                        loadingCard.setVisibility(View.GONE);
                        Toast.makeText(AnalysisActivity.this, "No samples for this filter", Toast.LENGTH_SHORT).show();
                        List<String> devices = new ArrayList<>(getDistinctCachedDevices());
                        showFilterDialog(devices);
                    });
                    return;
                }

                runOnUiThread(() -> {
                    loadingCard.setVisibility(View.VISIBLE);
                    loadingText.setText("Loading 0/" + totalFiles + " files…");
                });

                List<RecordSample> samples = new ArrayList<>();
                DocumentFile root = DocumentFile.fromTreeUri(AnalysisActivity.this, folderUri);
                if (root == null || !root.isDirectory()) {
                    runOnUiThread(() -> {
                        loadingCard.setVisibility(View.GONE);
                        Toast.makeText(AnalysisActivity.this, "Error accessing folder", Toast.LENGTH_SHORT).show();
                    });
                    return;
                }

                int fileCount = 0;
                int totalLoadedSamples = 0;
                for (CacheEntry gpxEntry : matching) {
                    String base = gpxEntry.filename;
                    int dot = base.lastIndexOf('.');
                    if (dot > 0) base = base.substring(0, dot);

                    DocumentFile gpxFile = root.findFile(gpxEntry.filename);
                    if (gpxFile == null) {
                        AppLogger.d(TAG, "File no longer exists, removing from caches: " + gpxEntry.filename);
                        cacheDb.deleteFile(gpxEntry.filename);
                        cacheEntries.remove(gpxEntry);
                        saveCache();
                        continue;
                    }

                    long lastModified = gpxEntry.lastModified;
                    AppLogger.d(TAG, "Processing: " + gpxEntry.filename + " lastModified=" + lastModified);

                    if (cacheDb.isFileCached(gpxEntry.filename, lastModified)) {
                        AppLogger.d(TAG, "Cache hit: " + gpxEntry.filename);
                        List<RecordSample> cachedSamples = cacheDb.getPoints(gpxEntry.filename, startTime, endTime);
                        samples.addAll(cachedSamples);
                        totalLoadedSamples += cachedSamples.size();
                    } else {
                        AppLogger.d(TAG, "Cache miss, parsing: " + gpxEntry.filename);
                        GpxReader.Result gpxResult = null;
                        try (InputStream is = getContentResolver().openInputStream(gpxFile.getUri())) {
                            if (is != null) gpxResult = GpxReader.parse(is);
                        } catch (Exception e) {
                            AppLogger.e(TAG, "Failed to parse GPX " + gpxEntry.filename, e);
                        }
                        if (gpxResult == null) continue;

                        DocumentFile csvFile = root.findFile(base + ".csv");
                        if (csvFile != null) {
                            try (InputStream is = getContentResolver().openInputStream(csvFile.getUri())) {
                                if (is != null) {
                                    List<RecordSample> csvSamples = CsvReader.parse(is);
                                    mergeCsvData(gpxResult.samples, csvSamples);
                                }
                            } catch (Exception e) {
                                AppLogger.e(TAG, "Failed to merge HRV from " + csvFile.getName(), e);
                            }
                        }

                        AppLogger.d(TAG, "Inserting into cache: " + gpxEntry.filename + " with " + gpxResult.samples.size() + " points, mod=" + lastModified);
                        cacheDb.insertFile(gpxEntry.filename, lastModified, gpxResult.samples);

                        for (RecordSample s : gpxResult.samples) {
                            if (s.timestampUtcMillis >= startTime && s.timestampUtcMillis <= endTime) {
                                samples.add(s);
                                totalLoadedSamples++;
                            }
                        }
                    }

                    fileCount++;
                    final int currentCount = fileCount;
                    runOnUiThread(() -> loadingText.setText("Loading " + currentCount + "/" + totalFiles + " files…"));

                    if (totalLoadedSamples > MAX_SAMPLES) {
                        runOnUiThread(() -> Toast.makeText(AnalysisActivity.this,
                                "Loading stopped after " + MAX_SAMPLES + " samples – date range too large",
                                Toast.LENGTH_LONG).show());
                        while (samples.size() > MAX_SAMPLES) {
                            samples.remove(samples.size() - 1);
                        }
                        break;
                    }
                }

                if (samples.isEmpty()) {
                    runOnUiThread(() -> {
                        loadingCard.setVisibility(View.GONE);
                        Toast.makeText(AnalysisActivity.this, "No samples for this filter", Toast.LENGTH_SHORT).show();
                        List<String> devices = new ArrayList<>(getDistinctCachedDevices());
                        showFilterDialog(devices);
                    });
                    return;
                }

                Collections.sort(samples, Comparator.comparingLong(s -> s.timestampUtcMillis));
                sessionStartMs = samples.get(0).timestampUtcMillis;
                sessionEndMs = samples.get(samples.size() - 1).timestampUtcMillis;

                runOnUiThread(() -> {
                    loadingCard.setVisibility(View.GONE);
                    SimpleDateFormat titleFmt = new SimpleDateFormat("MM.dd.", Locale.US);
                    if (getSupportActionBar() != null) {
                        getSupportActionBar().setTitle(titleFmt.format(new Date(sessionStartMs)) +
                                " – " + titleFmt.format(new Date(sessionEndMs)));
                    }
                    mapHelper.plotSamples(samples, getZoneThresholds());
                    chartView.setSamples(samples, sessionStartMs, sessionEndMs);
                    chartView.setZoneThresholds(lowBoundary(), highBoundary());
                    chartView.invalidate();
                    trimpCard.update(samples, settingsManager, activeTrimpMethod);
                    mapHelper.goToStart();
                });

            } catch (Exception e) {
                AppLogger.e(TAG, "Load error", e);
                runOnUiThread(() -> {
                    loadingCard.setVisibility(View.GONE);
                    Toast.makeText(AnalysisActivity.this, "Error loading data", Toast.LENGTH_SHORT).show();
                });
            }
        });
    }

    private boolean normalizedContains(String text, String filter) {
        if (text == null || filter == null) return false;
        return normalizeFilterString(text).contains(normalizeFilterString(filter));
    }

    private String normalizeFilterString(String s) {
        return s.toLowerCase().replaceAll("[^a-z0-9]+", " ").trim();
    }

    private Set<String> getDistinctCachedDevices() {
        Set<String> devs = new TreeSet<>();
        for (CacheEntry e : cacheEntries) if (!e.deviceName.isEmpty()) devs.add(e.deviceName);
        return devs;
    }

    private void mergeCsvData(List<RecordSample> gpxSamples, List<RecordSample> csvSamples) {
        Map<Long, Integer> csvHrvMap = new HashMap<>();
        Map<Long, Float> csvDistMap = new HashMap<>();
        for (RecordSample cs : csvSamples) {
            csvHrvMap.put(cs.timestampUtcMillis, cs.rmssd);
            if (cs.distanceKm > 0) csvDistMap.put(cs.timestampUtcMillis, cs.distanceKm);
        }
        for (RecordSample gs : gpxSamples) {
            Integer hrv = csvHrvMap.get(gs.timestampUtcMillis);
            if (hrv != null) gs.rmssd = hrv;
            Float dist = csvDistMap.get(gs.timestampUtcMillis);
            if (dist != null) gs.distanceKm = dist;
        }
    }

    private List<String> getAvailableDevicesFromMediaStore() {
        List<String> devices = new ArrayList<>();
        String sel = MediaStore.Files.FileColumns.RELATIVE_PATH + " LIKE ?";
        String[] args = new String[]{"%Paiesque/Recordings/%"};
        try (Cursor c = getContentResolver().query(
                MediaStore.Files.getContentUri("external"),
                new String[]{MediaStore.Files.FileColumns.DISPLAY_NAME},
                sel, args, null)) {
            if (c != null) while (c.moveToNext()) {
                String name = c.getString(0);
                if (name != null && name.toLowerCase().endsWith(".gpx")) {
                    String dev = extractDeviceNameFromFilename(name);
                    if (dev != null && !devices.contains(dev)) devices.add(dev);
                }
            }
        } catch (Exception e) { AppLogger.e(TAG, "MediaStore scan error", e); }
        Collections.sort(devices);
        return devices;
    }

    private String extractDeviceNameFromFilename(String name) {
        if (name == null || !name.startsWith("Paiesque_")) return null;
        String base = name.substring("Paiesque_".length());
        int lastDot = base.lastIndexOf('.');
        if (lastDot > 0) base = base.substring(0, lastDot);
        String[] parts = base.split("_");
        if (parts.length < 2) return null;
        int start = 1;
        if (parts.length > 1 && parts[1].matches("\\d{6}")) start = 2;
        StringBuilder sb = new StringBuilder();
        for (int i = start; i < parts.length; i++) {
            if (sb.length() > 0) sb.append('_');
            sb.append(parts[i]);
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    private void showChartOptionsDialog() {
        final String[] metricLabels = {"Heart Rate", "Speed", "HRV (RMSSD)", "Altitude", "Distance"};
        final SessionChartView.Metric[] metricValues = {
                SessionChartView.Metric.HR,
                SessionChartView.Metric.SPEED,
                SessionChartView.Metric.HRV,
                SessionChartView.Metric.ALT,
                SessionChartView.Metric.DISTANCE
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

        new AlertDialog.Builder(this)
                .setTitle("Chart options (max 2 metrics)")
                .setView(layout)
                .setPositiveButton("OK", (dialog, which) -> {
                    List<SessionChartView.Metric> selected = new ArrayList<>();
                    for (int i = 0; i < 5; i++) if (checked[i]) selected.add(metricValues[i]);
                    if (selected.isEmpty()) selected.add(SessionChartView.Metric.HR);

                    chartView.setActiveMetrics(selected);
                    chartView.setShowElapsed(cbElapsed.isChecked());

                    if (selected.size() >= 1) settingsManager.setAnalysisMetric1(selected.get(0).name());
                    else settingsManager.setAnalysisMetric1(SessionChartView.Metric.HR.name());
                    if (selected.size() >= 2) settingsManager.setAnalysisMetric2(selected.get(1).name());
                    else settingsManager.setAnalysisMetric2(SessionChartView.Metric.SPEED.name());
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private boolean isNetworkAvailable() {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager)
                    getSystemService(Context.CONNECTIVITY_SERVICE);
            android.net.NetworkInfo ni = cm.getActiveNetworkInfo();
            return ni != null && ni.isConnectedOrConnecting();
        } catch (Exception e) { return false; }
    }

    private int[] getZoneThresholds() {
        int thrBpm = settingsManager.getTrimpThresholdBpm(activeTrimpMethod);
        double lt = settingsManager.getHrLt();
        return new int[]{thrBpm, (int)(lt*0.85), (int)(lt*1.05)};
    }

    private int lowBoundary() { return (int)(settingsManager.getHrLt() * 0.85); }
    private int highBoundary() { return (int)(settingsManager.getHrLt() * 1.05); }

    @Override
    protected void onDestroy() {
        unregisterDownloadReceiver();
        super.onDestroy();
        if (mapHelper != null) mapHelper.onDestroy();
        if (cacheDb != null) {
            cacheDb.close();
        }
    }

    private void registerDownloadReceiver() {
        downloadCompleteReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                long downloadId = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
                if (downloadId == -1) return;
                moveDownloadToOfflineFolder(downloadId);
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
            downloadCompleteReceiver = null;
        }
    }

    private void moveDownloadToOfflineFolder(long downloadId) {
        AppLogger.d(TAG, "moveDownloadToOfflineFolder called for downloadId=" + downloadId);

        DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
        Uri downloadedUri = dm.getUriForDownloadedFile(downloadId);
        if (downloadedUri == null) {
            AppLogger.e(TAG, "Downloaded URI is null for id " + downloadId);
            return;
        }
        if (offlineFolderUri == null) {
            AppLogger.e(TAG, "No offline folder selected, cannot move downloaded file");
            return;
        }

        String fileName = "map_" + downloadId + ".mbtiles";
        DownloadManager.Query query = new DownloadManager.Query().setFilterById(downloadId);
        try (Cursor c = dm.query(query)) {
            if (c != null && c.moveToFirst()) {
                String title = c.getString(c.getColumnIndex(DownloadManager.COLUMN_TITLE));
                if (title != null && !title.isEmpty()) {
                    fileName = title.replaceAll("[^a-zA-Z0-9_.]", "_") + ".mbtiles";
                }
            }
        } catch (Exception e) {
            AppLogger.w(TAG, "Error querying download manager", e);
        }

        DocumentFile targetFolder = DocumentFile.fromTreeUri(this, offlineFolderUri);
        if (targetFolder == null) {
            AppLogger.e(TAG, "targetFolder is null for URI " + offlineFolderUri);
            return;
        }

        AppLogger.d(TAG, "Moving downloaded file to " + fileName + " in offline folder");
        try {
            DocumentFile newFile = targetFolder.createFile("application/octet-stream", fileName);
            if (newFile != null) {
                try (InputStream in = getContentResolver().openInputStream(downloadedUri);
                     OutputStream out = getContentResolver().openOutputStream(newFile.getUri())) {
                    byte[] buf = new byte[65536];
                    int len;
                    long total = 0;
                    while ((len = in.read(buf)) > 0) {
                        out.write(buf, 0, len);
                        total += len;
                    }
                    out.flush();
                    AppLogger.i(TAG, String.format("Successfully moved %d bytes to %s", total, fileName));
                }
                mapHelper.refreshOfflineFolder();
                AppLogger.i(TAG, "Refreshed offline folder after move");
                runOnUiThread(() -> Toast.makeText(this, "Map moved to offline folder", Toast.LENGTH_SHORT).show());
            } else {
                AppLogger.e(TAG, "Failed to create destination file for catalog download");
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error moving downloaded file", e);
            runOnUiThread(() -> Toast.makeText(this, "Failed to move downloaded map", Toast.LENGTH_SHORT).show());
        }
    }
}