package org.ojrandom.paiesque;

import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.appcompat.app.AppCompatActivity;
import androidx.health.connect.client.records.HeartRateRecord;
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord;

import org.ojrandom.paiesque.data.healthconnect.HealthConnectHelper;
import org.ojrandom.paiesque.data.healthconnect.HealthConnectPermissionHelper;
import org.ojrandom.paiesque.logging.AppLogger;

import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Simple test activity that runs FIRST to verify Health Connect works
 * Follows Gadgetbridge's pattern exactly
 */
public class HealthConnectTestActivity extends AppCompatActivity {
    private static final String TAG = "HealthConnectTestActivity";

    private HealthConnectPermissionHelper permissionHelper;
    private ActivityResultLauncher<Set<String>> permissionLauncher;

    private TextView tvStatus;
    private Button btnRequestPermissions;
    private Button btnTestReadHeartRate;
    private Button btnTestReadHrv;
    private Button btnContinue;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_health_connect_test);

        AppLogger.i(TAG, "HealthConnectTestActivity created");

        // Initialize UI
        tvStatus = findViewById(R.id.tv_status);
        btnRequestPermissions = findViewById(R.id.btn_request_permissions);
        btnTestReadHeartRate = findViewById(R.id.btn_test_write); // Reusing old ID but renamed
        btnTestReadHrv = findViewById(R.id.btn_test_read); // Reusing old ID but renamed
        btnContinue = findViewById(R.id.btn_continue);

        // Update button texts
        btnTestReadHeartRate.setText("Test READ Heart Rate");
        btnTestReadHrv.setText("Test READ HRV");

        // Initialize permission helper
        permissionHelper = new HealthConnectPermissionHelper(this);

        // Create permission launcher using GB's pattern
        permissionLauncher = HealthConnectHelper.createPermissionLauncher(this,
                new Consumer<Set<String>>() {
                    @Override
                    public void accept(Set<String> grantedPermissions) {
                        onPermissionResult(grantedPermissions);
                    }
                });

        // Set up button listeners
        btnRequestPermissions.setOnClickListener(v -> requestPermissions());
        btnTestReadHeartRate.setOnClickListener(v -> testReadHeartRate());
        btnTestReadHrv.setOnClickListener(v -> testReadHrv());
        btnContinue.setOnClickListener(v -> continueToMainApp());

        // Auto-check status on startup
        checkHealthConnectStatus();
    }

    private void checkHealthConnectStatus() {
        updateStatus("Checking Health Connect status...");

        new Thread(() -> {
            try {
                boolean isAvailable = permissionHelper.isHealthConnectAvailable();
                HealthConnectHelper.PermissionStatus status = permissionHelper.checkPermissionStatus();

                runOnUiThread(() -> {
                    String statusText = String.format(
                            "Health Connect: %s\nPermissions: %s",
                            isAvailable ? "AVAILABLE" : "NOT AVAILABLE",
                            status.toString()
                    );

                    updateStatus(statusText);

                    // Enable appropriate buttons
                    btnRequestPermissions.setEnabled(isAvailable &&
                            (status == HealthConnectHelper.PermissionStatus.NOT_GRANTED ||
                                    status == HealthConnectHelper.PermissionStatus.PARTIALLY_GRANTED));
                    btnTestReadHeartRate.setEnabled(isAvailable &&
                            status != HealthConnectHelper.PermissionStatus.NOT_GRANTED);
                    btnTestReadHrv.setEnabled(isAvailable &&
                            status != HealthConnectHelper.PermissionStatus.NOT_GRANTED);
                    btnContinue.setEnabled(isAvailable &&
                            status == HealthConnectHelper.PermissionStatus.FULLY_GRANTED);

                    AppLogger.i(TAG, statusText);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    updateStatus("Error: " + e.getMessage());
                    AppLogger.e(TAG, "Error checking status", e);
                    Toast.makeText(this, "Error checking status: " + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    private void requestPermissions() {
        updateStatus("Requesting permissions...");
        btnRequestPermissions.setEnabled(false);

        // Request READ permissions only
        Set<String> readPermissions = permissionHelper.getRequiredReadPermissions();

        AppLogger.i(TAG, "Requesting " + readPermissions.size() + " READ permissions");

        // Launch the permission request
        permissionLauncher.launch(readPermissions);
    }

    private void onPermissionResult(Set<String> grantedPermissions) {
        String message = String.format(
                "Permission request completed.\nGranted: %d permissions",
                grantedPermissions.size()
        );

        updateStatus(message);
        AppLogger.i(TAG, message);

        // Re-enable button
        btnRequestPermissions.setEnabled(true);

        // Re-check status
        checkHealthConnectStatus();

        if (grantedPermissions.isEmpty()) {
            Toast.makeText(this, "❌ No permissions granted", Toast.LENGTH_LONG).show();
        } else {
            Toast.makeText(this, "✅ " + grantedPermissions.size() + " permissions granted", Toast.LENGTH_SHORT).show();
        }
    }

    private void testReadHeartRate() {
        updateStatus("Testing READ Heart Rate permission...");
        btnTestReadHeartRate.setEnabled(false);

        final AtomicInteger recordCount = new AtomicInteger(0);
        final boolean[] completed = {false};
        final boolean[] hasError = {false};
        final String[] errorMsg = {null};

        // Use streaming API for the test
        HealthConnectHelper.streamHeartRateRecords(this, 1, new HealthConnectHelper.PageCallback<HeartRateRecord>() {
            @Override
            public void onPage(List<HeartRateRecord> page, int pageNumber) {
                recordCount.addAndGet(page.size());
            }

            @Override
            public void onComplete(int totalPages, int totalRecords) {
                completed[0] = true;

                runOnUiThread(() -> {
                    if (recordCount.get() == 0) {
                        updateStatus("⚠️ Heart Rate READ test: No data found\nPermission works but no records");
                        Toast.makeText(HealthConnectTestActivity.this,
                                "⚠️ Heart Rate READ works but no data found\nMake sure you have heart rate data in Health Connect",
                                Toast.LENGTH_LONG).show();
                    } else {
                        updateStatus(String.format(
                                "✅ Heart Rate READ test SUCCESSFUL!\nFound %d records across %d pages",
                                totalRecords, totalPages
                        ));
                        Toast.makeText(HealthConnectTestActivity.this,
                                "✅ Heart Rate READ works!\nFound " + totalRecords + " records",
                                Toast.LENGTH_SHORT).show();
                    }
                    btnTestReadHeartRate.setEnabled(true);
                    checkHealthConnectStatus();
                });
            }

            @Override
            public void onError(Exception e) {
                hasError[0] = true;
                errorMsg[0] = e.getMessage();

                runOnUiThread(() -> {
                    updateStatus("❌ Heart Rate Read test error: " + e.getMessage());
                    btnTestReadHeartRate.setEnabled(true);
                    AppLogger.e(TAG, "Heart Rate Read test error", e);

                    if (e.getMessage() != null &&
                            (e.getMessage().contains("SecurityException") || e.getMessage().contains("permission"))) {
                        Toast.makeText(HealthConnectTestActivity.this,
                                "❌ Missing READ_HEART_RATE permission", Toast.LENGTH_LONG).show();
                    } else {
                        Toast.makeText(HealthConnectTestActivity.this,
                                "❌ Heart Rate read error: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    }
                    checkHealthConnectStatus();
                });
            }
        });

        // Fallback timeout in case streaming never completes
        new Thread(() -> {
            try {
                Thread.sleep(10000); // 10 second timeout
                if (!completed[0] && !hasError[0]) {
                    runOnUiThread(() -> {
                        updateStatus("⚠️ Heart Rate READ test: Timeout\nPermissions may be working but data fetch is slow");
                        btnTestReadHeartRate.setEnabled(true);
                        checkHealthConnectStatus();
                    });
                }
            } catch (InterruptedException e) {
                // Ignore
            }
        }).start();
    }

    private void testReadHrv() {
        updateStatus("Testing READ HRV permission...");
        btnTestReadHrv.setEnabled(false);

        final AtomicInteger recordCount = new AtomicInteger(0);
        final boolean[] completed = {false};
        final boolean[] hasError = {false};

        // Use streaming API for the test
        HealthConnectHelper.streamHrvRecords(this, 30, new HealthConnectHelper.PageCallback<HeartRateVariabilityRmssdRecord>() {
            @Override
            public void onPage(List<HeartRateVariabilityRmssdRecord> page, int pageNumber) {
                recordCount.addAndGet(page.size());
            }

            @Override
            public void onComplete(int totalPages, int totalRecords) {
                completed[0] = true;

                runOnUiThread(() -> {
                    if (totalRecords == 0) {
                        updateStatus("⚠️ HRV READ test: No data found\nPermission works but no records");
                        Toast.makeText(HealthConnectTestActivity.this,
                                "⚠️ HRV READ works but no data found\nMake sure you have HRV data in Health Connect",
                                Toast.LENGTH_LONG).show();
                    } else {
                        updateStatus(String.format(
                                "✅ HRV READ test SUCCESSFUL!\nFound %d records across %d pages",
                                totalRecords, totalPages
                        ));
                        Toast.makeText(HealthConnectTestActivity.this,
                                "✅ HRV READ works!\nFound " + totalRecords + " records",
                                Toast.LENGTH_SHORT).show();
                    }
                    btnTestReadHrv.setEnabled(true);
                    checkHealthConnectStatus();
                });
            }

            @Override
            public void onError(Exception e) {
                hasError[0] = true;

                runOnUiThread(() -> {
                    updateStatus("❌ HRV Read test error: " + e.getMessage());
                    btnTestReadHrv.setEnabled(true);
                    AppLogger.e(TAG, "HRV Read test error", e);

                    if (e.getMessage() != null &&
                            (e.getMessage().contains("SecurityException") || e.getMessage().contains("permission"))) {
                        Toast.makeText(HealthConnectTestActivity.this,
                                "❌ Missing READ_HEART_RATE_VARIABILITY permission", Toast.LENGTH_LONG).show();
                    } else {
                        Toast.makeText(HealthConnectTestActivity.this,
                                "❌ HRV read error: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    }
                    checkHealthConnectStatus();
                });
            }
        });

        // Fallback timeout
        new Thread(() -> {
            try {
                Thread.sleep(10000); // 10 second timeout
                if (!completed[0] && !hasError[0]) {
                    runOnUiThread(() -> {
                        updateStatus("⚠️ HRV READ test: Timeout\nPermissions may be working but data fetch is slow");
                        btnTestReadHrv.setEnabled(true);
                        checkHealthConnectStatus();
                    });
                }
            } catch (InterruptedException e) {
                // Ignore
            }
        }).start();
    }

    private void continueToMainApp() {
        AppLogger.i(TAG, "Health Connect verified, proceeding to main app");
        Intent intent = new Intent(this, MainActivity.class);
        startActivity(intent);
        finish();
    }

    private void updateStatus(String message) {
        runOnUiThread(() -> tvStatus.setText(message));
    }
}