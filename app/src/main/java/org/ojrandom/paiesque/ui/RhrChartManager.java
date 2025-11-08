package org.ojrandom.paiesque.ui;

import android.util.Log;
import android.widget.TextView;
import com.caverock.androidsvg.SVG;
import com.caverock.androidsvg.SVGImageView;
import org.ojrandom.paiesque.svg.ChartSvgGenerator;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class RhrChartManager {
    private static final String TAG = "RhrChartManager";

    private final SVGImageView weekChartView;
    private final SVGImageView monthChartView;
    private final SVGImageView allTimeChartView;
    private final TextView allTimeDateRangeView;
    private final ExecutorService executor;
    private final UiThreadRunner uiThreadRunner;

    public RhrChartManager(SVGImageView weekChartView, SVGImageView monthChartView,
                           SVGImageView allTimeChartView, TextView allTimeDateRangeView,
                           UiThreadRunner uiThreadRunner) {
        this.weekChartView = weekChartView;
        this.monthChartView = monthChartView;
        this.allTimeChartView = allTimeChartView;
        this.allTimeDateRangeView = allTimeDateRangeView;
        this.uiThreadRunner = uiThreadRunner;
        this.executor = Executors.newSingleThreadExecutor();
    }

    public void updateDailyRHRData(TreeMap<LocalDate, Integer> historicalRHR) {
        executor.execute(() -> {
            try {
                List<Map<String, String>> chartData = convertToChartData(historicalRHR);

                // Generate 7-day chart
                String weekSvg = ChartSvgGenerator.generate7DayRhrSvg(chartData);

                // Generate 30-day chart
                String monthSvg = ChartSvgGenerator.generate30DayRhrSvg(chartData);

                // Generate all-time chart
                String allTimeSvg = ChartSvgGenerator.generateAllTimeRhrSvg(chartData);

                uiThreadRunner.runOnUiThread(() -> {
                    try {
                        // Parse SVG strings and set to ImageViews
                        setSvgFromString(weekChartView, weekSvg);
                        setSvgFromString(monthChartView, monthSvg);
                        setSvgFromString(allTimeChartView, allTimeSvg);

                        // Update date range subtitle if available
                        if (allTimeDateRangeView != null && !chartData.isEmpty()) {
                            String firstDate = chartData.get(0).get("date");
                            String lastDate = chartData.get(chartData.size() - 1).get("date");
                            allTimeDateRangeView.setText(firstDate + " to " + lastDate);
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "Error setting SVG: " + e.getMessage());
                    }
                });
            } catch (Exception e) {
                Log.e(TAG, "Error generating charts: " + e.getMessage());
            }
        });
    }

    private void setSvgFromString(SVGImageView imageView, String svgString) {
        try {
            SVG svg = SVG.getFromString(svgString);
            imageView.setSVG(svg);
        } catch (Exception e) {
            Log.e(TAG, "Error parsing SVG: " + e.getMessage());
            // Set empty SVG on error
            try {
                String emptySvg = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><svg xmlns=\"http://www.w3.org/2000/svg\" width=\"800\" height=\"400\"><rect x=\"0\" y=\"0\" width=\"800\" height=\"400\" fill=\"#000000\"/><text x=\"400\" y=\"200\" text-anchor=\"middle\" fill=\"#CCCCCC\" font-size=\"14\">Chart Error</text></svg>";
                SVG svg = SVG.getFromString(emptySvg);
                imageView.setSVG(svg);
            } catch (Exception e2) {
                Log.e(TAG, "Error setting empty SVG: " + e2.getMessage());
            }
        }
    }

    private List<Map<String, String>> convertToChartData(TreeMap<LocalDate, Integer> historicalRHR) {
        List<Map<String, String>> result = new ArrayList<>();

        for (Map.Entry<LocalDate, Integer> entry : historicalRHR.entrySet()) {
            Map<String, String> dataPoint = new java.util.HashMap<>();
            dataPoint.put("date", entry.getKey().toString());
            dataPoint.put("resting_heart_rate", String.valueOf(entry.getValue()));
            result.add(dataPoint);
        }

        return result;
    }

    public void cleanup() {
        if (executor != null && !executor.isShutdown()) {
            executor.shutdownNow();
        }
    }

    public interface UiThreadRunner {
        void runOnUiThread(Runnable action);
    }
}