package org.ojrandom.paiesque.ui;

import android.app.Dialog;
import android.app.TimePickerDialog;
import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;

import com.google.android.material.datepicker.MaterialDatePicker;

import org.ojrandom.paiesque.R;
import org.ojrandom.paiesque.data.models.DeviceInfo;
import org.ojrandom.paiesque.managers.DataManager;
import org.ojrandom.paiesque.logging.AppLogger;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class DeleteHeartRateDialog extends DialogFragment {
    private static final String TAG = "DeleteHeartRateDialog";

    private Spinner spinnerDevice;
    private Button btnStartTime;
    private Button btnEndTime;
    private TextView tvCountPreview;
    private ProgressBar progressCount;

    private DataManager dataManager;
    private List<DeviceInfo> devices = new ArrayList<>();
    private ArrayAdapter<String> deviceAdapter;

    private Calendar startCalendar = Calendar.getInstance();
    private Calendar endCalendar = Calendar.getInstance();
    private final SimpleDateFormat dateTimeFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US);

    private ExecutorService executor = Executors.newSingleThreadExecutor();
    private volatile boolean isQueryRunning = false;

    private DeleteListener listener;

    public interface DeleteListener {
        void onDeleteConfirmed(int deviceId, long startTimestamp, long endTimestamp);
    }

    public static DeleteHeartRateDialog newInstance() {
        return new DeleteHeartRateDialog();
    }

    @Override
    public void onAttach(@NonNull Context context) {
        super.onAttach(context);
        try {
            listener = (DeleteListener) context;
        } catch (ClassCastException e) {
            throw new ClassCastException(context + " must implement DeleteListener");
        }
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        dataManager = DataManager.getInstance(requireContext());

        View view = getLayoutInflater().inflate(R.layout.dialog_delete_heart_rate, null);
        initViews(view);
        loadDevices();

        // Set default times (start = today 00:00, end = now)
        startCalendar.set(Calendar.HOUR_OF_DAY, 0);
        startCalendar.set(Calendar.MINUTE, 0);
        startCalendar.set(Calendar.SECOND, 0);
        endCalendar = Calendar.getInstance();
        updateTimeButtons();

        AlertDialog.Builder builder = new AlertDialog.Builder(requireActivity());
        builder.setTitle("Delete Heart Rate Data");
        builder.setView(view);
        builder.setPositiveButton("Delete", null); // Set later after validation
        builder.setNegativeButton("Cancel", (dialog, which) -> dismiss());

        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(dialogInterface -> {
            Button deleteButton = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            deleteButton.setEnabled(false);
            deleteButton.setOnClickListener(v -> {
                int deviceId = getSelectedDeviceId();
                if (deviceId == -1) {
                    Toast.makeText(getContext(), "Please select a device", Toast.LENGTH_SHORT).show();
                    return;
                }
                if (startCalendar.getTimeInMillis() >= endCalendar.getTimeInMillis()) {
                    Toast.makeText(getContext(), "End time must be after start time", Toast.LENGTH_SHORT).show();
                    return;
                }
                listener.onDeleteConfirmed(deviceId,
                        startCalendar.getTimeInMillis() / 1000,
                        endCalendar.getTimeInMillis() / 1000);
                dismiss();
            });
        });

        return dialog;
    }

    private void initViews(View view) {
        spinnerDevice = view.findViewById(R.id.spinner_device);
        btnStartTime = view.findViewById(R.id.btn_start_time);
        btnEndTime = view.findViewById(R.id.btn_end_time);
        tvCountPreview = view.findViewById(R.id.tv_count_preview);
        progressCount = view.findViewById(R.id.progress_count);

        deviceAdapter = new ArrayAdapter<>(requireContext(),
                android.R.layout.simple_spinner_item, new ArrayList<>());
        deviceAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerDevice.setAdapter(deviceAdapter);

        spinnerDevice.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                updateCountPreview();
            }

            @Override
            public void onNothingSelected(android.widget.AdapterView<?> parent) {}
        });

        btnStartTime.setOnClickListener(v -> showDateTimePicker(true));
        btnEndTime.setOnClickListener(v -> showDateTimePicker(false));
    }

    private void loadDevices() {
        devices = dataManager.getPaiesqueDBManager().getDevicesFromPaiesqueDb();
        List<String> deviceNames = new ArrayList<>();

        for (DeviceInfo device : devices) {
            deviceNames.add(device.getDisplayName());
        }

        if (deviceNames.isEmpty()) {
            deviceNames.add("No devices available");
            spinnerDevice.setEnabled(false);
        }

        deviceAdapter.clear();
        deviceAdapter.addAll(deviceNames);
        deviceAdapter.notifyDataSetChanged();
    }

    private void showDateTimePicker(boolean isStart) {
        Calendar current = isStart ? startCalendar : endCalendar;

        MaterialDatePicker<Long> datePicker = MaterialDatePicker.Builder.datePicker()
                .setTitleText(isStart ? "Select Start Date" : "Select End Date")
                .setSelection(current.getTimeInMillis())
                .build();

        datePicker.addOnPositiveButtonClickListener(selection -> {
            Calendar selectedDate = Calendar.getInstance();
            selectedDate.setTimeInMillis(selection);

            Calendar tempCalendar = (Calendar) current.clone();
            tempCalendar.set(Calendar.YEAR, selectedDate.get(Calendar.YEAR));
            tempCalendar.set(Calendar.MONTH, selectedDate.get(Calendar.MONTH));
            tempCalendar.set(Calendar.DAY_OF_MONTH, selectedDate.get(Calendar.DAY_OF_MONTH));

            TimePickerDialog timePicker = new TimePickerDialog(
                    requireContext(),
                    (view, hourOfDay, minute) -> {
                        tempCalendar.set(Calendar.HOUR_OF_DAY, hourOfDay);
                        tempCalendar.set(Calendar.MINUTE, minute);
                        tempCalendar.set(Calendar.SECOND, 0);

                        if (isStart) {
                            startCalendar = tempCalendar;
                        } else {
                            endCalendar = tempCalendar;
                        }

                        updateTimeButtons();
                        updateCountPreview();
                    },
                    current.get(Calendar.HOUR_OF_DAY),
                    current.get(Calendar.MINUTE),
                    true);

            timePicker.show();
        });

        datePicker.show(getParentFragmentManager(), "date_picker");
    }

    private void updateTimeButtons() {
        btnStartTime.setText("Start: " + dateTimeFormat.format(startCalendar.getTime()));
        btnEndTime.setText("End: " + dateTimeFormat.format(endCalendar.getTime()));
    }

    private int getSelectedDeviceId() {
        int position = spinnerDevice.getSelectedItemPosition();
        if (position >= 0 && position < devices.size()) {
            return (int) devices.get(position).getId();
        }
        return -1;
    }

    private void updateCountPreview() {
        int deviceId = getSelectedDeviceId();
        if (deviceId == -1) {
            tvCountPreview.setText("Select a device");
            updateDeleteButton(false);
            return;
        }

        if (startCalendar.getTimeInMillis() >= endCalendar.getTimeInMillis()) {
            tvCountPreview.setText("End time must be after start time");
            updateDeleteButton(false);
            return;
        }

        if (isQueryRunning) {
            return;
        }

        isQueryRunning = true;
        progressCount.setVisibility(View.VISIBLE);
        tvCountPreview.setText("Counting samples...");

        final long startSeconds = startCalendar.getTimeInMillis() / 1000;
        final long endSeconds = endCalendar.getTimeInMillis() / 1000;

        executor.execute(() -> {
            try {
                int count = dataManager.countHeartRateSamples(deviceId, startSeconds, endSeconds);
                requireActivity().runOnUiThread(() -> {
                    progressCount.setVisibility(View.GONE);
                    if (count > 0) {
                        tvCountPreview.setText(count + " heart rate samples will be deleted");
                        updateDeleteButton(true);
                    } else {
                        tvCountPreview.setText("No heart rate samples in selected range");
                        updateDeleteButton(false);
                    }
                    isQueryRunning = false;
                });
            } catch (Exception e) {
                AppLogger.e(TAG, "Error counting samples", e);
                requireActivity().runOnUiThread(() -> {
                    progressCount.setVisibility(View.GONE);
                    tvCountPreview.setText("Error counting samples");
                    updateDeleteButton(false);
                    isQueryRunning = false;
                });
            }
        });
    }

    private void updateDeleteButton(boolean enabled) {
        AlertDialog dialog = (AlertDialog) getDialog();
        if (dialog != null) {
            Button deleteButton = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            if (deleteButton != null) {
                deleteButton.setEnabled(enabled);
            }
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (executor != null && !executor.isShutdown()) {
            executor.shutdown();
        }
    }
}