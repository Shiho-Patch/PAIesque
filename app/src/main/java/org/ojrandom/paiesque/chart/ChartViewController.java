package org.ojrandom.paiesque.ui.chart;

import android.content.Context;
import android.widget.LinearLayout;

import com.caverock.androidsvg.SVG;
import com.caverock.androidsvg.SVGImageView;

import org.ojrandom.paiesque.data.SettingsRepository;
import org.ojrandom.paiesque.data.chart.ChartDataRepository;
import org.ojrandom.paiesque.logging.AppLogger;

import java.time.LocalDate;
import java.util.List;

/**
 * Controls chart display and regeneration
 * Handles all chart-related UI and logic
 */
public class ChartViewController {
    private static final String TAG = "ChartViewController";

    private final Context context;
    private final LinearLayout chartContainer;
    private final ChartDataRepository dataRepository;
    private final ChartDataProcessor dataProcessor;
    private final SettingsRepository settingsRepository;
    private final int deviceId;

    private TrimpChartGenerator chartGenerator;
    private float currentZoomFactor;
    private int currentTrimpMethod;
    private int currentEndDate;
    private int currentDuration;

    private String lastGeneratedSvgString;

    public ChartViewController(Context context, LinearLayout chartContainer,
                               ChartDataRepository dataRepository,
                               SettingsRepository settingsRepository,
                               int deviceId,
                               float initialZoomFactor,
                               int initialTrimpMethod,
                               int initialEndDate,
                               int initialDuration) {
        this.context = context;
        this.chartContainer = chartContainer;
        this.dataRepository = dataRepository;
        this.settingsRepository = settingsRepository;
        this.deviceId = deviceId;
        this.currentZoomFactor = initialZoomFactor;
        this.currentTrimpMethod = initialTrimpMethod;
        this.currentEndDate = initialEndDate;
        this.currentDuration = initialDuration;
        this.dataProcessor = new ChartDataProcessor();
        this.chartGenerator = new TrimpChartGenerator(context, currentZoomFactor);
    }

    /**
     * Update zoom factor and recreate chart generator
     */
    public void setZoomFactor(float zoomFactor) {
        if (zoomFactor != currentZoomFactor) {
            this.currentZoomFactor = zoomFactor;
            this.chartGenerator = new TrimpChartGenerator(context, currentZoomFactor);
            settingsRepository.saveChartZoomFactor(zoomFactor);
            regenerateChart();
        }
    }

    /**
     * Get current zoom factor
     */
    public float getZoomFactor() {
        return currentZoomFactor;
    }

    /**
     * Update settings and regenerate chart
     */
    public void updateSettings(int trimpMethod, int endDate, int duration) {
        this.currentTrimpMethod = trimpMethod;
        this.currentEndDate = endDate;
        this.currentDuration = duration;
        regenerateChart();
    }

    /**
     * Get current settings from repository (for saving)
     */
    public SettingsRepository.ChartSettings getCurrentSettings() {
        return settingsRepository.getChartSettings();
    }

    /**
     * Regenerate chart with current settings and layer states
     */
    public void regenerateChart() {
        AppLogger.d(TAG, "regenerateChart: called with deviceId=" + deviceId +
                ", method=" + currentTrimpMethod +
                ", endDate=" + currentEndDate +
                ", duration=" + currentDuration +
                ", zoom=" + currentZoomFactor);

        // deviceId == -1 is valid for merged devices
        if (currentEndDate == 0 || currentDuration == 0) {
            AppLogger.d(TAG, "regenerateChart: invalid parameters - endDate=" + currentEndDate +
                    ", duration=" + currentDuration + " - showing empty chart");
            showEmptyChart();
            return;
        }

        // Calculate start date from end date and duration
        LocalDate endLocalDate;
        if (currentEndDate == 0) {
            endLocalDate = LocalDate.now();
            AppLogger.d(TAG, "regenerateChart: using today for end date: " + endLocalDate);
        } else {
            endLocalDate = dataProcessor.intToLocalDate(currentEndDate);
            AppLogger.d(TAG, "regenerateChart: end date from int: " + currentEndDate + " -> " + endLocalDate);
        }

        LocalDate startLocalDate = endLocalDate.minusDays(currentDuration - 1);
        int startDate = dataProcessor.localDateToInt(startLocalDate);

        AppLogger.d(TAG, "regenerateChart: querying data from " + startDate + " to " + currentEndDate);

        // Query data
        List<ChartDataRepository.TrimpDayData> data =
                dataRepository.getTrimpData(deviceId, currentTrimpMethod, startDate, currentEndDate);

        AppLogger.d(TAG, "regenerateChart: query returned " + data.size() + " days of data");

        if (data.isEmpty()) {
            AppLogger.d(TAG, "regenerateChart: no data, showing empty chart");
            showEmptyChart();
            return;
        }

        // Group data if needed
        int maxBars = dataProcessor.calculateMaxBars(context);
        data = dataProcessor.groupDataIfNeeded(data, maxBars);

        // Get current layer states from settings
        SettingsRepository.ChartSettings settings = settingsRepository.getChartSettings();
        TrimpChartGenerator.LayerStates layerStates = new TrimpChartGenerator.LayerStates(
                settings.isLayerTrimp(),
                settings.isLayerAcwrPol(),
                settings.isLayer7day(),
                settings.isLayerRhr(),
                settings.isLayerHrv()
        );

        // Generate and display chart with layer states
        double maxTrimp = dataRepository.getMaxTrimpScore(data);
        SVG svg = chartGenerator.generateChart(data, maxTrimp, layerStates);

        // Store SVG string for saving
        this.lastGeneratedSvgString = chartGenerator.getLastGeneratedSvgString();

        if (svg != null) {
            displayChart(svg);
        }
    }

    private void displayChart(SVG svg) {
        chartContainer.removeAllViews();

        SVGImageView imageView = new SVGImageView(context);
        imageView.setSVG(svg);

        // Match the 1.3 ratio from generator
        int screenWidth = context.getResources().getDisplayMetrics().widthPixels;
        int chartHeight = (int)(screenWidth * 1.3);
        imageView.setLayoutParams(new LinearLayout.LayoutParams(
                screenWidth, chartHeight));

        chartContainer.addView(imageView);
    }

    private void showEmptyChart() {
        // Create empty layer states (all false)
        org.ojrandom.paiesque.ui.chart.TrimpChartGenerator.LayerStates emptyLayers = new TrimpChartGenerator.LayerStates(
                false, false, false, false, false
        );
        SVG svg = chartGenerator.generateChart(null, 0, emptyLayers);
        if (svg != null) {
            displayChart(svg);
        }
    }

    /**
     * Call when screen orientation changes
     */
    public void onConfigurationChanged() {
        // Recreate chart generator with new screen dimensions but same zoom factor
        this.chartGenerator = new org.ojrandom.paiesque.ui.chart.TrimpChartGenerator(context, currentZoomFactor);
        regenerateChart();
    }

    /**
     * Get the last generated SVG as string (for saving)
     */
    public String getLastGeneratedSvgString() {
        return lastGeneratedSvgString;
    }

    /**
     * Check if chart has data
     */
    public boolean hasData() {
        return lastGeneratedSvgString != null && !lastGeneratedSvgString.contains("No data available");
    }
}