package org.ojrandom.paiesque.managers;

import android.content.Intent;
import android.view.MenuItem;

import androidx.appcompat.app.AppCompatActivity;

import org.ojrandom.paiesque.HealthConnectActivity;
import org.ojrandom.paiesque.HelpActivity;
import org.ojrandom.paiesque.MainActivity;
import org.ojrandom.paiesque.R;
import org.ojrandom.paiesque.settings.SleepSettingsActivity;
import org.ojrandom.paiesque.logging.LogViewerActivity;
import org.ojrandom.paiesque.settings.GlobalSettingsActivity;

/**
 * Manages menu actions across activities
 * Centralizes menu handling logic
 */
public class MenuManager {
    private static final String TAG = "MenuManager";

    private final AppCompatActivity activity;
    private MenuActionListener listener;

    public interface MenuActionListener {
        void onOpenSettings();

        void onOpenHelp();

        void onViewLogs();

        void onReportBug();

        void onExportBackup();

        void onImportBackup();

        void onDeleteAllData();

        void onImportCsv();

        void onDeleteHeartRateData();

        void onStartRecording();
    }

    public MenuManager(AppCompatActivity activity) {
        this.activity = activity;
    }

    public void setActionListener(MenuActionListener listener) {
        this.listener = listener;
    }

    /**
     * Handle menu item selection
     *
     * @param item The selected menu item
     * @return true if handled, false otherwise
     */
    public boolean handleMenuAction(MenuItem item) {
        int itemId = item.getItemId();

        if (itemId == R.id.action_heart_info) {
            if (listener != null) {
                listener.onOpenSettings();
            } else {
                // Fallback if no listener
                Intent intent = new Intent(activity, GlobalSettingsActivity.class);
                activity.startActivity(intent);
            }
            return true;
        } else if (itemId == R.id.action_sleep_settings) {
            Intent intent = new Intent(activity, SleepSettingsActivity.class);
            activity.startActivityForResult(intent, MainActivity.REQUEST_SLEEP_SETTINGS);
            return true;
        }

        // Method-specific settings are now handled directly in MainActivity
        // to properly trigger recalculation via the launcher
        // The following items are NOT handled here anymore:
        // - menu_cheng_settings
        // - menu_banister_settings
        // - menu_itrimp_settings
        // - menu_pai_settings
        // - menu_polarized_settings
        // - menu_ewma_acwr_settings

        else if (itemId == R.id.menu_health_connect) {
            Intent intent = new Intent(activity, HealthConnectActivity.class);
            activity.startActivityForResult(intent, MainActivity.REQUEST_HEALTH_CONNECT_MENU);
            return true;
        } else if (itemId == R.id.menu_export_backup) {
            if (listener != null) {
                listener.onExportBackup();
            }
            return true;
        } else if (itemId == R.id.menu_import_backup) {
            if (listener != null) {
                listener.onImportBackup();
            }
            return true;
        } else if (itemId == R.id.menu_import_csv) {
            if (listener != null) {
                listener.onImportCsv();
            }
            return true;
        } else if (itemId == R.id.menu_delete_all) {
            if (listener != null) {
                // Show confirmation dialog before deleting
                showDeleteConfirmation();
            }
            return true;
        } else if (itemId == R.id.menu_help) {
            if (listener != null) {
                listener.onOpenHelp();
            } else {
                Intent intent = new Intent(activity, HelpActivity.class);
                activity.startActivity(intent);
            }
            return true;
        } else if (itemId == R.id.menu_view_logs) {
            if (listener != null) {
                listener.onViewLogs();
            } else {
                Intent intent = new Intent(activity, LogViewerActivity.class);
                activity.startActivity(intent);
            }
            return true;
        } else if (itemId == R.id.menu_delete_heart_rate) {
            if (listener != null) {
                listener.onDeleteHeartRateData();
            }
            return true;
        } else if (itemId == R.id.menu_report_bug) {
            if (listener != null) {
                listener.onReportBug();
            }
            return true;
        } else if (item.getItemId() == R.id.menu_record_activity) {
            if (listener != null) {
                listener.onStartRecording();
            } else {
                // Fallback if no listener
                Intent intent = new Intent(activity, org.ojrandom.paiesque.recording.RecordingActivity.class);
                activity.startActivity(intent);
            }
            return true;
        }

        return false;
    }

    /**
     * Show confirmation dialog before deleting all data
     */
    private void showDeleteConfirmation() {
        new androidx.appcompat.app.AlertDialog.Builder(activity)
                .setTitle("Delete All Data")
                .setMessage("Are you sure you want to delete ALL data? This action cannot be undone.")
                .setPositiveButton("Delete", (dialog, which) -> {
                    if (listener != null) {
                        listener.onDeleteAllData();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}