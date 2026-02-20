package org.ojrandom.paiesque.chart;

import android.content.Context;
import android.widget.LinearLayout;

import com.caverock.androidsvg.SVG;
import com.caverock.androidsvg.SVGImageView;

import org.ojrandom.paiesque.data.AppConstants;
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
    private final org.ojrandom.paiesque.ui.chart.ChartDataProcessor dataProcessor;
    private final SettingsRepository settingsRepository;
    private int deviceId;  // CHANGED: removed final modifier

    private org.ojrandom.paiesque.chart.TrimpChartGenerator chartGenerator;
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
        this.dataProcessor = new org.ojrandom.paiesque.ui.chart.ChartDataProcessor();
        this.chartGenerator = new org.ojrandom.paiesque.chart.TrimpChartGenerator(context, currentZoomFactor);
    }

    /**
     * NEW: Update device ID and regenerate chart
     */
    public void updateDeviceId(int newDeviceId) {
        if (this.deviceId != newDeviceId) {
            AppLogger.d(TAG, "updateDeviceId: from " + this.deviceId + " to " + newDeviceId);
            this.deviceId = newDeviceId;
            regenerateChart();
        }
    }

    /**
     * Update zoom factor and recreate chart generator
     */
    public void setZoomFactor(float zoomFactor) {
        if (zoomFactor != currentZoomFactor) {
            this.currentZoomFactor = zoomFactor;
            this.chartGenerator = new org.ojrandom.paiesque.chart.TrimpChartGenerator(context, currentZoomFactor);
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

        // Query TRIMP data
        List<ChartDataRepository.TrimpDayData> trimpData =
                dataRepository.getTrimpData(deviceId, currentTrimpMethod, startDate, currentEndDate);

        AppLogger.d(TAG, "regenerateChart: TRIMP query returned " + trimpData.size() + " days of data");

        if (trimpData.isEmpty()) {
            AppLogger.d(TAG, "regenerateChart: no data, showing empty chart");
            showEmptyChart();
            return;
        }

        // Get current layer states from settings
        SettingsRepository.ChartSettings settings = settingsRepository.getChartSettings();
        AppLogger.d(TAG, "regenerateChart: Layer states from settings - TRIMP=" + settings.isLayerTrimp() +
                ", ACWR/POL=" + settings.isLayerAcwrPol() +
                ", 7DAY=" + settings.isLayer7day() +
                ", RHR=" + settings.isLayerRhr() +
                ", HRV=" + settings.isLayerHrv());

        // Query ACWR and Polarized data if layer is enabled
        List<ChartDataRepository.MetricsDayData> acwrData = null;
        List<ChartDataRepository.MetricsDayData> polarizedData = null;
        double maxAcwrValue = 4.0; // Default max

        if (settings.isLayerAcwrPol()) {
            AppLogger.d(TAG, "regenerateChart: ACWR/POL layer is enabled, loading data for method=" + currentTrimpMethod);

            // ACWR data (metric_id = 1 for ACWR_EWMA)
            acwrData = dataRepository.getMetricsData(deviceId,
                    AppConstants.TrainingMetrics.ACWR_EWMA,
                    currentTrimpMethod, startDate, currentEndDate);

            AppLogger.d(TAG, "regenerateChart: ACWR data loaded = " + (acwrData != null ? acwrData.size() : 0) + " days");

            // Polarized data (metric_id = 2 for POLARIZED)
            polarizedData = dataRepository.getMetricsData(deviceId,
                    AppConstants.TrainingMetrics.POLARIZED,
                    currentTrimpMethod, startDate, currentEndDate);

            AppLogger.d(TAG, "regenerateChart: Polarized data loaded = " + (polarizedData != null ? polarizedData.size() : 0) + " days");

            if (acwrData != null && !acwrData.isEmpty()) {
                maxAcwrValue = dataRepository.getMaxAcwrValue(acwrData);
                AppLogger.d(TAG, "regenerateChart: max ACWR value = " + maxAcwrValue);
            }
        } else {
            AppLogger.d(TAG, "regenerateChart: ACWR/POL layer is disabled");
        }

        // Group TRIMP data if needed
        int maxBars = dataProcessor.calculateMaxBars(context);
        trimpData = dataProcessor.groupDataIfNeeded(trimpData, maxBars);

        org.ojrandom.paiesque.chart.TrimpChartGenerator.LayerStates layerStates = new org.ojrandom.paiesque.chart.TrimpChartGenerator.LayerStates(
                settings.isLayerTrimp(),
                settings.isLayerAcwrPol(),
                settings.isLayer7day(),
                settings.isLayerRhr(),
                settings.isLayerHrv()
        );

        // Generate and display chart with all data
        double maxTrimp = dataRepository.getMaxTrimpScore(trimpData);
        SVG svg = chartGenerator.generateChart(trimpData, acwrData, polarizedData,
                maxTrimp, maxAcwrValue, layerStates);

        // Store SVG string for saving
        this.lastGeneratedSvgString = chartGenerator.getLastGeneratedSvgString();

        if (svg != null) {
            displayChart(svg);
            AppLogger.d(TAG, "regenerateChart: Chart displayed successfully");
        } else {
            AppLogger.e(TAG, "regenerateChart: Failed to generate SVG");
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
        org.ojrandom.paiesque.chart.TrimpChartGenerator.LayerStates emptyLayers = new org.ojrandom.paiesque.chart.TrimpChartGenerator.LayerStates(
                false, false, false, false, false
        );
        SVG svg = chartGenerator.generateChart(null, null, null, 0, 0, emptyLayers);
        if (svg != null) {
            displayChart(svg);
        }
    }

    /**
     * Call when screen orientation changes
     */
    public void onConfigurationChanged() {
        // Recreate chart generator with new screen dimensions but same zoom factor
        this.chartGenerator = new org.ojrandom.paiesque.chart.TrimpChartGenerator(context, currentZoomFactor);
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