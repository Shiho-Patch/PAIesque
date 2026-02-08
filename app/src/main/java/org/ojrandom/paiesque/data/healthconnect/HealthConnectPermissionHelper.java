package org.ojrandom.paiesque.data.healthconnect;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

import androidx.activity.ComponentActivity;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.IntentSenderRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;

import org.ojrandom.paiesque.logging.AppLogger;

import java.util.concurrent.TimeUnit;

/**
 * SIMPLE permission helper - shows Health Connect dialog WITHIN app
 */
public class HealthConnectPermissionHelper {
    private static final String TAG = "HealthConnectPermissionHelper";
    private final Context context;
    private final HealthConnectDataSource dataSource;

    public enum PermissionStatus {
        NOT_AVAILABLE,
        NOT_GRANTED,
        GRANTED  // ADDED: For when permissions are already granted
    }

    public HealthConnectPermissionHelper(Context context, HealthConnectDataSource dataSource) {
        this.context = context.getApplicationContext();
        this.dataSource = dataSource;
    }

    public PermissionStatus checkPermissionStatus() {
        if (!dataSource.isHealthConnectAvailable()) {
            return PermissionStatus.NOT_AVAILABLE;
        }

        // SIMPLE: Actually check if permissions are granted
        try {
            boolean hasPermission = dataSource.checkHeartRatePermission()
                    .get(5, TimeUnit.SECONDS);

            return hasPermission ? PermissionStatus.GRANTED : PermissionStatus.NOT_GRANTED;
        } catch (Exception e) {
            AppLogger.e(TAG, "Error checking permission status", e);
            return PermissionStatus.NOT_GRANTED; // Default to not granted on error
        }
    }

    public void showInstallDialog(Activity activity) {
        new AlertDialog.Builder(activity)
                .setTitle("Health Connect Not Available")
                .setMessage("Health Connect is required to read heart rate data.")
                .setPositiveButton("Install", (dialog, which) -> {
                    try {
                        Intent intent = new Intent(Intent.ACTION_VIEW);
                        intent.setData(Uri.parse("market://details?id=com.google.android.apps.healthdata"));
                        activity.startActivity(intent);
                    } catch (Exception e) {
                        Intent intent = new Intent(Intent.ACTION_VIEW);
                        intent.setData(Uri.parse("https://play.google.com/store/apps/details?id=com.google.android.apps.healthdata"));
                        activity.startActivity(intent);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    public void showPermissionExplanationDialog(Activity activity, SimplePermissionCallback callback) {
        new AlertDialog.Builder(activity)
                .setTitle("Health Connect Permissions")
                .setMessage("This app needs permission to read your heart rate data.\n\n" +
                        "A permission dialog will appear within this app.")
                .setPositiveButton("Continue", (dialog, which) -> callback.onContinueToPermissionRequest())
                .setNegativeButton("Cancel", (dialog, which) -> callback.onPermissionDenied())
                .show();
    }

    public void showPermissionDeniedDialog(Activity activity, SimplePermissionCallback callback) {
        new AlertDialog.Builder(activity)
                .setTitle("Permissions Required")
                .setMessage("Health Connect permissions are required.\n\n" +
                        "You can retry or continue without Health Connect data.")
                .setPositiveButton("Retry", (dialog, which) -> callback.onRetryPermissionRequest())
                .setNegativeButton("Continue Without", (dialog, which) -> callback.onExitApp())
                .show();
    }

    public ActivityResultLauncher<IntentSenderRequest> createPermissionLauncher(
            ComponentActivity activity, SimplePermissionCallback callback) {

        return activity.registerForActivityResult(
                new ActivityResultContracts.StartIntentSenderForResult(),
                result -> {
                    AppLogger.d(TAG, "Health Connect permission dialog completed");
                    // The Health Connect dialog has closed
                    // We'll check what happened in the main flow
                });
    }

    public void requestPermissions(Activity activity,
                                   ActivityResultLauncher<Intent> launcher,  // Changed parameter type
                                   SimplePermissionCallback callback) {
        AppLogger.d(TAG, "Requesting Health Connect permissions...");

        try {
            // Get Intent from Kotlin - this is an ActivityResultContracts Intent
            android.content.Intent intent = dataSource.requestHeartRatePermission()
                    .get(30, TimeUnit.SECONDS);

            AppLogger.d(TAG, "Got Health Connect Intent, launching...");

            // Launch the Intent using the provided launcher
            launcher.launch(intent);

        } catch (Exception e) {
            AppLogger.e(TAG, "Failed to request permissions", e);
            Toast.makeText(activity, "Failed to show permission dialog: " + e.getMessage(),
                    Toast.LENGTH_LONG).show();
            callback.onError(e.getMessage());
        }
    }

    public interface SimplePermissionCallback {
        default void onPermissionGranted() {}
        default void onPermissionDenied() {}
        default void onError(String errorMessage) {}
        default void onContinueToPermissionRequest() {}
        default void onRetryPermissionRequest() {}
        default void onExitApp() {}
    }
}