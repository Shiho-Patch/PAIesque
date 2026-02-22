package org.ojrandom.paiesque.settings;

import android.os.Bundle;
import android.view.MenuItem;
import android.widget.Button;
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

/**
 * PAI Settings Activity
 * Educational interface for PAI-like score calibration
 */
public class PAISettingsActivity extends AppCompatActivity {

    private static final String TAG = "PAISettingsActivity";

    private SettingsManager settingsManager;
    private DataManager dataManager;

    // UI Elements
    private TextView tvExplanation;
    private Slider calibrationSlider;
    private TextView tvCalibrationValue;
    private TextView tvCalibrationRange;
    private TextView tvCalibrationScientific;
    private TextView tvCurrentFitness;
    private Button btnSave;
    private TextView tvReferences;

    // Formatters
    private final DecimalFormat df2 = new DecimalFormat("#.##");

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
        updateScientificDisplay();
    }

    private void initViews() {
        tvExplanation = findViewById(R.id.tv_explanation);
        calibrationSlider = findViewById(R.id.calibration_slider);
        tvCalibrationValue = findViewById(R.id.tv_calibration_value);
        tvCalibrationRange = findViewById(R.id.tv_calibration_range);
        tvCalibrationScientific = findViewById(R.id.tv_calibration_scientific);
        tvCurrentFitness = findViewById(R.id.tv_current_fitness);
        btnSave = findViewById(R.id.btn_save);
        tvReferences = findViewById(R.id.tv_references);

        // Set explanation
        tvExplanation.setText(
                "PAI (Personal Activity Intelligence) is a simplified score derived from the Cheng formula.\n" +
                        "The calibration factor scales Cheng load to produce PAI-like values (target 100 PAI/week)."
        );
    }

    private void loadCurrentSettings() {
        // Load current calibration value (SettingsManager already clamps it)
        double currentCalibration = settingsManager.getPaiCalibration();

        // Double-check it's within slider range
        double min = AppConstants.ScientificRanges.PAI_CALIBRATION_MIN;
        double max = AppConstants.ScientificRanges.PAI_CALIBRATION_MAX;
        if (currentCalibration < min) currentCalibration = min;
        if (currentCalibration > max) currentCalibration = max;

        calibrationSlider.setValue((float) currentCalibration);
        updateCalibrationDisplay(currentCalibration);

        // Set slider range
        calibrationSlider.setValueTo((float) max);
        calibrationSlider.setValueFrom((float) min);

        // Update range text
        tvCalibrationRange.setText(String.format("Typical range: %.1f - %.1f", min, max));
    }

    private void setupListeners() {
        calibrationSlider.addOnChangeListener((slider, value, fromUser) -> {
            if (fromUser) {
                updateCalibrationDisplay(value);
            }
        });

        btnSave.setOnClickListener(v -> saveSettings());
    }

    private void updateCalibrationDisplay(double calibration) {
        tvCalibrationValue.setText(df2.format(calibration));
    }

    private void updateScientificDisplay() {
        // Show current fitness level for information only (not for default)
        int fitness = settingsManager.getFitnessLevel();
        String fitnessName = settingsManager.getFitnessLevelName();
        tvCurrentFitness.setText(String.format("Your fitness: %s (%d%%)", fitnessName, fitness));

        tvCalibrationScientific.setText(
                "The PAI factor scales Cheng load to produce PAI-like scores.\n\n" +
                        "• Lower values (0.1-0.2): Lower PAI scores per unit load\n" +
                        "• Medium values (0.3): Balanced calibration\n" +
                        "• Higher values (0.4-0.5): Higher PAI scores per unit load\n\n" +
                        "Default: 0.3"
        );

        // References
        tvReferences.setText(
                "References:\n" +
                        "• PAI concept: Nes, B. M. et al. (2013). American Journal of Medicine, 126(10), 900-908.\n" +
                        "• Calibration based on Cheng load scaling to approximate PAI values."
        );
    }

    private void saveSettings() {
        try {
            double calibration = calibrationSlider.getValue();
            settingsManager.setPaiCalibration(calibration);

            // Mark settings as changed to trigger recalculation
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