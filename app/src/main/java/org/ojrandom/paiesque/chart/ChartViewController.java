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

        // DEBUG: Log the date range being queried
        AppLogger.d(TAG, "regenerateChart: DATE RANGE - start=" + startDate +
                " (" + startLocalDate + "), end=" + currentEndDate + " (" + endLocalDate + ")");

        // Create complete date list for the time span
        List<LocalDate> allDates = new ArrayList<>();
        LocalDate current = startLocalDate;
        while (!current.isAfter(endLocalDate)) {
            allDates.add(current);
            current = current.plusDays(1);
        }
        AppLogger.d(TAG, "regenerateChart: date range has " + allDates.size() + " days");

        // Get current settings
        SettingsRepository.ChartSettings settings = settingsRepository.getChartSettings();

        // Determine which main layer is active (TRIMP or ROLLING)
        boolean useRolling = settings.isLayer7day();
        boolean useTrimp = settings.isLayerTrimp();

        // Query TRIMP data (needed for both TRIMP layer and ROLLING layer for zone colors)
        List<ChartDataRepository.TrimpDayData> trimpData = null;
        if (useTrimp || useRolling) {
            trimpData = dataRepository.getTrimpData(deviceId, currentTrimpMethod, startDate, currentEndDate);
            AppLogger.d(TAG, "regenerateChart: TRIMP query returned " +
                    (trimpData != null ? trimpData.size() : 0) + " days of data");

            // DEBUG: Log the actual dates returned
            if (trimpData != null) {
                for (ChartDataRepository.TrimpDayData day : trimpData) {
                    AppLogger.d(TAG, "TRIMP data date: " + day.date + " (" +
                            dataProcessor.localDateToInt(day.date) + ")");
                }
            }
        }

        // Query ROLLING data if layer is enabled
        List<ChartDataRepository.RollingDayData> rollingData = null;
        double maxRollingValue = 100.0;

        if (useRolling) {
            rollingData = dataRepository.getRollingData(deviceId, currentTrimpMethod, startDate, currentEndDate);
            if (rollingData != null && !rollingData.isEmpty()) {
                maxRollingValue = dataRepository.getMaxRollingValue(rollingData);
                AppLogger.d(TAG, "regenerateChart: ROLLING data has " + rollingData.size() +
                        " days, max value = " + maxRollingValue);

                // DEBUG: Log the actual dates returned
                for (ChartDataRepository.RollingDayData day : rollingData) {
                    AppLogger.d(TAG, "ROLLING data date: " + day.date + " (" +
                            dataProcessor.localDateToInt(day.date) + ")");
                }
            }
        }

        // Query ACWR and Polarized data
        List<ChartDataRepository.MetricsDayData> acwrData = null;
        List<ChartDataRepository.MetricsDayData> polarizedData = null;
        double maxAcwrValue = 4.0;

        if (settings.isLayerAcwrPol()) {
            acwrData = dataRepository.getMetricsData(deviceId,
                    AppConstants.TrainingMetrics.ACWR_EWMA,
                    currentTrimpMethod, startDate, currentEndDate);

            // DEBUG: Log ACWR dates
            if (acwrData != null) {
                AppLogger.d(TAG, "ACWR data has " + acwrData.size() + " days");
                for (ChartDataRepository.MetricsDayData day : acwrData) {
                    AppLogger.d(TAG, "ACWR data date: " + day.date);
                }
            }

            polarizedData = dataRepository.getMetricsData(deviceId,
                    AppConstants.TrainingMetrics.POLARIZED,
                    currentTrimpMethod, startDate, currentEndDate);

            // DEBUG: Log Polarized dates
            if (polarizedData != null) {
                AppLogger.d(TAG, "Polarized data has " + polarizedData.size() + " days");
                for (ChartDataRepository.MetricsDayData day : polarizedData) {
                    AppLogger.d(TAG, "Polarized data date: " + day.date);
                }
            }

            if (acwrData != null && !acwrData.isEmpty()) {
                maxAcwrValue = dataRepository.getMaxAcwrValue(acwrData);
            }
        }

        // Query RHR data
        List<ChartDataRepository.RhrDayData> rhrData = null;
        double[] rhrRange = new double[]{0, 100};
        double avgRhr = 0;

        if (settings.isLayerRhr()) {
            // DEBUG: Log the date range being passed
            AppLogger.d(TAG, "Calling getRhrData with range: " + startDate + " to " + currentEndDate);

            rhrData = dataRepository.getRhrData(deviceId, startDate, currentEndDate);

            // DEBUG: Log each returned RHR record
            if (rhrData != null) {
                AppLogger.d(TAG, "RHR data has " + rhrData.size() + " days");
                for (ChartDataRepository.RhrDayData day : rhrData) {
                    AppLogger.d(TAG, "RHR data date: " + day.date + " (" +
                            dataProcessor.localDateToInt(day.date) + "), value=" + day.rhrValue);
                }
            }

            if (rhrData != null && !rhrData.isEmpty()) {
                rhrRange = dataRepository.getRhrRange(rhrData);
                avgRhr = dataRepository.getAverageRhr(rhrData);
                AppLogger.d(TAG, "regenerateChart: RHR range = [" + rhrRange[0] + "," + rhrRange[1] +
                        "], avg=" + avgRhr);
            }
        }

        // Query HRV data
        List<ChartDataRepository.HrvDayData> hrvData = null;
        double[] hrvRange = new double[]{0, 100};
        double avgHrv = 0;

        if (settings.isLayerHrv()) {
            // DEBUG: Log the date range being passed
            AppLogger.d(TAG, "Calling getHrvData with range: " + startDate + " to " + currentEndDate);

            hrvData = dataRepository.getHrvData(deviceId, startDate, currentEndDate);

            // DEBUG: Log each returned HRV record
            if (hrvData != null) {
                AppLogger.d(TAG, "HRV data has " + hrvData.size() + " days");
                for (ChartDataRepository.HrvDayData day : hrvData) {
                    AppLogger.d(TAG, "HRV data date: " + day.date + " (" +
                            dataProcessor.localDateToInt(day.date) + "), value=" + day.hrvValue);
                }
            }

            if (hrvData != null && !hrvData.isEmpty()) {
                hrvRange = dataRepository.getHrvRange(hrvData);
                avgHrv = dataRepository.getAverageHrv(hrvData);
                AppLogger.d(TAG, "regenerateChart: HRV range = [" + hrvRange[0] + "," + hrvRange[1] +
                        "], avg=" + avgHrv);
            }
        }

        // Group TRIMP data if needed (for display, not for data lookup)
        if (trimpData != null && !trimpData.isEmpty()) {
            int maxBars = dataProcessor.calculateMaxBars(context);
            trimpData = dataProcessor.groupDataIfNeeded(trimpData, maxBars);
        }

        TrimpChartGenerator.LayerStates layerStates = new TrimpChartGenerator.LayerStates(
                settings.isLayerTrimp(),
                settings.isLayerAcwrPol(),
                settings.isLayer7day(),
                settings.isLayerRhr(),
                settings.isLayerHrv()
        );

        double maxTrimp = (trimpData != null && !trimpData.isEmpty()) ?
                dataRepository.getMaxTrimpScore(trimpData) : 0;

        // Generate chart with all data
        SVG svg = chartGenerator.generateChart(allDates,
                trimpData, rollingData, maxRollingValue,
                acwrData, polarizedData,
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
        SVG svg = chartGenerator.generateChart(null, null, null, 0,
                null, null, null, null,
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