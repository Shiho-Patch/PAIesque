package org.ojrandom.paiesque.analysis;

import android.app.DatePickerDialog;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.documentfile.provider.DocumentFile;

import com.google.android.material.button.MaterialButton;

import org.json.JSONArray;
import org.json.JSONObject;
import org.ojrandom.paiesque.PaiesqueApplication;
import org.ojrandom.paiesque.R;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.managers.DataManager;
import org.ojrandom.paiesque.managers.SettingsManager;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.Executors;

public class AnalysisActivity extends AppCompatActivity {

    private static final String TAG = "AnalysisActivity";
    private static final String PREFS_KEY_FOLDER_URI = "analysis_folder_uri";

    private MapHelper mapHelper;
    private SessionChartView chartView;
    private TrimpSummaryCard trimpCard;

    private View loadingCard;
    private TextView loadingText;

    private List<RecordSample> allSamples = new ArrayList<>();
    private long sessionStartMs, sessionEndMs;
    private SettingsManager settingsManager;
    private int activeTrimpMethod;

    private ArrayAdapter<String> deviceSpinnerAdapter;

    // Folder access
    private Uri folderUri;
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
                                // Cache is now invalid – rebuild and proceed
                                updateCacheAndProceed();
                            }
                        } else {
                            Toast.makeText(this, "Access denied – only recently recorded sessions are available", Toast.LENGTH_LONG).show();
                            showFilterDialog(getAvailableDevicesFromMediaStore());
                        }
                    });

    // Dialog fields
    private AlertDialog filterDialog;
    private Spinner deviceSpinner;
    private Calendar startCal;
    private Calendar endCal;

    // Cache
    private File cacheFile;
    private List<CacheEntry> cacheEntries = new ArrayList<>();

    private static class CacheEntry {
        final String filename;       // with extension
        final String deviceName;     // normalised device name (lowercase, single spaces)
        final long firstTimestamp;   // UTC millis, 0 if not found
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

        // Default date range for the filter dialog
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

        DataManager dm = ((PaiesqueApplication) getApplication()).getDataManager();
        settingsManager = dm.getSettingsManager();
        activeTrimpMethod = settingsManager.getTrimpMethod();

        // ---- Chart view ----
        chartView = findViewById(R.id.chart_view);

        String m1 = settingsManager.getAnalysisMetric1();
        String m2 = settingsManager.getAnalysisMetric2();
        List<SessionChartView.Metric> restoredMetrics = new ArrayList<>();
        try {
            if (m1 != null && !m1.isEmpty())
                restoredMetrics.add(SessionChartView.Metric.valueOf(m1));
        } catch (IllegalArgumentException ignored) { }
        try {
            if (m2 != null && !m2.isEmpty())
                restoredMetrics.add(SessionChartView.Metric.valueOf(m2));
        } catch (IllegalArgumentException ignored) { }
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

        // ---- Cache file ----
        cacheFile = new File(getFilesDir(), "analysis_cache.json");

        // ---- Folder access flow ----
        String savedUri = getPreferences(MODE_PRIVATE).getString(PREFS_KEY_FOLDER_URI, null);
        if (savedUri != null) {
            folderUri = Uri.parse(savedUri);
            try {
                DocumentFile doc = DocumentFile.fromTreeUri(this, folderUri);
                if (doc != null && doc.exists() && doc.canRead()) {
                    // Load cache synchronously (fast JSON read)
                    cacheEntries = loadCache();
                    AppLogger.d(TAG, "Cache loaded from quick path: " + cacheEntries.size() + " entries");
                    if (!cacheEntries.isEmpty()) {
                        // Immediately show dialog from cached devices
                        loadingCard.setVisibility(View.GONE);
                        List<String> devices = new ArrayList<>(getDistinctCachedDevices());
                        showFilterDialog(devices);
                        // Silently refresh cache in background
                        Executors.newSingleThreadExecutor().execute(() -> refreshCacheInBackground());
                    } else {
                        // First time – show loading card and do full scan
                        loadingCard.setVisibility(View.VISIBLE);
                        loadingText.setText("Scanning folder…");
                        Executors.newSingleThreadExecutor().execute(() -> updateCacheAndProceed());
                    }
                    return;
                }
            } catch (Exception e) { /* permission lost */ }
        }
        showFolderPickerDialog();
    }

    // ─────────────────── Folder Access ───────────────────

    /**
     * Refreshes the cache silently in the background. If the device list has changed,
     * the already‑shown filter dialog's spinner is updated.
     */
    private void refreshCacheInBackground() {
        long start = System.currentTimeMillis();
        AppLogger.d(TAG, "Background cache refresh started");
        try {
            DocumentFile root = DocumentFile.fromTreeUri(this, folderUri);
            if (root == null || !root.isDirectory()) return;

            DocumentFile[] files = root.listFiles();
            if (files == null) return;

            // Build map of current files and their lastModified
            Map<String, Long> currentFiles = new HashMap<>();
            for (DocumentFile f : files) {
                String name = f.getName();
                if (name == null) continue;
                currentFiles.put(name, f.lastModified());
            }

            // Remove cached entries for deleted files
            cacheEntries.removeIf(e -> !currentFiles.containsKey(e.filename));

            // Add/update entries for new or modified files
            for (DocumentFile f : files) {
                String name = f.getName();
                if (name == null) continue;
                long lm = f.lastModified();

                CacheEntry existing = null;
                for (CacheEntry e : cacheEntries) {
                    if (e.filename.equals(name)) { existing = e; break; }
                }

                if (existing != null && existing.lastModified == lm) continue; // unchanged
                if (existing != null) cacheEntries.remove(existing);

                if (name.toLowerCase().endsWith(".gpx")) {
                    HeaderInfo info = quickParseDeviceAndDate(f);
                    String dev = info != null && info.deviceName != null ? info.deviceName : "External Recording";
                    long ts = info != null ? info.firstTime : 0;
                    cacheEntries.add(new CacheEntry(name, dev, ts, lm));
                } else if (name.toLowerCase().endsWith(".csv")) {
                    cacheEntries.add(new CacheEntry(name, "", 0, lm));
                }
            }

            saveCache();

            // Build updated device list
            Set<String> deviceSet = new TreeSet<>();
            for (CacheEntry e : cacheEntries) {
                if (!e.deviceName.isEmpty()) deviceSet.add(e.deviceName);
            }
            List<String> newDevices = new ArrayList<>(deviceSet);

            // If the dialog is still open, update the spinner adapter on the main thread
            runOnUiThread(() -> {
                if (filterDialog != null && filterDialog.isShowing() && deviceSpinnerAdapter != null) {
                    deviceSpinnerAdapter.clear();
                    deviceSpinnerAdapter.addAll(newDevices);
                    deviceSpinnerAdapter.notifyDataSetChanged();
                }
            });

            AppLogger.d(TAG, "Background cache refresh finished in " + (System.currentTimeMillis() - start) + " ms, " + newDevices.size() + " devices");
        } catch (Exception e) {
            AppLogger.e(TAG, "Background cache refresh failed", e);
        }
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
                .setNegativeButton("Skip", (d, w) -> showFilterDialog(getAvailableDevicesFromMediaStore()))
                .setCancelable(false)
                .show();
    }

    private void saveFolderUri(Uri uri) {
        getPreferences(MODE_PRIVATE).edit().putString(PREFS_KEY_FOLDER_URI, uri.toString()).apply();
    }

    // ─────────────────── Cache Management ───────────────────

    /** Load cache from disk. Returns empty list if file is missing or corrupted. */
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

    /** Save current cacheEntries to disk. */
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

    /** Build/update the cache from the granted folder, then show the filter dialog. */
    private void updateCacheAndProceed() {
        runOnUiThread(() -> {
            loadingCard.setVisibility(View.VISIBLE);
            loadingText.setText("Scanning folder…");
        });
        Executors.newSingleThreadExecutor().execute(() -> {
            android.database.Cursor cursor = null;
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
                        showFilterDialog(new ArrayList<>());
                    });
                    return;
                }

                // Build current files map
                Map<String, Long> currentFiles = new HashMap<>();
                while (cursor.moveToNext()) {
                    String name = cursor.getString(0);
                    long lm = cursor.getLong(1);
                    if (name != null) currentFiles.put(name, lm);
                }

                AppLogger.d(TAG, "Current files count: " + currentFiles.size());

                // Remove stale entries
                int beforeRemove = cacheEntries.size();
                cacheEntries.removeIf(e -> {
                    boolean remove = !currentFiles.containsKey(e.filename);
                    if (remove) AppLogger.d(TAG, "Removing cached entry for missing file: " + e.filename);
                    return remove;
                });
                AppLogger.d(TAG, "Removed " + (beforeRemove - cacheEntries.size()) + " stale entries");

                // Scan new / modified files
                int scannedCount = 0, skippedCount = 0;
                for (Map.Entry<String, Long> entry : currentFiles.entrySet()) {
                    String name = entry.getKey();
                    long lm = entry.getValue();

                    CacheEntry existing = null;
                    for (CacheEntry e : cacheEntries) {
                        if (e.filename.equals(name)) { existing = e; break; }
                    }

                    if (existing != null && existing.lastModified == lm) {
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
                        DocumentFile file = DocumentFile.fromSingleUri(
                                this, DocumentsContract.buildDocumentUriUsingTree(folderUri, name));
                        HeaderInfo info = quickParseDeviceAndDate(file);
                        String dev = info != null && info.deviceName != null
                                ? info.deviceName : "External Recording";
                        long ts = info != null ? info.firstTime : 0;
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

                // Build device list
                Set<String> deviceSet = new TreeSet<>();
                for (CacheEntry e : cacheEntries) {
                    if (!e.deviceName.isEmpty()) deviceSet.add(e.deviceName);
                }
                List<String> devices = new ArrayList<>(deviceSet);

                runOnUiThread(() -> {
                    loadingCard.setVisibility(View.GONE);
                    if (devices.isEmpty()) {
                        Toast.makeText(AnalysisActivity.this, "No recordings found", Toast.LENGTH_LONG).show();
                        finish();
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

    /** Quickly read the beginning of a GPX file to extract device name and first timestamp. */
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

            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();

                // Look for <cmt> anywhere on the line (the device comment)
                if (deviceName == null && trimmed.contains("<cmt>")) {
                    int startIdx = trimmed.indexOf("<cmt>") + 5;
                    int endIdx = trimmed.indexOf("</cmt>", startIdx);
                    if (endIdx > startIdx) {
                        deviceName = trimmed.substring(startIdx, endIdx).trim();
                        AppLogger.d(TAG, "Found device name in <cmt>: '" + deviceName + "'");
                    }
                }

                // Fallback: GPX allows <name> inside <trk> for track name
                if (deviceName == null && inTrk && trimmed.contains("<name>")) {
                    int startIdx = trimmed.indexOf("<name>") + 6;
                    int endIdx = trimmed.indexOf("</name>", startIdx);
                    if (endIdx > startIdx) {
                        deviceName = trimmed.substring(startIdx, endIdx).trim();
                        AppLogger.d(TAG, "Found device name in <name>: '" + deviceName + "'");
                    }
                }

                // Track <trk> start / end
                if (trimmed.startsWith("<trk>") || trimmed.startsWith("<trk ")) {
                    inTrk = true;
                } else if (trimmed.startsWith("</trk>")) {
                    inTrk = false;
                }

                // Look for first trackpoint and its time
                if (trimmed.startsWith("<trkpt")) {
                    inTrkpt = true;
                } else if (inTrkpt && trimmed.startsWith("<time>")) {
                    int endIdx = trimmed.indexOf("</time>");
                    if (endIdx > 6) {
                        String timeStr = trimmed.substring(6, endIdx).trim();
                        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
                        iso.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
                        try {
                            firstTime = iso.parse(timeStr).getTime();
                            AppLogger.d(TAG, "Found first timestamp: " + firstTime + " (" + timeStr + ")");
                        } catch (Exception e) {
                            AppLogger.w(TAG, "Failed to parse time: " + timeStr);
                        }
                    }
                    break;   // we have everything we need
                } else if (inTrkpt && trimmed.startsWith("</trkpt>")) {
                    inTrkpt = false;   // only first trkpt matters
                }
            }
            reader.close();

            if (deviceName == null) deviceName = "External Recording";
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

    // ─────────────────── Normalisation helper ───────────────────

    /** Returns true if `text` contains `filter` after normalising both to lowercase
     *  and replacing all non‑alphanumeric characters with a single space. */
    private boolean normalizedContains(String text, String filter) {
        if (text == null || filter == null) return false;
        String normText = normalizeFilterString(text);
        String normFilter = normalizeFilterString(filter);
        return normText.contains(normFilter);
    }

    /** Lowercase and replace any sequence of non‑alphanumeric characters with a single space. */
    private String normalizeFilterString(String s) {
        return s.toLowerCase().replaceAll("[^a-z0-9]+", " ").trim();
    }

    // ─────────────────── UI: Filter Dialog ───────────────────

    private void showFilterDialog(List<String> devices) {
        if (devices.isEmpty()) {
            Toast.makeText(this, "No recordings found", Toast.LENGTH_LONG).show();
            finish();
            return;
        }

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
        deviceSpinnerAdapter = adapter;   // <-- store for later background updates
        deviceSpinner.setAdapter(adapter);
        layout.addView(deviceSpinner);

        CheckBox cbAllDates = new CheckBox(this);
        cbAllDates.setText("All dates");
        cbAllDates.setChecked(true);
        layout.addView(cbAllDates);

        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd", Locale.US);

        TextView tvStart = new TextView(this);
        tvStart.setText("Start date:");
        layout.addView(tvStart);
        Button btnStartDate = new MaterialButton(this, null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle);
        btnStartDate.setText(sdf.format(startCal.getTime()));
        btnStartDate.setOnClickListener(v -> new DatePickerDialog(this,
                (view, y, m, d) -> {
                    startCal.set(y, m, d, 0, 0, 0);
                    startCal.set(Calendar.MILLISECOND, 0);
                    btnStartDate.setText(sdf.format(startCal.getTime()));
                    cbAllDates.setChecked(false);
                }, startCal.get(Calendar.YEAR), startCal.get(Calendar.MONTH),
                startCal.get(Calendar.DAY_OF_MONTH)).show());
        layout.addView(btnStartDate);

        TextView tvEnd = new TextView(this);
        tvEnd.setText("End date:");
        layout.addView(tvEnd);
        Button btnEndDate = new MaterialButton(this, null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle);
        btnEndDate.setText(sdf.format(endCal.getTime()));
        btnEndDate.setOnClickListener(v -> new DatePickerDialog(this,
                (view, y, m, d) -> {
                    endCal.set(y, m, d, 23, 59, 59);
                    endCal.set(Calendar.MILLISECOND, 999);
                    btnEndDate.setText(sdf.format(endCal.getTime()));
                    cbAllDates.setChecked(false);
                }, endCal.get(Calendar.YEAR), endCal.get(Calendar.MONTH),
                endCal.get(Calendar.DAY_OF_MONTH)).show());
        layout.addView(btnEndDate);

        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle("Select session")
                .setView(layout)
                .setPositiveButton("OK", (dialog, which) -> {
                    String device = (String) deviceSpinner.getSelectedItem();
                    long startMillis = cbAllDates.isChecked() ? 0 : startCal.getTimeInMillis();
                    long endMillis   = cbAllDates.isChecked() ? System.currentTimeMillis() : endCal.getTimeInMillis();
                    dialog.dismiss();
                    loadSessions(device, startMillis, endMillis);
                })
                .setNegativeButton("Cancel", (dialog, which) -> finish());

        filterDialog = builder.show();
    }

    // ─────────────────── Session Loading (cache‑driven) ───────────────────

    public void loadSessions(String deviceFilter, long startTime, long endTime) {
        AppLogger.d(TAG, ">>> loadSessions: device='" + deviceFilter + "', start=" + startTime + ", end=" + endTime);

        Executors.newSingleThreadExecutor().execute(() -> {
            try {
                // ---------- Step 1: filter matching cache entries ----------
                List<CacheEntry> matching = new ArrayList<>();
                for (CacheEntry e : cacheEntries) {
                    if (e.deviceName.isEmpty()) continue;   // CSVs are not loaded independently

                    // Device filter
                    if (deviceFilter != null && !deviceFilter.isEmpty()
                            && !normalizedContains(e.deviceName, deviceFilter)) {
                        continue;
                    }

                    // Date filter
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

                // ---------- Step 2: show the counter ----------
                runOnUiThread(() -> {
                    loadingCard.setVisibility(View.VISIBLE);
                    loadingText.setText("Loading 0/" + totalFiles + " files…");
                });

                // ---------- Step 3: parse each matching GPX ----------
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
                for (CacheEntry gpxEntry : matching) {
                    String base = gpxEntry.filename;
                    int dot = base.lastIndexOf('.');
                    if (dot > 0) base = base.substring(0, dot);

                    DocumentFile gpxFile = root.findFile(gpxEntry.filename);
                    if (gpxFile == null) continue;

                    // Parse GPX
                    GpxReader.Result gpxResult = null;
                    try (InputStream is = getContentResolver().openInputStream(gpxFile.getUri())) {
                        if (is != null) gpxResult = GpxReader.parse(is);
                    } catch (Exception e) {
                        AppLogger.e(TAG, "Failed to parse GPX " + gpxEntry.filename, e);
                    }
                    if (gpxResult == null) continue;

                    // Merge HRV from CSV if present
                    DocumentFile csvFile = root.findFile(base + ".csv");
                    if (csvFile != null) {
                        try (InputStream is = getContentResolver().openInputStream(csvFile.getUri())) {
                            if (is != null) {
                                List<RecordSample> csvSamples = CsvReader.parse(is);
                                mergeHrv(gpxResult.samples, csvSamples);
                            }
                        } catch (Exception e) {
                            AppLogger.e(TAG, "Failed to merge HRV from " + csvFile.getName(), e);
                        }
                    }

                    samples.addAll(gpxResult.samples);
                    fileCount++;

                    // Update the counter
                    int currentCount = fileCount;
                    runOnUiThread(() -> loadingText.setText("Loading " + currentCount + "/" + totalFiles + " files…"));
                }

                // ---------- Step 4: finish ----------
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

    private Set<String> getDistinctCachedDevices() {
        Set<String> devs = new TreeSet<>();
        for (CacheEntry e : cacheEntries) {
            if (!e.deviceName.isEmpty()) devs.add(e.deviceName);
        }
        return devs;
    }

    /** Merge RMSSD values from CSV samples into GPX samples by timestamp. */
    private void mergeHrv(List<RecordSample> gpxSamples, List<RecordSample> csvSamples) {
        Map<Long, Integer> csvHrvMap = new HashMap<>();
        for (RecordSample cs : csvSamples) {
            csvHrvMap.put(cs.timestampUtcMillis, cs.rmssd);
        }
        for (RecordSample gs : gpxSamples) {
            Integer hrv = csvHrvMap.get(gs.timestampUtcMillis);
            if (hrv != null) gs.rmssd = hrv;
        }
    }

    // ─────────────────── MediaStore fallback (only when no folder URI) ───────────────────

    private List<String> getAvailableDevicesFromMediaStore() {
        List<String> devices = new ArrayList<>();
        String sel = MediaStore.Files.FileColumns.RELATIVE_PATH + " LIKE ?";
        String[] args = new String[]{"%Paiesque/Recordings/%"};
        try (android.database.Cursor c = getContentResolver().query(
                MediaStore.Files.getContentUri("external"),
                new String[]{MediaStore.Files.FileColumns.DISPLAY_NAME},
                sel, args, null)) {
            if (c != null) while (c.moveToNext()) {
                String name = c.getString(0);
                if (name != null && name.toLowerCase().endsWith(".gpx")) {
                    // For MediaStore we can't do a header scan, just use filename heuristic
                    String dev = extractDeviceNameFromFilename(name);
                    if (dev != null && !devices.contains(dev)) devices.add(dev);
                }
            }
        } catch (Exception e) { AppLogger.e(TAG, "MediaStore scan error", e); }
        Collections.sort(devices);
        return devices;
    }

    // Simple filename extractor for MediaStore fallback (used only when no folder URI)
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

    // ─────────────────── Toolbar menu ───────────────────

    @Override
    public boolean onCreateOptionsMenu(android.view.Menu menu) {
        getMenuInflater().inflate(R.menu.analysis_menu, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(android.view.MenuItem item) {
        if (item.getItemId() == R.id.action_filter) {
            List<String> devices = new ArrayList<>(getDistinctCachedDevices());
            showFilterDialog(devices);
            return true;
        } else if (item.getItemId() == R.id.action_chart_options) {
            showChartOptionsDialog();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void showChartOptionsDialog() {
        final String[] metricLabels = {"Heart Rate", "Speed", "HRV (RMSSD)", "Altitude"};
        final SessionChartView.Metric[] metricValues = {
                SessionChartView.Metric.HR,
                SessionChartView.Metric.SPEED,
                SessionChartView.Metric.HRV,
                SessionChartView.Metric.ALT
        };
        final boolean[] checked = new boolean[4];
        List<SessionChartView.Metric> current = chartView.getActiveMetrics();
        for (int i = 0; i < 4; i++) checked[i] = current.contains(metricValues[i]);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(32, 16, 32, 16);

        final CheckBox[] boxes = new CheckBox[4];
        for (int i = 0; i < 4; i++) {
            CheckBox cb = new CheckBox(this);
            cb.setText(metricLabels[i]);
            cb.setChecked(checked[i]);
            boxes[i] = cb;
            layout.addView(cb);
            int idx = i;
            cb.setOnCheckedChangeListener((btn, isChecked) -> {
                checked[idx] = isChecked;
                // Enforce maximum of two selected metrics
                int count = 0;
                for (boolean b : checked) if (b) count++;
                if (count > 2) {
                    // Uncheck the first checkbox that isn't the one just changed
                    for (int j = 0; j < 4; j++) {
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
                    for (int i = 0; i < 4; i++) if (checked[i]) selected.add(metricValues[i]);
                    if (selected.isEmpty()) selected.add(SessionChartView.Metric.HR);  // fallback

                    chartView.setActiveMetrics(selected);
                    chartView.setShowElapsed(cbElapsed.isChecked());

                    // Persist to SettingsManager
                    if (selected.size() >= 1) {
                        settingsManager.setAnalysisMetric1(selected.get(0).name());
                    } else {
                        settingsManager.setAnalysisMetric1(SessionChartView.Metric.HR.name());
                    }
                    if (selected.size() >= 2) {
                        settingsManager.setAnalysisMetric2(selected.get(1).name());
                    } else {
                        settingsManager.setAnalysisMetric2(SessionChartView.Metric.SPEED.name());
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    // ─────────────────── Helpers ───────────────────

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
        super.onDestroy();
        if (mapHelper != null) mapHelper.onDestroy();
    }
}