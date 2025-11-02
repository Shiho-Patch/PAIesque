package org.ojrandom.paiesque.ui;

import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.ojrandom.paiesque.R;
import org.ojrandom.paiesque.data.DataManager;
import org.ojrandom.paiesque.data.SettingsManager;
import org.ojrandom.paiesque.pai.HealthMetricsAnalyzer;
import org.ojrandom.paiesque.pai.ZoneCalculator;

import java.util.List;

public class ZoneAnalysisActivity extends AppCompatActivity {
    private static final String TAG = "ZoneAnalysisActivity";

    private RecyclerView recyclerView;
    private TextView emptyStateText;
    private TextView analysisSummaryText;
    private ZoneAnalysisAdapter adapter;
    private DataManager dataManager;

    private LinearLayout healthInsightsHeader;
    private LinearLayout healthInsightsContent;
    private ImageView iconHealthInsightsExpand;
    private TextView textHealthInsights;
    private TextView textInsightsSummary;
    private HealthMetricsAnalyzer.HealthInsights currentInsights;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_zone_analysis);

        initializeViews();
        setupRecyclerView();
        setupHealthInsightsToggle(); // Make sure this is called
        updateZoneHeaders();
        loadZoneData();
    }

    private void initializeViews() {
        recyclerView = findViewById(R.id.recycler_zone_analysis);
        emptyStateText = findViewById(R.id.text_empty_state);
        analysisSummaryText = findViewById(R.id.text_analysis_summary);

        // NEW: Health insights views
        healthInsightsHeader = findViewById(R.id.health_insights_header);
        healthInsightsContent = findViewById(R.id.health_insights_content);
        iconHealthInsightsExpand = findViewById(R.id.icon_health_insights_expand);
        textHealthInsights = findViewById(R.id.text_health_insights);
        textInsightsSummary = findViewById(R.id.text_insights_summary);

        // Log view initialization
        Log.d(TAG, "Health insights header: " + (healthInsightsHeader != null));
        Log.d(TAG, "Health insights content: " + (healthInsightsContent != null));
        Log.d(TAG, "Health insights expand icon: " + (iconHealthInsightsExpand != null));
        Log.d(TAG, "Health insights text: " + (textHealthInsights != null));
        Log.d(TAG, "Health insights summary: " + (textInsightsSummary != null));

        dataManager = new DataManager(this);

        // Set up back button in action bar
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setTitle("Zone Analysis");
        }
    }

    private void setupRecyclerView() {
        LinearLayoutManager layoutManager = new LinearLayoutManager(this);
        recyclerView.setLayoutManager(layoutManager);

        adapter = new ZoneAnalysisAdapter();
        recyclerView.setAdapter(adapter);
    }

    private void updateZoneHeaders() {
        SettingsManager settingsManager = new SettingsManager(this);
        int restingHR = settingsManager.getRHR();
        int maxHR = settingsManager.getMaxHR();

        // Use default values if not set
        if (restingHR == 0) restingHR = 60;
        if (maxHR == 0) maxHR = 180;

        // Get measured max HR from database
        int measuredMaxHR = getMeasuredMaxHR();

        ZoneCalculator calculator = new ZoneCalculator(restingHR, maxHR, measuredMaxHR);

        // Update each zone header with actual BPM ranges
        updateZoneHeader(R.id.text_zone_50_59_header, calculator.getZone50_59());
        updateZoneHeader(R.id.text_zone_60_69_header, calculator.getZone60_69());
        updateZoneHeader(R.id.text_zone_70_79_header, calculator.getZone70_79());
        updateZoneHeader(R.id.text_zone_80_89_header, calculator.getZone80_89());
        updateZoneHeader(R.id.text_zone_90_plus_header, calculator.getZone90_100());
    }

    private void updateZoneHeader(int headerViewId, ZoneCalculator.ZoneRange zoneRange) {
        TextView headerView = findViewById(headerViewId);
        if (headerView != null) {
            headerView.setText(zoneRange.getCompactDisplayText());
        }
    }

    private int getMeasuredMaxHR() {
        try {
            return dataManager.getPaiesqueDBManager().getMeasuredMaxHR();
        } catch (Exception e) {
            Log.e(TAG, "Error getting measured max HR", e);
            return 0;
        }
    }

    private void loadZoneData() {
        new Thread(() -> {
            try {
                int deviceId = getIntent().getIntExtra("DEVICE_ID", -1);
                List<ZoneDayData> zoneData = dataManager.getPaiesqueDBManager()
                        .getZoneAnalysisData(deviceId, 30); // Last 30 days

                runOnUiThread(() -> {
                    if (zoneData != null && !zoneData.isEmpty()) {
                        adapter.setData(zoneData);
                        updateSummary(zoneData);
                        showHealthInsights(deviceId);
                        emptyStateText.setVisibility(android.view.View.GONE);
                        recyclerView.setVisibility(android.view.View.VISIBLE);
                    } else {
                        showEmptyState();
                    }
                });

            } catch (Exception e) {
                Log.e(TAG, "Error loading zone data", e);
                runOnUiThread(this::showEmptyState);
            }
        }).start();
    }

    private void updateSummary(List<ZoneDayData> zoneData) {
        if (zoneData.isEmpty()) return;

        int totalDays = zoneData.size();
        double totalPai = 0;
        int daysWithActivity = 0;

        for (ZoneDayData data : zoneData) {
            totalPai += data.getTotalPai();
            if (data.getTotalPai() > 0) {
                daysWithActivity++;
            }
        }

        double averagePai = totalPai / totalDays;

        String summary = String.format(
                "Showing %d days • Average: %.1f PAI/day • %d active days",
                totalDays, averagePai, daysWithActivity
        );

        Log.d(TAG, "Setting summary text: " + summary);  // ADD THIS
        analysisSummaryText.setText(summary);
    }

    private void updateInsightsSummary(HealthMetricsAnalyzer.HealthInsights insights) {
        StringBuilder summary = new StringBuilder();

        if (insights.measuredRHR > 0) {
            int rhrDiff = insights.assumedRHR - insights.measuredRHR;
            if (rhrDiff == 0) {
                summary.append("RHR: matches");
            } else if (rhrDiff > 0) {
                summary.append("RHR: -").append(rhrDiff).append("bpm");
            } else {
                summary.append("RHR: +").append(-rhrDiff).append("bpm");
            }
        }

        if (insights.measuredMaxHR > 0) {
            if (summary.length() > 0) summary.append(" • ");
            int maxHrDiff = insights.measuredMaxHR - insights.assumedMaxHR;
            if (maxHrDiff == 0) {
                summary.append("Max HR: matches");
            } else if (maxHrDiff > 0) {
                summary.append("Max HR: +").append(maxHrDiff).append("bpm");
            } else {
                summary.append("Max HR: -").append(-maxHrDiff).append("bpm");
            }
        }

        if (summary.length() == 0) {
            textInsightsSummary.setText("No data yet");
        } else {
            textInsightsSummary.setText(summary.toString());
        }
    }

    private void showHealthInsights(int deviceId) {
        SettingsManager settingsManager = new SettingsManager(this);

        // Get historical RHR data
        var historicalRHR = dataManager.getPaiesqueDBManager().loadHistoricalRHR(deviceId);

        // Get database for max HR calculation
        var database = dataManager.getPaiesqueDBManager().getWritableDatabase();

        HealthMetricsAnalyzer analyzer = new HealthMetricsAnalyzer();
        currentInsights = analyzer.analyzeHealthMetrics(historicalRHR, settingsManager, database);

        // Update the summary text with a brief overview
        updateInsightsSummary(currentInsights);
    }

    private void displayInsights(HealthMetricsAnalyzer.HealthInsights insights) {
        StringBuilder insightText = new StringBuilder("Your Heart Profile:\n\n");

        // RHR insight
        insightText.append("• ").append(insights.rhrInsight).append("\n\n");

        // Max HR insight
        insightText.append("• ").append(insights.maxHrInsight).append("\n\n");

        // Educational note
        insightText.append("💡 ").append(insights.educationalNote);

        textHealthInsights.setText(insightText.toString());
    }

    private void showEmptyState() {
        emptyStateText.setVisibility(android.view.View.VISIBLE);
        recyclerView.setVisibility(android.view.View.GONE);
        analysisSummaryText.setText("No zone data available for analysis");
    }

    @Override
    public boolean onSupportNavigateUp() {
        finish();
        return true;
    }

    private void setupHealthInsightsToggle() {
        Log.d(TAG, "Setting up health insights toggle");

        // START COLLAPSED BY DEFAULT (content hidden, arrow pointing down)
        healthInsightsContent.setVisibility(View.GONE);
        iconHealthInsightsExpand.setRotation(0); // Arrow pointing down

        if (healthInsightsHeader != null) {
            healthInsightsHeader.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Log.d(TAG, "Health insights header clicked!");
                    toggleHealthInsights();
                }
            });
            Log.d(TAG, "ClickListener set on health insights header");
        }
    }

    private void toggleHealthInsights() {
        Log.d(TAG, "toggleHealthInsights called");

        boolean isVisible = healthInsightsContent.getVisibility() == View.VISIBLE;
        Log.d(TAG, "Current visibility: " + isVisible);

        if (isVisible) {
            // Collapse: hide content, point arrow down
            healthInsightsContent.setVisibility(View.GONE);
            iconHealthInsightsExpand.setRotation(0);
            Log.d(TAG, "Hiding insights content");
        } else {
            // Expand: show content, point arrow up, and populate data
            healthInsightsContent.setVisibility(View.VISIBLE);
            iconHealthInsightsExpand.setRotation(180);
            Log.d(TAG, "Showing insights content");

            // Always populate insights when expanding
            if (currentInsights != null) {
                Log.d(TAG, "Populating insights content");
                displayInsights(currentInsights);
            } else {
                Log.d(TAG, "No insights available to display");
                textHealthInsights.setText("Health insights data is being calculated...");
            }
        }
    }
}