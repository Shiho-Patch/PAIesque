package org.ojrandom.paiesque.ui;

import android.util.Log;
import android.widget.TextView;

import com.caverock.androidsvg.SVG;
import com.caverock.androidsvg.SVGImageView;
import com.caverock.androidsvg.SVGParseException;

import org.ojrandom.paiesque.data.DateSorter;
import org.ojrandom.paiesque.rhr.RhrResult;
import org.ojrandom.paiesque.svg.RestingHeartRateChartSvgGenerator;

import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

public class RhrChartManager {
    private static final String TAG = "RhrChartManager";

    private final SVGImageView weekChart;
    private final SVGImageView monthChart;
    private final SVGImageView allTimeChart;
    private final TextView allTimeSubtitle;
    private final Consumer<Runnable> uiThreadRunner;

    // Store daily RHR data separately since RhrResult no longer contains it
    private Map<LocalDate, Integer> dailyRHR = new HashMap<>();

    public RhrChartManager(SVGImageView weekChart, SVGImageView monthChart,
                           SVGImageView allTimeChart, TextView allTimeSubtitle) {
        this(weekChart, monthChart, allTimeChart, allTimeSubtitle, null);
    }

    public RhrChartManager(SVGImageView weekChart, SVGImageView monthChart,
                           SVGImageView allTimeChart, TextView allTimeSubtitle,
                           Consumer<Runnable> uiThreadRunner) {
        this.weekChart = weekChart;
        this.monthChart = monthChart;
        this.allTimeChart = allTimeChart;
        this.allTimeSubtitle = allTimeSubtitle;
        this.uiThreadRunner = uiThreadRunner;
    }

    /**
     * Update the daily RHR data and refresh charts
     * This is the new primary method to use
     */
    public void updateDailyRHRData(Map<LocalDate, Integer> dailyRHRData) {
        this.dailyRHR = dailyRHRData != null ? new HashMap<>(dailyRHRData) : new HashMap<>();
        displayCharts();
    }

    /**
     * Display charts with the current daily RHR data
     */
    public void displayCharts() {
        try {
            if (dailyRHR == null || dailyRHR.isEmpty()) {
                Log.d(TAG, "No RHR data available for charts");
                showErrorCharts();
                return;
            }

            Log.d(TAG, "Displaying RHR charts with " + dailyRHR.size() + " data points");

            // Convert daily RHR to chart format
            List<Map<String, String>> rhrChartData = convertDailyRHRToChartFormat(dailyRHR);

            // Generate SVG charts
            String svg7Day = RestingHeartRateChartSvgGenerator.generate7DayRhrSvg(rhrChartData);
            String svg30Day = RestingHeartRateChartSvgGenerator.generate30DayRhrSvg(rhrChartData);
            String svgAllTime = RestingHeartRateChartSvgGenerator.generateAllTimeRhrSvg(rhrChartData);

            // Get aggregated data for subtitle
            List<Map<String, String>> aggregatedData = RestingHeartRateChartSvgGenerator.getAggregatedAllTimeData(rhrChartData);

            // Update UI on main thread using the thread-safe approach
            if (uiThreadRunner != null) {
                uiThreadRunner.accept(() -> {
                    try {
                        setChartSvg(weekChart, svg7Day, "7-day RHR");
                        setChartSvg(monthChart, svg30Day, "30-day RHR");
                        setChartSvg(allTimeChart, svgAllTime, "All-time RHR");
                        updateAllTimeSubtitle(aggregatedData); // Add subtitle update
                        Log.d(TAG, "All RHR charts displayed successfully");
                    } catch (Exception e) {
                        Log.e(TAG, "Error displaying RHR charts: " + e.getMessage());
                        showErrorChartsInternal();
                    }
                });
            } else {
                // Fallback - run directly if no UI thread runner provided
                setChartSvg(weekChart, svg7Day, "7-day RHR");
                setChartSvg(monthChart, svg30Day, "30-day RHR");
                setChartSvg(allTimeChart, svgAllTime, "All-time RHR");
                updateAllTimeSubtitle(aggregatedData); // Add subtitle update
            }

        } catch (Exception e) {
            Log.e(TAG, "Error generating RHR charts: " + e.getMessage());
            showErrorCharts();
        }
    }

    /**
     * OLD METHOD - Now does nothing since RhrResult no longer contains dailyRHR
     * This is kept to avoid compilation errors but should not be used
     */
    public void displayCharts(RhrResult rhrResult) {
        Log.w(TAG, "displayCharts(RhrResult) is deprecated. Use updateDailyRHRData() instead.");
        if (dailyRHR.isEmpty()) {
            showErrorCharts();
        } else {
            displayCharts(); // Use the current stored data
        }
    }

    private List<Map<String, String>> convertDailyRHRToChartFormat(Map<LocalDate, Integer> dailyRHR) {
        List<Map<String, String>> rhrData = new ArrayList<>();

        for (Map.Entry<LocalDate, Integer> entry : dailyRHR.entrySet()) {
            Map<String, String> dayData = new HashMap<>();
            dayData.put("date", entry.getKey().toString());
            dayData.put("resting_heart_rate", String.valueOf(entry.getValue()));
            rhrData.add(dayData);
        }

        // Sort by date (newest first)
        DateSorter sorter = new DateSorter();
        return sorter.sortPointsByDate(rhrData, false);
    }

    private void updateAllTimeSubtitle(List<Map<String, String>> data) {
        if (data != null && !data.isEmpty() && allTimeSubtitle != null) {
            String newestDate = data.get(data.size() - 1).get("date");
            String oldestDate = data.get(0).get("date");

            String formattedOldest = formatDateForDisplay(oldestDate, "MMM yyyy");
            String formattedNewest = formatDateForDisplay(newestDate, "MMM yyyy");

            String aggregationType = getAggregationType(data);

            allTimeSubtitle.setText(String.format("%s - %s • %s", formattedOldest, formattedNewest, aggregationType));
        }
    }

    private String getAggregationType(List<Map<String, String>> data) {
        if (data == null || data.isEmpty()) return "Daily values";

        // Check the first entry for aggregation type
        String aggregation = data.get(0).get("aggregated");
        if ("week".equals(aggregation)) {
            return "Weekly minimum";
        } else if ("month".equals(aggregation)) {
            return "Monthly minimum";
        }

        return "Daily values";
    }

    private String formatDateForDisplay(String dateStr, String pattern) {
        try {
            SimpleDateFormat inputFormat = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault());
            SimpleDateFormat outputFormat = new SimpleDateFormat(pattern, Locale.getDefault());
            Date date = inputFormat.parse(dateStr);
            return outputFormat.format(date);
        } catch (Exception e) {
            Log.e(TAG, "Error parsing date: " + dateStr, e);
            return dateStr;
        }
    }

    private void setChartSvg(SVGImageView chartView, String svgString, String chartName) {
        if (chartView != null && svgString != null) {
            try {
                chartView.setSVG(SVG.getFromString(svgString));
                Log.d(TAG, chartName + " chart displayed");
            } catch (SVGParseException e) {
                Log.e(TAG, "Error parsing " + chartName + " SVG: " + e.getMessage());
                showErrorChart(chartView, "Chart Error");
            }
        }
    }

    private void showErrorCharts() {
        if (uiThreadRunner != null) {
            uiThreadRunner.accept(this::showErrorChartsInternal);
        } else {
            showErrorChartsInternal();
        }
    }

    private void showErrorChartsInternal() {
        showErrorChart(weekChart, "No RHR Data");
        showErrorChart(monthChart, "No RHR Data");
        showErrorChart(allTimeChart, "No RHR Data");

        // Clear subtitle on error
        if (allTimeSubtitle != null) {
            allTimeSubtitle.setText("");
        }
    }

    private void showErrorChart(SVGImageView chartView, String errorMessage) {
        if (chartView != null) {
            try {
                String errorSvg = createErrorSvg(errorMessage);
                chartView.setSVG(SVG.getFromString(errorSvg));
            } catch (Exception e) {
                Log.e(TAG, "Could not display error chart: " + e.getMessage());
            }
        }
    }

    private String createErrorSvg(String errorMessage) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" +
                "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"200\" height=\"100\">" +
                "<rect width=\"100%\" height=\"100%\" fill=\"#1A1A1A\"/>" +
                "<text x=\"100\" y=\"50\" text-anchor=\"middle\" fill=\"white\" font-size=\"12\">" +
                errorMessage + "</text>" +
                "</svg>";
    }

    /**
     * Get the current daily RHR data
     */
    public Map<LocalDate, Integer> getDailyRHR() {
        return new HashMap<>(dailyRHR);
    }

    /**
     * Clear the current RHR data
     */
    public void clearData() {
        dailyRHR.clear();
        showErrorCharts();
    }
}