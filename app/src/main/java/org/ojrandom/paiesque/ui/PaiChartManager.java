package org.ojrandom.paiesque.ui;

import android.util.Log;
import android.widget.TextView;

import com.caverock.androidsvg.SVG;
import com.caverock.androidsvg.SVGImageView;
import com.caverock.androidsvg.SVGParseException;

import org.ojrandom.paiesque.svg.PaiChartSvgGenerator;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

public class PaiChartManager {
    private static final String TAG = "PaiChartManager";

    private final SVGImageView weekChart;
    private final SVGImageView monthChart;
    private final SVGImageView allTimeChart;
    private final TextView allTimeSubtitle;
    private final Consumer<Runnable> uiThreadRunner;

    public PaiChartManager(SVGImageView weekChart, SVGImageView monthChart,
                           SVGImageView allTimeChart, TextView allTimeSubtitle) {
        this(weekChart, monthChart, allTimeChart, allTimeSubtitle, null);
    }

    public PaiChartManager(SVGImageView weekChart, SVGImageView monthChart,
                           SVGImageView allTimeChart, TextView allTimeSubtitle,
                           Consumer<Runnable> uiThreadRunner) {
        this.weekChart = weekChart;
        this.monthChart = monthChart;
        this.allTimeChart = allTimeChart;
        this.allTimeSubtitle = allTimeSubtitle;
        this.uiThreadRunner = uiThreadRunner;
    }

    public void displayCharts(List<Map<String, String>> paiData) {
        try {
            if (paiData == null || paiData.isEmpty()) {
                Log.d(TAG, "No PAI data available for charts");
                showErrorCharts();
                return;
            }

            Log.d(TAG, "Displaying PAI charts with " + paiData.size() + " data points");

            // Generate SVG charts - this internally creates aggregated data
            String svg7Day = PaiChartSvgGenerator.generate7DayPaiSvg(paiData);
            String svg30Day = PaiChartSvgGenerator.generate30DayPaiSvg(paiData);
            String svgAllTime = PaiChartSvgGenerator.generateAllTimePaiSvg(paiData);

            // Get the aggregated data that was used for the all-time chart
            List<Map<String, String>> aggregatedData = PaiChartSvgGenerator.getAggregatedAllTimeData(paiData);
            Log.d(TAG, "Aggregated data size: " + aggregatedData.size());

            // Update UI on main thread using the thread-safe approach
            if (uiThreadRunner != null) {
                uiThreadRunner.accept(() -> {
                    try {
                        setChartSvg(weekChart, svg7Day, "7-day PAI");
                        setChartSvg(monthChart, svg30Day, "30-day PAI");
                        setChartSvg(allTimeChart, svgAllTime, "All-time PAI");
                        updateAllTimeSubtitle(aggregatedData); // Use aggregated data
                        Log.d(TAG, "All PAI charts displayed successfully");
                    } catch (Exception e) {
                        Log.e(TAG, "Error displaying PAI charts: " + e.getMessage());
                        showErrorChartsInternal();
                    }
                });
            } else {
                // Fallback - run directly if no UI thread runner provided
                setChartSvg(weekChart, svg7Day, "7-day PAI");
                setChartSvg(monthChart, svg30Day, "30-day PAI");
                setChartSvg(allTimeChart, svgAllTime, "All-time PAI");
                updateAllTimeSubtitle(aggregatedData); // Use aggregated data
            }

        } catch (Exception e) {
            Log.e(TAG, "Error generating PAI charts: " + e.getMessage());
            showErrorCharts();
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

        Log.d(TAG, "Checking aggregation type for " + data.size() + " data points");

        // Check multiple entries to see what's in the data
        for (int i = 0; i < Math.min(5, data.size()); i++) {
            Map<String, String> entry = data.get(i);
            String aggregation = entry.get("aggregated");
            Log.d(TAG, "Entry " + i + " aggregated field: " + aggregation + ", date: " + entry.get("date"));
        }

        // Check the first entry for aggregation type
        String aggregation = data.get(0).get("aggregated");
        if ("week".equals(aggregation)) {
            return "Weekly average";
        } else if ("month".equals(aggregation)) {
            return "Monthly average";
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

    private void showErrorCharts() {
        if (uiThreadRunner != null) {
            uiThreadRunner.accept(this::showErrorChartsInternal);
        } else {
            showErrorChartsInternal();
        }
    }

    private void showErrorChartsInternal() {
        showErrorChart(weekChart, "No PAI Data");
        showErrorChart(monthChart, "No PAI Data");
        showErrorChart(allTimeChart, "No PAI Data");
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
}