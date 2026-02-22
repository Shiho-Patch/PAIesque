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
 * Cheng TRIMP Settings Activity
 * Educational interface for Cheng formula parameters
 */
public class ChengSettingsActivity extends AppCompatActivity {

    private static final String TAG = "ChengSettingsActivity";

    private SettingsManager settingsManager;
    private DataManager dataManager;

    // UI Elements
    private TextView tvFormula;
    private Slider betaSlider;
    private TextView tvBetaValue;
    private TextView tvBetaRange;
    private TextView tvBetaScientific;
    private TextView tvCurrentFitness;
    private TextView tvFitnessDefault;
    private Button btnUseFitnessDefault;
    private Button btnSave;
    private TextView tvReferences;

    // Formatters
    private final DecimalFormat df3 = new DecimalFormat("#.###");

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_cheng_settings);

        // Set up toolbar
        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setTitle("Cheng TRIMP Settings");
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
        tvFormula = findViewById(R.id.tv_formula);
        betaSlider = findViewById(R.id.beta_slider);
        tvBetaValue = findViewById(R.id.tv_beta_value);
        tvBetaRange = findViewById(R.id.tv_beta_range);
        tvBetaScientific = findViewById(R.id.tv_beta_scientific);
        tvCurrentFitness = findViewById(R.id.tv_current_fitness);
        tvFitnessDefault = findViewById(R.id.tv_fitness_default);
        btnUseFitnessDefault = findViewById(R.id.btn_use_fitness_default);
        btnSave = findViewById(R.id.btn_save);
        tvReferences = findViewById(R.id.tv_references);

        // Set formula text with proper formatting
        tvFormula.setText("Load = k₁ × %VO₂ (below LT) OR\n" +
                "k₁ × LT% + k₂ × (%VO₂-LT%) × e^(β × (%VO₂-LT%))");
    }

    private void loadCurrentSettings() {
        // Load current beta value (SettingsManager already clamps it)
        double currentBeta = settingsManager.getChengBeta();

        // Double-check it's within slider range
        double min = AppConstants.ScientificRanges.CHENG_BETA_MIN;
        double max = AppConstants.ScientificRanges.CHENG_BETA_MAX;
        if (currentBeta < min) currentBeta = min;
        if (currentBeta > max) currentBeta = max;

        betaSlider.setValue((float) currentBeta);
        updateBetaDisplay(currentBeta);

        // Set slider range
        betaSlider.setValueTo((float) max);
        betaSlider.setValueFrom((float) min);

        // Update range text
        tvBetaRange.setText(String.format("Scientific range: %.3f - %.3f", min, max));
    }

    private void setupListeners() {
        betaSlider.addOnChangeListener((slider, value, fromUser) -> {
            if (fromUser) {
                updateBetaDisplay(value);
            }
        });

        btnUseFitnessDefault.setOnClickListener(v -> {
            double fitnessDefault = settingsManager.getFitnessBasedChengBeta();
            betaSlider.setValue((float) fitnessDefault);
            updateBetaDisplay(fitnessDefault);
            Toast.makeText(this, "Set to fitness-based default", Toast.LENGTH_SHORT).show();
        });

        btnSave.setOnClickListener(v -> saveSettings());
    }

    private void updateBetaDisplay(double beta) {
        tvBetaValue.setText(df3.format(beta));

        // Color code based on where it falls in the range
        double min = AppConstants.ScientificRanges.CHENG_BETA_MIN;
        double max = AppConstants.ScientificRanges.CHENG_BETA_MAX;
        double mid = (min + max) / 2;

        int color;
        if (beta < min + (max-min)/3) {
            color = ContextCompat.getColor(this, R.color.green);
        } else if (beta < min + 2*(max-min)/3) {
            color = ContextCompat.getColor(this, R.color.average_yellow);
        } else {
            color = ContextCompat.getColor(this, R.color.high_red);
        }
        tvBetaValue.setTextColor(color);
    }

    private void updateScientificDisplay() {
        // Show current fitness level
        int fitness = settingsManager.getFitnessLevel();
        String fitnessName = settingsManager.getFitnessLevelName();
        tvCurrentFitness.setText(String.format("Your fitness: %s (%d%%)", fitnessName, fitness));

        // Show fitness-based default
        double fitnessDefault = settingsManager.getFitnessBasedChengBeta();
        tvFitnessDefault.setText(String.format("Fitness-based default: β = %.3f", fitnessDefault));

        // Scientific explanation
        tvBetaScientific.setText(
                "β (beta) controls the exponential increase in load above the lactate threshold.\n\n" +
                        "• Untrained (β=0.04): 3.7× load growth from LT to max\n" +
                        "• Recreational (β=0.06): 5.5× load growth\n" +
                        "• Trained (β=0.085): 9.2× load growth\n" +
                        "• Elite (β=0.11): 14.6× load growth\n\n" +
                        "Higher β = greater weighting of high-intensity exercise"
        );

        // References
        tvReferences.setText(
                "References:\n" +
                        "• Cheng et al. (1992) International Journal of Sports Medicine, 13(7), 518-522.\n" +
                        "• Original constants: k₁=0.006, k₂=0.012\n" +
                        "• Fitness-dependent β values are an extension based on lactate growth factors"
        );
    }

    private void saveSettings() {
        try {
            double beta = betaSlider.getValue();
            settingsManager.setChengBeta(beta);

            // Mark settings as changed to trigger recalculation
            settingsManager.markSettingsAsChanged();

            Toast.makeText(this, "Cheng settings saved", Toast.LENGTH_SHORT).show();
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