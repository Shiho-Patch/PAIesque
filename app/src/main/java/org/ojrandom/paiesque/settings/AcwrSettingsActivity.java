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

public class AcwrSettingsActivity extends AppCompatActivity {

    private static final String TAG = "AcwrSettingsActivity";

    private SettingsManager settingsManager;
    private DataManager dataManager;

    // UI Elements
    private Slider sliderAcute;
    private TextView tvAcuteValue;
    private TextView tvAcuteLambda;
    private Slider sliderChronic;
    private TextView tvChronicValue;
    private TextView tvChronicLambda;
    private RadioGroup radioGroupCoupling;
    private RadioButton rbCoupled;
    private RadioButton rbUncoupled;
    private Button btnUseScientificDefaults;
    private Button btnSave;

    // Expandable sections
    private LinearLayout headerWhyFormula;
    private LinearLayout contentWhyFormula;
    private TextView tvExpandIndicatorWhy;

    private LinearLayout headerWindowScience;
    private LinearLayout contentWindowScience;
    private TextView tvExpandIndicatorWindow;

    private LinearLayout headerCoupling;
    private LinearLayout contentCoupling;
    private TextView tvExpandIndicatorCoupling;

    private LinearLayout headerReferences;
    private LinearLayout contentReferences;
    private TextView tvExpandIndicatorRef;

    // Formatters
    private final DecimalFormat df0 = new DecimalFormat("#0");
    private final DecimalFormat df3 = new DecimalFormat("#0.000");

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_acwr_settings);

        // Set up toolbar
        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setTitle("EWMA ACWR Settings");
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
        sliderAcute = findViewById(R.id.slider_acute);
        tvAcuteValue = findViewById(R.id.tv_acute_value);
        tvAcuteLambda = findViewById(R.id.tv_acute_lambda);
        sliderChronic = findViewById(R.id.slider_chronic);
        tvChronicValue = findViewById(R.id.tv_chronic_value);
        tvChronicLambda = findViewById(R.id.tv_chronic_lambda);
        radioGroupCoupling = findViewById(R.id.radio_group_coupling);
        rbCoupled = findViewById(R.id.rb_coupled);
        rbUncoupled = findViewById(R.id.rb_uncoupled);
        btnUseScientificDefaults = findViewById(R.id.btn_use_scientific_defaults);
        btnSave = findViewById(R.id.btn_save);

        // Expandable sections
        headerWhyFormula = findViewById(R.id.header_why_formula);
        contentWhyFormula = findViewById(R.id.content_why_formula);
        tvExpandIndicatorWhy = findViewById(R.id.tv_expand_indicator_why);

        headerWindowScience = findViewById(R.id.header_window_science);
        contentWindowScience = findViewById(R.id.content_window_science);
        tvExpandIndicatorWindow = findViewById(R.id.tv_expand_indicator_window);

        headerCoupling = findViewById(R.id.header_coupling);
        contentCoupling = findViewById(R.id.content_coupling);
        tvExpandIndicatorCoupling = findViewById(R.id.tv_expand_indicator_coupling);

        headerReferences = findViewById(R.id.header_references);
        contentReferences = findViewById(R.id.content_references);
        tvExpandIndicatorRef = findViewById(R.id.tv_expand_indicator_ref);
    }

    private void setupExpandableSections() {
        headerWhyFormula.setOnClickListener(v -> {
            if (contentWhyFormula.getVisibility() == View.GONE) {
                contentWhyFormula.setVisibility(View.VISIBLE);
                tvExpandIndicatorWhy.setText("▲");
            } else {
                contentWhyFormula.setVisibility(View.GONE);
                tvExpandIndicatorWhy.setText("▼");
            }
        });

        headerWindowScience.setOnClickListener(v -> {
            if (contentWindowScience.getVisibility() == View.GONE) {
                contentWindowScience.setVisibility(View.VISIBLE);
                tvExpandIndicatorWindow.setText("▲");
            } else {
                contentWindowScience.setVisibility(View.GONE);
                tvExpandIndicatorWindow.setText("▼");
            }
        });

        headerCoupling.setOnClickListener(v -> {
            if (contentCoupling.getVisibility() == View.GONE) {
                contentCoupling.setVisibility(View.VISIBLE);
                tvExpandIndicatorCoupling.setText("▲");
            } else {
                contentCoupling.setVisibility(View.GONE);
                tvExpandIndicatorCoupling.setText("▼");
            }
        });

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
        int acute = settingsManager.getAcwrAcuteWindow();
        int chronic = settingsManager.getAcwrChronicWindow();
        String coupling = settingsManager.getAcwrCouplingMode();

        sliderAcute.setValue(acute);
        sliderChronic.setValue(chronic);

        if ("uncoupled".equals(coupling)) {
            rbUncoupled.setChecked(true);
        } else {
            rbCoupled.setChecked(true);
        }

        updateAcuteDisplay(acute);
        updateChronicDisplay(chronic);
    }

    private void updateAcuteDisplay(int days) {
        tvAcuteValue.setText(days + " days");
        double lambda = 2.0 / (days + 1);
        tvAcuteLambda.setText("λ = " + df3.format(lambda));
    }

    private void updateChronicDisplay(int days) {
        tvChronicValue.setText(days + " days");
        double lambda = 2.0 / (days + 1);
        tvChronicLambda.setText("λ = " + df3.format(lambda));
    }

    private void setupListeners() {
        sliderAcute.addOnChangeListener((slider, value, fromUser) -> {
            if (fromUser) {
                int days = (int) value;
                updateAcuteDisplay(days);
            }
        });

        sliderChronic.addOnChangeListener((slider, value, fromUser) -> {
            if (fromUser) {
                int days = (int) value;
                updateChronicDisplay(days);
            }
        });

        btnUseScientificDefaults.setOnClickListener(v -> {
            sliderAcute.setValue(AppConstants.ScientificRanges.ACWR_ACUTE_WINDOW_DEFAULT);
            sliderChronic.setValue(AppConstants.ScientificRanges.ACWR_CHRONIC_WINDOW_DEFAULT);
            rbCoupled.setChecked(true);

            updateAcuteDisplay(AppConstants.ScientificRanges.ACWR_ACUTE_WINDOW_DEFAULT);
            updateChronicDisplay(AppConstants.ScientificRanges.ACWR_CHRONIC_WINDOW_DEFAULT);

            Toast.makeText(this, "Reset to scientific defaults", Toast.LENGTH_SHORT).show();
        });

        btnSave.setOnClickListener(v -> saveSettings());
    }

    private void saveSettings() {
        try {
            int acute = (int) sliderAcute.getValue();
            int chronic = (int) sliderChronic.getValue();
            String coupling = rbCoupled.isChecked() ? "coupled" : "uncoupled";

            // Validate ranges
            if (acute < AppConstants.ScientificRanges.ACWR_ACUTE_WINDOW_MIN ||
                    acute > AppConstants.ScientificRanges.ACWR_ACUTE_WINDOW_MAX) {
                Toast.makeText(this, "Acute window out of range", Toast.LENGTH_SHORT).show();
                return;
            }

            if (chronic < AppConstants.ScientificRanges.ACWR_CHRONIC_WINDOW_MIN ||
                    chronic > AppConstants.ScientificRanges.ACWR_CHRONIC_WINDOW_MAX) {
                Toast.makeText(this, "Chronic window out of range", Toast.LENGTH_SHORT).show();
                return;
            }

            settingsManager.setAcwrAcuteWindow(acute);
            settingsManager.setAcwrChronicWindow(chronic);
            settingsManager.setAcwrCouplingMode(coupling);

            // No need to call markSettingsAsChanged() - the setters above
            // already reset TRIMP timestamps in SettingsManager

            Toast.makeText(this, "EWMA ACWR settings saved", Toast.LENGTH_SHORT).show();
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