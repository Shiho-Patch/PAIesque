package org.ojrandom.paiesque.ui;

import android.app.Activity;
import android.util.Log;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import org.ojrandom.paiesque.R;
import org.ojrandom.paiesque.rhr.RhrResult;

public class RhrViewManager {
    private final LinearLayout rhrSummaryCard;
    private final LinearLayout rhrChartsContainer;
    private final ImageView iconRhrExpand;
    private final TextView lastWeekView;
    private final TextView lastMonthView;
    private final TextView baselineView;
    private final TextView trendView;
    private final Activity activity;

    private boolean isExpanded = false;

    // Store the summary data separately since RhrResult is now simplified
    private int lastWeekRHR = -1;
    private int lastMonthRHR = -1;
    private int currentBaselineRHR = -1;

    public RhrViewManager(View rhrSummaryCard, View rhrChartsContainer, View iconRhrExpand,
                          TextView valueLastWeekRhr, TextView valueLastMonthRhr,
                          TextView valueCurrentBaselineRhr, TextView textRhrTrend,
                          Activity activity) {
        this.rhrSummaryCard = (LinearLayout) rhrSummaryCard;
        this.rhrChartsContainer = (LinearLayout) rhrChartsContainer;
        this.iconRhrExpand = (ImageView) iconRhrExpand;
        this.lastWeekView = valueLastWeekRhr;
        this.lastMonthView = valueLastMonthRhr;
        this.baselineView = valueCurrentBaselineRhr;
        this.trendView = textRhrTrend;
        this.activity = activity;

        initializeViews();
    }

    private void initializeViews() {
        rhrChartsContainer.setVisibility(View.GONE);
        rhrChartsContainer.setAlpha(0f);
    }

    public void setExpandClickListener(View.OnClickListener listener) {
        activity.runOnUiThread(() -> rhrSummaryCard.setOnClickListener(listener));
    }

    public void toggleSection() {
        activity.runOnUiThread(() -> {
            if (isExpanded) {
                collapseSection();
            } else {
                expandSection();
            }
            isExpanded = !isExpanded;
        });
    }

    private void expandSection() {
        rhrChartsContainer.setAlpha(0f);
        rhrChartsContainer.setVisibility(View.VISIBLE);
        rhrChartsContainer.animate()
                .alpha(1f)
                .setDuration(300)
                .start();

        iconRhrExpand.animate().rotation(180f).setDuration(300).start();
    }

    private void collapseSection() {
        rhrChartsContainer.animate()
                .alpha(0f)
                .setDuration(300)
                .withEndAction(() -> rhrChartsContainer.setVisibility(View.GONE))
                .start();

        iconRhrExpand.animate().rotation(0f).setDuration(300).start();
    }

    /**
     * NEW METHOD: Update RHR summary data directly
     */
    public void updateRHRSummaryData(int lastWeekRHR, int lastMonthRHR, int currentBaselineRHR) {
        this.lastWeekRHR = lastWeekRHR;
        this.lastMonthRHR = lastMonthRHR;
        this.currentBaselineRHR = currentBaselineRHR;
        displayRHRSummary();
    }

    /**
     * OLD METHOD: Now deprecated - use updateRHRSummaryData instead
     */
    public void displayRHRSummary(RhrResult rhrResult) {
        Log.w("RhrViewManager", "displayRHRSummary(RhrResult) is deprecated. Use updateRHRSummaryData() instead.");
        if (rhrResult != null) {
            // For backward compatibility, you could set some values from the single result
            // but this doesn't make much sense for the summary view
            setDefaultRHRValues();
        } else {
            setDefaultRHRValues();
        }
    }

    /**
     * Display the current stored RHR summary
     */
    public void displayRHRSummary() {
        activity.runOnUiThread(() -> {
            setRHRValue(lastWeekView, lastWeekRHR, "Last Week");
            setRHRValue(lastMonthView, lastMonthRHR, "Last Month");
            setRHRValue(baselineView, currentBaselineRHR, "Current Baseline");
            updateTrend(lastWeekRHR, currentBaselineRHR);
        });
    }

    private void setRHRValue(TextView textView, int value, String label) {
        if (value != -1) {
            textView.setText(String.valueOf(value));
            setRHRColor(textView, value);
        } else {
            textView.setText("--");
            textView.setTextColor(ContextCompat.getColor(textView.getContext(), android.R.color.darker_gray));
        }
    }

    private void setRHRColor(TextView textView, int rhrValue) {
        int colorRes;
        if (rhrValue < 60) {
            colorRes = R.color.excellent_green;
        } else if (rhrValue < 70) {
            colorRes = R.color.good_blue;
        } else if (rhrValue < 80) {
            colorRes = R.color.average_yellow;
        } else {
            colorRes = R.color.high_red;
        }
        textView.setTextColor(ContextCompat.getColor(textView.getContext(), colorRes));
    }

    private void updateTrend(int lastWeekRHR, int currentBaselineRHR) {
        if (lastWeekRHR != -1 && currentBaselineRHR != -1) {
            int deviation = lastWeekRHR - currentBaselineRHR;
            String trendText = getTrendText(deviation);
            trendView.setText(trendText);
            trendView.setTextColor(getTrendColor(deviation));
        } else {
            trendView.setText("Trend: Need more data");
            trendView.setTextColor(ContextCompat.getColor(trendView.getContext(), android.R.color.darker_gray));
        }
    }

    private String getTrendText(int deviationFromBaseline) {
        if (deviationFromBaseline > 5) return "Current week ↑ above baseline";
        if (deviationFromBaseline > 2) return "Current week ↗ above baseline";
        if (deviationFromBaseline < -5) return "Current week ↓ below baseline";
        if (deviationFromBaseline < -2) return "Current week ↘ below baseline";
        return "Current week → at baseline level";
    }

    private int getTrendColor(int deviation) {
        if (deviation > 5) return ContextCompat.getColor(trendView.getContext(), R.color.high_red);
        if (deviation > 2) return ContextCompat.getColor(trendView.getContext(), R.color.average_yellow);
        if (deviation < -5) return ContextCompat.getColor(trendView.getContext(), R.color.excellent_green);
        if (deviation < -2) return ContextCompat.getColor(trendView.getContext(), R.color.good_blue);
        return ContextCompat.getColor(trendView.getContext(), android.R.color.white);
    }

    private void setDefaultRHRValues() {
        lastWeekView.setText("--");
        lastMonthView.setText("--");
        baselineView.setText("--");
        trendView.setText("Trend: No data");

        lastWeekView.setTextColor(ContextCompat.getColor(lastWeekView.getContext(), android.R.color.darker_gray));
        lastMonthView.setTextColor(ContextCompat.getColor(lastMonthView.getContext(), android.R.color.darker_gray));
        baselineView.setTextColor(ContextCompat.getColor(baselineView.getContext(), android.R.color.darker_gray));
        trendView.setTextColor(ContextCompat.getColor(trendView.getContext(), android.R.color.darker_gray));
    }

    public boolean isExpanded() {
        return isExpanded;
    }

    // Getters for the current values
    public int getLastWeekRHR() { return lastWeekRHR; }
    public int getLastMonthRHR() { return lastMonthRHR; }
    public int getCurrentBaselineRHR() { return currentBaselineRHR; }
}