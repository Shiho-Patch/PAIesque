package org.ojrandom.paiesque.settings;

import android.os.Bundle;
import android.view.MenuItem;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.content.ContextCompat;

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
    private TextView tvFitnessDefault;
    private Button btnUseFitnessDefault;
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
        tvFitnessDefault = findViewById(R.id.tv_fitness_default);
        btnUseFitnessDefault = findViewById(R.id.btn_use_fitness_default);
        btnSave = findViewById(R.id.btn_save);
        tvReferences = findViewById(R.id.tv_references);

        // Set explanation
        tvExplanation.setText(
                "PAI (Personal Activity Intelligence) is a simplified score derived from the Cheng formula.\n" +
                        "The calibration factor scales Cheng load to produce PAI-like values (target 100 PAI/week)."
        );
    }

    private void loadCurrentSettings() {
        // Load current calibration value
        double currentCalibration = settingsManager.getPaiCalibration();
        calibrationSlider.setValue((float) currentCalibration);
        updateCalibrationDisplay(currentCalibration);

        // Set slider range
        calibrationSlider.setValueTo((float) AppConstants.ScientificRanges.PAI_CALIBRATION_MAX);
        calibrationSlider.setValueFrom((float) AppConstants.ScientificRanges.PAI_CALIBRATION_MIN);

        // Update range text
        tvCalibrationRange.setText(String.format("Typical range: %.2f - %.2f",
                AppConstants.ScientificRanges.PAI_CALIBRATION_MIN,
                AppConstants.ScientificRanges.PAI_CALIBRATION_MAX));
    }

    private void setupListeners() {
        calibrationSlider.addOnChangeListener((slider, value, fromUser) -> {
            if (fromUser) {
                updateCalibrationDisplay(value);
            }
        });

        btnUseFitnessDefault.setOnClickListener(v -> {
            double fitnessDefault = settingsManager.getFitnessBasedPaiCalibration();
            calibrationSlider.setValue((float) fitnessDefault);
            updateCalibrationDisplay(fitnessDefault);
            Toast.makeText(this, "Set to fitness-based default", Toast.LENGTH_SHORT).show();
        });

        btnSave.setOnClickListener(v -> saveSettings());
    }

    private void updateCalibrationDisplay(double calibration) {
        tvCalibrationValue.setText(df2.format(calibration));

        // Color code based on fitness level suggestion
        double fitnessDefault = settingsManager.getFitnessBasedPaiCalibration();
        double deviation = Math.abs(calibration - fitnessDefault) / fitnessDefault;

        int color;
        if (deviation < 0.1) {
            color = ContextCompat.getColor(this, R.color.green);
        } else if (deviation < 0.2) {
            color = ContextCompat.getColor(this, R.color.average_yellow);
        } else {
            color = ContextCompat.getColor(this, R.color.high_red);
        }
        tvCalibrationValue.setTextColor(color);
    }

    private void updateScientificDisplay() {
        // Show current fitness level
        int fitness = settingsManager.getFitnessLevel();
        String fitnessName = settingsManager.getFitnessLevelName();
        tvCurrentFitness.setText(String.format("Your fitness: %s (%d%%)", fitnessName, fitness));

        // Show fitness-based default
        double fitnessDefault = settingsManager.getFitnessBasedPaiCalibration();
        tvFitnessDefault.setText(String.format("Fitness-based default: %.2f", fitnessDefault));

        // Scientific explanation
        tvCalibrationScientific.setText(
                "Higher calibration factors produce higher PAI scores for the same exercise intensity.\n\n" +
                        "• Untrained: 1.5 (lower PAI per unit load)\n" +
                        "• Recreational: 1.8\n" +
                        "• Trained: 2.1\n" +
                        "• Elite: 2.4 (higher PAI per unit load)\n\n" +
                        "Calibrated to target 100 PAI per week for maintenance dose."
        );

        // References
        tvReferences.setText(
                "References:\n" +
                        "• PAI concept: Nes, B. M. et al. (2013). American Journal of Medicine, 126(10), 900-908.\n" +
                        "• Calibration based on Cheng load scaling to approximate PAI values.\n" +
                        "• Fitness-dependent factors derived from lactate growth curves."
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
            Toast.makeText(this, "Error saving settings", Toast.LENGTH_SHORT).show();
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