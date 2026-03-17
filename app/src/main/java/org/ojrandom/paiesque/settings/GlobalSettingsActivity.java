package org.ojrandom.paiesque.settings;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;

import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.slider.Slider;
import com.google.android.material.textfield.TextInputEditText;

import org.ojrandom.paiesque.PaiesqueApplication;
import org.ojrandom.paiesque.R;
import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.managers.DataManager;
import org.ojrandom.paiesque.managers.SettingsManager;
import org.ojrandom.paiesque.logging.AppLogger;

import java.text.DecimalFormat;

/**
 * Global Heart Rate Settings Activity
 * Replaces the old SettingsActivity with comprehensive educational settings
 */
public class GlobalSettingsActivity extends AppCompatActivity {

    private static final String TAG = "GlobalSettingsActivity";

    private SettingsManager settingsManager;
    private DataManager dataManager;

    // Flags to prevent recursive slider updates
    private boolean isUpdatingRhrSlider = false;
    private boolean isUpdatingHrmaxSlider = false;

    // UI Elements
    private TextInputEditText etAge;
    private MaterialButtonToggleGroup genderToggle;
    private Slider fitnessSlider;
    private TextView tvFitnessValue;

    // RHR Section
    private RadioGroup rhrModeGroup;
    private RadioButton rbRhrAppCalculated;
    private RadioButton rbRhrManual;
    private TextView tvRhrAppValue;
    private Slider rhrManualSlider;
    private TextView tvRhrManualValue;
    private TextView tvRhrScientificNote;

    // HRmax Section
    private RadioGroup hrmaxModeGroup;
    private RadioButton rbHrmaxManual;
    private RadioButton rbHrmaxShargal;
    private RadioButton rbHrmaxTanaka;
    private RadioButton rbHrmaxHunt;
    private RadioButton rbHrmaxFox;
    private Slider hrmaxManualSlider;
    private TextView tvHrmaxManualValue;
    private TextView tvHrmaxShargalValue;
    private TextView tvHrmaxTanakaValue;
    private TextView tvHrmaxHuntValue;
    private TextView tvHrmaxFoxValue;
    private TextView tvHrmaxScientificNote;

    // Save Button
    private Button btnSave;

    // Trend Windows Section
    private Slider sliderAcuteWindow;
    private TextView tvAcuteWindowValue;
    private Slider sliderChronicWindow;
    private TextView tvChronicWindowValue;
    private LinearLayout headerTrendEvidence;
    private LinearLayout contentTrendEvidence;
    private TextView tvExpandIndicatorTrend;
    private boolean isTrendEvidenceExpanded = false;

    // Formatters
    private final DecimalFormat df1 = new DecimalFormat("#.#");
    private final DecimalFormat df2 = new DecimalFormat("#.##");

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_global_settings);

        // Set up toolbar
        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setTitle("Global Heart Rate Settings");
        }

        // Initialize managers
        PaiesqueApplication app = (PaiesqueApplication) getApplication();
        dataManager = app.getDataManager();
        settingsManager = dataManager.getSettingsManager();

        initViews();
        loadCurrentSettings();
        setupListeners();
        updateAllDisplays();
    }

    private void initViews() {
        // Profile section
        etAge = findViewById(R.id.et_age);
        genderToggle = findViewById(R.id.gender_toggle);
        fitnessSlider = findViewById(R.id.fitness_slider);
        tvFitnessValue = findViewById(R.id.tv_fitness_value);

        // RHR section
        rhrModeGroup = findViewById(R.id.rhr_mode_group);
        rbRhrAppCalculated = findViewById(R.id.rb_rhr_app_calculated);
        rbRhrManual = findViewById(R.id.rb_rhr_manual);
        tvRhrAppValue = findViewById(R.id.tv_rhr_app_value);
        rhrManualSlider = findViewById(R.id.rhr_manual_slider);
        tvRhrManualValue = findViewById(R.id.tv_rhr_manual_value);
        tvRhrScientificNote = findViewById(R.id.tv_rhr_scientific_note);

        // HRmax section
        hrmaxModeGroup = findViewById(R.id.hrmax_mode_group);
        rbHrmaxManual = findViewById(R.id.rb_hrmax_manual);
        rbHrmaxShargal = findViewById(R.id.rb_hrmax_shargal);
        rbHrmaxTanaka = findViewById(R.id.rb_hrmax_tanaka);
        rbHrmaxHunt = findViewById(R.id.rb_hrmax_hunt);
        rbHrmaxFox = findViewById(R.id.rb_hrmax_fox);
        hrmaxManualSlider = findViewById(R.id.hrmax_manual_slider);
        tvHrmaxManualValue = findViewById(R.id.tv_hrmax_manual_value);
        tvHrmaxShargalValue = findViewById(R.id.tv_hrmax_shargal_value);
        tvHrmaxTanakaValue = findViewById(R.id.tv_hrmax_tanaka_value);
        tvHrmaxHuntValue = findViewById(R.id.tv_hrmax_hunt_value);
        tvHrmaxFoxValue = findViewById(R.id.tv_hrmax_fox_value);
        tvHrmaxScientificNote = findViewById(R.id.tv_hrmax_scientific_note);

        // Trend Windows
        sliderAcuteWindow = findViewById(R.id.slider_acute_window);
        tvAcuteWindowValue = findViewById(R.id.tv_acute_window_value);
        sliderChronicWindow = findViewById(R.id.slider_chronic_window);
        tvChronicWindowValue = findViewById(R.id.tv_chronic_window_value);
        headerTrendEvidence = findViewById(R.id.header_trend_evidence);
        contentTrendEvidence = findViewById(R.id.content_trend_evidence);
        tvExpandIndicatorTrend = findViewById(R.id.tv_expand_indicator_trend);

        // Save button
        btnSave = findViewById(R.id.btn_save);
    }

    private void loadCurrentSettings() {
        // Profile
        etAge.setText(String.valueOf(settingsManager.getAge()));

        int genderButtonId = "female".equals(settingsManager.getGender()) ?
                R.id.btn_female : R.id.btn_male;
        genderToggle.check(genderButtonId);

        fitnessSlider.setValue(settingsManager.getFitnessLevel());

        // RHR mode
        String rhrMode = settingsManager.getRhrMode();
        if ("app_calculated".equals(rhrMode)) {
            rbRhrAppCalculated.setChecked(true);
        } else {
            rbRhrManual.setChecked(true);
        }

        // FIX: Set manual RHR slider value AND update the display text
        int manualRhr = settingsManager.getManualRHR();
        rhrManualSlider.setValue(manualRhr);
        tvRhrManualValue.setText(String.valueOf(manualRhr));

        // HRmax mode
        String hrmaxMode = settingsManager.getHrmaxMode();
        int hrmaxButtonId = R.id.rb_hrmax_shargal; // default
        switch (hrmaxMode) {
            case "manual": hrmaxButtonId = R.id.rb_hrmax_manual; break;
            case "shargal": hrmaxButtonId = R.id.rb_hrmax_shargal; break;
            case "tanaka": hrmaxButtonId = R.id.rb_hrmax_tanaka; break;
            case "hunt": hrmaxButtonId = R.id.rb_hrmax_hunt; break;
            case "fox": hrmaxButtonId = R.id.rb_hrmax_fox; break;
        }
        hrmaxModeGroup.check(hrmaxButtonId);

        // FIX: Set manual HRmax slider value AND update the display text
        int manualHrmax = settingsManager.getManualHrmax();
        hrmaxManualSlider.setValue(manualHrmax);
        tvHrmaxManualValue.setText(String.valueOf(manualHrmax));

        // Load trend window settings
        sliderAcuteWindow.setValue(settingsManager.getRhrHrvAcuteWindow());
        tvAcuteWindowValue.setText(settingsManager.getRhrHrvAcuteWindow() + " days");

        sliderChronicWindow.setValue(settingsManager.getRhrHrvChronicWindow());
        tvChronicWindowValue.setText(settingsManager.getRhrHrvChronicWindow() + " days");
    }

    private void setupListeners() {
        // Age change
        etAge.setOnFocusChangeListener((v, hasFocus) -> {
            if (!hasFocus) {
                updateHrmaxFormulaValues();
                updateRhrScientificNote();

                // If a formula is currently selected (not manual), update the manual slider
                if (!rbHrmaxManual.isChecked()) {
                    updateHrmaxManualSliderFromSelectedFormula();
                }
            }
        });

        // Gender toggle
        genderToggle.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (isChecked) {
                updateHrmaxFormulaValues();
                updateBanisterNote();

                // If a formula is currently selected (not manual), update the manual slider
                if (!rbHrmaxManual.isChecked()) {
                    updateHrmaxManualSliderFromSelectedFormula();
                }
            }
        });

        // Fitness slider
        fitnessSlider.addOnChangeListener((slider, value, fromUser) -> {
            updateFitnessLabel((int) value);
            if (fromUser) {
                updateRhrScientificNote();

                // If app-calculated RHR is selected, update the manual slider
                if (rbRhrAppCalculated.isChecked()) {
                    updateRhrManualSliderFromAppCalculated();
                }
            }
        });

        // RHR mode radio group
        rhrModeGroup.setOnCheckedChangeListener((group, checkedId) -> {
            updateRhrModeVisibility();
            // When app-calculated is selected, update the manual slider to show the calculated value
            if (checkedId == R.id.rb_rhr_app_calculated) {
                updateRhrManualSliderFromAppCalculated();
            }
        });

        // RHR manual slider - with flag to prevent recursion
        rhrManualSlider.addOnChangeListener((slider, value, fromUser) -> {
            if (!isUpdatingRhrSlider && fromUser) {
                tvRhrManualValue.setText(String.valueOf((int) value));
            }
        });

        // HRmax mode radio group
        hrmaxModeGroup.setOnCheckedChangeListener((group, checkedId) -> {
            updateHrmaxModeVisibility();
            // When a formula is selected, update the manual slider to show the calculated value
            if (checkedId != R.id.rb_hrmax_manual) {
                updateHrmaxManualSliderFromSelectedFormula();
            }
        });

        // HRmax manual slider - with flag to prevent recursion
        hrmaxManualSlider.addOnChangeListener((slider, value, fromUser) -> {
            if (!isUpdatingHrmaxSlider && fromUser) {
                tvHrmaxManualValue.setText(String.valueOf((int) value));
            }
        });

        // Acute window slider
        sliderAcuteWindow.addOnChangeListener((slider, value, fromUser) -> {
            if (fromUser) {
                int days = (int) value;
                tvAcuteWindowValue.setText(days + " days");
            }
        });

        // Chronic window slider
        sliderChronicWindow.addOnChangeListener((slider, value, fromUser) -> {
            if (fromUser) {
                int days = (int) value;
                tvChronicWindowValue.setText(days + " days");
            }
        });

        // Expandable scientific evidence
        headerTrendEvidence.setOnClickListener(v -> {
            isTrendEvidenceExpanded = !isTrendEvidenceExpanded;
            contentTrendEvidence.setVisibility(isTrendEvidenceExpanded ? View.VISIBLE : View.GONE);
            tvExpandIndicatorTrend.setText(isTrendEvidenceExpanded ? "▼" : "▶");
        });

        // Save button
        btnSave.setOnClickListener(v -> saveSettings());

        // Age change - use TextWatcher for immediate response
        etAge.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(android.text.Editable s) {
                if (s.length() > 0) {
                    updateHrmaxFormulaValues();
                    updateRhrScientificNote();

                    // If a formula is currently selected (not manual), update the manual slider
                    if (!rbHrmaxManual.isChecked()) {
                        updateHrmaxManualSliderFromSelectedFormula();
                    }
                }
            }
        });
    }

    private void updateAllDisplays() {
        updateFitnessLabel(settingsManager.getFitnessLevel());
        updateRhrModeVisibility();
        updateHrmaxModeVisibility();
        updateHrmaxFormulaValues();
        updateRhrScientificNote();
        updateHrmaxScientificNote();
        updateBanisterNote();
        updateAppCalculatedRhr();
    }

    private void updateFitnessLabel(int fitness) {
        String label;
        if (fitness < 25) label = "Untrained";
        else if (fitness < 50) label = "Recreational";
        else if (fitness < 75) label = "Trained";
        else label = "Elite";

        tvFitnessValue.setText(String.format("%s (%d%%)", label, fitness));
    }

    private void updateRhrModeVisibility() {
        boolean isManual = rbRhrManual.isChecked();
        rhrManualSlider.setEnabled(isManual);
        tvRhrManualValue.setEnabled(isManual);

        if (!isManual) {
            updateAppCalculatedRhr();
        }
    }

    private void updateAppCalculatedRhr() {
        // Get app-calculated RHR value with descriptive text
        String rhrDisplay = getAppCalculatedRhrDisplay();
        tvRhrAppValue.setText(rhrDisplay);
    }

    /**
     * Get the app-calculated RHR value from RHR_VALUES table
     * Returns a formatted string with the average and number of days
     */
    private String getAppCalculatedRhrDisplay() {
        SQLiteDatabase db = dataManager.getPaiesqueDBManager().getWritableDatabase();
        if (db == null) return "Database not available";

        // Get the most recent 30 days of RHR values
        String sql = "SELECT RHR_VALUE FROM " + AppConstants.PaiesqueTables.RHR_VALUES +
                " ORDER BY LOCAL_DATE DESC LIMIT 30";

        double sum = 0;
        int count = 0;

        try (Cursor cursor = db.rawQuery(sql, null)) {
            while (cursor.moveToNext()) {
                sum += cursor.getInt(0);
                count++;
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error querying RHR values", e);
            return "Error reading data";
        }

        if (count == 0) {
            return "No RHR data available";
        }

        int avg = (int) Math.round(sum / count);

        if (count >= 7) {
            return String.format("%d bpm (based on %d days)", avg, count);
        } else {
            return String.format("%d bpm (limited data: %d days)", avg, count);
        }
    }

    /**
     * Get the raw numeric app-calculated RHR value
     */
    private int getAppCalculatedRhrValue() {
        SQLiteDatabase db = dataManager.getPaiesqueDBManager().getWritableDatabase();
        if (db == null) return 0;

        String sql = "SELECT RHR_VALUE FROM " + AppConstants.PaiesqueTables.RHR_VALUES +
                " ORDER BY LOCAL_DATE DESC LIMIT 30";

        double sum = 0;
        int count = 0;

        try (Cursor cursor = db.rawQuery(sql, null)) {
            while (cursor.moveToNext()) {
                sum += cursor.getInt(0);
                count++;
            }
        } catch (Exception e) {
            AppLogger.e(TAG, "Error querying RHR values", e);
            return 0;
        }

        if (count == 0) return 0;
        return (int) Math.round(sum / count);
    }

    /**
     * Update the manual RHR slider to show the app-calculated value
     */
    private void updateRhrManualSliderFromAppCalculated() {
        int calculatedValue = getAppCalculatedRhrValue();
        if (calculatedValue > 0) {
            // Update slider without triggering the listener
            isUpdatingRhrSlider = true;
            try {
                rhrManualSlider.setValue(calculatedValue);
                tvRhrManualValue.setText(String.valueOf(calculatedValue));
            } finally {
                isUpdatingRhrSlider = false;
            }
        }
    }

    private void updateRhrScientificNote() {
        int fitness = (int) fitnessSlider.getValue();
        String range;
        if (fitness < 25) {
            range = "70-75 bpm (Untrained)";
        } else if (fitness < 50) {
            range = "60-70 bpm (Recreational)";
        } else if (fitness < 75) {
            range = "50-60 bpm (Trained)";
        } else {
            range = "40-50 bpm (Elite)";
        }

        String note = String.format(
                "Scientific reference: Astrand et al. (2003)\n" +
                        "Your fitness level suggests: %s", range);
        tvRhrScientificNote.setText(note);
    }

    private void updateHrmaxModeVisibility() {
        boolean isManual = rbHrmaxManual.isChecked();
        hrmaxManualSlider.setEnabled(isManual);
        tvHrmaxManualValue.setEnabled(isManual);
    }

    private void updateHrmaxFormulaValues() {
        int age;
        try {
            age = Integer.parseInt(etAge.getText().toString());
        } catch (NumberFormatException e) {
            age = 40;
        }

        boolean isFemale = genderToggle.getCheckedButtonId() == R.id.btn_female;

        // Shargal formula
        int shargal;
        if (isFemale) {
            shargal = (int) Math.round(AppConstants.ScientificRanges.SHARGAL_FEMALE_INTERCEPT -
                    AppConstants.ScientificRanges.SHARGAL_FEMALE_SLOPE * age);
        } else {
            shargal = (int) Math.round(AppConstants.ScientificRanges.SHARGAL_MALE_INTERCEPT -
                    AppConstants.ScientificRanges.SHARGAL_MALE_SLOPE * age);
        }
        tvHrmaxShargalValue.setText(String.valueOf(shargal));

        // Tanaka formula
        int tanaka = (int) Math.round(AppConstants.ScientificRanges.TANAKA_INTERCEPT -
                AppConstants.ScientificRanges.TANAKA_SLOPE * age);
        tvHrmaxTanakaValue.setText(String.valueOf(tanaka));

        // HUNT formula
        int hunt = (int) Math.round(AppConstants.ScientificRanges.HUNT_INTERCEPT -
                AppConstants.ScientificRanges.HUNT_SLOPE * age);
        tvHrmaxHuntValue.setText(String.valueOf(hunt));

        // Fox formula
        int fox = 220 - age;
        tvHrmaxFoxValue.setText(String.valueOf(fox));

        // Update manual slider range
        int minHrmax = Math.min(120, shargal - 30);
        int maxHrmax = Math.max(210, shargal + 30);
        hrmaxManualSlider.setValueTo(maxHrmax);
        hrmaxManualSlider.setValueFrom(minHrmax);
    }

    /**
     * Update the manual slider to show the value from the currently selected formula
     */
    private void updateHrmaxManualSliderFromSelectedFormula() {
        int age;
        try {
            age = Integer.parseInt(etAge.getText().toString());
        } catch (NumberFormatException e) {
            age = 40;
        }

        boolean isFemale = genderToggle.getCheckedButtonId() == R.id.btn_female;
        int calculatedValue = 0;

        if (rbHrmaxShargal.isChecked()) {
            if (isFemale) {
                calculatedValue = (int) Math.round(AppConstants.ScientificRanges.SHARGAL_FEMALE_INTERCEPT -
                        AppConstants.ScientificRanges.SHARGAL_FEMALE_SLOPE * age);
            } else {
                calculatedValue = (int) Math.round(AppConstants.ScientificRanges.SHARGAL_MALE_INTERCEPT -
                        AppConstants.ScientificRanges.SHARGAL_MALE_SLOPE * age);
            }
        } else if (rbHrmaxTanaka.isChecked()) {
            calculatedValue = (int) Math.round(AppConstants.ScientificRanges.TANAKA_INTERCEPT -
                    AppConstants.ScientificRanges.TANAKA_SLOPE * age);
        } else if (rbHrmaxHunt.isChecked()) {
            calculatedValue = (int) Math.round(AppConstants.ScientificRanges.HUNT_INTERCEPT -
                    AppConstants.ScientificRanges.HUNT_SLOPE * age);
        } else if (rbHrmaxFox.isChecked()) {
            calculatedValue = 220 - age;
        }

        if (calculatedValue > 0) {
            // Update slider without triggering the listener
            isUpdatingHrmaxSlider = true;
            try {
                hrmaxManualSlider.setValue(calculatedValue);
                tvHrmaxManualValue.setText(String.valueOf(calculatedValue));
            } finally {
                isUpdatingHrmaxSlider = false;
            }
        }
    }

    private void updateHrmaxScientificNote() {
        String note =
                "ⓘ Scientific Note: All formulas have standard error ±10-12 bpm.\n" +
                        "Individual variation is normal and expected.\n" +
                        "References: Tanaka (2001), Shargal (2015), Nes (2013)";
        tvHrmaxScientificNote.setText(note);
    }

    private void updateBanisterNote() {
        boolean isFemale = genderToggle.getCheckedButtonId() == R.id.btn_female;
        double banisterB = isFemale ?
                AppConstants.ScientificRanges.BANISTER_B_FEMALE :
                AppConstants.ScientificRanges.BANISTER_B_MALE;

        // This would update a note in Banister settings, but we're in Global Settings
        // So just log it for now
        AppLogger.d(TAG, "Banister b for current gender: " + banisterB);
    }

    private void saveSettings() {
        try {
            // Save age
            int age;
            try {
                age = Integer.parseInt(etAge.getText().toString());
                if (age < 18 || age > 100) {
                    Toast.makeText(this, "Age must be between 18 and 100", Toast.LENGTH_SHORT).show();
                    return;
                }
            } catch (NumberFormatException e) {
                Toast.makeText(this, "Please enter a valid age", Toast.LENGTH_SHORT).show();
                return;
            }
            settingsManager.setAge(age);

            // Save gender
            String gender = genderToggle.getCheckedButtonId() == R.id.btn_female ? "female" : "male";
            settingsManager.setGender(gender);

            // Save fitness level
            int fitness = (int) fitnessSlider.getValue();
            settingsManager.setFitnessLevel(fitness);

            // Save RHR mode and value
            String rhrMode = rbRhrAppCalculated.isChecked() ? "app_calculated" : "manual";
            settingsManager.setRhrMode(rhrMode);
            settingsManager.setManualRHR((int) rhrManualSlider.getValue());

            // Save HRmax mode and value
            String hrmaxMode;
            if (rbHrmaxManual.isChecked()) hrmaxMode = "manual";
            else if (rbHrmaxShargal.isChecked()) hrmaxMode = "shargal";
            else if (rbHrmaxTanaka.isChecked()) hrmaxMode = "tanaka";
            else if (rbHrmaxHunt.isChecked()) hrmaxMode = "hunt";
            else hrmaxMode = "fox";

            settingsManager.setHrmaxMode(hrmaxMode);
            settingsManager.setManualHrmax((int) hrmaxManualSlider.getValue());

            // Save trend window settings
            settingsManager.setRhrHrvAcuteWindow((int) sliderAcuteWindow.getValue());
            settingsManager.setRhrHrvChronicWindow((int) sliderChronicWindow.getValue());

            // Reset method parameters to fitness-based defaults
            settingsManager.resetToFitnessDefaults();

            // No need to call markSettingsAsChanged() - the setters above
            // already reset timestamps in SettingsManager:
            // - Age, gender, fitness, RHR/HRmax, method params reset TRIMP timestamps
            // - Trend window settings reset RHR/HRV timestamps

            Toast.makeText(this, "Settings saved successfully", Toast.LENGTH_SHORT).show();

            // Return to previous activity
            setResult(RESULT_OK);
            finish();

        } catch (Exception e) {
            AppLogger.e(TAG, "Error saving settings", e);
            Toast.makeText(this, "Error saving settings: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public boolean onOptionsItemSelected(android.view.MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            onBackPressed();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
}