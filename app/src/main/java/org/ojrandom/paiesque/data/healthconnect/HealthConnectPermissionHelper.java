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

/**
 * SIMPLE permission helper
 */
public class HealthConnectPermissionHelper {
    private static final String TAG = "HealthConnectPermissionHelper";
    private final Context context;
    private final HealthConnectDataSource dataSource;

    public enum PermissionStatus {
        NOT_AVAILABLE,
        NOT_GRANTED,
        GRANTED
    }

    public HealthConnectPermissionHelper(Context context, HealthConnectDataSource dataSource) {
        this.context = context.getApplicationContext();
        this.dataSource = dataSource;
    }

    public PermissionStatus checkPermissionStatus() {
        if (!dataSource.isHealthConnectAvailable()) {
            return PermissionStatus.NOT_AVAILABLE;
        }

        if (dataSource.isHeartRatePermissionGranted()) {
            return PermissionStatus.GRANTED;
        } else {
            return PermissionStatus.NOT_GRANTED;
        }
    }

    public void showInstallDialog(Activity activity) {
        new AlertDialog.Builder(activity)
                .setTitle("Health Connect Not Available")
                .setMessage("Please install Health Connect from the Play Store.")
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
                .setTitle("Permissions Needed")
                .setMessage("Allow access to heart rate data for PAI calculation.")
                .setPositiveButton("Continue", (dialog, which) -> callback.onContinueToPermissionRequest())
                .setNegativeButton("Cancel", (dialog, which) -> callback.onPermissionDenied())
                .show();
    }

    public void showPermissionDeniedDialog(Activity activity, SimplePermissionCallback callback) {
        new AlertDialog.Builder(activity)
                .setTitle("Permissions Required")
                .setMessage("Open Health Connect to grant permissions or continue with backup import.")
                .setPositiveButton("Open Health Connect", (dialog, which) -> {
                    boolean opened = dataSource.openHealthConnectApp();
                    if (!opened) {
                        Toast.makeText(activity, "Could not open Health Connect", Toast.LENGTH_SHORT).show();
                    }
                    callback.onRetryPermissionRequest();
                })
                .setNegativeButton("Continue Without", (dialog, which) -> callback.onExitApp())
                .show();
    }

    // SIMPLE: We don't use complex permission launchers anymore
    public ActivityResultLauncher<IntentSenderRequest> createPermissionLauncher(
            ComponentActivity activity, SimplePermissionCallback callback) {

        return activity.registerForActivityResult(
                new ActivityResultContracts.StartIntentSenderForResult(),
                result -> {
                    AppLogger.d(TAG, "User returned to app");
                    if (checkPermissionStatus() == PermissionStatus.GRANTED) {
                        callback.onPermissionGranted();
                    } else {
                        callback.onPermissionDenied();
                    }
                });
    }

    // SIMPLE: Just open Health Connect app
    public void requestPermissions(Activity activity,
                                   ActivityResultLauncher<IntentSenderRequest> launcher,
                                   SimplePermissionCallback callback) {
        boolean opened = dataSource.openHealthConnectApp();
        if (opened) {
            AppLogger.d(TAG, "Health Connect app opened");
        } else {
            AppLogger.e(TAG, "Failed to open Health Connect app");
            callback.onError("Could not open Health Connect app. Please open it manually.");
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