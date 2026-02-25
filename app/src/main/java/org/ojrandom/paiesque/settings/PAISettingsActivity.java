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

    // Formatters
    private final DecimalFormat df2 = new DecimalFormat("#0.00");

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

        // Initialize managers
        PaiesqueApplication app = (PaiesqueApplication) getApplication();
        dataManager = app.getDataManager();
        settingsManager = dataManager.getSettingsManager();

        initViews();
        setupExpandableSections();
        loadCurrentSettings();
        setupListeners();
    }

    private void initViews() {
        radioGroupMethod = findViewById(R.id.radio_group_method);
        radioLtTrimp = findViewById(R.id.radio_lt_trimp);
        radioBanister = findViewById(R.id.radio_banister);
        radioItrimp = findViewById(R.id.radio_itrimp);
        calibrationSlider = findViewById(R.id.calibration_slider);
        tvCalibrationValue = findViewById(R.id.tv_calibration_value);
        tvCalibrationRange = findViewById(R.id.tv_calibration_range);
        btnUseDefaults = findViewById(R.id.btn_use_defaults);
        btnSave = findViewById(R.id.btn_save);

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

        tvCalibrationRange.setText(String.format("Range: %.2f - %.2f",
                AppConstants.ScientificRanges.PAI_CALIBRATION_MIN,
                AppConstants.ScientificRanges.PAI_CALIBRATION_MAX));
    }

    private void setupExpandableSections() {
        // Why This Formula section
        headerWhyFormula.setOnClickListener(v -> {
            if (contentWhyFormula.getVisibility() == View.GONE) {
                contentWhyFormula.setVisibility(View.VISIBLE);
                tvExpandIndicatorWhy.setText("▲");
            } else {
                contentWhyFormula.setVisibility(View.GONE);
                tvExpandIndicatorWhy.setText("▼");
            }
        });

        // Why PAI Is Unique section
        headerComparison.setOnClickListener(v -> {
            if (contentComparison.getVisibility() == View.GONE) {
                contentComparison.setVisibility(View.VISIBLE);
                tvExpandIndicatorComp.setText("▲");
            } else {
                contentComparison.setVisibility(View.GONE);
                tvExpandIndicatorComp.setText("▼");
            }
        });

        // References section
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
        // Load method preference
        String method = settingsManager.getPaiMethod();

        // Set slider range
        calibrationSlider.setValueFrom((float) AppConstants.ScientificRanges.PAI_CALIBRATION_MIN);
        calibrationSlider.setValueTo((float) AppConstants.ScientificRanges.PAI_CALIBRATION_MAX);
        calibrationSlider.setStepSize(0.01f);

        // Set the correct radio button and load its calibration
        updateUiForMethod(method);
    }

    /**
     * Update UI based on selected method
     */
    private void updateUiForMethod(String method) {
        float calibration;

        switch (method) {
            case "banister":
                radioBanister.setChecked(true);
                calibration = (float) settingsManager.getPaiCalibrationBanister();
                break;
            case "itrimp":
                radioItrimp.setChecked(true);
                calibration = (float) settingsManager.getPaiCalibrationItrimp();
                break;
            case "lttrimp":
            default:
                radioLtTrimp.setChecked(true);
                calibration = (float) settingsManager.getPaiCalibrationLtTrimp();
                break;
        }

        calibrationSlider.setValue(calibration);
        tvCalibrationValue.setText(df2.format(calibration));
    }

    private void setupListeners() {
        radioGroupMethod.setOnCheckedChangeListener((group, checkedId) -> {
            // Determine which method was selected
            String method;
            if (checkedId == R.id.radio_lt_trimp) {
                method = "lttrimp";
            } else if (checkedId == R.id.radio_banister) {
                method = "banister";
            } else {
                method = "itrimp";
            }

            // Update UI with the calibration for this method
            updateUiForMethod(method);
        });

        calibrationSlider.addOnChangeListener((slider, value, fromUser) -> {
            if (fromUser) {
                tvCalibrationValue.setText(df2.format(value));
            }
        });

        btnUseDefaults.setOnClickListener(v -> {
            // Set to method-specific defaults
            if (radioLtTrimp.isChecked()) {
                calibrationSlider.setValue((float) AppConstants.ScientificRanges.PAI_CALIBRATION_LTTRIMP_DEFAULT);
            } else if (radioBanister.isChecked()) {
                calibrationSlider.setValue((float) AppConstants.ScientificRanges.PAI_CALIBRATION_BANISTER_DEFAULT);
            } else {
                calibrationSlider.setValue((float) AppConstants.ScientificRanges.PAI_CALIBRATION_ITRIMP_DEFAULT);
            }
            tvCalibrationValue.setText(df2.format(calibrationSlider.getValue()));
            Toast.makeText(this, "Reset to method-specific default", Toast.LENGTH_SHORT).show();
        });

        btnSave.setOnClickListener(v -> saveSettings());
    }

    private void saveSettings() {
        try {
            double calibration = calibrationSlider.getValue();
            String method;

            if (radioBanister.isChecked()) {
                method = "banister";
                settingsManager.setPaiCalibrationBanister(calibration);
            } else if (radioItrimp.isChecked()) {
                method = "itrimp";
                settingsManager.setPaiCalibrationItrimp(calibration);
            } else {
                method = "lttrimp";
                settingsManager.setPaiCalibrationLtTrimp(calibration);
            }

            settingsManager.setPaiMethod(method);
            settingsManager.markSettingsAsChanged();

            Toast.makeText(this, "PAI settings saved", Toast.LENGTH_SHORT).show();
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