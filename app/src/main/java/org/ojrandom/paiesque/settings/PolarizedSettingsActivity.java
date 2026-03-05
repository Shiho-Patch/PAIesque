package org.ojrandom.paiesque.settings;

import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;

import com.google.android.material.slider.RangeSlider;

import org.ojrandom.paiesque.PaiesqueApplication;
import org.ojrandom.paiesque.R;
import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.data.DataManager;
import org.ojrandom.paiesque.data.SettingsManager;
import org.ojrandom.paiesque.logging.AppLogger;

import java.text.DecimalFormat;
import java.util.List;

public class PolarizedSettingsActivity extends AppCompatActivity {

    private static final String TAG = "PolarizedSettingsActivity";

    private SettingsManager settingsManager;
    private DataManager dataManager;

    // UI Elements
    private RangeSlider rangeSlider;
    private TextView tvLowValue;
    private TextView tvModerateValue;
    private TextView tvHighValue;
    private TextView tvLowPercent;
    private TextView tvModeratePercent;
    private TextView tvHighPercent;
    private Button btnUseScientificDefaults;
    private Button btnSave;

    // Expandable sections
    private LinearLayout headerWhyFormula;
    private LinearLayout contentWhyFormula;
    private TextView tvExpandIndicatorWhy;

    private LinearLayout headerZoneScience;
    private LinearLayout contentZoneScience;
    private TextView tvExpandIndicatorZone;

    private LinearLayout headerComparison;
    private LinearLayout contentComparison;
    private TextView tvExpandIndicatorComp;

    private LinearLayout headerReferences;
    private LinearLayout contentReferences;
    private TextView tvExpandIndicatorRef;

    // Formatters
    private final DecimalFormat df0 = new DecimalFormat("#0");

    // Range constants for easier access
    private final float LOW_MIN = (float) AppConstants.ScientificRanges.POLARIZED_TARGET_LOW_MIN;
    private final float LOW_MAX = (float) AppConstants.ScientificRanges.POLARIZED_TARGET_LOW_MAX;
    private final float MODERATE_MIN = (float) AppConstants.ScientificRanges.POLARIZED_TARGET_MODERATE_MIN;
    private final float MODERATE_MAX = (float) AppConstants.ScientificRanges.POLARIZED_TARGET_MODERATE_MAX;
    private final float HIGH_MIN = (float) AppConstants.ScientificRanges.POLARIZED_TARGET_HIGH_MIN;
    private final float HIGH_MAX = (float) AppConstants.ScientificRanges.POLARIZED_TARGET_HIGH_MAX;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_polarized_settings);

        // Set up toolbar
        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setTitle("Polarized Training Targets");
        }

        // Initialize managers
        PaiesqueApplication app = (PaiesqueApplication) getApplication();
        dataManager = app.getDataManager();
        settingsManager = dataManager.getSettingsManager();

        initViews();
        setupExpandableSections();
        loadCurrentSettings();
        setupListeners();
        updateZoneDisplay();
    }

    private void initViews() {
        rangeSlider = findViewById(R.id.range_slider);
        tvLowValue = findViewById(R.id.tv_low_value);
        tvModerateValue = findViewById(R.id.tv_moderate_value);
        tvHighValue = findViewById(R.id.tv_high_value);
        tvLowPercent = findViewById(R.id.tv_low_percent);
        tvModeratePercent = findViewById(R.id.tv_moderate_percent);
        tvHighPercent = findViewById(R.id.tv_high_percent);
        btnUseScientificDefaults = findViewById(R.id.btn_use_scientific_defaults);
        btnSave = findViewById(R.id.btn_save);

        // Expandable sections
        headerWhyFormula = findViewById(R.id.header_why_formula);
        contentWhyFormula = findViewById(R.id.content_why_formula);
        tvExpandIndicatorWhy = findViewById(R.id.tv_expand_indicator_why);

        headerZoneScience = findViewById(R.id.header_zone_science);
        contentZoneScience = findViewById(R.id.content_zone_science);
        tvExpandIndicatorZone = findViewById(R.id.tv_expand_indicator_zone);

        headerComparison = findViewById(R.id.header_comparison);
        contentComparison = findViewById(R.id.content_comparison);
        tvExpandIndicatorComp = findViewById(R.id.tv_expand_indicator_comp);

        headerReferences = findViewById(R.id.header_references);
        contentReferences = findViewById(R.id.content_references);
        tvExpandIndicatorRef = findViewById(R.id.tv_expand_indicator_ref);
    }

    private void setupExpandableSections() {
        headerWhyFormula.setOnClickListener(v -> {
            if (contentWhyFormula.getVisibility() == View.GONE) {
                contentWhyFormula.setVisibility(View.VISIBLE);
                tvExpandIndicatorWhy.setText("▲");
            } else {
                contentWhyFormula.setVisibility(View.GONE);
                tvExpandIndicatorWhy.setText("▼");
            }
        });

        headerZoneScience.setOnClickListener(v -> {
            if (contentZoneScience.getVisibility() == View.GONE) {
                contentZoneScience.setVisibility(View.VISIBLE);
                tvExpandIndicatorZone.setText("▲");
            } else {
                contentZoneScience.setVisibility(View.GONE);
                tvExpandIndicatorZone.setText("▼");
            }
        });

        headerComparison.setOnClickListener(v -> {
            if (contentComparison.getVisibility() == View.GONE) {
                contentComparison.setVisibility(View.VISIBLE);
                tvExpandIndicatorComp.setText("▲");
            } else {
                contentComparison.setVisibility(View.GONE);
                tvExpandIndicatorComp.setText("▼");
            }
        });

        headerReferences.setOnClickListener(v -> {
            if (contentReferences.getVisibility() == View.GONE) {
                contentReferences.setVisibility(View.VISIBLE);
                tvExpandIndicatorRef.setText("▲");
            } else {
                contentReferences.setVisibility(View.GONE);
                tvExpandIndicatorRef.setText("▼");
            }
        });
    }

    private void loadCurrentSettings() {
        double low = settingsManager.getPolarizedTargetLow();
        double moderate = settingsManager.getPolarizedTargetModerate();
        double high = settingsManager.getPolarizedTargetHigh();

        // Calculate boundary points
        float lowBoundary = (float) low;
        float moderateBoundary = (float) (low + moderate);

        // Validate loaded values
        lowBoundary = validateLowBoundary(lowBoundary);
        moderateBoundary = validateModerateBoundary(lowBoundary, moderateBoundary);

        // Set range slider (0 to 100, two thumbs)
        rangeSlider.setValues(lowBoundary, moderateBoundary);
    }

    private void setupListeners() {
        rangeSlider.addOnChangeListener((slider, value, fromUser) -> {
            if (fromUser) {
                // Get current values
                List<Float> values = rangeSlider.getValues();
                if (values.size() < 2) return;

                float lowBoundary = values.get(0);
                float moderateBoundary = values.get(1);

                // Validate and adjust if necessary
                float newLowBoundary = validateLowBoundary(lowBoundary);
                float newModerateBoundary = validateModerateBoundary(newLowBoundary, moderateBoundary);

                // Check if adjustments were needed
                if (Math.abs(newLowBoundary - lowBoundary) > 0.1f ||
                        Math.abs(newModerateBoundary - moderateBoundary) > 0.1f) {
                    // Update slider with corrected values
                    rangeSlider.setValues(newLowBoundary, newModerateBoundary);
                } else {
                    // Values are valid, just update display
                    updateZoneDisplay();
                }
            }
        });

        btnUseScientificDefaults.setOnClickListener(v -> {
            float defaultLow = (float) AppConstants.ScientificRanges.POLARIZED_TARGET_LOW_DEFAULT;
            float defaultModerate = (float) (AppConstants.ScientificRanges.POLARIZED_TARGET_LOW_DEFAULT +
                    AppConstants.ScientificRanges.POLARIZED_TARGET_MODERATE_DEFAULT);
            rangeSlider.setValues(defaultLow, defaultModerate);
            Toast.makeText(this, "Reset to scientific defaults (70/10/20)", Toast.LENGTH_SHORT).show();
        });

        btnSave.setOnClickListener(v -> saveSettings());
    }

    /**
     * Validate that low boundary is within allowed range
     */
    private float validateLowBoundary(float lowBoundary) {
        if (lowBoundary < LOW_MIN) {
            return LOW_MIN;
        }
        if (lowBoundary > LOW_MAX) {
            return LOW_MAX;
        }
        return lowBoundary;
    }

    /**
     * Validate that moderate boundary creates valid moderate and high zones
     */
    private float validateModerateBoundary(float lowBoundary, float moderateBoundary) {
        // Calculate potential zone sizes
        float moderate = moderateBoundary - lowBoundary;
        float high = 100 - moderateBoundary;

        // Check moderate zone constraints
        if (moderate < MODERATE_MIN) {
            // Not enough moderate zone, push boundary right
            return lowBoundary + MODERATE_MIN;
        }
        if (moderate > MODERATE_MAX) {
            // Too much moderate zone, push boundary left
            return lowBoundary + MODERATE_MAX;
        }

        // Check high zone constraints
        if (high < HIGH_MIN) {
            // High zone too small, push boundary left
            return 100 - HIGH_MIN;
        }
        if (high > HIGH_MAX) {
            // High zone too large, push boundary right
            return 100 - HIGH_MAX;
        }

        return moderateBoundary;
    }

    private void updateZoneDisplay() {
        List<Float> values = rangeSlider.getValues();
        if (values.size() < 2) return;

        float lowBoundary = values.get(0);
        float moderateBoundary = values.get(1);

        float low = lowBoundary;
        float moderate = moderateBoundary - lowBoundary;
        float high = 100 - moderateBoundary;

        // Update value displays
        tvLowValue.setText(df0.format(low) + "%");
        tvModerateValue.setText(df0.format(moderate) + "%");
        tvHighValue.setText(df0.format(high) + "%");

        // Update percentage displays for visual reference
        tvLowPercent.setText(df0.format(low) + "%");
        tvModeratePercent.setText(df0.format(moderate) + "%");
        tvHighPercent.setText(df0.format(high) + "%");
    }

    private void saveSettings() {
        try {
            List<Float> values = rangeSlider.getValues();
            if (values.size() < 2) {
                Toast.makeText(this, "Invalid slider values", Toast.LENGTH_SHORT).show();
                return;
            }

            float lowBoundary = values.get(0);
            float moderateBoundary = values.get(1);

            double low = lowBoundary;
            double moderate = moderateBoundary - lowBoundary;
            double high = 100 - moderateBoundary;

            // Final validation before saving
            if (low < LOW_MIN || low > LOW_MAX) {
                Toast.makeText(this, "Low zone target out of range: " + df0.format(low) + "%", Toast.LENGTH_SHORT).show();
                return;
            }

            if (moderate < MODERATE_MIN || moderate > MODERATE_MAX) {
                Toast.makeText(this, "Moderate zone target out of range: " + df0.format(moderate) + "%", Toast.LENGTH_SHORT).show();
                return;
            }

            if (high < HIGH_MIN || high > HIGH_MAX) {
                Toast.makeText(this, "High zone target out of range: " + df0.format(high) + "%", Toast.LENGTH_SHORT).show();
                return;
            }

            // All validations passed, save settings
            settingsManager.setPolarizedTargetLow(low);
            settingsManager.setPolarizedTargetModerate(moderate);
            settingsManager.setPolarizedTargetHigh(high);

            // No need to call markSettingsAsChanged() - the setters above
            // already reset TRIMP timestamps in SettingsManager

            Toast.makeText(this, "Polarized targets saved", Toast.LENGTH_SHORT).show();
            finish();

        } catch (Exception e) {
            AppLogger.e(TAG, "Error saving settings", e);
            Toast.makeText(this, "Error saving settings: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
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