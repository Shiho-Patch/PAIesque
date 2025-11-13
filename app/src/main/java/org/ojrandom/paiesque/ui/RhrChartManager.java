package org.ojrandom.paiesque.ui;

import android.util.Log;
import android.view.ViewTreeObserver;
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

        setupChartViewListeners();
    }

    private void setupChartViewListeners() {
        ViewTreeObserver.OnGlobalLayoutListener layoutListener = new ViewTreeObserver.OnGlobalLayoutListener() {
            @Override
            public void onGlobalLayout() {
                // Charts are now measured, we can use their actual dimensions
                weekChartView.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                monthChartView.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                allTimeChartView.getViewTreeObserver().removeOnGlobalLayoutListener(this);
            }
        };

        weekChartView.getViewTreeObserver().addOnGlobalLayoutListener(layoutListener);
        monthChartView.getViewTreeObserver().addOnGlobalLayoutListener(layoutListener);
        allTimeChartView.getViewTreeObserver().addOnGlobalLayoutListener(layoutListener);
    }

    public void updateDailyRHRData(TreeMap<LocalDate, Integer> historicalRHR) {
        executor.execute(() -> {
            try {
                List<Map<String, String>> chartData = convertToChartData(historicalRHR);

                // Get actual chart container dimensions
                int weekWidth = getMeasuredWidth(weekChartView);
                int weekHeight = getMeasuredHeight(weekChartView);
                int monthWidth = getMeasuredWidth(monthChartView);
                int monthHeight = getMeasuredHeight(monthChartView);
                int allTimeWidth = getMeasuredWidth(allTimeChartView);
                int allTimeHeight = getMeasuredHeight(allTimeChartView);

                // Generate charts with responsive dimensions
                String weekSvg = ChartSvgGenerator.generate7DayRhrSvg(chartData, weekWidth, weekHeight);
                String monthSvg = ChartSvgGenerator.generate30DayRhrSvg(chartData, monthWidth, monthHeight);
                String allTimeSvg = ChartSvgGenerator.generateAllTimeRhrSvg(chartData, allTimeWidth, allTimeHeight);

                uiThreadRunner.runOnUiThread(() -> {
                    try {
                        setSvgFromString(weekChartView, weekSvg);
                        setSvgFromString(monthChartView, monthSvg);
                        setSvgFromString(allTimeChartView, allTimeSvg);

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

    private int getMeasuredWidth(SVGImageView chartView) {
        int width = chartView.getWidth();
        if (width <= 0) {
            // Fallback: use screen width minus padding
            width = chartView.getContext().getResources().getDisplayMetrics().widthPixels - 32;
        }
        return Math.max(width, 300); // Minimum width
    }

    private int getMeasuredHeight(SVGImageView chartView) {
        int height = chartView.getHeight();
        if (height <= 0) {
            // Fallback: use optimal height based on screen size
            int screenHeight = chartView.getContext().getResources().getDisplayMetrics().heightPixels;
            height = getOptimalChartHeight(screenHeight);
        }
        return Math.max(height, 200); // Minimum height
    }

    private int getOptimalChartHeight(int screenHeight) {
        // Adjust chart height based on screen size
        if (screenHeight > 1600) {
            return 300; // Large screens
        } else if (screenHeight > 1200) {
            return 250; // Medium-large screens
        } else {
            return 200; // Standard mobile screens
        }
    }

    private void setSvgFromString(SVGImageView imageView, String svgString) {
        try {
            SVG svg = SVG.getFromString(svgString);
            imageView.setSVG(svg);
        } catch (Exception e) {
            Log.e(TAG, "Error parsing SVG: " + e.getMessage());
            try {
                int width = getMeasuredWidth(imageView);
                int height = getMeasuredHeight(imageView);
                String emptySvg = createEmptySvg(width, height, "Chart Error");
                SVG svg = SVG.getFromString(emptySvg);
                imageView.setSVG(svg);
            } catch (Exception e2) {
                Log.e(TAG, "Error setting empty SVG: " + e2.getMessage());
            }
        }
    }

    private String createEmptySvg(int width, int height, String message) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" +
                "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"" + width +
                "\" height=\"" + height + "\" viewBox=\"0 0 " + width + " " + height + "\">" +
                "<rect x=\"0\" y=\"0\" width=\"" + width + "\" height=\"" + height +
                "\" fill=\"#000000\"/>" +
                "<text x=\"" + (width / 2) + "\" y=\"" + (height / 2) +
                "\" text-anchor=\"middle\" fill=\"#CCCCCC\" font-size=\"14\">" + message + "</text>" +
                "</svg>";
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