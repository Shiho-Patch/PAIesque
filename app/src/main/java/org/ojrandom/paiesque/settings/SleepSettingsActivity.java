package org.ojrandom.paiesque.settings;

import android.os.Bundle;
import android.util.TypedValue;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.TimePicker;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;

import org.ojrandom.paiesque.PaiesqueApplication;
import org.ojrandom.paiesque.R;
import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.data.repositories.SettingsRepository;
import org.ojrandom.paiesque.logging.AppLogger;

public class SleepSettingsActivity extends AppCompatActivity {
    private static final String TAG = "SleepSettingsActivity";

    private SettingsRepository settingsRepository;
    private TimePicker timePickerStart;
    private TimePicker timePickerEnd;
    private Button buttonSave;
    private Button buttonReset;

    // NEW: Recovery data source UI elements
    private RadioGroup radioGroupRecoverySource;
    private RadioButton rbSameAsTraining;
    private RadioButton rbAlwaysAll;

    // Expandable sections
    private LinearLayout headerWhy;
    private LinearLayout contentWhy;
    private TextView tvExpandIndicatorWhy;

    private LinearLayout headerRhr;
    private LinearLayout contentRhr;
    private TextView tvExpandIndicatorRhr;

    private LinearLayout headerHrv;
    private LinearLayout contentHrv;
    private TextView tvExpandIndicatorHrv;

    private LinearLayout headerInterpretation;
    private LinearLayout contentInterpretation;
    private TextView tvExpandIndicatorInterpret;

    private LinearLayout headerEvidence;
    private LinearLayout contentEvidence;
    private TextView tvExpandIndicatorEvidence;

    // --- real-time feedback views ---
    private TextView tvSleepDuration;
    private TextView tvWarningMessage;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_sleep_settings);

        PaiesqueApplication app = (PaiesqueApplication) getApplication();
        settingsRepository = new SettingsRepository(app.getDataManager().getSettingsManager());

        initializeViews();
        loadCurrentSettings();
        setupClickListeners();
        setupExpandableSections();
        setupBackPressedHandler();

        // show initial feedback
        updateWindowFeedback();
    }

    private void initializeViews() {
        timePickerStart = findViewById(R.id.timePickerSleepStart);
        timePickerEnd = findViewById(R.id.timePickerSleepEnd);
        buttonSave = findViewById(R.id.btnSaveSleepTime);
        buttonReset = findViewById(R.id.btnResetDefault);

        // NEW: Recovery data source views
        radioGroupRecoverySource = findViewById(R.id.radio_group_recovery_source);
        rbSameAsTraining = findViewById(R.id.rb_same_as_training);
        rbAlwaysAll = findViewById(R.id.rb_always_all);

        // Set 24-hour format
        timePickerStart.setIs24HourView(true);
        timePickerEnd.setIs24HourView(true);

        // --- feedback views ---
        tvSleepDuration = findViewById(R.id.tv_sleep_duration);
        tvWarningMessage = findViewById(R.id.tv_warning_message);

        // Initialize expandable sections
        headerWhy = findViewById(R.id.header_why);
        contentWhy = findViewById(R.id.content_why);
        tvExpandIndicatorWhy = findViewById(R.id.tv_expand_indicator_why);

        headerRhr = findViewById(R.id.header_rhr);
        contentRhr = findViewById(R.id.content_rhr);
        tvExpandIndicatorRhr = findViewById(R.id.tv_expand_indicator_rhr);

        headerHrv = findViewById(R.id.header_hrv);
        contentHrv = findViewById(R.id.content_hrv);
        tvExpandIndicatorHrv = findViewById(R.id.tv_expand_indicator_hrv);

        headerInterpretation = findViewById(R.id.header_interpretation);
        contentInterpretation = findViewById(R.id.content_interpretation);
        tvExpandIndicatorInterpret = findViewById(R.id.tv_expand_indicator_interpret);

        headerEvidence = findViewById(R.id.header_evidence);
        contentEvidence = findViewById(R.id.content_evidence);
        tvExpandIndicatorEvidence = findViewById(R.id.tv_expand_indicator_evidence);
    }

    private void loadCurrentSettings() {
        // Load current sleep settings from repository
        SettingsRepository.SleepSettings sleepSettings = settingsRepository.getSleepSettings();

        int startHour = sleepSettings.getStartHour();
        int startMinute = sleepSettings.getStartMinute();
        int endHour = sleepSettings.getEndHour();
        int endMinute = sleepSettings.getEndMinute();

        AppLogger.d(TAG, "Loaded sleep settings - Start: " + startHour + ":" + startMinute +
                ", End: " + endHour + ":" + endMinute);

        // Set time pickers to current values
        timePickerStart.setHour(startHour);
        timePickerStart.setMinute(startMinute);
        timePickerEnd.setHour(endHour);
        timePickerEnd.setMinute(endMinute);

        // NEW: Load recovery data source setting
        String recoverySource = settingsRepository.getRecoveryDataSource();
        if (AppConstants.RecoveryDataSource.ALWAYS_ALL.equals(recoverySource)) {
            rbAlwaysAll.setChecked(true);
        } else {
            rbSameAsTraining.setChecked(true);
        }
        AppLogger.d(TAG, "Loaded recovery data source: " + recoverySource);
    }

    private void setupClickListeners() {
        buttonSave.setOnClickListener(v -> saveSettings());
        buttonReset.setOnClickListener(v -> resetToDefault());

        // ---- real-time validation hooks ----
        timePickerStart.setOnTimeChangedListener((view, hourOfDay, minute) -> updateWindowFeedback());
        timePickerEnd.setOnTimeChangedListener((view, hourOfDay, minute) -> updateWindowFeedback());
    }

    private void setupExpandableSections() {
        // Why Sleep Window Matters section
        headerWhy.setOnClickListener(v -> {
            boolean isVisible = contentWhy.getVisibility() == View.VISIBLE;
            if (isVisible) {
                contentWhy.setVisibility(View.GONE);
                tvExpandIndicatorWhy.setText("▼");
            } else {
                contentWhy.setVisibility(View.VISIBLE);
                tvExpandIndicatorWhy.setText("▲");
            }
        });

        // RHR section
        headerRhr.setOnClickListener(v -> {
            boolean isVisible = contentRhr.getVisibility() == View.VISIBLE;
            if (isVisible) {
                contentRhr.setVisibility(View.GONE);
                tvExpandIndicatorRhr.setText("▼");
            } else {
                contentRhr.setVisibility(View.VISIBLE);
                tvExpandIndicatorRhr.setText("▲");
            }
        });

        // HRV section
        headerHrv.setOnClickListener(v -> {
            boolean isVisible = contentHrv.getVisibility() == View.VISIBLE;
            if (isVisible) {
                contentHrv.setVisibility(View.GONE);
                tvExpandIndicatorHrv.setText("▼");
            } else {
                contentHrv.setVisibility(View.VISIBLE);
                tvExpandIndicatorHrv.setText("▲");
            }
        });

        // Interpretation section
        headerInterpretation.setOnClickListener(v -> {
            boolean isVisible = contentInterpretation.getVisibility() == View.VISIBLE;
            if (isVisible) {
                contentInterpretation.setVisibility(View.GONE);
                tvExpandIndicatorInterpret.setText("▼");
            } else {
                contentInterpretation.setVisibility(View.VISIBLE);
                tvExpandIndicatorInterpret.setText("▲");
            }
        });

        // Evidence section
        headerEvidence.setOnClickListener(v -> {
            boolean isVisible = contentEvidence.getVisibility() == View.VISIBLE;
            if (isVisible) {
                contentEvidence.setVisibility(View.GONE);
                tvExpandIndicatorEvidence.setText("▼");
            } else {
                contentEvidence.setVisibility(View.VISIBLE);
                tvExpandIndicatorEvidence.setText("▲");
            }
        });
    }

    private void setupBackPressedHandler() {
        // Modern replacement for onBackPressed()
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                // Show message that changes won't be saved
                Toast.makeText(SleepSettingsActivity.this, "Sleep settings not saved", Toast.LENGTH_SHORT).show();
                setResult(RESULT_CANCELED);
                finish();
            }
        });
    }

    // ----------------------------------------------------------------
    //  Helper: returns a hard‑coded error string, or null if valid
    // ----------------------------------------------------------------
    private String getSleepWindowErrorMessage(int startHour, int startMinute,
                                              int endHour, int endMinute) {
        int start = startHour * 60 + startMinute;
        int end   = endHour * 60 + endMinute;

        // 1. Cross‑midnight / end not after start
        if (end <= start) {
            return "Overnight windows are not supported – " +
                    "choose a window that falls entirely within one calendar day (e.g., 00:00 – 06:00).";
        }

        // 2. Minimum duration 3 hours
        int durationMinutes = end - start;
        if (durationMinutes < 180) {
            int h = durationMinutes / 60;
            int m = durationMinutes % 60;
            return "Sleep window must be at least 3 hours. Current: " + h + " h " + m + " min.";
        }

        return null; // valid
    }

    // ----------------------------------------------------------------
    //  Updates the duration label and the warning text after each change
    //  Colors are derived from the theme (no hard‑coded hex values).
    // ----------------------------------------------------------------
    private void updateWindowFeedback() {
        int startH = timePickerStart.getHour();
        int startM = timePickerStart.getMinute();
        int endH   = timePickerEnd.getHour();
        int endM   = timePickerEnd.getMinute();

        int startMin = startH * 60 + startM;
        int endMin   = endH * 60 + endM;
        int durMin   = Math.max(0, endMin - startMin);

        int durH = durMin / 60;
        int durM = durMin % 60;
        tvSleepDuration.setText(String.format("Window: %d h %d min", durH, durM));

        String error = getSleepWindowErrorMessage(startH, startM, endH, endM);

        // Resolve theme colours – no hard‑coded colour values
        TypedValue errorColor = new TypedValue();
        getTheme().resolveAttribute(com.google.android.material.R.attr.colorError, errorColor, true);

        TypedValue onSurfaceColor = new TypedValue();
        getTheme().resolveAttribute(com.google.android.material.R.attr.colorOnSurface, onSurfaceColor, true);

        if (error != null) {
            tvWarningMessage.setText(error);
            tvWarningMessage.setVisibility(View.VISIBLE);
            tvSleepDuration.setTextColor(errorColor.data);
        } else {
            tvWarningMessage.setVisibility(View.GONE);
            tvSleepDuration.setTextColor(onSurfaceColor.data);
        }
    }

    // ----------------------------------------------------------------
    //  Original isValidSleepTime now delegates to the new helper
    // ----------------------------------------------------------------
    private boolean isValidSleepTime(int startHour, int startMinute, int endHour, int endMinute) {
        return getSleepWindowErrorMessage(startHour, startMinute, endHour, endMinute) == null;
    }

    private void saveSettings() {
        try {
            int startHour = timePickerStart.getHour();
            int startMinute = timePickerStart.getMinute();
            int endHour = timePickerEnd.getHour();
            int endMinute = timePickerEnd.getMinute();

            AppLogger.d(TAG, "Saving sleep settings - Start: " + startHour + ":" + startMinute +
                    ", End: " + endHour + ":" + endMinute);

            // Validate times
            if (!isValidSleepTime(startHour, startMinute, endHour, endMinute)) {
                Toast.makeText(this, "Invalid sleep times. Please check your inputs.", Toast.LENGTH_LONG).show();
                return;
            }

            // Save sleep times to repository
            SettingsRepository.SleepSettings sleepSettings = new SettingsRepository.SleepSettings(
                    startHour, startMinute, endHour, endMinute
            );
            settingsRepository.saveSleepSettings(sleepSettings);

            // NEW: Save recovery data source
            String recoverySource = rbAlwaysAll.isChecked() ?
                    AppConstants.RecoveryDataSource.ALWAYS_ALL :
                    AppConstants.RecoveryDataSource.SAME_AS_TRAINING;
            settingsRepository.setRecoveryDataSource(recoverySource);

            Toast.makeText(this, "Sleep settings saved successfully", Toast.LENGTH_SHORT).show();

            // Set result and finish
            setResult(RESULT_OK);
            finish();

        } catch (Exception e) {
            AppLogger.e(TAG, "Error saving sleep settings", e);
            Toast.makeText(this, "Error saving sleep settings", Toast.LENGTH_SHORT).show();
        }
    }

    private void resetToDefault() {
        timePickerStart.setHour(0);
        timePickerStart.setMinute(0);
        timePickerEnd.setHour(6);
        timePickerEnd.setMinute(0);

        // NEW: Also reset recovery data source to default (Always All Devices)
        rbAlwaysAll.setChecked(true);

        Toast.makeText(this, "Reset to default sleep times", Toast.LENGTH_SHORT).show();
        updateWindowFeedback();
    }
}