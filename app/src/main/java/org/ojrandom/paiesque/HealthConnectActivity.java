package org.ojrandom.paiesque;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.appcompat.app.AppCompatActivity;
import androidx.health.connect.client.records.HeartRateRecord;

import org.ojrandom.paiesque.data.healthconnect.HealthConnectHelper;
import org.ojrandom.paiesque.data.healthconnect.HealthConnectPermissionHelper;
import org.ojrandom.paiesque.logging.AppLogger;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * SIMPLIFIED: Only handles permissions, no sync logic
 * Returns immediately to MainActivity which handles the actual sync with its own spinner
 * Now with three options: Health Connect, Restore from Backup, Skip
 */
public class HealthConnectActivity extends AppCompatActivity {
    private static final String TAG = "HealthConnectActivity";

    // Result flags for MainActivity
    public static final String EXTRA_SYNC_NOW = "sync_now";
    public static final String EXTRA_RESTORE_BACKUP = "restore_backup";
    public static final String EXTRA_SKIP = "skip";

    private TextView tvAvailability;
    private TextView tvPermissions;
    private Button btnRequestPermissions;
    private Button btnSyncNow;
    private Button btnOpenHealthConnect;
    private Button btnRestoreBackup;
    private Button btnSkip;
    private ProgressBar progressBar;
    private TextView tvDeviceCount;

    private HealthConnectPermissionHelper permissionHelper;
    private ActivityResultLauncher<Set<String>> permissionLauncher;
    private ExecutorService executor = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_health_connect);

        // Enable back button in action bar
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setTitle("Health Connect Permissions");
        }

        initViews();
        initPermissionLauncher();
        updateStatus();
    }

    private void initViews() {
        tvAvailability = findViewById(R.id.tv_availability);
        tvPermissions = findViewById(R.id.tv_permissions);
        tvDeviceCount = findViewById(R.id.tv_device_count);
        btnRequestPermissions = findViewById(R.id.btn_request_permissions);
        btnSyncNow = findViewById(R.id.btn_sync_now);
        btnOpenHealthConnect = findViewById(R.id.btn_open_health_connect);
        progressBar = findViewById(R.id.progress_bar);

        // New buttons
        btnRestoreBackup = findViewById(R.id.btn_restore_backup);
        btnSkip = findViewById(R.id.btn_skip);

        btnRequestPermissions.setOnClickListener(v -> requestPermissions());
        btnSyncNow.setOnClickListener(v -> onSyncNow());
        btnOpenHealthConnect.setOnClickListener(v -> openHealthConnectApp());
        btnRestoreBackup.setOnClickListener(v -> onRestoreBackup());
        btnSkip.setOnClickListener(v -> onSkip());
    }

    private void initPermissionLauncher() {
        permissionHelper = new HealthConnectPermissionHelper(this);

        permissionLauncher = HealthConnectHelper.createPermissionLauncher(this,
                new Consumer<Set<String>>() {
                    @Override
                    public void accept(Set<String> grantedPermissions) {
                        onPermissionResult(grantedPermissions);
                    }
                });
    }

    private void updateStatus() {
        executor.execute(() -> {
            boolean isAvailable = permissionHelper.isHealthConnectAvailable();
            HealthConnectHelper.PermissionStatus status = permissionHelper.checkPermissionStatus();

            // Read device count if permissions are granted
            int deviceCount = 0;
            if (status == HealthConnectHelper.PermissionStatus.FULLY_GRANTED) {
                try {
                    List<HeartRateRecord> records = HealthConnectHelper.readHeartRateRecords(
                            HealthConnectActivity.this, 1).get(5, TimeUnit.SECONDS);
                    deviceCount = HealthConnectHelper.extractDevicesFromRecords(records).size();
                } catch (Exception e) {
                    AppLogger.e(TAG, "Error reading device count", e);
                }
            }

            final int finalDeviceCount = deviceCount;

            runOnUiThread(() -> {
                updateAvailabilityUI(isAvailable);
                updatePermissionsUI(status);
                tvDeviceCount.setText(String.valueOf(finalDeviceCount));

                boolean hasPermissions = status == HealthConnectHelper.PermissionStatus.FULLY_GRANTED;
                btnSyncNow.setEnabled(hasPermissions);
                btnOpenHealthConnect.setEnabled(isAvailable);

                if (!isAvailable) {
                    btnRequestPermissions.setEnabled(false);
                    btnRequestPermissions.setText("Install Health Connect");
                    btnRequestPermissions.setOnClickListener(v -> installHealthConnect());
                }

                // Backup and Skip buttons are always enabled
                btnRestoreBackup.setEnabled(true);
                btnSkip.setEnabled(true);
            });
        });
    }

    private void updateAvailabilityUI(boolean isAvailable) {
        if (isAvailable) {
            tvAvailability.setText("Yes");
            tvAvailability.setTextColor(getColor(android.R.color.holo_green_dark));
        } else {
            tvAvailability.setText("No");
            tvAvailability.setTextColor(getColor(android.R.color.holo_red_dark));
        }
    }

    private void updatePermissionsUI(HealthConnectHelper.PermissionStatus status) {
        switch (status) {
            case FULLY_GRANTED:
                tvPermissions.setText("Granted");
                tvPermissions.setTextColor(getColor(android.R.color.holo_green_dark));
                btnRequestPermissions.setEnabled(false);
                btnRequestPermissions.setText("Permissions Granted");
                break;
            case PARTIALLY_GRANTED:
                tvPermissions.setText("Partial");
                tvPermissions.setTextColor(getColor(android.R.color.holo_orange_dark));
                btnRequestPermissions.setEnabled(true);
                btnRequestPermissions.setText("Grant Missing Permissions");
                break;
            case NOT_GRANTED:
                tvPermissions.setText("Not Granted");
                tvPermissions.setTextColor(getColor(android.R.color.holo_red_dark));
                btnRequestPermissions.setEnabled(true);
                btnRequestPermissions.setText("Grant Permissions");
                break;
            case NOT_AVAILABLE:
                tvPermissions.setText("N/A");
                tvPermissions.setTextColor(getColor(android.R.color.darker_gray));
                btnRequestPermissions.setEnabled(false);
                break;
        }
    }

    private void requestPermissions() {
        Set<String> permissions = permissionHelper.getRequiredReadPermissions();
        permissionLauncher.launch(permissions);
    }

    private void onPermissionResult(Set<String> grantedPermissions) {
        if (grantedPermissions.isEmpty()) {
            Toast.makeText(this, "No permissions granted", Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, grantedPermissions.size() + " permissions granted", Toast.LENGTH_SHORT).show();
        }
        updateStatus();
    }

    /**
     * Option 1: Sync from Health Connect
     */
    private void onSyncNow() {
        AppLogger.d(TAG, "Sync Now pressed - returning to MainActivity");
        Intent intent = new Intent();
        intent.putExtra(EXTRA_SYNC_NOW, true);
        setResult(RESULT_OK, intent);
        finish();
    }

    /**
     * Option 2: Restore from Backup
     */
    private void onRestoreBackup() {
        AppLogger.d(TAG, "Restore from Backup pressed - returning to MainActivity");
        Intent intent = new Intent();
        intent.putExtra(EXTRA_RESTORE_BACKUP, true);
        setResult(RESULT_OK, intent);
        finish();
    }

    /**
     * Option 3: Skip for now
     */
    private void onSkip() {
        AppLogger.d(TAG, "Skip pressed - returning to MainActivity");
        Intent intent = new Intent();
        intent.putExtra(EXTRA_SKIP, true);
        setResult(RESULT_OK, intent);
        finish();
    }

    private void openHealthConnectApp() {
        try {
            Intent intent = HealthConnectHelper.getHealthConnectManageDataIntent(this);
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, "Cannot open Health Connect", Toast.LENGTH_SHORT).show();
        }
    }

    private void installHealthConnect() {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setData(Uri.parse("market://details?id=com.google.android.apps.healthdata"));
            startActivity(intent);
        } catch (Exception e) {
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setData(Uri.parse("https://play.google.com/store/apps/details?id=com.google.android.apps.healthdata"));
            startActivity(intent);
        }
    }

    @Override
    public boolean onOptionsItemSelected(android.view.MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            setResult(RESULT_CANCELED);
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (executor != null && !executor.isShutdown()) {
            executor.shutdown();
        }
    }
}