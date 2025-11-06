package org.ojrandom.paiesque.ui;

import android.app.Activity;
import android.util.Log;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import org.ojrandom.paiesque.R;
import org.ojrandom.paiesque.data.AppConstants;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

public class PaiViewManager {
    private static final String TAG = "PaiViewManager";

    private final View paiSummaryCard;
    private final View paiChartsContainer;
    private final View iconPaiExpand;
    private final TextView valueTodayPai;
    private final TextView value7DayPai;
    private final ProgressBar progressPai;
    private final TextView textPaiProgressStatus;
    private final Activity activity;

    // Zone breakdown views
    private final View zoneBreakdownContainer;
    private final ProgressBar progressZone50_59;
    private final ProgressBar progressZone60_69;
    private final ProgressBar progressZone70_79;
    private final ProgressBar progressZone80_89;
    private final ProgressBar progressZone90Plus;
    private final TextView textZone50_59;
    private final TextView textZone60_69;
    private final TextView textZone70_79;
    private final TextView textZone80_89;
    private final TextView textZone90Plus;
    private final TextView textZoneSummary;
    // REMOVED: private final View buttonViewZoneDetails;

    private boolean isExpanded = false;
    private boolean showingDefaultZoneData = false;

    // NEW: Click listeners
    private View.OnClickListener expandClickListener;
    private View.OnClickListener zoneDetailsClickListener;

    public PaiViewManager(View paiSummaryCard, View paiChartsContainer, View iconPaiExpand,
                          TextView valueTodayPai, TextView value7DayPai, ProgressBar progressPai,
                          TextView textPaiProgressStatus, Activity activity) {
        this.paiSummaryCard = paiSummaryCard;
        this.paiChartsContainer = paiChartsContainer;
        this.iconPaiExpand = iconPaiExpand;
        this.valueTodayPai = valueTodayPai;
        this.value7DayPai = value7DayPai;
        this.progressPai = progressPai;
        this.textPaiProgressStatus = textPaiProgressStatus;
        this.activity = activity;

        // Initialize zone breakdown views
        this.zoneBreakdownContainer = safeFindViewById(paiSummaryCard, R.id.zone_breakdown_container);
        this.progressZone50_59 = safeFindViewById(paiSummaryCard, R.id.progress_zone_50_59);
        this.progressZone60_69 = safeFindViewById(paiSummaryCard, R.id.progress_zone_60_69);
        this.progressZone70_79 = safeFindViewById(paiSummaryCard, R.id.progress_zone_70_79);
        this.progressZone80_89 = safeFindViewById(paiSummaryCard, R.id.progress_zone_80_89);
        this.progressZone90Plus = safeFindViewById(paiSummaryCard, R.id.progress_zone_90_plus);
        this.textZone50_59 = safeFindViewById(paiSummaryCard, R.id.text_zone_50_59);
        this.textZone60_69 = safeFindViewById(paiSummaryCard, R.id.text_zone_60_69);
        this.textZone70_79 = safeFindViewById(paiSummaryCard, R.id.text_zone_70_79);
        this.textZone80_89 = safeFindViewById(paiSummaryCard, R.id.text_zone_80_89);
        this.textZone90Plus = safeFindViewById(paiSummaryCard, R.id.text_zone_90_plus);
        this.textZoneSummary = safeFindViewById(paiSummaryCard, R.id.text_zone_summary);
        // REMOVED: this.buttonViewZoneDetails = safeFindViewById(paiSummaryCard, R.id.button_view_zone_details);

        // Initially hide zone breakdown until we have data
        if (zoneBreakdownContainer != null) {
            zoneBreakdownContainer.setVisibility(View.GONE);
        }

        setupClickListeners();
    }

    // NEW: Setup separate click listeners for different parts of the card
    private void setupClickListeners() {
        if (paiSummaryCard != null) {
            paiSummaryCard.setOnClickListener(v -> {
                // Only handle expand/collapse if clicking outside zone breakdown
                if (expandClickListener != null) {
                    expandClickListener.onClick(v);
                }
            });
        }

        // NEW: Set click listener for zone breakdown container
        if (zoneBreakdownContainer != null) {
            zoneBreakdownContainer.setOnClickListener(v -> {
                Log.d(TAG, "Zone breakdown container clicked");
                if (zoneDetailsClickListener != null) {
                    zoneDetailsClickListener.onClick(v);
                }
            });

            // Make it clear it's clickable
            zoneBreakdownContainer.setClickable(true);
            zoneBreakdownContainer.setFocusable(true);
        }
    }

    // Safe findViewById method to handle missing views
    private <T extends View> T safeFindViewById(View parent, int id) {
        try {
            return parent.findViewById(id);
        } catch (Exception e) {
            Log.w(TAG, "View not found with ID: " + id, e);
            return null;
        }
    }

    // CHANGED: Renamed for clarity - this is for expand/collapse
    public void setExpandClickListener(View.OnClickListener listener) {
        this.expandClickListener = listener;
    }

    // CHANGED: Now applies to entire zone breakdown container
    public void setZoneDetailsClickListener(View.OnClickListener listener) {
        this.zoneDetailsClickListener = listener;
    }

    public void toggleSection() {
        activity.runOnUiThread(() -> {
            isExpanded = !isExpanded;
            if (paiChartsContainer != null) {
                paiChartsContainer.setVisibility(isExpanded ? View.VISIBLE : View.GONE);
            }
            if (iconPaiExpand != null) {
                iconPaiExpand.setRotation(isExpanded ? 180f : 0f);
            }
        });
    }

    public void updatePaiSummary(List<Map<String, String>> rollingPAI) {
        Log.d(TAG, "updatePaiSummary called with: " +
                (rollingPAI != null ? rollingPAI.size() + " items" : "null data"));

        if (rollingPAI == null || rollingPAI.isEmpty()) {
            Log.w(TAG, "No PAI data available - showing empty state");
            activity.runOnUiThread(() -> {
                if (valueTodayPai != null) valueTodayPai.setText("--");
                if (value7DayPai != null) value7DayPai.setText("--");
                if (progressPai != null) progressPai.setProgress(0);
                if (textPaiProgressStatus != null) {
                    textPaiProgressStatus.setText("No data");
                    textPaiProgressStatus.setTextColor(ContextCompat.getColor(activity, R.color.gray));
                }
                hideZoneBreakdown();
            });
            return;
        }

        // Extract the data on the background thread FIRST
        int todayPai = 0;
        int sevenDayPai = 0;

        try {
            Map<String, String> latestData = rollingPAI.get(rollingPAI.size() - 1);
            todayPai = extractIntValue(latestData, "pai_day");
            sevenDayPai = extractIntValue(latestData, "pai_7_day");
            Log.d(TAG, "Extracted values - Today: " + todayPai + ", 7-Day: " + sevenDayPai);
        } catch (Exception e) {
            Log.e(TAG, "Error extracting PAI values", e);
        }

        final int finalTodayPai = todayPai;
        final int finalSevenDayPai = sevenDayPai;

        // NOW update UI on main thread
        activity.runOnUiThread(() -> {
            try {
                if (valueTodayPai != null) {
                    valueTodayPai.setText(String.valueOf(finalTodayPai));
                }
                if (value7DayPai != null) {
                    value7DayPai.setText(String.valueOf(finalSevenDayPai));
                }
                if (progressPai != null) {
                    int progress = Math.min(finalSevenDayPai, 100);
                    progressPai.setProgress(progress);
                }
                if (textPaiProgressStatus != null) {
                    int colorRes;
                    String statusText;

                    if (finalSevenDayPai >= 100) {
                        statusText = "Optimal! ✓";
                        colorRes = R.color.green;
                    } else if (finalSevenDayPai >= 50) {
                        statusText = finalSevenDayPai + "/100 - Good progress";
                        colorRes = R.color.orange;
                    } else if (finalSevenDayPai > 0) {
                        statusText = finalSevenDayPai + "/100 - Keep going!";
                        colorRes = R.color.orange;
                    } else {
                        statusText = "No activity data";
                        colorRes = R.color.gray;
                    }

                    textPaiProgressStatus.setText(statusText);
                    textPaiProgressStatus.setTextColor(ContextCompat.getColor(activity, colorRes));
                }

                Log.d(TAG, "UI updated - Today: " + finalTodayPai + ", 7-Day: " + finalSevenDayPai);

            } catch (Exception e) {
                Log.e(TAG, "Error updating PAI UI", e);
            }
        });
    }

    private int extractIntValue(Map<String, String> data, String... possibleKeys) {
        if (data == null) return 0;

        for (String key : possibleKeys) {
            if (data.containsKey(key)) {
                try {
                    String value = data.get(key);
                    if (value != null && !value.trim().isEmpty()) {
                        if (value.contains(".")) {
                            return (int) Math.round(Double.parseDouble(value));
                        }
                        return Integer.parseInt(value.trim());
                    }
                } catch (NumberFormatException e) {
                    Log.w(TAG, "Failed to parse value for key '" + key + "': " + data.get(key));
                }
            }
        }

        Log.w(TAG, "No valid key found in: " + data.keySet() + " - tried: " + Arrays.toString(possibleKeys));
        return 0;
    }

    public void updateZoneBreakdown(Map<String, Double> paiByZone, double totalPai) {
        Log.d(TAG, "updateZoneBreakdown called with: " + paiByZone + ", totalPai: " + totalPai);

        activity.runOnUiThread(() -> {
            try {
                boolean hasValidData = (paiByZone != null && !paiByZone.isEmpty() && totalPai > 0);
                showingDefaultZoneData = !hasValidData;

                Log.d(TAG, "Showing zone breakdown container - hasValidData: " + hasValidData);

                // Always show zone breakdown container
                if (zoneBreakdownContainer != null) {
                    zoneBreakdownContainer.setVisibility(View.VISIBLE);
                    Log.d(TAG, "Zone breakdown container visibility set to VISIBLE");
                } else {
                    Log.e(TAG, "zoneBreakdownContainer is null!");
                }

                if (hasValidData) {
                    updateZoneProgress(progressZone50_59, textZone50_59,
                            paiByZone.getOrDefault(AppConstants.ZONE_50_59, 0.0), totalPai);
                    updateZoneProgress(progressZone60_69, textZone60_69,
                            paiByZone.getOrDefault(AppConstants.ZONE_60_69, 0.0), totalPai);
                    updateZoneProgress(progressZone70_79, textZone70_79,
                            paiByZone.getOrDefault(AppConstants.ZONE_70_79, 0.0), totalPai);
                    updateZoneProgress(progressZone80_89, textZone80_89,
                            paiByZone.getOrDefault(AppConstants.ZONE_80_89, 0.0), totalPai);
                    updateZoneProgress(progressZone90Plus, textZone90Plus,
                            paiByZone.getOrDefault(AppConstants.ZONE_90_PLUS, 0.0), totalPai);

                    // Hide the entire summary line when data is available
                    if (textZoneSummary != null) {
                        textZoneSummary.setVisibility(View.GONE);
                        Log.d(TAG, "Zone summary hidden - data available");
                    }
                } else {
                    updateZoneProgress(progressZone50_59, textZone50_59, 0.0, 1.0);
                    updateZoneProgress(progressZone60_69, textZone60_69, 0.0, 1.0);
                    updateZoneProgress(progressZone70_79, textZone70_79, 0.0, 1.0);
                    updateZoneProgress(progressZone80_89, textZone80_89, 0.0, 1.0);
                    updateZoneProgress(progressZone90Plus, textZone90Plus, 0.0, 1.0);

                    // Show the summary line only when no data
                    if (textZoneSummary != null) {
                        textZoneSummary.setVisibility(View.VISIBLE);
                        textZoneSummary.setText("No activity data for today");
                        Log.d(TAG, "Zone summary shown with empty state");
                    }
                }

                Log.d(TAG, "Zone breakdown update completed successfully - showingDefault: " + showingDefaultZoneData);

            } catch (Exception e) {
                Log.e(TAG, "Error updating zone breakdown", e);
                showDefaultZoneData();
            }
        });
    }

    private void updateZoneProgress(ProgressBar progressBar, TextView textView, double zonePai, double totalPai) {
        if (progressBar == null || textView == null) {
            Log.w(TAG, "ProgressBar or TextView is null, skipping update");
            return;
        }

        if (totalPai > 0 && zonePai > 0) {
            int percentage = (int) Math.round((zonePai / totalPai) * 100);
            progressBar.setProgress(percentage);
            textView.setText(percentage + "%");
            Log.d(TAG, "Zone progress updated: " + percentage + "%");
        } else {
            progressBar.setProgress(0);
            textView.setText("0%");
            Log.d(TAG, "Zone progress set to 0% (no zone PAI)");
        }
    }

    private void showDefaultZoneData() {
        if (zoneBreakdownContainer != null) {
            zoneBreakdownContainer.setVisibility(View.VISIBLE);
        }

        updateZoneProgress(progressZone50_59, textZone50_59, 0.0, 1.0);
        updateZoneProgress(progressZone60_69, textZone60_69, 0.0, 1.0);
        updateZoneProgress(progressZone70_79, textZone70_79, 0.0, 1.0);
        updateZoneProgress(progressZone80_89, textZone80_89, 0.0, 1.0);
        updateZoneProgress(progressZone90Plus, textZone90Plus, 0.0, 1.0);

        if (textZoneSummary != null) {
            textZoneSummary.setText("No activity data for today");
        }

        showingDefaultZoneData = true;
    }

    private String findDominantZone(Map<String, Double> paiByZone) {
        String dominantZone = "Moderate";
        double maxPai = 0;

        for (Map.Entry<String, Double> entry : paiByZone.entrySet()) {
            if (entry.getValue() > maxPai) {
                maxPai = entry.getValue();
                switch (entry.getKey()) {
                    case AppConstants.ZONE_50_59:
                        dominantZone = "Fat Burn";  // Changed from "Moderate"
                        break;
                    case AppConstants.ZONE_60_69:
                        dominantZone = "Cardio";    // Changed from "Medium"
                        break;
                    case AppConstants.ZONE_70_79:
                        dominantZone = "Aerobic";   // Changed from "High"
                        break;
                    case AppConstants.ZONE_80_89:
                        dominantZone = "Anaerobic"; // Changed from "Very High"
                        break;
                    case AppConstants.ZONE_90_PLUS:
                        dominantZone = "Max Effort"; // Changed from "Maximum"
                        break;
                    default:
                        dominantZone = "Fat Burn";  // Changed default
                        break;
                }
            }
        }

        return dominantZone;
    }

    private void hideZoneBreakdown() {
        if (zoneBreakdownContainer != null) {
            zoneBreakdownContainer.setVisibility(View.GONE);
        }
    }

    public void showZoneBreakdown(boolean show) {
        activity.runOnUiThread(() -> {
            if (zoneBreakdownContainer != null) {
                zoneBreakdownContainer.setVisibility(show ? View.VISIBLE : View.GONE);
            }
        });
    }

    public boolean isExpanded() {
        return isExpanded;
    }

    public void debugZoneData() {
        Log.d(TAG, "Zone views status:");
        Log.d(TAG, "zoneBreakdownContainer: " + (zoneBreakdownContainer != null ? "found" : "null"));
        Log.d(TAG, "progressZone50_59: " + (progressZone50_59 != null ? "found" : "null"));
        Log.d(TAG, "textZone50_59: " + (textZone50_59 != null ? "found" : "null"));
        Log.d(TAG, "textZoneSummary: " + (textZoneSummary != null ? "found" : "null"));
        // REMOVED: Log.d(TAG, "buttonViewZoneDetails: " + (buttonViewZoneDetails != null ? "found" : "null"));
    }
}