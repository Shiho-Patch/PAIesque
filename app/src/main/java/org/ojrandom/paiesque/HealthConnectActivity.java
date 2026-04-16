package org.ojrandom.paiesque;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.health.connect.client.records.HeartRateRecord;

import org.ojrandom.paiesque.data.healthconnect.HealthConnectHelper;
import org.ojrandom.paiesque.data.healthconnect.HealthConnectPermissionHelper;
import org.ojrandom.paiesque.logging.AppLogger;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

public class HealthConnectActivity extends AppCompatActivity {
    private static final String TAG = "HealthConnectActivity";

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

            Set<String> grantedPermissions = Collections.emptySet();
            try {
                grantedPermissions = HealthConnectHelper.checkCurrentPermissions(HealthConnectActivity.this)
                        .get(5, TimeUnit.SECONDS);
            } catch (Exception e) {
                AppLogger.e(TAG, "Error getting granted permissions", e);
            }

            final boolean hasBasicPermissions = hasHeartRatePermission(grantedPermissions) &&
                    hasHrvPermission(grantedPermissions);

            // Count devices using streaming (just need first page for count)
            final AtomicInteger deviceCount = new AtomicInteger(0);

            if (hasBasicPermissions) {
                try {
                    HealthConnectHelper.streamHeartRateRecords(
                            HealthConnectActivity.this,
                            1, // Just last 1 day for status check
                            new HealthConnectHelper.PageCallback<HeartRateRecord>() {
                                @Override
                                public void onPage(@NonNull List<HeartRateRecord> page, int pageNumber) {
                                    // Extract devices from first page
                                    java.util.Map<String, HealthConnectHelper.HealthConnectDevice> devices =
                                            HealthConnectHelper.extractDevicesFromRecords(page);
                                    deviceCount.set(devices.size());
                                }

                                @Override
                                public void onComplete(int totalPages, int totalRecords) {
                                    // Already set device count from first page
                                }

                                @Override
                                public void onError(@NonNull Exception e) {
                                    AppLogger.e(TAG, "Error reading device count", e);
                                }
                            });

                    // Give it a moment to get the first page
                    Thread.sleep(1000);
                } catch (Exception e) {
                    AppLogger.e(TAG, "Error reading device count", e);
                }
            }

            final int finalDeviceCount = deviceCount.get();
            final Set<String> finalGrantedPermissions = grantedPermissions;

            runOnUiThread(() -> {
                updateAvailabilityUI(isAvailable);
                updatePermissionsUI(status, finalGrantedPermissions);
                tvDeviceCount.setText(String.valueOf(finalDeviceCount));

                btnOpenHealthConnect.setEnabled(isAvailable);

                if (!isAvailable) {
                    btnRequestPermissions.setEnabled(false);
                    btnRequestPermissions.setText("Install Health Connect");
                    btnRequestPermissions.setOnClickListener(v -> installHealthConnect());
                }

                btnRestoreBackup.setEnabled(true);
                btnSkip.setEnabled(true);
            });
        });
    }

    private boolean hasHeartRatePermission(Set<String> grantedPermissions) {
        String heartRatePermission = "android.permission.health.READ_HEART_RATE";
        return grantedPermissions.contains(heartRatePermission);
    }

    private boolean hasHrvPermission(Set<String> grantedPermissions) {
        String hrvPermission = "android.permission.health.READ_HEART_RATE_VARIABILITY";
        return grantedPermissions.contains(hrvPermission);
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

    private void updatePermissionsUI(HealthConnectHelper.PermissionStatus status, Set<String> grantedPermissions) {
        switch (status) {
            case FULLY_GRANTED:
                tvPermissions.setText("Granted");
                tvPermissions.setTextColor(getColor(android.R.color.holo_green_dark));
                btnRequestPermissions.setEnabled(false);
                btnRequestPermissions.setText("Permissions Granted");

                boolean hasHeartRate = hasHeartRatePermission(grantedPermissions);
                boolean hasHrv = hasHrvPermission(grantedPermissions);
                btnSyncNow.setEnabled(hasHeartRate && hasHrv);
                break;

            case PARTIALLY_GRANTED:
                tvPermissions.setText("Partial");
                tvPermissions.setTextColor(getColor(android.R.color.holo_orange_dark));
                btnRequestPermissions.setEnabled(true);
                btnRequestPermissions.setText("Grant Missing Permissions");

                hasHeartRate = hasHeartRatePermission(grantedPermissions);
                hasHrv = hasHrvPermission(grantedPermissions);
                btnSyncNow.setEnabled(hasHeartRate && hasHrv);
                break;

            case NOT_GRANTED:
                tvPermissions.setText("Not Granted");
                tvPermissions.setTextColor(getColor(android.R.color.holo_red_dark));
                btnRequestPermissions.setEnabled(true);
                btnRequestPermissions.setText("Grant Permissions");
                btnSyncNow.setEnabled(false);
                break;

            case NOT_AVAILABLE:
                tvPermissions.setText("N/A");
                tvPermissions.setTextColor(getColor(android.R.color.darker_gray));
                btnRequestPermissions.setEnabled(false);
                btnSyncNow.setEnabled(false);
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

    private void onSyncNow() {
        AppLogger.d(TAG, "Sync Now pressed - returning to MainActivity");
        Intent intent = new Intent();
        intent.putExtra(EXTRA_SYNC_NOW, true);
        setResult(RESULT_OK, intent);
        finish();
    }

    private void onRestoreBackup() {
        AppLogger.d(TAG, "Restore from Backup pressed - returning to MainActivity");
        Intent intent = new Intent();
        intent.putExtra(EXTRA_RESTORE_BACKUP, true);
        setResult(RESULT_OK, intent);
        finish();
    }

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