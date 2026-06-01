package org.ojrandom.paiesque;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Bundle;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.util.TypedValue;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.widget.Toolbar;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.IntentSenderRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;

import org.ojrandom.paiesque.calculation.CalculationManager;
import org.ojrandom.paiesque.calculation.CalculationProgressListener;
import org.ojrandom.paiesque.chart.ChartDataRepository;
import org.ojrandom.paiesque.chart.ChartViewController;
import org.ojrandom.paiesque.chart.LegendHelper;
import org.ojrandom.paiesque.chart.LegendSection;
import org.ojrandom.paiesque.chart.SettingsNavigator;
import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.managers.DataManager;
import org.ojrandom.paiesque.data.models.DeviceInfo;
import org.ojrandom.paiesque.managers.SettingsManager;
import org.ojrandom.paiesque.data.repositories.SettingsRepository;
import org.ojrandom.paiesque.data.repositories.SettingsRepository.ChartSettings;
import org.ojrandom.paiesque.exportimport.BackupExportManager;
import org.ojrandom.paiesque.exportimport.BackupImportManager;
import org.ojrandom.paiesque.data.healthconnect.HealthConnectDataSource;
import org.ojrandom.paiesque.data.healthconnect.HealthConnectHelper;
import org.ojrandom.paiesque.data.healthconnect.HealthConnectPermissionHelper;
import org.ojrandom.paiesque.data.repositories.DeviceRepository;
import org.ojrandom.paiesque.data.repositories.TimestampRepository;
import org.ojrandom.paiesque.exportimport.CsvExportManager;
import org.ojrandom.paiesque.exportimport.CsvImportManager;
import org.ojrandom.paiesque.exportimport.FileOperationsManager;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.logging.LogViewerActivity;
import org.ojrandom.paiesque.recording.RecordingRepository;
import org.ojrandom.paiesque.settings.GlobalSettingsActivity;
import org.ojrandom.paiesque.ui.DateRangeDialog;
import org.ojrandom.paiesque.managers.MenuManager;
import org.ojrandom.paiesque.managers.ProgressManager;
import org.ojrandom.paiesque.chart.ChartSaveHelper;
import org.ojrandom.paiesque.ui.DeleteHeartRateDialog;

import java.io.File;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;


public class MainActivity extends AppCompatActivity implements
        CalculationProgressListener, MenuManager.MenuActionListener,
        DateRangeDialog.DateRangeListener, DeleteHeartRateDialog.DeleteListener {

    private static final String TAG = "MainActivity";
    public static final String CURRENT_DEVICE_ALL_MERGED = "MERGED_ALL";

    // Manager instances
    private ProgressManager progressManager;
    private CalculationManager calculationManager;
    private DataManager dataManager;
    private FileOperationsManager fileOperationsManager;
    private MenuManager menuManager;
    private SettingsRepository settingsRepository;
    private CsvExportManager csvExportManager;

    // Health Connect instances
    private HealthConnectDataSource healthConnectDataSource;
    private HealthConnectPermissionHelper permissionHelper;
    private ActivityResultLauncher<IntentSenderRequest> permissionLauncher;

    // Data fields
    private String currentDevice;
    private List<String> deviceNames;
    private SwipeRefreshLayout swipeRefreshLayout;
    private Spinner deviceSpinner;
    private ArrayAdapter<String> deviceAdapter;
    private boolean isSettingsDialogOpen = false;

    // Legend UI elements
    private LinearLayout legendContainer;
    private LinearLayout legendContent;
    private TextView legendHeader;
    private boolean isLegendExpanded = false;
    private LegendHelper legendHelper;

    private ActivityResultLauncher<Intent> healthConnectPermissionLauncher;

    public static final int REQUEST_HEALTH_CONNECT = 1001;
    public static final int REQUEST_SETTINGS = 1002;
    public static final int REQUEST_HEALTH_CONNECT_MENU = 1003;
    public static final int REQUEST_SLEEP_SETTINGS = 1004;
    private static final int REQUEST_ANALYSIS = 1005;  // not strictly needed, but for consistency

    // Chart-related fields
    private ChartViewController chartController;
    private MaterialButtonToggleGroup trimpMethodToggle;
    private ImageButton btnDateRange;
    private ImageButton btnSaveChart;
    private ImageButton btnZoomIn;
    private ImageButton btnZoomOut;
    private MaterialButton btnLayer7day;

    private ImageButton btnRecord;

    // Launcher for method-specific settings (Banister, iTRIMP, etc.)
    private final ActivityResultLauncher<Intent> methodSettingsLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == RESULT_OK) {
                    AppLogger.d(TAG, "Method settings saved, triggering recalculation");
                    // Timestamps are already reset by SettingsManager setters
                    startPaiCalculation();
                }
                refreshLegend();
            }
    );

    // Launcher for global settings (physiological profile)
    private final ActivityResultLauncher<Intent> settingsLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == RESULT_OK) {
                    AppLogger.d(TAG, "Settings saved");
                    dataManager.getSettingsManager().setFirstRunComplete();
                    loadDevicesAndUpdateSpinner();
                    // Timestamps are already reset by SettingsManager setters
                    startPaiCalculation();
                }
                // Always refresh legend when returning from settings
                refreshLegend();
            }
    );

    private final ActivityResultLauncher<Intent> exportBackupLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                    Uri exportUri = result.getData().getData();
                    if (exportUri != null) {
                        showProgressDialog(getString(R.string.toast_starting_backup_export));
                        new Thread(() -> {
                            BackupExportManager exportManager = new BackupExportManager(MainActivity.this);
                            exportManager.setProgressListener(MainActivity.this);
                            boolean success = exportManager.exportBackup(exportUri);
                            runOnUiThread(() -> {
                                dismissProgressDialog();
                                if (success) {
                                    Toast.makeText(MainActivity.this, R.string.toast_backup_export_success, Toast.LENGTH_LONG).show();
                                } else {
                                    Toast.makeText(MainActivity.this, R.string.toast_backup_export_failed, Toast.LENGTH_LONG).show();
                                }
                            });
                        }).start();
                    }
                }
            }
    );

    // Simple save listener
    private final ChartSaveHelper.SaveListener saveListener = new ChartSaveHelper.SaveListener() {
        @Override
        public void onSuccess() {
            runOnUiThread(() ->
                    Toast.makeText(MainActivity.this,
                            "Chart saved to Pictures/Paiesque folder",
                            Toast.LENGTH_LONG).show());
        }

        @Override
        public void onError(String message) {
            runOnUiThread(() ->
                    Toast.makeText(MainActivity.this, message, Toast.LENGTH_SHORT).show());
        }
    };

    private final CsvExportManager.ExportListener csvExportListener = new CsvExportManager.ExportListener() {
        @Override
        public void onComplete(String folderPath) {
            runOnUiThread(() ->
                    Toast.makeText(MainActivity.this,
                            "CSV files saved to: " + folderPath,
                            Toast.LENGTH_LONG).show());
        }

        @Override
        public void onError(String errorMessage) {
            runOnUiThread(() ->
                    Toast.makeText(MainActivity.this,
                            "CSV export failed: " + errorMessage,
                            Toast.LENGTH_SHORT).show());
        }
    };

    private final ActivityResultLauncher<Intent> importBackupLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                AppLogger.d(TAG, "Import backup result: " + result.getResultCode() + ", data: " + result.getData());

                if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                    Uri backupUri = result.getData().getData();
                    AppLogger.d(TAG, "Backup URI: " + backupUri);

                    if (backupUri != null) {
                        showProgressDialog(getString(R.string.toast_starting_backup_import));
                        new Thread(() -> {
                            try {
                                BackupImportManager importManager = new BackupImportManager(MainActivity.this);
                                importManager.setProgressListener(MainActivity.this);
                                boolean success = importManager.importBackup(backupUri);
                                runOnUiThread(() -> {
                                    dismissProgressDialog();
                                    if (success) {
                                        Toast.makeText(MainActivity.this, R.string.toast_backup_import_success, Toast.LENGTH_LONG).show();

                                        // Reset all timestamps to force full recalculation
                                        resetAllTimestamps();

                                        // Load devices and trigger recalculation
                                        loadDevicesAndUpdateSpinner();
                                        if (currentDevice != null) {
                                            startPaiCalculation();
                                        }
                                    } else {
                                        Toast.makeText(MainActivity.this, R.string.toast_backup_import_failed, Toast.LENGTH_LONG).show();
                                    }
                                });
                            } catch (Exception e) {
                                AppLogger.e(TAG, "Import backup error", e);
                                runOnUiThread(() -> {
                                    dismissProgressDialog();
                                    Toast.makeText(MainActivity.this, getString(R.string.toast_import_error, e.getMessage()), Toast.LENGTH_LONG).show();
                                });
                            }
                        }).start();
                    } else {
                        AppLogger.e(TAG, "Backup URI is null");
                    }
                } else {
                    AppLogger.d(TAG, "Import cancelled or failed, result code: " + result.getResultCode());
                }
            }
    );

    private final ActivityResultLauncher<Intent> csvImportLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                    Uri csvUri = result.getData().getData();
                    if (csvUri != null) {
                        importCsvFile(csvUri);
                    }
                }
            }
    );

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_main);

        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);

        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayShowTitleEnabled(false);
        }

        AppLogger.d(TAG, "=== MainActivity onCreate ===");

        if (savedInstanceState != null) {
            if (savedInstanceState.containsKey("currentDevice")) {
                currentDevice = savedInstanceState.getString("currentDevice");
            }
            if (savedInstanceState.containsKey("legendExpanded")) {
                isLegendExpanded = savedInstanceState.getBoolean("legendExpanded", false);
            }
        }

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            androidx.core.graphics.Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        PaiesqueApplication app = (PaiesqueApplication) getApplication();
        dataManager = app.getDataManager();
        settingsRepository = new SettingsRepository(dataManager.getSettingsManager());

        // Initialize legend helper
        legendHelper = new LegendHelper(this, dataManager.getSettingsManager());

        setupHealthConnect();

        initializeManagers();
        setupUI();
        setupCalculationListener();

        // Restore legend state if needed
        if (isLegendExpanded) {
            legendContainer.setVisibility(View.VISIBLE);
            legendHeader.setText("▲ LEGEND & INTERPRETATION");
            legendContent.setVisibility(View.VISIBLE);
            updateLegend();
        }

        // ========== CRASH RECOVERY FOR UNFINISHED RECORDINGS ==========
        RecordingRepository recordingRepo = dataManager.getRecordingRepository();
        if (recordingRepo.hasUnfinishedRecording()) {
            new AlertDialog.Builder(this)
                    .setTitle("Unfinished Recording")
                    .setMessage("A recording was not saved properly. What would you like to do?")
                    .setPositiveButton("Save", (dialog, which) -> {
                        recordingRepo.saveRecording(null);
                        Toast.makeText(this, "Recording saved", Toast.LENGTH_SHORT).show();
                    })
                    .setNegativeButton("Discard", (dialog, which) -> {
                        recordingRepo.discardRecording();
                        Toast.makeText(this, "Recording discarded", Toast.LENGTH_SHORT).show();
                    })
                    .setNeutralButton("Resume", (dialog, which) -> {
                        // For resume, we need the user and device IDs.
                        // Since we cannot resume automatically, we inform the user to start a new recording.
                        recordingRepo.discardRecording();
                        Toast.makeText(this, "Please start a new recording", Toast.LENGTH_SHORT).show();
                    })
                    .show();
        }
        // ========== END CRASH RECOVERY ==========

        // First-run flow: show HealthConnect setup and/or settings if needed
        if (dataManager.getSettingsManager().isFirstRunComplete()) {
            AppLogger.d(TAG, "First-run already complete, starting normal operation");
            loadDevicesAndUpdateSpinner();
            if (currentDevice != null) {
                startPaiCalculation();
            }
        } else {
            startInitializationFlow();
        }
    }

    /**
     * First-run initialization flow - shows HealthConnect permission dialog
     * and then optionally settings (non-blocking, user can dismiss)
     */
    private void startInitializationFlow() {
        AppLogger.d(TAG, "=== startInitializationFlow ===");

        // Check if we already have a database with data
        boolean dbExists = hasPaiesqueDatabase();
        boolean hasDevices = false;

        if (dbExists) {
            hasDevices = loadDevicesAndUpdateSpinner();
        }

        // If no database or no devices, show HealthConnect setup
        if (!dbExists || !hasDevices) {
            AppLogger.d(TAG, "Need to sync data - launching HealthConnectActivity");
            Intent intent = new Intent(this, HealthConnectActivity.class);
            startActivityForResult(intent, REQUEST_HEALTH_CONNECT);
            return;
        }

        // If we have data but first-run not complete, show settings dialog (non-blocking)
        // User can dismiss and configure later via menu
        if (!dataManager.getSettingsManager().isFirstRunComplete()) {
            AppLogger.d(TAG, "First-run: showing settings dialog (user can dismiss)");
            isSettingsDialogOpen = true;
            openSettingsForResult();
        }
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        AppLogger.d(TAG, "=== MainActivity onSaveInstanceState - activity being destroyed ===");

        if (currentDevice != null) {
            outState.putString("currentDevice", currentDevice);
        }

        outState.putBoolean("legendExpanded", isLegendExpanded);
    }

    @Override
    protected void onRestoreInstanceState(@NonNull Bundle savedInstanceState) {
        super.onRestoreInstanceState(savedInstanceState);

        if (savedInstanceState.containsKey("currentDevice")) {
            currentDevice = savedInstanceState.getString("currentDevice");
        }

        if (savedInstanceState.containsKey("legendExpanded")) {
            isLegendExpanded = savedInstanceState.getBoolean("legendExpanded", false);
        }

        loadDevicesAndUpdateSpinner();
    }

    @Override
    protected void onPause() {
        super.onPause();
        // Dismiss spinner dropdown if open – prevents WindowLeaked crash
        if (deviceSpinner != null) {
            deviceSpinner.clearFocus();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();

        // Make legend container visible (it starts as gone in XML)
        if (legendContainer != null) {
            legendContainer.setVisibility(View.VISIBLE);
        }

        AppLogger.d(TAG, "onResume - legendContainer visibility: " +
                (legendContainer != null ? legendContainer.getVisibility() : "null"));
        AppLogger.d(TAG, "onResume - isLegendExpanded: " + isLegendExpanded);

        // Ensure device list is populated if needed (e.g., after data deletion)
        if (currentDevice == null && hasPaiesqueDatabase()) {
            loadDevicesAndUpdateSpinner();
        }

        // Refresh chart if no calculation is running
        if (currentDevice != null && !CalculationManager.isCalculationRunning()) {
            chartController.regenerateChart();
        }

        // Refresh legend when returning to activity
        refreshLegend();

        updateRecordButtonState();
    }

    /**
     * Reset all timestamps to 0 for all devices and calculation types
     * Used after backup import to force full recalculation
     */
    private void resetAllTimestamps() {
        TimestampRepository timestampRepo = dataManager.getPaiesqueDBManager().getTimestampRepository();
        if (timestampRepo == null) {
            AppLogger.e(TAG, "Cannot reset timestamps - repository not available");
            return;
        }

        // Get all device IDs that have timestamps
        List<Integer> deviceIds = timestampRepo.getAllDeviceIds();

        // Reset all calculation types for each device
        for (int deviceId : deviceIds) {
            timestampRepo.resetTimestamp(deviceId, AppConstants.TimestampTable.Types.TRIMP);
            timestampRepo.resetTimestamp(deviceId, AppConstants.TimestampTable.Types.RHR);
            timestampRepo.resetTimestamp(deviceId, AppConstants.TimestampTable.Types.HRV);
        }

        // Also reset merged device (-1)
        timestampRepo.resetTimestamp(-1, AppConstants.TimestampTable.Types.TRIMP);
        timestampRepo.resetTimestamp(-1, AppConstants.TimestampTable.Types.RHR);
        timestampRepo.resetTimestamp(-1, AppConstants.TimestampTable.Types.HRV);

        AppLogger.d(TAG, "Reset all timestamps for " + deviceIds.size() + " devices and merged device");
    }

    @Override
    public void onExportBackup() {
        String fileName = "Paiesque_Backup_" +
                java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")) +
                ".db";

        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/x-sqlite3");
        intent.putExtra(Intent.EXTRA_TITLE, fileName);
        exportBackupLauncher.launch(intent);
    }

    @Override
    public void onImportBackup() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");

        String[] mimeTypes = {
                "application/x-sqlite3",
                "application/octet-stream",
                "application/vnd.sqlite3",
                "application/sqlite3"
        };
        intent.putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes);

        importBackupLauncher.launch(intent);
    }

    @Override
    public void onImportCsv() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/csv");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"text/csv", "text/comma-separated-values"});
        csvImportLauncher.launch(intent);
    }

    @Override
    public void onDeleteHeartRateData() {
        DeleteHeartRateDialog.newInstance().show(getSupportFragmentManager(), "DeleteHeartRateDialog");
    }

    @Override
    public void onStartRecording() {
        Intent intent = new Intent(this, org.ojrandom.paiesque.recording.RecordingActivity.class);
        startActivity(intent);
    }

    @Override
    public void onDeleteConfirmed(int deviceId, long startTimestamp, long endTimestamp) {
        AppLogger.d(TAG, "Delete confirmed: device=" + deviceId +
                ", start=" + startTimestamp + ", end=" + endTimestamp);

        showProgressDialog("Deleting heart rate samples...");

        dataManager.getBackgroundExecutor().execute(() -> {
            try {
                int deleted = dataManager.deleteHeartRateSamples(deviceId, startTimestamp, endTimestamp);

                if (deleted > 0) {
                    // Reset timestamps for this specific device
                    TimestampRepository timestampRepo = dataManager.getPaiesqueDBManager().getTimestampRepository();
                    if (timestampRepo != null) {
                        // Reset for the specific device
                        timestampRepo.resetTimestamp(deviceId, AppConstants.TimestampTable.Types.TRIMP);
                        timestampRepo.resetTimestamp(deviceId, AppConstants.TimestampTable.Types.RHR);

                        // ALSO reset for merged device (-1) since aggregated data is affected
                        timestampRepo.resetTimestamp(-1, AppConstants.TimestampTable.Types.TRIMP);
                        timestampRepo.resetTimestamp(-1, AppConstants.TimestampTable.Types.RHR);

                        AppLogger.d(TAG, "Reset TRIMP and RHR timestamps for device " + deviceId + " and merged device (-1)");
                    }

                    runOnUiThread(() -> {
                        dismissProgressDialog();
                        Toast.makeText(MainActivity.this,
                                "Deleted " + deleted + " samples. Recalculating...",
                                Toast.LENGTH_SHORT).show();

                        // Trigger recalculation for current device
                        if (currentDevice != null && !CalculationManager.isCalculationRunning()) {
                            startPaiCalculation();
                        }
                    });
                } else {
                    runOnUiThread(() -> {
                        dismissProgressDialog();
                        Toast.makeText(MainActivity.this,
                                "No samples deleted",
                                Toast.LENGTH_SHORT).show();
                    });
                }
            } catch (Exception e) {
                AppLogger.e(TAG, "Error deleting heart rate samples", e);
                runOnUiThread(() -> {
                    dismissProgressDialog();
                    Toast.makeText(MainActivity.this,
                            "Error: " + e.getMessage(),
                            Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void showProgressDialog(String message) {
        runOnUiThread(() -> {
            progressManager.showProgress(true);
            progressManager.updateProgress(0, 100, message);
        });
    }

    private void dismissProgressDialog() {
        runOnUiThread(() -> {
            progressManager.showProgress(false);
            progressManager.updateProgress(0, 100, "Ready");
        });
    }

    private void initializeManagers() {
        progressManager = new ProgressManager(
                this,
                findViewById(R.id.progress_indicator),
                findViewById(R.id.progress_calculation),
                findViewById(R.id.text_progress_title),
                findViewById(R.id.text_progress_status)
        );

        calculationManager = new CalculationManager(dataManager);
        fileOperationsManager = new FileOperationsManager(this);
        menuManager = new MenuManager(this);
        menuManager.setActionListener(this);
        csvExportManager = new CsvExportManager(this, dataManager.getPaiesqueDBManager());

        swipeRefreshLayout = findViewById(R.id.swipe_refresh_layout);
        setupSwipeRefresh();
        setupDeviceSpinner();
    }

    private void setupUI() {
        LinearLayout chartContainer = findViewById(R.id.chart_container);
        trimpMethodToggle = findViewById(R.id.trimp_method_toggle);
        btnDateRange = findViewById(R.id.btn_date_range);
        btnSaveChart = findViewById(R.id.btn_save_chart);
        btnZoomIn = findViewById(R.id.btn_zoom_in);
        btnZoomOut = findViewById(R.id.btn_zoom_out);
        btnLayer7day = findViewById(R.id.btn_layer_7day);

        // Legend views
        legendContainer = findViewById(R.id.legend_container);
        legendContent = findViewById(R.id.legend_content);
        legendHeader = findViewById(R.id.legend_header);

        // Legend click listener
        legendHeader.setOnClickListener(v -> toggleLegend());

        // Get current settings
        SettingsRepository.ChartSettings chartSettings = settingsRepository.getChartSettings();
        int currentTrimpMethod = chartSettings.getTrimpMethod();
        int currentEndDate = chartSettings.getEndDate();
        int currentDuration = chartSettings.getDuration();
        float currentZoomFactor = settingsRepository.getChartZoomFactor();

        // Initialize chart controller
        ChartDataRepository dataRepository = new ChartDataRepository(dataManager.getPaiesqueDBManager());
        chartController = new ChartViewController(
                this,
                chartContainer,
                dataRepository,
                settingsRepository,
                getDeviceIdForCurrentDevice(),
                currentZoomFactor,
                currentTrimpMethod,
                currentEndDate,
                currentDuration
        );

        setTrimpMethodToggle(currentTrimpMethod);

        trimpMethodToggle.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) return;
            int methodId = getMethodIdFromButtonId(checkedId);
            SettingsRepository.ChartSettings current = settingsRepository.getChartSettings();

            SettingsRepository.ChartSettings updatedSettings = new SettingsRepository.ChartSettings(
                    methodId,
                    current.getEndDate(),
                    current.getDuration(),
                    current.isLayerTrimp(),
                    current.isLayerAcwrPol(),
                    current.isLayer7day(),
                    current.isLayerRhrDaily(),
                    current.isLayerRhrTrends(),
                    current.isLayerHrvDaily(),
                    current.isLayerHrvTrends(),
                    current.isShowPaiTimeLine()
            );

            settingsRepository.saveChartSettings(updatedSettings);
            chartController.updateSettings(methodId, current.getEndDate(), current.getDuration());
            update7DayButtonText();
            refreshLegend();
        });

        btnDateRange.setOnClickListener(v -> showDateRangeDialog());
        btnSaveChart.setOnClickListener(v -> saveCurrentChart());
        btnRecord = findViewById(R.id.btn_record);
        btnRecord.setOnClickListener(v -> {
            Intent intent = new Intent(MainActivity.this, org.ojrandom.paiesque.recording.RecordingActivity.class);
            startActivity(intent);
        });
        btnRecord.setOnLongClickListener(v -> {
            Toast.makeText(MainActivity.this, "Opening analysis", Toast.LENGTH_SHORT).show();
            Intent intent = new Intent(MainActivity.this, org.ojrandom.paiesque.analysis.AnalysisActivity.class);
            startActivity(intent);
            return true;
        });
        btnZoomIn.setOnClickListener(v ->
                chartController.setZoomFactor(chartController.getZoomFactor() +
                        AppConstants.ChartPreferences.ZOOM_STEP));

        btnZoomOut.setOnClickListener(v ->
                chartController.setZoomFactor(chartController.getZoomFactor() -
                        AppConstants.ChartPreferences.ZOOM_STEP));

        // ========== Layer toggle buttons (immediate UI refresh, no recalculation) ==========
        MaterialButton btnLayerTrimp = findViewById(R.id.btn_layer_trimp);
        MaterialButton btnLayerAcwrPol = findViewById(R.id.btn_layer_acwr_pol);
        MaterialButton btnLayerRhrDaily = findViewById(R.id.btn_layer_rhr);
        MaterialButton btnLayerRhrTrends = findViewById(R.id.btn_layer_rhr_trends);
        MaterialButton btnLayerHrvDaily = findViewById(R.id.btn_layer_hrv);
        MaterialButton btnLayerHrvTrends = findViewById(R.id.btn_layer_hrv_trends);

        // Set initial selected states based on saved preferences
        SettingsRepository.ChartSettings initialSettings = settingsRepository.getChartSettings();

        btnLayerTrimp.setSelected(initialSettings.isLayerTrimp());
        btnLayerAcwrPol.setSelected(initialSettings.isLayerAcwrPol());
        btnLayer7day.setSelected(initialSettings.isLayer7day());
        btnLayerRhrDaily.setSelected(initialSettings.isLayerRhrDaily());
        btnLayerRhrTrends.setSelected(initialSettings.isLayerRhrTrends());
        btnLayerHrvDaily.setSelected(initialSettings.isLayerHrvDaily());
        btnLayerHrvTrends.setSelected(initialSettings.isLayerHrvTrends());

        // Set initial 7-day button text
        update7DayButtonText();

        // TRIMP layer click listener - immediate UI refresh
        btnLayerTrimp.setOnClickListener(v -> {
            SettingsRepository.ChartSettings current = settingsRepository.getChartSettings();
            boolean newState = !current.isLayerTrimp();
            btnLayerTrimp.setSelected(newState);

            // When turning TRIMP on, make sure 7DAY is off
            if (newState) {
                btnLayer7day.setSelected(false);
            }

            SettingsRepository.ChartSettings updatedSettings = new SettingsRepository.ChartSettings(
                    current.getTrimpMethod(),
                    current.getEndDate(),
                    current.getDuration(),
                    newState,
                    current.isLayerAcwrPol(),
                    false,
                    current.isLayerRhrDaily(),
                    current.isLayerRhrTrends(),
                    current.isLayerHrvDaily(),
                    current.isLayerHrvTrends(),
                    current.isShowPaiTimeLine()
            );

            settingsRepository.saveChartSettings(updatedSettings);
            chartController.regenerateChart();  // Immediate refresh
            refreshLegend();
        });

        // 7-day sum layer click listener - immediate UI refresh
        btnLayer7day.setOnClickListener(v -> {
            SettingsRepository.ChartSettings current = settingsRepository.getChartSettings();
            boolean newState = !current.isLayer7day();
            btnLayer7day.setSelected(newState);

            // When turning 7DAY on, make sure TRIMP is off
            if (newState) {
                btnLayerTrimp.setSelected(false);
            }

            SettingsRepository.ChartSettings updatedSettings = new SettingsRepository.ChartSettings(
                    current.getTrimpMethod(),
                    current.getEndDate(),
                    current.getDuration(),
                    false,
                    current.isLayerAcwrPol(),
                    newState,
                    current.isLayerRhrDaily(),
                    current.isLayerRhrTrends(),
                    current.isLayerHrvDaily(),
                    current.isLayerHrvTrends(),
                    current.isShowPaiTimeLine()
            );

            settingsRepository.saveChartSettings(updatedSettings);
            chartController.regenerateChart();  // Immediate refresh
            update7DayButtonText();
            refreshLegend();
        });

        // ACWR/POL layer click listener - immediate UI refresh
        btnLayerAcwrPol.setOnClickListener(v -> {
            SettingsRepository.ChartSettings current = settingsRepository.getChartSettings();
            boolean newState = !current.isLayerAcwrPol();
            btnLayerAcwrPol.setSelected(newState);

            SettingsRepository.ChartSettings updatedSettings = new SettingsRepository.ChartSettings(
                    current.getTrimpMethod(),
                    current.getEndDate(),
                    current.getDuration(),
                    current.isLayerTrimp(),
                    newState,
                    current.isLayer7day(),
                    current.isLayerRhrDaily(),
                    current.isLayerRhrTrends(),
                    current.isLayerHrvDaily(),
                    current.isLayerHrvTrends(),
                    current.isShowPaiTimeLine()
            );

            settingsRepository.saveChartSettings(updatedSettings);
            chartController.regenerateChart();  // Immediate refresh
            refreshLegend();
        });

        // RHR daily layer click listener - immediate UI refresh
        btnLayerRhrDaily.setOnClickListener(v -> {
            SettingsRepository.ChartSettings current = settingsRepository.getChartSettings();
            boolean newState = !current.isLayerRhrDaily();
            btnLayerRhrDaily.setSelected(newState);

            SettingsRepository.ChartSettings updatedSettings = new SettingsRepository.ChartSettings(
                    current.getTrimpMethod(),
                    current.getEndDate(),
                    current.getDuration(),
                    current.isLayerTrimp(),
                    current.isLayerAcwrPol(),
                    current.isLayer7day(),
                    newState,
                    current.isLayerRhrTrends(),
                    current.isLayerHrvDaily(),
                    current.isLayerHrvTrends(),
                    current.isShowPaiTimeLine()
            );

            settingsRepository.saveChartSettings(updatedSettings);
            chartController.regenerateChart();  // Immediate refresh
            refreshLegend();
        });

        // RHR trends layer click listener - immediate UI refresh
        btnLayerRhrTrends.setOnClickListener(v -> {
            SettingsRepository.ChartSettings current = settingsRepository.getChartSettings();
            boolean newState = !current.isLayerRhrTrends();
            btnLayerRhrTrends.setSelected(newState);

            SettingsRepository.ChartSettings updatedSettings = new SettingsRepository.ChartSettings(
                    current.getTrimpMethod(),
                    current.getEndDate(),
                    current.getDuration(),
                    current.isLayerTrimp(),
                    current.isLayerAcwrPol(),
                    current.isLayer7day(),
                    current.isLayerRhrDaily(),
                    newState,
                    current.isLayerHrvDaily(),
                    current.isLayerHrvTrends(),
                    current.isShowPaiTimeLine()
            );

            settingsRepository.saveChartSettings(updatedSettings);
            chartController.regenerateChart();  // Immediate refresh
            refreshLegend();
        });

        // HRV daily layer click listener - immediate UI refresh
        btnLayerHrvDaily.setOnClickListener(v -> {
            SettingsRepository.ChartSettings current = settingsRepository.getChartSettings();
            boolean newState = !current.isLayerHrvDaily();
            btnLayerHrvDaily.setSelected(newState);

            SettingsRepository.ChartSettings updatedSettings = new SettingsRepository.ChartSettings(
                    current.getTrimpMethod(),
                    current.getEndDate(),
                    current.getDuration(),
                    current.isLayerTrimp(),
                    current.isLayerAcwrPol(),
                    current.isLayer7day(),
                    current.isLayerRhrDaily(),
                    current.isLayerRhrTrends(),
                    newState,
                    current.isLayerHrvTrends(),
                    current.isShowPaiTimeLine()
            );

            settingsRepository.saveChartSettings(updatedSettings);
            chartController.regenerateChart();  // Immediate refresh
            refreshLegend();
        });

        // HRV trends layer click listener - immediate UI refresh
        btnLayerHrvTrends.setOnClickListener(v -> {
            SettingsRepository.ChartSettings current = settingsRepository.getChartSettings();
            boolean newState = !current.isLayerHrvTrends();
            btnLayerHrvTrends.setSelected(newState);

            SettingsRepository.ChartSettings updatedSettings = new SettingsRepository.ChartSettings(
                    current.getTrimpMethod(),
                    current.getEndDate(),
                    current.getDuration(),
                    current.isLayerTrimp(),
                    current.isLayerAcwrPol(),
                    current.isLayer7day(),
                    current.isLayerRhrDaily(),
                    current.isLayerRhrTrends(),
                    current.isLayerHrvDaily(),
                    newState,
                    current.isShowPaiTimeLine()
            );

            settingsRepository.saveChartSettings(updatedSettings);
            chartController.regenerateChart();  // Immediate refresh
            refreshLegend();
        });

        chartController.regenerateChart();
        updateDateRangeButtonText();
    }

    private void toggleLegend() {
        AppLogger.d(TAG, "toggleLegend - before: isExpanded=" + isLegendExpanded +
                ", container visibility=" + legendContainer.getVisibility());

        isLegendExpanded = !isLegendExpanded;
        legendContent.setVisibility(isLegendExpanded ? View.VISIBLE : View.GONE);
        legendHeader.setText(isLegendExpanded ? "▲ LEGEND & INTERPRETATION" : "▼ LEGEND & INTERPRETATION");

        AppLogger.d(TAG, "toggleLegend - after: isExpanded=" + isLegendExpanded +
                ", container visibility=" + legendContainer.getVisibility());

        if (isLegendExpanded) {
            updateLegend();
        }
    }

    /**
     * Update legend content based on current active layers
     */
    private void updateLegend() {
        if (!isLegendExpanded) return;

        SettingsRepository.ChartSettings settings = settingsRepository.getChartSettings();
        List<LegendSection> sections = legendHelper.getSectionsForActiveLayers(settings);

        legendContent.removeAllViews();

        if (sections.isEmpty()) {
            TextView emptyText = new TextView(this);
            emptyText.setText("No active layers to display.\nToggle layers above to see explanations.");
            emptyText.setTextColor(ContextCompat.getColor(this, R.color.text_hint));
            emptyText.setPadding(16, 16, 16, 16);
            emptyText.setGravity(android.view.Gravity.CENTER);
            legendContent.addView(emptyText);
            return;
        }

        // Add instruction hint at the top
        TextView hintView = new TextView(this);
        hintView.setText("Tap section headers (▶) to expand. Then tap subsection headers (▼ DETAILS) to see details. ⚙️ links open settings.");
        hintView.setTextSize(12);
        hintView.setTextColor(ContextCompat.getColor(this, R.color.text_hint));
        hintView.setPadding(16, 0, 16, 16);
        hintView.setAlpha(0.8f);
        legendContent.addView(hintView);

        // Get the selectable item background properly
        android.util.TypedValue outValue = new android.util.TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, outValue, true);

        for (int i = 0; i < sections.size(); i++) {
            LegendSection section = sections.get(i);

            // Create container for this main section
            LinearLayout sectionContainer = new LinearLayout(this);
            sectionContainer.setOrientation(LinearLayout.VERTICAL);
            sectionContainer.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));

            // Main section header (clickable)
            LinearLayout sectionHeader = new LinearLayout(this);
            sectionHeader.setOrientation(LinearLayout.HORIZONTAL);
            sectionHeader.setPadding(8, 12, 16, 12);

            if (outValue.resourceId != 0) {
                sectionHeader.setBackgroundResource(outValue.resourceId);
            }

            sectionHeader.setClickable(true);
            sectionHeader.setFocusable(true);

            // Section title with expand/collapse indicator
            TextView sectionTitleView = new TextView(this);
            sectionTitleView.setText(section.title);
            sectionTitleView.setTextSize(16);
            sectionTitleView.setTypeface(sectionTitleView.getTypeface(), android.graphics.Typeface.BOLD);
            sectionTitleView.setLayoutParams(new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));

            TextView sectionIndicator = new TextView(this);
            sectionIndicator.setText("▶"); // Collapsed by default
            sectionIndicator.setTextSize(16);
            sectionIndicator.setTextColor(ContextCompat.getColor(this, R.color.primaryColor));
            sectionIndicator.setPadding(8, 0, 0, 0);

            sectionHeader.addView(sectionTitleView);
            sectionHeader.addView(sectionIndicator);

            // Content container for this section (all subsections)
            LinearLayout sectionContent = new LinearLayout(this);
            sectionContent.setOrientation(LinearLayout.VERTICAL);
            sectionContent.setPadding(16, 0, 0, 0);
            sectionContent.setVisibility(View.GONE); // Collapsed by default

            // Add location hint if available (only visible when section expanded)
            if (section.locationHint != null) {
                TextView locationView = new TextView(this);
                locationView.setText(section.locationHint);
                locationView.setTextSize(12);
                locationView.setTextColor(ContextCompat.getColor(this, R.color.text_hint));
                locationView.setPadding(16, 8, 16, 8);
                locationView.setAlpha(0.8f);
                sectionContent.addView(locationView);
            }

            // Add all subsections to section content
            for (LegendSection.SubSection sub : section.subSections) {
                // Create container for this subsection
                LinearLayout subsectionContainer = new LinearLayout(this);
                subsectionContainer.setOrientation(LinearLayout.VERTICAL);
                subsectionContainer.setLayoutParams(new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT));

                // Subsection header (clickable)
                LinearLayout headerLayout = new LinearLayout(this);
                headerLayout.setOrientation(LinearLayout.HORIZONTAL);
                headerLayout.setPadding(16, 8, 16, 8);

                if (outValue.resourceId != 0) {
                    headerLayout.setBackgroundResource(outValue.resourceId);
                }

                headerLayout.setClickable(true);
                headerLayout.setFocusable(true);

                // Heading with settings indicator if applicable
                TextView headingView = new TextView(this);
                String headingText = sub.heading.toString();
                if (sub.settingsAction != null) {
                    headingView.setText(headingText + " ⚙️");
                } else {
                    headingView.setText(headingText);
                }
                headingView.setTextSize(15);
                headingView.setTypeface(headingView.getTypeface(), android.graphics.Typeface.BOLD);
                headingView.setLayoutParams(new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));

                TextView expandIndicator = new TextView(this);
                expandIndicator.setText("▶"); // Right arrow for collapsed state
                expandIndicator.setTextSize(15);
                expandIndicator.setTextColor(ContextCompat.getColor(this, R.color.primaryColor));

                headerLayout.addView(headingView);
                headerLayout.addView(expandIndicator);

                // Content (initially collapsed)
                LinearLayout contentLayout = new LinearLayout(this);
                contentLayout.setOrientation(LinearLayout.VERTICAL);
                contentLayout.setPadding(32, 0, 16, 12);
                contentLayout.setVisibility(View.GONE);

                TextView contentView = new TextView(this);
                contentView.setText(sub.content);
                contentView.setTextSize(13);
                contentView.setLineSpacing(4, 1);

                // CRITICAL: Enable clickable links
                contentView.setMovementMethod(LinkMovementMethod.getInstance());

                // Make settings links clickable
                if (sub.settingsAction != null) {
                    android.text.Spannable spannable = (android.text.Spannable) contentView.getText();
                    addSettingsClickHandlers(spannable, sub.settingsAction);
                }

                contentLayout.addView(contentView);

                // Store expansion state for subsection
                final boolean[] isSubExpanded = {false};
                final TextView subIndicatorRef = expandIndicator;
                final LinearLayout subContentRef = contentLayout;

                headerLayout.setOnClickListener(v -> {
                    isSubExpanded[0] = !isSubExpanded[0];
                    subContentRef.setVisibility(isSubExpanded[0] ? View.VISIBLE : View.GONE);
                    subIndicatorRef.setText(isSubExpanded[0] ? "▼" : "▶");
                });

                subsectionContainer.addView(headerLayout);
                subsectionContainer.addView(contentLayout);
                sectionContent.addView(subsectionContainer);
            }

            // Store expansion state for main section
            final boolean[] isSectionExpanded = {false};
            final TextView sectionIndicatorRef = sectionIndicator;
            final LinearLayout sectionContentRef = sectionContent;

            sectionHeader.setOnClickListener(v -> {
                isSectionExpanded[0] = !isSectionExpanded[0];
                sectionContentRef.setVisibility(isSectionExpanded[0] ? View.VISIBLE : View.GONE);
                sectionIndicatorRef.setText(isSectionExpanded[0] ? "▼" : "▶");
            });

            sectionContainer.addView(sectionHeader);
            sectionContainer.addView(sectionContent);
            legendContent.addView(sectionContainer);

            // Add separator between main sections except last
            if (i < sections.size() - 1) {
                View separator = new View(this);
                separator.setLayoutParams(new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, 1));
                separator.setBackgroundColor(ContextCompat.getColor(this, R.color.text_hint));
                separator.setAlpha(0.3f);
                separator.setPadding(0, 4, 0, 4);
                legendContent.addView(separator);
            }
        }
    }

    /**
     * Add click handlers to settings links in the text
     */
    private void addSettingsClickHandlers(android.text.Spannable spannable, String defaultAction) {
        String text = spannable.toString();
        AppLogger.d(TAG, "addSettingsClickHandlers - looking for ⚙️ in text starting with: " +
                (text.length() > 50 ? text.substring(0, 50) + "..." : text));

        int index = text.indexOf("⚙️ Settings:");
        AppLogger.d(TAG, "addSettingsClickHandlers - found ⚙️ at index: " + index + " for action: " + defaultAction);

        if (index >= 0) {
            int endIndex = text.indexOf('\n', index);
            if (endIndex == -1) endIndex = text.length();

            final String action = defaultAction;

            spannable.setSpan(new ClickableSpan() {
                @Override
                public void onClick(@NonNull View widget) {
                    AppLogger.d(TAG, "ClickableSpan.onClick() called for action: " + action);
                    Toast.makeText(MainActivity.this,
                            "Opening " + getSettingsName(action) + "...",
                            Toast.LENGTH_SHORT).show();
                    SettingsNavigator.openSettings(MainActivity.this, action);
                }

                @Override
                public void updateDrawState(@NonNull TextPaint ds) {
                    super.updateDrawState(ds);
                    ds.setColor(ContextCompat.getColor(MainActivity.this, R.color.primaryColor));
                    ds.setUnderlineText(true);
                    ds.setFakeBoldText(true);
                }
            }, index, endIndex, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

            AppLogger.d(TAG, "addSettingsClickHandlers - ClickableSpan added from " + index + " to " + endIndex);
        } else {
            // Also check for standalone ⚙️
            int gearIndex = text.indexOf("⚙️");
            if (gearIndex >= 0) {
                AppLogger.d(TAG, "addSettingsClickHandlers - found standalone ⚙️ at index: " + gearIndex);
                final String action = defaultAction;
                spannable.setSpan(new ClickableSpan() {
                    @Override
                    public void onClick(@NonNull View widget) {
                        AppLogger.d(TAG, "Standalone ⚙️ clicked for action: " + action);
                        SettingsNavigator.openSettings(MainActivity.this, action);
                    }

                    @Override
                    public void updateDrawState(@NonNull TextPaint ds) {
                        super.updateDrawState(ds);
                        ds.setColor(ContextCompat.getColor(MainActivity.this, R.color.primaryColor));
                        ds.setUnderlineText(false);
                    }
                }, gearIndex, gearIndex + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
    }

    /**
     * Get user-friendly settings name for toast messages
     */
    private String getSettingsName(String action) {
        switch (action) {
            case "banister": return "Banister Settings";
            case "itrimp": return "iTRIMP Settings";
            case "lttrimp": return "LT-TRIMP Settings";
            case "pai": return "PAI Settings";
            case "acwr": return "ACWR Settings";
            case "polarized": return "Polarized Targets";
            case "sleep": return "Sleep Settings";
            case "global": return "Global Settings";
            default: return "Settings";
        }
    }

    /**
     * Call this whenever layers or settings change
     */
    private void refreshLegend() {
        if (isLegendExpanded) {
            updateLegend();
        }
    }

    private void update7DayButtonText() {
        SettingsRepository.ChartSettings settings = settingsRepository.getChartSettings();

        if (settings.getTrimpMethod() == AppConstants.TrimpMethods.PAI) {
            btnLayer7day.setText("PAI 7d");
            btnLayer7day.setContentDescription("7-day simple sum (official PAI definition)");
        } else {
            int window = dataManager.getSettingsManager().getAcwrAcuteWindow();
            btnLayer7day.setText("EWMA " + window + "d");
            btnLayer7day.setContentDescription("EWMA with " + window + "-day window");
        }
    }

    private void saveCurrentChart() {
        String svgString = chartController.getLastGeneratedSvgString();
        if (svgString == null || svgString.isEmpty()) {
            Toast.makeText(this, "No chart data available", Toast.LENGTH_SHORT).show();
            return;
        }

        // Show a brief "Saving..." message
        Toast.makeText(this, "Saving chart to Pictures/Paiesque...", Toast.LENGTH_SHORT).show();

        // Save both files without user interaction
        ChartSaveHelper.saveChart(this, svgString, saveListener);
    }

    private int getMethodIdFromButtonId(int buttonId) {
        if (buttonId == R.id.method_banister) return AppConstants.TrimpMethods.BANISTER;
        if (buttonId == R.id.method_itrimp) return AppConstants.TrimpMethods.ITRIMP;
        if (buttonId == R.id.method_cheng) return AppConstants.TrimpMethods.CHENG;
        if (buttonId == R.id.method_pai) return AppConstants.TrimpMethods.PAI;
        return AppConstants.TrimpMethods.BANISTER;
    }

    private void setTrimpMethodToggle(int methodId) {
        int buttonId = R.id.method_banister;
        switch (methodId) {
            case AppConstants.TrimpMethods.BANISTER:
                buttonId = R.id.method_banister;
                break;
            case AppConstants.TrimpMethods.ITRIMP:
                buttonId = R.id.method_itrimp;
                break;
            case AppConstants.TrimpMethods.CHENG:
                buttonId = R.id.method_cheng;
                break;
            case AppConstants.TrimpMethods.PAI:
                buttonId = R.id.method_pai;
                break;
        }
        trimpMethodToggle.check(buttonId);
    }

    private void showDateRangeDialog() {
        AppLogger.d(TAG, "showDateRangeDialog: called");

        int deviceId = getDeviceIdForCurrentDevice();
        int[] range = dataManager.getPaiesqueDBManager().getMinMaxDatesForDevice(deviceId);

        if (range == null) {
            AppLogger.e(TAG, "showDateRangeDialog: No date range available");
            Toast.makeText(this, "No data available for date range", Toast.LENGTH_SHORT).show();
            return;
        }

        int minDate = range[0];
        int maxDate = range[1];

        AppLogger.d(TAG, "showDateRangeDialog: deviceId=" + deviceId +
                ", minDate=" + minDate + ", maxDate=" + maxDate);

        SettingsRepository.ChartSettings chartSettings = settingsRepository.getChartSettings();
        int currentEndDate = chartSettings.getEndDate();
        int currentDuration = chartSettings.getDuration();

        AppLogger.d(TAG, "showDateRangeDialog: current settings - endDate=" + currentEndDate +
                ", duration=" + currentDuration);

        if (currentEndDate != 0 && (currentEndDate < minDate || currentEndDate > maxDate)) {
            AppLogger.d(TAG, "showDateRangeDialog: currentEndDate invalid, resetting to maxDate");
            currentEndDate = maxDate;
        }

        int maxPossibleDuration = daysBetween(intToLocalDate(minDate), intToLocalDate(maxDate)) + 1;
        if (currentDuration < 1 || currentDuration > maxPossibleDuration) {
            AppLogger.d(TAG, "showDateRangeDialog: currentDuration invalid, setting to 30");
            currentDuration = 30;
            if (currentDuration > maxPossibleDuration) {
                currentDuration = maxPossibleDuration;
            }
        }

        DateRangeDialog dialog = DateRangeDialog.newInstance(minDate, maxDate,
                currentEndDate, currentDuration);
        dialog.show(getSupportFragmentManager(), "DateRangeDialog");
    }

    @Override
    public void onDateRangeSelected(int endDate, int duration) {
        AppLogger.d(TAG, "onDateRangeSelected: received endDate=" + endDate +
                (endDate == 0 ? " (TODAY)" : "") + ", duration=" + duration);

        SettingsRepository.ChartSettings current = settingsRepository.getChartSettings();

        SettingsRepository.ChartSettings updatedSettings = new SettingsRepository.ChartSettings(
                current.getTrimpMethod(),
                endDate,
                duration,
                current.isLayerTrimp(),
                current.isLayerAcwrPol(),
                current.isLayer7day(),
                current.isLayerRhrDaily(),
                current.isLayerRhrTrends(),
                current.isLayerHrvDaily(),
                current.isLayerHrvTrends(),
                current.isShowPaiTimeLine()
        );

        settingsRepository.saveChartSettings(updatedSettings);
        chartController.updateSettings(current.getTrimpMethod(), endDate, duration);
        updateDateRangeButtonText();
        update7DayButtonText();
        refreshLegend();
    }

    private void updateDateRangeButtonText() {
        SettingsRepository.ChartSettings settings = settingsRepository.getChartSettings();
        int endDate = settings.getEndDate();
        int duration = settings.getDuration();

        if (duration == 0) {
            btnDateRange.setContentDescription("Select date range");
            return;
        }

        LocalDate end = (endDate == 0) ? LocalDate.now() : intToLocalDate(endDate);
        LocalDate start = end.minusDays(duration - 1);

        String text = String.format("%s - %s (%d days)",
                start.format(DateTimeFormatter.ofPattern("dd.MM.yyyy")),
                end.format(DateTimeFormatter.ofPattern("dd.MM.yyyy")),
                duration);

        btnDateRange.setContentDescription(text);
    }

    private void updateRecordButtonState() {
        if (btnRecord == null) return;
        boolean running = org.ojrandom.paiesque.recording.RecordingService.isRunning();

        int colorRes;
        if (running) {
            colorRes = R.color.high_red;
        } else {
            // Use theme-aware color (same as other buttons)
            TypedValue value = new TypedValue();
            getTheme().resolveAttribute(com.google.android.material.R.attr.colorOnSurface, value, true);
            colorRes = value.resourceId;
        }

        android.content.res.ColorStateList tintList =
                androidx.core.content.ContextCompat.getColorStateList(this, colorRes);
        btnRecord.setImageTintList(tintList);

        btnRecord.setContentDescription(running ?
                "Recording in progress – tap to view" : "Open recording");
    }

    private void setupHealthConnect() {
        healthConnectDataSource = new HealthConnectDataSource(this);
        permissionHelper = new HealthConnectPermissionHelper(this);

        healthConnectPermissionLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    AppLogger.d(TAG, "Health Connect permission dialog completed");
                    verifyHealthConnectPermissionsAfterDialog();
                });
    }

    private void verifyHealthConnectPermissionsAfterDialog() {
        new Thread(() -> {
            try {
                HealthConnectHelper.PermissionStatus status =
                        healthConnectDataSource.getPermissionStatus();

                runOnUiThread(() -> {
                    progressManager.showProgress(false);

                    if (status != HealthConnectHelper.PermissionStatus.NOT_GRANTED) {
                        AppLogger.d(TAG, "Health Connect permissions VERIFIED: " + status);
                        initializeFromHealthConnect();
                    } else {
                        Toast.makeText(MainActivity.this,
                                "Health Connect permissions not granted",
                                Toast.LENGTH_LONG).show();
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    progressManager.showProgress(false);
                    Toast.makeText(MainActivity.this,
                            "Error checking permissions: " + e.getMessage(),
                            Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    private void initializeFromHealthConnect() {
        AppLogger.d(TAG, "=== initializeFromHealthConnect CALLED ===");

        progressManager.showProgress(true);
        progressManager.updateProgressStatus("Initializing from Health Connect...");

        // The method now runs on its own background thread internally
        boolean started = dataManager.initializeFromHealthConnect(new DataManager.DatabaseProgressListener() {
            @Override
            public void onProgress(String status) {
                runOnUiThread(() -> progressManager.updateProgressStatus(status));
            }

            @Override
            public void onComplete(boolean success) {
                runOnUiThread(() -> {
                    progressManager.showProgress(false);
                    if (success) {
                        Toast.makeText(MainActivity.this,
                                "Data loaded from Health Connect successfully",
                                Toast.LENGTH_SHORT).show();
                        loadDevicesAndUpdateSpinner();
                        startPaiCalculation();
                    } else {
                        Toast.makeText(MainActivity.this,
                                "Failed to load data from Health Connect",
                                Toast.LENGTH_LONG).show();
                    }
                });
            }

            @Override
            public void onError(String errorMessage) {
                runOnUiThread(() -> {
                    progressManager.showProgress(false);
                    showHealthConnectError(errorMessage);
                });
            }
        });

        if (!started) {
            progressManager.showProgress(false);
            Toast.makeText(this, "Sync already in progress", Toast.LENGTH_SHORT).show();
        }
    }

    private void refreshDatabaseFromHealthConnect() {
        AppLogger.d(TAG, "=== refreshDatabaseFromHealthConnect CALLED ===");

        if (!dataManager.isHealthConnectAvailable()) {
            Toast.makeText(this, "Health Connect not available", Toast.LENGTH_SHORT).show();
            swipeRefreshLayout.setRefreshing(false);
            return;
        }

        HealthConnectHelper.PermissionStatus status = permissionHelper.checkPermissionStatus();
        if (status == HealthConnectHelper.PermissionStatus.NOT_GRANTED) {
            Toast.makeText(this,
                    "Health Connect permissions not granted. Please grant permissions in Settings.",
                    Toast.LENGTH_LONG).show();
            swipeRefreshLayout.setRefreshing(false);
            return;
        }

        progressManager.showProgress(true);
        progressManager.updateProgressStatus("Refreshing data from Health Connect...");

        boolean started = dataManager.initializeFromHealthConnect(new DataManager.DatabaseProgressListener() {
            @Override
            public void onProgress(String status) {
                runOnUiThread(() -> progressManager.updateProgressStatus(status));
            }

            @Override
            public void onComplete(boolean success) {
                runOnUiThread(() -> {
                    progressManager.showProgress(false);
                    swipeRefreshLayout.setRefreshing(false);

                    if (success) {
                        Toast.makeText(MainActivity.this,
                                "Data refreshed successfully",
                                Toast.LENGTH_SHORT).show();

                        loadDevicesAndUpdateSpinner();
                        if (currentDevice != null) {
                            startPaiCalculation();
                        }
                    } else {
                        Toast.makeText(MainActivity.this,
                                "Failed to refresh data",
                                Toast.LENGTH_LONG).show();
                    }
                });
            }

            @Override
            public void onError(String errorMessage) {
                runOnUiThread(() -> {
                    progressManager.showProgress(false);
                    swipeRefreshLayout.setRefreshing(false);
                    showError("Refresh failed: " + errorMessage);
                });
            }
        });

        if (!started) {
            progressManager.showProgress(false);
            swipeRefreshLayout.setRefreshing(false);
            Toast.makeText(this, "Sync already in progress", Toast.LENGTH_SHORT).show();
        }
    }

    private List<String> getDeviceNamesFromDatabase() {
        try {
            List<DeviceInfo> devices = dataManager.getPaiesqueDBManager().getDevicesFromPaiesqueDb();
            List<String> deviceDisplayNames = new ArrayList<>();

            for (DeviceInfo device : devices) {
                deviceDisplayNames.add(device.getDisplayName());
            }

            Collections.sort(deviceDisplayNames);

            if (deviceDisplayNames.size() > 1) {
                deviceDisplayNames.add(getString(R.string.all_devices_merged));
            }

            return deviceDisplayNames;
        } catch (Exception e) {
            AppLogger.e(TAG, "Error getting device names", e);
            return null;
        }
    }
    private void showHealthConnectError(String errorMessage) {
        AppLogger.e(TAG, "Health Connect Error: " + errorMessage);
        runOnUiThread(() -> {
            Toast.makeText(this, "Health Connect: " + errorMessage, Toast.LENGTH_LONG).show();
        });
    }

    private synchronized void updateDeviceSpinner(List<String> devices, String currentDevice) {
        runOnUiThread(() -> {
            AppLogger.d(TAG, "updateDeviceSpinner - devices: " + devices + ", currentDevice: " + currentDevice);
            if (deviceAdapter != null && devices != null) {
                deviceAdapter.clear();

                if (devices.isEmpty()) {
                    deviceAdapter.add(getString(R.string.no_devices_available));
                    deviceSpinner.setEnabled(false);
                } else {
                    deviceAdapter.addAll(devices);
                    deviceSpinner.setEnabled(true);

                    int position = -1;
                    if (currentDevice != null) {
                        if (currentDevice.equals(CURRENT_DEVICE_ALL_MERGED)) {
                            position = devices.indexOf(getString(R.string.all_devices_merged));
                        } else {
                            position = devices.indexOf(currentDevice);
                        }
                    }

                    if (position >= 0 && position < devices.size()) {
                        AppLogger.d(TAG, "Setting spinner to position: " + position + ", device: " + devices.get(position));
                        deviceSpinner.setSelection(position);
                    }
                }
            }
        });
    }

    /**
     * Start recalculation if needed.
     * Checks timestamps to determine if TRIMP, RHR, or HRV need recalculation.
     * Uses appropriate device IDs based on recovery source setting.
     * Only starts calculation if not already running.
     */
    private void startPaiCalculation() {
        AppLogger.d(TAG, "=== startPaiCalculation CALLED ===");
        AppLogger.d(TAG, "currentDevice: " + currentDevice);

        // Early exit checks
        if (currentDevice == null) {
            AppLogger.d(TAG, "Skipping calculation - no device");
            return;
        }

        if (deviceNames == null || deviceNames.isEmpty()) {
            AppLogger.e(TAG, "No devices loaded when starting calculation!");
            Toast.makeText(this, "No devices found. Please sync again.", Toast.LENGTH_LONG).show();
            return;
        }

        // Check if calculation is already running (static flag across instances)
        if (CalculationManager.isCalculationRunning()) {
            AppLogger.d(TAG, "Calculation already in progress, skipping");
            return;
        }

        // Get the selected device ID
        int selectedDeviceId = getDeviceIdForCurrentDevice();

        // Determine effective device ID for RHR/HRV based on recovery source
        String recoverySource = settingsRepository.getRecoveryDataSource();
        int rhrHrvDeviceId;
        if (AppConstants.RecoveryDataSource.ALWAYS_ALL.equals(recoverySource)) {
            rhrHrvDeviceId = -1;
            AppLogger.d(TAG, "Recovery source: ALWAYS_ALL, using deviceId=" + rhrHrvDeviceId + " for RHR/HRV (selected=" + selectedDeviceId + ")");
        } else {
            rhrHrvDeviceId = selectedDeviceId;
            AppLogger.d(TAG, "Recovery source: SAME_AS_TRAINING, using deviceId=" + rhrHrvDeviceId + " for RHR/HRV");
        }

        // Log timestamps for debugging (no blocking check)
        TimestampRepository timestampRepo = dataManager.getPaiesqueDBManager().getTimestampRepository();
        if (timestampRepo != null) {
            long lastTrimp = timestampRepo.getLastProcessedTimestamp(selectedDeviceId, AppConstants.TimestampTable.Types.TRIMP);
            long lastRhr = timestampRepo.getLastProcessedTimestamp(rhrHrvDeviceId, AppConstants.TimestampTable.Types.RHR);
            long lastHrv = timestampRepo.getLastProcessedTimestamp(rhrHrvDeviceId, AppConstants.TimestampTable.Types.HRV);
            AppLogger.d(TAG, String.format("Timestamp check: selectedDevice=%d, rhrHrvDevice=%d, TRIMP=%d, RHR=%d, HRV=%d",
                    selectedDeviceId, rhrHrvDeviceId, lastTrimp, lastRhr, lastHrv));
        }

        AppLogger.d(TAG, "=== startPaiCalculation STARTING ===");
        progressManager.showProgress(true);

        new Thread(() -> {
            try {
                int deviceIdCalc = getDeviceIdForCurrentDevice();
                calculationManager.calculateAll(MainActivity.this, deviceIdCalc, currentDevice);
            } catch (Exception e) {
                AppLogger.e(TAG, "Error starting calculation", e);
                runOnUiThread(() -> {
                    onError("Failed to start calculation: " + e.getMessage());
                });
            }
        }).start();
    }

    private int getDeviceIdForCurrentDevice() {
        if (currentDevice == null) {
            AppLogger.d(TAG, "getDeviceIdForCurrentDevice: currentDevice is null");
            return -1;
        }

        int deviceId = -1;

        if (!currentDevice.equals(CURRENT_DEVICE_ALL_MERGED) && deviceNames != null) {
            List<DeviceInfo> devices = dataManager.getPaiesqueDBManager().getDevicesFromPaiesqueDb();
            AppLogger.d(TAG, "Looking for device: " + currentDevice);
            for (DeviceInfo device : devices) {
                String displayName = device.getDisplayName();
                AppLogger.d(TAG, "Checking device: id=" + device.getId() + ", displayName=" + displayName);
                if (displayName.equals(currentDevice)) {
                    deviceId = (int) device.getId();
                    AppLogger.d(TAG, "Found matching device: id=" + deviceId);
                    break;
                }
            }
            if (deviceId == -1) {
                AppLogger.w(TAG, "No matching device found for: " + currentDevice);
            }
        }
        return deviceId;
    }

    @Override
    public void onProgressUpdate(int step, int totalSteps, String status) {
        progressManager.updateProgress(step, totalSteps, status);

        if (step < totalSteps && !swipeRefreshLayout.isRefreshing()) {
            runOnUiThread(() -> swipeRefreshLayout.setRefreshing(true));
        }
    }

    private void ensureChartSettingsInitialized() {
        ChartSettings settings = settingsRepository.getChartSettings();

        if (settings.getDuration() == 0) {
            AppLogger.d(TAG, "Chart settings not initialized, setting defaults based on data range");

            int deviceId = getDeviceIdForCurrentDevice();
            int[] dateRange = dataManager.getPaiesqueDBManager().getMinMaxDatesForDevice(deviceId);

            if (dateRange != null) {
                int minDate = dateRange[0];
                int maxDate = dateRange[1];

                int maxPossibleDuration = daysBetween(intToLocalDate(minDate), intToLocalDate(maxDate)) + 1;

                int defaultDuration = 30;
                if (defaultDuration > maxPossibleDuration) {
                    defaultDuration = maxPossibleDuration;
                }

                int defaultEndDate = 0;

                AppLogger.d(TAG, "Initializing chart settings: endDate=" + defaultEndDate +
                        " (TODAY), duration=" + defaultDuration +
                        " (max possible: " + maxPossibleDuration + ")");

                ChartSettings updatedSettings = new ChartSettings(
                        settings.getTrimpMethod(),
                        defaultEndDate,
                        defaultDuration,
                        settings.isLayerTrimp(),
                        settings.isLayerAcwrPol(),
                        settings.isLayer7day(),
                        settings.isLayerRhrDaily(),
                        settings.isLayerRhrTrends(),
                        settings.isLayerHrvDaily(),
                        settings.isLayerHrvTrends(),
                        settings.isShowPaiTimeLine()
                );

                settingsRepository.saveChartSettings(updatedSettings);

                chartController.updateSettings(
                        updatedSettings.getTrimpMethod(),
                        updatedSettings.getEndDate(),
                        updatedSettings.getDuration()
                );
            } else {
                AppLogger.w(TAG, "No date range available for device " + deviceId +
                        ", using fallback defaults");

                ChartSettings updatedSettings = new ChartSettings(
                        settings.getTrimpMethod(),
                        0,
                        30,
                        settings.isLayerTrimp(),
                        settings.isLayerAcwrPol(),
                        settings.isLayer7day(),
                        settings.isLayerRhrDaily(),
                        settings.isLayerRhrTrends(),
                        settings.isLayerHrvDaily(),
                        settings.isLayerHrvTrends(),
                        settings.isShowPaiTimeLine()
                );

                settingsRepository.saveChartSettings(updatedSettings);

                chartController.updateSettings(
                        updatedSettings.getTrimpMethod(),
                        updatedSettings.getEndDate(),
                        updatedSettings.getDuration()
                );
            }
        }
    }

    @Override
    public void onAllCalculationsComplete(Boolean hasNewDataProcessed) {
        AppLogger.d(TAG, "=== onAllCalculationsComplete CALLED ===");
        AppLogger.d(TAG, "hasNewDataProcessed: " + hasNewDataProcessed);

        runOnUiThread(() -> {
            progressManager.showProgress(false);
            swipeRefreshLayout.setRefreshing(false);

            // Check if database has ANY heart rate data (not just new data)
            boolean databaseHasData = hasHeartRateDataInDatabase();

            if (!databaseHasData) {
                // Truly no data - show the error
                handleNoHeartRateData(currentDevice);
            } else if (hasNewDataProcessed != null && hasNewDataProcessed) {
                // New data was processed - show success
                Toast.makeText(this, R.string.toast_all_calculations_complete, Toast.LENGTH_SHORT).show();
            } else {
                // Database has data, but no new training days were processed
                // This happens during overlap-only syncs - no need for a Toast
                AppLogger.d(TAG, "Sync complete - no new training days to process");
            }

            updateActionBarTitle();

            ensureChartSettingsInitialized();

            if (chartController != null) {
                int currentDeviceId = getDeviceIdForCurrentDevice();
                chartController.updateDeviceId(currentDeviceId);
                chartController.regenerateChart();
            }

            update7DayButtonText();
            refreshLegend();
        });
    }

    /**
     * Check if the database has any heart rate data for the current device.
     * This is different from hasNewDataProcessed - it checks for ANY historical data.
     */
    private boolean hasHeartRateDataInDatabase() {
        if (currentDevice == null) {
            AppLogger.d(TAG, "hasHeartRateDataInDatabase: currentDevice is null");
            return false;
        }

        int deviceId = getDeviceIdForCurrentDevice();
        int[] dateRange = dataManager.getPaiesqueDBManager().getMinMaxDatesForDevice(deviceId);
        boolean hasData = (dateRange != null);

        AppLogger.d(TAG, "hasHeartRateDataInDatabase: deviceId=" + deviceId + ", hasData=" + hasData);
        return hasData;
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (chartController != null) {
            chartController.onConfigurationChanged();
        }
    }

    @Override
    public void onError(String errorMessage) {
        AppLogger.e(TAG, "=== onError CALLED: " + errorMessage + " ===");

        progressManager.showError(errorMessage);
        swipeRefreshLayout.setRefreshing(false);

        runOnUiThread(() -> {
            Toast.makeText(this, getString(R.string.toast_error, errorMessage), Toast.LENGTH_LONG).show();
            updateActionBarTitle();
        });
    }

    @Override
    public void onDeleteAllData() {
        fileOperationsManager.deleteAllData();

        if (dataManager != null) {
            dataManager.cleanupAfterDelete();
        }

        dataManager.getSettingsManager().resetFirstRun();

        Toast.makeText(this, "All data deleted", Toast.LENGTH_SHORT).show();

        currentDevice = null;
        deviceNames = null;

        updateActionBarTitle();

        // Start fresh with first-run flow
        startInitializationFlow();
    }

    @Override
    public void onBatchProgress(int currentBatch, int totalBatches, String batchType) {
        runOnUiThread(() -> {
            String progressText = String.format("%s (Batch %d of %d)", batchType, currentBatch, totalBatches);

            if (totalBatches > 0) {
                int progressPercent = (int) ((currentBatch * 100.0) / totalBatches);
                progressManager.updateProgress(progressPercent, 100, progressText);
            } else {
                progressManager.updateProgressStatus(progressText);
            }

            AppLogger.d(TAG, "Batch progress: " + progressText);
        });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        AppLogger.d(TAG, "onActivityResult - request: " + requestCode + ", result: " + resultCode);

        if (resultCode != RESULT_OK) {
            isSettingsDialogOpen = false;
            AppLogger.d(TAG, "Activity returned not OK");
            return;
        }

        switch (requestCode) {
            case REQUEST_HEALTH_CONNECT:
                AppLogger.d(TAG, "Returned from HealthConnectActivity (first-run)");

                if (data != null) {
                    if (data.getBooleanExtra(HealthConnectActivity.EXTRA_RESTORE_BACKUP, false)) {
                        AppLogger.d(TAG, "User chose to restore from backup");
                        onImportBackup();
                        return;
                    } else if (data.getBooleanExtra(HealthConnectActivity.EXTRA_SKIP, false)) {
                        AppLogger.d(TAG, "User chose to skip");
                        dataManager.getSettingsManager().setFirstRunComplete();
                        // Mark first-run as complete so we don't show settings dialog again
                        // But continue with normal flow (chart with defaults)
                        loadDevicesAndUpdateSpinner();
                        if (currentDevice != null) {
                            startPaiCalculation();
                        }
                        return;
                    } else if (data.getBooleanExtra(HealthConnectActivity.EXTRA_SYNC_NOW, false)) {
                        AppLogger.d(TAG, "User requested sync, starting data import");
                        syncDataFromHealthConnect();
                        return;
                    }
                }

                if (!hasPaiesqueDatabase()) {
                    syncDataFromHealthConnect();
                } else {
                    loadDevicesAndUpdateSpinner();
                }
                break;

            case REQUEST_HEALTH_CONNECT_MENU:
                AppLogger.d(TAG, "Returned from HealthConnectActivity (menu)");
                if (data != null && data.getBooleanExtra(HealthConnectActivity.EXTRA_SYNC_NOW, false)) {
                    AppLogger.d(TAG, "User requested sync from menu");
                    performFullHealthConnectSync();
                }
                break;

            case REQUEST_SETTINGS:
                AppLogger.d(TAG, "Settings returned (handled by launcher)");
                break;

            case REQUEST_SLEEP_SETTINGS:
                AppLogger.d(TAG, "Returned from SleepSettingsActivity");
                if (currentDevice != null && hasPaiesqueDatabase()) {
                    AppLogger.d(TAG, "Sleep settings may have changed - triggering recalculation");
                    startPaiCalculation();
                }
                break;

            default:
                AppLogger.d(TAG, "Unknown request code: " + requestCode);
                break;
        }
    }

    private void syncDataFromHealthConnect() {
        AppLogger.d(TAG, "=== syncDataFromHealthConnect ===");

        progressManager.showProgress(true);
        progressManager.updateProgressStatus("Syncing data from Health Connect...");

        boolean started = dataManager.initializeFromHealthConnect(new DataManager.DatabaseProgressListener() {
            @Override
            public void onProgress(String status) {
                runOnUiThread(() -> progressManager.updateProgressStatus(status));
            }

            @Override
            public void onComplete(boolean success) {
                runOnUiThread(() -> {
                    progressManager.showProgress(false);
                    if (success) {
                        AppLogger.d(TAG, "Sync completed successfully");
                        Toast.makeText(MainActivity.this,
                                "Data synced successfully", Toast.LENGTH_SHORT).show();

                        isSettingsDialogOpen = false;
                        loadDevicesAndUpdateSpinner();
                        startPaiCalculation();

                        if (!dataManager.getSettingsManager().isFirstRunComplete()) {
                            dataManager.getSettingsManager().setFirstRunComplete();
                        }
                    } else {
                        AppLogger.e(TAG, "Sync failed - no data");
                        Toast.makeText(MainActivity.this,
                                "No heart rate data found in Health Connect",
                                Toast.LENGTH_LONG).show();
                    }
                });
            }

            @Override
            public void onError(String errorMessage) {
                runOnUiThread(() -> {
                    progressManager.showProgress(false);
                    AppLogger.e(TAG, "Sync error: " + errorMessage);
                    showHealthConnectError(errorMessage);
                });
            }
        });

        if (!started) {
            progressManager.showProgress(false);
            Toast.makeText(this, "Sync already in progress", Toast.LENGTH_SHORT).show();
        }
    }

    private void performFullHealthConnectSync() {
        AppLogger.d(TAG, "=== performFullHealthConnectSync ===");

        if (!dataManager.isHealthConnectAvailable()) {
            Toast.makeText(this, "Health Connect not available", Toast.LENGTH_SHORT).show();
            return;
        }

        HealthConnectHelper.PermissionStatus status = permissionHelper.checkPermissionStatus();
        if (status == HealthConnectHelper.PermissionStatus.NOT_GRANTED) {
            Toast.makeText(this,
                    "Health Connect permissions not granted. Please grant permissions in Settings.",
                    Toast.LENGTH_LONG).show();
            return;
        }

        dataManager.getSettingsManager().setStringSetting(
                "health_connect_last_sync",
                "0",
                "general"
        );

        TimestampRepository timestampRepo = dataManager.getPaiesqueDBManager().getTimestampRepository();
        if (timestampRepo != null) {
            DeviceRepository deviceRepo = dataManager.getPaiesqueDBManager().getDeviceRepository();
            if (deviceRepo != null) {
                Map<String, Long> allDevices = deviceRepo.getAllDeviceIdentifiers();

                for (Long deviceId : allDevices.values()) {
                    timestampRepo.resetTimestamp(deviceId.intValue(), AppConstants.TimestampTable.Types.TRIMP);
                    timestampRepo.resetTimestamp(deviceId.intValue(), AppConstants.TimestampTable.Types.RHR);
                    timestampRepo.resetTimestamp(deviceId.intValue(), AppConstants.TimestampTable.Types.HRV);
                }

                timestampRepo.resetTimestamp(-1, AppConstants.TimestampTable.Types.TRIMP);
                timestampRepo.resetTimestamp(-1, AppConstants.TimestampTable.Types.RHR);
                timestampRepo.resetTimestamp(-1, AppConstants.TimestampTable.Types.HRV);
            }
        }

        progressManager.showProgress(true);
        progressManager.updateProgressStatus("Performing full sync from Health Connect...");

        new Thread(() -> {
            try {
                dataManager.initializeFromHealthConnect(new DataManager.DatabaseProgressListener() {
                    @Override
                    public void onProgress(String status) {
                        runOnUiThread(() -> progressManager.updateProgressStatus(status));
                    }

                    @Override
                    public void onComplete(boolean success) {
                        runOnUiThread(() -> {
                            progressManager.showProgress(false);

                            if (success) {
                                Toast.makeText(MainActivity.this,
                                        "Full sync completed successfully.\nRecalculating with new data...",
                                        Toast.LENGTH_SHORT).show();

                                loadDevicesAndUpdateSpinner();

                                if (currentDevice != null && !CalculationManager.isCalculationRunning()) {
                                    startPaiCalculation();
                                }

                            } else {
                                Toast.makeText(MainActivity.this,
                                        "Failed to sync data",
                                        Toast.LENGTH_LONG).show();
                            }
                        });
                    }

                    @Override
                    public void onError(String errorMessage) {
                        runOnUiThread(() -> {
                            progressManager.showProgress(false);
                            showError("Full sync failed: " + errorMessage);
                        });
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    progressManager.showProgress(false);
                    showError("Full sync failed: " + e.getMessage());
                });
            }
        }).start();
    }

    @Override
    public void onOpenSettings() {
        if (currentDevice != null) {
            AppLogger.d(TAG, "onOpenSettings() called from menu - currentDevice: " + currentDevice);
            Intent settingsIntent = new Intent(this, GlobalSettingsActivity.class);
            int deviceId = getDeviceIdForCurrentDevice();
            settingsIntent.putExtra("DEVICE_ID", deviceId);
            settingsLauncher.launch(settingsIntent);
        } else {
            Toast.makeText(this, "Please wait for data to load", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onOpenHelp() {
        Intent intent = new Intent(this, HelpActivity.class);
        startActivity(intent);
    }

    @Override
    public void onViewLogs() {
        Intent intent = new Intent(this, LogViewerActivity.class);
        startActivity(intent);
    }

    @Override
    public void onReportBug() {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://codeberg.org/ojrandom/paiesque/issues"));
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, R.string.toast_no_browser, Toast.LENGTH_SHORT).show();
        }
    }

    private void saveDeviceSelection(String device) {
        dataManager.getSettingsManager().setDeviceSelection(device);
        Toast.makeText(this, "Device selected: " + device, Toast.LENGTH_SHORT).show();
    }

    private void updateActionBarTitle() {
        if (getSupportActionBar() != null) {
            getSupportActionBar().setTitle(R.string.app_name);
            getSupportActionBar().setSubtitle(null);
        }
    }

    private boolean hasPaiesqueDatabase() {
        File dbFile = getDatabasePath(AppConstants.KEY_PAIESQUE_DB_NAME);
        return dbFile.exists();
    }

    private void setupSwipeRefresh() {
        swipeRefreshLayout.setOnRefreshListener(() -> {
            if (dataManager.isHealthConnectAvailable()) {
                Toast.makeText(MainActivity.this, R.string.toast_refreshing_data, Toast.LENGTH_SHORT).show();
                refreshDatabaseFromHealthConnect();
            } else {
                swipeRefreshLayout.setRefreshing(false);
                Toast.makeText(MainActivity.this, "Health Connect not available", Toast.LENGTH_SHORT).show();
            }
        });

        swipeRefreshLayout.setColorSchemeColors(
                ContextCompat.getColor(this, R.color.primaryColor),
                ContextCompat.getColor(this, android.R.color.holo_blue_light),
                ContextCompat.getColor(this, android.R.color.holo_green_light)
        );

        swipeRefreshLayout.setProgressBackgroundColorSchemeColor(
                ContextCompat.getColor(this, android.R.color.black)
        );

        swipeRefreshLayout.setDistanceToTriggerSync(250);
        swipeRefreshLayout.setProgressViewOffset(true, 0, 100);
    }

    private void setupCalculationListener() {
        AppLogger.d(TAG, "Calculation listener setup complete");
    }

    private void showError(String message) {
        progressManager.showError(message);
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    private void setupDeviceSpinner() {
        deviceSpinner = findViewById(R.id.device_spinner);
        deviceAdapter = new ArrayAdapter<>(
                this,
                R.layout.spinner_item,
                new ArrayList<>()
        );

        deviceAdapter.setDropDownViewResource(R.layout.spinner_dropdown_item);
        deviceSpinner.setAdapter(deviceAdapter);
        deviceSpinner.setPopupBackgroundResource(android.R.color.black);

        deviceSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                AppLogger.d(TAG, "Spinner onItemSelected - position=" + position +
                        ", isSettings=" + isSettingsDialogOpen);

                if (isSettingsDialogOpen) {
                    AppLogger.d(TAG, "Blocking device change - settings=" + isSettingsDialogOpen);
                    return;
                }

                if (position != AdapterView.INVALID_POSITION && deviceNames != null) {
                    String selectedDevice = deviceAdapter.getItem(position);

                    String deviceForComparison;
                    if (selectedDevice.equals(getString(R.string.all_devices_merged))) {
                        deviceForComparison = CURRENT_DEVICE_ALL_MERGED;
                    } else {
                        deviceForComparison = selectedDevice;
                    }

                    if (selectedDevice != null && !deviceForComparison.equals(currentDevice)) {
                        AppLogger.d(TAG, "User selected device: " + selectedDevice + " (was: " + currentDevice + ")");

                        if (selectedDevice.equals(getString(R.string.all_devices_merged))) {
                            currentDevice = CURRENT_DEVICE_ALL_MERGED;
                        } else {
                            currentDevice = selectedDevice;
                        }

                        saveDeviceSelection(currentDevice);

                        int newDeviceId = getDeviceIdForCurrentDevice();
                        AppLogger.d(TAG, "New device ID: " + newDeviceId);

                        if (chartController != null) {
                            chartController.updateDeviceId(newDeviceId);
                        }

                        // Trigger recalculation (timestamps will determine what needs to be calculated)
                        startPaiCalculation();
                    } else {
                        AppLogger.d(TAG, "Same device selected, ignoring");
                    }
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        MenuInflater inflater = getMenuInflater();
        inflater.inflate(R.menu.main_menu, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        int itemId = item.getItemId();

        // Handle method-specific settings with launcher
        if (itemId == R.id.menu_cheng_settings) {
            Intent intent = new Intent(this, org.ojrandom.paiesque.settings.LTTrimpSettingsActivity.class);
            methodSettingsLauncher.launch(intent);
            return true;
        }
        else if (itemId == R.id.menu_banister_settings) {
            Intent intent = new Intent(this, org.ojrandom.paiesque.settings.BanisterSettingsActivity.class);
            methodSettingsLauncher.launch(intent);
            return true;
        }
        else if (itemId == R.id.menu_itrimp_settings) {
            Intent intent = new Intent(this, org.ojrandom.paiesque.settings.ITrimpSettingsActivity.class);
            methodSettingsLauncher.launch(intent);
            return true;
        }
        else if (itemId == R.id.menu_pai_settings) {
            Intent intent = new Intent(this, org.ojrandom.paiesque.settings.PAISettingsActivity.class);
            methodSettingsLauncher.launch(intent);
            return true;
        }
        else if (itemId == R.id.menu_polarized_settings) {
            Intent intent = new Intent(this, org.ojrandom.paiesque.settings.PolarizedSettingsActivity.class);
            methodSettingsLauncher.launch(intent);
            return true;
        }
        else if (itemId == R.id.menu_ewma_acwr_settings) {
            Intent intent = new Intent(this, org.ojrandom.paiesque.settings.AcwrSettingsActivity.class);
            methodSettingsLauncher.launch(intent);
            return true;
        }
        else if (itemId == R.id.menu_export_csv) {
            exportCsvData();
            return true;
        } else if (itemId == R.id.menu_analyze_recordings) {
            Intent intent = new Intent(this, org.ojrandom.paiesque.analysis.AnalysisActivity.class);
            startActivity(intent);
            return true;
            }

        // Delegate remaining menu items to menuManager
        return menuManager.handleMenuAction(item);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (calculationManager != null) {
            calculationManager.shutdown();
        }
        AppLogger.d(TAG, "MainActivity onDestroy");
    }

    private void handleNoHeartRateData(String deviceName) {
        runOnUiThread(() -> {
            progressManager.showProgress(false);
            swipeRefreshLayout.setRefreshing(false);

            Toast.makeText(this,
                    "No heart rate data available for " + deviceName + ". This device may not support heart rate monitoring.",
                    Toast.LENGTH_LONG).show();
        });
    }

    private LocalDate intToLocalDate(int dateInt) {
        try {
            int year = dateInt / 10000;
            int month = (dateInt % 10000) / 100;
            int day = dateInt % 100;
            return LocalDate.of(year, month, day);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error parsing date: " + dateInt, e);
            return LocalDate.now();
        }
    }

    private int localDateToInt(LocalDate date) {
        return date.getYear() * 10000 + date.getMonthValue() * 100 + date.getDayOfMonth();
    }

    private int daysBetween(LocalDate start, LocalDate end) {
        return (int) java.time.temporal.ChronoUnit.DAYS.between(start, end);
    }

    private void exportCsvData() {
        AppLogger.d(TAG, "=== exportCsvData CALLED ===");

        Toast.makeText(this, "Exporting CSV files to Downloads/Paiesque...", Toast.LENGTH_SHORT).show();

        new Thread(() -> {
            boolean success = csvExportManager.exportAllTables(csvExportListener);
            if (!success) {
                runOnUiThread(() ->
                        Toast.makeText(MainActivity.this,
                                "CSV export failed - see logs for details",
                                Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void importCsvFile(Uri csvUri) {
        showProgressDialog("Importing CSV file...");

        // Use DataManager's background executor instead of raw thread
        dataManager.getBackgroundExecutor().execute(() -> {
            CsvImportManager importManager = new CsvImportManager(dataManager.getPaiesqueDBManager());
            importManager.setListener(new CsvImportManager.ImportListener() {
                @Override
                public void onProgress(String message) {
                    runOnUiThread(() -> {
                        progressManager.updateProgressStatus(message);
                    });
                }

                @Override
                public void onSuccess(String tableName, int rowCount) {
                    runOnUiThread(() -> {
                        progressManager.updateProgressStatus("Complete!");
                        try {
                            Thread.sleep(500);
                        } catch (InterruptedException e) {
                            // Ignore
                        }
                        dismissProgressDialog();

                        String fileName = csvUri.getLastPathSegment();
                        if (fileName == null) fileName = "CSV file";
                        Toast.makeText(MainActivity.this,
                                "Imported " + rowCount + " rows from " + fileName,
                                Toast.LENGTH_LONG).show();

                        // Reload devices and trigger calculation
                        if (loadDevicesAndUpdateSpinner()) {
                            if (currentDevice != null && !CalculationManager.isCalculationRunning()) {
                                startPaiCalculation();
                            }
                        } else if (currentDevice == null) {
                            AppLogger.w(TAG, "No devices loaded after CSV import");
                        }
                    });
                }

                @Override
                public void onError(String errorMessage) {
                    runOnUiThread(() -> {
                        dismissProgressDialog();
                        Toast.makeText(MainActivity.this,
                                "CSV import failed: " + errorMessage,
                                Toast.LENGTH_LONG).show();
                    });
                }
            });

            importManager.importCsvFile(csvUri, getContentResolver());
        });
    }

    private boolean loadDevicesAndUpdateSpinner() {
        AppLogger.d(TAG, "=== loadDevicesAndUpdateSpinner ===");

        List<String> newDeviceNames = getDeviceNamesFromDatabase();
        AppLogger.d(TAG, "Devices from database: " + newDeviceNames);

        if (newDeviceNames == null || newDeviceNames.isEmpty()) {
            deviceNames = null;
            runOnUiThread(() -> {
                if (deviceAdapter != null) {
                    deviceAdapter.clear();
                    deviceAdapter.add(getString(R.string.no_devices_available));
                    deviceSpinner.setEnabled(false);
                }
            });
            return false;
        }

        deviceNames = newDeviceNames;

        if (currentDevice == null || !deviceNames.contains(currentDevice)) {
            SettingsManager settingsManager = dataManager.getSettingsManager();
            String savedPreference = settingsManager.getDeviceSelection();

            if (savedPreference != null && deviceNames.contains(savedPreference)) {
                currentDevice = savedPreference;
            } else if (deviceNames.size() > 1) {
                currentDevice = CURRENT_DEVICE_ALL_MERGED;
            } else {
                currentDevice = deviceNames.get(0);
            }
            AppLogger.d(TAG, "Selected device: " + currentDevice);
        }

        runOnUiThread(() -> {
            if (deviceAdapter != null) {
                deviceAdapter.clear();
                deviceAdapter.addAll(deviceNames);
                deviceSpinner.setEnabled(true);

                int position = deviceNames.indexOf(currentDevice);
                if (position >= 0) {
                    deviceSpinner.setSelection(position);
                } else if (currentDevice.equals(CURRENT_DEVICE_ALL_MERGED)) {
                    int mergedPos = deviceNames.indexOf(getString(R.string.all_devices_merged));
                    if (mergedPos >= 0) {
                        deviceSpinner.setSelection(mergedPos);
                    }
                }

                // ========== FIX: Update chart with correct device ID ==========
                // The spinner selection above doesn't trigger onItemSelected because
                // we're setting it programmatically. So we need to explicitly update
                // the chart controller's device ID.
                if (chartController != null) {
                    int deviceId = getDeviceIdForCurrentDevice();
                    AppLogger.d(TAG, "loadDevicesAndUpdateSpinner: Updating chart device ID to " + deviceId);
                    chartController.updateDeviceId(deviceId);
                }
                // ========== END FIX ==========
            }
        });

        return true;
    }

    private void openSettingsForResult() {
        AppLogger.d(TAG, "openSettingsForResult() called - currentDevice: " + currentDevice
                + ", isSettingsDialogOpen: " + isSettingsDialogOpen);

        Intent settingsIntent = new Intent(this, GlobalSettingsActivity.class);

        int deviceId = -1;
        if (currentDevice != null) {
            deviceId = getDeviceIdForCurrentDevice();
        }

        settingsIntent.putExtra("DEVICE_ID", deviceId);
        settingsLauncher.launch(settingsIntent);
    }
}