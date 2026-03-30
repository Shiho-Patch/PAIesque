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
import org.ojrandom.paiesque.chart.ChartConfig;
import org.ojrandom.paiesque.chart.TrimpChartView;
import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.managers.DataManager;
import org.ojrandom.paiesque.managers.SettingsManager;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.calculation.trimp.LactateCalculator;

import java.text.DecimalFormat;

public class LTTrimpSettingsActivity extends AppCompatActivity {

    private static final String TAG = "LTTrimpSettingsActivity";

    private SettingsManager settingsManager;
    private DataManager dataManager;

    // UI Elements
    private Slider sliderHrRest;
    private TextView tvHrRestValue;
    private Slider sliderHrMax;
    private TextView tvHrMaxValue;
    private Slider sliderFitness;
    private TextView tvFitnessValue;
    private TextView tvLtValue;
    private TextView tvZoneInfo;
    private TextView tvLactateInfo;
    private Slider sliderTestHr;
    private TextView tvTestLoad;
    private TextView tvTestLactate;
    private Button btnSave;
    private LinearLayout chartContainer;

    private RadioGroup radioGroupThreshold;
    private RadioButton radioThresholdHrrest;
    private RadioButton radioThresholdHrmax50;
    private RadioButton radioThresholdHrr50;
    private TextView tvThresholdValue;
    private TextView tvThresholdNote;

    // Expandable sections headers and content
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

    // Chart
    private TrimpChartView chartView;

    // Formatters
    private final DecimalFormat df1 = new DecimalFormat("#0");
    private final DecimalFormat df2 = new DecimalFormat("#0.00");
    private final DecimalFormat df1_1 = new DecimalFormat("#0.0");

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_lttrimp_settings);

        // Set up toolbar
        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setTitle("LT-TRIMP Settings");
        }

        // Initialize managers
        PaiesqueApplication app = (PaiesqueApplication) getApplication();
        dataManager = app.getDataManager();
        settingsManager = dataManager.getSettingsManager();

        initViews();

        LinearLayout headerContinuity = findViewById(R.id.header_continuity_factor);
        LinearLayout contentContinuity = findViewById(R.id.content_continuity_factor);
        TextView tvExpandIndicatorContinuity = findViewById(R.id.tv_expand_indicator_continuity);

        headerContinuity.setOnClickListener(v -> {
            boolean isExpanded = contentContinuity.getVisibility() == View.VISIBLE;
            if (isExpanded) {
                // Collapse
                contentContinuity.setVisibility(View.GONE);
                tvExpandIndicatorContinuity.setText("▲");
            } else {
                // Expand
                contentContinuity.setVisibility(View.VISIBLE);
                tvExpandIndicatorContinuity.setText("▼");
            }
        });

        setupExpandableSections();
        loadCurrentSettings();
        setupListeners();
        updateChart();
        updateThresholdDisplay();
    }

    private void initViews() {
        // Global parameters
        sliderHrRest = findViewById(R.id.slider_hr_rest);
        tvHrRestValue = findViewById(R.id.tv_hr_rest_value);
        sliderHrMax = findViewById(R.id.slider_hr_max);
        tvHrMaxValue = findViewById(R.id.tv_hr_max_value);

        // Fitness slider
        sliderFitness = findViewById(R.id.slider_fitness);
        tvFitnessValue = findViewById(R.id.tv_fitness_value);
        tvLtValue = findViewById(R.id.tv_lt_value);
        tvZoneInfo = findViewById(R.id.tv_zone_info);
        tvLactateInfo = findViewById(R.id.tv_lactate_info);

        radioGroupThreshold = findViewById(R.id.radio_group_threshold);
        radioThresholdHrrest = findViewById(R.id.radio_threshold_hrrest);
        radioThresholdHrmax50 = findViewById(R.id.radio_threshold_hrmax_50);
        radioThresholdHrr50 = findViewById(R.id.radio_threshold_hrr_50);
        tvThresholdValue = findViewById(R.id.tv_threshold_value);
        tvThresholdNote = findViewById(R.id.tv_threshold_note);

        // Test HR
        sliderTestHr = findViewById(R.id.slider_test_hr);
        tvTestLoad = findViewById(R.id.tv_test_load);
        tvTestLactate = findViewById(R.id.tv_test_lactate);

        // Chart container
        chartContainer = findViewById(R.id.chart_container);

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

        // Save button
        btnSave = findViewById(R.id.btn_save);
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

        // Science of Zones section
        headerZoneScience.setOnClickListener(v -> {
            if (contentZoneScience.getVisibility() == View.GONE) {
                contentZoneScience.setVisibility(View.VISIBLE);
                tvExpandIndicatorZone.setText("▲");
            } else {
                contentZoneScience.setVisibility(View.GONE);
                tvExpandIndicatorZone.setText("▼");
            }
        });

        // Comparison section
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
        // Load global values
        int hrRest = settingsManager.getManualRHR();
        int hrMax = settingsManager.getManualHrmax();
        int fitness = settingsManager.getFitnessLevel();

        // Clamp to valid ranges
        hrRest = Math.max(35, Math.min(85, hrRest));
        hrMax = Math.max(120, Math.min(210, hrMax));
        fitness = Math.max(0, Math.min(100, fitness));

        // Set test slider range first
        sliderTestHr.setValueFrom(hrRest);
        sliderTestHr.setValueTo(hrMax);

        // Set global sliders
        sliderHrRest.setValue(hrRest);
        tvHrRestValue.setText(hrRest + " bpm");

        sliderHrMax.setValue(hrMax);
        tvHrMaxValue.setText(hrMax + " bpm");

        sliderFitness.setValue(fitness);
        updateFitnessDisplay(fitness);

        String thresholdType = settingsManager.getTrimpThresholdMethod3();
        setThresholdRadioButton(thresholdType);
        updateThresholdDisplay();

        // Set test HR value
        int testHr = (hrRest + hrMax) / 2;
        sliderTestHr.setValue(testHr);
        updateTestValues(testHr);
    }

    // Set radio button based saved threshold type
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
                radioThresholdHrmax50.setChecked(true);
                break;
        }
    }

    // Get selected threshold type from radio buttons
    private String getSelectedThresholdType() {
        if (radioThresholdHrmax50.isChecked()) {
            return AppConstants.TrimpThresholdTypes.HRMAX_50;
        } else if (radioThresholdHrr50.isChecked()) {
            return AppConstants.TrimpThresholdTypes.HRR_50;
        } else {
            return AppConstants.TrimpThresholdTypes.HRREST;
        }
    }

    // Calculate threshold BPM based on selected type and current HR values
    private int calculateThresholdBpm() {
        String thresholdType = getSelectedThresholdType();
        int hrRest = (int) sliderHrRest.getValue();
        int hrMax = (int) sliderHrMax.getValue();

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

    // Update threshold display with educational note
    private void updateThresholdDisplay() {
        int thresholdBpm = calculateThresholdBpm();
        String thresholdType = getSelectedThresholdType();

        tvThresholdValue.setText("Current threshold: " + thresholdBpm + " bpm");

        // Educational note based on selected type
        String note;
        switch (thresholdType) {
            case AppConstants.TrimpThresholdTypes.HRMAX_50:
                note = "Based on Edwards' five-zone model (1993). " +
                        "Research by Borresen & Lambert (2008) shows significant individual variation " +
                        "in time spent in this zone (3-15% of total training time). " +
                        "ⓘ If you wear your device 24/7, this threshold provides moderate filtering - " +
                        "light activities like slow walking won't contribute, helping isolate training sessions.";
                break;
            case AppConstants.TrimpThresholdTypes.HRR_50:
                note = "Based on Karvonen's heart rate reserve method (1957). " +
                        "ACSM guidelines (Garber et al., 2011) recommend 40-50% HRR for low-intensity training. " +
                        "Research by Kohrt et al. (1998) in older adults found %HRR may overestimate intensity in this population. " +
                        "ⓘ This threshold personalizes filtering based on your resting HR - fitter individuals get more noise filtering.";
                break;
            case AppConstants.TrimpThresholdTypes.HRREST:
            default:
                note = "Based on Banister's original TRIMP formulation (1991). " +
                        "Validated in numerous training load studies including Murray et al. (2017) for ACWR calculations. " +
                        "Research by Stagno et al. (2007) found iTRIMP using HRR correlated with lactate threshold changes (r=0.67, p=0.04). " +
                        "ⓘ This is the most sensitive option - if you wear your device 24/7, it will count all daily activities.";
                break;
        }
        tvThresholdNote.setText(note);
    }

    private void updateFitnessDisplay(float fitness) {
        // Update fitness label
        String fitnessName = LactateCalculator.getFitnessLevelName(Math.round(fitness));
        tvFitnessValue.setText(fitnessName + " (" + df1.format(fitness) + "%)");

        // Calculate and display LT
        int hrMax = (int) sliderHrMax.getValue();
        int hrLt = LactateCalculator.getFitnessBasedHrLtContinuous(fitness, hrMax);
        tvLtValue.setText("LT: " + hrLt + " bpm");

        // Calculate and display zones
        int lowZone = (int) (hrLt * 0.85);
        int highZone = (int) (hrLt * 1.05);
        tvZoneInfo.setText("Zones: Low <" + lowZone + " | Mod " + lowZone + "-" + highZone + " | High >" + highZone);

        // Get lactate parameters
        double[] lactateParams = LactateCalculator.getLactateParameters(fitness);
        tvLactateInfo.setText(String.format("Lactate: %.1f→%.1f→%.1f mM",
                lactateParams[0], lactateParams[1], lactateParams[2]));
    }

    private void setupListeners() {
        sliderHrRest.addOnChangeListener((slider, value, fromUser) -> {
            if (fromUser) {
                int intValue = (int) value;
                tvHrRestValue.setText(intValue + " bpm");
                updateTestHrRange();
                updateThresholdDisplay(); // Update threshold display
                updateChart();
            }
        });

        sliderHrMax.addOnChangeListener((slider, value, fromUser) -> {
            if (fromUser) {
                int intValue = (int) value;
                tvHrMaxValue.setText(intValue + " bpm");
                updateTestHrRange();
                updateFitnessDisplay(sliderFitness.getValue());
                updateThresholdDisplay(); // Update threshold display
                updateChart();
            }
        });

        sliderFitness.addOnChangeListener((slider, value, fromUser) -> {
            if (fromUser) {
                updateFitnessDisplay(value);
                updateChart();
            }
        });

        sliderTestHr.addOnChangeListener((slider, value, fromUser) -> {
            if (fromUser) {
                updateTestValues((int) value);
                if (chartView != null) {
                    chartView.setTestHr((int) value);
                }
            }
        });

        radioGroupThreshold.setOnCheckedChangeListener((group, checkedId) -> {
            updateThresholdDisplay();
            updateChart(); // Chart x-axis will start at new threshold
        });

        btnSave.setOnClickListener(v -> saveSettings());
    }

    private void updateTestHrRange() {
        int hrRest = (int) sliderHrRest.getValue();
        int hrMax = (int) sliderHrMax.getValue();
        sliderTestHr.setValueFrom(hrRest);
        sliderTestHr.setValueTo(hrMax);

        int currentTestHr = (int) sliderTestHr.getValue();
        if (currentTestHr < hrRest) {
            sliderTestHr.setValue(hrRest);
            updateTestValues(hrRest);
        } else if (currentTestHr > hrMax) {
            sliderTestHr.setValue(hrMax);
            updateTestValues(hrMax);
        }
    }

    private void updateTestValues(int testHr) {
        int hrRest = (int) sliderHrRest.getValue();
        int hrMax = (int) sliderHrMax.getValue();
        float fitness = sliderFitness.getValue();
        int hrLt = LactateCalculator.getFitnessBasedHrLtContinuous(fitness, hrMax);
        boolean isFemale = "female".equals(settingsManager.getGender());

        // Calculate load
        double load;
        if (testHr <= hrLt) {
            if (hrLt - hrRest > 0) {
                load = 0.5 * (testHr - hrRest) / (hrLt - hrRest);
            } else {
                load = 0;
            }
        } else {
            double excess = (testHr - hrLt) / (double)(hrMax - hrLt);
            double sexFactor = isFemale ? 0.86 : 0.64;
            double bValue = isFemale ? 1.67 : 1.92;
            load = 0.5 + sexFactor * excess * Math.exp(bValue * excess);
        }

        // Calculate lactate
        double lactate = LactateCalculator.calculateLactate(testHr, hrRest, hrLt, hrMax, fitness);

        tvTestLoad.setText("Load: " + df2.format(load));
        tvTestLactate.setText("Lactate: " + df1_1.format(lactate) + " mM");
    }

    private void updateChart() {
        // Clear previous chart
        chartContainer.removeAllViews();

        // Create new chart view
        chartView = new TrimpChartView(this);

        // Build configuration
        ChartConfig config = new ChartConfig();
        config.mode = ChartConfig.ChartMode.LT_TRIMP;
        config.hrRest = (int) sliderHrRest.getValue();
        config.hrMax = (int) sliderHrMax.getValue();
        config.hrLt = LactateCalculator.getFitnessBasedHrLtContinuous(
                sliderFitness.getValue(), (int) sliderHrMax.getValue());
        config.fitness = sliderFitness.getValue();
        config.testHr = (int) sliderTestHr.getValue();
        config.isFemale = "female".equals(settingsManager.getGender());

        config.xAxisMin = calculateThresholdBpm();

        chartView.setConfig(config);

        // Add to container
        chartContainer.addView(chartView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT));
    }

    private void saveSettings() {
        try {
            // Save global values - these affect ALL methods
            int hrRest = (int) sliderHrRest.getValue();
            int hrMax = (int) sliderHrMax.getValue();
            int fitness = (int) sliderFitness.getValue();

            hrRest = Math.max(35, Math.min(85, hrRest));
            hrMax = Math.max(120, Math.min(210, hrMax));
            fitness = Math.max(0, Math.min(100, fitness));

            settingsManager.setManualRHR(hrRest);
            settingsManager.setManualHrmax(hrMax);
            settingsManager.setFitnessLevel(fitness);

            // CRITICAL: Set modes to MANUAL since user is overriding
            settingsManager.setRhrMode("manual");
            settingsManager.setHrmaxMode("manual");

            // Save threshold setting
            String thresholdType = getSelectedThresholdType();
            settingsManager.setTrimpThresholdMethod3(thresholdType);

            Toast.makeText(this, "LT-TRIMP settings saved", Toast.LENGTH_SHORT).show();

            setResult(RESULT_OK);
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