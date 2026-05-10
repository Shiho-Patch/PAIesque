package org.ojrandom.paiesque.analysis;

import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TableLayout;
import android.widget.TableRow;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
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
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.Executors;

public class AnalysisActivity extends AppCompatActivity {

    private static final String TAG = "AnalysisActivity";
    private static final String PREFS_KEY_FOLDER_URI = "analysis_folder_uri";
    private static final int MAX_SAMPLES = 100_000;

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

    // Persistent track point cache
    private AnalysisCacheDbHelper cacheDb;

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
        TileServerConfig defaultCfg = new TileServerConfig(
                "OpenStreetMap Standard",
                "https://tile.openstreetmap.org/{z}/{x}/{y}.png",
                true);
       //  mapHelper.setTileServer(defaultCfg);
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

        // ---- Folder access flow ----
        String savedUri = getPreferences(MODE_PRIVATE).getString(PREFS_KEY_FOLDER_URI, null);
        if (savedUri != null) {
            folderUri = Uri.parse(savedUri);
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

    // ─────────────────── Folder Access ───────────────────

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

    /**
     * Lists all display names of files in the selected recordings folder.
     */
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

                // Build device list sorted by most recent recording first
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

                // ---- Cleanup orphaned track points from the cache DB ----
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

    // ─────────────────── Date helper ───────────────────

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

    // ─────────────────── Custom Calendar Dialog ───────────────────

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

    // ─────────────────── Filter Dialog ───────────────────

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

    // ─────────────────── Session Loading ───────────────────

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
                        // File was deleted since the last folder scan.
                        // Remove its stale entries from both caches.
                        AppLogger.d(TAG, "File no longer exists, removing from caches: " + gpxEntry.filename);
                        cacheDb.deleteFile(gpxEntry.filename);
                        cacheEntries.remove(gpxEntry);
                        saveCache();   // persist the updated header cache
                        continue;
                    }

                    long lastModified = gpxEntry.lastModified;   // from the header cache (JSON)
                    AppLogger.d(TAG, "Processing: " + gpxEntry.filename + " lastModified=" + lastModified);

                    // ── Cache lookup ──
                    if (cacheDb.isFileCached(gpxEntry.filename, lastModified)) {
                        AppLogger.d(TAG, "Cache hit: " + gpxEntry.filename);
                        List<RecordSample> cachedSamples = cacheDb.getPoints(gpxEntry.filename, startTime, endTime);
                        samples.addAll(cachedSamples);
                        totalLoadedSamples += cachedSamples.size();
                    } else {
                        // ── Parse once and store in cache ──
                        AppLogger.d(TAG, "Cache miss, parsing: " + gpxEntry.filename);
                        GpxReader.Result gpxResult = null;
                        try (InputStream is = getContentResolver().openInputStream(gpxFile.getUri())) {
                            if (is != null) gpxResult = GpxReader.parse(is);
                        } catch (Exception e) {
                            AppLogger.e(TAG, "Failed to parse GPX " + gpxEntry.filename, e);
                        }
                        if (gpxResult == null) continue;

                        // Merge HRV/distance from companion CSV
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

                        // Store full file in cache
                        AppLogger.d(TAG, "Inserting into cache: " + gpxEntry.filename + " with " + gpxResult.samples.size() + " points, mod=" + lastModified);
                        cacheDb.insertFile(gpxEntry.filename, lastModified, gpxResult.samples);

                        // Filter for the requested time range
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

    // ─────────────────── Helpers ───────────────────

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

    // ─────────────────── Menu and chart options ───────────────────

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
        }
        return super.onOptionsItemSelected(item);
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
        super.onDestroy();
        if (mapHelper != null) mapHelper.onDestroy();
        if (cacheDb != null) {
            cacheDb.close();
        }
    }
}