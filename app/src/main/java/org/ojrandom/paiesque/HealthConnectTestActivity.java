package org.ojrandom.paiesque;

import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.appcompat.app.AppCompatActivity;

import org.ojrandom.paiesque.data.healthconnect.HealthConnectHelper;
import org.ojrandom.paiesque.data.healthconnect.HealthConnectPermissionHelper;
import org.ojrandom.paiesque.logging.AppLogger;

import java.util.Set;
import java.util.concurrent.TimeUnit;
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
    private Button btnCheck;
    private Button btnRequestPermissions;
    private Button btnTestWrite;
    private Button btnTestRead;
    private Button btnContinue;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_health_connect_test);

        AppLogger.i(TAG, "HealthConnectTestActivity created");

        // Initialize UI
        tvStatus = findViewById(R.id.tv_status);
        btnCheck = findViewById(R.id.btn_check);
        btnRequestPermissions = findViewById(R.id.btn_request_permissions);
        btnTestWrite = findViewById(R.id.btn_test_write);
        btnTestRead = findViewById(R.id.btn_test_read);
        btnContinue = findViewById(R.id.btn_continue);

        // Initialize permission helper
        permissionHelper = new HealthConnectPermissionHelper(this);

        // Create permission launcher using GB's pattern - FIXED: Use Java Consumer
        permissionLauncher = HealthConnectHelper.createPermissionLauncher(this,
                new Consumer<Set<String>>() {
                    @Override
                    public void accept(Set<String> grantedPermissions) {
                        onPermissionResult(grantedPermissions);
                    }
                });

        // Set up button listeners
        btnCheck.setOnClickListener(v -> checkHealthConnectStatus());
        btnRequestPermissions.setOnClickListener(v -> requestPermissions());
        btnTestWrite.setOnClickListener(v -> testWriteHeartRate());
        btnTestRead.setOnClickListener(v -> testReadHeartRate());
        btnContinue.setOnClickListener(v -> continueToMainApp());

        // Auto-check status on startup
        checkHealthConnectStatus();
    }

    private void checkHealthConnectStatus() {
        updateStatus("Checking Health Connect status...");
        btnCheck.setEnabled(false);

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
                    btnCheck.setEnabled(true);
                    btnRequestPermissions.setEnabled(isAvailable &&
                            (status == HealthConnectHelper.PermissionStatus.NOT_GRANTED ||
                                    status == HealthConnectHelper.PermissionStatus.PARTIALLY_GRANTED));
                    btnTestWrite.setEnabled(isAvailable &&
                            status != HealthConnectHelper.PermissionStatus.NOT_GRANTED);
                    btnTestRead.setEnabled(isAvailable &&
                            status != HealthConnectHelper.PermissionStatus.NOT_GRANTED);
                    btnContinue.setEnabled(isAvailable &&
                            status == HealthConnectHelper.PermissionStatus.FULLY_GRANTED);

                    AppLogger.i(TAG, statusText);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    updateStatus("Error: " + e.getMessage());
                    btnCheck.setEnabled(true);
                    AppLogger.e(TAG, "Error checking status", e);
                });
            }
        }).start();
    }

    private void requestPermissions() {
        updateStatus("Requesting permissions...");

        // Request BOTH write AND read permissions (FIXED)
        Set<String> writePermissions = permissionHelper.getRequiredWritePermissions();
        Set<String> readPermissions = permissionHelper.getRequiredReadPermissions();

        // Combine both sets
        Set<String> allPermissions = new java.util.HashSet<>();
        allPermissions.addAll(writePermissions);
        allPermissions.addAll(readPermissions);

        AppLogger.i(TAG, "Requesting " + allPermissions.size() + " permissions");

        // Launch the permission request using GB's pattern
        permissionLauncher.launch(allPermissions);
    }

    private void onPermissionResult(Set<String> grantedPermissions) {
        String message = String.format(
                "Permission request completed.\nGranted: %d permissions",
                grantedPermissions.size()
        );

        updateStatus(message);
        AppLogger.i(TAG, message);

        // Re-check status
        checkHealthConnectStatus();

        if (grantedPermissions.isEmpty()) {
            Toast.makeText(this, "No permissions granted", Toast.LENGTH_LONG).show();
        } else {
            Toast.makeText(this, "Permissions granted: " + grantedPermissions.size(), Toast.LENGTH_SHORT).show();
        }
    }

    private void testWriteHeartRate() {
        updateStatus("Testing WRITE permission...");
        btnTestWrite.setEnabled(false);

        new Thread(() -> {
            try {
                boolean success = HealthConnectHelper.testWriteHeartRate(this)
                        .get(30, TimeUnit.SECONDS);

                runOnUiThread(() -> {
                    if (success) {
                        updateStatus("✅ WRITE test SUCCESSFUL!\nHealth Connect API works on GrapheneOS");
                        Toast.makeText(this,
                                "✅ WRITE works!\nHealth Connect API is functional",
                                Toast.LENGTH_LONG).show();
                    } else {
                        updateStatus("❌ WRITE test FAILED\nCheck WRITE_HEART_RATE permission");
                        Toast.makeText(this,
                                "❌ WRITE failed\nMissing WRITE_HEART_RATE permission",
                                Toast.LENGTH_LONG).show();
                    }
                    btnTestWrite.setEnabled(true);
                    checkHealthConnectStatus(); // Refresh status
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    updateStatus("❌ Write test error: " + e.getMessage());
                    btnTestWrite.setEnabled(true);
                    AppLogger.e(TAG, "Write test error", e);
                });
            }
        }).start();
    }

    private void testReadHeartRate() {
        updateStatus("Testing READ permission...");
        btnTestRead.setEnabled(false);

        new Thread(() -> {
            try {
                var records = HealthConnectHelper.testReadHeartRate(this)
                        .get(30, TimeUnit.SECONDS);

                runOnUiThread(() -> {
                    if (records.isEmpty()) {
                        updateStatus("⚠️ READ test: No data found\nPermission works but no records");
                        Toast.makeText(this,
                                "⚠️ READ works but no data found\nTry writing test data first",
                                Toast.LENGTH_LONG).show();
                    } else {
                        updateStatus(String.format(
                                "✅ READ test SUCCESSFUL!\nFound %d heart rate records",
                                records.size()
                        ));
                        Toast.makeText(this,
                                "✅ READ works!\nFound " + records.size() + " records",
                                Toast.LENGTH_SHORT).show();
                    }
                    btnTestRead.setEnabled(true);
                    checkHealthConnectStatus(); // Refresh status
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    updateStatus("❌ Read test error: " + e.getMessage());
                    btnTestRead.setEnabled(true);
                    AppLogger.e(TAG, "Read test error", e);
                });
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