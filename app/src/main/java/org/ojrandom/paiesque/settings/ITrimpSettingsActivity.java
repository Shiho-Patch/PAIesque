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
 * iTRIMP Settings Activity
 * Educational interface for individualized TRIMP parameters
 */
public class ITrimpSettingsActivity extends AppCompatActivity {

    private static final String TAG = "ITrimpSettingsActivity";

    private SettingsManager settingsManager;
    private DataManager dataManager;

    // UI Elements
    private TextView tvFormula;
    private Slider bSlider;
    private TextView tvBValue;
    private TextView tvBRange;
    private TextView tvBScientific;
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
        setContentView(R.layout.activity_itrimp_settings);

        // Set up toolbar
        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setTitle("iTRIMP Settings");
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
        bSlider = findViewById(R.id.b_slider);
        tvBValue = findViewById(R.id.tv_b_value);
        tvBRange = findViewById(R.id.tv_b_range);
        tvBScientific = findViewById(R.id.tv_b_scientific);
        tvCurrentFitness = findViewById(R.id.tv_current_fitness);
        tvFitnessDefault = findViewById(R.id.tv_fitness_default);
        btnUseFitnessDefault = findViewById(R.id.btn_use_fitness_default);
        btnSave = findViewById(R.id.btn_save);
        tvReferences = findViewById(R.id.tv_references);

        // Set formula text
        tvFormula.setText("iTRIMP = ∑ [Duration × HR Ratio × e^(b × HR Ratio)]");
    }

    private void loadCurrentSettings() {
        // Load current b value (SettingsManager already clamps it)
        double currentB = settingsManager.getItrimpB();

        // Double-check it's within slider range
        double min = AppConstants.ScientificRanges.ITRIMP_B_MIN;
        double max = AppConstants.ScientificRanges.ITRIMP_B_MAX;
        if (currentB < min) currentB = min;
        if (currentB > max) currentB = max;

        // Round to nearest valid step (0.01 increments from min)
        double step = 0.01;
        double steps = Math.round((currentB - min) / step);
        double roundedB = min + (steps * step);

        bSlider.setValue((float) roundedB);
        updateBDisplay(roundedB);

        // Set slider range
        bSlider.setValueTo((float) max);
        bSlider.setValueFrom((float) min);

        // Update range text
        tvBRange.setText(String.format("Scientific range: %.2f - %.2f (Stagno et al., 2007)", min, max));
    }

    private void setupListeners() {
        bSlider.addOnChangeListener((slider, value, fromUser) -> {
            if (fromUser) {
                // Value is already valid due to stepSize
                updateBDisplay(value);
            }
        });

        btnUseFitnessDefault.setOnClickListener(v -> {
            double fitnessDefault = settingsManager.getFitnessBasedItrimpB();
            // Round fitness default to valid step
            double min = AppConstants.ScientificRanges.ITRIMP_B_MIN;
            double step = 0.01;
            double steps = Math.round((fitnessDefault - min) / step);
            double roundedDefault = min + (steps * step);

            bSlider.setValue((float) roundedDefault);
            updateBDisplay(roundedDefault);
            Toast.makeText(this, "Set to fitness-based default", Toast.LENGTH_SHORT).show();
        });

        btnSave.setOnClickListener(v -> saveSettings());
    }

    private void updateBDisplay(double b) {
        tvBValue.setText(df2.format(b));

        // Color code based on where it falls in the range
        double min = AppConstants.ScientificRanges.ITRIMP_B_MIN;
        double max = AppConstants.ScientificRanges.ITRIMP_B_MAX;

        int color;
        if (b < 2.0) {
            color = ContextCompat.getColor(this, R.color.green);
        } else if (b < 3.0) {
            color = ContextCompat.getColor(this, R.color.average_yellow);
        } else {
            color = ContextCompat.getColor(this, R.color.high_red);
        }
        tvBValue.setTextColor(color);
    }

    private void updateScientificDisplay() {
        // Show current fitness level
        int fitness = settingsManager.getFitnessLevel();
        String fitnessName = settingsManager.getFitnessLevelName();
        tvCurrentFitness.setText(String.format("Your fitness: %s (%d%%)", fitnessName, fitness));

        // Show fitness-based default
        double fitnessDefault = settingsManager.getFitnessBasedItrimpB();
        tvFitnessDefault.setText(String.format("Fitness-based default: b = %.2f", fitnessDefault));

        // Scientific explanation
        tvBScientific.setText(
                "iTRIMP replaces fixed Banister coefficients with an individualized b coefficient\n" +
                        "derived from the lactate-heart rate relationship.\n\n" +
                        "• b = 1.5 (low lactate response)\n" +
                        "• b = 2.5 (moderate lactate response)\n" +
                        "• b = 4.0 (high lactate response)\n\n" +
                        "Higher fitness typically associated with higher b values (greater lactate tolerance)."
        );

        // References
        tvReferences.setText(
                "References:\n" +
                        "• Stagno, K. M., Thatcher, R., & van Someren, K. A. (2007). Journal of Sports Sciences, 25(6), 629-634.\n" +
                        "• Lucía, A., Hoyos, J., Pérez, M., & Chicharro, J. L. (2003). Medicine and Science in Sports and Exercise, 35(3), 520-528.\n" +
                        "• Manzi, V. et al. (2009). Journal of Strength and Conditioning Research, 23(4), 1259-1264."
        );
    }

    private void saveSettings() {
        try {
            double b = bSlider.getValue();
            settingsManager.setItrimpB(b);

            // Mark settings as changed to trigger recalculation
            settingsManager.markSettingsAsChanged();

            Toast.makeText(this, "iTRIMP settings saved", Toast.LENGTH_SHORT).show();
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