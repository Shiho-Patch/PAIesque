package org.ojrandom.paiesque.ui;

import android.app.AlertDialog;
import android.content.Intent;
import android.view.MenuItem;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import org.ojrandom.paiesque.HelpActivity;
import org.ojrandom.paiesque.R;
import org.ojrandom.paiesque.SettingsActivity;
import org.ojrandom.paiesque.SleepSettingsActivity;

import java.util.ArrayList;
import java.util.List;

public class MenuManager {
    private final AppCompatActivity activity;
    private MenuActionListener actionListener;

    public MenuManager(AppCompatActivity activity) {
        this.activity = activity;
    }

    public void setActionListener(MenuActionListener actionListener) {
        this.actionListener = actionListener;
    }

    public boolean handleMenuAction(MenuItem item, String currentDevice, List<String> deviceNames) {
        int id = item.getItemId();

        if (id == R.id.menu_select_database) {
            if (actionListener != null) actionListener.onSelectDatabase();
            return true;
        } else if (id == R.id.menu_reload_database) {
            if (actionListener != null) actionListener.onReloadDatabase();
            return true;
        } else if (id == R.id.menu_export_backup) {
            if (actionListener != null) actionListener.onExportBackup();
            return true;
        } else if (id == R.id.menu_import_backup) {
            if (actionListener != null) actionListener.onImportBackup();
            return true;
        } else if (id == R.id.menu_delete_all) {
            showDeleteConfirmation();
            return true;
        } else if (id == R.id.menu_help) {
            openHelp();
            return true;
        } else if (id == R.id.menu_select_device) {
            showDeviceSelectionDialog(deviceNames, currentDevice);
            return true;
        } else if (id == R.id.action_heart_info) {
            // Show heart settings options dialog
            showHeartSettingsDialog();
            return true;
        }
        return false;
    }

    private void showHeartSettingsDialog() {
        String[] options = {
                activity.getString(R.string.menu_heart_rate_zones),
                activity.getString(R.string.menu_sleep_time_rhr)
        };

        AlertDialog.Builder builder = new AlertDialog.Builder(activity);
        builder.setTitle(R.string.menu_heart_settings);
        builder.setItems(options, (dialog, which) -> {
            if (which == 0) {
                openSettings();
            } else if (which == 1) {
                openSleepSettings();
            }
        });
        builder.setNegativeButton(R.string.menu_cancel, null);
        builder.show();
    }

    public void showDeviceSelectionDialog(List<String> deviceNames, String currentDevice) {
        if (deviceNames == null || deviceNames.isEmpty()) {
            Toast.makeText(activity, R.string.menu_no_devices_found, Toast.LENGTH_SHORT).show();
            return;
        }

        List<String> dialogItems = new ArrayList<>(deviceNames);
        boolean showMergedOption = deviceNames.size() > 1;

        if (showMergedOption) {
            dialogItems.add(activity.getString(R.string.menu_merged_data_all_devices));
        }

        int checkedItem = -1;
        if (currentDevice != null) {
            if (currentDevice.equals("MERGED_ALL")) {
                checkedItem = dialogItems.size() - 1;
            } else {
                checkedItem = deviceNames.indexOf(currentDevice);
            }
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(activity);
        builder.setTitle(R.string.menu_select_device);
        builder.setSingleChoiceItems(dialogItems.toArray(new String[0]), checkedItem, (dialog, which) -> {
            String selectedDevice;
            if (showMergedOption && which == dialogItems.size() - 1) {
                selectedDevice = "MERGED_ALL";
            } else if (which >= 0 && which < deviceNames.size()) {
                selectedDevice = deviceNames.get(which);
            } else {
                return;
            }

            if (actionListener != null) {
                actionListener.onDeviceSelected(selectedDevice);
            }
            dialog.dismiss();
        });
        builder.setNegativeButton(R.string.menu_cancel, null);
        builder.show();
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

    private void openHelp() {
        Intent intent = new Intent(activity, HelpActivity.class);
        activity.startActivity(intent);
    }

    private void openSettings() {
        Intent intent = new Intent(activity, SettingsActivity.class);
        activity.startActivity(intent);
    }

    private void openSleepSettings() {
        Intent intent = new Intent(activity, SleepSettingsActivity.class);
        activity.startActivity(intent);
    }

    public interface MenuActionListener {
        void onSelectDatabase();
        void onReloadDatabase();
        void onDeleteAllData();
        void onDeviceSelected(String device);
        void onExportBackup();
        void onImportBackup();
    }
}