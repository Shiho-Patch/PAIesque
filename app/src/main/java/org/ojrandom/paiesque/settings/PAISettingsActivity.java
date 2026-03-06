package org.ojrandom.paiesque.settings;

import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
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
import org.ojrandom.paiesque.data.DataManager;
import org.ojrandom.paiesque.data.SettingsManager;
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
    private ImageButton btnZoomIn;
    private ImageButton btnZoomOut;
    private TextView tvZoomHint;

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

    // Formatters - 3 decimal places for finer resolution
    private final DecimalFormat df3 = new DecimalFormat("#0.000");

    // Zoom levels for fine control
    private static final float[][] ZOOM_LEVELS = {
            {0.05f, 0.7f, 0.001f},   // Level 0: Full range (default)
            {0.05f, 0.3f, 0.0005f},  // Level 1: Zoomed in on low range
            {0.05f, 0.15f, 0.00025f} // Level 2: Ultra-fine on very low range
    };
    private int currentZoomLevel = 0;
    private float currentMin;
    private float currentMax;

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

        // Initialize with Banister as default
        initializeWithBanisterDefault();

        setupListeners();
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
            btnZoomIn = findViewById(R.id.btn_zoom_in);
            btnZoomOut = findViewById(R.id.btn_zoom_out);
            tvZoomHint = findViewById(R.id.tv_zoom_hint);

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

            // Set range display
            double min = AppConstants.ScientificRanges.PAI_CALIBRATION_MIN;
            double max = AppConstants.ScientificRanges.PAI_CALIBRATION_MAX;
            tvCalibrationRange.setText(String.format("Range: %.2f - %.2f", min, max));

            // Store current min/max from constants
            currentMin = (float) min;
            currentMax = (float) max;

        } catch (Exception e) {
            AppLogger.e(TAG, "Error initializing views", e);
            Toast.makeText(this, "Error loading settings UI", Toast.LENGTH_SHORT).show();
            finish();
        }
    }

    /**
     * Initialize with Banister as the default method
     * This ensures Banister is selected regardless of saved preferences
     */
    private void initializeWithBanisterDefault() {
        try {
            // Set Banister as checked in UI
            if (radioBanister != null) {
                radioBanister.setChecked(true);
            }

            // Get Banister calibration value
            float calibration = (float) settingsManager.getPaiCalibrationBanister();

            // Apply zoom level 0 (full range)
            applyZoomLevel(0);

            // Set slider to Banister calibration
            float stepSize = calibrationSlider.getStepSize();
            calibration = Math.round(calibration / stepSize) * stepSize;
            calibration = Math.max(currentMin, Math.min(currentMax, calibration));
            calibrationSlider.setValue(calibration);
            tvCalibrationValue.setText(df3.format(calibration));

            // Save Banister as the selected method
            settingsManager.setPaiMethod(AppConstants.PaiMethods.BANISTER);

            AppLogger.d(TAG, "Initialized PAI settings with Banister default");

        } catch (Exception e) {
            AppLogger.e(TAG, "Error initializing with Banister default", e);
        }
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
    }

    /**
     * Update UI based on selected method
     */
    private void updateUiForMethod(String method) {
        try {
            float calibration = 0.3f; // Safe default

            if (method == null) {
                method = AppConstants.PaiMethods.BANISTER;
            }

            switch (method) {
                case AppConstants.PaiMethods.BANISTER:
                    if (radioBanister != null) {
                        radioBanister.setChecked(true);
                        calibration = (float) settingsManager.getPaiCalibrationBanister();
                    }
                    break;
                case AppConstants.PaiMethods.ITRIMP:
                    if (radioItrimp != null) {
                        radioItrimp.setChecked(true);
                        calibration = (float) settingsManager.getPaiCalibrationItrimp();
                    }
                    break;
                case AppConstants.PaiMethods.LT_TRIMP:
                    if (radioLtTrimp != null) {
                        radioLtTrimp.setChecked(true);
                        calibration = (float) settingsManager.getPaiCalibrationLtTrimp();
                    }
                    break;
                default:
                    if (radioBanister != null) {
                        radioBanister.setChecked(true);
                        calibration = (float) settingsManager.getPaiCalibrationBanister();
                    }
                    break;
            }

            // Round to nearest step size (0.001) to avoid floating point issues
            float stepSize = calibrationSlider.getStepSize();
            calibration = Math.round(calibration / stepSize) * stepSize;

            // Clamp calibration to valid range
            calibration = Math.max(currentMin, Math.min(currentMax, calibration));

            calibrationSlider.setValue(calibration);
            tvCalibrationValue.setText(df3.format(calibration));

        } catch (Exception e) {
            AppLogger.e(TAG, "Error updating UI for method", e);
        }
    }

    private void setupListeners() {
        try {
            if (radioGroupMethod != null) {
                radioGroupMethod.setOnCheckedChangeListener((group, checkedId) -> {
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
                calibrationSlider.addOnChangeListener((slider, value, fromUser) -> {
                    try {
                        if (fromUser) {
                            tvCalibrationValue.setText(df3.format(value));
                        }
                    } catch (Exception e) {
                        AppLogger.e(TAG, "Error in slider listener", e);
                    }
                });
            }

            // Zoom in button - next zoom level
            if (btnZoomIn != null) {
                btnZoomIn.setOnClickListener(v -> {
                    try {
                        if (currentZoomLevel < ZOOM_LEVELS.length - 1) {
                            applyZoomLevel(currentZoomLevel + 1);
                        }
                    } catch (Exception e) {
                        AppLogger.e(TAG, "Error in zoom in", e);
                    }
                });
            }

            // Zoom out button - previous zoom level
            if (btnZoomOut != null) {
                btnZoomOut.setOnClickListener(v -> {
                    try {
                        if (currentZoomLevel > 0) {
                            applyZoomLevel(currentZoomLevel - 1);
                        }
                    } catch (Exception e) {
                        AppLogger.e(TAG, "Error in zoom out", e);
                    }
                });
            }

            if (btnUseDefaults != null) {
                btnUseDefaults.setOnClickListener(v -> {
                    try {
                        float defaultValue = 0.3f; // Safe fallback
                        if (radioBanister != null && radioBanister.isChecked()) {
                            defaultValue = (float) AppConstants.ScientificRanges.PAI_CALIBRATION_BANISTER_DEFAULT;
                        } else if (radioItrimp != null && radioItrimp.isChecked()) {
                            defaultValue = (float) AppConstants.ScientificRanges.PAI_CALIBRATION_ITRIMP_DEFAULT;
                        } else if (radioLtTrimp != null && radioLtTrimp.isChecked()) {
                            defaultValue = (float) AppConstants.ScientificRanges.PAI_CALIBRATION_LTTRIMP_DEFAULT;
                        }

                        // Round to nearest step size
                        float stepSize = calibrationSlider.getStepSize();
                        defaultValue = Math.round(defaultValue / stepSize) * stepSize;

                        // Clamp to current visible range
                        defaultValue = Math.max(calibrationSlider.getValueFrom(),
                                Math.min(calibrationSlider.getValueTo(), defaultValue));

                        calibrationSlider.setValue(defaultValue);
                        tvCalibrationValue.setText(df3.format(defaultValue));
                        Toast.makeText(this, "Reset to method-specific default", Toast.LENGTH_SHORT).show();
                    } catch (Exception e) {
                        AppLogger.e(TAG, "Error in use defaults", e);
                    }
                });
            }

            if (btnSave != null) {
                btnSave.setOnClickListener(v -> saveSettings());
            }

        } catch (Exception e) {
            AppLogger.e(TAG, "Error setting up listeners", e);
        }
    }

    private void saveSettings() {
        try {
            if (settingsManager == null) {
                Toast.makeText(this, "Settings manager unavailable", Toast.LENGTH_SHORT).show();
                return;
            }

            double calibration = calibrationSlider.getValue();
            String method;

            if (radioBanister != null && radioBanister.isChecked()) {
                method = AppConstants.PaiMethods.BANISTER;
                settingsManager.setPaiCalibrationBanister(calibration);
            } else if (radioItrimp != null && radioItrimp.isChecked()) {
                method = AppConstants.PaiMethods.ITRIMP;
                settingsManager.setPaiCalibrationItrimp(calibration);
            } else {
                method = AppConstants.PaiMethods.LT_TRIMP;
                settingsManager.setPaiCalibrationLtTrimp(calibration);
            }

            settingsManager.setPaiMethod(method);

            Toast.makeText(this, "PAI settings saved", Toast.LENGTH_SHORT).show();
            finish();

        } catch (Exception e) {
            AppLogger.e(TAG, "Error saving settings", e);
            Toast.makeText(this, "Error saving settings: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * Apply a zoom level to the slider
     */
    private void applyZoomLevel(int level) {
        if (level < 0 || level >= ZOOM_LEVELS.length) return;

        currentZoomLevel = level;
        float[] zoom = ZOOM_LEVELS[level];

        calibrationSlider.setValueFrom(zoom[0]);
        calibrationSlider.setValueTo(zoom[1]);
        calibrationSlider.setStepSize(zoom[2]);

        // Update hint text
        switch (level) {
            case 0:
                tvZoomHint.setText("Full range (0.05-0.70)");
                break;
            case 1:
                tvZoomHint.setText("Zoomed: low range (0.05-0.30)");
                break;
            case 2:
                tvZoomHint.setText("Ultra-fine: very low (0.05-0.15)");
                break;
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt("currentZoomLevel", currentZoomLevel);
    }

    @Override
    protected void onRestoreInstanceState(Bundle savedInstanceState) {
        super.onRestoreInstanceState(savedInstanceState);
        currentZoomLevel = savedInstanceState.getInt("currentZoomLevel", 0);
        applyZoomLevel(currentZoomLevel);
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