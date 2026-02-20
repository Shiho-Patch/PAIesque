package org.ojrandom.paiesque.chart;

import android.content.Context;
import android.widget.LinearLayout;

import com.caverock.androidsvg.SVG;
import com.caverock.androidsvg.SVGImageView;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.data.SettingsRepository;
import org.ojrandom.paiesque.chart.ChartDataRepository;
import org.ojrandom.paiesque.logging.AppLogger;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Controls chart display and regeneration
 */
public class ChartViewController {
    private static final String TAG = "ChartViewController";

    private final Context context;
    private final LinearLayout chartContainer;
    private final ChartDataRepository dataRepository;
    private final org.ojrandom.paiesque.chart.ChartDataProcessor dataProcessor;
    private final SettingsRepository settingsRepository;
    private int deviceId;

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
        this.dataProcessor = new org.ojrandom.paiesque.chart.ChartDataProcessor();
        this.chartGenerator = new org.ojrandom.paiesque.chart.TrimpChartGenerator(context, currentZoomFactor);
    }

    public void updateDeviceId(int newDeviceId) {
        if (this.deviceId != newDeviceId) {
            AppLogger.d(TAG, "updateDeviceId: from " + this.deviceId + " to " + newDeviceId);
            this.deviceId = newDeviceId;
            regenerateChart();
        }
    }

    public void setZoomFactor(float zoomFactor) {
        if (zoomFactor != currentZoomFactor) {
            this.currentZoomFactor = zoomFactor;
            this.chartGenerator = new org.ojrandom.paiesque.chart.TrimpChartGenerator(context, currentZoomFactor);
            settingsRepository.saveChartZoomFactor(zoomFactor);
            regenerateChart();
        }
    }

    public float getZoomFactor() {
        return currentZoomFactor;
    }

    public void updateSettings(int trimpMethod, int endDate, int duration) {
        this.currentTrimpMethod = trimpMethod;
        this.currentEndDate = endDate;
        this.currentDuration = duration;
        regenerateChart();
    }

    public SettingsRepository.ChartSettings getCurrentSettings() {
        return settingsRepository.getChartSettings();
    }

    public void regenerateChart() {
        AppLogger.d(TAG, "regenerateChart: called with deviceId=" + deviceId +
                ", method=" + currentTrimpMethod +
                ", endDate=" + currentEndDate +
                ", duration=" + currentDuration +
                ", zoom=" + currentZoomFactor);

        if (currentEndDate == 0 || currentDuration == 0) {
            AppLogger.d(TAG, "regenerateChart: invalid parameters - showing empty chart");
            showEmptyChart();
            return;
        }

        LocalDate endLocalDate;
        if (currentEndDate == 0) {
            endLocalDate = LocalDate.now();
        } else {
            endLocalDate = dataProcessor.intToLocalDate(currentEndDate);
        }

        LocalDate startLocalDate = endLocalDate.minusDays(currentDuration - 1);
        int startDate = dataProcessor.localDateToInt(startLocalDate);

        // ========== CREATE COMPLETE DATE LIST FOR THE TIME SPAN ==========
        List<LocalDate> allDates = new ArrayList<>();
        LocalDate current = startLocalDate;
        while (!current.isAfter(endLocalDate)) {
            allDates.add(current);
            current = current.plusDays(1);
        }
        AppLogger.d(TAG, "regenerateChart: date range has " + allDates.size() + " days");

        // Query TRIMP data
        List<ChartDataRepository.TrimpDayData> trimpData =
                dataRepository.getTrimpData(deviceId, currentTrimpMethod, startDate, currentEndDate);

        if (trimpData.isEmpty()) {
            AppLogger.d(TAG, "regenerateChart: no data, showing empty chart");
            showEmptyChart();
            return;
        }

        SettingsRepository.ChartSettings settings = settingsRepository.getChartSettings();

        // Query ACWR and Polarized data
        List<ChartDataRepository.MetricsDayData> acwrData = null;
        List<ChartDataRepository.MetricsDayData> polarizedData = null;
        double maxAcwrValue = 4.0;

        if (settings.isLayerAcwrPol()) {
            acwrData = dataRepository.getMetricsData(deviceId,
                    AppConstants.TrainingMetrics.ACWR_EWMA,
                    currentTrimpMethod, startDate, currentEndDate);

            polarizedData = dataRepository.getMetricsData(deviceId,
                    AppConstants.TrainingMetrics.POLARIZED,
                    currentTrimpMethod, startDate, currentEndDate);

            if (acwrData != null && !acwrData.isEmpty()) {
                maxAcwrValue = dataRepository.getMaxAcwrValue(acwrData);
            }
        }

        // Query RHR data
        List<ChartDataRepository.RhrDayData> rhrData = null;
        double[] rhrRange = new double[]{0, 100};
        double avgRhr = 0;

        if (settings.isLayerRhr()) {
            rhrData = dataRepository.getRhrData(deviceId, startDate, currentEndDate);
            if (rhrData != null && !rhrData.isEmpty()) {
                rhrRange = dataRepository.getRhrRange(rhrData);
                avgRhr = dataRepository.getAverageRhr(rhrData);
                AppLogger.d(TAG, "regenerateChart: RHR data has " + rhrData.size() + " days");
            }
        }

        // Query HRV data
        List<ChartDataRepository.HrvDayData> hrvData = null;
        double[] hrvRange = new double[]{0, 100};
        double avgHrv = 0;

        if (settings.isLayerHrv()) {
            hrvData = dataRepository.getHrvData(deviceId, startDate, currentEndDate);
            if (hrvData != null && !hrvData.isEmpty()) {
                hrvRange = dataRepository.getHrvRange(hrvData);
                avgHrv = dataRepository.getAverageHrv(hrvData);
                AppLogger.d(TAG, "regenerateChart: HRV data has " + hrvData.size() + " days");
            }
        }

        // Group TRIMP data if needed
        int maxBars = dataProcessor.calculateMaxBars(context);
        trimpData = dataProcessor.groupDataIfNeeded(trimpData, maxBars);

        TrimpChartGenerator.LayerStates layerStates = new TrimpChartGenerator.LayerStates(
                settings.isLayerTrimp(),
                settings.isLayerAcwrPol(),
                settings.isLayer7day(),
                settings.isLayerRhr(),
                settings.isLayerHrv()
        );

        double maxTrimp = dataRepository.getMaxTrimpScore(trimpData);

        // Pass allDates to the generator
        SVG svg = chartGenerator.generateChart(allDates, trimpData, acwrData, polarizedData,
                rhrData, hrvData,
                maxTrimp, maxAcwrValue,
                rhrRange, avgRhr,
                hrvRange, avgHrv,
                layerStates);

        this.lastGeneratedSvgString = chartGenerator.getLastGeneratedSvgString();

        if (svg != null) {
            displayChart(svg);
        }
    }

    private void displayChart(SVG svg) {
        chartContainer.removeAllViews();

        SVGImageView imageView = new SVGImageView(context);
        imageView.setSVG(svg);

        int screenWidth = context.getResources().getDisplayMetrics().widthPixels;
        int chartHeight = (int)(screenWidth * 1.3);
        imageView.setLayoutParams(new LinearLayout.LayoutParams(
                screenWidth, chartHeight));

        chartContainer.addView(imageView);
    }

    private void showEmptyChart() {
        TrimpChartGenerator.LayerStates emptyLayers = new TrimpChartGenerator.LayerStates(
                false, false, false, false, false
        );
        SVG svg = chartGenerator.generateChart(null, null, null, null, null, null,
                0, 0, new double[]{0,100}, 0, new double[]{0,100}, 0, emptyLayers);
        if (svg != null) {
            displayChart(svg);
        }
    }

    public void onConfigurationChanged() {
        this.chartGenerator = new org.ojrandom.paiesque.chart.TrimpChartGenerator(context, currentZoomFactor);
        regenerateChart();
    }

    public String getLastGeneratedSvgString() {
        return lastGeneratedSvgString;
    }

    public boolean hasData() {
        return lastGeneratedSvgString != null && !lastGeneratedSvgString.contains("No data available");
    }
}