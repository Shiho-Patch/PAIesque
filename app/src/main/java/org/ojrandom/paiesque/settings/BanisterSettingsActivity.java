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
 * Banister TRIMP Settings Activity
 * Educational interface for Banister formula parameters
 */
public class BanisterSettingsActivity extends AppCompatActivity {

    private static final String TAG = "BanisterSettingsActivity";

    private SettingsManager settingsManager;
    private DataManager dataManager;

    // UI Elements
    private TextView tvFormula;
    private TextView tvAValue;
    private TextView tvGenderNote;
    private Slider bSlider;
    private TextView tvBValue;
    private TextView tvBRange;
    private TextView tvBScientific;
    private TextView tvCurrentGender;
    private TextView tvGenderDefault;
    private Button btnUseGenderDefault;
    private Button btnSave;
    private TextView tvReferences;

    // Formatters
    private final DecimalFormat df2 = new DecimalFormat("#.##");

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_banister_settings);

        // Set up toolbar
        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setTitle("Banister TRIMP Settings");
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
        tvAValue = findViewById(R.id.tv_a_value);
        tvGenderNote = findViewById(R.id.tv_gender_note);
        bSlider = findViewById(R.id.b_slider);
        tvBValue = findViewById(R.id.tv_b_value);
        tvBRange = findViewById(R.id.tv_b_range);
        tvBScientific = findViewById(R.id.tv_b_scientific);
        tvCurrentGender = findViewById(R.id.tv_current_gender);
        tvGenderDefault = findViewById(R.id.tv_gender_default);
        btnUseGenderDefault = findViewById(R.id.btn_use_gender_default);
        btnSave = findViewById(R.id.btn_save);
        tvReferences = findViewById(R.id.tv_references);

        // Set formula text
        tvFormula.setText("TRIMP = Duration × %HRR × a × e^(b × %HRR)");
    }

    private void loadCurrentSettings() {
        // Get current gender
        String gender = settingsManager.getGender();
        boolean isFemale = "female".equals(gender);

        // Display fixed a coefficient
        double a = isFemale ? 0.86 : 0.64;
        tvAValue.setText(df2.format(a));
        tvGenderNote.setText(isFemale ? "♀ Female coefficients" : "♂ Male coefficients");

        // Load current b value (SettingsManager already clamps it)
        double currentB = settingsManager.getBanisterB();

        // Double-check it's within slider range
        double min = AppConstants.ScientificRanges.BANISTER_B_MIN;
        double max = AppConstants.ScientificRanges.BANISTER_B_MAX;
        if (currentB < min) currentB = min;
        if (currentB > max) currentB = max;

        bSlider.setValue((float) currentB);
        updateBDisplay(currentB);

        // Set slider range
        bSlider.setValueTo((float) max);
        bSlider.setValueFrom((float) min);

        // Update range text
        tvBRange.setText(String.format("Scientific range: %.2f - %.2f", min, max));
    }

    private void setupListeners() {
        bSlider.addOnChangeListener((slider, value, fromUser) -> {
            if (fromUser) {
                updateBDisplay(value);
            }
        });

        btnUseGenderDefault.setOnClickListener(v -> {
            double genderDefault = settingsManager.getGenderBasedBanisterB();
            bSlider.setValue((float) genderDefault);
            updateBDisplay(genderDefault);
            Toast.makeText(this, "Set to gender-based default", Toast.LENGTH_SHORT).show();
        });

        btnSave.setOnClickListener(v -> saveSettings());
    }

    private void updateBDisplay(double b) {
        tvBValue.setText(df2.format(b));

        // Color code based on proximity to gender default
        double genderDefault = settingsManager.getGenderBasedBanisterB();
        double deviation = Math.abs(b - genderDefault) / genderDefault;

        int color;
        if (deviation < 0.1) {
            color = ContextCompat.getColor(this, R.color.green);
        } else if (deviation < 0.2) {
            color = ContextCompat.getColor(this, R.color.average_yellow);
        } else {
            color = ContextCompat.getColor(this, R.color.high_red);
        }
        tvBValue.setTextColor(color);
    }

    private void updateScientificDisplay() {
        // Show current gender
        String gender = settingsManager.getGender();
        String genderDisplay = "female".equals(gender) ? "Female" : "Male";
        tvCurrentGender.setText(String.format("Your gender: %s", genderDisplay));

        // Show gender-based default
        double genderDefault = settingsManager.getGenderBasedBanisterB();
        tvGenderDefault.setText(String.format("Gender-based default: b = %.2f", genderDefault));

        // Scientific explanation
        tvBScientific.setText(
                "The b coefficient determines the exponential weighting of exercise intensity.\n\n" +
                        "• Male (a=0.64, b=1.92): Original Banister (1991) from male athletes\n" +
                        "• Female (a=0.86, b=1.67): Morton, Fitz-Clarke & Banister (1990)\n\n" +
                        "Higher b values give more weight to high-intensity exercise."
        );

        // References
        tvReferences.setText(
                "References:\n" +
                        "• Banister, E. W. (1991). In Physiological Testing of the High-Performance Athlete, pp. 403-424.\n" +
                        "• Morton, R. H., Fitz-Clarke, J. R., & Banister, E. W. (1990). Journal of Applied Physiology, 69(3), 1171-1177.\n" +
                        "• a coefficient fixed by sex, b adjustable within scientific range"
        );
    }

    private void saveSettings() {
        try {
            double b = bSlider.getValue();
            settingsManager.setBanisterB(b);

            // Mark settings as changed to trigger recalculation
            settingsManager.markSettingsAsChanged();

            Toast.makeText(this, "Banister settings saved", Toast.LENGTH_SHORT).show();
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