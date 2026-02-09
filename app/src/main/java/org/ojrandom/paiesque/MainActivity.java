package org.ojrandom.paiesque;

import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.Spinner;
import android.widget.Toast;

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
import androidx.health.connect.client.HealthConnectClient;
import androidx.health.connect.client.records.HeartRateRecord;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import org.ojrandom.paiesque.calculation.CalculationManager;
import org.ojrandom.paiesque.calculation.CalculationProgressListener;
import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.data.DailyHeartRates;
import org.ojrandom.paiesque.data.DataManager;
import org.ojrandom.paiesque.data.DeviceInfo;
import org.ojrandom.paiesque.data.healthconnect.HealthConnectDataSource;
import org.ojrandom.paiesque.data.healthconnect.HealthConnectHelper;
import org.ojrandom.paiesque.data.healthconnect.HealthConnectPermissionHelper;
import org.ojrandom.paiesque.data.SettingsManager;
import org.ojrandom.paiesque.data.SettingsRepository;
import org.ojrandom.paiesque.data.backup.BackupExportManager;
import org.ojrandom.paiesque.data.backup.BackupImportManager;
import org.ojrandom.paiesque.io.FileOperationsManager;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.logging.LogViewerActivity;
import org.ojrandom.paiesque.rhr.RHRSummary;
import org.ojrandom.paiesque.rhr.RHRSummaryCalculator;
import org.ojrandom.paiesque.rhr.RhrResult;
import org.ojrandom.paiesque.ui.MenuManager;
import org.ojrandom.paiesque.ui.PaiChartManager;
import org.ojrandom.paiesque.ui.PaiViewManager;
import org.ojrandom.paiesque.ui.ProgressManager;
import org.ojrandom.paiesque.ui.RhrChartManager;
import org.ojrandom.paiesque.ui.RhrViewManager;
import org.ojrandom.paiesque.ui.ZoneAnalysisActivity;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;



public class MainActivity extends AppCompatActivity implements
        CalculationProgressListener, MenuManager.MenuActionListener {

    private static final String TAG = "MainActivity";
    public static final String CURRENT_DEVICE_ALL_MERGED = "MERGED_ALL";

    // Manager instances
    private PaiViewManager paiViewManager;
    private RhrViewManager rhrViewManager;
    private ProgressManager progressManager;
    private CalculationManager calculationManager;
    private DataManager dataManager;
    private FileOperationsManager fileOperationsManager;
    private MenuManager menuManager;
    private PaiChartManager paiChartManager;
    private RhrChartManager rhrChartManager;
    private SettingsRepository settingsRepository;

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

    private ActivityResultLauncher<Intent> healthConnectPermissionLauncher;

    // Add test button
    private Button testWriteButton;

    // Backup import/export launchers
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
                                        // After backup import, check if we have data and initialize
                                        if (dataManager.hasDatabasePath()) {
                                            // We have data from backup, initialize devices and start calculations
                                            initializeAfterDataLoad();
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

    // Settings launcher
    private final ActivityResultLauncher<Intent> settingsLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                // Reset the flag when SettingsActivity returns
                isSettingsDialogOpen = false;

                if (result.getResultCode() == RESULT_OK) {
                    Toast.makeText(this, R.string.toast_settings_saved, Toast.LENGTH_SHORT).show();

                    // Start calculations when settings are saved
                    if (currentDevice != null && dataManager.hasDatabasePath()) {
                        AppLogger.d(TAG, "Settings saved - starting calculations");
                        startPaiCalculation();
                    } else if (dataManager.hasDatabasePath()) {
                        // We have a database but no device selected yet - reload to initialize
                        Uri databaseUri = dataManager.getDatabaseUri();
                        if (databaseUri != null) {
                            AppLogger.d(TAG, "Settings saved - reloading database initialization");
                            initializeAfterDataLoad();
                        }
                    }
                } else if (result.getResultCode() == RESULT_CANCELED) {
                    Toast.makeText(this, R.string.toast_changes_discarded, Toast.LENGTH_SHORT).show();

                    // Even if cancelled, if we have a database we might need to proceed
                    if (dataManager.hasDatabasePath() && hasSetHeartRates() && currentDevice == null) {
                        Uri databaseUri = dataManager.getDatabaseUri();
                        if (databaseUri != null) {
                            AppLogger.d(TAG, "Settings cancelled but we have heart rates - reloading initialization");
                            initializeAfterDataLoad();
                        }
                    }
                }
            }
    );

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_main);

        AppLogger.d(TAG, "=== MainActivity onCreate ===");
        AppLogger.d(TAG, "savedInstanceState: " + (savedInstanceState != null));

        // Check if we were already in the settings initialization flow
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

        // Get DataManager from Application
        PaiesqueApplication app = (PaiesqueApplication) getApplication();
        dataManager = app.getDataManager();
        settingsRepository = new SettingsRepository(dataManager.getSettingsManager());

        // Initialize Health Connect
        setupHealthConnect();

        initializeManagers();
        setupUI();
        setupCalculationListener();

        // Start Health Connect flow
        checkHealthConnectAndStart();
    }

    /**
     * Test Health Connect write capability
     */
    private void testHealthConnectWrite() {
        Log.d(TAG, "Starting Health Connect write test...");

        progressManager.showProgress(true);
        progressManager.updateProgressStatus("Testing Health Connect write...");

        new Thread(() -> {
            try {
                boolean writeSuccess = HealthConnectHelper.testWriteHeartRate(MainActivity.this)
                        .get(30, TimeUnit.SECONDS);

                runOnUiThread(() -> {
                    progressManager.showProgress(false);

                    if (writeSuccess) {
                        Toast.makeText(MainActivity.this,
                                "✅ Health Connect WRITE test: SUCCESS\n" +
                                        "API works on GrapheneOS\n" +
                                        "WRITE_HEART_RATE permission granted",
                                Toast.LENGTH_LONG).show();

                        // Now test if we can read our own data
                        testReadOurData();
                    } else {
                        Toast.makeText(MainActivity.this,
                                "❌ Health Connect WRITE test: FAILED\n" +
                                        "Check logs for details\n" +
                                        "Possible: Missing WRITE_HEART_RATE permission",
                                Toast.LENGTH_LONG).show();
                    }
                });

            } catch (Exception e) {
                Log.e(TAG, "Write test error", e);
                runOnUiThread(() -> {
                    progressManager.showProgress(false);
                    Toast.makeText(MainActivity.this,
                            "❌ Write test error: " + e.getMessage(),
                            Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    /**
     * Test reading our own data (after successful write)
     */
    private void testReadOurData() {
        Log.d(TAG, "Testing if we can read our own data...");

        progressManager.showProgress(true);
        progressManager.updateProgressStatus("Testing Health Connect read...");

        new Thread(() -> {
            try {
                // Try to read last 24 hours of our data
                Instant endTime = Instant.now();
                Instant startTime = endTime.minusSeconds(24 * 60 * 60);

                List<HeartRateRecord> records = HealthConnectHelper.readHeartRateRecordsSync(
                        MainActivity.this, startTime, endTime);

                runOnUiThread(() -> {
                    progressManager.showProgress(false);

                    if (records.isEmpty()) {
                        Toast.makeText(MainActivity.this,
                                "⚠️  Read test: No data found\n" +
                                        "Read worked but no records returned\n" +
                                        "Try writing more test data first",
                                Toast.LENGTH_LONG).show();
                    } else {
                        Toast.makeText(MainActivity.this,
                                "✅ Health Connect READ test: SUCCESS\n" +
                                        "Found " + records.size() + " heart rate records\n" +
                                        "READ_HEART_RATE permission works",
                                Toast.LENGTH_LONG).show();
                    }
                });

            } catch (Exception e) {
                Log.e(TAG, "Read test error", e);
                runOnUiThread(() -> {
                    progressManager.showProgress(false);
                    Toast.makeText(MainActivity.this,
                            "❌ Read test error: " + e.getMessage(),
                            Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    private void testWriteCapability() {
        new Thread(() -> {
            try {
                boolean canWrite = HealthConnectHelper.testWriteHeartRate(this)
                        .get(30, TimeUnit.SECONDS);

                runOnUiThread(() -> {
                    if (canWrite) {
                        Toast.makeText(this,
                                "✅ WRITE works! Gadgetbridge pattern confirmed.\n" +
                                        "But READ is broken on GrapheneOS.",
                                Toast.LENGTH_LONG).show();
                    } else {
                        Toast.makeText(this,
                                "❌ WRITE also fails\n" +
                                        "Complete Health Connect breakdown on GrapheneOS",
                                Toast.LENGTH_LONG).show();
                    }
                });
            } catch (Exception e) {
                Log.e(TAG, "Write test failed", e);
            }
        }).start();
    }

    @Override
    public void onExportBackup() {
        // Create a file name with timestamp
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

    // Helper methods for progress dialog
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
        paiViewManager = new PaiViewManager(
                findViewById(R.id.pai_summary_card),
                findViewById(R.id.value_today_pai),
                findViewById(R.id.value_7day_pai),
                findViewById(R.id.progress_pai),
                findViewById(R.id.text_pai_progress_status),
                this
        );

        paiViewManager.setZoneDetailsClickListener(v -> {
            SharedPreferences prefs = getSharedPreferences("app_prefs", MODE_PRIVATE);
            prefs.edit().putBoolean("swipe_hint_shown", true).apply();
            openZoneAnalysisActivity();
        });

        rhrViewManager = new RhrViewManager(
                findViewById(R.id.rhr_summary_card),
                findViewById(R.id.value_last_week_rhr),
                findViewById(R.id.value_last_month_rhr),
                findViewById(R.id.value_current_baseline_rhr),
                findViewById(R.id.text_rhr_trend),
                this
        );

        paiChartManager = new PaiChartManager(
                this.getApplicationContext(),
                findViewById(R.id.svg_week_chart_pai),
                findViewById(R.id.svg_month_chart_pai),
                findViewById(R.id.svg_alltime_chart_pai),
                findViewById(R.id.subtitle_alltime_date_range),
                this::runOnUiThread
        );

        rhrChartManager = new RhrChartManager(
                findViewById(R.id.svg_week_chart_rhr),
                findViewById(R.id.svg_month_chart_rhr),
                findViewById(R.id.svg_alltime_chart_rhr),
                findViewById(R.id.subtitle_alltime_date_range_rhr),
                this::runOnUiThread
        );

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

        paiViewManager.setZoneDetailsClickListener(v -> openZoneAnalysisActivity());
        paiViewManager.debugZoneData();

        swipeRefreshLayout = findViewById(R.id.swipe_refresh_layout);
        setupSwipeRefresh();
        setupDeviceSpinner();
    }

    private void setupUI() {
        // Initial UI setup is handled by the view managers
    }

    // Update setupHealthConnect() method:
    private void setupHealthConnect() {
        healthConnectDataSource = new HealthConnectDataSource(this);
        permissionHelper = new HealthConnectPermissionHelper(this, healthConnectDataSource);

        // Create permission launcher for StartActivityForResult
        healthConnectPermissionLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    AppLogger.d(TAG, "Health Connect permission dialog completed");

                    // Always check ACTUAL permissions, don't trust RESULT_OK on GrapheneOS
                    verifyHealthConnectPermissionsAfterDialog();
                });

        // Keep the old launcher for now (won't be used)
        permissionLauncher = permissionHelper.createPermissionLauncher(this,
                new HealthConnectPermissionHelper.SimplePermissionCallback() {
                    @Override
                    public void onPermissionGranted() {
                        // Not used anymore
                    }

                    @Override
                    public void onPermissionDenied() {
                        // Not used anymore
                    }

                    @Override
                    public void onError(String errorMessage) {
                        runOnUiThread(() -> {
                            progressManager.showProgress(false);
                            Toast.makeText(MainActivity.this,
                                    "Error: " + errorMessage,
                                    Toast.LENGTH_LONG).show();
                        });
                    }
                });
    }

    private void verifyHealthConnectPermissionsAfterDialog() {
        new Thread(() -> {
            try {
                boolean hasPermission = healthConnectDataSource.checkHeartRatePermission()
                        .get(10, TimeUnit.SECONDS);

                runOnUiThread(() -> {
                    progressManager.showProgress(false);

                    if (hasPermission) {
                        AppLogger.d(TAG, "✅ Health Connect permissions VERIFIED");
                        initializeFromHealthConnect();
                    } else {
                        AppLogger.d(TAG, "❌ Dialog closed but NO permissions granted");

                        // GrapheneOS-specific error
                        new AlertDialog.Builder(MainActivity.this)
                                .setTitle("GrapheneOS Health Connect Issue")
                                .setMessage("Health Connect permissions could not be granted.\n\n" +
                                        "GrapheneOS has Health Connect as a system service without UI.\n" +
                                        "The permission dialog appears but cannot grant permissions.\n\n" +
                                        "Possible workaround:\n" +
                                        "1. Install Health Connect from Play Store\n" +
                                        "2. Or use backup import feature")
                                .setPositiveButton("Try Again", (dialog, which) -> {
                                    checkHealthConnectAndStart();
                                })
                                .setNegativeButton("Use Backup", (dialog, which) -> {
                                    // Let user import backup instead
                                    onImportBackup();
                                })
                                .show();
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

    /**
     * Main Health Connect flow
     */
    private void checkHealthConnectAndStart() {
        HealthConnectPermissionHelper.PermissionStatus status =
                permissionHelper.checkPermissionStatus();

        switch (status) {
            case NOT_AVAILABLE:
                permissionHelper.showInstallDialog(this);
                break;

            case NOT_GRANTED:
                // SIMPLE: Just request permissions
                progressManager.showProgress(true);
                progressManager.updateProgressStatus("Requesting permissions...");

                permissionHelper.requestPermissions(
                        MainActivity.this,
                        healthConnectPermissionLauncher,  // Use the new launcher
                        new HealthConnectPermissionHelper.SimplePermissionCallback() {
                            @Override
                            public void onError(String errorMessage) {
                                runOnUiThread(() -> {
                                    progressManager.showProgress(false);
                                    Toast.makeText(MainActivity.this,
                                            "Error: " + errorMessage,
                                            Toast.LENGTH_LONG).show();
                                });
                            }
                        });
                break;

            case GRANTED:
                // This shouldn't happen with our simple approach, but handle it
                if (dataManager.hasDatabasePath()) {
                    initializeAfterDataLoad();
                } else {
                    initializeFromHealthConnect();
                }
                break;
        }
    }

    /**
     * Initialize UI after data is loaded (from Health Connect or backup)
     */
    private void initializeAfterDataLoad() {
        deviceNames = getDeviceNamesFromDatabase();
        if (deviceNames != null && !deviceNames.isEmpty()) {
            // Get device selection from database
            SettingsManager settingsManager = dataManager.getSettingsManager();

            if (deviceNames.size() > 1) {
                currentDevice = CURRENT_DEVICE_ALL_MERGED;
            } else {
                currentDevice = deviceNames.get(0);
            }

            String savedPreference = settingsManager.getDeviceSelection();
            if (savedPreference == null) {
                saveDeviceSelection(currentDevice);
            } else {
                currentDevice = savedPreference;
            }

            // Update the spinner with devices
            updateDeviceSpinner(deviceNames, currentDevice);
            boolean heartRatesSet = hasSetHeartRates();
            AppLogger.d(TAG, "After data load - heart rates set: " + heartRatesSet + ", currentDevice: " + currentDevice);

            // Only open settings if heart rates aren't set AND settings aren't already open
            if (!heartRatesSet && !isSettingsDialogOpen) {
                AppLogger.d(TAG, "Opening settings for initial setup");
                isSettingsDialogOpen = true;
                openSettings();
            } else if (heartRatesSet) {
                AppLogger.d(TAG, "Starting PAI calculation with settings available");
                startPaiCalculation();
            }
        } else {
            // No devices found - check if we have Health Connect permissions
            HealthConnectPermissionHelper.PermissionStatus status =
                    permissionHelper.checkPermissionStatus();

            if (status == HealthConnectPermissionHelper.PermissionStatus.GRANTED) {
                // We have permissions but no data - try to load from Health Connect
                AppLogger.d(TAG, "No devices in database but have permissions - initializing from Health Connect");
                initializeFromHealthConnect();
            } else {
                // No permissions and no data - show error
                showError("No data available. Please import a backup or grant Health Connect permissions.");
            }
        }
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
                                initializeAfterDataLoad();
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

    private void loadInitialData() {
        checkHealthConnectAndStart();
    }

    /**
     * Refresh database from Health Connect
     */
    private void refreshDatabaseFromHealthConnect() {
        AppLogger.d(TAG, "=== refreshDatabaseFromHealthConnect CALLED ===");

        if (!dataManager.isHealthConnectAvailable()) {
            Toast.makeText(this, "Health Connect not available", Toast.LENGTH_SHORT).show();
            swipeRefreshLayout.setRefreshing(false);
            return;
        }

        progressManager.showProgress(true);
        progressManager.updateProgressStatus("Refreshing data from Health Connect...");

        new Thread(() -> {
            try {
                // Use the same initialization method - it will read fresh data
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
                                Toast.makeText(MainActivity.this,
                                        "Data refreshed successfully",
                                        Toast.LENGTH_SHORT).show();

                                // Reset flag and start new calculation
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

    /**
     * Get device names from database
     */
    private List<String> getDeviceNamesFromDatabase() {
        try {
            List<DeviceInfo> devices = dataManager.getPaiesqueDBManager().getDevicesFromPaiesqueDb();
            List<String> deviceDisplayNames = new ArrayList<>();

            for (DeviceInfo device : devices) {
                deviceDisplayNames.add(device.getName());
            }

            // Add "All Devices Merged" option if multiple devices
            if (deviceDisplayNames.size() > 1) {
                deviceDisplayNames.add(getString(R.string.all_devices_merged));
            }

            return deviceDisplayNames;
        } catch (Exception e) {
            AppLogger.e(TAG, "Error getting device names", e);
            return null;
        }
    }

    /**
     * Show Health Connect error
     */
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
                        // Go back to check what data we have
                        if (dataManager.hasDatabasePath()) {
                            initializeAfterDataLoad();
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

    private void startPaiCalculation() {
        AppLogger.d(TAG, "=== startPaiCalculation CALLED ===");
        AppLogger.d(TAG, "currentDevice: " + currentDevice);

        // Prevent concurrent calculations
        if (isCalculationInProgress) {
            AppLogger.d(TAG, "Calculation already in progress, skipping");
            return;
        }

        if (currentDevice == null) {
            Toast.makeText(this, "No device selected", Toast.LENGTH_SHORT).show();
            return;
        }

        if (!hasSetHeartRates()) {
            // FIX: Only open settings if they're not already open
            if (!isSettingsDialogOpen) {
                AppLogger.d(TAG, "Heart rates not set, opening settings");
                isSettingsDialogOpen = true;
                openSettings();
            } else {
                AppLogger.d(TAG, "Settings already open, skipping duplicate call");
            }
            return;
        }

        AppLogger.d(TAG, "=== startPaiCalculation STARTING ===");
        isCalculationInProgress = true;
        progressManager.showProgress(true);

        // Run the calculation on a background thread to avoid blocking UI
        new Thread(() -> {
            try {
                int deviceId = getDeviceIdForCurrentDevice();
                calculationManager.calculateAll(MainActivity.this, deviceId, currentDevice);
            } catch (Exception e) {
                AppLogger.e(TAG, "Error starting calculation", e);
                runOnUiThread(() -> {
                    isCalculationInProgress = false; // IMPORTANT: Reset if fails to start
                    onError("Failed to start calculation: " + e.getMessage());
                });
            }
        }).start();
    }

    private int getDeviceIdForCurrentDevice() {
        int deviceId = -1; // all devices merged

        if (!currentDevice.equals(CURRENT_DEVICE_ALL_MERGED) && deviceNames != null) {
            // Find the device by name and get its ID
            List<DeviceInfo> devices = dataManager.getPaiesqueDBManager().getDevicesFromPaiesqueDb();
            for (DeviceInfo device : devices) {
                if (device.getName().equals(currentDevice)) {
                    deviceId = (int) device.getId();
                    break;
                }
            }
        }
        return deviceId;
    }

    // CalculationProgressListener implementation
    @Override
    public void onProgressUpdate(int step, int totalSteps, String status) {
        progressManager.updateProgress(step, totalSteps, status);

        // Keep swipe refresh visible during the entire calculation process
        // This ensures users see the refresh animation until everything is complete
        if (step < totalSteps && !swipeRefreshLayout.isRefreshing()) {
            runOnUiThread(() -> swipeRefreshLayout.setRefreshing(true));
        }
    }

    @Override
    public void onHeartRatesLoaded(Map<LocalDate, DailyHeartRates> dailyHeartRates) {
        int totalReadings = dailyHeartRates.values().stream()
                .mapToInt(DailyHeartRates::getCount)
                .sum();

        progressManager.updateProgress(1, 5, "Heart rate data loaded: " +
                dailyHeartRates.size() + " days, " + totalReadings + " readings");

        // FIX: Don't return early - let the calculation continue but handle empty data
        if (dailyHeartRates.isEmpty() || totalReadings == 0) {
            AppLogger.w(TAG, "No heart rate data found for device: " + currentDevice);
            // Don't return here - let the calculation complete normally
            // The empty data will be handled in subsequent callbacks
        }

        // Update UI on main thread
        runOnUiThread(() -> updateActionBarTitle());
    }

    private void openZoneAnalysisActivity() {
        int deviceId = getDeviceIdForCurrentDevice();
        Intent intent = new Intent(this, ZoneAnalysisActivity.class);
        intent.putExtra("DEVICE_ID", deviceId);
        startActivity(intent);
    }

    @Override
    public void onPaiCalculated(List<Map<String, String>> rollingPAI) {
        AppLogger.d(TAG, "onPaiCalculated called with data: " +
                (rollingPAI != null ? rollingPAI.size() + " items" : "null"));

        // FIX: Check if we got any meaningful PAI data
        if (rollingPAI == null || rollingPAI.isEmpty()) {
            AppLogger.w(TAG, "No PAI data calculated - likely no heart rate data available");
        }

        progressManager.updateProgress(2, 5, "PAI calculation complete");
        paiViewManager.updatePaiSummary(rollingPAI);

        // FIX: Display PAI charts with the calculated data
        displayPaiCharts(rollingPAI);

        // FIX: Load and display today's zone data
        loadAndDisplayTodayZoneData();
        progressManager.updateProgressStatus("Preparing heart rates for RHR calculations...");
    }

    private void loadAndDisplayTodayZoneData() {
        new Thread(() -> {
            try {
                int deviceId = getDeviceIdForCurrentDevice();
                LocalDate today = LocalDate.now();

                // Get today's zone data from database
                Map<String, Double> todayZoneData = dataManager.getPaiesqueDBManager()
                        .getZoneDataForDate(deviceId, today);

                // Get today's total PAI
                double todayTotalPai = dataManager.getPaiesqueDBManager()
                        .getPaiForDate(deviceId, today);

                AppLogger.d(TAG, "Today's zone data: " + todayZoneData + ", total PAI: " + todayTotalPai);

                // Always update UI, even with empty data
                runOnUiThread(() -> {
                    if (!todayZoneData.isEmpty() && todayTotalPai > 0) {
                        paiViewManager.updateZoneBreakdown(todayZoneData, todayTotalPai);
                    } else {
                        // Create default zone data with zeros using constants
                        Map<String, Double> defaultZoneData = createDefaultZoneData();
                        paiViewManager.updateZoneBreakdown(defaultZoneData, 0.0);
                    }
                });
            } catch (Exception e) {
                AppLogger.e(TAG, "Error loading today's zone data", e);
                // Even on error, show default data
                runOnUiThread(() -> {
                    Map<String, Double> defaultZoneData = createDefaultZoneData();
                    paiViewManager.updateZoneBreakdown(defaultZoneData, 0.0);
                });
            }
        }).start();
    }

    private Map<String, Double> createDefaultZoneData() {
        Map<String, Double> defaultZones = new HashMap<>();
        defaultZones.put(AppConstants.ZONE_50_59, 0.0);
        defaultZones.put(AppConstants.ZONE_60_69, 0.0);
        defaultZones.put(AppConstants.ZONE_70_79, 0.0);
        defaultZones.put(AppConstants.ZONE_80_89, 0.0);
        defaultZones.put(AppConstants.ZONE_90_PLUS, 0.0);
        return defaultZones;
    }

    @Override
    public void onHrStored() {
        progressManager.updateProgress(3, 5, "Preparing heart rates for resting heart rates calculations complete");
        progressManager.updateProgressStatus("Calculating resting heart rates...");
    }

    @Override
    public void onRhrCalculated(RhrResult rhrResult) {
        progressManager.updateProgress(4, 5, "RHR calculation complete");

        // Calculate full summary and update view manager
        if (rhrResult != null) {
            int deviceId = getDeviceIdForCurrentDevice();

            // Calculate the full RHR summary using historical data
            RHRSummaryCalculator summaryCalculator = new RHRSummaryCalculator();
            TreeMap<LocalDate, Integer> historicalRHR = dataManager.getPaiesqueDBManager().loadHistoricalRHR(deviceId);
            RHRSummary rhrSummary = summaryCalculator.getSummary(historicalRHR, deviceId);

            // Update the view manager with the calculated summary data
            rhrViewManager.updateRHRSummaryData(
                    rhrSummary.lastWeekRHR,
                    rhrSummary.lastMonthRHR,
                    rhrSummary.currentBaselineRHR
            );

            // Also update charts with the historical data
            rhrChartManager.updateDailyRHRData(historicalRHR);
        } else {
            // Handle case where no RHR result was calculated
            rhrViewManager.updateRHRSummaryData(-1, -1, -1);
        }

        progressManager.updateProgressStatus("Saving data...");
    }

    @Override
    public void onStorageComplete() {
        progressManager.updateProgress(5, 5, "Saving data complete");
    }

    @Override
    public void onAllCalculationsComplete(Boolean hasHeartRateData) {
        AppLogger.d(TAG, "=== onAllCalculationsComplete CALLED ===");
        AppLogger.d(TAG, "hasHeartRateData: " + hasHeartRateData);

        isCalculationInProgress = false;

        runOnUiThread(() -> {
            progressManager.showProgress(false);
            swipeRefreshLayout.setRefreshing(false);

            if (hasHeartRateData != null && !hasHeartRateData) {
                // Only show the message when we actually have no data
                handleNoHeartRateData(currentDevice);
            } else {
                // Show success message and update UI normally
                Toast.makeText(this, R.string.toast_all_calculations_complete, Toast.LENGTH_SHORT).show();
                updateActionBarTitle();
            }
        });
    }

    @Override
    public void onConfigurationChanged(@NonNull android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);

        // Regenerate charts with new dimensions when orientation changes
        if (paiChartManager != null) {
            paiChartManager.onConfigurationChanged();
        }
        if (rhrChartManager != null) {
            rhrChartManager.onConfigurationChanged();
        }
    }

    @Override
    public void onError(String errorMessage) {
        AppLogger.e(TAG, "=== onError CALLED: " + errorMessage + " ===");

        isCalculationInProgress = false;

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

        // Also cleanup DataManager state
        if (dataManager != null) {
            dataManager.cleanupAfterDelete();
        }

        Toast.makeText(this, "All data deleted", Toast.LENGTH_SHORT).show();

        // Reset current device and device names
        currentDevice = null;
        deviceNames = null;

        // Update UI to show empty state
        updateActionBarTitle();

        // Restart Health Connect flow
        checkHealthConnectAndStart();
    }

    @Override
    public void onDeviceSelected(String device) {
        currentDevice = device;
        saveDeviceSelection(device);

        AppLogger.i(TAG, "Selected device: " + currentDevice);

        // Update the device repository with current selection if needed
        // (This ensures device mapping works correctly for heart rate sync)
        startPaiCalculation();
    }

    @Override
    public void onBatchProgress(int currentBatch, int totalBatches, String batchType) {
        runOnUiThread(() -> {
            String progressText = String.format("%s (Batch %d of %d)", batchType, currentBatch, totalBatches);

            // Single call to update both progress bar and status
            if (totalBatches > 0) {
                int progressPercent = (int) ((currentBatch * 100.0) / totalBatches);
                progressManager.updateProgress(progressPercent, 100, progressText);
            } else {
                // If no total batches, just update status
                progressManager.updateProgressStatus(progressText);
            }

            AppLogger.d(TAG, "Batch progress: " + progressText);
        });
    }

    @Override
    public void onOpenSettings() {
        if (currentDevice != null) {
            openSettings();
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
        // Use DataManager instead of SharedPreferences
        dataManager.getSettingsManager().setDeviceSelection(device);
        Toast.makeText(this, "Device selected: " + device, Toast.LENGTH_SHORT).show();
    }

    private void updateActionBarTitle() {
        if (getSupportActionBar() != null) {
            // Just show app name, no device info
            getSupportActionBar().setTitle(R.string.app_name);
            getSupportActionBar().setSubtitle(null);
        }
    }

    private boolean hasSetHeartRates() {
        // Use database instead of SharedPreferences
        int restingHR = dataManager.getRestingHR();
        return restingHR != 0;
    }

    private void openSettings() {
        AppLogger.d(TAG, "openSettings() called - currentDevice: " + currentDevice + ", hasHeartRates: " + hasSetHeartRates());

        Intent settingsIntent = new Intent(this, SettingsActivity.class);
        int deviceId = getDeviceIdForCurrentDevice();
        settingsIntent.putExtra("DEVICE_ID", deviceId);
        settingsLauncher.launch(settingsIntent);
    }

    // Chart display methods
    private void displayPaiCharts(List<Map<String, String>> paiData) {
        paiChartManager.displayCharts(paiData);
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
        // Since MainActivity already implements CalculationProgressListener,
        // we just need to ensure the calculation manager uses this activity as the listener
        AppLogger.d(TAG, "Calculation listener setup complete");
    }

    // Helper method for errors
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
                if (isCalculationInProgress) {
                    AppLogger.d(TAG, "Calculation in progress, skipping device change");
                    return;
                }

                if (position != AdapterView.INVALID_POSITION && deviceNames != null) {
                    String selectedDevice = deviceAdapter.getItem(position);
                    if (selectedDevice != null && !selectedDevice.equals(currentDevice)) {
                        AppLogger.d(TAG, "User selected device: " + selectedDevice + " (was: " + currentDevice + ")");
                        if (selectedDevice.equals(getString(R.string.all_devices_merged))) {
                            currentDevice = CURRENT_DEVICE_ALL_MERGED;
                        } else {
                            currentDevice = selectedDevice;
                        }
                        saveDeviceSelection(currentDevice);
                        startPaiCalculation();
                    }
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
                // Do nothing
            }
        });
    }

    // Menu handling
    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        MenuInflater inflater = getMenuInflater();
        inflater.inflate(R.menu.main_menu, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        return menuManager.handleMenuAction(item);
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        AppLogger.d(TAG, "=== MainActivity onSaveInstanceState - activity being destroyed ===");

        // Save critical state
        if (currentDevice != null) {
            outState.putString("currentDevice", currentDevice);
        }

        // Save that we're in the settings initialization flow
        if (!hasSetHeartRates() && currentDevice != null) {
            outState.putBoolean("settings_initialization_in_progress", true);
            AppLogger.d(TAG, "Saved settings initialization state");
        }
    }

    @Override
    protected void onRestoreInstanceState(@NonNull Bundle savedInstanceState) {
        super.onRestoreInstanceState(savedInstanceState);

        // Restore current device from saved state
        if (currentDevice == null && savedInstanceState.containsKey("currentDevice")) {
            currentDevice = savedInstanceState.getString("currentDevice");
            AppLogger.d(TAG, "Restored currentDevice: " + currentDevice);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();

        // Check if we were waiting for permissions from Health Connect
        if (dataManager.hasSettingsChanged() || dataManager.hasSleepSettingsChanged()) {
            if (currentDevice != null) {
                startPaiCalculation();
                Toast.makeText(this, "Settings changed - recalculating", Toast.LENGTH_SHORT).show();
            } else if (dataManager.hasDatabasePath()) {
                initializeAfterDataLoad();
            } else {
                Toast.makeText(this, "Settings changed - please load data first", Toast.LENGTH_SHORT).show();
            }
        }

        // SIMPLE ADDITION: Check permissions when user returns to app
        // This handles the case where user opened Health Connect to grant permissions
        checkPermissionsOnResume();
    }

    /**
     * Check permissions when user returns to app (e.g., from Health Connect)
     */
    private void checkPermissionsOnResume() {
        // Only check if we don't have local data yet
        if (!dataManager.hasDatabasePath()) {
            HealthConnectPermissionHelper.PermissionStatus status =
                    permissionHelper.checkPermissionStatus();

            if (status == HealthConnectPermissionHelper.PermissionStatus.GRANTED) {
                // User might have granted permissions while in Health Connect
                AppLogger.d(TAG, "Permissions granted on resume, initializing from Health Connect");
                initializeFromHealthConnect();
            }
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        // healthConnectDataSource.shutdown(); // Commented out - no shutdown method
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
}