package org.ojrandom.paiesque.ui;

import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.view.MenuItem;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import org.ojrandom.paiesque.HelpActivity;
import org.ojrandom.paiesque.logging.LogViewerActivity;
import org.ojrandom.paiesque.R;
import org.ojrandom.paiesque.SettingsActivity;
import org.ojrandom.paiesque.SleepSettingsActivity;

public class MenuManager {
    private final AppCompatActivity activity;
    private MenuActionListener actionListener;

    public MenuManager(AppCompatActivity activity) {
        this.activity = activity;
    }

    public void setActionListener(MenuActionListener actionListener) {
        this.actionListener = actionListener;
    }

    public boolean handleMenuAction(MenuItem item) {
        int itemId = item.getItemId();

        if (itemId == R.id.action_heart_info) {
            actionListener.onOpenSettings();
            return true;
        }
        else if (itemId == R.id.menu_export_backup) {
            actionListener.onExportBackup();
            return true;
        }
        else if (itemId == R.id.menu_import_backup) {
            actionListener.onImportBackup();
            return true;
        }
        else if (itemId == R.id.menu_delete_all) {
            actionListener.onDeleteAllData();
            return true;
        }
        else if (itemId == R.id.menu_help) {
            actionListener.onOpenHelp();
            return true;
        }
        else if (itemId == R.id.menu_view_logs) {
            actionListener.onViewLogs();
            return true;
        }
        else if (itemId == R.id.menu_report_bug) {
            actionListener.onReportBug();
            return true;
        }

        return false;
    }

    private void showDeleteConfirmation() {
        new AlertDialog.Builder(activity)
                .setTitle(R.string.menu_delete_all_data)
                .setMessage(R.string.menu_delete_confirmation)
                .setPositiveButton(R.string.menu_delete, (dialog, which) -> {
                    if (actionListener != null) actionListener.onDeleteAllData();
                })
                .setNegativeButton(R.string.menu_cancel, null)
                .show();
    }

    public interface MenuActionListener {
        void onOpenSettings();
        void onExportBackup();
        void onImportBackup();
        void onDeleteAllData();
        void onDeviceSelected(String device);
        void onBatchProgress(int currentBatch, int totalBatches, String batchType);
        void onOpenHelp();
        void onViewLogs();
        void onReportBug();
    }
}