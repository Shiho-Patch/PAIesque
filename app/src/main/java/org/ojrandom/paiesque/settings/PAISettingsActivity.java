package org.ojrandom.paiesque.settings;

import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;

import com.google.android.material.slider.Slider;

import org.ojrandom.paiesque.PaiesqueApplication;
import org.ojrandom.paiesque.R;
import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.managers.DataManager;
import org.ojrandom.paiesque.managers.SettingsManager;
import org.ojrandom.paiesque.logging.AppLogger;

import java.text.DecimalFormat;

public class PAISettingsActivity extends AppCompatActivity {

    private static final String TAG = "PAISettingsActivity";

    private SettingsManager settingsManager;
    private DataManager dataManager;

    // UI Elements
    private RadioGroup radioGroupMethod;
    private RadioButton radioLtTrimp;
    private RadioButton radioBanister;
    private RadioButton radioItrimp;
    private Slider calibrationSlider;
    private TextView tvCalibrationValue;
    private TextView tvCalibrationRange;
    private Button btnUseDefaults;
    private Button btnSave;

    // Threshold selector UI elements
    private RadioGroup radioGroupThreshold;
    private RadioButton radioThresholdHrrest;
    private RadioButton radioThresholdHrmax50;
    private RadioButton radioThresholdHrr50;
    private TextView tvThresholdValue;
    private TextView tvThresholdNote;

    // Expandable sections
    private LinearLayout headerWhyFormula;
    private LinearLayout contentWhyFormula;
    private TextView tvExpandIndicatorWhy;

    private LinearLayout headerComparison;
    private LinearLayout contentComparison;
    private TextView tvExpandIndicatorComp;

    private LinearLayout headerReferences;
    private LinearLayout contentReferences;
    private TextView tvExpandIndicatorRef;


    private LinearLayout headerPaiBehavior;
    private LinearLayout contentPaiBehavior;
    private TextView tvExpandIndicatorBehavior;

    private LinearLayout headerPaiTarget;
    private LinearLayout contentPaiTarget;
    private TextView tvExpandIndicatorTarget;

    private LinearLayout headerIntensity;
    private LinearLayout contentIntensity;
    private TextView tvExpandIndicatorIntensity;

    // Formatters - 2 decimal places
    private final DecimalFormat df2 = new DecimalFormat("#0.00");

    // Calibration range from AppConstants
    private static final float CALIBRATION_MIN = (float) AppConstants.ScientificRanges.PAI_CALIBRATION_MIN;
    private static final float CALIBRATION_MAX = (float) AppConstants.ScientificRanges.PAI_CALIBRATION_MAX;

    // Logarithmic scaling constants
    private static final double LOG_MIN = Math.log(CALIBRATION_MIN);
    private static final double LOG_MAX = Math.log(CALIBRATION_MAX);

    // Default values for each method from AppConstants
    private static final float DEFAULT_LT_TRIMP = (float) AppConstants.ScientificRanges.PAI_CALIBRATION_LTTRIMP_DEFAULT;
    private static final float DEFAULT_BANISTER = (float) AppConstants.ScientificRanges.PAI_CALIBRATION_BANISTER_DEFAULT;
    private static final float DEFAULT_ITRIMP = (float) AppConstants.ScientificRanges.PAI_CALIBRATION_ITRIMP_DEFAULT;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        setContentView(R.layout.activity_pai_settings);

        // Set up toolbar
        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setTitle("PAI Settings");
        }

        // Initialize managers with null checks
        PaiesqueApplication app = (PaiesqueApplication) getApplication();
        if (app != null) {
            dataManager = app.getDataManager();
            if (dataManager != null) {
                settingsManager = dataManager.getSettingsManager();
            }
        }

        // Failsafe: If managers are null, create fallback
        if (settingsManager == null) {
            AppLogger.e(TAG, "SettingsManager is null, cannot proceed");
            Toast.makeText(this, "Error initializing settings", Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        initViews();
        setupExpandableSections();

        // Set up listeners BEFORE loading settings
        setupListeners();

        // Load saved settings - default to Banister
        loadSavedSettings();
    }

    private void initViews() {
        try {
            radioGroupMethod = findViewById(R.id.radio_group_method);
            radioLtTrimp = findViewById(R.id.radio_lt_trimp);
            radioBanister = findViewById(R.id.radio_banister);
            radioItrimp = findViewById(R.id.radio_itrimp);
            calibrationSlider = findViewById(R.id.calibration_slider);
            tvCalibrationValue = findViewById(R.id.tv_calibration_value);
            tvCalibrationRange = findViewById(R.id.tv_calibration_range);
            btnUseDefaults = findViewById(R.id.btn_use_defaults);
            btnSave = findViewById(R.id.btn_save);

            // Threshold selector
            radioGroupThreshold = findViewById(R.id.radio_group_threshold);
            radioThresholdHrrest = findViewById(R.id.radio_threshold_hrrest);
            radioThresholdHrmax50 = findViewById(R.id.radio_threshold_hrmax_50);
            radioThresholdHrr50 = findViewById(R.id.radio_threshold_hrr_50);
            tvThresholdValue = findViewById(R.id.tv_threshold_value);
            tvThresholdNote = findViewById(R.id.tv_threshold_note);

            // Expandable sections
            headerWhyFormula = findViewById(R.id.header_why_formula);
            contentWhyFormula = findViewById(R.id.content_why_formula);
            tvExpandIndicatorWhy = findViewById(R.id.tv_expand_indicator_why);

            headerComparison = findViewById(R.id.header_comparison);
            contentComparison = findViewById(R.id.content_comparison);
            tvExpandIndicatorComp = findViewById(R.id.tv_expand_indicator_comp);

            headerReferences = findViewById(R.id.header_references);
            contentReferences = findViewById(R.id.content_references);
            tvExpandIndicatorRef = findViewById(R.id.tv_expand_indicator_ref);


            headerPaiBehavior = findViewById(R.id.header_pai_behavior);
            contentPaiBehavior = findViewById(R.id.content_pai_behavior);
            tvExpandIndicatorBehavior = findViewById(R.id.tv_expand_indicator_behavior);

            headerPaiTarget = findViewById(R.id.header_pai_target);
            contentPaiTarget = findViewById(R.id.content_pai_target);
            tvExpandIndicatorTarget = findViewById(R.id.tv_expand_indicator_target);

            headerIntensity = findViewById(R.id.header_intensity);
            contentIntensity = findViewById(R.id.content_intensity);
            tvExpandIndicatorIntensity = findViewById(R.id.tv_expand_indicator_intensity);


            // Set up logarithmic slider
            calibrationSlider.setValueFrom((float) LOG_MIN);
            calibrationSlider.setValueTo((float) LOG_MAX);
            calibrationSlider.setStepSize(0.0f); // Critical for logarithmic scale

            // Custom label formatter that converts log back to linear
            calibrationSlider.setLabelFormatter(value -> {
                double linearValue = Math.exp(value);
                return df2.format(linearValue);
            });

            // Set range display
            tvCalibrationRange.setText(String.format("Range: %.1f - %.1f (logarithmic)",
                    CALIBRATION_MIN, CALIBRATION_MAX));

        } catch (Exception e) {
            AppLogger.e(TAG, "Error initializing views", e);
            Toast.makeText(this, "Error loading settings UI", Toast.LENGTH_SHORT).show();
            finish();
        }
    }

    /**
     * Load saved settings - default to Banister
     */
    private void loadSavedSettings() {
        try {
            // Get the saved PAI method
            String savedMethod = settingsManager.getPaiMethod();

            // Set the correct radio button based on saved method
            if (savedMethod != null) {
                if (AppConstants.PaiMethods.BANISTER.equals(savedMethod)) {
                    radioBanister.setChecked(true);
                    float calibration = (float) settingsManager.getPaiCalibrationBanister();
                    setCalibrationValue(calibration);
                    AppLogger.d(TAG, "Loaded Banister PAI settings: " + calibration);
                } else if (AppConstants.PaiMethods.ITRIMP.equals(savedMethod)) {
                    radioItrimp.setChecked(true);
                    float calibration = (float) settingsManager.getPaiCalibrationItrimp();
                    setCalibrationValue(calibration);
                    AppLogger.d(TAG, "Loaded iTRIMP PAI settings: " + calibration);
                } else if (AppConstants.PaiMethods.LT_TRIMP.equals(savedMethod)) {
                    radioLtTrimp.setChecked(true);
                    float calibration = (float) settingsManager.getPaiCalibrationLtTrimp();
                    setCalibrationValue(calibration);
                    AppLogger.d(TAG, "Loaded LT-TRIMP PAI settings: " + calibration);
                } else {
                    // Unknown method - default to Banister
                    AppLogger.w(TAG, "Unknown saved method: " + savedMethod + ", defaulting to Banister");
                    radioBanister.setChecked(true);
                    setCalibrationValue(DEFAULT_BANISTER);
                }
            } else {
                // No saved method - first time user, default to Banister
                AppLogger.d(TAG, "No saved method found, defaulting to Banister");
                radioBanister.setChecked(true);
                setCalibrationValue(DEFAULT_BANISTER);
            }

            // Load threshold setting
            String thresholdType = settingsManager.getTrimpThresholdMethod4();
            setThresholdRadioButton(thresholdType);
            updateThresholdDisplay();

        } catch (Exception e) {
            AppLogger.e(TAG, "Error loading saved settings", e);
            // Fallback to Banister if error
            radioBanister.setChecked(true);
            setCalibrationValue(DEFAULT_BANISTER);
        }
    }

    /**
     * Set calibration value on logarithmic slider
     */
    private void setCalibrationValue(float linearValue) {
        // Clamp to valid range
        linearValue = Math.max(CALIBRATION_MIN, Math.min(CALIBRATION_MAX, linearValue));

        // Convert to log scale for slider position
        double logValue = Math.log(linearValue);
        calibrationSlider.setValue((float) logValue);

        // Display the linear value
        tvCalibrationValue.setText(df2.format(linearValue));
    }

    /**
     * Set radio button based saved threshold type
     */
    private void setThresholdRadioButton(String thresholdType) {
        switch (thresholdType) {
            case AppConstants.TrimpThresholdTypes.HRREST:
                radioThresholdHrrest.setChecked(true);
                break;
            case AppConstants.TrimpThresholdTypes.HRMAX_50:
                radioThresholdHrmax50.setChecked(true);
                break;
            case AppConstants.TrimpThresholdTypes.HRR_50:
                radioThresholdHrr50.setChecked(true);
                break;
            default:
                radioThresholdHrrest.setChecked(true);
                break;
        }
    }

    /**
     * Get selected threshold type from radio buttons
     */
    private String getSelectedThresholdType() {
        if (radioThresholdHrmax50.isChecked()) {
            return AppConstants.TrimpThresholdTypes.HRMAX_50;
        } else if (radioThresholdHrr50.isChecked()) {
            return AppConstants.TrimpThresholdTypes.HRR_50;
        } else {
            return AppConstants.TrimpThresholdTypes.HRREST;
        }
    }

    /**
     * Calculate threshold BPM based on selected type and current HR values
     */
    private int calculateThresholdBpm() {
        String thresholdType = getSelectedThresholdType();
        int hrRest = settingsManager.getManualRHR();
        int hrMax = settingsManager.getManualHrmax();

        switch (thresholdType) {
            case AppConstants.TrimpThresholdTypes.HRMAX_50:
                return (int) Math.round(hrMax * 0.5);
            case AppConstants.TrimpThresholdTypes.HRR_50:
                return hrRest + (int) Math.round((hrMax - hrRest) * 0.5);
            case AppConstants.TrimpThresholdTypes.HRREST:
            default:
                return hrRest;
        }
    }

    /**
     * Update threshold display with educational note
     */
    private void updateThresholdDisplay() {
        int thresholdBpm = calculateThresholdBpm();
        String thresholdType = getSelectedThresholdType();

        tvThresholdValue.setText("Current threshold: " + thresholdBpm + " bpm");

        // Educational note based on selected type
        String note;
        switch (thresholdType) {
            case AppConstants.TrimpThresholdTypes.HRMAX_50:
                note = "Based on Edwards' five-zone model (1993). " +
                        "ⓘ If you wear your device 24/7, this threshold provides moderate filtering.";
                break;
            case AppConstants.TrimpThresholdTypes.HRR_50:
                note = "Based on Karvonen's heart rate reserve method (1957). " +
                        "ⓘ This threshold personalizes filtering based on your resting HR.";
                break;
            case AppConstants.TrimpThresholdTypes.HRREST:
            default:
                note = "Based on Banister's original TRIMP formulation (1991). " +
                        "ⓘ This is the most sensitive option - counts all daily activities.";
                break;
        }
        tvThresholdNote.setText(note);
    }

    private void setupExpandableSections() {
        // Why This Formula section
        if (headerWhyFormula != null && contentWhyFormula != null) {
            headerWhyFormula.setOnClickListener(v -> {
                try {
                    if (contentWhyFormula.getVisibility() == View.GONE) {
                        contentWhyFormula.setVisibility(View.VISIBLE);
                        if (tvExpandIndicatorWhy != null) tvExpandIndicatorWhy.setText("▲");
                    } else {
                        contentWhyFormula.setVisibility(View.GONE);
                        if (tvExpandIndicatorWhy != null) tvExpandIndicatorWhy.setText("▼");
                    }
                } catch (Exception e) {
                    AppLogger.e(TAG, "Error toggling why formula section", e);
                }
            });
        }

        // Why PAI Is Unique section
        if (headerComparison != null && contentComparison != null) {
            headerComparison.setOnClickListener(v -> {
                try {
                    if (contentComparison.getVisibility() == View.GONE) {
                        contentComparison.setVisibility(View.VISIBLE);
                        if (tvExpandIndicatorComp != null) tvExpandIndicatorComp.setText("▲");
                    } else {
                        contentComparison.setVisibility(View.GONE);
                        if (tvExpandIndicatorComp != null) tvExpandIndicatorComp.setText("▼");
                    }
                } catch (Exception e) {
                    AppLogger.e(TAG, "Error toggling comparison section", e);
                }
            });
        }

        // References section
        if (headerReferences != null && contentReferences != null) {
            headerReferences.setOnClickListener(v -> {
                try {
                    if (contentReferences.getVisibility() == View.GONE) {
                        contentReferences.setVisibility(View.VISIBLE);
                        if (tvExpandIndicatorRef != null) tvExpandIndicatorRef.setText("▲");
                    } else {
                        contentReferences.setVisibility(View.GONE);
                        if (tvExpandIndicatorRef != null) tvExpandIndicatorRef.setText("▼");
                    }
                } catch (Exception e) {
                    AppLogger.e(TAG, "Error toggling references section", e);
                }
            });
        }

        // 7-Day PAI Behavior section
        if (headerPaiBehavior != null && contentPaiBehavior != null) {
            headerPaiBehavior.setOnClickListener(v -> {
                try {
                    if (contentPaiBehavior.getVisibility() == View.GONE) {
                        contentPaiBehavior.setVisibility(View.VISIBLE);
                        if (tvExpandIndicatorBehavior != null) tvExpandIndicatorBehavior.setText("▲");
                    } else {
                        contentPaiBehavior.setVisibility(View.GONE);
                        if (tvExpandIndicatorBehavior != null) tvExpandIndicatorBehavior.setText("▼");
                    }
                } catch (Exception e) {
                    AppLogger.e(TAG, "Error toggling PAI behavior section", e);
                }
            });
        }

        // The 100 PAI Target section
        if (headerPaiTarget != null && contentPaiTarget != null) {
            headerPaiTarget.setOnClickListener(v -> {
                try {
                    if (contentPaiTarget.getVisibility() == View.GONE) {
                        contentPaiTarget.setVisibility(View.VISIBLE);
                        if (tvExpandIndicatorTarget != null) tvExpandIndicatorTarget.setText("▲");
                    } else {
                        contentPaiTarget.setVisibility(View.GONE);
                        if (tvExpandIndicatorTarget != null) tvExpandIndicatorTarget.setText("▼");
                    }
                } catch (Exception e) {
                    AppLogger.e(TAG, "Error toggling PAI target section", e);
                }
            });
        }

        // Why Intensity Matters section
        if (headerIntensity != null && contentIntensity != null) {
            headerIntensity.setOnClickListener(v -> {
                try {
                    if (contentIntensity.getVisibility() == View.GONE) {
                        contentIntensity.setVisibility(View.VISIBLE);
                        if (tvExpandIndicatorIntensity != null) tvExpandIndicatorIntensity.setText("▲");
                    } else {
                        contentIntensity.setVisibility(View.GONE);
                        if (tvExpandIndicatorIntensity != null) tvExpandIndicatorIntensity.setText("▼");
                    }
                } catch (Exception e) {
                    AppLogger.e(TAG, "Error toggling intensity section", e);
                }
            });
        }
    }

    /**
     * Update UI based on selected method - uses constants directly
     */
    private void updateUiForMethod(String method) {
        try {
            float calibration;

            if (method == null) {
                method = AppConstants.PaiMethods.BANISTER;
            }

            switch (method) {
                case AppConstants.PaiMethods.BANISTER:
                    if (radioBanister != null) {
                        radioBanister.setChecked(true);
                        calibration = DEFAULT_BANISTER;
                    } else {
                        calibration = DEFAULT_BANISTER;
                    }
                    break;
                case AppConstants.PaiMethods.ITRIMP:
                    if (radioItrimp != null) {
                        radioItrimp.setChecked(true);
                        calibration = DEFAULT_ITRIMP;
                    } else {
                        calibration = DEFAULT_ITRIMP;
                    }
                    break;
                case AppConstants.PaiMethods.LT_TRIMP:
                    if (radioLtTrimp != null) {
                        radioLtTrimp.setChecked(true);
                        calibration = DEFAULT_LT_TRIMP;
                    } else {
                        calibration = DEFAULT_LT_TRIMP;
                    }
                    break;
                default:
                    if (radioBanister != null) {
                        radioBanister.setChecked(true);
                        calibration = DEFAULT_BANISTER;
                    } else {
                        calibration = DEFAULT_BANISTER;
                    }
                    break;
            }

            setCalibrationValue(calibration);

        } catch (Exception e) {
            AppLogger.e(TAG, "Error updating UI for method", e);
        }
    }

    private void setupListeners() {
        try {
            if (radioGroupMethod != null) {
                // Use a flag to ignore the initial callback when we set the checked state
                final boolean[] isFirstCallback = {true};

                radioGroupMethod.setOnCheckedChangeListener((group, checkedId) -> {
                    // Skip the first callback which happens when we set the initial checked state
                    if (isFirstCallback[0]) {
                        isFirstCallback[0] = false;
                        return;
                    }

                    try {
                        String method;
                        if (checkedId == R.id.radio_banister) {
                            method = AppConstants.PaiMethods.BANISTER;
                        } else if (checkedId == R.id.radio_itrimp) {
                            method = AppConstants.PaiMethods.ITRIMP;
                        } else {
                            method = AppConstants.PaiMethods.LT_TRIMP;
                        }
                        updateUiForMethod(method);
                    } catch (Exception e) {
                        AppLogger.e(TAG, "Error in method change listener", e);
                    }
                });
            }

            if (calibrationSlider != null) {
                calibrationSlider.addOnChangeListener((slider, logValue, fromUser) -> {
                    try {
                        if (fromUser) {
                            // Convert from log scale back to linear for display
                            double linearValue = Math.exp(logValue);
                            tvCalibrationValue.setText(df2.format(linearValue));
                        }
                    } catch (Exception e) {
                        AppLogger.e(TAG, "Error in slider listener", e);
                    }
                });
            }

            if (btnUseDefaults != null) {
                btnUseDefaults.setOnClickListener(v -> {
                    try {
                        float defaultValue;
                        if (radioBanister != null && radioBanister.isChecked()) {
                            defaultValue = DEFAULT_BANISTER;
                        } else if (radioItrimp != null && radioItrimp.isChecked()) {
                            defaultValue = DEFAULT_ITRIMP;
                        } else {
                            defaultValue = DEFAULT_LT_TRIMP;
                        }

                        setCalibrationValue(defaultValue);
                        Toast.makeText(this, "Reset to method-specific default", Toast.LENGTH_SHORT).show();
                    } catch (Exception e) {
                        AppLogger.e(TAG, "Error in use defaults", e);
                    }
                });
            }

            // Threshold radio group listener
            if (radioGroupThreshold != null) {
                radioGroupThreshold.setOnCheckedChangeListener((group, checkedId) -> {
                    updateThresholdDisplay();
                });
            }

            if (btnSave != null) {
                btnSave.setOnClickListener(v -> saveSettings());
            }

        } catch (Exception e) {
            AppLogger.e(TAG, "Error setting up listeners", e);
        }
    }

    /**
     * Save settings - store values directly without scaling
     */
    private void saveSettings() {
        try {
            if (settingsManager == null) {
                Toast.makeText(this, "Settings manager unavailable", Toast.LENGTH_SHORT).show();
                return;
            }

            // Get current slider value (in log scale) and convert to linear
            double logValue = calibrationSlider.getValue();
            double calibration = Math.exp(logValue);

            // Clamp to ensure we're within range (floating point imprecision)
            calibration = Math.max(CALIBRATION_MIN, Math.min(CALIBRATION_MAX, calibration));

            String method;

            if (radioBanister != null && radioBanister.isChecked()) {
                method = AppConstants.PaiMethods.BANISTER;
                settingsManager.setPaiCalibrationBanister(calibration);
                AppLogger.d(TAG, "Saving Banister calibration: " + calibration);
            } else if (radioItrimp != null && radioItrimp.isChecked()) {
                method = AppConstants.PaiMethods.ITRIMP;
                settingsManager.setPaiCalibrationItrimp(calibration);
                AppLogger.d(TAG, "Saving iTRIMP calibration: " + calibration);
            } else {
                method = AppConstants.PaiMethods.LT_TRIMP;
                settingsManager.setPaiCalibrationLtTrimp(calibration);
                AppLogger.d(TAG, "Saving LT-TRIMP calibration: " + calibration);
            }

            settingsManager.setPaiMethod(method);

            // Save threshold setting
            String thresholdType = getSelectedThresholdType();
            settingsManager.setTrimpThresholdMethod4(thresholdType);

            Toast.makeText(this, "PAI settings saved", Toast.LENGTH_SHORT).show();

            setResult(RESULT_OK);
            finish();

        } catch (Exception e) {
            AppLogger.e(TAG, "Error saving settings", e);
            Toast.makeText(this, "Error saving settings: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        // No zoom level to save anymore
    }

    @Override
    protected void onRestoreInstanceState(Bundle savedInstanceState) {
        super.onRestoreInstanceState(savedInstanceState);
        // No zoom level to restore anymore
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            onBackPressed();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
}