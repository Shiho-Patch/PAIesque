package org.ojrandom.paiesque;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.RadioGroup;
import android.widget.Spinner;
import android.widget.TableLayout;
import android.widget.TableRow;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.floatingactionbutton.FloatingActionButton;

import org.ojrandom.paiesque.data.SettingsRepository;

public class SettingsActivity extends AppCompatActivity {

    private static final String TAG = "SettingsActivity";

    private SettingsRepository settingsRepository;

    private EditText inputRHR;
    private EditText inputMaxHR;
    private EditText inputAge;
    private CheckBox manualMaxHRCheckbox;
    private Spinner spinnerGender;
    private RadioGroup radioGroupFormula;
    private TableLayout intensityTable;
    private FloatingActionButton fabSave;

    private int originalRHR;
    private int originalMaxHR;
    private int originalAge;
    private boolean originalManualMaxHR;
    private String originalGender;
    private String originalFormula;
    private boolean settingsModified = false;
    private boolean isProgrammaticChange = false;

    private TextWatcher rhrTextWatcher;
    private TextWatcher maxHRTextWatcher;
    private TextWatcher ageTextWatcher;
    private CompoundButton.OnCheckedChangeListener manualMaxHRListener;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        // Get SettingsRepository from Application
        PaiesqueApplication app = (PaiesqueApplication) getApplication();
        settingsRepository = new SettingsRepository(app.getDataManager().getSettingsManager());

        initializeViews();
        setupGenderSpinner();
        setupTextWatchers();
        loadCurrentSettings();
        setupClickListeners();
    }

    private void initializeViews() {
        inputRHR = findViewById(R.id.input_rhr);
        inputMaxHR = findViewById(R.id.input_max_hr);
        inputAge = findViewById(R.id.input_age);
        manualMaxHRCheckbox = findViewById(R.id.manual_max_hr_checkbox);
        spinnerGender = findViewById(R.id.spinner_gender);
        radioGroupFormula = findViewById(R.id.radio_group_formula);
        intensityTable = findViewById(R.id.intensity_table);
        fabSave = findViewById(R.id.fab_save);
    }

    private void setupGenderSpinner() {
        ArrayAdapter<CharSequence> adapter = ArrayAdapter.createFromResource(
                this,
                R.array.gender_options,
                android.R.layout.simple_spinner_item
        );
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerGender.setAdapter(adapter);
    }

    private void setupTextWatchers() {
        rhrTextWatcher = new SimpleTextWatcher() {
            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (!isProgrammaticChange) {
                    updateIntensityTableIfValid();
                    checkForChanges();
                }
            }
        };

        maxHRTextWatcher = new SimpleTextWatcher() {
            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (!isProgrammaticChange) {
                    updateIntensityTableIfValid();
                    checkForChanges();
                }
            }
        };

        ageTextWatcher = new SimpleTextWatcher() {
            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (!isProgrammaticChange) {
                    if (!manualMaxHRCheckbox.isChecked()) {
                        calculateMaxHRFromFormula();
                    }
                    updateIntensityTableIfValid();
                    checkForChanges();
                }
            }
        };
    }

    private void loadCurrentSettings() {
        // Load saved settings using SettingsRepository
        SettingsRepository.PaiSettings settings = settingsRepository.getPaiSettings();

        originalRHR = settings.getRestingHR();
        originalMaxHR = settings.getMaxHR();
        originalAge = settings.getAge();
        originalManualMaxHR = settings.isManualMaxHR();
        originalGender = settings.getGender();
        originalFormula = settings.getMaxHRFormula();

        isProgrammaticChange = true; // Prevent recursion during setup

        if (originalRHR > 0) {
            inputRHR.setText(String.valueOf(originalRHR));
        }
        if (originalMaxHR > 0) {
            inputMaxHR.setText(String.valueOf(originalMaxHR));
        }
        if (originalAge > 0) {
            inputAge.setText(String.valueOf(originalAge));
        }

        // Load gender
        setGenderSelection(originalGender);

        // Load formula selection
        setFormulaSelection(originalFormula);

        // Set checkbox state without triggering change listener
        manualMaxHRCheckbox.setChecked(originalManualMaxHR);
        inputMaxHR.setEnabled(originalManualMaxHR);

        isProgrammaticChange = false; // Re-enable change detection

        // Add text watchers after initial setup
        inputRHR.addTextChangedListener(rhrTextWatcher);
        inputMaxHR.addTextChangedListener(maxHRTextWatcher);
        inputAge.addTextChangedListener(ageTextWatcher);

        // Populate intensity table with initial values
        updateIntensityTableIfValid();

        Log.d(TAG, "Loaded settings - RHR: " + originalRHR + ", MaxHR: " + originalMaxHR +
                ", Age: " + originalAge + ", ManualMaxHR: " + originalManualMaxHR +
                ", Gender: " + originalGender + ", Formula: " + originalFormula);
    }

    private void setupClickListeners() {
        fabSave.setOnClickListener(v -> saveSettings());

        manualMaxHRListener = (buttonView, isChecked) -> {
            if (!isProgrammaticChange) {
                inputMaxHR.setEnabled(isChecked);
                if (!isChecked) {
                    calculateMaxHRFromFormula();
                }
                updateIntensityTableIfValid();
                checkForChanges();
            }
        };
        manualMaxHRCheckbox.setOnCheckedChangeListener(manualMaxHRListener);

        spinnerGender.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                Log.d(TAG, "Gender spinner selected - Programmatic: " + isProgrammaticChange);
                if (!isProgrammaticChange && !manualMaxHRCheckbox.isChecked()) {
                    calculateMaxHRFromFormula();
                    updateIntensityTableIfValid();
                    checkForChanges();
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });

        radioGroupFormula.setOnCheckedChangeListener((group, checkedId) -> {
            Log.d(TAG, "Formula radio selected - Programmatic: " + isProgrammaticChange);
            if (!isProgrammaticChange && !manualMaxHRCheckbox.isChecked()) {
                calculateMaxHRFromFormula();
                updateIntensityTableIfValid();
                checkForChanges();
            }
        });
    }

    private void checkForChanges() {
        if (isProgrammaticChange) {
            return;
        }

        try {
            int currentRHR = inputRHR.getText().toString().isEmpty() ? 0 : Integer.parseInt(inputRHR.getText().toString());
            int currentMaxHR = inputMaxHR.getText().toString().isEmpty() ? 0 : Integer.parseInt(inputMaxHR.getText().toString());
            int currentAge = inputAge.getText().toString().isEmpty() ? 0 : Integer.parseInt(inputAge.getText().toString());
            boolean currentManualMaxHR = manualMaxHRCheckbox.isChecked();
            String currentGender = getSelectedGender();
            String currentFormula = getSelectedFormula();

            settingsModified = (currentRHR != originalRHR) ||
                    (currentMaxHR != originalMaxHR) ||
                    (currentAge != originalAge) ||
                    (currentManualMaxHR != originalManualMaxHR) ||
                    !currentGender.equals(originalGender) ||
                    !currentFormula.equals(originalFormula);

            Log.d(TAG, "Change detected - Modified: " + settingsModified);
        } catch (NumberFormatException e) {
            settingsModified = true;
        }
    }

    private void saveSettings() {
        try {
            // Basic validation
            if (inputRHR.getText().toString().trim().isEmpty()) {
                Toast.makeText(this, R.string.settings_enter_resting_hr, Toast.LENGTH_LONG).show();
                return;
            }
            if (inputMaxHR.getText().toString().trim().isEmpty()) {
                Toast.makeText(this, R.string.settings_enter_max_hr, Toast.LENGTH_LONG).show();
                return;
            }

            int rhr = Integer.parseInt(inputRHR.getText().toString());
            int maxHR = Integer.parseInt(inputMaxHR.getText().toString());
            boolean manualMaxHR = manualMaxHRCheckbox.isChecked();

            // Validate ranges
            if (rhr < 30 || rhr > 120) {
                Toast.makeText(this, R.string.settings_valid_resting_hr, Toast.LENGTH_LONG).show();
                return;
            }
            if (maxHR < 100 || maxHR > 220) {
                Toast.makeText(this, R.string.settings_valid_max_hr, Toast.LENGTH_LONG).show();
                return;
            }

            // Validate age if manual mode is disabled
            if (!manualMaxHR) {
                if (inputAge.getText().toString().trim().isEmpty()) {
                    Toast.makeText(this, R.string.settings_enter_age_calculate, Toast.LENGTH_LONG).show();
                    return;
                }
                int age = Integer.parseInt(inputAge.getText().toString());
                if (age < 10 || age > 100) {
                    Toast.makeText(this, R.string.settings_valid_age, Toast.LENGTH_LONG).show();
                    return;
                }
            }

            // Create new settings object
            SettingsRepository.PaiSettings newSettings = new SettingsRepository.PaiSettings(
                    rhr,
                    maxHR,
                    manualMaxHR,
                    inputAge.getText().toString().trim().isEmpty() ? 0 : Integer.parseInt(inputAge.getText().toString()),
                    getSelectedGender(),
                    getSelectedFormula()
            );

            // Save settings through repository
            settingsRepository.savePaiSettings(newSettings);

            // Update original values to prevent multiple saves
            originalRHR = rhr;
            originalMaxHR = maxHR;
            originalManualMaxHR = manualMaxHR;
            originalGender = getSelectedGender();
            originalFormula = getSelectedFormula();
            settingsModified = false;

            Log.d(TAG, "Settings saved - RHR: " + rhr + ", MaxHR: " + maxHR +
                    ", ManualMaxHR: " + manualMaxHR + ", Gender: " + originalGender +
                    ", Formula: " + originalFormula + " - MARKED AS CHANGED");

            Toast.makeText(this, R.string.settings_saved_successfully, Toast.LENGTH_SHORT).show();
            setResult(RESULT_OK);
            finish();
        } catch (NumberFormatException e) {
            Toast.makeText(this, R.string.settings_valid_numbers, Toast.LENGTH_LONG).show();
        }
    }

    private void calculateMaxHRFromFormula() {
        Log.d(TAG, "=== calculateMaxHRFromFormula ===");
        Log.d(TAG, "Manual mode: " + manualMaxHRCheckbox.isChecked());
        Log.d(TAG, "Programmatic: " + isProgrammaticChange);

        if (manualMaxHRCheckbox.isChecked() || isProgrammaticChange) {
            Log.d(TAG, "Skipping calculation");
            return;
        }

        try {
            if (inputAge.getText().toString().trim().isEmpty()) {
                Log.d(TAG, "Age empty, clearing Max HR");
                isProgrammaticChange = true;
                inputMaxHR.setText("");
                isProgrammaticChange = false;
                return;
            }

            int age = Integer.parseInt(inputAge.getText().toString());
            int selectedFormulaId = radioGroupFormula.getCheckedRadioButtonId();

            if (age >= 10 && age <= 100) {
                // CAPTURE the programmatic state BEFORE we set the flag
                boolean wasProgrammatic = isProgrammaticChange;

                isProgrammaticChange = true;
                int calculatedMaxHR = calculateMaxHR(age, selectedFormulaId, wasProgrammatic);
                inputMaxHR.setText(String.valueOf(calculatedMaxHR));
                isProgrammaticChange = false;

                Log.d(TAG, "Max HR recalculated: " + calculatedMaxHR);
            }
        } catch (NumberFormatException e) {
            Log.d(TAG, "Number format exception");
            isProgrammaticChange = true;
            inputMaxHR.setText("");
            isProgrammaticChange = false;
        }
    }

    private int calculateMaxHR(int age, int formulaId, boolean wasProgrammatic) {
        String gender = getSelectedGender();

        if (formulaId == R.id.radio_standard) {
            if ("female".equals(gender)) {
                return 226 - age;
            } else {
                return 220 - age;
            }
        } else if (formulaId == R.id.radio_tanaka) {
            return (int) (208 - (0.7 * age));
        } else if (formulaId == R.id.radio_gulati) {
            if ("male".equals(gender)) {
                Log.d(TAG, "Male with Gulati - Manual mode: " + manualMaxHRCheckbox.isChecked() +
                        ", Programmatic: " + wasProgrammatic);
                if (!wasProgrammatic) {
                    Log.d(TAG, "Showing Gulati warning");
                    showGulatiWarning();
                }
                return (int) (208 - (0.7 * age));
            } else {
                return (int) (206 - (0.88 * age));
            }
        } else if (formulaId == R.id.radio_trained) {
            // HUNT/Norwegian formula: 211 - (0.64 × age)
            return (int) (211 - (0.64 * age));
        }
        return 220 - age;
    }

    private void showGulatiWarning() {
        runOnUiThread(() -> {
            Toast.makeText(this, R.string.settings_gulati_warning, Toast.LENGTH_LONG).show();
            Log.d(TAG, "Gulati warning toast shown");
        });
    }

    private void updateIntensityTableIfValid() {
        try {
            String rhrText = inputRHR.getText().toString();
            String maxHrText = inputMaxHR.getText().toString();

            if (!rhrText.isEmpty() && !maxHrText.isEmpty()) {
                int rhr = Integer.parseInt(rhrText);
                int maxHR = Integer.parseInt(maxHrText);

                // Only update if values are in reasonable ranges
                if (rhr >= 30 && rhr <= 120 && maxHR >= 100 && maxHR <= 220) {
                    populateIntensityTable(rhr, maxHR);
                }
            }
        } catch (NumberFormatException e) {
            // Ignore - table will remain empty or with previous values
        }
    }

    private void populateIntensityTable(int rhr, int maxHR) {
        // Clear existing rows (except header)
        int childCount = intensityTable.getChildCount();
        for (int i = 1; i < childCount; i++) {
            intensityTable.removeViewAt(1);
        }

        // CORRECTED: Use actual PAI calculator zones and rates
        IntensityZone[] zones = {
                new IntensityZone("50-59%", 0.50, 0.60, 0.2),  // Moderate
                new IntensityZone("60-69%", 0.60, 0.70, 0.5),  // Medium
                new IntensityZone("70-79%", 0.70, 0.80, 1.0),  // High
                new IntensityZone("80-89%", 0.80, 0.90, 1.5),  // Very High
                new IntensityZone("90%+",   0.90, 1.00, 2.0)   // Maximum
        };

        // Add rows for each intensity zone
        for (IntensityZone zone : zones) {
            TableRow row = new TableRow(this);
            row.setLayoutParams(new TableRow.LayoutParams(
                    TableRow.LayoutParams.MATCH_PARENT,
                    TableRow.LayoutParams.WRAP_CONTENT
            ));

            // Calculate HR range using Karvonen formula
            int minHR = calculateTrainingHR(rhr, maxHR, zone.minPercentage);
            int maxHRZone = calculateTrainingHR(rhr, maxHR, zone.maxPercentage);

            // Intensity column - use percentage names like PAICalculator
            TextView intensityText = createTableCell(zone.name);
            row.addView(intensityText);

            // HR Range column
            String hrRange = minHR + " - " + maxHRZone + " bpm";
            TextView hrRangeText = createTableCell(hrRange);
            row.addView(hrRangeText);

            // PAI/min column - use ACTUAL rates from PAICalculator
            String paiRate = String.format("%.1f", zone.paiRate);
            TextView paiText = createTableCell(paiRate);
            row.addView(paiText);

            intensityTable.addView(row);
        }
    }

    private int calculateTrainingHR(int rhr, int maxHR, double percentage) {
        // Karvonen formula: Target HR = ((Max HR - Resting HR) × %Intensity) + Resting HR
        return (int) Math.round(((maxHR - rhr) * percentage) + rhr);
    }

    private TextView createTableCell(String text) {
        TextView textView = new TextView(this);
        textView.setLayoutParams(new TableRow.LayoutParams(
                0,
                TableRow.LayoutParams.WRAP_CONTENT,
                1f
        ));
        textView.setPadding(8, 8, 8, 8);
        textView.setText(text);
        return textView;
    }

    private String getSelectedGender() {
        int position = spinnerGender.getSelectedItemPosition();
        if (position == 0) return "male";
        if (position == 1) return "female";
        return "male"; // default
    }

    private void setGenderSelection(String gender) {
        if ("female".equals(gender)) {
            spinnerGender.setSelection(1);
        } else {
            spinnerGender.setSelection(0); // default to male
        }
    }

    private String getSelectedFormula() {
        int checkedId = radioGroupFormula.getCheckedRadioButtonId();
        if (checkedId == R.id.radio_tanaka) return "tanaka";
        if (checkedId == R.id.radio_gulati) return "gulati";
        if (checkedId == R.id.radio_trained) return "hunt"; // Changed from "trained"
        return "standard";
    }

    private void setFormulaSelection(String formula) {
        if ("tanaka".equals(formula)) {
            radioGroupFormula.check(R.id.radio_tanaka);
        } else if ("gulati".equals(formula)) {
            radioGroupFormula.check(R.id.radio_gulati);
        } else if ("hunt".equals(formula)) { // Changed from "trained"
            radioGroupFormula.check(R.id.radio_trained);
        } else {
            radioGroupFormula.check(R.id.radio_standard);
        }
    }

    private abstract class SimpleTextWatcher implements TextWatcher {
        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

        @Override
        public void afterTextChanged(Editable s) {}
    }

    // Helper class to define intensity zones
    private static class IntensityZone {
        String name;
        double minPercentage;
        double maxPercentage;
        double paiRate;

        IntensityZone(String name, double minPercentage, double maxPercentage, double paiRate) {
            this.name = name;
            this.minPercentage = minPercentage;
            this.maxPercentage = maxPercentage;
            this.paiRate = paiRate;
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        // Removed auto-save to prevent unwanted saves
        // User must explicitly click save button
    }

    @Override
    public void onBackPressed() {
        if (settingsModified) {
            // Optionally show a dialog asking if user wants to save changes
            Toast.makeText(this, "Settings not saved", Toast.LENGTH_SHORT).show();
        }
        setResult(RESULT_CANCELED);
        super.onBackPressed();
    }
}