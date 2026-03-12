package org.ojrandom.paiesque;

import android.content.Intent;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.Toast;
import androidx.appcompat.widget.Toolbar;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.IntentSenderRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;

import org.ojrandom.paiesque.calculation.CalculationManager;
import org.ojrandom.paiesque.calculation.CalculationProgressListener;
import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.data.DataManager;
import org.ojrandom.paiesque.data.DeviceInfo;
import org.ojrandom.paiesque.data.SettingsManager;
import org.ojrandom.paiesque.data.SettingsRepository;
import org.ojrandom.paiesque.data.SettingsRepository.ChartSettings;
import org.ojrandom.paiesque.data.backup.BackupExportManager;
import org.ojrandom.paiesque.data.backup.BackupImportManager;
import org.ojrandom.paiesque.data.healthconnect.HealthConnectDataSource;
import org.ojrandom.paiesque.data.healthconnect.HealthConnectHelper;
import org.ojrandom.paiesque.data.healthconnect.HealthConnectPermissionHelper;
import org.ojrandom.paiesque.chart.ChartDataRepository;
import org.ojrandom.paiesque.data.repositories.DeviceRepository;
import org.ojrandom.paiesque.data.repositories.TimestampRepository;
import org.ojrandom.paiesque.export.CsvExportManager;
import org.ojrandom.paiesque.export.CsvImportManager;
import org.ojrandom.paiesque.io.FileOperationsManager;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.logging.LogViewerActivity;
import org.ojrandom.paiesque.settings.GlobalSettingsActivity;
import org.ojrandom.paiesque.ui.DateRangeDialog;
import org.ojrandom.paiesque.ui.MenuManager;
import org.ojrandom.paiesque.ui.ProgressManager;
import org.ojrandom.paiesque.ui.chart.ChartSaveHelper;
import org.ojrandom.paiesque.chart.ChartViewController;

import java.io.File;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;


public class MainActivity extends AppCompatActivity implements
        CalculationProgressListener, MenuManager.MenuActionListener,
        DateRangeDialog.DateRangeListener {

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
    private boolean isCalculationInProgress = false;
    private boolean isSettingsDialogOpen = false;
    private boolean calculationNeeded = false;

    private ActivityResultLauncher<Intent> healthConnectPermissionLauncher;

    public static final int REQUEST_HEALTH_CONNECT = 1001;
    public static final int REQUEST_SETTINGS = 1002;
    public static final int REQUEST_HEALTH_CONNECT_MENU = 1003;
    public static final int REQUEST_SLEEP_SETTINGS = 1004;

    // Chart-related fields
    private ChartViewController chartController;
    private MaterialButtonToggleGroup trimpMethodToggle;
    private ImageButton btnDateRange;
    private ImageButton btnSaveChart;
    private ImageButton btnZoomIn;
    private ImageButton btnZoomOut;
    private MaterialButton btnLayer7day;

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

                                        // Simply load devices and go to next step - no flow restart
                                        if (loadDevicesAndUpdateSpinner()) {
                                            if (!hasSetHeartRates()) {
                                                AppLogger.d(TAG, "Opening settings after backup import");
                                                isSettingsDialogOpen = true;
                                                openSettingsForResult();
                                            } else {
                                                AppLogger.d(TAG, "First-run complete after backup import");
                                                dataManager.getSettingsManager().setFirstRunComplete();
                                                calculationNeeded = true;  // NEW: Set flag after import
                                                startPaiCalculation();
                                            }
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
                        calculationNeeded = true;  // Set flag before import
                        importCsvFile(csvUri);
                    }
                }
            }
    );

    private final ActivityResultLauncher<Intent> settingsLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == RESULT_OK) {
                    AppLogger.d(TAG, "Settings saved");
                    dataManager.getSettingsManager().setFirstRunComplete();
                    loadDevicesAndUpdateSpinner();
                    calculationNeeded = true;  // Set flag when settings change
                    if (currentDevice != null) {
                        startPaiCalculation(); // Creates fresh calculator with new settings
                    } else {
                        startInitializationFlow();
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

            if (savedInstanceState.containsKey("calculationNeeded")) {
                calculationNeeded = savedInstanceState.getBoolean("calculationNeeded", false);
            }
        }

        boolean settingsInitializationInProgress = savedInstanceState != null &&
                savedInstanceState.getBoolean("settings_initialization_in_progress", false);

        if (savedInstanceState != null) {
            AppLogger.d(TAG, "MainActivity was RECREATED by system");
            if (settingsInitializationInProgress) {
                AppLogger.d(TAG, "Settings initialization was in progress, skipping duplicate open");
                initializeManagers();
                setupUI();
                setupCalculationListener();
                return;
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

        setupHealthConnect();

        initializeManagers();
        setupUI();
        setupCalculationListener();

        // Start the appropriate flow
        if (dataManager.getSettingsManager().isFirstRunComplete()) {
            AppLogger.d(TAG, "First-run already complete, starting normal operation");
            loadDevicesAndUpdateSpinner();
            if (currentDevice != null) {
                // REMOVED: calculationNeeded = true;  // This was causing recalculation on every recreate
                startPaiCalculation(); // Will check calculationNeeded flag (restored from savedInstanceState)
            }
        } else {
            startInitializationFlow();
        }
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
        });

        btnDateRange.setOnClickListener(v -> showDateRangeDialog());
        btnSaveChart.setOnClickListener(v -> saveCurrentChart());

        btnZoomIn.setOnClickListener(v ->
                chartController.setZoomFactor(chartController.getZoomFactor() +
                        AppConstants.ChartPreferences.ZOOM_STEP));

        btnZoomOut.setOnClickListener(v ->
                chartController.setZoomFactor(chartController.getZoomFactor() -
                        AppConstants.ChartPreferences.ZOOM_STEP));

        // ========== Layer toggle buttons - now using MaterialButton ==========
        MaterialButton btnLayerTrimp = findViewById(R.id.btn_layer_trimp);
        MaterialButton btnLayerAcwrPol = findViewById(R.id.btn_layer_acwr_pol);

        // RHR buttons
        MaterialButton btnLayerRhrDaily = findViewById(R.id.btn_layer_rhr);
        MaterialButton btnLayerRhrTrends = findViewById(R.id.btn_layer_rhr_trends);

        // HRV buttons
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

        // TRIMP layer click listener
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
                    newState,                    // TRIMP toggled
                    current.isLayerAcwrPol(),
                    false,                       // 7DAY off
                    current.isLayerRhrDaily(),
                    current.isLayerRhrTrends(),
                    current.isLayerHrvDaily(),
                    current.isLayerHrvTrends(),
                    current.isShowPaiTimeLine()
            );

            settingsRepository.saveChartSettings(updatedSettings);
            chartController.regenerateChart();
        });

        // 7-day sum layer click listener (mutually exclusive with TRIMP)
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
                    false,                         // TRIMP off
                    current.isLayerAcwrPol(),
                    newState,                      // 7DAY toggled
                    current.isLayerRhrDaily(),
                    current.isLayerRhrTrends(),
                    current.isLayerHrvDaily(),
                    current.isLayerHrvTrends(),
                    current.isShowPaiTimeLine()
            );

            settingsRepository.saveChartSettings(updatedSettings);
            chartController.regenerateChart();
            update7DayButtonText();
        });

        // ACWR/POL layer click listener
        btnLayerAcwrPol.setOnClickListener(v -> {
            SettingsRepository.ChartSettings current = settingsRepository.getChartSettings();
            boolean newState = !current.isLayerAcwrPol();
            btnLayerAcwrPol.setSelected(newState);

            SettingsRepository.ChartSettings updatedSettings = new SettingsRepository.ChartSettings(
                    current.getTrimpMethod(),
                    current.getEndDate(),
                    current.getDuration(),
                    current.isLayerTrimp(),
                    newState,                      // ACWR/POL toggled
                    current.isLayer7day(),
                    current.isLayerRhrDaily(),
                    current.isLayerRhrTrends(),
                    current.isLayerHrvDaily(),
                    current.isLayerHrvTrends(),
                    current.isShowPaiTimeLine()
            );

            settingsRepository.saveChartSettings(updatedSettings);
            chartController.regenerateChart();
        });

        // RHR daily layer click listener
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
                    newState,                       // RHR daily toggled
                    current.isLayerRhrTrends(),
                    current.isLayerHrvDaily(),
                    current.isLayerHrvTrends(),
                    current.isShowPaiTimeLine()
            );

            settingsRepository.saveChartSettings(updatedSettings);
            chartController.regenerateChart();
        });

        // RHR trends layer click listener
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
                    newState,                       // RHR trends toggled
                    current.isLayerHrvDaily(),
                    current.isLayerHrvTrends(),
                    current.isShowPaiTimeLine()
            );

            settingsRepository.saveChartSettings(updatedSettings);
            chartController.regenerateChart();
        });

        // HRV daily layer click listener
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
                    newState,                       // HRV daily toggled
                    current.isLayerHrvTrends(),
                    current.isShowPaiTimeLine()
            );

            settingsRepository.saveChartSettings(updatedSettings);
            chartController.regenerateChart();
        });

        // HRV trends layer click listener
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
                    newState,                       // HRV trends toggled
                    current.isShowPaiTimeLine()
            );

            settingsRepository.saveChartSettings(updatedSettings);
            chartController.regenerateChart();
        });

        chartController.regenerateChart();
        updateDateRangeButtonText();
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
        return AppConstants.TrimpMethods.BANISTER; // Default to Banister
    }

    private void setTrimpMethodToggle(int methodId) {
        int buttonId = R.id.method_banister; // Default to Banister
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

        // Log stack trace to see what's calling this (should only be DateRangeDialog)
        StackTraceElement[] stackTrace = Thread.currentThread().getStackTrace();
        StringBuilder sb = new StringBuilder();
        sb.append("MainActivity.onDateRangeSelected() called\nCall stack:");
        for (int i = 2; i < Math.min(stackTrace.length, 8); i++) {
            sb.append("\n  at ").append(stackTrace[i].getClassName())
                    .append(".").append(stackTrace[i].getMethodName())
                    .append("(").append(stackTrace[i].getFileName())
                    .append(":").append(stackTrace[i].getLineNumber()).append(")");
        }
        AppLogger.d(TAG, sb.toString());

        SettingsRepository.ChartSettings current = settingsRepository.getChartSettings();

        // PRESERVE ALL LAYER STATES when changing date range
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
                        AppLogger.d(TAG, "✅ Health Connect permissions VERIFIED: " + status);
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

    private void startInitializationFlow() {
        AppLogger.d(TAG, "=== startInitializationFlow ===");

        // If first-run already complete, NEVER show dialogs again
        if (dataManager.getSettingsManager().isFirstRunComplete()) {
            AppLogger.d(TAG, "First-run already complete, skipping dialogs");
            loadDevicesAndUpdateSpinner();
            if (currentDevice != null) {
                startPaiCalculation();
            }
            return;
        }

        boolean dbExists = hasPaiesqueDatabase();
        AppLogger.d(TAG, "Database exists: " + dbExists);

        boolean hasDevices = false;
        if (dbExists) {
            hasDevices = loadDevicesAndUpdateSpinner();
            AppLogger.d(TAG, "Database has devices: " + hasDevices);
        }

        if (!dbExists || !hasDevices) {
            AppLogger.d(TAG, "Need to sync data - launching HealthConnectActivity");
            Intent intent = new Intent(this, HealthConnectActivity.class);
            startActivityForResult(intent, REQUEST_HEALTH_CONNECT);
            return;
        }

        if (!hasSetHeartRates()) {
            AppLogger.d(TAG, "Settings needed, opening SettingsActivity");
            isSettingsDialogOpen = true;
            openSettingsForResult();
            return;
        }

        // If we get here, we have data and settings - first-run complete
        AppLogger.d(TAG, "First-run complete, starting calculation");
        dataManager.getSettingsManager().setFirstRunComplete();
        startPaiCalculation();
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
            }
        });

        return true;
    }

    private void syncDataFromHealthConnect() {
        AppLogger.d(TAG, "=== syncDataFromHealthConnect ===");

        progressManager.showProgress(true);
        progressManager.updateProgressStatus("Syncing data from Health Connect...");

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
                        AppLogger.d(TAG, "Sync completed successfully");
                        Toast.makeText(MainActivity.this,
                                "Data synced successfully", Toast.LENGTH_SHORT).show();

                        isSettingsDialogOpen = false;
                        loadDevicesAndUpdateSpinner();

                        // Continue first-run flow
                        if (!hasSetHeartRates()) {
                            openSettingsForResult();
                        } else {
                            dataManager.getSettingsManager().setFirstRunComplete();
                            startPaiCalculation();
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
    }

    private void openSettingsForResult() {
        AppLogger.d(TAG, "openSettingsForResult() called - currentDevice: " + currentDevice
                + ", hasHeartRates: " + hasSetHeartRates()
                + ", isSettingsDialogOpen: " + isSettingsDialogOpen);

        // FIX: Use GlobalSettingsActivity instead of the deleted SettingsActivity
        Intent settingsIntent = new Intent(this, GlobalSettingsActivity.class);

        int deviceId = -1;
        if (currentDevice != null) {
            deviceId = getDeviceIdForCurrentDevice();
        }

        settingsIntent.putExtra("DEVICE_ID", deviceId);
        settingsLauncher.launch(settingsIntent);
    }

    private void initializeFromHealthConnect() {
        AppLogger.d(TAG, "=== initializeFromHealthConnect CALLED ===");

        progressManager.showProgress(true);
        progressManager.updateProgressStatus("Initializing from Health Connect...");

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
                                        "Data loaded from Health Connect successfully",
                                        Toast.LENGTH_SHORT).show();
                                loadDevicesAndUpdateSpinner();
                                if (!hasSetHeartRates()) {
                                    openSettingsForResult();
                                } else {
                                    dataManager.getSettingsManager().setFirstRunComplete();
                                    startPaiCalculation();
                                }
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
            } catch (Exception e) {
                runOnUiThread(() -> {
                    progressManager.showProgress(false);
                    showHealthConnectError("Unexpected error: " + e.getMessage());
                });
            }
        }).start();
    }

    private void refreshDatabaseFromHealthConnect() {
        AppLogger.d(TAG, "=== refreshDatabaseFromHealthConnect CALLED ===");

        if (!dataManager.isHealthConnectAvailable()) {
            Toast.makeText(this, "Health Connect not available", Toast.LENGTH_SHORT).show();
            swipeRefreshLayout.setRefreshing(false);
            return;
        }

        // Check permission before attempting sync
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
                            swipeRefreshLayout.setRefreshing(false);

                            if (success) {
                                calculationNeeded = true;
                                Toast.makeText(MainActivity.this,
                                        "Data refreshed successfully",
                                        Toast.LENGTH_SHORT).show();

                                loadDevicesAndUpdateSpinner();
                                isCalculationInProgress = false;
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
            } catch (Exception e) {
                runOnUiThread(() -> {
                    progressManager.showProgress(false);
                    swipeRefreshLayout.setRefreshing(false);
                    showError("Refresh failed: " + e.getMessage());
                });
            }
        }).start();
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
            new AlertDialog.Builder(this)
                    .setTitle("Health Connect Error")
                    .setMessage("Error: " + errorMessage + "\n\nPlease make sure:\n1. Health Connect is installed\n2. You have heart rate data in Health Connect")
                    .setPositiveButton("Retry", (dialog, which) -> {
                        initializeFromHealthConnect();
                    })
                    .setNegativeButton("Cancel", (dialog, which) -> {
                        if (hasPaiesqueDatabase()) {
                            loadDevicesAndUpdateSpinner();
                        }
                    })
                    .show();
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
     * Start PAI calculation - now checks calculationNeeded flag
     */
    private void startPaiCalculation() {
        AppLogger.d(TAG, "=== startPaiCalculation CALLED ===");
        AppLogger.d(TAG, "currentDevice: " + currentDevice + ", calculationNeeded: " + calculationNeeded);

        // Don't start if no device or calculation already running
        if (currentDevice == null || isCalculationInProgress) {
            AppLogger.d(TAG, "Skipping calculation - no device or already running");
            return;
        }

        // Don't start if no calculation needed AND not first run
        if (!calculationNeeded && dataManager.getSettingsManager().isFirstRunComplete()) {
            AppLogger.d(TAG, "Skipping calculation - no triggers since last calculation");
            // Still ensure chart shows latest data with current dimensions
            if (chartController != null) {
                chartController.regenerateChart();
            }
            return;
        }

        if (deviceNames == null || deviceNames.isEmpty()) {
            AppLogger.e(TAG, "No devices loaded when starting calculation!");
            Toast.makeText(this, "No devices found. Please sync again.", Toast.LENGTH_LONG).show();
            return;
        }

        AppLogger.d(TAG, "=== startPaiCalculation STARTING ===");
        isCalculationInProgress = true;
        progressManager.showProgress(true);

        new Thread(() -> {
            try {
                int deviceId = getDeviceIdForCurrentDevice();
                calculationManager.calculateAll(MainActivity.this, deviceId, currentDevice);
            } catch (Exception e) {
                AppLogger.e(TAG, "Error starting calculation", e);
                runOnUiThread(() -> {
                    isCalculationInProgress = false;
                    onError("Failed to start calculation: " + e.getMessage());
                });
            }
        }).start();
    }

    private int getDeviceIdForCurrentDevice() {
        if (currentDevice == null) {
            return -1;
        }

        int deviceId = -1;

        if (!currentDevice.equals(CURRENT_DEVICE_ALL_MERGED) && deviceNames != null) {
            List<DeviceInfo> devices = dataManager.getPaiesqueDBManager().getDevicesFromPaiesqueDb();
            for (DeviceInfo device : devices) {
                if (device.getDisplayName().equals(currentDevice)) {
                    deviceId = (int) device.getId();
                    break;
                }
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

    /**
     * Ensure chart settings are initialized with proper defaults based on actual data
     * Called after calculations complete if chart settings are not yet set
     * IMPORTANT: Preserves the special "today" value (endDate=0) instead of converting to actual date
     */
    private void ensureChartSettingsInitialized() {
        ChartSettings settings = settingsRepository.getChartSettings();

        // Only initialize if duration is 0 (meaning never set)
        if (settings.getDuration() == 0) {
            AppLogger.d(TAG, "Chart settings not initialized, setting defaults based on data range");

            int deviceId = getDeviceIdForCurrentDevice();
            int[] dateRange = dataManager.getPaiesqueDBManager().getMinMaxDatesForDevice(deviceId);

            if (dateRange != null) {
                int minDate = dateRange[0];
                int maxDate = dateRange[1];

                // Calculate max possible duration
                int maxPossibleDuration = daysBetween(intToLocalDate(minDate), intToLocalDate(maxDate)) + 1;

                // Default to 30 days, but use max if less is available
                int defaultDuration = 30;
                if (defaultDuration > maxPossibleDuration) {
                    defaultDuration = maxPossibleDuration;
                }

                // IMPORTANT FIX: Use 0 for endDate (today) instead of maxDate
                // This preserves the "today" special value so the chart always shows the most recent data
                int defaultEndDate = 0; // 0 means "today"

                AppLogger.d(TAG, "Initializing chart settings: endDate=" + defaultEndDate +
                        " (TODAY), duration=" + defaultDuration +
                        " (max possible: " + maxPossibleDuration + ")");

                // Create new settings preserving layer states but with proper date range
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

                // Update chart controller with new settings
                chartController.updateSettings(
                        updatedSettings.getTrimpMethod(),
                        updatedSettings.getEndDate(),
                        updatedSettings.getDuration()
                );
            } else {
                // Fallback to defaults with endDate=0 (today)
                AppLogger.w(TAG, "No date range available for device " + deviceId +
                        ", using fallback defaults");

                ChartSettings updatedSettings = new ChartSettings(
                        settings.getTrimpMethod(),
                        0, // today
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
    public void onAllCalculationsComplete(Boolean hasHeartRateData) {
        AppLogger.d(TAG, "=== onAllCalculationsComplete CALLED ===");
        AppLogger.d(TAG, "hasHeartRateData: " + hasHeartRateData);

        isCalculationInProgress = false;
        calculationNeeded = false;  // Clear flag after successful calculation

        runOnUiThread(() -> {
            progressManager.showProgress(false);
            swipeRefreshLayout.setRefreshing(false);

            if (hasHeartRateData != null && !hasHeartRateData) {
                handleNoHeartRateData(currentDevice);
            } else {
                Toast.makeText(this, R.string.toast_all_calculations_complete, Toast.LENGTH_SHORT).show();
                updateActionBarTitle();

                // Ensure chart settings are initialized with proper date range
                ensureChartSettingsInitialized();

                if (chartController != null) {
                    // Ensure chart controller has the latest device ID
                    int currentDeviceId = getDeviceIdForCurrentDevice();
                    chartController.updateDeviceId(currentDeviceId);
                    chartController.regenerateChart();
                }

                // Update 7-day button text after calculation (window may have changed)
                update7DayButtonText();
            }
        });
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

        isCalculationInProgress = false;
        calculationNeeded = false;  // Clear flag on error too - user must retry manually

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

        // Reset first-run flag
        dataManager.getSettingsManager().resetFirstRun();

        Toast.makeText(this, "All data deleted", Toast.LENGTH_SHORT).show();

        currentDevice = null;
        deviceNames = null;

        updateActionBarTitle();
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

                // Handle the three options
                if (data != null) {
                    if (data.getBooleanExtra(HealthConnectActivity.EXTRA_RESTORE_BACKUP, false)) {
                        AppLogger.d(TAG, "User chose to restore from backup");
                        onImportBackup();
                        return;
                    } else if (data.getBooleanExtra(HealthConnectActivity.EXTRA_SKIP, false)) {
                        AppLogger.d(TAG, "User chose to skip");
                        // Mark first-run as complete even with empty database
                        dataManager.getSettingsManager().setFirstRunComplete();
                        // Just continue to MainActivity with empty database
                        return;
                    } else if (data.getBooleanExtra(HealthConnectActivity.EXTRA_SYNC_NOW, false)) {
                        AppLogger.d(TAG, "User requested sync, starting data import");
                        syncDataFromHealthConnect();
                        return;
                    }
                }

                // Fallback to original behavior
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
                // Settings returned from menu - handled by settingsLauncher, so nothing needed here
                AppLogger.d(TAG, "Settings returned (handled by launcher)");
                break;

            case REQUEST_SLEEP_SETTINGS:
                AppLogger.d(TAG, "Returned from SleepSettingsActivity");
                // Sleep settings may have changed - trigger recalculation if we have a device
                if (currentDevice != null && hasPaiesqueDatabase()) {
                    // The onResume() method will detect hasSleepSettingsChanged() and recalculate
                    AppLogger.d(TAG, "Sleep settings may have changed - will recalculate in onResume");
                }
                break;

            default:
                AppLogger.d(TAG, "Unknown request code: " + requestCode);
                break;
        }
    }

    private void performFullHealthConnectSync() {
        AppLogger.d(TAG, "=== performFullHealthConnectSync ===");

        if (!dataManager.isHealthConnectAvailable()) {
            Toast.makeText(this, "Health Connect not available", Toast.LENGTH_SHORT).show();
            return;
        }

        // Check permission before attempting sync
        HealthConnectHelper.PermissionStatus status = permissionHelper.checkPermissionStatus();
        if (status == HealthConnectHelper.PermissionStatus.NOT_GRANTED) {
            Toast.makeText(this,
                    "Health Connect permissions not granted. Please grant permissions in Settings.",
                    Toast.LENGTH_LONG).show();
            return;
        }

        // Reset the last sync timestamp to force a full refresh
        dataManager.getSettingsManager().setStringSetting(
                "health_connect_last_sync",
                "0",
                "general"
        );

        // Reset calculation timestamps for ALL devices to force full recalculation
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
                                calculationNeeded = true;
                                Toast.makeText(MainActivity.this,
                                        "Full sync completed successfully.\nRecalculating with new data...",
                                        Toast.LENGTH_SHORT).show();

                                loadDevicesAndUpdateSpinner();

                                // Trigger calculation once after sync completes
                                if (currentDevice != null && !isCalculationInProgress) {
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
            Intent settingsIntent = new Intent(this, GlobalSettingsActivity.class); // Note: changed to GlobalSettingsActivity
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

    private boolean hasSetHeartRates() {
        int restingHR = dataManager.getRestingHR();
        return restingHR != 0;
    }

    private boolean hasPaiesqueDatabase() {
        File dbFile = getDatabasePath(AppConstants.KEY_PAIESQUE_DB_NAME);
        return dbFile.exists();
    }

    private void setupSwipeRefresh() {
        swipeRefreshLayout.setOnRefreshListener(() -> {
            if (dataManager.isHealthConnectAvailable()) {
                calculationNeeded = true;  // Set flag on manual refresh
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
                        ", isCalc=" + isCalculationInProgress +
                        ", isSettings=" + isSettingsDialogOpen);

                if (isCalculationInProgress || isSettingsDialogOpen) {
                    AppLogger.d(TAG, "Blocking device change - calc=" + isCalculationInProgress
                            + ", settings=" + isSettingsDialogOpen);
                    return;
                }

                if (position != AdapterView.INVALID_POSITION && deviceNames != null) {
                    String selectedDevice = deviceAdapter.getItem(position);

                    // Convert display name to internal device ID if needed
                    String deviceForComparison;
                    if (selectedDevice.equals(getString(R.string.all_devices_merged))) {
                        deviceForComparison = CURRENT_DEVICE_ALL_MERGED;
                    } else {
                        deviceForComparison = selectedDevice;
                    }

                    // ONLY trigger if device actually changed
                    if (selectedDevice != null && !deviceForComparison.equals(currentDevice)) {
                        AppLogger.d(TAG, "User selected device: " + selectedDevice + " (was: " + currentDevice + ")");

                        // Update current device
                        if (selectedDevice.equals(getString(R.string.all_devices_merged))) {
                            currentDevice = CURRENT_DEVICE_ALL_MERGED;
                        } else {
                            currentDevice = selectedDevice;
                        }

                        // Save device selection to preferences
                        saveDeviceSelection(currentDevice);

                        // Get the new device ID
                        int newDeviceId = getDeviceIdForCurrentDevice();
                        AppLogger.d(TAG, "New device ID: " + newDeviceId);

                        // Update chart controller with new device ID
                        if (chartController != null) {
                            chartController.updateDeviceId(newDeviceId);
                        }

                        // Check if this device needs calculation
                        TimestampRepository timestampRepo = dataManager.getPaiesqueDBManager().getTimestampRepository();
                        boolean needsCalculation = false;

                        if (timestampRepo != null) {
                            int lastTrimpDate = timestampRepo.getLastProcessedDate(newDeviceId, AppConstants.TimestampTable.Types.TRIMP);

                            // Only check TRIMP timestamp - if missing, device needs first calculation
                            if (lastTrimpDate == 0) {
                                AppLogger.d(TAG, "Device missing TRIMP calculations - needs first-time setup");
                                needsCalculation = true;
                            } else if (calculationNeeded) {
                                AppLogger.d(TAG, "Calculation needed from other triggers");
                                needsCalculation = true;
                            }

                            AppLogger.d(TAG, String.format("Device TRIMP timestamp=%d, needsCalculation=%s",
                                    lastTrimpDate, needsCalculation));
                        } else {
                            // Fallback if repository not available
                            AppLogger.d(TAG, "TimestampRepository not available, assuming calculation needed");
                            needsCalculation = true;
                        }

                        if (needsCalculation) {
                            calculationNeeded = true;
                            startPaiCalculation();
                        } else {
                            AppLogger.d(TAG, "Device already has TRIMP data - just refreshing chart");
                            chartController.regenerateChart();
                        }
                    } else {
                        AppLogger.d(TAG, "Same device selected, ignoring");
                    }
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
                // Do nothing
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
        // Check for CSV export first
        if (item.getItemId() == R.id.menu_export_csv) {
            exportCsvData();
            return true;
        }
        return menuManager.handleMenuAction(item);
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        AppLogger.d(TAG, "=== MainActivity onSaveInstanceState - activity being destroyed ===");

        if (currentDevice != null) {
            outState.putString("currentDevice", currentDevice);
        }

        outState.putBoolean("calculationNeeded", calculationNeeded);

        if (!hasSetHeartRates() && currentDevice != null) {
            outState.putBoolean("settings_initialization_in_progress", true);
            AppLogger.d(TAG, "Saved settings initialization state");
        }
    }

    @Override
    protected void onRestoreInstanceState(@NonNull Bundle savedInstanceState) {
        super.onRestoreInstanceState(savedInstanceState);

        if (savedInstanceState.containsKey("currentDevice")) {
            currentDevice = savedInstanceState.getString("currentDevice");
        }

        if (savedInstanceState.containsKey("calculationNeeded")) {
            calculationNeeded = savedInstanceState.getBoolean("calculationNeeded", false);
        }

        loadDevicesAndUpdateSpinner();
    }

    @Override
    protected void onResume() {
        super.onResume();

        // Check if we're in the middle of a full sync
        boolean isFullSyncInProgress = progressManager != null &&
                progressManager.isProgressVisible();

        // Only auto-calculate if needed and not in a full sync
        if (currentDevice != null && !isFullSyncInProgress) {
            startPaiCalculation(); // Will check calculationNeeded flag internally
        } else if (hasPaiesqueDatabase()) {
            loadDevicesAndUpdateSpinner();
        }

        checkPermissionsOnResume();
    }

    private void checkPermissionsOnResume() {
        if (!hasPaiesqueDatabase() && !dataManager.getSettingsManager().isFirstRunComplete()) {
            HealthConnectHelper.PermissionStatus status =
                    permissionHelper.checkPermissionStatus();

            if (status == HealthConnectHelper.PermissionStatus.FULLY_GRANTED) {
                AppLogger.d(TAG, "Permissions granted on resume, initializing from Health Connect");
                initializeFromHealthConnect();
            }
        }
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
            isCalculationInProgress = false;

            Toast.makeText(this,
                    "No heart rate data available for " + deviceName + ". This device may not support heart rate monitoring.",
                    Toast.LENGTH_LONG).show();
        });
    }

    // Helper methods for date conversion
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

        // Show a brief message
        Toast.makeText(this, "Exporting CSV files to Downloads/Paiesque...", Toast.LENGTH_SHORT).show();

        // Run export in background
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

        new Thread(() -> {
            CsvImportManager importManager = new CsvImportManager(dataManager.getPaiesqueDBManager());
            importManager.setListener(new CsvImportManager.ImportListener() {
                @Override
                public void onSuccess(String tableName, int rowCount) {
                    runOnUiThread(() -> {
                        dismissProgressDialog();
                        calculationNeeded = true;
                        String fileName = csvUri.getLastPathSegment();
                        if (fileName == null) fileName = "CSV file";
                        Toast.makeText(MainActivity.this,
                                "Imported " + rowCount + " rows from " + fileName,
                                Toast.LENGTH_LONG).show();

                        // Explicitly trigger calculation after import
                        if (currentDevice != null && !isCalculationInProgress) {
                            startPaiCalculation();
                        } else if (currentDevice == null) {
                            // If no device selected, reload devices and select one
                            loadDevicesAndUpdateSpinner();
                            if (currentDevice != null) {
                                startPaiCalculation();
                            }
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
        }).start();
    }
}