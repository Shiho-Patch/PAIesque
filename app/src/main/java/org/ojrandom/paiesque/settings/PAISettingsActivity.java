package org.ojrandom.paiesque.settings;

import android.os.Bundle;
import android.view.MenuItem;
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
import org.ojrandom.paiesque.data.DataManager;
import org.ojrandom.paiesque.data.SettingsManager;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.utils.LactateCalculator;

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
    private Slider sliderTestHr;
    private TextView tvTestPai;
    private LinearLayout chartContainer;
    private TextView tvEducationalNotes;
    private TextView tvReferences;
    private Button btnSave;

    // Formatters
    private final DecimalFormat df2 = new DecimalFormat("#0.00");
    private final DecimalFormat df1 = new DecimalFormat("#0");
    private final DecimalFormat df3 = new DecimalFormat("#0.0");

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
        loadCurrentSettings();
        setupListeners();
        updateEducationalNotes();
        updateChart();
    }

    private void initViews() {
        radioGroupMethod = findViewById(R.id.radio_group_method);
        radioLtTrimp = findViewById(R.id.radio_lt_trimp);
        radioBanister = findViewById(R.id.radio_banister);
        radioItrimp = findViewById(R.id.radio_itrimp);
        calibrationSlider = findViewById(R.id.calibration_slider);
        tvCalibrationValue = findViewById(R.id.tv_calibration_value);
        tvCalibrationRange = findViewById(R.id.tv_calibration_range);
        sliderTestHr = findViewById(R.id.slider_test_hr);
        tvTestPai = findViewById(R.id.tv_test_pai);
        chartContainer = findViewById(R.id.chart_container);
        tvEducationalNotes = findViewById(R.id.tv_educational_notes);
        tvReferences = findViewById(R.id.tv_references);
        btnSave = findViewById(R.id.btn_save);

        tvCalibrationRange.setText(String.format("Range: %.1f - %.1f",
                AppConstants.ScientificRanges.PAI_CALIBRATION_MIN,
                AppConstants.ScientificRanges.PAI_CALIBRATION_MAX));
    }

    private void loadCurrentSettings() {
        // Load method preference (default to LT-TRIMP)
        String method = settingsManager.getPaiMethod();

        // Set slider range first
        calibrationSlider.setValueFrom(0.1f);
        calibrationSlider.setValueTo(1.0f);

        // Set method-specific default calibration
        float defaultCalibration;
        switch (method) {
            case "banister":
                radioBanister.setChecked(true);
                defaultCalibration = 0.25f;
                break;
            case "itrimp":
                radioItrimp.setChecked(true);
                defaultCalibration = 0.2f;
                break;
            case "lttrimp":
            default:
                radioLtTrimp.setChecked(true);
                defaultCalibration = 0.3f;
                break;
        }

        // Load saved calibration or use default
        float savedCalibration = (float) settingsManager.getPaiCalibration();
        if (savedCalibration >= 0.1f && savedCalibration <= 1.0f) {
            calibrationSlider.setValue(savedCalibration);
        } else {
            calibrationSlider.setValue(defaultCalibration);
        }
        tvCalibrationValue.setText(df2.format(calibrationSlider.getValue()));

        // Set test HR range based on global values
        int hrRest = settingsManager.getManualRHR();
        int hrMax = settingsManager.getManualHrmax();
        sliderTestHr.setValueFrom(hrRest);
        sliderTestHr.setValueTo(hrMax);
        int testHr = (hrRest + hrMax) / 2;
        sliderTestHr.setValue(testHr);
        updateTestPai(testHr);

        // Set references
        tvReferences.setText("References:\n• PAI concept: Nes, B. M. et al. (2013)");
    }

    private void setupListeners() {
        radioGroupMethod.setOnCheckedChangeListener((group, checkedId) -> {
            // Set method-specific default calibration
            if (checkedId == R.id.radio_lt_trimp) {
                calibrationSlider.setValue(0.3f);
            } else if (checkedId == R.id.radio_banister) {
                calibrationSlider.setValue(0.25f);
            } else if (checkedId == R.id.radio_itrimp) {
                calibrationSlider.setValue(0.2f);
            }
            tvCalibrationValue.setText(df2.format(calibrationSlider.getValue()));
            updateTestPai((int) sliderTestHr.getValue());
            updateChart();
        });

        calibrationSlider.addOnChangeListener((slider, value, fromUser) -> {
            if (fromUser) {
                tvCalibrationValue.setText(df2.format(value));
                updateTestPai((int) sliderTestHr.getValue());
                updateChart();
            }
        });

        sliderTestHr.addOnChangeListener((slider, value, fromUser) -> {
            if (fromUser) {
                updateTestPai((int) value);
                updateChart();
            }
        });

        btnSave.setOnClickListener(v -> saveSettings());
    }

    private void updateTestPai(int testHr) {
        int hrRest = settingsManager.getManualRHR();
        int hrMax = settingsManager.getManualHrmax();
        int fitness = settingsManager.getFitnessLevel();

        // Get base load from selected method
        double baseLoad = calculateBaseLoad(testHr, hrRest, hrMax, fitness);

        // Apply calibration factor
        double calibration = calibrationSlider.getValue();
        double pai = baseLoad * calibration * 100; // Scale to 0-100 range

        tvTestPai.setText("PAI: " + df3.format(pai));
    }

    private double calculateBaseLoad(int testHr, int hrRest, int hrMax, int fitness) {
        boolean isFemale = "female".equals(settingsManager.getGender());

        if (radioLtTrimp.isChecked()) {
            // LT-TRIMP
            double hrLt = settingsManager.getHrLt();
            if (testHr <= hrLt) {
                if (hrLt - hrRest > 0) {
                    return 0.5 * (testHr - hrRest) / (hrLt - hrRest);
                } else {
                    return 0;
                }
            } else {
                double excess = (testHr - hrLt) / (double)(hrMax - hrLt);
                double sexFactor = isFemale ? 0.86 : 0.64;
                double bValue = isFemale ? 1.67 : 1.92;
                return 0.5 + sexFactor * excess * Math.exp(bValue * excess);
            }
        } else if (radioBanister.isChecked()) {
            // Banister TRIMP
            double hrRatio = (testHr - hrRest) / (double)(hrMax - hrRest);
            double a = isFemale ? 0.86 : 0.64;
            double b = settingsManager.getBanisterB();
            return hrRatio * a * Math.exp(b * hrRatio);
        } else {
            // iTRIMP
            double hrRatio = (testHr - hrRest) / (double)(hrMax - hrRest);
            double b = settingsManager.getItrimpB();
            return hrRatio * Math.exp(b * hrRatio);
        }
    }

    private void updateChart() {
        // Clear previous chart
        chartContainer.removeAllViews();

        // Create and configure chart view
        TrimpChartView chartView = new TrimpChartView(this);

        // Get values from SettingsManager (not from sliders)
        int hrRest = settingsManager.getManualRHR();
        int hrMax = settingsManager.getManualHrmax();
        int fitness = settingsManager.getFitnessLevel();
        boolean isFemale = "female".equals(settingsManager.getGender());

        // Build configuration
        ChartConfig config = new ChartConfig();
        config.mode = ChartConfig.ChartMode.PAI;
        config.hrRest = hrRest;
        config.hrMax = hrMax;
        config.hrLt = (int) settingsManager.getHrLt(); // For LT-TRIMP base mode
        config.fitness = fitness;
        config.testHr = (int) sliderTestHr.getValue();
        config.isFemale = isFemale;

        // Add method-specific parameters for base methods
        config.banisterA = isFemale ? 0.86 : 0.64;
        config.banisterB = settingsManager.getBanisterB();
        config.itrimpB = settingsManager.getItrimpB();

        // PAI-specific parameters
        config.paiCalibration = calibrationSlider.getValue();

        // Determine base method
        if (radioLtTrimp.isChecked()) {
            config.paiBaseMode = ChartConfig.ChartMode.LT_TRIMP;
        } else if (radioBanister.isChecked()) {
            config.paiBaseMode = ChartConfig.ChartMode.BANISTER;
        } else {
            config.paiBaseMode = ChartConfig.ChartMode.ITRIMP;
        }

        chartView.setConfig(config);

        // Add to container with LayoutParams
        chartContainer.addView(chartView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT));
    }

    private String getSelectedMethodName() {
        if (radioLtTrimp.isChecked()) return "LT-TRIMP";
        if (radioBanister.isChecked()) return "Banister";
        return "iTRIMP";
    }

    private void updateEducationalNotes() {
        String notes =
                "• PAI scales any TRIMP method to a 0-100 scale\n" +
                        "• Method-specific defaults:\n" +
                        "  - LT-TRIMP: 0.30\n" +
                        "  - Banister: 0.25\n" +
                        "  - iTRIMP: 0.20\n" +
                        "• Range: 0.1-1.0 (higher = more PAI per unit load)\n" +
                        "• Target: 100 PAI per week for maintenance\n\n" +
                        "Note: PAI uses the global parameters (HR_rest, HR_max, Fitness)\n" +
                        "from your other settings. Adjust those to see changes here.";

        tvEducationalNotes.setText(notes);
    }

    private void saveSettings() {
        try {
            // Save selected method
            String method;
            if (radioBanister.isChecked()) {
                method = "banister";
            } else if (radioItrimp.isChecked()) {
                method = "itrimp";
            } else {
                method = "lttrimp";
            }
            settingsManager.setPaiMethod(method);

            // Save calibration factor
            double calibration = calibrationSlider.getValue();
            settingsManager.setPaiCalibration(calibration);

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