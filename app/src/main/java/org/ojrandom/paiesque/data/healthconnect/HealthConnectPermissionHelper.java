package org.ojrandom.paiesque.data.healthconnect;

import android.app.Activity;
import android.content.Context;
import android.net.Uri;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import org.ojrandom.paiesque.logging.AppLogger;

import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * SIMPLIFIED permission helper using GB's pattern
 */
public class HealthConnectPermissionHelper {
    private static final String TAG = "HealthConnectPermissionHelper";
    private final Context context;

    public HealthConnectPermissionHelper(Context context) {
        this.context = context.getApplicationContext();
    }

    public boolean isHealthConnectAvailable() {
        return HealthConnectHelper.isHealthConnectAvailable(context);
    }

    // Returns HealthConnectHelper.PermissionStatus
    public HealthConnectHelper.PermissionStatus checkPermissionStatus() {
        try {
            return HealthConnectHelper.getPermissionStatus(context)
                    .get(5, TimeUnit.SECONDS);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error checking permission status", e);
            return HealthConnectHelper.PermissionStatus.NOT_GRANTED;
        }
    }

    public void showInstallDialog(Activity activity) {
        new AlertDialog.Builder(activity)
                .setTitle("Health Connect Not Available")
                .setMessage("Health Connect is required to read heart rate and HRV data.")
                .setPositiveButton("Install", (dialog, which) -> {
                    try {
                        android.content.Intent intent = new android.content.Intent(android.content.Intent.ACTION_VIEW);
                        intent.setData(Uri.parse("market://details?id=com.google.android.apps.healthdata"));
                        activity.startActivity(intent);
                    } catch (Exception e) {
                        android.content.Intent intent = new android.content.Intent(android.content.Intent.ACTION_VIEW);
                        intent.setData(Uri.parse("https://play.google.com/store/apps/details?id=com.google.android.apps.healthdata"));
                        activity.startActivity(intent);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    public Set<String> getRequiredWritePermissions() {
        // Return empty set - we don't need write permissions
        return HealthConnectHelper.getRequiredWritePermissions();
    }

    public Set<String> getRequiredReadPermissions() {
        // Return read permissions for heart rate and HRV
        return HealthConnectHelper.getRequiredReadPermissions();
    }
}