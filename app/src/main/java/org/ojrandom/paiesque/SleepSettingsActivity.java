package org.ojrandom.paiesque;

import android.os.Bundle;
import android.util.Log;
import android.widget.Button;
import android.widget.TimePicker;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import org.ojrandom.paiesque.data.SleepSettingsManager;

public class SleepSettingsActivity extends AppCompatActivity {

    private static final String TAG = "SleepSettingsActivity";

    private SleepSettingsManager sleepSettingsManager;

    private TimePicker timePickerSleepStart;
    private TimePicker timePickerSleepEnd;
    private Button btnSaveSleepTime;
    private Button btnResetDefault;

    private boolean hasChanges = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_sleep_settings);

        // Initialize the SleepSettingsManager
        sleepSettingsManager = new SleepSettingsManager(getApplicationContext());

        initializeViews();
        loadCurrentSleepTimes();
        setupClickListeners();
    }

    private void initializeViews() {
        timePickerSleepStart = findViewById(R.id.timePickerSleepStart);
        timePickerSleepEnd = findViewById(R.id.timePickerSleepEnd);
        btnSaveSleepTime = findViewById(R.id.btnSaveSleepTime);
        btnResetDefault = findViewById(R.id.btnResetDefault);

        // Debug logging to check if views are found
        Log.d(TAG, "timePickerSleepStart: " + (timePickerSleepStart != null ? "found" : "NULL"));
        Log.d(TAG, "timePickerSleepEnd: " + (timePickerSleepEnd != null ? "found" : "NULL"));
        Log.d(TAG, "btnSaveSleepTime: " + (btnSaveSleepTime != null ? "found" : "NULL"));
        Log.d(TAG, "btnResetDefault: " + (btnResetDefault != null ? "found" : "NULL"));

        // Set 24-hour format for consistency
        if (timePickerSleepStart != null) {
            timePickerSleepStart.setIs24HourView(true);
        }
        if (timePickerSleepEnd != null) {
            timePickerSleepEnd.setIs24HourView(true);
        }

        // Add listeners to track changes
        if (timePickerSleepStart != null) {
            timePickerSleepStart.setOnTimeChangedListener((view, hourOfDay, minute) -> {
                hasChanges = true;
                Log.d(TAG, "Start time changed: " + hourOfDay + ":" + minute);
            });
        }

        if (timePickerSleepEnd != null) {
            timePickerSleepEnd.setOnTimeChangedListener((view, hourOfDay, minute) -> {
                hasChanges = true;
                Log.d(TAG, "End time changed: " + hourOfDay + ":" + minute);
            });
        }
    }

    private void loadCurrentSleepTimes() {
        try {
            // Load saved sleep times using SleepSettingsManager
            int startHour = sleepSettingsManager.getSleepStartHour();
            int startMinute = sleepSettingsManager.getSleepStartMinute();
            int endHour = sleepSettingsManager.getSleepEndHour();
            int endMinute = sleepSettingsManager.getSleepEndMinute();

            Log.d(TAG, "Loading times - Start: " + startHour + ":" + startMinute + ", End: " + endHour + ":" + endMinute);

            // Set time pickers
            if (timePickerSleepStart != null) {
                timePickerSleepStart.setHour(startHour);
                timePickerSleepStart.setMinute(startMinute);
            }
            if (timePickerSleepEnd != null) {
                timePickerSleepEnd.setHour(endHour);
                timePickerSleepEnd.setMinute(endMinute);
            }

            Log.d(TAG, "Times loaded successfully");
        } catch (Exception e) {
            Log.e(TAG, "Error loading sleep times", e);
            // Set defaults on error
            if (timePickerSleepStart != null) {
                timePickerSleepStart.setHour(22);
                timePickerSleepStart.setMinute(0);
            }
            if (timePickerSleepEnd != null) {
                timePickerSleepEnd.setHour(6);
                timePickerSleepEnd.setMinute(0);
            }
        }
    }

    private void setupClickListeners() {
        if (btnSaveSleepTime != null) {
            btnSaveSleepTime.setOnClickListener(v -> saveSleepTimes());
        }
        if (btnResetDefault != null) {
            btnResetDefault.setOnClickListener(v -> resetToDefaultTimes());
        }
    }

    private void saveSleepTimes() {
        if (timePickerSleepStart == null || timePickerSleepEnd == null) {
            Toast.makeText(this, "Error: Time pickers not available", Toast.LENGTH_LONG).show();
            return;
        }

        int startHour = timePickerSleepStart.getHour();
        int startMinute = timePickerSleepStart.getMinute();
        int endHour = timePickerSleepEnd.getHour();
        int endMinute = timePickerSleepEnd.getMinute();

        Log.d(TAG, "Saving times - Start: " + startHour + ":" + startMinute + ", End: " + endHour + ":" + endMinute);

        // Validate sleep times
        if (!isValidSleepTimeConfiguration(startHour, startMinute, endHour, endMinute)) {
            showValidationError(startHour, startMinute, endHour, endMinute);
            return;
        }

        // Save sleep times using SleepSettingsManager
        sleepSettingsManager.setSleepTimes(startHour, startMinute, endHour, endMinute);
        sleepSettingsManager.markSleepSettingsAsChanged();

        hasChanges = false;

        Toast.makeText(this, "Sleep times saved successfully!", Toast.LENGTH_SHORT).show();
        finish(); // Close activity after saving
    }

    private boolean isValidSleepTimeConfiguration(int startHour, int startMinute, int endHour, int endMinute) {
        // Check if times are identical
        if (startHour == endHour && startMinute == endMinute) {
            return false;
        }

        // NEW: Sleep cannot cross midnight - end must be after start
        if (startHour > endHour) {
            return false; // Sleep crosses midnight - not allowed
        }

        // If same hour, check minutes
        if (startHour == endHour && startMinute >= endMinute) {
            return false;
        }

        // Check if sleep window is reasonable (minimum 3 hours)
        int startTotalMinutes = startHour * 60 + startMinute;
        int endTotalMinutes = endHour * 60 + endMinute;
        int durationMinutes = endTotalMinutes - startTotalMinutes;

        return durationMinutes >= 180; // 3 hours minimum
    }

    private void showValidationError(int startHour, int startMinute, int endHour, int endMinute) {
        int startTotalMinutes = startHour * 60 + startMinute;
        int endTotalMinutes = endHour * 60 + endMinute;
        int durationMinutes;

        if (startTotalMinutes > endTotalMinutes) {
            durationMinutes = (24 * 60 - startTotalMinutes) + endTotalMinutes;
        } else {
            durationMinutes = endTotalMinutes - startTotalMinutes;
        }

        if (startHour == endHour && startMinute == endMinute) {
            Toast.makeText(this, "Sleep start and end times cannot be the same", Toast.LENGTH_LONG).show();
        } else if (startHour > endHour || (startHour == endHour && startMinute >= endMinute)) {
            Toast.makeText(this,
                    "Sleep cannot cross midnight with current RHR calculation system. " +
                            "Please set sleep period within the same day.", Toast.LENGTH_LONG).show();
        } else if (durationMinutes < 180) {
            Toast.makeText(this,
                    "Sleep window must be at least 3 hours (currently " +
                            formatDuration(durationMinutes) + ")", Toast.LENGTH_LONG).show();
        }
    }

    private String formatDuration(int totalMinutes) {
        int hours = totalMinutes / 60;
        int minutes = totalMinutes % 60;

        if (minutes == 0) {
            return hours + " hours";
        } else {
            return hours + " hours " + minutes + " minutes";
        }
    }

    private void resetToDefaultTimes() {
        // Set to default times: 12 AM - 6 AM
        if (timePickerSleepStart != null) {
            timePickerSleepStart.setHour(0);  // Changed from 22 to 0
            timePickerSleepStart.setMinute(0);
        }
        if (timePickerSleepEnd != null) {
            timePickerSleepEnd.setHour(6);
            timePickerSleepEnd.setMinute(0);
        }

        hasChanges = true;
        Toast.makeText(this, "Reset to default sleep times", Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onPause() {
        super.onPause();
        // Removed auto-save to prevent infinite loop
    }
}